package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;

import de.markusfisch.android.shadereditor.editor.LineStyles;

// A line in a font whose characters all have one width: positions are
// arithmetic, and each run of one colour is one drawText, or from Android 12 on
// one drawGlyphs where the font allows. Only the runs between the edges are
// read, found by a search, so a frame costs what is visible, not the length of
// the line; the pieces are made as they are drawn, not kept, for a line of
// 200,000 characters with an operator at every second place would hold some 3
// MB of them. Every line longer than LONG is laid out so, whatever it holds.
final class MonoLineLayout implements LineLayout {
	private final String text;
	private final LineStyles.Runs runs;
	private final CodeAppearance appearance;
	// The column at every Columns.STEP-th offset; null without tabs.
	private final int[] marks;
	private final float width;

	MonoLineLayout(String text, LineStyles.Runs runs,
			CodeAppearance appearance) {
		this.text = text;
		this.runs = runs;
		this.appearance = appearance;
		marks = Columns.marks(text, appearance.tabWidth);
		width = Columns.columnOf(text, text.length(), appearance.tabWidth,
				marks) * appearance.charWidth;
	}

	@Override
	public float xOf(int offset) {
		return Columns.columnOf(text, offset, appearance.tabWidth, marks) *
				appearance.charWidth;
	}

	// One walk over the columns instead of one for each offset.
	@Override
	public void xsOf(int from, int to, float[] xs) {
		int column = Columns.columnOf(text, from, appearance.tabWidth, marks);
		for (int i = from; i <= to; ++i) {
			xs[i - from] = column * appearance.charWidth;
			if (i < text.length()) {
				column = Columns.next(text.charAt(i), column,
						appearance.tabWidth);
			}
		}
	}

	@Override
	public int offsetAt(float x) {
		int offset = Columns.offsetAt(text, x / appearance.charWidth,
				appearance.tabWidth, marks);
		// Only a long line can hold a pair here; never split it.
		return offset > 0 && offset < text.length() &&
				Character.isLowSurrogate(text.charAt(offset))
				? offset - 1
				: offset;
	}

	@Override
	public float width() {
		return width;
	}

	@Override
	public int height() {
		return appearance.lineHeight;
	}

	@Override
	public float baseline() {
		return appearance.baseline;
	}

	@Override
	public boolean isWhole() {
		return text.length() <= LONG;
	}

	@Override
	public void draw(Canvas canvas, float left, float right) {
		Paint paint = appearance.paint;
		float charWidth = appearance.charWidth;
		float y = appearance.baseline;
		Object glyphs = appearance.glyphs;
		boolean glyphed = glyphs != null &&
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
		// A character cut by an edge counts.
		int from = offsetAt(Math.max(0, left - charWidth));
		int to = Math.min(text.length(), offsetAt(right) + 1);
		Columns.pieces(text, runs, appearance.styleColors,
				appearance.textColor, appearance.tabWidth, marks, from, to,
				(start, end, column, color) -> {
					paint.setColor(color);
					// A long line may hold any character, and the glyphs
					// are those of printable ASCII.
					if (glyphed && Columns.isSimple(text, start, end)) {
						((MonoGlyphs) glyphs).draw(canvas, text, start, end,
								column * charWidth, y, charWidth, paint);
					} else {
						canvas.drawText(text, start, end, column * charWidth,
								y, paint);
					}
				});
	}

	@Override
	public void drawSelection(Canvas canvas, int from, int to, Paint paint) {
		canvas.drawRect(xOf(from), 0, xOf(to), appearance.lineHeight, paint);
	}
}
