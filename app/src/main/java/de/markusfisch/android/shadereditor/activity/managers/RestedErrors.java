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
 * one already, are told at once, as is what a text just opened brings.
 * All of it on the thread of main.
 */
public final class RestedErrors {
	/** Who knows of the typing. */
	public interface Typing {
		/** When it last typed, in uptime milliseconds. */
		long editedAt();
	}

	// Until 2026-12 nothing was built before this pause.
	static final long REST_MILLIS = 1000;

	private final Handler main;
	private final ShaderViewManager.Listener listener;
	private final Runnable tell = this::tell;
	@Nullable
	private Typing typing;
	private boolean errorTold;
	@Nullable
	private List<ProjectDiagnostic> report;

	RestedErrors(@NonNull Handler main,
			@NonNull ShaderViewManager.Listener listener) {
		this.main = main;
		this.listener = listener;
	}

	void setTyping(@NonNull Typing typing) {
		this.typing = typing;
	}

	// The newest report takes the place of one that waits.
	void report(@NonNull List<ProjectDiagnostic> infoLog) {
		main.removeCallbacks(tell);
		report = infoLog;
		tell();
	}

	// Nothing runs, or something else does: what was reported is not of it,
	// and nothing waits.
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
		long wait = typing == null ? 0 : typing.editedAt() + REST_MILLIS -
				SystemClock.uptimeMillis();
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
