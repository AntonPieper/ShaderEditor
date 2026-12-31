package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;

// What a hidden engine makes before it is seen: all that its first frame
// needs, and nothing that anybody could notice.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class WarmUpTest extends StateFixture {
	private final List<String> told = new ArrayList<>();

	@Before
	public void hide() {
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				for (var diagnostic : diagnostics) {
					told.add(diagnostic.message());
				}
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onSettled(int request, boolean drew) {
				told.add(request + " " + drew);
			}
		});
		engine.onContextCreated(3);
		engine.onHidden();
	}

	@Test
	public void theFirstFrameMakesNothingMore() {
		assertTrue(engine.isCold());
		set(sim(""), "a");
		warm(8, 4);
		assertFalse(engine.isCold());
		assertEquals(0, device.draws.size());
		assertEquals(List.of(), told);
		var made = List.copyOf(device.live);
		int programs = device.programs.size();
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		assertTrue(device.draws.size() > 0);
		assertEquals(programs, device.programs.size());
		assertEquals(made, List.copyOf(device.live));
	}

	@Test
	public void itsImagesAreWaitedForAndUploaded() {
		set(image(), "a");
		warm(8, 4);
		int uploads = device.uploads;
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		assertEquals(List.of(), told);
		assertTrue(uploads > 0);
		assertEquals(uploads, device.uploads);
		assertTrue(device.draws.size() > 0);
	}

	// Another copy for the one not in front.
	@Test
	public void whatDrewStaysUntilTheNewOneIsSeen() {
		set(sim(""), "a");
		show(3);
		engine.onHidden();
		int draws = device.draws.size();
		float before = last("self")[1];
		set(sim("// another"), "b");
		assertTrue(engine.isCold());
		now += 100 * SECOND;
		warm(8, 4);
		int programs = device.programs.size();
		assertEquals(draws, device.draws.size());
		assertEquals(before, last("self")[1], 0f);
		var made = device.live.size();
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		assertEquals(programs, device.programs.size());
		assertTrue(device.draws.size() > draws);
		// The one before is gone, and nothing came in its place.
		assertTrue(device.live.size() < made);
		assertEquals(0f, last("self")[2], 0f);
	}

	// One turned in the panel goes on where it was, with its clock.
	@Test
	public void whatGoesOnKeepsItsPastAndItsClock() {
		control("");
		show(3);
		float[] was = last("self");
		int past = output("self");
		engine.onHidden();
		control("// turned");
		now += 100 * SECOND;
		warm(8, 4);
		int programs = device.programs.size();
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		assertEquals(programs, device.programs.size());
		assertEquals(past, readBy("self"));
		float[] is = last("self");
		assertArrayEquals(new float[]{was[0], was[1], was[2] + 1}, is, .1f);
	}

	@Test
	public void turnedAfterwardsItDrawsAtTheNewSize() {
		set(sim(""), "a");
		warm(8, 4);
		int programs = device.programs.size();
		engine.onSurfaceChanged(4, 8);
		engine.drawFrame();
		assertEquals(programs, device.programs.size());
		assertTrue(device.draws.size() > 0);
	}

	@Test
	public void aNewerOneIsMadeInItsPlace() {
		set(sim(""), "a");
		warm(8, 4);
		int made = device.live.size();
		set(sim("// newer"), "b");
		assertTrue(engine.isCold());
		warm(8, 4);
		assertEquals(made, device.live.size());
	}

	@Test
	public void aRefusedOneIsToldAndLeavesNothing() {
		int before = device.live.size();
		device.fail("createProgram", 1);
		set(sim(""), "a");
		warm(8, 4);
		assertTrue(told.toString(), told.contains("1 false"));
		assertEquals(before, device.live.size());
	}

	// What is wrong with its images is said as it is seen.
	@Test
	public void whatIsWrongWithAnImageIsNotLost() {
		device.maxTextureSize = 0;
		set(image(), "a");
		warm(8, 4);
		assertEquals(List.of(), told);
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		engine.drawFrame();
		assertTrue(told.toString(), told.contains("1 false"));
		assertTrue(told.toString(), told.size() > 1);
	}

	@Test
	public void aLostContextIsColdAgain() {
		set(sim(""), "a");
		warm(8, 4);
		engine.onContextCreated(3);
		assertTrue(engine.isCold());
		warm(8, 4);
		assertFalse(engine.isCold());
	}

	// A red pixel.
	private static Preparation image() {
		var files = Map.of(TestProjects.path("main.frag"), lines(
				"#pragma se input \"a.png\"", "uniform sampler2D a;",
				"void main() { gl_FragColor = texture2D(a, vec2(0.0)); }")
				.getBytes(StandardCharsets.UTF_8),
				TestProjects.path("a.png"), Base64.getDecoder().decode(
						"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADU" +
						"lEQVR4nGP4z8DwHwAFAAH/iZk9HQAAAABJRU5ErkJggg=="));
		return Preparation.prepare(path -> files.containsKey(path)
				? new ProjectFiles.Content(files.get(path), "1") : null,
				TestProjects.path("main.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
	}

	private void set(@NonNull Preparation preparation,
			@NonNull String picture) {
		engine.setPlan(preparation, 1f, picture, null);
	}

	private void show(int frames) {
		engine.onSurfaceChanged(8, 4);
		for (int i = 0; i < frames; ++i) {
			now += SECOND / 60;
			engine.drawFrame();
		}
	}

	// Frames come until all is made; the images are decoded beside them.
	private void warm(int width, int height) {
		while (!engine.warmUp(width, height)) {
			for (var thread : Thread.getAllStackTraces().keySet()) {
				if (thread.getName().equals("PlanImageDecoder")) {
					try {
						thread.join();
					} catch (InterruptedException e) {
						throw new AssertionError(e);
					}
				}
			}
		}
	}
}
