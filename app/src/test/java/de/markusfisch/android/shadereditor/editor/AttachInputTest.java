package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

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
		// A first reader Replace is not offered for does not hand it to
		// the second.
		assertEquals("second", AttachInput.annotated(
				"#pragma se input \"../textures/n.png\"\n" +
						"uniform sampler2D a[2];\n" + text.substring(
						text.indexOf("#pragma se input", 5)), edited,
				ProjectPath.parse("textures/n.png").value()));
	}
}
