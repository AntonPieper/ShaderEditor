package de.markusfisch.android.shadereditor.service;

import android.app.Activity;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.widget.Message;

/** What Android tells of the wallpaper it shows, and its screen to set it. */
public final class LiveWallpaper {
	public enum Lock {
		OURS,
		OTHER,
		/** Ours is at home, and Android does not tell of the lock screen. */
		UNTOLD
	}

	/** Told when it was kept how a copy ran, a moment after it was in sight. */
	public static final MutableLiveData<Object> RAN = new MutableLiveData<>();

	// Whether Android's screen is open for the lock screen. The preview is
	// an engine of this process.
	private static volatile boolean picksLock;

	private LiveWallpaper() {
	}

	/** Whether Android's preview is of the lock screen's copy now. */
	public static boolean picksLock() {
		return picksLock;
	}

	/** Back from Android's screen. */
	public static void picked() {
		picksLock = false;
	}

	@NonNull
	public static Lock lock(@NonNull Context context) {
		boolean home = ShaderWallpaperService.isAtHome(context);
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
			return home ? Lock.UNTOLD : Lock.OTHER;
		}
		WallpaperManager manager = WallpaperManager.getInstance(context);
		// Without one of its own it shows what the home screen does; before
		// Android 14 its own is a picture.
		boolean ours = manager.getWallpaperId(WallpaperManager.FLAG_LOCK) <= 0
				? home
				: Build.VERSION.SDK_INT >=
						Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
						ShaderWallpaperService.isOnLock(context);
		return ours ? Lock.OURS : Lock.OTHER;
	}

	/** Whether the lock screen surely shows another than ours. */
	public static boolean isOther(@NonNull Context context) {
		return lock(context) == Lock.OTHER;
	}

	/** Which of copies Android shows; a choice it does not tell of counts. */
	@NonNull
	public static Shown shown(@NonNull Context context,
			@NonNull Copies copies) {
		boolean home = ShaderWallpaperService.isAtHome(context);
		boolean lock = !isOther(context);
		boolean same = copies.home() != null
				? copies.home().equals(copies.lock())
				: copies.homeOf() != null &&
						copies.homeOf().equals(copies.lockOf());
		return new Shown(home ? copies.home() : null,
				lock ? copies.lock() : null,
				lock && copies.own() && (!home || !same));
	}

	/**
	 * Open Android's screen to set ours, whose preview is of the lock
	 * screen's copy if forLock; false where that cannot be, which is told.
	 */
	public static boolean pick(@NonNull Activity activity, boolean forLock) {
		if (!WallpaperManager.getInstance(activity).isWallpaperSupported()) {
			Message.show(activity, R.string.cannot_set_wallpaper);
			return false;
		}
		try {
			picksLock = forLock;
			activity.startActivity(new Intent(
					WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
					.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
							new ComponentName(activity,
									ShaderWallpaperService.class)));
			return true;
		} catch (Exception e) {
			Message.show(activity, R.string.pick_live_wallpaper_manually);
			return false;
		}
	}
}
