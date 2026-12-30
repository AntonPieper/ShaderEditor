package de.markusfisch.android.shadereditor.widget;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.Arrays;

/**
 * What lies over a picture, in pixels of its surface from its left, bottom,
 * right and top edge: Android's bars, a camera cutout, the keyboard, every
 * view of the window that is tagged "covers", and what of the picture is off
 * the screen. A wallpaper, which is in no window, is told its insets.
 *
 * <p>It looks before each drawing of the window while somebody watches, so
 * that a turn, bars that come or go and a sheet that opens are all seen;
 * while a sheet moves it says nothing, and once it rests where it is.
 */
final class PictureCover implements ViewTreeObserver.OnPreDrawListener {
	private static final String TAG = "covers";

	private final View picture;
	private volatile int[] covered = new int[4];
	@Nullable
	private volatile Runnable changed;
	private boolean held;

	PictureCover(@NonNull View picture) {
		this.picture = picture;
	}

	/** Main thread. Goes on for what watched the picture of before. */
	void goOnFrom(@NonNull PictureCover before) {
		covered = before.covered;
		changed = before.changed;
		before.changed = null;
	}

	/** Any thread. */
	@NonNull
	int[] covered() {
		return covered.clone();
	}

	/** Any thread: changed runs on the main thread. Ended by what returns. */
	@NonNull
	Runnable watch(@NonNull Runnable changed) {
		this.changed = changed;
		picture.postInvalidate();
		return () -> unwatch(changed);
	}

	/** Any thread. */
	void unwatch(@NonNull Runnable changed) {
		if (this.changed == changed) {
			this.changed = null;
		}
	}

	/** Main thread. Take whether what covers is on its way. */
	void hold(boolean moving) {
		held = moving;
		picture.invalidate();
	}

	/** Main thread. */
	void tell(int left, int bottom, int right, int top) {
		int[] now = {left, bottom, right, top};
		if (!Arrays.equals(now, covered)) {
			covered = now;
			Runnable told = changed;
			if (told != null) {
				told.run();
			}
		}
	}

	@Override
	public boolean onPreDraw() {
		if (changed != null && !held) {
			WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(picture);
			look(insets == null ? Insets.NONE : shown(insets));
		}
		return true;
	}

	// The insets of what shows. Before Android 11 a window laid out under
	// the bars gets theirs also while they are hidden, and androidx takes a
	// bar with insets as shown: what hid them says it.
	@SuppressWarnings("deprecation")
	@NonNull
	private Insets shown(@NonNull WindowInsetsCompat insets) {
		int flags = picture.getWindowSystemUiVisibility();
		int types = WindowInsetsCompat.Type.captionBar() |
				WindowInsetsCompat.Type.displayCutout() |
				WindowInsetsCompat.Type.ime();
		if ((flags & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
			types |= WindowInsetsCompat.Type.statusBars();
		}
		if ((flags & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0) {
			types |= WindowInsetsCompat.Type.navigationBars();
		}
		return insets.getInsets(types);
	}

	// Takes what covers the picture now, with taken at the window's edges.
	void look(@NonNull Insets taken) {
		View root = picture.getRootView();
		Rect whole = bounds(picture);
		Rect free = new Rect(whole);
		free.left = Math.max(free.left, taken.left);
		free.top = Math.max(free.top, taken.top);
		free.right = Math.min(free.right, root.getWidth() - taken.right);
		free.bottom = Math.min(free.bottom, root.getHeight() - taken.bottom);
		take(root, whole, free);
		int width = whole.width();
		int height = whole.height();
		tell(within(free.left - whole.left, width),
				within(whole.bottom - free.bottom, height),
				within(whole.right - free.right, width),
				within(free.top - whole.top, height));
	}

	/**
	 * Main thread. Whether view is seen at x, y of it: not faded away, and
	 * no view that is tagged "covers" over it.
	 */
	static boolean isBare(@NonNull View view, float x, float y) {
		for (Object part = view; part instanceof View seen;
				part = seen.getParent()) {
			if (seen.getAlpha() == 0f) {
				return false;
			}
		}
		int[] at = new int[2];
		view.getLocationInWindow(at);
		return !coversAt(view.getRootView(), at[0] + (int) x,
				at[1] + (int) y);
	}

	private static boolean coversAt(@NonNull View view, int x, int y) {
		if (view.getVisibility() != View.VISIBLE || view.getAlpha() == 0f) {
			return false;
		}
		if (TAG.equals(view.getTag()) && bounds(view).contains(x, y)) {
			return true;
		}
		if (view instanceof ViewGroup group) {
			for (int i = group.getChildCount(); i-- > 0; ) {
				if (coversAt(group.getChildAt(i), x, y)) {
					return true;
				}
			}
		}
		return false;
	}

	// Cuts from free what view and the views in it cover of the picture.
	private static void take(@NonNull View view, @NonNull Rect whole,
			@NonNull Rect free) {
		if (view.getVisibility() != View.VISIBLE || view.getAlpha() == 0f) {
			return;
		}
		if (TAG.equals(view.getTag())) {
			cut(bounds(view), whole, free);
		}
		if (view instanceof ViewGroup group) {
			for (int i = group.getChildCount(); i-- > 0; ) {
				take(group.getChildAt(i), whole, free);
			}
		}
	}

	// A bar across the picture covers its end that is nearer, one along it
	// its side; what is smaller than half of it either way covers nothing.
	private static void cut(@NonNull Rect over, @NonNull Rect whole,
			@NonNull Rect free) {
		if (!over.intersect(whole)) {
			return;
		}
		float across = (float) over.width() / whole.width();
		float along = (float) over.height() / whole.height();
		if (across > .5f && across >= along) {
			if (over.centerY() > whole.centerY()) {
				free.bottom = Math.min(free.bottom, over.top);
			} else {
				free.top = Math.max(free.top, over.bottom);
			}
		} else if (along > .5f) {
			if (over.centerX() > whole.centerX()) {
				free.right = Math.min(free.right, over.left);
			} else {
				free.left = Math.max(free.left, over.right);
			}
		}
	}

	// In the window, moved as it is drawn.
	@NonNull
	private static Rect bounds(@NonNull View view) {
		int[] at = new int[2];
		view.getLocationInWindow(at);
		return new Rect(at[0], at[1], at[0] + view.getWidth(),
				at[1] + view.getHeight());
	}

	private static int within(int value, int size) {
		return Math.max(0, Math.min(value, size));
	}
}
