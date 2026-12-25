package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;

/**
 * The out variables of a pass, as its compiled text declares them: the
 * names {@code output=} reads by and the locations they are written to.
 * Declared in an include they are the pass's too. What stands in a
 * condition is not judged: the driver says what it says of the branch it
 * compiles, and here the names and locations of every branch are the
 * pass's, a name and a location written twice being one. A file with
 * several outputs of its own is told what the engine cannot draw.
 */
public final class PassOutputs {
	/**
	 * location is -1 where no layout says it and there are several, or
	 * where fault says why the number is not one; a single output, or one
	 * in a condition, without a layout is at 0, as it always was. line,
	 * from 1, is of the text scanned. format is what its type gives, or its
	 * line, null where nothing says it.
	 */
	public record Output(String name, int location, String type,
			boolean array, boolean conditional, int line, String fault,
			Format format) {
		// Whether its type is none of the language's.
		boolean isStruct() {
			return !array && !type.matches(
					"float|u?int|bool|[iub]?vec[234]|mat[234](x[234])?");
		}
	}

	/** An error of a file's outputs, at line of its text. */
	record Problem(int line, String message) {
	}

	static final Pattern DECLARATION = Pattern.compile(
			"(?:\\blayout\\s*\\(([^)]*)\\)\\s*)?\\bout\\s+" +
					"(?:(?:highp|mediump|lowp)\\s+)?([A-Za-z_]\\w*)" +
					"(\\s*\\[[^\\]]*\\])?\\s+([^;{}()]*);");
	private static final Pattern LOCATION = Pattern.compile(
			"\\blocation\\s*=\\s*([^,]*)");
	private static final Pattern NUMBER = Pattern.compile(
			"(?:0[xX][0-9a-fA-F]+|[0-9]+)[uU]?");

	private PassOutputs() {
	}

	/** The names of text, which is a file of its own. */
	public static List<String> names(String text) {
		PreprocessorScan scan = PreprocessorScan.scan(
				SourceText.lines(text), null);
		List<String> names = new ArrayList<>();
		for (Output output : scan(scan.code(), scan.depths())) {
			names.add(output.name());
		}
		return names;
	}

