package de.markusfisch.android.shadereditor.service;

import android.app.Activity;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.project.Copies;

/** What Android tells of the wallpaper it shows, and its screen to set it. */
public final class LiveWallpaper {
	public enum Lock {
		OURS,
		OTHER,
		/** Ours is at home, and Android does not tell of the lock screen. */
		UNTOLD
	}

	private LiveWallpaper() {
	}

	@NonNull
	public static Lock lock(@NonNull Context context) {
		boolean home = ShaderWallpaperService.isAtHome(context);
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
			return home ? Lock.UNTOLD : Lock.OTHER;
		}
		WallpaperManager manager = WallpaperManager.getInstance(context);
		boolean ours = home;
		// Else the lock screen shows what the home screen does.
		if (manager.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0) {
			WallpaperInfo info = Build.VERSION.SDK_INT >=
					Build.VERSION_CODES.UPSIDE_DOWN_CAKE
					? manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)
					// Only a picture can be there alone.
					: null;
			ours = info != null && context.getPackageName().equals(
					info.getPackageName());
		}
		return ours ? Lock.OURS : Lock.OTHER;
	}

	/** Which of copies Android shows; a choice it does not tell of counts. */
	@NonNull
	public static Shown shown(@NonNull Context context,
			@NonNull Copies copies) {
		boolean home = ShaderWallpaperService.isAtHome(context);
		boolean lock = lock(context) != Lock.OTHER;
		return new Shown(home ? copies.home() : null,
				lock ? copies.lock() : null,
				home && lock && copies.own() && (copies.home() == null ||
						!copies.home().equals(copies.lock())));
	}

	/** Open Android's screen to set ours; 0, or what to say instead. */
	@StringRes
	public static int pick(@NonNull Activity activity) {
		if (!WallpaperManager.getInstance(activity).isWallpaperSupported()) {
			return R.string.cannot_set_wallpaper;
		}
		try {
			activity.startActivity(new Intent(
					WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
					.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
							new ComponentName(activity,
									ShaderWallpaperService.class)));
			return 0;
		} catch (Exception e) {
			return R.string.pick_live_wallpaper_manually;
		}
	}
}
