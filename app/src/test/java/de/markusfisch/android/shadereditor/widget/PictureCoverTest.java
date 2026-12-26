package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.core.graphics.Insets;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

// What lies over a picture that fills a window.
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w400dp-h800dp-mdpi")
public class PictureCoverTest {
	private FrameLayout window;
	private View picture;
	private PictureCover cover;
	private int told;
	private int width;
	private int height;

	@Before
	public void show() {
		Activity activity = Robolectric.buildActivity(Activity.class).setup()
				.get();
		window = new FrameLayout(activity);
		picture = new View(activity);
		window.addView(picture);
		activity.setContentView(window);
		idle();
		width = picture.getWidth();
		height = picture.getHeight();
		cover = new PictureCover(picture);
		cover.watch(() -> ++told);
		picture.getViewTreeObserver().addOnPreDrawListener(cover);
	}

	@Test
	public void barsCutoutAndTheKeyboardAtTheEdgesAreTaken() {
		look(Insets.of(7, 24, 0, 48));
		// The window may not begin at the screen's top: what the bar takes
		// beyond where the picture begins.
		int[] at = new int[2];
		picture.getLocationInWindow(at);
		int under = window.getRootView().getHeight() - at[1] - height;
		assertArrayEquals(new int[]{Math.max(0, 7 - at[0]),
				Math.max(0, 48 - under), 0, Math.max(0, 24 - at[1])},
				cover.covered());
	}

	@Test
	public void barsAcrossCoverAnEndAndSheetsAlongASide() {
		add(ViewGroup.LayoutParams.MATCH_PARENT, 56, Gravity.TOP);
		// One over the other at the foot.
		add(ViewGroup.LayoutParams.MATCH_PARENT, 40, Gravity.BOTTOM);
		View upper = add(ViewGroup.LayoutParams.MATCH_PARENT, 30,
				Gravity.BOTTOM);
		upper.setTranslationY(-40);
		// Not half the width: covers nothing.
		add(100, 100, Gravity.TOP | Gravity.END);
		draw();
		assertArrayEquals(new int[]{0, 70, 0, 56}, cover.covered());

		// Beside the picture, as in a wide window: at the right.
		add(150, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.RIGHT);
		draw();
		assertArrayEquals(new int[]{0, 70, 150, 56}, cover.covered());
	}

	@Test
	public void whatIsNotSeenCoversNothing() {
		View bar = add(ViewGroup.LayoutParams.MATCH_PARENT, 56, Gravity.TOP);
		bar.setVisibility(View.GONE);
		draw();
		assertArrayEquals(new int[4], cover.covered());
		bar.setVisibility(View.VISIBLE);
		bar.setAlpha(0);
		draw();
		assertArrayEquals(new int[4], cover.covered());
		bar.setAlpha(1);
		draw();
		assertArrayEquals(new int[]{0, 0, 0, 56}, cover.covered());
		window.setVisibility(View.INVISIBLE);
		draw();
		assertArrayEquals(new int[4], cover.covered());
	}

	@Test
	public void aMovedPictureIsCoveredByWhatLeftTheScreenAndByTheSheet() {
		add(ViewGroup.LayoutParams.MATCH_PARENT, 300, Gravity.BOTTOM);
		picture.setTranslationY(-150);
		draw();
		int[] at = new int[2];
		picture.getLocationInWindow(at);
		assertEquals(Math.max(0, -at[1]), cover.covered()[3]);
		// The sheet begins 300 above the window's foot, the picture ends
		// 150 above it.
		assertEquals(150, cover.covered()[1]);
	}

	@Test
	public void aMovingSheetSaysNothingUntilItRests() {
		View sheet = add(ViewGroup.LayoutParams.MATCH_PARENT, 100,
				Gravity.BOTTOM);
		draw();
		assertEquals(1, told);
		cover.hold(true);
		for (int i = 1; i <= 5; ++i) {
			sheet.getLayoutParams().height = 100 + 50 * i;
			sheet.requestLayout();
			draw();
		}
		assertEquals(1, told);
		// Which asks for the window to be drawn.
		cover.hold(false);
		draw();
		assertEquals(2, told);
		assertEquals(350, cover.covered()[1]);
		// Nothing new is not told again.
		draw();
		assertEquals(2, told);
	}

	@Test
	public void aWallpaperIsToldItsInsets() {
		cover.tell(0, 48, 0, 24);
		cover.tell(0, 48, 0, 24);
		assertArrayEquals(new int[]{0, 48, 0, 24}, cover.covered());
		assertEquals(1, told);
	}

	@Test
	public void nobodyWatchingLooksAtNothing() {
		var other = new PictureCover(picture);
		add(ViewGroup.LayoutParams.MATCH_PARENT, 56, Gravity.TOP);
		other.onPreDraw();
		assertArrayEquals(new int[4], other.covered());
		Runnable end = other.watch(() -> {
		});
		idle();
		other.onPreDraw();
		assertEquals(56, other.covered()[3]);
		end.run();
	}

	private void look(Insets taken) {
		cover.look(taken);
		idle();
	}

	private View add(int w, int h, int gravity) {
		View view = new View(window.getContext());
		view.setTag("covers");
		window.addView(view, new FrameLayout.LayoutParams(w, h, gravity));
		idle();
		return view;
	}

	private void draw() {
		picture.invalidate();
		idle();
		cover.onPreDraw();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