	// A number as GLSL writes one: decimal, 0x hex, or octal with a
	// leading 0. Null where it is none, or does not fit.
	private static Integer number(String text) {
		if (!NUMBER.matcher(text).matches()) {
			return null;
		}
		String digits = text.replaceAll("[uU]$", "");
		try {
			if (digits.startsWith("0x") || digits.startsWith("0X")) {
				return Integer.parseInt(digits.substring(2), 16);
			}
			return digits.length() > 1 && digits.startsWith("0")
					? Integer.parseInt(digits, 8) : Integer.parseInt(digits);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	// Whether text is a number as GLSL writes one, whatever its size.
	private static boolean isNumber(String text) {
		return NUMBER.matcher(text).matches() && !isBadOctal(text);
	}

	// 09: a leading 0 makes it octal, which has no 8 or 9.
	private static boolean isBadOctal(String text) {
		return text.matches("0[0-9]*[89][0-9]*[uU]?");
	}

	// depths: how many conditional blocks surround each line.
	static List<Output> scan(List<String> code, List<Integer> depths) {
		return distinct(all(code, depths));
	}

	// As scan, and what several branches declare alike once for each.
	static List<Output> all(List<String> code, List<Integer> depths) {
		int size = 0;
		for (String line : code) {
			size += line.length() + 1;
		}
		int length = size;
		StringBuilder text = Room.whole(2L * length,
				() -> new StringBuilder(length));
		for (String line : code) {
			text.append(line).append('\n');
		}
		List<Output> found = new ArrayList<>();
		// Most texts have none, and the pattern tries every word.
		if (text.indexOf("out") < 0) {
			return found;
		}
		Matcher match = DECLARATION.matcher(text);
		int line = 1, at = 0;
		while (match.find()) {
			for (; at < match.start(); ++at) {
				line += text.charAt(at) == '\n' ? 1 : 0;
			}
			Matcher where = match.group(1) != null
					? LOCATION.matcher(match.group(1)) : null;
			int location = -1;
			String fault = null;
			if (where != null && where.find()) {
				String token = where.group(1).trim();
				Integer number = number(token);
				if (number != null) {
					location = number;
				} else if (isBadOctal(token)) {
					fault = "the location " + token + " is octal, because " +
							"of its leading 0, and octal has no 8 or 9";
				} else if (isNumber(token)) {
					fault = "the location is too large, write a small " +
							"number as in layout(location = 1)";
				} else {
					fault = "the location must be a number, as in " +
							"layout(location = 1)";
				}
			}
			boolean conditional = depths != null && line <= depths.size() &&
					depths.get(line - 1) > 0;
			for (String declarator : match.group(4).split(",")) {
				String name = declarator.trim().split("[^\\w]", 2)[0];
				if (!name.isEmpty()) {
					found.add(new Output(name, location, match.group(2),
							match.group(3) != null ||
									declarator.contains("["),
							conditional, line, fault,
							whole(match.group(2))));
				}
			}
		}
		return resolved(found);
	}

	// One without a layout is at 0 where nothing asks for more: in a
	// condition, or the only one of the file that is not.
	private static List<Output> resolved(List<Output> found) {
		Set<String> own = new HashSet<>();
		for (Output o : found) {
			if (!o.conditional()) {
				own.add(o.name());
			}
		}
		List<Output> outputs = new ArrayList<>();
		for (Output o : found) {
			outputs.add(o.location() < 0 && o.fault() == null &&
					(o.conditional() || own.size() < 2)
					? new Output(o.name(), 0, o.type(), o.array(),
					o.conditional(), o.line(), null, o.format()) : o);
		}
		return outputs;
	}

	// A name at a location written twice is one output.
	static List<Output> distinct(List<Output> all) {
		List<Output> outputs = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (Output o : all) {
			if (seen.add(o.name() + "@" + o.location() + o.format())) {
				outputs.add(o);
			}
		}
		return outputs;
	}

	/**
	 * The location of the one of drawn that an output of this name starts
	 * as: of several the one of the same name; -1 when there is none.
	 */
	static int start(List<Output> drawn, String name) {
		int from = above(drawn, 0);
		for (Output o : drawn) {
			from = drawn.size() > 1 && o.name().equals(name)
					? Math.max(0, o.location()) : from;
		}
		return from;
	}

	// Whole numbers without a sign need no word: the type says how many a
	// pixel has. Null for any other type.
	private static Format whole(String type) {
		return switch (type) {
			case "uint" -> Format.R32UI;
			case "uvec2" -> Format.RG32UI;
			case "uvec4" -> Format.RGBA32UI;
			default -> null;
		};
	}

	/** The format at location, unsaid where no text says one. */
	static Format format(List<Output> outputs, int location, Format unsaid) {
		for (Output o : outputs) {
			if (o.location() == location) {
				return o.format() != null ? o.format() : unsaid;
			}
		}
		return unsaid;
	}

	/** Their names, as a message lists them. */
	static String list(List<Output> outputs) {
		StringBuilder names = new StringBuilder();
		for (Output o : outputs) {
			names.append(names.length() > 0 ? ", " : "").append(o.name());
		}
		return names.toString();
	}

	/**
	 * The location of the output that a line above line is of: a pass of
	 * one has it wherever the line stands, also where it is no variable
	 * but gl_FragColor. -1 when it is of none.
	 */
	static int above(List<Output> outputs, int line) {
		boolean one = true;
		for (Output o : outputs) {
			if (o.line() == line) {
				return Math.max(0, o.location());
			}
			one &= o.location() == outputs.get(0).location() &&
					(o.location() >= 0 || outputs.size() == 1);
		}
		return !one ? -1 : outputs.isEmpty() ? 0
				: Math.max(0, outputs.get(0).location());
	}

	/**
	 * The line of the output at location, which a se output line of it is
	 * written above; 0 where that may stand anywhere.
	 */
	public static int lineOf(PreprocessorScan scan, int location) {
		List<Output> outputs = scan(scan.code(), scan.depths());
		for (Output o : outputs) {
			if (above(outputs, 0) < 0 && o.location() == location) {
				return o.line();
			}
		}
		return 0;
	}

	/** Whether line declares one of them. */
	static boolean declares(List<Output> outputs, int line) {
		for (Output o : outputs) {
			if (o.line() == line) {
				return true;
			}
		}
		return false;
	}

	/** The outputs with format for what location holds of floats. */
	static List<Output> inFormat(List<Output> outputs, int location,
			Format format) {
		List<Output> all = new ArrayList<>();
		for (Output o : outputs) {
			all.add(o.location() != location || o.format() != null ? o
					: new Output(o.name(), location, o.type(), o.array(),
					o.conditional(), o.line(), o.fault(), format));
		}
		return all;
	}

	/**
	 * Why the engine cannot draw them; what stands in a condition is left
	 * to the driver, except that one location has one format.
	 */
	static List<Problem> problems(List<Output> outputs) {
		List<Problem> problems = new ArrayList<>();
		List<Output> own = new ArrayList<>();
		for (Output o : outputs) {
			if (!o.conditional()) {
				own.add(o);
			}
			Output first = first(outputs, o.location());
			if (o.location() >= 0 && o.format() != first.format()) {
				problems.add(new Problem(o.line(), o.name() + " is " +
						o.type() + " here and " + first.name() + " is " +
						first.type() + " at the same location: write the " +
						"same type in every branch"));
			}
		}
		if (own.size() == 1 && noFormat(own.get(0)) != null) {
			problems.add(new Problem(own.get(0).line(),
					noFormat(own.get(0))));
		}
		if (own.size() < 2) {
			return problems;
		}
		for (int i = 0; i < own.size(); ++i) {
			Output o = own.get(i);
			String message = null;
			if (o.array()) {
				message = o.name() + " is an array: write one out " +
						"variable for each output, each with its own " +
						"layout(location = n)";
			} else if (o.fault() != null) {
				message = o.name() + ": " + o.fault();
			} else if (o.location() < 0) {
				message = o.name() + " has no location: with several " +
						"outputs each needs layout(location = n)";
			} else if (noFormat(o) != null) {
				message = noFormat(o);
			} else if (o.format() == null && !o.type().equals("vec4")) {
				message = o.name() + " is a " + o.type() + ": an output " +
						"is drawn into a texture of four numbers, write " +
						"out vec4 " + o.name() + ";";
			} else {
				for (int j = 0; j < i && message == null; ++j) {
					message = own.get(j).location() == o.location()
							? o.name() + " and " + own.get(j).name() +
							" are both at location " + o.location()
							: null;
				}
			}
			if (message != null) {
				problems.add(new Problem(o.line(), message));
			}
		}
		return problems;
	}

	private static Output first(List<Output> outputs, int location) {
		for (Output o : outputs) {
			if (o.location() == location) {
				return o;
			}
		}
		throw new IllegalArgumentException();
	}

	// Whole numbers that no target holds: what GL draws then is undefined,
	// and it says so to nobody. Null for what a target holds.
	private static String noFormat(Output o) {
		String write = switch (o.type()) {
			case "int" -> "uint";
			case "ivec2" -> "uvec2";
			case "ivec3", "ivec4", "uvec3" -> "uvec4";
			default -> null;
		};
		return write == null ? null : o.name() + (o.type().equals("uvec3")
				? " is a uvec3: whole numbers are held as one, two or four"
				: " is an " + o.type() + ": whole numbers are held without " +
				"a sign") + ", write out " + write + " " + o.name() + ";";
	}
}
