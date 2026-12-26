package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A number Android has a name for, which a shader may ask for (SPEC 3.2.2):
 * a getter of a system service, "audio.getStreamVolume(3)", or one number
 * out of a message only the system sends,
 * "android.intent.action.BATTERY_CHANGED level".
 *
 * <p>This is the allow rule, and all of it: a shader is a stranger's text,
 * and nothing that is not listed here is ever asked of Android. Nothing
 * listed names a person, an account, a place, another app or the device, no
 * argument is text, and none changes anything. A new name is one line here
 * and, for a getter, one in AndroidValues. SPEC 3.2.2 says why it is a list
 * and no rule over the SDK.
 *
 * @param text     as the line wrote it
 * @param getter   "service.method", null for a message
 * @param argument the number in the brackets, 0 without
 * @param action   the message's action, null for a getter
 * @param key      what of the message, null for a getter
 */
public record AndroidName(String text, String getter, int argument,
		String action, String key) {
	/** As much of a refused name is said back. */
	private static final int SAID = 60;

	// The streams Android has, by AudioManager's numbers.
	private static final int[] STREAMS = {0, 1, 2, 3, 4, 5, 8, 10};

	// What may be asked of a system service, with the numbers its one
	// argument takes; null for none.
	private static final Map<String, int[]> GETTERS = new LinkedHashMap<>();
	// The messages, and what of each.
	private static final Map<String, List<String>> MESSAGES =
			new LinkedHashMap<>();

	static {
		GETTERS.put("audio.getStreamVolume", STREAMS);
		GETTERS.put("audio.getStreamMaxVolume", STREAMS);
		GETTERS.put("audio.getStreamMinVolume", STREAMS);
		GETTERS.put("audio.isStreamMute", STREAMS);
		GETTERS.put("audio.getRingerMode", null);
		GETTERS.put("audio.isMusicActive", null);
		GETTERS.put("audio.isWiredHeadsetOn", null);
		// CURRENT_NOW, CURRENT_AVERAGE, CAPACITY, STATUS. Not the
		// charge and energy counters, which tell the battery's size, nor
		// what the SDK hides: 7 its making, 8 its first day, 11 its
		// serial number.
		GETTERS.put("batterymanager.getIntProperty", new int[]{2, 3, 4, 6});
		GETTERS.put("batterymanager.isCharging", null);
		GETTERS.put("keyguard.isKeyguardLocked", null);
		GETTERS.put("notification.getCurrentInterruptionFilter", null);
		GETTERS.put("power.getCurrentThermalStatus", null);
		GETTERS.put("power.isDeviceIdleMode", null);
		GETTERS.put("power.isInteractive", null);
		GETTERS.put("power.isPowerSaveMode", null);
		GETTERS.put("uimode.getCurrentModeType", null);
		GETTERS.put("uimode.getNightMode", null);

		MESSAGES.put("android.intent.action.BATTERY_CHANGED", List.of(
				"level", "scale", "status", "plugged", "health",
				"temperature", "voltage", "present"));
		MESSAGES.put("android.intent.action.HEADSET_PLUG",
				List.of("state", "microphone"));
		MESSAGES.put("android.media.RINGER_MODE_CHANGED",
				List.of("android.media.EXTRA_RINGER_MODE"));
		MESSAGES.put("android.intent.action.DOCK_EVENT",
				List.of("android.intent.extra.DOCK_STATE"));
	}

	// A number has one spelling, so that a name is asked once: not 03, -0.
	private static final Pattern GETTER = Pattern.compile(
			"([a-z_]+\\.[A-Za-z]+)\\((0|-?[1-9][0-9]{0,3})?\\)");
	private static final Pattern MESSAGE = Pattern.compile(
			"([A-Za-z0-9_.]+) ([A-Za-z0-9_.]+)");

	/** Null where text may not be asked for; refusal() says why. */
	public static AndroidName of(String text) {
		if (refusal(text) != null) {
			return null;
		}
		Matcher get = GETTER.matcher(text);
		if (get.matches()) {
			return new AndroidName(text, get.group(1), get.group(2) == null
					? 0 : Integer.parseInt(get.group(2)), null, null);
		}
		Matcher told = MESSAGE.matcher(text);
		return told.matches() ? new AndroidName(text, null, 0, told.group(1),
				told.group(2)) : null;
	}

	/** Why text may not be asked for, null where it may. */
	public static Said refusal(String text) {
		Matcher get = GETTER.matcher(text);
		if (get.matches()) {
			String name = get.group(1);
			if (!GETTERS.containsKey(name)) {
				return Said.of(Said.Kind.ANDROID_NOT_ALLOWED, shown(text));
			}
			int[] takes = GETTERS.get(name);
			String given = get.group(2);
			if (takes == null) {
				return given == null ? null : Said.of(
						Said.Kind.ANDROID_NO_ARGUMENT, name);
			}
			if (given != null) {
				int number = Integer.parseInt(given);
				for (int taken : takes) {
					if (taken == number) {
						return null;
					}
				}
			}
			return Said.of(Said.Kind.ANDROID_ARGUMENT, name, numbers(takes));
		}
		Matcher told = MESSAGE.matcher(text);
		if (told.matches()) {
			List<String> keys = MESSAGES.get(told.group(1));
			return keys != null && keys.contains(told.group(2)) ? null
					: Said.of(Said.Kind.ANDROID_NOT_ALLOWED, shown(text));
		}
		return Said.of(Said.Kind.ANDROID_NOT_A_NAME, shown(text));
	}

	/** Every name, as a line writes it; for completion and tests. */
	public static List<String> names() {
		List<String> names = new ArrayList<>();
		for (var getter : GETTERS.entrySet()) {
			// The volume of music is what one asks for.
			names.add(getter.getKey() + "(" + (getter.getValue() == null ? ""
					: getter.getValue() == STREAMS ? "3" : "4") + ")");
		}
		for (var message : MESSAGES.entrySet()) {
			for (String key : message.getValue()) {
				names.add(message.getKey() + " " + key);
			}
		}
		return names;
	}

	/** The getters, "service.method". */
	public static List<String> getters() {
		return new ArrayList<>(GETTERS.keySet());
	}

	private static String numbers(int[] takes) {
		return Arrays.toString(takes).replace("[", "").replace("]", "");
	}

	// What a stranger wrote, short and without control characters.
	private static String shown(String text) {
		StringBuilder shown = new StringBuilder();
		int length = text.length();
		for (int i = 0; i < length && shown.length() < SAID; ++i) {
			char c = text.charAt(i);
			int type = Character.getType(c);
			shown.append(Character.isISOControl(c) ||
					type == Character.FORMAT ||
					type == Character.LINE_SEPARATOR ||
					type == Character.PARAGRAPH_SEPARATOR ? ' ' : c);
		}
		if (length > SAID) {
			shown.append('…');
		}
		return shown.toString();
	}
}
