package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.Knowledge;

// The functions of the document a CodeView shows that are folded to their first
// line, and all the document asks of what hides its lines: what no function
// hides is for the doc comments to answer (RenderedDocs), which know nothing of
// functions. A comment in a folded one is hidden with it. Folding is for the
// eye: it changes no text, and what an edit, a jump or Undo is in opens.
final class FunctionFolds implements Document.Folds {
	// Of a function that goes over several lines, apart from the others.
	static final class Fold {
		// Its first line, which always shows, and its last.
		int from;
		int to;
		boolean closed;
		// Whether what it holds must be seen.
		boolean failing;
		// Whether what it hides was edited since the text was read.
		private boolean edited;

		Fold(int from, int to) {
			this.from = from;
			this.to = to;
		}
	}

	// The end of a function with no code behind it in its line.
	private static final Pattern END = Pattern.compile(
			"\\}\\s*(;\\s*)?(//.*)?");
	// What may move the end of a function.
	private static final Pattern MOVES_END = Pattern.compile("[{}/*#\\\\]");

	private final CodeView view;
	private final RenderedDocs docs;
	private final LineGeometry lines;
	private List<Fold> folds = new ArrayList<>();
	private Document document;
	@Nullable
	private LineMarks marks;
	private boolean on;

	FunctionFolds(CodeView view, RenderedDocs docs, LineGeometry lines) {
		this.view = view;
		this.docs = docs;
		this.lines = lines;
	}

	void setOn(boolean on) {
		this.on = on;
	}

	// same: it has the text of the one before.
	void setDocument(Document document, @Nullable LineMarks marks,
			boolean same) {
		this.document = document;
		this.marks = marks;
		if (!same) {
			folds = new ArrayList<>();
			hide();
		}
	}

	// The text was read. A folded function that is not found while the text
	// around it is broken stays as it is, unless what it hides was edited.
	void read(@NonNull Analysis analysis) {
		if (!on || analysis.revision() != document.revision()) {
			return;
		}
		Text text = document.text();
		List<Fold> now = new ArrayList<>();
		int k = 0;
		int last = -1;
		for (Knowledge.Symbol symbol : analysis.knowledge().symbols()) {
			if (symbol.kind() != Knowledge.Kind.FUNCTION) {
				continue;
			}
			int from = text.lineOf(symbol.from());
			int to = text.lineOf(Math.max(symbol.from(), symbol.to() - 1));
			Fold was = null;
			for (; k < folds.size() && folds.get(k).from <= to; ++k) {
				Fold fold = folds.get(k);
				if (fold.to < from) {
					keep(fold, now);
				} else if (fold.from == from && fold.to == to) {
					was = fold;
				}
			}
			if (to > from && from > last && endsAt(text, symbol.to() - 1)) {
				Fold fold = new Fold(from, to);
				fold.closed = was != null && was.closed;
				now.add(fold);
			}
			last = Math.max(last, to);
		}
		for (; k < folds.size(); ++k) {
			keep(folds.get(k), now);
		}
		boolean same = now.size() == folds.size();
		for (int i = 0; same && i < now.size(); ++i) {
			Fold a = now.get(i);
			Fold b = folds.get(i);
			same = a.from == b.from && a.to == b.to && a.closed == b.closed;
		}
		if (same) {
			for (Fold fold : folds) {
				fold.edited = false;
			}
			return;
		}
		keeping(() -> {
			folds = now;
			fail();
		}, view.caretLineInSight());
	}

	private static void keep(Fold fold, List<Fold> now) {
		if (fold.closed && !fold.edited) {
			now.add(fold);
		}
	}

	private static boolean endsAt(Text text, int at) {
		int line = text.lineOf(at);
		return END.matcher(text.line(line).substring(
				at - text.lineStart(line))).matches();
	}

