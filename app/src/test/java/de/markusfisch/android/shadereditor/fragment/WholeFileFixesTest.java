package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.AddPrecision;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** When the row of a file offers a fix that changes the file as a whole. */
public class WholeFileFixesTest {
	private static final List<String> FORM =
			List.of(ProjectDiagnostic.SHADERTOY_FORM);
	private static final List<String> NO_PRECISION =
			List.of("' : No precision specified for (float)");
	private static final String TOY =
			"void mainImage(out vec4 c, in vec2 p) { c = vec4(1.0); }\n";

	@Test
	public void theRowOfTheFormOffersItWhileTheTextIsThatForm() {
		assertTrue(WholeFileFixes.convert(FORM, TOY));
	}

	@Test
	public void theRowOfAPassOffersItToo() {
		assertTrue(WholeFileFixes.convert(
				List.of(ProjectDiagnostic.SHADERTOY_PASS), TOY));
	}

	// One undo step; a pass keeps its alpha, any other file does not.
	@Test
	public void theTapWritesTheTabAsOneStepOfUndo() {
		Document document = new Document(Text.of(TOY));
		WholeFileFixes.write(document,
				List.of(ProjectDiagnostic.SHADERTOY_PASS), null);

		String text = document.text().toString();
		assertTrue(text.contains("shaderToyColor = color;"));
		assertTrue(text.endsWith(TOY));
		assertEquals(text.length() - TOY.length(),
				document.selection().head());
		document.undo();
		assertEquals(TOY, document.text().toString());
		assertFalse(document.canUndo());

		WholeFileFixes.write(document, FORM, null);
		assertTrue(document.text().toString()
				.contains("vec4(color.rgb, 1.0)"));
	}

	@Test
	public void twiglsFormIsConvertedAsOneStepOfUndo() {
		String tweet = "o+=vec4(FC.xy/r,sin(t),1);";
		Document document = new Document(Text.of(tweet));
		WholeFileFixes fixes = new WholeFileFixes(null, new FileFixes.Host() {
			@Override
			public FileLinks links() {
				return null;
			}

			@Override
			public Document document() {
				return document;
			}
		}, null);
		for (String row : ProjectDiagnostic.TWIGL_FORMS) {
			fixes.apply(0, List.of(row), 0);
			String text = document.text().toString();
			assertTrue(text.startsWith(tweet, document.selection().head()));
			assertTrue(text.startsWith("#version 300 es\n"));
			// The row stays until the next build: no second time.
			assertNull(WholeFileFixes.twigl(List.of(row), text));
			document.undo();
			assertEquals(tweet, document.text().toString());
			assertFalse(document.canUndo());
		}
		assertNull(WholeFileFixes.twigl(FORM, tweet));
	}

	// Read off the main thread: what is typed until then is kept.
	@Test
	public void theCommonTabIsReadFirstAndAnEditKeepsTheText() {
		Document document = new Document(Text.of(TOY));
		List<FileTexts.Callback<String>> asked = new ArrayList<>();
		FileLinks links = (FileLinks) Proxy.newProxyInstance(
				FileLinks.class.getClassLoader(), new Class<?>[]{FileLinks.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "file" -> ProjectPath.of(
							"Trail/.shadereditor-update/a.frag");
					case "place" -> ProjectPath.of("Trail/a.frag");
					case "document" -> "Trail/common.glsl".equals(
							args[0].toString()) ? new Document(
							Text.of("float f;\n")) : null;
					case "load" -> asked.add((FileTexts.Callback<String>)
							args[1]) ? null : null;
					default -> throw new AssertionError(method);
				});
		WholeFileFixes fixes = new WholeFileFixes(null, new FileFixes.Host() {
			@Override
			public FileLinks links() {
				return links;
			}

			@Override
			public Document document() {
				return document;
			}
		}, null);

		fixes.apply(0, FORM, 0);
		assertEquals(TOY, document.text().toString());
		asked.get(0).done(null);
		assertTrue(document.text().toString()
				.contains("#include \"common.glsl\"\n"));
		document.undo();

		fixes.apply(0, FORM, 0);
		asked.get(1).done("there is no such file");
		assertFalse(document.text().toString().contains("#include"));
		assertTrue(document.text().toString().contains("shaderToyInputs"));
		document.undo();

		fixes.apply(0, FORM, 0);
		document.replace(0, 0, Text.of("// mine\n"));
		asked.get(2).done(null);
		assertEquals("// mine\n" + TOY, document.text().toString());
	}

	@Test
	public void noOtherRowOffersIt() {
		assertFalse(WholeFileFixes.convert(
				List.of("defines no main, so it cannot run"), TOY));
		assertFalse(WholeFileFixes.convert(List.of(), TOY));
		assertFalse(WholeFileFixes.convert(NO_PRECISION, TOY));
	}

	// The row stays until the next build: an edit that wrote a main or
	// cut the mainImage takes the offer back.
	@Test
	public void anEditedTextTakesTheOfferBack() {
		assertFalse(WholeFileFixes.convert(FORM, TOY +
				"void main() { mainImage(gl_FragColor, gl_FragCoord.xy); }"));
		assertFalse(WholeFileFixes.convert(FORM, "float k;\n"));
	}

	@Test
	public void theRowOfAFloatWithoutPrecisionOffersIt() {
		assertTrue(WholeFileFixes.precision(NO_PRECISION, "float k;\n"));
		assertFalse(WholeFileFixes.precision(FORM, "float k;\n"));
	}

	@Test
	public void aSecondTapAddsNoSecondBlock() {
		Document document = new Document(Text.of("float k;\n"));
		AddPrecision.apply(document);
		assertFalse(WholeFileFixes.precision(NO_PRECISION,
				document.text().toString()));
	}
}
