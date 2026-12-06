package de.markusfisch.android.shadereditor.project;

import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;

/**
 * GLSL as a project reads it. What a pass file is made of is found by
 * {@link SourceAssembly}, {@link HostDirectives} and
 * {@link PreprocessorScan}; this is where the rest of the project
 * layer reaches them, through {@link ShaderLanguage}.
 */
final class Glsl {
	/** What a pass must define, as messages name it. */
	static final String ENTRY_POINT = "main";

	private static final Pattern MAIN = Pattern.compile("\\bmain\\b");

	private Glsl() {
	}

	/**
	 * Read the pass file with its includes expanded and its
	 * {@code #pragma se} lines parsed.
	 */
	static PassSource pass(ProjectFiles files, ProjectPath file,
			ProjectLimits limits, Builtins builtins) {
		SourceAssembly assembly = SourceAssembly.assemble(files, file,
				limits);
		HostDirectives directives = HostDirectives.parse(assembly, builtins);
		List<String> code = PreprocessorScan.scan(directives.lines(),
				null).code();
		boolean main = false;
		for (String line : code) {
			if (MAIN.matcher(line).find()) {
				main = true;
				break;
			}
		}
		return new PassSource(directives.lines(), code,
				directives.sourceMap(), assembly.versionLine(),
				directives.inputs(), directives.target(),
				directives.references(), directives.diagnostics(),
				assembly.unread(), main);
	}

	/** Return how a texture read as kind is declared under name. */
	static String declaration(TextureKind kind, String name) {
		return "uniform " + HostDirectives.keyword(kind) + " " + name;
	}
}
