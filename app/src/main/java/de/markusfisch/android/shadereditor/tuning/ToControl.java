package de.markusfisch.android.shadereditor.tuning;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ControlDeclaration;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.Nodes;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * Makes the number that is tuned, or the colour it is in, a control (SPEC
 * 3.3): a constant that is this number alone gets the {@code #pragma se
 * control} line above it; a {@code #define} that is becomes such a constant;
 * for any other number a new constant stands after the controls before it,
 * else after the head of the file, and its name where the number was. What
 * the text means is the syntax tree's to say, and it reads the changed text
 * before anybody sees it: only one in which the name is this constant
 * wherever it stands is offered.
 * <p>
 * Long, and left whole: where the constant goes, its name, its range and
 * its value are all decided of one place in one tree.
 *
 * @param constant the control's constant
 * @param edits    what changes in the text, from its end to its start; none
 *                 where the number is a control already
 */
public record ToControl(@NonNull String constant, @NonNull List<Edit> edits) {
	record Edit(int from, int to, @NonNull String text) {
	}

	private static final Pattern DEFINE = Pattern.compile(
			"[ \t]*(#\\s*define\\s+(\\w+)\\s+(.*?))\\s*");
	private static final Pattern PRAGMA = Pattern.compile(
			"\\s*#\\s*pragma\\s+se\\s+control\\b.*");
	// What a file begins with: a constant before it may lack a precision.
	private static final Pattern HEAD = Pattern.compile(
			"(?:uniform|in|out|varying|attribute|layout|flat|smooth|" +
					"centroid|invariant|buffer|shared)\\b");
	private static final Pattern WORD = Pattern.compile("[A-Za-z_]\\w*");
	// A word or a number that goes on in the next line.
	private static final Pattern SPLIT = Pattern.compile("\\\\\n\\w");
	// Before the number, the name of what it is set against.
	private static final Pattern BESIDE = Pattern.compile(
			"([A-Za-z_]\\w+)(?:\\.\\w+)?\\s*[-+*/<>]=?\\s*$");
	private static final BigDecimal TWO = BigDecimal.valueOf(2);
	private static final BigDecimal MOST = new BigDecimal("3.4e38");
	private static final BigDecimal MOST_INT = BigDecimal.valueOf(
			Integer.MAX_VALUE);
	private static final String[] PARTS = {"_X", "_Y", "_Z", "_W"};

	/**
	 * What makes the number at offset a control, or null where it can be
	 * none: an array's size or index, the step of a for, a case, a
	 * layout, a uint, a colour's part outside 0 to 1, what a directive
	 * reads. Reads all of the text: not on the main thread.
	 *
	 * @param colour the whole vec3, or the first three of a vec4
	 * @param start  what the number was before it was tuned: in the range
	 * @param name   typed for it, or null for one from the code around it
	 * @param file   the file's name: a constant of an include begins with
	 *               it, as shaders that do not run now read it too
	 * @param others the texts of the files it is compiled with, as one
	 */
	@Nullable
	public static ToControl of(@NonNull String text, int offset,
			boolean colour, @NonNull BigDecimal start, @Nullable String name,
			@NonNull String file, @NonNull String others) {
		TunedPlace place = TunedPlace.at(text, offset);
		if (place == null || place.type == Tuning.Type.UINT) {
			return null;
		}
		return new Maker(text, place, start, name, file, others).make(colour);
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
		private final ShaderTree tree;
		private final List<ShaderTree.Node> around;
		// What is declared outside of functions, in order.
		private final List<Knowledge.Symbol> symbols;
		private final TunedPlace place;
		private final BigDecimal start;
		// What Adjust calls it, or null for what its constant says.
		@Nullable
		private String label;
		private final String file;
		private final String others;
		// The number's or the colour's place, and its value as written.
		private int from;
		private int to;
		private String value;
		private String type;

		Maker(String text, TunedPlace place, BigDecimal start,
				@Nullable String typed, String file, String others) {
			this.text = text;
			this.place = place;
			this.start = start;
			label = typed == null ? null : typed.replace('"', '\'')
					.replaceAll("[\\s\\p{Cc}]+", " ").trim();
			this.file = file;
			this.others = others;
			code = PreprocessorScan.code(text);
			lines = text.split("\n", -1);
			starts = new int[lines.length];
			for (int i = 1; i < lines.length; ++i) {
				starts[i] = starts[i - 1] + lines[i - 1].length() + 1;
			}
			scan = PreprocessorScan.scan(Arrays.asList(lines), null);
			ShaderTree read = ShaderTree.read(text);
			// An include is in the version of who reads it: 3.00 has the
			// words of both.
			tree = read.definesMain() ? read : ShaderTree.readIn(text, 300);
			symbols = GlslKnowledge.outline(tree, text, new int[0]);
			around = tree.around(place.start);
		}

		@Nullable
		ToControl make(boolean colour) {
			if (tree.large() || !(colour ? readColour() : readNumber()) ||
					SPLIT.matcher(code.substring(Math.max(0, from - 2),
							Math.min(code.length(), to + 3))).find()) {
				return null;
			}
			int line = lineOf(from);
			Matcher constant = ControlDeclaration.constant(code(line));
			boolean alone = constant.matches() && depthAt(line) == 0 &&
					whole(starts[line] + constant.start(3)).kind() ==
							Nodes.DECLARATION;
			if (alone && isMarked(line)) {
				return new ToControl(constant.group(3), List.of());
			}
			ToControl made;
			// A shader that does not run now may ask for a macro of an
			// include in an #if.
			if (!tree.definesMain() && isDirective(line)) {
				return null;
			}
			Matcher define = DEFINE.matcher(code(line));
			if (alone && constant.group(2).equals(type) &&
					starts[line] + constant.start(4) == from &&
					starts[line] + constant.end(4) == to) {
				String name = constant.group(3);
				return isCounted(tree, text, others, name) ? null
						: new ToControl(name, List.of(
						new Edit(from, to, value), new Edit(starts[line],
						starts[line], code(line).substring(0,
						constant.start(1)) + pragma(name) + "\n")));
			} else if (define.matches() && define.group(3).replaceAll(
					"^\\(\\s*(.*?)\\s*\\)$", "$1").equals(
					code.substring(from, to))) {
				String name = define.group(2);
				if (depthAt(line) != 0 || Tuning.HOST_MACROS.contains(name) ||
						precision(lines.length) > line) {
					return null;
				}
				made = new ToControl(name, List.of(new Edit(
						starts[line] + define.start(1),
						starts[line] + define.end(1),
						pragma(name) + "\n" + declaration(name))));
			} else {
				made = added(line);
			}
			return made != null && made.isSound(text, tree, others) ? made : null;
		}

		// Also in the lines one goes on in.
		private boolean isDirective(int line) {
			while (line > 0 && lines[line - 1].endsWith("\\")) {
				--line;
			}
			return code(line).trim().startsWith("#");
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
			String name = free(label != null ? snake(label) : proposed());
			String above = first && at > 0 && !lines[at - 1].trim().isEmpty()
					? "\n" : "";
			String below = first && !lines[at].trim().isEmpty() ? "\n" : "";
			var used = new Edit(from, to, (place.joined() ? " " : "") + name);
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

		// The line after the last control above line, or -1.
		private int behindControls(int line) {
			while (line-- > 0) {
				if (ControlDeclaration.constant(code(line)).matches() &&
						depthAt(line) == 0 && isMarked(line)) {
					return line + 1;
				}
			}
			return -1;
		}

		// The line of the first declaration that is none of the head, above
		// its comments and its #if; -1 where the number is in the head.
		private int behindHead(int line) {
			boolean macro = isDirective(line);
			int head = precision(macro ? lines.length : line);
			for (Knowledge.Symbol symbol : symbols) {
				int from = whole(symbol.start()).start();
				int at = lineOf(from);
				if (symbol.kind() == Knowledge.Kind.MACRO || at < head ||
						HEAD.matcher(code).region(from, code.length())
								.lookingAt()) {
					continue;
				}
				// In an arm only the driver decides the tree tells none.
				at = macro ? at : Math.min(at, line);
				// An #else stands as deep as its #if.
				while (at > 0 && (depthAt(at) > 0 || code(at).matches(
						"\\s*#\\s*el(se|if)\\b.*"))) {
					--at;
				}
				while (at > 0 && (scan.openComments().get(at - 1) ||
						!lines[at - 1].trim().isEmpty() && code(at - 1).matches(
								"\\s*(#\\s*pragma\\s+se\\b.*)?"))) {
					--at;
				}
				return at;
			}
			return -1;
		}

		// The last line before end that gives a precision to what follows,
		// outside of functions, or -1.
		private int precision(int end) {
			while (end-- > 0 && !(code(end).trim().startsWith("precision ") &&
					whole(starts[end] + code(end).indexOf('p')).kind() ==
							Nodes.PRECISION)) {
			}
			return end;
		}

		// The declaration or function what stands at offset is in.
		private ShaderTree.Node whole(int offset) {
			List<ShaderTree.Node> nodes = tree.around(offset);
			return nodes.isEmpty() ? new ShaderTree.Node((byte) 0, offset,
					offset) : nodes.get(nodes.size() - 1);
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

		// How many #if it is in but an include's guard.
		private int depthAt(int line) {
			return scan.depthAt(line + 1) - (scan.isGuarded() ? 1 : 0);
		}

		private String code(int line) {
			return code.substring(starts[line],
					starts[line] + lines[line].length());
		}

		private int lineOf(int offset) {
			int line = Arrays.binarySearch(starts, offset);
			return line < 0 ? -line - 2 : line;
		}

		private String declaration(String name) {
			return "const " + type + " " + name + " = " + value + ";";
		}

		private String pragma(String constant) {
			String line = "#pragma se control";
			if (label != null && !label.isEmpty() &&
					!label.equals(Control.nameOf(constant))) {
				int end = Math.min(label.length(), Control.MAX_NAME);
				// Never half of an emoji.
				end -= Character.isHighSurrogate(label.charAt(end - 1)) ? 1 : 0;
				line += " \"" + label.substring(0, end) + "\"";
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
					isBound()) {
				min = BigDecimal.ONE;
			}
			return " min=" + number(min) + " max=" + number(max);
		}

		// Whether the number is in the header of a loop.
		private boolean isBound() {
			for (ShaderTree.Node node : around) {
				if (node.kind() == Nodes.LOOP) {
					return true;
				} else if (node.kind() == Nodes.BLOCK ||
						node.kind() == Nodes.EXPRESSION_STATEMENT) {
					return false;
				}
			}
			return false;
		}

		private boolean divides(String constant) {
			return Pattern.compile("(?:[/%]=?|\\bmod\\s*\\([^;{}]*,)\\s*\\(?\\s*" +
					constant + "\\b")
					.matcher(code.substring(0, from) + constant +
							code.substring(to)).find();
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

		/** What the code round the number calls it. */
		private String proposed() {
			TunedPlace.Vector vector = place.vector();
			boolean whole = vector == null || type.equals("vec3");
			String name = called(vector == null ? 0 : 1);
			String made = name == null ? "" : snake(name);
			return (made.isEmpty() ? type.equals("vec3") ? "COLOR" : "VALUE"
					: made) + (whole ? "" : PARTS[vector.index()]);
		}

		// The parameter it is passed to, the speed of time, the variable it
		// makes, the name beside it or the function it is in; null for none.
		// The first vectors calls around it are the vector it is a part of.
		// One letter says nothing in Adjust: the next of them is asked.
		@Nullable
		private String called(int vectors) {
			String assigned = null;
			boolean called = false;
			for (ShaderTree.Node node : around) {
				Matcher word = WORD.matcher(code).region(node.start(),
						node.end());
				if (node.kind() == Nodes.CALL && vectors-- <= 0 && !called &&
						word.lookingAt()) {
					called = true;
					String parameter = parameter(word.group(), word.end());
					if (parameter != null && parameter.length() > 1) {
						return parameter;
					}
				} else if (assigned == null && word.lookingAt() &&
						word.group().length() > 1 &&
						(node.kind() == Nodes.DECLARATOR ||
								node.kind() == Nodes.ASSIGNMENT)) {
					assigned = word.group();
				}
			}
			String before = code.substring(Math.max(0, from - 99), from);
			String after = code.substring(to, Math.min(code.length(), to + 99));
			if (before.matches("(?s).*(?i:time)\\s*\\*\\s*") ||
					after.matches("(?s)\\s*\\*\\s*\\w*(?i:time)\\b.*")) {
				return "speed";
			} else if (assigned != null && !isOutput(assigned)) {
				return assigned;
			}
			Matcher beside = BESIDE.matcher(before);
			if (beside.find()) {
				return beside.group(1);
			}
			ShaderTree.Node whole = whole(from);
			for (Knowledge.Symbol symbol : symbols) {
				if (whole.kind() == Nodes.FUNCTION &&
						symbol.start() >= whole.start() &&
						symbol.start() < whole.end()) {
					return symbol.name().length() > 1 && !symbol.name()
							.startsWith("main") ? symbol.name() : null;
				}
			}
			return null;
		}

		private boolean isOutput(String name) {
			return name.startsWith("gl_") || Pattern.compile(
					"\\bout\\s+(?:\\w+\\s+)?vec4\\s+" + name + "\\b")
					.matcher(code).find();
		}

		// What the function of this file names the argument the number is in.
		@Nullable
		private String parameter(String function, int open) {
			int index = 0;
			int depth = 0;
			for (int i = open; i < from; ++i) {
				char c = code.charAt(i);
				depth += c == '(' || c == '[' ? 1 : c == ')' || c == ']' ? -1 : 0;
				index += c == ',' && depth == 1 ? 1 : 0;
			}
			for (Knowledge.Symbol symbol : symbols) {
				if (symbol.kind() == Knowledge.Kind.FUNCTION &&
						symbol.name().equals(function) &&
						index < symbol.parts().size()) {
					String name = symbol.parts().get(index).name();
					return name.isEmpty() ? null : name;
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
			String base = name.isEmpty() ? "VALUE" : name;
			String own = tree.definesMain() ? ""
					: snake(file.replaceFirst("\\.\\w+$", ""));
			if (!own.isEmpty() && !(base + "_").startsWith(own + "_")) {
				label = label != null ? label : Control.nameOf(base);
				base = own + "_" + base;
			}
			String free = base;
			for (int i = 2; isTaken(free); ++i) {
				free = base + "_" + i;
			}
			return free;
		}

		private boolean isTaken(String name) {
			return name.equals(CompiledSource.SHADER_EDITOR) ||
					Pattern.compile("\\b" + name + "\\b").matcher(
							code + "\n" + others).find();
		}
	}

	// Whether the name means the constant wherever it stands in the changed
	// text: no macro and no directive has it.
	private boolean isSound(String text, ShaderTree was, String others) {
		var changed = new StringBuilder(text);
		for (Edit edit : edits) {
			changed.replace(edit.from(), edit.to(), edit.text());
		}
		ShaderTree tree = was.edit(changed);
		for (ShaderTree.Reference use : tree.references(constant)) {
			ShaderTree.Meaning means = use.meaning();
			if (means == null || means.kind() != ShaderTree.Meaning.Kind
					.NOT_COMPILED && !means.global()) {
				return false;
			}
		}
		return !isCounted(tree, changed.toString(), others, constant) &&
				(was.isBroken() || !tree.isBroken());
	}

	// Here and in the files it is compiled with: as one text, since a
	// constant may lead there and back.
	private static boolean isCounted(ShaderTree tree, String text,
			String others, String name) {
		ShaderTree all = others.isEmpty() ? tree
				: ShaderTree.readIn(text + "\n" + others, 300);
		return all.large() || all.isCounted(name);
	}
}
