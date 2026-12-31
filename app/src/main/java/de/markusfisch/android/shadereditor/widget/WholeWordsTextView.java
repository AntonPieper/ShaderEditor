package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.util.TypedValue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.textview.MaterialTextView;

/**
 * Its words stay whole: where one is wider than the line it has, the text
 * is set just small enough for it. A text of several words takes the next
 * line instead, as ever.
 */
public final class WholeWordsTextView extends MaterialTextView {
	// As the layout asks for it, before any word made it smaller.
	private final float size;

	public WholeWordsTextView(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		size = getTextSize();
	}

	// A text view of a set width takes another text of the same height
	// without being measured again.
	@Override
	protected void onTextChanged(CharSequence text, int start, int before,
			int after) {
		super.onTextChanged(text, start, before, after);
		requestLayout();
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int room = MeasureSpec.getSize(widthSpec) - getCompoundPaddingLeft() -
				getCompoundPaddingRight();
		if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED &&
				room > 0) {
			float wanted = fitting(room);
			if (wanted != getTextSize()) {
				setTextSize(TypedValue.COMPLEX_UNIT_PX, wanted);
			}
		}
		super.onMeasure(widthSpec, heightSpec);
	}

	// The largest size, down to half, at which the lines Android lays out
	// in room px end between words.
	private float fitting(int room) {
		CharSequence text = getText();
		TextPaint paint = new TextPaint(getPaint());
		float at = size;
		for (; at > size / 2; --at) {
			paint.setTextSize(at);
			if (!breaksAWord(StaticLayout.Builder
					.obtain(text, 0, text.length(), paint, room)
					.setBreakStrategy(getBreakStrategy())
					.setHyphenationFrequency(getHyphenationFrequency())
					.build())) {
				break;
			}
		}
		return at;
	}

	private static boolean breaksAWord(Layout layout) {
		CharSequence text = layout.getText();
		for (int i = 0; i < layout.getLineCount() - 1; ++i) {
			int end = layout.getLineEnd(i);
			char last = text.charAt(end - 1);
			// Chinese breaks between any two of its signs.
			// A zero width space marks where a word may part.
			if (!Character.isWhitespace(last) && last != '-' &&
					last != '\u200B' &&
					!Character.isIdeographic(last) &&
					!Character.isIdeographic(text.charAt(end))) {
				return true;
			}
		}
		return false;
	}
}
