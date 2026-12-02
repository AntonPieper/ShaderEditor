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
	// And what was left of it for each.
	private final int[] needs;
	private final int[] left;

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
					// A reading is a function of what is left of the
					// budget: with exactly as much as there was, the
					// pieces are what they were, also those that had
					// too little.
					boolean same = budget == old.left[passed];
					if (unchanged && candidate.first == (at == 0) &&
							candidate.versionBefore == env.version &&
							env.has(candidate.conditionalsBefore) &&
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