	// Moves them, and the comments, with an edit. One with an edit across an
	// end is none any more until the text is read.
	void changed(Document.Change change, Text before) {
		int line = before.lineOf(change.start());
		float y = view.lineTop(line) - view.getScrollY();
		docs.changed(change, before);
		int removed = change.removed().lineCount();
		int moved = change.inserted().lineCount() - removed;
		int last = line + removed - 1;
		boolean opened = false;
		for (int i = folds.size(); i-- > 0 && folds.get(i).to >= line; ) {
			Fold fold = folds.get(i);
			if (fold.from > last) {
				fold.from += moved;
				fold.to += moved;
				continue;
			}
			int start = before.lineStart(fold.from);
			int head = start + before.line(fold.from).length();
			int end = before.lineStart(fold.to) +
					before.line(fold.to).length();
			int to = change.start() + change.removed().length();
			if (to <= start) {
				// What came in front of it may be in its line now.
				int from = document.text().lineOf(change.map(start));
				fold.to += from - fold.from;
				fold.from = from;
			} else if (change.start() < start ||
					to > end && change.start() < end) {
				opened |= fold.closed;
				folds.remove(i);
			} else if (change.start() < end) {
				fold.to += moved;
				fold.edited |= to > head;
				if (fold.closed && (change.start() <= head
						? to > head || change.inserted().lineCount() > 1
						: MOVES_END.matcher(change.removed() + "\n" +
								change.inserted()).find())) {
					fold.closed = false;
					opened = true;
				}
			} else if (fold.closed && !document.text().line(fold.to).equals(
					before.line(fold.to))) {
				// Something came behind its end, where nobody would see it.
				fold.closed = false;
				opened = true;
			}
		}
		if (opened || moved != 0) {
			hide();
		}
		if (opened) {
			view.foldsChanged();
			if (y >= 0 && y < view.getHeight()) {
				view.moveTo(Math.round(view.lineTop(line) - y));
			}
		}
	}

	// One that hides an error, a line of an open conflict or the line of the
	// message that is open opens, and stays open.
	int marksChanged() {
		boolean opens = false;
		for (Fold fold : folds) {
			opens |= fold.closed && mustShow(fold);
		}
		if (opens) {
			keeping(this::fail, view.caretLineInSight());
		} else {
			fail();
		}
		return docs.marksChanged();
	}

	private void fail() {
		for (Fold fold : folds) {
			fold.failing = mustShow(fold);
			fold.closed &= !fold.failing;
		}
	}

	private boolean mustShow(Fold fold) {
		int[] errors = marks != null ? marks.errorLines() : new int[0];
		int i = Arrays.binarySearch(errors, fold.from + 1);
		i = i < 0 ? -i - 1 : i;
		int message = view.messageLine();
		return i < errors.length && errors[i] <= fold.to ||
				message > fold.from && message <= fold.to ||
				view.isInBands(fold.from, fold.to);
	}

	// The function whose first line is line, or null.
	@Nullable
	Fold at(int line) {
		Fold fold = around(line);
		return fold != null && fold.from == line ? fold : null;
	}

	@Nullable
	Fold closedAt(int line) {
		Fold fold = at(line);
		return fold != null && fold.closed ? fold : null;
	}

	boolean isEmpty() {
		return folds.isEmpty();
	}

	// Its first line stays where it is on screen.
	void toggle(@NonNull Fold fold) {
		if (fold.closed) {
			keeping(() -> fold.closed = false, fold.from);
		} else {
			close(List.of(fold), fold.from);
		}
	}

	// What toggleAll does: R.string.fold_all while one can be folded, else
	// R.string.unfold_all, or 0 without one.
	@StringRes
	int all() {
		int all = 0;
		for (Fold fold : folds) {
			if (!fold.closed && !fold.failing) {
				return R.string.fold_all;
			}
			all = fold.closed ? R.string.unfold_all : all;
		}
		return all;
	}

	// The line of the caret stays where it is on screen, or the function that
	// hides it then.
	void toggleAll() {
		if (all() == R.string.fold_all) {
			close(folds, view.caretLineInSight());
		} else {
			openLines(0, document.text().lineCount());
		}
	}

	// A caret or an end of a selection that would be hidden goes to the end
	// of the first line.
	private void close(List<Fold> closing, int line) {
		for (Fold fold : closing) {
			if (fold.failing || fold.closed) {
				continue;
			}
			Document.Selection selection = document.selection();
			int first = endOf(fold.from);
			int last = endOf(fold.to);
			if (!selects(fold) && (isIn(selection.anchor(), first, last) ||
					isIn(selection.head(), first, last))) {
				document.select(first, first);
			}
		}
		keeping(() -> {
			for (Fold fold : closing) {
				fold.closed = !fold.failing;
			}
		}, line);
	}

	private static boolean isIn(int offset, int first, int last) {
		return offset > first && offset <= last;
	}

	// Tells where the lines are now.
	private void hide() {
		int count = 0;
		int[] hidden = new int[2 * folds.size()];
		for (Fold fold : folds) {
			if (fold.closed) {
				hidden[count++] = fold.from + 1;
				hidden[count++] = fold.to;
			}
		}
		lines.setHidden(Arrays.copyOf(hidden, count));
	}

