package de.markusfisch.android.shadereditor.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.MaterialColors;

import java.util.Objects;

import de.markusfisch.android.shadereditor.R;

/**
 * The picture of the shader on its way from the bar to the large one of the
 * open sheet. On the way it is the stored picture, which grows with the
 * finger; once the sheet stands and the running picture is drawn in the
 * same place behind the window, the stored one fades and leaves a hole. The
 * two are the same cut of the picture. Others say where it starts, where it
 * ends, and how far it is. It only draws, so that nothing is laid out while
 * it moves.
 */
public final class SheetPicture extends View {
	/**
	 * Until the picture is so far, the name beside it is there: it grows
	 * to its own height first.
	 */
	public static final float NAMED = .08f;
	private static final long FADE = 100;

	private final RectF from = new RectF();
	private final RectF to = new RectF();
	private final RectF at = new RectF();
	private final RectF seen = new RectF();
	private final RectF cropped = new RectF();
	private final Path shape = new Path();
	private final Paint picturePaint = new Paint(Paint.FILTER_BITMAP_FLAG |
			Paint.ANTI_ALIAS_FLAG);
	private final Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint fade = new Paint();
	private final int empty;
	private final int code;
	private final int disc;
	private final float dp;
	@Nullable
	private Bitmap picture;
	@Nullable
	private Drawable sign;
	private int signIcon;
	private boolean onlySign;
	// How much of the running picture is seen, and what fades it in.
	private float through;
	@Nullable
	private ValueAnimator fading;
	private boolean sideways;
	private Runnable onPlaced = () -> {
	};
	private float progress;
	private int scrolled;
	private int tone;

	public SheetPicture(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
		dp = getResources().getDisplayMetrics().density;
		hole.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
		empty = ContextCompat.getColor(context, R.color.se_picture_mat);
		disc = ContextCompat.getColor(context, R.color.sheet_disc);
		code = MaterialColors.getColor(this, com.google.android.material.R
				.attr.colorSecondaryContainer);
	}

	/** Take the stored picture, null for none. */
	public void setPicture(@Nullable Bitmap picture) {
		this.picture = picture;
		invalidate();
	}

	/** Take what is told when the large place is another one. */
	public void setOnPlaced(@NonNull Runnable placed) {
		onPlaced = placed;
	}

	@Nullable
	public Bitmap getPicture() {
		return picture;
	}

	/**
	 * Take what the sign on the picture says a tap does; only for the way
	 * back to the code, which stands on a ground of its own in the bar.
	 */
	public void setSign(@DrawableRes int icon, boolean only) {
		if (icon != signIcon || only != onlySign) {
			signIcon = icon;
			onlySign = only;
			sign = Objects.requireNonNull(AppCompatResources.getDrawable(
					getContext(), icon)).mutate();
			sign.setTint(Color.WHITE);
			invalidate();
		}
	}

	/** The running picture is in the large place, behind the window. */
	public void showLive(boolean fades) {
		stopFading();
		if (!fades) {
			setThrough(1);
			return;
		}
		fading = ValueAnimator.ofFloat(through, 1);
		fading.setDuration(FADE);
		fading.addUpdateListener(a -> setThrough((float)
				a.getAnimatedValue()));
		fading.start();
	}

	/** From the next frame on the stored picture is all that is seen. */
	public void showStored() {
		stopFading();
		setThrough(0);
	}

	private void stopFading() {
		if (fading != null) {
			fading.cancel();
			fading = null;
		}
	}

	private void setThrough(float through) {
		if (through != this.through) {
			this.through = through;
			invalidate();
		}
	}

	@Override
	protected void onDetachedFromWindow() {
		stopFading();
		super.onDetachedFromWindow();
	}

	/** The large place, {left, top, right, bottom} of 1; null before. */
	@Nullable
	public float[] getPart() {
		return to.isEmpty() || getWidth() == 0 || getHeight() == 0 ? null
				: new float[]{to.left / getWidth(), to.top / getHeight(),
						to.right / getWidth(), to.bottom / getHeight()};
	}

	/** Where the picture is that far on its way, in the sheet. */
	@NonNull
	public RectF at(float p) {
		float beside = Math.max(0, (p - NAMED) / (1 - NAMED));
		at.set(mix(from.left, to.left, beside), mix(from.top, to.top, p),
				mix(from.right, to.right, beside),
				mix(from.bottom, to.bottom, p));
		return at;
	}

