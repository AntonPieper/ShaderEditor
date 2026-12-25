package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;

/**
 * The way up, the path, and signs at the end, in a row. Where a part of the
 * path would break inside itself between them, as at large fonts, the path
 * has the whole width below them.
 */
public final class PathRow extends ViewGroup {
	private Breadcrumbs crumbs;
	private boolean below;

	public PathRow(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		crumbs = findViewById(R.id.navigation_path);
	}

	// The child that is no sign: the crumbs, and the line under them.
	private boolean isPath(@NonNull View child) {
		return child == crumbs.getParent();
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getSize(widthSpec);
		int signs = 0;
		int high = 0;
		for (int i = 0; i < getChildCount(); ++i) {
			View child = getChildAt(i);
			if (!isPath(child) && child.getVisibility() != GONE) {
				measureChild(child, widthSpec, heightSpec);
				signs += child.getMeasuredWidth();
				high = Math.max(high, child.getMeasuredHeight());
			}
		}
		View path = (View) crumbs.getParent();
		int margin = start(path);
		below = crumbs.widestPart() > width - signs - margin;
		path.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width - margin -
						(below ? 0 : signs)), MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightSpec),
						MeasureSpec.getMode(heightSpec) ==
								MeasureSpec.UNSPECIFIED
								? MeasureSpec.UNSPECIFIED
								: MeasureSpec.AT_MOST));
		int tall = path.getMeasuredHeight();
		setMeasuredDimension(width, below ? high + tall
				: Math.max(high, tall));
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		int left = 0;
		int right = getWidth();
		int high = 0;
		boolean before = true;
		for (int i = 0; i < getChildCount(); ++i) {
			View child = getChildAt(i);
			if (isPath(child)) {
				before = false;
			} else if (child.getVisibility() != GONE) {
				high = Math.max(high, child.getMeasuredHeight());
				if (before) {
					child.layout(left, 0, left + child.getMeasuredWidth(),
							child.getMeasuredHeight());
					left += child.getMeasuredWidth();
				}
			}
		}
		// Those behind the path, from the end.
		for (int i = getChildCount(); !isPath(getChildAt(--i)); ) {
			View child = getChildAt(i);
			if (child.getVisibility() != GONE) {
				child.layout(right - child.getMeasuredWidth(), 0, right,
						child.getMeasuredHeight());
				right -= child.getMeasuredWidth();
			}
		}
		View path = (View) crumbs.getParent();
		int x = start(path) + (below ? 0 : left);
		int y = below ? high : 0;
		path.layout(x, y, x + path.getMeasuredWidth(),
				y + path.getMeasuredHeight());
	}

	private static int start(@NonNull View view) {
		return ((MarginLayoutParams) view.getLayoutParams()).getMarginStart();
	}

	@Override
	public LayoutParams generateLayoutParams(AttributeSet attrs) {
		return new MarginLayoutParams(getContext(), attrs);
	}
}
