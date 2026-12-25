package de.markusfisch.android.shadereditor.preference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

// What older versions stored, read by project mode, which debug builds are.
@RunWith(RobolectricTestRunner.class)
public class OldSettingsTest {
	private static final String OLD_DELAY = "update_delay";
	private static final String OLD_RUN = "run";

	private Context context;
	private SharedPreferences stored;

	@Before
	public void setUp() {
		context = RuntimeEnvironment.getApplication();
		stored = PreferenceManager.getDefaultSharedPreferences(context);
		stored.edit().clear().commit();
	}

	@Test
	public void aNewInstallRunsAfter400Millis() {
		// The defaults of the settings screen are not written yet either.
		context.getSharedPreferences(
						PreferenceManager.KEY_HAS_SET_DEFAULT_VALUES, 0)
				.edit().clear().commit();
		assertRuns(read(), "400", 400);
		assertEquals("400",
				stored.getString(Preferences.UPDATE_DELAY, null));
	}

	@Test
	public void runningOnChangeKeepsEachChosenDelay() {
		for (String delay : new String[]{
				"500", "1500", "2000", "3000", "5000"}) {
			for (String mode : new String[]{"1", null}) {
				stored.edit().clear()
						.putString(Preferences.RUN_MODE, mode)
						.putString(OLD_DELAY, delay)
						.commit();
				assertRuns(read(), delay, Integer.parseInt(delay));
			}
		}
	}

	// The 1000 that the first start wrote by itself, of either setting.
	@Test
	public void theOldDefaultGivesWay() {
		stored.edit().putString(OLD_DELAY, "1000").commit();
		assertRuns(read(), "400", 400);
		stored.edit().clear()
				.putString(OLD_DELAY, "2000")
				.putString(OLD_RUN, "1000")
				.commit();
		assertRuns(read(), "400", 400);
		assertTrue(!stored.contains(OLD_DELAY) && !stored.contains(OLD_RUN));
	}

	@Test
	public void aRunChosenBeforeStays() {
		stored.edit()
				.putString(OLD_DELAY, "1000")
				.putString(OLD_RUN, "5000")
				.commit();
		assertRuns(read(), "5000", 5000);
	}

	@Test
	public void the1000ChosenSinceStays() {
		stored.edit().putString(Preferences.RUN, "1000").commit();
		assertRuns(read(), "1000", 1000);
	}

	// Manually, in an extra activity and as a new task.
	@Test
	public void everyOtherModeRunsOnlyWithRun() {
		for (String mode : new String[]{"2", "3", "4"}) {
			stored.edit().clear()
					.putString(Preferences.RUN_MODE, mode)
					.putString(OLD_DELAY, "3000")
					.commit();
			Preferences preferences = read();
			assertEquals(Preferences.ONLY_WITH_RUN,
					stored.getString(Preferences.RUN, null));
			assertTrue(!preferences.doesRunOnChange() &&
					preferences.doesRunInBackground() &&
					!preferences.doesRunInNewTask());
		}
	}

	@Test
	public void whatWasChosenSinceStays() {
		stored.edit()
				.putString(Preferences.RUN_MODE, "2")
				.putString(Preferences.RUN, "500")
				.commit();

		assertRuns(read(), "500", 500);
	}

	@Test
	public void textsAreSharedWithTheirTabsWhateverWasSet() {
		for (boolean set : new boolean[]{false, true}) {
			stored.edit()
					.putBoolean(Preferences.EXPORT_TABS, set)
					.commit();
			assertTrue(read().exportTabs());
		}
	}

	@Test
	public void theTabKeyTypesATabWhateverWasSet() {
		for (boolean set : new boolean[]{false, true}) {
			stored.edit()
					.putBoolean(Preferences.USE_TAB_FOR_INDENT, set)
					.commit();
			assertTrue(read().useTabForIndent());
		}
	}

	// The release reads the old values again: they stay as they are.
	@Test
	public void itAlwaysSavesWhateverWasSet() {
		for (boolean set : new boolean[]{false, true}) {
			stored.edit()
					.putBoolean(Preferences.AUTO_SAVE, set)
					.putBoolean(Preferences.SAVE_ON_RUN, set)
					.commit();
			Preferences preferences = read();
			assertTrue(preferences.autoSave() &&
					preferences.doesSaveOnRun());
			assertEquals(set, stored.getBoolean(Preferences.AUTO_SAVE, !set));
			assertEquals(set,
					stored.getBoolean(Preferences.SAVE_ON_RUN, !set));
		}
	}

	// As at a start of the app.
	private Preferences read() {
		Preferences preferences = new Preferences();
		preferences.init(context);
		return preferences;
	}

	private void assertRuns(Preferences preferences, String run, int delay) {
		assertEquals(run, stored.getString(Preferences.RUN, null));
		assertTrue(preferences.doesRunOnChange() &&
				preferences.doesRunInBackground());
		assertEquals(delay, preferences.getUpdateDelay());
	}
}
