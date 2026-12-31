package de.markusfisch.android.shadereditor.service;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

import de.markusfisch.android.shadereditor.R;

public class NotificationService extends NotificationListenerService {
	// The setting that names the services that may listen.
	public static final String ACCESS = "enabled_notification_listeners";
	// Read by the GL thread.
	private static volatile int counter = 0;
	private static volatile Long lastNotificationTime = null;
	// Told, on any thread, when one of the two above changed.
	private static final Set<Runnable> listeners =
			new CopyOnWriteArraySet<>();

	@Override
	public synchronized void onNotificationPosted(StatusBarNotification sbn) {
		lastNotificationTime = sbn.getPostTime();
		list(getActiveNotifications());
		tell();
	}

	@Override
	public synchronized void onNotificationRemoved(StatusBarNotification sbn) {
		list(getActiveNotifications());
		tell();
	}

	@Override
	public void onListenerConnected() {
		invalidate();
	}

	@Override
	public void onListenerDisconnected() {
		counter = 0;
		lastNotificationTime = null;
		NotificationList.sync(Collections.emptyList());
		tell();
	}

	// Also where Android 6 takes the access away: it does not disconnect.
	@Override
	public void onDestroy() {
		NotificationList.sync(Collections.emptyList());
		tell();
		super.onDestroy();
	}

	private static void list(@NonNull StatusBarNotification[] active) {
		counter = active.length;
		var all = new ArrayList<NotificationList.Standing>();
		for (var sbn : active) {
			var notification = sbn.getNotification();
			all.add(new NotificationList.Standing(sbn.getKey(),
					notification.color, sbn.isOngoing(),
					sbn.getPostTime()));
		}
		NotificationList.sync(all);
	}

	private static void tell() {
		for (var listener : listeners) {
			listener.run();
		}
	}

	private void invalidate() {
		requirePermissions(this);
		StatusBarNotification[] notifications = getActiveNotifications();
		Long lastTime;
		synchronized (this) {
			lastTime = lastNotificationTime;
		}
		for (StatusBarNotification notification : notifications) {
			long time = notification.getPostTime();
			if (lastTime == null || time > lastTime) {
				lastTime = time;
			}
		}
		synchronized (this) {
			lastNotificationTime = lastTime;
		}
		list(notifications);
		tell();
	}

	public static void requirePermissions(@NonNull Context context) {
		if (isPermissionRequired(context)) {
			requestNotificationPermission(context);
		}
	}

	public static boolean isPermissionRequired(@NonNull Context context) {
		ComponentName cn = new ComponentName(context, NotificationService.class);
		String flat = Settings.Secure.getString(context.getContentResolver(),
				ACCESS);
		final boolean enabled = flat != null && flat.contains(cn.flattenToString());
		return !enabled;
	}

	private static void requestNotificationPermission(@NonNull Context context) {
		if (!(context instanceof Activity activity)) {
			return;
		}
		new Handler(Looper.getMainLooper()).post(() -> {
			if (activity.isFinishing() || activity.isDestroyed()) {
				return;
			}
			new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.enable_notification_listener_title)
				.setMessage(R.string.enable_notification_listener)
				.setPositiveButton(R.string.go_to_settings, (dialog, id) -> {
					Intent intent = new Intent("android.settings" +
							".ACTION_NOTIFICATION_LISTENER_SETTINGS");
					context.startActivity(intent);
				})
				.setNegativeButton(android.R.string.cancel, (dialog, id) -> dialog.dismiss())
				.show();
		});
	}

	public static void addListener(@NonNull Runnable listener) {
		listeners.add(listener);
	}

	public static void removeListener(@NonNull Runnable listener) {
		listeners.remove(listener);
	}

	public static int getCount() {
		return counter;
	}

	@Nullable
	public static Long getLastNotificationTime() {
		return lastNotificationTime;
	}
}
