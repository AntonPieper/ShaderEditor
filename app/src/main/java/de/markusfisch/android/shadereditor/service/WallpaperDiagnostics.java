package de.markusfisch.android.shadereditor.service;

import android.content.Context;

import androidx.annotation.NonNull;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.widget.SaidWords;

// What a wallpaper says about its shader: its errors, with where they
// are. An error means it shows the last shader that worked, or nothing.
// Warnings are not said: nobody can act on them from the home screen,
// and a shader that runs would say them each time the wallpaper starts.
final class WallpaperDiagnostics {
	private WallpaperDiagnostics() {
	}

	@NonNull
	static String text(@NonNull Context context,
			@NonNull List<ProjectDiagnostic> diagnostics) {
		var text = new StringBuilder();
		for (var diagnostic : diagnostics) {
			if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR) {
				// Restarting the app need not end a set wallpaper.
				append(text, SaidWords.line(context, diagnostic).replace(
						context.getString(R.string.said_restart_step), ""));
			}
		}
		return text.toString();
	}

	private static void append(@NonNull StringBuilder text,
			@NonNull String line) {
		if (text.length() > 0) {
			text.append('\n');
		}
		text.append(line);
	}
}
