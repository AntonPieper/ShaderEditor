package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.navigation.NameCut;

public class ToolbarSpaceTest {
	@Test
	public void theFrameRateYieldsBeforeTheTitleIsCut() {
		// A short name keeps its room with the rate in the chip.
		assertTrue(ToolbarSpace.frameRateFits(200, 110, 80, 108));
		// A name of the minimum would be cut: the rate goes.
		assertFalse(ToolbarSpace.frameRateFits(200, 110, 107, 108));
		// A longer name may be cut, but never below the minimum.
		assertTrue(ToolbarSpace.frameRateFits(220, 110, 300, 108));
		assertFalse(ToolbarSpace.frameRateFits(210, 110, 300, 108));
	}

	@Test
	public void theToolbarStepsAsideOnlyForTooLittleCode() {
		// Landscape, docked keyboard: 8 px of code where a line is 37.
		assertTrue(ToolbarSpace.stepsAside(true, 8, 37));
		// Three whole lines are enough: the toolbar stays.
		assertTrue(ToolbarSpace.stepsAside(true, 110, 37));
		assertFalse(ToolbarSpace.stepsAside(true, 111, 37));
		// A floating keyboard leaves the room: the toolbar stays.
		assertFalse(ToolbarSpace.stepsAside(true, 700, 37));
		// No on-screen keyboard, or no code shown: never.
		assertFalse(ToolbarSpace.stepsAside(false, 8, 37));
		// Less room than nothing, as in a split screen: aside.
		assertTrue(ToolbarSpace.stepsAside(true, -40, 37));
	}

	@Test
	public void theKeysStayWhileOneLineIsLeft() {
		assertTrue(ToolbarSpace.keysStepAside(true, 36, 37));
		assertTrue(ToolbarSpace.keysStepAside(true, -40, 37));
		assertFalse(ToolbarSpace.keysStepAside(true, 37, 37));
		assertFalse(ToolbarSpace.keysStepAside(false, -40, 37));
	}

	@Test
	public void findPutsReplaceBesideItOnlyForTooLittleCode() {
		// Landscape, docked keyboard: Find and Replace one under the
		// other leave no code at all.
		assertTrue(ToolbarSpace.findInOneRow(true, -30, 37));
		assertTrue(ToolbarSpace.findInOneRow(true, 110, 37));
		// Portrait: plenty of code under both rows.
		assertFalse(ToolbarSpace.findInOneRow(true, 111, 37));
		assertFalse(ToolbarSpace.findInOneRow(true, 900, 37));
		// Without the row that replaces there is nothing to move.
		assertFalse(ToolbarSpace.findInOneRow(false, -30, 37));
	}

	// Every character as wide as one unit.
	private static final ToolbarSpace.Width CHARS = String::length;
	// Every character ten units wide.
	private static final ToolbarSpace.Width WIDE = t -> 10 * t.length();

	@Test
	public void theTitleKeepsTheStartOfTheName() {
		// A short name keeps its room whole.
		assertEquals(11, ToolbarSpace.nameRoom("Broken.frag", false, CHARS));
		assertEquals(3, ToolbarSpace.nameRoom("Bro", false, CHARS));
		for (String name : new String[]{"A very long sketch at sunset.frag",
				"Electricity grid.frag", "common.glsl", "Ein 🌊 Meer.frag",
				"noext name without ending"}) {
			int least = ToolbarSpace.nameRoom(name, false, CHARS);
			String start = name.substring(0, name.offsetByCodePoints(0, 6));
			// At its least room the name shows its start, one less not.
			assertTrue(name, NameCut.cut(name, t -> t.length() <= least)
					.startsWith(start));
			assertFalse(name, NameCut.cut(name, t -> t.length() < least)
					.startsWith(start));
			assertTrue(name, least <= name.length());
		}
		// Narrow, the name keeps first letters without its ending
		// ("main…"): that is not the least room, every width above it
		// shows the start ("m….frag" does not).
		for (String name : new String[]{"main.frag", "Broken.frag",
				"Electric Fade.frag", "a.frag"}) {
			int whole = 10 * name.length();
			int least = ToolbarSpace.nameRoom(name, false, WIDE);
			String start = name.substring(0, Math.min(name.indexOf('.'), 6));
			for (int w = least; w <= whole; ++w) {
				int room = w;
				assertTrue(name + " at " + w, NameCut.cut(name,
						t -> WIDE.of(t) <= room).startsWith(start));
			}
		}
		assertEquals(90, ToolbarSpace.nameRoom("main.frag", false, WIDE));
		// Cut at its end, the start and the ellipsis are enough.
		assertEquals(7, ToolbarSpace.nameRoom("Electricity.frag", true,
				CHARS));
		assertEquals(0, ToolbarSpace.nameRoom("", false, CHARS));
	}

