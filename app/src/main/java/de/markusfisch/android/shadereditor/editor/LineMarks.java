package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;
import de.markusfisch.android.shadereditor.project.Said;

// The lines of a document that diagnostics mark; a line marked twice shows the
// more severe. Diagnostics are installed only for the revision they were made
// for. A mark follows the start of its line through edits and is dropped when
// its line can no longer be told apart: its text removed, joined to text in
// front of it, or for an empty line, text removed at its start. A missing mark
// is better than one on the wrong line. Indenting or unindenting lines keeps
// their marks, since each line keeps its text after the leading white space.
// One marked line may be open. A line's messages are those of its most severe
// mark.
public final class LineMarks {
	private static final Severity[] SEVERITIES = Severity.values();

	private final Document document;
	private final Document.Listener listener = new Document.Listener() {
		@Override
		public void onChange(Document.Change change, Text before) {
			move(change, before);
		}
	};
	// Sorted by line, one entry per line.
	private int[] lines = new int[0];
	private Severity[] severities = new Severity[0];
	private List<String>[] messages = newLists(0);
	private int size;
	private int changes;
	private int open = -1;
	// Whether the next marks may leave out warnings that still hold.
	private boolean awaits;
	// What a compile showed of the first error, as a missing ';', which its
	// row tells; its line moves like a mark, and hintChanged once that line
	// is edited. And where in that line its fix goes, if known.
	private int hint = -1;
	private int hinted = -1;
	private ProjectDiagnostic told;
	// By message, for a row to word what it shows.
	private final Map<String, Said> said = new HashMap<>();
	private int hintColumn = -1;
	private boolean hintChanged;
	// The line of an error, and the line, start and end of the token the
	// syntax trees place it at; they move like marks, and go once either
	// line is edited.
	private int[] located;

	public LineMarks(Document document) {
		this.document = document;
		document.addListener(listener);
	}

	public void close() {
		document.removeListener(listener);
	}

	// Whether warnings are still to be read of the build the next marks are
	// of: the open one keeps its mark until they are.
	public void awaits(boolean warnings) {
		awaits = warnings;
	}

	// Diagnostics without a line or past the end are left out. Returns false
	// and keeps the marks if the document is no longer at revision.
	public boolean set(int revision, List<ProjectDiagnostic> diagnostics) {
		if (revision != document.revision()) {
			return false;
		}
		int lineCount = document.text().lineCount();
		Severity was = severity(open);
		if (awaits && was == Severity.WARNING) {
			diagnostics = withOpen(diagnostics);
		}
		int n = diagnostics.size();
		// Line, severity and index in one value, so that sorting puts the
		// most severe mark of a line first and keeps the order of its
		// diagnostics.
		long[] keys = new long[n];
		int count = 0;
		for (int i = 0; i < n; ++i) {
			ProjectDiagnostic diagnostic = diagnostics.get(i);
			int line = diagnostic.line() - 1;
			if (line >= 0 && line < lineCount) {
				keys[count++] = ((long) line * SEVERITIES.length +
						diagnostic.severity().ordinal()) * n + i;
			}
		}
		Arrays.sort(keys, 0, count);
		lines = new int[count];
		severities = new Severity[count];
		messages = newLists(count);
		size = 0;
		++changes;
		said.clear();
		for (ProjectDiagnostic diagnostic : diagnostics) {
			said.put(diagnostic.message(), diagnostic.said());
		}
		for (int i = 0; i < count; ++i) {
			ProjectDiagnostic diagnostic = diagnostics.get((int) (keys[i] % n));
			add(diagnostic.line() - 1, diagnostic.severity(),
					Collections.singletonList(diagnostic.message()));
		}
		// A warning's row does not open by itself: none takes the place of
		// an error's that is gone.
		if (severity(open) != Severity.ERROR && severity(open) != was) {
			open = -1;
		}
		hint = hinted = hintColumn = -1;
		hintChanged = false;
		located = null;
		if (n > 1 && diagnostics.get(1).isHint()) {
			hinted = diagnostics.get(0).line() - 1;
			hint = diagnostics.get(1).line() - 1;
			told = diagnostics.get(1);
		}
		return true;
	}

	// diagnostics and those of the open line that are not among them.
	private List<ProjectDiagnostic> withOpen(
			List<ProjectDiagnostic> diagnostics) {
		List<String> missing = new ArrayList<>(messages(open));
		for (ProjectDiagnostic diagnostic : diagnostics) {
			if (diagnostic.line() - 1 == open) {
				missing.remove(diagnostic.message());
			}
		}
		List<ProjectDiagnostic> all = new ArrayList<>(diagnostics);
		for (String message : missing) {
			all.add(new ProjectDiagnostic(Severity.WARNING, message, null,
					open + 1, message, said.get(message)));
		}
		return all;
	}

	public int[] errorLines() {
		int count = 0;
		for (int i = 0; i < size; ++i) {
			if (severities[i] == Severity.ERROR) {
				++count;
			}
		}
		int[] errors = new int[count];
		count = 0;
		for (int i = 0; i < size; ++i) {
			if (severities[i] == Severity.ERROR) {
				errors[count++] = lines[i];
			}
		}
		return errors;
	}

	// In the order of their diagnostics; the same list until the marks are set
	// again.
	public List<String> messages(int line) {
		int i = Arrays.binarySearch(lines, 0, size, line);
		return i < 0 ? Collections.emptyList() : messages[i];
	}

	// The line now marked with message that was on line when the marks were
	// set, the nearest if several; -1 if none.
	public int lineOf(int line, String message) {
		int found = -1;
		for (int i = 0; i < size; ++i) {
			if (messages[i].contains(message) && (found < 0 ||
					Math.abs(lines[i] - line) < Math.abs(found - line))) {
				found = lines[i];
			}
		}
		return found;
	}

