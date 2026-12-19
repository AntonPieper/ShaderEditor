package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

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
}
