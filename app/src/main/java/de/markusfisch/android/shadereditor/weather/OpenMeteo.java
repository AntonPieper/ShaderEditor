package de.markusfisch.android.shadereditor.weather;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.community.Address;
import de.markusfisch.android.shadereditor.community.Site;

/**
 * Asks Open-Meteo, or who runs its program elsewhere. A request says the
 * place and what is asked for, and nothing of the person, phone or app.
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

	// Of a day about 6 KB.
	private static final int LIMIT = 256 << 10;
	// A day, and the step it ends with.
	private static final int STEPS = 97;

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
				"&wind_speed_unit=ms&forecast_minutely_15=" + STEPS), LIMIT),
				StandardCharsets.UTF_8);
	}
}
