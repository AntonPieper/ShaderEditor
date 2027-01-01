package de.markusfisch.android.shadereditor.syntax;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.Traced;
import de.markusfisch.android.shadereditor.tree.RawLine;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * GLSL as the editor treats it.
 */
public final class GlslSyntax implements Syntax {
	public static final GlslSyntax INSTANCE = new GlslSyntax();
	/** Of a line's state: the last token of code before it is a ".". */
	static final int DOT = 0x80;
	// The lexer's reading of a line, one per thread.
	private static final ThreadLocal<RawLine> LINES = new ThreadLocal<>() {
		@Override
		protected RawLine initialValue() {
			return new RawLine();
		}
	};

	private GlslSyntax() {
	}

	/**
	 * Reads line with the lexer of the tree, see {@link RawLine}. Bit 7
	 * of a state says that the last token of code before is a ".", so a
	 * name first in the line is a member.
	 */
	@Override
	public int lexLine(CharSequence line, boolean breakFollows, int state,
			LineTokens out) {
		String text = line.toString();
		RawLine raw = LINES.get();
		int next = raw.read(text, DocComment.raw(state & ~DOT));
		boolean dot = (state & DOT) != 0;
		out.clear();
		for (int i = 0, size = raw.size(); i < size; ++i) {
			int kind = raw.kind(i);
			int start = raw.start(i);
			int end = raw.end(i);
			boolean directive = raw.inDirective(i);
			Style style = style(text, kind, start, end, raw.place(i),
					dot && !directive);
			// An operator is a token per character, as the readers of
			// lines before the tree's lexer take them.
			for (; kind == RawLine.PUNCTUATOR && start < end - 1; ++start) {
				out.add(start, start + 1, style, directive);
			}
			out.add(start, end, style, directive);
			if (kind != RawLine.COMMENT && !directive) {
				dot = kind == RawLine.PUNCTUATOR && text.charAt(end - 1) == '.';
			}
		}
		boolean comment = (next & (RawLine.BLOCK_COMMENT |
				RawLine.LINE_COMMENT)) != 0;
		out.goOn(comment, (next & RawLine.DIRECTIVE) != 0);
		if (comment) {
			next = DocComment.state(text, state & ~DOT, raw, next);
		}
		return breakFollows ? next | (dot ? DOT : 0) : TEXT_START;
	}

	@Override
	public boolean comment(LexedLine line, int index, LineTokens out) {
		return DocComment.colour(line, index, out);
	}

	@Override
	public boolean hasFunctions() {
		return true;
	}

	@Override
	public List<int[]> docs(Text text, int from, int to) {
		return DocComment.find(text, from, to);
	}

	@Override
	public boolean mayHaveDocs(Text text, int from, int to) {
		return DocComment.maybe(text, from, to);
	}

	@Override
	public Traced docPage(String comment) {
		return DocComment.page(comment);
	}

	/** The tokens of a whole text, see {@link #lex(CharSequence, int, int)}. */
	public static Tokens lex(CharSequence text) {
		return lex(text, TEXT_START, 0);
	}

	/**
	 * The tokens of text, lines that start in state read as
	 * {@link #lexLine} reads them, at offsets from base. A line ends at
	 * "\r" or "\n", or at both together in either order, as for the
	 * tree's lexer.
	 */
	public static Tokens lex(CharSequence text, int state, int base) {
		LineTokens line = new LineTokens();
		Tokens.Builder tokens = new Tokens.Builder(text.length() / 3 + 16);
		for (int start = 0, length = text.length(); ; ) {
			int end = start;
			for (char c; end < length && (c = text.charAt(end)) != '\n' &&
					c != '\r'; ) {
				++end;
			}
			CharSequence s = text.subSequence(start, end);
			boolean inComment = line.commentGoesOn();
			state = INSTANCE.lexLine(s, end < length, state, line);
			tokens.addLine(base + start, line, inComment);
			if (end == length) {
				return tokens.build();
			}
			char other = text.charAt(end) == '\r' ? '\n' : '\r';
			start = end + 1 < length && text.charAt(end + 1) == other
					? end + 2 : end + 1;
		}
	}

	/** Reads the syntax tree of text, or edits that of previous. */
	@Override
	public Names names(CharSequence text, Names previous) {
		return names(text, previous, 100);
	}

	@Override
	public Names names(CharSequence text, Names previous, int version) {
		String s = text.toString();
		ShaderTree tree = previous instanceof TreeNames read &&
				read.tree.startVersion() == version
				? read.tree.edit(s)
				: ShaderTree.readIn(s, version);
		return new TreeNames(tree, names(tree),
				GlslCompletion.Scopes.of(tree), GlslKnowledge.of(tree, s));
	}

