package de.markusfisch.android.shadereditor;

import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.os.Looper;

import com.google.android.material.snackbar.Snackbar;

import org.junit.FixMethodOrder;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

// Two tests in this order: what the first leaves to the second.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, application = android.app.Application.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class ScreensMessageTest {
	// Held, so that Material does not forget it by itself.
	private static Snackbar before;

	@Rule
	public final Screens screens = new Screens();

	@Test
	public void aEndsWithItsMessageUp() {
		before = show();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void bHasAMessageThatWaitsForNone() {
		show();

		Object manager = ReflectionHelpers.callStaticMethod(
				ReflectionHelpers.loadClass(getClass().getClassLoader(),
						"com.google.android.material.snackbar.SnackbarManager"),
				"getInstance");
		assertNull(ReflectionHelpers.getField(manager, "nextSnackbar"));
	}

	private Snackbar show() {
		var screen = screens.build(Activity.class);
		screen.get().setTheme(R.style.Theme_ShaderEditor);
		Snackbar bar = Snackbar.make(screen.setup().get().findViewById(
				android.R.id.content), "Deleted", Snackbar.LENGTH_LONG);
		bar.show();
		return bar;
	}
}
