package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.textfield.TextInputLayout;

/**
 * A sheet's content: what scrolls, and below it the button, which stays.
 * Where what is left, above a keyboard, is not high enough for the
 * focused field and the button, the button goes along with what scrolls,
 * and the field is in view. The first child is a NestedScrollView around
 * a LinearLayout, the second the button or its row.
 */
public final class SheetColumn extends LinearLayout {
	@Nullable
	private View foot;
	// Whether the field is still to be brought into view.
	private boolean moved;

	public SheetColumn(@NonNull Context context) {
		this(context, null);
	}

	public SheetColumn(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		setOrientation(VERTICAL);
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		super.onMeasure(widthMeasureSpec, heightMeasureSpec);
		if (foot == null) {
			foot = getChildAt(1);
			// As it gets lower, the scroll view scrolls to the field on its
			// own; animated, that would run on top of onLayout()'s scroll
			// and pass the field by.
			((NestedScrollView) getChildAt(0)).setSmoothScrollingEnabled(false);
		}
		View field = field();
		if (field == null) {
			// Moving the button would take the focus from it.
			return;
		}
		boolean along = MeasureSpec.getMode(heightMeasureSpec) !=
						MeasureSpec.UNSPECIFIED &&
				field.getMeasuredHeight() + height(foot) >
						MeasureSpec.getSize(heightMeasureSpec);
		ViewGroup to = along ? content() : this;
		if (foot.getParent() != to) {
			((ViewGroup) foot.getParent()).removeView(foot);
			to.addView(foot);
			moved = true;
			super.onMeasure(widthMeasureSpec, heightMeasureSpec);
		}
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
		moved |= h < oldh || oldh == 0;
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		super.onLayout(changed, l, t, r, b);
		View field = field();
		if (!moved || field == null) {
			return;
		}
		moved = false;
		NestedScrollView scroll = (NestedScrollView) getChildAt(0);
		Rect at = new Rect(0, 0, field.getWidth(), field.getHeight());
		content().offsetDescendantRectToMyCoords(field, at);
		// With the button along, to the end, else only as far as the
		// field needs, so that what says what this is stays; never past
		// the field's top.
		int to = foot.getParent() == this
				? at.bottom - scroll.getHeight()
				: content().getHeight() - scroll.getHeight();
		scroll.scrollTo(0, Math.max(0, Math.min(to, at.top)));
	}

	private ViewGroup content() {
		return (ViewGroup) ((ViewGroup) getChildAt(0)).getChildAt(0);
	}

	// The field that is typed into, with its frame, or null.
	@Nullable
	private View field() {
		View focused = findFocus();
		if (!(focused instanceof EditText)) {
			return null;
		}
		for (Object parent = focused.getParent(); parent != this &&
				parent instanceof View view; parent = view.getParent()) {
			if (view instanceof TextInputLayout) {
				return view;
			}
		}
		return focused;
	}

	private static int height(@NonNull View view) {
		MarginLayoutParams params = (MarginLayoutParams) view
				.getLayoutParams();
		return view.getMeasuredHeight() + params.topMargin +
				params.bottomMargin;
	}
}
