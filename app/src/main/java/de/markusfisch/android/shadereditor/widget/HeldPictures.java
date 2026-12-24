package de.markusfisch.android.shadereditor.widget;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Tiles;

/**
 * The pictures of what a folder holds, as {@link Tiles#place} places
 * them. One not decoded yet leaves its place free.
 */
public final class HeldPictures extends Drawable {
	private final List<Bitmap> pictures;
	private final BitmapShader[] shaders;
	private final RectF[] places;
	private final int gap;
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG |
			Paint.FILTER_BITMAP_FLAG);

	/**
	 * @param pictures null for one not decoded yet
	 */
	public HeldPictures(@NonNull Resources resources,
			@NonNull List<Bitmap> pictures) {
		this.pictures = pictures;
		shaders = new BitmapShader[pictures.size()];
		places = new RectF[shaders.length];
		for (int i = 0; i < shaders.length; ++i) {
			if (pictures.get(i) != null) {
				shaders[i] = new BitmapShader(pictures.get(i),
						Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
			}
		}
		gap = resources.getDimensionPixelSize(R.dimen.tile_gap);
	}

	// Cut from the middle of each picture.
	@Override
	protected void onBoundsChange(@NonNull Rect bounds) {
		Matrix matrix = new Matrix();
		for (int i = 0; i < shaders.length; ++i) {
			if (shaders[i] == null) {
				continue;
			}
			int[] at = Tiles.place(i, bounds.width(),
					bounds.height(), gap);
			float left = bounds.left + at[0];
			float top = bounds.top + at[1];
			places[i] = new RectF(left, top, left + at[2], top + at[3]);
			int width = pictures.get(i).getWidth();
			int height = pictures.get(i).getHeight();
			float scale = Math.max((float) at[2] / width,
					(float) at[3] / height);
			matrix.setScale(scale, scale);
			matrix.postTranslate(left + (at[2] - width * scale) / 2,
					top + (at[3] - height * scale) / 2);
			shaders[i].setLocalMatrix(matrix);
		}
	}

	@Override
	public void draw(@NonNull Canvas canvas) {
		for (int i = 0; i < shaders.length; ++i) {
			if (places[i] != null) {
				paint.setShader(shaders[i]);
				canvas.drawRoundRect(places[i], gap, gap, paint);
			}
		}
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
