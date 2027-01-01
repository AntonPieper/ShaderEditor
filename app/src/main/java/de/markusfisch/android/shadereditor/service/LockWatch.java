package de.markusfisch.android.shadereditor.service;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;

// Whether the phone is locked: the lock screen is in front or, with the
// screen dark, comes before anything else. The one place that decides it, for
// the wallpaper and for screenLocked.
public final class LockWatch extends BroadcastReceiver {
	// WallpaperManager's, hidden there: what Android 15 and 16 tell a
	// wallpaper as the keyguard begins to go or to come. ACTION_USER_PRESENT
	// comes after it is gone, when the home screen is in sight already.
	static final String GOING_AWAY = "android.wallpaper.keyguardgoingaway";
	static final String APPEARING = "android.wallpaper.keyguardappearing";

	@NonNull
	private final Context context;
	@NonNull
	private final Consumer<Boolean> told;
	private boolean locked;
	private boolean dark;
	// Unlocked, while the keyguard still says locked.
	private boolean opened;
	// The keyguard was there since the screen came on last, so there is one,
	// also where it asks for no PIN.
	private boolean seen;

	// told: whether it is locked, after all that may have changed it, also
	// where it did not; on the thread that heard of it.
	public LockWatch(@NonNull Context context,
			@NonNull Consumer<Boolean> told) {
		this.context = context;
		this.told = told;
		ask();
		var filter = new IntentFilter(Intent.ACTION_USER_PRESENT);
		filter.addAction(Intent.ACTION_SCREEN_ON);
		filter.addAction(Intent.ACTION_SCREEN_OFF);
		context.registerReceiver(this, filter);
	}

	public synchronized boolean isLocked() {
		return locked;
	}

	// Whether the screen was off, or showed only the time, when asked last.
	synchronized boolean isDark() {
		return dark;
	}

	public void end() {
		context.unregisterReceiver(this);
	}

	@Override
	public void onReceive(Context context, Intent intent) {
		told(intent.getAction());
	}

	// A broadcast, or a command to the wallpaper.
	synchronized void told(String action) {
		opened = Intent.ACTION_USER_PRESENT.equals(action) ||
				GOING_AWAY.equals(action) ||
				opened && !Intent.ACTION_SCREEN_OFF.equals(action) &&
						!APPEARING.equals(action);
		seen &= !Intent.ACTION_SCREEN_ON.equals(action);
		look();
	}

	public synchronized void look() {
		ask();
		told.accept(locked);
	}

	private void ask() {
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
