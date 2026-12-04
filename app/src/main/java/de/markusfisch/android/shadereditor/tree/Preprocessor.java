package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Layer 1 of the tree: runs the directives of a text as the compiler
 * does. Conditionals are decided, macros are expanded, and out come
 * the tokens the compiler parses, each with where it is written.
 *
 * It never stops and never refuses. What it cannot do as written it
 * does in a stated way and writes down as a doubt:
 *
 * A condition it cannot decide (a name only the driver knows, as
 * GL_OES_standard_derivatives, one behind an #include line that the
 * text does not define, or something no condition may have)
 * counts as false, so an #else is compiled. Every token of such a
 * conditional is marked UNDECIDED: what is compiled there is a guess.
 * So is every name an arm of it defines or undefines, compiled or
 * not: a condition that asks for one cannot be decided either, and
 * expanding one is a doubt.
 *
 * An invocation whose parenthesis is not closed before the next
 * directive, the end of the text or 4,096 tokens is a plain name. One
 * with the wrong number of arguments is expanded with what it has.
 *
 * A macro whose text has "#" or "##" expands to nothing; GLSL ES has
 * neither operator.
 *
 * Expansions may make so many tokens and no more, each of them and
 * all of a reading together ({@link #budget}). An invocation in the
 * text that would go beyond is left as it is written, name and
 * arguments, and what stands in its arguments is expanded by itself.
 *
 * Expansion is that of the C preprocessor: each argument is expanded
 * once before it is put in, the result is read again together with
 * what follows it, and a macro is not expanded inside its own
 * expansion, until an invocation reads its closing parenthesis behind
 * the end of that expansion. A name the lexer found inside a
 * preprocessing number (GLUED_NAME) is no macro, here as for the
 * compiler.
 *
 * Where compilers differ, it reads as Mesa does and writes down a
 * doubt: the arguments of a name that came out of a macro are read
 * on in the text only up to the end of the line; Mesa reads no
 * further, the C preprocessor does.
 *
 * What it does with a name that is not compiled as a name it writes
 * down when it does it ({@link #uses}): nobody has to work out
 * afterwards what a name in a macro's text or in a condition was.
 */
final class Preprocessor {
	// Why a token was not read as written; see doubts.
	static final int UNDECIDED_CONDITION = 1;
	static final int UNCLOSED_INVOCATION = 2;
	static final int ARGUMENT_COUNT = 3;
	static final int PASTING = 4;
	static final int TOO_LARGE = 5;
	static final int BROKEN_DIRECTIVE = 6;
	static final int GUESSED_MACRO = 7;
	/** In maybe: any name, a macro may declare it. */
	static final int ANYTHING = Integer.MIN_VALUE;

	// What a name was used as; see uses. Neither a macro nor a name of
	// the language: asked for with "defined", and nothing defines it.
	/** A macro: expanded, or asked for with "defined" and defined. */
	static final int MACRO = 1;
	/** A name of the language, the app or the driver. */
	static final int LANGUAGE = 2;
	/**
	 * Added to any: in a conditional that could not be decided, or a
	 * name a driver may define.
	 */
	static final int GUESS = 4;

	// Tokens that the expansions of one reading may make, and those of
	// one invocation in the text; how deep arguments may nest; and how
	// many tokens an invocation's arguments may have. The first is
	// the same for every text: it bounds what a reading holds in
	// memory, and a budget that grew with the text would be another
	// for every piece at every key.
	static final int BUDGET = 1 << 20;
	private static final int INVOCATION = 1 << 17;
	private static final int NESTING = 32;
	private static final int ARGUMENTS = 4096;

	// An invocation would make more tokens than it may. It is only a
	// way out of the expansion, so it takes no stack trace.
	private static final class TooLarge extends RuntimeException {
		@Override
		public Throwable fillInStackTrace() {
			return this;
		}
	}

	// A token on its way through expansion.
	private static final class Piece {
		final int symbol;
		final byte kind;
		// The raw token that spells it; or -1, and then which token of
		// which macro's text it is.
		final int raw;
		final Macro macro;
		final int index;
		// The raw token that names the outermost invocation it came
		// through, or -1.
		final int via;
		final Hide hide;

		Piece(int symbol, byte kind, int raw, Macro macro, int index, int via,
				Hide hide) {
			this.symbol = symbol;
			this.kind = kind;
			this.raw = raw;
			this.macro = macro;
			this.index = index;
			this.via = via;
			this.hide = hide;
		}
	}

	// The macros a piece is inside the expansion of.
	private static final class Hide {
		final int name;
		final Hide rest;

		Hide(int name, Hide rest) {
			this.name = name;
			this.rest = rest;
		}

		static boolean has(Hide hide, int name) {
			for (; hide != null; hide = hide.rest) {
				if (hide.name == name) {
					return true;
				}
			}
			return false;
		}

		// The names that are in both.
		static Hide both(Hide a, Hide b) {
			Hide both = null;
			for (; a != null; a = a.rest) {
				if (has(b, a.name)) {
					both = new Hide(a.name, both);
				}
			}
			return both;
		}

		// The names of a and those of b.
		static Hide plus(Hide a, Hide b) {
			for (; b != null; b = b.rest) {
				if (!has(a, b.name)) {
					a = new Hide(b.name, a);
				}
			}
			return a;
		}
	}

	/**
	 * With this many compiled tokens {@link #run} stops at the next
	 * place between two tokens of the text, wherever that is.
	 */
	int stopAt = Integer.MAX_VALUE;
	/** How many tokens were compiled when the last directive was run; -1 for none. */
	int directiveAt = -1;
	/**
	 * Every #define and #undef line that was compiled, in order; and
	 * for one in a conditional that could not be decided, compiled or
	 * not, what its name is guessed to be behind it.
	 */
	final List<Macro> definitions = new ArrayList<>();
	/** Pairs: a raw token and why it was not read as written. */
	final Ints doubts = new Ints();
	/**
	 * Pairs: the raw token that names a macro where the text invokes
	 * it, and the last raw token of that invocation. An invocation
	 * that expands to nothing has no compiled token to show for it.
	 */
	final Ints invocations = new Ints();
	/**
	 * Every name that was used as a macro or as a name of the language,
	 * or asked for by a condition, instead of being compiled as it is
	 * written, in order, four ints each: the raw token at which it happened (the name itself, or the
	 * name of the outermost invocation it came through); where the name
	 * is written, a raw token, or -1 - the name of the macro whose text
	 * has it and then which token of that text; and what it was used as.
	 * A name that is written and never read, as in the text of a macro
	 * nothing invokes or in an argument its macro leaves out, is not
	 * among them.
	 */
	final Ints uses = new Ints();
	/**
	 * Pairs, for the names in an arm that is off but that a driver may
	 * compile, since its condition could not be decided: how many
	 * tokens were compiled before the arm, and the name, which the arm
	 * may declare in the scope that is open there. Or ~name: its braces
	 * do not match, so it may declare the name for all that follows.
	 * Only names outside the braces of the arm can outlive it.
	 * ANYTHING where the arm names a macro, or where a macro that is a
	 * guess is taken: what it declares is not read.
	 */
	final Ints maybe = new Ints();
	/**
	 * How many tokens expansions may make. Who reads a text in several
	 * parts gives each what the parts before it have left
	 * ({@link #spent}).
	 */
	int budget = BUDGET;
	/** Whether an invocation was left as written for the budget. */
	boolean starved;

	private final Lexer lexer;
	private final RawTokens raw;
	private final CompiledTokens out;
	private final Environment env;
	private final Symbols symbols;
	private final ArrayDeque<Piece> pending = new ArrayDeque<>();
	// The raw token to read next, and whether the text has ended.
	private int next;
	private boolean ended;
	// Braces, and parentheses and brackets, open in what was compiled;
	// and whether the last token compiled is one an item may end with.
	private int braces;
	private int brackets;
	private boolean boundary;
	// What the invocation being expanded may still make, and what to
	// go back to if that is not enough: the raw token of its name and
	// how much was compiled and written down before it.
	private int allowance;
	private int invoked;
	private int compiledBefore;
	private int doubtsBefore;
	private int invocationsBefore;
	private int usesBefore;
	private int bracesBefore;
	private int bracketsBefore;
	private int nesting;
	// How many tokens expansions have made; and pairs: a raw token the
	// text may invoke a macro with, and how many they had made before.
	private int spent;
	private final Ints spentBefore = new Ints();
	// Whether a macro that is only a guess was expanded.
	private boolean guessed;
	// The hide set of the parenthesis that closed the last arguments.
	private Hide closer;
	// The names of the arm that is off and may be compiled, each with
	// how many of its braces and parentheses are open, so a parameter
	// is not taken for a name of the top; how many are open now, and
	// whether it closed one it did not open.
	private final Ints arm = new Ints();
	private int armBraces;
	private boolean armBroken;

	/**
	 * @param raw receives the tokens of the text as the lexer reads
	 *            them, marked OFF and UNDECIDED
	 * @param out receives the compiled tokens
	 */
	Preprocessor(Lexer lexer, RawTokens raw, CompiledTokens out,
			Environment env, Symbols symbols) {
		this.lexer = lexer;
		this.raw = raw;
		this.out = out;
		this.env = env;
		this.symbols = symbols;
	}

	/** How many raw tokens were read. */
	int read() {
		return next;
	}

	/** How many tokens the expansions in the first count raw tokens made. */
	int spent(int count) {
		int spent = this.spent;
		for (int i = spentBefore.size - 2; i >= 0 &&
				spentBefore.at[i] >= count; i -= 2) {
			spent = spentBefore.at[i + 1];
		}
		return spent;
	}

	/**
	 * Reads on to where an item of the program may end: behind a "}"
	 * that closes the outermost brace, or behind a ";" outside every
	 * brace, parenthesis and bracket, where no expansion goes on. A
	 * parenthesis that is still open at such a "}" is forgotten: none
	 * spans a function. False if the text ends first.
	 *
	 * This is only where to try: whether an item does end there is
	 * for the parser to say. So that it gets to say it in a block
	 * whose brace is not closed, reading also stops once
	 * {@link #stopAt} tokens are compiled.
	 */
	boolean run() {
		while (true) {
			Piece piece = pending.pollFirst();
			if (piece == null) {
				if (out.size >= stopAt) {
					return true;
				}
				if (!has(next)) {
					settle();
					return false;
				}
				int i = next++;
				if (raw.symbol[i] == Words.HASH &&
						raw.is(i, RawTokens.LINE_START) &&
						raw.is(i, RawTokens.DIRECTIVE)) {
					directive(i);
					continue;
				}
				mark(i);
				if (!env.compiling()) {
					if (env.undecided > 0) {
						skipped(i);
					}
					continue;
				}
				int symbol = raw.symbol[i];
				boolean name = raw.kind[i] == RawTokens.NAME;
				allowance = Math.min(budget - spent, INVOCATION);
				// With nothing left a macro is left as it is written,
				// and there is nothing to go back to.
				boolean left = allowance == 0 && name && env.macro(symbol) != null;
				if (left) {
					starved = true;
					doubt(i, TOO_LARGE);
				}
				if (!name || left || !isSpecial(symbol)) {
					out.add(symbol, raw.kind[i], i, -1);
					if (compiled(symbol)) {
						boundary = false;
						return true;
					}
					continue;
				}
				spentBefore.add(i);
				spentBefore.add(spent);
				invoked = i;
				compiledBefore = out.size;
				doubtsBefore = doubts.size;
				invocationsBefore = invocations.size;
				usesBefore = uses.size;
				bracesBefore = braces;
				bracketsBefore = brackets;
				piece = new Piece(symbol, RawTokens.NAME, i, null, 0, -1, null);
			}
			try {
				step(piece, pending, null);
			} catch (TooLarge e) {
				// Leave the invocation as it is written: its name, and
				// then what follows the name in the text.
				pending.clear();
				out.truncate(compiledBefore);
				doubts.size = doubtsBefore;
				invocations.size = invocationsBefore;
				uses.size = usesBefore;
				starved = true;
				braces = bracesBefore;
				brackets = bracketsBefore;
				next = invoked + 1;
				doubt(invoked, TOO_LARGE);
				out.add(raw.symbol[invoked], RawTokens.NAME, invoked, -1);
				compiled(raw.symbol[invoked]);
			}
			if (pending.isEmpty() && invocations.size > invocationsBefore) {
				// What it expands to may have read on in the text: with
				// "#define DEBUG LOG", the (k) of DEBUG(k).
				invocations.at[invocations.size - 1] = next - 1;
			}
			if (pending.isEmpty() && boundary) {
				boundary = false;
				return true;
			}
		}
	}

	// Counts tokens an expansion makes against what it may make.
	private void charge(int tokens) {
		allowance -= tokens;
		spent = Math.min(budget, spent + tokens);
		if (allowance < 0) {
			throw new TooLarge();
		}
	}

	private boolean has(int index) {
		while (index >= raw.size && !ended) {
			ended = !lexer.next();
		}
		return index < raw.size;
	}

	// Whether a name is more than a name: a macro, a name a
	// conditional that could not be decided may have defined, or one
	// that the language or the app defines.
	private boolean isSpecial(int symbol) {
		return env.known(symbol) != null || symbol == Words.LINE_NUMBER ||
				symbol == Words.FILE_NUMBER || symbol == Words.GL_ES ||
				symbol == Words.VERSION_NUMBER ||
				symbol == Words.PRECISION_HIGH || symbol == Words.SHADER_EDITOR;
	}

	// A name that is no macro, as it is compiled: a name the language
	// or the app defines is its number. __LINE__ and __FILE__ stay as
	// they are spelled: which numbers they are depends on where the
	// text stands in its file, and no condition is decided by them.
	private Piece plain(Piece piece) {
		int symbol = piece.symbol;
		int number = symbol == Words.GL_ES || symbol == Words.SHADER_EDITOR ||
				(symbol == Words.PRECISION_HIGH && env.version >= 300)
				? Words.ONE : symbol == Words.VERSION_NUMBER
				? symbols.of(String.valueOf(env.version), 0,
						String.valueOf(env.version).length())
				: symbol == Words.LINE_NUMBER || symbol == Words.FILE_NUMBER
				? symbol : -1;
		Macro known = env.known(symbol);
		if (known != null && known.guess) {
			// With another outcome of a condition it is a macro.
			guessedMacro(piece.via >= 0 ? piece.via : piece.raw);
		}
		if (number < 0 || (known != null && !known.guess)) {
			return piece;
		}
		use(piece, LANGUAGE);
		return new Piece(number, RawTokens.NUMBER, piece.raw, piece.macro,
				piece.index, piece.via, piece.hide);
	}

	private void use(Piece piece, int as) {
		use(piece.via >= 0 ? piece.via : piece.raw, piece.raw >= 0 ? piece.raw
				: -1 - piece.macro.name, piece.index, as);
	}

	private void use(int at, int where, int index, int as) {
		uses.add(at);
		uses.add(where);
		uses.add(index);
		uses.add(as | (env.undecided > 0 ? GUESS : 0));
	}

	// Takes a token of an arm that is off and may be compiled.
	private void skipped(int index) {
		int symbol = raw.symbol[index];
		if (symbol == Words.LEFT_BRACE || symbol == Words.LEFT_PAREN) {
			++armBraces;
		} else if (symbol == Words.RIGHT_BRACE || symbol == Words.RIGHT_PAREN) {
			armBroken |= --armBraces < 0;
		} else if (raw.kind[index] == RawTokens.NAME &&
				Words.cls(symbol, env.version) == 0) {
			arm.add(env.known(symbol) != null ? ANYTHING : symbol);
			arm.add(armBraces);
		}
	}

	// The arm that is off ends: writes down what it may declare.
	private void settle() {
		boolean whole = armBraces == 0 && !armBroken;
		for (int i = 0; i < arm.size; i += 2) {
			if (!whole || arm.at[i + 1] == 0) {
				maybe.add(out.size);
				maybe.add(whole ? arm.at[i] : ~arm.at[i]);
			}
		}
		arm.size = 0;
		armBraces = 0;
		armBroken = false;
	}

	private void mark(int index) {
		raw.flags[index] |= (env.compiling() ? 0 : RawTokens.OFF) |
				(env.undecided > 0 ? RawTokens.UNDECIDED : 0);
	}

	// With another outcome of a condition the macro may expand to
	// something else, a declaration too.
	private void guessedMacro(int at) {
		guessed = true;
		doubt(at, GUESSED_MACRO);
		if (!numbering) {
			maybe.add(out.size);
			maybe.add(ANYTHING);
		}
	}

	private void doubt(int index, int why) {
		doubts.add(index);
		doubts.add(why);
	}

	// Counts a compiled token; true if an item may end with it.
	private boolean compiled(int symbol) {
		boundary = false;
		if (symbol == Words.LEFT_BRACE) {
			++braces;
		} else if (symbol == Words.RIGHT_BRACE) {
			braces = Math.max(0, braces - 1);
			boundary = braces == 0;
			brackets = boundary ? 0 : brackets;
		} else if (symbol == Words.LEFT_PAREN || symbol == Words.LEFT_BRACKET) {
			++brackets;
		} else if (symbol == Words.RIGHT_PAREN || symbol == Words.RIGHT_BRACKET) {
			brackets = Math.max(0, brackets - 1);
		} else if (symbol == Words.SEMICOLON) {
			boundary = braces == 0 && brackets == 0;
		}
		return boundary;
	}

	// Takes one piece: expands it into the front of input if it names
	// a macro, else passes it on, to sink or, without one, to the
	// compiled tokens. Only without a sink may an invocation's
	// arguments be read on in the text.
	private void step(Piece piece, ArrayDeque<Piece> input, List<Piece> sink) {
		boolean hidden = piece.kind != RawTokens.NAME ||
				Hide.has(piece.hide, piece.symbol);
		Macro macro = hidden ? null : env.macro(piece.symbol);
		int via = piece.via >= 0 ? piece.via : piece.raw;
		if (macro == null) {
			pass(hidden ? piece : plain(piece), sink);
			return;
		}
		charge(1);
		List<List<Piece>> arguments = List.of();
		Hide hide = piece.hide;
		if (macro.function) {
			arguments = arguments(piece, input, sink == null);
			if (arguments == null) {
				pass(piece, sink);
				return;
			}
			if (arguments.size() != macro.parameters.length &&
					!(macro.parameters.length == 0 && arguments.size() == 1 &&
							arguments.get(0).isEmpty())) {
				doubt(via, ARGUMENT_COUNT);
			}
			// A macro is hidden in its expansion only up to where an
			// invocation reads its closing parenthesis behind the
			// expansion's end.
			hide = Hide.both(hide, closer);
		}
		if (sink == null && piece.via < 0) {
			invocations.add(piece.raw);
			invocations.add(next - 1);
		}
		use(piece, MACRO);
		if (macro.pastes) {
			doubt(via, PASTING);
			return;
		}
		if (macro.guess) {
			guessedMacro(via);
		}
		hide = new Hide(macro.name, hide);
		List<Piece> result = new ArrayList<>();
		// Each argument with its own macros expanded, once.
		List<List<Piece>> expanded = new ArrayList<>();
		for (int k = 0; k < macro.body.length; ++k) {
			int parameter = macro.kinds[k] == RawTokens.NAME
					? macro.parameter(macro.body[k]) : -1;
			if (parameter < 0) {
				result.add(new Piece(macro.body[k], macro.kinds[k], -1, macro,
						k, via, hide));
			} else if (parameter < arguments.size()) {
				while (expanded.size() <= parameter) {
					expanded.add(null);
				}
				if (expanded.get(parameter) == null) {
					expanded.set(parameter, expanded(arguments.get(parameter)));
				}
				for (Piece a : expanded.get(parameter)) {
					result.add(new Piece(a.symbol, a.kind, a.raw, a.macro,
							a.index, via, Hide.plus(a.hide, hide)));
				}
				charge(expanded.get(parameter).size());
			}
		}
		charge(macro.body.length);
		for (int k = result.size() - 1; k >= 0; --k) {
			input.addFirst(result.get(k));
		}
	}

	private void pass(Piece piece, List<Piece> sink) {
		if (sink != null) {
			sink.add(piece);
			return;
		}
		if (piece.raw >= 0) {
			out.add(piece.symbol, piece.kind, piece.raw, piece.via);
		} else {
			out.add(piece.symbol, piece.kind, piece.macro.name, piece.index,
					piece.via);
		}
		compiled(piece.symbol);
	}

	// An argument with its own macros expanded, as if nothing followed it.
	private List<Piece> expanded(List<Piece> argument) {
		boolean any = false;
		for (Piece piece : argument) {
			any |= piece.kind == RawTokens.NAME && isSpecial(piece.symbol);
		}
		if (!any) {
			return argument;
		}
		if (nesting == NESTING) {
			throw new TooLarge();
		}
		++nesting;
		try {
			ArrayDeque<Piece> input = new ArrayDeque<>(argument);
			List<Piece> sink = new ArrayList<>();
			for (Piece piece; (piece = input.pollFirst()) != null; ) {
				step(piece, input, sink);
			}
			return sink;
		} finally {
			--nesting;
		}
	}

	// The arguments that follow a macro's name: first in input, then,
	// if it may, on in the text. Null, and nothing taken, if no "("
	// follows or it is not closed. Behind a name that is written in
	// the text the arguments may go over lines; behind one out of a
	// macro they end with the line, as for Mesa.
	private List<List<Piece>> arguments(Piece name, ArrayDeque<Piece> input,
			boolean text) {
		boolean lines = name.via < 0;
		int at = name.via >= 0 ? name.via : name.raw;
		Piece first = input.peekFirst();
		if (first != null) {
			if (first.symbol != Words.LEFT_PAREN) {
				return null;
			}
		} else if (!text || !has(next) || raw.is(next, RawTokens.DIRECTIVE) ||
				raw.symbol[next] != Words.LEFT_PAREN) {
			return null;
		} else if (!lines && raw.is(next, RawTokens.LINE_START)) {
			doubt(at, UNCLOSED_INVOCATION);
			return null;
		}
		List<List<Piece>> arguments = new ArrayList<>();
		List<Piece> argument = new ArrayList<>();
		List<Piece> taken = new ArrayList<>();
		int level = 0;
		// Once input is used up: the raw token that closes the invocation.
		int close = -1;
		while (true) {
			Piece piece = input.pollFirst();
			if (piece != null) {
				taken.add(piece);
			} else {
				if (close < 0 && text) {
					close = closing(level, lines);
				}
				if (close < 0) {
					for (int k = taken.size() - 1; k >= 0; --k) {
						input.addFirst(taken.get(k));
					}
					doubt(at, UNCLOSED_INVOCATION);
					return null;
				}
				mark(next);
				piece = new Piece(raw.symbol[next], raw.kind[next], next, null,
						0, -1, null);
				++next;
			}
			if (piece.symbol == Words.LEFT_PAREN) {
				if (level++ == 0) {
					continue;
				}
			} else if (piece.symbol == Words.RIGHT_PAREN) {
				if (--level == 0) {
					arguments.add(argument);
					closer = piece.hide;
					return arguments;
				}
			} else if (piece.symbol == Words.COMMA && level == 1) {
				arguments.add(argument);
				argument = new ArrayList<>();
				continue;
			}
			argument.add(piece);
		}
	}

	// The raw token that closes an invocation with level parentheses
	// open, from next on; -1 if a directive, the end of the text, too
	// many tokens or, unless the arguments may go over lines, the end
	// of the line comes first. A line does not end where Mesa joins
	// it to the next: from the name of a macro that takes arguments to
	// where its parentheses close, or to another token before one opens.
	private int closing(int level, boolean lines) {
		// Whether a join is open, and how many parentheses are in it.
		boolean joined = false;
		int parens = 0;
		for (int i = next; i < next + ARGUMENTS && has(i) &&
				!raw.is(i, RawTokens.DIRECTIVE) &&
				(lines || joined || !raw.is(i, RawTokens.LINE_START)); ++i) {
			int symbol = raw.symbol[i];
			if (!joined) {
				Macro macro = raw.kind[i] == RawTokens.NAME ? env.macro(symbol)
						: null;
				joined = macro != null && macro.function;
				parens = 0;
			} else if (symbol == Words.LEFT_PAREN) {
				++parens;
			} else {
				parens -= symbol == Words.RIGHT_PAREN ? 1 : 0;
				joined = parens != 0;
			}
			if (symbol == Words.LEFT_PAREN) {
				++level;
			} else if (symbol == Words.RIGHT_PAREN && --level == 0) {
				return i;
			}
		}
		return -1;
	}

	// Directives.

	private void directive(int hash) {
		int end = hash + 1;
		while (has(end) && raw.is(end, RawTokens.DIRECTIVE) &&
				!raw.is(end, RawTokens.LINE_START)) {
			++end;
		}
		next = end;
		directiveAt = out.size;
		int word = end > hash + 1 ? raw.symbol[hash + 1] : -1;
		boolean compiling = env.compiling();
		// Whether the line itself is compiled: a conditional's lines
		// are when the code around it is.
		boolean line = compiling;
		boolean undecided = env.undecided > 0;
		if (word == Words.IF || word == Words.IFDEF || word == Words.IFNDEF ||
				word == Words.ELIF || word == Words.ELSE || word == Words.ENDIF) {
			settle();
		}
		if (word == Words.IF || word == Words.IFDEF || word == Words.IFNDEF) {
			Boolean value = !compiling ? Boolean.FALSE
					: word == Words.IF ? condition(hash + 2, end)
					: defined(hash + 2, end, word == Words.IFNDEF);
			env.push((compiling ? Environment.AROUND : 0) | arm(value));
		} else if (word == Words.ELIF || word == Words.ELSE) {
			int top = env.open == 0 ? Environment.ELSE : env.top();
			if ((top & Environment.ELSE) != 0) {
				doubt(hash, BROKEN_DIRECTIVE);
			} else {
				line = (top & Environment.AROUND) != 0;
				Boolean value = !line || (top & Environment.TAKEN) != 0
						? Boolean.FALSE : word == Words.ELSE ? Boolean.TRUE
						: condition(hash + 2, end);
				env.replace((top & ~Environment.COMPILING) | arm(value) |
						(word == Words.ELSE ? Environment.ELSE : 0));
			}
		} else if (word == Words.ENDIF) {
			if (env.open == 0) {
				doubt(hash, BROKEN_DIRECTIVE);
			} else {
				line = (env.top() & Environment.AROUND) != 0;
				env.pop();
			}
		} else if ((word == Words.DEFINE || word == Words.UNDEF) &&
				hash + 2 < end && !compiling && undecided) {
			// It may be compiled after all: what the name is, is a guess.
			Macro known = env.known(raw.symbol[hash + 2]);
			define(known == null
					? Macro.undefined(raw.symbol[hash + 2], hash + 2, true)
					: known.guessed(hash + 2));
		} else if (compiling && word == Words.DEFINE) {
			define(hash, hash + 2, end, undecided);
		} else if (compiling && word == Words.UNDEF && hash + 2 < end) {
			define(Macro.undefined(raw.symbol[hash + 2], hash + 2, undecided));
		} else if (compiling && word == Words.LINE) {
			// Its macros are expanded, as Mesa does: they are used there.
			expand(hash + 2, end);
		} else if (compiling && word == Words.VERSION && hash + 2 < end) {
			long version = number(raw.symbol[hash + 2]);
			if (version > 0 && version < Integer.MAX_VALUE) {
				env.version = (int) version;
			}
		}
		env.included |= compiling && word == Words.INCLUDE;
		int before = compiling || undecided ? 0 : RawTokens.OFF_BEFORE;
		undecided |= env.undecided > 0;
		for (int i = hash; i < end; ++i) {
			raw.flags[i] |= (line ? 0 : RawTokens.OFF) | before |
					(undecided ? RawTokens.UNDECIDED : 0);
		}
	}

	// What an arm with a condition of value adds to its conditional.
	// One that asked for a name the driver may define stays a guess.
	private int arm(Boolean value) {
		int guess = driver ? Environment.UNDECIDED : 0;
		driver = false;
		return value == null ? Environment.UNDECIDED
				: guess | (value ? Environment.TAKEN | Environment.COMPILING : 0);
	}

	private void define(Macro macro) {
		definitions.add(macro);
		env.define(macro);
	}

	private void define(int hash, int from, int end, boolean guess) {
		if (from >= end || raw.kind[from] != RawTokens.NAME) {
			doubt(hash, BROKEN_DIRECTIVE);
			return;
		}
		int at = from + 1;
		// It takes arguments if the parenthesis stands right behind
		// the name; a line continuation between them is nothing.
		boolean function = at < end && raw.symbol[at] == Words.LEFT_PAREN &&
				!raw.is(at, RawTokens.SPACED);
		Ints parameters = new Ints();
		if (function) {
			for (++at; at < end && raw.symbol[at] != Words.RIGHT_PAREN; ++at) {
				if (raw.kind[at] == RawTokens.NAME) {
					parameters.add(raw.symbol[at]);
				}
			}
			if (at == end) {
				doubt(hash, BROKEN_DIRECTIVE);
			} else {
				++at;
			}
		}
		define(new Macro(raw.symbol[from], from, function, parameters.toArray(),
				Arrays.copyOfRange(raw.symbol, at, end),
				Arrays.copyOfRange(raw.kind, at, end), at, guess));
	}

	// Conditions. Null is "cannot be decided".

	// Whether the condition being read asked whether a name with two
	// underscores in a row is defined, which nothing here defines.
	private boolean driver;

	// Whether the name that is raw token at is defined.
	private Boolean isDefined(int at) {
		int symbol = raw.symbol[at];
		Macro known = env.known(symbol);
		String name = symbols.name(symbol);
		boolean language = symbol == Words.GL_ES ||
				symbol == Words.VERSION_NUMBER || symbol == Words.LINE_NUMBER ||
				symbol == Words.FILE_NUMBER || symbol == Words.SHADER_EDITOR ||
				(symbol == Words.PRECISION_HIGH && env.version >= 300);
		// A name with two underscores in a row a driver may define, and
		// one the text has not defined an include may.
		boolean outside = name.contains("__") || (env.included && known == null);
		if (known != null && known.isDefined()) {
			use(at, at, 0, MACRO);
		} else if (language || name.startsWith("GL_")) {
			use(at, at, 0, LANGUAGE);
		} else {
			use(at, at, 0, outside || (known != null && known.guess) ? GUESS : 0);
		}
		if (known != null && known.guess) {
			return null;
		}
		if (env.macro(symbol) != null || language) {
			return Boolean.TRUE;
		}
		// What only the driver defines starts with GL_. Another it may
		// define is taken as not defined, as Mesa compiles it, and is a
		// guess.
		driver |= outside;
		return name.startsWith("GL_") ? null : Boolean.FALSE;
	}

	private Boolean defined(int from, int end, boolean not) {
		Boolean value = from < end && raw.kind[from] == RawTokens.NAME
				? isDefined(from) : null;
		// An include guard asks nothing of the driver: "#ifndef X" with
		// "#define X" as its next line.
		driver &= !(not && has(end + 2) && raw.is(end + 1, RawTokens.DIRECTIVE) &&
				raw.symbol[end + 1] == Words.DEFINE &&
				raw.symbol[end + 2] == raw.symbol[from]);
		if (value == null || driver) {
			doubt(from - 2, UNDECIDED_CONDITION);
		}
		return value == null ? null : value ^ not;
	}

	// Whether the operands of a #line are expanded: they declare nothing.
	private boolean numbering;

	// Expands the macros of the tokens from to end, for what they use.
	private void expand(int from, int end) {
		ArrayDeque<Piece> input = new ArrayDeque<>();
		for (int i = from; i < end; ++i) {
			input.add(new Piece(raw.symbol[i], raw.kind[i], i, null, 0, -1,
					null));
		}
		allowance = Math.min(budget - spent, INVOCATION);
		List<Piece> out = new ArrayList<>();
		numbering = true;
		try {
			for (Piece piece; (piece = input.pollFirst()) != null; ) {
				step(piece, input, out);
			}
		} catch (TooLarge e) {
			starved = true;
			doubt(from - 2, TOO_LARGE);
			// What was left as written may use any of its macros.
			for (int i = from; i < end; ++i) {
				if (env.macro(raw.symbol[i]) != null) {
					use(i, i, 0, MACRO | GUESS);
				}
			}
		}
		numbering = false;
	}

	// The condition's tokens with its macros expanded, and where in
	// them the reading is. A value may be unknown: a name nothing
	// defines, a name only the driver knows, what does not fit an int.
	// That does not matter where "&&" and "||" do not evaluate it. A
	// condition that cannot be read at all is malformed.
	private List<Piece> condition;
	private int at;
	private boolean unknown;
	private boolean malformed;

	private Boolean condition(int from, int end) {
		ArrayDeque<Piece> input = new ArrayDeque<>();
		for (int i = from; i < end; ++i) {
			if (raw.symbol[i] != Words.DEFINED) {
				input.add(new Piece(raw.symbol[i], raw.kind[i], i, null, 0, -1,
						null));
				continue;
			}
			boolean paren = i + 1 < end && raw.symbol[i + 1] == Words.LEFT_PAREN;
			int name = i + (paren ? 2 : 1);
			Boolean value = name < end && raw.kind[name] == RawTokens.NAME
					? isDefined(name) : null;
			// A number, or for what cannot be told the word itself.
			input.add(value == null
					? new Piece(Words.DEFINED, RawTokens.INVALID, i, null, 0, -1,
							null)
					: new Piece(value ? Words.ONE : Words.ZERO, RawTokens.NUMBER,
							i, null, 0, -1, null));
			i = name + (paren ? 1 : 0);
		}
		condition = new ArrayList<>();
		allowance = Math.min(budget - spent, INVOCATION);
		guessed = false;
		unknown = false;
		malformed = from >= end;
		int doubtsBefore = doubts.size;
		try {
			for (Piece piece; (piece = input.pollFirst()) != null; ) {
				step(piece, input, condition);
			}
		} catch (TooLarge e) {
			starved = true;
			doubt(from - 2, TOO_LARGE);
		}
		at = 0;
		long value = binary(1, 0);
		boolean undecided = unknown || malformed || guessed ||
				at != condition.size() || doubts.size > doubtsBefore;
		if (undecided || driver) {
			doubt(from - 2, UNDECIDED_CONDITION);
		}
		return undecided ? null : value != 0;
	}

	private long binary(int level, int depth) {
		if (level > Words.LEVELS) {
			return unary(depth);
		}
		long left = binary(level + 1, depth);
		while (at < condition.size() &&
				Words.level(condition.get(at).symbol) == level) {
			String operator = symbols.name(condition.get(at++).symbol);
			// The right side of "||" behind what is true, and of "&&"
			// behind what is false, is not evaluated.
			boolean idle = !unknown && (operator.equals("||") ? left != 0
					: operator.equals("&&") && left == 0);
			long right = binary(level + 1, depth);
			unknown &= !idle;
			switch (operator) {
				case "||" -> left = left != 0 || right != 0 ? 1 : 0;
				case "&&" -> left = left != 0 && right != 0 ? 1 : 0;
				case "|" -> left |= right;
				case "^" -> left ^= right;
				case "&" -> left &= right;
				case "==" -> left = left == right ? 1 : 0;
				case "!=" -> left = left != right ? 1 : 0;
				case "<" -> left = left < right ? 1 : 0;
				case ">" -> left = left > right ? 1 : 0;
				case "<=" -> left = left <= right ? 1 : 0;
				case ">=" -> left = left >= right ? 1 : 0;
				case "<<", ">>" -> {
					if (right < 0 || right > 31) {
						unknown |= !idle;
					} else {
						left = operator.equals("<<") ? left << right : left >> right;
					}
				}
				case "+" -> left += right;
				case "-" -> left -= right;
				case "*" -> left *= right;
				default -> {
					if (right == 0) {
						unknown = true;
					} else {
						left = operator.equals("/") ? left / right : left % right;
					}
				}
			}
			// A value an int does not hold is the compiler's to say.
			unknown |= left != (int) left;
		}
		return left;
	}

	private long unary(int depth) {
		if (at >= condition.size() || depth > 64) {
			malformed = true;
			return 0;
		}
		Piece piece = condition.get(at++);
		int symbol = piece.symbol;
		if (symbol == Words.NOT) {
			return unary(depth + 1) == 0 ? 1 : 0;
		} else if (symbol == Words.MINUS) {
			return -unary(depth + 1);
		} else if (symbol == Words.PLUS) {
			return unary(depth + 1);
		} else if (symbol == Words.COMPLEMENT) {
			return ~unary(depth + 1);
		} else if (symbol == Words.LEFT_PAREN) {
			long value = binary(1, depth + 1);
			if (at < condition.size() &&
					condition.get(at).symbol == Words.RIGHT_PAREN) {
				++at;
			} else {
				malformed = true;
			}
			return value;
		} else if (piece.kind == RawTokens.NUMBER) {
			long value = number(symbol);
			if (value < 0 || value > Integer.MAX_VALUE) {
				// __LINE__, a number with a point, one beyond an int.
				unknown = true;
				return 0;
			}
			return value;
		} else if (piece.kind == RawTokens.NAME || symbol == Words.DEFINED) {
			// A name nothing defines, or that only the driver knows.
			unknown = true;
			return 0;
		}
		malformed = true;
		return 0;
	}

	// The value of an integer as it is spelled, or -1.
	private long number(int symbol) {
		String digits = symbols.name(symbol);
		if (digits.endsWith("u") || digits.endsWith("U")) {
			digits = digits.substring(0, digits.length() - 1);
		}
		try {
			return Long.decode(digits);
		} catch (NumberFormatException e) {
			return -1;
		}
	}
}
