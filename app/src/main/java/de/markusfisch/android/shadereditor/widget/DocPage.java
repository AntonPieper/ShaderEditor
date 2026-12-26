package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.markdown.Traced;
import de.markusfisch.android.shadereditor.syntax.DocComment;
import de.markusfisch.android.shadereditor.syntax.DocEdit;
import de.markusfisch.android.shadereditor.syntax.Style;

// A doc comment laid out to be read, as wide as the view, with a bar at its
// left. Made on any thread, then drawn on one. One that is written in has a
// caret or a selection, on a ground; what stands hidden beside its caret shows
// pale. Of the paragraphs only those are laid out that the page before has not.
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

		int color(Style style) {
			return colors.styleColors[style.ordinal()];
		}
	}

	// A heading, a paragraph, an item or a row, as a screen reader meets it:
	// what it says and which paragraph it is.
	record Stop(String said, int part, boolean isHeading) {
	}

	// A paragraph in its place: where in the comment its text was, and its
	// top and first row on the page.
	private record Part(DocParagraph paragraph, Traced from, int top,
			int row) {
	}

	// A paragraph to be laid out, with where its text was.
	private record Made(DocParagraph.Shape shape, Traced from) {
	}

	// Under one that is written in.
	private static final int GROUND = 0x12ffffff;
	// Something as high as a word, for a line without any.
	private static final String NOTHING = "\u200b";

	private final String comment;
	private final int width;
	private final Look look;
	private final boolean written;
	private final boolean empty;
	private final List<Part> parts = new ArrayList<>();
	private final List<Stop> stops = new ArrayList<>();
	private final float inset;
	private final int above;
	private final int height;
	private final int rows;
	// The caret in the comment, -1 for none; which paragraph it is in, and
	// where in its text.
	private final int caret;
	private int caretPart;
	private int caretAt;

	// Of comment as markdown says it.
	DocPage(String comment, Traced markdown, int width, Look look) {
		this(comment, markdown, width, look, null, -1, null);
	}

	// One to write in for lines, those of comment, with the caret at caret,
	// or -1 while something is selected; before is the page there was.
	DocPage(String comment, Traced markdown, int width, Look look,
			@Nullable DocEdit lines, int caret, @Nullable DocPage before) {
		this.comment = comment;
		this.caret = caret;
		this.width = width;
		this.look = look;
		written = lines != null;
		inset = look.charWidth * 1.5f;
		above = look.lineHeight / 4;
		List<MarkdownRender.Block> blocks = MarkdownRender.blocks(markdown);
		empty = isEmpty(blocks);
		int own = caret < 0 ? -1 : reveal(blocks, lines, caret);
		if (blocks.isEmpty()) {
			blocks.add(paragraph(new Traced.Builder().append(NOTHING, 0)
					.build()));
		}
		int names = 0;
		for (MarkdownRender.Block block : blocks) {
			names = Math.max(names, name(block));
		}
		int column = Math.round(Math.min((names + 2) * look.charWidth,
				width / 3f));
		Map<DocParagraph.Shape, DocParagraph> there = new HashMap<>();
		if (before != null && before.fits(width, look)) {
			for (Part part : before.parts) {
				there.put(part.paragraph.shape(), part.paragraph);
			}
		}
		int top = above;
		int row = 0;
		for (int i = 0; i < blocks.size(); ++i) {
			Made made = made(blocks.get(i), i + 1 < blocks.size()
					? blocks.get(i + 1) : null, column, i);
			if (i == own) {
				made = reveal(made, lines, caret);
				caretPart = i;
			}
			DocParagraph paragraph = there.get(made.shape);
			if (paragraph == null) {
				paragraph = new DocParagraph(made.shape,
						Math.max(1, (int) (width - inset)), look);
				there.put(made.shape, paragraph);
			}
			parts.add(new Part(paragraph, made.from, top, row));
			top += paragraph.height();
			row += paragraph.rows();
		}
		rows = row;
		height = top + above;
	}

	// block as it is laid out before next, or as the last for null.
	private Made made(MarkdownRender.Block block,
			@Nullable MarkdownRender.Block next, int column, int index) {
		Traced.Builder from = new Traced.Builder();
		if (block.kind() == MarkdownRender.Kind.ITEM) {
			from.append((block.marker().isEmpty() ? "\u2022"
					: block.marker()) + "\t", block.text().from().at(0));
		}
		int words = from.length();
		from.append(block.text().from());
		Traced traced = from.length() > 0 ? from.build()
				: block.text().from();
		String text = traced.text().replace(DocComment.ROW, '\t');
		boolean row = name(block) > 0;
		if (block.text().from().length() > 0 &&
				!block.text().text().equals(NOTHING)) {
			stops.add(new Stop(text.replaceFirst("\t", row ? ": " : " "),
					index, block.kind() == MarkdownRender.Kind.HEADING));
		}
		// Air, but between the rows of a table or items of a list.
		DocParagraph.Air air = next == null ? DocParagraph.Air.END
				: row != name(next) > 0 || next.kind() != block.kind() ||
						!row && block.kind() ==
								MarkdownRender.Kind.PARAGRAPH
						? DocParagraph.Air.SOME : DocParagraph.Air.NONE;
		return new Made(new DocParagraph.Shape(block.kind(), block.level(),
				text, block.text().marks(), words, row ? column : 0, air, 0, 0,
				""), traced);
	}

	// How long the name of a row of a table is, 0 for any other block.
	private static int name(MarkdownRender.Block block) {
		return block.kind() == MarkdownRender.Kind.PARAGRAPH
				? Math.max(0, block.text().text().indexOf(DocComment.ROW)) : 0;
	}

	// The index of the block the caret's line shows in. A line that shows
	// nowhere, without words or of marks alone, gets a block.
	private int reveal(List<MarkdownRender.Block> blocks, DocEdit lines,
			int caret) {
		int words = lines.wordsAt(caret);
		int end = lines.endAt(caret);
		if (lines.itemAt(caret) >= caret) {
			// By their order: one without words does not tell where it was.
			int items = lines.itemsBefore(caret);
			for (int i = 0; i < blocks.size(); ++i) {
				if (blocks.get(i).kind() == MarkdownRender.Kind.ITEM &&
						items-- == 0) {
					return i;
				}
			}
		}
		int at = 0;
		for (int i = 0; i < blocks.size(); ++i) {
			Traced from = blocks.get(i).text().from();
			if (blocks.get(i).kind() == MarkdownRender.Kind.CODE &&
					isEmptyIn(from, words, end)) {
				return i;
			}
			for (int k = 0; k < from.length() && from.at(k) < end; ++k) {
				if (from.at(k) >= words && from.at(k) < comment.length() &&
						from.text().charAt(k) > ' ' && comment.charAt(
								from.at(k)) == from.text().charAt(k)) {
					return i;
				}
			}
			at = from.at(0) < words ? i + 1 : at;
		}
		// The end of a link may be all a line has: it shows where the link
		// does, not in a paragraph of its own.
		if (at > 0 && lines.goesOn(caret) &&
				!comment.substring(words, end).trim().isEmpty()) {
			return at - 1;
		}
		// What only stands for this line, as a rule, goes.
		while (at < blocks.size() && isOf(blocks.get(at), words, end)) {
			blocks.remove(at);
		}
		Traced from = comment.substring(words, end).trim().isEmpty()
				? new Traced.Builder().append(NOTHING, caret).build()
				: Traced.of(comment).sub(words, words);
		blocks.add(at, paragraph(from));
		return at;
	}

	// Whether code has an empty line for the one from words to end.
	private static boolean isEmptyIn(Traced code, int words, int end) {
		String text = code.text();
		for (int i = 0; i <= text.length() && code.at(i) <= end; ++i) {
			if (code.at(i) >= words &&
					(i == 0 || text.charAt(i - 1) == '\n') &&
					(i == text.length() || text.charAt(i) == '\n')) {
				return true;
			}
		}
		return false;
	}

	private static MarkdownRender.Block paragraph(Traced from) {
		return new MarkdownRender.Block(MarkdownRender.Kind.PARAGRAPH, 0, "",
				new MarkdownRender.Text(from.text(), Collections.emptyList(),
						from), null, null);
	}

	private static boolean isOf(MarkdownRender.Block block, int words,
			int end) {
		Traced from = block.text().from();
		return from.at(0) >= words && from.at(from.length()) <= end;
	}

	// Shows what of the comment stands hidden beside the caret in its line:
	// marks, or blanks at its end.
	private Made reveal(Made made, DocEdit lines, int caret) {
		DocParagraph.Shape shape = made.shape;
		Traced shown = made.from;
		int words = lines.wordsAt(caret);
		int end = lines.endAt(caret);
		int item = lines.itemAt(caret);
		int from;
		int to;
		int start;
		int length = 0;
		Traced source = null;
		if (shape.text().equals(NOTHING)) {
			caretAt = 0;
			return made;
		} else if (item >= caret && shape.words() > 0) {
			// The mark in the place of what the page has for it.
			from = words;
			to = words + trimmed(comment.substring(words, item));
			start = 0;
			length = shape.words() - 1;
			caretAt = caret == item && item > to ? to - from + 1
					: Math.min(caret, to) - from;
		} else {
			start = Math.max(shape.words(), placeOf(shown, caret));
			boolean joint = isJoint(shown, start, words);
			start += joint ? 1 : 0;
			// Behind that blank, which has the place of a line's first
			// mark, all of the mark shows.
			boolean first = joint || start == shape.words() ||
					isJoint(shown, start - 1, words);
			from = first ? words : Math.max(words, Math.min(caret,
					shown.at(start - 1) + 1));
			to = start < shown.length()
					? Math.max(from, Math.min(end, shown.at(start))) : end;
			if (start < shown.length() && (first ||
					shape.text().charAt(start - 1) <= ' ') &&
					comment.substring(from, to).trim().isEmpty()) {
				// It stands between two words already.
				to = from;
			}
			caretAt = start + Math.max(0, Math.min(caret, to) - from);
			if (from == to) {
				return made;
			}
			// One mark of a link alone reads as a fault: all of it shows,
			// also of one that goes over the lines of its paragraph.
			DocEdit.Prose prose = lines.prose();
			int a = prose.of(from);
			int b = prose.of(to);
			int line = prose.text().lastIndexOf('\n', a - 1) + 1;
			int behind = prose.text().indexOf('\n', a);
			int[] link = MarkdownRender.linkAt(prose.text().substring(line,
					behind < 0 ? prose.text().length() : behind),
					a - line, b - line);
			if (link != null) {
				a = Math.min(a, line + link[0]);
				b = Math.max(b, line + link[1]);
				from = Math.min(from, prose.at()[a]);
				to = Math.max(to, prose.at()[b - 1] + 1);
				start = Math.max(shape.words(), placeOf(shown, from));
				// The gap before it stays: behind a name, or between lines.
				while (start < shown.length() &&
						(shown.text().charAt(start) == DocComment.ROW ||
								isJoint(shown, start, words))) {
					++start;
				}
				length = Math.max(start, placeOf(shown, to)) - start;
				caretAt = start + Math.max(0, Math.min(prose.of(caret), b) - a);
				Traced.Builder all = new Traced.Builder();
				for (int i = a; i < b; ++i) {
					all.append(prose.text().substring(i, i + 1), prose.at()[i]);
				}
				source = all.build();
			}
		}
		source = source != null ? source : Traced.of(comment).sub(from, to);
		return new Made(shape.with(start, length, source.text()),
				new Traced.Builder().append(shown.sub(0, start))
						.append(source)
						.append(shown.sub(start + length, shown.length()))
						.build());
	}

	// Whether i of text is the blank a line whose words start at words is
	// joined with to the one above.
	private boolean isJoint(Traced text, int i, int words) {
		return i > 0 && i < text.length() && text.text().charAt(i) == ' ' &&
				!isOwn(text, i) && text.at(i - 1) < words;
	}

	// Where at of the comment is in text; right behind a name is before the
	// gap, which the comment has none for.
	private static int placeOf(Traced text, int at) {
		int i = 0;
		while (i < text.length() && text.at(i) < at &&
				(text.text().charAt(i) != DocComment.ROW ||
						text.at(i) + 1 < at)) {
			++i;
		}
		return i;
	}

	private static int trimmed(String s) {
		int length = s.length();
		while (length > 0 && s.charAt(length - 1) <= ' ') {
			--length;
		}
		return length;
	}

	// Whether there is nothing to read.
	boolean isEmpty() {
		return empty;
	}

	private static boolean isEmpty(List<MarkdownRender.Block> blocks) {
		for (MarkdownRender.Block block : blocks) {
			if (block.kind() == MarkdownRender.Kind.ITEM ||
					!block.text().text().trim().isEmpty()) {
				return false;
			}
		}
		return true;
	}

	boolean fits(int width, Look look) {
		return width == this.width && look.equals(this.look);
	}

	int width() {
		return width;
	}

	int height() {
		return height;
	}

	void draw(Canvas canvas) {
		Paint paint = new Paint();
		if (written) {
			paint.setColor(GROUND);
			canvas.drawRect(0, 0, width, height, paint);
		}
		paint.setColor(written ? look.colors.caretColor
				: look.colors.cardOutlineColor);
		canvas.drawRect(0, above, inset / 5, height - above, paint);
		Rect seen = canvas.getClipBounds();
		for (Part part : parts) {
			if (part.top < seen.bottom &&
					part.top + part.paragraph.height() > seen.top) {
				canvas.translate(inset, part.top);
				part.paragraph.draw(canvas, 0, width);
				canvas.translate(-inset, -part.top);
			}
		}
	}

	// Pale where the first word will be.
	void drawHint(Canvas canvas, String hint) {
		DocParagraph paragraph = new DocParagraph(new DocParagraph.Shape(
				MarkdownRender.Kind.PARAGRAPH, 0, hint,
				Collections.emptyList(), 0, 0, DocParagraph.Air.END, 0,
				hint.length(), hint), Math.max(1, (int) (width - inset)),
				look);
		canvas.save();
		canvas.clipRect(0, 0, width, height);
		canvas.translate(inset, parts.get(caretPart).top);
		paragraph.draw(canvas, 0, width);
		canvas.restore();
	}

	List<DocParagraph> paragraphs() {
		List<DocParagraph> paragraphs = new ArrayList<>();
		for (Part part : parts) {
			paragraphs.add(part.paragraph);
		}
		return paragraphs;
	}

	List<Stop> stops() {
		return stops;
	}

	// Whether what is at at in the comment is in stop.
	boolean isIn(Stop stop, int at) {
		return partOf(at) == parts.get(stop.part);
	}

	// The lines of stop, from the page's top.
	Rect bounds(Stop stop) {
		Part part = parts.get(stop.part);
		return new Rect(0, part.top, width, part.top +
				part.paragraph.rowTop(part.paragraph.rows()));
	}

	// Where the last line ends, from the page's left.
	float end() {
		return inset + parts.get(parts.size() - 1).paragraph.end();
	}

	// Where in the comment stop starts.
	int sourceOf(Stop stop) {
		return parts.get(stop.part).from.at(0);
	}

	// Where in the comment the character nearest to x and y was.
	int sourceAt(float x, float y) {
		Part part = partAt(y);
		DocParagraph paragraph = part.paragraph;
		return part.from.at(paragraph.row(Math.min(paragraph.rows() - 1,
				paragraph.rowAt(y - part.top))).offsetAt(x - inset));
	}

	private Part partAt(float y) {
		int i = 0;
		while (i + 1 < parts.size() && parts.get(i + 1).top <= y) {
			++i;
		}
		return parts.get(i);
	}

	// Where a caret goes for x and y: before what is hidden there, so that
	// showing it moves nothing that is before it.
	int caretAt(float x, float y) {
		Part part = partAt(y);
		int row = part.paragraph.rowAt(y - part.top);
		// The air between two paragraphs is the lower one's.
		return caretIn(Math.min(rows - 1, part.row + row), x);
	}

	// The same in a row of the page.
	int caretIn(int row, float x) {
		Part part = partWith(row);
		if (part.paragraph.shape().text().equals(NOTHING)) {
			return part.from.at(0);
		}
		row -= part.row;
		int at = Math.min(part.from.length(),
				part.paragraph.row(row).offsetAt(x - inset));
		// What is only shown, as the blank between two lines, is of what
		// follows it.
		return at > part.paragraph.rowStart(row) &&
				part.paragraph.text().charAt(at - 1) >= ' ' &&
				isOwn(part.from, at - 1)
				? part.from.at(at - 1) + 1 : part.from.at(at);
	}

	// Whether character i of text stands in the comment.
	private boolean isOwn(Traced text, int i) {
		return text.at(i) < comment.length() &&
				comment.charAt(text.at(i)) == text.text().charAt(i);
	}

	// The first or the last place of a caret in it.
	int edge(int row, boolean end) {
		return caretIn(row, end == isRightToLeft(row) ? 0 : 2f * width);
	}

	private boolean isRightToLeft(int row) {
		Part part = partWith(row);
		return part.paragraph.isRightToLeft(row - part.row);
	}

	private Part partWith(int row) {
		int i = parts.size() - 1;
		while (parts.get(i).row > row) {
			--i;
		}
		return parts.get(i);
	}

	// The capitals that start at the caret, as a keyboard asks for them.
	int capsMode(int modes) {
		if (caret < 0) {
			return 0;
		}
		DocParagraph paragraph = parts.get(caretPart).paragraph;
		CharSequence text = paragraph.text();
		int words = Math.min(caretAt, paragraph.shape().words());
		return paragraph.shape().kind() == MarkdownRender.Kind.CODE ? 0
				: TextUtils.getCapsMode(text.subSequence(words,
						text.length()), caretAt - words, modes);
	}


	int rows() {
		return rows;
	}

	// The paragraph of offset at of the comment.
	private Part partOf(int at) {
		if (at == caret) {
			return parts.get(caretPart);
		}
		int i = 0;
		while (i + 1 < parts.size()) {
			Traced from = parts.get(i).from;
			int end = from.at(from.length());
			int next = parts.get(i + 1).from.at(0);
			// What is hidden behind the last word is of its line.
			if (at <= end || at < next &&
					comment.lastIndexOf('\n', at - 1) < end) {
				break;
			}
			++i;
		}
		return parts.get(i);
	}

	// The place of offset at of the comment in the text of part.
	private int indexIn(Part part, int at) {
		if (at == caret) {
			return caretAt;
		}
		Traced from = part.from;
		int i = placeOf(from, at);
		// Behind the mark of an item, which is of its first word.
		while (i < from.length() && from.at(i) == at && from.at(i + 1) == at) {
			++i;
		}
		return i;
	}

	// From the page's left.
	float xOf(int at) {
		Part part = partOf(at);
		return inset + part.paragraph.xOf(indexIn(part, at));
	}

	// The x a selection from from to to starts and ends at, in the rows of
	// these, beside its first and its last character.
	float startOf(int from) {
		Part part = partOf(from);
		return inset + part.paragraph.startOf(indexIn(part, from));
	}

	float endOf(int to) {
		Part part = partOf(to);
		return inset + part.paragraph.endOf(indexIn(part, to));
	}

	// Its left and right end in the row of from.
	void spanOf(int from, int to, float[] out) {
		Part part = partOf(from);
		int start = indexIn(part, from);
		part.paragraph.spanOf(start, partOf(to) == part
				? Math.max(start, indexIn(part, to)) : part.from.length(), out);
		out[0] += inset;
		out[1] += inset;
	}

	int rowOf(int at) {
		Part part = partOf(at);
		return part.row + part.paragraph.rowOf(indexIn(part, at));
	}

	// The top and the bottom of the row of at, from the page's top.
	int rowTop(int at) {
		Part part = partOf(at);
		return part.top + part.paragraph.rowTop(part.paragraph.rowOf(
				indexIn(part, at)));
	}

	int rowBottom(int at) {
		Part part = partOf(at);
		return part.top + part.paragraph.rowTop(part.paragraph.rowOf(
				indexIn(part, at)) + 1);
	}

	// Under what of the comment is from from to to.
	void drawSelection(Canvas canvas, int from, int to, Paint paint) {
		Part first = partOf(from);
		Part last = partOf(to);
		for (int i = parts.indexOf(first); i < parts.size(); ++i) {
			Part part = parts.get(i);
			canvas.translate(inset, part.top);
			part.paragraph.select(canvas, part == first
					? indexIn(part, from) : 0, part == last
					? indexIn(part, to) : 0, part != last, paint);
			canvas.translate(-inset, -part.top);
			if (part == last) {
				break;
			}
		}
	}

	// As LineLayout.eachPart, of what is in one paragraph.
	void eachPart(Canvas canvas, int from, int to, LineLayout.Part mark) {
		Part part = partOf(from);
		int start = indexIn(part, from);
		int end = partOf(to) == part ? indexIn(part, to)
				: part.from.length();
		if (start < end) {
			canvas.translate(inset, part.top);
			part.paragraph.eachPart(canvas, start, end, mark);
			canvas.translate(-inset, -part.top);
		}
	}

	// Whether all characters of the comment from from to to are to be read.
	boolean shows(int from, int to) {
		Part part = partOf(from);
		int start = indexIn(part, from);
		for (int i = from; i < to; ++i) {
			int k = start + i - from;
			if (k >= part.from.length() || part.from.at(k) != i ||
					part.from.text().charAt(k) != comment.charAt(i)) {
				return false;
			}
		}
		return true;
	}
}
