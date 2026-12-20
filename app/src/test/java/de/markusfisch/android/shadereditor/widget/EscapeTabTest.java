package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

public class EscapeTabTest {
	private static final int ESC = KeyEvent.KEYCODE_ESCAPE;
	private static final int TAB = KeyEvent.KEYCODE_TAB;
	private static final int SHIFT = KeyEvent.KEYCODE_SHIFT_LEFT;

	private final EscapeTab tab = new EscapeTab();

	// Presses and releases a key; true if its Tab leaves, on both events.
	private boolean press(int key) {
		boolean down = tab.leaves(key, true);
		boolean up = tab.leaves(key, false);
		assertTrue(down == up);
		return down;
	}

	@Test
	public void tabAloneIndents() {
		assertFalse(press(TAB));
	}

	@Test
	public void escapeThenTabLeaves() {
		assertFalse(press(ESC));
		assertTrue(press(TAB));
	}

	@Test
	public void escapeThenShiftTabLeaves() {
		press(ESC);
		assertFalse(press(SHIFT));
		assertTrue(press(TAB));
	}

	@Test
	public void oneEscapeLeavesOnce() {
		press(ESC);
		assertTrue(press(TAB));
		assertFalse(press(TAB));
	}

	@Test
	public void anotherKeyBetweenDisarms() {
		press(ESC);
		press(KeyEvent.KEYCODE_A);
		assertFalse(press(TAB));
	}

	@Test
	public void anEscapeSomethingElseTookArmsNothing() {
		press(ESC);
		tab.cancel();
		assertFalse(press(TAB));
	}

	@Test
	public void escapeHeldAndRepeatedStillArms() {
		tab.leaves(ESC, true);
		tab.leaves(ESC, true);
		tab.leaves(ESC, false);
		assertTrue(press(TAB));
	}
}
