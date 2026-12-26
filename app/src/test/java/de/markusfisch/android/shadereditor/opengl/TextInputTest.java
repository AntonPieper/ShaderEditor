package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;

// A file read as text: the whole numbers the engine puts into its texture.
@RunWith(RobolectricTestRunner.class)
public class TextInputTest extends StateFixture {
	private static final String MAIN = lines("#version 300 es",
			"precision highp float;", "#pragma se input \"a.txt\"",
			"uniform highp usampler2D a;", "out vec4 c;",
			"void main() { c = vec4(texelFetch(a, ivec2(0), 0).r); }");

	@Test
	public void aRowALineAndAPixelACharacter() {
		assertText("ab\ncde\n", 3, 2, 'a', 'b', 0, 'c', 'd', 'e');
		// No newline at the end, and line ends of other kinds.
		assertText("ab\r\nc\rd", 2, 3, 'a', 'b', 'c', 0, 'd', 0);
		// An empty line is a row; a tab is a character.
		assertText("\n\tx", 2, 2, 0, 0, 9, 'x');
		// A byte order mark is none.
		assertText("\uFEFFhi", 2, 1, 'h', 'i');
	}

	@Test
	public void anEmptyFileIsOneEmptyRow() {
		assertText("", 1, 1, 0);
		assertText("\n", 1, 1, 0);
	}

	@Test
	public void aCharacterIsItsUnicodeNumber() {
		assertText("ö€", 2, 1, 0xf6, 0x20ac);
		// Beyond 16 bits, a pair in Java: one pixel.
		assertText("a😀b", 3, 1, 'a', 0x1f600, 'b');
	}

	@Test
	public void aTextPastTheDeviceIsAnErrorWithTheNumbers() {
		device.maxTextureSize = 8;
		assertTooLarge("123456789\n", "a.txt has 1 lines, the longest of 9 " +
				"characters: this device reads a text of at most 8 by 8 and " +
				"16777216 places");
		assertTooLarge("\n".repeat(9), "a.txt has 9 lines, the longest of 1 ");
	}

	// Lines by longest line is what it takes, checked before it is taken.
	@Test
	public void aTextPastTheMostPlacesIsNotMade() {
		device.maxTextureSize = 16384;
		assertTooLarge("x".repeat(8192) + "\n".repeat(4096),
				"a.txt has 4096 lines, the longest of 8192 characters");
	}

	@Test
	public void aTextAtTheMostPlacesIsMade() {
		var image = DecodedImages.decode(java.util.Map.of(
				de.markusfisch.android.shadereditor.project.ProjectPath
						.parse("a.txt").value(),
				("x".repeat(4096) + "\n".repeat(4096))
						.getBytes(StandardCharsets.UTF_8)), 4096 * 4096);
		assertEquals(4096 * 4096, image.images.values().iterator().next()
				.data().capacity());
	}

	@Test
	public void twoPassesReadOneTexture() {
		showText(prepare("main.frag", lines("#version 300 es",
				"precision highp float;", "#pragma se input \"p.frag\"",
				"uniform sampler2D p;", "#pragma se input \"a.txt\"",
				"uniform highp usampler2D a;", "out vec4 c;",
				"void main() { c = texture(p, vec2(0)) + " +
						"vec4(texelFetch(a, ivec2(0), 0).r); }"),
				"p.frag", lines("#version 300 es", "precision highp float;",
						"#pragma se input \"a.txt\"",
						"uniform highp usampler2D a;", "out vec4 c;",
						"void main() { c = vec4(texelFetch(a, ivec2(0), 0)" +
								".r); }"),
				"a.txt", "hi"));
		assertEquals(1, device.wholes.size());
		assertEquals(device.wholes.get(0).texture(), readBy("a"));
	}

	// An edit is uploaded anew, and the pass keeps the textures it drew
	// into, as it does for an edit of its text.
	@Test
	public void anEditIsSeenAndTheStateStays() {
		showText(kept("one"));
		frames(2);
		var before = java.util.Set.of(readBySim(), completed());
		engine.continuePlan(kept("three"), 1f, "main.frag", List.of(), null);
		decoded();
		assertEquals(2, device.wholes.size());
		assertEquals(5, device.wholes.get(1).width());
		assertEquals(before, java.util.Set.of(readBySim(), completed()));
		assertEquals(device.wholes.get(1).texture(), readBy("a"));
	}

	// Texts are made off the GL thread: draws, lets them be, draws again.
	private void decoded() {
		frame();
		for (var thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				try {
					thread.join();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
		}
		frames(2);
	}

	private void showText(@NonNull Preparation preparation) {
		assertTrue(preparation.diagnostics().toString(),
				preparation.plan() != null);
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(preparation, 1f, "main.frag", null);
		decoded();
	}

	@NonNull
	private Preparation kept(@NonNull String text) {
		return prepare("main.frag", lines("#version 300 es",
				"precision highp float;", "#pragma se input \"a.txt\"",
				"uniform highp usampler2D a;",
				"#pragma se input self frame=previous",
				"uniform sampler2D self;", "uniform int frame;",
				"#pragma se pass size=8x4",
				"#pragma se output keep=yes",
				"out vec4 c;",
				"void main() { c = texture(self, vec2(0)) + " +
						"vec4(texelFetch(a, ivec2(0), 0).r) * float(frame); }"),
				"a.txt", text);
	}

	private void assertText(@NonNull String text, int width, int height,
			int... numbers) {
		device.wholes.clear();
		showText(prepare("main.frag", MAIN, "a.txt", text));
		var whole = device.wholes.get(device.wholes.size() - 1);
		assertEquals(text, width, whole.width());
		assertEquals(text, height, whole.height());
		assertEquals(text, Arrays.stream(numbers).boxed().toList(),
				whole.numbers());
		engine = engine();
	}

	private void assertTooLarge(@NonNull String text,
			@NonNull String message) {
		var heard = new java.util.ArrayList<String>();
		engine = engine();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onDiagnostics(@NonNull List<
					de.markusfisch.android.shadereditor.project
							.ProjectDiagnostic> diagnostics) {
				heard.add(diagnostics.toString());
			}
		});
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(prepare("main.frag", MAIN, "a.txt", text), 1f,
				"main.frag", null);
		decoded();
		assertTrue(message, device.wholes.isEmpty());
		assertTrue(message + heard, heard.toString().contains(message));
	}
}
