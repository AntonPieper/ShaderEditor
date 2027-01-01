package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// where= of one whole number on the running picture: no frame of it is late,
// and what goes on by itself goes on.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class DueFrameTest {
	private static final String HEAD = lines(
			"#version 300 es", "precision highp float;");

	private final FakeGlDevice device = new FakeGlDevice();
	private ShaderEngine engine;
	private long nanos = 1;
	private int swaps;
	private final FakeSensors sensors = new FakeSensors();

	@Before
	public void start() {
		engine = new ShaderEngine(new Host(), device);
		engine.setRenderRequester(() -> {
		});
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				assertEquals(List.of(), diagnostics);
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		device.extensions = "GL_EXT_color_buffer_half_float";
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(prepare(
				"main.frag", lines(HEAD,
						"#pragma se pass fps=60 where=\"due.frag\"",
						"#pragma se input \"sky.frag\"",
						"uniform sampler2D sky;",
						"#pragma se input \"place.frag\"",
						"uniform sampler2D place;",
						"uniform float time; uniform int frame;",
						"out vec4 color;",
						"void main() { color = texture(sky, vec2(0.0)) *",
						"		texture(place, vec2(0.0)) *",
						"		time * float(frame); }"),
				"main.vert", lines("#version 300 es",
						"#pragma se draw triangles vertices=3 blend=mix",
						"void main() { gl_Position = vec4(0.0); }"),
				"sky.frag", lines(HEAD,
						"#pragma se pass fps=10",
						"uniform float timeDelta;",
						"out vec4 color;",
						"void main() { color = vec4(timeDelta); }"),
				"place.frag", lines(HEAD,
						"#pragma se pass where=\"busy.frag\"",
						"uniform vec2 offset;",
						"out vec4 color;",
						"void main() { color = offset.xyxy; }"),
				"busy.frag", lines(HEAD,
						"#pragma se pass size=1x1",
						"uniform vec3 gravity;",
						"out vec4 busy;",
						"void main() { busy = gravity.xxxx; }"),
				"birds.frag", lines(HEAD,
						"#pragma se pass size=4x4", "#pragma se output format=rgba16f",
						"#pragma se input self frame=previous",
						"uniform sampler2D self;",
						"uniform float time;",
						"out vec4 color;",
						"void main() { color = texture(self, vec2(0.0)) + time; }"),
				"due.frag", lines(HEAD,
						"#pragma se pass size=1x1",
						"#pragma se input \"birds.frag\"",
						"uniform sampler2D birds;",
						"out uint due;",
						"void main() { due = uint(texture(birds, vec2(0.0)).r); }")),
				1f, "main.frag", null);
		say(1);
		for (int i = 0; i < 4; ++i) {
			frame();
		}
	}

	@Test
	public void theFirstPictureIsOfTheFrameThatSaysSo() {
		rest();
		int drawn = swaps;
		for (int i = 0; i < 20; ++i) {
			frame();
		}
		assertEquals(drawn, swaps);

		say(1);
		frame();
		assertEquals(drawn + 1, swaps);
		// Of this frame, not of one before.
		assertEquals(seconds(), last("main.frag", "time"), 1e-5f);
		assertEquals(last("birds.frag", "time"), last("main.frag", "time"), 0f);
	}

	@Test
	public void itStopsAFewFramesAfterTheNumberSaysSo() {
		say(0);
		int before = swaps;
		for (int i = 0; i < 20; ++i) {
			frame();
		}
		assertTrue("" + (swaps - before), swaps - before <= 3);
	}

	@Test
	public void onlyTheSecondFramesOfOneDueInThoseAreDrawn() {
		rest();
		int before = swaps;
		for (int i = 0; i < 40; ++i) {
			say(i % 2);
			frame();
		}
		assertEquals(before + 20, swaps);
	}

	@Test
	public void aPastIsDrawnOnceInEveryFrame() {
		int before = draws("birds.frag");
		rest();
		for (int i = 0; i < 20; ++i) {
			frame();
		}
		say(1);
		for (int i = 0; i < 20; ++i) {
			frame();
		}
		assertEquals(frames, draws("birds.frag"));
		assertTrue(before > 0);
	}

	// Its where= may say in this very frame what is new, and not again.
	@Test
	public void aPassWithAWhereOfItsOwnIsDrawnInEveryFrame() {
		rest();
		int before = draws("place.frag");
		for (int i = 0; i < 20; ++i) {
			frame();
		}
		assertEquals(before + 20, draws("place.frag"));
	}

	@Test
	public void aPassWithFpsIsDrawnWithThePictureAndKnowsHowLongItWas() {
		rest();
		int sky = draws("sky.frag");
		for (int i = 0; i < 60; ++i) {
			frame();
		}
		assertEquals(sky, draws("sky.frag"));
		say(1);
		frame();
		assertEquals(sky + 1, draws("sky.frag"));
		assertTrue(last("sky.frag", "timeDelta") > .9f);
	}

	@Test
	public void restartAPauseAndAnotherSizeAreDrawnAtOnce() {
		rest();
		engine.restart();
		assertTrue(engine.isDue());
		engine.drawFrame();
		assertEquals(0f, last("main.frag", "time"), 0f);

		rest();
		engine.setPaused(true);
		assertTrue(engine.isDue());
		engine.drawFrame();
		engine.setPaused(false);

		rest();
		engine.onSurfaceChanged(4, 8);
		assertTrue(engine.isDue());
	}

	@Test
	public void aFrameBegunAndThenReplacedKeepsThePastGoing() {
		rest();
		say(1);
		nanos += 16666667;
		assertTrue(engine.isDue());
		// Before the picture is drawn, the host is paused.
		engine.setPaused(true);
		engine.drawFrame();
		engine.setPaused(false);
		frame();
		frame();
		// The first of the two only ended the one begun.
		assertEquals(frames, draws("birds.frag"));
	}

	@Test
	public void aHostThatNeverAsksDrawsEveryFrame() {
		say(0);
		int before = draws("main.frag");
		for (int i = 0; i < 20; ++i) {
			nanos += 16666667;
			engine.drawFrame();
		}
		assertEquals(before + 20, draws("main.frag"));
	}

	private int frames;

	// As a host does on each display frame.
	private void frame() {
		nanos += 16666667;
		++frames;
		if (!engine.mayLeaveOut() || engine.isDue()) {
			engine.drawFrame();
			++swaps;
		}
	}

	private void rest() {
		say(0);
		for (int i = 0; i < 5; ++i) {
			frame();
		}
		assertTrue(engine.mayLeaveOut());
	}

	// The number that the GPU has for every frame from here on.
	private void say(int due) {
		for (int i = 0; i < 300; ++i) {
			device.texels.put(i, new float[]{due, 0, 0, 0});
		}
	}

	private float seconds() {
		return (nanos - 16666668) / 1e9f;
	}

	// By what only the program of file has.
	private int draws(@NonNull String file) {
		int count = 0;
		for (var draw : device.draws) {
			count += isOf(draw, file) ? 1 : 0;
		}
		return count;
	}

	private float last(@NonNull String file, @NonNull String name) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			if (isOf(device.draws.get(i), file)) {
				return device.draws.get(i).uniforms().get(name)[0];
			}
		}
		throw new AssertionError(file);
	}

	private boolean isOf(@NonNull FakeGlDevice.Draw draw,
			@NonNull String file) {
		return device.programs.get(draw.program()).getUniforms().containsKey(
				switch (file) {
					case "main.frag" -> "sky";
					case "sky.frag" -> "timeDelta";
					case "birds.frag" -> "self";
					case "place.frag" -> "offset";
					default -> "birds";
				});
	}

	private final class Host implements EngineHost {
		@NonNull
		@Override
		public Context context() {
			throw new UnsupportedOperationException();
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			return false;
		}

		@Override
		public boolean onNotificationAccessNeeded() {
			return false;
		}

		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}

		@Override
		public long nanoTime() {
			return nanos;
		}

		@NonNull
		@Override
		public WallClock wallClock() {
			return () -> 250;
		}

		@NonNull
		@Override
		public SensorRegistry sensors() {
			return sensors;
		}

		@NonNull
		@Override
		public SoundPlayer.Opener speaker() {
			return new SoundPlayer.Opener() {
				@Override
				public int rate() {
					return 48000;
				}

				@Override
				public SoundPlayer.Speaker open(
						@NonNull Consumer<SoundPlayer.Loss> lost) {
					return null;
				}
			};
		}
	}
}
