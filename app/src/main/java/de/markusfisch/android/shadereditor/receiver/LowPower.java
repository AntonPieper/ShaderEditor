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
	 * Pictures a second of one that else reaches some, held to limit, 0 for
	 * none, on a screen of hertz: a third, each shown for as many of the
	 * screen's frames, so 48 become 15 at 60 Hz and not 16.
	 */
	public static int third(int limit, float reached, float hertz) {
		// A screen may go below 60 Hz because so little is drawn on it.
		int most = limit > 0 ? limit : Math.round(Math.max(60, hertz));
		float third = Math.max(FEWEST_FRAMES, Math.min(reached, most) / 3);
		int each = Math.max(1, Math.round(hertz / third));
		return Math.min(most, Math.round(hertz / each));
	}
}
