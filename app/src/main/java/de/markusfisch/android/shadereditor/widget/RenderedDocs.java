package de.markusfisch.android.shadereditor.widget;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.MarkdownTool;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.DocEdit;
import de.markusfisch.android.shadereditor.syntax.DocTags;
import de.markusfisch.android.shadereditor.syntax.FunctionDoc;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// The doc comments of the document a CodeView shows that stand rendered in the
// place of their lines. One opens, to show its source, when something is
// selected in it (Document.select): a tap, a match, a place gone to, Undo; and
// when it is being written. A caret that only moves (Document.move) goes over
// it. One that is open closes once the selection has left it and nothing moves
// any more. A caret at an end of the text, where one opens, opens none: typing
// there opens a line before or after it.
//
// Comments are found and their pages laid out in the background, never in a
// frame: first those around the lines shown, then all. A text is given to the
// view once its first ones are made (ahead); until then the view keeps the
// text before, so what is drawn and what is edited are always the same. Only a
// view that had no size waits with its first frame. What changes a height
// keeps the caret's line where it is on screen, else what is at the top.
final class RenderedDocs implements Document.Folds {
	// An edit rests this long before a comment it made is found.
	private static final long REST = 300;
	// The selection rests this long before the comment it left closes: longer
	// than a held key waits before it repeats.
	private static final long LEFT = 600;
	// The lines above the first shown that are read for a comment that
	// starts there, before all of the text is read.
	private static final int ABOVE = 200;
	// The comments behind these show their source, as each page takes memory:
	// far more than files have.
	private static final int MOST = 1000;
	// Of an edit that brings more lines the comments are read as of a file.
	private static final int BROUGHT = 200;

	private static final class Doc extends LineBlocks.Block {
		private DocPage page;
		// Whether page is of lines that were edited since.
		private boolean stale;
		// What wrong() found in the text of wrongRevision.
		@Nullable
		private List<DocEdit.Param> wrong;
		private int wrongRevision;

		Doc(int from, int to, DocPage page) {
			super(from, to, page.height());
			this.page = page;
		}
	}

	// Of what is below comments, all in view at once and more.
	private static final int MOST_HEADS = 100;

	private final CodeView view;
	private final CodeAppearance appearance;
	private final LineGeometry lines;
	private final DocumentWork work;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable read = this::read;
	// What the first frame shows, from before it is due; null for none.
	@Nullable
	private Lay ahead;
	private final Runnable close = this::close;
	private boolean on;
	private boolean connected;
	private Document document;
	private Syntax syntax;
	@Nullable
	private LineMarks marks;
	// Whether the comments around the lines shown were asked for, the frame
	// waits for them, the caret is what it is to show, and all of the text
	// was read.
	private boolean looked;
	private boolean waiting;
	private boolean atCaret;
	private boolean complete;
	// Whether read is posted, and when it is to run.
	private boolean posted;
	private long due;
	// Whether one may be open that the selection left.
	private boolean open;
	// Null while there is none.
	@Nullable
	private LineBlocks blocks;
	// What the pages asked for last are made for.
	private int width;
	private DocPage.Look look;
	// Where the finger is that selects, else NaN.
	private float finger = Float.NaN;
	// Whether one is written in as it stands, instead of being opened.
	private boolean inPlace;
	// The one that is, or null: it has the caret, at caret, or a selection
	// inside.
	@Nullable
	private Doc writing;
	private int caret = -1;
	// Its lines before the word a keyboard composes, and how wide the widest
	// was when the caret came.
	private DocEdit before;
	private int wide;
	// Whether the change being made is of a rule here, and whether one of
	// this step typed something.
	private boolean own;
	private boolean grew;
	// The one a word was composed in when finish was asked last, and that if
	// the caret has gone since.
	private Doc unlooked;
	private Doc left;
	// The lines that came in with whole comments; none while the first is -1.
	private int broughtFrom = -1;
	private int broughtTo;
	// What is below a comment, read once for each head of it.
	private final Map<String, Knowledge.Symbol> heads = new HashMap<>();
	// Where the parameters were asked for that can be described; they are
	// offered until the caret or the text is another.
	@Nullable
	private Document.Selection asked;
	private int askedRevision;

	RenderedDocs(CodeView view, CodeAppearance appearance,
			LineGeometry lines, DocumentWork work) {
		this.view = view;
		this.appearance = appearance;
		this.lines = lines;
		this.work = work;
	}

	void setInPlace(boolean inPlace) {
		this.inPlace = inPlace;
	}

	// Whether they are written in as they stand.
	boolean writes() {
		return blocks != null && mayWrite();
	}

	private boolean mayWrite() {
		return inPlace && on && document != null && !document.isReadOnly();
	}

	boolean isWriting() {
		return writing != null;
	}

	DocPage writtenPage() {
		return writing.page;
	}

	// What to write in the one written in that has no words yet, or null.
	@Nullable
	String hint() {
		Knowledge.Symbol symbol = writing == null ||
				!writing.page.isEmpty() || !linesOf(writing).isEmpty()
				? null : described(writing);
		return symbol == null ? null : view.getContext().getString(
				R.string.description_hint_function, symbol.name());
	}

	// The function or macro that doc describes, or null.
	@Nullable
	private Knowledge.Symbol described(Doc doc) {
		String head = FunctionDoc.head(document.text(), doc.to());
		if (head != null && !heads.containsKey(head)) {
			if (heads.size() > MOST_HEADS) {
				heads.clear();
			}
			heads.put(head, FunctionDoc.described(head));
		}
		return heads.get(head);
	}

	// The names of parameters in block that what it describes has not.
	List<DocEdit.Param> wrong(LineBlocks.Block block) {
		Doc doc = (Doc) block;
		if (doc.wrong == null || doc.wrongRevision != document.revision()) {
			doc.wrongRevision = document.revision();
			String s = comment(doc.from(), doc.to());
			Knowledge.Symbol symbol = s.contains("param")
					? described(doc) : null;
			doc.wrong = symbol == null ? List.of()
					: new DocTags(new DocEdit(s), symbol).wrong();
		}
		return doc.wrong;
	}

