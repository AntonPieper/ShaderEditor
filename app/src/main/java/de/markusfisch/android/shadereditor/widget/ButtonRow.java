package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Buttons side by side at the end of a row, or one under another, each
 * at the end, when they do not fit side by side with their whole text,
 * as a dialog's buttons are stacked. A field that takes the rest of the
 * row ({@code layout_weight}) takes a line of its own then; it fits beside
 * the buttons while its hint does.
 */
public final class ButtonRow extends LinearLayout {
	@Nullable
	private View field;
	private boolean stacks = true;

	public ButtonRow(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		for (int i = 0; i < getChildCount(); ++i) {
			if (((LayoutParams) getChildAt(i).getLayoutParams()).weight > 0) {
				field = getChildAt(i);
			}
		}
	}

	/** Whether it may take a second line; not where there is no height. */
	void setStacks(boolean stacks) {
		this.stacks = stacks;
	}

	/** How tall it is at width px, where it may stack. */
	int heightAt(int width) {
		int n = getChildCount();
		int[] widths = new int[n];
		int[] heights = new int[n];
		for (int i = 0; i < n; ++i) {
			widths[i] = getChildAt(i).getMeasuredWidth();
			heights[i] = getChildAt(i).getMeasuredHeight();
		}
		boolean beside = fits(MeasureSpec.makeMeasureSpec(width,
				MeasureSpec.EXACTLY));
		int height = 0;
		for (int i = 0; i < n; ++i) {
			View child = getChildAt(i);
			if (child.getVisibility() != GONE) {
				int one = child.getMeasuredHeight();
				height = beside ? Math.max(height, one) : height + one;
				// Asked outside a layout: the sizes stay as laid out.
				child.measure(MeasureSpec.makeMeasureSpec(widths[i],
								MeasureSpec.EXACTLY),
						MeasureSpec.makeMeasureSpec(heights[i],
								MeasureSpec.EXACTLY));
			}
		}
		return Math.max(height, getSuggestedMinimumHeight()) +
				getPaddingTop() + getPaddingBottom();
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		boolean beside = !stacks || fits(widthMeasureSpec);
		setOrientation(beside ? HORIZONTAL : VERTICAL);
		if (field != null) {
			LayoutParams params = (LayoutParams) field.getLayoutParams();
			params.width = beside ? 0 : LayoutParams.MATCH_PARENT;
			params.weight = beside ? 1 : 0;
		}
		super.onMeasure(widthMeasureSpec, heightMeasureSpec);
	}

	private boolean fits(int widthMeasureSpec) {
		if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
			return true;
		}
		int wanted = getPaddingLeft() + getPaddingRight();
		int unspecified = MeasureSpec.makeMeasureSpec(0,
				MeasureSpec.UNSPECIFIED);
		for (int i = 0, n = getChildCount(); i < n; ++i) {
			View child = getChildAt(i);
			if (child.getVisibility() == GONE) {
				continue;
			}
			child.measure(unspecified, unspecified);
			LayoutParams params = (LayoutParams) child.getLayoutParams();
			wanted += child.getMeasuredWidth() + params.leftMargin +
					params.rightMargin;
		}
		return wanted <= MeasureSpec.getSize(widthMeasureSpec);
	}
}
