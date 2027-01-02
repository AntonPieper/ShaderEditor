package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Children in a row that continues on the next line where one does not
 * fit ({@link PathLayout#lines}). Each is measured with no more than a
 * line, so a text wider than that breaks inside itself; nothing is cut
 * and nothing overlaps; a size it asks for in dp is kept. A line is as tall as its tallest child, the
 * others are centred in it. A child with {@code layout_gravity="end"}
 * stands at the end of its line. {@link #setFills} shares what a line has
 * left among its children.
 */
public class FlowLayout extends ViewGroup {
	/** A child that takes room above its first or below its last line. */
	public interface Edged {
		void setEdges(int above, int below);
	}

	private int edge;
	private boolean fills;
	private boolean ends;
	private int[] used = new int[0];
	private int[] lines = new int[0];
	private int[] heights = new int[0];

	public FlowLayout(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/**
	 * Makes the children of the first line taller by edge above, and
	 * those of the last below, where they are {@link Edged}.
	 */
	public void setEdge(int edge) {
		this.edge = edge;
		requestLayout();
	}

	/** Makes the children of a line wider, in equal shares, to its end. */
	void setFills() {
		fills = true;
	}

	/** Lets every line end at the end. */
	public void setEnds() {
		ends = true;
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int room = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
				? Integer.MAX_VALUE
				: MeasureSpec.getSize(widthSpec) - getPaddingLeft() -
						getPaddingRight();
		int count = getChildCount();
		int[] widths = new int[count];
		for (int i = 0; i < count; ++i) {
			View child = getChildAt(i);
			if (child instanceof Edged edged) {
				edged.setEdges(0, 0);
			}
			if (child.getVisibility() == GONE) {
				continue;
			}
			MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
			int margins = lp.leftMargin + lp.rightMargin;
			child.measure(
					getChildMeasureSpec(MeasureSpec.makeMeasureSpec(
							Math.max(0, room - margins),
							room == Integer.MAX_VALUE
									? MeasureSpec.UNSPECIFIED
									: MeasureSpec.AT_MOST), 0, lp.width),
					getChildMeasureSpec(MeasureSpec.makeMeasureSpec(0,
							MeasureSpec.UNSPECIFIED), 0, lp.height));
			widths[i] = child.getMeasuredWidth() + margins;
		}
		lines = PathLayout.lines(widths, room);
		if (fills && room != Integer.MAX_VALUE) {
			fill(widths, room);
		}
		int last = count == 0 ? 0 : lines[count - 1];
		heights = new int[count == 0 ? 0 : last + 1];
		for (int i = 0; i < count && edge > 0; ++i) {
			View child = getChildAt(i);
			if (child instanceof Edged edged && child.getVisibility() != GONE &&
					(lines[i] == 0 || lines[i] == last)) {
				int[] extra = PathLayout.edges(lines[i], last, edge);
				int above = extra[0];
				int below = extra[1];
				edged.setEdges(above, below);
				child.measure(MeasureSpec.makeMeasureSpec(
								child.getMeasuredWidth(), MeasureSpec.EXACTLY),
						MeasureSpec.makeMeasureSpec(child.getMeasuredHeight() +
								above + below, MeasureSpec.EXACTLY));
			}
		}
		int widest = 0;
		used = new int[heights.length];
		for (int i = 0; i < count; ++i) {
			View child = getChildAt(i);
			if (child.getVisibility() == GONE) {
				continue;
			}
			MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
			heights[lines[i]] = Math.max(heights[lines[i]],
					child.getMeasuredHeight() + lp.topMargin +
							lp.bottomMargin);
			used[lines[i]] += widths[i];
			widest = Math.max(widest, used[lines[i]]);
		}
		int height = getPaddingTop() + getPaddingBottom();
		for (int line : heights) {
			height += line;
		}
		setMeasuredDimension(
				resolveSize(widest + getPaddingLeft() + getPaddingRight(),
						widthSpec),
				resolveSize(height, heightSpec));
	}

	private void fill(int[] widths, int room) {
		for (int from = 0, to = 0; from < widths.length; from = to) {
			int left = room;
			for (; to < widths.length && lines[to] == lines[from]; ++to) {
				left -= widths[to];
			}
			for (int i = from; i < to && left > 0; ++i) {
				View child = getChildAt(i);
				int share = left / (to - i);
				left -= share;
				widths[i] += share;
				child.measure(MeasureSpec.makeMeasureSpec(
								child.getMeasuredWidth() + share,
								MeasureSpec.EXACTLY),
						getChildMeasureSpec(MeasureSpec.makeMeasureSpec(0,
										MeasureSpec.UNSPECIFIED), 0,
								child.getLayoutParams().height));
			}
		}
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		int line = 0;
		int x = start(0);
		int y = getPaddingTop();
		for (int i = 0; i < getChildCount(); ++i) {
			View child = getChildAt(i);
			if (child.getVisibility() == GONE) {
				continue;
			}
			if (lines[i] != line) {
				y += heights[line];
				line = lines[i];
				x = start(line);
			}
			MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
			int top = y + lp.topMargin + (heights[line] - lp.topMargin -
					lp.bottomMargin - child.getMeasuredHeight()) / 2;
			if (lp instanceof FrameLayout.LayoutParams flp &&
					(flp.gravity & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) ==
							Gravity.END) {
				x = Math.max(x, getWidth() - getPaddingRight() -
						lp.rightMargin - child.getMeasuredWidth() -
						lp.leftMargin);
			}
			x += lp.leftMargin;
			child.layout(x, top, x + child.getMeasuredWidth(),
					top + child.getMeasuredHeight());
			x += child.getMeasuredWidth() + lp.rightMargin;
		}
	}

	private int start(int line) {
		return ends && line < used.length
				? getWidth() - getPaddingRight() - used[line]
				: getPaddingLeft();
	}

	@Override
	protected LayoutParams generateDefaultLayoutParams() {
		return new MarginLayoutParams(LayoutParams.WRAP_CONTENT,
				LayoutParams.WRAP_CONTENT);
	}

	@Override
	public LayoutParams generateLayoutParams(AttributeSet attrs) {
		return new FrameLayout.LayoutParams(getContext(), attrs);
	}

	@Override
	protected LayoutParams generateLayoutParams(LayoutParams p) {
		return new MarginLayoutParams(p);
	}

	@Override
	protected boolean checkLayoutParams(LayoutParams p) {
		return p instanceof MarginLayoutParams;
	}
}
