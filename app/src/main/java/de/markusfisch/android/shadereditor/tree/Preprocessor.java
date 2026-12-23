package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;
import java.util.BitSet;

// Runs the directives of a text as a compiler does, to tell which lines it
// leaves out. Where that depends on the driver, or on what this does not
// read (a macro with arguments in a condition), nothing is left out.
public final class Preprocessor {
	// What the conditions of one text may expand to, and how deep a macro
	// may lead to the next one. They bound the work a macro bomb makes.
	private static final int BUDGET = 1 << 16;
	private static final int DEPTH = 32;

	private final Symbols symbols = new Symbols();
	private final RawTokens raw = new RawTokens();
	private final Environment env = new Environment();
	private final String text;
	// The first "#" of a directive a compiler refuses.
	private int broken = Integer.MAX_VALUE;
	private int budget = BUDGET;

	private Preprocessor(String text) {
		this.text = text;
		Lexer lexer = new Lexer(text, symbols, raw);
		while (lexer.next()) {
			// The tokens are in raw.
		}
		for (int i = 0; i < raw.size; ) {
			if (raw.symbol[i] == Words.HASH &&
					raw.is(i, RawTokens.LINE_START) &&
					raw.is(i, RawTokens.DIRECTIVE)) {
				i = directive(i);
			} else {
				raw.flags[i++] |= (env.compiling() ? 0 : RawTokens.OFF) |
						(env.undecided > 0 ? RawTokens.UNDECIDED : 0);
			}
		}
	}

	// The lines, from 0, that a compiler surely leaves out of text: those in
	// an arm that is off and in no conditional that could not be decided. A
	// line without a token goes with the token after it. From a directive a
	// compiler refuses on none is.
	public static BitSet offLines(String text) {
		return new Preprocessor(text).offLines();
	}

	private BitSet offLines() {
		BitSet off = new BitSet();
		int line = 0;
		// Where the first line not told yet starts.
		int next = 0;
		for (int t = 0; t < raw.size && t < broken; ++t) {
			int start = raw.start[t];
			while (next <= start) {
				int end = next;
				for (char c; end < text.length() &&
						(c = text.charAt(end)) != '\n' && c != '\r'; ) {
					++end;
				}
				// A line the token is on, else one before it, which ends the
				// code before a directive.
				boolean on = start <= end;
				off.set(line++, on || !raw.is(t, RawTokens.DIRECTIVE)
						? raw.is(t, RawTokens.OFF) &&
								!raw.is(t, RawTokens.UNDECIDED)
						: raw.is(t, RawTokens.OFF_BEFORE));
				// "\r\n" and "\n\r" are one line end, as for Lexer.
				next = end + 1 < text.length() && text.charAt(end + 1) ==
						(text.charAt(end) == '\r' ? '\n' : '\r')
						? end + 2 : end + 1;
			}
		}
		return off;
	}

