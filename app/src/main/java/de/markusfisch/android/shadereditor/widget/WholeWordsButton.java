package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;

/** Its words stay whole, see {@link WholeWords}. */
public final class WholeWordsButton extends MaterialButton {
	// As the layout asks for it, before any word made it smaller.
	private final float size;

	public WholeWordsButton(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		size = getTextSize();
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		WholeWords.fit(this, size, widthSpec);
		super.onMeasure(widthSpec, heightSpec);
	}
}
