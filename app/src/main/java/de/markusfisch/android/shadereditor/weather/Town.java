package de.markusfisch.android.shadereditor.weather;

/**
 * A place somebody chose, region being where it lies in words. Only a tenth
 * of a degree is known of where it is, about 10 km.
 */
public record Town(String name, String region, double latitude,
		double longitude) {
	public Town {
		name = line(name);
		region = line(region);
		latitude = tenth(latitude);
		longitude = tenth(longitude);
	}

	private static String line(String text) {
		return text.replace('\n', ' ');
	}

	// Without the sign of a zero.
	private static double tenth(double degrees) {
		return Math.round(degrees * 10) / 10.0;
	}
}