	// Runs the directive that starts at hash; returns the token behind it.
	private int directive(int hash) {
		int end = hash + 1;
		while (end < raw.size && raw.is(end, RawTokens.DIRECTIVE) &&
				!raw.is(end, RawTokens.LINE_START)) {
			++end;
		}
		int word = end > hash + 1 ? raw.symbol[hash + 1] : -1;
		int name = hash + 2 < end ? raw.symbol[hash + 2] : -1;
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
				broken = Math.min(broken, hash);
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
				broken = Math.min(broken, hash);
			} else {
				line = (env.top() & Environment.AROUND) != 0;
				env.pop();
			}
		} else if (!compiling && undecided && name >= 0 &&
				(word == Words.DEFINE || word == Words.UNDEF)) {
			// It may be compiled after all: what the name is, is a guess.
			Macro known = env.known(name);
			env.define(known == null
					? Macro.undefined(name, true) : known.guessed());
		} else if (compiling && word == Words.DEFINE) {
			define(hash, end, undecided);
		} else if (compiling && word == Words.UNDEF && name >= 0) {
			env.define(Macro.undefined(name, undecided));
		} else if (compiling && word == Words.VERSION && name >= 0) {
			long version = number(name);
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
		return end;
	}

	// What an arm with a condition of value adds to its conditional. One
	// that asked for a name the driver may define stays a guess.
	private int arm(Boolean value) {
		int guess = driver ? Environment.UNDECIDED : 0;
		driver = false;
		return value == null ? Environment.UNDECIDED
				: guess | (value ? Environment.TAKEN | Environment.COMPILING : 0);
	}

	private void define(int hash, int end, boolean guess) {
		int at = hash + 2;
		if (at >= end || raw.kind[at] != RawTokens.NAME) {
			broken = Math.min(broken, hash);
			return;
		}
		int name = raw.symbol[at++];
		// It takes arguments if the parenthesis stands right behind the
		// name; a line continuation between them is nothing.
		boolean function = at < end && raw.symbol[at] == Words.LEFT_PAREN &&
				!raw.is(at, RawTokens.SPACED);
		if (function) {
			while (at < end && raw.symbol[at] != Words.RIGHT_PAREN) {
				++at;
			}
			if (at++ == end) {
				broken = Math.min(broken, hash);
				return;
			}
		}
		env.define(new Macro(name, function,
				Arrays.copyOfRange(raw.symbol, at, end), guess));
	}

	// Conditions. Null is "cannot be decided".

	// Whether the condition being read asked whether a name with two
	// underscores in a row is defined, which nothing here defines.
	private boolean driver;

	private Boolean isDefined(int symbol) {
		Macro known = env.known(symbol);
		if (known != null && known.guess()) {
			return null;
		}
		if (env.macro(symbol) != null || isBuiltin(symbol)) {
			return Boolean.TRUE;
		}
		// What only the driver defines starts with GL_. Another it may
		// define is taken as not defined, as Mesa compiles it, and is a
		// guess.
		String name = symbols.name(symbol);
		driver |= name.contains("__");
		return name.startsWith("GL_") ? null : Boolean.FALSE;
	}

	private boolean isBuiltin(int symbol) {
		return symbol == Words.GL_ES || symbol == Words.VERSION_NUMBER ||
				symbol == Words.LINE_NUMBER || symbol == Words.FILE_NUMBER ||
				symbol == Words.SHADER_EDITOR ||
				(symbol == Words.PRECISION_HIGH && env.version >= 300);
	}

	private Boolean defined(int from, int end, boolean not) {
		Boolean value = from < end && raw.kind[from] == RawTokens.NAME
				? isDefined(raw.symbol[from]) : null;
		// An include guard asks nothing of the driver: "#ifndef X" with
		// "#define X" as its next line.
		driver &= !(not && end + 2 < raw.size &&
				raw.is(end + 1, RawTokens.DIRECTIVE) &&
				raw.symbol[end + 1] == Words.DEFINE &&
				raw.symbol[end + 2] == raw.symbol[from]);
		return value == null ? null : value ^ not;
	}

	// The condition's symbols with its macros expanded, and where in them
	// the reading is. A value may be unknown: a name nothing defines, a
	// name only the driver knows, what does not fit an int. That does not
	// matter where "&&" and "||" do not evaluate it.
	private Ints condition;
	private int at;
	private boolean unknown;
	// The condition cannot be read, or its reading is only a guess.
	private boolean unreadable;
	private final BitSet expanding = new BitSet();

	private Boolean condition(int from, int end) {
		condition = new Ints();
		unknown = false;
		unreadable = from >= end;
		for (int i = from; i < end; ++i) {
			if (raw.symbol[i] != Words.DEFINED) {
				expand(raw.symbol[i], 0);
				continue;
			}
			boolean paren = i + 1 < end &&
					raw.symbol[i + 1] == Words.LEFT_PAREN;
			int name = i + (paren ? 2 : 1);
			Boolean value = name < end && raw.kind[name] == RawTokens.NAME
					? isDefined(raw.symbol[name]) : null;
			// A number, or for what cannot be told the word itself.
			condition.add(value == null
					? Words.DEFINED : value ? Words.ONE : Words.ZERO);
			i = name + (paren ? 1 : 0);
		}
		at = 0;
		long value = binary(1, 0);
		return unknown || unreadable || at != condition.size
				? null : value != 0;
	}

	// Adds what a symbol of a condition stands for: the text of a macro
	// without arguments, the number of a name the language or the app
	// defines, else itself.
	private void expand(int symbol, int depth) {
		Macro known = env.known(symbol);
		if (known != null && known.guess()) {
			// With another outcome of a condition it is another thing.
			unreadable = true;
		}
		if (known != null && known.isDefined() && !known.function() &&
				!expanding.get(symbol)) {
			budget -= known.body().length + 1;
			if (budget < 0 || depth == DEPTH) {
				unreadable = true;
				return;
			}
			expanding.set(symbol);
			for (int part : known.body()) {
				expand(part, depth + 1);
			}
			expanding.clear(symbol);
		} else if (known == null || !known.isDefined()) {
			// __LINE__ and __FILE__ stay as they are spelled, so no
			// condition is decided by them.
			condition.add(symbol == Words.GL_ES ||
					symbol == Words.SHADER_EDITOR ||
					(symbol == Words.PRECISION_HIGH && env.version >= 300)
					? Words.ONE : symbol == Words.VERSION_NUMBER
					? symbols.of(String.valueOf(env.version)) : symbol);
		} else {
			condition.add(symbol);
		}
	}

	private long binary(int level, int depth) {
		if (level > Words.LEVELS) {
			return unary(depth);
		}
		long left = binary(level + 1, depth);
		while (at < condition.size &&
				Words.level(condition.at[at]) == level) {
			String operator = symbols.name(condition.at[at++]);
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
		if (at >= condition.size || depth > 64) {
			unreadable = true;
			return 0;
		}
		int symbol = condition.at[at++];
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
			if (at < condition.size &&
					condition.at[at] == Words.RIGHT_PAREN) {
				++at;
			} else {
				unreadable = true;
			}
			return value;
		}
		long value = number(symbol);
		if (value < 0 || value > Integer.MAX_VALUE) {
			// A name nothing defines or only the driver knows, a number
			// with a point or beyond an int.
			unknown = true;
			return 0;
		}
		return value;
	}

	// The value of an integer as it is spelled, or -1.
	private long number(int symbol) {
		String digits = symbols.name(symbol);
		if (digits.isEmpty() || !Character.isDigit(digits.charAt(0))) {
			return -1;
		}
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
