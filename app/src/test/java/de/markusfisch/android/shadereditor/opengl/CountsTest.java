package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.CameraSelector;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.Semaphore;

import de.markusfisch.android.shadereditor.hardware.CameraListener;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.project.Said;

// cameraBackFrameCount, cameraFrontFrameCount and NAMECount beside se input
// microphone: how much is new to each file.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class CountsTest {
	private static final String CAMERA = lines(
			"#extension GL_OES_EGL_image_external : require",
			"uniform samplerExternalOES cameraBack;",
			"uniform int cameraBackFrameCount;",
			"uniform int cameraFrontFrameCount;",
			"void main() { gl_FragColor = texture2D(cameraBack, vec2(0.0)) *",
			"		float(cameraBackFrameCount + cameraFrontFrameCount); }");

	private static final String EXPOSURES = lines(
			"#extension GL_OES_EGL_image_external : require",
			"uniform samplerExternalOES cameraBack;",
			"uniform vec4 cameraBackExposures[4];",
			"uniform int cameraBackExposureCount;",
			"uniform vec4 cameraFrontExposures[4];",
			"uniform int cameraFrontExposureCount;",
			"void main() { gl_FragColor = texture2D(cameraBack, vec2(0.0)) *",
			"		float(cameraBackExposureCount + cameraFrontExposureCount) +",
			"		cameraBackExposures[0] + cameraFrontExposures[0]; }");

	private static final String MICROPHONE = lines(
			"#pragma se input microphoneSamples filter=nearest",
			"uniform highp sampler2D samples;",
			"uniform int samplesCount;",
			"#pragma se input \"slow.frag\"",
			"uniform sampler2D slow;",
			"void main() { gl_FragColor = texture2D(samples, vec2(0.0)) *",
			"		float(samplesCount) + texture2D(slow, vec2(0.0)); }");

	private static final String SLOW = lines(
			"#pragma se pass fps=1",
			"#pragma se input microphoneSamples filter=nearest",
			"uniform highp sampler2D heard;",
			"uniform int heardCount;",
			"void main() { gl_FragColor = texture2D(heard, vec2(0.0)) *",
			"		float(heardCount); }");

	private final Microphone microphone = new Microphone();
	private final FakeGlDevice device = new FakeGlDevice();
	private final ShaderEngine engine = new ShaderEngine(new Host(), device);
	private Camera camera;
	private boolean refused;
	private int asked;
	private long nanos = 1;

	@Before
	public void start() {
		engine.setRenderRequester(() -> ++asked);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	@Test
	public void aCameraCountsItsNewPicturesAndIsMinusOneWhereItIsNot() {
		run("main.frag", CAMERA);
		assertCounts(0, -1);
		camera.arrive();
		frame(1);
		assertCounts(1, -1);
		// A camera of 30 on a screen of 120.
		for (int i = 0; i < 3; ++i) {
			frame(1);
			assertCounts(0, -1);
		}
		camera.arrive();
		frame(1);
		assertCounts(1, -1);
		camera.arrive();
		frame(1);
		assertCounts(1, -1);

		// A paused picture drawn again has what it had.
		engine.setPaused(true);
		engine.drawFrame();
		int paused = count("cameraBackFrameCount");
		int from = device.draws.size();
		engine.applyTuning();
		engine.drawFrame();
		assertEquals(from + 1, device.draws.stream().skip(from)
				.filter(draw -> draw.uniforms().containsKey("cameraBackFrameCount"))
				.count() + from);
		assertCounts(paused, -1);
	}

	@Test
	public void aPicturesExposureSaysHowManyPicturesAgoItWas() {
		run("main.frag", EXPOSURES);
		assertExposures(0, 0, 0, 0, -1);
		camera.arrive();
		camera.rows = new float[][]{{1, .5f, 100}};
		frame(16);
		assertExposures(1, .5f, 100, 0, 0);
		frame(16);
		assertExposures(0, 0, 0, 0, -1);

		// Told late, once another picture is there, which waits as well.
		camera.arrive();
		camera.waiting = 1;
		frame(16);
		assertExposures(0, 0, 0, 0, -1);
		camera.arrive();
		camera.waiting = 1;
		camera.rows = new float[][]{{3, .25f, 200}};
		frame(16);
		assertExposures(1, .25f, 200, 1, 2);
		// Two at once.
		camera.arrive();
		camera.waiting = 0;
		camera.rows = new float[][]{{4, .25f, 300}, {5, -1, -1}};
		frame(16);
		assertExposures(2, .25f, 300, 1, 1, -1, -1, 0, 1);
	}

	@Test
	public void afterAPauseTheRowOfThePictureThatStaysIsTold() {
		run("main.frag", EXPOSURES);
		camera.arrive();
		camera.rows = new float[][]{{1, .5f, 100}};
		frame(16);
		engine.setPaused(true);
		engine.drawFrame();
		engine.setPaused(false);
		frame(16);
		assertExposures(1, .5f, 100, 0, 0);
		frame(16);
		assertExposures(0, 0, 0, 0, -1);
	}

	// Its word comes after the picture, which is not drawn before.
	@Test
	public void begunUnderAPauseThePictureHasItsRow() {
		begunUnderAPause(EXPOSURES);
		for (int i = 0; i < 3; ++i) {
			int before = asked;
			frame(16);
			assertTrue(asked > before);
			assertFalse(camera.resting);
		}
		camera.waiting = 0;
		camera.rows = new float[][]{{1, .5f, 100}};
		frame(16);
		assertExposures(1, .5f, 100, 0, 0);
		assertTrue(camera.resting);
	}

	@Test
	public void aCameraThatNeverTellsShowsItsPictureUnderAPause() {
		begunUnderAPause(EXPOSURES);
		for (int i = 0; i < CameraSource.PATIENCE; ++i) {
			assertFalse(camera.resting);
			frame(16);
		}
		assertTrue(camera.resting);
		assertExposures(0, 0, 0, 0, -1);
	}

	@Test
	public void withoutAListAPausedPictureWaitsForNoRow() {
		begunUnderAPause(CAMERA);
		frame(16);
		assertTrue(camera.resting);
		assertCounts(1, -1);
	}

	private void begunUnderAPause(String text) {
		engine.setPaused(true);
		run("main.frag", text);
		camera.arrive();
		camera.waiting = 1;
	}

	@Test
	public void aRefusedCameraHasNoExposures() {
		refused = true;
		run("main.frag", EXPOSURES);
		frame(16);
		assertEquals(-1, count("cameraBackExposureCount"));
		assertEquals(-1, count("cameraFrontExposureCount"));
	}

	@Test
	public void aRefusedCameraIsMinusOne() {
		refused = true;
		run("main.frag", CAMERA);
		frame(1);
		assertCounts(-1, -1);
	}

	@Test
	public void eachFileCountsTheSamplesSinceItWasDrawn() throws Exception {
		play();
		assertEquals(0, count("samplesCount"));
		assertEquals(0, count("heardCount"));
		microphone.await();
		microphone.hear(2);
		frame(100);
		assertEquals(512, count("samplesCount"));
		microphone.hear(1);
		frame(100);
		assertEquals(256, count("samplesCount"));
		frame(100);
		assertEquals(0, count("samplesCount"));
		assertEquals(0, count("heardCount"));
		// The file of one picture a second gets all since its own last.
		int from = device.draws.size();
		for (int i = 0; i < 12; ++i) {
			frame(100);
		}
		assertEquals(768, device.draws.stream().skip(from)
				.filter(draw -> draw.uniforms().containsKey("heardCount"))
				.mapToInt(draw -> (int) draw.uniforms().get("heardCount")[0])
				.sum());
	}

	@Test
	public void theMicrophoneIsMinusOneUntilItIsAllowed() throws Exception {
		microphone.allowed = false;
		play();
		assertEquals(-1, count("samplesCount"));

		microphone.allowed = true;
		engine.onHidden();
		frame(100);
		microphone.await();
		microphone.hear(1);
		frame(100);
		assertEquals(256, count("samplesCount"));
	}

	// The driver dropped it from the pass, so the pass was told none.
	@Test
	public void aCountThatOnlyAProbeReadsGivesNoValue() {
		device.droppedUniform = "microphoneSampleCount";
		device.captured = new float[]{2f, 0f, 0f, 0f,
				Float.intBitsToFloat(256 + 1)};
		engine.setPlan(prepare("main.frag", lines("#version 300 es",
						"precision highp float;", "out vec4 color;",
						"void main() { color = vec4(1.0); }"),
				"main.vert", lines("#version 300 es",
						"#pragma se draw points vertices=1 copies=1 blend=mix",
						"uniform highp sampler2D microphoneSamples;",
						"uniform int microphoneSampleCount;", "void main() {",
						"	float a = float(microphoneSampleCount);",
						"	gl_Position = texelFetch(microphoneSamples, " +
								"ivec2(0), 0);", "}")),
				1f, "main.frag", null);
		frame(100);
		var told = new ArrayList<ValueFacts>();
		engine.askValue(new ValueAsk(path("main.vert"), 5, "	float ",
				"a"), told::add);
		frame(100);
		assertEquals(1, told.size());
		assertEquals(ValueFacts.Status.NONE, told.get(0).status());
	}

	private void play() {
		engine.setPlan(prepare("main.frag", MICROPHONE, "slow.frag", SLOW),
				1f, "main.frag", null);
		engine.drawFrame();
	}

	private void run(String file, String text) {
		engine.setPlan(prepare(file, text), 1f, file, null);
		engine.drawFrame();
	}

	private void frame(int millis) {
		nanos += millis * 1000000L;
		engine.drawFrame();
	}

	private void assertCounts(int back, int front) {
		assertEquals(back, count("cameraBackFrameCount"));
		assertEquals(front, count("cameraFrontFrameCount"));
	}

	private void assertExposures(int count, float... rows) {
		assertEquals(count, count("cameraBackExposureCount"));
		assertEquals(-1, count("cameraFrontExposureCount"));
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var told = device.draws.get(i).uniforms()
					.get("cameraBackExposures[0]");
			if (told != null) {
				assertArrayEquals(rows, Arrays.copyOf(told, rows.length),
						1e-6f);
				return;
			}
		}
		throw new AssertionError();
	}

	// What the last draw that had it was told.
	private int count(String name) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var value = device.draws.get(i).uniforms().get(name);
			if (value != null) {
				return (int) value[0];
			}
		}
		throw new AssertionError(name);
	}

	private final class Camera extends CameraListener {
		private boolean pictured;
		private boolean fresh;
		// Seconds of the stamp, exposure, ISO.
		private float[][] rows = {};
		private int waiting;
		private boolean resting;

		Camera() {
			super(1, CameraSelector.LENS_FACING_BACK, 8, 4, 0,
					RuntimeEnvironment.getApplication());
		}

		void arrive() {
			pictured = true;
			fresh = true;
		}

		@Nullable
		@Override
		public Said takeFailure() {
			return refused ? Said.of(Said.Kind.CAMERA_PERMISSION) : null;
		}

		@Override
		public boolean update() {
			return pictured;
		}

		@Override
		public int takeExposures(boolean last, @NonNull Rows to) {
			for (var row : rows) {
				to.row((long) row[0] * 1000000000L, row[1], row[2]);
			}
			rows = new float[][]{};
			return waiting;
		}

		@Override
		public boolean takeFresh() {
			boolean once = fresh;
			fresh = false;
			return once;
		}

		@Override
		public void register(@NonNull LifecycleOwner owner,
				@NonNull Runnable requestPermission) {
		}

		@Override
		public boolean hasPermission() {
			return !refused;
		}

		@Override
		public boolean getOrientation(@NonNull float[] matrix,
				@NonNull float[] addent) {
			return !refused;
		}

		@Override
		public void setResting(boolean rest) {
			resting = rest;
		}

		@Override
		public void unregister() {
		}
	}

	// Gives a block when asked to.
	private static final class Microphone implements MicInputListener.Opener,
			MicInputListener.Recorder {
		private final Semaphore blocks = new Semaphore(0);
		private final Semaphore reading = new Semaphore(0);
		volatile boolean allowed = true;

		// Until the reader waits for a block: the ones before are appended.
		void await() throws InterruptedException {
			reading.acquire();
		}

		void hear(int count) throws InterruptedException {
			for (int i = 0; i < count; ++i) {
				blocks.release();
				await();
			}
		}

		@Override
		public boolean allowed() {
			return allowed;
		}

		@Override
		public MicInputListener.Recorder open() {
			return this;
		}

		@Override
		public int rate() {
			return 48000;
		}

		@Override
		public int window() {
			return 1792;
		}

		@Override
		public int read(@NonNull short[] block, int count) {
			reading.release();
			blocks.acquireUninterruptibly();
			return count;
		}

		@Override
		public void stop() {
		}
	}

	private final class Host implements EngineHost {
		@NonNull
		@Override
		public Context context() {
			return RuntimeEnvironment.getApplication();
		}

		@NonNull
		@Override
		public CameraListener camera(int textureId, int facing, int width,
				int height, int deviceRotation) {
			camera = new Camera();
			return camera;
		}

		@NonNull
		@Override
		public MicInputListener.Opener microphone() {
			return microphone;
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
			return () -> {
				throw new UnsupportedOperationException();
			};
		}

		@Override
		public long nanoTime() {
			return nanos;
		}

		@Override
		public int soundRate() {
			return 48000;
		}
	}
}
