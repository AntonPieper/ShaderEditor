package de.markusfisch.android.shadereditor.weather;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.community.SiteTrust;
import de.markusfisch.android.shadereditor.opengl.Weather;

/**
 * The place somebody set and the last answer for it, in one file that no
 * backup has. One for the process, so that however many pictures read the
 * weather, one asks. Nothing is asked before a place is set. An answer
 * holds a day, so it is asked for again after an hour, and goes on without
 * a net until the day is over.
 */
public final class WeatherKeeper implements Weather {
	/** Who knows the weather. Runs on the keeper's executor. */
	interface Service {
		String forecast(Town town) throws IOException;
	}

	/** The clock on the wall, in ms. */
	interface Clock {
		long now();
	}

	private static final long FRESH_MS = 60 * 60 * 1000L;
	private static final long AGAIN_MS = 15 * 60 * 1000L;
	private static final long DAY_MS = 24 * FRESH_MS;
	private static final long NEVER = Long.MIN_VALUE / 2;

	private static WeatherKeeper keeper;

	// forecast is null until the first answer, which came at at.
	private record Kept(Town town, long at, String text, Forecast forecast) {
	}

	private final File file;
	private final Service service;
	private final Executor executor;
	private final Clock clock;
	private final Set<Runnable> watchers = new CopyOnWriteArraySet<>();
	// Null while no place is set. Written under the lock.
	private volatile Kept kept;
	// Whether a place was set or taken away before the file was read.
	private boolean chosen;
	private boolean asking;
	private long triedAt = NEVER;

	/** The app's, or none where it has no way to the network. */
	@NonNull
	public static synchronized Weather of(@NonNull Context context) {
		if (ContextCompat.checkSelfPermission(context,
				Manifest.permission.INTERNET) !=
				PackageManager.PERMISSION_GRANTED) {
			return NONE;
		}
		if (keeper == null) {
			var app = context.getApplicationContext();
			var trust = new SiteTrust(app.getResources());
			keeper = new WeatherKeeper(
					new File(app.getNoBackupFilesDir(), "weather"),
					new OpenMeteo(ShaderEditorApp.preferences::getWeatherServer,
							root -> new Site(root, null, null, trust)),
					Executors.newSingleThreadExecutor(),
					System::currentTimeMillis);
		}
		return keeper;
	}

	/** executor runs one thing after the other. */
	WeatherKeeper(File file, Service service, Executor executor, Clock clock) {
		this.file = file;
		this.service = service;
		this.executor = executor;
		this.clock = clock;
		executor.execute(this::load);
	}

	/** Null while none is set, or not read yet: then watch() tells of it. */
	@Nullable
	public Town town() {
		var now = kept;
		return now != null ? now.town : null;
	}

	/** Null turns the weather off: nothing of it stays. */
	public void setTown(@Nullable Town town) {
		synchronized (this) {
			chosen = true;
			kept = town != null ? new Kept(town, 0, "", null) : null;
			triedAt = NEVER;
		}
		executor.execute(this::save);
		tell();
	}

	@Nullable
	@Override
	public Place place() {
		var town = town();
		return town != null
				? new Place((float) town.latitude(), (float) town.longitude())
				: null;
	}

	// An answer begins with the step it came in. So the time it says is not
	// needed, and a phone whose clock is wrong has its weather too.
	@Nullable
	@Override
	public Now at(long millis) {
		var now = kept;
		if (now == null || now.forecast == null) {
			return null;
		}
		long age = millis - now.at;
		if (age <= -FRESH_MS || age >= DAY_MS) {
			return null;
		}
		age = Math.max(0, age);
		// In whole seconds, as a float has no parts of one near a day.
		return now.forecast.at(now.at % Forecast.STEP_MS + age, age / 1000);
	}

	@Override
	public void wanted(long millis) {
		Town town;
		synchronized (this) {
			// A clock that was set back makes neither of the two last.
			if (kept == null || asking ||
					Math.abs(millis - triedAt) < AGAIN_MS ||
					kept.forecast != null &&
							Math.abs(millis - kept.at) < FRESH_MS) {
				return;
			}
			asking = true;
			triedAt = millis;
			town = kept.town;
		}
		executor.execute(() -> ask(town));
	}

	@NonNull
	@Override
	public Runnable watch(@NonNull Runnable changed) {
		// Of its own, so that one who watches twice leaves once.
		Runnable watcher = changed::run;
		watchers.add(watcher);
		return () -> watchers.remove(watcher);
	}

	private void ask(Town town) {
		Kept answer = null;
		try {
			// Turned off or moved while this waited, the place stays here.
			if (town.equals(town())) {
				String text = service.forecast(town);
				var forecast = Forecast.of(text);
				if (!forecast.isWhole()) {
					throw new IOException("less than a day");
				}
				answer = new Kept(town, clock.now(), text, forecast);
			}
		} catch (IOException e) {
			// The last answer goes on.
		} finally {
			boolean still;
			synchronized (this) {
				asking = false;
				still = kept != null && kept.town.equals(town);
				if (still && answer != null) {
					kept = answer;
				}
			}
			if (still && answer != null) {
				save();
			}
			// Also who waits for the weather of another place set meanwhile.
			if (!still || answer != null) {
				tell();
			}
		}
	}

	private void tell() {
		for (var watcher : watchers) {
			watcher.run();
		}
	}

	private void load() {
		Kept read = read();
		synchronized (this) {
			if (read == null || chosen) {
				return;
			}
			kept = read;
		}
		tell();
	}

	// The place in four lines, when the answer came, and the answer.
	private Kept read() {
		try (InputStream in = new FileInputStream(file)) {
			var out = new ByteArrayOutputStream();
			byte[] buffer = new byte[8192];
			for (int n; (n = in.read(buffer)) > -1;) {
				out.write(buffer, 0, n);
			}
			String[] lines = new String(out.toByteArray(),
					StandardCharsets.UTF_8).split("\n", 6);
			var town = new Town(lines[0], lines[1],
					Double.parseDouble(lines[2]), Double.parseDouble(lines[3]));
			return lines[5].isEmpty()
					? new Kept(town, 0, "", null)
					: new Kept(town, Long.parseLong(lines[4]), lines[5],
							Forecast.of(lines[5]));
		} catch (IOException | RuntimeException e) {
			// None is set, or it is not a whole one.
			return null;
		}
	}

	// On the executor. What cannot be written is asked for again.
	private void save() {
		var now = kept;
		if (now == null) {
			file.delete();
			return;
		}
		var town = now.town;
		var whole = new File(file.getPath() + ".tmp");
		try (var out = new FileOutputStream(whole)) {
			out.write((town.name() + "\n" + town.region() + "\n" +
					town.latitude() + "\n" + town.longitude() + "\n" +
					now.at + "\n" + now.text)
					.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			whole.delete();
			return;
		}
		whole.renameTo(file);
	}
}
