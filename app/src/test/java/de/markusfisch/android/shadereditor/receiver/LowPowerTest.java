package de.markusfisch.android.shadereditor.receiver;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LowPowerTest {
	@Test
	public void table() {
		// setting, batteryLow, charger, batterySaver -> stands still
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
}
