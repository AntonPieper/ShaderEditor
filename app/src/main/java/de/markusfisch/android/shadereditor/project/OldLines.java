package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Host lines as they were written before se target was se pass, the format
 * and the start of an output stood at it, and a pass that reads itself said
 * self, written as they are now; nothing else of a text changes. The build
 * refuses the old ones, each at its line.
 */
public final class OldLines {
	private static final Pattern TARGET = Pattern.compile(
			"(\\s*#\\s*pragma\\s+se\\s+)target\\b(.*)", Pattern.DOTALL);
	private static final Pattern OF_OUTPUT = Pattern.compile(
			"\\s(format=[^\\s/]+|initial=\"[^\"]*\")");
	private static final Pattern EMPTY = Pattern.compile(
			"\\s*#\\s*pragma\\s+se\\s+target\\s*(//.*)?");

	private static final Pattern INPUT = Pattern.compile(
			"(\\s*#\\s*pragma\\s+se\\s+input\\s+)\"([^\"]*)\"(.*?)(\\s*)",
			Pattern.DOTALL);

	private OldLines() {
	}

	/** Whether the line of file is one {@link #update} writes anew. */
	public static boolean has(ProjectPath file, String line) {
		String code = PreprocessorScan.code(line);
		return isTarget(code) || itself(file, code) != null;
	}

	private static boolean isTarget(String code) {
		return TARGET.matcher(code).matches();
	}

	// The parts of an input that names the pass it is in, or null.
	private static Matcher itself(ProjectPath file, String code) {
		Matcher input = INPUT.matcher(code);
		ProjectPath named = input.matches()
				? ProjectPath.resolve(file, input.group(2)).value() : null;
		return named != null && ShaderLanguage.passFile(named).equals(
				ShaderLanguage.passFile(file)) ? input : null;
	}

	/** The text of file as it is written now; the same when it is new. */
	public static String update(ProjectPath file, String text) {
		List<String> lines = new ArrayList<>(Arrays.asList(
				text.split("\n", -1)));
		PreprocessorScan scan = PreprocessorScan.scan(lines, null);
		for (int line : pragmas(scan)) {
			Matcher input = itself(file, scan.code().get(line));
			if (input != null) {
				lines.set(line, self(input, lines.get(line), scan));
			}
		}
		// Each writes lines, so the next is looked for anew.
		for (boolean found = true; found; ) {
			found = false;
			scan = PreprocessorScan.scan(lines, null);
			for (int line : pragmas(scan)) {
				if (!found && isTarget(scan.code().get(line))) {
					toOutputs(file, lines, line, scan);
					found = true;
				}
			}
		}
		return String.join("\n", lines);
	}

	// From 0, of those that stand on one line.
	private static List<Integer> pragmas(PreprocessorScan scan) {
		List<Integer> lines = new ArrayList<>();
		for (PreprocessorScan.Directive directive : scan.directives()) {
			if (directive.kind() == PreprocessorScan.Kind.PRAGMA &&
					directive.end() == directive.line()) {
				lines.add(directive.line() - 1);
			}
		}
		return lines;
	}

	// Of several outputs it read the one at location 0.
	private static String self(Matcher input, String line,
			PreprocessorScan scan) {
		List<PassOutputs.Output> outputs = PassOutputs.scan(scan.code(),
				scan.depths());
		String options = input.group(3);
		String output = "";
		for (PassOutputs.Output of : outputs) {
			output = of.location() == 0 && output.isEmpty() &&
					PassOutputs.above(outputs, 0) < 0 &&
					!options.contains("output=")
					? " output=" + of.name() : output;
		}
		return input.group(1) + HostDirective.SELF + options + output +
				line.substring(input.end(3));
	}

	// The format was of every output, what it starts as of the one the
	// pass reads of the frame before, or of the one at location 0.
	private static void toOutputs(ProjectPath file, List<String> lines,
			int line, PreprocessorScan scan) {
		StringBuilder left = new StringBuilder(lines.get(line));
		String format = "", initial = "";
		Matcher options = OF_OUTPUT.matcher(scan.code().get(line));
		while (options.find()) {
			String option = options.group(1);
			left.delete(options.start() - lines.get(line).length() +
					left.length(), options.end() -
					lines.get(line).length() + left.length());
			if (option.startsWith("initial=")) {
				initial = " " + option;
			} else if (!option.endsWith("ui")) {
				format = " " + option;
			}
		}
		String now = TARGET.matcher(left).replaceFirst("$1pass$2");
		List<PassOutputs.Output> outputs = PassOutputs.scan(scan.code(),
				scan.depths());
		int started = started(file, scan, outputs);
		String end = now.endsWith("\r") ? "\r" : "";
		// By the line, from 0, that each new one goes before.
		Map<Integer, String> added = new TreeMap<>();
		boolean one = PassOutputs.above(outputs, 0) >= 0;
		for (PassOutputs.Output output : outputs) {
			String says = (output.format() == null ? format : "") +
					(one || output.location() == started ? initial : "");
			if (!output.conditional() && !says.isEmpty()) {
				added.put(output.line() - 1, says);
			}
		}
		if (added.isEmpty() && !(format + initial).isEmpty() &&
				(outputs.isEmpty() || outputs.get(0).format() == null ||
						!initial.isEmpty())) {
			added.put(line + 1, format + initial);
		}
		Matcher empty = EMPTY.matcher(left);
		boolean gone = empty.matches();
		String note = gone && empty.group(1) != null
				? " " + empty.group(1).stripTrailing() : "";
		List<String> updated = new ArrayList<>();
		for (int i = 0; i <= lines.size(); ++i) {
			String says = added.get(i);
			if (says != null) {
				updated.add("#pragma se output" + says + note + end);
				note = "";
			}
			if (i < lines.size() && (i != line || !gone)) {
				updated.add(i == line ? now : lines.get(i));
			}
		}
		lines.clear();
		lines.addAll(updated);
	}

	private static int started(ProjectPath file, PreprocessorScan scan,
			List<PassOutputs.Output> outputs) {
		int started = Integer.MAX_VALUE;
		for (PreprocessorScan.Directive directive : scan.directives()) {
			HostDirective parsed = directive.kind() ==
					PreprocessorScan.Kind.PRAGMA &&
					HostDirective.isHostPragma(directive.argument())
					? HostDirective.parse(directive.argument(),
					new SourceLocation(file, directive.line(), null)) : null;
			HostDirective.Input input = parsed != null ? parsed.input() : null;
			if (input == null || !input.isSelf() ||
					input.frame() != HostDirective.Frame.PREVIOUS) {
				continue;
			}
			int read = 0;
			for (PassOutputs.Output output : outputs) {
				read = output.name().equals(input.output())
						? output.location() : read;
			}
			started = Math.min(started, read);
		}
		return started == Integer.MAX_VALUE ? 0 : started;
	}
}
