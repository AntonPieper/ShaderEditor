package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Word;

// The names of a document that nothing uses, as the last build found them in
// the very text it read. They follow edits, and one leaves with the first
// edit of itself, or that writes the same word in a line. A name is not grey
// for the first time while the caret is in its line.
public final class GreyNames {
	private static final int LIMIT = 4096;

	// The word at start, and what goes with it, from from to to; from is -1
	// where it cannot go. Grey once it was shown so.
	public record Name(String word, int start, int from, int to, boolean grey) {
		private int end() {
			return start + word.length();
		}
	}

	private final Document document;
	private final Document.Listener listener = new Document.Listener() {
		@Override
		public void onChange(Document.Change change, Text before) {
			move(change, before);
		}
	};
	// In the order of the text.
	private List<Name> names = new ArrayList<>();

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
		reveal();
	}

	// Has those be grey whose line the caret is not in; whether any is new.
	public boolean reveal() {
		Text text = document.text();
		int caret = text.lineOf(document.selection().head());
		boolean any = false;
		for (int i = 0; i < names.size(); ++i) {
			Name name = names.get(i);
			if (!name.grey && text.lineOf(name.start) != caret) {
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
		for (int i = 0; i < names.size(); ++i) {
			names.set(i, stays(names.get(i), 0));
		}
	}

	private static Name stays(Name name, int delta) {
		return new Name(name.word, name.start + delta, -1, -1, name.grey);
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

	private void move(Document.Change change, Text before) {
		if (names.isEmpty()) {
			return;
		}
		Text text = document.text();
		int start = change.start();
		int end = start + change.removed().length();
		int delta = change.inserted().length() - change.removed().length();
		int from = text.lineStart(text.lineOf(start));
		int last = text.lineOf(start + change.inserted().length());
		int to = text.lineStart(last) + text.line(last).length();
		String edited = to - from > LIMIT ? null : text.substring(from, to);
		List<Name> next = new ArrayList<>();
		for (Name name : names) {
			if (start <= name.end() && end >= name.start) {
				continue;
			}
			int by = end < name.start ? delta : 0;
			if (edited == null || writes(edited, name.word,
					name.start + by - from)) {
				continue;
			}
			next.add(name.from < 0 || start <= name.to &&
					end >= above(before, name.from)
					? stays(name, by)
					: new Name(name.word, name.start + by, name.from + by,
					name.to + by, name.grey));
		}
		names = next;
	}

	// Where the last code above the line of from ends: an edit from there on
	// may make what is at from a part of it, as "if (x)" does over empty
	// lines, comments and directives.
	private static int above(Text text, int from) {
		boolean comment = false;
		for (int n = text.lineOf(from); n-- > 0; ) {
			String line = text.line(n);
			comment |= line.trim().endsWith("*/");
			int open = line.indexOf("/*");
			int cut = comment ? open : line.indexOf("//");
			String code = comment && open < 0 ? ""
					: cut < 0 ? line : line.substring(0, cut);
			int end = code.length();
			while (end > 0 && code.charAt(end - 1) <= ' ') {
				--end;
			}
			if (end > 0 && !code.trim().startsWith("#")) {
				return text.lineStart(n) + end;
			}
			comment &= open < 0;
		}
		return 0;
	}

	// Whether word is in code anywhere but at own.
	private static boolean writes(String code, String word, int own) {
		int at = Word.find(code, word, 0);
		return at >= 0 && (at != own || Word.find(code, word, at + 1) >= 0);
	}
}
