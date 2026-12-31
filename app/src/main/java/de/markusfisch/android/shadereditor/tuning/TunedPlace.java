package de.markusfisch.android.shadereditor.tuning;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Tokens;

/**
 * A number of the code that can be tuned, as the tokens show it: the
 * literal from start to end, and a minus directly in front that belongs
 * to the value (after "(", ",", "=", "?", ":" and the like, or at the
 * start) from signStart. Inside a vector constructor of number literals
 * only, the place knows the other parts; inside radians() it is an
 * angle in degrees.
 *
 * {@link #text} is what is written from signStart to end for a value:
 * after a binary + or −, a negative value gets parentheses, so that
 * {@code a - 5.0} tuned by −10 is {@code a - (-5.0)}, never
 * {@code a --5.0}.
 */
public final class TunedPlace {
	/** The parts of the vector constructor a number is in. */
	public record Vector(@NonNull String type, @NonNull List<TunedPlace> parts,
			int index) {
	}

	// Tokens after which a minus is the sign of what follows.
	private static final Set<String> BEFORE_SIGN = Set.of(
			"(", ",", "=", "?", ":", "[", "{", ";", "return");
	private static final Set<String> VECTORS = Set.of(
			"vec2", "vec3", "vec4", "ivec2", "ivec3", "ivec4",
			"uvec2", "uvec3", "uvec4");

	public final int signStart;
	public final int start;
	public final int end;
	@NonNull
	public final String literal;
	@NonNull
	public final Tuning.Type type;
	/** The value, with the minus that belongs to it. */
	@NonNull
	public final BigDecimal value;
	/** Whether it is the angle in degrees of radians(). */
	public final boolean degrees;
	// Whether a negative value needs parentheses where it is, and
	// whether a name ends right before signStart.
	private final boolean afterBinary;
	private boolean joined;
	// The literal whose way of writing a value takes.
	@NonNull
	private String style;
	@Nullable
	private Vector vector;
	// The line it is in, and where that starts in the text.
	@NonNull
	private String line = "";
	private int lineStart;

	private TunedPlace(int signStart, int start, int end,
			@NonNull String literal, @NonNull Tuning.Type type,
			@NonNull BigDecimal value, boolean degrees,
			boolean afterBinary) {
		this.signStart = signStart;
		this.start = start;
		this.end = end;
		this.literal = literal;
		style = literal;
		this.type = type;
		this.value = value;
		this.degrees = degrees;
		this.afterBinary = afterBinary;
	}

	/**
	 * Return the number of the code at offset (in it, or right after
	 * it), or null when there is none there.
	 */
	@Nullable
	public static TunedPlace at(@NonNull CharSequence text, int offset) {
		return at(text, GlslSyntax.lex(text), offset);
	}

	/** As {@link #at(CharSequence, int)}, with the tokens of text. */
	@Nullable
	public static TunedPlace at(@NonNull CharSequence text,
			@NonNull Tokens tokens, int offset) {
		int index = numberAt(text, tokens, offset);
		if (index < 0) {
			return null;
		}
		TunedPlace place = place(text, tokens, index);
		if (place == null) {
			return null;
		}
		Vector vector = vector(text, tokens, index);
		if (isFloatPart(vector, place)) {
			// GLSL makes it a float, so any number can stand there.
			place = new TunedPlace(place.signStart, place.start, place.end,
					place.literal, Tuning.Type.FLOAT, place.value,
					place.degrees, place.afterBinary);
			place.style = place.literal + ".0";
		}
		place.joined = place.signStart > 0 && Character.isLetterOrDigit(
				text.charAt(place.signStart - 1));
		place.vector = vector;
		int lineStart = place.signStart;
		while (lineStart > 0 && !isLineEnd(text.charAt(lineStart - 1))) {
			--lineStart;
		}
		int lineEnd = place.end;
		while (lineEnd < text.length() && !isLineEnd(text.charAt(lineEnd))) {
			++lineEnd;
		}
		place.lineStart = lineStart;
		place.line = text.subSequence(lineStart, lineEnd).toString();
		return place;
	}

	// A whole number written in decimal, as 0 in vec4(0.5, 0, 0.0, 1.0).
	private static boolean isFloatPart(@Nullable Vector vector,
			@NonNull TunedPlace place) {
		return vector != null && vector.type().startsWith("vec") &&
				place.type == Tuning.Type.INT &&
				place.literal.matches("0|[1-9][0-9]*");
	}

