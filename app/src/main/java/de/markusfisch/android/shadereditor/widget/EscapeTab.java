package de.markusfisch.android.shadereditor.widget;

import android.view.KeyEvent;

/**
 * The way out of a view where Tab indents: Escape, then Tab or Shift+Tab,
 * and Tab moves the focus. Another key after Escape disarms it; modifier
 * keys are not one.
 */
final class EscapeTab {
	private boolean armed;
	private boolean leaving;

	/** Feed it every key event; true for the Tab that moves the focus. */
	boolean leaves(KeyEvent event) {
		return leaves(event.getKeyCode(),
				event.getAction() == KeyEvent.ACTION_DOWN);
	}

	boolean leaves(int key, boolean down) {
		if (key == KeyEvent.KEYCODE_TAB) {
			if (down) {
				leaving = armed;
				armed = false;
			}
			boolean leaves = leaving;
			leaving &= down;
			return leaves;
		} else if (down && !modifier(key)) {
			armed = key == KeyEvent.KEYCODE_ESCAPE;
		}
		return false;
	}

	/** An Escape that something else took arms nothing. */
	void cancel() {
		armed = false;
	}

	private static boolean modifier(int key) {
		return key >= KeyEvent.KEYCODE_ALT_LEFT &&
				key <= KeyEvent.KEYCODE_SHIFT_RIGHT ||
				key >= KeyEvent.KEYCODE_CTRL_LEFT &&
				key <= KeyEvent.KEYCODE_CTRL_RIGHT ||
				key == KeyEvent.KEYCODE_META_LEFT ||
				key == KeyEvent.KEYCODE_META_RIGHT;
	}
}
