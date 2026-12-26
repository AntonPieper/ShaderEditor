package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

// What a shader may ask Android for by name (SPEC 3.2.2): the allow rule
// refuses all else, whatever a stranger writes.
public class AndroidNameTest {
	@Test
	public void everyListedNameIsAsked() {
		for (String name : AndroidName.names()) {
			assertNull(name, AndroidName.refusal(name));
			assertNotNull(name, AndroidName.of(name));
		}
		assertEquals(3, AndroidName.of("audio.getStreamVolume(3)").argument());
		assertEquals("temperature", AndroidName.of(
				"android.intent.action.BATTERY_CHANGED temperature").key());
	}

	@Test
	public void whatNamesAPersonAPlaceAnotherAppOrTheDeviceIsRefused() {
		for (String name : new String[]{
				"clipboard.getPrimaryClip()", "clipboard.hasPrimaryClip()",
				"layout_inflater.getContext()", "account.getAccounts()",
				"location.isLocationEnabled()", "phone.getDeviceId()",
				"phone.getSimState()", "phone.getSimCarrierId()",
				"wifi.getWifiState()", "wallpaper.getWallpaperId(1)",
				"user.getUserCount()", "usagestats.isAppInactive(1)",
				"accessibility.isEnabled()", "batterymanager.getLongProperty(1)",
				"audio.setStreamVolume(3)", "audio.getMode()",
				"audio.getParameters()", "audio.getDevices(1)",
				"notification.getActiveNotifications()",
				"notification.areNotificationsEnabled()",
				"power.reboot(1)", "power.isIgnoringBatteryOptimizations(1)",
				"keyguard.isDeviceSecure()", "activity.isUserAMonkey()",
				"audio.getClass()", "audio.wait()"}) {
			assertKind(Said.Kind.ANDROID_NOT_ALLOWED, name);
		}
		for (String message : new String[]{
				"android.intent.action.PACKAGE_ADDED android.intent.extra.UID",
				"android.net.wifi.RSSI_CHANGED newRssi",
				"android.intent.action.BATTERY_CHANGED technology",
				"android.intent.action.BATTERY_CHANGED level2",
				"android.intent.action.HEADSET_PLUG name",
				"some.app.SECRET pin",
				"android.intent.action.TIMEZONE_CHANGED time-zone"}) {
			assertNotNull(message, AndroidName.refusal(message));
		}
		// A byte count of the battery, which tells its size.
		assertKind(Said.Kind.ANDROID_ARGUMENT,
				"batterymanager.getIntProperty(1)");
	}

	@Test
	public void overloadsAndWordsAreNotArguments() {
		assertKind(Said.Kind.ANDROID_ARGUMENT, "audio.getStreamVolume()");
		assertKind(Said.Kind.ANDROID_ARGUMENT, "audio.getStreamVolume(99)");
		assertKind(Said.Kind.ANDROID_ARGUMENT, "audio.getStreamVolume(-1)");
		assertKind(Said.Kind.ANDROID_NO_ARGUMENT, "audio.getRingerMode(3)");
		for (String name : new String[]{"audio.getStreamVolume(3,0)",
				"audio.getStreamVolume(three)", "audio.getStreamVolume(null)",
				"audio.getStreamVolume(\"3\")", "audio.getStreamVolume(99999)",
				"audio.getStreamVolume(3).toString()", "audio.getStreamVolume",
				"audio.getStreamVolume (3)", "audio . getStreamVolume(3)",
				"power.isPowerSaveMode()  ", " power.isPowerSaveMode()",
				"android.intent.action.BATTERY_CHANGED  level", "null", ""}) {
			assertKind(Said.Kind.ANDROID_NOT_A_NAME, name);
		}
	}

	@Test
	public void whatIsSaidBackIsShortAndOneLine() {
		var said = AndroidName.refusal("a.b\u0007\u202E\n" +
				new String(new char[100_000]).replace('\0', 'x'));
		assertEquals(Said.Kind.ANDROID_NOT_A_NAME, said.kind());
		String shown = (String) said.values().get(0);
		assertEquals(61, shown.length());
		assertTrue(shown, shown.startsWith("a.b   x"));
	}

	private static void assertKind(Said.Kind kind, String name) {
		var said = AndroidName.refusal(name);
		assertNotNull(name, said);
		assertEquals(name, kind, said.kind());
		assertNull(name, AndroidName.of(name));
	}
}
