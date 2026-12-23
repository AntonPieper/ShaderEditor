package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.button.MaterialButtonToggleGroup;

/**
 * A choice's words side by side in equal shares, or each below the other
 * where one of them would be cut so.
 */
final class Choices extends MaterialButtonToggleGroup {
	Choices(@NonNull Context context) {
		super(context);
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		int words = 0;
		float widest = 0;
		for (int i = 0; i < getChildCount(); ++i) {
			// The group has a hidden button of its own.
			if (getChildAt(i).getVisibility() != View.GONE) {
				TextView word = (TextView) getChildAt(i);
				++words;
				widest = Math.max(widest, Layout.getDesiredWidth(
						word.getText(), word.getPaint()) +
						word.getCompoundPaddingLeft() +
						word.getCompoundPaddingRight());
			}
		}
		// A row measures with no width first, for the baseline.
		boolean beside = MeasureSpec.getMode(widthMeasureSpec) ==
				MeasureSpec.UNSPECIFIED ||
				beside(MeasureSpec.getSize(widthMeasureSpec), words, widest);
		setOrientation(beside ? HORIZONTAL : VERTICAL);
		for (int i = 0; i < getChildCount(); ++i) {
			LayoutParams params = (LayoutParams) getChildAt(i)
					.getLayoutParams();
			params.width = beside ? 0 : ViewGroup.LayoutParams.MATCH_PARENT;
			params.weight = beside ? 1 : 0;
		}
		super.onMeasure(widthMeasureSpec, heightMeasureSpec);
	}

	/** Whether words, the widest so wide, each have room in their share. */
	static boolean beside(int width, int words, float widest) {
		return widest * words <= width;
	}
}
