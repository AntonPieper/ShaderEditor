package de.markusfisch.android.shadereditor.project.shadertoy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ShaderToyLinkTest {
	@Test
	public void aTypedLinkOrIdGivesTheId() {
		assertEquals("4cVSRw", ShaderToyLink.id(
				"https://www.shadertoy.com/view/4cVSRw"));
		assertEquals("4cVSRw", ShaderToyLink.id(
				"  http://shadertoy.com/view/4cVSRw\n"));
		assertEquals("4cVSRw", ShaderToyLink.id(
				"HTTPS://WWW.Shadertoy.com/view/4cVSRw/"));
		assertEquals("4cVSRw", ShaderToyLink.id(
				"www.shadertoy.com/view/4cVSRw"));
		assertEquals("4cVSRw", ShaderToyLink.id(
				"https://www.shadertoy.com/view/4cVSRw/embed?gui=true#c"));
		assertEquals("4cVSRw", ShaderToyLink.id(
				"https://www.shadertoy.com/view/4cVSRw?paused=1"));
		assertEquals("4cVSRw", ShaderToyLink.id(
				"https://www.shadertoy.com/embed/4cVSRw?gui=true&t=10"));
		assertEquals("4cVSRw", ShaderToyLink.id("4cVSRw"));
		assertEquals("4cVSRw", ShaderToyLink.id(" 4cVSRw "));
	}

	@Test
	public void anythingElseGivesNone() {
		assertNull(ShaderToyLink.id(""));
		assertNull(ShaderToyLink.id("4cVSR"));
		assertNull(ShaderToyLink.id("4cVSRw7"));
		assertNull(ShaderToyLink.id("4cV-Rw"));
		assertNull(ShaderToyLink.id("https://www.shadertoy.com/"));
		assertNull(ShaderToyLink.id("https://www.shadertoy.com/view/"));
		assertNull(ShaderToyLink.id("https://www.shadertoy.com/user/4cVSRw"));
		assertNull(ShaderToyLink.id("https://notshadertoy.com/view/4cVSRw"));
		assertNull(ShaderToyLink.id(
				"https://www.shadertoy.com.evil/view/4cVSRw"));
		assertNull(ShaderToyLink.id("https://www.shadertoy.com/view/4cV.Rw"));
		assertNull(ShaderToyLink.id(
				"see https://www.shadertoy.com/view/4cVSRw"));
	}

	// A browser shares the link, alone or after the title; code that
	// names its page in a comment is code.
	@Test
	public void sharedTextLinksToAPageOrIsCode() {
		assertEquals("4cVSRw", ShaderToyLink.shared(
				"https://www.shadertoy.com/view/4cVSRw"));
		assertEquals("4cVSRw", ShaderToyLink.shared(
				"Ink Drop\nhttps://www.shadertoy.com/view/4cVSRw"));
		assertEquals("4cVSRw", ShaderToyLink.shared(
				"Look: https://shadertoy.com/view/4cVSRw, nice"));
		assertNull(ShaderToyLink.shared(
				"// https://www.shadertoy.com/view/4cVSRw\n" +
						"void mainImage(out vec4 c, in vec2 f) {\n" +
						"\tc = vec4(1.0);\n}\n"));
		assertEquals("4cVSRw", ShaderToyLink.shared(
				"https://www.shadertoy.com/embed/4cVSRw?gui=true"));
		// Prose with a semicolon is taken for code, the safe side.
		assertNull(ShaderToyLink.shared(
				"Nice one; https://www.shadertoy.com/view/4cVSRw"));
		assertNull(ShaderToyLink.shared("4cVSRw"));
		assertNull(ShaderToyLink.shared("https://example.com/view/4cVSRw"));
		assertNull(ShaderToyLink.shared(
				"https://notshadertoy.com/view/4cVSRw"));
		assertNull(ShaderToyLink.shared(
				"https://evil.shadertoy.com/view/4cVSRw"));
	}
}
