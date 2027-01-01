package de.markusfisch.android.shadereditor.app;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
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
		// Not told apart by the clock, which may have been set back. A
		// marker of an earlier build notes no build, so is of another.
		boolean updated = Preferences.updatedAt(context) !=
				preferences.getPendingCrashBuild();
		if (pid != Process.myPid() && !endedByShader(context, pid,
				preferences.getPendingCrashSince(), updated)) {
			preferences.setPendingCrashShaderId(0);
			preferences.setPendingCrashFile("");
		}
	}

	// pid and since are 0 for a marker of an earlier build.
	private static boolean endedByShader(Context context, int pid,
			long since, boolean updated) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			ApplicationExitInfo exit = exitOf(context, pid);
			// One from before the marker is of an earlier process with the
			// same pid, as after a reboot.
			if (exit != null && exit.getTimestamp() >= since) {
				return isShaders(exit, since, updated);
			}
		}
		// Nothing says why it ended: only an update is told apart. A crash
		// right before one is caught at the next.
		return !updated;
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
	private static boolean isShaders(ApplicationExitInfo exit, long since,
			boolean updated) {
		return switch (exit.getReason()) {
			// Its program, the driver's too; a driver that hangs the app; a
			// kill by signal, as of the kernel out of memory; the memory or
			// processor time a huge or endless shader takes, the marker
			// standing only while the app is in front; a driver that gives
			// up by ending the process; and what Android itself cannot tell.
			// 17 is REASON_MEMORY_LIMITER, from Android 17 QPR2 on.
			case ApplicationExitInfo.REASON_CRASH,
					ApplicationExitInfo.REASON_CRASH_NATIVE,
					ApplicationExitInfo.REASON_ANR,
					ApplicationExitInfo.REASON_SIGNALED,
					ApplicationExitInfo.REASON_LOW_MEMORY,
					ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
					ApplicationExitInfo.REASON_EXIT_SELF,
					ApplicationExitInfo.REASON_UNKNOWN, 17 -> true;
			// Before that, Android 17 tells its memory limit like this.
			case ApplicationExitInfo.REASON_OTHER ->
					String.valueOf(exit.getDescription()).contains("MemoryLimiter");
			// Swiped away or force stopped, which an update also is before
			// Android 14: the shader's only when it held up the app.
			case ApplicationExitInfo.REASON_USER_REQUESTED ->
					since > 0 && exit.getTimestamp() - since >= STUCK_MS &&
							!updated;
			default -> false;
		};
	}
}
