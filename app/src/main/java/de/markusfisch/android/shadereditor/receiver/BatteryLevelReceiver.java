package de.markusfisch.android.shadereditor.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.opengl.GLSurfaceView;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.service.ShaderDreamService;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;

public class BatteryLevelReceiver extends BroadcastReceiver {
	@Override
	public void onReceive(Context context, Intent intent) {
		String action = intent.getAction();

		if (Intent.ACTION_BATTERY_LOW.equals(action)) {
			setLowPowerMode(true);
		} else if (Intent.ACTION_BATTERY_OKAY.equals(action)) {
			setLowPowerMode(false);
		} else if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
			setPowerConnected(isPowerConnected(intent));
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
				setLowPowerMode(intent.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW,
						ShaderEditorApp.preferences.isBatteryLow()));
			} else {
				updateRenderMode();
			}
		} else if (PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(
				action)) {
			readBatterySaver(context);
			updateRenderMode();
		}
	}

	public static void readBatterySaver(Context context) {
		PowerManager pm = (PowerManager) context.getSystemService(
				Context.POWER_SERVICE);
		ShaderEditorApp.preferences.setBatterySaver(
				pm != null && pm.isPowerSaveMode());
	}

	// As an ACTION_BATTERY_CHANGED says.
	public static boolean isPowerConnected(Intent intent) {
		int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
		return status == BatteryManager.BATTERY_STATUS_CHARGING ||
				status == BatteryManager.BATTERY_STATUS_FULL;
	}

	private static void setPowerConnected(boolean connected) {
		ShaderEditorApp.preferences.setPowerConnected(connected);
	}

	public static void setLowPowerMode(boolean low) {
		ShaderEditorApp.preferences.setBatteryLow(low);
		updateRenderMode();
	}

	/** How a wallpaper and the screensaver draw now. */
	public static int renderMode() {
		return ShaderEditorApp.preferences.isLowPowerMode()
				? GLSurfaceView.RENDERMODE_WHEN_DIRTY
				: GLSurfaceView.RENDERMODE_CONTINUOUSLY;
	}

	public static void updateRenderMode() {
		ShaderWallpaperService.setRenderMode(renderMode());
		ShaderDreamService.updateRenderMode();
	}
}
