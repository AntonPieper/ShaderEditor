package de.markusfisch.android.shadereditor.tuning;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;

/**
 * Makes the number that is tuned, or the colour it is in, a control (SPEC
 * 3.3): a constant that is this number alone gets the {@code #pragma se
 * control} line above it; a {@code #define} that is becomes such a constant;
 * for any other number a new constant stands after the controls before it,
 * else after the head of the file, and its name where the number was.
 *
 * @param constant the control's constant
 * @param edits    what changes in the text, from its end to its start; none
 *                 where the number is a control already
 */
public record ToControl(@NonNull String constant, @NonNull List<Edit> edits) {
	record Edit(int from, int to, @NonNull String text) {
	}

	private static final Pattern CONSTANT = Pattern.compile(
			"([ \\t]*)const\\s+(?:(?:lowp|mediump|highp)\\s+)?" +
					"(float|int|vec3)\\s+(\\w+)\\s*=\\s*([^;]*?)\\s*;\\s*");
	private static final Pattern DEFINE = Pattern.compile(
			"[ \\t]*(#\\s*define\\s+(\\w+)\\s+\\(?\\s*(\\S+?)(?:\\s*\\))?)\\s*");
	private static final Pattern PRAGMA = Pattern.compile(
			"\\s*#\\s*pragma\\s+se\\s+control\\b.*");
	// What a file begins with: a constant before it may lack a precision.
	private static final Pattern HEAD = Pattern.compile(
			"\\s*(?:precision|uniform|in|out|varying|attribute|layout|flat|" +
					"smooth|centroid|invariant|buffer|shared)\\b.*");
	private static final Pattern ASSIGNED = Pattern.compile(
			"\\s*(?:(?:const|lowp|mediump|highp)\\s+)*(?:[A-Za-z]\\w*\\s+)?" +
					"([A-Za-z_]\\w*)(?:\\s*\\[[^\\]]*])?(?:\\s*\\.\\s*\\w+)?" +
					"\\s*[-+*/%&|^]?=(?!=).*", Pattern.DOTALL);
	private static final Pattern FUNCTION = Pattern.compile(
			"^[ \\t]*(?:(?:lowp|mediump|highp)\\s+)?[A-Za-z]\\w*\\s+" +
					"([A-Za-z_]\\w*)\\s*\\(([^;{}()]*)\\)\\s*\\{",
			Pattern.MULTILINE);
	private static final Pattern WORD = Pattern.compile("[A-Za-z_]\\w*");
	private static final BigDecimal TWO = BigDecimal.valueOf(2);
	private static final BigDecimal MOST = new BigDecimal("3.4e38");
	private static final BigDecimal MOST_INT = BigDecimal.valueOf(
			Integer.MAX_VALUE);
	private static final String[] PARTS = {"_X", "_Y", "_Z", "_W"};

	/**
	 * What makes the number at offset a control, or null where it can be
	 * none: an array's size or index, the step of a for, a case, a
	 * layout, a uint, a colour's part outside 0 to 1.
	 *
	 * @param colour the whole vec3, or the first three of a vec4
	 * @param start  what the number was before it was tuned: in the range
	 * @param name   typed for it, or null for one from the code around it
	 * @param taken  words of the other files of the shader
	 */
	@Nullable
	public static ToControl of(@NonNull String text, int offset,
			boolean colour, @NonNull BigDecimal start, @Nullable String name,
			@NonNull Set<String> taken) {
		TunedPlace place = TunedPlace.at(text, offset);
		if (place == null || place.type == Tuning.Type.UINT) {
			return null;
		}
		return new Maker(text, place, start, name, taken).make(colour);
	}

	/** Change document, as one step of Undo. */
	public void apply(@NonNull Document document) {
		document.beginBatch();
		try {
			for (Edit edit : edits) {
				document.replace(edit.from(), edit.to(), Text.of(edit.text()));
			}
		} finally {
			document.endBatch();
		}
	}

	private static final class Maker {
		private final String text;
		// The text with its comments blanked, at the same offsets.
		private final String code;
		private final String[] lines;
		private final int[] starts;
		private final PreprocessorScan scan;
		private final TunedPlace place;
		private final BigDecimal start;
		@Nullable
		private final String typed;
		private final Set<String> taken;
		// The number's or the colour's place, and its value as written.
		private int from;
		private int to;
		private String value;
		private String type;

