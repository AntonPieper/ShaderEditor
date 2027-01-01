package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.Word;

// The names of a document that nothing uses, as the last build found them in
// the very text it read. They follow edits, and one leaves with the first
// edit of itself, or that writes the same word in a line; all leave with one
// that may change what is code elsewhere. A name is not grey for the first
// time while the caret is in its line, unless one is done there.
public final class GreyNames {
	private static final int LIMIT = 4096;
	// What makes code of other lines, or takes it away.
	private static final Pattern FAR = Pattern.compile(
			"/\\*|\\*/|^[ \t]*#", Pattern.MULTILINE);

	// The word at start, and what goes with it, from from to to of the text
	// built; from is -1 where it cannot go. Grey once it was shown so.
	public record Name(String word, int start, int from, int to, boolean grey) {
		private int end() {
			return start + word.length();
		}
	}

	private final Document document;
	private final Document.Listener listener = new Document.Listener() {
		@Override
		public void onChange(Document.Change change, Text before) {
			names = moved(change, before);
			done = false;
		}
	};
	// In the order of the text.
	private List<Name> names = new ArrayList<>();
	// The text they were found in, null once another file changed.
	private Text built;
	// Whether the user ran the text since the last edit.
	private boolean done;

	public GreyNames(Document document) {
		this.document = document;
		document.addListener(listener);
	}

	public void close() {
		document.removeListener(listener);
	}

	// Takes the names found in text, in its order; nothing when the document
	// holds another one.
	public void set(Text text, List<Name> found) {
		if (text != document.text()) {
			return;
		}
		List<Name> next = new ArrayList<>();
		for (Name name : found) {
			Name was = at(name.start);
			next.add(was != null && was.start == name.start ? grey(name) : name);
		}
		names = next;
		built = text;
		reveal();
	}

	// The user ran the text: until the next edit the caret's line counts as
	// left. Whether any name is newly grey.
	public boolean done() {
		done = true;
		return reveal();
	}

	// Has those be grey whose line the caret is not in; whether any is new.
	public boolean reveal() {
		Text text = document.text();
		int caret = text.lineOf(document.selection().head());
		boolean any = false;
		for (int i = 0; i < names.size(); ++i) {
			Name name = names.get(i);
			if (!name.grey && (done || text.lineOf(name.start) != caret)) {
				names.set(i, grey(name));
				any = true;
			}
		}
		return any;
	}

	private static Name grey(Name name) {
		return new Name(name.word, name.start, name.from, name.to, true);
	}

	// The other files changed: what goes with a name is not known for now.
	public void unsure() {
		built = null;
	}

	// The grey name at offset if it can be taken out of the text, or null:
	// only the text that was built tells what goes with it.
	public Name removable(int offset) {
		Name name = document.text() == built ? at(offset) : null;
		return name != null && name.from >= 0 ? name : null;
	}

	// The grey name offset is in or at, or null.
	public Name at(int offset) {
		for (Name name : names) {
			if (name.grey && name.start <= offset && offset <= name.end()) {
				return name;
			}
		}
		return null;
	}

	// The columns the grey names of a line start and end at, or null.
	int[] columns(int line) {
		if (names.isEmpty()) {
			return null;
		}
		Text text = document.text();
		int start = text.lineStart(line);
		int end = start + text.line(line).length();
		int[] columns = null;
		for (Name name : names) {
			if (name.grey && name.start >= start && name.start < end) {
				int n = columns == null ? 0 : columns.length;
				int[] more = new int[n + 2];
				if (n > 0) {
					System.arraycopy(columns, 0, more, 0, n);
				}
				more[n] = name.start - start;
				more[n + 1] = name.end() - start;
				columns = more;
			}
		}
		return columns;
	}

	private List<Name> moved(Document.Change change, Text before) {
		List<Name> next = new ArrayList<>();
		if (names.isEmpty()) {
			return next;
		}
		Text text = document.text();
		int start = change.start();
		int end = start + change.removed().length();
		String was = lines(before, start, end);
		String edited = lines(text, start, start + change.inserted().length());
		if (was == null || edited == null || FAR.matcher(was).find() ||
				FAR.matcher(edited).find()) {
			return next;
		}
		int from = text.lineStart(text.lineOf(start));
		for (Name name : names) {
			int at = name.start + (end < name.start ? change.inserted().length() -
					change.removed().length() : 0);
			if ((start > name.end() || end < name.start) &&
					!writes(edited, name.word, at - from)) {
				next.add(new Name(name.word, at, name.from, name.to, name.grey));
			}
		}
		return next;
	}

	// The whole lines from start to end, or null when they are too long.
	private static String lines(Text text, int start, int end) {
		int from = text.lineStart(text.lineOf(start));
		int last = text.lineOf(end);
		int to = text.lineStart(last) + text.line(last).length();
		return to - from > LIMIT ? null : text.substring(from, to);
	}

	// Whether word is in code anywhere but at own.
	private static boolean writes(String code, String word, int own) {
		int at = Word.find(code, word, 0);
		return at >= 0 && (at != own || Word.find(code, word, at + 1) >= 0);
	}
}
