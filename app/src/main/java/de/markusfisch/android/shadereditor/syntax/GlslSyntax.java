package de.markusfisch.android.shadereditor.syntax;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.tree.RawLine;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// GLSL as Mesa's compiler reads it, with keywords completed as the old
// editor does, from the caret's line alone.
public final class GlslSyntax implements Syntax {
	public static final GlslSyntax INSTANCE = new GlslSyntax();
	// Of a state: the last token of code before the line is a ".", so a name
	// first on it is a field, or "struct", so it is a type. RawLine's states
	// take the bits below.
	static final int DOT = 0x80;
	static final int STRUCT = 0x40;

	private static final List<String> BRACKETS = Collections.unmodifiableList(
			Arrays.asList("{", "}", "(", ")", "[", "]"));
	// A RawLine keeps its arrays so that reading a line allocates nothing,
	// and lines are lexed on the main thread and on the old editor's.
	private static final ThreadLocal<RawLine> LINES = new ThreadLocal<>() {
		@Override
		protected RawLine initialValue() {
			return new RawLine();
		}
	};

	private GlslSyntax() {
	}

	@Override
	public int lexLine(CharSequence line, boolean breakFollows, int state,
			LineTokens out) {
		String text = line.toString();
		RawLine raw = LINES.get();
		int next = raw.read(text, state & ~(DOT | STRUCT), breakFollows);
		boolean dot = (state & DOT) != 0;
		boolean struct = (state & STRUCT) != 0;
		// The token of a name right before, which another name makes a type.
		int name = -1;
		out.clear();
		for (int i = 0, size = raw.size(); i < size; ++i) {
			int kind = raw.kind(i);
			int start = raw.start(i);
			int end = raw.end(i);
			boolean directive = raw.inDirective(i);
			Style style = style(text, kind, start, end, raw.place(i),
					directive, dot);
			if (kind != RawLine.COMMENT && !directive) {
				if (style == Style.IDENTIFIER && struct) {
					style = Style.TYPE;
				} else if (style == Style.IDENTIFIER && name > -1) {
					out.kinds[name] = Style.TYPE.ordinal();
				}
				struct = style == Style.KEYWORD && end - start == 6 &&
						text.startsWith("struct", start);
				name = style == Style.IDENTIFIER ? out.size() : -1;
				dot = kind == RawLine.PUNCTUATOR && text.charAt(start) == '.';
			}
			int flags = style.ordinal() | (directive ? Tokens.IN_DIRECTIVE : 0);
			// One token per character of an operator, as completion and
			// the old editor take them.
			for (; kind == RawLine.PUNCTUATOR && start < end - 1; ++start) {
				out.add(start, start + 1, flags);
			}
			out.add(start, end, flags);
		}
		return breakFollows
				? next | (dot ? DOT : 0) | (struct ? STRUCT : 0)
				: TEXT_START;
	}

	// The tokens of a whole text, as lexLine gives them line by line, but
	// a comment that goes on over a line end is one token, and those of a
	// line a compiler leaves out are marked.
	public static Tokens lex(CharSequence text) {
		LineTokens line = new LineTokens();
		LineTokens all = new LineTokens();
		BitSet off = INSTANCE.offLines(text.toString());
		int state = TEXT_START;
		for (int start = 0, n = 0, length = text.length(); ; ++n) {
			int end = start;
			for (char c; end < length && (c = text.charAt(end)) != '\n' &&
					c != '\r'; ) {
				++end;
			}
			boolean inComment = inComment(state);
			state = INSTANCE.lexLine(text.subSequence(start, end),
					end < length, state, line);
			int i = 0;
			if (inComment && all.size() > 0) {
				all.ends[all.size() - 1] = start + (line.size() > 0 &&
						line.starts[0] == 0 ? line.ends[i++] : 0);
			}
			for (; i < line.size(); ++i) {
				all.add(start + line.starts[i], start + line.ends[i],
						line.kinds[i] | (off.get(n) ? Tokens.OFF : 0));
			}
			if (end == length) {
				return new Tokens(all.starts, all.ends, all.kinds, all.size());
			}
			// As for RawLine, "\n\r" ends one line, as "\r\n" does.
			char other = text.charAt(end) == '\r' ? '\n' : '\r';
			start = end + 1 < length && text.charAt(end + 1) == other
					? end + 2 : end + 1;
		}
	}

	@Override
	public void complete(LexedLine line, int column, Offer offer) {
		int index = column > 0 ? line.indexAt(column - 1) : -1;
		if (index < 0) {
			// The line break before the line may be part of a comment.
			offer.offer(column == 0 && inComment(line.state())
					? Collections.emptyList()
					: BRACKETS, 0);
			return;
		}
		String text = line.text();
		int start = line.start(index);
		if (line.style(index) == Style.COMMENT &&
				!(column >= line.end(index) && closes(text, start,
						line.end(index), line.state()))) {
			offer.offer(Collections.emptyList(), 0);
			return;
		}
		String prefix = text.substring(start, column);
		List<String> words = GlslCompletion.words(prefix,
				line.inDirective(index));
		if (words.isEmpty() ||
				(words.size() == 1 && words.get(0).equals(prefix))) {
			offer.offer(BRACKETS, 0);
		} else {
			offer.offer(words, column - start);
		}
	}

	@Override
	public BitSet offLines(String text) {
		return ShaderTree.read(text).offLines();
	}

	@Override
	public Indentation indentation() {
		return Indentation.C;
	}

	// Whether the comment piece from start to end closes a block comment.
	private static boolean closes(String text, int start, int end,
			int state) {
		if (!text.startsWith("*/", end - 2)) {
			return false;
		}
		// A piece that continues a comment from the line before closes only
		// a block comment.
		if (start == 0 && inComment(state)) {
			return (state & RawLine.BLOCK_COMMENT) != 0;
		}
		return text.startsWith("/*", start) && end - start >= 4;
	}

	private static boolean inComment(int state) {
		return (state & (RawLine.BLOCK_COMMENT | RawLine.LINE_COMMENT)) != 0;
	}

	private static Style style(String line, int kind, int start, int end,
			int place, boolean directive, boolean dot) {
		switch (kind) {
			case RawLine.COMMENT:
				return Style.COMMENT;
			case RawLine.NUMBER:
				return Style.NUMBER;
			case RawLine.QUOTE:
				// GLSL has no strings.
			case RawLine.INVALID:
				return Style.INVALID;
			case RawLine.PUNCTUATOR:
				if (place == 1) {
					return Style.DIRECTIVE;
				}
				// "#" and "##" mean something only in a directive.
				return !directive && line.charAt(start) == '#'
						? Style.INVALID : Style.OPERATOR;
			default:
				if (place == 2 && GlslWords.isDirective(line, start, end)) {
					return Style.DIRECTIVE;
				}
				Style style = GlslWords.style(line, start, end);
				return dot && !directive && style == Style.IDENTIFIER
						? Style.FIELD_SELECTION : style;
		}
	}
}
