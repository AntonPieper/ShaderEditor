package de.markusfisch.android.shadereditor.service;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.os.Build;

import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowWallpaperManager;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

// What Android shows on the home screen and on the lock screen, as it tells
// an app. show() belongs in a @Before: it stays from test to test.
@Implements(WallpaperManager.class)
public class TwoScreens extends ShadowWallpaperManager {
	public enum On {
		OURS,
		/** A picture, or another app's. */
		OTHER,
		/** The lock screen has none of its own. */
		SAME
	}

	private static On home = On.OTHER;
	private static On lock = On.SAME;

	public static void show(On home, On lock) {
		TwoScreens.home = home;
		TwoScreens.lock = lock;
		Application app = RuntimeEnvironment.getApplication();
		shadowOf(app).grantPermissions(
				"android.permission.SET_WALLPAPER_COMPONENT");
		ReflectionHelpers.callInstanceMethod(
				WallpaperManager.getInstance(app), "setWallpaperComponent",
				ClassParameter.from(ComponentName.class, new ComponentName(
						app, ShaderWallpaperService.class)));
	}

	@Implementation
	@Override
	protected WallpaperInfo getWallpaperInfo() {
		return home == On.OURS ? super.getWallpaperInfo() : null;
	}

	@Implementation(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
	protected WallpaperInfo getWallpaperInfo(int which) {
		On asked = which == WallpaperManager.FLAG_LOCK ? lock : home;
		return asked == On.OURS ? super.getWallpaperInfo() : null;
	}

	@Implementation(minSdk = Build.VERSION_CODES.N)
	protected int getWallpaperId(int which) {
		return which == WallpaperManager.FLAG_LOCK && lock == On.SAME ? -1 : 7;
	}

	@Implementation(minSdk = Build.VERSION_CODES.M)
	protected boolean isWallpaperSupported() {
		return true;
	}
}
