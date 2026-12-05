package de.markusfisch.android.shadereditor.tree;

// One or more whole items of the program with everything read of them,
// never changed. Offsets count from where its text starts and indices
// from its first token, so it stays good when text before it changes.
final class Piece {
	final Symbols symbols;
	/** The tokens of its text; the gap before each belongs to it. */
	final RawTokens raw;
	final CompiledTokens tokens;
	final Nodes nodes;
	final Names names;
	/** Its items: kind (as a node's), first compiled token and end for each. */
	final int[] items;
	// ERROR and MISSING nodes, and the ERROR nodes for the limit of depth.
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
	// Tokens its expansions made, and what must be left of the budget to
	// read it as it is: counting what was read behind it to find its end,
	// more than the budget if anything was left as written for want of it.
	final int cost;
	final int needs;
	/** How many characters it covers, and how many were looked at to read it. */
	final int length;
	final int reach;
	// What it was read with (version, open conditionals, whether it
	// stood first) and what it leaves behind.
	final int versionBefore;
	final byte[] conditionalsBefore;
	final boolean first;
	final int versionAfter;
	final byte[] conditionalsAfter;
	final boolean included;

	// length: from where the reading started to where the piece ends;
	// before: the conditionals open there; env: set up behind it.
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

	String spelling(int token) {
		return symbols.name(tokens.symbol[token]);
	}
}
