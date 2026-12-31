package de.markusfisch.android.shadereditor.activity.managers;

import android.opengl.GLSurfaceView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;

// While a shader builds, the GL thread answers nothing: Share does not wait
// for the picture it would offer.
@RunWith(RobolectricTestRunner.class)
public class ShareWhileBuildingTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void theCodeGoesOutAtOnce() throws IOException {
		world.write("Slow/main.frag", "void main() {}\n");
		world.start("Slow/main.frag");
		// A build that holds the GL thread, as a slow compile does.
		GLSurfaceView view = world.activity().findViewById(R.id.preview);
		ReflectionHelpers.setField(view, "surface", true);
		var built = new CountDownLatch(1);
		view.queueEvent(() -> {
			try {
				built.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		try {
			LibraryShare share = StateWorld.field(world.library(), "share");
			share.share(world.file(), world.file().getProject().id());
			world.until(() -> Shadows.shadowOf(world.activity())
					.peekNextStartedActivity() != null);
		} finally {
			built.countDown();
		}
	}
}
