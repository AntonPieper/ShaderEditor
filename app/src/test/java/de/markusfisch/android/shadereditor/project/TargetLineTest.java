package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class TargetLineTest {
	// The text after the edit, null where there is none.
	private static String set(String text, double scale) {
		var edit = TargetLine.size(text,
				TargetLine.scaleProperty(scale));
		return edit == null
				? null
				: text.substring(0, edit.start()) + edit.text() +
				text.substring(edit.end());
	}

	@Test
	public void replacesTheScaleAndKeepsTheRest() {
		assertEquals("#pragma se target scale=0.125 present=linear // glow\n",
				set("#pragma se target scale=0.25 present=linear // glow\n",
						.125));
		assertEquals("\t#  pragma\tse  target\tscale=1\n",
				set("\t#  pragma\tse  target\tscale=0.5\n", 1));
		assertEquals("a\n#pragma se target scale=0.5 /* x */ present=linear\nb",
				set("a\n#pragma se target scale=0.25 /* x */ present=linear\nb",
						.5));
	}

	@Test
	public void aFixedSizeBecomesAScale() {
		assertEquals("#pragma se target scale=0.5 present=linear\n",
				set("#pragma se target size=512x512 present=linear\n", .5));
	}

	@Test
	public void keepsHowOftenItIsDrawn() {
		assertEquals("#pragma se target scale=0.5 fps=20\n",
				set("#pragma se target scale=0.25 fps=20\n", .5));
		assertEquals("#pragma se target scale=0.5 fps=20\n",
				set("#pragma se target fps=20\n", .5));
	}

	@Test
	public void addsAScaleToALineWithoutOne() {
		assertEquals("#pragma se target scale=0.5 present=linear\n",
				set("#pragma se target present=linear\n", .5));
		assertEquals("#pragma se target scale=0.5\n",
				set("#pragma se target\n", .5));
	}

	// A quoted path is no property.
	@Test
	public void aScaleInAQuotedPathIsNoScale() {
		assertEquals("#pragma se target scale=0.5 initial=\"a scale=1.frag\"\n",
				set("#pragma se target initial=\"a scale=1.frag\"\n", .5));
		assertEquals("#pragma se target initial=\"a scale=1.frag\" scale=0.5\n",
				set("#pragma se target initial=\"a scale=1.frag\" scale=1\n",
						.5));
	}

	@Test
	public void putsANewLineAfterTheVersionElseFirst() {
		assertEquals("#version 300 es\n#pragma se target scale=0.25\nvoid f();\n",
				set("#version 300 es\nvoid f();\n", .25));
		assertEquals("#pragma se target scale=0.25\nvoid f();\n",
				set("void f();\n", .25));
		// Not first when a comment stands before the version.
		assertEquals("// a\n#version 300 es\n#pragma se target scale=0.25\n",
				set("// a\n#version 300 es\n", .25));
	}

	@Test
	public void aNewLineEndsLikeTheLineBeforeIt() {
		assertEquals("#version 300 es\r\n#pragma se target scale=0.5\r\nx\r\n",
				set("#version 300 es\r\nx\r\n", .5));
		assertEquals("#pragma se target scale=0.5\r\nx\r\n",
				set("x\r\n", .5));
	}

	@Test
	public void aVersionWithoutALineEndGetsOneBeforeTheNewLine() {
		assertEquals("#version 300 es\n#pragma se target scale=0.5",
				set("#version 300 es", .5));
	}

	@Test
	public void anEmptyFileGetsTheLine() {
		assertEquals("#pragma se target scale=0.5\n", set("", .5));
	}

	@Test
	public void keepsCrlfOfTheTargetLine() {
		assertEquals("#pragma se target scale=0.5\r\nx\r\n",
				set("#pragma se target scale=0.25\r\nx\r\n", .5));
		assertEquals("#pragma se target scale=0.5 present=linear\r\n",
				set("#pragma se target present=linear\r\n", .5));
	}

	// What the build does not read as a directive is not one.
	@Test
	public void aDirectiveInACommentIsNoLine() {
		assertEquals("#pragma se target scale=0.5\n/*\n#pragma se target " +
						"scale=1\n*/\n",
				set("/*\n#pragma se target scale=1\n*/\n", .5));
		assertEquals("#pragma se target scale=0.5\n// #pragma se target scale=1\n",
				set("// #pragma se target scale=1\n", .5));
	}

	@Test
	public void saysNothingWhereTheLineCannotBeReadForSure() {
		// Two lines.
		assertNull(set("#pragma se target scale=1\n#pragma se target scale=2\n",
				.5));
		// In a condition.
		assertNull(set("#ifdef A\n#pragma se target scale=1\n#endif\n", .5));
		// Over two lines.
		assertNull(set("#pragma se target \\\nscale=1\n", .5));
		// Both sizes, a property that is no name=value, an open quote.
		assertNull(set("#pragma se target scale=1 size=2x2\n", .5));
		assertNull(set("#pragma se target scale = 1\n", .5));
		assertNull(set("#pragma se target initial=\"a.frag\n", .5));
	}
}
