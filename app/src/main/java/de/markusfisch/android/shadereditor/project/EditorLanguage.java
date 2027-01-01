package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownSyntax;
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

	public static Syntax syntax(ShaderLanguage language) {
		return switch (language) {
			case GLSL -> GlslSyntax.INSTANCE;
			case JSON -> JsonSyntax.INSTANCE;
			// A shading language this version does not run is never coloured as
			// GLSL, which it is not.
			case UNSUPPORTED, TEXT -> PlainSyntax.INSTANCE;
			case MARKDOWN -> MarkdownSyntax.INSTANCE;
		};
	}

	// Text of its own defines what a shader in language starts at, or it
	// is Shadertoy's form or twigl's: run, its error offers to convert it.
	static boolean runnable(ShaderLanguage language, Text text) {
		if (language != ShaderLanguage.GLSL) {
			return false;
		}
		ShaderTree tree = ShaderTree.read(text.toString());
		return tree.definesMain() || tree.definesMainImage() ||
				Twigl.of(text.toString()) != null;
	}

	/**
	 * Whether a tap on the file named name, which holds text, runs it, see
	 * {@link ShaderLanguage#tapRule}.
	 */
	static boolean runsTapped(String name, Text text) {
		ShaderLanguage.TapRule rule = ShaderLanguage.tapRule(name);
		return rule == ShaderLanguage.TapRule.RUNS ||
				rule == ShaderLanguage.TapRule.BY_MAIN &&
						runnable(ShaderLanguage.GLSL, text);
	}

	// A file a line of a file names.
	record Named(ProjectPath path, int line, boolean library,
			boolean include) {
	}

	// What it includes and the files it reads as passes; none for a
	// language that does not run.
	static List<ProjectPath> named(ShaderLanguage language, ProjectPath file,
			Text text, ProjectFiles files) {
		List<ProjectPath> named = new ArrayList<>();
		for (Named one : namedAt(language, file, text, files)) {
			named.add(one.path());
		}
		return named;
	}

	/** The files a GLSL file includes, by its text. */
	public static List<ProjectPath> includes(ProjectPath file, Text text,
			ProjectFiles files) {
		List<ProjectPath> includes = new ArrayList<>();
		for (Named one : namedAt(ShaderLanguage.GLSL, file, text, files)) {
			if (one.include()) {
				includes.add(one.path());
			}
		}
		return includes;
	}

	// The same as named, each with the line of file, from 1, that names it.
	// files: where a <...> line finds the project folder of file.
	static List<Named> namedAt(ShaderLanguage language, ProjectPath file,
			Text text, ProjectFiles files) {
		List<Named> named = new ArrayList<>();
		if (language != ShaderLanguage.GLSL) {
			return named;
		}
		List<String> lines = new ArrayList<>();
		boolean names = false;
		for (int i = 0; i < text.lineCount(); ++i) {
			lines.add(text.line(i));
			names = names || text.line(i).indexOf('#') >= 0;
		}
		if (!names) {
			return named;
		}
		ProjectPath marker = null;
		boolean searched = false;
		for (PreprocessorScan.Directive directive :
				PreprocessorScan.scan(lines, file).directives()) {
			String argument = directive.argument();
			ProjectPath path = null;
			boolean library = false;
			if (directive.kind() == PreprocessorScan.Kind.INCLUDE &&
					argument.startsWith("<")) {
				int close = argument.indexOf('>');
				ProjectParseResult<ProjectPath> below = close > 0
						? ProjectPath.parse(argument.substring(1, close))
						: null;
				if (!searched) {
					searched = true;
					marker = ProjectManifest.marker(file, files.noProject(),
							files::exists);
				}
				if (marker != null && below != null && below.isSuccess()) {
					path = ProjectManifest.library(marker, below.value());
					library = true;
				}
			} else if (directive.kind() == PreprocessorScan.Kind.INCLUDE &&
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
				for (ProjectPath each : HostDirective.parse(argument,
						new SourceLocation(file, directive.line(), null))
						.paths()) {
					named.add(new Named(each, directive.line(), false,
							false));
				}
			}
			if (path != null) {
				named.add(new Named(path, directive.line(), library, true));
			}
		}
		return named;
	}

	// Whether a line of the text speaks to the app in words it does not
	// know, which may name a file: a host directive of another version, or
	// one that is misspelled.
	static boolean saysUnknown(ShaderLanguage language, ProjectPath file,
			Text text) {
		if (language != ShaderLanguage.GLSL) {
			return false;
		}
		List<String> lines = new ArrayList<>();
		boolean host = false;
		for (int i = 0; i < text.lineCount(); ++i) {
			lines.add(text.line(i));
			host = host || text.line(i).contains("se");
		}
		if (!host) {
			return false;
		}
		for (PreprocessorScan.Directive directive :
				PreprocessorScan.scan(lines, file).directives()) {
			String argument = directive.argument();
			if (directive.kind() == PreprocessorScan.Kind.PRAGMA &&
					HostDirective.readsAsHost(argument) &&
					(!HostDirective.isHostPragma(argument) ||
							!HostDirective.knows(argument, new SourceLocation(
									file, directive.line(), null)))) {
				return true;
			}
		}
		return false;
	}

	static boolean readsIn(ShaderLanguage language, String line) {
		return language == ShaderLanguage.GLSL &&
				INCLUDE.matcher(line).lookingAt();
	}
}
