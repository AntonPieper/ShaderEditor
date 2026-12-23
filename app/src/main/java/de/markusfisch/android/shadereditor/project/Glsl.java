package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;

/**
 * GLSL as a project reads it: the one place the rest of the project layer
 * reaches the GLSL classes, through {@link ShaderLanguage}.
 */
final class Glsl {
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
		List<PassOutputs.Output> outputs = vertex ? List.of()
				: PassOutputs.scan(code, scan.depths());
		List<ProjectDiagnostic> diagnostics = new ArrayList<>(
				directives.diagnostics());
		HostDirective.Target target = directives.target();
		HostDirective.Format format = target != null ? target.format() : null;
		if (outputs.isEmpty() && !vertex && format != null && format.whole) {
			diagnostics.add(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR, "format=" +
					format.name().toLowerCase(Locale.ROOT) + " holds whole " +
					"numbers, which only an out variable writes: begin " +
					"with #version 300 es and write out uvec4 color;",
					target.file(), target.line()));
		}
		for (PassOutputs.Problem problem :
				PassOutputs.problems(outputs, format)) {
			SourceLocation at = directives.sourceMap().locate(problem.line());
			if (at != null && !at.isGenerated()) {
				diagnostics.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR, problem.message(),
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
							output.name() + " is an out variable and the " +
									"builtin uniform " + output.name() +
									" at once: rename the out variable",
							at.file(), at.line()));
				}
			}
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
				directives.sound(),
				directives.references(), diagnostics,
				assembly.unread(), main,
				main ? 0 : mainImageLine(code, directives.sourceMap(), file),
				outputs, directives.draw());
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

	static String declaration(TextureKind kind, String name) {
		// GLSL gives only sampler2D and samplerCube a precision by itself.
		return "uniform " + (kind == TextureKind.WHOLE ? "highp " : "") +
				HostDirectives.keyword(kind) + " " + name;
	}
}
