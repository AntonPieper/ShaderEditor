package de.markusfisch.android.shadereditor.hardware;

import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.app.UiModeManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.project.AndroidName;

/**
 * One number of Android, by a name of {@link AndroidName}, whose allow rule
 * it takes for granted: what is not listed there cannot be made here
 * either, as every getter is written out below and nothing is looked up by
 * reflection. A getter is asked on a thread beside, since a system service
 * may take as long as it likes to answer.
 */
public final class AndroidValues {
	// For all shaders together, however many names they ask and however
	// often they start again while a service hangs.
	private static final int THREADS = 2;
	private static final Executor BESIDE = beside();

	// What a getter answers, NaN where this device has nothing.
	interface Getter {
		float get();
	}

	@Nullable
	private final Getter getter;
	private final Runnable changed;
	private final Executor beside;
	@Nullable
	private Context context;
	@Nullable
	private BroadcastReceiver receiver;
	// NaN with count 0 while nothing came yet; written value first.
	private volatile float value;
	private volatile int count;
	private volatile boolean asking;
	private volatile boolean stopped;

	/** Starts to listen, for a message; a getter is not asked until ask(). */
	public AndroidValues(@NonNull Context context, @NonNull AndroidName name,
			@NonNull Runnable changed) {
		this.changed = changed;
		beside = BESIDE;
		if (name.getter() != null) {
			getter = find(context, name);
			if (getter == null) {
				count = -1;
			}
		} else {
			getter = null;
			listen(context, name);
		}
	}

	// Finding a service must not take the picture down either.
	@Nullable
	private static Getter find(@NonNull Context context,
			@NonNull AndroidName name) {
		try {
			return getter(context, name.getter(), name.argument());
		} catch (RuntimeException | LinkageError e) {
			return null;
		}
	}

	AndroidValues(@NonNull Getter getter, @NonNull Runnable changed,
			@NonNull Executor beside) {
		this.getter = getter;
		this.changed = changed;
		this.beside = beside;
	}

