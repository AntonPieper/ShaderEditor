package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// Home with Adjust open: the picture of the tuned shader is asked for as the
// screen stops, and the run of the return drops it before anything drew. It
// stays owed, so that run asks again.
@RunWith(RobolectricTestRunner.class)
public class HomeKeepsTileOwedTest {
	private static final byte[] BEFORE = {1};
	private static final byte[] AFTER = {2};

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void theRunOfTheReturnAsksForTheTunedPicture() throws IOException {
		world.write("C/main.frag", "#pragma se control min=0 max=1\n" +
				"const float SIZE = 0.5;\n" +
				"void main() { gl_FragColor = vec4(SIZE); }\n");
		world.start("C/main.frag");
		Object looks = StateWorld.field(world.library(), "looks");
		world.until(() -> decided(looks) && !adjusting().controls().isEmpty());
		Projects projects = StateWorld.field(looks, "projects");
		String key = world.file().getProject().id();
		// The first run gets its picture.
		for (Asked asked : asked()) {
			asked.answer(BEFORE);
		}
		world.until(() -> picture(projects, key) != null);

		world.activity().findViewById(R.id.bar_adjust).performClick();
		world.work();
		adjusting().choose(adjusting().controls().get(0), Control.Value.of(.9));
		world.work();
		world.leave();
		world.work();
		world.comeBack();
		world.work();
		world.until(() -> decided(looks));

		// What the engine does: the older requests are dropped, the one of
		// what runs is answered.
		int newest = engine().requested();
		List<Asked> now = new ArrayList<>();
		for (Asked asked : asked()) {
			if (asked.revision == newest) {
				now.add(asked);
			} else {
				asked.answer(null);
			}
		}
		assertTrue("the run of the return asks", !now.isEmpty());
		for (Asked asked : now) {
			asked.answer(AFTER);
		}
		world.until(() -> picture(projects, key)[0] == AFTER[0]);
		assertArrayEquals(AFTER, picture(projects, key));
	}

	// A turn makes the screen again with Adjust open: the picture stays owed,
	// so closing the panel there asks for it.
	@Test
	public void aTurnWithAdjustOpenKeepsThePictureOwed() throws IOException {
		world.write("C/main.frag", "#pragma se control min=0 max=1\n" +
				"const float SIZE = 0.5;\n" +
				"void main() { gl_FragColor = vec4(SIZE); }\n");
		world.start("C/main.frag");
		Object looks = StateWorld.field(world.library(), "looks");
		world.until(() -> decided(looks) && !adjusting().controls().isEmpty());
		Projects projects = StateWorld.field(looks, "projects");
		String key = world.file().getProject().id();
		for (Asked asked : asked()) {
			asked.answer(BEFORE);
		}
		world.until(() -> picture(projects, key) != null);

		world.activity().findViewById(R.id.bar_adjust).performClick();
		world.work();
		adjusting().choose(adjusting().controls().get(0), Control.Value.of(.9));
		world.work();
		world.turn();
		world.until(() -> world.file() != null);
		Object now = StateWorld.field(world.library(), "looks");
		world.until(() -> decided(now) && !adjusting().controls().isEmpty());
		world.work();
		// The requests before the turn are gone with their screen.
		asked();
		if (adjusting().isOpen()) {
			world.activity().findViewById(R.id.bar_adjust).performClick();
			world.work();
		}

		// The build that puts the value in the text is made on a thread of
		// the files' own, which work() does not wait for.
		world.until(() -> {
			int newest = engine().requested();
			boolean asks = false;
			for (Asked asked : asked()) {
				asks |= asked.revision == newest;
			}
			return asks;
		});
	}

	private record Asked(int revision, ShaderEngine.ThumbnailCallback callback) {
		void answer(byte[] png) {
			callback.onThumbnail(png);
		}
	}

	private static boolean decided(Object looks) {
		return StateWorld.field(looks, "ranPath") != null &&
				StateWorld.field(looks, "undecided") == null;
	}

	private static byte[] picture(Projects projects, String key) {
		Previews.Picture picture = projects.previews(key)
				.get(ProjectPath.of("C/main.frag"));
		return picture == null ? null : picture.png();
	}

	private Adjusting adjusting() {
		return StateWorld.field(world.library(), "adjusting");
	}

	private ShaderEngine engine() {
		ShaderView view = world.activity().findViewById(R.id.preview);
		return view.getEngine();
	}

	// The requests that wait for a frame, taken off the engine.
	private List<Asked> asked() {
		Object thumbnails = ReflectionHelpers.getField(engine(), "thumbnails");
		List<Object> requests =
				ReflectionHelpers.getField(thumbnails, "requests");
		List<Asked> asked = new ArrayList<>();
		for (Object request : requests) {
			asked.add(new Asked(
					ReflectionHelpers.getField(request, "revision"),
					ReflectionHelpers.getField((Object) ReflectionHelpers
							.getField(request, "callback"), "callback")));
		}
		requests.clear();
		return asked;
	}
}
