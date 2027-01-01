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
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.community.SiteTrust;
import de.markusfisch.android.shadereditor.opengl.Weather;
import de.markusfisch.android.shadereditor.project.Said;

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

		/** Any thread. The likeliest first, named in language. */
		List<Town> towns(String name, String language) throws IOException;
	}

	/** Where the phone is. Runs on the keeper's executor. */
	interface Phone {
		/** Null where nobody says it. */
		@Nullable
		Town find();
	}

	/** The clock on the wall, in ms. */
	interface Clock {
		long now();
	}

	private static final long FRESH_MS = 60 * 60 * 1000L;
	private static final long AGAIN_MS = 15 * 60 * 1000L;
	private static final long DAY_MS = 24 * FRESH_MS;
	private static final long READS_MS = 2 * 60 * 1000L;
	private static final long NEVER = Long.MIN_VALUE / 2;

	private static WeatherKeeper keeper;

	// forecast is null until the first answer, which came at at.
	private record Kept(Town town, long at, String text, Forecast forecast) {
	}

	private final File file;
	private final Service service;
	private final Phone phone;
	private final Executor executor;
	private final Clock clock;
	private final Set<Runnable> watchers = new CopyOnWriteArraySet<>();
	// Null while no place is set. Written under the lock.
	private volatile Kept kept;
	// Whether a place was set or taken away before the file was read.
	private boolean chosen;
	// Before that nobody knows whether a place is set.
	private volatile boolean read;
	private boolean asking;
	// Whether the answer is to be asked for again however new it is.
	private boolean again;
	// Whether the last try had no answer.
	private volatile boolean failed;
	private long triedAt = NEVER;
	// Whether the phone was last not found, and when it was looked for.
	private volatile boolean lost;
	private long soughtAt = NEVER;
	// When a picture last read the weather, which it does each minute.
	private long readAt = NEVER;

	/** The app's, or none where it has no way to the network. */
	@NonNull
	public static Weather of(@NonNull Context context) {
		var offered = get(context);
		return offered != null ? offered : NONE;
	}

	/** As of(), or null where there is none to set a place in. */
	@Nullable
	public static synchronized WeatherKeeper get(@NonNull Context context) {
		if (ContextCompat.checkSelfPermission(context,
				Manifest.permission.INTERNET) !=
				PackageManager.PERMISSION_GRANTED) {
			return null;
		}
		if (keeper == null) {
			var app = context.getApplicationContext();
			var trust = new SiteTrust(app.getResources());
			keeper = new WeatherKeeper(
					new File(app.getNoBackupFilesDir(), "weather"),
					new OpenMeteo(ShaderEditorApp.preferences::getWeatherServer,
							root -> new Site(root, null, null, trust)),
					new PhonePlace(app),
					Executors.newSingleThreadExecutor(),
					System::currentTimeMillis);
		}
		return keeper;
	}

	/** executor runs one thing after the other. */
	WeatherKeeper(File file, Service service, Phone phone, Executor executor,
			Clock clock) {
		this.file = file;
		this.service = service;
		this.phone = phone;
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

	/** Null turns the weather off: nothing of it stays, from now on. */
	public void setTown(@Nullable Town town) {
		synchronized (this) {
			chosen = true;
			kept = town != null ? new Kept(town, 0, "", null) : null;
			triedAt = soughtAt = NEVER;
			failed = lost = false;
			if (town == null) {
				// Not after what the executor still waits for.
				file.delete();
				part().delete();
			}
		}
		executor.execute(this::save);
		tell();
	}

	/**
	 * Whoever shows the weather asks for it now, not when it is due. The
	 * last answer goes on until the next.
	 */
	public void tryAgain() {
		synchronized (this) {
			again = true;
			triedAt = soughtAt = NEVER;
			failed = lost = false;
		}
		tell();
	}

	/**
	 * The towns called name, the likeliest first, named in language. Waits
	 * for the answer.
	 */
	@NonNull
	public List<Town> search(@NonNull String name, @NonNull String language)
			throws IOException {
		return service.towns(name, language);
	}

	@Nullable
	@Override
	public Said lack(long millis) {
		var now = kept;
		if (now == null) {
			return read ? Said.of(Said.Kind.WEATHER_NO_PLACE) : null;
		} else if (!failed && !lost || at(millis) != null) {
			return null;
		} else if (lost) {
			return Said.of(Said.Kind.WEATHER_NO_PHONE);
		}
		return now.forecast == null
				? Said.of(Said.Kind.WEATHER_NO_ANSWER)
				: Said.of(Said.Kind.WEATHER_OLD, DateFormat.getDateTimeInstance(
						DateFormat.MEDIUM, DateFormat.SHORT)
						.format(new Date(now.at)));
	}

	@Nullable
	@Override
	public Place place() {
		var town = town();
		return town != null && town.isKnown()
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
	public void wanted(long millis, boolean weather) {
		Town town;
		boolean due;
		synchronized (this) {
			if (weather) {
				readAt = millis;
			}
			if (kept == null || asking) {
				return;
			}
			town = kept.town;
			// A clock that was set back makes none of the three last.
			due = weather && Math.abs(millis - triedAt) >= AGAIN_MS &&
					(again || kept.forecast == null ||
							Math.abs(millis - kept.at) >= FRESH_MS);
			// Where the weather is read too, the phone is looked for with it.
			if (!due && !(town.isPhone() &&
					Math.abs(millis - readAt) >= READS_MS &&
					Math.abs(millis - soughtAt) >=
					(lost || !town.isKnown() ? AGAIN_MS : FRESH_MS))) {
				return;
			}
			asking = true;
			soughtAt = millis;
			if (due) {
				again = false;
				triedAt = millis;
			}
		}
		executor.execute(() -> ask(town, due));
	}

	@NonNull
	@Override
	public Runnable watch(@NonNull Runnable changed) {
		// Of its own, so that one who watches twice leaves once.
		Runnable watcher = changed::run;
		watchers.add(watcher);
		return () -> watchers.remove(watcher);
	}

	// Whether the choice is the one that was asked for.
	private boolean isStill(Town asked) {
		var town = town();
		return asked.equals(town) ||
				town != null && town.isPhone() && asked.isPhone();
	}

	// For the weather, or only for where the phone is. Where nobody says
	// that, the last weather goes on.
	private void ask(Town asked, boolean weather) {
		Town town = asked;
		Kept answer = null;
		try {
			// Turned off or moved while this waited, the place stays here.
			if (isStill(asked) && asked.isPhone()) {
				town = phone.find();
			}
			// Looking takes a while.
			if (weather && town != null && isStill(asked)) {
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
			boolean changed;
			synchronized (this) {
				asking = false;
				var was = kept;
				if (isStill(asked)) {
					lost = town == null;
					if (answer != null) {
						kept = answer;
					} else if (town != null && !town.equals(was.town)) {
						// The weather of where it was goes on until the next.
						kept = new Kept(town, was.at, was.text, was.forecast);
						again = true;
					}
					if (weather) {
						failed = answer == null;
						again |= failed;
					}
				}
				changed = kept != was;
			}
			if (changed) {
				save();
			}
			// Also who waits for the weather of another place set meanwhile.
			tell();
		}
	}

	private void tell() {
		for (var watcher : watchers) {
			watcher.run();
		}
	}

	private void load() {
		Kept stored = read();
		synchronized (this) {
			if (stored != null && !chosen) {
				kept = stored;
			}
			read = true;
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

	// What is written, until it is whole.
	private File part() {
		return new File(file.getPath() + ".tmp");
	}

	// On the executor. What cannot be written is asked for again. Turned
	// off meanwhile, neither of the two files is there afterwards.
	private void save() {
		Kept now;
		var part = part();
		FileOutputStream opened;
		synchronized (this) {
			now = kept;
			if (now == null) {
				return;
			}
			try {
				opened = new FileOutputStream(part);
			} catch (IOException e) {
				return;
			}
		}
		var town = now.town;
		boolean whole = true;
		try (var out = opened) {
			out.write((town.name() + "\n" + town.region() + "\n" +
					town.latitude() + "\n" + town.longitude() + "\n" +
					now.at + "\n" + now.text)
					.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			whole = false;
		}
		synchronized (this) {
			// Another choice is saved next.
			if (!whole || kept != now || !part.renameTo(file)) {
				part.delete();
			}
		}
	}
}
