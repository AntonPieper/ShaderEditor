package de.markusfisch.android.shadereditor.project;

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
		reader.atDeclaration(Said.of(text.startsWith("uniform")
				? Said.Kind.ONLY_TIME
				: !text.startsWith("const")
				? Said.Kind.CONTROL_FOLLOWED
				: Said.Kind.CONTROL_LINE));
		return null;
	}

	/**
	 * Return the control over input, whose line is code, or null after
	 * adding the error at the pragma: a photo has to fit in the place of the
	 * file it reads, with what else the line says.
	 */
	static Control picture(HostDirective.ControlLine pragma,
			SourceLocation at, HostDirective.Input input, String code,
			List<ProjectDiagnostic> diagnostics) {
		Said.Kind wrong = pragma.min() != null || pragma.max() != null ||
				pragma.choices() != null
				? Said.Kind.CONTROL_PICTURE_OPTIONS
				: input.source() == null || input.readsText() ||
				input.texture() != HostDirective.TextureKind.FLAT
				? Said.Kind.CONTROL_PICTURE
				: input.frame() != null || input.output() != null ||
				input.as() != null
				? Said.Kind.CONTROL_PICTURE_PASS : null;
		if (wrong != null) {
			diagnostics.add(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR, Said.of(wrong),
					at.file(), at.line()));
			return null;
		}
		int quote = code.indexOf('"');
		int end = code.indexOf('"', quote + 1);
		return new Control(input.file(), at.line(), input.line(),
				input.uniform(), pragma.name() != null ? pragma.name()
				: Control.nameOf(input.uniform()), Control.Kind.PICTURE, 0, 0,
				List.of(), Control.Value.picture(code.substring(quote + 1,
				end)), null, new Control.Span(quote, end + 1));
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
				atPragma(Said.of(Said.Kind.TIME_NO_CHOICES));
			}
			if (min == null || max == null) {
				atPragma(Said.of(Said.Kind.TIME_NEEDS_RANGE));
			} else if (range(min, max, false)) {
				if (min < 0) {
					atPragma(Said.of(Said.Kind.TIME_MIN, text(min)));
				} else if (min > 1 || max < 1) {
					atPragma(Said.of(Said.Kind.TIME_ONE));
				}
			}
			return bad() ? null : new Control(here.file(), at.line(),
					here.line(), Control.TIME, name("Speed"),
							Control.Kind.SPEED, min, max,
					List.of(), Control.Value.of(1), null, null);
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
					atPragma(Said.of(Said.Kind.VEC3_COLOUR));
				}
				return finish(m, Control.Kind.COLOUR, 0, 1, List.of(),
						colour(value), statement, span);
			} else if (choices != null) {
				if (type.equals("float")) {
					atPragma(Said.of(Said.Kind.CHOICES_INT));
					return null;
				} else if (pragma.min() != null || pragma.max() != null) {
					atPragma(Said.of(Said.Kind.CHOICES_OR_RANGE));
				}
				Integer author = whole(value);
				if (author != null && (author < 0 ||
						author >= choices.size())) {
					atDeclaration(Said.of(Said.Kind.NO_CHOICE, author,
							choices.size() - 1));
				}
				return finish(m, Control.Kind.CHOICE, 0, choices.size() - 1,
						choices, author == null ? null
								: Control.Value.of(author), statement, span);
			}
			boolean flat = type.equals("float");
			Double min = pragma.min();
			Double max = pragma.max();
			if (min == null || max == null) {
				atPragma(Said.of(flat ? Said.Kind.NEEDS_RANGE
						: Said.Kind.NEEDS_RANGE_OR_CHOICES, type));
			} else {
				range(min, max, !flat);
			}
			Control.Value author;
			if (flat) {
				author = real(value);
			} else {
				Integer number = whole(value);
				author = number == null ? null : Control.Value.of(number);
			}
			if (author != null && !bad() && (author.number() < min ||
					author.number() > max)) {
				atDeclaration(Said.of(Said.Kind.OUTSIDE_RANGE, value, text(min),
						text(max)));
			}
			return finish(m, flat ? Control.Kind.FLOAT : Control.Kind.INT,
					min != null ? min : 0, max != null ? max : 0, List.of(),
					author, statement, span);
		}

		private Control finish(Matcher m, Control.Kind kind, double min,
				double max, List<String> choices, Control.Value author,
				Control.Span statement, Control.Span value) {
			String constant = m.group(3);
			return bad() || author == null ? null : new Control(here.file(),
					at.line(), here.line(), constant,
							name(Control.nameOf(constant)),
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
				atPragma(Said.of(Said.Kind.MIN_BELOW_MAX, text(min),
						text(max)));
			} else if (Math.abs(min) > most || Math.abs(max) > most) {
				atPragma(Said.of(whole ? Said.Kind.FITS_INT
						: Said.Kind.FITS_FLOAT));
			} else if (whole && (min != Math.rint(min) ||
					max != Math.rint(max))) {
				atPragma(Said.of(Said.Kind.INT_WHOLE_RANGE));
			}
			return !bad();
		}

		private Control.Value real(String value) {
			Double number = number(value);
			if (number == null || !isReal(value)) {
				atDeclaration(Said.of(Said.Kind.FLOAT_VALUE, value));
			} else if (Math.abs(number) > Float.MAX_VALUE) {
				atDeclaration(Said.of(Said.Kind.VALUE_TOO_LARGE, value));
			} else {
				return Control.Value.of(number);
			}
			return null;
		}

		private Integer whole(String value) {
			if (!WHOLE.matcher(value).matches()) {
				atDeclaration(Said.of(Said.Kind.INT_VALUE, value));
				return null;
			}
			try {
				return Integer.valueOf(value);
			} catch (NumberFormatException e) {
				atDeclaration(Said.of(Said.Kind.INT_NO_FIT, value));
				return null;
			}
		}

		private Control.Value colour(String value) {
			Matcher m = VECTOR.matcher(value);
			if (!m.matches()) {
				atDeclaration(Said.of(Said.Kind.COLOUR_FORM, value));
				return null;
			}
			double[] parts = new double[3];
			int count = 0;
			for (int i = 1; i <= 3 && m.group(i) != null; ++i) {
				Double number = number(m.group(i));
				if (number == null) {
					atDeclaration(Said.of(Said.Kind.NO_NUMBER, m.group(i)));
					return null;
				} else if (number < 0 || number > 1) {
					atDeclaration(Said.of(Said.Kind.COLOUR_PART, m.group(i)));
					return null;
				}
				parts[count++] = number;
			}
			return count == 1
					? Control.Value.of(parts[0], parts[0], parts[0])
					: Control.Value.of(parts);
		}

		private static String text(double number) {
			return number == Math.rint(number) && Math.abs(number) < 1e9
					? String.valueOf((long) number)
					: String.valueOf(number);
		}

		private void atPragma(Said message) {
			add(at, message);
		}

		private void atDeclaration(Said message) {
			add(here, message);
		}

		private void add(SourceLocation where, Said message) {
			diagnostics.add(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR, message, where.file(),
					where.line()));
		}
	}
}
