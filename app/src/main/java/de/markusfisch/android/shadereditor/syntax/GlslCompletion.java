package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.tree.RawLine;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * What the editor completes: the word that ends at the cursor, nothing
 * inside a comment.
 */
public final class GlslCompletion {
	/** What the editor offers where there is no word to complete. */
	public static final List<String> KEYS = Collections.unmodifiableList(
			Arrays.asList("{", "}", "(", ")", "[", "]"));

	/** The most words {@link #atColumn} offers. */
	public static final int MAX_WORDS = 50;

	/**
	 * Words to offer and how many characters of the word at the cursor
	 * each of them repeats: the position the insertion starts at.
	 */
	public record Completions(List<String> words, int position) {
	}

	private static final Completions NO_WORD = new Completions(KEYS, 0);
	private static final Completions IN_COMMENT = new Completions(
			Collections.emptyList(), 0);

	private GlslCompletion() {
	}

	/**
	 * Completions for the cursor at offset cursor of text: nothing inside
	 * a comment, the keys where there is no word before the cursor or no
	 * other word that starts with it, else the words of
	 * {@link #words}, all of them.
	 *
	 * @param tokens  the tokens of text
	 * @param reading what {@link GlslSyntax#names} read of text
	 */
	public static Completions atOffset(Tokens tokens, CharSequence text,
			int cursor, Syntax.Names reading, List<String> extraWords) {
		int index = tokenBefore(tokens, cursor);
		if (index < 0) {
			return NO_WORD;
		} else if (isInComment(tokens, text, index, cursor)) {
			return IN_COMMENT;
		}
		int start = tokens.start(index);
		String prefix = text.subSequence(start, cursor).toString();
		return of(prefix, words(prefix, tokens.inDirective(index),
				GlslSyntax.scopes(reading), start, Integer.MAX_VALUE,
				extraWords));
	}

	/**
	 * What {@link #atOffset} gives for the same cursor, from the cursor's
	 * line alone, but at most {@link #MAX_WORDS} words. The reading may
	 * be of an older text ({@link #place}).
	 *
	 * With what is declared outside of the text, if not null, behind a
	 * "." it offers what the value before it has, the fields of a struct
	 * or the components of a vector, when its type can be told.
	 *
	 * @param line      the cursor's line as it was tokenized
	 * @param column    the cursor's offset in line
	 * @param lineStart the offset of the line in the text
	 * @param alike     {@link Syntax#CURRENT} if reading and known are
	 *                  of the current text, else where the two stop
	 *                  being alike, or -1 ({@link #place})
	 */
	public static Completions atColumn(LexedLine line, int column,
			int lineStart, GlslKnowledge known, Syntax.Names reading,
			int alike, List<String> extraWords, Knowledge.Scope outside) {
		boolean current = alike == Syntax.CURRENT;
		int state = line.state();
		boolean continued = (state & (RawLine.BLOCK_COMMENT |
				RawLine.LINE_COMMENT)) != 0;
		if (column == 0) {
			// The character before is the line break, which only a
			// comment can hold.
			return continued ? IN_COMMENT : NO_WORD;
		}
		int index = line.indexAt(column - 1);
		if (index < 0) {
			return NO_WORD;
		}
		String text = line.text();
		int start = line.start(index);
		if (line.style(index) == Style.COMMENT) {
			// The first token continues a comment from the line before.
			continued &= index == 0 && start == 0;
			int end = line.end(index);
			if ((continued
					? (state & RawLine.LINE_COMMENT) != 0
					: text.charAt(start + 1) == '/') ||
					column < end || end - start < (continued ? 2 : 4) ||
					text.charAt(end - 2) != '*' ||
					text.charAt(end - 1) != '/') {
				return IN_COMMENT;
			}
		}
		String prefix = text.substring(start, column);
		// Behind a ".", or in a word behind one.
		int dot = isDot(line, index) ? index : index > 0 &&
				isDot(line, index - 1) && line.end(index - 1) == start &&
				line.style(index) != Style.NUMBER ? index - 1 : -1;
		if (outside != null && dot >= 0 && !line.inDirective(dot)) {
			List<String> members = members(line, dot, lineStart, known,
					current, outside);
			if (members != null) {
				return ofMembers(dot == index ? "" : prefix, members);
			}
		}
		return of(prefix, words(prefix, line.inDirective(index),
				GlslSyntax.scopes(reading), place(lineStart + start,
						lineStart + column, alike), MAX_WORDS, extraWords));
	}