	static ThreadPoolExecutor beside() {
		var pool = new ThreadPoolExecutor(THREADS, THREADS, 10,
				TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
			Thread thread = new Thread(task, "android-values");
			thread.setDaemon(true);
			return thread;
		});
		pool.allowCoreThreadTimeOut(true);
		return pool;
	}

	/** The number, 0 where count() is not 1. */
	public float value() {
		return count == 1 ? value : 0f;
	}

	/** 1 where there is a number, 0 before the first, -1 where none is. */
	public int count() {
		return count;
	}

	/** Whether ask() is what brings a new number: a getter does not tell. */
	public boolean polls() {
		return getter != null;
	}

	/** Any thread; returns at once. The answer is told by changed. */
	public void ask() {
		if (getter == null || asking || stopped) {
			return;
		}
		asking = true;
		beside.execute(() -> {
			if (stopped) {
				return;
			}
			float answer;
			try {
				answer = getter.get();
			} catch (RuntimeException | LinkageError e) {
				// Refused by Android, or a phone that lacks the method.
				answer = Float.NaN;
			}
			// Before take() tells of it: who is told may ask again.
			asking = false;
			take(answer);
		});
	}

	public void stop() {
		stopped = true;
		if (receiver != null && context != null) {
			try {
				context.unregisterReceiver(receiver);
			} catch (IllegalArgumentException e) {
				// Never registered.
			}
			receiver = null;
		}
	}

	private synchronized void take(float number) {
		boolean there = !Float.isNaN(number) && !Float.isInfinite(number);
		int now = there ? 1 : -1;
		if (now != count || there && number != value) {
			value = there ? number : 0f;
			count = now;
			if (!stopped) {
				changed.run();
			}
		}
	}

	// The system's own messages only: not exported, so no other app can
	// send one, and every action listed is one only the system may send.
	private void listen(@NonNull Context context, @NonNull AndroidName name) {
		this.context = context;
		receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				take(number(intent, name.key()));
			}
		};
		try {
			Intent last = ContextCompat.registerReceiver(context, receiver,
					new IntentFilter(name.action()),
					ContextCompat.RECEIVER_NOT_EXPORTED);
			if (last != null) {
				synchronized (this) {
					if (count == 0) {
						take(number(last, name.key()));
					}
				}
			}
		} catch (RuntimeException e) {
			// Too many receivers, or a system that refuses.
			receiver = null;
			count = -1;
		}
	}

	// A number or yes and no; NaN for anything else.
	static float number(@NonNull Intent intent, @NonNull String key) {
		try {
			var extras = intent.getExtras();
			Object found = extras != null ? extras.get(key) : null;
			if (found instanceof Boolean) {
				return (Boolean) found ? 1f : 0f;
			}
			return found instanceof Integer || found instanceof Long ||
					found instanceof Float || found instanceof Double
					? ((Number) found).floatValue()
					: Float.NaN;
		} catch (RuntimeException e) {
			// Extras of a class this app does not have.
			return Float.NaN;
		}
	}

	// Null where this Android has no such value. One line for each name of
	// AndroidName; a test holds the two together.
	@Nullable
	static Getter getter(@NonNull Context context, @NonNull String name,
			int argument) {
		var audio = (AudioManager) context.getSystemService(
				Context.AUDIO_SERVICE);
		var battery = (BatteryManager) context.getSystemService(
				Context.BATTERY_SERVICE);
		var keyguard = (KeyguardManager) context.getSystemService(
				Context.KEYGUARD_SERVICE);
		var notifications = (NotificationManager) context.getSystemService(
				Context.NOTIFICATION_SERVICE);
		var power = (PowerManager) context.getSystemService(
				Context.POWER_SERVICE);
		var uimode = (UiModeManager) context.getSystemService(
				Context.UI_MODE_SERVICE);
		int sdk = Build.VERSION.SDK_INT;
		switch (name) {
			case "audio.getStreamVolume":
				return audio == null ? null
						: () -> audio.getStreamVolume(argument);
			case "audio.getStreamMaxVolume":
				return audio == null ? null
						: () -> audio.getStreamMaxVolume(argument);
			case "audio.getStreamMinVolume":
				return audio == null || sdk < Build.VERSION_CODES.P ? null
						: () -> audio.getStreamMinVolume(argument);
			case "audio.isStreamMute":
				return audio == null || sdk < Build.VERSION_CODES.M ? null
						: () -> flag(audio.isStreamMute(argument));
			case "audio.getRingerMode":
				return audio == null ? null : audio::getRingerMode;
			case "audio.isMusicActive":
				return audio == null ? null
						: () -> flag(audio.isMusicActive());
			case "audio.isWiredHeadsetOn":
				return audio == null ? null : () -> wired(audio);
			case "batterymanager.getIntProperty":
				return battery == null ? null : () -> {
					int answer = battery.getIntProperty(argument);
					// What Android answers for a property it lacks.
					return answer == Integer.MIN_VALUE ? Float.NaN : answer;
				};
			case "batterymanager.isCharging":
				return battery == null || sdk < Build.VERSION_CODES.M ? null
						: () -> flag(battery.isCharging());
			case "keyguard.isKeyguardLocked":
				return keyguard == null ? null
						: () -> flag(keyguard.isKeyguardLocked());
			case "notification.getCurrentInterruptionFilter":
				return notifications == null || sdk < Build.VERSION_CODES.M
						? null
						: notifications::getCurrentInterruptionFilter;
			case "power.getCurrentThermalStatus":
				return power == null || sdk < Build.VERSION_CODES.Q ? null
						: power::getCurrentThermalStatus;
			case "power.isDeviceIdleMode":
				return power == null || sdk < Build.VERSION_CODES.M ? null
						: () -> flag(power.isDeviceIdleMode());
			case "power.isInteractive":
				return power == null ? null
						: () -> flag(power.isInteractive());
			case "power.isPowerSaveMode":
				return power == null ? null
						: () -> flag(power.isPowerSaveMode());
			case "uimode.getCurrentModeType":
				return uimode == null ? null : uimode::getCurrentModeType;
			case "uimode.getNightMode":
				return uimode == null ? null : uimode::getNightMode;
			default:
				return null;
		}
	}

	@SuppressWarnings("deprecation")
	private static float wired(@NonNull AudioManager audio) {
		return flag(audio.isWiredHeadsetOn());
	}

	private static float flag(boolean on) {
		return on ? 1f : 0f;
	}
}
