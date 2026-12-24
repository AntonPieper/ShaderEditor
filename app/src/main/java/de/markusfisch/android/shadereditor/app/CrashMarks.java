package de.markusfisch.android.shadereditor.app;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

import de.markusfisch.android.shadereditor.preference.Preferences;

/**
 * A crash marker is set while a shader loads, so a process that ends then
 * leaves it behind, whatever ended it: also an update, Android taking the
 * memory or a swipe. This drops the markers of an end the shader cannot
 * have caused, so only the others are taken for a crash.
 */
final class CrashMarks {
	// Without a frame for as long as Android gives an app to answer.
	static final long STUCK_MS = 5000;

	private CrashMarks() {
	}

	static void judge(@NonNull Context context,
			@NonNull Preferences preferences) {
		if (preferences.getPendingCrashShaderId() == 0 &&
				preferences.getPendingCrashFile().isEmpty()) {
			return;
		}
		int pid = preferences.getPendingCrashPid();
		if (pid != Process.myPid() && !endedByShader(context, pid,
				preferences.getPendingCrashSince())) {
			preferences.setPendingCrashShaderId(0);
			preferences.setPendingCrashFile("");
		}
	}

	// pid and since are 0 for a marker of an earlier build.
	private static boolean endedByShader(Context context, int pid,
			long since) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			ApplicationExitInfo exit = exitOf(context, pid);
			if (exit != null) {
				return isShaders(context, exit, since);
			}
		}
		// Nothing says why it ended: only an update is told apart. A crash
		// right before one is caught at the next.
		return !updatedSince(context, since);
	}

	@RequiresApi(Build.VERSION_CODES.R)
	private static ApplicationExitInfo exitOf(Context context, int pid) {
		ActivityManager manager =
				context.getSystemService(ActivityManager.class);
		for (ApplicationExitInfo exit : manager.getHistoricalProcessExitReasons(
				null, pid, 0)) {
			// Newest first.
			if (context.getPackageName().equals(exit.getProcessName())) {
				return exit;
			}
		}
		return null;
	}

	@RequiresApi(Build.VERSION_CODES.R)
	private static boolean isShaders(Context context, ApplicationExitInfo exit,
			long since) {
		return switch (exit.getReason()) {
			// Its program, the driver's too; a driver that hangs the app; a
			// kill by signal, as of the kernel out of memory; the memory or
			// processor time a huge or endless shader takes, the marker
			// standing only while the app is in front; a driver that gives
			// up by ending the process; and what Android itself cannot tell.
			case ApplicationExitInfo.REASON_CRASH,
					ApplicationExitInfo.REASON_CRASH_NATIVE,
					ApplicationExitInfo.REASON_ANR,
					ApplicationExitInfo.REASON_SIGNALED,
					ApplicationExitInfo.REASON_LOW_MEMORY,
					ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
					ApplicationExitInfo.REASON_EXIT_SELF,
					ApplicationExitInfo.REASON_UNKNOWN -> true;
			// Swiped away or force stopped, which an update also is before
			// Android 14: the shader's only when it held up the app.
			case ApplicationExitInfo.REASON_USER_REQUESTED ->
					since > 0 && exit.getTimestamp() - since >= STUCK_MS &&
							!updatedSince(context, since);
			default -> false;
		};
	}

	private static boolean updatedSince(Context context, long since) {
		try {
			return context.getPackageManager().getPackageInfo(
					context.getPackageName(), 0).lastUpdateTime > since;
		} catch (PackageManager.NameNotFoundException e) {
			return false;
		}
	}
}
