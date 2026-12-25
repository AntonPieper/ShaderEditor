package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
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
import de.markusfisch.android.shadereditor.syntax.DocEdit;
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
	// Under one that is written in.
	private static final int GROUND = 0x12ffffff;

	private final int width;
	private final Look look;
	private final SpannableStringBuilder text = new SpannableStringBuilder();
	// Where in the comment each piece of text was.
	private final Traced.Builder from = new Traced.Builder();
	private final Traced source;
	// Where the caret is in text, -1 for none.
	private int caretAt = -1;
	// The marks the page has for those of the items: where and how long.
	private final List<int[]> items = new ArrayList<>();
	private final Layout layout;
	private final List<Stop> stops = new ArrayList<>();
	// So that a frame lays out none of its words.
	private final Picture picture = new Picture();
	private final float inset;
	private final int above;

	DocPage(Traced markdown, int width, Look look) {
		this(markdown, width, look, null, null, -1);
	}

	// To write in, with the caret at caret of comment, whose lines are lines;
	// what stands hidden beside it shows pale.
	DocPage(Traced markdown, int width, Look look, String comment,
			DocEdit lines, int caret) {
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
		source = caret < 0 ? from.build()
				: reveal(from.build(), comment, lines, caret);
		layout = new StaticLayout(text, paint,
				Math.max(1, (int) (width - inset)),
				Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false);
		Canvas canvas = picture.beginRecording(width, height());
		Paint bar = new Paint();
		bar.setColor(look.colors.cardOutlineColor);
		if (comment != null) {
			Paint ground = new Paint();
			ground.setColor(GROUND);
			canvas.drawRect(0, 0, width, height(), ground);
			bar.setColor(look.colors.caretColor);
		}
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
			items.add(new int[]{start, marker.length()});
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

	// Where a caret goes for x and y: before what is hidden there, so that
	// showing it moves nothing that is before it.
	int caretAt(float x, float y) {
		int row = layout.getLineForVertical(Math.round(y) - above);
		// The air between two paragraphs is the lower one's.
		return caretIn(Math.max(row, nextRow(row - 1, 1)), x);
	}

	int caretIn(int row, float x) {
		int i = layout.getOffsetForHorizontal(row, x - inset);
		return i > layout.getLineStart(row) && text.charAt(i - 1) != '\n' &&
				text.charAt(i - 1) != '\t'
				? source.at(i - 1) + 1 : source.at(i);
	}

	// The place in the page of offset at of the comment.
	private int indexOf(int at) {
		if (caretAt > -1) {
			return caretAt;
		}
		int i = 0;
		while (i < source.length() && source.at(i) < at) {
			++i;
		}
		return i;
	}

	// From the page's left and top.
	float xOf(int at) {
		return inset + layout.getPrimaryHorizontal(indexOf(at));
	}

	int rowOf(int at) {
		return layout.getLineForOffset(indexOf(at));
	}

	int rowTop(int row) {
		return above + layout.getLineTop(row);
	}

	int rowBottom(int row) {
		return above + layout.getLineBottom(row);
	}

	// The next row with words below row, or above it for a step of -1; from
	// the edge for a row beyond it. -1 for none.
	int nextRow(int row, int step) {
		for (row += step; row >= 0 && row < layout.getLineCount();
				row += step) {
			if (layout.getLineEnd(row) - layout.getLineStart(row) > 1 ||
					row == layout.getLineCount() - 1) {
				return row;
			}
		}
		return -1;
	}

	int rows() {
		return layout.getLineCount();
	}

	// As a keyboard asks for it: the capitals that start here.
	int capsMode(int modes) {
		return caretAt < 0 ? 0 : TextUtils.getCapsMode(text, caretAt, modes);
	}

	// What of the comment is from from to to, under its words or as a line
	// below them.
	void mark(Canvas canvas, int from, int to, Paint paint, float underline) {
		int start = place(from);
		int end = place(to);
		int save = canvas.save();
		canvas.translate(inset, above);
		if (underline <= 0) {
			Path path = new Path();
			layout.getSelectionPath(start, end, path);
			canvas.drawPath(path, paint);
		} else {
			for (int row = layout.getLineForOffset(start),
					last = layout.getLineForOffset(end); row <= last; ++row) {
				float left = row == layout.getLineForOffset(start)
						? layout.getPrimaryHorizontal(start)
						: layout.getLineLeft(row);
				float right = row == last ? layout.getPrimaryHorizontal(end)
						: layout.getLineRight(row);
				float bottom = layout.getLineBottom(row);
				canvas.drawRect(left, bottom - underline, right, bottom,
						paint);
			}
		}
		canvas.restoreToCount(save);
	}

	// As indexOf, whatever the caret is at.
	private int place(int at) {
		int i = 0;
		while (i < source.length() && source.at(i) < at) {
			++i;
		}
		return i;
	}

	// Shows what of the comment stands hidden beside the caret in its line:
	// marks, blanks at an end, or a line without words.
	private Traced reveal(Traced shown, String s, DocEdit lines, int caret) {
		int words = lines.wordsAt(caret);
		int end = lines.endAt(caret);
		int item = lines.itemAt(caret);
		if (item >= caret) {
			// By their order: one without words does not tell where it was.
			int index = lines.itemsBefore(caret);
			if (index < items.size()) {
				return revealItem(shown, s, items.get(index), words, item,
						caret);
			}
		}
		int i = 0;
		while (i < shown.length() && shown.at(i) < caret) {
			++i;
		}
		boolean seen = false;
		for (int k = 0; k < shown.length() && !seen; ++k) {
			seen = shown.at(k) >= words && shown.at(k) < end &&
					text.charAt(k) != '\n' && text.charAt(k) != '\t' &&
					shown.at(k) < s.length() &&
					s.charAt(shown.at(k)) == text.charAt(k);
		}
		int from = words;
		int to = end;
		String before = "";
		String behind = "";
		if (!seen) {
			i = 0;
			while (i < shown.length() && shown.at(i) < words) {
				++i;
			}
			before = i > 0 && text.charAt(i - 1) != '\n' ? "\n\n" : "";
			behind = i < shown.length() ? "\n\n" : "";
		} else {
			from = Math.max(words, i > 0 ? Math.min(caret,
					shown.at(i - 1) + 1) : words);
			to = Math.max(from, i < shown.length()
					? Math.min(end, shown.at(i)) : end);
			if (i < shown.length() && s.substring(from, to).trim().isEmpty() &&
					(i == 0 || text.charAt(i - 1) <= ' ')) {
				to = from;
			}
		}
		boolean empty = !seen && s.substring(from, to).trim().isEmpty();
		// Something as high as a word.
		String piece = empty ? "\u200b" : s.substring(from, to);
		Traced.Builder all = new Traced.Builder();
		all.append(shown.sub(0, i)).append(before, words);
		if (empty) {
			all.append(piece, caret);
		} else {
			all.append(Traced.of(s).sub(from, to));
		}
		all.append(behind, end).append(shown.sub(i, shown.length()));
		text.insert(i, before + piece + behind);
		int at = i + before.length();
		if (!before.isEmpty()) {
			span(new RelativeSizeSpan(.35f), i + 1, i + 2);
		}
		if (!behind.isEmpty()) {
			int gap = at + piece.length() + 1;
			span(new RelativeSizeSpan(.35f), gap, gap + 1);
		}
		span(new ForegroundColorSpan(look.color(Style.COMMENT)), at,
				at + piece.length());
		caretAt = at + (empty ? 0
				: Math.max(0, Math.min(caret - from, piece.length())));
		return all.build();
	}

	// The mark of an item in the place of what the page has for it.
	private Traced revealItem(Traced shown, String s, int[] mark, int words,
			int item, int caret) {
		String own = s.substring(words, item).replaceFirst("[ \t]+$", "");
		int blank = Math.max(words, item - 1);
		Traced all = new Traced.Builder().append(shown.sub(0, mark[0]))
				.append(Traced.of(s).sub(words, words + own.length()))
				.append("\t", blank)
				.append(shown.sub(mark[0] + mark[1] + 1, shown.length()))
				.build();
		text.replace(mark[0], mark[0] + mark[1], own);
		span(new ForegroundColorSpan(look.color(Style.COMMENT)), mark[0],
				mark[0] + own.length());
		caretAt = mark[0] + (caret == item && item > words + own.length()
				? own.length() + 1 : Math.min(caret - words, own.length()));
		return all;
	}
}
