package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Looper;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.snackbar.Snackbar;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

// What a message takes of the code's foot, whenever it is taken away.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class MessageClearTest {
	// More than a message takes to come, and to go.
	private static final int FRAMES = 40;

	@Rule
	public final Screens screens = new Screens();

	// Material tells that it is shown once it has come, also when it was
	// taken away on the way.
	@Test
	public void nothingIsCoveredOnceItIsGone() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		View code = new View(activity);
		activity.setContentView(code);
		boolean covered = false;
		// Else the clock goes on to the end of every animation at once.
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(15));
		for (int after = 0; after < FRAMES; ++after) {
			List<Integer> covers = new ArrayList<>();
			Snackbar bar = Message.make(activity, "AMBER removed",
					Snackbar.LENGTH_LONG);
			Message.keepClear(bar, code, covers::add);
			bar.show();
			frames(after);
			Message.dismiss(bar);
			frames(FRAMES);
			String what = "gone after " + after + " frames: " + covers;
			assertEquals(what, 0, (int) covers.get(covers.size() - 1));
			for (int cover : covers) {
				covered |= cover > 0;
				assertTrue(what, cover < code.getHeight() / 2);
			}
		}
		// It does take some of it while it stands.
		assertTrue(covered);
	}

	private static void frames(int count) {
		for (int i = 0; i < count; ++i) {
			Shadows.shadowOf(Looper.getMainLooper()).idleFor(
					ShadowChoreographer.getFrameDelay());
		}
	}
}
