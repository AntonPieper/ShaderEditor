package de.markusfisch.android.shadereditor.preference;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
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

	// The drawer shows pictures until a list is chosen, which is kept.
	@Test
	public void theDrawersLookIsKept() {
		Map<String, Boolean> kept = new HashMap<>();
		assertTrue(Preferences.drawerPictures(stored(kept)));
		Preferences.setDrawerPictures(stored(kept), false);
		assertFalse(Preferences.drawerPictures(stored(kept)));
		Preferences.setDrawerPictures(stored(kept), true);
		assertTrue(Preferences.drawerPictures(stored(kept)));
	}

	// Stored values that only getBoolean reads and putBoolean changes.
	private static SharedPreferences stored(Map<String, Boolean> values) {
		return (SharedPreferences) Proxy.newProxyInstance(
				SharedPreferences.class.getClassLoader(),
				new Class<?>[]{SharedPreferences.class},
				(proxy, method, args) -> {
					if (method.getName().equals("edit")) {
						return editor(values);
					}
					if (!method.getName().equals("getBoolean")) {
						throw new UnsupportedOperationException(
								method.getName());
					}
					Boolean value = values.get((String) args[0]);
					return value != null ? value : args[1];
				});
	}

	// What is put is there once it is applied, not before.
	private static SharedPreferences.Editor editor(
			Map<String, Boolean> values) {
		Map<String, Boolean> put = new HashMap<>();
		return (SharedPreferences.Editor) Proxy.newProxyInstance(
				SharedPreferences.class.getClassLoader(),
				new Class<?>[]{SharedPreferences.Editor.class},
				(proxy, method, args) -> {
					switch (method.getName()) {
						case "putBoolean" ->
								put.put((String) args[0], (Boolean) args[1]);
						case "apply" -> {
							values.putAll(put);
							return null;
						}
						default -> throw new UnsupportedOperationException(
								method.getName());
					}
					return proxy;
				});
	}
}
