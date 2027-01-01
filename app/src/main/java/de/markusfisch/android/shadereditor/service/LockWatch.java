package de.markusfisch.android.shadereditor.service;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// Whether the phone is locked: the lock screen is in front or, with the
// screen dark, comes before anything else. ShaderEditorApp has the one there
// is, so that the wallpaper and screenLocked never say two things, and both
// know what Android tells only the wallpaper.
public final class LockWatch extends BroadcastReceiver {
	// WallpaperManager's, hidden there: what Android 15 and 16 tell a
	// wallpaper as the keyguard begins to go or to come. ACTION_USER_PRESENT
	// comes after it is gone, when the home screen is in sight already.
	static final String GOING_AWAY = "android.wallpaper.keyguardgoingaway";
	static final String APPEARING = "android.wallpaper.keyguardappearing";

	@NonNull
	private final Context context;
	// It hears of changes while there are any.
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private boolean locked;
	private boolean dark;
	// Unlocked, while the keyguard still says locked.
	private boolean opened;
	// The keyguard was there since the screen came on last, so there is one,
	// also where it asks for no PIN.
	private boolean seen;

	public LockWatch(@NonNull Context context) {
		this.context = context;
	}

	// Any thread. told runs on the main thread after all that may have locked
	// or unlocked the phone, also where it did not.
	public synchronized void add(@NonNull Runnable told) {
		if (listeners.isEmpty()) {
			opened = false;
			seen = false;
			var filter = new IntentFilter(Intent.ACTION_USER_PRESENT);
			filter.addAction(Intent.ACTION_SCREEN_ON);
			filter.addAction(Intent.ACTION_SCREEN_OFF);
			context.registerReceiver(this, filter);
		}
		listeners.add(told);
		ask();
	}

	// Any thread.
	public synchronized void remove(@NonNull Runnable told) {
		if (listeners.remove(told) && listeners.isEmpty()) {
			context.unregisterReceiver(this);
		}
	}

	public synchronized boolean isLocked() {
		return locked;
	}

	// Whether the screen was off, or showed only the time, when asked last.
	synchronized boolean isDark() {
		return dark;
	}

	@Override
	public void onReceive(Context context, Intent intent) {
		told(intent.getAction());
	}

	// A broadcast, or a command to the wallpaper.
	void told(String action) {
		hear(action);
		look();
	}

	private synchronized void hear(String action) {
		opened = Intent.ACTION_USER_PRESENT.equals(action) ||
				GOING_AWAY.equals(action) ||
				opened && !Intent.ACTION_SCREEN_OFF.equals(action) &&
						!APPEARING.equals(action);
		seen &= !Intent.ACTION_SCREEN_ON.equals(action);
	}

	// Main thread. Tells outside the lock: who is told may wait for the GL
	// thread, which asks.
	void look() {
		ask();
		for (var told : listeners) {
			told.run();
		}
	}

	// Any thread. Looks again and tells nobody.
	public synchronized void ask() {
		var keyguard = (KeyguardManager) context.getSystemService(
				Context.KEYGUARD_SERVICE);
		var power = (PowerManager) context.getSystemService(
				Context.POWER_SERVICE);
		boolean up = keyguard != null && keyguard.isKeyguardLocked();
		dark = power != null && !power.isInteractive();
		// Gone: from here on the keyguard is right again. Before Android 15
		// one that comes with the screen on is told by nothing else.
		opened &= up && !dark;
		seen |= up;
		// The keyguard comes only when the delay of the phone's lock is over,
		// five seconds and more, and nobody is told then.
		locked = dark
				? seen || keyguard != null && keyguard.isDeviceSecure()
				: up && !opened;
	}
}