	// What a marked message says, or null for one without a kind.
	public Said said(String message) {
		return said.get(message);
	}

	// What the row of a line with a hint tells (see hintFor).
	public ProjectDiagnostic hint() {
		return told;
	}

	// Until the marks are set again; see hintColumn.
	public void placeHint(int column) {
		hintColumn = column;
	}

	// Where in its line the fix of the hint goes; -1 if that is not known.
	public int hintColumn() {
		return hintColumn;
	}

	// Until the marks are set again.
	public void locate(int line, int at, int start, int end) {
		located = new int[]{line, at, start, end};
	}

	// See locate; null for none.
	public int[] located() {
		return located;
	}

	// The line and column where the wave of line's error starts, or null
	// where it has none.
	public int[] waveOf(int line) {
		int[] l = located;
		return l != null && l[0] == line ? new int[]{l[1], l[2]} : null;
	}

	// The line of the hint the row of line tells, or -1.
	public int hintFor(int line) {
		return line == hinted ? hint : -1;
	}

	// The line whose row a tap on the mark of line opens: the error's for
	// the mark of its hint, which has the button; else line itself.
	// A '{' has none, and may stand far from the error: its own row.
	public int rowOf(int line) {
		return line >= 0 && line == hint && !told.isOpenBrace() && severity(line) == Severity.WARNING &&
				severity(hinted) == Severity.ERROR && messages(line).size() == 1 &&
				messages(line).get(0).equals(told.message()) ? hinted : line;
	}

	// Whether the line of the hint was edited since the marks were
	// set.
	public boolean hintChanged() {
		return hintChanged;
	}

	// -1 for none.
	public int open() {
		return open;
	}

	// Or close the open one for -1. Returns whether line is open now.
	public boolean open(int line) {
		open = severity(line) != null ? line : -1;
		return open == line;
	}

	// Changes whenever a mark is set, moves or is dropped.
	public int changes() {
		return changes;
	}

	public Severity severity(int line) {
		int i = Arrays.binarySearch(lines, 0, size, line);
		return i < 0 ? null : severities[i];
	}

	private void move(Document.Change change, Text before) {
		int start = change.start();
		int first = before.lineOf(start);
		int last = first + change.removed().lineCount() - 1;
		hintChanged |= hint >= first && hint <= last;
		int end = start + change.removed().length();
		// Where what follows the change starts, how far the lines below
		// it move, and whether text stands in front of it on its line.
		Text inserted = change.inserted();
		int after = first + inserted.lineCount() - 1;
		int shift = after - last;
		boolean joined = !inserted.line(inserted.lineCount() - 1).isEmpty() ||
				(after == first && start > before.lineStart(first));
		int[] l = located;
		if (l != null) {
			// Its lines stay where their text is as it was: above or below
			// the change, or a whole line right behind it.
			located = l.clone();
			for (int i = 0; i < 2 && located != null; ++i) {
				if (l[i] > last || (l[i] == last && !joined &&
						before.lineStart(l[i]) == end)) {
					located[i] += shift;
				} else if (l[i] >= first) {
					located = null;
				}
			}
		}
		if (size == 0 || reindents(change)) {
			return;
		}
		int count = size;
		int oldHint = hint;
		size = 0;
		boolean moved = false;
		int opened = open;
		int oldHinted = hinted;
		open = hinted = -1;
		for (int i = 0; i < count; ++i) {
			int line = lines[i];
			if (line > last) {
				line += shift;
			} else if (line >= first) {
				int lineStart = before.lineStart(line);
				int lineEnd = lineStart + before.line(line).length();
				if ((start < end && start <= lineStart && lineEnd <= end) ||
						(lineStart > start && joined)) {
					moved = true;
					continue;
				}
				line = lineStart < start ? first : after;
			}
			moved |= line != lines[i];
			if (lines[i] == opened) {
				open = line;
			}
			hint = lines[i] == oldHint ? line : hint;
			hinted = lines[i] == oldHinted ? line : hinted;
			add(line, severities[i], messages[i]);
		}
		if (moved || size != count) {
			++changes;
		}
	}

	// Whether each of several lines keeps its text after the leading white
	// space, as indenting and unindenting do.
	private static boolean reindents(Document.Change change) {
		Text removed = change.removed();
		Text inserted = change.inserted();
		int n = removed.lineCount();
		if (n < 2 || n != inserted.lineCount()) {
			return false;
		}
		for (int i = 0; i < n; ++i) {
			if (!afterIndent(removed.line(i)).equals(
					afterIndent(inserted.line(i)))) {
				return false;
			}
		}
		return true;
	}

	private static String afterIndent(String line) {
		int start = 0;
		while (start < line.length() && (line.charAt(start) == ' ' ||
				line.charAt(start) == '\t')) {
			++start;
		}
		return line.substring(start);
	}

	// Lines arrive in order; a line that is there already keeps the more
	// severe mark and the messages of that severity.
	private void add(int line, Severity severity, List<String> said) {
		if (size > 0 && lines[size - 1] == line) {
			if (severity == severities[size - 1]) {
				List<String> both = new ArrayList<>(messages[size - 1]);
				both.addAll(said);
				messages[size - 1] = Collections.unmodifiableList(both);
			} else if (severity.ordinal() < severities[size - 1].ordinal()) {
				severities[size - 1] = severity;
				messages[size - 1] = said;
			}
			return;
		}
		lines[size] = line;
		severities[size] = severity;
		messages[size] = said;
		++size;
	}

	@SuppressWarnings("unchecked")
	private static List<String>[] newLists(int size) {
		return (List<String>[]) new List[size];
	}
}
