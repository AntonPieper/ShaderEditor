package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Picture;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TabStopSpan;
import android.text.style.TypefaceSpan;

import java.util.List;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.syntax.Style;

// A heading, a paragraph, an item or a row of a DocPage, laid out, with the air
// below it. It does not know where in the comment it is, so the next page has
// it again wherever nothing in it changed.
final class DocParagraph extends RowsLayout {
	// All that decides its look on pages of one width and size. Of its text
	// the length characters from start on, a mark or none, show as the pale
	// characters of the comment instead.
	record Shape(MarkdownRender.Kind kind, int level, String text,
			List<MarkdownRender.Mark> marks, int words, int column, Air air,
			int start, int length, String pale) {
		Shape with(int start, int length, String pale) {
			return new Shape(kind, level, text, marks, words, column, air,
					start, length, pale);
		}
	}

	// What is below it.
	enum Air {
		// Nothing: it is the last.
		END,
		NONE,
		SOME
	}

	// Its words are not monospaced and look smaller than code.
	private static final float SIZE = 1.1f;

	private final Shape shape;
	private final int rows;
	private final int height;
	// So that a frame lays out none of its words.
	private final Picture picture = new Picture();

	DocParagraph(Shape shape, int width, DocPage.Look look) {
		super(layoutOf(shape, width, look), width);
		this.shape = shape;
		int count = layout.getLineCount();
		rows = shape.air == Air.END ? count
				: shape.air == Air.NONE ? count - 1 : count - 2;
		height = shape.air == Air.END ? layout.getHeight()
				: layout.getLineTop(count - 1);
		layout.draw(picture.beginRecording(width, height));
		picture.endRecording();
	}

	private static Layout layoutOf(Shape shape, int width,
			DocPage.Look look) {
		SpannableStringBuilder s = new SpannableStringBuilder(shape.text);
		int end = s.length();
		if (shape.kind == MarkdownRender.Kind.HEADING) {
			span(s, new StyleSpan(Typeface.BOLD), 0, end);
			span(s, new RelativeSizeSpan(CodeAppearance.headingScale(
					shape.level)), 0, end);
			color(s, look.colors().textColor, 0, end);
		} else if (shape.kind == MarkdownRender.Kind.CODE) {
			code(s, look, 0, end);
		} else if (shape.kind == MarkdownRender.Kind.ITEM) {
			indent(s, Math.round(shape.level * 2 * look.charWidth()),
					Math.round(look.charWidth() * (shape.words + .5f)));
		} else if (shape.column > 0) {
			indent(s, 0, shape.column);
		}
		for (MarkdownRender.Mark mark : shape.marks) {
			int from = shape.words + mark.start();
			int to = shape.words + mark.end();
			switch (mark.style()) {
				case EMPHASIS -> span(s, new StyleSpan(Typeface.ITALIC),
						from, to);
				case STRONG -> {
					span(s, new StyleSpan(Typeface.BOLD), from, to);
					color(s, look.colors().textColor, from, to);
				}
				case CODE -> code(s, look, from, to);
				case LINK -> color(s, look.color(Style.BUILTIN_FUNCTION),
						from, to);
				case SITE -> color(s, look.color(Style.COMMENT), from, to);
			}
		}
		if (!shape.pale.isEmpty()) {
			s.replace(shape.start, shape.start + shape.length, shape.pale);
			color(s, look.color(Style.COMMENT), shape.start,
					shape.start + shape.pale.length());
		}
		if (shape.air != Air.END) {
			s.append('\n');
			if (shape.air == Air.SOME) {
				s.append('\n');
				span(s, new RelativeSizeSpan(.35f), s.length() - 1,
						s.length());
			}
			// A last line of its own: only the last has no space below.
			s.append(' ');
		}
		TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
		paint.setTextSize(look.textSize() * SIZE);
		paint.setColor(look.color(Style.DOC));
		return new StaticLayout(s, paint, width, Layout.Alignment.ALIGN_NORMAL,
				1.1f, 0, false);
	}

	private static void indent(SpannableStringBuilder s, int first,
			int hang) {
		span(s, new LeadingMarginSpan.Standard(first, first + hang), 0,
				s.length());
		span(s, new TabStopSpan.Standard(first + hang), 0, s.length());
	}

	private static void code(SpannableStringBuilder s, DocPage.Look look,
			int start, int end) {
		span(s, new TypefaceSpan("monospace"), start, end);
		span(s, new RelativeSizeSpan(1 / SIZE), start, end);
		color(s, look.color(Style.STRING), start, end);
	}

	private static void color(SpannableStringBuilder s, int color, int start,
			int end) {
		span(s, new ForegroundColorSpan(color), start, end);
	}

	private static void span(SpannableStringBuilder s, Object span, int start,
			int end) {
		s.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
	}

	Shape shape() {
		return shape;
	}

	CharSequence text() {
		return layout.getText();
	}

	// Without the air.
	@Override
	public int rows() {
		return rows;
	}

	// With the air.
	@Override
	public int height() {
		return height;
	}

	@Override
	public boolean isWhole() {
		return true;
	}

	@Override
	public void draw(Canvas canvas, float left, float right) {
		canvas.drawPicture(picture);
	}

	// Where the text ends, from the left.
	float end() {
		return layout.getLineRight(rows - 1);
	}

	// Under what is selected of it, with goesOn down to the next one.
	void select(Canvas canvas, int from, int to, boolean goesOn,
			Paint paint) {
		Path path = new Path();
		layout.getSelectionPath(from, goesOn
				? layout.getLineStart(layout.getLineCount() - 1) : to, path);
		canvas.drawPath(path, paint);
	}
}
