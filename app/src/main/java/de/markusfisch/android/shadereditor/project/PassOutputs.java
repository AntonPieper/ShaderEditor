package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The out variables of a pass, as its compiled text declares them: the
 * names {@code output=} reads by and the locations they are written to.
 * Declared in an include they are the pass's too. A file with one has
 * nothing to check that its driver does not; a file with several is told
 * what the engine cannot draw.
 */
public final class PassOutputs {
	/**
	 * location is -1 where no layout says it and there are several;
	 * line, from 1, is of the text scanned.
	 */
	public record Output(String name, int location, String type,
			boolean array, boolean conditional, int line) {
	}

	/** An error of a file with several outputs, at line of its text. */
	record Problem(int line, String message) {
	}

	private static final Pattern DECLARATION = Pattern.compile(
			"(?:\\blayout\\s*\\(([^)]*)\\)\\s*)?\\bout\\s+" +
					"(?:(?:highp|mediump|lowp)\\s+)?([A-Za-z_]\\w*)\\s+" +
					"([^;{}()]*);");
	private static final Pattern LOCATION = Pattern.compile(
			"\\blocation\\s*=\\s*(\\d+)");

	private PassOutputs() {
	}

	/** The names of text, which is a file of its own. */
	public static List<String> names(String text) {
		List<String> lines = List.of(text.split("\n", -1));
		PreprocessorScan scan = PreprocessorScan.scan(lines, null);
		List<String> names = new ArrayList<>();
		for (Output output : scan(scan.code(), scan.depths())) {
			names.add(output.name());
		}
		return names;
	}

	// depths: how many conditional blocks surround each line.
	static List<Output> scan(List<String> code, List<Integer> depths) {
		String text = String.join("\n", code);
		List<Output> found = new ArrayList<>();
		Matcher match = DECLARATION.matcher(text);
		int line = 1, at = 0;
		while (match.find()) {
			for (; at < match.start(); ++at) {
				line += text.charAt(at) == '\n' ? 1 : 0;
			}
			Matcher where = match.group(1) != null
					? LOCATION.matcher(match.group(1)) : null;
			int location = where != null && where.find()
					? Integer.parseInt(where.group(1)) : -1;
			boolean conditional = depths != null && line <= depths.size() &&
					depths.get(line - 1) > 0;
			for (String declarator : match.group(3).split(",")) {
				String name = declarator.trim().split("[^\\w]", 2)[0];
				if (!name.isEmpty()) {
					found.add(new Output(name, location, match.group(2),
							declarator.contains("["), conditional, line));
				}
			}
		}
		if (found.size() == 1 && found.get(0).location() < 0) {
			Output one = found.get(0);
			found.set(0, new Output(one.name(), 0, one.type(), one.array(),
					one.conditional(), one.line()));
		}
		return found;
	}

	/** Why the engine cannot draw them, for a file with several. */
	static List<Problem> problems(List<Output> outputs) {
		List<Problem> problems = new ArrayList<>();
		if (outputs.size() < 2) {
			return problems;
		}
		for (int i = 0; i < outputs.size(); ++i) {
			Output o = outputs.get(i);
			String message = null;
			if (o.conditional()) {
				message = o.name() + " is declared inside #if: the " +
						"outputs of a pass must not depend on a condition";
			} else if (o.array()) {
				message = o.name() + " is an array: write one out " +
						"variable for each output, each with its own " +
						"layout(location = n)";
			} else if (o.location() < 0) {
				message = o.name() + " has no location: with several " +
						"outputs each needs layout(location = n)";
			} else if (!o.type().equals("vec4")) {
				message = o.name() + " is a " + o.type() + ": an output " +
						"is drawn into a texture of four numbers, write " +
						"out vec4 " + o.name() + ";";
			} else {
				for (int j = 0; j < i && message == null; ++j) {
					message = outputs.get(j).location() == o.location()
							? o.name() + " and " + outputs.get(j).name() +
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
}
