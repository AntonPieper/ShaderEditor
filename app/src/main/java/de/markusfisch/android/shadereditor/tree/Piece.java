package de.markusfisch.android.shadereditor.tree;

/**
 * A piece of the tree: one or more whole items of the program, with
 * everything that was read of them. It is made once and never
 * changes. Its offsets count from where its text starts and its
 * indices from its own first token, so it stays good when text before
 * it changes.
 */
final class Piece {
	final Symbols symbols;
	/** The tokens of its text; the gap before each belongs to it. */
	final RawTokens raw;
	/** The tokens the compiler parses of it. */
	final CompiledTokens tokens;
	final Nodes nodes;
	final Names names;
	/** Its items: kind (as a node's), first compiled token and end for each. */
	final int[] items;
	/**
	 * How many ERROR and MISSING nodes it has, and how many of the
	 * ERROR nodes are for the parser's limit of depth.
	 */
	final int errors;
	final int missing;
	final int deep;
	/** The #define and #undef lines compiled in it, in order. */
	final Macro[] definitions;
	/** Pairs: a raw token and why it was not read as written ({@link Preprocessor}). */
	final int[] doubts;
	/** Pairs: the first and the last raw token of an invocation in its text. */
	final int[] invocations;
	/** What its names were used as, and what a driver may declare in it ({@link Preprocessor}). */
	final int[] uses;
	final int[] maybe;
	/**
	 * How many tokens its expansions made; and how many must be left
	 * of the budget for it to be read as it is. That counts what was
	 * read behind it to find its end, and is more than the budget if
	 * anything there was left as written for want of it.
	 */
	final int cost;
	final int needs;
	/** How many characters it covers, and how many were looked at to read it. */
	final int length;
	final int reach;
	/**
	 * What it was read with: the version and the open conditionals
	 * before it, and whether it stood at the start of the text. And
	 * what it leaves behind.
	 */
	final int versionBefore;
	final byte[] conditionalsBefore;
	final boolean first;
	final int versionAfter;
	final byte[] conditionalsAfter;
	final boolean included;

	/**
	 * @param length the characters from where the reading started to
	 *               where the piece ends
	 * @param before the conditionals that were open where it started
	 * @param env    what the directives have set up behind it
	 */
	Piece(Symbols symbols, RawTokens raw, CompiledTokens tokens, Nodes nodes,
			Names names, Parser parser, Preprocessor preprocessor, int length,
			int reach, boolean first, int versionBefore, byte[] before,
			Environment env) {
		this.symbols = symbols;
		this.length = length;
		this.reach = reach;
		this.first = first;
		this.versionBefore = versionBefore;
		conditionalsBefore = before;
		versionAfter = env.version;
		conditionalsAfter = env.conditionals();
		included = env.included;
		definitions = preprocessor.definitions.toArray(new Macro[0]);
		// What was read behind the piece is not the piece's.
		doubts = before(preprocessor.doubts, raw.size, 2);
		invocations = before(preprocessor.invocations, raw.size, 2);
		uses = before(preprocessor.uses, raw.size, 4);
		// No arm ends behind the piece: no directive is run there.
		maybe = preprocessor.maybe.toArray();
		cost = preprocessor.spent(raw.size);
		needs = preprocessor.starved ? Preprocessor.BUDGET + 1
				: preprocessor.spent(Integer.MAX_VALUE);
		raw.trim();
		tokens.trim();
		nodes.trim();
		names.trim();
		this.raw = raw;
		this.tokens = tokens;
		this.nodes = nodes;
		this.names = names;
		items = parser.items.toArray();
		errors = parser.errors;
		missing = parser.missing;
		deep = parser.deep;
	}

	// The entries, of width ints each, whose first is a raw token before count.
	private static int[] before(Ints entries, int count, int width) {
		Ints before = new Ints();
		for (int i = 0; i < entries.size; ++i) {
			if (entries.at[i - i % width] < count) {
				before.add(entries.at[i]);
			}
		}
		return before.toArray();
	}

	/** How a compiled token is spelled. */
	String spelling(int token) {
		return symbols.name(tokens.symbol[token]);
	}
}
