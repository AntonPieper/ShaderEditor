package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Handler;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

/**
 * Calm while typing: the picture follows a short pause, but half a
 * statement does not compile. So an error where there was none is told
 * only once the typing has rested; success, and an error where there is
 * one already, are told at once. All of it on the thread of main.
 */
final class RestedErrors {
	// Until 2026-12 nothing was built before this pause.
	static final long REST_MILLIS = 1000;

	private final Handler main;
	private final ShaderViewManager.Listener listener;
	private final Runnable tell = this::tell;
	private long typed = -REST_MILLIS;
	private boolean errorTold;
	@Nullable
	private List<ProjectDiagnostic> report;

	RestedErrors(@NonNull Handler main,
			@NonNull ShaderViewManager.Listener listener) {
		this.main = main;
		this.listener = listener;
	}

	void typed() {
		typed = SystemClock.uptimeMillis();
	}

	// The newest report takes the place of one that waits.
	void report(@NonNull List<ProjectDiagnostic> infoLog) {
		main.removeCallbacks(tell);
		report = infoLog;
		tell();
	}

	// Nothing runs: nothing is reported, and nothing waits.
	void forget() {
		main.removeCallbacks(tell);
		report = null;
		errorTold = false;
	}

	private void tell() {
		if (report == null) {
			return;
		}
		boolean error = ProjectDiagnostic.anyError(report);
		long wait = typed + REST_MILLIS - SystemClock.uptimeMillis();
		// Where only Run builds, what it brings is asked for.
		if (error && !errorTold && wait > 0 &&
				ShaderEditorApp.preferences.doesRunOnChange()) {
			main.postDelayed(tell, wait);
			return;
		}
		errorTold = error;
		List<ProjectDiagnostic> told = report;
		report = null;
		listener.onInfoLog(told);
	}
}
