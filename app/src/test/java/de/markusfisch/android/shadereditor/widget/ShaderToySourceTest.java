package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;

public class ShaderToySourceTest {
	@Test
	public void shaderToyEntryPoint() {
		assertTrue(ShaderToySource.needsConversion(
				"void mainImage(out vec4 fragColor, in vec2 fragCoord) {\n" +
						"\tfragColor = vec4(1.0);\n" +
						"}\n"));
		assertTrue(ShaderToySource.needsConversion(
				"float f;\nvoid  mainImage (out vec4 c, in vec2 p) {}"));
	}

	@Test
	public void mainEntryPoint() {
		assertFalse(ShaderToySource.needsConversion(
				"void main() {\n\tgl_FragColor = vec4(1.0);\n}\n"));
	}

	@Test
	public void bothEntryPoints() {
		assertFalse(ShaderToySource.needsConversion(
				"void mainImage(out vec4 c, in vec2 p) {}\n" +
						"void main() {\n\tmainImage(gl_FragColor, gl_FragCoord.xy);\n}\n"));
	}

	@Test
	public void jsonIsNotWrapped() {
		assertFalse(ShaderToySource.needsConversion(
				"{\"renderpass\":[{\"code\":\"void mainImage() {}\"}]}"));
	}

	@Test
	public void jsonBelowCommentsIsNotWrapped() {
		String json = "{\"renderpass\":[{\"code\":\"void mainImage() {}\"}]}";
		assertFalse(ShaderToySource.needsConversion("// Ripples\n\n" + json));
		assertFalse(ShaderToySource.needsConversion(
				"\uFEFF\n/* from\n the site */\r\n  // twice\r\n" + json));
	}

	// What stands in a comment makes no JSON of the code below it.
	@Test
	public void codeBelowCommentsIsWrapped() {
		String code = "void mainImage(out vec4 c, in vec2 p) {}";
		assertTrue(ShaderToySource.needsConversion(
				"// { \"renderpass\" }\n/* [ */\n" + code));
		assertTrue(ShaderToySource.needsConversion("/ {\"renderpass\"\n" + code));
	}

	@Test
	public void mainImageWithoutDefinition() {
		assertFalse(ShaderToySource.needsConversion("float mainImage;"));
		assertFalse(ShaderToySource.needsConversion(""));
	}

	// The check reads a line in time for its length, with or without
	// an entry point: twice the line, at most twice the reading.
	@Test
	public void longLineWithoutEntryPoint() {
		assertLinear(n -> "float x = " + "1.0 + ".repeat(n) + "1.0;", false);
	}

	@Test
	public void longLineWithEntryPoint() {
		assertLinear(n -> "void mainImage(out vec4 c, in vec2 p) { c = vec4(" +
				"1.0 + ".repeat(n) + "1.0); }", true);
	}

	private static void assertLinear(IntFunction<String> line,
			boolean converts) {
		long once = reads(line.apply(5000), converts);
		long twice = reads(line.apply(10000), converts);
		assertTrue(once + " then " + twice, twice <= 2 * once + 1000);
	}

	// How many chars needsConversion reads of text.
	private static long reads(String text, boolean converts) {
		long[] reads = {0};
		CharSequence counted = new CharSequence() {
			@Override
			public int length() {
				return text.length();
			}

			@Override
			public char charAt(int index) {
				++reads[0];
				return text.charAt(index);
			}

			@Override
			public CharSequence subSequence(int start, int end) {
				return text.subSequence(start, end);
			}

			@Override
			public String toString() {
				return text;
			}
		};
		assertEquals(converts, ShaderToySource.needsConversion(counted));
		return reads[0];
	}

	@Test
	public void conversionDeclaresTheRenamedUniforms() {
		String converted = ShaderToySource.convert(
				"void mainImage(out vec4 c, in vec2 p) {\n" +
						"\tc = vec4(p / iResolution.xy, " +
						"sin(iTime) + float(iFrame), 1.0);\n}\n");
		assertNotNull(converted);
		assertTrue(converted.contains("uniform float time;\n"));
		assertTrue(converted.contains("uniform highp int frame;\n"));
		// What a frame took and the frame rate are uniforms too.
		String timed = ShaderToySource.convert(
				"void mainImage(out vec4 c, in vec2 p) {\n" +
						"\tc = vec4(iTimeDelta * iFrameRate);\n}\n");
		assertNotNull(timed);
		assertTrue(timed.contains("uniform float timeDelta;\n" +
				"uniform float frameRate;\n"));
		assertTrue(timed.contains("c = vec4(timeDelta * frameRate);"));
		assertTrue(converted.contains(
				"c = vec4(p / resolution.xy, sin(time) + float(frame), 1.0);"));
		assertNull(ShaderToySource.convert(converted));
	}

	// A port names its own time: only what it uses is declared.
	@Test
	public void onlyTheUniformsOfUsedInputsAreDeclared() {
		String converted = ShaderToySource.convert(
				"float time = 2.0;\n" +
						"void mainImage(out vec4 c, in vec2 p) {\n" +
						"\tc = vec4(p / iResolution.xy, time, 1.0);\n}\n");
		assertNotNull(converted);
		assertTrue(converted.contains("uniform vec2 resolution;\n"));
		assertFalse(converted.contains("uniform float time;"));
		assertFalse(converted.contains("uniform vec4 mouse;"));
		assertFalse(converted.contains("uniform vec4 date;"));
	}

