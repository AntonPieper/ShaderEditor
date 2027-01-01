package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;

// The weather and its place. While a place is set the weather moves on once a
// minute, so that a picture that rests is drawn no more often for it.
final class WeatherSource implements UniformSource {
	static final Key<WeatherSource> KEY = () -> new WeatherSource(true);
	// Of a shader that reads the place alone: that asks nobody for weather.
	static final Key<WeatherSource> PLACE = () -> new WeatherSource(false);

	private static final long MINUTE_MS = 60000;
	private static final float SECONDS_A_DEGREE = 240f;

	private final boolean asks;
	@NonNull
	Weather.Now now = Weather.Now.UNKNOWN;
	float latitude;
	float longitude;
	boolean placed;
	private EngineHost host;
	private UniformSources sources;
	private Weather weather;
	private Runnable unwatch;
	private long minute = -1;
	@Nullable
	private Weather.Now tried;
	private volatile boolean told;
	// The first line that reads the weather, and what is said there.
	@Nullable
	private ProjectDiagnostic line;
	@Nullable
	private Said said;

	WeatherSource(boolean asks) {
		this.asks = asks;
	}

	@Override
	public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
		this.host = host;
		this.sources = sources;
		weather = host.weather();
		unwatch = weather.watch(() -> {
			told = true;
			sources.changed();
		});
	}

	@Override
	public void stop() {
		unwatch.run();
	}

	// Of each build, whose lines may have moved.
	void sayAt(@NonNull ProjectDiagnostic line) {
		var was = said;
		say(null);
		this.line = line;
		say(was);
	}

	private void say(@Nullable Said lack) {
		if (Objects.equals(lack, said)) {
			return;
		}
		if (said != null) {
			sources.takeBack(said);
		}
		said = lack;
		if (lack != null && line != null) {
			sources.warn(lack, line.file(), line.line());
		}
	}

	@Override
	public void update(long nanos) {
		var wall = host.wallClock();
		long millis = wall.millis();
		var tried = sources.tried.weather();
		if (!told && millis / MINUTE_MS == minute && tried == this.tried) {
			return;
		}
		this.tried = tried;
		// Before it is read, so that what is told meanwhile is read next.
		told = false;
		minute = millis / MINUTE_MS;
		var place = weather.place();
		placed = place != null;
		if (asks && tried != null) {
			now = tried;
			say(null);
			return;
		}
		if (asks) {
			var known = weather.at(minute * MINUTE_MS);
			now = known != null ? known : Weather.Now.UNKNOWN;
			say(weather.lack(minute * MINUTE_MS));
		}
		// Not to save power, nor out of sight, where nothing is drawn.
		if (!sources.stands) {
			weather.wanted(millis, asks);
		}
		if (asks) {
			return;
		}
		latitude = placed ? place.latitude() : 0f;
		if (placed) {
			longitude = place.longitude();
		} else {
			// Where the sun is highest at noon, from -180 to 180.
			float east = wall.utcOffset(millis) / SECONDS_A_DEGREE;
			longitude = east > 180f ? east - 360f : east;
		}
	}
}
