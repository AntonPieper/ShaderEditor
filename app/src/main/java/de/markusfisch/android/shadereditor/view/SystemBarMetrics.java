package de.markusfisch.android.shadereditor.view;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.view.WindowManager;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import de.markusfisch.android.shadereditor.R;

public class SystemBarMetrics {
	public static int getToolBarHeight(@NonNull Context context) {
		TypedValue tv = new TypedValue();
		return context.getTheme().resolveAttribute(
				android.R.attr.actionBarSize,
				tv,
				true) ? TypedValue.complexToDimensionPixelSize(
				tv.data,
				context.getResources().getDisplayMetrics()) : 0;
	}

	public static void initMainLayout(
			@NonNull AppCompatActivity activity,
			@Nullable Rect insets) {
		initMainLayout(activity, insets,
				activity.findViewById(R.id.content_frame));
	}

	// The editor's screen passes no content: its views keep out of the
	// cutout themselves, so that their backgrounds reach the edge.
	public static void initMainLayout(
			@NonNull AppCompatActivity activity,
			@Nullable Rect insets,
			@Nullable View content) {
		// The system bars stay transparent with light icons; the toolbar
		// and the navbar view draw their backgrounds.
		EdgeToEdge.enable(activity,
				SystemBarStyle.dark(Color.TRANSPARENT),
				SystemBarStyle.dark(Color.TRANSPARENT));

		View mainLayout = activity.findViewById(R.id.main_layout);
		if (mainLayout != null) {
			setWindowInsets(mainLayout,
					activity.findViewById(R.id.toolbar),
					activity.findViewById(R.id.statusbar),
					activity.findViewById(R.id.navbar),
					content,
					insets);
		}
	}

	private static void setWindowInsets(
			final View mainLayout,
			@Nullable final View toolbar,
			@Nullable final View statusbar,
			@Nullable final View navbar,
			@Nullable final View content,
			@Nullable final Rect windowInsets) {
		boolean[] tookRoom = {false};
		ViewCompat.setOnApplyWindowInsetsListener(mainLayout, (v, insets) -> {
			if (SoftKeyboard.holdsRoom(v, insets)) {
				// Nor do the views in it hear of them.
				return WindowInsetsCompat.CONSUMED;
			}
			// What steps aside for a keyboard is decided as this is
			// measured, and one that floats changes no inset.
			boolean takesRoom = SoftKeyboard.takesRoom(v);
			if (takesRoom != tookRoom[0]) {
				tookRoom[0] = takesRoom;
				v.requestLayout();
			}
			// Bars that are hidden, as in Full screen, count as well: the
			// screen is laid out for them while it is gone, so that it
			// comes back as it was. Insets that change as it returns
			// reach it between its measuring and its layout on Android
			// 6, and the layout they ask for is lost.
			Insets bars = Insets.max(
					insets.getInsetsIgnoringVisibility(
							WindowInsetsCompat.Type.systemBars() |
									WindowInsetsCompat.Type.displayCutout()),
					insets.getInsets(WindowInsetsCompat.Type.ime()));
			Insets cutout = cutoutBesideBars(insets);

			int bottom = bottomInset(v, insets);
			mainLayout.setPadding(bars.left - cutout.left, 0,
					bars.right - cutout.right, bottom);
			if (windowInsets != null) {
				windowInsets.set(bars.left, bars.top, bars.right, bottom);
			}

			// The toolbar lies behind the status bar. It measures its
			// buttons and text below the padding, so it grows with them.
			if (toolbar != null) {
				toolbar.setPadding(cutout.left, bars.top,
						cutout.right, toolbar.getPaddingBottom());
			}
			// They keep out of the cutout, their grounds reaching the edge.
			for (View view : new View[]{content,
					mainLayout.findViewById(R.id.find_bar),
					mainLayout.findViewById(R.id.conflict_bar),
					mainLayout.findViewById(R.id.conflict_line),
					mainLayout.findViewById(R.id.shown_line)}) {
				if (view != null) {
					view.setPadding(cutout.left, 0, cutout.right, 0);
				}
			}
			// The old drawer, at the start.
			View drawer = mainLayout.findViewById(R.id.menu_frame);
			if (drawer != null) {
				drawer.setPadding(cutout.left, 0, 0, 0);
			}
			// Behind the status bar while the toolbar is not there.
			if (statusbar != null) {
				setHeight(statusbar, bars.top);
			}

			if (navbar != null) {
				setHeight(navbar, bottom);
			}

			return insets;
		});
		// Find and the conflict bar are made later than the insets that
		// pad them came.
		for (int id : new int[]{R.id.find_bar_stub, R.id.conflict_bar_stub}) {
			if (mainLayout.findViewById(id) instanceof ViewStub stub) {
				stub.setOnInflateListener((s, bar) ->
						ViewCompat.requestApplyInsets(mainLayout));
			}
		}
	}

	// Asks for a layout only for another height: Android 6 and 9 hand on
	// the same insets as the bars come or go, after measuring, and what a
	// view asks for then is lost, with all that is asked for below it.
	private static void setHeight(@NonNull View view, int height) {
		ViewGroup.LayoutParams params = view.getLayoutParams();
		if (params.height != height) {
			params.height = height;
			view.setLayoutParams(params);
		}
	}

	/**
	 * The camera cutout at the sides beyond the system bars: in
	 * landscape it is at a side, outside them. Views keep their content
	 * out of it, but not their backgrounds. Bars that Full screen hides
	 * count as well, so that nothing is laid out anew for them.
	 */
	@NonNull
	public static Insets cutoutBesideBars(@NonNull WindowInsetsCompat insets) {
		Insets bars = insets.getInsetsIgnoringVisibility(
				WindowInsetsCompat.Type.systemBars());
		Insets cutout = insets.getInsets(
				WindowInsetsCompat.Type.displayCutout());
		return Insets.of(Math.max(0, cutout.left - bars.left), 0,
				Math.max(0, cutout.right - bars.right), 0);
	}

	/**
	 * The inset the navigation bar and the keyboard take at the bottom
	 * of view's window. Before Android 11, in a window resized for the
	 * keyboard, it is the system's own inset, which holds the keyboard
	 * then: the keyboard read from the window's visible area lags behind
	 * when it closes as the focus moves, as when the tuning bar opens,
	 * and no later dispatch tells the views it is gone.
	 */
	@SuppressWarnings("deprecation")
	public static int bottomInset(@NonNull View view,
			@NonNull WindowInsetsCompat insets) {
		return Build.VERSION.SDK_INT < Build.VERSION_CODES.R && resizes(view)
				? insets.getSystemWindowInsetBottom()
				: insets.getInsets(WindowInsetsCompat.Type.systemBars() |
						WindowInsetsCompat.Type.ime()).bottom;
	}

	/**
	 * Return what the navigation bar takes at the bottom of a sheet: nothing
	 * where a keyboard covers it, as one that floats does not.
	 */
	public static int navigationInset(@NonNull WindowInsetsCompat insets) {
		return insets.getInsets(WindowInsetsCompat.Type.ime()).bottom > 0
				? 0
				: insets.getInsets(WindowInsetsCompat.Type.navigationBars())
						.bottom;
	}

	private static boolean resizes(@NonNull View view) {
		ViewGroup.LayoutParams params = view.getRootView().getLayoutParams();
		return params instanceof WindowManager.LayoutParams window &&
				(window.softInputMode &
						WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST) ==
						WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
	}
}
