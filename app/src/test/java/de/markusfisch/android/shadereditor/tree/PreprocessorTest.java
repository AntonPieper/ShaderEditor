package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.BitSet;
import java.util.Random;

public class PreprocessorTest {
	// In these texts the lines that are left out start with an X.

	@Test
	public void theArmsThatAreOffAreLeftOut() {
		assertOff("""
				#version 300 es
				#define AA 1
				#if AA > 1
				X aa
				X
				#elif AA == 1 && defined(AA) && !defined B
				one
				#else
				X two
				#endif
				#ifndef AA
				X no
				#else
				yes
				#endif
				#if 0
				X #if 1
				X dead
				X #define B
				X #endif
				#endif
				#ifdef B
				X b
				#endif
				#undef AA
				#ifdef AA
				X gone
				#endif
				#if 0 /* a comment that goes on
				over the line end */ || 1
				on
				#endif
				""");
	}

	@Test
	public void whatTheLanguageAndTheAppDefineIsDefined() {
		assertOff("""
				#ifndef SHADER_EDITOR
				X no
				#endif
				#if !defined(GL_ES) || __VERSION__ != 100
				X no
				#endif
				""");
		// ES 3.00 always has highp in fragment shaders.
		assertOff("""
				#version 300 es
				#ifdef GL_FRAGMENT_PRECISION_HIGH
				high
				#else
				X medium
				#endif
				""");
	}

	@Test
	public void nothingIsLeftOutWhereOnlyTheDriverDecides() {
		assertOff("""
				#ifdef GL_FRAGMENT_PRECISION_HIGH
				high
				#else
				medium
				#endif
				#ifndef __FAST__
				slow
				#else
				fast
				#endif
				#ifdef GL_X
				#define Y 1
				#endif
				#if Y
				y
				#else
				not y
				#endif
				""");
		// The gap before an #elif that only the device decides is in the arm
		// before it, which is decided.
		assertOff("""
				#if 0
				X a
				X
				#elif defined(GL_OES_standard_derivatives)
				b
				#endif
				""");
		// An include guard asks nothing of the driver.
		assertOff("""
				#ifndef __LIB__
				#define __LIB__
				lib
				#endif
				#ifndef __LIB__
				X #define __LIB__
				X lib
				#endif
				""");
	}

	@Test
	public void conditionsDoNotEvaluateWhatTheyDoNotNeed() {
		for (String on : new String[]{"!(defined(N) && N > 2)", "1 || M",
				"!(0 && GL_X)", "1 || 1 / 0", "(1 || M) && !(0 && M)",
				"(2 + 3 * 4) % 5 == 4 && -1 < 0 && ~0 < 1 << 4"}) {
			assertOff("#if " + on + "\na\n#else\nX b\n#endif");
		}
		// What cannot be decided leaves nothing out, a macro with arguments
		// among it.
		for (String open : new String[]{"0 || M", "1 && GL_X", "", "1 +",
				"(1", "1.0", "1 / 0", "defined", "__LINE__ > 1", "F(1)",
				"D", "R", "4000000000 > 0"}) {
			assertOff("#define F(a) a\n#define D defined(X)\n#define R R + 1\n" +
					"#if " + open + "\na\n#else\nb\n#endif");
		}
	}

	@Test
	public void nothingIsLeftOutFromABrokenDirectiveOn() {
		assertOff("""
				#if 0
				X a
				#endif
				#endif
				#if 0
				b
				#endif
				""");
	}

	@Test
	public void eachLineEndCountsOnce() {
		BitSet off = Preprocessor.offLines("#if 0\r\na\rb\n\rc\n#endif\nd");
		assertEquals("{1, 2, 3}", off.toString());
	}

	// A macro that doubles per level would take forever to expand.
	@Test
	public void anExpansionBeyondTheBudgetIsUndecided() {
		StringBuilder text = new StringBuilder("#define A0 1 + 1\n");
		for (int i = 1; i < 64; ++i) {
			text.append("#define A").append(i).append(" A").append(i - 1)
					.append(" + A").append(i - 1).append('\n');
		}
		text.append("#if A63\n#else\nb\n#endif");
		assertEquals(new BitSet(), Preprocessor.offLines(text.toString()));
	}

	@Test
	public void neverThrows() {
		Random random = new Random(4);
		for (String text : TreeTexts.own()) {
			for (int i = 0; i < 40; ++i) {
				Preprocessor.offLines(text = TreeTexts.damaged(text, random));
			}
		}
		for (int i = 0; i < 3000; ++i) {
			Preprocessor.offLines(
					TreeTexts.soup(random, 1 + random.nextInt(40)));
		}
	}

	private static void assertOff(String marked) {
		StringBuilder text = new StringBuilder();
		StringBuilder off = new StringBuilder();
		for (String line : marked.split("\n")) {
			boolean x = line.startsWith("X");
			text.append(x ? line.substring(1).trim() : line).append('\n');
			off.append(x ? 'X' : '_');
		}
		BitSet lines = Preprocessor.offLines(text.toString());
		StringBuilder read = new StringBuilder();
		for (int n = 0; n < off.length(); ++n) {
			read.append(lines.get(n) ? 'X' : '_');
		}
		assertEquals(text.toString(), off.toString(), read.toString());
	}
}