	// Has the names offered that can be described, until something changes.
	void askTag() {
		asked = document.selection();
		askedRevision = document.revision();
	}

	// Puts the tag for name, one of those offered.
	void putTag(String name) {
		Knowledge.Symbol symbol = writing == null ? null
				: described(writing);
		if (symbol == null) {
			return;
		}
		int start = document.text().lineStart(writing.from());
		DocEdit.Edit edit = new DocTags(linesOf(writing), symbol).put(name,
				document.selection().head() - start);
		document.beginBatch();
		// As a tool: nothing is mended after it.
		before = null;
		try {
			make(start, edit);
		} finally {
			document.endBatch();
		}
	}

	boolean isWritten(@Nullable LineBlocks.Block doc) {
		return doc != null && doc == writing;
	}

	// Whether the caret is in a comment, and whether that shows its lines.
	boolean isAtComment() {
		return withCaret() != null;
	}

	boolean isBare() {
		return withCaret() != writing;
	}

	@Nullable
	private Doc withCaret() {
		if (!writes()) {
			return null;
		}
		int line = document.text().lineOf(document.selection().head());
		int i = blocks.from(line);
		// Above all of the text is outside of a page.
		return i < blocks.size() && blocks.get(i).from() <= line &&
				!blocks.get(i).isFailing() &&
				(document.selection().head() > 0 || blocks.get(i).isOpen())
				? (Doc) blocks.get(i) : null;
	}

	// Shows the lines of the one with the caret as the file has them, or the
	// page again.
	void toggleBare() {
		Doc doc = withCaret();
		if (doc == null) {
			return;
		}
		int i = indexOf(doc);
		boolean lines = doc == writing;
		if (lines) {
			leave();
			open = true;
		}
		keeping(() -> blocks.open(i, lines));
		write();
		view.tellComment();
	}

	// What the tools do where the caret is, or null where it is in no page.
	@Nullable
	CodeView.Comment tools(List<String> targets) {
		Document.Selection selection = document.selection();
		if (writing == null || writing != docOf(selection.anchor(),
				selection.head())) {
			return null;
		}
		int start = document.text().lineStart(writing.from());
		DocEdit lines = linesOf(writing);
		Document prose = proseOf(lines.prose(), start);
		Set<MarkdownTool> on = EnumSet.noneOf(MarkdownTool.class);
		Set<MarkdownTool> usable = EnumSet.noneOf(MarkdownTool.class);
		for (MarkdownTool tool : MarkdownTool.values()) {
			if (tool.isOn(prose)) {
				on.add(tool);
			}
			if (isUsable(tool, lines, start)) {
				usable.add(tool);
			}
		}
		int below = writing.to() + 1;
		Knowledge.Symbol symbol = described(writing);
		List<String> words = targets;
		boolean more = false;
		if (symbol != null) {
			DocTags tags = new DocTags(lines, symbol);
			List<String> missing = tags.missing();
			more = selection.isEmpty() && !missing.isEmpty();
			if (words.isEmpty() && selection.isEmpty()) {
				words = selection.equals(asked) &&
						askedRevision == document.revision() ? missing
						: tags.offers(selection.head() - start);
			}
		}
		return new CodeView.Comment(false, below >= document.text()
				.lineCount() || document.text().line(below).trim().isEmpty(),
				symbol != null, more, on, usable, words);
	}

	private boolean isUsable(MarkdownTool tool, DocEdit lines, int start) {
		int from = document.selection().start() - start;
		return lines.isWords(from, document.selection().end() - start) &&
				(lines.takesMark(from) || tool != MarkdownTool.HEADING &&
						tool != MarkdownTool.LIST);
	}

	// With the selection where it is in the comment that begins at start.
	private Document proseOf(DocEdit.Prose prose, int start) {
		Document words = new Document(Text.of(prose.text()));
		Document.Selection selection = document.selection();
		words.select(prose.of(selection.anchor() - start),
				prose.of(selection.head() - start));
		return words;
	}

	// Has tool do in the comment what it does in its Markdown, as one step.
	void use(MarkdownTool tool) {
		Document.Selection selection = document.selection();
		if (writing == null || writing != docOf(selection.anchor(),
				selection.head())) {
			return;
		}
		int start = document.text().lineStart(writing.from());
		DocEdit lines = linesOf(writing);
		if (!isUsable(tool, lines, start)) {
			return;
		}
		document.beginBatch();
		// It is no typing: no line is mended or broken after it.
		own = true;
		before = null;
		try {
			ready(tool, lines, start);
			apply(tool, start);
		} finally {
			own = false;
			document.endBatch();
		}
	}

	// Changes the lines so that they mean the same without the marks that
	// tool takes off, or have room for those it puts.
	private void ready(MarkdownTool tool, DocEdit lines, int start) {
		Document.Selection selection = document.selection();
		int from = selection.start() - start;
		int to = selection.end() - start;
		DocEdit.Edit room = lines.room(from);
		List<DocEdit.Edit> edits = List.of();
		if (room != null) {
			edits = List.of(room);
		} else if (tool == MarkdownTool.HEADING) {
			edits = tool.isOn(proseOf(lines.prose(), start))
					? lines.parted(from, from) : lines.inOneLine(from);
		} else if (tool == MarkdownTool.LIST && lines.isItems(from, to)) {
			edits = lines.parted(from, to);
		}
		int anchor = selection.anchor() - start;
		int head = selection.head() - start;
		for (DocEdit.Edit edit : edits) {
			document.replace(start + edit.from(), start + edit.to(),
					Text.of(edit.text()));
			anchor = moved(anchor, edit);
			head = moved(head, edit);
		}
		document.select(start + anchor, start + head);
	}

