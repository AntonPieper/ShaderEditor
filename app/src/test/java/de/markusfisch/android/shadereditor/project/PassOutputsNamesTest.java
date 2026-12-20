package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

// The names of the out variables of a text, as completion reads them.
public class PassOutputsNamesTest {
	@Test
	public void namesComeInTheOrderOfTheText() {
		assertEquals(List.of("flow", "ink"), PassOutputs.names(
				"#version 300 es\nlayout(location = 1) out highp vec4 flow;\n" +
						"layout(location = 0) out vec4 ink;\n"));
	}

	// Completion runs this on the main thread, on text being typed.
	@Test
	public void aNumberThatDoesNotFitDoesNotThrow() {
		assertEquals(List.of("ink"), PassOutputs.names(
				"layout(location = 99999999999) out vec4 ink;"));
	}

	@Test
	public void aCommentOrAnInputOfAnotherKindIsNoOutput() {
		assertEquals(List.of(), PassOutputs.names(
				"// out vec4 a;\nvoid main() { }\n"));
		assertEquals(List.of("c"), PassOutputs.names("out vec4 c;"));
	}
}
