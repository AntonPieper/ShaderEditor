package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Text;

/**
 * Host lines as they were written before se target was se pass, the format
 * and the start of an output stood at the output, a pass that reads itself said self, and a
 * read of a file with several outputs said which, written as they are now;
 * nothing else of a text changes. The build refuses the old ones, each at
 * its line. Where a line of now cannot say what the old one did, the file
 * stays as it is.
 */
public final class OldLines {
	private static final Pattern TARGET = Pattern.compile(
			"(\\s*#\\s*pragma\\s+se\\s+)target\\b(.*)", Pattern.DOTALL);
	private static final Pattern OF_OUTPUT = Pattern.compile(
			"\\s(format=[^\\s/]+|initial=\"[^\"]*\")");
	private static final Pattern EMPTY = Pattern.compile(
			"\\s*#\\s*pragma\\s+se\\s+target\\s*(//.*|/\\*.*)?",
			Pattern.DOTALL);

	private static final Pattern INPUT = Pattern.compile(
			"(\\s*#\\s*pragma\\s+se\\s+input\\s+)\"([^\"]*)\"(.*?)(\\s*)",
			Pattern.DOTALL);
	// A text has no output, and self would be the file of the line.
	private static final Pattern AS_TEXT = Pattern.compile(
			"\\sas=text(?!\\S)");
	private static final Pattern BACKBUFFER = Pattern.compile(
			"\\bbackbuffer\\b");

	/**
	 * The text of a file as it is written now, the same when nothing in it
	 * is old; or as it was, with the problem that says why.
	 */
	public record Updated(String text, String problem) {
	}

	private final ProjectPath file;
	private final ProjectFiles files;
	private final Builtins builtins;
	private final Map<ProjectPath, PassSource> passes = new HashMap<>();
	private final List<String> lines;
	private final List<String> code;

	private OldLines(ProjectPath file, ProjectFiles files, Builtins builtins,
			List<String> lines, List<String> code) {
		this.file = file;
		this.files = files;
		this.builtins = builtins;
		this.lines = lines;
		this.code = code;
	}

	/**
	 * Whether the line of file is one {@link #update} writes anew, as far
	 * as it tells by itself.
	 */
	public static boolean has(ProjectPath file, String line) {
		String code = PreprocessorScan.code(line);
		Matcher input = INPUT.matcher(code);
		return !code.endsWith("\\") && (isTarget(line) ||
				input.matches() && !saysText(input) &&
				isItself(file, named(file, input)));
	}

	private static boolean isTarget(String line) {
		return TARGET.matcher(line).matches();
	}

	private static ProjectPath named(ProjectPath file, Matcher input) {
		return ProjectPath.resolve(file, input.group(2)).value();
	}

	private static boolean saysText(Matcher input) {
		return AS_TEXT.matcher(input.group(3)).find();
	}

	// Whether named is the pass that file is of.
	private static boolean isItself(ProjectPath file, ProjectPath named) {
		return named != null && ShaderLanguage.passFile(named).equals(
				ShaderLanguage.passFile(file));
	}

	/** What becomes of text, which is file's; files has the others. */
	public static Updated update(ProjectPath file, String text,
			ProjectFiles files, Builtins builtins) {
		List<String> lines = new ArrayList<>(Arrays.asList(
				text.split("\n", -1)));
		PreprocessorScan scan = PreprocessorScan.scan(lines, null);
		OldLines old = new OldLines(file, path -> path.equals(file)
				? ProjectFiles.content(Text.of(text)) : files.read(path),
				builtins, lines, scan.code());
		for (PreprocessorScan.Directive directive : scan.directives()) {
			int line = directive.line() - 1;
			if (directive.kind() != PreprocessorScan.Kind.PRAGMA ||
					directive.end() != directive.line()) {
				continue;
			}
			old.input(line);
			String problem = isTarget(lines.get(line)) ? old.toOutputs(line)
					: null;
			if (problem != null) {
				return new Updated(text, file + ": " + problem);
			}
		}
		lines.removeAll(Collections.singleton(null));
		return new Updated(String.join("\n", lines), null);
	}

	// Null where no text is.
	private PassSource pass(ProjectPath of) {
		if (!passes.containsKey(of)) {
			passes.put(of, files.read(of)
					instanceof ProjectFiles.Content content &&
					FileKind.of(content.bytes()) == FileKind.TEXT
					? Glsl.pass(files, of, ProjectLimits.DEFAULT, builtins,
					ShaderLanguage.passOf(of.toString()) != null) : null);
		}
		return passes.get(of);
	}

	// Of a file with several outputs it read the one at location 0.
	private void input(int line) {
		Matcher input = INPUT.matcher(code.get(line));
		ProjectPath named = input.matches() && !saysText(input)
				? named(file, input) : null;
		if (named == null) {
			return;
		}
		PassSource read = input.group(3).contains("output=") ? null
				: pass(ShaderLanguage.passFile(named));
		String output = "";
		if (read != null && PassOutputs.above(read.outputs(), 0) < 0) {
			for (PassOutputs.Output of : read.outputs()) {
				output = of.location() == 0 && output.isEmpty()
						? " output=" + of.name() : output;
			}
		}
		StringBuilder now = new StringBuilder(lines.get(line));
		now.insert(input.end(3), output);
		if (isItself(file, named)) {
			now.replace(input.start(2) - 1, input.end(2) + 1,
					HostDirective.SELF);
		}
		lines.set(line, now.toString());
	}

