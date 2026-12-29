package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowViewRootImpl;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.time.Duration;

// Before Android 11 (here 6, the other old jar there is) a window laid out under the bars is told them also
// while they are hidden.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, qualifiers = "w400dp-h800dp-mdpi",
		shadows = CoveredBarsTest.Root.class)
public class CoveredBarsTest {
	@Implements(className = "android.view.ViewRootImpl",
			isInAndroidSdk = false)
	public static class Root extends ShadowViewRootImpl {
		@Implementation
		protected WindowInsets getWindowInsets(boolean force) {
			// The system window's and the stable ones, which stay.
			Rect bars = new Rect(0, 63, 0, 126);
			return ReflectionHelpers.callConstructor(WindowInsets.class,
					ClassParameter.from(Rect.class, bars),
					ClassParameter.from(Rect.class, new Rect()),
					ClassParameter.from(Rect.class, bars),
					ClassParameter.from(boolean.class, false));
		}
	}

	@Test
	public void hiddenBarsCoverNothing() {
		Activity activity = Robolectric.buildActivity(Activity.class).setup()
				.get();
		Window window = activity.getWindow();
		WindowCompat.setDecorFitsSystemWindows(window, false);
		View picture = new View(activity);
		FrameLayout content = new FrameLayout(activity);
		content.addView(picture);
		window.setContentView(content);
		PictureCover cover = new PictureCover(picture);
		cover.watch(() -> {
		});
		WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(
				window, window.getDecorView());

		assertArrayEquals(new int[]{0, 126, 0, 63}, look(picture, cover));
		bars.hide(WindowInsetsCompat.Type.statusBars());
		assertArrayEquals(new int[]{0, 126, 0, 0}, look(picture, cover));
		bars.hide(WindowInsetsCompat.Type.navigationBars());
		assertArrayEquals(new int[4], look(picture, cover));
		bars.show(WindowInsetsCompat.Type.systemBars());
		assertArrayEquals(new int[]{0, 126, 0, 63}, look(picture, cover));
	}

	private static int[] look(View picture, PictureCover cover) {
		// A frame reads the flags anew; Robolectric needs to be asked.
		picture.requestLayout();
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
		cover.onPreDraw();
		return cover.covered();
	}
}
