package de.markusfisch.android.shadereditor.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;

import de.markusfisch.android.shadereditor.R;

public class SoftKeyboard {
	public static void hide(Context context, View view) {
		if (context != null && view != null) {
			InputMethodManager imm = ((InputMethodManager) context.getSystemService(
					Context.INPUT_METHOD_SERVICE));
			// Android ignores it for a window without the focus, as one
			// still being made.
			if (view.hasWindowFocus()) {
				want(view, false);
			}
			if (imm != null) {
				imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
			}
		}
	}

	/** Show the keyboard for view, which takes the focus. */
	public static void show(Context context, View view) {
		if (context != null && view != null && view.requestFocus()) {
			want(view, true);
			InputMethodManager imm = ((InputMethodManager) context.getSystemService(
					Context.INPUT_METHOD_SERVICE));
			if (imm != null) {
				imm.showSoftInput(view, 0);
			}
		}
	}

	/**
	 * Follow whether window's keyboard is wanted: as last asked for with
	 * show() or hide(), or as last seen to come or go, whichever is newer.
	 * So one asked for that is not up yet counts, and a window that saw
	 * and asked for nothing keeps wanted, what it was before it.
	 */
	public static void follow(Window window, boolean wanted) {
		View view = window.getDecorView();
		want(view, wanted);
		boolean[] up = {false};
		view.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
			if (up[0] != isOpen(view)) {
				up[0] = !up[0];
				want(view, up[0]);
			}
		});
	}

	public static boolean isWanted(Window window) {
		return Boolean.TRUE.equals(
				window.getDecorView().getTag(R.id.keyboard_wanted));
	}

	private static void want(View view, boolean wanted) {
		view.getRootView().setTag(R.id.keyboard_wanted, wanted);
	}

	/**
	 * Run show, which shows the keyboard for view, now if the window has the
	 * focus, else once it gets it, if view is still shown then: before that,
	 * the keyboard does not serve view and the request is dropped.
	 */
	public static void whenWindowFocused(View view, Runnable show) {
		if (view.hasWindowFocus()) {
			show.run();
			return;
		}
		view.getViewTreeObserver().addOnWindowFocusChangeListener(
				new ViewTreeObserver.OnWindowFocusChangeListener() {
					@Override
					public void onWindowFocusChanged(boolean hasFocus) {
						if (hasFocus) {
							view.getViewTreeObserver()
									.removeOnWindowFocusChangeListener(this);
							if (view.isShown()) {
								show.run();
							}
						}
					}
				});
	}

	/**
	 * Put the keyboard over view's window back as it was, once the window has
	 * the focus and the input method manager knows: it is told after the
	 * views are, and on Android 6 it then shows the keyboard for the focused
	 * text field of a window made again, as after a rotation, open or not.
	 */
	public static void restore(View view, boolean open) {
		whenWindowFocused(view, () -> view.post(() -> {
			if (open) {
				show(view.getContext(), view);
			} else {
				hide(view.getContext(), view);
			}
		}));
	}

	/**
	 * Let a window made again get the focus without a keyboard, where it
	 * had none before: by itself Android may show one for the focused
	 * text field. Only that first focus; later ones are Android's again.
	 */
	public static void keepClosed(Window window) {
		int before = setState(window,
				WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
		View view = window.getDecorView();
		// Posted: the input method manager is told of the focus after the
		// views are.
		whenWindowFocused(view,
				() -> view.post(() -> setState(window, before)));
	}

	// Returns the state it replaces. Window.setSoftInputMode() ignores a
	// mode of zero, so the attributes are set.
	// The state is one of the SOFT_INPUT_STATE constants or was read.
	@SuppressLint("WrongConstant")
	private static int setState(Window window, int state) {
		WindowManager.LayoutParams attributes = window.getAttributes();
		int mask = WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE;
		int before = attributes.softInputMode & mask;
		attributes.softInputMode =
				attributes.softInputMode & ~mask | state;
		window.setAttributes(attributes);
		return before;
	}

	/** Return whether an on-screen keyboard is open over view's window. */
	public static boolean isOpen(View view) {
		androidx.core.view.WindowInsetsCompat insets =
				androidx.core.view.ViewCompat.getRootWindowInsets(view);
		return insets != null && insets.isVisible(
				androidx.core.view.WindowInsetsCompat.Type.ime());
	}
}
