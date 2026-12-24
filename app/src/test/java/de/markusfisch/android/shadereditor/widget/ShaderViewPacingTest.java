package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ShaderViewPacingTest {
	// The user's limit holds, higher or lower; without one the file's.
	@Test
	public void theChosenLimitHoldsElseTheFiles() {
		assertEquals(0, ShaderView.limit(0, 0));
		assertEquals(20, ShaderView.limit(0, 20));
		assertEquals(15, ShaderView.limit(15, 0));
		assertEquals(15, ShaderView.limit(15, 20));
		assertEquals(60, ShaderView.limit(60, 20));
	}
}
