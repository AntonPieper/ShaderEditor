package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.Layout;

import java.text.Bidi;

// A line the platform lays out. Where text of two directions meets, one offset
// has two places, the end of one run and the start of the other, and what
// follows each other in the text stands apart. So a mark there takes its
// pieces from the platform's selection, never from the x of its two ends.
abstract class DirectedLineLayout implements LineLayout {
	final Layout layout;
	private final boolean leftToRight;
	private final RectF box = new RectF();

	DirectedLineLayout(Layout layout) {
		this.layout = layout;
		char[] chars = layout.getText().toString().toCharArray();
		leftToRight = !Bidi.requiresBidi(chars, 0, chars.length);
	}

	@Override
	public boolean isLeftToRight() {
		return leftToRight;
	}

	@Override
	public void eachPart(Canvas canvas, int from, int to, Part part) {
		int last = rowOf(to);
		for (int row = rowOf(from); row <= last; ++row) {
			int start = Math.max(from, rowStart(row));
			int end = row < last ? rowStart(row + 1) : to;
			if (start == end && from < to) {
				continue;
			}
			int top = rowTop(row);
			int bottom = rowTop(row + 1);
			if (leftToRight || from == to) {
				part.draw(xOf(start), top, row < last ? rowEnd(row) : xOf(end),
						bottom);
				continue;
			}
			Path path = select(row, start, end);
			if (path != null) {
				int save = canvas.save();
				canvas.clipPath(path);
				part.draw(box.left, top, box.right, bottom);
				canvas.restoreToCount(save);
			}
		}
	}

	@Override
	public void spanOf(int from, int to, float[] out) {
		int row = rowOf(from);
		boolean goesOn = row + 1 < rows() && to >= rowStart(row + 1);
		if (leftToRight) {
			out[0] = xOf(from);
			out[1] = goesOn ? rowEnd(row) : xOf(to);
		} else if (select(row, from, goesOn ? rowStart(row + 1) : to) != null) {
			out[0] = box.left;
			out[1] = box.right;
		} else {
			out[0] = out[1] = xOf(from);
		}
	}

	@Override
	public float startOf(int from) {
		int end = leftToRight ? from : rowStart(rowOf(from) + 1);
		// What has no width, as a joiner, stands where the next does.
		for (int i = from; i < end; ++i) {
			if (select(rowOf(from), from, i + 1) != null) {
				return layout.isRtlCharAt(i) ? box.right : box.left;
			}
		}
		return xOf(from);
	}

	@Override
	public float endOf(int to) {
		int start = leftToRight ? to : rowStart(rowOf(to));
		for (int i = to; i-- > start; ) {
			if (select(rowOf(to), i, to) != null) {
				return layout.isRtlCharAt(i) ? box.left : box.right;
			}
		}
		return xOf(to);
	}

	// What from from to to, all in row, covers of it, with box set around it;
	// null for nothing.
	private Path select(int row, int from, int to) {
		Path path = new Path();
		layout.getSelectionPath(from, to, path);
		// Up to the row's end it goes on to the edge of the layout and into
		// the next row.
		float left = Math.max(0, layout.getLineLeft(row));
		float right = Math.min(layout.getWidth(), layout.getLineRight(row));
		if (left >= right) {
			return null;
		}
		Path all = new Path();
		all.addRect(left, layout.getLineTop(row), right,
				layout.getLineBottom(row), Path.Direction.CW);
		if (!path.op(all, Path.Op.INTERSECT)) {
			return null;
		}
		Matrix toRow = new Matrix();
		toRow.setRectToRect(
				new RectF(0, layout.getLineTop(row), 1,
						layout.getLineBottom(row)),
				new RectF(0, rowTop(row), 1, rowTop(row + 1)),
				Matrix.ScaleToFit.FILL);
		path.transform(toRow);
		path.computeBounds(box, true);
		return box.width() > 0 ? path : null;
	}
}
