package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.Screens.until;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.WallpaperColors;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Looper;
import android.service.wallpaper.WallpaperService;

import androidx.annotation.NonNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.Buffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The phone's colours follow the picture of the wallpaper's shader. What
// the fake GPU reads back is the picture, one colour all over.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = WallpaperColorsTest.Unbound.class)
public class WallpaperColorsTest {
	// An engine Android has not bound: it is no preview, and the test
	// hears what it would tell Android.
	@Implements(WallpaperService.Engine.class)
	public static class Unbound {
		static int told;

		@Implementation
		protected boolean isPreview() {
			return false;
		}

		@Implementation(minSdk = Build.VERSION_CODES.O_MR1)
		protected void notifyColorsChanged() {
			++told;
		}
	}

	// As readPixels() gives them: red in the lowest byte.
	private static final int ORANGE = 0xff0080ff;
	private static final int GREEN = 0xff20c020;

	private static final String PLAIN = lines(
			"void main() { gl_FragColor = vec4(1.0); }");
	private static final String TRAIL = lines(
			"uniform sampler2D backbuffer;",
			"uniform float time;",
			"void main() { gl_FragColor = texture2D(backbuffer, vec2(0.0)) " +
					"+ vec4(time); }");

	@Rule
	public final Screens screens = new Screens();
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private int picture = ORANGE;
	// How often a picture was read for the colours.
	private int taken;
	private ShaderWallpaperService service;
	private WallpaperService.Engine wallpaper;
	private ShaderView view;
	private ShaderEngine engine;

	private final FakeGlDevice device = new FakeGlDevice() {
		@Override
		void readPixels(int x, int y, int width, int height,
				@NonNull Buffer buffer) {
			if (width != ThumbnailCut.SHARP_WIDTH) {
				super.readPixels(x, y, width, height, buffer);
				return;
			}
			++taken;
			var out = (IntBuffer) buffer;
			for (int i = 0; i < width * height; ++i) {
				out.put(i, picture);
			}
		}
	};

	private static Context context() {
		return RuntimeEnvironment.getApplication();
	}

	private static long insert(@NonNull String text) {
		return Database.getInstance(context()).getDataSource().shader
				.insertShader(text, null, null, 1f);
	}

	// The wallpaper as Android starts it, its engine drawing on the fake
	// GPU from the first shader on.
	private void start(long shader) {
		Unbound.told = 0;
		ShaderEditorApp.preferences.setWallpaperShader(shader);
		service = Robolectric
				.buildService(ShaderWallpaperService.class).create().get();
		wallpaper = service.onCreateEngine();
		wallpaper.onCreate(wallpaper.getSurfaceHolder());
		// The shader is read beside the main thread, which has not run yet.
		view = ReflectionHelpers.getField(wallpaper, "view");
		engine = new ShaderEngine(ReflectionHelpers.getField(view.getEngine(),
				"host"), device);
		ReflectionHelpers.setField(view, "engine", engine);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		arrived(0);
	}

	// Sets another shader, as the app does, and waits until the engine has it.
	private void set(long shader) {
		int before = engine.requested();
		ShaderEditorApp.preferences.setWallpaperShader(shader);
		arrived(before);
	}

	// Until the view was given a shader newer than before and has prepared
	// it: the next frame builds it.
	private void arrived(int before) {
		until("the shader", () -> engine.requested() > before);
		finish(ReflectionHelpers.getStaticField(ShaderView.class, "PREPARER"));
	}

	private static void finish(Executor executor) {
		try {
			((ExecutorService) executor).submit(() -> {
			}).get();
		} catch (InterruptedException | ExecutionException e) {
			throw new AssertionError(e);
		}
	}

	// Draws, waits for the pictures being encoded and lets the main thread
	// hear.
	private void frames(int count) {
		for (int i = 0; i < count; ++i) {
			engine.drawFrame();
		}
		encoded();
	}

