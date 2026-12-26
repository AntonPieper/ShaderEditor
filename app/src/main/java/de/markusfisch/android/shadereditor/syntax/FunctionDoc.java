package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * Describes a function: the caret goes into the doc comment right above it,
 * which is made where there is none.
 *
 * @param at     where the comment goes in, or the caret for one there is
 * @param before what comes before its first word, null where there is one
 */
public record FunctionDoc(int at, String before) {
	// Of the head of one declaration: more is none.
	private static final int LONGEST = 4_000;
	private static final String MARK = "/// ";

	/**
	 * How to describe the function of symbols that from to to is in, or in
	 * whose doc comment, or whose name it is in when named; null for none.
	 */
	public static FunctionDoc of(List<Knowledge.Symbol> symbols, Text text,
			int from, int to, boolean named) {
		// The first function after to, whose comment may hold from to to.
		int next = Integer.MAX_VALUE;
		for (Knowledge.Symbol symbol : symbols) {
			if (symbol.kind() != Knowledge.Kind.FUNCTION) {
				continue;
			}
			if ((named ? symbol.start() : symbol.from()) <= from &&
					to <= (named ? symbol.end() : symbol.to())) {
				return above(text, symbol.from());
			}
			if (symbol.from() >= to) {
				next = Math.min(next, symbol.from());
			}
		}
		if (named || next == Integer.MAX_VALUE) {
			return null;
		}
		int[] comment = comment(text, next);
		return comment != null && comment[0] <= from && to <= comment[1]
				? above(text, next)
				: null;
	}

	/**
	 * Where the doc comment of the function that starts at function names its
	 * parameter name.
	 */
	public static List<Integer> named(Text text, int function, String name) {
		List<Integer> places = new ArrayList<>();
		int[] comment = comment(text, function);
		if (comment != null) {
			for (DocEdit.Param param : new DocEdit(text.substring(
					comment[0], comment[1])).params()) {
				if (param.name().equals(name)) {
					places.add(comment[0] + param.start());
				}
			}
		}
		return places;
	}

	private static FunctionDoc above(Text text, int function) {
		int[] comment = comment(text, function);
		if (comment != null) {
			return new FunctionDoc(comment[0] + new DocEdit(text.substring(
					comment[0], comment[1])).near(0), null);
		}
		return new FunctionDoc(function, text.substring(text.lineStart(
				text.lineOf(function)), function).trim().isEmpty() ? MARK
				: "\n" + MARK);
	}

	// Where the first line of the doc comment before the declaration at at
	// starts, and where the comment ends, or null: also of one that cannot
	// stand set, as it is too long or has no words. Plain comments between
	// part it from the declaration as little as they do for head().
	private static int[] comment(Text text, int at) {
		int n = text.lineOf(at);
		String line = text.substring(text.lineStart(n), at);
		if (line.trim().isEmpty()) {
			line = n > 0 ? text.line(--n) : "";
		}
		while (true) {
			String words = line.trim();
			if (DocEdit.isLine(line)) {
				int first = n;
				while (first > 0 && DocEdit.isLine(text.line(first - 1))) {
					--first;
				}
				return new int[]{text.lineStart(first),
						text.lineStart(n) + line.length()};
			} else if (!words.startsWith("//")) {
				if (!words.endsWith("*/")) {
					return null;
				}
				int close = line.lastIndexOf("*/");
				int end = text.lineStart(n) + close + 2;
				line = line.substring(0, close);
				while (!line.trim().startsWith("/*")) {
					if (n == 0 || line.contains("*/")) {
						return null;
					}
					line = text.line(--n);
				}
				int start = text.lineStart(n);
				String all = text.substring(start, end).trim();
				if (all.indexOf("*/", 2) != all.length() - 2) {
					return null;
				} else if (DocComment.is(all, 0, all.length())) {
					return new int[]{start, end};
				}
			}
			if (n == 0) {
				return null;
			}
			line = text.line(--n);
		}
	}

	/** Do it, as one step of Undo. */
	public void apply(Document document) {
		if (before == null) {
			document.select(at, at);
			return;
		}
		Text text = document.text();
		String line = text.line(text.lineOf(at));
		int indent = 0;
		while (indent < line.length() && line.charAt(indent) <= ' ') {
			++indent;
		}
		document.beginBatch();
		try {
			document.replace(at, at, Text.of(before + "\n" +
					line.substring(0, indent)));
			int caret = at + before.length();
			document.select(caret, caret);
		} finally {
			document.endBatch();
		}
	}

	/**
	 * What a doc comment that ends in line describes, as far as the next
	 * lines say it, for described(); null where nothing follows.
	 */
	public static String head(Text text, int line) {
		StringBuilder head = new StringBuilder();
		boolean block = false;
		boolean directive = false;
		for (int n = line + 1; n < text.lineCount() &&
				head.length() < LONGEST; ++n) {
			String s = text.line(n);
			if (n == line + 1) {
				if (s.trim().isEmpty()) {
					return null;
				}
				directive = s.trim().startsWith("#");
			}
			for (int i = 0; i < s.length(); ++i) {
				if (block) {
					block = !s.startsWith("*/", i);
					i += block ? 0 : 1;
				} else if (s.startsWith("/*", i)) {
					block = true;
					++i;
				} else if (s.startsWith("//", i)) {
					break;
				} else if (!directive && s.charAt(i) == '{') {
					return head + "{}";
				} else if (!directive && s.charAt(i) == ';') {
					return head + ";";
				} else {
					head.append(s.charAt(i));
				}
			}
			head.append('\n');
			if (directive && !block && !s.trim().endsWith("\\")) {
				return head.toString();
			}
		}
		return null;
	}

	/** The function or the macro that head declares, or null. */
	public static Knowledge.Symbol described(String head) {
		if (head == null || head.indexOf('(') < 0) {
			return null;
		}
		for (Knowledge.Symbol symbol : GlslKnowledge.of(head).symbols()) {
			if (symbol.kind() == Knowledge.Kind.FUNCTION ||
					symbol.kind() == Knowledge.Kind.MACRO) {
				return symbol;
			}
		}
		return null;
	}
}
