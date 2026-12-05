package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.tree.Nodes;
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
	 * ".", also one that ends the line before, it offers what the value
	 * before it has, the fields of a struct or the components of a
	 * vector, when the reading tells its type ({@link GlslTyper}); else
	 * nothing.
	 *
	 * @param line      the cursor's line as it was tokenized
	 * @param column    the cursor's offset in line
	 * @param lineStart the offset of the line in the text
	 * @param alike     {@link Syntax#CURRENT} if reading is of the
	 *                  current text, else where the two stop being
	 *                  alike, or -1 ({@link #place})
	 * @param outside   what is declared outside of the text for it
	 */
	public static Completions atColumn(LexedLine line, int column,
			int lineStart, Syntax.Names reading, int alike,
			List<String> extraWords, Knowledge.Scope outside) {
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
		boolean word = line.style(index) != Style.NUMBER;
		// Behind a ".", or in a word behind one; a word first in its
		// line may be behind one that ends the line before.
		int dot = isDot(line, index) ? index : index > 0 &&
				isDot(line, index - 1) && line.end(index - 1) == start &&
				word ? index - 1 : -1;
		boolean below = dot < 0 && word && (state & GlslSyntax.DOT) != 0 &&
				isFirst(line, index);
		if (outside != null && (dot >= 0 || below) && !line.inDirective(index)) {
			return ofMembers(dot == index ? "" : prefix, members(reading,
					lineStart + (below ? 0 : line.start(dot)), alike, outside));
		}
		return of(prefix, words(prefix, line.inDirective(index),
				GlslSyntax.scopes(reading), place(lineStart + start, alike),
				MAX_WORDS, extraWords));
	}

	/**
	 * The types of the arguments written before the caret of the call
	 * whose name starts at callAt, see {@link Syntax#argumentTypes}: of
	 * the call as reading has it, by {@link GlslTyper}. Of a reading of
	 * an older text, only those it read as they are now: up to where the
	 * texts stop being alike, and each with the "," or ")" behind it.
	 */
	public static List<String> argumentTypes(int callAt, int caret,
			Syntax.Names reading, int alike, Knowledge.Scope outside) {
		boolean current = alike == Syntax.CURRENT;
		ShaderTree tree = GlslSyntax.tree(reading);
		ShaderTree.Expression call = tree == null || !current && callAt > alike
				? null : tree.callAt(callAt);
		List<String> types = new ArrayList<>();
		if (call == null) {
			return types;
		}
		GlslTyper typer = new GlslTyper(GlslSyntax.scopes(reading), outside);
		List<ShaderTree.Expression> arguments = GlslTyper.arguments(call.parts());
		for (int i = 0; i < arguments.size() && arguments.get(i).start() < caret; ++i) {
			ShaderTree.Expression argument = arguments.get(i);
			int behind = i + 1 < arguments.size() ? arguments.get(i + 1).start()
					: call.end();
			if (!current && (behind > alike || behind == argument.end())) {
				break;
			}
			types.add(typer.type(argument));
		}
		return types;
	}

	/**
	 * Tell whether a function with parameters of these types takes
	 * arguments of these types as its first ones; a type that is null
	 * is not known and fits. A parameter type of one capital letter, as
	 * the documentation writes a function for many types, stands for
	 * one type throughout. A parameter type that is one of aliases, a
	 * macro as {@link Syntax#typeAliases} gives them, is the type it
	 * stands for.
	 */
	public static boolean takes(List<String> parameters,
			List<String> arguments, Map<String, String> aliases) {
		List<String> types = new ArrayList<>(parameters.size());
		for (String type : parameters) {
			for (int i = 0; i < 4 && type != null && aliases.containsKey(type); ++i) {
				type = aliases.get(type);
			}
			types.add(type);
		}
		return GlslTypes.accepts(types, arguments);
	}

	private static boolean isDot(LexedLine line, int index) {
		return line.style(index) == Style.OPERATOR &&
				line.text().charAt(line.start(index)) == '.';
	}

	// Whether only comments stand before token index of line.
	private static boolean isFirst(LexedLine line, int index) {
		for (int i = 0; i < index; ++i) {
			if (line.style(i) != Style.COMMENT) {
				return false;
			}
		}
		return true;
	}

	// What the value before offset has behind a "." ({@link
	// ShaderTree#valueBefore}), as the reading tells it; null when its
	// type cannot be told or has none. A reading of an older text tells
	// it only of a value before where the texts stop being alike: that
	// value it read as it is now.
	private static List<String> members(Syntax.Names reading, int before,
			int alike, Knowledge.Scope outside) {
		ShaderTree tree = GlslSyntax.tree(reading);
		ShaderTree.Expression value = tree == null || alike != Syntax.CURRENT &&
				before > alike ? null : tree.valueBefore(before);
		if (value == null || !VALUES.contains(value.kind())) {
			return null;
		}
		GlslTyper typer = new GlslTyper(GlslSyntax.scopes(reading), outside);
		return typer.members(value);
	}

	// What a value before a "." is.
	private static final List<Byte> VALUES = Arrays.asList(Nodes.NAME,
			Nodes.LITERAL, Nodes.CALL, Nodes.INDEX, Nodes.MEMBER,
			Nodes.PARENTHESES);

	// The members that start with prefix; the keys when it is one of
	// them and nothing else starts with it.
	private static Completions ofMembers(String prefix,
			List<String> members) {
		List<String> words = new ArrayList<>();
		for (String member : members == null ? Collections.<String>emptyList() : members) {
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
	 * word that starts at start: there, or where the texts stop being
	 * alike if that is before it (alike, see {@link #atColumn}), if the
	 * word is before that or they differ only in what opens or closes
	 * no scope before it (AnalysisScheduler.alike), else nowhere (-1).
	 * {@link Syntax#CURRENT} is never before it. What is seen there is
	 * then what is seen at the word. A difference
	 * anywhere else may not be: a "}" or a ";" before the word closes
	 * the scopes before it.
	 */
	public static int place(int start, int alike) {
		return alike >= 0 ? Math.min(start, alike) : -1;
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
			Scopes.Declared here = declared.seen(word, place);
			Boolean seen = here != null ? here.function() : null;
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
	 * sees it ({@link ShaderTree#declarations}) and its type, for
	 * completing them without looking at every declaration; and the
	 * fields of its structs and blocks. Immutable.
	 */
	public static final class Scopes {
		public static final Scopes NONE = new Scopes(new ArrayList<>(),
				new HashMap<>(), new HashMap<>());

		/**
		 * A name declared, see {@link ShaderTree.Declarations}; for a
		 * function's head the types of its parameters, each null if
		 * one of them has no name.
		 */
		record Declared(String name, int from, int to, boolean function,
				String type, List<String> parameters) {
		}

		private final List<Declared> declared;
		// The fields of each struct by its declaration, of each block
		// by its name.
		private final Map<Object, Map<String, String>> fields;
		/** The macros whose text is one name, see {@link ShaderTree#oneWordMacros}. */
		final Map<String, String> aliases;

		private Scopes(List<Declared> declared,
				Map<Object, Map<String, String>> fields,
				Map<String, String> aliases) {
			this.declared = declared;
			this.fields = fields;
			this.aliases = aliases;
		}

		public static Scopes of(ShaderTree tree) {
			List<Declared> declared = new ArrayList<>();
			Map<Object, Map<String, String>> fields = new HashMap<>();
			// The struct told last by each name: its fields follow.
			Map<String, Declared> structs = new HashMap<>();
			tree.declarations(new ShaderTree.Declarations() {
				// The head whose parameters are told.
				private Declared head;

				@Override
				public void declare(String name, int at, int from, int to,
						boolean function, String type) {
					Declared told = new Declared(name, from, to, function,
							type, function ? new ArrayList<>() : null);
					declared.add(told);
					if (function) {
						head = told;
					} else if (type == null) {
						structs.put(name, told);
					} else if (head != null) {
						head.parameters.add(type);
					}
				}

				@Override
				public void parameters(int count) {
					if (head != null && head.parameters.size() != count) {
						head.parameters.clear();
						head.parameters.addAll(Collections.nCopies(count,
								(String) null));
					}
					head = null;
				}

				@Override
				public void field(String struct, String name, int at,
						String type) {
					Object owner = structs.containsKey(struct)
							? structs.get(struct) : struct;
					Map<String, String> of = fields.get(owner);
					if (of == null) {
						fields.put(owner, of = new LinkedHashMap<>());
					}
					of.put(name, type);
				}
			});
			Collections.sort(declared, (a, b) -> a.name.compareTo(b.name));
			return new Scopes(declared, fields, tree.oneWordMacros());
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

		/** The declaration of word seen at offset, read last there, or null. */
		Declared seen(String word, int offset) {
			Declared seen = null;
			for (int i = first(word); i < declared.size() &&
					declared.get(i).name.equals(word); ++i) {
				Declared name = declared.get(i);
				if (name.from <= offset && offset < name.to &&
						(seen == null || name.from > seen.from)) {
					seen = name;
				}
			}
			return seen;
		}

		/** The heads of the functions named word that are seen at offset. */
		List<Declared> heads(String word, int offset) {
			List<Declared> heads = new ArrayList<>();
			for (int i = first(word); i < declared.size() &&
					declared.get(i).name.equals(word); ++i) {
				Declared name = declared.get(i);
				if (name.function && name.from <= offset && offset < name.to) {
					heads.add(name);
				}
			}
			return heads;
		}

		/**
		 * The fields of the struct named type seen at offset, or of the
		 * block named so, by name in their order, with their types.
		 * Null for none.
		 */
		Map<String, String> fields(String type, int offset) {
			Declared struct = seen(type, offset);
			return fields.get(struct != null ? struct : type);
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
