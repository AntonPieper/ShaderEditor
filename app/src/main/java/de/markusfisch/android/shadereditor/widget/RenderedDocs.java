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
		// Whether page is of lines that were edited since.
		private boolean stale;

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
	// The one that is, or null: it has the caret, at caret, or a selection
	// inside.
	@Nullable
	private Doc writing;
	private int caret = -1;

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
		return inPlace && on && blocks != null && !document.isReadOnly();
	}

	boolean isWriting() {
		return writing != null;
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

	// The one written in shows its lines: its next page is a plain one.
	private void leave() {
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
		Doc now = docOf(selection.anchor(), selection.head());
		int at = now == null || !selection.isEmpty() ? -1
				: selection.head() - document.text().lineStart(now.from());
		if (now == writing && (now == null || at == caret && !now.stale &&
				now.page.fits(width, look))) {
			return;
		}
		Doc before = writing != now ? writing : null;
		int line = now != null ? now.from() : view.caretLineInSight();
		float y = line < 0 ? 0 : view.lineTop(line) - view.getScrollY();
		writing = now;
		caret = at;
		for (Doc doc : new Doc[]{before, now}) {
			if (doc != null) {
				lay(doc);
			}
		}
		if (line > -1) {
			view.moveTo(Math.round(view.lineTop(line) - y), true);
		}
		view.drawAnew();
		view.tellComment();
		if (before != null && complete) {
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

	// A break is made in the lines themselves.
	@Override
	public void breaks() {
		Document.Selection selection = document.selection();
		if (docOf(selection.anchor(), selection.head()) != null) {
			int line = document.text().lineOf(selection.head());
			open(line, line);
		}
	}

	@Override
	public boolean guards(Text text, int from, int to) {
		Doc first = writes() ? (Doc) hiding(text.lineOf(from)) : null;
		Doc last = writes() ? (Doc) hiding(text.lineOf(to)) : null;
		if (first != null && first == last) {
			int start = text.lineStart(first.from());
			DocEdit lines = new DocEdit(comment(first.from(), first.to()));
			if (from - start >= lines.wordsAt(to - start) &&
					to - start <= lines.endAt(to - start)) {
				return false;
			}
		}
		boolean backward = document.selection().head() >= to;
		Doc into = first == last ? null : backward ? first : last;
		if (into == null) {
			return open(text.lineOf(from), text.lineOf(to));
		}
		// From code beside one: into it, and nothing is erased.
		int at = backward ? text.lineStart(into.to()) +
				text.line(into.to()).length() : text.lineStart(into.from());
		document.select(at, at);
		return true;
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
				DocEdit.is(comment(doc.from(), last)) ? doc : null;
	}

	void setOn(boolean on) {
		if (on == this.on) {
			return;
		}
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
		Doc doc = kept(change, before);
		if (doc != null) {
			blocks.grow(indexOf(doc), change.inserted().lineCount() -
					change.removed().lineCount());
			doc.stale = true;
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
		if (look != null) {
			write();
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
		write();
		view.tellComment();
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
