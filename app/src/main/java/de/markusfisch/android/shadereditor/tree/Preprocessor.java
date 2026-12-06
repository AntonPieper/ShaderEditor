package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Runs the directives of a text as a compiler does and marks every token in
// an arm that is not compiled OFF, and UNDECIDED where that depends on a
// condition it cannot decide. It never refuses: what it cannot do as written
// it writes down as a doubt.
final class Preprocessor {
	// Why a directive was not read as written; see doubts.
	static final int UNDECIDED_CONDITION = 1;
	static final int UNCLOSED_INVOCATION = 2;
	static final int ARGUMENT_COUNT = 3;
	static final int PASTING = 4;
	static final int TOO_LARGE = 5;
	static final int BROKEN_DIRECTIVE = 6;
	static final int GUESSED_MACRO = 7;

	// Tokens the expansions of a text may make, and those of one condition;
	// how deep arguments may nest. They bound the work a macro bomb makes.
	static final int BUDGET = 1 << 20;
	private static final int INVOCATION = 1 << 17;
	private static final int NESTING = 32;

	// A condition would make more tokens than it may. It is only a way out
	// of the expansion, so it takes no stack trace.
	private static final class TooLarge extends RuntimeException {
		@Override
		public Throwable fillInStackTrace() {
			return this;
		}
	}

	// A token of a condition on its way through expansion. via is the raw
	// token it is written at or the name of the outermost invocation it
	// came through.
	private record Piece(int symbol, byte kind, int via, Hide hide) {
	}

	// The macros a piece is inside the expansion of.
	private record Hide(int name, Hide rest) {
		static boolean has(Hide hide, int name) {
			for (; hide != null; hide = hide.rest) {
				if (hide.name == name) {
					return true;
				}
			}
			return false;
		}

		static Hide both(Hide a, Hide b) {
			Hide both = null;
			for (; a != null; a = a.rest) {
				if (has(b, a.name)) {
					both = new Hide(a.name, both);
				}
			}
			return both;
		}

		static Hide plus(Hide a, Hide b) {
			for (; b != null; b = b.rest) {
				if (!has(a, b.name)) {
					a = new Hide(b.name, a);
				}
			}
			return a;
		}
	}

	// Pairs: a raw token and why it was not read as written.
	final Ints doubts = new Ints();

	private final Lexer lexer;
	private final RawTokens raw;
	private final Environment env = new Environment();
	private final Symbols symbols;
	// The raw token to read next, and whether the text has ended.
	private int next;
	private boolean ended;
	// What the condition being read may still make, and what all have.
	private int allowance;
	private int spent;
	private int nesting;
	// Whether a macro that is only a guess was expanded.
	private boolean guessed;
	// The hide set of the parenthesis that closed the last arguments.
	private Hide closer;

	Preprocessor(Lexer lexer, RawTokens raw, Symbols symbols) {
		this.lexer = lexer;
		this.raw = raw;
		this.symbols = symbols;
	}

	// Reads the whole text.
	void run() {
		while (has(next)) {
			int i = next++;
			if (raw.symbol[i] == Words.HASH &&
					raw.is(i, RawTokens.LINE_START) &&
					raw.is(i, RawTokens.DIRECTIVE)) {
				directive(i);
			} else {
				raw.flags[i] |= (env.compiling() ? 0 : RawTokens.OFF) |
						(env.undecided > 0 ? RawTokens.UNDECIDED : 0);
			}
		}
	}

	private boolean has(int index) {
		while (index >= raw.size && !ended) {
			ended = !lexer.next();
		}
		return index < raw.size;
	}

	private void charge(int tokens) {
		allowance -= tokens;
		spent = Math.min(BUDGET, spent + tokens);
		if (allowance < 0) {
			throw new TooLarge();
		}
	}

	// Whether a name is more than a name: a macro, a name a conditional that
	// could not be decided may have defined, or one that the language or
	// the app defines.
	private boolean isSpecial(int symbol) {
		return env.known(symbol) != null || symbol == Words.LINE_NUMBER ||
				symbol == Words.FILE_NUMBER || symbol == Words.GL_ES ||
				symbol == Words.VERSION_NUMBER ||
				symbol == Words.PRECISION_HIGH || symbol == Words.SHADER_EDITOR;
	}

