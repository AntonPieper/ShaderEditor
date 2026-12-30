package de.markusfisch.android.shadereditor.editor;

import java.util.List;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceText;

/** What Add pass writes: a shader that draws another one unchanged. */
public final class NewPass {
	private NewPass() {
	}

	/**
	 * Of the file at path, which reads the one at reads, whose text is
	 * text; beside it, it runs instead of it, with its sound. It is written
	 * in the version of the vertex shader beside it (versionBeside), else,
	 * where that is 0, in that of the file read.
	 */
	public static String of(String path, String reads, String text,
			int beside) {
		List<String> lines = SourceText.lines(text);
		PreprocessorScan scan = PreprocessorScan.scan(lines, null);
		int version = beside > 0 ? beside : CompiledSource.version(scan);
		boolean es3 = version >= 300;
		String head = (es3
				? "#version " + version + " es\n\nprecision highp float;\n"
				: "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n" +
						"#else\nprecision mediump float;\n#endif\n") +
				"\nuniform vec2 resolution;\n\n";
		String main = (es3 ? "\n\nout vec4 fragColor;" : "") +
				"\n\nvoid main(void) {\n" +
				"\tvec2 uv = gl_FragCoord.xy / resolution.xy;\n\n\t" +
				(es3 ? "fragColor = texture(" : "gl_FragColor = texture2D(");
		var input = InsertTexture.of(head + main, path, reads);
		String sound = soundLine(reads, lines, scan);
		return head + (sound != null ? sound + "\n\n" : "") +
				input.statement() + main + input.name() + ", uv);\n}\n";
	}

	// The line that names the sound, as it stands, or null.
	private static String soundLine(String reads, List<String> lines,
			PreprocessorScan scan) {
		var file = ProjectPath.parse(reads);
		if (!file.isSuccess()) {
			return null;
		}
		for (PreprocessorScan.Directive pragma : scan.directives()) {
			if (pragma.kind() == PreprocessorScan.Kind.PRAGMA &&
					HostDirective.isHostPragma(pragma.argument()) &&
					HostDirective.parse(pragma.argument(), new SourceLocation(
							file.value(), pragma.line(), null)).command() ==
							HostDirective.Command.SOUND) {
				return lines.get(pragma.line() - 1).strip();
			}
		}
		return null;
	}
}
