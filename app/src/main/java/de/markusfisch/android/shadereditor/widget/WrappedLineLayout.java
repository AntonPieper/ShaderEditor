package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;

import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.syntax.Style;

// A line of prose in as many rows as it needs, in the direction of its first
// letter: a heading larger, by its number of marks, what is to be strong bold,
// and the rows of a list's item under its words.
final class WrappedLineLayout extends DirectedLineLayout {
	private final CodeAppearance appearance;
	private final int width;

	WrappedLineLayout(String text, LineStyles.Runs runs,
			CodeAppearance appearance) {
		super(layoutOf(text, runs, appearance));
		this.appearance = appearance;
		width = appearance.wrapWidth;
	}

	private static StaticLayout layoutOf(String text, LineStyles.Runs runs,
			CodeAppearance appearance) {
		int width = appearance.wrapWidth;
		SpannableString s = PlatformLineLayout.styled(text, runs, appearance);
		int length = text.length();
		for (int i = 0, n = runs == null ? 0 : runs.size(); i < n; ++i) {
			int start = runs.start(i);
			int end = Math.min(length, runs.end(i));
			Style style = runs.style(i);
			if (style == Style.STRONG) {
				span(s, new StyleSpan(Typeface.BOLD), start, end);
			} else if (i == 0 && style == Style.BULLET) {
				while (end < length && text.charAt(end) <= ' ') {
					++end;
				}
				span(s, new LeadingMarginSpan.Standard(0, Math.min(width / 2,
						Math.round(new PlatformLineLayout(
								text.substring(0, end), null, appearance)
								.xOf(end)))), 0, length);
			} else if (i == 0 && style == Style.MARKUP) {
				int marks = start;
				while (marks < end && text.charAt(marks) == '#') {
					++marks;
				}
				if (marks > start) {
					span(s, new RelativeSizeSpan(CodeAppearance.headingScale(
							marks - start)), 0, length);
					span(s, new StyleSpan(Typeface.BOLD), marks, length);
				}
			}
		}
		return StaticLayout.Builder.obtain(s, 0, length, appearance.paint,
						width)
				.setIncludePad(false)
				.setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
				.build();
	}

	private static void span(SpannableString s, Object span, int start,
			int end) {
		if (start < end) {
			s.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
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
						: WrappedLineLayout.this.xOf(offset);
			}

			@Override
			public int offsetAt(float x) {
				return layout.getOffsetForHorizontal(row, x);
			}
		};
	}

	@Override
	public boolean isWhole() {
		return true;
	}

	@Override
	public void draw(Canvas canvas, float left, float right) {
		appearance.paint.setColor(appearance.textColor);
		layout.draw(canvas);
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