	/** Take the ground the large picture fades into. */
	public void setTone(@ColorInt int tone) {
		this.tone = tone;
		shadeEnd();
		invalidate();
	}

	/**
	 * Take the place in the bar and the large one; sideways where what
	 * goes with the picture is beside it, not under it.
	 */
	public void setPlaces(@NonNull RectF from, @NonNull RectF to,
			boolean sideways) {
		if (!from.equals(this.from) || !to.equals(this.to) ||
				sideways != this.sideways) {
			this.from.set(from);
			this.to.set(to);
			this.sideways = sideways;
			shadeEnd();
			invalidate();
			onPlaced.run();
		}
	}

	/** Take how far the sheet is open, and how far its content scrolled. */
	public void lay(float progress, int scrolled) {
		if (progress != this.progress || scrolled != this.scrolled) {
			this.progress = progress;
			this.scrolled = scrolled;
			invalidate();
		}
	}

	// Its last fifth goes over into the ground.
	private void shadeEnd() {
		int clear = ColorUtils.setAlphaComponent(tone, 0);
		fade.setShader(sideways
				? new LinearGradient(to.left + to.width() * .8f, 0, to.right,
						0, clear, tone, Shader.TileMode.CLAMP)
				: new LinearGradient(0, to.top + to.height() * .8f, 0,
						to.bottom, clear, tone, Shader.TileMode.CLAMP));
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		if (from.isEmpty()) {
			return;
		}
		float p = progress;
		at(p);
		// What scrolls slides over the picture, which stays: the running
		// one cannot move.
		seen.set(at.left, at.top, at.right, at.bottom - scrolled * p);
		if (seen.isEmpty()) {
			return;
		}
		int saved = canvas.save();
		shape.rewind();
		float corner = 10 * dp * (1 - p);
		shape.addRoundRect(seen, corner, corner, Path.Direction.CW);
		canvas.clipPath(shape);
		if (through > 0) {
			canvas.drawRect(at, hole);
		}
		drawStored(canvas, 1 - through);
		if (onlySign) {
			fill.setColor(code);
			fill.setAlpha(Math.round(255 * (1 - p)));
			canvas.drawRect(at, fill);
		} else if (p < 1) {
			// So that the sign is seen on any picture.
			fill.setColor(Color.BLACK);
			fill.setAlpha(Math.round(255 * .44f * (1 - p)));
			canvas.drawRect(at, fill);
		}
		canvas.restoreToCount(saved);
		if (p > 0) {
			canvas.save();
			canvas.translate(0, -scrolled * p);
			fade.setAlpha(Math.round(255 * p));
			// One more pixel: no line of the picture is left at its edge.
			canvas.drawRect(to.left, to.top, to.right + 1, to.bottom + 1,
					fade);
			canvas.restore();
		}
		drawSign(canvas, p);
	}

	private void drawStored(@NonNull Canvas canvas, float alpha) {
		if (alpha <= 0) {
			return;
		}
		if (picture == null) {
			fill.setColor(empty);
			fill.setAlpha(Math.round(255 * alpha));
			canvas.drawRect(at, fill);
			return;
		}
		float scale = Math.max(at.width() / picture.getWidth(),
				at.height() / picture.getHeight());
		float width = picture.getWidth() * scale / 2;
		float height = picture.getHeight() * scale / 2;
		cropped.set(at.centerX() - width, at.centerY() - height,
				at.centerX() + width, at.centerY() + height);
		picturePaint.setAlpha(Math.round(255 * alpha));
		canvas.drawBitmap(picture, null, cropped, picturePaint);
	}

	// From the middle of the small picture to the lower end of the large one.
	private void drawSign(@NonNull Canvas canvas, float p) {
		if (sign == null) {
			return;
		}
		float x = mix(seen.centerX(), seen.right - (sideways
				? seen.width() * .2f + 20 * dp : 36 * dp), p);
		float y = mix(seen.centerY(), seen.bottom - (sideways
				? 36 * dp : seen.height() * .2f + 20 * dp), p);
		if (p > 0) {
			fill.setColor(disc);
			fill.setAlpha(Math.round(Color.alpha(disc) * p));
			canvas.drawCircle(x, y, 20 * dp, fill);
		}
		int half = Math.round(12 * dp);
		int left = Math.round(x) - half;
		int top = Math.round(y) - half;
		sign.setBounds(left, top, left + 2 * half, top + 2 * half);
		sign.draw(canvas);
	}

	private static float mix(float a, float b, float p) {
		return a + (b - a) * p;
	}
}
