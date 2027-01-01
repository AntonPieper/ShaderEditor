package de.markusfisch.android.shadereditor.app;

import android.app.Application;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.PowerManager;
import android.os.StrictMode;

import de.markusfisch.android.shadereditor.BuildConfig;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.service.LockWatch;

public class ShaderEditorApp extends Application {
	public static LockWatch lockWatch;
	public static final Preferences preferences = new Preferences();

	private static final BatteryLevelReceiver batteryLevelReceiver = new BatteryLevelReceiver();

	@Override
	public void onCreate() {
		super.onCreate();
		lockWatch = new LockWatch(this);
		Room.keepFor(Thread.currentThread());

		if (BuildConfig.DEBUG) {
			StrictMode.setThreadPolicy(
					new StrictMode.ThreadPolicy.Builder()
							.detectAll()
							.penaltyLog()
							.build());

			StrictMode.setVmPolicy(
					new StrictMode.VmPolicy.Builder()
							.detectLeakedSqlLiteObjects()
							.penaltyLog()
							.penaltyDeath()
							.build());
		}

		DebugTools.set();
		preferences.init(this);
		// Before anything reads the markers.
		CrashMarks.judge(this, preferences);
		// Initialize the singleton instance for the application lifecycle.
		// Other components will get this instance via Database.getInstance().
		Database.getInstance(this);

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			registerActivityLifecycleCallbacks(new DeviceColours());
		}

		registerBatteryReceiver();
	}

	@Override
	public void onTrimMemory(int level) {
		super.onTrimMemory(level);
		// Not as the app only goes out of sight.
		if (level == TRIM_MEMORY_RUNNING_CRITICAL ||
				level >= TRIM_MEMORY_BACKGROUND) {
			Keep.trimMemory();
		}
	}

	// In code, as ACTION_BATTERY_CHANGED never reaches a receiver of the
	// manifest, on any version.
	private void registerBatteryReceiver() {
		IntentFilter filter = new IntentFilter();
		filter.addAction(Intent.ACTION_BATTERY_LOW);
		filter.addAction(Intent.ACTION_BATTERY_OKAY);
		filter.addAction(Intent.ACTION_BATTERY_CHANGED);
		filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
		registerReceiver(batteryLevelReceiver, filter);
		BatteryLevelReceiver.readBatterySaver(this);
		// Note it's not required to unregister the receiver because it
		// needs to be there as long as this application is running.
	}
}
