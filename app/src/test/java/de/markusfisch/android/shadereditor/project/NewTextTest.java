package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.path;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.NewText;

// What Create writes for a missing file does what the line asked for.
public class NewTextTest {
	private static final String HEAD = "#version 300 es\n";
	private static final String MAIN = "precision highp float;\n" +
			"out vec4 color;\nvoid main() { color = vec4(1.0); }\n";

	// The files of line with the text Create writes for name prepare
	// without a word.
	private static Preparation built(String line, HostCompletion.Kind kind,
			String name) {
		String past = "#pragma se input self frame=previous\n" +
				"uniform sampler2D before;\n";
		String main = MAIN.replace("vec4(1.0)", "texture(before, vec2(0.0))");
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", HEAD + line + "\n" + past + main)
				.put("b.frag", HEAD + past + main)
				.put(name, NewText.of(kind, line, path(name)));
		Preparation built = Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), built.diagnostics());
		return built;
	}

	@Test
	public void aMissingSoundIsASound() {
		Preparation built = built("#pragma se sound \"ton.frag\"",
				HostCompletion.Kind.SOUND, "ton.frag");
		assertNotNull(built.plan().sound());
	}

	@Test
	public void theFileThatCountsTurnsIsOnePixelOfAWholeNumber() {
		built("#pragma se loop 4 turns=\"count.frag\" \"b.frag\"",
				HostCompletion.Kind.LOOP, "count.frag");
		assertNull(NewText.of(HostCompletion.Kind.LOOP,
				"#pragma se loop 4 turns=\"count.frag\" \"b.frag\"",
				path("b.frag")));
	}

	@Test
	public void theWindowAndTheTilesAreWhatTheirPassSays() {
		built("#pragma se pass size=768x1408 world=16384x16384 " +
				"window=\"eye.frag\"", HostCompletion.Kind.WINDOW, "eye.frag");
		built("#pragma se pass where=\"busy.frag\"",
				HostCompletion.Kind.WHERE, "busy.frag");
	}

	@Test
	public void onlyATextInputIsEmpty() {
		assertEquals("", NewText.of(HostCompletion.Kind.INPUT,
				"#pragma se input \"menu.txt\"", path("menu.txt")));
		assertNull(NewText.of(HostCompletion.Kind.INPUT,
				"#pragma se input \"blur.frag\"", path("blur.frag")));
		assertNull(NewText.of(HostCompletion.Kind.INPUT,
				"#pragma se input \"a.txt\" as=glsl", path("a.txt")));
	}
}