	/** The literal a value is written like: {@code 0.0} for a float 0. */
	@NonNull
	public String style() {
		return style;
	}

	/** The literal with the minus that belongs to it, as written. */
	@NonNull
	public String literalWithSign() {
		return signStart == start ? literal : "-" + literal;
	}

	/** The line of text it is in. */
	@NonNull
	public String line() {
		return line;
	}

	/** Where its line starts in the text. */
	public int lineStart() {
		return lineStart;
	}

	/** The vector constructor it is a part of, or null. */
	@Nullable
	public Vector vector() {
		return vector;
	}

	/** This place delta characters on, as an edit before it moves it. */
	@NonNull
	TunedPlace movedBy(int delta) {
		TunedPlace moved = new TunedPlace(signStart + delta, start + delta,
				end + delta, literal, type, value, degrees, afterBinary);
		moved.style = style;
		moved.joined = joined;
		moved.vector = vector;
		moved.line = line;
		moved.lineStart = lineStart + delta;
		return moved;
	}

	/**
	 * Return what to write from signStart to end for value, with
	 * step's decimals at least.
	 */
	@NonNull
	public String text(@NonNull BigDecimal value, @NonNull BigDecimal step) {
		return text(style, value, step);
	}

	/**
	 * Return what to write from signStart to end for value, in the
	 * style of style, a literal of the same type (what was typed).
	 */
	@NonNull
	public String text(@NonNull String style, @NonNull BigDecimal value,
			@NonNull BigDecimal step) {
		String written = LiteralText.write(style, value, step);
		if (afterBinary && value.signum() < 0) {
			return "(" + written + ")";
		}
		// After a name, as in return-1., without its minus it would join
		// the name.
		return joined && !written.startsWith("-") ? " " + written : written;
	}

	boolean joined() {
		return joined;
	}

	private static boolean isLineEnd(char c) {
		return c == '\n' || c == '\r';
	}

	// A number of the code: not in a comment, nor on a directive line
	// but a #define's, whose body the macro brings where it is used.
	private static int numberAt(@NonNull CharSequence text,
			@NonNull Tokens tokens, int offset) {
		for (int at : new int[]{offset, offset - 1}) {
			int index = at < 0 ? -1 : tokens.indexAt(at);
			if (index > -1 && tokens.style(index) == Style.NUMBER &&
					(!tokens.inDirective(index) || defines(text, tokens, index))) {
				return index;
			}
		}
		return -1;
	}

	// Whether the directive the token at index is in is a #define.
	private static boolean defines(@NonNull CharSequence text,
			@NonNull Tokens tokens, int index) {
		while (index > 0 && tokens.inDirective(index - 1) &&
				!"#".equals(token(text, tokens, index))) {
			--index;
		}
		int name = index + 1;
		while (name < tokens.size() && tokens.style(name) == Style.COMMENT) {
			++name;
		}
		return name < tokens.size() &&
				"define".equals(token(text, tokens, name));
	}

	// Whether the token at index begins a #define's body, as the minus
	// of #define GAIN -1.25 does.
	private static boolean beginsBody(@NonNull CharSequence text,
			@NonNull Tokens tokens, int index) {
		int name = index - 1;
		if (!tokens.inDirective(index) || name < 1) {
			return false;
		}
		if (")".equals(token(text, tokens, name))) {
			// Parameters right after the name.
			while (name > 0 && !"(".equals(token(text, tokens, name))) {
				--name;
			}
			if (name < 2 || tokens.end(name - 1) != tokens.start(name)) {
				return false;
			}
			--name;
		}
		int define = name - 1;
		while (define > 0 && tokens.style(define) == Style.COMMENT) {
			--define;
		}
		return "define".equals(token(text, tokens, define));
	}