	/**
	 * The types of the arguments of call that stand before the caret at
	 * column of line, see {@link Syntax#argumentTypes}: read from the
	 * tokens between the name called and the caret, which {@link #call}
	 * bounded, with what names mean where the caret is.
	 */
	public static List<String> argumentTypes(Syntax.Lines lines,
			Syntax.Call call, int line, int column, int lineStart,
			GlslKnowledge known, boolean current, Knowledge.Scope outside) {
		GlslStatement statement = new GlslStatement();
		int budget = CALL_TOKENS;
		// Where a line starts only has to grow from line to line.
		int offset = 0;
		for (int n = call.line(); n <= line && budget > 0; ++n) {
			LexedLine tokens = lines.line(n);
			String text = tokens.text();
			// From the name called on: what stands before it in its
			// line is not looked at, however much that is.
			int i = n == call.line() ? tokens.indexAt(call.start()) : 0;
			if (i < 0) {
				return Collections.emptyList();
			}
			for (int size = tokens.size(); i < size && budget > 0; ++i) {
				int start = tokens.start(i);
				if (n == line && start >= column) {
					break;
				}
				// Every token looked at counts, whatever it is.
				--budget;
				if (tokens.style(i) == Style.COMMENT) {
					continue;
				}
				// A word the caret is in ends at the caret.
				int end = n == line ? Math.min(column, tokens.end(i))
						: tokens.end(i);
				statement.add(text, start, end, offset + start,
						GlslStatement.Token.of(tokens.style(i), text, start,
								tokens.end(i)));
			}
			offset += text.length() + 1;
		}
		// The name, the "(", and the arguments. Of more than is read
		// no type is told: half an argument has another one.
		return budget <= 0 || statement.size() < 2
				? Collections.emptyList()
				: GlslExpression.arguments(statement, 2, statement.size(),
						known.names(place(lineStart, call.start(), current),
								outside));
	}

	/**
	 * Tell whether a function with parameters of these types takes
	 * arguments of these types as its first ones; a type that is null
	 * is not known and fits. A parameter type of one capital letter, as
	 * the documentation writes a function for many types, stands for
	 * one type throughout.
	 */
	public static boolean takes(List<String> parameters,
			List<String> arguments) {
		return GlslTypes.accepts(parameters, arguments);
	}

	/** The most tokens before a "." that are read for its value. */
	private static final int MEMBER_TOKENS = 200;

	private static boolean isDot(LexedLine line, int index) {
		return line.style(index) == Style.OPERATOR &&
				line.text().charAt(line.start(index)) == '.';
	}

	// What the value before the "." at token dot has: the names of the
	// fields of a struct, the components of a vector; null when its type
	// cannot be told or has none. It reads the tokens of the line before
	// the ".", no more than MEMBER_TOKENS of them.
	private static List<String> members(LexedLine line, int dot,
			int lineStart, GlslKnowledge known, boolean current,
			Knowledge.Scope outside) {
		GlslStatement statement = new GlslStatement();
		String text = line.text();
		int first = Math.max(0, dot - MEMBER_TOKENS);
		for (int i = first; i < dot; ++i) {
			Style style = line.style(i);
			if (style != Style.COMMENT) {
				statement.add(text, line.start(i), line.end(i),
						lineStart + line.start(i), GlslStatement.Token.of(
								style, text, line.start(i), line.end(i)));
			}
		}
		int size = statement.size();
		int start = GlslExpression.valueStart(statement, size);
		if (start >= size || (first > 0 && start == 0)) {
			// No value; or one that begins before what is read, whose
			// rest would be told as the type of another value.
			return null;
		}
		GlslExpression.Names names = known.names(place(lineStart,
				line.start(dot), current), outside);
		String type = GlslExpression.type(statement, start, size, names);
		if (type == null) {
			return null;
		}
		Knowledge.Symbol struct = names.struct(type);
		List<String> members;
		if (struct != null) {
			members = new ArrayList<>(struct.parts().size());
			for (Knowledge.Symbol field : struct.parts()) {
				members.add(field.name());
			}
		} else {
			members = GlslTypes.swizzles(type);
		}
		return members.isEmpty() ? null : members;
	}

	/**
	 * Return the offset to ask a knowledge at for what stands at column
	 * of the line that starts at lineStart. One of the current text is
	 * asked there. One of the text a moment ago is asked at the start of
	 * the line: what was typed in the line since moved everything behind
	 * it, and at the end of a body the place itself would lie behind it.
	 */
	static int place(int lineStart, int column, boolean current) {
		return current ? lineStart + column : lineStart;
	}

