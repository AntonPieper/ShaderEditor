package de.markusfisch.android.shadereditor.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.community.TestServer;

public class OpenMeteoTest {
	private static final String PATH = "/v1/forecast?latitude=-18.1" +
			"&longitude=180.0&minutely_15=temperature_2m,rain,showers," +
			"snowfall,weather_code,cloud_cover,visibility,wind_speed_10m," +
			"wind_direction_10m&wind_speed_unit=ms&forecast_minutely_15=97";
	private static final Town TOWN = new Town("Secret Bay", "Fiji",
			-18.14159, 179.98765);

	private final TestServer server = new TestServer();
	private final Locale before = Locale.getDefault();
	private String address = "https://api.open-meteo.com";
	private final OpenMeteo service = new OpenMeteo(() -> address,
			server::site);

	public OpenMeteoTest() throws IOException {
	}

	@After
	public void close() {
		Locale.setDefault(before);
		server.close();
	}

	@Test
	public void aRequestSaysTheRoundedPlaceAndNothingElse() throws IOException {
		Locale.setDefault(new Locale("ar", "EG"));
		server.on("/api.open-meteo.com" + PATH, "body");
		assertEquals("body", service.forecast(TOWN));
		var seen = server.seen();
		assertEquals(1, seen.size());
		assertEquals("Mozilla/5.0",
				seen.get(0).headers().getFirst("User-Agent"));
		assertFalse(seen.toString().contains("Secret"));
		assertFalse(seen.toString().toLowerCase(Locale.ROOT)
				.contains("shader"));
	}

	// Also with a server of one's own, whose program knows no towns.
	@Test
	public void aTownIsLookedUpAndNothingElseIsSaid() throws IOException {
		address = "https://weather.example";
		server.on("/geocoding-api.open-meteo.com/v1/search?" +
				"name=S%C3%A3o+P%26&count=10&language=de&format=json",
				"{\"results\":[{\"name\":\"S\u00e3o Paulo\"," +
						"\"latitude\":-23.5475,\"longitude\":-46.63611," +
						"\"country\":\"Brasilien\",\"admin1\":\"SP\"}," +
						"{\"name\":\"X\",\"latitude\":1.0,\"longitude\":2," +
						"\"country\":\"Y\"}," +
						"{\"name\":\"Z\",\"latitude\":1,\"longitude\":2}," +
						"{\"name\":\"nowhere\"},7]}");
		assertEquals(List.of(
				new Town("S\u00e3o Paulo", "SP, Brasilien", -23.5, -46.6),
				new Town("X", "Y", 1, 2), new Town("Z", "", 1, 2)),
				service.towns("S\u00e3o P&", "de"));
		assertEquals("Mozilla/5.0", server.seen().get(0).headers()
				.getFirst("User-Agent"));
	}

	@Test
	public void noTownIsAnEmptyListAndNoAnswerAFailure() throws IOException {
		String path = "/geocoding-api.open-meteo.com/v1/search?" +
				"name=qqq&count=10&language=en&format=json";
		server.on(path, "{\"generationtime_ms\":0.5}");
		assertEquals(List.of(), service.towns("qqq", "en"));
		for (String wrong : new String[]{"{\"error\":true}", "<html>", "[]"}) {
			server.on(path, wrong);
			assertThrows(wrong, IOException.class,
					() -> service.towns("qqq", "en"));
		}
	}

	@Test
	public void anotherServerIsAskedBelowItsAddress() throws IOException {
		address = "https://weather.example/open-meteo";
		server.on("/weather.example/open-meteo" + PATH, "mine");
		assertEquals("mine", service.forecast(TOWN));
	}

	@Test
	public void anAnswerOtherThan200IsAFailure() {
		server.on("/api.open-meteo.com" + PATH,
				e -> TestServer.reply(e, 429, "{\"error\":true}".getBytes()));
		assertThrows(IOException.class, () -> service.forecast(TOWN));
	}

	@Test
	public void anAddressThatIsNotHttpsIsNotAsked() {
		for (String wrong : new String[]{"", "http://weather.example",
				"weather.example"}) {
			address = wrong;
			assertThrows(IOException.class, () -> service.forecast(TOWN));
		}
		assertEquals(0, server.seen().size());
	}

	// Two of the ten that Open-Meteo gave for it on 1 Jan. 2027.
	@Test
	public void twoOfOneNameInOneRegionAreToldApart() throws IOException {
		String one = "{\"name\":\"Neustadt\",\"country\":\"Deutschland\"," +
				"\"admin1\":\"Niedersachsen\",";
		server.on("/geocoding-api.open-meteo.com/v1/search?" +
				"name=Neustadt&count=10&language=de&format=json",
				"{\"results\":[" + one + "\"admin3\":\"Landkreis Wesermarsch\"," +
				"\"latitude\":53.3465,\"longitude\":8.35784}," + one +
				"\"admin3\":\"Landkreis Diepholz\"," +
				"\"latitude\":52.56185,\"longitude\":8.59406}]}");
		var towns = service.towns("Neustadt", "de");
		assertEquals("Landkreis Wesermarsch, Niedersachsen, Deutschland",
				towns.get(0).region());
		assertEquals("Landkreis Diepholz, Niedersachsen, Deutschland",
				towns.get(1).region());
	}
}