		Maker(String text, TunedPlace place, BigDecimal start,
				@Nullable String typed, Set<String> taken) {
			this.text = text;
			this.place = place;
			this.start = start;
			this.typed = typed == null ? null : typed.replace('"', '\'')
					.replaceAll("\\s+", " ").trim();
			this.taken = taken;
			code = PreprocessorScan.code(text);
			lines = text.split("\n", -1);
			starts = new int[lines.length];
			for (int i = 1; i < lines.length; ++i) {
				starts[i] = starts[i - 1] + lines[i - 1].length() + 1;
			}
			scan = PreprocessorScan.scan(Arrays.asList(lines), null);
		}

		@Nullable
		ToControl make(boolean colour) {
			if (!(colour ? readColour() : readNumber()) || isFixed()) {
				return null;
			}
			int line = lineOf(from);
			Matcher constant = CONSTANT.matcher(code(line));
			boolean alone = constant.matches();
			if (alone && isMarked(line)) {
				return new ToControl(constant.group(3), List.of());
			}
			if (alone && isTop(line) && constant.group(2).equals(type) &&
					starts[line] + constant.start(4) == from &&
					starts[line] + constant.end(4) == to) {
				String name = constant.group(3);
				return isSize(name) ? null : new ToControl(name, List.of(
						new Edit(from, to, value),
						new Edit(starts[line], starts[line],
								constant.group(1) + pragma(name) + "\n")));
			}
			Matcher define = DEFINE.matcher(code(line));
			if (define.matches() && starts[line] + define.start(3) == from &&
					starts[line] + define.end(3) == to) {
				String name = define.group(2);
				return canBeConstant(name, line) ? new ToControl(name,
						List.of(new Edit(starts[line] + define.start(1),
								starts[line] + define.end(1),
								pragma(name) + "\n" + declaration(name))))
						: null;
			}
			return added(line);
		}

		// A new constant, and its name where the number was.
		@Nullable
		private ToControl added(int line) {
			int at = behindControls(line);
			boolean first = at < 0;
			if (first) {
				at = behindHead(line);
			}
			if (at < 0) {
				return null;
			}
			String name = free(typed != null ? snake(typed) : proposed());
			String above = first && at > 0 && !lines[at - 1].trim().isEmpty()
					? "\n" : "";
			String below = first && !lines[at].trim().isEmpty() ? "\n" : "";
			boolean joins = from > 0 && Character.isLetterOrDigit(
					text.charAt(from - 1));
			var used = new Edit(from, to, (joins ? " " : "") + name);
			var declared = new Edit(starts[at], starts[at], above +
					pragma(name) + "\n" + declaration(name) + "\n" + below);
			// A macro may stand above the constant it brings.
			return new ToControl(name, starts[at] > from
					? List.of(declared, used)
					: List.of(used, declared));
		}

		private boolean readNumber() {
			from = place.signStart;
			to = place.end;
			boolean flat = place.type == Tuning.Type.FLOAT;
			type = flat ? "float" : "int";
			value = !flat ? place.value.toPlainString()
					: LiteralText.type(place.literal) == Tuning.Type.FLOAT
					? place.literalWithSign()
					: place.literalWithSign() + ".0";
			return place.value.abs().compareTo(flat ? MOST : MOST_INT) <= 0;
		}

		private boolean readColour() {
			TunedPlace.Vector vector = place.vector();
			if (vector == null || !vector.type().matches("vec[34]")) {
				return false;
			}
			List<String> parts = new ArrayList<>();
			for (TunedPlace part : vector.parts().subList(0, 3)) {
				if (part.value.signum() < 0 ||
						part.value.compareTo(BigDecimal.ONE) > 0 ||
						part.literal.matches("0[0-7xX].*")) {
					return false;
				}
				parts.add(part.literalWithSign());
			}
			from = vector.parts().get(0).signStart;
			to = vector.parts().get(2).end;
			if (vector.type().equals("vec3")) {
				from = code.lastIndexOf("vec3", from);
				to = code.indexOf(')', to) + 1;
			}
			type = "vec3";
			value = "vec3(" + String.join(", ", parts) + ")";
			return true;
		}

