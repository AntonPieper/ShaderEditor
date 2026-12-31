package de.markusfisch.android.shadereditor.weather;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.opengl.Weather;
import de.markusfisch.android.shadereditor.project.Json;

/** An answer of Open-Meteo: a day in steps of 15 minutes. */
final class Forecast {
	static final long STEP_MS = 15 * 60 * 1000L;
	/** What is asked for; nine count as one call. */
	static final String FIELDS = "temperature_2m,rain,showers,snowfall," +
			"weather_code,cloud_cover,visibility,wind_speed_10m," +
			"wind_direction_10m";

	/** A day, and the step it ends with. */
	static final int STEPS = 97;

	// Rain and snow are the sums of a step, snow in cm, of which 0.7 are a
	// millimetre of water.
	private static final float STEPS_AN_HOUR = 4f;
	private static final float CM_A_MM = .7f;
	// The WMO's codes of a thunderstorm.
	private static final float THUNDER = 95f;

	private final float[] temperature;
	private final float[] rain;
	private final float[] snow;
	private final float[] clouds;
	private final float[] east;
	private final float[] north;
	private final float[] visibility;
	private final float[] codes;

	private Forecast(Map<?, ?> steps) throws IOException {
		int count = list(steps, "temperature_2m").size();
		if (count == 0) {
			throw new IOException("a forecast of nothing");
		}
		temperature = values(steps, "temperature_2m", count, 15f);
		rain = values(steps, "rain", count, 0f);
		float[] showers = values(steps, "showers", count, 0f);
		snow = values(steps, "snowfall", count, 0f);
		codes = values(steps, "weather_code", count, 0f);
		clouds = values(steps, "cloud_cover", count, 0f);
		visibility = values(steps, "visibility", count, 100000f);
		east = values(steps, "wind_speed_10m", count, 0f);
		north = new float[count];
		float[] from = values(steps, "wind_direction_10m", count, 0f);
		for (int i = 0; i < count; ++i) {
			rain[i] = (rain[i] + showers[i]) * STEPS_AN_HOUR;
			snow[i] = snow[i] / CM_A_MM * STEPS_AN_HOUR;
			clouds[i] /= 100f;
			// It says where the wind comes from, clockwise from north.
			double angle = Math.toRadians(from[i]);
			float speed = east[i];
			east[i] = (float) (-speed * Math.sin(angle));
			north[i] = (float) (-speed * Math.cos(angle));
		}
	}

	static Forecast of(String text) throws IOException {
		try {
			if (Json.parse(text) instanceof Map<?, ?> root &&
					root.get("minutely_15") instanceof Map<?, ?> steps) {
				return new Forecast(steps);
			}
		} catch (Json.Malformed e) {
			throw new IOException(e);
		}
		throw new IOException("no forecast");
	}

	/** Whether it has all that was asked for, so that it holds a day. */
	boolean isWhole() {
		return temperature.length >= STEPS;
	}

	/** At ms after the first step, or null where it does not reach. */
	Weather.Now at(long ms, float age) {
		int step = (int) (ms / STEP_MS);
		if (step >= temperature.length) {
			return null;
		}
		int next = Math.min(step + 1, temperature.length - 1);
		float part = ms % STEP_MS / (float) STEP_MS;
		return new Weather.Now(age,
				between(temperature, step, next, part),
				between(rain, step, next, part),
				between(snow, step, next, part),
				between(clouds, step, next, part),
				between(east, step, next, part),
				between(north, step, next, part),
				between(visibility, step, next, part),
				codes[part < .5f ? step : next] >= THUNDER);
	}

	private static float between(float[] values, int step, int next,
			float part) {
		return values[step] + (values[next] - values[step]) * part;
	}

	private static List<?> list(Map<?, ?> steps, String name)
			throws IOException {
		if (steps.get(name) instanceof List<?> list) {
			return list;
		}
		throw new IOException("no " + name);
	}

	// A gap goes on with what was before it.
	private static float[] values(Map<?, ?> steps, String name, int count,
			float unknown) throws IOException {
		List<?> list = list(steps, name);
		float[] values = new float[count];
		float last = unknown;
		for (int i = 0; i < count; ++i) {
			if (i < list.size() && list.get(i) instanceof Double value &&
					!Float.isInfinite(value.floatValue())) {
				last = value.floatValue();
			}
			values[i] = last;
		}
		return values;
	}
}
