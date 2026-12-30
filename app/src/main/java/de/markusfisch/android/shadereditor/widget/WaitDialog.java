package de.markusfisch.android.shadereditor.widget;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import de.markusfisch.android.shadereditor.R;

/** Says what is waited for, with Cancel. */
public final class WaitDialog {
	/** What is done sooner shows no dialog of its own. */
	public static final int SHOW_AFTER_MILLIS = 400;

	private WaitDialog() {
	}

	@NonNull
	public static AlertDialog show(@NonNull Context context,
			@NonNull String title, @NonNull Runnable cancel) {
		LinearProgressIndicator progress =
				new LinearProgressIndicator(context);
		progress.setId(android.R.id.progress);
		progress.setIndeterminate(true);
		int margin = context.getResources().getDimensionPixelSize(
				R.dimen.se_margin_sheet);
		progress.setPadding(margin, margin, margin, 0);
		return new MaterialAlertDialogBuilder(context)
				.setTitle(title)
				.setView(progress)
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> d.cancel())
				.setOnCancelListener(d -> cancel.run())
				.show();
	}

	/** So much of it is done, of 100. */
	public static void setDone(@NonNull AlertDialog dialog, int percent) {
		LinearProgressIndicator progress = dialog.findViewById(
				android.R.id.progress);
		if (progress != null) {
			progress.setProgressCompat(percent, true);
		}
	}
}
