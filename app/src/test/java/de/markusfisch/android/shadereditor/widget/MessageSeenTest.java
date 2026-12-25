package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;

import com.google.android.material.snackbar.Snackbar;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;

// Android finds what of the window it has to compose over a SurfaceView
// while it lays out, which Robolectric does not show; that a layout comes
// with the message in sight, it does.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class MessageSeenTest {
	@Test
	public void theWindowIsLaidOutWithTheMessageInSight() {
		ActivityController<Activity> controller =
				Robolectric.buildActivity(Activity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		Activity activity = controller.setup().get();
		Snackbar bar = Message.make(activity, "Buttons 1 opened",
				Snackbar.LENGTH_INDEFINITE);
		AtomicBoolean inSight = new AtomicBoolean();
		activity.getWindow().getDecorView().getViewTreeObserver()
				.addOnGlobalLayoutListener(() ->
						inSight.compareAndSet(false, bar.getView().isShown()));

		bar.show();
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(2));

		assertTrue(bar.isShown());
		assertTrue(inSight.get());
	}
}
