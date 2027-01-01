package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

// The functions of the document a CodeView shows that are folded to their first
// line, and all the document asks of what hides its lines: what no function
// hides is for the doc comments to answer (RenderedDocs), which know nothing of
// functions. A comment in a folded one is hidden with it. Folding is for the
// eye: it changes no text, and what an edit, a jump or Undo is in opens.
final class FunctionFolds implements Document.Folds {
	// Of a function that goes over several lines, apart from the others.
	static final class Fold {
		// Its first line, which always shows, and its last.
		private int from;
		private int to;
		private boolean closed;

		Fold(int from, int to) {
			this.from = from;
			this.to = to;
		}

		int from() {
			return from;
		}

		int to() {
			return to;
		}

		boolean isClosed() {
			return closed;
		}
	}

	private final CodeView view;
	private final RenderedDocs docs;
	private final LineGeometry lines;
	private List<Fold> folds = new ArrayList<>();
	private Document document;

	FunctionFolds(CodeView view, RenderedDocs docs, LineGeometry lines) {
		this.view = view;
		this.docs = docs;
		this.lines = lines;
	}

	void setDocument(Document document) {
		this.document = document;
		take(new ArrayList<>());
	}

	// In the order of the text.
	void take(@NonNull List<Fold> folds) {
		this.folds = folds;
		hide();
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
