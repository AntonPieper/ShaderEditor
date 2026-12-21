package de.markusfisch.android.shadereditor.navigation;

import java.util.HashMap;
import java.util.Map;

/**
 * What the screen read of each place, by its key, for as long as the
 * screen's model lives: a screen made again after a turn reads none of
 * it again, a new screen reads it once more. Main thread.
 */
public final class Places {
	private final Map<String, PlaceReading> readings = new HashMap<>();
	/** The session of the examples whose pictures were filled, or null. */
	public String examplesFilled;

	/** What is read of the place with key, made when there is none. */
	public PlaceReading of(String key) {
		PlaceReading reading = readings.get(key);
		if (reading == null) {
			reading = new PlaceReading();
			readings.put(key, reading);
		}
		return reading;
	}
}