	// The members that start with prefix; the keys when it is one of
	// them and nothing else starts with it.
	private static Completions ofMembers(String prefix,
			List<String> members) {
		List<String> words = new ArrayList<>();
		for (String member : members) {
			if (member.startsWith(prefix) && !words.contains(member)) {
				words.add(member);
			}
		}
		return of(prefix, words);
	}

	/** How many lines above the caret's a call may begin. */
	static final int CALL_LINES = 20;
	private static final int CALL_TOKENS = 400;

	/**
	 * The call the caret at column of line is an argument of, or null:
	 * the nearest "(" before it that is still open and follows a name,
	 * and how many commas of that call stand before the caret. It looks
	 * back no further than the statement, {@link #CALL_LINES} lines and
	 * 400 tokens, so its work does not grow with the text.
	 */
	public static Syntax.Call call(Syntax.Lines lines, int line,
			int column) {
		int nesting = 0;
		int commas = 0;
		int budget = CALL_TOKENS;
		for (int n = line; n >= 0 && n > line - CALL_LINES; --n) {
			LexedLine tokens = lines.line(n);
			String text = tokens.text();
			int i = tokens.size() - 1;
			if (n == line) {
				// The last token that starts before the caret, however
				// long the line is behind it.
				int low = 0;
				while (low <= i) {
					int mid = (low + i) >>> 1;
					if (tokens.start(mid) < column) {
						low = mid + 1;
					} else {
						i = mid - 1;
					}
				}
			}
			for (; i >= 0; --i) {
				if (--budget < 0) {
					return null;
				} else if (tokens.style(i) != Style.OPERATOR) {
					continue;
				}
				char c = text.charAt(tokens.start(i));
				if (c == ')' || c == ']') {
					++nesting;
				} else if (c == '(' || c == '[') {
					if (nesting > 0) {
						--nesting;
						continue;
					}
					int name = i - 1;
					while (name >= 0 &&
							tokens.style(name) == Style.COMMENT) {
						--name;
					}
					if (c == '(' && name >= 0 && isName(tokens.style(name))) {
						return new Syntax.Call(text.substring(
								tokens.start(name), tokens.end(name)), n,
								tokens.start(name), commas);
					}
					// A parenthesis that groups, a constructor, an
					// index: the caret is in an argument of a call
					// further out, if any.
					commas = 0;
				} else if (nesting == 0) {
					if (c == ',') {
						++commas;
					} else if (c == ';' || c == '{' || c == '}') {
						return null;
					}
				}
			}
		}
		return null;
	}

	private static boolean isName(Style style) {
		return style == Style.IDENTIFIER || style == Style.TYPE ||
				style == Style.BUILTIN_FUNCTION;
	}

	/**
	 * Where a reading of an older text is asked what is seen at the
	 * start of the word that ends at caret: at the start, or where the
	 * texts stop being alike if that is before it (alike, see
	 * {@link #atColumn}), if they differ only in blanks before the word
	 * and in the word, else nowhere (-1). What is seen there is then
	 * what is seen at the word. A difference anywhere else may not
	 * be: a "}" before the word, a "(" behind it, which makes it the
	 * head of a function, closes the scopes before it.
	 */
	public static int place(int start, int caret, int alike) {
		return alike == Syntax.CURRENT ? start
				: alike >= 0 && alike <= caret ? Math.min(start, alike) : -1;
	}

	/**
	 * The words with a parenthesis after each that names a function,
	 * but main: what a tap inserts. A name the text declares is what
	 * its declaration seen at offset place of the text reading read
	 * is; else a function of the language, or one declared outside.
	 */
	public static List<String> withParentheses(List<String> words,
			Syntax.Names reading, int place, Knowledge.Scope outside) {
		Scopes declared = GlslSyntax.scopes(reading);
		List<String> result = new ArrayList<>(words.size());
		for (String word : words) {
			Boolean seen = declared.isFunction(word, place);
			List<Knowledge.Symbol> found =
					seen != null ? Collections.emptyList() : outside.find(word);
			// GlslWords styles the gl_ variables as functions.
			boolean function = seen != null ? seen && !"main".equals(word)
					: (!word.startsWith("gl_") && GlslWords.style(word, 0, word.length()) ==
					Style.BUILTIN_FUNCTION) ||
					(!found.isEmpty() && found.get(0).kind() == Knowledge.Kind.FUNCTION);
			result.add(function ? word + "(" : word);
		}
		return result;
	}

