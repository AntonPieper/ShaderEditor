package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static org.junit.Assert.assertEquals;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// An example that hears sound keeps the picture that came with it, taken
// with music: run here it likely hears none.
@RunWith(RobolectricTestRunner.class)
public class ExampleSoundPictureTest extends StateFixture {
	@Rule
	public final Screens screens = new Screens();

	private final Projects projects =
			new Projects(RuntimeEnvironment.getApplication());
	private String key;

	@Before
	public void forget() {
		ReflectionHelpers.setStaticField(ReflectionHelpers.loadClass(
				getClass().getClassLoader(), "de.markusfisch.android." +
				"shadereditor.activity.managers.ExamplePictures"), "filled",
				null);
	}

	@Test
	public void aRunInSilenceKeepsThePictureWithMusic() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		var view = find(screen.get().getWindow().getDecorView(),
				ShaderView.class);
		// The view's own host, which has a context to record with.
		Object host = ReflectionHelpers.getField(ReflectionHelpers
				.getField(view, "engine"), "host");
		engine = new ShaderEngine((EngineHost) host, device);
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		ReflectionHelpers.setField(ShaderView.class, view, "engine", engine);
		projects.examples("Explore", made -> key = made);
		ProjectPath heard = path("Touch & tilt/Tunnel/main.frag");
		ProjectPath other = path("Patterns/Swirl/main.frag");
		Screens.until("the bundled pictures", () -> key != null &&
				picture(heard) != null && picture(other) != null);
		Object files = ReflectionHelpers.getField(ReflectionHelpers
				.getField(screen.get(), "screen"), "files");

		open(files, heard);
		drawUntil("the example is drawn", () -> !device.draws.isEmpty());
		// More than a picture with a past waits for.
		int[] frames = {0};
		drawUntil("its frames", () -> ++frames[0] > 200);
		// What was asked of the store before is done once a later run's
		// picture is kept: that of any other example is replaced.
		open(files, other);
		drawUntil("the other's picture", () -> !Previews.NOT_CAPTURED
				.equals(picture(other).revision()));

		assertEquals(Previews.NOT_CAPTURED, picture(heard).revision());
	}

	private void open(Object files, ProjectPath file) {
		ReflectionHelpers.callInstanceMethod(files, "open",
				ClassParameter.from(String.class, key),
				ClassParameter.from(ProjectPath.class, file),
				ClassParameter.from(boolean.class, false));
	}

	// The engine draws on the main thread, one frame after the other.
	private void drawUntil(String what, BooleanSupplier done) {
		var main = new Handler(Looper.getMainLooper());
		Screens.until(what, () -> {
			engine.drawFrame();
			if (done.getAsBoolean()) {
				return true;
			}
			main.post(() -> {
			});
			return false;
		});
	}

	private Previews.Picture picture(ProjectPath file) {
		var previews = projects.previews(key);
		return previews != null ? previews.get(file) : null;
	}
	private static <T extends View> T find(View view, Class<T> type) {
		if (type.isInstance(view)) {
			return type.cast(view);
		}
		for (int i = 0; view instanceof ViewGroup group &&
				i < group.getChildCount(); ++i) {
			T found = find(group.getChildAt(i), type);
			if (found != null) {
				return found;
			}
		}
		return null;
	}
}
