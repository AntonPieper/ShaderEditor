package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.Layout;

// Prose the platform laid out in as many rows as it needs, width wide.
abstract class RowsLayout extends DirectedLineLayout {
	private final int width;

	RowsLayout(Layout layout, int width) {
		super(layout);
		this.width = width;
	}

	// Blanks at the end of a row may go on beyond its edge.
	@Override
	public float xOf(int offset) {
		return Math.max(0, Math.min(width,
				layout.getPrimaryHorizontal(offset)));
	}

	@Override
	public int offsetAt(float x) {
		return layout.getOffsetForHorizontal(0, x);
	}

	@Override
	public float width() {
		float widest = 0;
		for (int i = 0; i < rows(); ++i) {
			widest = Math.max(widest, layout.getLineRight(i));
		}
		return Math.min(width, widest);
	}

	@Override
	public int height() {
		return layout.getHeight();
	}

	@Override
	public float baseline() {
		return layout.getLineBaseline(0);
	}

	@Override
	public int rows() {
		return layout.getLineCount();
	}

	@Override
	public int rowOf(int offset) {
		return layout.getLineForOffset(offset);
	}

	@Override
	public int rowAt(float y) {
		return layout.getLineForVertical((int) y);
	}

	@Override
	public int rowStart(int row) {
		return layout.getLineStart(row);
	}

	@Override
	public int rowTop(int row) {
		return layout.getLineTop(row);
	}

	@Override
	public float rowEnd(int row) {
		return isRightToLeft(row) ? Math.max(0, layout.getLineLeft(row))
				: Math.min(width, layout.getLineRight(row));
	}

	@Override
	public boolean isRightToLeft(int row) {
		return layout.getParagraphDirection(row) < 0;
	}

	@Override
	public TouchSelection.Line row(int row) {
		return new TouchSelection.Line() {
			@Override
			public float xOf(int offset) {
				// A place of the next row is not near: Android 6 has a tap
				// behind a row in its last character, whose end that is.
				return row + 1 < rows() && offset >= rowStart(row + 1)
						? Float.MAX_VALUE
						: RowsLayout.this.xOf(offset);
			}

			@Override
			public int offsetAt(float x) {
				return layout.getOffsetForHorizontal(row, x);
			}
		};
	}

	@Override
	public void drawSelection(Canvas canvas, int from, int to, Paint paint) {
		Path path = new Path();
		layout.getSelectionPath(from, to, path);
		int save = canvas.save();
		canvas.clipRect(0, 0, width, height());
		canvas.drawPath(path, paint);
		canvas.restoreToCount(save);
	}
}
