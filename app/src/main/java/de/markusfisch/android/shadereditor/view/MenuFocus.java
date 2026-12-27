package de.markusfisch.android.shadereditor.view;

import android.content.Context;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.NonNull;

/**
 * Where a screen reader is after one of our menus closed: every popup menu
 * of project mode passes here. Left to itself TalkBack goes to what has the
 * input focus, the code. Main thread only.
 */
public final class MenuFocus {
	// Only one menu is open at a time.
	private static boolean kept;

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
		AccessibilityManager manager = (AccessibilityManager) view
				.getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
		if (manager == null || !manager.isTouchExplorationEnabled()) {
			return;
		}
		Runnable go = () -> {
			if (view.isShown()) {
				view.performAccessibilityAction(
						AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
			}
		};
		SoftKeyboard.whenWindowFocused(view, () -> view.post(go));
	}
}
