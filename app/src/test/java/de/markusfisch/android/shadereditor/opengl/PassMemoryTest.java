package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.app.Application;
import android.graphics.Bitmap;

import androidx.annotation.NonNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// What the textures take, against bytes reckoned by hand.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class PassMemoryTest extends StateFixture {
	private static final String HEAD = lines("#version 300 es",
			"precision highp float;", "uniform float time;");
	private static final String END = lines("out vec4 color;",
			"void main() { color = vec4(time); }");
	private static final String PHOTO = lines(
			"#pragma se input \"photo.png\"", "uniform sampler2D photo;");
	// A past, half the size in half floats, mipmaps, and an image of 20x10
	// that two read.
	private static final Map<String, String> ALL = Map.of(
			"main.frag", HEAD + PHOTO + input("sim") + input("half") +
					lines("#pragma se input \"mip.frag\" filter=linear " +
							"mipmap=linear", "uniform sampler2D mip;") + END,
			"sim.frag", HEAD + PHOTO + lines(
					"#pragma se input self frame=previous",
					"uniform sampler2D self;") + END,
			"half.frag", HEAD + lines(
					"#pragma se pass scale=0.5",
					"#pragma se output format=rgba16f") + END,
			"mip.frag", HEAD + lines("#pragma se pass size=16x8") + END);
	private static final long MIP = (128 + 32 + 8 + 2 + 1) * 4;
	private static final long IMAGE = 20 * 10 * 4;

	private PassMemory told = PassMemory.NONE;

	@NonNull
	private static String input(@NonNull String name) {
		return lines("#pragma se input \"" + name + ".frag\"",
				"uniform sampler2D " + name + ";");
	}

	private static Preparation project(@NonNull Map<String, String> texts) {
		return project(texts, "photo.png", 20, 10);
	}

	private static Preparation project(@NonNull Map<String, String> texts,
			@NonNull String image, int width, int height) {
		var png = new ByteArrayOutputStream();
		Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(
				Bitmap.CompressFormat.PNG, 100, png);
		var files = new HashMap<ProjectPath, ProjectFiles.Content>();
		files.put(path(image), new ProjectFiles.Content(
				png.toByteArray(), image));
		for (var text : texts.entrySet()) {
			files.put(path(text.getKey()), new ProjectFiles.Content(
					text.getValue().getBytes(StandardCharsets.UTF_8),
					text.getValue()));
		}
		var made = Preparation.prepare(files::get, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNotNull(made.diagnostics().toString(), made.plan());
		return made;
	}

	private void show(@NonNull Map<String, String> texts) {
		show(project(texts));
	}

	private void show(@NonNull Preparation made) {
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(100, 60);
		engine.setPlan(made, 1f, "main.frag", null);
		look();
	}

	private void look() {
		engine.watchPasses(new ShaderEngine.PassWatcher() {
			@Override
			public void onPictures(@NonNull List<PassPicture> pictures) {
			}

			@Override
			public void onFacts(@NonNull List<PassFacts> facts,
					@NonNull PassMemory memory) {
				told = memory;
			}
		});
		run();
	}

	private void run() {
		frame();
		for (var thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				try {
					thread.join();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
		}
		frame();
		now += 2 * SECOND;
		frame();
	}

	private static PassMemory all(long pixels) {
		return new PassMemory(Map.of(path("main.frag"), pixels * 4,
				path("sim.frag"), pixels * 4 * 2,
				path("half.frag"), pixels / 4 * 8, path("mip.frag"), MIP,
				path("photo.png"), IMAGE),
				pixels * 4 * 3 + pixels / 4 * 8 + MIP + IMAGE);
	}

	@Test
	public void eachTextureCountsOnce() {
		show(ALL);
		assertEquals(all(100 * 60), told);
	}

	@Test
	public void anotherSizeAndQualityCountAnew() {
		show(ALL);
		engine.onSurfaceChanged(60, 100);
		engine.onSurfaceChanged(200, 60);
		run();
		assertEquals(all(200 * 60), told);
		engine.setQuality(.5f);
		run();
		assertEquals(all(100 * 30), told);
	}

	@Test
	public void afterHomeAndBackItIsTheSame() {
		show(ALL);
		engine.watchPasses(null);
		engine.keepState();
		engine.onHidden();
		engine.letGo();
		now += 60 * SECOND;
		told = PassMemory.NONE;
		engine.onSurfaceChanged(100, 60);
		look();
		assertEquals(all(100 * 60), told);
	}

	// c draws into the texture of a, which nobody reads any more; the sheet
	// looks at them, for which they are apart.
	@Test
	public void passesThatTakeTurnsCountOnceAndAnotherOneMore() {
		var size = lines("#pragma se pass size=10x10");
		var texts = new HashMap<>(Map.of("a.frag", HEAD + size + END,
				"b.frag", HEAD + size + input("a") + END,
				"c.frag", HEAD + size + input("b") + END,
				"main.frag", HEAD + input("c") + END));
		show(texts);
		assertEquals(new PassMemory(Map.of(path("a.frag"), 400L,
				path("b.frag"), 400L, path("c.frag"), 400L,
				path("main.frag"), 24000L), 24800), told);
		texts.put("d.frag", HEAD + lines("#pragma se pass size=20x10",
				"#pragma se output format=r8") + END);
		texts.put("main.frag", HEAD + input("c") + input("d") + END);
		engine.continuePlan(project(texts), 1f, "main.frag", List.of(), null);
		run();
		assertEquals(200L, told.files().get(path("d.frag")).longValue());
		assertEquals(25000, told.sum());
	}

	// A cube of 2, the same picture flat with its levels, and a text of 2x2.
	@Test
	public void eachKindOfImageCounts() {
		show(project(Map.of("a.txt", "ab\nc", "main.frag", HEAD + lines(
				"#pragma se input \"cube.png\"",
				"uniform samplerCube cube;",
				"#pragma se input \"cube.png\" filter=linear mipmap=linear",
				"uniform sampler2D flat2;",
				"#pragma se input \"a.txt\"",
				"uniform highp usampler2D words;") + END), "cube.png", 12, 2));
		long flat = (12 * 2 + 6 + 3 + 1) * 4;
		assertEquals(new PassMemory(Map.of(path("main.frag"), 24000L,
				path("cube.png"), 2 * 2 * 6 * 4 + flat, path("a.txt"), 4L),
				24000 + 96 + flat + 4), told);
	}

	@Test
	public void aCubeHasSixFacesAndLevelsEndAtOnePixel() {
		assertEquals((16 + 4 + 1) * 24, PassMemory.bytes(4, 4, 32, 24));
		assertEquals((8 * 2 + 4) * 4, PassMemory.bytes(8, 2, 2, 4));
		assertEquals(4L * 65536 * 65536, PassMemory.bytes(65536, 65536, 1, 4));
	}
}
