package de.markusfisch.android.shadereditor.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;

public class ForecastTest {
	private static final long STEP = Forecast.STEP_MS;

	@Test
	public void sumsOfAStepBecomeMillimetresOfWaterAnHour() throws IOException {
		var now = Forecast.of(new Answers(2).all("rain", "0.5")
				.all("showers", "0.25").all("snowfall", "0.35")
				.all("cloud_cover", "40").toString()).at(0, 7f);
		assertEquals(7f, now.age(), 0f);
		assertEquals(3f, now.rain(), 1e-5f);
		// 0.35 cm in a quarter of an hour are 0.5 mm of water.
		assertEquals(2f, now.snow(), 1e-5f);
		assertEquals(.4f, now.cloudCover(), 1e-5f);
	}

	@Test
	public void windIsTurnedToWhereItBlows() throws IOException {
		var steps = Forecast.of(new Answers(4).all("wind_speed_10m", "10")
				.with("wind_direction_10m", "0,90,180,270").toString());
		float[][] to = {{0, -10}, {-10, 0}, {0, 10}, {10, 0}};
		for (int i = 0; i < to.length; ++i) {
			var now = steps.at(i * STEP, 0);
			assertEquals(to[i][0], now.windEast(), 1e-4f);
			assertEquals(to[i][1], now.windNorth(), 1e-4f);
		}
	}

	// From 350 to 10 degrees it turns by north, not once round.
	@Test
	public void windTurnsTheShortWay() throws IOException {
		var now = Forecast.of(new Answers(2).all("wind_speed_10m", "10")
				.with("wind_direction_10m", "350,10").toString())
				.at(STEP / 2, 0);
		assertEquals(0, now.windEast(), 1e-4f);
		assertEquals(-9.85f, now.windNorth(), .01f);
	}

	@Test
	public void valuesGlideAndAThunderstormDoesNot() throws IOException {
		var steps = Forecast.of(new Answers(2)
				.with("temperature_2m", "-10,10")
				.with("weather_code", "3,95").toString());
		assertEquals(-5f, steps.at(STEP / 4, 0).temperature(), 1e-4f);
		assertFalse(steps.at(STEP / 4, 0).thunder());
		assertTrue(steps.at(STEP * 3 / 4, 0).thunder());
		// The last step holds until its end.
		assertEquals(10f, steps.at(2 * STEP - 1, 0).temperature(), 0f);
		assertNull(steps.at(2 * STEP, 0));
	}

	@Test
	public void aGapGoesOnWithWhatWasBefore() throws IOException {
		var steps = Forecast.of(new Answers(4)
				.with("temperature_2m", "null,4,null,1e999")
				.with("visibility", "null,null").toString());
		assertEquals(15f, steps.at(0, 0).temperature(), 0f);
		assertEquals(4f, steps.at(3 * STEP, 0).temperature(), 0f);
		assertEquals(100000f, steps.at(3 * STEP, 0).visibility(), 0f);
	}

	@Test
	public void whatIsNoForecastIsRefused() {
		for (String text : new String[]{"", "<html>", "[]", "{}",
				"{\"error\":true,\"reason\":\"no\"}", "{\"minutely_15\":[]}",
				new Answers(0).toString(),
				new Answers(3).without("rain").toString(),
				new Answers(3).toString().substring(0, 90)}) {
			assertThrows(text, IOException.class, () -> Forecast.of(text));
		}
	}
}
