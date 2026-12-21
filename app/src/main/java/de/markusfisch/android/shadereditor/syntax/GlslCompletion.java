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

// Completes the word that ends at the cursor, nothing inside a comment.
public final class GlslCompletion {
	// Offered where there is no word to complete.
	public static final List<String> KEYS = Collections.unmodifiableList(
			Arrays.asList("{", "}", "(", ")", "[", "]"));

	public static final int MAX_WORDS = 50;

	// position: how many characters of the word at the cursor each word
	// repeats.
	public record Completions(List<String> words, int position) {
	}

	private static final Completions NO_WORD = new Completions(KEYS, 0);
	private static final Completions IN_COMMENT = new Completions(
			Collections.emptyList(), 0);

	private GlslCompletion() {
	}

	// Nothing inside a comment, the keys where there is no word before the
	// cursor or no other word that starts with it, else every word. From
	// the whole text: what the tests hold atColumn to.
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
		return ofWord(tokens, text, lineFirst(tokens, text, index), index,
				prefix, tokens.inDirective(index), GlslSyntax.scopes(reading),
				start, Integer.MAX_VALUE, extraWords);
	}

	/**
	 * What atOffset gives for the same cursor, from the cursor's line
	 * alone, but at most MAX_WORDS words, so that a key costs the same in
	 * any length of text. The reading may be of an older text (place).
	 *
	 * With outside not null, behind a ".", also one that ends the line
	 * before, it offers the members of the value before it when the
	 * reading tells its type; else nothing.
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
		return ofWord(line, text, 0, index, prefix, line.inDirective(index),
				GlslSyntax.scopes(reading), place(lineStart + start, alike),
				MAX_WORDS, extraWords);
	}

	private static final int SCAN = 200;

	// The completions of the word at index, whose line starts at token
	// first: where a name is declared, the keys, but the names that can
	// be meant; behind a word that is whole, the keys, then the longer
	// words that start with it. Never the word itself.
	private static Completions ofWord(TokenRun run, CharSequence text, int first,
			int index, String prefix, boolean directive, Scopes scopes,
			int place, int limit, List<String> extraWords) {
		if (!directive && (Character.isLetter(prefix.charAt(0)) ||
				prefix.charAt(0) == '_') &&
				declares(run, text, first, index, scopes, place)) {
			Set<String> declared = new LinkedHashSet<>();
			if (isUniformLine(run, text, first, index)) {
				add(declared, extraWords, prefix, limit);
			}
			int type = before(run, first, index);
			if (type >= 0 && "void".contentEquals(text.subSequence(
					run.start(type), run.end(type))) &&
					"main".startsWith(prefix) && declared.size() < limit) {
				declared.add("main");
			}
			return of(prefix, new ArrayList<>(declared));
		}
		List<String> words = words(prefix, directive, scopes, place, limit,
				extraWords);
		boolean whole = words.remove(prefix);
		if (words.isEmpty()) {
			return NO_WORD;
		} else if (whole) {
			words.addAll(0, KEYS);
		}
		return new Completions(words, prefix.length());
	}

	// Whether the words start with the keys. No word is ever a key.
	public static boolean startsWithKeys(List<String> words) {
		return !words.isEmpty() && words.get(0).equals(KEYS.get(0));
	}

	// The first token on the line of token index.
	private static int lineFirst(Tokens tokens, CharSequence text, int index) {
		int lineStart = tokens.start(index);
		while (lineStart > 0 && text.charAt(lineStart - 1) != '\n') {
			--lineStart;
		}
		int first = index;
		while (first > 0 && tokens.end(first - 1) > lineStart) {
			--first;
		}
		return first;
	}

	// The token before index, no comment, not before first; -1 for none.
	private static int before(TokenRun run, int first, int index) {
		do {
			--index;
		} while (index >= first && run.style(index) == Style.COMMENT);
		return index >= first ? index : -1;
	}

	private static char operator(TokenRun run, CharSequence text, int index) {
		return run.style(index) == Style.OPERATOR
				? text.charAt(run.start(index)) : 0;
	}

	// Whether the line starts with "uniform".
	private static boolean isUniformLine(TokenRun run, CharSequence text,
			int first, int index) {
		int i = first - 1;
		while (++i < index && run.style(i) == Style.COMMENT) {
		}
		return i < index && run.style(i) == Style.TYPE_QUALIFIER &&
				"uniform".contentEquals(text.subSequence(run.start(i),
						run.end(i)));
	}

	// Whether the word at index is a name being declared: behind a type
	// word, or behind a "," in a declaration that starts with one on this
	// line. Where a "," is not sure to be in a declaration, no.
	private static boolean declares(TokenRun run, CharSequence text, int first,
			int index, Scopes scopes, int place) {
		int budget = SCAN;
		int j = before(run, first, index);
		if (j < 0) {
			return false;
		} else if (isType(run, text, j, scopes, place)) {
			return true;
		} else if (operator(run, text, j) != ',') {
			return false;
		}
		int depth = 0;
		int k = before(run, first, j);
		for (; k >= 0; k = before(run, first, k)) {
			char c = operator(run, text, k);
			if (--budget < 0) {
				return false;
			} else if (c == ')' || c == ']') {
				++depth;
			} else if (c == '(' || c == '[') {
				if (depth-- == 0) {
					return false;
				}
			} else if (depth == 0 && (c == ';' || c == '{' || c == '}')) {
				break;
			}
		}
		for (int i = k < 0 ? first : k + 1; i < index; ++i) {
			Style style = run.style(i);
			if (style != Style.COMMENT && style != Style.TYPE_QUALIFIER &&
					style != Style.PRECISION) {
				// A type that a "(" follows is a constructor.
				int next = i + 1;
				while (next < index && run.style(next) == Style.COMMENT) {
					++next;
				}
				return isType(run, text, i, scopes, place) &&
						operator(run, text, next) != '(';
			}
		}
		return false;
	}

	// A type of GLSL, a struct or a macro seen there.
	private static boolean isType(TokenRun run, CharSequence text, int index,
			Scopes scopes, int place) {
		Style style = run.style(index);
		if (style != Style.IDENTIFIER) {
			return isTypeWord(style);
		}
		String name = text.subSequence(run.start(index),
				run.end(index)).toString();
		Scopes.Declared seen = scopes.seen(name, place);
		return seen != null ? !seen.function() && seen.type() == null
				: scopes.aliases.containsKey(name);
	}

	private static boolean isTypeWord(Style style) {
		return switch (style) {
			case PRIMITIVE, TYPE_VECTOR, TYPE_MATRIX, TYPE_SAMPLER, TYPE_IMAGE,
					ATOMIC_COUNTER, TYPE -> true;
			default -> false;
		};
	}

	// Of a reading of an older text, only the arguments it read as they
	// are now: up to where the texts stop being alike, and each with the
	// "," or ")" behind it.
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

	// GlslTypes.accepts, with a parameter type that is a macro of one word
	// read as the type it stands for.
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

	// Null when the type cannot be told. A reading of an older text tells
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

	static final int CALL_LINES = 20;
	private static final int CALL_TOKENS = 400;

	// The nearest "(" before the caret that is still open and follows a
	// name. It looks back no further than the statement, CALL_LINES lines
	// and CALL_TOKENS tokens, so its work does not grow with the text.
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
						if (isDeclared(tokens, name)) {
							return null;
						}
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

	// Whether the function named at index is being declared: behind what it
	// returns, a name there being a struct's. A macro's text may follow the
	// macro's name.
	private static boolean isDeclared(LexedLine line, int index) {
		int type = line.inDirective(index) ? -1 : before(line, 0, index);
		return type >= 0 && (isTypeWord(line.style(type)) ||
				line.style(type) == Style.IDENTIFIER);
	}

	private static boolean isName(Style style) {
		return style == Style.IDENTIFIER || style == Style.TYPE ||
				style == Style.BUILTIN_FUNCTION;
	}

	/**
	 * Where a reading of an older text is asked what is seen at the word
	 * that starts at start: there, or where the texts stop being alike if
	 * that is before it; nowhere (-1) for an alike of -1. AnalysisScheduler
	 * gives -1 unless the texts differ only behind the word or in what
	 * opens or closes no scope, so what is seen there is what is seen at
	 * the word. A difference anywhere else may not be: a "}" or a ";"
	 * before the word closes the scopes before it.
	 */
	public static int place(int start, int alike) {
		return alike >= 0 ? Math.min(start, alike) : -1;
	}

	// What a tap inserts: "(" behind each word that names a function, but
	// main, as its declaration seen at place has it.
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

	// The text to complete runs from the start of this token to the cursor.
	public static int tokenBefore(Tokens tokens, int cursor) {
		return cursor > 0 ? tokens.indexAt(cursor - 1) : -1;
	}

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

	// In a directive the directive names, then the names seen at place,
	// sorted, then the language's words, then the extra words.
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

	// The names a text declares, sorted, so that completing them does not
	// look at every declaration. Immutable.
	public static final class Scopes {
		public static final Scopes NONE = new Scopes(new ArrayList<>(),
				new HashMap<>(), new HashMap<>());

		// parameters: of a function's head, each null if one of them has
		// no name.
		record Declared(String name, int from, int to, boolean function,
				String type, List<String> parameters) {
		}

		private final List<Declared> declared;
		// The fields of each struct by its declaration, of each block
		// by its name.
		private final Map<Object, Map<String, String>> fields;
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

		// The one read last of those seen there.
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

		// Of the struct named type seen at offset, or of the block named so;
		// null for none.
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
