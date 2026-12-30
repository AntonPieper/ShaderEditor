package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.path;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.NewText;

// What Create writes for a missing file does what the line asked for.
public class NewTextTest {
	private static final String HEAD = "#version 300 es\n";
	private static final String MAIN = "precision highp float;\n" +
			"out vec4 color;\nvoid main() { color = vec4(1.0); }\n";

	// The files of line with what Create writes for name prepare without
	// a word.
	private static Preparation built(String line, String name) {
		String past = "#pragma se input self frame=previous\n" +
				"uniform sampler2D before;\n";
		String main = MAIN.replace("vec4(1.0)", "texture(before, vec2(0.0))");
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", HEAD + line + "\n" + past + main)
				.put("b.frag", HEAD + past + main)
				.put(name, created(line, name));
		Preparation built = Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), built.diagnostics());
		return built;
	}

	@Test
	public void aMissingSoundIsASound() {
		Preparation built = built("#pragma se sound \"ton.frag\"", "ton.frag");
		assertNotNull(built.plan().sound());
	}

	@Test
	public void theFileThatCountsTurnsIsOnePixelOfAWholeNumber() {
		built("#pragma se loop 4 turns=\"count.frag\" \"b.frag\"", "count.frag");
	}

	@Test
	public void theWindowAndTheTilesAreWhatTheirPassSays() {
		built("#pragma se pass size=768x1408 world=16384x16384 " +
				"window=\"eye.frag\"", "eye.frag");
		built("#pragma se pass where=\"busy.frag\"", "busy.frag");
	}

	@Test
	public void onlyATextInputIsEmpty() {
		assertEquals("", created("#pragma se input \"menu.txt\"", "menu.txt"));
		assertEquals("picture", created("#pragma se input \"blur.frag\"",
				"blur.frag"));
		assertEquals("picture", created("#pragma se input \"a.txt\" as=glsl",
				"a.txt"));
	}

	// What Create writes where line of main.frag misses name.
	private static String created(String line, String name,
			String... others) {
		MemoryProjectFiles files = new MemoryProjectFiles();
		for (String other : others) {
			files.put(other, "#version 300 es\nvoid main() {}\n");
		}
		HostCompletion.Missing missing = HostCompletion.missing(line,
				path("main.frag"), CapturedFiles.NOT_FOUND + name,
				folder -> null);
		return NewText.of(missing, files, "picture");
	}

	private static final String GUARD =
			"#ifndef N_FRAG\n#define N_FRAG\n\n#endif\n";

	// The place in the line says which file counts, not its name.
	@Test
	public void onlyTheFileBehindTurnsCounts() {
		String line = "#pragma se loop 4 turns=\"n/step.frag\" " +
				"\"m/step.frag\"";
		assertTrue(created(line, "n/step.frag").contains("uint turns"));
		assertEquals("picture", created(line, "m/step.frag"));
	}

	@Test
	public void asTextIsWhatTheOptionsSayNotAComment() {
		assertEquals("", created("#pragma se input \"m.dat\" as=text",
				"m.dat"));
		assertEquals("", created("#pragma se input \"m.txt\" // as=glsl",
				"m.txt"));
	}

	@Test
	public void anIncludeBesideAVertexShaderGetsItsGuard() {
		assertEquals(GUARD, created("#include \"n.frag\"", "n.frag",
				"n.vert"));
	}

	@Test
	public void createdAsAVertexShaderBeforeItsPassIsThere() {
		assertTrue(created("#pragma se input \"Form.vert\"", "Form.vert")
				.contains("#pragma se draw"));
	}
}
