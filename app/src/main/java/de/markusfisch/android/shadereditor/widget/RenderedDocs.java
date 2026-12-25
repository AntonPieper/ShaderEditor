package de.markusfisch.android.shadereditor.widget;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.DocEdit;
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

	private static final class Doc extends LineBlocks.Block {
		private DocPage page;

		Doc(int from, int to, DocPage page) {
			super(from, to, page.height());
			this.page = page;
		}
	}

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
	// The one that is, or null: it has the caret or a selection inside, and
	// its lines as they were when its page was made.
	@Nullable
	private Doc writing;
	private DocEdit lines0;
	private int caret = -1;
	private int written;
	// Whether the one with the caret was asked to show its lines.
	private boolean bare;
	// Whether the change being made is of a rule here, and whether the
	// last one typed made its comment longer.
	private boolean own;
	private boolean grew;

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

	private boolean writes() {
		return inPlace && on && blocks != null;
	}

	@Nullable
	DocPage writtenPage() {
		return writing != null ? writing.page : null;
	}

	// The first line of the one written in, else -1.
	int writtenFrom() {
		return writing != null ? writing.from() : -1;
	}

	boolean isWritten(@Nullable LineBlocks.Block doc) {
		return doc != null && doc == writing;
	}

	// Whether the caret is in a comment, and whether that shows its lines.
	boolean isAtComment() {
		return writing != null || inPlace && on && document != null &&
				isComment(document.text().lineOf(document.selection().head()));
	}

	boolean isBare() {
		return writing == null;
	}

	private boolean isComment(int line) {
		int i = blocks != null ? blocks.from(line) : 0;
		return blocks != null && i < blocks.size() &&
				blocks.get(i).from() <= line ||
				DocEdit.isLine(document.text().line(line));
	}

	// The key for the exact text, and back.
	void toggleBare() {
		if (!inPlace || !on) {
			return;
		}
		int line = document.text().lineOf(document.selection().head());
		if (writing != null) {
			bare = true;
			int i = indexOf(writing);
			writing = null;
			open = true;
			keeping(() -> blocks.open(i, true));
		} else if (isComment(line)) {
			bare = false;
			int i = blocks != null ? blocks.from(line) : 0;
			if (blocks != null && i < blocks.size() &&
					blocks.get(i).from() <= line) {
				keeping(() -> blocks.open(i, false));
			} else {
				make(line);
			}
			write(true);
		}
		view.drawAnew();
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

	// Shows line, of slashes, and those it goes on with as a page at once.
	private void make(int line) {
		Text text = document.text();
		int from = line;
		int to = line;
		while (from > 0 && DocEdit.isLine(text.line(from - 1))) {
			--from;
		}
		while (to < text.lineCount() - 1 &&
				DocEdit.isLine(text.line(to + 1))) {
			++to;
		}
		List<Doc> all = new ArrayList<>();
		boolean put = false;
		Doc made = new Doc(from, to, new DocPage(syntax.docPage(
				comment(from, to)), width, look));
		for (int i = 0; blocks != null && i < blocks.size(); ++i) {
			Doc doc = (Doc) blocks.get(i);
			if (doc.from() > to && !put) {
				all.add(made);
				put = true;
			}
			if (doc.from() > to || doc.to() < from) {
				all.add(doc);
			}
		}
		if (!put) {
			all.add(made);
		}
		set(new LineBlocks(all, appearance.lineHeight));
	}

	// The comment with the selection gets a page to write in, the one before
	// it a plain one. What is above stays where it is on screen.
	private void write(boolean anew) {
		Document.Selection selection = document.selection();
		Doc now = docOf(selection.anchor(), selection.head());
		int at = now == null || !selection.isEmpty() ? -1
				: selection.head() - document.text().lineStart(now.from());
		if (now == writing && (now == null || !anew && at == caret &&
				written == document.revision())) {
			return;
		}
		Doc before = writing != now ? writing : null;
		int line = now != null ? now.from() : view.caretLineInSight();
		float y = line < 0 ? 0 : view.lineTop(line) - view.getScrollY();
		if (before != null) {
			String s = comment(before.from(), before.to());
			page(before, new DocPage(syntax.docPage(s), width, look));
		}
		writing = now;
		caret = at;
		written = document.revision();
		if (now != null) {
			String s = comment(now.from(), now.to());
			lines0 = new DocEdit(s);
			page(now, new DocPage(syntax.docPage(s), width, look, s, lines0,
					at < 0 ? -1 : lines0.near(at)));
		}
		if (line > -1) {
			view.moveTo(Math.round(view.lineTop(line) - y), true);
		}
		view.drawAnew();
		if (before != null && complete) {
			readLater(0);
		}
	}

	private void page(Doc doc, DocPage page) {
		doc.page = page;
		blocks.setHeight(indexOf(doc), page.height());
	}

	// Makes edit, of the comment that starts at start, with its caret.
	private void make(int start, DocEdit.Edit edit) {
		own = true;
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
			if (from < to || !edit.text().isEmpty()) {
				document.replace(from, to, Text.of(edit.text()));
			}
			int at = Math.min(document.text().length(),
					start + edit.caret());
			document.move(at, at, true);
		} finally {
			own = false;
			document.endBatch();
		}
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

	@Override
	public boolean enter() {
		Document.Selection selection = document.selection();
		if (docOf(selection.anchor(), selection.head()) == null) {
			return false;
		}
		document.beginBatch();
		try {
			if (!selection.isEmpty()) {
				document.replace(selection.start(), selection.end(),
						Text.EMPTY);
			}
			int head = document.selection().head();
			Doc doc = docOf(head, head);
			if (doc == null) {
				return true;
			}
			int start = document.text().lineStart(doc.from());
			DocEdit.Edit edit = new DocEdit(comment(doc.from(), doc.to()))
					.enter(head - start);
			if (edit.caret() > -1) {
				make(start, edit);
				return true;
			}
			make(start, new DocEdit.Edit(edit.from(), edit.to(), "",
					edit.from()));
			if (doc.to() == document.text().lineCount() - 1) {
				// Nothing is below it yet.
				int length = document.text().length();
				own = true;
				document.replace(length, length, Text.of("\n"));
				own = false;
			}
			int below = document.text().lineStart(doc.to() + 1);
			document.move(below, below, true);
		} finally {
			document.endBatch();
		}
		return true;
	}

	@Override
	public Text incoming(int from, Text lines) {
		Doc doc = own ? null : docOf(from, from);
		if (doc == null) {
			return lines;
		}
		return Text.of(new DocEdit(comment(doc.from(), doc.to())).inserted(
				lines.toString(), from - document.text().lineStart(
						doc.from())));
	}

	// What is copied from from to to without the comment's marks, or null
	// for elsewhere.
	@Nullable
	String copied(int from, int to) {
		Doc doc = writing != null ? docOf(from, to) : null;
		if (doc == null) {
			return null;
		}
		int start = document.text().lineStart(doc.from());
		return new DocEdit(comment(doc.from(), doc.to())).copied(
				from - start, to - start);
	}

	@Override
	public boolean guards(Text text, int from, int to) {
		if (!writes()) {
			return open(text.lineOf(from), text.lineOf(to));
		}
		Doc first = (Doc) hiding(text.lineOf(from));
		Doc last = (Doc) hiding(text.lineOf(to));
		boolean backward = document.selection().head() >= to;
		if (first == null && last == null) {
			return hides(text.lineOf(from), text.lineOf(to)) &&
					open(text.lineOf(from), text.lineOf(to));
		} else if (first == last) {
			int start = text.lineStart(first.from());
			DocEdit.Edit edit = new DocEdit(comment(first.from(),
					first.to())).erase(from - start, to - start, backward);
			if (edit != null) {
				make(start, edit);
			}
			return edit != null;
		}
		// From code beside one: into it, and nothing is erased.
		Doc into = backward ? first : last;
		if (into != null) {
			int start = text.lineStart(into.from());
			String s = comment(into.from(), into.to());
			int at = start + new DocEdit(s).near(backward ? s.length() : 0);
			document.move(at, at, backward);
		}
		return true;
	}

	// What a key still needs once its word is whole: while a keyboard
	// composes one nothing changes.
	@Override
	public void finish() {
		boolean grew = this.grew;
		this.grew = false;
		if (!inPlace || !on || bare || own || view.isComposing() ||
				!document.selection().isEmpty()) {
			return;
		}
		Text text = document.text();
		int head = document.selection().head();
		int line = text.lineOf(head);
		if (writing == null) {
			// "///" typed begins one.
			if (grew && text.line(line).trim().equals("///") &&
					head == text.lineStart(line) + text.line(line).length()) {
				own = true;
				document.replace(head, head, Text.of(" "));
				own = false;
			}
			return;
		} else if (writing.from() == writing.to() &&
				text.line(line).trim().equals("/// /")) {
			// A line of slashes is none.
			String s = text.line(line);
			bare = true;
			make(text.lineStart(line), new DocEdit.Edit(s.length() - 2,
					s.length() - 1, "", s.length() - 1));
			return;
		}
		for (int i = 0; i < 20 && writing != null; ++i) {
			head = document.selection().head();
			int start = document.text().lineStart(writing.from());
			DocEdit now = new DocEdit(comment(writing.from(), writing.to()));
			DocEdit.Edit edit = i == 0 && lines0 != null
					? now.mend(lines0, head - start) : null;
			edit = edit == null ? now.guard(head - start) : edit;
			edit = edit == null && grew ? now.tidy(head - start) : edit;
			if (edit == null) {
				return;
			}
			make(start, edit);
		}
	}

	// Whether change only changed what is written in, which goes on.
	private boolean stays(Document.Change change, Text before) {
		Text after = document.text();
		int from = writing.from();
		int start = before.lineStart(from);
		int end = before.lineStart(writing.to()) +
				before.line(writing.to()).length();
		int last = writing.to() + change.inserted().lineCount() -
				change.removed().lineCount();
		return change.start() >= start &&
				change.start() + change.removed().length() <= end &&
				last >= from && last < after.lineCount() &&
				DocEdit.isNearly(comment(from, last));
	}

	void setOn(boolean on) {
		if (on == this.on) {
			return;
		}
		this.on = on;
		writing = null;
		bare = false;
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
		bare = grew = false;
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
			writing = null;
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
		if (!whole && docOf(selection.anchor(), selection.head()) != null ||
				whole && selection.isEmpty() && writes()) {
			return;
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
				}
			});
		}
	}

	void changed(Document.Change change, Text before) {
		grew |= !own && change.inserted().length() >
				change.removed().length();
		if (writing != null && stays(change, before)) {
			blocks.grow(indexOf(writing), change.inserted().lineCount() -
					change.removed().lineCount());
			return;
		}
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
		if (inPlace && on && look != null) {
			int line = document.text().lineOf(document.selection().head());
			bare &= isComment(line);
			if (edited && !bare && hiding(line) == null &&
					document.selection().isEmpty() &&
					DocEdit.isLine(document.text().line(line)) &&
					(blocks == null || blocks.from(line) == blocks.size() ||
							blocks.get(blocks.from(line)).from() > line)) {
				make(line);
			}
			write(false);
		}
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
			write(false);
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
			if (doc != writing) {
				there.add(new Doc(doc.from(), doc.to(), doc.page));
			}
		}
		work.run(() -> {
			List<Doc> laid = lay.run(there);
			handler.post(() -> {
				// A newer text or size is read in its turn.
				if (lay.isCurrent()) {
					take(laid, view.caretLineInSight(), true);
					complete = true;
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
						: new DocPage(syntax.docPage(text.substring(
								text.lineStart(doc[0]), text.lineStart(doc[1]) +
										text.line(doc[1]).length())),
								width, look);
				// One that says nothing, but maybe a tag, stays source.
				if (!page.isEmpty()) {
					laid.add(new Doc(doc[0], doc[1], page));
				}
			}
			return laid;
		}

		boolean isCurrent() {
			return on && of == document && revision == of.revision() &&
					width == RenderedDocs.this.width &&
					look.equals(RenderedDocs.this.look);
		}
	}

	// One that is new in a text read before was just written: it closes as
	// any other.
	private void take(List<Doc> docs, int line, boolean rests) {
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
		if (inPlace) {
			write(true);
		}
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
