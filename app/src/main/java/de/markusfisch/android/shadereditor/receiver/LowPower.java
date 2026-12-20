package de.markusfisch.android.shadereditor.receiver;

/**
 * Whether the wallpaper stands still to save power.
 */
public final class LowPower {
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
}
