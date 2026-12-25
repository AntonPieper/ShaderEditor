package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TabStopSpan;
import android.text.style.TypefaceSpan;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.markdown.Traced;
import de.markusfisch.android.shadereditor.syntax.DocComment;
import de.markusfisch.android.shadereditor.syntax.Style;

// A doc comment laid out to be read, as wide as the view, with a bar at its
// left. Made on any thread, then drawn on one.
final class DocPage {
	// The sizes of the code it was made for; a colour never changes.
	record Look(CodeAppearance colors, float textSize, float charWidth,
			int lineHeight) {
		static Look of(CodeAppearance a) {
			return new Look(a, a.paint.getTextSize(), a.charWidth,
					a.lineHeight);
		}

		boolean isOf(CodeAppearance a) {
			return colors == a && textSize == a.paint.getTextSize() &&
					charWidth == a.charWidth && lineHeight == a.lineHeight;
		}

		private int color(Style style) {
			return colors.styleColors[style.ordinal()];
		}
	}

	// A heading, a paragraph, an item or a row, as a screen reader meets it:
	// what it says and where it is in the text of the page.
	record Stop(String said, int start, int end, boolean isHeading) {
	}

	// Its words are not monospaced and look smaller than code.
	private static final float SIZE = 1.1f;

	private final int width;
	private final Look look;
	private final SpannableStringBuilder text = new SpannableStringBuilder();
	// Where in the comment each piece of text was.
	private final Traced.Builder from = new Traced.Builder();
	private final Traced source;
	private final Layout layout;
	private final List<Stop> stops = new ArrayList<>();
	// So that a frame lays out none of its words.
	private final Picture picture = new Picture();
	private final float inset;
	private final int above;

	DocPage(Traced markdown, int width, Look look) {
		this.width = width;
		this.look = look;
		TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
		paint.setTextSize(look.textSize * SIZE);
		paint.setColor(look.color(Style.DOC));
		inset = look.charWidth * 1.5f;
		above = look.lineHeight / 4;
		List<MarkdownRender.Block> blocks = MarkdownRender.blocks(markdown);
		int names = 0;
		for (MarkdownRender.Block block : blocks) {
			names = Math.max(names, name(block));
		}
		int column = Math.round(Math.min((names + 2) * look.charWidth,
				width / 3f));
		MarkdownRender.Block last = null;
		for (MarkdownRender.Block block : blocks) {
			if (last != null) {
				int end = last.text().from().at(last.text().from().length());
				append("\n", end);
				// Air, but between the rows of a table or items of a list.
				boolean row = name(block) > 0;
				if (row != name(last) > 0 || block.kind() != last.kind() ||
						!row && block.kind() ==
								MarkdownRender.Kind.PARAGRAPH) {
					append("\n", end);
					span(new RelativeSizeSpan(.35f), text.length() - 1);
				}
			}
			append(block, column);
			last = block;
		}
		source = from.build();
		layout = new StaticLayout(text, paint,
				Math.max(1, (int) (width - inset)),
				Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false);
		Canvas canvas = picture.beginRecording(width, height());
		Paint bar = new Paint();
		bar.setColor(look.colors.cardOutlineColor);
		canvas.drawRect(0, above, inset / 5, height() - above, bar);
		canvas.translate(inset, above);
		layout.draw(canvas);
		picture.endRecording();
	}

	private void append(String s, int at) {
		text.append(s);
		from.append(s, at);
	}

	private void append(MarkdownRender.Block block, int column) {
		int start = text.length();
		if (block.kind() == MarkdownRender.Kind.ITEM) {
			String marker = block.marker().isEmpty() ? "\u2022"
					: block.marker();
			append(marker + "\t", block.text().from().at(0));
			indent(start, Math.round(block.level() * 2 * look.charWidth),
					Math.round(look.charWidth * (marker.length() + 1.5f)));
		}
		int words = text.length();
		text.append(block.text().text().replace(DocComment.ROW, '\t'));
		if (text.length() > words) {
			stops.add(new Stop(text.toString().substring(start)
					.replaceFirst("\t", name(block) > 0 ? ": " : " "), start,
					text.length(),
					block.kind() == MarkdownRender.Kind.HEADING));
		}
		from.append(block.text().from());
		if (block.kind() == MarkdownRender.Kind.HEADING) {
			span(new StyleSpan(Typeface.BOLD), start);
			span(new RelativeSizeSpan(CodeAppearance.headingScale(
					block.level())), start);
			span(new ForegroundColorSpan(look.colors.textColor), start);
		} else if (block.kind() == MarkdownRender.Kind.CODE) {
			code(start, text.length());
		} else if (name(block) > 0) {
			indent(start, 0, column);
		}
		for (MarkdownRender.Mark mark : block.text().marks()) {
			int from = words + mark.start();
			int to = words + mark.end();
			switch (mark.style()) {
				case EMPHASIS -> span(new StyleSpan(Typeface.ITALIC), from, to);
				case STRONG -> {
					span(new StyleSpan(Typeface.BOLD), from, to);
					color(look.colors.textColor, from, to);
				}
				case CODE -> code(from, to);
				case LINK -> color(look.color(Style.BUILTIN_FUNCTION),
						from, to);
				case SITE -> color(look.color(Style.COMMENT), from, to);
			}
		}
	}

	private void indent(int start, int first, int hang) {
		span(new LeadingMarginSpan.Standard(first, first + hang), start);
		span(new TabStopSpan.Standard(first + hang), start);
	}

	private void code(int start, int end) {
		span(new TypefaceSpan("monospace"), start, end);
		span(new RelativeSizeSpan(1 / SIZE), start, end);
		color(look.color(Style.STRING), start, end);
	}

	private void color(int color, int start, int end) {
		span(new ForegroundColorSpan(color), start, end);
	}

	private void span(Object span, int start) {
		span(span, start, text.length());
	}

	private void span(Object span, int start, int end) {
		text.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
	}

	// How long the name of a row of a table is, 0 for any other block.
	private static int name(MarkdownRender.Block block) {
		return block.kind() == MarkdownRender.Kind.PARAGRAPH
				? Math.max(0, block.text().text().indexOf(DocComment.ROW)) : 0;
	}

	boolean isEmpty() {
		return TextUtils.getTrimmedLength(text) == 0;
	}

	boolean fits(int width, Look look) {
		return width == this.width && look.equals(this.look);
	}

	int width() {
		return width;
	}

	int height() {
		return layout.getHeight() + 2 * above;
	}

	void draw(Canvas canvas) {
		canvas.drawPicture(picture);
	}

	List<Stop> stops() {
		return stops;
	}

	// The lines of stop, from the page's top.
	Rect bounds(Stop stop) {
		return new Rect(0,
				above + layout.getLineTop(layout.getLineForOffset(stop.start)),
				Math.round(inset) + layout.getWidth(), above +
				layout.getLineBottom(layout.getLineForOffset(stop.end)));
	}

	// Where the last line ends, from the page's left.
	float end() {
		return inset + layout.getLineRight(layout.getLineCount() - 1);
	}

	// Where in the comment stop starts.
	int sourceOf(Stop stop) {
		return source.at(stop.start);
	}

	// Where in the comment the character nearest to x and y was.
	int sourceAt(float x, float y) {
		int line = layout.getLineForVertical(Math.round(y) - above);
		return source.at(layout.getOffsetForHorizontal(line, x - inset));
	}
}
