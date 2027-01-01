package de.markusfisch.android.shadereditor.receiver;

/**
 * Whether the wallpaper draws fewer pictures to save power.
 */
public final class LowPower {
	// What moves still moves, and screens of 60 and 120 Hz show each picture
	// equally long.
	private static final int MOST_FRAMES = 20;

	private LowPower() {
	}

	/**
	 * A low battery counts only while no charger is connected; Battery
	 * Saver is the user's own word and counts as it is (Android ends it
	 * when the phone charges).
	 */
	public static boolean applies(
			boolean setting,
			boolean batteryLow,
			boolean charger,
			boolean batterySaver) {
		return setting && ((batteryLow && !charger) || batterySaver);
	}

	/** Pictures a second at most of a host that allows most, 0 for any. */
	public static int mostFrames(boolean saves, int most) {
		return !saves ? most
				: most > 0 ? Math.min(most, MOST_FRAMES) : MOST_FRAMES;
	}
}
