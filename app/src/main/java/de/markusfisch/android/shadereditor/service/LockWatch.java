package de.markusfisch.android.shadereditor.service;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import androidx.annotation.NonNull;

// Whether the lock screen is in front of the wallpaper. Main thread.
final class LockWatch extends BroadcastReceiver {
	// WallpaperManager's, hidden there: what Android 15 and 16 tell a
	// wallpaper as the keyguard begins to go or to come. ACTION_USER_PRESENT
	// comes after it is gone, when the home screen is in sight already.
	static final String GOING_AWAY = "android.wallpaper.keyguardgoingaway";
	static final String APPEARING = "android.wallpaper.keyguardappearing";

	@NonNull
	private final Context context;
	@NonNull
	private final Runnable changed;
	private boolean locked;
	// Unlocked, while the keyguard still says locked.
	private boolean opened;

	LockWatch(@NonNull Context context, @NonNull Runnable changed) {
		this.context = context;
		this.changed = changed;
		var filter = new IntentFilter(Intent.ACTION_USER_PRESENT);
		filter.addAction(Intent.ACTION_SCREEN_ON);
		filter.addAction(Intent.ACTION_SCREEN_OFF);
		context.registerReceiver(this, filter);
		locked = isKeyguardLocked();
	}

	boolean isLocked() {
		return locked;
	}

	void end() {
		context.unregisterReceiver(this);
	}

	@Override
	public void onReceive(Context context, Intent intent) {
		told(intent.getAction());
	}

	// A broadcast, or a command to the wallpaper.
	void told(String action) {
		opened = Intent.ACTION_USER_PRESENT.equals(action) ||
				GOING_AWAY.equals(action) ||
				opened && !Intent.ACTION_SCREEN_OFF.equals(action) &&
						!APPEARING.equals(action);
		look();
	}

	void look() {
		boolean keyguard = isKeyguardLocked();
		// Gone: from here on the keyguard is right again. Before Android 15
		// one that comes with the screen on is told by nothing else.
		opened &= keyguard;
		boolean now = keyguard && !opened;
		if (locked != now) {
			locked = now;
			changed.run();
		}
	}

	private boolean isKeyguardLocked() {
		var keyguard = (KeyguardManager) context.getSystemService(
				Context.KEYGUARD_SERVICE);
		return keyguard != null && keyguard.isKeyguardLocked();
	}
}
