package de.markusfisch.android.shadereditor.opengl;

import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.service.LockWatch;
import de.markusfisch.android.shadereditor.service.NotificationList;
import de.markusfisch.android.shadereditor.service.NotificationService;

final class SystemSources {
	// Less than a second, so that a frame a second reads it every time.
	private static final long MEDIA_VOLUME_UPDATE_INTERVAL = 900000000L;

	static final class NightMode implements UniformSource {
		static final Key<NightMode> KEY = NightMode::new;

		// Set on the main thread when the night begins or ends.
		volatile boolean night;
		private Context context;
		private ComponentCallbacks callbacks;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			context = host.context();
			callbacks = new ComponentCallbacks() {
				@Override
				public void onConfigurationChanged(
						@NonNull Configuration configuration) {
					boolean before = night;
					night = isNight();
					if (night != before) {
						sources.changed();
					}
				}

				@Override
				public void onLowMemory() {
				}
			};
			context.registerComponentCallbacks(callbacks);
			night = isNight();
		}

		@Override
		public void stop() {
			context.unregisterComponentCallbacks(callbacks);
		}

		private boolean isNight() {
			return (context.getResources().getConfiguration().uiMode &
					Configuration.UI_MODE_NIGHT_MASK) ==
					Configuration.UI_MODE_NIGHT_YES;
		}
	}

	// How the screen is turned and what draws on it, asked of the host.
	static final class Screen implements UniformSource {
		static final Key<Screen> KEY = Screen::new;

		// Set on the main thread when the screen turns, also by half a
		// turn, which changes no size.
		volatile int turn;
		boolean wallpaper;
		private Runnable unwatch;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			wallpaper = host.isWallpaper();
			turn = host.screenTurn();
			// The watch tells of the default display: the turn is that of
			// the host's, which may be another.
			unwatch = sources.sensors().watchScreenTurn(ignored -> {
				int before = turn;
				turn = host.screenTurn();
				if (turn != before) {
					sources.changed();
				}
			});
		}

		@Override
		public void stop() {
			unwatch.run();
		}
	}

	// What lies over the picture, in pixels of the surface, asked of the
	// host.
	static final class Cover implements UniformSource {
		static final Key<Cover> KEY = Cover::new;

		// Set on the main thread when it changes; left, bottom, right, top.
		volatile int[] covered = new int[4];
		private Runnable unwatch;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			unwatch = host.watchCovered(() -> {
				int[] now = host.covered();
				if (!Arrays.equals(now, covered)) {
					covered = now;
					sources.changed();
				}
			});
			covered = host.covered();
		}

		@Override
		public void stop() {
			unwatch.run();
		}
	}

	// Whether the phone is locked; asked again when the host comes into sight.
	static final class LockScreen implements UniformSource {
		static final Key<LockScreen> KEY = LockScreen::new;

		private final LockWatch watch = ShaderEditorApp.lockWatch;
		// What a frame was asked for last.
		private volatile boolean told;
		private Runnable changed;
		private UniformSources sources;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			this.sources = sources;
			changed = () -> {
				boolean now = locked();
				if (told != now) {
					told = now;
					sources.changed();
				}
			};
			watch.add(changed);
			told = locked();
		}

		@Override
		public void stop() {
			watch.remove(changed);
		}

		@Override
		public void retry() {
			watch.ask();
			changed.run();
		}

		boolean locked() {
			return sources.tried.locked() || watch.isLocked();
		}
	}

	static final class Notifications implements UniformSource {
		static final Key<Notifications> KEY = Notifications::new;

		int count;
		float secondsSinceLast = Float.NaN;
		private Runnable changed;
		private ContentObserver access;
		private EngineHost host;
		private UniformSources sources;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			this.host = host;
			this.sources = sources;
			if (NotificationService.isPermissionRequired(host.context()) &&
					!host.onNotificationAccessNeeded()) {
				sources.warn(Said.Kind.NOTIFICATIONS_OFF);
			}
			changed = sources::changed;
			NotificationService.addListener(changed);
			// The service may be disconnected before the setting says
			// that the access is gone.
			access = new ContentObserver(new Handler(Looper.getMainLooper())) {
				@Override
				public void onChange(boolean selfChange) {
					NotificationList.tellChanged();
					sources.changed();
				}
			};
			host.context().getContentResolver().registerContentObserver(
					Settings.Secure.getUriFor(NotificationService.ACCESS),
					false, access);
		}

		@Override
		public void stop() {
			NotificationService.removeListener(changed);
			host.context().getContentResolver()
					.unregisterContentObserver(access);
		}

		@Override
		public void retry() {
			if (!NotificationService.isPermissionRequired(host.context())) {
				sources.takeBack(Said.of(Said.Kind.NOTIFICATIONS_OFF));
			}
		}

		@Override
		public void update(long now) {
			count = NotificationService.getCount();
			Long lastTime = NotificationService.getLastNotificationTime();
			secondsSinceLast = lastTime == null
					? Float.NaN
					: (host.wallClock().millis() - lastTime) / 1000f;
		}
	}

	// Android sends the battery's state when it changes, and the last one
	// at once to whoever asks.
	static final class Battery implements UniformSource {
		static final Key<Battery> KEY = Battery::new;

		float level;
		boolean connected;
		private final AtomicReference<Intent> received =
				new AtomicReference<>();
		private Context context;
		private BroadcastReceiver receiver;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			context = host.context();
			receiver = new BroadcastReceiver() {
				@Override
				public void onReceive(Context context, Intent intent) {
					received.set(intent);
					sources.changed();
				}
			};
			// Unless a newer one came already.
			received.compareAndSet(null, context.registerReceiver(receiver,
					new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
		}

		@Override
		public void stop() {
			context.unregisterReceiver(receiver);
		}

		@Override
		public void update(long now) {
			var intent = received.getAndSet(null);
			if (intent != null) {
				level = (float) intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) /
						intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
				connected = BatteryLevelReceiver.isPowerConnected(intent);
			}
		}
	}

	static final class Clock implements UniformSource {
		static final Key<Clock> KEY = () -> new Clock(null);

		float year;
		float month;
		float day;
		float secondOfDay;
		float hour;
		float minute;
		float second;
		// Seconds ahead of UTC, of the same moment as the calendar.
		int utcOffset;
		// The host's, or a test's.
		@Nullable
		private WallClock wall;
		@Nullable
		private UniformSources sources;
		// The second the calendar was last asked about.
		private long asked = -1;

		Clock(@Nullable WallClock wall) {
			this.wall = wall;
		}

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			this.sources = sources;
			if (wall == null) {
				wall = host.wallClock();
			}
		}

		@Override
		public void stop() {
		}

		// The calendar is asked when the second turns, so that a second
		// hand moves then.
		@Override
		public void update(long now) {
			// Moved here, not in the host's: that also says how old a
			// notification and the weather are.
			long millis = wall.millis() +
					(sources != null ? sources.tried.moved() : 0);
			if (millis / 1000 != asked) {
				asked = millis / 1000;
				var date = wall.date(millis);
				year = date.year();
				month = date.month();
				day = date.day();
				hour = date.hour();
				minute = date.minute();
				second = date.second();
				utcOffset = wall.utcOffset(millis);
			}
			// With the part of a second, in every frame, as ShaderToy's
			// iDate has it.
			secondOfDay = hour * 3600f + minute * 60f + second +
					millis % 1000 / 1000f;
		}
	}

	static final class MediaVolume implements UniformSource {
		static final Key<MediaVolume> KEY = MediaVolume::new;

		float level;
		private Context context;
		private long lastUpdate;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			context = host.context();
		}

		@Override
		public void stop() {
		}

		@Override
		public void update(long now) {
			if (now - lastUpdate > MEDIA_VOLUME_UPDATE_INTERVAL) {
				level = getMediaVolumeLevel(context);
				lastUpdate = now;
			}
		}

		private static float getMediaVolumeLevel(@NonNull Context context) {
			AudioManager audioManager = (AudioManager) context.getSystemService(
					Context.AUDIO_SERVICE);
			if (audioManager == null) {
				return 0;
			}
			float maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
			float currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
			if (maxVolume <= 0 || currentVolume < 0) {
				return 0;
			}
			return currentVolume / maxVolume;
		}
	}

	static final class SoundRate implements UniformSource {
		static final Key<SoundRate> KEY = SoundRate::new;

		int rate;

		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			rate = host.soundRate();
		}

		@Override
		public void stop() {
		}
	}

	static final class Microphone implements Counted, SoundTexture.Samples {
		static final Key<Microphone> KEY = () -> new Microphone(false);
		// What the phone plays, the same samples from elsewhere.
		static final Key<Microphone> PLAYBACK = () -> new Microphone(true);

		private final boolean playback;
		boolean recording;
		float amplitude;
		// Samples appended by the frame, and its copy of the newest, once a
		// texture is made of them: more may come while it is drawn.
		private long total;
		@Nullable
		private float[] samples;
		private final float[] sample = new float[1];
		@Nullable
		private MicInputListener listener;
		// Unregisters the callback that tries again when a recording ends.
		@Nullable
		private Runnable stopWaiting;
		private UniformSources sources;
		// Set on the main thread when the user did not allow recording.
		private volatile boolean denied;
		private EngineHost host;
		private long lastVolume;
		// Whether it was said that the volume is 0, once each time it is.
		private boolean toldVolume;

		Microphone(boolean playback) {
			this.playback = playback;
		}

		// Without the permission, or while another app records, it tries
		// again when the user grants it, and on Android 7 and later when
		// a recording ends, also after it rested. Android 6 tells no app
		// that a recording ended: there it tries again when the host
		// starts again.
		@Override
		public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
			this.host = host;
			this.sources = sources;
			if (!(playback ? host.hasPlayback() : host.hasMicrophone())) {
				return;
			}
			var listener = new MicInputListener(
					playback ? host.playback() : host.microphone());
			this.listener = listener;
			sources.listening(listener);
			if (host.feeds(listener)) {
				return;
			}
			if (!listener.register() && !(playback
					? host.onPlaybackPermissionNeeded(sources::allowed,
							() -> denied = true)
					: host.onPermissionNeeded(
							android.Manifest.permission.RECORD_AUDIO,
							sources::allowed, () -> denied = true))) {
				sources.warn(ask());
			}
			if (!playback && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
				waitForRecordingEnd(host.context(), listener);
			}
		}

		private Said.Kind ask() {
			return playback
					? Said.Kind.PLAYBACK_ASK
					: Said.Kind.MICROPHONE_ASK;
		}

		private Said.Kind refused() {
			return playback
					? Said.Kind.PLAYBACK_PERMISSION
					: Said.Kind.MICROPHONE_PERMISSION;
		}

		@RequiresApi(Build.VERSION_CODES.N)
		private void waitForRecordingEnd(@NonNull Context context,
				@NonNull MicInputListener listener) {
			var audioManager = (AudioManager) context.getSystemService(
					Context.AUDIO_SERVICE);
			if (audioManager == null) {
				return;
			}
			var callback = new AudioManager.AudioRecordingCallback() {
				@Override
				public void onRecordingConfigChanged(
						List<AudioRecordingConfiguration> configs) {
					listener.register();
				}
			};
			audioManager.registerAudioRecordingCallback(callback,
					new Handler(Looper.getMainLooper()));
			stopWaiting = () ->
					audioManager.unregisterAudioRecordingCallback(callback);
		}

		@Override
		public void stop() {
			if (stopWaiting != null) {
				stopWaiting.run();
				stopWaiting = null;
			}
			if (listener != null) {
				listener.end();
				listener = null;
			}
			recording = false;
		}

		// It was woken already: here a second reading would start where the
		// first one ended at once, as when another app records.
		@Override
		public void retry() {
			if (playback) {
				sources.takeBack(Said.of(Said.Kind.PLAYBACK_UNAVAILABLE));
			}
			if (listener != null && listener.isAllowed()) {
				denied = false;
				sources.takeBack(Said.of(ask()));
				sources.takeBack(Said.of(refused()));
			}
		}

		// From -1 to 1, the same left and right; silence where there is no
		// listener.
		@Override
		public long newest(@NonNull float[] left, @NonNull float[] right) {
			long taken = 0;
			if (listener == null) {
				Arrays.fill(left, 0f);
			} else {
				if (samples == null) {
					samples = new float[left.length];
					total = listener.ring().newest(samples);
				}
				System.arraycopy(samples, 0, left, 0, left.length);
				taken = total;
			}
			System.arraycopy(left, 0, right, 0, left.length);
			return taken;
		}

		@Override
		public int rate() {
			return host.soundRate();
		}

		@Override
		public long total() {
			return total;
		}

		// Not while it rests: then it is there and brings nothing new.
		@Override
		public boolean lacks(@NonNull String name) {
			return !recording && (listener == null ||
					listener.failedToOpen() || !listener.isAllowed());
		}

		@Override
		public void update(long now) {
			if (denied) {
				denied = false;
				sources.warn(refused());
			}
			if (playback && listener != null && listener.failedToOpen()) {
				sources.warn(Said.Kind.PLAYBACK_UNAVAILABLE);
			}
			recording = listener != null && listener.isRecording();
			if (listener != null) {
				total = samples != null ? listener.ring().newest(samples)
						: listener.ring().written();
			}
			if (recording) {
				listener.sample.read(sample);
				amplitude = sample[0];
				if (playback && !host.isWallpaper()) {
					tellVolume(now);
				}
			}
		}

		// That music plays at volume 0, until sound arrives or the volume is
		// another. Music that ends does not take it back: between two songs
		// it would come and go.
		private void tellVolume(long now) {
			if (amplitude > 0) {
				sources.takeBack(Said.Kind.PLAYBACK_VOLUME_ZERO);
			}
			if (now - lastVolume <= MEDIA_VOLUME_UPDATE_INTERVAL) {
				return;
			}
			lastVolume = now;
			if (!host.isMediaSilent()) {
				toldVolume = false;
				sources.takeBack(Said.Kind.PLAYBACK_VOLUME_ZERO);
			} else if (!toldVolume && amplitude == 0 && host.isMusicActive()) {
				toldVolume = true;
				sources.warn(Said.Kind.PLAYBACK_VOLUME_ZERO);
			}
		}
	}

	private SystemSources() {
	}
}
