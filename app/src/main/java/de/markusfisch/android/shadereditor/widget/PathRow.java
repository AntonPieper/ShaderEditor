package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;

/**
 * The way up, the path, and signs at the end, in a row. The path is one line,
 * however deep, so that the list keeps its height. Where the last part, which
 * says where one is, or both parts of a path of two do not fit between them,
 * as at large fonts, the path has the whole width below them, if that helps. The line under the path reaches to the end
 * of the row in both, under the signs.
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
		crumbs.setOneLine();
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
		below = crumbs.needed(width - margin) > width - signs - margin;
		int left = 0;
		for (int i = 0; i < getChildCount() && !isPath(getChildAt(i)); ++i) {
			if (getChildAt(i).getVisibility() != GONE) {
				left += getChildAt(i).getMeasuredWidth();
			}
		}
		// The crumbs end before the signs; the line below them does not.
		MarginLayoutParams end = (MarginLayoutParams) crumbs.getLayoutParams();
		int room = below ? 0 : signs - left;
		if (end.getMarginEnd() != room) {
			end.setMarginEnd(room);
			// Or the path is measured as it was before.
			end.resolveLayoutDirection(getLayoutDirection());
			crumbs.forceLayout();
			path.forceLayout();
		}
		path.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width - margin -
						(below ? 0 : left)), MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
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