	@Test
	public void controlsGiveWayInTheirOrderUntilTheNameFits() {
		// 360 dp with an error and Run: room of 300 for the title, the
		// chip (52) and Run (52); the title keeps 97.
		assertEquals(0, ToolbarSpace.away(300, 97, 52, 52));
		assertEquals(1, ToolbarSpace.away(200, 97, 52, 52));
		assertEquals(1, ToolbarSpace.away(149, 97, 52, 52));
		assertEquals(2, ToolbarSpace.away(148, 97, 52, 52));
		// Never more than there are, whatever the room.
		assertEquals(2, ToolbarSpace.away(-50, 97, 52, 52));
		// A control that is not there takes no room and frees none.
		assertEquals(0, ToolbarSpace.away(150, 97, 52, 0));
		assertEquals(0, ToolbarSpace.away(0, 0));
	}

	@Test
	public void adjustGivesWayAfterTheChipAndBeforeRun() {
		// The title keeps 97 of the room; chip, Adjust and Run 52 each.
		assertArrayEquals(new boolean[]{false, false, false},
				ToolbarSpace.yielding(300, 97, 52, 52, false, 52));
		assertArrayEquals(new boolean[]{true, false, false},
				ToolbarSpace.yielding(240, 97, 52, 52, false, 52));
		assertArrayEquals(new boolean[]{true, true, false},
				ToolbarSpace.yielding(190, 97, 52, 52, false, 52));
		assertArrayEquals(new boolean[]{true, true, true},
				ToolbarSpace.yielding(140, 97, 52, 52, false, 52));
		// A shader without controls has no Adjust: Run goes second, as
		// before it was there.
		assertArrayEquals(new boolean[]{true, false, false},
				ToolbarSpace.yielding(190, 97, 52, 0, false, 52));
		assertArrayEquals(new boolean[]{true, true, true},
				ToolbarSpace.yielding(140, 97, 52, 0, false, 52));
	}

	@Test
	public void theOpenPanelKeepsAdjustAndRunIsAway() {
		assertArrayEquals(new boolean[]{false, false, true},
				ToolbarSpace.yielding(300, 97, 52, 52, true, 52));
		// Narrow, the chip gives way, Adjust never.
		assertArrayEquals(new boolean[]{true, false, true},
				ToolbarSpace.yielding(140, 97, 52, 52, true, 52));
		assertArrayEquals(new boolean[]{true, false, true},
				ToolbarSpace.yielding(0, 97, 52, 52, true, 52));
	}

	@Test
	public void aCompactPassChipCountsWithItsNameAndPadding() {
		// "blur.frag" 60 wide, the compact chip 48 and 20 of padding
		// short of its named form: 128 with the name.
		int chip = 48 + ToolbarSpace.grows(60, 0, 120, 20);
		assertEquals(128, chip);
		// The title needs 97, Run 52: in 260 the pass's chip and the
		// title leave Run no room, so Run goes; without the padding
		// counted it would stay (260 - 108 - 52 = 100 >= 97).
		assertEquals(1, ToolbarSpace.away(260 - chip, 97, 52));
		// A long name counts up to most; a named chip takes no padding.
		assertEquals(20, ToolbarSpace.grows(300, 100, 120, 0));
	}
}
