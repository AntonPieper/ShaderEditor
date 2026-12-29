package de.markusfisch.android.shadereditor.view;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import de.markusfisch.android.shadereditor.R;

public class SoftKeyboard {
	// Why a screen keeps the room of a keyboard that is not there: a sheet is
	// over it, or the sheet went and the keyboard is on its way back.
	private enum Room {
		SHEET, RETURNING
	}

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
		class Wait implements ViewTreeObserver.OnWindowFocusChangeListener,
				View.OnAttachStateChangeListener {
			@Override
			public void onWindowFocusChanged(boolean hasFocus) {
				if (hasFocus) {
					end();
					if (view.isShown()) {
						show.run();
					}
				}
			}

			@Override
			public void onViewAttachedToWindow(@NonNull View v) {
			}

			@Override
			public void onViewDetachedFromWindow(@NonNull View v) {
				end();
			}

			// While attached, view's observer is the window's.
			private void end() {
				view.getViewTreeObserver()
						.removeOnWindowFocusChangeListener(this);
				view.removeOnAttachStateChangeListener(this);
			}
		}
		Wait wait = new Wait();
		view.addOnAttachStateChangeListener(wait);
		view.getViewTreeObserver().addOnWindowFocusChangeListener(wait);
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
	 *
	 * @param view one of the window's that goes with the screen: not the
	 *             decor view, which a screen made again keeps
	 */
	public static void keepClosed(Window window, View view) {
		int usual = window.getAttributes().softInputMode;
		window.setSoftInputMode(usual |
				WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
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
		window.getDecorView().setTag(R.id.keyboard_returning,
				returning ? SystemClock.uptimeMillis() : null);
	}

	/**
	 * Take a touch or key that went down at downTime: the user went on
	 * without the keyboard on its way back. Not with the end of what
	 * brought it on its way: Android hands on the release of a Back that
	 * it has carried out, after the keyboard's app saw it, so at any time.
	 */
	public static void userWentOn(Window window, long downTime) {
		if (window.getDecorView().getTag(R.id.keyboard_returning)
				instanceof Long since && downTime > since) {
			setReturning(window, false);
		}
	}

	/** Return whether the keyboard is open, or was and is on its way back. */
	public static boolean isOpenOrReturning(View view) {
		return isOpen(view) ||
				view.getRootView().getTag(R.id.keyboard_returning) != null;
	}

	/**
	 * Keep the screen of view laid out for its open keyboard while a sheet
	 * over it sends that away, so that nothing behind the sheet moves;
	 * until releaseRoom() or showAgain().
	 */
	public static void holdRoom(@NonNull View view) {
		// Also while it is on its way back after the sheet before.
		if (takesRoom(view)) {
			setRoom(view, Room.SHEET);
		}
	}

	/**
	 * A sheet over view went: view has the focus again, and the keyboard, if
	 * it was up before the sheet.
	 */
	public static void refocus(@NonNull View view, boolean keyboard) {
		if (view.isAttachedToWindow() && view.requestFocus() && keyboard) {
			showAgain(view);
		} else {
			releaseRoom(view);
		}
	}

	/** Lay the screen out as its insets are again. */
	public static void releaseRoom(@NonNull View view) {
		if (room(view) != null) {
			setRoom(view, null);
			ViewCompat.requestApplyInsets(view.getRootView());
		}
	}

	/**
	 * Show the keyboard for view, which has the focus, again after a sheet,
	 * once the window has the focus. The room held for it is released when
	 * it is there, or when it does not come: refused, or the window loses
	 * the focus first, as when another screen comes over it.
	 */
	public static void showAgain(@NonNull View view) {
		if (room(view) != null) {
			setRoom(view, Room.RETURNING);
		}
		// Posted, as in restore(). The root, as view may be hidden by then.
		View root = view.getRootView();
		whenWindowFocused(root, () -> {
			releaseOnFocusLoss(root);
			root.post(() -> {
				InputMethodManager imm = (InputMethodManager) view.getContext()
						.getSystemService(Context.INPUT_METHOD_SERVICE);
				boolean asked = view.isShown() && imm != null &&
						imm.showSoftInput(view, 0, new ResultReceiver(
								new Handler(Looper.getMainLooper())) {
							@Override
							protected void onReceiveResult(int result,
									Bundle data) {
								if (result != InputMethodManager.RESULT_SHOWN &&
										result != InputMethodManager
												.RESULT_UNCHANGED_SHOWN) {
									notReturning(root);
								}
							}
						});
				// Open already, it sends no insets anymore.
				if (!asked || isOpen(root)) {
					notReturning(root);
				}
			});
		});
	}

	private static void releaseOnFocusLoss(@NonNull View root) {
		root.getViewTreeObserver().addOnWindowFocusChangeListener(
				new ViewTreeObserver.OnWindowFocusChangeListener() {
					@Override
					public void onWindowFocusChanged(boolean hasFocus) {
						if (!hasFocus) {
							root.getViewTreeObserver()
									.removeOnWindowFocusChangeListener(this);
							notReturning(root);
						}
					}
				});
	}

	// Another sheet that came meanwhile holds the room on.
	private static void notReturning(@NonNull View root) {
		if (room(root) == Room.RETURNING) {
			releaseRoom(root);
		}
	}

	/** Return whether the screen is laid out for a keyboard, open or held. */
	public static boolean takesRoom(@NonNull View view) {
		return room(view) != null || isOpen(view);
	}

	// Whether insets are not to reach the screen of view, which keeps the
	// room it has. Those of the keyboard that came back end that.
	static boolean holdsRoom(@NonNull View view,
			@NonNull WindowInsetsCompat insets) {
		if (room(view) == Room.RETURNING &&
				insets.isVisible(WindowInsetsCompat.Type.ime())) {
			setRoom(view, null);
		}
		return room(view) != null;
	}

	private static Object room(View view) {
		return view.getRootView().getTag(R.id.keyboard_room);
	}

	private static void setRoom(View view, Room room) {
		view.getRootView().setTag(R.id.keyboard_room, room);
	}

	/**
	 * Return whether an on-screen keyboard is open over view's window. One
	 * that floats takes no height; beside a hardware keyboard, what takes
	 * none is only the window that Gboard keeps with nothing in it.
	 */
	public static boolean isOpen(View view) {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(view);
		int ime = WindowInsetsCompat.Type.ime();
		return insets != null && insets.isVisible(ime) &&
				(insets.getInsets(ime).bottom > 0 || !hasHardware(view));
	}

	/**
	 * Return whether the keyboard is shown as view's window has it told,
	 * whatever height it takes there: a window that floats above it gets
	 * none.
	 */
	public static boolean isVisible(View view) {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(view);
		return insets != null &&
				insets.isVisible(WindowInsetsCompat.Type.ime());
	}

	/**
	 * Return whether a hardware keyboard is attached and not hidden, by the
	 * device's configuration; a cover or a dock may report one too.
	 */
	public static boolean hasHardware(@NonNull View view) {
		Configuration config = view.getResources().getConfiguration();
		return config.keyboard == Configuration.KEYBOARD_QWERTY &&
				config.hardKeyboardHidden ==
						Configuration.HARDKEYBOARDHIDDEN_NO;
	}
}
