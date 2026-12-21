package de.markusfisch.android.shadereditor.project;

import java.util.List;
import java.util.regex.Matcher;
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
				directives.inputs(), directives.controls(), directives.target(),
				directives.sound(),
				directives.references(), directives.diagnostics(),
				assembly.unread(), main,
				main ? 0 : mainImageLine(code, directives.sourceMap(), file));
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

	static String declaration(TextureKind kind, String name) {
		return "uniform " + HostDirectives.keyword(kind) + " " + name;
	}

	// An include may declare more than a shader uses.
	static int lineOfUsed(List<String> lines, String uniform) {
		String code = String.join("\n", lines);
		Matcher declared = Pattern.compile("\\buniform\\b[^;]*\\b(" +
				uniform + ")\\b").matcher(code);
		if (!declared.find() || code.split("\\b" + uniform + "\\b", -1)
				.length < 3) {
			return 0;
		}
		return code.substring(0, declared.start(1)).split("\n", -1).length;
	}
}