	private void encoded() {
		EngineHost host = ReflectionHelpers.getField(engine, "host");
		finish(host.thumbnailEncoder());
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// Waits for the picture being written.
	private static void written() {
		try {
			finish(ReflectionHelpers.getStaticField(Class.forName(
					"de.markusfisch.android.shadereditor.service.ShaderColors"),
					"WRITER"));
		} catch (ClassNotFoundException e) {
			throw new AssertionError(e);
		}
	}

	private Color primary() {
		WallpaperColors colors = wallpaper.onComputeColors();
		assertNotNull(colors);
		return colors.getPrimaryColor();
	}

	@Test
	public void theColoursAreThoseOfEachShaderSet() {
		long orange = insert(PLAIN);
		long green = insert(PLAIN + "\n");
		start(orange);
		assertNull(wallpaper.onComputeColors());

		frames(1);
		Color first = primary();
		assertTrue(first.toString(), first.red() > .8f &&
				first.green() > .3f && first.green() < .7f &&
				first.blue() < .2f);
		// Once for the shader, not for its frames.
		picture = GREEN;
		frames(100);
		assertEquals(1, taken);
		assertEquals(1, Unbound.told);
		assertEquals(first, primary());

		set(green);
		frames(1);
		Color second = primary();
		assertTrue(second.toString(), second.green() > second.red() &&
				second.green() > second.blue());
		frames(100);
		assertEquals(2, taken);
		assertEquals(2, Unbound.told);
	}

	@Test
	public void aShaderThatDoesNotBuildKeepsTheColours() {
		start(insert(PLAIN));
		frames(1);
		Color first = primary();

		picture = GREEN;
		set(insert("no shader"));
		frames(100);
		assertEquals(1, taken);
		assertEquals(first, primary());
	}

	// Its first frames are often black, and hiding the wallpaper must not
	// take one of them.
	@Test
	public void aSimulationGivesItsColoursOnceItHasRun() {
		start(insert(TRAIL));
		frames(5);
		// As the view does before it pauses.
		engine.answerThumbnails();
		encoded();
		assertEquals(0, taken);
		assertNull(wallpaper.onComputeColors());

		frames(60);
		assertEquals(1, taken);
		assertNotNull(primary());
	}

	// On battery saver a wallpaper says it rests before its picture does.
	@Test
	public void toSavePowerTheColoursWaitForThePictureToo() {
		// The picture is never the same as the one before.
		device.samples = 1;
		start(insert(TRAIL.replace("uniform float time;", "float time;")));
		engine.setStands(true);
		frames(5);
		assertEquals(0, taken);
		frames(60);
		assertEquals(1, taken);
	}

	@Test
	public void aDestroyedWallpaperHearsNothing() {
		start(insert(PLAIN));
		engine.drawFrame();
		assertEquals(1, taken);
		// The answer waits for the main thread.
		wallpaper.onDestroy();
		encoded();
		assertNull(wallpaper.onComputeColors());
		assertEquals(0, Unbound.told);
	}

	@Test
	public void aWallpaperFromAFileHasItsColoursToo() throws IOException {
		File folder = temp.newFolder();
		Files.write(new File(folder, "main.frag").toPath(),
				PLAIN.getBytes(StandardCharsets.UTF_8));
		Preparation preparation = Preparation.prepare(
				new DirectoryProjectFiles(folder), path("main.frag"),
				ProjectLimits.DEFAULT, UniformTable.builtins());
		// As "Set as wallpaper" does, in its own package.
		assertNull(ReflectionHelpers.callInstanceMethod(
				WallpaperSnapshots.of(context().getFilesDir()), "install",
				ClassParameter.from(Preparation.class, preparation),
				ClassParameter.from(ProjectPath.class, path("main.frag")),
				ClassParameter.from(float.class, 1f), ClassParameter.from(int.class, 0),
				ClassParameter.from(ProjectPath.class, path("main.frag")),
				ClassParameter.from(String.class, null),
				ClassParameter.from(OwnNumbers.class, OwnNumbers.NONE)));
		start(insert(TRAIL));
		frames(1);
		assertEquals(1, taken);
		assertNotNull(primary());
	}

	// The first frames after Done still show what the old value painted.
	@Test
	public void aTurnedSimulationGivesItsColoursOnceTheNewValueHasRun()
			throws IOException {
		ProjectPath main = path("main.frag");
		File folder = temp.newFolder();
		Files.write(new File(folder, "main.frag").toPath(), lines(
				"#pragma se input self frame=previous",
				"uniform sampler2D self;",
				"uniform float time;",
				"#pragma se control min=0 max=1",
				"const float SIZE = 0.5;",
				"void main() { gl_FragColor = texture2D(self, vec2(0.0)) + " +
						"vec4(time * SIZE); }")
				.getBytes(StandardCharsets.UTF_8));
		var projects = new Projects(context());
		changed(done -> projects.setWallpaper(Copies.On.BOTH,
				Preparation.prepare(
				new DirectoryProjectFiles(folder), main,
				ProjectLimits.DEFAULT, UniformTable.builtins()), main, 1f, 0,
				null, null, (files, entry) -> OwnNumbers.NONE, null, done));
		start(0);
		frames(100);
		assertEquals(1, taken);

		changed(done -> projects.turnWallpaper(projects.wallpaper(),
				projects.wallpaper().current(),
				Map.of(new Control.Key(main, "SIZE"), new double[]{.25}),
				UniformTable.builtins(), done));
		set(-1);
		frames(30);
		assertEquals(1, taken);
		picture = GREEN;
		frames(60);
		assertEquals(2, taken);
		assertTrue(primary().green() > primary().red());
	}

	private static void changed(Consumer<FileTexts.Callback<Said>> change) {
		boolean[] done = {false};
		change.accept(problem -> {
			assertNull(problem);
			done[0] = true;
		});
		until("the wallpaper changed", () -> done[0]);
	}

	// The probes of the review, turned round.
	@Test
	public void aShaderWithoutAPastIsTakenOnceItHasRunToo() {
		picture = 0xff000000;
		start(insert(lines("uniform float time;",
				"void main() { gl_FragColor = vec4(min(time, 1.0)); }")));
		frames(5);
		assertEquals(0, taken);
		picture = ORANGE;
		frames(60);
		assertEquals(1, taken);
		assertTrue(primary().red() > .8f);
	}

	@Test
	public void aCameraShaderWaitsAsLong() throws IOException {
		picture = 0xff000000;
		start(insert(new String(Files.readAllBytes(new File(
				"src/main/res/raw/sample_mirror.glsl").toPath()),
				StandardCharsets.UTF_8)));
		frames(5);
		assertEquals(0, taken);
		picture = ORANGE;
		frames(60);
		assertEquals(1, taken);
		assertTrue(primary().red() > .8f);
	}

	@Test
	public void anotherEngineOfTheSameShaderHasItsColoursAtOnce() {
		long shader = insert(PLAIN);
		start(shader);
		frames(1);
		Color first = primary();
		written();
		wallpaper.onDestroy();

		picture = GREEN;
		start(shader);
		assertEquals(first, primary());
		// Nor is another moment's picture taken.
		frames(100);
		assertEquals(1, taken);
		assertEquals(0, Unbound.told);
	}

	@Test
	public void aChangedTextTakesANewPicture() {
		long shader = insert(PLAIN);
		start(shader);
		frames(1);
		Color first = primary();
		written();
		wallpaper.onDestroy();

		Database.getInstance(context()).getDataSource().shader
				.updateShader(shader, PLAIN + "\n", null, 1f);
		picture = GREEN;
		start(shader);
		// The old ones until the new picture.
		assertEquals(first, primary());
		frames(1);
		assertEquals(2, taken);
		assertTrue(primary().green() > primary().red());
	}

	// Another wallpaper was chosen: the service ends, and ours is not set.
	@Test
	public void thePictureGoesWithTheWallpaper() {
		start(insert(PLAIN));
		frames(1);
		written();
		File kept = new File(context().getNoBackupFilesDir(),
				"wallpaper-colors");
		assertTrue(kept.isFile());
		service.onDestroy();
		assertFalse(kept.exists());
	}

	// Before Android 8.1 there are no colours to give and nothing is read.
	@Test
	@Config(sdk = 23)
	public void anOlderAndroidReadsNoPicture() {
		start(insert(PLAIN));
		frames(100);
		assertNull(ReflectionHelpers.getField(wallpaper, "colors"));
		assertEquals(0, taken);
		wallpaper.onDestroy();
	}
}