	private record TreeNames(ShaderTree tree, Map<String, Style> colours,
			GlslCompletion.Scopes scopes, GlslKnowledge knowledge)
			implements Names {
	}

	@Override
	public Knowledge knowledge(Names reading) {
		return reading instanceof TreeNames read ? read.knowledge
				: Knowledge.NONE;
	}

	/**
	 * The tree reading has, which {@link #names} gave, or null; on the
	 * thread that reads the next one only.
	 */
	public static ShaderTree tree(Names reading) {
		return reading instanceof TreeNames read ? read.tree : null;
	}

	/**
	 * The field word names at offset of the text reading is of, where its
	 * struct is declared outside: typed as completion behind the "." types
	 * it. Empty where that cannot be told, null where word there is no
	 * member of a value whose type the text does not say.
	 */
	public static List<Knowledge.Symbol> field(Names reading, int offset,
			String word, Knowledge.Scope outside) {
		return reading instanceof TreeNames read
				? read.knowledge.field(offset, word,
						new GlslTyper(read.scopes, outside))
				: null;
	}

	/** Whether arguments of these types, null for one not known, fit. */
	public static boolean accepts(List<String> parameters,
			List<String> arguments) {
		return GlslTypes.accepts(parameters, arguments);
	}

	/** What reading, which {@link #names} gave, tells completion. */
	static GlslCompletion.Scopes scopes(Names reading) {
		return reading instanceof TreeNames read
				? read.scopes
				: GlslCompletion.Scopes.NONE;
	}

	// The colours names have in the text of tree, by spelling: what
	// stands where a type stands, or names a struct or a block, is a type.
	private static Map<String, Style> names(ShaderTree tree) {
		Map<String, Style> names = new HashMap<>();
		for (String type : tree.typeNames()) {
			if (GlslWords.style(type, 0, type.length()) == Style.IDENTIFIER) {
				names.put(type, Style.TYPE);
			}
		}
		// A macro whose text is one word is painted as that word, since the
		// compiler reads it as that word.
		Map<String, Style> macros = new HashMap<>();
		for (Map.Entry<String, String> macro :
				tree.oneWordMacros().entrySet()) {
			String word = macro.getValue();
			Style style = names.containsKey(word) ? Style.TYPE
					: GlslWords.style(word, 0, word.length());
			if (style != Style.IDENTIFIER) {
				macros.put(macro.getKey(), style);
			}
		}
		names.putAll(macros);
		return names;
	}

	// What a token of the tree's lexer is painted as. Of the
	// directive's tokens the "#" and the name have a colour of their own.
	private static Style style(String line, int kind, int start, int end,
			int place, boolean member) {
		switch (kind) {
			case RawLine.COMMENT:
				return Style.COMMENT;
			case RawLine.NUMBER:
				return Style.NUMBER;
			case RawLine.PATH:
				return Style.STRING;
			case RawLine.INVALID:
				return Style.INVALID;
			case RawLine.PUNCTUATOR:
				return place == 1 ? Style.DIRECTIVE : Style.OPERATOR;
			default:
				if (place == 2 && GlslWords.isDirective(line, start, end)) {
					return Style.DIRECTIVE;
				}
				Style style = GlslWords.style(line, start, end);
				return member && style == Style.IDENTIFIER
						? Style.FIELD_SELECTION : style;
		}
	}

	@Override
	public void complete(LexedLine line, int column, int lineStart,
			Knowledge known, boolean current, List<String> extraWords,
			Offer offer) {
		complete(line, column, lineStart, known, Names.NONE,
				current ? CURRENT : 0, extraWords, Knowledge.Scope.NONE, offer);
	}

	@Override
	public void complete(LexedLine line, int column, int lineStart,
			Knowledge known, Names reading, int alike,
			List<String> extraWords, Knowledge.Scope outside, Offer offer) {
		GlslCompletion.Completions completions = GlslCompletion.atColumn(
				line, column, lineStart, reading, alike, extraWords, outside);
		offer.offer(completions.words(), completions.position());
	}

	@Override
	public Call call(Lines lines, int line, int column) {
		return GlslCompletion.call(lines, line, column);
	}

	@Override
	public List<String> argumentTypes(int callAt, int caret, Names reading,
			int alike, Knowledge.Scope outside) {
		return GlslCompletion.argumentTypes(callAt, caret, reading, alike,
				outside);
	}

	@Override
	public Map<String, String> typeAliases(Names reading) {
		return scopes(reading).aliases;
	}

	@Override
	public Indentation indentation() {
		return Indentation.C;
	}
}
