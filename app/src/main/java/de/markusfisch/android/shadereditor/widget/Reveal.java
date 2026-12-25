package de.markusfisch.android.shadereditor.widget;

import android.view.View;
import android.widget.HorizontalScrollView;

import androidx.annotation.NonNull;

/** Brings what is chosen in a row that scrolls sideways into sight. */
final class Reveal {
	private Reveal() {
	}

	/**
	 * Scroll row so that item, a child of its content, is in its middle, but
	 * only where it is not whole in sight already: what was tapped stays
	 * under the finger.
	 */
	static void middle(@NonNull HorizontalScrollView row, @NonNull View item) {
		int from = row.getScrollX();
		int width = row.getWidth() - row.getPaddingLeft() -
				row.getPaddingRight();
		if (item.getLeft() < from || item.getRight() > from + width) {
			row.scrollTo(item.getLeft() - (width - item.getWidth()) / 2, 0);
		}
	}
}
