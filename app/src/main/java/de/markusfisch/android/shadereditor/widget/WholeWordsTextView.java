package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.textview.MaterialTextView;

/** Its words stay whole, see {@link WholeWords}. */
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
		WholeWords.fit(this, size, widthSpec);
		super.onMeasure(widthSpec, heightSpec);
	}
}