	/**
	 * Index of the token that holds the character before the cursor, or
	 * -1 if there is none. The text to complete runs from its start to the
	 * cursor.
	 */
	public static int tokenBefore(Tokens tokens, int cursor) {
		return cursor > 0 ? tokens.indexAt(cursor - 1) : -1;
	}

	/**
	 * True if the cursor is inside the comment at index, the token that
	 * holds the character before the cursor.
	 */
	public static boolean isInComment(Tokens tokens, CharSequence text,
			int index, int cursor) {
		if (tokens.style(index) != Style.COMMENT) {
			return false;
		}
		int start = tokens.start(index);
		int end = tokens.end(index);
		return text.charAt(start + 1) == '/' ||
				cursor < end ||
				end - start < 4 ||
				text.charAt(end - 2) != '*' ||
				text.charAt(end - 1) != '/';
	}

	/**
	 * Words that start with prefix, each once, at most limit: in a
	 * directive the directive names, then the names the text declares
	 * that the compiler sees at offset place, sorted, then the language
	 * words, then the extra words in their order.
	 */
	static List<String> words(String prefix, boolean inDirective,
			Scopes scopes, int place, int limit, List<String> extraWords) {
		Set<String> words = new LinkedHashSet<>();
		if (prefix.isEmpty()) {
			return new ArrayList<>();
		} else if (inDirective) {
			add(words, GlslWords.matchingDirectives(prefix), prefix, limit);
		}
		scopes.add(words, prefix, place, limit);
		add(words, GlslWords.matching(prefix), prefix, limit);
		add(words, extraWords, prefix, limit);
		return new ArrayList<>(words);
	}

	private static void add(Set<String> words, List<String> more, String prefix, int limit) {
		for (int i = 0, n = more.size(); i < n && words.size() < limit; ++i) {
			if (more.get(i).startsWith(prefix)) {
				words.add(more.get(i));
			}
		}
	}

	private static Completions of(String prefix, List<String> words) {
		if (words.isEmpty() ||
				(words.size() == 1 && words.get(0).equals(prefix))) {
			return NO_WORD;
		}
		return new Completions(words, prefix.length());
	}

	/**
	 * The names a text declares, sorted, each with where the compiler
	 * sees it ({@link ShaderTree#declarations}), for completing them
	 * without looking at every declaration. Immutable.
	 */
	public static final class Scopes {
		public static final Scopes NONE = new Scopes(new ArrayList<>());

		private record Declared(String name, int from, int to,
				boolean function) {
		}

		private final List<Declared> declared;

		private Scopes(List<Declared> declared) {
			this.declared = declared;
		}

		public static Scopes of(ShaderTree tree) {
			List<Declared> declared = new ArrayList<>();
			tree.declarations((name, from, to, function) ->
					declared.add(new Declared(name, from, to, function)));
			Collections.sort(declared, (a, b) -> a.name.compareTo(b.name));
			return new Scopes(declared);
		}

		// Adds the names that start with prefix and are seen at offset
		// while words has fewer than limit.
		private void add(Set<String> words, String prefix, int offset, int limit) {
			for (int i = first(prefix); i < declared.size() && words.size() < limit &&
					declared.get(i).name.startsWith(prefix); ++i) {
				Declared name = declared.get(i);
				if (name.from <= offset && offset < name.to) {
					words.add(name.name);
				}
			}
		}

		// Whether word as it is seen at offset, its declaration read
		// last there, names a function; null where none is seen.
		private Boolean isFunction(String word, int offset) {
			Declared seen = null;
			for (int i = first(word); i < declared.size() &&
					declared.get(i).name.equals(word); ++i) {
				Declared name = declared.get(i);
				if (name.from <= offset && offset < name.to &&
						(seen == null || name.from > seen.from)) {
					seen = name;
				}
			}
			return seen != null ? seen.function : null;
		}

		// The first declaration whose name is not before prefix.
		private int first(String prefix) {
			int low = 0;
			for (int high = declared.size(); low < high; ) {
				int mid = (low + high) >>> 1;
				if (declared.get(mid).name.compareTo(prefix) < 0) {
					low = mid + 1;
				} else {
					high = mid;
				}
			}
			return low;
		}
	}
}
