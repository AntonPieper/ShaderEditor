package de.markusfisch.android.shadereditor.preference;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Map;

public class PreferencesTest {
	// Where the shaders are files, the new editor is used whatever the
	// switch stored, as on a device that turned it off before; elsewhere
	// the switch decides, and is off until it is turned on.
	@Test
	public void projectModeUsesTheNewEditorWhateverIsStored() {
		Map<String, Boolean> off = Map.of(Preferences.NEW_EDITOR, false);
		Map<String, Boolean> on = Map.of(Preferences.NEW_EDITOR, true);
		assertTrue(Preferences.newEditor(true, stored(off)));
		assertTrue(Preferences.newEditor(true, stored(on)));
		assertTrue(Preferences.newEditor(true, stored(Map.of())));
		assertFalse(Preferences.newEditor(false, stored(off)));
		assertTrue(Preferences.newEditor(false, stored(on)));
		assertFalse(Preferences.newEditor(false, stored(Map.of())));
	}

	// A start moves the database into the library until the switch
	// is turned off, as every start did before there was one.
	@Test
	public void theDatabaseIsMovedUntilTurnedOff() {
		assertTrue(Preferences.movesDatabase(stored(Map.of())));
		assertTrue(Preferences.movesDatabase(stored(
				Map.of(Preferences.MOVE_DATABASE, true))));
		assertFalse(Preferences.movesDatabase(stored(
				Map.of(Preferences.MOVE_DATABASE, false))));
	}

	// Stored values that only getBoolean reads.
	private static SharedPreferences stored(Map<String, Boolean> values) {
		return (SharedPreferences) Proxy.newProxyInstance(
				SharedPreferences.class.getClassLoader(),
				new Class<?>[]{SharedPreferences.class},
				(proxy, method, args) -> {
					if (!method.getName().equals("getBoolean")) {
						throw new UnsupportedOperationException(
								method.getName());
					}
					Boolean value = values.get((String) args[0]);
					return value != null ? value : args[1];
				});
	}
}
