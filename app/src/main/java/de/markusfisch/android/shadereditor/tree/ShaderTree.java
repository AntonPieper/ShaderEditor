package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The syntax tree of one text: a reading of it that keeps every
 * character, recovers from errors and runs the directives. It never
 * changes; an edit gives another tree.
 *
 * It is a list of pieces, each one or more whole items of the program
 * with everything read of them. A piece ends where the preprocessor
 * says an item may end and the parser, reading the piece's tokens, did
 * not look for more: then the items of the piece are what they would
 * be in a reading of the whole text. What a piece holds depends only
 * on its own text as far as it was looked at, on where it stands (at
 * the start of the text or not) and on what the directives before it
 * have set up. So after an edit every piece for which all of that is
 * as it was is taken over, and only the others are read again: the
 * tree after an edit is the tree a reading from nothing gives.
 *
 * The tokens that expansions may make are counted for the whole text
 * ({@link Preprocessor#BUDGET}), so a piece is also read with what the
 * pieces before it have left. It is taken over only where as much is
 * left as its reading used, and never if that had too little.
 *
 * A tree and the trees made of it by edits share one table of
 * symbols: they are read and edited by one thread at a time.
 */
public final class ShaderTree {
	// How far a table of symbols may outgrow the text before a tree
	// is read from nothing, with a new one.
	private static final int SYMBOLS_SLACK = 1 << 16;
	// Up to how many tokens a piece is parsed again at every place
	// where an item may end.
	private static final int PATIENCE = 512;
	// After how many more compiled tokens a piece is parsed even where
	// no item seems to end.
	private static final int STRIDE = 1024;
	// The most compiled tokens of a value and of a call that are read
	// as an expression, so that reading one costs little however long
	// it is. Completion types only the arguments of a call before the
	// caret, so the rest of a call costs only its reading.
	private static final int LONGEST_VALUE = 400;
	private static final int LONGEST_CALL = 2000;

	final String text;
	final Symbols symbols;
	final Piece[] pieces;
	/** Where each piece starts in the text, and the text's length last. */
	final int[] starts;
	/** How many pieces were taken over from the tree before. */
	final int reused;
	/** Conditionals that are still open at the end of the text. */
	final int openConditionals;
	// What must be left of the budget for the pieces from each on to
	// be read as they are: more than there is if one had too little.
	// And what was left of it for each.
	private final int[] needs;
	private final int[] left;
	// What its names mean, read when first asked for.
	private Meanings means;

	private ShaderTree(String text, Symbols symbols, List<Piece> pieces,
			int reused, int openConditionals) {
		this.text = text;
		this.symbols = symbols;
		this.pieces = pieces.toArray(new Piece[0]);
		this.reused = reused;
		this.openConditionals = openConditionals;
		starts = new int[this.pieces.length + 1];
		for (int i = 0; i < this.pieces.length; ++i) {
			starts[i + 1] = starts[i] + this.pieces[i].length;
		}
		needs = new int[this.pieces.length + 1];
		for (int i = this.pieces.length; i-- > 0; ) {
			Piece piece = this.pieces[i];
			needs[i] = Math.min(Preprocessor.BUDGET + 1, Math.max(piece.needs,
					needs[i + 1] + piece.cost));
		}
		left = new int[this.pieces.length + 1];
		left[0] = Preprocessor.BUDGET;
		for (int i = 0; i < this.pieces.length; ++i) {
			left[i + 1] = left[i] - this.pieces[i].cost;
		}
	}

	/**
	 * Where compiled token i of piece k is written: the piece and the
	 * raw token in it. A token out of a macro's text is written in the
	 * #define line that is in force where the macro is invoked. That
	 * is looked up, not kept: a piece that is taken over was read
	 * with the line of an earlier tree, which may stand elsewhere now.
	 */
	static int[] written(Piece[] pieces, int k, int i) {
		CompiledTokens tokens = pieces[k].tokens;
		int raw = tokens.raw[i];
		int[] text = raw >= 0 ? null : text(pieces, tokens.macro[-1 - raw],
				tokens.bodyIndex[-1 - raw], k, tokens.via[i]);
		return text != null ? text : new int[]{k, raw >= 0 ? raw
				: tokens.via[i], 0};
	}

	/**
	 * Where token index of the text of macro name is written before raw
	 * token before of piece k: the piece, the raw token and 1 if that is
	 * a guess, as {@link #inForce} has it; null if no #define is in force.
	 */
	private static int[] text(Piece[] pieces, int name, int index, int k,
			int before) {
		int[] line = inForce(pieces, name, k, before);
		return line == null ? null : new int[]{line[0],
				pieces[line[0]].definitions[line[1]].bodyAt() + index, line[2]};
	}

	/**
	 * The #define line that gives a name its text before raw token
	 * before of piece k: the piece, which of its definitions, and 1 if
	 * that the line is in force there is a guess. Null if the name is
	 * no macro there. It is what the directives had set up when the
	 * token was read: every #define and #undef line before it, in order.
	 */
	private static int[] inForce(Piece[] pieces, int name, int k, int before) {
		int guess = 0;
		for (int j = k; j >= 0; --j, before = Integer.MAX_VALUE) {
			Macro[] definitions = pieces[j].definitions;
			for (int d = definitions.length; d-- > 0; ) {
				Macro macro = definitions[d];
				if (macro.name() != name || macro.nameAt() >= before) {
					continue;
				} else if (!macro.isDefined()) {
					return null;
				}
				guess |= macro.guess() ? 1 : 0;
				if (macro.bodyAt() >= 0) {
					return new int[]{j, d, guess};
				}
				// A guess has the text of the line before it.
			}
		}
		return null;
	}

	/**
	 * What a name means at one of the places where it is compiled: for
	 * DECLARED, the declaration from start to end of the text; for
	 * MACRO, the name of its #define. guess says whether it stands in a
	 * conditional that could not be decided, so that a driver may
	 * compile something else there, or a macro on the way was left as
	 * written for the budget. For DECLARED, orLanguage says whether it
	 * is a call that means this function of the shader or the one of
	 * the language that has its name, and global whether it is a
	 * variable outside every function.
	 */
	public record Meaning(Kind kind, int start, int end, boolean guess,
			boolean orLanguage, boolean global) {
		public enum Kind {
			/** A declaration, from start to end of the text. */
			DECLARED,
			/** A macro; its #define names it from start to end. */
			MACRO,
			/** A name the language itself has. */
			LANGUAGE,
			/** Nothing before the place declares it. */
			NOT_DECLARED,
			/** A member of a value whose type the text does not say. */
			UNKNOWN_TYPE,
			/** It stands in an ERROR node. */
			NOT_READ,
			/** Its scope declares it twice, which no valid text does. */
			DECLARED_TWICE,
			/** It stands where nothing is compiled. */
			NOT_COMPILED
		}

		Meaning(Kind kind, int start, int end, boolean guess) {
			this(kind, start, end, guess, false, false);
		}
	}

	/**
	 * Whether the text has an ERROR or MISSING node or a directive
	 * that was not read as written: then "not declared" may only mean
	 * that the declaration was not read. A condition only the driver
	 * decides, or a macro it may change, is no error: the uses it
	 * reaches are marked a guess.
	 */
	public boolean isBroken() {
		for (Piece piece : pieces) {
			if (piece.errors + piece.missing > 0) {
				return true;
			}
		}
		return notReadAsWritten();
	}

	// Whether a directive was not read as written.
	private boolean notReadAsWritten() {
		for (Piece piece : pieces) {
			for (int i = 1; i < piece.doubts.length; i += 2) {
				int why = piece.doubts[i];
				if (why != Preprocessor.UNDECIDED_CONDITION &&
						why != Preprocessor.GUESSED_MACRO) {
					return true;
				}
			}
		}
		return openConditionals > 0;
	}

	// Whether anything was read in doubt: a directive not read as
	// written, a macro the driver may change, the limit of depth, a
	// condition the driver decides but for a choice of precision, a
	// #line that is compiled or may be, which renumbers the lines, or
	// a version above GLSL ES 3.00, whose words the parser does not know.
	private boolean readInDoubt() {
		for (Piece piece : pieces) {
			// Every piece: an arm may go on in a later piece than its #if.
			if (piece.deep > 0 || !choosesPrecision(piece.raw) ||
					numbersLines(piece.raw) || piece.versionAfter > 300) {
				return true;
			}
			for (int i = 1; i < piece.doubts.length; i += 2) {
				if (piece.doubts[i] != Preprocessor.UNDECIDED_CONDITION) {
					return true;
				}
			}
		}
		return openConditionals > 0;
	}

	private static boolean numbersLines(RawTokens raw) {
		for (int i = 1; i < raw.size; ++i) {
			if (raw.symbol[i] == Words.LINE && raw.symbol[i - 1] == Words.HASH &&
					raw.is(i - 1, RawTokens.LINE_START) &&
					raw.is(i - 1, RawTokens.DIRECTIVE) &&
					(!raw.is(i, RawTokens.OFF) || raw.is(i, RawTokens.UNDECIDED))) {
				return true;
			}
		}
		return false;
	}

	// Whether what the driver decides is only a default precision, as
	// "#ifdef GL_FRAGMENT_PRECISION_HIGH" of the template: before any
	// code of the piece, so where an item starts, its arms hold whole
	// precision statements and no directive but conditionals. The text
	// reads the same with either arm.
	private static boolean choosesPrecision(RawTokens raw) {
		int k = 0;
		boolean code = false;
		for (int i = 0; i < raw.size; ++i) {
			int s = raw.symbol[i];
			boolean bad;
			if (!raw.is(i, RawTokens.UNDECIDED)) {
				code |= !raw.is(i, RawTokens.DIRECTIVE) &&
						!raw.is(i, RawTokens.OFF);
				continue;
			} else if (raw.is(i, RawTokens.DIRECTIVE)) {
				bad = k > 0 || (i > 0 && raw.is(i - 1, RawTokens.LINE_START) &&
						s != Words.IF && s != Words.IFDEF && s != Words.IFNDEF &&
						s != Words.ELIF && s != Words.ELSE && s != Words.ENDIF);
			} else {
				bad = code || (k == 0 && s != Words.PRECISION) ||
						(k == 1 && s != Words.LOWP && s != Words.MEDIUMP &&
								s != Words.HIGHP) ||
						(k == 3 && s != Words.SEMICOLON);
				k = (k + 1) % 4;
			}
			if (bad) {
				return false;
			}
		}
		return k == 0;
	}

	/**
	 * Whether the text defines a function main, with a body, where it
	 * is compiled; or an arm that only a driver decides may declare
	 * main: whether it is compiled, the driver says.
	 */
	public boolean definesMain() {
		for (Piece piece : pieces) {
			CompiledTokens tokens = piece.tokens;
			Names names = piece.names;
			for (int s = 0; s < names.size; ++s) {
				if (names.step[s] != Names.FUNCTION ||
						tokens.symbol[names.a[s]] != Words.MAIN) {
					continue;
				}
				// Behind its parameters: a "(" follows its name.
				int q = names.a[s] + 2;
				for (int level = 1; q < tokens.size && level > 0; ++q) {
					level += tokens.symbol[q] == Words.LEFT_PAREN ? 1
							: tokens.symbol[q] == Words.RIGHT_PAREN ? -1 : 0;
				}
				if (q < tokens.size && tokens.symbol[q] == Words.LEFT_BRACE) {
					return true;
				}
			}
			for (int i = 1; i < piece.maybe.length; i += 2) {
				if (piece.maybe[i] == Words.MAIN || piece.maybe[i] == ~Words.MAIN) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * What GLSL allows where a name is compiled ({@link #placeOf}),
	 * from the least it asks for to the most.
	 */
	public enum Place {
		/** It is written, and only in arms that are surely off. */
		NOT_COMPILED,
		/** Any value, as a uniform's. */
		FREE,
		/** A constant expression, at one place at least. */
		CONSTANT
	}

	/**
	 * What GLSL allows where the name is compiled: a constant where it
	 * stands in a CONSTANT node ({@link Nodes#CONSTANT}). A name in a
	 * macro's text is compiled wherever the macro is invoked. One that
	 * a directive reads, or that is in the text of one of the macros
	 * readAsText, which are read as text before anything is compiled,
	 * is constant too.
	 */
	public Place placeOf(String name, Set<String> readAsText) {
		int symbol = symbols.of(name, 0, name.length());
		boolean on = false;
		boolean off = false;
		boolean compiled = false;
		for (Piece piece : pieces) {
			RawTokens raw = piece.raw;
			// The directive of the line, as raw token r is read, and the
			// name it defines.
			int directive = -1;
			String defines = null;
			for (int r = 0; r < raw.size; ++r) {
				if (raw.is(r, RawTokens.LINE_START)) {
					boolean hash = raw.symbol[r] == Words.HASH && r + 2 < raw.size;
					directive = hash ? raw.symbol[r + 1] : -1;
					defines = hash ? symbols.name(raw.symbol[r + 2]) : null;
				}
				if (raw.symbol[r] != symbol) {
					continue;
				} else if (raw.is(r, RawTokens.OFF) &&
						!raw.is(r, RawTokens.UNDECIDED)) {
					off = true;
					continue;
				}
				on = true;
				if (raw.is(r, RawTokens.DIRECTIVE) && (directive != Words.DEFINE ||
						readAsText.contains(defines))) {
					return Place.CONSTANT;
				}
			}
			Nodes nodes = piece.nodes;
			for (int i = 0; i < piece.tokens.size; ++i) {
				compiled |= piece.tokens.symbol[i] == symbol;
				for (int j = 0; j < nodes.size && piece.tokens.symbol[i] == symbol; ++j) {
					if (nodes.kind[j] == Nodes.CONSTANT && nodes.first[j] <= i &&
							i < nodes.end[j]) {
						return Place.CONSTANT;
					}
				}
			}
		}
		return off && !on && !compiled ? Place.NOT_COMPILED : Place.FREE;
	}

	/**
	 * Return the lines of the text, from 0, that are surely not
	 * compiled: in a branch that is off and in no conditional that
	 * could not be decided. A line without a token is told by the
	 * token after it, which owns the gap before it. From a broken
	 * directive on, as an #endif that closes nothing, none is: a
	 * compiler refuses it. As the directives, it reads the text in
	 * order: what a line is depends only on the text up to it.
	 */
	public BitSet offLines() {
		BitSet off = new BitSet();
		int line = 0;
		// Where the first line that is not told yet starts.
		int next = 0;
		for (int k = 0; k < pieces.length; ++k) {
			RawTokens raw = pieces[k].raw;
			int broken = Integer.MAX_VALUE;
			for (int i = 0; i < pieces[k].doubts.length; i += 2) {
				if (pieces[k].doubts[i + 1] == Preprocessor.BROKEN_DIRECTIVE) {
					broken = Math.min(broken, pieces[k].doubts[i]);
				}
			}
			for (int t = 0; t < raw.size; ++t) {
				int start = starts[k] + raw.start[t];
				if (t >= broken) {
					return off;
				}
				while (next <= start) {
					int end = text.indexOf('\n', next);
					// A line the token is on, else one in its gap, which
					// ends the code before a directive line.
					boolean on = end < 0 || start <= end;
					off.set(line++, on || !raw.is(t, RawTokens.DIRECTIVE)
							? raw.is(t, RawTokens.OFF) &&
									!raw.is(t, RawTokens.UNDECIDED)
							: raw.is(t, RawTokens.OFF_BEFORE));
					next = end < 0 ? Integer.MAX_VALUE : end + 1;
				}
			}
		}
		return off;
	}

	/**
	 * Where the first ERROR or MISSING node stands in the text: the
	 * first token an ERROR node skips, from its start to its end, or,
	 * for a MISSING node, the empty range right behind the token before
	 * it. Null for none, for a token that comes through a macro, in a
	 * text with a directive that was not read as written, which a
	 * compiler may refuse first, with a condition or a macro the driver
	 * decides, which may make it read other tokens, where the parser
	 * reached its limit of depth, which valid text may, in one that
	 * compiles a #line, which renumbers the lines it reports, and in
	 * one of GLSL ES 3.10 or later, which the parser does not read.
	 */
	public int[] firstError() {
		return first(true);
	}

	/**
	 * The token a ';' is missing behind, from its start to its end, if
	 * the first node is a MISSING ';', which the parser writes only
	 * where it is sure that the ';' is missing there (Parser.end); null
	 * otherwise. As {@link #firstError}, but whatever the directives, as
	 * a compile with the ';' put in decides; and null behind a token a
	 * backslash goes on in, which is not written as it is compiled, and
	 * in GLSL ES 3.10 and later, which the parser does not read.
	 */
	public int[] missingSemicolon() {
		return first(false);
	}

	// The first ERROR, MISSING or MISSING ';' node, as firstError says
	// if strict, and as missingSemicolon says if not.
	private int[] first(boolean strict) {
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			Nodes nodes = piece.nodes;
			// Of an ERROR and a MISSING node at one place, the token the
			// ERROR skips is what does not fit, and a ';' is not what is
			// missing if another token is.
			int first = Integer.MAX_VALUE;
			for (int i = 0; i < nodes.size; ++i) {
				int kind = nodes.kind[i] - Nodes.ERROR;
				first = kind < 0 || kind > 2 ? first : Math.min(first, nodes.first[i] * 4 + kind);
			}
			if (first == Integer.MAX_VALUE) {
				continue;
			}
			int token = (first >> 2) - ((first & 3) > 0 ? 1 : 0);
			int r = token < 0 || token >= piece.tokens.size ||
					piece.tokens.via[token] >= 0 ? -1 : piece.tokens.raw[token];
			if (r < 0 || (strict ? readInDoubt() : (first & 3) != 2 || piece.versionAfter > 300)) {
				return null;
			}
			int start = starts[k] + piece.raw.start[r];
			int end = starts[k] + piece.raw.end[r];
			return strict ? new int[]{(first & 3) > 0 ? end : start, end}
					: text.substring(start, end).indexOf('\\') < 0 ? new int[]{start, end} : null;
		}
		return null;
	}

	/**
	 * What the name that is written at offset means: once for every
	 * place where it is compiled, since a name in a macro's text is
	 * compiled wherever the macro is invoked, and once for every time
	 * the directives used it as a macro or as a name of the language.
	 * A call that several heads of a function fit means each of them.
	 * Empty if no name is written there.
	 *
	 * The answers come from what the reading wrote down and from
	 * nothing else: the compiled tokens, the uses of names
	 * ({@link Preprocessor#uses}) and the #define and #undef lines. A
	 * name none of them has is not compiled.
	 */
	public List<Meaning> meanings(int offset) {
		List<Meaning> meanings = new ArrayList<>();
		int k = Math.max(0, pieceAt(offset));
		Piece piece = pieces[k];
		RawTokens raw = piece.raw;
		int r = tokenAt(raw, offset - starts[k]);
		if (r > 0 && !isName(raw, r) && raw.end[r - 1] == offset - starts[k]) {
			// Right behind a name, before what follows it.
			--r;
		}
		if (r < 0 || !isName(raw, r)) {
			return meanings;
		}
		// Whether the place itself stands in a conditional that could
		// not be decided. That is not what a use of it is: a condition
		// reads its names before it is decided or not.
		boolean guess = raw.is(r, RawTokens.UNDECIDED);
		// The macro whose text it is in.
		Macro in = null;
		for (int d = 0; d < piece.definitions.length &&
				!raw.is(r, RawTokens.OFF); ++d) {
			Macro macro = piece.definitions[d];
			if (macro.nameAt() == r) {
				// The name of a #define line is the macro; that of an
				// #undef line, the macro it ends.
				meanings.add(macro(macro.bodyAt() >= 0 ? new int[]{k, d, 0}
						: inForce(pieces, macro.name(), k, r), guess));
				return meanings;
			} else if (macro.bodyAt() >= 0 && r >= macro.bodyAt() &&
					r < macro.bodyAt() + macro.body().length) {
				in = macro;
			}
		}
		// What is written there is read in this piece; or, in the text
		// of a macro, up to the line that ends or replaces the macro.
		int where = in == null ? r : -1 - in.name();
		int index = in == null ? 0 : r - in.bodyAt();
		int last = k;
		int lastAt = Integer.MAX_VALUE;
		boolean guessed = in != null && in.guess();
		// Whether what ends the text is only a guess.
		boolean ends = false;
		if (in != null) {
			last = pieces.length - 1;
			search:
			for (int j = k; j < pieces.length; ++j) {
				for (Macro macro : pieces[j].definitions) {
					if (macro.name() == in.name() && (j > k || macro.nameAt() > in.nameAt()) &&
							(macro.bodyAt() >= 0 || !macro.isDefined())) {
						last = j;
						lastAt = macro.nameAt();
						ends = macro.guess();
						break search;
					}
				}
			}
		}
		for (int j = k; j <= last; ++j) {
			Piece read = pieces[j];
			int from = in != null && j == k ? in.nameAt() : -1;
			int to = j == last ? lastAt : Integer.MAX_VALUE;
			CompiledTokens tokens = read.tokens;
			for (int i = 0; i < tokens.size; ++i) {
				int t = tokens.raw[i];
				int at = tokens.via[i] >= 0 ? tokens.via[i] : t;
				if (at > from && at < to && (t >= 0 ? t == where : in != null &&
						tokens.macro[-1 - t] == in.name() &&
						tokens.bodyIndex[-1 - t] == index)) {
					compiled(j, i, guessed || read.raw.is(at, RawTokens.UNDECIDED) ||
							doubted(read, at), meanings);
				}
			}
			for (int i = 0; i < read.uses.length; i += 4) {
				int at = read.uses[i];
				int as = read.uses[i + 3];
				if (at <= from || at >= to || read.uses[i + 1] != where ||
						read.uses[i + 2] != index) {
					continue;
				}
				boolean used = guessed || (as & Preprocessor.GUESS) != 0;
				meanings.add((as & Preprocessor.MACRO) != 0
						? macro(inForce(pieces, in == null ? raw.symbol[r]
								: in.body()[index], j, at), used)
						: new Meaning((as & Preprocessor.LANGUAGE) != 0
								? Meaning.Kind.LANGUAGE
								: Meaning.Kind.NOT_DECLARED, 0, 0, used));
			}
		}
		if (meanings.isEmpty()) {
			// Nothing a compiler sees: a branch that is off, the text of
			// a macro nothing invokes, an argument its macro leaves out.
			meanings.add(new Meaning(Meaning.Kind.NOT_COMPILED, 0, 0,
					guess || ends));
		}
		return meanings;
	}

	/**
	 * A name written in the text, from start to end, and what it means
	 * there; null for a word of a directive that reads no names, as
	 * #extension. A name that goes on behind a line continuation is
	 * written from its first character to its last.
	 */
	public record Reference(int start, int end, Meaning meaning) {
	}

	/**
	 * Every place the name word is written, with what it means there as
	 * {@link #meanings} says it, in one pass over the reading: once for
	 * every place where it is compiled (a name in a macro's text where
	 * the macro is invoked), every time the directives used it, and for
	 * its #define and #undef lines; and once, as not compiled, for each
	 * other place it is written.
	 */
	public List<Reference> references(String word) {
		int symbol = symbols.of(word, 0, word.length());
		List<Reference> found = new ArrayList<>();
		BitSet[] told = new BitSet[pieces.length];
		for (int k = 0; k < pieces.length; ++k) {
			told[k] = new BitSet();
		}
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			for (int i = 0; i < piece.tokens.size; ++i) {
				if (piece.tokens.symbol[i] != symbol) {
					continue;
				}
				int at = piece.tokens.via[i] >= 0 ? piece.tokens.via[i]
						: piece.tokens.raw[i];
				int[] written = written(pieces, k, i);
				List<Meaning> meanings = new ArrayList<>();
				compiled(k, i, written[2] != 0 || doubted(piece, at) ||
						piece.raw.is(at, RawTokens.UNDECIDED), meanings);
				refer(written, meanings, told, found);
			}
			for (int i = 0; i < piece.uses.length; i += 4) {
				int at = piece.uses[i];
				int as = piece.uses[i + 3];
				int[] written = piece.uses[i + 1] >= 0
						? new int[]{k, piece.uses[i + 1], 0}
						: text(pieces, -1 - piece.uses[i + 1], piece.uses[i + 2], k, at);
				if (written == null ||
						pieces[written[0]].raw.symbol[written[1]] != symbol) {
					continue;
				}
				boolean used = (as & Preprocessor.GUESS) != 0 || written[2] != 0;
				refer(written, List.of((as & Preprocessor.MACRO) != 0
						? macro(inForce(pieces, symbol, k, at), used)
						: new Meaning((as & Preprocessor.LANGUAGE) != 0
								? Meaning.Kind.LANGUAGE
								: Meaning.Kind.NOT_DECLARED, 0, 0, used)),
						told, found);
			}
		}
		for (int k = 0; k < pieces.length; ++k) {
			RawTokens raw = pieces[k].raw;
			// The directive of the line, as raw token r is read.
			int directive = -1;
			for (int r = 0; r < raw.size; ++r) {
				directive = !raw.is(r, RawTokens.LINE_START) ? directive
						: raw.symbol[r] == Words.HASH && r + 1 < raw.size
						? raw.symbol[r + 1] : -1;
				if (raw.symbol[r] != symbol || !isName(raw, r) || told[k].get(r)) {
					continue;
				}
				// A #define or #undef line's name, or the text of a
				// macro that is compiled nowhere it is invoked; or a
				// name of a condition or a #line not read.
				boolean macro = directive == Words.IF ||
						directive == Words.ELIF || directive == Words.IFDEF ||
						directive == Words.IFNDEF || directive == Words.LINE;
				for (Macro m : pieces[k].definitions) {
					macro |= m.nameAt() == r || (m.bodyAt() >= 0 &&
							r >= m.bodyAt() && r < m.bodyAt() + m.body().length);
				}
				refer(new int[]{k, r}, macro || !raw.is(r, RawTokens.DIRECTIVE) ||
						raw.is(r, RawTokens.OFF) ? meanings(starts[k] + raw.start[r])
						: Collections.singletonList(null), told, found);
			}
		}
		return found;
	}

	// Adds what the name written at raw token written[1] of piece
	// written[0] means, and marks it told.
	private void refer(int[] written, List<Meaning> meanings, BitSet[] told,
			List<Reference> found) {
		told[written[0]].set(written[1]);
		RawTokens raw = pieces[written[0]].raw;
		int start = starts[written[0]];
		for (Meaning meaning : meanings) {
			found.add(new Reference(start + raw.start[written[1]],
					start + raw.end[written[1]], meaning));
		}
	}

	// Whether a token compiled at raw token at of piece may be other
	// for a driver: a macro there is only a guess, or it was left as
	// written for the budget.
	private static boolean doubted(Piece piece, int at) {
		for (int i = 0; i < piece.doubts.length; i += 2) {
			if (piece.doubts[i] == at &&
					(piece.doubts[i + 1] == Preprocessor.GUESSED_MACRO ||
							piece.doubts[i + 1] == Preprocessor.TOO_LARGE)) {
				return true;
			}
		}
		return false;
	}

	// Adds what compiled token i of piece j means.
	private void compiled(int j, int i, boolean guess, List<Meaning> meanings) {
		if (means == null) {
			means = Meanings.of(Arrays.asList(pieces));
		}
		Meanings.Declared d = means.declared[j][i];
		guess |= means.guess[j] != null && means.guess[j][i];
		if (d != null && d.heads != null) {
			for (Meanings.Declared head : d.heads) {
				meanings.add(declared(head.definition != null
						? head.definition : head, guess, d.orLanguage));
			}
			return;
		} else if (d != null && d.definition != null) {
			// A prototype, its own name as a call of it, means the
			// definition the text has for it, also one that comes later:
			// the two are one function.
			d = d.definition;
		}
		meanings.add(d == null || d == Meanings.LANGUAGE
				? new Meaning(Meaning.Kind.LANGUAGE, 0, 0, guess)
				: d == Meanings.UNDECLARED
				? new Meaning(Meaning.Kind.NOT_DECLARED, 0, 0, guess)
				: d == Meanings.UNREAD
				? new Meaning(Meaning.Kind.NOT_READ, 0, 0, guess)
				: d == Meanings.REDECLARED
				? new Meaning(Meaning.Kind.DECLARED_TWICE, 0, 0, guess)
				: d.piece == null
				? new Meaning(Meaning.Kind.UNKNOWN_TYPE, 0, 0, guess)
				: declared(d, guess, false));
	}

	private Meaning declared(Meanings.Declared d, boolean guess,
			boolean orLanguage) {
		// Its name may be written in a macro's text.
		int[] written = written(pieces, d.at, d.token);
		int at = written[0];
		int raw = written[1];
		return new Meaning(Meaning.Kind.DECLARED,
				starts[at] + pieces[at].raw.start[raw],
				starts[at] + pieces[at].raw.end[raw], guess ||
				pieces[at].raw.is(raw, RawTokens.UNDECIDED), orLanguage, d.global);
	}

	// The macro of a #define line, as {@link #inForce} gives it.
	private Meaning macro(int[] line, boolean guess) {
		if (line == null) {
			return new Meaning(Meaning.Kind.NOT_COMPILED, 0, 0, guess);
		}
		// A #define like the one in force goes on with its macro.
		for (int[] was; (was = inForce(pieces, name(line).name(), line[0],
				name(line).nameAt())) != null && name(was).expandsAs(name(line)); ) {
			line = new int[]{was[0], was[1], line[2] | was[2]};
		}
		RawTokens raw = pieces[line[0]].raw;
		int name = pieces[line[0]].definitions[line[1]].nameAt();
		return new Meaning(Meaning.Kind.MACRO, starts[line[0]] + raw.start[name],
				starts[line[0]] + raw.end[name], guess || line[2] != 0);
	}

	private Macro name(int[] line) {
		return pieces[line[0]].definitions[line[1]];
	}

	private static boolean isName(RawTokens raw, int r) {
		return raw.kind[r] == RawTokens.NAME ||
				raw.kind[r] == RawTokens.GLUED_NAME;
	}

	// The piece that has the character at offset; the last for the end.
	private int pieceAt(int offset) {
		int k = Arrays.binarySearch(starts, 0, pieces.length, offset);
		return k >= 0 ? k : -k - 2;
	}

	// The token of raw that has the character at offset, or that ends
	// there; -1 for none.
	private static int tokenAt(RawTokens raw, int offset) {
		int i = Arrays.binarySearch(raw.start, 0, raw.size, offset);
		i = i >= 0 ? i : -i - 2;
		return i >= 0 && offset <= raw.end[i] ? i : -1;
	}

	/**
	 * The names of structs and blocks, and the names that stand where a
	 * type stands which the text neither declares nor uses as a value:
	 * in a line being typed, "color" above "x = 2.0;" stands where a
	 * type stands, but the variable color is no type.
	 */
	public Set<String> typeNames() {
		Set<String> types = new HashSet<>();
		Set<String> structs = new HashSet<>();
		Set<String> values = new HashSet<>();
		for (Piece piece : pieces) {
			Names names = piece.names;
			for (int i = 0; i < names.size; ++i) {
				byte step = names.step[i];
				Set<String> to = step == Names.TYPE ? types
						: step == Names.STRUCT || step == Names.BLOCK ? structs
						: step == Names.VARIABLE || step == Names.FUNCTION ||
								step == Names.VALUE ? values : null;
				if (to != null && names.a[i] >= 0) {
					to.add(piece.spelling(names.a[i]));
				}
			}
		}
		types.removeAll(values);
		types.addAll(structs);
		return types;
	}

	/**
	 * The macros whose text is one name, with that name, as the #define
	 * and #undef lines that are compiled leave them.
	 */
	public Map<String, String> oneWordMacros() {
		Map<String, String> macros = new HashMap<>();
		for (Piece piece : pieces) {
			for (Macro macro : piece.definitions) {
				String name = symbols.name(macro.name());
				if (macro.body() != null && macro.body().length == 1 &&
						macro.kinds()[0] == RawTokens.NAME) {
					macros.put(name, symbols.name(macro.body()[0]));
				} else {
					macros.remove(name);
				}
			}
		}
		return macros;
	}

	/** Is told the names a text declares, see {@link #declarations}. */
	public interface Declarations {
		/**
		 * The compiler sees name from offset from up to offset to of
		 * the text; function says whether it names a function. at is
		 * where its name is written, as a {@link Meaning} has it; -1 for
		 * a macro ({@link #defined}), a field of a block without an
		 * instance ({@link #field}) and what an arm a driver may compile
		 * declares. type is the type of a variable or what a
		 * function returns, as its word and the brackets of an array
		 * behind it or behind the name ("vec3[2]"); null for a macro, a
		 * struct, or a struct without a name as the type.
		 */
		void declare(String name, int at, int from, int to,
				boolean function, String type);

		/**
		 * The head of the function told last has count parameters;
		 * those with a name were told as its variables before.
		 */
		default void parameters(int count) {
		}

		/**
		 * The struct or the block named struct has a field name of
		 * type, written at at, in their order; a struct is told before
		 * its fields. struct is null for a struct without a name.
		 */
		default void field(String struct, String name, int at,
				String type) {
		}

		/**
		 * Where the variable, function, struct or field told last is
		 * written: from start to end its declarator, its parameter,
		 * the head of a function up to its body or the type of a
		 * struct; from from to to the declaration, field, parameter or
		 * function that holds it, which the white space and comments
		 * from gap on stand before.
		 */
		default void written(int gap, int from, int start, int end, int to) {
		}

		/**
		 * A #define line that is compiled, written from from to to
		 * behind the white space and comments from gap on, defines
		 * name, written at at. Where the names of its parameters are
		 * written, in their order, stands in parameters; -1 for a token
		 * of their list that is not a name.
		 */
		default void defined(String name, int at, int gap, int from, int to,
				int[] parameters) {
		}

		/**
		 * An #include line that may be compiled names the file whose
		 * path, in quotes, is written from start to end.
		 */
		default void included(int start, int end) {
		}
	}

	/**
	 * Tells out every name the text declares and where the compiler
	 * sees it: from where the steps the parser wrote, walked in order
	 * as {@link Meanings} does, have read the declaration and every
	 * name before it, to the end of the scope that holds it. So a
	 * variable is seen behind its initializer, and a macro from its
	 * name in the #define line to an #undef line. What an arm that is
	 * off declares is not read, so it is not told; but every name of
	 * an arm a driver may compile is ({@link Preprocessor#maybe}).
	 */
	public void declarations(Declarations out) {
		Map<String, Integer> macros = new HashMap<>();
		Ints ends = new Ints();
		// The fields of the struct or block that is read: name, type.
		List<String> fields = new ArrayList<>();
		String owner = null;
		int read = 0;
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			int base = starts[k];
			for (Macro macro : piece.definitions) {
				String name = piece.symbols.name(macro.name());
				Integer from = macros.get(name);
				int at = base + piece.raw.end[macro.nameAt()];
				// An #undef that may not be compiled leaves it.
				if (from != null && (macro.isDefined() || !macro.guess())) {
					macros.remove(name);
					out.declare(name, -1, from, at, false, null);
				}
				if (macro.isDefined()) {
					macros.put(name, at);
				}
				if (macro.bodyAt() >= 0) {
					Ints parameters = new Ints();
					for (int r = macro.nameAt() + 1; r < macro.bodyAt(); ++r) {
						parameters.add(piece.raw.kind[r] == RawTokens.NAME ? base + piece.raw.start[r] : -1);
					}
					int hash = macro.nameAt() - 2;
					out.defined(name, base + piece.raw.start[macro.nameAt()], base + (hash > 0
							? piece.raw.end[hash - 1] : 0), base + piece.raw.start[hash], base +
							piece.raw.end[macro.bodyAt() + macro.body().length - 1], parameters.toArray());
				}
			}
			for (int r = 1; r < piece.raw.size; ++r) {
				if (piece.raw.kind[r] == RawTokens.STRING && piece.raw.symbol[r - 1] ==
						Words.INCLUDE && (!piece.raw.is(r, RawTokens.OFF) ||
						piece.raw.is(r, RawTokens.UNDECIDED))) {
					out.included(base + piece.raw.start[r], base + piece.raw.end[r]);
				}
			}
			Names steps = piece.names;
			// One step more than there are: the end of the piece.
			for (int i = 0, m = 0; i <= steps.size; ++i) {
				byte step = i < steps.size ? steps.step[i] : 0;
				int a = i < steps.size ? steps.a[i] : -1;
				int end = ends.size > 0 ? ends.at[ends.size - 1] : Integer.MAX_VALUE;
				// What an arm a driver may compile before the token of
				// the step may declare; with unmatched braces, for all
				// that follows (Preprocessor.maybe).
				int before = i == steps.size ? Integer.MAX_VALUE
						: step <= Names.CLOSE ? steps.b[i] : step == Names.END ||
						step == Names.EITHER || step == Names.PARAMETERS ? -1 : a;
				for (; m < piece.maybe.length && piece.maybe[m] <= before; m += 2) {
					int name = piece.maybe[m + 1], at = piece.maybe[m];
					if (Math.min(name, ~name) != Preprocessor.ANYTHING) {
						out.declare(symbols.name(Math.max(name, ~name)), -1,
								at > 0 ? base + end(piece, at - 1, false) : base,
								name < 0 ? Integer.MAX_VALUE : end, false, null);
					}
				}
				if (step == Names.OPEN) {
					int close = a > i ? steps.b[a] : -1;
					int next = close + 1;
					int[] symbol = piece.tokens.symbol;
					int version = piece.versionAfter;
					// A function or a block whose "}" is missing goes on
					// up to the end of the text, or to the end of the word
					// it ends at: one that only starts an item outside
					// functions, as "in" does while "int" is typed, or the
					// type of a function's head, as "r" in front of
					// "length(p)". An unbraced body ends at its ";".
					boolean missing = close >= 0 && symbol[close] != Words.RIGHT_BRACE &&
							(ends.size == 0 || steps.b[i] < close &&
									symbol[steps.b[i]] == Words.LEFT_BRACE) &&
							(next >= piece.tokens.size ? k == pieces.length - 1
									: (Words.cls(symbol[next], version) & Words.TOP) != 0 ||
									(next + 2 < piece.tokens.size &&
											(Words.cls(symbol[next], version) & ~Words.TYPE) == 0 &&
											Words.cls(symbol[next + 1], version) == 0 &&
											symbol[next + 2] == Words.LEFT_PAREN));
					ends.add(close < 0 || (missing && next == piece.tokens.size)
							? Integer.MAX_VALUE : base + end(piece, missing ? next : close, false));
				} else if (step == Names.CLOSE) {
					--ends.size;
				} else if (step == Names.STRUCT || step == Names.BLOCK) {
					fields.clear();
					owner = a < 0 ? null : piece.spelling(a);
				} else if (step == Names.PARAMETERS) {
					out.parameters(a);
				}
				// The fields of a block without an instance are variables.
				for (int f = 0; step == Names.END && steps.b[i] == 1 &&
						f < fields.size(); f += 2) {
					out.declare(fields.get(f), -1, read, end, false, fields.get(f + 1));
				}
				if (a < 0 || step <= Names.CLOSE || step == Names.END ||
						step == Names.EITHER || step == Names.PARAMETERS) {
					continue;
				}
				read = Math.max(read, base + end(piece, a, false));
				String name = piece.spelling(a);
				int[] w = written(pieces, k, a);
				int at = starts[w[0]] + pieces[w[0]].raw.start[w[1]];
				if (step == Names.FIELD) {
					Collections.addAll(fields, name, type(piece, i));
					out.field(owner, name, at, type(piece, i));
					written(out, piece, base, a);
				} else if (step == Names.VARIABLE || step == Names.STRUCT ||
						step == Names.FUNCTION) {
					boolean function = step == Names.FUNCTION;
					out.declare(name, at, read, function ? Integer.MAX_VALUE : end,
							function, step == Names.STRUCT ? null : type(piece, i));
					written(out, piece, base, a);
				}
			}
		}
		for (Map.Entry<String, Integer> macro : macros.entrySet()) {
			out.declare(macro.getKey(), -1, macro.getValue(),
					Integer.MAX_VALUE, false, null);
		}
	}

	// Tells out where the declaration whose name is compiled token a of
	// piece, which starts at base, is written (Declarations.written):
	// of the nodes that end behind it the innermost that holds its name,
	// up to a declarator, and the innermost that holds it whole, up to
	// a parameter; precision statements and qualifiers hold no name. A
	// function's body is the node before it.
	private static void written(Declarations out, Piece piece, int base, int a) {
		Nodes nodes = piece.nodes;
		int s = Arrays.binarySearch(nodes.end, 0, nodes.size, a + 1);
		for (s = s < 0 ? -1 - s : s; s > 0 && nodes.end[s - 1] > a; ) {
			--s;
		}
		s = holder(nodes, s, a, Nodes.DECLARATOR);
		int j = holder(nodes, s, a, Nodes.PARAMETER);
		if (j < nodes.size) {
			int r = tokenAt(piece.raw, end(piece, nodes.first[j], true));
			out.written(base + (r > 0 ? piece.raw.end[r - 1] : 0), base + piece.raw.start[r],
					base + end(piece, nodes.first[s], true), base + (nodes.kind[s] == Nodes.FUNCTION
					? end(piece, Math.min(nodes.first[s - 1], piece.tokens.size - 1), true)
					: end(piece, nodes.end[s] - 1, false)), base + end(piece, nodes.end[j] - 1, false));
		}
	}

	// The first node from j on of a kind up to most that starts at token
	// a or before it.
	private static int holder(Nodes nodes, int j, int a, int most) {
		while (j < nodes.size && (nodes.first[j] > a || nodes.kind[j] > most)) {
			++j;
		}
		return j;
	}

	// Where compiled token i ends in the text of its piece, or with
	// start where it starts; one out of a macro's text where the
	// macro's name does.
	private static int end(Piece piece, int i, boolean start) {
		int raw = piece.tokens.raw[i] >= 0 ? piece.tokens.raw[i]
				: piece.tokens.via[i];
		return raw < 0 ? 0 : start ? piece.raw.start[raw] : piece.raw.end[raw];
	}

	// The type of step i, which names the step of its type: the word of
	// the language, or the name of a struct, a block or a type; with
	// "[]" for an array. Null for a struct without a name.
	private static String type(Piece piece, int i) {
		int b = piece.names.b[i];
		int word = b >= 0 ? piece.names.a[b] : -2 - b;
		int name = piece.names.a[i] + 1;
		boolean array = piece.tokens.symbol[word + 1] == Words.LEFT_BRACKET || name <
				piece.tokens.size && piece.tokens.symbol[name] == Words.LEFT_BRACKET;
		return word < 0 ? null : piece.spelling(word) + (array ? "[]" : "");
	}

	/**
	 * An expression of the text as its nodes have it ({@link Nodes}),
	 * for a reader of types outside of the tree: its kind, its own
	 * tokens, where it is written from its first token to its last one,
	 * and the expressions it is made of, in their order. "a[i].xy" is a
	 * MEMBER of the tokens ".", "xy", made of an INDEX of "[", "]", made
	 * of the NAMEs "a" and "i".
	 */
	public record Expression(byte kind, List<String> tokens, int start,
			int end, List<Expression> parts) {
	}

	/**
	 * The value the compiler reads last before offset, or behind the "."
	 * it reads last there: the innermost expression whose last token is
	 * that one. Null where none is, a token goes on over offset, or what
	 * follows comes out of a macro's text, and where the value has more
	 * than 400 compiled tokens. The text of a macro whose invocation
	 * goes on over offset is neither before nor behind it.
	 */
	public Expression valueBefore(int offset) {
		return find(offset, false);
	}

	/**
	 * The call whose name starts at offset; null where none does or it
	 * has more than 2,000 compiled tokens.
	 */
	public Expression callAt(int offset) {
		return find(offset, true);
	}

	// See valueBefore and callAt. The ends of nodes never go down, as a
	// node is made where it ends.
	private Expression find(int offset, boolean call) {
		int k = Math.max(0, pieceAt(call ? offset : offset - 1));
		Piece piece = pieces[k];
		Nodes nodes = piece.nodes;
		int at = offset - starts[k];
		// The tokens of an invocation stand where its name does: from
		// the first that stands behind at on, none ends before it.
		int t = piece.tokens.size;
		for (int lo = 0; lo < t; ) {
			int mid = (lo + t) >>> 1, via = piece.tokens.via[mid];
			boolean behind = piece.raw.end[via >= 0 ? via : piece.tokens.raw[mid]] > at;
			lo = behind ? lo : mid + 1;
			t = behind ? mid : t;
		}
		for (--t; t >= 0 && (end(piece, t, false) > at || inText(piece, t, at)); --t) {
		}
		// A macro may put its arguments in another order: of the tokens
		// of its invocation that goes on over at, the one nearest before
		// at, or the name.
		for (int u = t, via = t < 0 ? -1 : piece.tokens.via[t]; u >= 0 &&
				piece.tokens.via[u] == via && around(piece, via, at); --u) {
			if (call ? end(piece, u, true) == at : end(piece, u, false) <= at &&
					end(piece, u, false) > end(piece, t, false) && !inText(piece, u, at)) {
				t = call ? u - 1 : u;
			}
		}
		// What follows a value in the compiled tokens is written at
		// offset or behind it, unless it is the "." read last. In an
		// invocation that goes on over at, it is the one written at at:
		// else the "." does not follow the value in what is compiled.
		int next = t >= 0 && piece.tokens.symbol[t] == Words.DOT ? t : t + 1;
		if (!call && (t < 0 || next > t && next < piece.tokens.size &&
				(piece.tokens.raw[next] < 0 || end(piece, next, true) < at) ||
				next > t && around(piece, piece.tokens.via[t], at) &&
				(next == piece.tokens.size || end(piece, next, true) > at))) {
			return null;
		}
		t = call ? t + 1 : next - 1;
		int j = Arrays.binarySearch(nodes.end, 0, nodes.size, t + 1);
		for (j = j < 0 ? -1 - j : j; j > 0 && nodes.end[j - 1] > t; ) {
			--j;
		}
		for (; t >= 0 && j < nodes.size && (call ? nodes.first[j] >= t
				: nodes.end[j] == t + 1); ++j) {
			if (call ? nodes.first[j] == t && nodes.kind[j] == Nodes.CALL &&
					end(piece, t, true) == at : nodes.first[j] <= t) {
				return nodes.end[j] - nodes.first[j] > (call ? LONGEST_CALL
						: LONGEST_VALUE) ? null : expression(k, new int[]{j});
			}
		}
		return null;
	}

	// Whether compiled token i of piece is out of the text of a macro
	// whose invocation goes on behind offset at of its text.
	private static boolean inText(Piece piece, int i, int at) {
		return piece.tokens.raw[i] < 0 && around(piece, piece.tokens.via[i], at);
	}

	// Whether the invocation of the macro whose name is raw token via
	// of piece goes on behind offset at of its text. The invocations
	// follow each other: their names and last tokens only go up, and
	// a last token that is a name is its own invocation's.
	private static boolean around(Piece piece, int via, int at) {
		int v = Arrays.binarySearch(piece.invocations, via);
		v -= v & 1;
		return v >= 0 && piece.raw.end[piece.invocations[v + 1]] > at;
	}

	// Node at[0] of piece k as an Expression; leaves at[0] at the node
	// before its own. The nodes of a part stand before it, and start
	// where it starts or behind.
	private Expression expression(int k, int[] at) {
		Piece piece = pieces[k];
		Nodes nodes = piece.nodes;
		int j = at[0]--;
		LinkedList<Expression> parts = new LinkedList<>();
		LinkedList<String> own = new LinkedList<>();
		for (int t = nodes.end[j]; ; ) {
			int c = at[0];
			boolean part = c >= 0 && nodes.first[c] >= nodes.first[j];
			while (t > (part ? nodes.end[c] : nodes.first[j])) {
				own.addFirst(piece.spelling(--t));
			}
			if (!part) {
				int start = starts[k] + end(piece, Math.min(nodes.first[j],
						piece.tokens.size - 1), true);
				return new Expression(nodes.kind[j], own, start, nodes.end[j] >
						nodes.first[j] ? starts[k] + end(piece, nodes.end[j] - 1,
						false) : start, parts);
			}
			parts.addFirst(expression(k, at));
			t = nodes.first[c];
		}
	}

	/** Reads a text. */
	public static ShaderTree read(CharSequence text) {
		return read(text.toString(), new Symbols(), null, 0, 0, 0);
	}

	/**
	 * The tree of the text this one's text has become: its characters
	 * from start to oldEnd are now those from start to newEnd of text.
	 * It is the tree {@link #read} gives of text.
	 */
	public ShaderTree edit(CharSequence text, int start, int oldEnd,
			int newEnd) {
		// A table of symbols never forgets a spelling; when it holds
		// far more than the text, start over with a new one.
		return symbols.characters() > 4 * text.length() + SYMBOLS_SLACK
				? read(text)
				: read(text.toString(), symbols, this, start, oldEnd, newEnd);
	}

	/**
	 * As {@link #edit(CharSequence, int, int, int)}, for a text of
	 * which only this is known: it is what this tree's text has become.
	 */
	public ShaderTree edit(CharSequence text) {
		String now = text.toString();
		int start = 0, oldEnd = this.text.length(), newEnd = now.length();
		while (start < Math.min(oldEnd, newEnd) && now.charAt(start) == this.text.charAt(start)) {
			++start;
		}
		while (oldEnd > start && newEnd > start &&
				now.charAt(newEnd - 1) == this.text.charAt(oldEnd - 1)) {
			--oldEnd;
			--newEnd;
		}
		return edit(now, start, oldEnd, newEnd);
	}

	private static ShaderTree read(String text, Symbols symbols,
			ShaderTree old, int start, int oldEnd, int newEnd) {
		int length = text.length();
		int delta = newEnd - oldEnd;
		List<Piece> pieces = new ArrayList<>();
		Environment env = new Environment();
		// What the directives of the old tree had set up at the place
		// in its text up to which its pieces were passed, and the names
		// of the macros that may differ between the two: every name
		// that is not among them is the same macro in both.
		Environment oldEnv = new Environment();
		Set<Integer> touched = new HashSet<>();
		int passed = 0;
		int reused = 0;
		int budget = Preprocessor.BUDGET;
		int at = 0;
		do {
			// Where this place was in the old text, if it is outside
			// what changed.
			int was = old == null ? -1 : at >= newEnd ? at - delta
					: at < start ? at : -1;
			Piece piece = null;
			if (was >= 0) {
				for (; passed < old.pieces.length && old.starts[passed] < was;
						++passed) {
					for (Macro macro : old.pieces[passed].definitions) {
						oldEnv.define(macro);
						touched.add(macro.name());
					}
				}
				if (passed < old.pieces.length && old.starts[passed] == was) {
					Piece candidate = old.pieces[passed];
					boolean unchanged = was >= oldEnd ||
							was + candidate.reach <= start;
					// A reading is a function of what is left of the
					// budget: with exactly as much as there was, the
					// pieces are what they were, also those that had
					// too little.
					boolean same = budget == old.left[passed];
					if (unchanged && candidate.first == (at == 0) &&
							candidate.versionBefore == env.version &&
							env.has(candidate.conditionalsBefore) &&
							env.included == (passed > 0 && old.pieces[passed - 1].included) &&
							(same || candidate.needs <= budget) &&
							sameMacros(env, oldEnv, touched)) {
						if (was >= oldEnd && (same || old.needs[passed] <= budget)) {
							// Behind what changed, and the directives
							// have set up what they had: from here on
							// the old tree is the tree.
							pieces.addAll(Arrays.asList(old.pieces).subList(
									passed, old.pieces.length));
							return new ShaderTree(text, symbols, pieces, reused +
									old.pieces.length - passed, old.openConditionals);
						}
						piece = candidate;
						oldEnv.pass(piece);
						++passed;
						++reused;
					}
				}
			}
			if (piece == null) {
				piece = readPiece(text, at, symbols, env, budget);
				for (Macro macro : piece.definitions) {
					touched.add(macro.name());
				}
			} else {
				env.pass(piece);
			}
			pieces.add(piece);
			budget -= piece.cost;
			at += piece.length;
		} while (at < length);
		return new ShaderTree(text, symbols, pieces, reused, env.open);
	}

	// Whether every macro that either reading has defined or undefined
	// since they last agreed is the same in both.
	private static boolean sameMacros(Environment env, Environment oldEnv,
			Set<Integer> touched) {
		for (Integer name : new ArrayList<>(touched)) {
			Macro now = env.known(name);
			Macro then = oldEnv.known(name);
			boolean same = now != null && now.isDefined()
					? now.expandsAs(then)
					: (then == null || !then.isDefined()) &&
							(now != null && now.guess()) ==
									(then != null && then.guess());
			if (!same) {
				return false;
			}
			touched.remove(name);
		}
		return true;
	}

	// Reads the piece that starts at a place: the items up to the first
	// place where the parser has read whole items and looked at
	// nothing behind what was compiled, or to the end of the text.
	private static Piece readPiece(String text, int at, Symbols symbols,
			Environment env, int budget) {
		int versionBefore = env.version;
		byte[] before = env.conditionals();
		RawTokens raw = new RawTokens();
		CompiledTokens tokens = new CompiledTokens();
		Lexer lexer = new Lexer(text, at, symbols, raw);
		Preprocessor preprocessor = new Preprocessor(lexer, raw, tokens, env,
				symbols);
		preprocessor.budget = budget;
		// Tokens are parsed where an item may end, and at the latest
		// every STRIDE tokens, since in a block whose brace is not
		// closed no item seems to end. Many tokens are parsed again
		// only when there are half as many more: so that the work
		// stays in proportion to the text.
		int enough = 0;
		while (true) {
			preprocessor.stopAt = Math.max(enough, tokens.size + STRIDE);
			boolean more = preprocessor.run();
			if (more && tokens.size < enough) {
				continue;
			}
			Nodes nodes = new Nodes();
			Names names = new Names();
			Parser parser = new Parser(tokens, env.version, nodes, names);
			parser.parse(tokens.size);
			// The last raw token of the piece.
			int last = raw.size - 1;
			if (more) {
				last = -1;
				for (int count = parser.settled; count > 0 && last < 0; --count) {
					last = lastRawToken(parser.items.at[count * 3 - 1], raw,
							tokens, preprocessor);
					if (last >= 0) {
						parser.keep(count);
					}
				}
				if (last < 0) {
					enough = tokens.size < PATIENCE ? 0
							: tokens.size + tokens.size / 2;
					continue;
				}
				tokens.truncate(parser.items.at[parser.items.size - 1]);
				raw.truncate(last + 1);
			}
			int length = more ? raw.end[last] : text.length() - at;
			return new Piece(symbols, raw, tokens, nodes, names, parser,
					preprocessor, length, more ? Math.max(length, lexer.reach())
					: length + 1, at == 0, versionBefore, before, env);
		}
	}

	// The raw token a piece ends with if it ends before compiled token
	// end, or -1 if it cannot end there: what stands behind must be
	// readable from there on as if nothing had been read of it.
	private static int lastRawToken(int end, RawTokens raw,
			CompiledTokens tokens, Preprocessor preprocessor) {
		int last;
		if (end == tokens.size) {
			last = preprocessor.read() - 1;
		} else if (tokens.via[end - 1] < 0 && tokens.raw[end - 1] >= 0) {
			last = tokens.raw[end - 1];
		} else {
			// It ends inside what a macro expands to.
			return -1;
		}
		// No directive behind it may have been run, and the lexer must
		// be able to start there: behind a ";" or "}", or before a gap.
		boolean closes = raw.symbol[last] == Words.SEMICOLON ||
				raw.symbol[last] == Words.RIGHT_BRACE;
		return preprocessor.directiveAt < end && (closes ||
				(last + 1 < raw.size && raw.is(last + 1, RawTokens.SPACED)))
				? last : -1;
	}
}
