package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a {@code #pragma se control} line says and the declaration under
 * it, put together and checked (SPEC 3.3). The declaration is one line
 * with nothing else on it, so a value can take the place of the author's
 * without moving a line.
 */
final class ControlDeclaration {
	private static final Pattern CONSTANT = Pattern.compile(
			"^\\s*(const)\\s+(?:(?:lowp|mediump|highp)\\s+)?" +
					"(float|int|vec3)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*" +
					"([^;]*?)\\s*(;)\\s*$");
	private static final Pattern TIME = Pattern.compile(
			"^\\s*uniform\\s+(?:(?:lowp|mediump|highp)\\s+)?float\\s+" +
					"time\\s*;\\s*$");
	// A number as GLSL writes it, with the minus that belongs to it.
	private static final Pattern NUMBER = Pattern.compile(
			"(-?)\\s*((?:[0-9]+\\.[0-9]*|\\.[0-9]+|[0-9]+)" +
					"(?:[eE][-+]?[0-9]+)?)([fF]?)");
	private static final Pattern WHOLE = Pattern.compile(
			"-?(?:0|[1-9][0-9]*)");
	private static final Pattern VECTOR = Pattern.compile(
			"vec3\\s*\\(\\s*([^,()]*?)\\s*(?:,\\s*([^,()]*?)\\s*,\\s*" +
					"([^,()]*?)\\s*)?\\)");
	static final String SHAPE = "write it as: const float NAME = 0.5;";

	private ControlDeclaration() {
	}

	static boolean declares(String line, String constant) {
		Matcher m = CONSTANT.matcher(line);
		return m.matches() && m.group(3).equals(constant);
	}

	/**
	 * Return the number text writes: {@code -2.0}, {@code .5},
	 * {@code 1.}, {@code 1e-3}, {@code 0.5f} or {@code 3}; null when it
	 * is none, or too large for a double.
	 */
	static Double number(String text) {
		Matcher m = NUMBER.matcher(text);
		if (!m.matches() || (!m.group(3).isEmpty() && !isReal(text))) {
			return null;
		}
		double value = Double.parseDouble(m.group(1) + m.group(2));
		return Double.isInfinite(value) ? null : value;
	}

	/** Whether text has a point or an exponent: a float of GLSL. */
	static boolean isReal(String text) {
		return text.indexOf('.') > -1 || text.indexOf('e') > -1 ||
				text.indexOf('E') > -1;
	}

	/**
	 * Return the control, or null after adding the errors to diagnostics:
	 * those of the pragma at its line, those of the declaration at its.
	 */
	static Control read(HostDirective.ControlLine pragma, SourceLocation at,
			String code, SourceLocation here,
			List<ProjectDiagnostic> diagnostics) {
		Reader reader = new Reader(pragma, at, here, diagnostics);
		Matcher constant = CONSTANT.matcher(code);
		if (TIME.matcher(code).matches()) {
			return reader.speed();
		} else if (constant.matches()) {
			return reader.constant(constant);
		}
		String text = code.strip();
		reader.atDeclaration(text.startsWith("uniform")
				? "Only uniform float time can be a control, for another " +
				"value write a constant: const float NAME = 0.5;"
				: !text.startsWith("const")
				? "#pragma se control must be followed by a declaration " +
				"on the next line, " + SHAPE
				: "A control is one line with nothing else on it, a const " +
				"float, int or vec3 of a plain number, " + SHAPE);
		return null;
	}

	private static final class Reader {
		private final HostDirective.ControlLine pragma;
		private final SourceLocation at;
		private final SourceLocation here;
		private final List<ProjectDiagnostic> diagnostics;
		private final int errors;

		private Reader(HostDirective.ControlLine pragma, SourceLocation at,
				SourceLocation here, List<ProjectDiagnostic> diagnostics) {
			this.pragma = pragma;
			this.at = at;
			this.here = here;
			this.diagnostics = diagnostics;
			errors = diagnostics.size();
		}

		private Control speed() {
			Double min = pragma.min();
			Double max = pragma.max();
			if (pragma.choices() != null) {
				atPragma("choices= does not apply to time, write min= and " +
						"max=");
			}
			if (min == null || max == null) {
				atPragma("time needs min= and max=, for example " +
						"#pragma se control min=0 max=2");
			} else if (range(min, max, false)) {
				if (min < 0) {
					atPragma("min=" + text(min) + " of time must be at " +
							"least 0");
				} else if (min > 1 || max < 1) {
					atPragma("The range of time must include 1, the speed " +
							"it has now");
				}
			}
			return bad() ? null : new Control(here.file(), at.line(),
					here.line(), Control.TIME, name("Speed"), Control.Kind.SPEED, min, max,
					List.of(), List.of(1.0), null, null);
		}

		private Control constant(Matcher m) {
			String type = m.group(2);
			String value = m.group(4);
			Control.Span statement = new Control.Span(m.start(1), m.end(5));
			Control.Span span = new Control.Span(m.start(4), m.end(4));
			List<String> choices = pragma.choices();
			if (type.equals("vec3")) {
				if (pragma.min() != null || pragma.max() != null ||
						choices != null) {
					atPragma("A vec3 control is a colour, its parts are 0 " +
							"to 1: it takes no min=, max= or choices=");
				}
				return finish(m, Control.Kind.COLOUR, 0, 1, List.of(),
						colour(value), statement, span);
			} else if (choices != null) {
				if (type.equals("float")) {
					atPragma("choices= applies to an int, a float takes " +
							"min= and max=");
					return null;
				} else if (pragma.min() != null || pragma.max() != null) {
					atPragma("Write either choices= or min= and max=");
				}
				Integer author = whole(value);
				if (author != null && (author < 0 ||
						author >= choices.size())) {
					atDeclaration("The value " + author + " is no choice, " +
							"they are counted from 0 to " +
							(choices.size() - 1));
				}
				return finish(m, Control.Kind.CHOICE, 0, choices.size() - 1,
						choices, author == null ? null
								: List.of((double) author), statement, span);
			}
			boolean flat = type.equals("float");
			Double min = pragma.min();
			Double max = pragma.max();
			if (min == null || max == null) {
				atPragma("A " + type + " control needs min= and max=" +
						(flat ? "" : " or choices=") + ", for example " +
						"#pragma se control min=0 max=1");
			} else {
				range(min, max, !flat);
			}
			List<Double> author;
			if (flat) {
				author = real(value);
			} else {
				Integer number = whole(value);
				author = number == null ? null : List.of((double) number);
			}
			if (author != null && !bad() && (author.get(0) < min ||
					author.get(0) > max)) {
				atDeclaration("The value " + value + " is outside the " +
						"range min=" + text(min) + " max=" + text(max));
			}
			return finish(m, flat ? Control.Kind.FLOAT : Control.Kind.INT,
					min != null ? min : 0, max != null ? max : 0, List.of(),
					author, statement, span);
		}

		private Control finish(Matcher m, Control.Kind kind, double min,
				double max, List<String> choices, List<Double> author,
				Control.Span statement, Control.Span value) {
			String constant = m.group(3);
			return bad() || author == null ? null : new Control(here.file(),
					at.line(), here.line(), constant, name(Control.nameOf(constant)),
					kind, min, max, choices, author, statement, value);
		}

		private boolean bad() {
			return diagnostics.size() > errors;
		}

		private String name(String fallback) {
			return pragma.name() != null ? pragma.name() : fallback;
		}

		// min below max; an int's are whole and fit. Whether all is well.
		private boolean range(double min, double max, boolean whole) {
			double most = whole ? Integer.MAX_VALUE : Float.MAX_VALUE;
			if (min >= max) {
				atPragma("min=" + text(min) + " must be below max=" +
						text(max));
			} else if (Math.abs(min) > most || Math.abs(max) > most) {
				atPragma("min= and max= must fit " + (whole ? "an int"
						: "a float"));
			} else if (whole && (min != Math.rint(min) ||
					max != Math.rint(max))) {
				atPragma("min= and max= of an int are whole numbers");
			}
			return !bad();
		}

		private List<Double> real(String value) {
			Double number = number(value);
			if (number == null || !isReal(value)) {
				atDeclaration("The value of a float control is a number " +
						"with a point, such as 0.5 or 1.0, not '" + value +
						"'");
			} else if (Math.abs(number) > Float.MAX_VALUE) {
				atDeclaration("The value " + value + " is too large for a " +
						"float");
			} else {
				return List.of(number);
			}
			return null;
		}

		private Integer whole(String value) {
			if (!WHOLE.matcher(value).matches()) {
				atDeclaration("The value of an int control is a whole " +
						"number in decimal, such as 3, not '" + value + "'");
				return null;
			}
			try {
				return Integer.valueOf(value);
			} catch (NumberFormatException e) {
				atDeclaration("The value " + value + " does not fit an int");
				return null;
			}
		}

		private List<Double> colour(String value) {
			Matcher m = VECTOR.matcher(value);
			if (!m.matches()) {
				atDeclaration("The value of a colour is vec3(r, g, b) or " +
						"vec3(v) of plain numbers, such as vec3(0.5, 0.6, " +
						"0.8), not '" + value + "'");
				return null;
			}
			List<Double> parts = new ArrayList<>();
			for (int i = 1; i <= 3 && m.group(i) != null; ++i) {
				Double number = number(m.group(i));
				if (number == null) {
					atDeclaration("'" + m.group(i) + "' is no number, " +
							"write a plain number such as 0.5");
					return null;
				} else if (number < 0 || number > 1) {
					atDeclaration("A part of a colour is 0 to 1, not " +
							m.group(i));
					return null;
				}
				parts.add(number);
			}
			return parts.size() == 1
					? List.of(parts.get(0), parts.get(0), parts.get(0))
					: parts;
		}

		private static String text(double number) {
			return number == Math.rint(number) && Math.abs(number) < 1e9
					? String.valueOf((long) number)
					: String.valueOf(number);
		}

		private void atPragma(String message) {
			add(at, message);
		}

		private void atDeclaration(String message) {
			add(here, message);
		}

		private void add(SourceLocation where, String message) {
			diagnostics.add(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR, message, where.file(),
					where.line()));
		}
	}
}
