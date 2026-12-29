package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;

/**
 * The names the engine knows without a line (SPEC 3.2 and 3.2.1), for the
 * app and the site alike: what a device measures or tells, untouched, is
 * raw and a word. A uniform vec4 NAME[n] lists it, a uniform sampler2D NAME
 * holds its samples.
 */
public final class ListWords {
	public static final String TOUCHES = "rawTouches";
	/** Which sensors there are; a host knows what each is to its device. */
	public static final List<String> SENSORS = List.of("rawAccelerometer",
			"rawGyroscope", "rawMagnetic", "rawLight", "rawPressure",
			"rawProximity");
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
		LISTS = List.copyOf(lists);
	}

	private ListWords() {
	}
}
