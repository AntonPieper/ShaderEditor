package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** A photo that is moved and zoomed under a frame of a given shape. */
public final class PhotoFrameView extends ScalingImageView {
	private final Paint line = new Paint();
	private final Paint thirds = new Paint();
	private final Paint dim = new Paint();
	private final float density =
			getResources().getDisplayMetrics().density;
	private double ratio = 1;
	// What comes into the frame once the view has a size.
	private RectF asked;

	public PhotoFrameView(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		setScaleType(ScaleType.CENTER_CROP);
		line.setStyle(Paint.Style.STROKE);
		line.setStrokeWidth(2 * density);
		line.setColor(0xffffffff);
		thirds.setColor(0x80ffffff);
		thirds.setStrokeWidth(density);
		dim.setColor(0xa0000000);
	}

	/**
	 * Lay a frame ratio times as wide as high over the photo, with cut in
	 * it, 0 to 1 of the photo; null for the most of its middle.
	 */
	public void setFrame(double ratio, @Nullable RectF cut) {
		this.ratio = ratio;
		place(cut);
	}

	/** What is in the frame, 0 to 1 of the photo. */
	@NonNull
	public RectF cut() {
		return !getBounds().isEmpty() ? getNormalizedRectInBounds()
				: asked != null ? asked : new RectF(0, 0, 1, 1);
	}

	@Override
	protected void layoutImage(boolean changed, int left, int top, int right,
			int bottom) {
		if (changed) {
			place(getBounds().isEmpty() || getDrawable() == null ? asked
					: cut());
		}
	}

	private void place(@Nullable RectF cut) {
		if (getWidth() == 0 || getHeight() == 0) {
			asked = cut;
			return;
		}
		float room = 24 * density;
		double width = Math.max(1, Math.min(getWidth() - 2 * room,
				(getHeight() - 2 * room) * ratio));
		double height = width / ratio;
		float left = (float) (getWidth() - width) / 2;
		float top = (float) (getHeight() - height) / 2;
		setBounds(left, top, left + (float) width, top + (float) height);
		Drawable photo = getDrawable();
		if (cut == null || photo == null) {
			center(getBounds());
			return;
		}
		Matrix matrix = new Matrix();
		float scale = (float) width / cut.width() / photo.getIntrinsicWidth();
		matrix.setScale(scale, scale);
		matrix.postTranslate(
				left - cut.left * photo.getIntrinsicWidth() * scale,
				top - cut.top * photo.getIntrinsicHeight() * scale);
		setImageMatrix(matrix);
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (getDrawable() == null) {
			return;
		}
		RectF at = getBounds();
		canvas.drawRect(0, 0, getWidth(), at.top, dim);
		canvas.drawRect(0, at.bottom, getWidth(), getHeight(), dim);
		canvas.drawRect(0, at.top, at.left, at.bottom, dim);
		canvas.drawRect(at.right, at.top, getWidth(), at.bottom, dim);
		for (int i = 1; i < 3; ++i) {
			float x = at.left + at.width() * i / 3;
			float y = at.top + at.height() * i / 3;
			canvas.drawLine(x, at.top, x, at.bottom, thirds);
			canvas.drawLine(at.left, y, at.right, y, thirds);
		}
		canvas.drawRect(at, line);
	}
}
