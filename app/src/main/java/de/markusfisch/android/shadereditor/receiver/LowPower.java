package de.markusfisch.android.shadereditor.receiver;

/**
 * Whether the wallpaper draws fewer pictures to save power.
 */
public final class LowPower {
	// Fewer look like a fault.
	private static final int FEWEST_FRAMES = 5;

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

	/**
	 * A third of the pictures a second else: reached, 0 for unknown, but at
	 * most limit, 0 for none, and hertz, the screen's. It shows each for as
	 * many of its frames, so 48 become 15 at 60 Hz and not 16.
	 */
	public static int third(int limit, float reached, float hertz) {
		// A screen may go below 60 Hz because so little is drawn on it.
		int most = limit > 0 ? limit : Math.round(Math.max(60, hertz));
		float third = Math.max(FEWEST_FRAMES,
				(reached > 0 ? Math.min(reached, most) : most) / 3);
		int each = Math.max(1, Math.round(hertz / third));
		return Math.min(most, Math.round(hertz / each));
	}
}
