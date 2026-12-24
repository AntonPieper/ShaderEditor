package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.imageview.ShapeableImageView;

/** A picture as wide as its place, in the shape Last opened's have. */
public class WidePicture extends ShapeableImageView {
	public WidePicture(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getSize(widthSpec);
		super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(
				width * 82 / 97, MeasureSpec.EXACTLY));
	}
}
