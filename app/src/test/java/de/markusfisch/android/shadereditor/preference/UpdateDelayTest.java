package de.markusfisch.android.shadereditor.preference;

import static org.junit.Assert.assertEquals;

import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class UpdateDelayTest {
	@Test
	public void aNewInstallWaits400Millis() {
		Preferences preferences = start();
		assertEquals(400, preferences.getUpdateDelay());
		assertEquals("400", stored().getString(Preferences.RUN, null));
		assertEquals("400",
				stored().getString(Preferences.UPDATE_DELAY, null));
	}

	// The 1000 that the first start wrote by itself, of both settings.
	@Test
	public void theOldDefaultGivesWay() {
		before("1000", "1000");
		assertEquals(400, start().getUpdateDelay());
		assertEquals("400",
				stored().getString(Preferences.UPDATE_DELAY, null));
		assertEquals(false, stored().contains("update_delay") ||
				stored().contains("run"));
	}

	@Test
	public void aChosenDelayStays() {
		before("2000", "5000");
		assertEquals(5000, start().getUpdateDelay());
		assertEquals("2000",
				stored().getString(Preferences.UPDATE_DELAY, null));
	}

	@Test
	public void the1000ChosenSinceStays() {
		before("1000", "1000");
		start();
		stored().edit().putString(Preferences.RUN, "1000").commit();
		assertEquals(1000, start().getUpdateDelay());
	}

	// As an install of before left it: set up once, under the old keys.
	private static void before(String updateDelay, String run) {
		stored().edit()
				.putString("update_delay", updateDelay)
				.putString("run", run)
				.commit();
		RuntimeEnvironment.getApplication()
				.getSharedPreferences(
						PreferenceManager.KEY_HAS_SET_DEFAULT_VALUES, 0)
				.edit()
				.putBoolean(PreferenceManager.KEY_HAS_SET_DEFAULT_VALUES, true)
				.commit();
	}

	private static Preferences start() {
		var preferences = new Preferences();
		preferences.init(RuntimeEnvironment.getApplication());
		return preferences;
	}

	private static SharedPreferences stored() {
		return PreferenceManager.getDefaultSharedPreferences(
				RuntimeEnvironment.getApplication());
	}
}