		// Where GLSL takes only a number, or another would never end.
		private boolean isFixed() {
			int semicolons = 0;
			int depth = 0;
			for (int i = from - 1; i >= 0; --i) {
				char c = code.charAt(i);
				if (c == ')' || c == ']') {
					++depth;
				} else if ((c == '(' || c == '[') && depth > 0) {
					--depth;
				} else if (c == '[') {
					return true;
				} else if (c == '(') {
					String before = wordBefore(i);
					if (before.equals("layout") ||
							before.equals("for") && semicolons > 1) {
						return true;
					}
				} else if (c == '{' || c == '}' || c == '#') {
					break;
				} else if (c == ';') {
					++semicolons;
				}
			}
			return wordBefore(from).equals("case");
		}

		// Whether the constant is the size of an array: a smaller one
		// would leave its indices behind.
		private boolean isSize(String name) {
			return Pattern.compile("\\b(?!return\\b)[A-Za-z]\\w*\\s+\\w+\\s*" +
					"\\[[^\\]]*\\b" + name + "\\b|\\b(?:float|u?int|bool|" +
					"[iub]?vec[234]|mat[234])\\s*\\[[^\\]]*\\b" + name +
					"\\b").matcher(code).find();
		}

		// Not one a directive asks for, nor above the precision it needs.
		private boolean canBeConstant(String name, int line) {
			if (depthAt(line) != 0 || isSize(name)) {
				return false;
			}
			for (PreprocessorScan.Directive other : scan.directives()) {
				if (other.line() != line + 1 && Pattern.compile("\\b" + name +
						"\\b").matcher(other.argument()).find() &&
						(other.kind() != PreprocessorScan.Kind.OTHER ||
								other.name().equals("undef"))) {
					return false;
				}
			}
			for (int i = line + 1; i < lines.length; ++i) {
				if (code(i).trim().startsWith("precision ")) {
					return false;
				}
			}
			return true;
		}

		// The line after the last control above line, or -1.
		private int behindControls(int line) {
			for (int i = line; i-- > 0; ) {
				if (CONSTANT.matcher(code(i)).matches() && isTop(i) &&
						isMarked(i)) {
					return i + 1;
				}
			}
			return -1;
		}

		// The line of the first statement that is none of the head, above
		// its comments and its #if; -1 where the number is in the head.
		private int behindHead(int line) {
			boolean macro = code(line).trim().startsWith("#");
			boolean inside = false;
			int depth = 0;
			int condition = -1;
			for (int i = 0; i < lines.length && (macro || i <= line); ++i) {
				String now = code(i);
				if (depthAt(i) == 0) {
					condition = now.trim().startsWith("#") ? i : -1;
				}
				if (now.trim().isEmpty() || now.trim().startsWith("#")) {
					continue;
				}
				if (!inside && !HEAD.matcher(now).matches()) {
					int at = condition < 0 ? i : condition;
					while (at > 0 && (scan.openComments().get(at - 1) ||
							!lines[at - 1].trim().isEmpty() &&
									code(at - 1).matches(
											"\\s*(#\\s*pragma\\s+se\\b.*)?"))) {
						--at;
					}
					return at;
				}
				depth += braces(now);
				String end = now.trim();
				inside = depth > 0 || !end.endsWith(";") && !end.endsWith("}");
			}
			return -1;
		}

		// Whether a control line applies to the declaration on line.
		private boolean isMarked(int line) {
			while (line-- > 0) {
				if (!code(line).trim().isEmpty()) {
					return PRAGMA.matcher(code(line)).matches();
				}
			}
			return false;
		}

		// Whether line is in no #if and no function.
		private boolean isTop(int line) {
			int depth = 0;
			for (int i = 0; i < line; ++i) {
				if (!code(i).trim().startsWith("#")) {
					depth += braces(code(i));
				}
			}
			return depth == 0 && depthAt(line) == 0;
		}

		// An include's guard is no condition.
		private int depthAt(int line) {
			return scan.depthAt(line + 1) - (scan.isGuarded() ? 1 : 0);
		}

		private static int braces(String code) {
			int depth = 0;
			for (int i = 0; i < code.length(); ++i) {
				depth += code.charAt(i) == '{' ? 1
						: code.charAt(i) == '}' ? -1 : 0;
			}
			return depth;
		}

