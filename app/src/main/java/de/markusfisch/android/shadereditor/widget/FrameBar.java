package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * What the passes take of a frame, as one stacked bar between the time of
 * all and the rows, in the place of the line that parts them. Without
 * parts it is that line. The colours are those of the marks in the rows.
 */
public class FrameBar extends View {
	/** Told of the row whose part is tapped. */
	public interface OnPass {
		void onPass(int row);
	}

	private final float dp = getResources().getDisplayMetrics().density;
	private final int[] colors = new int[FrameParts.COLORS];
	private final int small = MaterialColors.getColor(this,
			com.google.android.material.R.attr.colorOutline);
	private final int line = MaterialColors.getColor(this,
			com.google.android.material.R.attr.colorOutlineVariant);
	private final int mark = MaterialColors.getColor(this,
			com.google.android.material.R.attr.colorOnSurface);
	private final int track = ColorUtils.setAlphaComponent(mark, 36);
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Path outline = new Path();
	private final RectF bar = new RectF();
	private final int slop;
	@Nullable
	private FrameParts parts;
	@Nullable
	private FrameParts.Part lit;
	@Nullable
	private OnPass onPass;
	private float downX;
	private float downY;

	public FrameBar(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		slop = ViewConfiguration.get(context).getScaledTouchSlop();
		TypedArray array = getResources().obtainTypedArray(
				R.array.pass_colors);
		for (int i = 0; i < colors.length; ++i) {
			colors[i] = array.getColor(i, 0);
		}
		array.recycle();
	}

	/**
	 * Show parts, those of other passes than chosen a little paler, or
	 * all alike for -1; the line alone for null. Nothing is laid out.
	 */
	public void setParts(@Nullable FrameParts parts, int chosen) {
		this.parts = parts;
		lit = parts != null ? parts.part(chosen) : null;
		invalidate();
	}

	public void setOnPass(@NonNull OnPass onPass) {
		this.onPass = onPass;
	}

	/** The colour of a slot of {@link FrameParts}. */
	public int color(int slot) {
		return slot >= 0 ? colors[slot] : small;
	}

	/** The bar itself, in this view. */
	@NonNull
	RectF bar() {
		return bar;
	}

	@Override
	protected void onSizeChanged(int width, int height, int oldWidth,
			int oldHeight) {
		float margin = getResources().getDimension(R.dimen.se_margin_screen);
		bar.set(margin, 4 * dp, width - margin, 16 * dp);
		outline.reset();
		outline.addRoundRect(bar, 4 * dp, 4 * dp, Path.Direction.CW);
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		if (parts == null) {
			float height = getResources().getDimension(R.dimen.se_hairline);
			float top = Math.round(12 * dp);
			paint.setColor(line);
			canvas.drawRect(0, top, getWidth(), top + height, paint);
			return;
		}
		canvas.save();
		canvas.clipPath(outline);
		float end = bar.left;
		for (var part : parts.parts()) {
			end = x(part.end());
			paint.setColor(color(part.slot()));
			if (lit != null && part != lit) {
				paint.setAlpha(128);
			}
			// The gap belongs to the part before it.
			canvas.drawRect(x(part.start()), bar.top, end - 1.5f * dp,
					bar.bottom, paint);
		}
		paint.setColor(track);
		canvas.drawRect(end, bar.top, bar.right, bar.bottom, paint);
		canvas.restore();
		if (parts.budget() < 1) {
			float x = x(parts.budget());
			paint.setColor(mark);
			canvas.drawRect(x - dp, bar.top - 3 * dp, x + dp,
					bar.bottom + 3 * dp, paint);
		}
	}

	// Taps of the line of text above come here too: 12 dp are too few for
	// a finger. For a screen reader the rows are what is chosen.
	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(@NonNull MotionEvent event) {
		if (parts == null || onPass == null) {
			return false;
		}
		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_DOWN -> {
				downX = event.getX();
				downY = event.getRawY();
			}
			case MotionEvent.ACTION_UP -> {
				int pass = parts.passAt((event.getX() - bar.left) / bar.width(),
						12 * dp / bar.width());
				if (pass >= 0 && Math.hypot(event.getX() - downX,
						event.getRawY() - downY) <= slop) {
					onPass.onPass(pass);
				}
			}
			default -> {
			}
		}
		return true;
	}

	private float x(float share) {
		return bar.left + share * bar.width();
	}
}
