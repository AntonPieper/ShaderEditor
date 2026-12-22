package de.markusfisch.android.shadereditor.widget;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * A picture cut to the square it is drawn in, as an image view with
 * centerCrop does, with rounded corners; for the icon of a chip.
 */
final class PictureIcon extends Drawable {
	private final Bitmap bitmap;
	private final float radius;
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG |
			Paint.FILTER_BITMAP_FLAG);
	private final BitmapShader shader;
	private final Matrix matrix = new Matrix();
	private final RectF rect = new RectF();

	PictureIcon(@NonNull Bitmap bitmap, float radius) {
		this.bitmap = bitmap;
		this.radius = radius;
		shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP,
				Shader.TileMode.CLAMP);
		paint.setShader(shader);
	}

	@Override
	protected void onBoundsChange(@NonNull android.graphics.Rect bounds) {
		float scale = Math.max(bounds.width() / (float) bitmap.getWidth(),
				bounds.height() / (float) bitmap.getHeight());
		matrix.setScale(scale, scale);
		matrix.postTranslate(
				bounds.left + (bounds.width() - bitmap.getWidth() * scale) / 2,
				bounds.top + (bounds.height() - bitmap.getHeight() * scale) / 2);
		shader.setLocalMatrix(matrix);
		rect.set(bounds);
	}

	@Override
	public void draw(@NonNull Canvas canvas) {
		canvas.drawRoundRect(rect, radius, radius, paint);
	}

	@Override
	public void setAlpha(int alpha) {
		paint.setAlpha(alpha);
	}

	@Override
	public void setColorFilter(@Nullable ColorFilter filter) {
		paint.setColorFilter(filter);
	}

	@Override
	public int getOpacity() {
		return PixelFormat.TRANSLUCENT;
	}
}
