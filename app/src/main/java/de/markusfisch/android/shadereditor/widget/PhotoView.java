package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

import java.util.Objects;

/**
 * A picture as wide as there is room, or as its maxHeight allows, so that its
 * background's round corners are its own. It keeps its place while it has none.
 */
public final class PhotoView extends AppCompatImageView {
	private int maxHeight = Integer.MAX_VALUE;
	private Bitmap photo;
	private RectF cut;

	public PhotoView(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		maxHeight = getMaxHeight();
		setClipToOutline(true);
	}

	/** Show the part cut of photo, 0 to 1 of it, or all where it is null. */
	public void show(@Nullable Bitmap photo, @Nullable RectF cut) {
		if (photo == this.photo && Objects.equals(cut, this.cut)) {
			return;
		}
		this.photo = photo;
		this.cut = cut;
		setImageBitmap(photo == null || cut == null ? photo
				: part(photo, cut));
	}

	private static Bitmap part(Bitmap photo, RectF cut) {
		int left = (int) (cut.left * photo.getWidth());
		int top = (int) (cut.top * photo.getHeight());
		return Bitmap.createBitmap(photo, left, top,
				Math.max(1, (int) (cut.right * photo.getWidth()) - left),
				Math.max(1, (int) (cut.bottom * photo.getHeight()) - top));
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
