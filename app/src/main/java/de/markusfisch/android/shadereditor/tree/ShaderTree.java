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
 * The syntax tree of one text: a reading that keeps every character,
 * recovers from errors and runs the directives. It never changes; an
 * edit gives another tree, which takes over the pieces it can
 * (LANGUAGE.md 9.4). A tree and the trees edited from it share one
 * table of symbols: one thread at a time.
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
	// How many compiled tokens a piece holds at least, where items end:
	// a piece costs some 700 bytes besides its tokens, so a file of
	// short items read one piece each takes ten times its tokens' heap.
	static final int MINIMUM = 64;
	// A text of more raw tokens gets no tree, so that a tree stays
	// under some 5 MB of heap: about 11,000 lines of code.
	static final int LARGEST = 100_000;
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
	final int openConditionals;
	// Its edits read with it too, so a tree read with none in a test
	// keeps today's cuts.
	final int minimum;
	// Whether the text had more than LARGEST raw tokens: the tree is
	// that of no text.
	private final boolean large;
	// What must be left of the budget for the pieces from each on to
	// be read as they are: more than there is if one had too little.
	// And what was left of it for each.
	private final int[] needs;
	private final int[] left;
	// What its names mean, read when first asked for.
	private Meanings means;
	// Read when first asked for, so that a text that did not change, which
	// keeps its tree, is not looked through again.
	private List<Unset> unset;
	private List<Unused> unused;

	private ShaderTree(String text, Symbols symbols, List<Piece> pieces,
			int reused, int openConditionals, int minimum, boolean large) {
		this.text = text;
		this.symbols = symbols;
		this.pieces = pieces.toArray(new Piece[0]);
		this.reused = reused;
		this.openConditionals = openConditionals;
		this.minimum = minimum;
		this.large = large;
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

	// Where compiled token i of piece k is written: the piece and the raw
	// token. A token out of a macro's text is in the #define in force at
	// the invocation, looked up and not kept: a piece taken over was read
	// with an earlier tree's line, which may stand elsewhere now.
	static int[] written(Piece[] pieces, int k, int i) {
		CompiledTokens tokens = pieces[k].tokens;
		int raw = tokens.raw[i];
		int[] text = raw >= 0 ? null : text(pieces, tokens.macro[-1 - raw],
				tokens.bodyIndex[-1 - raw], k, tokens.via[i]);
		return text != null ? text : new int[]{k, raw >= 0 ? raw
				: tokens.via[i], 0};
	}

	// Where token index of the text of macro name is written before raw
	// token before of piece k: piece, raw token and 1 for a guess, as
	// inForce has it; null if no #define is in force.
	private static int[] text(Piece[] pieces, int name, int index, int k,
			int before) {
		int[] line = inForce(pieces, name, k, before);
		return line == null ? null : new int[]{line[0],
				pieces[line[0]].definitions[line[1]].bodyAt() + index, line[2]};
	}

	// The #define line that gives a name its text before raw token before
	// of piece k: the piece, which of its definitions, and 1 if that is a
	// guess; null if the name is no macro there. It is every #define and
	// #undef line before the token, in order, as the directives had it.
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
	 * What a name means at one place where it is compiled (see Kind).
	 * guess: it stands in an undecided conditional, or a macro on the way
	 * was left as written for the budget. For DECLARED, orLanguage: a call
	 * that may mean the language's function of that name; global: a
	 * variable outside every function.
	 */
	public record Meaning(Kind kind, int start, int end, boolean guess,
			boolean orLanguage, boolean global) {
		public enum Kind {
			/** A declaration, from start to end of the text. */
			DECLARED,
			/** A macro; its #define names it from start to end. */
			MACRO,
			LANGUAGE,
			/** Nothing before the place declares it. */
			NOT_DECLARED,
			/** A member of a value whose type the text does not say. */
			UNKNOWN_TYPE,
			/** It stands in an ERROR node. */
			NOT_READ,
			/** Its scope declares it twice, which no valid text does. */
			DECLARED_TWICE,
			NOT_COMPILED
		}

		Meaning(Kind kind, int start, int end, boolean guess) {
			this(kind, start, end, guess, false, false);
		}
	}

	/**
	 * Whether "not declared" may only mean the declaration was not read:
	 * an ERROR or MISSING node, or a directive not read as written. What
	 * the driver decides is no error: the uses it reaches are guesses.
	 */
	public boolean isBroken() {
		for (Piece piece : pieces) {
			if (piece.errors + piece.missing > 0) {
				return true;
			}
		}
		return notReadAsWritten();
	}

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
	// a version above GLSL ES 3.10, whose words the parser does not know.
	private boolean readInDoubt() {
		for (Piece piece : pieces) {
			// Every piece: an arm may go on in a later piece than its #if.
			if (piece.deep > 0 || !choosesPrecision(piece.raw) ||
					numbersLines(piece.raw) || piece.versionAfter > 310) {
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
	 * Whether main is defined with a body where the text is compiled, or
	 * an arm only a driver decides may declare it (the driver says); or
	 * the text was too large to read, and the compiler says.
	 */
	public boolean definesMain() {
		return defines(Words.MAIN);
	}

	/** Likewise for mainImage, where Shadertoy's form starts. */
	public boolean definesMainImage() {
		return defines(Words.MAIN_IMAGE);
	}

	private boolean defines(int function) {
		if (large) {
			return true;
		}
		for (Piece piece : pieces) {
			CompiledTokens tokens = piece.tokens;
			Names names = piece.names;
			for (int s = 0; s < names.size; ++s) {
				if (names.step[s] != Names.FUNCTION ||
						tokens.symbol[names.a[s]] != function) {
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
				if (piece.maybe[i] == function || piece.maybe[i] == ~function) {
					return true;
				}
			}
		}
		return false;
	}

	/** What GLSL allows where a name is compiled, the least first. */
	public enum Place {
		/** It is written, and only in arms that are surely off. */
		NOT_COMPILED,
		/** Any value, as a uniform's. */
		FREE,
		/** A constant expression, at one place at least. */
		CONSTANT
	}

	/**
	 * What GLSL allows where name is compiled, also through the macros
	 * that invoke it: CONSTANT in a CONSTANT node, or where a directive
	 * reads it or it is in the text of a macro of readAsText, which are
	 * read as text before anything is compiled.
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

	/** A node by its kind (Nodes), and where it is written. */
	public record Node(byte kind, int start, int end) {
	}

	/**
	 * The nodes what is written at offset is compiled in, the innermost
	 * first; none for a macro's text and where it is not compiled.
	 */
	public List<Node> around(int offset) {
		List<Node> around = new ArrayList<>();
		int k = Math.max(0, pieceAt(offset));
		Piece piece = pieces[k];
		int r = tokenAt(piece.raw, offset - starts[k]);
		int i = 0;
		while (i < piece.tokens.size && piece.tokens.raw[i] != r) {
			++i;
		}
		Nodes nodes = piece.nodes;
		for (int j = 0; i < piece.tokens.size && j < nodes.size; ++j) {
			if (nodes.first[j] <= i && i < nodes.end[j]) {
				around.add(new Node(nodes.kind[j],
						starts[k] + end(piece, nodes.first[j], true),
						starts[k] + end(piece, nodes.end[j] - 1, false)));
			}
		}
		return around;
	}

	/**
	 * Whether name stands, as written or through macros and constants,
	 * where GLSL takes a constant but another value of it may not compile or never end: in
	 * brackets, a layout(), a case, the step of a for and the offset of a
	 * texture function; or in a directive but #define, which reads text.
	 */
	public boolean isCounted(String name) {
		BitSet names = new BitSet();
		names.set(symbols.of(name, 0, name.length()));
		// The macros and constants that bring it, also through others.
		for (int known = 0; known < names.cardinality(); ) {
			known = names.cardinality();
			for (Piece piece : pieces) {
				for (Macro macro : piece.definitions) {
					for (int i = 0; macro.isDefined() && i < macro.body().length; ++i) {
						names.set(macro.name(), names.get(macro.name()) ||
								names.get(macro.body()[i]));
					}
				}
				addConstants(names, piece.tokens.symbol, piece.tokens.size);
				addConstants(names, piece.raw.symbol, piece.raw.size);
			}
		}
		for (Piece piece : pieces) {
			for (int i = 0; i < piece.tokens.size; ++i) {
				if (names.get(piece.tokens.symbol[i]) &&
						isCounted(piece.tokens.symbol, i, false)) {
					return true;
				}
			}
			// Also in an arm that is off here and on in another shader.
			for (int r = 0; r < piece.raw.size; ++r) {
				if (names.get(piece.raw.symbol[r]) &&
						isCounted(piece.raw.symbol, r,
								piece.raw.is(r, RawTokens.DIRECTIVE))) {
					return true;
				}
			}
		}
		return false;
	}

	// Add the constants one of names is in the value of.
	private static void addConstants(BitSet names, int[] symbols, int size) {
		int constant = -1;
		boolean isConst = false;
		for (int i = 0; i < size; ++i) {
			int s = symbols[i];
			if (s == Words.CONST || s == Words.SEMICOLON ||
					s == Words.LEFT_BRACE) {
				isConst = s == Words.CONST;
				constant = -1;
			} else if (s == Words.ASSIGN && isConst) {
				// Before it the name, or the brackets behind that.
				int at = i - 1;
				while (at > 0 && symbols[at] == Words.RIGHT_BRACKET) {
					while (at > 0 && symbols[at--] != Words.LEFT_BRACKET) {
					}
				}
				constant = symbols[at];
			} else if (constant >= 0 && names.get(s)) {
				names.set(constant);
			}
		}
	}

	// The token at i, in a directive if so; what is before it says it.
	private boolean isCounted(int[] symbols, int i, boolean directive) {
		int semicolons = 0;
		int argument = 1;
		boolean label = true;
		for (int depth = 0; i-- > 0; ) {
			int s = symbols[i];
			if (s == Words.RIGHT_PAREN || s == Words.RIGHT_BRACKET) {
				++depth;
			} else if (depth > 0) {
				depth -= s == Words.LEFT_PAREN || s == Words.LEFT_BRACKET ? 1 : 0;
			} else if (s == Words.LEFT_BRACKET || s == Words.CASE && label) {
				return true;
			} else if (s == Words.LEFT_PAREN) {
				int before = i > 0 ? symbols[i - 1] : -1;
				if (before == Words.LAYOUT ||
						before == Words.FOR && semicolons > 1 || before >= 0 &&
						(Words.offset(before, version()) & 1 << argument) != 0) {
					return true;
				}
				argument = 1;
			} else if (s == Words.LEFT_BRACE || s == Words.RIGHT_BRACE) {
				return false;
			} else if (s == Words.HASH) {
				return directive && symbols[i + 1] != Words.DEFINE;
			} else {
				label &= s != Words.COLON;
				argument += s == Words.COMMA ? 1 : 0;
				semicolons += s == Words.SEMICOLON ? 1 : 0;
			}
		}
		return false;
	}

	/**
	 * The lines, from 0, surely not compiled: in a branch that is off and
	 * no undecided conditional. A line without a token goes with the token
	 * after it, which owns the gap; from a broken directive on (an #endif
	 * that closes nothing) none is, as a compiler refuses it. A line's
	 * answer depends only on the text up to it.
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
	 * A whole number that may have 16 bits and needs more at at; byHand: the
	 * text itself says mediump or lowp.
	 */
	public record Narrow(String name, boolean byHand, int at) {
	}

	/**
	 * Where a fragment shader needs more bits of a whole number than it may
	 * have (NarrowNumbers). None where anything is broken or in doubt.
	 */
	public List<Narrow> narrowNumbers() {
		return isBroken() || readInDoubt() || isPrecisionByMacro() ? List.of()
				: NarrowNumbers.of(pieces, starts,
				Meanings.of(Arrays.asList(pieces)));
	}

	/** Whether a macro may say the precision of int. */
	public boolean isPrecisionByMacro() {
		return NarrowNumbers.byMacro(pieces);
	}

	/** A global nothing gives a value; at: where its declaration names it. */
	public record Unset(String name, String zero, int at) {
	}

	/**
	 * The globals the text reads and nothing gives a value
	 * (UnsetGlobals). None where anything is broken or in doubt.
	 */
	public List<Unset> unsetGlobals() {
		if (unset == null) {
			unset = isBroken() || readInDoubt() ? List.of()
					: UnsetGlobals.of(pieces, starts);
		}
		return unset;
	}

	/** Those declared without a value (UnsetGlobals.plain); at: behind the name. */
	public List<Unset> plainVariables() {
		return UnsetGlobals.plain(pieces, starts);
	}

	/**
	 * A name nothing uses, from start to end of the text. namesake: places
	 * spelled like it mean another declaration. What is from from to to can
	 * be taken out: its declaration, or the name of a #define for its line;
	 * from is -1 where that would change more.
	 */
	public record Unused(String name, Kind kind, boolean namesake, int start,
			int end, int from, int to) {
		public enum Kind {UNIFORM, INPUT, FUNCTION, LOCAL, GLOBAL, DEFINE, STRUCT}
	}

	/**
	 * The names the text declares and nothing in it uses (UnusedNames).
	 * None where anything is broken or in doubt, and none of a text
	 * without a main, which others put in.
	 */
	public List<Unused> unusedNames() {
		if (unused == null) {
			unused = large || isBroken() || readInDoubt() || !definesMain()
					? List.of() : UnusedNames.of(pieces, starts, means());
		}
		return unused;
	}

	/**
	 * Where the loops stand that main comes to and that surely never end
	 * (EndlessLoops). None where anything is broken or in doubt.
	 */
	public List<Integer> endlessLoops() {
		return isBroken() || readInDoubt() ? List.of()
				: new EndlessLoops(pieces).find(starts);
	}

	/**
	 * Where the first ERROR or MISSING node stands: the first token an
	 * ERROR skips, or the empty range behind the token before a MISSING
	 * node. Null for none and where the place cannot be trusted
	 * (LANGUAGE.md 9.10).
	 */
	public int[] firstError() {
		return first(true);
	}

	/**
	 * The token a ';' is missing behind, from its start to its end, if the
	 * first node is a MISSING ';' (Parser.end); null otherwise. Unlike
	 * firstError whatever the directives, as the trial compile decides
	 * (LANGUAGE.md 9.10).
	 */
	public int[] missingSemicolon() {
		return first(false);
	}

	/**
	 * Where the one '{' stands that is never closed, and where its '}'
	 * belongs, if the indentation tells (OpenBrace); null otherwise.
	 */
	public int[] openBrace() {
		return OpenBrace.of(pieces, starts, text);
	}

	// The first ERROR, MISSING or MISSING ';' node, as firstError says
	// if strict, and as missingSemicolon says if not.
	private int[] first(boolean strict) {
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			Nodes nodes = piece.nodes;
			// Of an ERROR and a MISSING node at one place, the token the
			// ERROR skips is what does not fit, and a ';' is not what is
			// missing if another token is. Each node is its first token * 4
			// + 0 for ERROR, 1 for MISSING, 2 for MISSING ';'.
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
			if (r < 0 || (strict ? readInDoubt() : (first & 3) != 2 || piece.versionAfter > 310)) {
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
	 * What the name written at offset means: once for every place it is
	 * compiled (a macro's text wherever the macro is invoked) and every
	 * time the directives used it; a call several heads fit means each.
	 * Empty if no name is written there. Only from what the reading wrote
	 * down (LANGUAGE.md 9.5).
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
	 * A name written from start to end and what it means there; null for
	 * a word of a directive that reads no names (#extension). One across a
	 * line continuation runs from its first character to its last.
	 */
	public record Reference(int start, int end, Meaning meaning) {
	}

	/**
	 * Every place word is written, with what it means there as meanings
	 * says, in one pass; places not compiled too (LANGUAGE.md 9.7).
	 */
	public List<Reference> references(String word) {
		return references(Set.of(word));
	}

	/** Every place one of words is written, still in one pass for all. */
	public List<Reference> references(Set<String> words) {
		BitSet wanted = new BitSet();
		for (String word : words) {
			wanted.set(symbols.of(word, 0, word.length()));
		}
		List<Reference> found = new ArrayList<>();
		BitSet[] told = new BitSet[pieces.length];
		for (int k = 0; k < pieces.length; ++k) {
			told[k] = new BitSet();
		}
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			for (int i = 0; i < piece.tokens.size; ++i) {
				if (!wanted.get(piece.tokens.symbol[i])) {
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
				int symbol = written == null ? 0
						: pieces[written[0]].raw.symbol[written[1]];
				if (written == null || !wanted.get(symbol)) {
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
				if (!wanted.get(raw.symbol[r]) || !isName(raw, r) || told[k].get(r)) {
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

	private Meanings means() {
		if (means == null) {
			means = Meanings.of(Arrays.asList(pieces));
		}
		return means;
	}

	// Adds what compiled token i of piece j means.
	private void compiled(int j, int i, boolean guess, List<Meaning> meanings) {
		Meanings.Declared d = means().declared[j][i];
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

	static boolean isName(RawTokens raw, int r) {
		return raw.kind[r] == RawTokens.NAME ||
				raw.kind[r] == RawTokens.GLUED_NAME;
	}

	// The piece that has the character at offset; the last for the end.
	int pieceAt(int offset) {
		int k = Arrays.binarySearch(starts, 0, pieces.length, offset);
		return k >= 0 ? k : -k - 2;
	}

	// The token of raw that has the character at offset, or that ends
	// there; -1 for none.
	static int tokenAt(RawTokens raw, int offset) {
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

	/** The macros whose text is one name, with that name, at the end. */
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
		 * The compiler sees name from offset from to offset to; function:
		 * it names a function. at is where its name is written (as in a
		 * Meaning), -1 for a macro, a field of a block without an instance
		 * and what an arm a driver may compile declares. type: a variable's
		 * type or what a function returns, with array brackets ("vec3[2]");
		 * null for a macro, a struct, or a struct without a name as type.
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
		 * Where the declaration told last is written: start to end its
		 * declarator, parameter, function head up to its body or struct
		 * type; from to to what holds it, behind the white space and
		 * comments from gap on.
		 */
		default void written(int gap, int from, int start, int end, int to) {
		}

		/**
		 * A compiled #define line, from from to to behind white space and
		 * comments from gap on, defines name, written at at; parameters:
		 * where its parameter names are, -1 for a token that is no name.
		 */
		default void defined(String name, int at, int gap, int from, int to,
				int[] parameters) {
		}

		// An #include line that may be compiled, its quoted path from start
		// to end.
		default void included(int start, int end) {
		}
	}

	/**
	 * Tells out every name the text declares and where the compiler sees
	 * it: from where the steps, walked as {@link Meanings} does, have read
	 * it (a variable behind its initializer, a macro from its #define to
	 * an #undef) to the end of its scope. An arm that is off tells
	 * nothing, but every name of an arm a driver may compile is told.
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
								base + armBehind(piece, at),
								name < 0 ? Integer.MAX_VALUE : end, false, null);
					}
				}
				if (step == Names.OPEN) {
					int close = a > i ? steps.b[a] : -1;
					// A scope that does not end by itself (Names.CUT) goes on to the end
					// of the text, or to the end of the word that ends it: one that only
					// starts an item outside functions, as "in" does while "int" is
					// typed.
					boolean cut = close >= 0 && steps.a[a] == Names.CUT;
					boolean word = cut && close + 1 < piece.tokens.size;
					ends.add(close < 0 || cut && !word && k == pieces.length - 1
							? Integer.MAX_VALUE
							: base + end(piece, word ? close + 1 : close, false));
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
					if (step == Names.VARIABLE) {
						read = Math.max(read, base + seenFrom(piece, a));
					}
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

	// Where the arm starts that a driver may compile behind at compiled
	// tokens of piece: behind its #if or #else line, as a word typed in
	// that line is before what the arm declares.
	private static int armBehind(Piece piece, int at) {
		RawTokens raw = piece.raw;
		int via = at > 0 ? piece.tokens.via[at - 1] : -1;
		int r = at == 0 ? 0 : 1 + (via >= 0 ? via : piece.tokens.raw[at - 1]);
		while (r < raw.size - 1 && (!raw.is(r, RawTokens.UNDECIDED) ||
				raw.is(r, RawTokens.DIRECTIVE))) {
			++r;
		}
		return raw.start[r];
	}

	// From where in piece the variable that compiled token a declares is
	// seen: behind the ";" or what else its declarator ends at, as a word
	// typed right before that belongs to the initializer, or from a name.
	private static int seenFrom(Piece piece, int a) {
		Nodes nodes = piece.nodes;
		int s = holder(nodes, firstBehind(nodes, a), a, Nodes.DECLARATOR);
		if (s == nodes.size || nodes.kind[s] != Nodes.DECLARATOR) {
			return end(piece, a, false);
		}
		int next = nodes.end[s];
		if (next >= piece.tokens.size) {
			return end(piece, next - 1, false);
		}
		int raw = piece.tokens.raw[next];
		return end(piece, next, raw < 0 || piece.raw.kind[raw] == RawTokens.NAME);
	}

	// Tells out where the declaration whose name is compiled token a of
	// piece, which starts at base, is written (Declarations.written):
	// of the nodes that end behind it the innermost that holds its name,
	// up to a declarator, and the innermost that holds it whole, up to
	// a parameter; precision statements and qualifiers hold no name. A
	// function's body is the node before it.
	private static void written(Declarations out, Piece piece, int base, int a) {
		Nodes nodes = piece.nodes;
		int s = holder(nodes, firstBehind(nodes, a), a, Nodes.DECLARATOR);
		int j = holder(nodes, s, a, Nodes.PARAMETER);
		if (j < nodes.size) {
			int r = tokenAt(piece.raw, end(piece, nodes.first[j], true));
			out.written(base + (r > 0 ? piece.raw.end[r - 1] : 0), base + piece.raw.start[r],
					base + end(piece, nodes.first[s], true), base + (nodes.kind[s] == Nodes.FUNCTION
					? end(piece, Math.min(nodes.first[s - 1], piece.tokens.size - 1), true)
					: end(piece, nodes.end[s] - 1, false)), base + end(piece, nodes.end[j] - 1, false));
		}
	}

	// The first node that ends behind token a.
	private static int firstBehind(Nodes nodes, int a) {
		int s = Arrays.binarySearch(nodes.end, 0, nodes.size, a + 1);
		for (s = s < 0 ? -1 - s : s; s > 0 && nodes.end[s - 1] > a; ) {
			--s;
		}
		return s;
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
		return word < 0 ? null : array ? piece.spelling(word) + "[]"
				: piece.spelling(word);
	}

	/**
	 * An expression as its nodes have it, for a reader of types outside
	 * the tree: kind, own tokens, where it is written and its parts in
	 * order. "a[i].xy" is a MEMBER of ".", "xy", made of an INDEX of
	 * "[", "]", made of the NAMEs "a" and "i".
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

	/**
	 * An expression that is part of no other, and the type of what the
	 * text gives its value to: a variable it declares, or what the
	 * function returns; null for none.
	 */
	public record Given(Expression value, String to) {
	}

	/**
	 * The expressions written in part between from and to, but those of a
	 * size and of a label, and those of more than 400 compiled tokens.
	 */
	public List<Given> expressions(int from, int to) {
		List<Given> found = new ArrayList<>();
		for (int k = Math.max(0, pieceAt(from)); k < pieces.length &&
				starts[k] < to; ++k) {
			Piece piece = pieces[k];
			Nodes nodes = piece.nodes;
			// The nodes around node j, the innermost last.
			Ints around = new Ints();
			for (int j = nodes.size - 1; j >= 0; --j) {
				int first = nodes.first[j];
				while (around.size > 0 &&
						nodes.first[around.at[around.size - 1]] > first) {
					--around.size;
				}
				if (nodes.kind[j] < Nodes.CALL || nodes.kind[j] > Nodes.LITERAL) {
					around.add(j);
					continue;
				}
				int end = nodes.end[j];
				if (starts[k] + end(piece, first, true) < to &&
						starts[k] + end(piece, end - 1, false) > from &&
						end - first <= LONGEST_VALUE) {
					String[] type = new String[1];
					if (isValue(piece, around, first, type)) {
						found.add(0, new Given(expression(k, new int[]{j}), type[0]));
					}
				}
				while (j > 0 && nodes.first[j - 1] >= first) {
					--j;
				}
			}
		}
		return found;
	}

	// Whether the expression from token first on, in the nodes around, is
	// one of those expressions; type[0] is then the type it is given to.
	private static boolean isValue(Piece piece, Ints around, int first,
			String[] type) {
		Nodes nodes = piece.nodes;
		int[] symbol = piece.tokens.symbol;
		for (int a = around.size; a-- > 0; ) {
			int start = nodes.first[around.at[a]];
			switch (nodes.kind[around.at[a]]) {
				case Nodes.CONSTANT:
					continue;
				case Nodes.DECLARATOR:
					if (symbol[first - 1] != Words.ASSIGN) {
						return false;
					}
					type[0] = given(piece, Names.VARIABLE, start);
					return true;
				case Nodes.JUMP:
					for (int i = first; i-- > 0 && type[0] == null; ) {
						type[0] = given(piece, Names.FUNCTION, i);
					}
					return true;
				case Nodes.EXPRESSION_STATEMENT:
				case Nodes.DECLARATION:
					// The head of a for may hold either.
					continue;
				case Nodes.IF:
				case Nodes.LOOP:
				case Nodes.SWITCH:
				case Nodes.BLOCK:
					return true;
				default:
					return false;
			}
		}
		return false;
	}

	// The type of what the step of this kind declares with its name at
	// token, or null.
	private static String given(Piece piece, byte step, int token) {
		Names names = piece.names;
		for (int i = 0; i < names.size; ++i) {
			if (names.step[i] == step && names.a[i] == token) {
				return type(piece, i);
			}
		}
		return null;
	}

	/** Whether the text had more than about 100,000 tokens: see {@link #read}. */
	public boolean large() {
		return large;
	}

	/**
	 * Whether read would find text too large, as it counts, but without
	 * keeping its tokens.
	 */
	public static boolean large(CharSequence text) {
		RawTokens raw = new RawTokens();
		Lexer lexer = new Lexer(text.toString(), 0, new Symbols(), raw);
		int count = 0;
		while (lexer.next() && ++count <= LARGEST) {
			raw.truncate(0);
		}
		return count > LARGEST;
	}

	/**
	 * The tree of text; that of no text if it has more than about
	 * 100,000 tokens, but for {@link #definesMain}.
	 */
	public static ShaderTree read(CharSequence text) {
		return read(text, MINIMUM);
	}

	static ShaderTree read(CharSequence text, int minimum) {
		return read(text.toString(), new Symbols(), null, 0, 0, 0, minimum,
				100);
	}

	// As read, of a text that is in GLSL ES version unless a #version of
	// its own says otherwise, as an included file is in that of the
	// shader that includes it.
	public static ShaderTree readIn(CharSequence text, int version) {
		return read(text.toString(), new Symbols(), null, 0, 0, 0, MINIMUM,
				version);
	}

	/** Whether a word is no word of GLSL ES 3.00: something may be named so. */
	public static boolean isName(String word) {
		int symbol = Words.all().indexOf(word);
		return symbol < 0 || Words.cls(symbol, 300) == 0;
	}

	// What the text is in behind its #version.
	public int version() {
		return pieces[pieces.length - 1].versionAfter;
	}

	// Whether a word of the language is one in this version of it.
	public static boolean has(String word, int version) {
		return version >= 310 || !Meanings.NEW_310.contains(word);
	}

	// What the text is in up to a #version of its own.
	public int startVersion() {
		return pieces[0].versionBefore;
	}

	// What it is in below its #version.
	public int endVersion() {
		return pieces[pieces.length - 1].versionAfter;
	}

	/**
	 * The tree of text, whose characters start to newEnd replaced this
	 * text's start to oldEnd; what {@link #read} gives, though its pieces
	 * may end elsewhere.
	 */
	public ShaderTree edit(CharSequence text, int start, int oldEnd,
			int newEnd) {
		// A table of symbols never forgets a spelling; when it holds
		// far more than the text, start over with a new one.
		return large || symbols.characters() > 4 * text.length() + SYMBOLS_SLACK
				? read(text.toString(), new Symbols(), null, 0, 0, 0,
						minimum, startVersion())
				: read(text.toString(), symbols, this, start, oldEnd, newEnd,
						minimum, startVersion());
	}

	// As edit(text, start, oldEnd, newEnd), with the changed range found
	// by comparing the two texts.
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
			ShaderTree old, int start, int oldEnd, int newEnd, int minimum,
			int version) {
		int length = text.length();
		int delta = newEnd - oldEnd;
		List<Piece> pieces = new ArrayList<>();
		Environment env = new Environment();
		env.version = version;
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
		// Raw tokens read and taken over. The last piece is read, or
		// taken over with the rest, where the count is checked.
		int count = 0;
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
							for (int k = passed; k < old.pieces.length; ++k) {
								count += old.pieces[k].raw.size;
								pieces.add(old.pieces[k]);
							}
							return count > LARGEST ? large(minimum, version)
									: new ShaderTree(text, symbols, pieces, reused +
									old.pieces.length - passed, old.openConditionals,
									minimum, false);
						}
						piece = candidate;
						oldEnv.pass(piece);
						++passed;
						++reused;
					}
				}
			}
			if (piece == null) {
				piece = readPiece(text, at, symbols, env, budget, minimum,
						old, newEnd, delta, LARGEST - count);
				if (piece == null) {
					return large(minimum, version);
				}
				for (Macro macro : piece.definitions) {
					touched.add(macro.name());
				}
			} else {
				env.pass(piece);
			}
			count += piece.raw.size;
			pieces.add(piece);
			budget -= piece.cost;
			at += piece.length;
		} while (at < length);
		return new ShaderTree(text, symbols, pieces, reused, env.open,
				minimum, false);
	}

	// The tree of a text too large to read: that of no text, which an
	// edit does not read on from.
	private static ShaderTree large(int minimum, int version) {
		ShaderTree none = read("", new Symbols(), null, 0, 0, 0, minimum,
				version);
		return new ShaderTree("", none.symbols, Arrays.asList(none.pieces), 0,
				0, minimum, true);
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
	// nothing behind what was compiled, or to the end of the text. Null
	// if it would have more than most raw tokens.
	private static Piece readPiece(String text, int at, Symbols symbols,
			Environment env, int budget, int minimum, ShaderTree old,
			int newEnd, int delta, int most) {
		int versionBefore = env.version;
		byte[] before = env.conditionals();
		RawTokens raw = new RawTokens();
		CompiledTokens tokens = new CompiledTokens();
		Lexer lexer = new Lexer(text, at, symbols, raw);
		Preprocessor preprocessor = new Preprocessor(lexer, raw, tokens, env,
				symbols);
		preprocessor.budget = budget;
		preprocessor.mostRaw = most;
		// Tokens are parsed where an item may end, and at the latest
		// every STRIDE tokens, since in a block whose brace is not
		// closed no item seems to end. Many tokens are parsed again
		// only when there are half as many more: so that the work
		// stays in proportion to the text.
		int enough = 0;
		while (true) {
			preprocessor.stopAt = Math.max(enough, tokens.size + STRIDE);
			boolean more = preprocessor.run();
			if (raw.size > most) {
				return null;
			}
			if (more && (tokens.size < enough || !ends(tokens.size, minimum,
					old, at + raw.end[preprocessor.read() - 1], newEnd, delta))) {
				continue;
			}
			Nodes nodes = new Nodes();
			Names names = new Names();
			Parser parser = new Parser(tokens, env.version, nodes, names);
			parser.parse(tokens.size);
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

	// Whether a piece of size compiled tokens may end at end, where an
	// item may end. In an edit it ends behind what changed, where an old
	// piece started, so that the old pieces are taken over from there:
	// cut where a reading from nothing cuts, every later piece would
	// shift by the tokens the edit added. Half the minimum keeps edits
	// from cutting the tree small, twice it bounds a piece where old
	// starts are no longer where items end.
	private static boolean ends(int size, int minimum, ShaderTree old,
			int end, int newEnd, int delta) {
		if (old == null) {
			return size >= minimum;
		}
		return size >= 2 * minimum || (end >= newEnd && size >= minimum / 2 &&
				Arrays.binarySearch(old.starts, end - delta) >= 0);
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