		private String code(int line) {
			return code.substring(starts[line],
					starts[line] + lines[line].length());
		}

		private int lineOf(int offset) {
			int line = Arrays.binarySearch(starts, offset);
			return line < 0 ? -line - 2 : line;
		}

		private String wordBefore(int at) {
			while (at > 0 && Character.isWhitespace(code.charAt(at - 1))) {
				--at;
			}
			int end = at;
			while (at > 0 && isWord(code.charAt(at - 1))) {
				--at;
			}
			return code.substring(at, end);
		}

		private static boolean isWord(char c) {
			return c == '_' || c < 128 && Character.isLetterOrDigit(c);
		}

		private String declaration(String name) {
			return "const " + type + " " + name + " = " + value + ";";
		}

		private String pragma(String constant) {
			String line = "#pragma se control";
			if (typed != null && !typed.isEmpty() &&
					!typed.equals(Control.nameOf(constant))) {
				line += " \"" + typed.substring(0, Math.min(typed.length(),
						Control.MAX_NAME)) + "\"";
			}
			return type.equals("vec3") ? line : line + range(constant);
		}

		// From 0, or as far below it, to a round number that leaves what
		// was tuned in the lower half.
		private String range(String constant) {
			BigDecimal now = place.value;
			boolean whole = type.equals("int");
			boolean negative = now.signum() < 0 || start.signum() < 0;
			BigDecimal size = now.abs().max(start.abs());
			BigDecimal max = round(size.multiply(TWO));
			if (place.degrees && size.compareTo(BigDecimal.valueOf(
					negative ? 180 : 360)) <= 0) {
				max = BigDecimal.valueOf(negative ? 180 : 360);
			} else if (size.signum() == 0) {
				max = BigDecimal.ONE;
				negative = !whole;
			}
			if (whole) {
				max = max.max(BigDecimal.TEN).min(MOST_INT);
			} else {
				max = max.min(MOST);
			}
			BigDecimal min = negative ? max.negate() : BigDecimal.ZERO;
			if (!negative && divides(constant)) {
				// Never by 0.
				min = whole ? BigDecimal.ONE : max.movePointLeft(2);
				min = min.min(now).min(start.signum() > 0 ? start : now);
			} else if (whole && now.signum() > 0 && start.signum() > 0 &&
					statement().matches("(?s)\\s*for\\b.*")) {
				min = BigDecimal.ONE;
			}
			return " min=" + number(min) + " max=" + number(max);
		}

		private boolean divides(String constant) {
			return code.substring(0, from).matches("(?s).*[/%]\\s*\\(?\\s*") ||
					Pattern.compile("[/%]=?\\s*\\(?\\s*" + constant + "\\b")
							.matcher(code).find();
		}

		// The next of 1, 2, 5, 10, 20 …
		private static BigDecimal round(BigDecimal value) {
			if (value.signum() == 0) {
				return value;
			}
			BigDecimal one = BigDecimal.ONE.movePointRight(
					value.precision() - value.scale() - 1);
			for (int of : new int[]{1, 2, 5}) {
				BigDecimal round = one.multiply(BigDecimal.valueOf(of));
				if (round.compareTo(value) >= 0) {
					return round;
				}
			}
			return one.multiply(BigDecimal.TEN);
		}

		private static String number(BigDecimal value) {
			BigDecimal number = value.round(MathContext.DECIMAL64)
					.stripTrailingZeros();
			int magnitude = number.precision() - number.scale();
			return number.signum() == 0 ? "0" : magnitude > 10 ||
					magnitude < -5 ? number.toString() : number.toPlainString();
		}

		// The code of the statement before the number; a for with all
		// before it.
		private String statement() {
			int depth = 0;
			for (int i = from - 1; i >= 0; --i) {
				char c = code.charAt(i);
				if (c == ')') {
					++depth;
				} else if (c == '(') {
					--depth;
					if (depth < 0 && wordBefore(i).equals("for")) {
						return "for" + code.substring(i, from);
					}
				} else if (c == '#') {
					// Above the statement, or the define it is in.
					int end = code.indexOf('\n', i);
					return code.substring(end < 0 || end > from ? i : end, from);
				} else if (c == '{' || c == '}' || c == ';' && !code.substring(
						0, i).matches("(?s).*\\bfor\\s*\\([^;{}]*(?:;[^;{}]*)?")) {
					return code.substring(i + 1, from);
				}
			}
			return code.substring(0, from);
		}

