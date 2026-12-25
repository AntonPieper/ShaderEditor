package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;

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
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.hardware.CameraListener;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.service.NotificationService;

// Which of camera and microphone a paused engine keeps open.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class PausedSourcesTest {
	private static final String CAMERA = lines(
			"#extension GL_OES_EGL_image_external : require",
			"uniform samplerExternalOES cameraBack;",
			"void main() { gl_FragColor = texture2D(cameraBack, vec2(0.0)); }");
	private static final String BOTH = lines(
			"#extension GL_OES_EGL_image_external : require",
			"uniform samplerExternalOES cameraBack;",
			"uniform float micAmplitude;",
			"void main() { gl_FragColor = texture2D(cameraBack, vec2(0.0)) *",
			"		micAmplitude; }");

	private static final String COUNTED = lines(
			"#extension GL_OES_EGL_image_external : require",
			"uniform samplerExternalOES cameraBack;",
			"uniform int frame;",
			"void main() { gl_FragColor = texture2D(cameraBack, vec2(0.0)) *",
			"		float(frame); }");

	private final List<Camera> cameras = new ArrayList<>();
	// False for no permission, or no such camera.
	private boolean answers = true;
	private final Microphone microphone = new Microphone();
	private final FakeGlDevice device = new FakeGlDevice();
	private ShaderEngine engine = new ShaderEngine(new Host(), device);

	@Before
	public void show() {
		start();
	}

	@Test
	public void aPauseClosesTheCameraAndPlayOpensItAgain() {
		run(CAMERA);
		assertEquals(1, open());
		for (int i = 0; i < 2; ++i) {
			pause(true);
			assertEquals(0, open());
		}
		// It gave a frame, which the texture holds: a Step draws it.
		int from = device.draws.size();
		engine.step();
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
		assertEquals(0, open());
		pause(false);
		assertEquals(1, open());
		// The same one, so nothing is asked anew.
		assertEquals(1, cameras.size());
	}

	@Test
	public void aShaderThatStartsUnderAPauseHearsNothingUntilPlay()
			throws InterruptedException {
		run(lines("void main() { gl_FragColor = vec4(1.0); }"));
		pause(true);
		run(BOTH);
		// The camera only until it gave a picture.
		cameras.get(0).arrive();
		engine.drawFrame();
		assertEquals(0, open());
		assertEquals(0, microphone.opened);
		pause(false);
		assertEquals(1, open());
		microphone.awaitRead();
		assertEquals(1, microphone.opened);
	}

	@Test
	public void aContextLostUnderAPauseWithoutAKeptPictureOpensForOne() {
		run(CAMERA);
		pause(true);
		engine.onHidden();
		start();
		engine.drawFrame();
		assertEquals(1, open());
		cameras.get(cameras.size() - 1).arrive();
		engine.drawFrame();
		assertEquals(0, open());
		pause(false);
		assertEquals(1, open());
	}

	// Leaving the app under a pause and coming back: the camera's texture
	// is new and empty, so the picture itself is kept.
	@Test
	public void aPausedCameraPictureComesBackWithoutTheCamera() {
		run(CAMERA);
		pause(true);
		int output = device.draws.stream()
				.filter(draw -> draw.framebuffer() != 0)
				.reduce((first, last) -> last).get().target();
		var pixels = new float[8 * 4 * 4];
		for (int i = 0; i < pixels.length; ++i) {
			pixels[i] = i % 2;
		}
		device.texels.put(output, pixels);

		engine.keepState();
		engine.onHidden();
		start();
		int from = device.draws.size();
		engine.drawFrame();

		// Only shown, not drawn from the empty camera.
		assertEquals(from + 1, device.draws.size());
		var shown = device.draws.get(from);
		assertEquals(0, shown.framebuffer());
		assertArrayEquals(pixels, device.texels.get(
				shown.units().values().iterator().next()), 0f);
		assertEquals(0, open());
		// The camera gave the new context nothing: a Step would be black.
		engine.step();
		engine.drawFrame();
		assertEquals(0, cameraDraws(from));
		pause(false);
		assertEquals(1, open());
	}

	// A turn makes another engine, of another shape. The camera's picture
	// is stretched into it, without the camera.
	@Test
	public void aPausedCameraPictureFitsTheTurnedScreen() {
		run(CAMERA);
		pause(true);
		int output = device.draws.stream()
				.filter(draw -> draw.framebuffer() != 0)
				.reduce((first, last) -> last).get().target();
		var pixels = new float[8 * 4 * 4];
		for (int i = 0; i < pixels.length; ++i) {
			pixels[i] = i % 2;
		}
		device.texels.put(output, pixels);
		engine.keepState();
		engine.onHidden();
		var drawn = engine.drawn("main.frag");

		engine = new ShaderEngine(new Host(), device);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(4, 8);
		engine.setPaused(true);
		int from = device.draws.size();
		engine.setPlan(prepare("main.frag", CAMERA), 1f, "main.frag", drawn);
		engine.drawFrame();

		assertEquals(0, cameraDraws(from));
		assertTrue(device.draws.stream().skip(from).anyMatch(draw ->
				draw.framebuffer() != 0 && draw.units().values().stream()
						.anyMatch(texture -> Arrays.equals(pixels,
								device.texels.get(texture)))));
		assertEquals(0, open());
	}

	// A saved state of another size is refused under a pause as playing:
	// only what was kept over a turn is stretched.
	@Test
	public void aPausedCameraShaderRefusesAStateOfAnotherSize()
			throws StateRefused {
		var shader = beside("");
		var state = pausedState(shader);

		turn(shader);

		assertNotNull(startFrom(state));
	}

	// It holds no camera picture, and the camera is closed.
	@Test
	public void aStateOpenedAfterATurnKeepsTheCameraPicture()
			throws StateRefused {
		var shader = beside("#pragma se pass size=2x2");
		var state = pausedState(shader);
		turn(shader);
		int shown = device.draws.get(device.draws.size() - 1).units()
				.values().iterator().next();
		var pixels = new float[4 * 8 * 4];
		for (int i = 0; i < pixels.length; ++i) {
			pixels[i] = i % 2;
		}
		device.texels.put(shown, pixels);
		int from = device.draws.size();
		int reads = device.reads;

		assertNull(startFrom(state));

		// Only the camera's pass is read, not the simulation beside it.
		assertEquals(reads + 1, device.reads);
		assertEquals(0, cameraDraws(from));
		assertArrayEquals(pixels, device.texels.get(device.draws.get(
						device.draws.size() - 1).units().values().iterator()
				.next()), 0f);
		assertEquals(0, open());
	}

	// The camera plays black, and no picture was put back: Step steps.
	@Test
	public void aPausedShaderWithoutACameraSteps() {
		answers = false;
		run(CAMERA);
		pause(true);
		int from = device.draws.size();
		engine.step();
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
	}

	@Test
	public void aCameraShaderEditedUnderAPauseSteps() {
		run(CAMERA);
		pause(true);
		run(CAMERA + "\n");
		cameras.get(cameras.size() - 1).arrive();
		engine.drawFrame();
		int from = device.draws.size();
		engine.step();
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
	}

	// No camera; paused, a tuning panel opens: its build goes on.
	@Test
	public void stepWithoutACameraWhileTuning() {
		answers = false;
		run(CAMERA);
		pause(true);
		engine.continuePlan(prepare("main.frag",
				CAMERA.replace("vec2(0.0)", "vec2(0.5)")), 1f, "main.frag",
				List.of(), null);
		engine.drawFrame();
		int from = device.draws.size();
		engine.step();
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
	}

	// No camera; paused, Home and back.
	@Test
	public void stepWithoutACameraAfterHome() {
		answers = false;
		run(CAMERA);
		pause(true);
		engine.keepState();
		engine.onHidden();
		start();
		engine.drawFrame();
		int from = device.draws.size();
		engine.step();
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
	}

	// What never came from a camera still waits for the second size.
	@Test
	public void aSizeInTwoStepsKeepsASimulationWithoutACamera() {
		answers = false;
		engine.setPlan(beside(""), 1f, "main.frag", null);
		engine.drawFrame();
		engine.drawFrame();
		pause(true);
		engine.keepState();
		engine.onHidden();
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 3);
		engine.drawFrame();
		engine.onSurfaceChanged(8, 4);
		int reads = device.draws.size();
		engine.drawFrame();
		assertEquals(0, cameraDraws(reads));
	}

	// Back in the app, the screen's size arrives in two steps.
	@Test
	public void aSizeInTwoStepsKeepsTheCameraPicture() {
		engine.setPlan(beside(""), 1f, "main.frag", null);
		engine.drawFrame();
		engine.drawFrame();
		pause(true);
		engine.keepState();
		engine.onHidden();
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 3);
		engine.drawFrame();
		engine.onSurfaceChanged(8, 4);
		int from = device.draws.size();
		engine.drawFrame();
		assertEquals(0, cameraDraws(from));
		engine.step();
		engine.drawFrame();
		assertEquals(0, cameraDraws(from));
		pause(false);
		assertEquals(1, cameraDraws(from));
		assertEquals(1, open());
	}

	// Home and back while it plays, the context kept: the camera is closed
	// meanwhile, and until it is open again the picture it gave last shows.
	@Test
	public void outOfSightTheCameraIsClosedAndItsPictureStays() {
		run(CAMERA);
		cameras.get(0).arrive();
		engine.drawFrame();
		for (int i = 0; i < 2; ++i) {
			engine.keepState();
			engine.onHidden();
			assertEquals(0, open());
			engine.onSurfaceChanged(8, 4);
			assertEquals(0, open());
			int from = device.draws.size();
			engine.drawFrame();
			assertEquals(1, open());
			assertEquals(1, cameraDraws(from));
		}
		// The same one: its texture and its numbers stay.
		assertEquals(1, cameras.size());
		// Another size is another camera picture.
		engine.onHidden();
		engine.onSurfaceChanged(4, 8);
		engine.drawFrame();
		assertEquals(2, cameras.size());
		assertEquals(1, open());
	}

	// The permissions are given in the settings, or for a wallpaper in the
	// app: what was said of them goes, and the microphone is heard.
	@Test
	public void whatWasAllowedOutOfSightWorksInSight()
			throws InterruptedException {
		var told = listen();
		microphone.allowed = false;
		run(lines("uniform float micAmplitude;",
				"uniform int notificationCount;",
				"void main() { gl_FragColor = vec4(micAmplitude +",
				"		float(notificationCount)); }"));
		assertEquals(2, told.get(told.size() - 1).size());
		// Nothing was allowed: it is told as before.
		home();
		assertEquals(2, told.get(told.size() - 1).size());
		assertEquals(0, microphone.opened);
		engine.onHidden();
		microphone.allowed = true;
		microphone.asksUntilEnd = 1;
		var before = Thread.getAllStackTraces().keySet();
		var context = RuntimeEnvironment.getApplication();
		Settings.Secure.putString(context.getContentResolver(),
				"enabled_notification_listeners", new ComponentName(context,
						NotificationService.class).flattenToString());
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
		microphone.awaitRead();
		// Every reading that was started has ended, so it is counted.
		for (var thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("microphone") &&
					!before.contains(thread)) {
				thread.join();
			}
		}
		assertEquals(1, microphone.opened);
		assertEquals(List.of(), told.get(told.size() - 1));
	}

	// Under a pause the camera opens for the picture it could not give.
	@Test
	public void aCameraAllowedOutOfSightGivesAPausedPicture() {
		var told = listen();
		run(CAMERA);
		cameras.get(0).fail();
		engine.drawFrame();
		pause(true);
		home();
		assertEquals(0, open());
		shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.CAMERA);
		home();
		assertEquals(1, open());
		cameras.get(0).opens();
		cameras.get(0).arrive();
		int from = device.draws.size();
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
		assertEquals(0, open());
		assertEquals(1, cameras.size());
		assertEquals(List.of(), told.get(told.size() - 1));
	}

	private void home() {
		engine.keepState();
		engine.onHidden();
		engine.onSurfaceChanged(8, 4);
		engine.drawFrame();
	}

	@Test
	public void aPausedCameraStaysClosedOverHome() {
		run(CAMERA);
		cameras.get(0).arrive();
		engine.drawFrame();
		pause(true);
		engine.keepState();
		engine.onHidden();
		engine.onSurfaceChanged(8, 4);
		int from = device.draws.size();
		engine.drawFrame();
		assertEquals(0, open());
		assertEquals(0, cameraDraws(from));
		assertEquals(from + 1, device.draws.size());
		pause(false);
		assertEquals(1, open());
	}

	// The screen between them drew nothing.
	@Test
	public void twoQuickTurnsKeepThePicture() {
		run(CAMERA);
		pause(true);
		engine.keepState();
		engine.onHidden();
		var drawn = engine.drawn("main.frag");
		engine = new ShaderEngine(new Host(), device);
		engine.setPaused(true);
		engine.setPlan(prepare("main.frag", CAMERA), 1f, "main.frag", drawn);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(4, 8);
		engine.keepState();
		engine.onHidden();
		assertNotNull(engine.drawn("main.frag"));
	}

	// Restart would draw from the closed camera's empty texture: the last
	// picture stands, and the shader starts again with Play.
	@Test
	public void aRestartUnderAPauseKeepsTheCameraPictureUntilPlay() {
		run(COUNTED);
		engine.drawFrame();
		pause(true);
		int from = device.draws.size();
		engine.restart();
		engine.drawFrame();
		assertEquals(0, cameraDraws(from));
		assertEquals(0, open());
		pause(false);
		assertEquals(1, cameraDraws(from));
		assertEquals(0, lastFrame());
		engine.drawFrame();
		assertEquals(1, lastFrame());
	}

	@Test
	public void aRestartUnderAPauseKeepsTheCameraPictureOverHome() {
		run(COUNTED);
		engine.drawFrame();
		pause(true);
		engine.restart();
		engine.drawFrame();

		engine.keepState();
		engine.onHidden();
		start();
		int from = device.draws.size();
		engine.drawFrame();
		assertEquals(0, cameraDraws(from));
		pause(false);
		assertEquals(0, lastFrame());
	}

	@Test
	public void aRestartUnderAPauseKeepsTheCameraPictureOverATurn() {
		var shader = prepare("main.frag", COUNTED);
		engine.setPlan(shader, 1f, "main.frag", null);
		engine.drawFrame();
		engine.drawFrame();
		pause(true);
		engine.restart();
		engine.drawFrame();

		int from = device.draws.size();
		turn(shader);
		assertEquals(0, cameraDraws(from));
		pause(false);
		assertEquals(0, lastFrame());
	}

	// A Step would draw the old run from the closed camera.
	@Test
	public void aStepWhileARestartWaitsDrawsNothing() {
		run(COUNTED);
		engine.drawFrame();
		pause(true);
		engine.restart();
		engine.drawFrame();
		int from = device.draws.size();
		engine.step();
		engine.drawFrame();
		assertEquals(0, cameraDraws(from));
		pause(false);
		assertEquals(0, lastFrame());
	}

	// Its picture is from no camera: it starts again at once, as any.
	@Test
	public void aRestartWithoutACameraDrawsAtOnce() {
		answers = false;
		run(COUNTED);
		engine.drawFrame();
		pause(true);
		int from = device.draws.size();
		engine.restart();
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
		assertEquals(0, lastFrame());
	}

	// What is opened is newer than the Restart that still waits.
	@Test
	public void aStateOpenedAfterARestartStaysWithPlay() throws StateRefused {
		var shader = prepare("main.frag", lines(
						"#extension GL_OES_EGL_image_external : require",
						"uniform samplerExternalOES cameraBack;",
						"uniform sampler2D backbuffer;",
						"uniform int frame;",
						"void main() { gl_FragColor = texture2D(cameraBack, " +
								"vec2(0.0)) + texture2D(backbuffer, " +
								"vec2(0.0)) * float(frame); }"));
		engine.setPlan(shader, 1f, "main.frag", null);
		engine.drawFrame();
		engine.drawFrame();
		pause(true);
		var state = Objects.requireNonNull(engine.state());
		engine.restart();
		engine.drawFrame();
		assertNull(startFrom(state));
		pause(false);
		assertEquals(2, lastFrame());
	}

	private int lastFrame() {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var frame = device.draws.get(i).uniforms().get("frame");
			if (frame != null) {
				return (int) frame[0];
			}
		}
		throw new AssertionError("No frame was drawn");
	}

	// A camera beside a simulation, which alone has a past.
	private static Preparation beside(String size) {
		return prepare("main.frag", lines(
						"#extension GL_OES_EGL_image_external : require",
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;",
						"uniform samplerExternalOES cameraBack;",
						"void main() { gl_FragColor = texture2D(cameraBack, " +
								"vec2(0.0)) + texture2D(sim, vec2(0.0)); }"),
				"sim.frag", lines(size, "#pragma se input self frame=previous",
						"uniform sampler2D self;",
						"void main() { gl_FragColor = texture2D(self, " +
								"vec2(0.0)); }"));
	}

	private ShaderState pausedState(Preparation shader) throws StateRefused {
		engine.setPlan(shader, 1f, "main.frag", null);
		engine.drawFrame();
		pause(true);
		return Objects.requireNonNull(engine.state());
	}

	private void turn(Preparation shader) {
		engine.keepState();
		engine.onHidden();
		var drawn = engine.drawn("main.frag");
		engine = new ShaderEngine(new Host(), device);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(4, 8);
		engine.setPaused(true);
		engine.setPlan(shader, 1f, "main.frag", drawn);
		engine.drawFrame();
	}

	@Nullable
	private StateRefused startFrom(ShaderState state) {
		var answered = new ArrayList<StateRefused>();
		engine.startFrom(state, answered::add);
		engine.drawFrame();
		assertEquals(1, answered.size());
		return answered.get(0);
	}

	// Draws of the shader itself, which reads the camera.
	private long cameraDraws(int from) {
		return device.draws.stream().skip(from).filter(draw -> {
			var program = device.programs.get(draw.program());
			return program != null &&
					program.getTextureUnit("cameraBack") > -1;
		}).count();
	}

	// Such as a wallpaper set while battery saver is on.
	@Test
	public void aStandingStartKeepsTheCameraUntilItsFirstPictureIsDrawn() {
		stand(true);
		run(CAMERA);
		assertEquals(1, open());
		engine.drawFrame();
		assertEquals(1, open());
		int asked = frames;
		cameras.get(0).arrive();
		assertEquals(asked + 1, frames);
		engine.drawFrame();
		assertEquals(0, open());
	}

	// A wallpaper on battery saver draws on demand.
	@Test
	public void aStandingPictureClosesTheCameraAndOpensNone() {
		run(CAMERA);
		cameras.get(0).arrive();
		engine.drawFrame();
		stand(true);
		assertEquals(0, open());
		stand(false);
		assertEquals(1, open());
		stand(true);
		// Another build, whose texture is empty.
		run(BOTH);
		cameras.get(cameras.size() - 1).arrive();
		engine.drawFrame();
		assertEquals(0, open());
		stand(false);
		assertEquals(1, open());
	}

	// The picture stands, it is not gone: the one before stays until the
	// camera gave a frame, which is drawn once.
	@Test
	public void aCameraShaderStartedUnderAPauseIsDrawnOnce() {
		run(lines("void main() { gl_FragColor = vec4(1.0); }"));
		pause(true);
		int before = shown();
		int from = device.draws.size();

		run(lines(
				"#extension GL_OES_EGL_image_external : require",
				"uniform samplerExternalOES cameraBack;",
				"uniform vec2 cameraAddent;",
				"void main() { gl_FragColor = texture2D(cameraBack, " +
						"cameraAddent); }"));

		assertEquals(1, open());
		assertEquals(0, cameraDraws(from));
		assertEquals(before, shown());
		int asked = frames;
		cameras.get(0).arrive();
		assertTrue(frames > asked);
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
		// With the camera's numbers, though it has stopped again.
		assertTrue(device.draws.stream().skip(from).anyMatch(
				draw -> draw.uniforms().containsKey("cameraAddent") &&
						draw.uniforms().get("cameraAddent")[0] == 0.5f));
		assertEquals(0, open());
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
	}

	// Its thumbnail is of the frame the camera is in, not of the one before.
	@Test
	public void itsThumbnailWaitsForTheCamera() {
		pause(true);
		var answers = new ArrayList<byte[]>();
		engine.setPlan(prepare("main.frag", CAMERA), 1f, "main.frag", null);
		engine.requestThumbnail(answers::add);
		engine.drawFrame();
		engine.drawFrame();
		assertEquals(0, answers.size());
		cameras.get(0).arrive();
		engine.drawFrame();
		engine.drawFrame();
		assertEquals(1, answers.size());
	}

	// No permission: nothing to wait for, so it is drawn as it is.
	@Test
	public void aCameraThatFailsUnderAPauseIsNotWaitedFor() {
		answers = false;
		pause(true);
		int from = device.draws.size();
		run(CAMERA);
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
	}

	// A camera that cannot be had may say so late.
	@Test
	public void aCameraThatFailsLateIsDrawnThen() {
		pause(true);
		var thumbnails = new ArrayList<byte[]>();
		int from = device.draws.size();
		engine.setPlan(prepare("main.frag", CAMERA), 1f, "main.frag", null);
		engine.requestThumbnail(thumbnails::add);
		engine.drawFrame();
		engine.step();
		engine.drawFrame();
		assertEquals(0, cameraDraws(from));
		assertEquals(0, thumbnails.size());

		answers = false;
		cameras.get(0).onPicture.run();
		engine.drawFrame();
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
		assertEquals(1, thumbnails.size());
		engine.step();
		engine.drawFrame();
		assertEquals(2, cameraDraws(from));
	}

	// Tuned values wait for Play: a new frame of the camera would replace
	// the picture the person paused on.
	@Test
	public void tuningUnderAPauseKeepsTheCameraPicture() {
		run(CAMERA);
		cameras.get(0).arrive();
		engine.drawFrame();
		pause(true);
		int from = device.draws.size();
		for (int i = 1; i < 3; ++i) {
			engine.continuePlan(prepare("main.frag",
					CAMERA.replace("vec2(0.0)", "vec2(0." + i + ")")), 1f,
					"main.frag", List.of(), null);
			engine.drawFrame();
		}
		assertEquals(0, open());
		assertEquals(0, cameraDraws(from));
	}

	// CameraX goes on trying, but the picture stands: it is not waited for.
	@Test
	public void anErrorUnderAPauseEndsTheWaitAndClosesTheCamera() {
		var told = listen();
		pause(true);
		int from = device.draws.size();
		run(CAMERA);
		cameras.get(0).fail();
		engine.drawFrame();
		assertEquals(0, open());
		assertEquals(1, cameraDraws(from));
		assertEquals(1, told.get(told.size() - 1).size());
		engine.drawFrame();
		assertEquals(1, cameraDraws(from));
		// Play takes it again, and it may open this time.
		pause(false);
		assertEquals(1, open());
		cameras.get(0).opens();
		engine.drawFrame();
		assertEquals(0, told.get(told.size() - 1).size());
	}

	@Test
	public void aWarningIsTakenBackOnceTheCameraIsOpen() {
		var told = listen();
		run(CAMERA);
		cameras.get(0).arrive();
		engine.drawFrame();
		cameras.get(0).fail();
		engine.drawFrame();
		engine.drawFrame();
		assertEquals(1, told.get(told.size() - 1).size());
		cameras.get(0).opens();
		engine.drawFrame();
		assertEquals(0, told.get(told.size() - 1).size());
	}

	// What was told of the shader, each time anew.
	private List<List<ProjectDiagnostic>> listen() {
		var told = new ArrayList<List<ProjectDiagnostic>>();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(@NonNull List<ProjectDiagnostic> all) {
				told.add(all);
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		return told;
	}

	private int shown() {
		return device.draws.stream()
				.filter(draw -> draw.framebuffer() == 0)
				.reduce((first, last) -> last).get().units().values()
				.iterator().next();
	}

	private int frames;

	private void stand(boolean stands) {
		engine.setStands(stands);
		engine.drawFrame();
	}

	private void start() {
		engine.setRenderRequester(() -> ++frames);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	private void run(String text) {
		engine.setPlan(prepare("main.frag", text), 1f, "main.frag", null);
		engine.drawFrame();
	}

	private void pause(boolean paused) {
		engine.setPaused(paused);
		engine.drawFrame();
	}

	private long open() {
		return cameras.stream()
				.filter(camera -> camera.registered && !camera.resting)
				.count();
	}

	private final class Camera extends CameraListener {
		boolean registered;
		boolean resting;
		private boolean pictured;
		private Runnable onPicture;

		void arrive() {
			pictured = true;
			onPicture.run();
		}

		private boolean failed;
		private boolean opened;

		void fail() {
			failed = true;
			onPicture.run();
		}

		void opens() {
			opened = true;
			onPicture.run();
		}

		@Nullable
		@Override
		public Said takeFailure() {
			boolean once = failed;
			failed = false;
			return once || !answers ? Said.of(Said.Kind.CAMERA_ASK) : null;
		}

		@Override
		public boolean takeOpened() {
			boolean once = opened;
			opened = false;
			return once;
		}

		@Override
		public void setOnPicture(@NonNull Runnable onPicture) {
			this.onPicture = onPicture;
		}

		@Override
		public boolean update() {
			return pictured;
		}

		Camera() {
			super(1, CameraSelector.LENS_FACING_BACK, 8, 4, 0,
					RuntimeEnvironment.getApplication());
		}

		@Override
		public void register(@NonNull LifecycleOwner owner,
				@NonNull Runnable requestPermission) {
			registered = true;
		}

		@Override
		public boolean getOrientation(@NonNull float[] matrix,
				@NonNull float[] addent) {
			if (!registered || resting || !answers) {
				return false;
			}
			addent[0] = 0.5f;
			return true;
		}

		@Override
		public void setResting(boolean rest) {
			resting = rest;
		}

		@Override
		public void unregister() {
			registered = false;
		}
	}

	private static final class Microphone implements MicInputListener.Opener,
			MicInputListener.Recorder {
		private final Semaphore reading = new Semaphore(0);
		volatile int opened;

		void awaitRead() throws InterruptedException {
			assertTrue(reading.tryAcquire(10, TimeUnit.SECONDS));
		}

		private final Semaphore stopped = new Semaphore(0);
		boolean allowed = true;
		// How often it is asked before it waits for a reading to end, so
		// that what starts one where none runs starts a second.
		int asksUntilEnd = Integer.MAX_VALUE;

		@Override
		public boolean allowed() {
			if (allowed && --asksUntilEnd < 0) {
				stopped.acquireUninterruptibly();
				asksUntilEnd = Integer.MAX_VALUE;
			}
			return allowed;
		}

		@Nullable
		@Override
		public MicInputListener.Recorder open() {
			++opened;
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

		// A device that has nothing more to say.
		@Override
		public int read(@NonNull short[] block, int count) {
			reading.release();
			return -1;
		}

		@Override
		public void stop() {
			stopped.release();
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
			var camera = new Camera();
			cameras.add(camera);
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
		public int soundRate() {
			return 48000;
		}
	}
}
