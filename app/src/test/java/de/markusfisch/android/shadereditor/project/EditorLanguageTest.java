package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownSyntax;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.JsonSyntax;
import de.markusfisch.android.shadereditor.syntax.PlainSyntax;
import de.markusfisch.android.shadereditor.syntax.Syntax;

public class EditorLanguageTest {
	@Test
	public void theLanguageSaysHowTheEditorTreatsAFile() {
		assertSame(GlslSyntax.INSTANCE, syntax("a.txt"));
		assertSame(JsonSyntax.INSTANCE, syntax("a.json"));
		assertSame(MarkdownSyntax.INSTANCE, syntax("a.md"));
		// Never coloured as GLSL, which it is not.
		assertSame(PlainSyntax.INSTANCE, syntax("a.wgsl"));
	}

	@Test
	public void otherLanguagesNeverRun() {
		for (String name : new String[]{"blur.wgsl", "README.md",
				"a.json"}) {
			assertFalse(name, runnable(ShaderLanguage.of(name),
					"void main() {}\n"));
		}
	}

	@Test
	public void theLanguageSaysWhatCanRun() {
		ShaderLanguage language = ShaderLanguage.of("main.frag");
		assertTrue(runnable(language, "void main() {\n}\n"));
		assertTrue(runnable(language, "o+=vec4(FC.xy/r,t,1);"));
		assertFalse(runnable(language, "float main;\n"));
		assertFalse(runnable(language, "// void main() {}\n"));
	}

	// As the syntax tree reads the text: main is a function with a body
	// where the text is compiled, also one a macro names. An arm only
	// a driver decides may compile it, so it runs there.
	// A file too large for a syntax tree, 100,000 tokens, runs: the
	// compiler says whether it defines main.
	@Test
	public void aFileTooLargeToReadRuns() {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 33_333; ++i) {
			text.append("float x;\n");
		}
		assertFalse(runnable(ShaderLanguage.GLSL, text.toString()));
		assertTrue(runnable(ShaderLanguage.GLSL, text + "float y;\n"));
	}

	@Test
	public void aFileRunsWhereItsMainIsCompiled() {
		ShaderLanguage language = ShaderLanguage.GLSL;
		for (String text : new String[]{
				"#define FOO\n#ifdef FOO\nvoid main() {}\n#endif\n",
				"#define ENTRY main\nvoid ENTRY() {}\n",
				"#define BODY void main() {}\nBODY\n",
				"#if 0\nvoid main();\n#else\nvoid main(void) {}\n#endif\n",
				"#ifdef GL_OES_standard_derivatives\nvoid main() {}\n#endif\n",
				"void main()\r\n{\r\n}\r\n"}) {
			assertTrue(text, runnable(language, text));
		}
		for (String text : new String[]{
				"#if 0\nvoid main() {}\n#endif\n",
				"#ifdef FOO\nvoid main() {}\n#endif\n",
				"void main();\n",
				"struct S { float main; };\nvoid f() { float main = 1.0; }\n",
				"#define M void main() {}\n",
				"void f() {}\n/*\nvoid main() {}\n*/\n"}) {
			assertFalse(text, runnable(language, text));
		}
	}

	private static Syntax syntax(String name) {
		return EditorLanguage.syntax(ShaderLanguage.of(name));
	}

	private static boolean runnable(ShaderLanguage language, String text) {
		return EditorLanguage.runnable(language, Text.of(text));
	}
}