		/** What the code round the number calls it. */
		private String proposed() {
			int at = from;
			String part = "";
			TunedPlace.Vector vector = place.vector();
			if (vector != null && !type.equals("vec3")) {
				part = PARTS[vector.index()];
				at = code.lastIndexOf('(', vector.parts().get(0).start);
			}
			String name = parameter(at);
			String before = code.substring(Math.max(0, from - 99), from);
			String after = code.substring(to, Math.min(code.length(), to + 99));
			if (name == null && (before.matches("(?s).*(?i:time)\\s*\\*\\s*") ||
					after.matches("(?s)\\s*\\*\\s*\\w*(?i:time)\\b.*"))) {
				name = "speed";
			}
			String statement = statement();
			Matcher assigned = ASSIGNED.matcher(statement);
			if (name == null && assigned.matches() &&
					!isOutput(assigned.group(1))) {
				name = assigned.group(1);
			}
			if (name == null) {
				Matcher beside = Pattern.compile("(?s).*?([A-Za-z_]\\w*)" +
						"(?:\\.\\w+)?\\s*[-+*/<>]=?\\s*").matcher(before);
				// One letter says nothing in Adjust.
				name = beside.matches() && beside.group(1).length() > 1
						? beside.group(1) : null;
			}
			if (name == null) {
				Matcher function = FUNCTION.matcher(code.substring(0, from));
				while (function.find()) {
					name = function.group(1);
				}
				name = name == null || name.length() == 1 ||
						name.startsWith("main") ? null : name;
			}
			String made = name == null ? "" : snake(name);
			return (made.isEmpty() ? type.equals("vec3") ? "COLOR" : "VALUE"
					: made) + part;
		}

		private boolean isOutput(String name) {
			return name.startsWith("gl_") || Pattern.compile(
					"\\bout\\s+(?:\\w+\\s+)?vec4\\s+" + name + "\\b")
					.matcher(code).find();
		}

		// What the function of this file whose argument ends before at is
		// calls it, or null.
		@Nullable
		private String parameter(int at) {
			int index = 0;
			int depth = 0;
			for (int i = at - 1; i >= 0; --i) {
				char c = code.charAt(i);
				if (c == ')' || c == ']') {
					++depth;
				} else if (c == '(' && depth == 0) {
					String called = wordBefore(i);
					Matcher function = FUNCTION.matcher(code);
					while (function.find()) {
						String[] names = function.group(2).split(",");
						if (function.group(1).equals(called) &&
								index < names.length) {
							Matcher word = WORD.matcher(names[index]);
							String name = null;
							while (word.find()) {
								name = word.group();
							}
							return name;
						}
					}
					return null;
				} else if (c == '(' || c == '[') {
					--depth;
				} else if (c == ',' && depth == 0) {
					++index;
				} else if (c == ';' || c == '{' || c == '}') {
					return null;
				}
			}
			return null;
		}

		// glowSize and "Glow size" as GLOW_SIZE; empty where no letter is
		// one of GLSL's.
		private static String snake(String name) {
			String snake = Normalizer.normalize(name.replace("ß", "ss"),
							Normalizer.Form.NFD)
					.replaceAll("\\p{M}", "")
					.replaceAll("([a-z0-9])([A-Z])", "$1_$2")
					.toUpperCase(Locale.ROOT)
					.replaceAll("[^A-Z0-9]+", "_")
					.replaceAll("^(?:GL_)+|^[_0-9]+|_+$", "");
			return snake.substring(0, Math.min(snake.length(), 32))
					.replaceAll("_$", "");
		}

		private String free(String name) {
			Set<String> words = new HashSet<>(taken);
			Matcher word = WORD.matcher(code);
			while (word.find()) {
				words.add(word.group());
			}
			String base = name.isEmpty() ? "VALUE" : name;
			String free = base;
			for (int i = 2; words.contains(free); ++i) {
				free = base + "_" + i;
			}
			return free;
		}
	}
}
