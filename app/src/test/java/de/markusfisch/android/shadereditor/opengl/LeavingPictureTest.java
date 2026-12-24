package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.opengl.GLSurfaceView;
import android.os.Looper;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowGLSurfaceView;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.NavigationDrawer;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// A simulation left before its thumbnail was due keeps the frame it was
// left at, however it is left.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = LeavingPictureTest.EventsRun.class)
public class LeavingPictureTest {
	// The test is the GL thread: Robolectric's never has a context.
	@Implements(GLSurfaceView.class)
	public static class EventsRun extends ShadowGLSurfaceView {
		@Implementation
		protected void queueEvent(Runnable event) {
			event.run();
		}
	}

	private static final ProjectPath TRAIL = ProjectPath.of("trail.frag");

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private Projects projects;
	private ShaderEngine engine;
	private Object library;

	// Runs what the queues post until done.
	private static void until(BooleanSupplier done) {
		var main = (ShadowPausedLooper) Shadows.shadowOf(
				Looper.getMainLooper());
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			main.poll(0);
		}
	}

	@Before
	public void start() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		projects = new Projects(screen.get());
		until(() -> projects.libraryKey() != null);
		library = ReflectionHelpers.getField(screen.get(), "screen");
		ShaderView view = screen.get().findViewById(R.id.preview);
		engine = new ShaderEngine(ReflectionHelpers.getField(view.getEngine(),
				"host"), new FakeGlDevice());
		ReflectionHelpers.setField(view, "engine", engine);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	// Opens a simulation as a tap on it does, and draws its first frames.
	private void open() {
		boolean[] written = {false};
		projects.change(projects.libraryKey(), store -> {
			store.write(TRAIL, String.join("\n",
					"uniform sampler2D backbuffer;",
					"void main() {",
					"	gl_FragColor = texture2D(backbuffer, vec2(0.0));",
					"}").getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until(() -> written[0]);
		NavigationDrawer.Host host = ReflectionHelpers.getField(
				(Object) ReflectionHelpers.getField(library, "drawer"),
				"host");
		host.onOpenFile(projects.libraryKey(), TRAIL, false, null, null);
		until(() -> {
			engine.drawFrame();
			return engine.passes().toString().contains(TRAIL.toString());
		});
	}

	private int waiting() {
		return ReflectionHelpers.<List<?>>getField(ReflectionHelpers.getField(
				engine, "thumbnails"), "requests").size();
	}

	private void assertPictured() throws Exception {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
				"QUEUE").submit(() -> {
		}).get();
		assertNotNull(projects.previews(projects.libraryKey()).get(TRAIL));
	}

	@Test
	public void homeKeepsTheFrame() throws Exception {
		open();
		until(() -> waiting() == 1);
		screen.pause().stop();
		assertPictured();
	}

	// Whether it has a picture is read from storage, which may take longer
	// than the shader is looked at.
	@Test
	public void homeBeforeStorageAnsweredKeepsTheFrame() throws Exception {
		var answers = new CountDownLatch(1);
		ExecutorService reading = ReflectionHelpers.getField(
				(Object) ReflectionHelpers.getField(library, "looks"),
				"reading");
		reading.execute(() -> {
			try {
				answers.await();
			} catch (InterruptedException e) {
				// The screen goes.
			}
		});
		open();
		assertEquals(0, waiting());
		screen.pause().stop();
		answers.countDown();
		assertPictured();
		// Nor is it asked for again.
		Screens.finish(reading);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertEquals(0, waiting());
	}

	// A turn ends the screen before its main thread does anything else.
	@Test
	public void aTurnKeepsTheFrame() throws Exception {
		open();
		until(() -> waiting() == 1);
		screen.pause().stop().destroy();
		assertPictured();
	}
}