	// A name that is no macro, as a condition reads it: a name the language
	// or the app defines is its number. __LINE__ and __FILE__ stay as they
	// are spelled, so no condition is decided by them.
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
		if (known != null && known.guess()) {
			// With another outcome of a condition it is a macro.
			guessedMacro(piece.via);
		}
		if (number < 0 || (known != null && !known.guess())) {
			return piece;
		}
		return new Piece(number, RawTokens.NUMBER, piece.via, piece.hide);
	}

	private void guessedMacro(int at) {
		guessed = true;
		doubt(at, GUESSED_MACRO);
	}

	private void doubt(int index, int why) {
		doubts.add(index);
		doubts.add(why);
	}

	// Takes one piece: expands it into the front of input if it names a
	// macro, else passes it on to sink.
	private void step(Piece piece, ArrayDeque<Piece> input, List<Piece> sink) {
		boolean hidden = piece.kind != RawTokens.NAME ||
				Hide.has(piece.hide, piece.symbol);
		Macro macro = hidden ? null : env.macro(piece.symbol);
		if (macro == null) {
			sink.add(hidden ? piece : plain(piece));
			return;
		}
		charge(1);
		List<List<Piece>> arguments = List.of();
		Hide hide = piece.hide;
		if (macro.function()) {
			arguments = arguments(piece, input);
			if (arguments == null) {
				sink.add(piece);
				return;
			}
			if (arguments.size() != macro.parameters().length &&
					!(macro.parameters().length == 0 && arguments.size() == 1 &&
							arguments.get(0).isEmpty())) {
				doubt(piece.via, ARGUMENT_COUNT);
			}
			// A macro is hidden in its expansion only up to where an
			// invocation reads its closing parenthesis behind the
			// expansion's end.
			hide = Hide.both(hide, closer);
		}
		if (macro.pastes()) {
			doubt(piece.via, PASTING);
			return;
		}
		if (macro.guess()) {
			guessedMacro(piece.via);
		}
		hide = new Hide(macro.name(), hide);
		List<Piece> result = new ArrayList<>();
		// Each argument with its own macros expanded, once.
		List<List<Piece>> expanded = new ArrayList<>();
		for (int k = 0; k < macro.body().length; ++k) {
			int parameter = macro.kinds()[k] == RawTokens.NAME
					? macro.parameter(macro.body()[k]) : -1;
			if (parameter < 0) {
				result.add(new Piece(macro.body()[k], macro.kinds()[k],
						piece.via, hide));
			} else if (parameter < arguments.size()) {
				while (expanded.size() <= parameter) {
					expanded.add(null);
				}
				if (expanded.get(parameter) == null) {
					expanded.set(parameter, expanded(arguments.get(parameter)));
				}
				for (Piece a : expanded.get(parameter)) {
					result.add(new Piece(a.symbol, a.kind, piece.via,
							Hide.plus(a.hide, hide)));
				}
				charge(expanded.get(parameter).size());
			}
		}
		charge(macro.body().length);
		for (int k = result.size() - 1; k >= 0; --k) {
			input.addFirst(result.get(k));
		}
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

	// The arguments that follow a macro's name in input; null, and nothing
	// taken, if no "(" follows or it is not closed.
	private List<List<Piece>> arguments(Piece name, ArrayDeque<Piece> input) {
		Piece first = input.peekFirst();
		if (first == null || first.symbol != Words.LEFT_PAREN) {
			return null;
		}
		List<List<Piece>> arguments = new ArrayList<>();
		List<Piece> argument = new ArrayList<>();
		List<Piece> taken = new ArrayList<>();
		int level = 0;
		while (true) {
			Piece piece = input.pollFirst();
			if (piece == null) {
				for (int k = taken.size() - 1; k >= 0; --k) {
					input.addFirst(taken.get(k));
				}
				doubt(name.via, UNCLOSED_INVOCATION);
				return null;
			}
			taken.add(piece);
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

	private void directive(int hash) {
		int end = hash + 1;
		while (has(end) && raw.is(end, RawTokens.DIRECTIVE) &&
				!raw.is(end, RawTokens.LINE_START)) {
			++end;
		}
		next = end;
		int word = end > hash + 1 ? raw.symbol[hash + 1] : -1;
		boolean compiling = env.compiling();
		// Whether the line itself is compiled: a conditional's lines are
		// when the code around it is.
		boolean line = compiling;
		boolean undecided = env.undecided > 0;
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
			env.define(known == null
					? Macro.undefined(raw.symbol[hash + 2], true)
					: known.guessed());
		} else if (compiling && word == Words.DEFINE) {
			define(hash, hash + 2, end, undecided);
		} else if (compiling && word == Words.UNDEF && hash + 2 < end) {
			env.define(Macro.undefined(raw.symbol[hash + 2], undecided));
		} else if (compiling && word == Words.VERSION && hash + 2 < end) {
			long version = number(raw.symbol[hash + 2]);
			if (version > 0 && version < Integer.MAX_VALUE) {
				env.version = (int) version;
			}
		}
		int before = compiling || undecided ? 0 : RawTokens.OFF_BEFORE;
		undecided |= env.undecided > 0;
		for (int i = hash; i < end; ++i) {
			raw.flags[i] |= (line ? 0 : RawTokens.OFF) | before |
					(undecided ? RawTokens.UNDECIDED : 0);
		}
	}

	// What an arm with a condition of value adds to its conditional. One
	// that asked for a name the driver may define stays a guess.
	private int arm(Boolean value) {
		int guess = driver ? Environment.UNDECIDED : 0;
		driver = false;
		return value == null ? Environment.UNDECIDED
				: guess | (value ? Environment.TAKEN | Environment.COMPILING : 0);
	}

	private void define(int hash, int from, int end, boolean guess) {
		if (from >= end || raw.kind[from] != RawTokens.NAME) {
			doubt(hash, BROKEN_DIRECTIVE);
			return;
		}
		int at = from + 1;
		// It takes arguments if the parenthesis stands right behind the
		// name; a line continuation between them is nothing.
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
		env.define(new Macro(raw.symbol[from], function,
				parameters.toArray(), Arrays.copyOfRange(raw.symbol, at, end),
				Arrays.copyOfRange(raw.kind, at, end), guess));
	}

	// Conditions. Null is "cannot be decided".

	// Whether the condition being read asked whether a name with two
	// underscores in a row is defined, which nothing here defines.
	private boolean driver;

	private Boolean isDefined(int at) {
		int symbol = raw.symbol[at];
		Macro known = env.known(symbol);
		String name = symbols.name(symbol);
		if (known != null && known.guess()) {
			return null;
		}
		if (env.macro(symbol) != null || symbol == Words.GL_ES ||
				symbol == Words.VERSION_NUMBER || symbol == Words.LINE_NUMBER ||
				symbol == Words.FILE_NUMBER || symbol == Words.SHADER_EDITOR ||
				(symbol == Words.PRECISION_HIGH && env.version >= 300)) {
			return Boolean.TRUE;
		}
		// What only the driver defines starts with GL_. Another it may
		// define is taken as not defined, as Mesa compiles it, and is a
		// guess.
		driver |= name.contains("__");
		return name.startsWith("GL_") ? null : Boolean.FALSE;
	}

	private Boolean defined(int from, int end, boolean not) {
		Boolean value = from < end && raw.kind[from] == RawTokens.NAME
				? isDefined(from) : null;
		// An include guard asks nothing of the driver: "#ifndef X" with
		// "#define X" as its next line.
		driver &= !(not && has(end + 2) &&
				raw.is(end + 1, RawTokens.DIRECTIVE) &&
				raw.symbol[end + 1] == Words.DEFINE &&
				raw.symbol[end + 2] == raw.symbol[from]);
		if (value == null || driver) {
			doubt(from - 2, UNDECIDED_CONDITION);
		}
		return value == null ? null : value ^ not;
	}

	// The condition's tokens with its macros expanded, and where in them
	// the reading is. A value may be unknown: a name nothing defines, a
	// name only the driver knows, what does not fit an int. That does not
	// matter where "&&" and "||" do not evaluate it. A condition that
	// cannot be read at all is malformed.
	private List<Piece> condition;
	private int at;
	private boolean unknown;
	private boolean malformed;

	private Boolean condition(int from, int end) {
		ArrayDeque<Piece> input = new ArrayDeque<>();
		for (int i = from; i < end; ++i) {
			if (raw.symbol[i] != Words.DEFINED) {
				input.add(new Piece(raw.symbol[i], raw.kind[i], i, null));
				continue;
			}
			boolean paren = i + 1 < end &&
					raw.symbol[i + 1] == Words.LEFT_PAREN;
			int name = i + (paren ? 2 : 1);
			Boolean value = name < end && raw.kind[name] == RawTokens.NAME
					? isDefined(name) : null;
			// A number, or for what cannot be told the word itself.
			input.add(value == null
					? new Piece(Words.DEFINED, RawTokens.INVALID, i, null)
					: new Piece(value ? Words.ONE : Words.ZERO,
							RawTokens.NUMBER, i, null));
			i = name + (paren ? 1 : 0);
		}
		condition = new ArrayList<>();
		allowance = Math.min(BUDGET - spent, INVOCATION);
		guessed = false;
		unknown = false;
		malformed = from >= end;
		int doubtsBefore = doubts.size;
		try {
			for (Piece piece; (piece = input.pollFirst()) != null; ) {
				step(piece, input, condition);
			}
		} catch (TooLarge e) {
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
						left = operator.equals("<<")
								? left << right : left >> right;
					}
				}
				case "+" -> left += right;
				case "-" -> left -= right;
				case "*" -> left *= right;
				default -> {
					if (right == 0) {
						unknown = true;
					} else {
						left = operator.equals("/")
								? left / right : left % right;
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
