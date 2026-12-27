package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The tile of a picture with a past was taken while it was still empty: the
// list asks for it anew, as it is now.
@RunWith(RobolectricTestRunner.class)
public class RetakenTileTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void theListTakesAPictureWithAPastAnew() throws IOException {
		assertEquals(1, asked("Pond/main.frag", StateWorld.PAST));
	}

	@Test
	public void theListLeavesAPictureWithoutOne() throws IOException {
		assertEquals(0, asked("Grey/main.frag",
				"void main() { gl_FragColor = vec4(1.0); }\n"));
	}

	// Pictures the engine is asked for as the sheet with the list opens.
	private int asked(String path, String text) throws IOException {
		world.write(path, text);
		world.start(path);
		// The run asks for a picture of its own once storage, on a thread
		// no round waits for, has said it has none.
		Object looks = StateWorld.field(world.library(), "looks");
		world.until(() -> ProjectPath.of(path).equals(
				StateWorld.field(looks, "ranPath")) &&
				StateWorld.field(looks, "undecided") == null);
		ShaderView view = world.activity().findViewById(R.id.preview);
		Object requests = ReflectionHelpers.getField(
				ReflectionHelpers.getField(view.getEngine(), "thumbnails"),
				"requests");
		int before = ((List<?>) requests).size();
		world.activity().findViewById(R.id.bar_names).performClick();
		ShadowLooper.idleMainLooper();
		world.work();
		return ((List<?>) requests).size() - before;
	}
}
