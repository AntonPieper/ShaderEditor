package de.markusfisch.android.shadereditor.editor;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.SourceText;

/** What Add pass writes: a shader that draws another one unchanged. */
public final class NewPass {
	private NewPass() {
	}

	/** Of the file at path, which reads the one at reads, whose text is text. */
	public static String of(String path, String reads, String text) {
		int version = CompiledSource.version(PreprocessorScan.scan(
				SourceText.lines(text), null));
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
		return head + input.statement() + main + input.name() + ", uv);\n}\n";
	}
}