	@Nullable
	private static TunedPlace place(@NonNull CharSequence text,
			@NonNull Tokens tokens, int index) {
		int start = tokens.start(index);
		int end = tokens.end(index);
		String literal = text.subSequence(start, end).toString();
		BigDecimal value = LiteralText.value(literal);
		Tuning.Type type = LiteralText.type(literal);
		if (value == null || type == null) {
			return null;
		}
		int signStart = start;
		boolean afterBinary = false;
		int before = index - 1;
		if (before > -1 && "-".equals(token(text, tokens, before)) &&
				tokens.end(before) == start && isUnary(text, tokens, before)) {
			signStart = tokens.start(before);
			// An int wraps after its minus, as in the shader:
			// -2147483648 is itself.
			value = type == Tuning.Type.INT
					? BigDecimal.valueOf((int) -value.longValue())
					: value.negate();
			afterBinary = isBinarySign(text, tokens, before - 1);
		} else if (before > -1) {
			afterBinary = isBinarySign(text, tokens, before);
		}
		return new TunedPlace(signStart, start, end, literal, type, value,
				isRadians(text, tokens, index, signStart), afterBinary);
	}

	// Whether the minus at index is the sign of what follows it.
	private static boolean isUnary(@NonNull CharSequence text,
			@NonNull Tokens tokens, int index) {
		if (index == 0 || beginsBody(text, tokens, index)) {
			return true;
		}
		Style style = tokens.style(index - 1);
		String token = token(text, tokens, index - 1);
		// The lexer gives ++ and -- as two tokens; i++-1 subtracts.
		boolean postfix = index > 1 && token.matches("[+-]") &&
				token.equals(token(text, tokens, index - 2)) &&
				tokens.end(index - 2) == tokens.start(index - 1);
		return BEFORE_SIGN.contains(token) ||
				(style == Style.OPERATOR && !")".equals(token) &&
						!"]".equals(token) && !postfix) ||
				style == Style.CONTROL_FLOW || style == Style.KEYWORD;
	}

	// Whether the token at index is a + or − between two operands,
	// after which a minus would make "--" or "+-".
	private static boolean isBinarySign(@NonNull CharSequence text,
			@NonNull Tokens tokens, int index) {
		if (index < 0) {
			return false;
		}
		String token = token(text, tokens, index);
		return ("-".equals(token) || "+".equals(token)) &&
				!isUnary(text, tokens, index);
	}

	private static boolean isRadians(@NonNull CharSequence text,
			@NonNull Tokens tokens, int index, int signStart) {
		int open = signStart == tokens.start(index) ? index - 1 : index - 2;
		return open > 0 && index + 1 < tokens.size() &&
				"(".equals(token(text, tokens, open)) &&
				")".equals(token(text, tokens, index + 1)) &&
				"radians".equals(token(text, tokens, open - 1));
	}

	// The vector constructor whose arguments are all numbers, one of
	// them the one at index, or null.
	@Nullable
	private static TunedPlace.Vector vector(@NonNull CharSequence text,
			@NonNull Tokens tokens, int index) {
		// The open parenthesis of the call it is an argument of.
		int depth = 0;
		int open = -1;
		for (int i = index - 1; i >= 0; --i) {
			String token = token(text, tokens, i);
			if (")".equals(token)) {
				++depth;
			} else if ("(".equals(token)) {
				if (depth == 0) {
					open = i;
					break;
				}
				--depth;
			} else if (";".equals(token) || "{".equals(token) ||
					"}".equals(token)) {
				return null;
			}
		}
		if (open < 1 || !VECTORS.contains(token(text, tokens, open - 1))) {
			return null;
		}
		List<TunedPlace> parts = new ArrayList<>();
		int found = -1;
		int i = open + 1;
		while (i < tokens.size()) {
			int number = i;
			if ("-".equals(token(text, tokens, i)) && i + 1 < tokens.size()) {
				number = i + 1;
			}
			if (tokens.style(number) != Style.NUMBER) {
				return null;
			}
			TunedPlace part = place(text, tokens, number);
			if (part == null || (number != i && part.signStart != tokens.start(i))) {
				return null;
			}
			if (number == index) {
				found = parts.size();
			}
			parts.add(part);
			i = number + 1;
			String next = i < tokens.size() ? token(text, tokens, i) : "";
			if (")".equals(next)) {
				break;
			} else if (!",".equals(next)) {
				return null;
			}
			++i;
		}
		return found > -1 && parts.size() > 1
				? new Vector(token(text, tokens, open - 1), parts, found)
				: null;
	}

	@NonNull
	private static String token(@NonNull CharSequence text,
			@NonNull Tokens tokens, int index) {
		return text.subSequence(tokens.start(index), tokens.end(index))
				.toString();
	}
}