	// The format was of every output, what it starts as of the one the
	// pass reads of the frame before, or of the one at location 0. Every
	// line keeps its place in lines, what is new stands in front of it.
	private String toOutputs(int line) {
		String was = lines.get(line);
		StringBuilder left = new StringBuilder(was);
		String format = "", initial = "";
		Matcher options = OF_OUTPUT.matcher(code.get(line));
		while (options.find()) {
			String option = options.group(1);
			int gone = was.length() - left.length();
			left.delete(options.start() - gone, options.end() - gone);
			if (option.startsWith("initial=")) {
				initial = " " + option;
			} else if (!option.endsWith("ui")) {
				format = " " + option;
			}
		}
		String end = was.endsWith("\r") ? "\r" : "";
		Matcher empty = EMPTY.matcher(left);
		boolean gone = empty.matches();
		String note = gone && empty.group(1) != null
				? empty.group(1).stripTrailing() : "";
		String now = TARGET.matcher(left).replaceFirst("$1pass$2");
		PassSource pass = pass(file);
		List<PassOutputs.Output> outputs = pass.outputs();
		boolean one = PassOutputs.above(outputs, 0) >= 0;
		String all = (outputs.isEmpty() || outputs.get(0).format() == null
				? format : "") + initial;
		if (one && !all.isEmpty()) {
			lines.set(line, (gone ? "" : now + "\n") +
					"#pragma se output" + all +
					(note.isEmpty() ? "" : " " + note) + end);
		} else {
			lines.set(line, !gone ? now
					: note.isEmpty() ? null : note + end);
		}
		if (outputs.isEmpty() && !initial.isEmpty()) {
			return otherStart("gl_FragColor", initial);
		}
		int started = started();
		// From the last on, as two may share a line.
		for (int i = outputs.size() - 1; i >= 0; --i) {
			PassOutputs.Output output = outputs.get(i);
			// Once it is written there, the file has nothing left to say.
			HostDirective.Output said = pass.said().get(output.location());
			boolean starts = !initial.isEmpty() &&
					(one || output.location() == started) &&
					(said == null || said.initial() == null);
			String says = (output.format() == null ? format : "") +
					(starts ? initial : "");
			String problem = starts ? otherStart(output.name(), initial)
					: null;
			if (problem != null) {
				return problem;
			} else if (!one && !says.isEmpty()) {
				SourceLocation at = pass.sourceMap().locate(output.line());
				if (!file.equals(at.file())) {
					return "output " + output.name() + " is declared in " +
							at.file() + ", write #pragma se output" + says +
							" right above it there";
				}
				above(at.line() - 1, output.name(),
						"#pragma se output" + says + end + "\n", end);
			}
		}
		return null;
	}

	// Right above the declaration, whatever stands before it on its line,
	// as that may end a comment.
	private void above(int line, String name, String says, String end) {
		String text = lines.get(line);
		Matcher declared = PassOutputs.DECLARATION.matcher(code.get(line));
		int at = 0;
		while (declared.find()) {
			if (declared.group(4).split("\\W", 2)[0].equals(name)) {
				at = declared.start();
			}
		}
		String before = text.substring(0, at).stripTrailing();
		lines.set(line, before.isEmpty() ? says + text
				: before + end + "\n" + says + text.substring(at));
	}

	// Why what name starts as is another picture now, or null: of several
	// outputs a shader gave the one at location 0, and gives the one of
	// the same name.
	private String otherStart(String name, String initial) {
		ProjectPath seed = ProjectPath.resolve(file, initial.substring(
				initial.indexOf('"') + 1, initial.length() - 1)).value();
		PassSource shader = seed != null ? pass(seed) : null;
		if (shader == null) {
			return null;
		}
		List<PassOutputs.Output> drawn = shader.outputs();
		return PassOutputs.above(drawn, 0) >= 0 ||
				PassOutputs.start(drawn, name) == 0 ? null
				: "output " + name + " starts as the output at location 0 " +
				"of " + seed + ", give both the same name";
	}

	// The location of the output that initial= filled.
	private int started() {
		List<PassSource> sources = new ArrayList<>(List.of(pass(file)));
		String name = ShaderLanguage.vertexOf(file.toString());
		ProjectPath vertex = name != null ? ProjectPath.parse(name).value()
				: null;
		if (vertex != null && pass(vertex) != null) {
			sources.add(pass(vertex));
		}
		int started = Integer.MAX_VALUE;
		for (PassSource source : sources) {
			if (BACKBUFFER.matcher(String.join("\n", source.code()))
					.find()) {
				return 0;
			}
			for (HostDirective.Input input : source.inputs()) {
				if (!input.isSelf() && !file.equals(input.source()) ||
						input.frame() != HostDirective.Frame.PREVIOUS) {
					continue;
				}
				int read = 0;
				for (PassOutputs.Output output : sources.get(0).outputs()) {
					read = output.name().equals(input.output())
							? output.location() : read;
				}
				started = Math.min(started, read);
			}
		}
		return started == Integer.MAX_VALUE ? 0 : started;
	}
}
