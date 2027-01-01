package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;

/**
 * GLSL as a project reads it: the one place the rest of the project layer
 * reaches the GLSL classes, through {@link ShaderLanguage}.
 */
final class Glsl {
	private static final Pattern VERSION_3 = Pattern.compile(
			"#\\s*version\\s+3");

	/** What a pass must define, as messages name it. */
	static final String ENTRY_POINT = "main";

	private static final Pattern MAIN = Pattern.compile("\\bmain\\b");
	private static final Pattern MAIN_IMAGE = Pattern.compile(
			"\\bvoid\\s+mainImage\\s*\\(");

	private Glsl() {
	}

	// Whether the text declares a uniform of this name.
	private static boolean declaresUniform(List<String> code, String name) {
		Pattern declaration = Pattern.compile("\\buniform\\s+(?:\\w+\\s+)*?" +
				Pattern.quote(name) + "\\s*[;\\[,=]");
		for (String line : code) {
			if (declaration.matcher(line).find()) {
				return true;
			}
		}
		return false;
	}

	// A vertex shader's out variables go to the fragment shader, not to
	// textures, so it has no outputs.
	static PassSource pass(ProjectFiles files, ProjectPath file,
			ProjectLimits limits, Builtins builtins, boolean vertex) {
		SourceAssembly assembly = SourceAssembly.assemble(files, file,
				limits);
		HostDirectives directives = HostDirectives.parse(assembly, builtins);
		PreprocessorScan scan = PreprocessorScan.scan(directives.lines(),
				null);
		List<String> code = scan.code();
		List<PassOutputs.Output> all = vertex ? List.of()
				: PassOutputs.all(code, scan.depths());
		List<PassOutputs.Output> outputs = PassOutputs.distinct(all);
		List<ProjectDiagnostic> diagnostics = new ArrayList<>(
				directives.diagnostics());
		for (PassOutputs.Problem problem :
				PassOutputs.problems(outputs)) {
			SourceLocation at = directives.sourceMap().locate(problem.line());
			if (at != null && !at.isGenerated()) {
				diagnostics.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR, problem.said(),
						at.file(), at.line()));
			}
		}
		for (PassOutputs.Output output : outputs) {
			if (builtins.names().contains(output.name()) &&
					declaresUniform(code, output.name())) {
				SourceLocation at = directives.sourceMap()
						.locate(output.line());
				if (at != null && !at.isGenerated()) {
					diagnostics.add(new ProjectDiagnostic(
							ProjectDiagnostic.Severity.ERROR,
							Said.of(Said.Kind.OUT_AND_BUILTIN,
									output.name()),
							at.file(), at.line()));
				}
			}
		}
		Map<Integer, HostDirective.Output> said = new TreeMap<>();
		for (HostDirectives.OutputLine line : directives.outputs()) {
			HostDirective.Output output = line.said();
			// An included file speaks of its own outputs only, and so
			// does a branch.
			boolean branch = line.above() > 0 &&
					scan.depths().get(line.above() - 1) > 0;
			int location = output.file().equals(file) && !branch ||
					PassOutputs.declares(all, line.above())
					? PassOutputs.above(all, line.above()) : -1;
			HostDirective.Output first = said.get(location);
			Said problem = problem(outputs, output, location,
					branch && first != null && first.says(output) ? null
							: first, vertex);
			if (problem != null) {
				diagnostics.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR, problem,
						output.file(), output.line()));
			} else {
				said.put(location, output);
			}
		}
		for (Map.Entry<Integer, HostDirective.Output> of : said.entrySet()) {
			outputs = PassOutputs.inFormat(outputs, of.getKey(),
					of.getValue().format());
		}
		boolean main = false;
		for (String line : code) {
			if (MAIN.matcher(line).find()) {
				main = true;
				break;
			}
		}
		return new PassSource(directives.lines(), code,
				directives.sourceMap(), assembly.versionLine(),
				directives.inputs(), directives.controls(), directives.target(),
				said, directives.sound(),
				directives.references(), diagnostics,
				assembly.unread(), main,
				main ? 0 : mainImageLine(code, directives.sourceMap(), file),
				outputs, directives.loop(), directives.draw(),
				directives.asks());
	}

	// Why output is not what the line says of location, or null; first is
	// the line that said something of it already.
	private static Said problem(List<PassOutputs.Output> outputs,
			HostDirective.Output output, int location,
			HostDirective.Output first, boolean vertex) {
		if (vertex) {
			return Said.of(Said.Kind.OUTPUT_IN_FRAGMENT);
		} else if (location < 0 && outputs.isEmpty()) {
			return Said.of(Said.Kind.WRITE_OUTPUT_HERE);
		} else if (location < 0) {
			return Said.of(Said.Kind.WRITE_ABOVE, PassOutputs.list(outputs));
		} else if (first != null) {
			return Said.of(Said.Kind.ONE_PER_OUTPUT, first.line());
		}
		HostDirective.Format own = PassOutputs.format(outputs, location,
				null);
		return own != null && output.format() != null
				? Said.of(Said.Kind.WHOLE_IS_FORMAT)
				: null;
	}

	// Where file itself defines mainImage, not an include of it.
	private static int mainImageLine(List<String> code, SourceMap map,
			ProjectPath file) {
		for (int i = 0; i < code.size(); ++i) {
			SourceLocation at = map.locate(i + 1);
			if (at != null && file.equals(at.file()) &&
					at.includedFrom() == null &&
					MAIN_IMAGE.matcher(code.get(i)).find()) {
				return at.line();
			}
		}
		return 0;
	}

	static String directive(String command) {
		return "#pragma se " + command;
	}

	// GLSL ES 3.00 or later, by the #version line.
	static boolean readsWholeNumbers(PassSource pass) {
		return pass.head() > 0 && VERSION_3.matcher(
				pass.lines().get(pass.head() - 1)).find();
	}

	// exact: of numbers that the lowp a sampler2D has by itself may round.
	static String declaration(TextureKind kind, String name, boolean exact) {
		// GLSL gives only sampler2D and samplerCube a precision by itself.
		return "uniform " + (exact || kind == TextureKind.WHOLE ? "highp " : "") +
				HostDirectives.keyword(kind) + " " + name;
	}
}
