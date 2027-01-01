package de.markusfisch.android.shadereditor.weather;

/**
 * A place somebody chose, region being where it lies in words, or the
 * phone's, which has no name. Only a tenth of a degree is known of where it
 * is, about 10 km.
 */
public record Town(String name, String region, double latitude,
		double longitude) {
	/** Wherever the phone is, as long as nobody knows where that is. */
	public static final Town PHONE = phone(Double.NaN, Double.NaN);

	public Town {
		name = line(name);
		region = line(region);
		latitude = tenth(latitude);
		longitude = tenth(longitude);
	}

	static Town phone(double latitude, double longitude) {
		return new Town("", "", latitude, longitude);
	}

	public boolean isPhone() {
		return name.isEmpty();
	}

	boolean isKnown() {
		return !Double.isNaN(latitude);
	}

	private static String line(String text) {
		return text.replace('\n', ' ');
	}

	// Without the sign of a zero.
	private static double tenth(double degrees) {
		return Double.isNaN(degrees) ? degrees : Math.round(degrees * 10) / 10.0;
	}
}
