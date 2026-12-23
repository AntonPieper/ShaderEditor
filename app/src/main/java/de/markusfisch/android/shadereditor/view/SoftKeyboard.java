package de.markusfisch.android.shadereditor.view;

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
			if (imm != null) {
				imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
			}
		}
	}

	/** Show the keyboard for view, which takes the focus. */
	public static void show(Context context, View view) {
		if (context != null && view != null && view.requestFocus()) {
			InputMethodManager imm = ((InputMethodManager) context.getSystemService(
					Context.INPUT_METHOD_SERVICE));
			if (imm != null) {
				imm.showSoftInput(view, 0);
			}
		}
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
		int usual = window.getAttributes().softInputMode;
		window.setSoftInputMode(usual |
				WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
		View view = window.getDecorView();
		// Posted: the input method manager is told of the focus after the
		// views are.
		whenWindowFocused(view, () -> view.post(() -> {
			// setSoftInputMode() ignores a mode of zero.
			WindowManager.LayoutParams attributes = window.getAttributes();
			attributes.softInputMode = usual;
			window.setAttributes(attributes);
		}));
	}

	/**
	 * Say that a keyboard that was open is on its way back, as after a
	 * turn, or that it is no more: it is up, or the user went on.
	 */
	public static void setReturning(Window window, boolean returning) {
		window.getDecorView().setTag(R.id.keyboard_returning, returning);
	}

	/** Return whether the keyboard is open, or was and is on its way back. */
	public static boolean isOpenOrReturning(View view) {
		return isOpen(view) || Boolean.TRUE.equals(
				view.getRootView().getTag(R.id.keyboard_returning));
	}

	/** Return whether an on-screen keyboard is open over view's window. */
	public static boolean isOpen(View view) {
		androidx.core.view.WindowInsetsCompat insets =
				androidx.core.view.ViewCompat.getRootWindowInsets(view);
		return insets != null && insets.isVisible(
				androidx.core.view.WindowInsetsCompat.Type.ime());
	}
}
