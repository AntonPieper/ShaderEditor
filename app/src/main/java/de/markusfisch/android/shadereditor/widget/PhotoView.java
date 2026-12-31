package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

/**
 * A picture as wide as there is room, or as its maxHeight allows, so that its
 * background's round corners are its own. It keeps its place while it has none.
 */
public final class PhotoView extends AppCompatImageView {
	private int maxHeight = Integer.MAX_VALUE;

	public PhotoView(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		maxHeight = getMaxHeight();
		setClipToOutline(true);
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		int width = MeasureSpec.getSize(widthMeasureSpec);
		Drawable picture = getDrawable();
		if (picture == null || picture.getIntrinsicHeight() < 1) {
			setMeasuredDimension(width, maxHeight);
			return;
		}
		double ratio = (double) picture.getIntrinsicWidth() /
				picture.getIntrinsicHeight();
		width = (int) Math.max(1, Math.min(width, maxHeight * ratio));
		setMeasuredDimension(width, (int) Math.max(1, width / ratio));
	}
}
