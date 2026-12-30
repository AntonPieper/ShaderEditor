package de.markusfisch.android.shadereditor.app;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.FullScreen;
import leakcanary.LeakCanary;

/** What the tools that only debug builds carry are told at the start. */
final class DebugTools {
	// LeakCanary asks to send notifications when it first has one to
	// show, over whatever is being done. What it finds is still in its
	// own list of leaks.
	static void set(@NonNull Application app) {
		LeakCanary.setConfig(LeakCanary.getConfig().newBuilder()
				.showNotifications(false)
				.build());
		listenForFilm(app);
	}

	// Until Share offers it: "adb shell am broadcast -a film" films what the
	// editor's screen shows, in Full screen.
	private static void listenForFilm(@NonNull Application app) {
		var shown = new FullScreen[1];
		app.registerActivityLifecycleCallbacks(new ActivityCallbacks() {
			@Override
			public void onActivityStarted(@NonNull Activity activity) {
				if (activity instanceof MainActivity main) {
					shown[0] = main.fullScreen();
					shown[0].filming().setOnFilm(film ->
							Log.i("Film", "made " + film));
				}
			}

			@Override
			public void onActivityStopped(@NonNull Activity activity) {
				if (activity instanceof MainActivity main &&
						shown[0] == main.fullScreen()) {
					shown[0] = null;
				}
			}
		});
		ContextCompat.registerReceiver(app, new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				Log.i("Film", "starts " + (shown[0] != null &&
						shown[0].film("film")));
			}
		}, new IntentFilter("film"), ContextCompat.RECEIVER_EXPORTED);
	}

	private abstract static class ActivityCallbacks
			implements Application.ActivityLifecycleCallbacks {
		@Override
		public void onActivityCreated(@NonNull Activity activity,
				@Nullable Bundle state) {
		}

		@Override
		public void onActivityResumed(@NonNull Activity activity) {
		}

		@Override
		public void onActivityPaused(@NonNull Activity activity) {
		}

		@Override
		public void onActivitySaveInstanceState(@NonNull Activity activity,
				@NonNull Bundle state) {
		}

		@Override
		public void onActivityDestroyed(@NonNull Activity activity) {
		}
	}
}
