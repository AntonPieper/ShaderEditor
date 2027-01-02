package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class AttachInputTest {
	private static final String INPUT =
			"#pragma se input \"paper.png\"\nuniform sampler2D iChannel0;";

	private static String attach(String text, String sampler) {
		AttachInput.Edit edit = AttachInput.edit(text, sampler, INPUT);
		return edit == null ? null : text.substring(0, edit.start()) +
				edit.text() + text.substring(edit.end());
	}

	@Test
	public void theDirectiveStandsAboveTheDeclarationWhichKeepsItsName() {
		assertEquals("#version 300 es\n#pragma se input \"paper.png\"\n" +
						"uniform sampler2D iChannel0;\nvoid main() {}\n",
				attach("#version 300 es\nuniform sampler2D iChannel0;\n" +
						"void main() {}\n", "iChannel0"));
	}

	@Test
	public void theNameOfTheStatementIsNotUsed() {
		assertEquals("#pragma se input \"paper.png\"\n" +
						"uniform sampler2D buffer;",
				attach("uniform sampler2D buffer;", "buffer"));
	}

	@Test
	public void theCaretGoesToTheDeclaration() {
		String text = "uniform float a;\nuniform sampler2D iChannel0;\n";
		AttachInput.Edit edit = AttachInput.edit(text, "iChannel0", INPUT);
		String done = text.substring(0, edit.start()) + edit.text() +
				text.substring(edit.end());
		assertTrue(done.startsWith("uniform sampler2D iChannel0;",
				edit.declaration()));
	}

	@Test
	public void aDeclarationOfSeveralNamesIsSplitAtTheOne() {
		assertEquals("uniform sampler2D a;\n#pragma se input \"paper.png\"\n" +
						"uniform sampler2D b;\nuniform sampler2D c;",
				attach("uniform sampler2D a, b, c;", "b"));
		assertEquals("#pragma se input \"paper.png\"\n" +
						"uniform sampler2D a;\nuniform sampler2D b;",
				attach("uniform sampler2D a, b;", "a"));
		assertEquals("uniform sampler2D a;\n#pragma se input \"paper.png\"\n" +
						"uniform sampler2D b;",
				attach("uniform sampler2D a, b;", "b"));
	}

	@Test
	public void aDeclarationOverSeveralLinesIsOneStatement() {
		assertEquals("#pragma se input \"paper.png\"\n" +
						"uniform sampler2D\n\ta;",
				attach("uniform sampler2D\n\ta;", "a"));
	}

	@Test
	public void aPrecisionQualifierStays() {
		assertEquals("uniform highp sampler2D a;\n" +
						"#pragma se input \"paper.png\"\n" +
						"uniform highp sampler2D b;",
				attach("uniform highp sampler2D a, b;", "b"));
		assertEquals("#pragma se input \"paper.png\"\n" +
						"uniform lowp sampler2D b;",
				attach("uniform lowp sampler2D b;", "b"));
	}

	@Test
	public void aCubeStaysACube() {
		assertEquals("#pragma se input \"paper.png\"\n" +
						"uniform samplerCube sky;",
				attach("uniform samplerCube sky;", "sky"));
	}

	@Test
	public void aCommentBehindStaysBehindTheDeclaration() {
		assertEquals("#pragma se input \"paper.png\"\n" +
						"uniform sampler2D a; // the paper\nvoid main() {}",
				attach("uniform sampler2D a; // the paper\nvoid main() {}",
						"a"));
		assertEquals("uniform sampler2D a;\n#pragma se input \"paper.png\"\n" +
						"uniform sampler2D b; /* two */",
				attach("uniform sampler2D a, b; /* two */", "b"));
	}

	@Test
	public void aCommentedOutDeclarationIsNotTheOne() {
		assertEquals("// uniform sampler2D a;\n" +
						"#pragma se input \"paper.png\"\nuniform sampler2D a;",
				attach("// uniform sampler2D a;\nuniform sampler2D a;", "a"));
		assertEquals("/* uniform sampler2D a; */\n" +
						"#pragma se input \"paper.png\"\nuniform sampler2D a;",
				attach("/* uniform sampler2D a; */\nuniform sampler2D a;",
						"a"));
	}

	@Test
	public void aDeclarationInsideAConditionIsNotOffered() {
		String text = "#ifdef PAPER\nuniform sampler2D a;\n#endif\n";
		assertFalse(AttachInput.offered(text, "a"));
		assertNull(attach(text, "a"));
		assertFalse(AttachInput.offered(
				"#if 1\n#else\nuniform sampler2D a;\n#endif\n", "a"));
		assertFalse(AttachInput.offered(
				"# if X\nuniform sampler2D a;\n#endif\n", "a"));
	}

	@Test
	public void aDeclarationAfterAClosedConditionIsOffered() {
		assertTrue(AttachInput.offered(
				"#ifdef X\n#endif\nuniform sampler2D a;\n", "a"));
	}

	@Test
	public void theFirstDeclarationOfAnameDecidesAsTheBuildWarnsThere() {
		String text = "#ifdef X\nuniform sampler2D a;\n#endif\n" +
				"uniform sampler2D a;\n";
		assertFalse(AttachInput.offered(text, "a"));
		assertEquals("#pragma se input \"paper.png\"\n" +
						"uniform sampler2D a;\nuniform sampler2D a;\n",
				attach("uniform sampler2D a;\nuniform sampler2D a;\n", "a"));
	}

	@Test
	public void windowsLineEndsAreKept() {
		assertEquals("#version 300 es\r\n#pragma se input \"paper.png\"\r\n" +
						"uniform sampler2D a;\r\nvoid main() {}\r\n",
				attach("#version 300 es\r\nuniform sampler2D a;\r\n" +
						"void main() {}\r\n", "a"));
		assertEquals("uniform sampler2D a;\r\n" +
						"#pragma se input \"paper.png\"\r\n" +
						"uniform sampler2D b;\r\n",
				attach("uniform sampler2D a, b;\r\n", "b"));
	}

	@Test
	public void theIndentOfTheDeclarationIsKept() {
		assertEquals("  uniform sampler2D a;\n" +
						"  #pragma se input \"paper.png\"\n" +
						"  uniform sampler2D b;",
				attach("  uniform sampler2D a, b;", "b"));
	}

	@Test
	public void aDirectiveStartsItsLine() {
		assertEquals("precision mediump float; \n" +
						"#pragma se input \"paper.png\"\nuniform sampler2D a;",
				attach("precision mediump float; uniform sampler2D a;", "a"));
	}

	@Test
	public void whatAnInputCannotAnnotateIsNotOffered() {
		assertFalse(AttachInput.offered("uniform sampler2D a[2];", "a"));
		assertFalse(AttachInput.offered(
				"uniform samplerExternalOES a;", "a"));
		assertFalse(AttachInput.offered(
				"uniform sampler2D /* x */ a;", "a"));
		assertFalse(AttachInput.offered("uniform float a;", "a"));
		assertFalse(AttachInput.offered("uniform sampler2D b;", "a"));
		assertFalse(AttachInput.offered("uniform sampler2D ab;", "a"));
	}

	@Test
	public void aStatementWithoutAnInputIsNotAttached() {
		assertNull(AttachInput.edit("uniform sampler2D a;", "a",
				"uniform sampler2D a;"));
		assertNull(AttachInput.edit("uniform sampler2D a;", "a",
				"uniform vec4 a;"));
	}

	@Test
	public void theTypeIsTheSamplersOwn() {
		String text = "uniform sampler2D a;\nuniform highp samplerCube b;\n";
		assertEquals("sampler2D", AttachInput.type(text, "a"));
		assertEquals("samplerCube", AttachInput.type(text, "b"));
		assertNull(AttachInput.type(text, "c"));
	}

	private static final String OLD = "#pragma se input \"../textures/noise.png\" " +
			"wrap=repeat min=linear\nuniform sampler2D a;\n";

	@Test
	public void aPictureChosenInPlaceOfAnotherKeepsTheOptionsOfTheLine() {
		assertEquals("#pragma se input \"paper.png\" wrap=repeat " +
						"min=linear\nuniform sampler2D a;\n",
				attach(OLD, "a"));
		AttachInput.Edit edit = AttachInput.edit(OLD, "a", INPUT);
		String done = OLD.substring(0, edit.start()) + edit.text() +
				OLD.substring(edit.end());
		assertTrue(done.startsWith("uniform sampler2D a;",
				edit.declaration()));
	}

	@Test
	public void aShaderTakesTheFrameOfTheNewDirectiveAndNothingOfTheOld() {
		String previous = "#pragma se input \"b.frag\" frame=previous\n" +
				"uniform sampler2D iChannel0;";
		assertEquals("#pragma se input \"paper.png\"\n" +
						"uniform sampler2D iChannel0;",
				attach(previous, "iChannel0"));
		AttachInput.Edit edit = AttachInput.edit(
				"#pragma se input \"paper.png\" wrap=repeat\n" +
						"uniform sampler2D a;", "a",
				"#pragma se input \"b.frag\" frame=previous\n" +
						"uniform sampler2D a;");
		assertEquals("\"b.frag\" wrap=repeat frame=previous", edit.text());
	}

	@Test
	public void aCommentBetweenAndBehindStaysWhereItIs() {
		assertEquals("#pragma se input \"paper.png\" wrap=repeat // the " +
						"noise\n// the sampler\nuniform sampler2D a;",
				attach("#pragma se input \"n.png\" wrap=repeat // the noise\n" +
						"// the sampler\nuniform sampler2D a;", "a"));
		assertEquals("#pragma se input \"paper.png\" wrap=repeat " +
						"/* frame=x */ min=linear\nuniform sampler2D a;",
				attach("#pragma se input \"b.frag\" wrap=repeat " +
						"/* frame=x */ frame=previous min=linear\n" +
						"uniform sampler2D a;", "a"));
		assertEquals("#pragma se input \"paper.png\"\n/* x\n */\n" +
						"uniform sampler2D a;",
				attach("#pragma se input \"n.png\"\n/* x\n */\n" +
						"uniform sampler2D a;", "a"));
	}

	@Test
	public void windowsLineEndsStayWhenAPathIsReplaced() {
		assertEquals("#pragma se input \"paper.png\" wrap=repeat\r\n" +
						"uniform sampler2D a;\r\n",
				attach("#pragma se input \"n.png\" wrap=repeat\r\n" +
						"uniform sampler2D a;\r\n", "a"));
	}

	@Test
	public void replaceIsOfferedForOneInputLineAboveOneDeclaration() {
		assertEquals("a", AttachInput.annotated(OLD, 0));
		assertNull(AttachInput.annotated(OLD, 1));
		assertNull(AttachInput.annotated("uniform sampler2D a;\n", 0));
		String two = "#pragma se input \"x.png\"\n" +
				"#pragma se input \"y.png\"\nuniform sampler2D a;\n";
		assertNull(AttachInput.annotated(two, 0));
		assertNull(AttachInput.annotated(two, 1));
	}

	@Test
	public void replaceIsNotOfferedWhereAddInputIsNot() {
		assertNull(AttachInput.annotated("#pragma se input \"x.png\"\n" +
				"uniform sampler2D a, b;\n", 0));
		assertNull(AttachInput.annotated("#pragma se input \"x.png\"\n" +
				"uniform sampler2D a[2];\n", 0));
		assertNull(AttachInput.annotated("#ifdef X\n" +
				"#pragma se input \"x.png\"\nuniform sampler2D a;\n#endif\n",
				1));
		assertNull(AttachInput.annotated("#pragma se input \"x.png\"\n" +
				"float f;\nuniform sampler2D a;\n", 0));
	}

	@Test
	public void theFirstSamplerThatReadsAPictureIsTheOneOfItsSheet() {
		ProjectPath edited = ProjectPath.parse("shaders/a.frag").value();
		String text = "#pragma se input \"../textures/n.png\"\n" +
				"uniform sampler2D first;\n#pragma se input " +
				"\"../textures/n.png\"\nuniform sampler2D second;\n";
		assertEquals("first", AttachInput.annotated(text, edited,
				ProjectPath.parse("textures/n.png").value()));
		assertNull(AttachInput.annotated(text, edited,
				ProjectPath.parse("textures/m.png").value()));
		// The first one that can be replaced, not the first that reads it.
		assertEquals("second", AttachInput.annotated(
				"#pragma se input \"../textures/n.png\"\n" +
						"uniform sampler2D a[2];\n" + text.substring(
						text.indexOf("#pragma se input", 5)), edited,
				ProjectPath.parse("textures/n.png").value()));
	}

	private static String swap(String text, String sampler, String file) {
		AttachInput.Edit edit = AttachInput.edit(text, sampler,
				"#pragma se input \"" + file + "\"\nuniform sampler2D x;");
		return edit == null ? null : text.substring(0, edit.start()) +
				edit.text() + text.substring(edit.end());
	}

	@Test
	public void thePathOfASamplerIsTheOneReplaceChanges() {
		String two = "#pragma se input \"../a.png\" wrap=repeat\n" +
				"uniform sampler2D a;\nuniform sampler2D b;\n";
		assertEquals("../a.png", AttachInput.path(two, "a"));
		assertNull(AttachInput.path(two, "b"));
	}

	private static String read(String options, String now) {
		String text = "#pragma se input \"a.png\"" + options +
				"\nuniform sampler2D x;";
		AttachInput.Edit edit = AttachInput.edit(text, "x",
				"#pragma se input \"b.png\"" + now +
						"\nuniform sampler2D x;", true);
		String done = text.substring(0, edit.start()) + edit.text() +
				text.substring(edit.end());
		assertTrue(done.startsWith("uniform", edit.declaration()));
		return done.substring(0, done.indexOf('\n'))
				.replace("#pragma se input \"b.png\"", "");
	}

	@Test
	public void howAPictureIsReadGoesIntoTheLineThereIs() {
		assertEquals(" wrap=repeat", read("", " wrap=repeat"));
		assertEquals("", read(" min=nearest wrap=repeat,mirror", ""));
		assertEquals(" /* a */ filter=nearest // b", read(
				" wrap=repeat /* a */ mipmap=linear // b",
				" filter=nearest"));
		assertEquals("", read(" frame=previous", ""));
	}

	@Test
	public void whatReadsItTheSameStaysAsWritten() {
		for (String same : new String[]{" min=linear  mag=linear",
				" wrap=clamp // edges", "", " wrap=nonsense"}) {
			assertEquals(same, read(same, ""));
		}
		assertEquals(" mag=nearest min=nearest", read(
				" mag=nearest min=nearest", " filter=nearest"));
	}

	private static final String PASS = "#pragma se input \"blur.frag\"\n" +
			"uniform sampler2D blur;\nvoid main() { c = texture(blur, uv); }\n";

	@Test
	public void theSamplerTakesTheNameOfTheNewFile() {
		assertEquals("#pragma se input \"ripples.frag\"\n" +
						"uniform sampler2D ripples;\n" +
						"void main() { c = texture(ripples, uv); }\n",
				swap(PASS, "blur", "ripples.frag"));
	}

	@Test
	public void aSwapOneAfterTheOtherKeepsBothNames() {
		String two = "#pragma se input \"blur.frag\"\nuniform sampler2D blur;\n" +
				"#pragma se input \"ripples.frag\"\nuniform sampler2D ripples;\n";
		String first = swap(two, "blur", "ripples.frag");
		// ripples is taken by the second: the first gets the next name.
		assertEquals("#pragma se input \"ripples.frag\"\n" +
				"uniform sampler2D ripples2;\n" +
				"#pragma se input \"ripples.frag\"\n" +
				"uniform sampler2D ripples;\n", first);
		assertEquals("#pragma se input \"ripples.frag\"\n" +
				"uniform sampler2D ripples2;\n" +
				"#pragma se input \"blur.frag\"\n" +
				"uniform sampler2D blur;\n", swap(first, "ripples", "blur.frag"));
	}

	@Test
	public void aNameTheAuthorChoseStays() {
		assertEquals("#pragma se input \"ripples.frag\"\n" +
						"uniform sampler2D last;\nx = last;\n",
				swap("#pragma se input \"blur.frag\"\n" +
						"uniform sampler2D last;\nx = last;\n", "last",
						"ripples.frag"));
	}

	@Test
	public void aNumberTheAppAddedIsTheAppsName() {
		assertEquals("#pragma se input \"ripples.frag\"\n" +
						"uniform sampler2D ripples;\n",
				swap("#pragma se input \"noise.png\"\n" +
						"uniform sampler2D noise2;\n", "noise2", "ripples.frag"));
	}

	@Test
	public void aNameInUseIsSkippedAndAnIncludeBlocks() {
		// A name in use is skipped: ripples is a function here.
		assertEquals("#pragma se input \"ripples.frag\"\n" +
						"uniform sampler2D ripples2;\nvoid ripples() {}\n",
				swap("#pragma se input \"blur.frag\"\n" +
						"uniform sampler2D blur;\nvoid ripples() {}\n", "blur",
						"ripples.frag"));
		assertEquals("#pragma se input \"ripples.frag\"\n" +
						"uniform sampler2D blur;\n#include \"a.glsl\"\n",
				swap("#pragma se input \"blur.frag\"\n" +
						"uniform sampler2D blur;\n#include \"a.glsl\"\n", "blur",
						"ripples.frag"));
	}

	@Test
	public void commentsAndMacrosAndLineEnds() {
		assertEquals("#pragma se input \"ripples.frag\"\r\n" +
						"uniform sampler2D ripples; // blur\r\n" +
						"#define T(p) texture(ripples, p)\r\n",
				swap("#pragma se input \"blur.frag\"\r\n" +
						"uniform sampler2D blur; // blur\r\n" +
						"#define T(p) texture(blur, p)\r\n", "blur",
						"ripples.frag"));
	}

	@Test
	public void theCaretIsOnTheDeclarationAfterARename() {
		String text = "#define T(p) texture(blur, p)\n" + PASS;
		AttachInput.Edit edit = AttachInput.edit(text, "blur",
				"#pragma se input \"ripples.frag\"\nuniform sampler2D x;");
		String done = text.substring(0, edit.start()) + edit.text() +
				text.substring(edit.end());
		assertTrue(done.substring(edit.declaration()).startsWith("uniform"));
	}

	// A file of exact numbers has a type of its own.
	@Test
	public void exactNumbersChangeTheDeclarationToo() {
		String statement = "#pragma se input \"lut.exr\"\n" +
				"uniform highp usampler2D x;";
		for (String[] one : new String[][]{
				{"#pragma se input \"a.png\" filter=linear\n// c\n" +
						"uniform sampler2D mine;\n",
						"#pragma se input \"lut.exr\"\n// c\n" +
								"uniform highp usampler2D mine;\n"},
				{"uniform sampler2D a, mine, b;\n",
						"uniform sampler2D a;\n#pragma se input " +
								"\"lut.exr\"\nuniform highp usampler2D " +
								"mine;\nuniform sampler2D b;\n"}}) {
			AttachInput.Edit edit = AttachInput.edit(one[0], "mine",
					statement, true);
			String done = one[0].substring(0, edit.start()) + edit.text() +
					one[0].substring(edit.end());
			assertEquals(one[1], done);
			assertTrue(done.substring(edit.declaration()).startsWith(
					"uniform highp usampler2D mine;"));
		}
	}

	// ShaderToy repeats a picture unless told otherwise, as the import
	// writes it.
	@Test
	public void aPictureForAChannelOfATabRepeats() {
		String tab = "uniform sampler2D iChannel0;\n" +
				"void mainImage(out vec4 c, in vec2 p) {}\n";
		assertEquals("#pragma se input \"paper.png\" wrap=repeat\n" + tab,
				attach(tab, "iChannel0"));
		assertEquals(HostDirective.Wrap.REPEAT,
				AttachInput.sampling(tab, "iChannel0").wrapS());
		// Another sampler, a pass, and a line that says how it reads.
		String other = tab.replace("iChannel0", "paper");
		assertEquals("#pragma se input \"paper.png\"\n" + other,
				attach(other, "paper"));
		assertEquals("#pragma se input \"paper.png\"\n" +
						"uniform sampler2D iChannel0;",
				attach("uniform sampler2D iChannel0;", "iChannel0"));
		for (String input : new String[]{
				"#pragma se input \"bufferA.frag\"",
				"#pragma se input \"paper.png\" wrap=mirror",
				"#pragma se input self frame=previous"}) {
			AttachInput.Edit edit = AttachInput.edit(tab, "iChannel0",
					input + "\nuniform sampler2D iChannel0;");
			assertEquals(input, edit.text().split("\n")[0]);
		}
		String read = "#pragma se input \"old.png\"\n" + tab;
		assertEquals("#pragma se input \"paper.png\"\n" + tab,
				attach(read, "iChannel0"));
	}
}
