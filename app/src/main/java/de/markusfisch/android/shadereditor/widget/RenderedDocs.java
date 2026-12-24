package de.markusfisch.android.shadereditor.widget;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// The doc comments of the document a CodeView shows that stand rendered in the
// place of their lines. A comment shows its source exactly while the selection
// touches it or an error is in it; nothing else is kept of that. A caret where
// the text opened touches nothing.
//
// The comments near the first lines shown are found before the first frame, all
// of them in the background then and when an edit has rested. Pages are laid
// out in the background a screen ahead; only where a frame jumps to a page that
// is not there yet does it lay it out itself. What changes a height keeps the
// caret's line where it is on screen, else what is at the top.
final class RenderedDocs {
	// An edit rests this long before a comment it made is rendered.
	private static final long REST = 300;
	// The lines above the first shown that are read for a comment that
	// starts there, before all of the text is read.
	private static final int ABOVE = 200;
	// Pages further away than this many screens are dropped.
	private static final int KEPT_SCREENS = 6;

	private static final class Doc extends LineBlocks.Block {
		@Nullable
		private DocPage page;
		private boolean asked;

		Doc(int from, int to, int height) {
			super(from, to, height);
		}
	}

	private final CodeView view;
	private final CodeAppearance appearance;
	private final LineGeometry lines;
	private final DocumentWork work;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable read = this::read;
	private boolean on;
	private boolean connected;
	private Document document;
	private Syntax syntax;
	@Nullable
	private LineMarks marks;
	// Whether comments were looked for, near the first lines shown or in
	// all of the text, and whether a frame showed what was found.
	private boolean looked;
	private boolean framed;
	// Null while there is none.
	@Nullable
	private LineBlocks blocks;
	// What the pages are made for.
	private int width;
	private DocPage.Look look;
	// Where the finger is that selects, else NaN.
	private float finger = Float.NaN;

	RenderedDocs(CodeView view, CodeAppearance appearance,
			LineGeometry lines, DocumentWork work) {
		this.view = view;
		this.appearance = appearance;
		this.lines = lines;
		this.work = work;
	}

	void setOn(boolean on) {
		if (on == this.on) {
			return;
		}
		this.on = on;
		looked = false;
		if (on) {
			readLater(0);
			view.invalidate();
		} else if (blocks != null) {
			keeping(() -> set(null));
		}
	}

	void setDocument(Document document, Syntax syntax,
			@Nullable LineMarks marks) {
		this.document = document;
		this.syntax = syntax;
		this.marks = marks;
		looked = framed = false;
		set(null);
	}

	void connect() {
		connected = true;
		readLater(0);
	}

	void disconnect() {
		connected = false;
		handler.removeCallbacks(read);
	}

	private void set(@Nullable LineBlocks blocks) {
		this.blocks = blocks;
		lines.setBlocks(blocks);
	}

	// The page in the place of line, or null where its source shows.
	@Nullable
	LineBlocks.Block hiding(int line) {
		return blocks != null ? blocks.hiding(line) : null;
	}

	@Nullable
	static DocPage page(@NonNull LineBlocks.Block block) {
		return ((Doc) block).page;
	}

	// The blocks from the first to the last that are in view.
	int firstInView() {
		return blocks == null ? 0
				: blocks.from(view.lineAt(view.getScrollY()));
	}

	int lastInView() {
		return blocks == null ? -1 : blocks.from(view.lineAt(
				view.getScrollY() + view.getHeight()) + 1) - 1;
	}

	int indexOf(LineBlocks.Block block) {
		return blocks.from(block.from());
	}

