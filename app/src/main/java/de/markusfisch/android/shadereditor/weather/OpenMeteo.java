package de.markusfisch.android.shadereditor.weather;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.community.Address;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.project.Json;

/**
 * Asks Open-Meteo, or who runs its program elsewhere. A request says the
 * place and what is asked for, and nothing of the person, phone or app.
 * Towns are looked up at Open-Meteo in any case: its program knows none.
 */
final class OpenMeteo implements WeatherKeeper.Service {
	/** The address of the server; asked each time, as it is a setting. */
	interface Server {
		String address();
	}

	/** Who opens the connections to a server. */
	interface Door {
		Site to(URI root);
	}

	private static final URI TOWNS = URI.create(
			"https://geocoding-api.open-meteo.com/");
	private static final int MOST_TOWNS = 10;
	// Of a day about 6 KB, of ten towns 4.
	private static final int LIMIT = 256 << 10;

	private final Server server;
	private final Door door;

	OpenMeteo(Server server, Door door) {
		this.server = server;
		this.door = door;
	}

	@Override
	public String forecast(Town town) throws IOException {
		URI root = Address.root(server.address());
		if (root == null) {
			throw new IOException("not an https address");
		}
		return new String(door.to(root).answer(root.resolve(
				"v1/forecast?latitude=" + town.latitude() +
				"&longitude=" + town.longitude() +
				"&minutely_15=" + Forecast.FIELDS +
				"&wind_speed_unit=ms&forecast_minutely_15=" + Forecast.STEPS), LIMIT),
				StandardCharsets.UTF_8);
	}

	@Override
	public List<Town> towns(String name, String language) throws IOException {
		return towns(new String(door.to(TOWNS).answer(TOWNS.resolve(
				"v1/search?name=" + URLEncoder.encode(name, "UTF-8") +
				"&count=" + MOST_TOWNS + "&language=" + language +
				"&format=json"), LIMIT), StandardCharsets.UTF_8));
	}

	// Without results where no town is called so.
	private static List<Town> towns(String text) throws IOException {
		try {
			if (!(Json.parse(text) instanceof Map<?, ?> root) ||
					root.containsKey("error")) {
				throw new IOException("no list of towns");
			}
			var towns = new ArrayList<Town>();
			if (root.get("results") instanceof List<?> results) {
				for (Object result : results) {
					if (result instanceof Map<?, ?> town &&
							town.get("name") instanceof String name &&
							town.get("latitude") instanceof Double latitude &&
							town.get("longitude") instanceof Double longitude) {
						String region = region(town);
						towns.add(new Town(name, isAlone(results, name, region)
								? region : finer(town, region), latitude,
								longitude));
					}
				}
			}
			return towns;
		} catch (Json.Malformed e) {
			throw new IOException(e);
		}
	}

	private static boolean isAlone(List<?> results, String name,
			String region) {
		int called = 0;
		for (Object result : results) {
			if (result instanceof Map<?, ?> town &&
					name.equals(town.get("name")) &&
					region.equals(region(town))) {
				++called;
			}
		}
		return called < 2;
	}

	// Of two of one name in one region: the district too.
	private static String finer(Map<?, ?> town, String region) {
		Object district = town.get("admin3") instanceof String s
				? s : town.get("admin2");
		return district == null ? region : district + ", " + region;
	}

	private static String region(Map<?, ?> town) {
		String country = town.get("country") instanceof String s ? s : "";
		String part = town.get("admin1") instanceof String s ? s : "";
		return part.isEmpty() || country.isEmpty()
				? part + country : part + ", " + country;
	}
}
