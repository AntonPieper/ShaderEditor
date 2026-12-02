package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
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
	private final int[] needs;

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
		if (raw >= 0) {
			return new int[]{k, raw};
		}
		int name = tokens.macro[-1 - raw];
		// The last line before the invocation that has a text for the
		// name: a guess has none of its own, it has that line's.
		int before = tokens.via[i];
		for (int j = k; j >= 0; --j, before = Integer.MAX_VALUE) {
			Macro[] definitions = pieces[j].definitions;
			for (int d = definitions.length; d-- > 0; ) {
				Macro macro = definitions[d];
				if (macro.name == name && macro.bodyAt >= 0 &&
						macro.bodyAt < before) {
					return new int[]{j, macro.bodyAt + tokens.bodyIndex[-1 - raw]};
				}
			}
		}
		return new int[]{k, tokens.via[i]};
	}

	/** What a name means at one of the places where it is compiled. */
	public static final class Meaning {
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

		public final Kind kind;
		public final int start;
		public final int end;
		/**
		 * Whether it stands in a conditional that could not be decided,
		 * so that a driver may compile something else there.
		 */
		public final boolean guess;
		/**
		 * For DECLARED: whether it is a call that means this function
		 * of the shader or the one of the language that has its name.
		 */
		public final boolean orLanguage;

		Meaning(Kind kind, int start, int end, boolean guess) {
			this(kind, start, end, guess, false);
		}

		Meaning(Kind kind, int start, int end, boolean guess,
				boolean orLanguage) {
			this.kind = kind;
			this.start = start;
			this.end = end;
			this.guess = guess;
			this.orLanguage = orLanguage;
		}
	}

	/**
	 * Whether the text has an ERROR or MISSING node or a directive
	 * that was not read as written: then "not declared" may only mean
	 * that the declaration was not read.
	 */
	public boolean isBroken() {
		for (Piece piece : pieces) {
			if (piece.errors + piece.missing + piece.doubts.length > 0) {
				return true;
			}
		}
		return openConditionals > 0;
	}

	/**
	 * What the name that is written at offset means: once for every
	 * place where it is compiled, since a name in a macro's text is
	 * compiled wherever the macro is invoked. Empty if no name is
	 * written there.
	 */
	public List<Meaning> meanings(int offset) {
		List<Meaning> meanings = new ArrayList<>();
		int k = Math.max(0, pieceAt(offset));
		Piece piece = pieces[k];
		int r = tokenAt(piece.raw, offset - starts[k]);
		if (r > 0 && !isName(piece.raw, r) &&
				piece.raw.end[r - 1] == offset - starts[k]) {
			// Right behind a name, before what follows it.
			--r;
		}
		if (r < 0 || !isName(piece.raw, r)) {
			return meanings;
		}
		boolean guess = piece.raw.is(r, RawTokens.UNDECIDED);
		boolean directive = piece.raw.is(r, RawTokens.DIRECTIVE);
		// The macro whose text it is in, and where in it.
		Macro in = null;
		for (Macro macro : piece.definitions) {
			if (macro.bodyAt >= 0 && r >= macro.bodyAt &&
					r < macro.bodyAt + macro.body.length) {
				in = macro;
			}
		}
		// Every place where it is compiled, in this piece or, out of a
		// macro's text, in any behind it.
		List<Meanings.Declared[]> means = null;
		for (int j = k; j < (in != null ? pieces.length : k + 1); ++j) {
			CompiledTokens tokens = pieces[j].tokens;
			for (int i = 0; i < tokens.size; ++i) {
				int raw = tokens.raw[i];
				if (in == null ? raw != r : raw >= 0 ||
						tokens.macro[-1 - raw] != in.name ||
						tokens.bodyIndex[-1 - raw] != r - in.bodyAt ||
						!Arrays.equals(written(pieces, j, i), new int[]{k, r})) {
					continue;
				}
				if (means == null) {
					means = Meanings.ofAll(Arrays.asList(pieces));
				}
				Meanings.Declared d = means.get(j)[i];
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
						: declared(d, guess));
			}
		}
		if (meanings.isEmpty()) {
			// Not compiled as it is written: a macro's name where it is
			// invoked, defined or asked for; or nothing a compiler
			// sees, as in a branch that is off, in the text of a macro
			// nothing invokes, or an argument its macro leaves out.
			Macro macro = piece.raw.is(r, RawTokens.OFF) ? null
					: macro(piece.raw.symbol[r], k, r, directive);
			int at = macro == null ? 0 : pieceOf(macro);
			meanings.add(macro == null
					? new Meaning(Meaning.Kind.NOT_COMPILED, 0, 0, guess)
					: new Meaning(Meaning.Kind.MACRO,
							starts[at] + pieces[at].raw.start[macro.nameAt],
							starts[at] + pieces[at].raw.end[macro.nameAt],
							guess || macro.guess));
		}
		return meanings;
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

	private Meaning declared(Meanings.Declared d, boolean guess) {
		// Its name may be written in a macro's text.
		int[] written = written(pieces, Arrays.asList(pieces).indexOf(d.piece),
				d.token);
		int at = written[0];
		int raw = written[1];
		return new Meaning(Meaning.Kind.DECLARED,
				starts[at] + pieces[at].raw.start[raw],
				starts[at] + pieces[at].raw.end[raw], guess ||
				pieces[at].raw.is(raw, RawTokens.UNDECIDED), d.orLanguage);
	}

	// The macro a name is before raw token r of piece k, as the
	// #define line has it that its text is written in; null if the
	// name is not defined there. For a directive's own tokens, also
	// the first that follows: a macro's text is read where it is
	// invoked.
	private Macro macro(int name, int k, int r, boolean orLater) {
		for (int j = k; j >= 0; --j) {
			Macro[] definitions = pieces[j].definitions;
			for (int i = definitions.length - 1; i >= 0; --i) {
				Macro macro = definitions[i];
				if (macro.name != name || (j == k && (macro.nameAt > r ||
						(macro.nameAt == r && !macro.isDefined())))) {
					// Another name, a later line, or the #undef asked from.
					continue;
				} else if (macro.isDefined() && macro.bodyAt >= 0) {
					return macro;
				} else if (!macro.isDefined() && !macro.guess) {
					return null;
				}
				// A guess says nothing of where the text is written.
			}
		}
		for (int j = orLater ? k : pieces.length; j < pieces.length; ++j) {
			for (Macro macro : pieces[j].definitions) {
				if (macro.name == name && macro.isDefined() && macro.bodyAt >= 0) {
					return macro;
				}
			}
		}
		return null;
	}

	private int pieceOf(Macro macro) {
		for (int j = 0; j < pieces.length; ++j) {
			if (Arrays.asList(pieces[j].definitions).contains(macro)) {
				return j;
			}
		}
		throw new IllegalStateException();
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
		String was = this.text;
		int start = 0;
		int limit = Math.min(now.length(), was.length());
		while (start < limit && now.charAt(start) == was.charAt(start)) {
			++start;
		}
		int oldEnd = was.length();
		int newEnd = now.length();
		while (oldEnd > start && newEnd > start &&
				now.charAt(newEnd - 1) == was.charAt(oldEnd - 1)) {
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
						touched.add(macro.name);
					}
				}
				if (passed < old.pieces.length && old.starts[passed] == was) {
					Piece candidate = old.pieces[passed];
					boolean unchanged = was >= oldEnd ||
							was + candidate.reach <= start;
					if (unchanged && candidate.first == (at == 0) &&
							candidate.versionBefore == env.version &&
							env.has(candidate.conditionalsBefore) &&
							candidate.needs <= budget &&
							sameMacros(env, oldEnv, touched)) {
						if (was >= oldEnd && old.needs[passed] <= budget) {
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
					touched.add(macro.name);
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
							(now != null && now.guess) ==
									(then != null && then.guess);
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
