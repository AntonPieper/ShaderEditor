package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;

import de.markusfisch.android.shadereditor.R;

/**
 * What the open sheet scrolls. It is as high as its first screen, up to
 * Last opened: what stands below makes it longer and never higher, so
 * that the sheet and the shader above it stay where they are.
 */
public class SheetScrollView extends NestedScrollView {
	public SheetScrollView(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		super.onMeasure(widthSpec, heightSpec);
		View rest = findViewById(R.id.sheet_rest);
		if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY ||
				rest.getVisibility() == GONE) {
			return;
		}
		int first = getChildAt(0).getMeasuredHeight() + getPaddingTop() +
				getPaddingBottom() - findViewById(R.id.sheet_more_shaders)
						.getMeasuredHeight();
		if (first < getMeasuredHeight()) {
			setMeasuredDimension(getMeasuredWidth(), first);
		}
	}

	// The sheet clips nothing, as the name grows out of the bar: what is
	// scrolled away must not stand over the shader, nor under the signs,
	// for which sideways the padding leaves room. The ground stays whole.
	@Override
	protected void dispatchDraw(@NonNull Canvas canvas) {
		int saved = canvas.save();
		if (getScrollY() > 0) {
			canvas.clipRect(getScrollX(), getScrollY() + getPaddingTop(),
					getScrollX() + getWidth(), getScrollY() + getHeight());
		}
		super.dispatchDraw(canvas);
		canvas.restoreToCount(saved);
	}

	// It fades where it goes under the upper end, not at the foot, where
	// the next heading looks in.
	@Override
	protected float getBottomFadingEdgeStrength() {
		return 0;
	}
}