	// Block index if it stands rendered, else null.
	@Nullable
	LineBlocks.Block rendered(int index) {
		return blocks != null && index < blocks.size() &&
				!doc(index).isOpen() && doc(index).page != null
				? doc(index) : null;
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

	void changed(Document.Change change, Text before) {
		if (blocks == null) {
			return;
		}
		int line = before.lineOf(change.start());
		int last = line + change.removed().lineCount() - 1;
		boolean shows = false;
		for (int i = blocks.from(line); i < blocks.size() &&
				blocks.get(i).from() <= last; ++i) {
			shows |= !blocks.get(i).isOpen();
		}
		if (!shows) {
			blocks.change(change, before);
			return;
		}
		// Lines that were hidden show from now on.
		int scrollY = view.getScrollY();
		float at = view.lineTop(line) - scrollY;
		int plain = lines.plain(scrollY);
		blocks.change(change, before);
		view.moveTo(at >= 0 && at < view.getHeight()
				? Math.round(view.lineTop(line) - at)
				: lines.placed(plain), true);
	}

	void updated(boolean edited) {
		if (edited) {
			readLater(REST);
		}
		if (blocks == null) {
			return;
		}
		int[] touched = touched();
		if (blocks.touches(touched[0], touched[1])) {
			keeping(() -> blocks.touch(touched[0], touched[1]));
		}
	}

	void marksChanged() {
		if (blocks != null && marks != null) {
			keeping(() -> blocks.fail(marks.errorLines()));
		}
	}

	private int[] touched() {
		if (document.isUntouched()) {
			return new int[]{-1, -1};
		}
		Text text = document.text();
		Document.Selection selection = document.selection();
		return new int[]{text.lineOf(selection.start()),
				text.lineOf(selection.end())};
	}

	// Before each frame. A scroll of the user never waits for a page: one
	// that is not there yet is blank until it is.
	void prepare(boolean scrolling) {
		if (on && view.getHeight() > 0) {
			// The first frame shows the place the text was left at.
			settle(framed ? caretLine() : -1, scrolling);
			if (blocks != null) {
				layAhead();
			}
		}
	}

	// The view went to the caret, which stays where it is while the heights
	// around it become known.
	void arrived() {
		if (on && view.getHeight() > 0) {
			settle(caretLine(), false);
		}
	}

	private void settle(int line, boolean scrolling) {
		framed = true;
		int pageWidth = view.pageWidth();
		DocPage.Look now = DocPage.Look.of(appearance);
		if (pageWidth != width || !now.equals(look)) {
			width = pageWidth;
			look = now;
			for (int i = 0; blocks != null && i < blocks.size(); ++i) {
				doc(i).page = null;
				doc(i).asked = false;
			}
			scrolling = false;
		}
		if (!looked) {
			looked = true;
			int first = view.lineAt(view.getScrollY());
			// Twice the screen: a page may be lower than its lines.
			int last = view.lineAt(view.getScrollY() + 2 * view.getHeight());
			take(find(syntax, document.text(), Math.max(0, first - ABOVE),
					last + 1, columns(), appearance.lineHeight), line, false);
		} else if (!scrolling && missing(view.getScrollY()) > -1) {
			keeping(() -> {
			}, line, false);
		}
	}

	private void readLater(long delay) {
		handler.removeCallbacks(read);
		if (on && connected) {
			handler.postDelayed(read, delay);
		}
	}

	private void read() {
		Document of = document;
		Syntax syntax = this.syntax;
		Text text = of.text();
		int revision = of.revision();
		int columns = columns();
		int lineHeight = appearance.lineHeight;
		work.run(() -> {
			List<Doc> found = find(syntax, text, 0, text.lineCount(), columns,
					lineHeight);
			handler.post(() -> {
				// A newer text is read when it rests.
				if (!on || !connected || of != document ||
						revision != of.revision()) {
					return;
				} else if (lineHeight != appearance.lineHeight) {
					// The heights are of another size of the text.
					readLater(0);
					return;
				}
				looked = true;
				take(found, framed ? caretLine() : -1, framed);
			});
		});
	}

	private int columns() {
		return Math.max(1, (int) (view.pageWidth() / appearance.charWidth));
	}

	// With heights guessed from the length of the lines.
	private static List<Doc> find(Syntax syntax, Text text, int from, int to,
			int columns, int lineHeight) {
		List<Doc> docs = new ArrayList<>();
		for (int[] found : syntax.docs(text, from, to)) {
			int rows = 0;
			for (int n = found[0]; n <= found[1]; ++n) {
				int length = text.line(n).trim().length() - 3;
				rows += length > 0 ? (length - 1) / columns + 1 : 0;
			}
			docs.add(new Doc(found[0], found[1],
					Math.max(1, rows) * lineHeight * 5 / 4));
		}
		return docs;
	}

	// Those that are as they were stay, with their pages.
	private void take(List<Doc> found, int line, boolean rests) {
		LineBlocks before = blocks;
		boolean same = found.size() == (before != null ? before.size() : 0);
		for (int i = 0; before != null && i < found.size(); ++i) {
			Doc doc = found.get(i);
			int k = before.from(doc.from());
			if (k < before.size() && before.get(k).from() == doc.from() &&
					before.get(k).to() == doc.to()) {
				found.set(i, (Doc) before.get(k));
			} else {
				same = false;
			}
		}
		if (same) {
			return;
		}
		Runnable change = () -> {
			set(found.isEmpty() ? null
					: new LineBlocks(found, appearance.lineHeight));
			if (blocks != null) {
				int[] touched = touched();
				blocks.touch(touched[0], touched[1]);
				if (marks != null) {
					blocks.fail(marks.errorLines());
				}
			}
		};
		keeping(change, line, rests);
	}

	// The line of the caret if it is in sight and somebody put it there,
	// else -1.
	private int caretLine() {
		return document.isUntouched() ? -1 : view.caretLineInSight();
	}

	private void keeping(Runnable change) {
		keeping(change, caretLine(), true);
	}

	// Runs change, lays out what is in view then, and keeps line where it is
	// on screen, else what is at the top. With rests the view may stay
	// beyond an end of the text for that.
	private void keeping(Runnable change, int line, boolean rests) {
		int scrollY = view.getScrollY();
		int plain = lines.plain(scrollY);
		float at = line < 0 ? 0 : hiding(line) != null && !Float.isNaN(finger)
				? finger - appearance.lineHeight / 2f
				: view.lineTop(line) - scrollY;
		change.run();
		int y;
		int missing;
		do {
			y = line < 0 ? lines.placed(plain)
					: Math.round(view.lineTop(line) - at);
			missing = missing(rests ? y : view.inside(y));
			if (missing > -1) {
				Doc doc = doc(missing);
				lay(missing, new DocPage(syntax.docPage(source(
						document.text(), doc.from(), doc.to())), width, look));
			}
		} while (missing > -1);
		view.moveTo(y, rests);
	}

	private Doc doc(int index) {
		return (Doc) blocks.get(index);
	}

	private void lay(int index, DocPage page) {
		doc(index).page = page;
		blocks.resize(index, page.height());
	}

	private static String source(Text text, int from, int to) {
		return text.substring(text.lineStart(from),
				text.lineStart(to) + text.line(to).length());
	}

	// The first rendered comment in view at scrollY without its page, or -1.
	private int missing(int scrollY) {
		if (blocks == null || look == null || width <= 0) {
			return -1;
		}
		int last = view.lineAt(scrollY + view.getHeight());
		for (int i = blocks.from(view.lineAt(scrollY)); i < blocks.size() &&
				blocks.get(i).from() <= last; ++i) {
			if (!doc(i).isOpen() && doc(i).page == null) {
				return i;
			}
		}
		return -1;
	}

	// Has the pages made that are at most a screen away, also of open
	// comments, which render when the caret leaves.
	private void layAhead() {
		if (width <= 0) {
			return;
		}
		int height = view.getHeight();
		int scrollY = view.getScrollY();
		List<Doc> docs = null;
		int last = view.lineAt(scrollY + 2 * height);
		int i = blocks.from(view.lineAt(scrollY - height));
		for (; i < blocks.size() && blocks.get(i).from() <= last; ++i) {
			Doc doc = doc(i);
			if (doc.page == null && !doc.asked) {
				docs = docs == null ? new ArrayList<>() : docs;
				doc.asked = true;
				docs.add(doc);
			}
		}
		if (docs == null) {
			return;
		}
		drop(scrollY - KEPT_SCREENS * height, scrollY + KEPT_SCREENS * height);
		int[] at = new int[docs.size() * 2];
		for (i = 0; i < docs.size(); ++i) {
			at[2 * i] = docs.get(i).from();
			at[2 * i + 1] = docs.get(i).to();
		}
		List<Doc> asked = docs;
		Text text = document.text();
		Syntax syntax = this.syntax;
		int width = this.width;
		DocPage.Look look = this.look;
		work.run(() -> {
			DocPage[] pages = new DocPage[asked.size()];
			for (int k = 0; k < pages.length; ++k) {
				pages[k] = new DocPage(syntax.docPage(source(text, at[2 * k],
						at[2 * k + 1])), width, look);
			}
			handler.post(() -> {
				if (blocks != null && width == this.width &&
						look.equals(this.look)) {
					keeping(() -> laid(asked, pages), caretLine(), false);
					view.invalidate();
				}
			});
		});
	}

	// Those that are still there: an edit takes the ones it touches away.
	private void laid(List<Doc> docs, DocPage[] pages) {
		for (int k = 0; k < pages.length; ++k) {
			Doc doc = docs.get(k);
			int i = blocks.from(doc.from());
			if (i < blocks.size() && blocks.get(i) == doc &&
					doc.page == null) {
				lay(i, pages[k]);
			}
		}
	}

	// Drops the pages above from and below to; their heights stay.
	private void drop(int from, int to) {
		int first = blocks.from(view.lineAt(from));
		int last = view.lineAt(to);
		for (int i = 0; i < blocks.size(); ++i) {
			if (i < first || blocks.get(i).from() > last) {
				doc(i).page = null;
				doc(i).asked = false;
			}
		}
	}
}
