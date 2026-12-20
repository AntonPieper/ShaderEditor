package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class UseBuiltinTest {
	@Test
	public void everyNameInCodeIsRenamedAsOneEdit() {
		assertEquals("uniform float time;\nvoid main() { x = time * time; }",
				apply("uniform float u_time;\nvoid main() { x = u_time * u_time; }",
						"u_time", "time"));
	}

	@Test
	public void commentsAreLeftAlone() {
		assertEquals("uniform float time; // u_time\n/* u_time */ x = time;",
				apply("uniform float u_time; // u_time\n/* u_time */ x = u_time;",
						"u_time", "time"));
	}

	@Test
	public void wholeWordsOnly() {
		assertEquals("uniform float time, u_timeScale; y = u_timeScale + time;",
				apply("uniform float u_time, u_timeScale; " +
						"y = u_timeScale + u_time;", "u_time", "time"));
		assertEquals("uniform float time; y = s.u_time;",
				apply("uniform float u_time; y = s.u_time;",
						"u_time", "time"));
	}

	@Test
	public void macrosAreTextAndGoAlong() {
		assertEquals("uniform float time;\n#define T time\n",
				apply("uniform float u_time;\n#define T u_time\n",
						"u_time", "time"));
	}

	@Test
	public void aPathInQuotesIsNoUse() {
		assertEquals("#pragma se input \"u_a.png\"\nuniform sampler2D a;",
				apply("#pragma se input \"u_a.png\"\nuniform sampler2D u_a;",
						"u_a", "a"));
	}

	@Test
	public void windowsLineEndsStay() {
		assertEquals("uniform float time;\r\nx = time;\r\n",
				apply("uniform float u_time;\r\nx = u_time;\r\n",
						"u_time", "time"));
	}

	@Test
	public void aDeclarationAmongSeveralAndAPrecisionInFrontAreFound() {
		assertEquals("uniform float time, speed;",
				apply("uniform float u_time, speed;", "u_time", "time"));
		assertEquals("uniform float speed, time;",
				apply("uniform float speed, u_time;", "u_time", "time"));
		assertEquals("uniform highp vec2 touch;",
				apply("uniform highp vec2 u_mouse;", "u_mouse", "touch"));
	}

	@Test
	public void noRenameWhereTheNewNameStandsInCode() {
		assertNull(UseBuiltin.edit(
				"uniform float u_time;\nfloat time = u_time;", "u_time", "time"));
		assertNull(UseBuiltin.edit(
				"uniform float u_time;\nvoid f(float time) {}",
				"u_time", "time"));
	}

	@Test
	public void theNewNameInACommentDoesNotBlock() {
		assertEquals("uniform float time; // time\n",
				apply("uniform float u_time; // time\n", "u_time", "time"));
	}

	@Test
	public void noRenameInAFileWithAnInclude() {
		assertNull(UseBuiltin.edit(
				"#include \"a.glsl\"\nuniform float u_time;", "u_time", "time"));
		assertNull(UseBuiltin.edit(
				"  #  include <a>\nuniform float u_time;", "u_time", "time"));
		assertEquals("// #include \"a\"\nuniform float time;",
				apply("// #include \"a\"\nuniform float u_time;",
						"u_time", "time"));
	}

	@Test
	public void noRenameOfWhatNoUniformDeclares() {
		assertNull(UseBuiltin.edit("float u_time = 1.0;", "u_time", "time"));
		assertNull(UseBuiltin.edit("uniform float u_time;", "u_mouse", "touch"));
	}

	private static String apply(String text, String from, String to) {
		UseBuiltin.Edit edit = UseBuiltin.edit(text, from, to);
		return text.substring(0, edit.start()) + edit.text() +
				text.substring(edit.end());
	}
}
