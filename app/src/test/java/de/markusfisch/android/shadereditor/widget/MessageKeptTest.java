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

import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class MessageKeptTest {
	// The next message waits until the one before has gone, and Android
	// holds it only weakly until then.
	@Test
	public void theOneThatWaitsForTheOneBeforeIsNotLost() {
		ActivityController<Activity> controller =
				Robolectric.buildActivity(Activity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		Activity activity = controller.setup().get();
		Message.make(activity, "a.frag deleted", Snackbar.LENGTH_INDEFINITE)
				.show();
		Shadows.shadowOf(Looper.getMainLooper()).idle();

		AtomicBoolean shown = new AtomicBoolean();
		showSecond(activity, shown);
		System.gc();
		Shadows.shadowOf(Looper.getMainLooper()).idle();

		assertTrue(shown.get());
	}

	// In a method of its own, so that the test holds nothing of it.
	private static void showSecond(Activity activity, AtomicBoolean shown) {
		Message.hold(Message.make(activity, "b.frag deleted",
				Snackbar.LENGTH_INDEFINITE)
				.addCallback(new Snackbar.Callback() {
					@Override
					public void onShown(Snackbar bar) {
						shown.set(true);
					}
				}));
	}
}
