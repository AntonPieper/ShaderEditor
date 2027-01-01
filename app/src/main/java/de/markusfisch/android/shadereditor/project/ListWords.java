package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;

/**
 * The names the engine knows without a line (SPEC 3.2 and 3.2.1), for the
 * app and the site alike: what a device measures or tells, untouched, is
 * named by its source and what one row or texel of it is. A uniform vec4
 * NAME[n] lists it, a uniform sampler2D NAME holds its samples.
 */
public final class ListWords {
	public static final String TOUCHES = "touchEvents";
	/** The notifications that come and go, and the count of those rows. */
	public static final String NOTIFICATIONS = "notificationEvents";
	/** What the cameras measured with each picture. */
	public static final List<String> CAMERAS = List.of(
			"cameraBackExposures", "cameraFrontExposures");
	/** What goes into or out of the battery. */
	public static final String BATTERY = "batteryReadings";
	/** Which sensors there are; a host knows what each is to its device. */
	public static final List<String> SENSORS = List.of("accelerometerReadings",
			"gyroscopeReadings", "gyroscopeUncalibratedReadings", "magneticReadings",
			"magneticUncalibratedReadings", "lightReadings", "pressureReadings",
			"proximityReadings");
	/** All that a uniform vec4 NAME[n] lists. */
	public static final List<String> LISTS;
	/** The samplers whose uniform's name says what they read. */
	public static final List<String> SAMPLES = List.of(
			HostDirective.MICROPHONE, HostDirective.PLAYBACK,
			HostDirective.SOUND);

	static {
		var lists = new ArrayList<String>();
		lists.add(TOUCHES);
		lists.addAll(SENSORS);
		lists.add(NOTIFICATIONS);
		lists.addAll(CAMERAS);
		lists.add(BATTERY);
		LISTS = List.copyOf(lists);
	}

	/**
	 * The uniform that says how many rows or samples uniform has: of an
	 * engine's name its singular and Count, of an author's the name and Count.
	 */
	public static String countOf(String uniform) {
		// The engine's names are plurals.
		return (LISTS.contains(uniform) || SAMPLES.contains(uniform)
				? uniform.substring(0, uniform.length() - 1) : uniform) +
				"Count";
	}

	private ListWords() {
	}
}