	// #122: a converted shader must not be wrapped again when its
	// main() is cut, and pasting a ShaderToy shader still converts it.
	@Test
	public void onlyAnInsertedMainImageNeedsConversion() {
		String toy = "void mainImage(out vec4 c, in vec2 p) {\n" +
				"\tc = vec4(1.0);\n}\n";
		assertTrue(ShaderToySource.needsConversion(toy, toy));
		String converted = "precision mediump float;\n\n" + toy +
				"\n\nvoid main() {\n" +
				"\tvec4 fragment_color;\n" +
				"\tmainImage(fragment_color, gl_FragCoord.xy);\n" +
				"\tgl_FragColor = fragment_color;\n" +
				"}\n";
		String cut = converted.substring(0, converted.indexOf("void main()"));
		// The text alone looks like a ShaderToy shader again.
		assertTrue(ShaderToySource.needsConversion(cut));
		assertFalse(ShaderToySource.needsConversion(cut, ""));
		assertFalse(ShaderToySource.needsConversion(cut + "x", "x"));
		assertFalse(ShaderToySource.needsConversion(converted, converted));
	}

	// The same with the new editor's document: pasting a ShaderToy shader
	// converts it once, and cutting the main() of the converted shader
	// does not wrap it again.
	@Test
	public void projectModeWritesAPasteAsTheImportWritesATab() {
		String toy = "void mainImage(out vec4 c, in vec2 p) {\n" +
				"\tc = vec4(1 % 2);\n}\n";
		Document document = new Document(Text.of(toy));

		String converted = ShaderToySource.convert(document, toy,
				new ArrayList<>(List.of(Text.of(toy))), true);

		assertEquals(ShaderToyProject.tab(toy, false, null).text(),
				converted);
		assertEquals(converted.indexOf(toy), document.selection().start());
	}

	@Test
	public void theNewEditorConvertsOnlyWhatAnEditPutIn() {
		String toy = "void mainImage(out vec4 c, in vec2 p) {\n" +
				"\tc = vec4(1.0);\n}\n";
		Document document = new Document(Text.EMPTY);
		List<Text> inserted = new ArrayList<>();
		document.addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text before) {
				inserted.add(change.inserted());
			}
		});

		document.replace(0, 0, Text.of(toy));
		String converted = ShaderToySource.convert(document,
				document.text().toString(), inserted, false);
		assertNotNull(converted);
		assertEquals(converted, document.text().toString());
		assertEquals(converted.indexOf("void main()"),
				converted.lastIndexOf("void main()"));

		String cut = converted.substring(0, converted.indexOf("void main()"));
		document.replace(cut.length(), document.text().length(), Text.EMPTY);
		assertNull(ShaderToySource.convert(document,
				document.text().toString(), inserted, false));
		assertEquals(cut, document.text().toString());
	}

	// A head typed by hand, then its brace: nothing before the brace, and
	// the caret stays where it was in the author's text.
	@Test
	public void aTypedHeadWaitsForItsBodyAndKeepsTheCaret() {
		for (boolean asImport : new boolean[]{false, true}) {
			Document document = new Document(Text.EMPTY);
			List<Text> inserted = listen(document);
			String head = "// my toy\nvoid mainImage(out vec4 c, in vec2 p)";
			type(document, "// my toy");
			type(document, "\n");
			type(document, "void mainImage(out vec4 c, in vec2 p)");

			assertNull(ShaderToySource.convert(document,
					document.text().toString(), inserted, asImport));
			assertEquals(head, document.text().toString());

			type(document, " {");
			String converted = ShaderToySource.convert(document,
					document.text().toString(), inserted, asImport);

			assertNotNull(converted);
			assertEquals(converted.indexOf(head + " {") +
					head.length() + 2, document.selection().head());
		}
	}

	// A renamed input before the caret moves it by what the name changed.
	@Test
	public void theCaretStaysAtItsCharacterWhenInputsAreRenamed() {
		Document document = new Document(Text.EMPTY);
		List<Text> inserted = listen(document);
		type(document, "float a = iResolution.x; " +
				"void mainImage(out vec4 c, in vec2 p)");
		type(document, " { c.x = a;");

		String converted = ShaderToySource.convert(document,
				document.text().toString(), inserted, false);

		assertEquals(converted.indexOf("c.x = a;") + "c.x = a;".length(),
				document.selection().head());
	}

	// A keyboard may hand a paste over in pieces: it stays a paste.
	@Test
	public void aPasteInPiecesPutsTheCaretOnTheAuthorsFirstLine() {
		Document document = new Document(Text.EMPTY);
		List<Text> inserted = listen(document);
		type(document, "// toy\nvoid mainImage(out vec4 c, in vec2 p)\n");
		assertNull(ShaderToySource.convert(document,
				document.text().toString(), inserted, true));
		type(document, "{\n\tc = vec4(1.0);\n}\n");

		String converted = ShaderToySource.convert(document,
				document.text().toString(), inserted, true);

		assertEquals(converted.indexOf("// toy"),
				document.selection().head());
	}

	@Test
	public void aBraceInACommentIsNoBody() {
		Document document = new Document(Text.EMPTY);
		List<Text> inserted = listen(document);
		type(document, "void mainImage(out vec4 c, in vec2 p) // {");

		assertNull(ShaderToySource.convert(document,
				document.text().toString(), inserted, false));
	}

	private static List<Text> listen(Document document) {
		List<Text> inserted = new ArrayList<>();
		document.addListener(new Document.Listener() {
			@Override
			public void onChange(Document.Change change, Text before) {
				inserted.add(change.inserted());
			}
		});
		return inserted;
	}

	private static void type(Document document, String text) {
		int at = document.selection().head();
		document.type(at, at, Text.of(text));
	}
}
