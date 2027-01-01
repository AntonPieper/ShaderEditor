package de.markusfisch.android.shadereditor.receiver;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LowPowerTest {
	@Test
	public void table() {
		// setting, batteryLow, charger, batterySaver -> saves
		Object[][] rows = {
				{false, false, false, false, false},
				{false, true, false, false, false},
				{false, false, false, true, false},
				{false, true, false, true, false},
				{true, false, false, false, false},
				{true, true, false, false, true},
				{true, true, true, false, false},
				{true, false, false, true, true},
				{true, false, true, true, true},
				{true, true, true, true, true},
		};
		for (Object[] r : rows) {
			assertEquals(java.util.Arrays.toString(r), r[4],
					LowPower.applies((boolean) r[0], (boolean) r[1],
							(boolean) r[2], (boolean) r[3]));
		}
	}

	@Test
	public void aThirdThatTheScreenShowsEvenly() {
		// limit, reached, the screen's Hz -> pictures a second
		float[][] rows = {
				{0, 60, 60, 20}, {0, 0, 120, 40}, {30, 0, 60, 10},
				{0, 58.7f, 60, 20}, {0, 120, 120, 40},
				{0, 90, 90, 30}, {0, 119.9f, 59.95f, 20},
				// 16 would be shown for 4, 4, 4 and 3 frames.
				{0, 48, 60, 15}, {0, 52, 60, 20}, {0, 30, 60, 10},
				{30, 60, 60, 10}, {24, 60, 60, 8}, {30, 30, 120, 10},
				{0, 15, 60, 5}, {0, 7, 60, 5}, {0, 2, 60, 5},
				{7, 60, 60, 5}, {5, 60, 60, 5}, {1, 60, 60, 1},
				{0, 60, 48, 24}, {0, 60, 30, 15}, {0, 60, 10, 10},
				{0, 144, 144, 48}, {0, 15, 144, 5},
		};
		for (float[] r : rows) {
			assertEquals(java.util.Arrays.toString(r), r[3],
					LowPower.third((int) r[0], r[1], r[2]), 0);
		}
	}
}
