package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.BitSet;

public class ShaderTreeTest {
	// A line without a token is in the arm of what follows it. A condition
	// only the driver decides is off nowhere, and nothing is from a broken
	// directive on. A comment that a directive line leaves open goes on
	// with the directive, as Mesa reads it.
	@Test
	public void offLinesAreTheArmsThatAreOff() {
		assertOff("""
				#version 300 es
				#define AA 1
				#if AA > 1
				X aa
				X
				#else
				one
				#endif
				#ifdef GL_EXT_x
				ext
				#else
				no
				#endif
				#if 0
				X #if 1
				X dead
				X #endif
				X
				#endif
				#if 0 /* why,
				and why not */ || 1
				on
				#endif
				#ifdef GL_FRAGMENT_PRECISION_HIGH
				high
				#else
				X medium
				#endif
				#if 0
				X a
				#endif
				#endif
				#if 0
				b
				#endif
				""");
		// The gap before an #elif only the device decides is in the arm
		// before it, which is decided.
		assertOff("""
				#if 0
				X a
				X
				X // for devices with derivatives
				#elif defined(GL_OES_standard_derivatives)
				b
				#endif
				""");
		assertOff("""
				#ifdef GL_FRAGMENT_PRECISION_HIGH
				high
				#else
				medium
				#endif
				#if 0
				X left open
				""");
	}

	@Test
	public void eachLineEndCountsOnce() {
		BitSet off = ShaderTree.read("#if 0\r\na\rb\n\rc\n#endif\nd")
				.offLines();
		assertEquals("{1, 2, 3}", off.toString());
	}

	// Lines of a text; the first character of a line that is off is X.
	private static void assertOff(String marked) {
		StringBuilder text = new StringBuilder();
		StringBuilder off = new StringBuilder();
		for (String line : marked.split("\n")) {
			boolean x = line.startsWith("X");
			text.append(x ? line.substring(1).trim() : line).append('\n');
			off.append(x ? 'X' : '_');
		}
		BitSet lines = ShaderTree.read(text.toString()).offLines();
		StringBuilder read = new StringBuilder();
		for (int n = 0; n < off.length(); ++n) {
			read.append(lines.get(n) ? 'X' : '_');
		}
		assertEquals(text.toString(), off.toString(), read.toString());
	}
}
