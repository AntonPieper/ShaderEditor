package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class PassLineTest {
	// The text after the edit, null where there is none.
	private static String set(String text, double scale) {
		return set(text, PassLine.scaleProperty(
				new RenderPlan.Scale(scale)));
	}

	private static String set(String text, String property) {
		var edit = PassLine.size(text, property);
		return edit == null
				? null
				: text.substring(0, edit.start()) + edit.text() +
				text.substring(edit.end());
	}

	@Test
	public void replacesTheScaleAndKeepsTheRest() {
		assertEquals("#pragma se pass scale=0.125 present=linear // glow\n",
				set("#pragma se pass scale=0.25 present=linear // glow\n",
						.125));
		assertEquals("\t#  pragma\tse  pass\tscale=1\n",
				set("\t#  pragma\tse  pass\tscale=0.5\n", 1));
		assertEquals("a\n#pragma se pass scale=0.5 /* x */ present=linear\nb",
				set("a\n#pragma se pass scale=0.25 /* x */ present=linear\nb",
						.5));
	}

	@Test
	public void aScaleByAxisIsWrittenAndReplaced() {
		assertEquals("scale=0.5x0.03125", PassLine.scaleProperty(
				new RenderPlan.Scale(.5, .03125)));
		assertEquals("#pragma se pass scale=0.25 fps=3\n",
				set("#pragma se pass scale=0.5x0.25 fps=3\n", .25));
	}

	@Test
	public void aFixedSizeBecomesAScale() {
		assertEquals("#pragma se pass scale=0.5 present=linear\n",
				set("#pragma se pass size=512x512 present=linear\n", .5));
	}

	// A share stays one of the pass that is named; pixels are neither.
	@Test
	public void theSizeOfAnotherPassKeepsItsName() {
		assertEquals("#pragma se pass size=\"a b.frag\" scale=0.5 fps=3\n",
				set("#pragma se pass size=\"a b.frag\" fps=3\n", .5));
		assertEquals("#pragma se pass scale=0.5 fps=3 size=\"m.frag\"\n",
				set("#pragma se pass scale=1 fps=3 size=\"m.frag\"\n", .5));
		for (String line : new String[]{"size=\"m.frag\" fps=3",
				"scale=1 fps=3 size=\"m.frag\"",
				"size=\"m.frag\" fps=3 scale=1"}) {
			assertEquals("#pragma se pass size=8x9 fps=3 // n\n",
					set("#pragma se pass " + line + " // n\n", "size=8x9"));
		}
		assertNull(set("#pragma se pass size=\"a.frag\" size=\"b.frag\"\n",
				.5));
	}

	@Test
	public void aCommentBetweenSizeAndScaleStays() {
		assertEquals("#pragma se pass size=8x9 /* the world */\n",
				set("#pragma se pass size=\"m.frag\" /* the world */ " +
						"scale=0.5\n", "size=8x9"));
		assertEquals("#pragma se pass size=8x9\t/* ä */\tfps=3 // n\n",
				set("#pragma se pass scale=0.5\t/* ä */\tfps=3\t" +
						"size=\"m.frag\" // n\n", "size=8x9"));
	}

	@Test
	public void keepsHowOftenItIsDrawn() {
		assertEquals("#pragma se pass scale=0.5 fps=20\n",
				set("#pragma se pass scale=0.25 fps=20\n", .5));
		assertEquals("#pragma se pass scale=0.5 fps=20\n",
				set("#pragma se pass fps=20\n", .5));
	}

	@Test
	public void addsAScaleToALineWithoutOne() {
		assertEquals("#pragma se pass scale=0.5 present=linear\n",
				set("#pragma se pass present=linear\n", .5));
		assertEquals("#pragma se pass scale=0.5\n",
				set("#pragma se pass\n", .5));
	}

	// A quoted path is no property.
	@Test
	public void aScaleInAQuotedPathIsNoScale() {
		assertEquals("#pragma se pass scale=0.5 initial=\"a scale=1.frag\"\n",
				set("#pragma se pass initial=\"a scale=1.frag\"\n", .5));
		assertEquals("#pragma se pass initial=\"a scale=1.frag\" scale=0.5\n",
				set("#pragma se pass initial=\"a scale=1.frag\" scale=1\n",
						.5));
	}

	@Test
	public void putsANewLineAfterTheVersionElseFirst() {
		assertEquals("#version 300 es\n#pragma se pass scale=0.25\nvoid f();\n",
				set("#version 300 es\nvoid f();\n", .25));
		assertEquals("#pragma se pass scale=0.25\nvoid f();\n",
				set("void f();\n", .25));
		// Not first when a comment stands before the version.
		assertEquals("// a\n#version 300 es\n#pragma se pass scale=0.25\n",
				set("// a\n#version 300 es\n", .25));
	}

	@Test
	public void aNewLineEndsLikeTheLineBeforeIt() {
		assertEquals("#version 300 es\r\n#pragma se pass scale=0.5\r\nx\r\n",
				set("#version 300 es\r\nx\r\n", .5));
		assertEquals("#pragma se pass scale=0.5\r\nx\r\n",
				set("x\r\n", .5));
	}

	@Test
	public void aVersionWithoutALineEndGetsOneBeforeTheNewLine() {
		assertEquals("#version 300 es\n#pragma se pass scale=0.5",
				set("#version 300 es", .5));
	}

	@Test
	public void anEmptyFileGetsTheLine() {
		assertEquals("#pragma se pass scale=0.5\n", set("", .5));
	}

	@Test
	public void keepsCrlfOfTheTargetLine() {
		assertEquals("#pragma se pass scale=0.5\r\nx\r\n",
				set("#pragma se pass scale=0.25\r\nx\r\n", .5));
		assertEquals("#pragma se pass scale=0.5 present=linear\r\n",
				set("#pragma se pass present=linear\r\n", .5));
	}

	// What the build does not read as a directive is not one.
	@Test
	public void aDirectiveInACommentIsNoLine() {
		assertEquals("#pragma se pass scale=0.5\n/*\n#pragma se pass " +
						"scale=1\n*/\n",
				set("/*\n#pragma se pass scale=1\n*/\n", .5));
		assertEquals("#pragma se pass scale=0.5\n// #pragma se pass scale=1\n",
				set("// #pragma se pass scale=1\n", .5));
	}

	@Test
	public void saysNothingWhereTheLineCannotBeReadForSure() {
		// Two lines.
		assertNull(set("#pragma se pass scale=1\n#pragma se pass scale=2\n",
				.5));
		// In a condition.
		assertNull(set("#ifdef A\n#pragma se pass scale=1\n#endif\n", .5));
		// Over two lines.
		assertNull(set("#pragma se pass \\\nscale=1\n", .5));
		// Both sizes, a property that is no name=value, an open quote.
		assertNull(set("#pragma se pass scale=1 size=2x2\n", .5));
		assertNull(set("#pragma se pass scale = 1\n", .5));
		assertNull(set("#pragma se pass initial=\"a.frag\n", .5));
	}
}