	// The function line is in, or null.
	@Nullable
	private Fold around(int line) {
		int low = 0;
		int high = folds.size();
		while (low < high) {
			int mid = (low + high) >>> 1;
			if (folds.get(mid).to < line) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		return low < folds.size() && folds.get(low).from <= line
				? folds.get(low) : null;
	}

	// The folded function that hides line, or null.
	@Nullable
	Fold hiding(int line) {
		Fold fold = around(line);
		return fold != null && fold.closed && line > fold.from ? fold : null;
	}

	// Line, or the next one down or up that no function hides: -1 or the
	// count of lines where there is none.
	int over(int line, boolean down) {
		Fold fold = hiding(line);
		return fold == null ? line : down ? fold.to + 1 : fold.from;
	}

	@Override
	public int shown(int line, boolean down) {
		for (int to; ; line = to) {
			to = docs.shown(over(line, down), down);
			if (to == line) {
				return line;
			}
		}
	}

	@Override
	@Nullable
	public Document.Selection inside(int anchor, int head, boolean forward) {
		Text text = document.text();
		Document.Selection in = null;
		if (hiding(text.lineOf(head)) == null) {
			in = docs.inside(anchor, head, forward);
			if (in == null || !in.isEmpty() ||
					hiding(text.lineOf(in.head())) == null) {
				return in;
			}
			// Out of a page and onto a function.
			anchor = head = in.head();
		}
		if (anchor != head || head == text.length()) {
			return in;
		}
		int line = over(text.lineOf(head), forward);
		int to = line == text.lineCount() ? text.length()
				: forward ? text.lineStart(line) : endOf(line);
		Document.Selection page = docs.inside(to, to, forward);
		return page != null ? page
				: in != null ? new Document.Selection(to, to) : null;
	}

	// What a service reads from from to to, as long as the text there: in the
	// place of what is folded the words for it, and blanks.
	String said(Text text, int from, int to) {
		StringBuilder said = new StringBuilder(text.substring(from, to));
		for (Fold fold : text == document.text() ? folds : List.<Fold>of()) {
			int start = endOf(fold.from);
			int first = Math.max(from, start);
			int last = Math.min(to, endOf(fold.to));
			if (fold.closed && first < last) {
				String words = " " + words(fold);
				words = last - start < words.length() ? "" : words;
				for (int i = first; i < last; ++i) {
					said.setCharAt(i - from, i - start < words.length()
							? words.charAt(i - start) : ' ');
				}
			}
		}
		return said.toString();
	}

	String words(Fold fold) {
		return view.getContext().getString(fold.closed ? R.string.a11y_folded
				: R.string.a11y_lines, fold.to - fold.from);
	}

	private int endOf(int line) {
		return document.text().lineStart(line) +
				document.text().line(line).length();
	}

	@Override
	public void selected() {
		openSelected(false);
	}

	// As RenderedDocs.openSelected: also what the selection ends in.
	void openSelected(boolean whole) {
		Text text = document.text();
		Document.Selection selection = document.selection();
		// A caret at the end of the text stands behind what is folded there.
		if (!selection.isEmpty() || selection.head() < text.length()) {
			for (int end : new int[]{selection.start(), selection.end()}) {
				Fold fold = hiding(text.lineOf(end));
				if (fold != null && (whole || !selects(fold))) {
					openLines(fold.from + 1, fold.to);
				}
			}
		}
		docs.openSelected(whole);
	}

	// Whether all that fold hides is selected.
	boolean selects(@NonNull Fold fold) {
		Document.Selection selection = document.selection();
		return !selection.isEmpty() && selection.start() <= endOf(fold.from) &&
				selection.end() >= endOf(fold.to);
	}

	@Override
	public boolean open(int from, int to) {
		return openLines(from, to) | docs.open(from, to);
	}

	// Opens the functions that hide any of the lines from from to to, and
	// returns whether there were some.
	boolean openLines(int from, int to) {
		List<Fold> hiding = new ArrayList<>();
		for (Fold fold : folds) {
			if (fold.closed && fold.from < to && fold.to >= from) {
				hiding.add(fold);
			}
		}
		if (!hiding.isEmpty()) {
			keeping(() -> {
				for (Fold fold : hiding) {
					fold.closed = false;
				}
			}, view.caretLineInSight());
		}
		return !hiding.isEmpty();
	}

	// As far as the text goes, with line where it is on screen.
	private int keeping(Runnable change, int line) {
		int refused = docs.keeping(() -> {
			change.run();
			hide();
		}, line);
		view.foldsChanged();
		return refused;
	}

	@Override
	public boolean guards(Text text, int from, int to) {
		return openLines(text.lineOf(from), text.lineOf(to)) ||
				docs.guards(text, from, to);
	}

	// What is broken off a first line would be hidden at once.
	@Override
	public boolean enter() {
		int line = document.text().lineOf(document.selection().head());
		if (hiding(line) == null) {
			openLines(line, line + 1);
		}
		return docs.enter();
	}

	@Override
	public Text incoming(int from, int to, Text text) {
		return docs.incoming(from, to, text);
	}

	@Override
	public void finish() {
		docs.finish();
	}
}
