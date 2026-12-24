package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * The hairline above the passes, and on it what they take together, on
 * the scale of the steps in {@link PassList}: it ends where the last step
 * does. A mark says where the time for a frame ends once they take more.
 */
public class FrameDivider extends View {
	private final Paint hairline = new Paint();
	private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final float dp = getResources().getDisplayMetrics().density;
	private final int thickness = getResources().getDimensionPixelSize(
			R.dimen.se_hairline);
	@Nullable
	private FrameSteps steps;
	private float start;

	public FrameDivider(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		hairline.setColor(MaterialColors.getColor(this,
				com.google.android.material.R.attr.colorOutlineVariant));
		bar.setColor(MaterialColors.getColor(this,
				com.google.android.material.R.attr.colorOnSurface));
	}

	/** Show steps from start, in pixels; the hairline alone for null. */
	public void setSteps(@Nullable FrameSteps steps, float start) {
		this.steps = steps;
		this.start = start;
		invalidate();
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		int top = (getHeight() - thickness) / 2;
		canvas.drawRect(0, top, getWidth(), top + thickness, hairline);
		if (steps == null || steps.total() <= 0) {
			return;
		}
		float middle = top + thickness / 2f;
		float width = PassList.stepsEnd(this) - start;
		PassList.drawStep(canvas, bar, dp, start, width, 0, steps.total(),
				middle);
		if (steps.budget() < 1) {
			float x = start + steps.budget() * width;
			canvas.drawRect(x - dp, middle - 6 * dp, x + dp, middle + 6 * dp,
					bar);
		}
	}
}
