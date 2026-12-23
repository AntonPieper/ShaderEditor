package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;

/**
 * The names that scroll in the row of files: none is wider than what shows
 * of them, so a long one is cut in the middle and not at the screen's edge.
 */
public final class FileNames extends LinearLayout {
	public FileNames(@NonNull Context context,
			@Nullable AttributeSet attributes) {
		super(context, attributes);
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		// A scroll view does not limit the width, but tells its own.
		int room = MeasureSpec.getSize(widthSpec);
		if (room > 0) {
			int most = Math.min(room, getResources()
					.getDimensionPixelSize(R.dimen.strip_word_max_width));
			for (int i = 0; i < getChildCount(); ++i) {
				TextView name = (TextView) getChildAt(i);
				if (name.getMaxWidth() != most) {
					name.setMaxWidth(most);
				}
			}
		}
		super.onMeasure(widthSpec, heightSpec);
	}
}
