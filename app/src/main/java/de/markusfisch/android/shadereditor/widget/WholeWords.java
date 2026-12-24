package de.markusfisch.android.shadereditor.widget;

import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.R;

import java.text.BreakIterator;

/**
 * A word of the app is never broken nor cut: where one is wider than the
 * line it has, the text is set just small enough for it. A text of several
 * words takes the next line instead, as ever.
 */
public final class WholeWords {
	private WholeWords() {
	}

	/**
	 * The size in px, at most size, at which every word of view's text
	 * stands on a line of room px.
	 */
	static float size(@NonNull TextView view, float size, int room) {
		String text = view.getText().toString();
		BreakIterator breaks = BreakIterator.getLineInstance(
				view.getTextLocale());
		breaks.setText(text);
		var paint = new android.text.TextPaint(view.getPaint());
		paint.setTextSize(size);
		float widest = 0;
		int start = breaks.first();
		for (int end = breaks.next(); end != BreakIterator.DONE;
				end = breaks.next()) {
			// Android does not break a compound at its hyphen.
			if (end < text.length() && text.charAt(end - 1) == '-') {
				continue;
			}
			widest = Math.max(widest, paint.measureText(
					text.substring(start, end).trim()));
			start = end;
		}
		// A px spare, for what the layout rounds.
		return widest <= room || room <= 1
				? size
				: (float) Math.floor(size * (room - 1) / widest);
	}

	/** Set view to what size() says for the width of widthSpec. */
	static void fit(@NonNull TextView view, float size, int widthSpec) {
		if (View.MeasureSpec.getMode(widthSpec) ==
				View.MeasureSpec.UNSPECIFIED) {
			return;
		}
		float wanted = size(view, size, View.MeasureSpec.getSize(widthSpec) -
				view.getCompoundPaddingLeft() -
				view.getCompoundPaddingRight());
		if (wanted != view.getTextSize()) {
			view.setTextSize(TypedValue.COMPLEX_UNIT_PX, wanted);
		}
	}

	/**
	 * For a view that cannot be a {@link WholeWordsTextView}, as the title
	 * of a dialog or of a setting: its room is its parent's, as the view is
	 * only as wide as its text. Safe to call again for a recycled view.
	 */
	public static void keep(@NonNull TextView view) {
		if (view.getTag(R.id.whole_words) != null) {
			return;
		}
		float size = view.getTextSize();
		view.setTag(R.id.whole_words, size);
		view.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			View parent = (View) view.getParent();
			float wanted = size(view, size, parent.getWidth() -
					parent.getPaddingLeft() - parent.getPaddingRight() -
					view.getCompoundPaddingLeft() -
					view.getCompoundPaddingRight());
			if (wanted != view.getTextSize()) {
				view.post(() -> view.setTextSize(TypedValue.COMPLEX_UNIT_PX,
						wanted));
			}
		});
	}
}
