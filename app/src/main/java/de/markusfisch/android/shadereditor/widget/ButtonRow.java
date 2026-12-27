package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Buttons side by side at the end of a row, or one under another, each
 * at the end, when they do not fit side by side with their whole text,
 * as a dialog's buttons are stacked. A field that takes the rest of the
 * row ({@code layout_weight}) takes a line of its own then; it fits beside
 * the buttons while its hint does. Several such share the row evenly,
 * where the widest fits its share.
 */
public final class ButtonRow extends LinearLayout {
	private final List<View> fields = new ArrayList<>();
	private boolean stacks = true;
	private int wanted;
	// The width the field may shrink to before the row stacks, or 0.
	private int shrinks;

	public ButtonRow(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		for (int i = 0; i < getChildCount(); ++i) {
			if (((LayoutParams) getChildAt(i).getLayoutParams()).weight > 0) {
				fields.add(getChildAt(i));
			}
		}
	}

	/**
	 * The field, a text on one line that is cut where it is long, needs no
	 * more than width px before the buttons go below; 0 for all it says.
	 */
	public void setShrinks(int width) {
		if (shrinks != width) {
			shrinks = width;
			requestLayout();
		}
	}

	/** Whether it may take a second line; not where there is no height. */
	void setStacks(boolean stacks) {
		this.stacks = stacks;
	}

	/**
	 * How tall it is at width px with padding px beside its children, from
	 * the sizes of its last measure, where it may stack.
	 */
	int heightAt(int width, int padding) {
		int tallest = 0;
		int sum = 0;
		for (int i = 0; i < getChildCount(); ++i) {
			View child = getChildAt(i);
			if (child.getVisibility() != GONE) {
				tallest = Math.max(tallest, child.getMeasuredHeight());
				sum += child.getMeasuredHeight();
			}
		}
		int height = wanted + padding <= width ? tallest : sum;
		return Math.max(height, getSuggestedMinimumHeight()) +
				getPaddingTop() + getPaddingBottom();
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		wanted = wanted();
		boolean beside = !stacks ||
				MeasureSpec.getMode(widthMeasureSpec) ==
						MeasureSpec.UNSPECIFIED ||
				wanted + getPaddingLeft() + getPaddingRight() <=
						MeasureSpec.getSize(widthMeasureSpec);
		setOrientation(beside ? HORIZONTAL : VERTICAL);
		for (View field : fields) {
			LayoutParams params = (LayoutParams) field.getLayoutParams();
			params.width = beside ? 0 : LayoutParams.MATCH_PARENT;
			params.weight = beside ? 1 : 0;
		}
		super.onMeasure(widthMeasureSpec, heightMeasureSpec);
	}

	// The width of the children side by side, whole. A field counts with
	// its hint, not with what was typed into it.
	private int wanted() {
		int width = 0;
		int widest = 0;
		int shares = 0;
		int unspecified = MeasureSpec.makeMeasureSpec(0,
				MeasureSpec.UNSPECIFIED);
		for (int i = 0, n = getChildCount(); i < n; ++i) {
			View child = getChildAt(i);
			if (child.getVisibility() == GONE) {
				continue;
			}
			child.measure(unspecified, unspecified);
			LayoutParams params = (LayoutParams) child.getLayoutParams();
			int one = (child instanceof TextInputLayout input
					? hintWidth(input.getEditText())
					: fields.contains(child) && shrinks > 0
					? Math.min(shrinks, child.getMeasuredWidth())
					: child.getMeasuredWidth()) + params.leftMargin +
					params.rightMargin;
			if (fields.contains(child)) {
				widest = Math.max(widest, one);
				++shares;
			} else {
				width += one;
			}
		}
		return width + shares * widest;
	}

	private static int hintWidth(@NonNull EditText field) {
		return (int) Math.ceil(field.getPaint().measureText(
				String.valueOf(field.getHint()))) +
				field.getCompoundPaddingLeft() +
				field.getCompoundPaddingRight() + 1;
	}
}
