package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.JsonSyntax;
import de.markusfisch.android.shadereditor.syntax.PlainSyntax;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * What the editor and an open project ask of a file's language beyond
 * the build. It is apart from {@link ShaderLanguage} so that the build
 * reaches no editor class.
 */
public final class EditorLanguage {
	private static final Pattern INCLUDE = Pattern.compile(
			"\\s*#\\s*include\\b");

	private EditorLanguage() {
	}

	/** Return how the editor treats a file in language. */
	public static Syntax syntax(ShaderLanguage language) {
		return switch (language) {
			case GLSL -> GlslSyntax.INSTANCE;
			case JSON -> JsonSyntax.INSTANCE;
			// A shading language this version does not run is never
			// coloured as GLSL, which it is not.
			case UNSUPPORTED, MARKDOWN -> PlainSyntax.INSTANCE;
		};
	}

	/**
	 * Return whether text of its own defines what a shader in language
	 * starts at, so that the file can run.
	 */
	static boolean runnable(ShaderLanguage language, Text text) {
		return language == ShaderLanguage.GLSL &&
				ShaderTree.read(text.toString()).definesMain();
	}

	/**
	 * Return the files text, of file, names in language: what it
	 * includes and the files it reads as passes; none for a language
	 * that does not run.
	 */
	static List<ProjectPath> named(ShaderLanguage language, ProjectPath file,
			Text text) {
		List<ProjectPath> named = new ArrayList<>();
		if (language != ShaderLanguage.GLSL ||
				text.toString().indexOf('#') < 0) {
			return named;
		}
		List<String> lines = new ArrayList<>();
		for (int i = 0; i < text.lineCount(); ++i) {
			lines.add(text.line(i));
		}
		for (PreprocessorScan.Directive directive :
				PreprocessorScan.scan(lines, file).directives()) {
			String argument = directive.argument();
			ProjectPath path = null;
			if (directive.kind() == PreprocessorScan.Kind.INCLUDE &&
					argument.length() > 1 && argument.startsWith("\"")) {
				int close = argument.indexOf('"', 1);
				ProjectParseResult<ProjectPath> resolved = close > 0
						? ProjectPath.resolve(file,
						argument.substring(1, close))
						: null;
				path = resolved != null && resolved.isSuccess()
						? resolved.value()
						: null;
			} else if (directive.kind() == PreprocessorScan.Kind.PRAGMA &&
					HostDirective.isHostPragma(argument)) {
				path = HostDirective.parse(argument, new SourceLocation(file,
						directive.line(), null)).path();
			}
			if (path != null) {
				named.add(path);
			}
		}
		return named;
	}

	/** Return whether line, in language, reads a file in. */
	static boolean readsIn(ShaderLanguage language, String line) {
		return language == ShaderLanguage.GLSL &&
				INCLUDE.matcher(line).lookingAt();
	}
}
