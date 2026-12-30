package de.markusfisch.android.shadereditor.view;

import android.content.Context;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.NonNull;

import java.lang.ref.WeakReference;

/**
 * Where a screen reader is after one of our menus closed: every popup menu
 * of project mode passes here. Left to itself TalkBack goes to what has the
 * input focus, the code. Main thread only.
 */
public final class MenuFocus {
	// Only one menu is open at a time.
	private static boolean kept;
	// Where a screen reader is being sent, until it is there.
	private static WeakReference<View> towards =
			new WeakReference<>(null);

	private MenuFocus() {
	}

	/**
	 * A menu of button shows: run the result as it is dismissed, and a
	 * screen reader is at button again, unless keep() was said.
	 */
	@NonNull
	public static Runnable opened(@NonNull View button) {
		kept = false;
		return () -> {
			if (!kept) {
				point(button);
			}
		};
	}

	/** The choice opens something else or moves the focus itself. */
	public static void keep() {
		kept = true;
	}

	/**
	 * Send a screen reader to view; the input focus stays. The window must
	 * have the focus first, or the screen reader puts its own focus back
	 * over this one.
	 */
	public static void point(@NonNull View view) {
		point(view, () -> {
		});
	}

	/** The same, and then run then: said before, it is cut short. */
	public static void point(@NonNull View view, @NonNull Runnable then) {
		AccessibilityManager manager = (AccessibilityManager) view
				.getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
		if (manager == null || !manager.isTouchExplorationEnabled()) {
			then.run();
			return;
		}
		towards = new WeakReference<>(view);
		Runnable go = () -> {
			if (towards.get() == view) {
				towards.clear();
			}
			if (view.isShown()) {
				view.performAccessibilityAction(
						AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
			}
			then.run();
		};
		// The root's focus: by then view may be hidden.
		View root = view.getRootView();
		SoftKeyboard.whenWindowFocused(root, () -> root.post(go));
	}

	/**
	 * Whether a screen reader is about to be sent to another view of
	 * focused's window: what Android says of the focused one as the window
	 * has its focus back would be read before that.
	 */
	public static boolean leads(@NonNull View focused) {
		View to = towards.get();
		return to != null && to != focused && to.isAttachedToWindow() &&
				to.getRootView() == focused.getRootView();
	}
}