	private static int moved(int at, DocEdit.Edit edit) {
		return at < edit.from() ? at
				: at < edit.to() ? edit.from()
				: at == edit.to() ? edit.caret()
				: at + edit.text().length() - edit.to() + edit.from();
	}

	// What tool does in the Markdown of the comment that starts at start.
	private void apply(MarkdownTool tool, int start) {
		DocEdit.Prose prose = linesOf(writing).prose();
		Document words = proseOf(prose, start);
		List<Document.Change> changes = new ArrayList<>();
		words.addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text before) {
				changes.add(change);
			}
		});
		tool.apply(words);
		int[] at = prose.at();
		for (Document.Change change : changes) {
			int first = change.start();
			int removed = change.removed().length();
			int added = change.inserted().length();
			int from = at[first];
			int to = removed > 0 ? at[first + removed - 1] + 1 : from;
			if (!document.replace(start + from, start + to,
					change.inserted())) {
				return;
			}
			int[] now = new int[at.length + added - removed];
			for (int i = 0; i < now.length; ++i) {
				now[i] = i < first ? at[i] : i < first + added
						? from + i - first
						: at[i - added + removed] + added - (to - from);
			}
			at = now;
		}
		Document.Selection now = words.selection();
		document.select(start + at[now.anchor()], start + at[now.head()]);
	}

	// The one written in shows its lines: its next page is a plain one.
	private void leave() {
		lookAtLeft();
		if (writing != null) {
			writing.stale = true;
			writing = null;
		}
	}

	private String comment(int from, int to) {
		Text text = document.text();
		return text.substring(text.lineStart(from), text.lineStart(to) +
				text.line(to).length());
	}

	// The comment that stands as a page and has both places, or null.
	@Nullable
	private Doc docOf(int anchor, int head) {
		if (!writes()) {
			return null;
		}
		Text text = document.text();
		Doc doc = (Doc) hiding(text.lineOf(head));
		if (doc == null || anchor != head &&
				hiding(text.lineOf(anchor)) != doc) {
			return null;
		}
		// Above all of the text is outside.
		return head == 0 || anchor == 0 ? null : doc;
	}

	// The comment with the selection gets a page to write in, the one before
	// it a plain one. What is above stays where it is on screen.
	private void write() {
		Document.Selection selection = document.selection();
		if (writing != null && docOf(selection.anchor(),
				selection.head()) != writing) {
			lookAtLeft();
			selection = document.selection();
		}
		Doc now = docOf(selection.anchor(), selection.head());
		int at = now == null || !selection.isEmpty() ? -1
				: selection.head() - document.text().lineStart(now.from());
		if (now == writing && (now == null || at == caret && !now.stale &&
				now.page.fits(width, look))) {
			return;
		}
		Doc left = writing != now ? writing : null;
		int line = now != null ? now.from() : view.caretLineInSight();
		float y = line < 0 ? 0 : view.lineTop(line) - view.getScrollY();
		if (now != null && now != writing) {
			before = linesOf(now);
			wide = before.widest();
		}
		writing = now;
		caret = at;
		for (Doc doc : new Doc[]{left, now}) {
			if (doc != null) {
				lay(doc);
			}
		}
		if (line > -1) {
			view.moveTo(Math.round(view.lineTop(line) - y), true);
		}
		view.drawAnew();
		view.tellComment();
		if (left != null && complete) {
			readLater(0);
		}
	}

	// Gives doc the page its lines make, to write in if it is the one.
	private void lay(Doc doc) {
		String s = comment(doc.from(), doc.to());
		DocEdit lines = doc == writing ? new DocEdit(s) : null;
		doc.page = new DocPage(s, syntax.docPage(s), width, look, lines,
				lines == null || caret < 0 ? -1 : lines.near(caret), doc.page);
		doc.stale = false;
		if (lines != null && !view.isComposing()) {
			before = lines;
		}
		blocks.setHeight(indexOf(doc), doc.page.height());
	}

	@Override
	@Nullable
	public Document.Selection inside(int anchor, int head, boolean forward) {
		Doc doc = docOf(anchor, head);
		if (doc == null) {
			return null;
		}
		int start = document.text().lineStart(doc.from());
		DocEdit lines = new DocEdit(comment(doc.from(), doc.to()));
		int to = lines.stop(head - start, forward);
		if (anchor != head) {
			// One that leaves it takes it whole.
			return to < 0 ? null : new Document.Selection(
					start + lines.near(anchor - start), start + to);
		} else if (to > -1) {
			return new Document.Selection(start + to, start + to);
		}
		int out = forward ? doc.to() + 1 : doc.from() - 1;
		Text text = document.text();
		if (out >= text.lineCount()) {
			to = start + lines.near(head - start);
		} else {
			to = out < 0 ? 0 : text.lineStart(out) +
					(forward ? 0 : text.line(out).length());
			if (out >= 0 && docOf(to, to) != null) {
				return inside(to, to, forward);
			}
		}
		return new Document.Selection(to, to);
	}

	// Makes edit, of the comment that starts at start, with its caret.
	// Returns whether the document took it.
	private boolean make(int start, DocEdit.Edit edit) {
		document.beginBatch();
		try {
			int from = start + edit.from();
			int to = start + edit.to();
			int length = document.text().length();
			if (to > length) {
				// The text ends with the comment.
				to = length;
				from = Math.max(0, edit.text().isEmpty() ? from - 1 : from);
			}
			if (!put(from, to, edit.text())) {
				return false;
			}
			int at = Math.min(document.text().length(),
					start + edit.caret());
			document.move(at, at, true);
			return true;
		} finally {
			document.endBatch();
		}
	}

	// Returns whether the document took it.
	private boolean put(int from, int to, String text) {
		own = true;
		try {
			return document.replace(from, to, Text.of(text));
		} finally {
			own = false;
		}
	}

	private DocEdit linesOf(Doc doc) {
		return new DocEdit(comment(doc.from(), doc.to()));
	}

	@Override
	public boolean enter() {
		Document.Selection selection = document.selection();
		if (docOf(selection.anchor(), selection.head()) == null) {
			return false;
		}
		document.beginBatch();
		try {
			put(selection.start(), selection.end(), "");
			int head = document.selection().head();
			Doc doc = docOf(head, head);
			if (doc == null) {
				return true;
			}
			int start = document.text().lineStart(doc.from());
			DocEdit.Edit edit = linesOf(doc).enter(head - start);
			if (edit.caret() > -1) {
				make(start, edit);
				return true;
			}
			make(start, new DocEdit.Edit(edit.from(), edit.to(), edit.text(),
					edit.from()));
			if (doc.to() == document.text().lineCount() - 1) {
				// Nothing is below it yet.
				int length = document.text().length();
				put(length, length, "\n");
			}
			int below = document.text().lineStart(doc.to() + 1);
			document.move(below, below, true);
		} finally {
			document.endBatch();
		}
		return true;
	}

	@Override
	public Text incoming(int from, int to, Text text) {
		Doc doc = docOf(from, to);
		if (doc == null) {
			return text;
		}
		int start = document.text().lineStart(doc.from());
		DocEdit lines = linesOf(doc);
		// Only among its words, not where a line starts or the whole goes.
		return from - start < lines.wordsAt(from - start) ||
				to - start < lines.wordsAt(to - start) ? text
				: Text.of(lines.inserted(text.toString(), from - start));
	}

	// What is copied from from to to without the comment's marks, or null
	// for elsewhere.
	@Nullable
	String copied(int from, int to) {
		Doc doc = docOf(from, to);
		if (doc == null) {
			return null;
		}
		int start = document.text().lineStart(doc.from());
		return linesOf(doc).copied(from - start, to - start);
	}

	@Override
	public boolean guards(Text text, int from, int to) {
		Doc first = writes() ? (Doc) hiding(text.lineOf(from)) : null;
		Doc last = writes() ? (Doc) hiding(text.lineOf(to)) : null;
		boolean backward = document.selection().head() >= to;
		if (first != null && first == last) {
			int start = text.lineStart(first.from());
			if (from == 0 && document.selection().isEmpty() &&
					document.selection().head() == 0) {
				// From above all of the text into it.
				int at = linesOf(first).near(0);
				document.select(at, at);
				return true;
			}
			DocEdit.Edit edit = linesOf(first).erase(from - start, to - start,
					backward);
			if (edit != null) {
				make(start, edit);
			}
			return edit != null;
		}
		Doc into = backward ? first : last;
		if (into == null) {
			return open(text.lineOf(from), text.lineOf(to));
		}
		// From code beside one: into it, and nothing is erased.
		int at = backward ? text.lineStart(into.to()) +
				text.line(into.to()).length() : text.lineStart(into.from());
		document.select(at, at);
		return true;
	}

	// Of a step that is typed, once its word is whole: while a keyboard
	// composes one nothing changes under it.
	@Override
	public void finish() {
		if (!mayWrite() || own) {
			return;
		}
		if (left != null) {
			int i = blocks != null ? indexOf(left) : 0;
			// What came since may have taken it away.
			if (blocks != null && i < blocks.size() && blocks.get(i) == left) {
				keepApart(left);
			}
			left = null;
		}
		if (view.isComposing()) {
			unlooked = writing;
			return;
		}
		unlooked = null;
		if (writing != null) {
			finishWriting();
			before = writing != null ? linesOf(writing) : null;
		} else if (grew && document.selection().isEmpty()) {
			// "///" begins one, and wants a blank before the words.
			Text text = document.text();
			int head = document.selection().head();
			int line = text.lineOf(head);
			String s = text.line(line);
			if (s.endsWith("///") && s.trim().equals("///") &&
					head == text.lineStart(line) + s.length() &&
					withoutBlock(line) && begun(line) != null) {
				put(head, head, " ");
			}
		}
	}

	private void finishWriting() {
		DocEdit before = this.before;
		DocEdit was = before;
		while (writing != null) {
			int start = document.text().lineStart(writing.from());
			int head = document.selection().head();
			if (grew && comment(writing.from(), writing.to()).trim()
					.equals("/// /")) {
				// A line of slashes is no comment.
				put(head - 2, head - 1, "");
				return;
			}
			if (!keepApart(writing)) {
				return;
			}
			start = document.text().lineStart(writing.from());
			head = document.selection().head();
			DocEdit now = linesOf(writing);
			DocEdit.Edit edit;
			if (docOf(document.selection().anchor(), head) != writing ||
					!document.selection().isEmpty()) {
				return;
			}
			if (was == null && !grew) {
				return;
			}
			edit = before != null ? now.mend(before, head - start) : null;
			before = null;
			if (edit == null) {
				edit = grew ? now.tidy(head - start, wide, was)
						: was == null ? null
						: now.fill(head - start, wide, was);
				if (edit == null) {
					return;
				}
				// Once is enough.
				was = null;
			}
			if (edit != null && !make(start, edit)) {
				return;
			}
		}
	}

	// Nothing in doc ends it early or takes in the code below. Returns false
	// if the document refused what that needs.
	private boolean keepApart(Doc doc) {
		int start = document.text().lineStart(doc.from());
		for (DocEdit.Edit edit; (edit = linesOf(doc).guard(0)) != null; ) {
			if (!put(start + edit.from(), start + edit.to(), edit.text())) {
				return false;
			}
		}
		return true;
	}

	// Before the one written in is left: a word still composed in it is whole
	// then, whatever the keyboard says later.
	private void lookAtLeft() {
		left = unlooked == writing ? unlooked : null;
		unlooked = null;
		if (left != null) {
			document.finish();
		}
	}

	// Whether line is of no comment that is known.
	private boolean withoutBlock(int line) {
		int i = blocks != null ? blocks.from(line) : 0;
		return blocks == null || i == blocks.size() ||
				blocks.get(i).from() > line;
	}

	// The lines of the comment of slashes that the caret, in line, has just
	// begun, which may have no words yet; null for none.
	@Nullable
	private int[] begun(int line) {
		if (!DocEdit.isLine(document.text().line(line))) {
			return null;
		}
		int end = document.text().lineStart(line) +
				document.text().line(line).length();
		Text words = document.text().replace(end, end, Text.of(" x"));
		for (int[] doc : syntax.docs(words, line, line + 1)) {
			if (doc[0] <= line && doc[1] >= line) {
				return doc;
			}
		}
		return null;
	}

	// Sets the comments that this step brought at once: one begun with
	// slashes, and those that came in whole, by Undo or a paste.
	private void bring() {
		Text text = document.text();
		List<int[]> found = new ArrayList<>();
		if (broughtFrom > -1 && syntax.mayHaveDocs(text, broughtFrom,
				broughtTo + 1)) {
			for (int[] doc : syntax.docs(text, broughtFrom, broughtTo + 1)) {
				// A block that ends elsewhere is one that is being typed.
				if (doc[0] >= broughtFrom && doc[1] <= broughtTo ||
						DocEdit.isLine(text.line(doc[0]))) {
					found.add(doc);
				}
			}
		}
		if (found.isEmpty() && document.selection().isEmpty()) {
			int line = text.lineOf(document.selection().head());
			int[] doc = withoutBlock(line) ? begun(line) : null;
			if (doc != null) {
				found.add(doc);
			}
		}
		if (found.isEmpty()) {
			return;
		}
		List<Doc> all = new ArrayList<>();
		for (int i = 0; blocks != null && i < blocks.size(); ++i) {
			all.add((Doc) blocks.get(i));
		}
		boolean more = false;
		for (int[] doc : found) {
			int i = 0;
			while (i < all.size() && all.get(i).to() < doc[0]) {
				++i;
			}
			if (i < all.size() && all.get(i).from() == doc[0] &&
					all.get(i).to() == doc[1]) {
				continue;
			}
			while (i < all.size() && all.get(i).from() <= doc[1]) {
				all.remove(i);
			}
			String s = comment(doc[0], doc[1]);
			all.add(i, new Doc(doc[0], doc[1], new DocPage(s,
					syntax.docPage(s), width, look)));
			more = true;
		}
		if (more) {
			writing = null;
			keeping(() -> {
				set(new LineBlocks(all, appearance.lineHeight));
				fail();
			});
		}
	}

	// Notes what change brings that may be whole comments.
	private void note(Document.Change change, Text before) {
		int lines = change.inserted().lineCount();
		int line = before.lineOf(change.start());
		if (broughtFrom > -1) {
			broughtFrom = Math.min(broughtFrom, line);
			broughtTo += lines - change.removed().lineCount();
		}
		if (lines > BROUGHT || lines == 1 &&
				!DocEdit.begins(change.inserted().line(0))) {
			return;
		}
		broughtTo = broughtFrom < 0 ? line + lines - 1
				: Math.max(broughtTo, line + lines - 1);
		broughtFrom = broughtFrom < 0 ? line : broughtFrom;
	}

	// The comment change is in, before it, if it is still one after it: it
	// goes on, set or as its lines.
	@Nullable
	private Doc kept(Document.Change change, Text before) {
		int i = writes() ? blocks.from(before.lineOf(change.start())) : 0;
		if (blocks == null || i >= blocks.size() || !writes()) {
			return null;
		}
		Doc doc = (Doc) blocks.get(i);
		int last = doc.to() + change.inserted().lineCount() -
				change.removed().lineCount();
		return change.start() >= before.lineStart(doc.from()) &&
				change.start() + change.removed().length() <=
						before.lineStart(doc.to()) +
								before.line(doc.to()).length() &&
				last >= doc.from() && last < document.text().lineCount() &&
				// An empty line before or after it is none of it.
				!document.text().line(doc.from()).trim().isEmpty() &&
				!document.text().line(last).trim().isEmpty() &&
				is(comment(doc.from(), last), doc == writing) ? doc : null;
	}

	// What is typed in the one written in may still be parted from the code.
	private static boolean is(String comment, boolean written) {
		return comment.length() <= DocEdit.LONGEST && (written
				? DocEdit.isNearly(comment) : DocEdit.is(comment));
	}

	void setOn(boolean on) {
		if (on == this.on) {
			return;
		}
		lookAtLeft();
		this.on = on;
		writing = null;
		forget();
		if (blocks != null) {
			keeping(() -> set(null));
		}
		view.invalidate();
	}

	void setDocument(Document document, Syntax syntax,
			@Nullable LineMarks marks) {
		this.document = document;
		this.syntax = syntax;
		this.marks = marks;
		if (ahead != null && ahead.of != document) {
			ahead = null;
		}
		forget();
		atCaret = false;
		writing = null;
		set(null);
	}

	private void forget() {
		looked = waiting = complete = false;
	}

	void connect() {
		connected = true;
		document.setFolds(this);
		if (looked && !waiting) {
			readLater(0);
		}
	}

	void disconnect() {
		if (connected) {
			document.setFolds(null);
		}
		connected = false;
		handler.removeCallbacks(read);
		posted = false;
		handler.removeCallbacks(close);
	}

	private void set(@Nullable LineBlocks blocks) {
		this.blocks = blocks;
		lines.setBlocks(blocks);
	}

	// Whether there is nothing to draw yet.
	boolean isWaiting() {
		return waiting;
	}

	// The page in the place of line, or null where its source shows.
	@Nullable
	LineBlocks.Block hiding(int line) {
		return blocks != null ? blocks.hiding(line) : null;
	}

	@NonNull
	static DocPage page(@NonNull LineBlocks.Block block) {
		return ((Doc) block).page;
	}

	// The blocks from the first to the last that are in view.
	int firstInView() {
		return blocks == null ? 0
				: blocks.from(view.lineAt(view.getScrollY()));
	}

	int lastInView() {
		if (blocks == null) {
			return -1;
		}
		int line = view.lineAt(view.getScrollY() + view.getHeight());
		int last = blocks.from(line);
		// One that goes on below the view ends behind line.
		return last < blocks.size() && blocks.get(last).from() <= line
				? last : last - 1;
	}

	int size() {
		return blocks == null ? 0 : blocks.size();
	}

	int indexOf(LineBlocks.Block block) {
		return blocks.from(block.from());
	}

	// Block index if it stands rendered, else null.
	@Nullable
	LineBlocks.Block rendered(int index) {
		return blocks != null && index < blocks.size() &&
				!blocks.get(index).isOpen() ? blocks.get(index) : null;
	}

	// A height may change while it is shown.
	boolean isEmpty() {
		return blocks == null || blocks.size() == 0;
	}

	// The selection made next, until NaN, is at y of the view: its line
	// comes to be there.
	void setFinger(float y) {
		finger = y;
	}

	@Override
	public int shown(int line, boolean down) {
		for (LineBlocks.Block doc; (doc = hiding(line)) != null; ) {
			line = down ? doc.to() + 1 : doc.from() - 1;
		}
		return line;
	}

	@Override
	public boolean open(int from, int to) {
		boolean hidden = hides(from, to);
		if (hidden) {
			leave();
			open = true;
			keeping(() -> {
				for (int i = blocks.from(from); i < blocks.size() &&
						blocks.get(i).from() <= to; ++i) {
					blocks.open(i, true);
				}
			});
		}
		return hidden;
	}

	// Whether any of the lines from from to to is hidden.
	private boolean hides(int from, int to) {
		boolean hidden = false;
		for (int i = blocks != null ? blocks.from(from) : 0; blocks != null &&
				i < blocks.size() && blocks.get(i).from() <= to; ++i) {
			hidden |= !blocks.get(i).isOpen();
		}
		return hidden;
	}

	@Override
	public void selected() {
		openSelected(false);
	}

	// Opens those an end of the selection is in, for a match also one that is
	// all of it. A caret at an end of the text is outside of what is there.
	void openSelected(boolean whole) {
		Text text = document.text();
		Document.Selection selection = document.selection();
		if (blocks == null || selection.isEmpty() && (selection.head() == 0 ||
				selection.head() == text.length())) {
			return;
		}
		Doc in = docOf(selection.anchor(), selection.head());
		if (in != null) {
			int start = text.lineStart(in.from());
			if (selection.isEmpty()) {
				// Not into the marks of a line, which do not show.
				int at = start + new DocEdit(comment(in.from(), in.to()))
						.near(selection.head() - start);
				if (at != selection.head()) {
					document.move(at, at, true);
				}
				return;
			} else if (!whole) {
				if (!selects(in)) {
					// None of the marks of a line, which do not show.
					DocEdit lines = new DocEdit(comment(in.from(), in.to()));
					int anchor = start + lines.near(
							selection.anchor() - start);
					int head = start + lines.near(selection.head() - start);
					if (anchor != selection.anchor() ||
							head != selection.head()) {
						document.move(anchor, head, true);
					}
				}
				return;
			} else if (in.page.shows(selection.start() - start,
					selection.end() - start)) {
				return;
			}
		}
		for (int end : new int[]{selection.start(), selection.end()}) {
			int line = text.lineOf(end);
			LineBlocks.Block doc = hiding(line);
			if (doc != null && (whole || !selects(doc))) {
				open(line, line);
			}
		}
	}

	// Whether all of doc is selected, and marked as a whole.
	boolean selects(LineBlocks.Block doc) {
		Text text = document.text();
		Document.Selection selection = document.selection();
		return !selection.isEmpty() &&
				selection.start() <= text.lineStart(doc.from()) &&
				selection.end() >= text.lineStart(doc.to()) +
						text.line(doc.to()).length();
	}

	private boolean isSelectedIn(LineBlocks.Block doc) {
		Text text = document.text();
		int start = text.lineOf(document.selection().start());
		int end = text.lineOf(document.selection().end());
		return start >= doc.from() && start <= doc.to() ||
				end >= doc.from() && end <= doc.to();
	}

	private void closeLater() {
		if (connected && open) {
			handler.removeCallbacks(close);
			handler.postDelayed(close, LEFT);
		}
	}

	private void close() {
		if (blocks == null) {
			return;
		} else if (view.isHeld()) {
			closeLater();
			return;
		}
		List<Integer> left = new ArrayList<>();
		open = false;
		for (int i = 0; i < blocks.size(); ++i) {
			if (blocks.get(i).isOpened()) {
				if (isSelectedIn(blocks.get(i))) {
					open = true;
				} else {
					left.add(i);
				}
			}
		}
		if (!left.isEmpty()) {
			keeping(() -> {
				for (int i : left) {
					blocks.open(i, false);
					if (((Doc) blocks.get(i)).stale) {
						lay((Doc) blocks.get(i));
					}
				}
			});
		}
	}

	void changed(Document.Change change, Text before) {
		grew |= !own && change.inserted().length() >
				change.removed().length();
		Doc doc = kept(change, before);
		if (doc != null) {
			blocks.grow(indexOf(doc), change.inserted().lineCount() -
					change.removed().lineCount());
			doc.stale = true;
			return;
		}
		note(change, before);
		if (writing != null && blocks.uncovers(change, before,
				document.text())) {
			writing = null;
		}
		if (blocks == null) {
			return;
		}
		Text after = document.text();
		Runnable move = () -> blocks.change(change, before, after);
		if (blocks.uncovers(change, before, after)) {
			int line = before.lineOf(change.start());
			float y = view.lineTop(line) - view.getScrollY();
			keeping(move, y >= 0 && y < view.getHeight() ? line : -1, true);
		} else {
			move.run();
		}
	}

	void updated(boolean edited) {
		if (look != null) {
			if (edited && mayWrite()) {
				bring();
			}
			write();
		}
		broughtFrom = -1;
		// A word that is composed is looked at once it is whole.
		grew &= view.isComposing();
		if (edited && complete) {
			readLater(REST);
		}
		closeLater();
	}

	void marksChanged() {
		if (blocks != null) {
			keeping(() -> {
				fail();
				openSelected(false);
			});
			write();
		}
	}

	// A comment with an error, with the line of the message that is open, or
	// with any line of an open conflict, shows its source.
	private void fail() {
		int[] errors = marks != null ? marks.errorLines() : new int[0];
		int row = marks != null ? marks.open() : -1;
		blocks.fail((from, to) -> {
			int i = Arrays.binarySearch(errors, from);
			i = i < 0 ? -i - 1 : i;
			return i < errors.length && errors[i] <= to ||
					row >= from && row <= to ||
					view.isInBands(from, to);
		});
	}

	// The view went to the caret: its line stays where it is while the first
	// pages come, which are looked for before the next frame: a jump may go
	// on from here.
	void arrived() {
		atCaret = true;
	}

	// Before each frame.
	void prepare() {
		if (!on || document == null || view.getHeight() <= 0 ||
				view.pageWidth(document) <= 0) {
			return;
		}
		int now = view.pageWidth(document);
		if (now != width || look == null || !look.isOf(appearance)) {
			width = now;
			look = DocPage.Look.of(appearance);
			if (complete) {
				readLater(0);
			}
		}
		if (!looked) {
			looked = true;
			look();
		}
	}

	// Lays out what a view of document is to show first, with the caret or
	// its first line at line, before it is given that document or has a size.
	// Runs then, unless null, once that is done: at once when there is nothing
	// to do, or no old text that could stay for so long. Each then runs, in
	// the order of the asks, so one that was asked for before others has to
	// know that itself.
	void ahead(Document document, Syntax syntax, int line,
			@Nullable Runnable then) {
		if (on) {
			Lay lay = first(document, syntax, line);
			if (syntax.mayHaveDocs(document.text(), lay.start, lay.to)) {
				if (ahead == null || !ahead.covers(lay)) {
					ahead = lay;
					lay.start();
				}
				if (then != null && view.getHeight() > 0 &&
						ahead.laid == null) {
					ahead.waiting.add(then);
					return;
				}
			}
		}
		if (then != null) {
			then.run();
		}
	}

	// What a view of document as it is now shows first, wherever on screen
	// line will be, which may be of a longer text it had before.
	private Lay first(Document document, Syntax syntax, int line) {
		line = Math.min(line, document.text().lineCount() - 1);
		int height = view.getHeight() > 0 ? view.getHeight()
				: view.getResources().getDisplayMetrics().heightPixels;
		int screen = height / appearance.lineHeight + 1;
		return new Lay(document, syntax, view.pageWidth(document),
				DocPage.Look.of(appearance), line,
				Math.max(0, line - screen - ABOVE),
				Math.max(0, line - 2 * screen), line + 2 * screen);
	}

	// Who waits for lay gets the text with pages that fit it by then.
	private void done(Lay lay) {
		if (on && !lay.waiting.isEmpty()) {
			Lay now = first(lay.of, lay.syntax, lay.line);
			if (!lay.covers(now)) {
				now.waiting.addAll(lay.waiting);
				if (lay == ahead) {
					ahead = now;
				}
				now.start();
				return;
			}
		}
		show(lay);
		for (Runnable then : lay.waiting) {
			then.run();
		}
	}

	private void look() {
		int first = view.lineAt(view.getScrollY());
		int screen = view.getHeight() / appearance.lineHeight + 1;
		int from = Math.max(0, first - screen);
		int to = first + 2 * screen;
		if (!syntax.mayHaveDocs(document.text(), Math.max(0, first - ABOVE),
				to)) {
			readLater(0);
			return;
		}
		Lay lay = new Lay(document, syntax, width, look, first,
				Math.max(0, first - ABOVE), from, to);
		waiting = true;
		if (ahead == null || !ahead.covers(lay)) {
			ahead = lay;
			lay.start();
		} else if (ahead.laid != null) {
			show(ahead);
		}
	}

	// The first frame has what it waits for.
	private void show(Lay lay) {
		if (lay != ahead || !waiting) {
			return;
		}
		ahead = null;
		if (lay.isCurrent()) {
			waiting = false;
			take(lay.laid, atCaret ? view.caretLineInSight() : -1, false);
			readLater(0);
		} else {
			// Of a text, a size or a setting that is gone.
			forget();
		}
		view.invalidate();
	}

	// Typing only puts off what waits already.
	private void readLater(long delay) {
		due = SystemClock.uptimeMillis() + delay;
		if (on && connected && (delay == 0 || !posted)) {
			handler.removeCallbacks(read);
			posted = handler.postDelayed(read, delay);
		}
	}

	private void read() {
		posted = false;
		long left = due - SystemClock.uptimeMillis();
		if (!on || writing != null && complete &&
				writing.page.fits(width, look)) {
			// The one written in is read once it is left.
			return;
		} else if (left > 0) {
			posted = handler.postDelayed(read, left);
			return;
		}
		Lay lay = new Lay(document, syntax, width, look, 0, 0, 0,
				document.text().lineCount());
		List<Doc> there = new ArrayList<>();
		for (int i = 0; blocks != null && i < blocks.size(); ++i) {
			Doc doc = (Doc) blocks.get(i);
			if (doc != writing && !doc.stale) {
				there.add(new Doc(doc.from(), doc.to(), doc.page));
			}
		}
		work.run(() -> {
			List<Doc> laid = lay.run(there);
			handler.post(() -> {
				// A newer text or size is read in its turn.
				if (lay.isCurrent()) {
					complete = take(laid, view.caretLineInSight(), true);
				} else if (lay.of == document && !complete) {
					readLater(0);
				}
			});
		});
	}

	// Laying out pages of a text, on any thread.
	private final class Lay {
		private final Document of;
		private final Syntax syntax;
		private final Text text;
		private final int revision;
		// 0 until the window told it.
		private volatile int width;
		private final DocPage.Look look;
		// The one it is asked for.
		private final int line;
		// The lines that are read, and the first a comment may end in.
		private final int start;
		private final int from;
		private final int to;
		// What is to run once it is done.
		private final List<Runnable> waiting = new ArrayList<>();
		// Null until it is done.
		@Nullable
		private volatile List<Doc> laid;

		Lay(Document of, Syntax syntax, int width, DocPage.Look look,
				int line, int start, int from, int to) {
			this.of = of;
			this.syntax = syntax;
			this.width = width;
			this.look = look;
			text = of.text();
			revision = of.revision();
			this.line = line;
			this.start = start;
			this.from = from;
			this.to = to;
		}

		void start() {
			work.soon(() -> {
				if (width == 0) {
					width = view.pageWidth(view.windowWidth(),
							text.lineCount());
				}
				laid = run(List.of());
				handler.post(() -> done(this));
			});
		}

		// Whether it lays out all that other does.
		boolean covers(Lay other) {
			return of == other.of && revision == other.revision &&
					(other.width == 0 || width == other.width) &&
					look.equals(other.look) &&
					start <= other.start && from <= other.from &&
					to >= other.to;
		}

		// Those there that did not change keep their page.
		List<Doc> run(List<Doc> there) {
			List<Doc> laid = new ArrayList<>();
			int k = 0;
			for (int[] doc : syntax.docs(text, start, to)) {
				if (laid.size() == MOST) {
					break;
				} else if (doc[1] < from) {
					continue;
				}
				while (k < there.size() && there.get(k).from() < doc[0]) {
					++k;
				}
				Doc same = k < there.size() ? there.get(k) : null;
				DocPage page = same != null && same.from() == doc[0] &&
						same.to() == doc[1] && same.page.fits(width, look)
						? same.page
						: page(text.substring(text.lineStart(doc[0]),
								text.lineStart(doc[1]) +
										text.line(doc[1]).length()));
				// One that says nothing, but maybe a tag, stays source.
				if (!page.isEmpty()) {
					laid.add(new Doc(doc[0], doc[1], page));
				}
			}
			return laid;
		}

		private DocPage page(String comment) {
			return new DocPage(comment, syntax.docPage(comment), width, look);
		}

		boolean isCurrent() {
			return on && of == document && revision == of.revision() &&
					width == RenderedDocs.this.width &&
					look.equals(RenderedDocs.this.look);
		}
	}

	// One that is new in a text read before was just written: it closes as
	// any other.
	// Returns false if they came too late: they are read once more.
	private boolean take(List<Doc> docs, int line, boolean rests) {
		int revision = document.revision();
		lookAtLeft();
		if (document.revision() != revision) {
			// They are of the text before.
			complete = false;
			readLater(0);
			return false;
		}
		Doc kept = writing;
		if (kept != null) {
			// Also one that has no words yet.
			docs = new ArrayList<>(docs);
			int i = 0;
			while (i < docs.size() && docs.get(i).from() < kept.from()) {
				++i;
			}
			if (i == docs.size() || docs.get(i).from() > kept.to()) {
				docs.add(i, new Doc(kept.from(), kept.to(), kept.page));
			}
			writing = null;
		}
		taken(docs, line, rests);
		write();
		view.tellComment();
		return true;
	}

	private void taken(List<Doc> docs, int line, boolean rests) {
		LineBlocks before = blocks;
		int was = before != null ? before.size() : 0;
		boolean same = docs.size() == was;
		boolean[] opened = new boolean[docs.size()];
		for (int i = 0; i < opened.length; ++i) {
			Doc doc = docs.get(i);
			int k = was > 0 ? before.from(doc.from()) : 0;
			Doc there = k < was && before.get(k).from() == doc.from() &&
					before.get(k).to() == doc.to() ? (Doc) before.get(k) : null;
			same &= there != null && there.page == doc.page;
			opened[i] = there != null ? there.isOpened() : complete;
		}
		if (same) {
			return;
		}
		keeping(() -> {
			set(docs.isEmpty() ? null
					: new LineBlocks(docs, appearance.lineHeight));
			for (int i = 0; i < opened.length; ++i) {
				if (opened[i]) {
					open = true;
					blocks.open(i, true);
				}
			}
			if (blocks != null) {
				fail();
			}
			openSelected(false);
		}, line, rests);
		closeLater();
	}

	private void keeping(Runnable change) {
		keeping(change, view.caretLineInSight(), true);
	}

	// Runs change and keeps line where it is on screen, else what is at the
	// top. With rests the view may stay beyond an end of the text for that.
	private void keeping(Runnable change, int line, boolean rests) {
		int scrollY = view.getScrollY();
		int plain = lines.plain(scrollY);
		float at = line < 0 ? 0 : hiding(line) != null && !Float.isNaN(finger)
				? finger - appearance.lineHeight / 2f
				: view.lineTop(line) - scrollY;
		List<Object> before = inSight();
		change.run();
		view.moveTo(line < 0 ? lines.placed(plain)
				: Math.round(view.lineTop(line) - at), rests);
		// Most often what changed is further down.
		if (!before.equals(inSight())) {
			view.drawAnew();
		}
	}

	// All a frame shows of pages and of where the lines are.
	private List<Object> inSight() {
		int y = view.getScrollY();
		int line = view.lineAt(y);
		List<Object> all = new ArrayList<>(List.of(y, line,
				view.lineTop(line)));
		int last = view.lineAt(y + view.getHeight());
		for (int i = blocks != null ? blocks.from(line) : 0; blocks != null &&
				i < blocks.size() && blocks.get(i).from() <= last; ++i) {
			Doc doc = (Doc) blocks.get(i);
			all.add(doc.from());
			all.add(doc.isOpen() ? doc.to() : doc.page);
		}
		return all;
	}
}
