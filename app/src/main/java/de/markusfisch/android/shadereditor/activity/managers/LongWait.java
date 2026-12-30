package de.markusfisch.android.shadereditor.activity.managers;

import android.content.pm.ActivityInfo;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import de.markusfisch.android.shadereditor.widget.WaitDialog;

/**
 * The wait for a state to be written or taken in: the app's dialog with
 * Cancel, once it takes a moment. While it stands the screen stays on and
 * does not turn, as a screen made again starts taking in over. Main thread
 * only.
 */
final class LongWait {
	private final AppCompatActivity activity;
	private final String title;
	private final Runnable cancel;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final Runnable open = this::open;
	@Nullable
	private AlertDialog dialog;
	// Of 100, 0 while nobody knows.
	private int done;
	// Whether the screen is held by this one: a second wait finds it held.
	private boolean holds;
	private int orientation;

	LongWait(@NonNull AppCompatActivity activity, int title,
			@NonNull Runnable cancel) {
		this.activity = activity;
		this.title = activity.getString(title);
		this.cancel = cancel;
	}

	/** Shows it after a moment, unless it was ended by then. */
	void show() {
		main.postDelayed(open, WaitDialog.SHOW_AFTER_MILLIS);
	}

	private void open() {
		if (activity.isFinishing() || activity.isDestroyed()) {
			return;
		}
		dialog = WaitDialog.show(activity, title, () -> {
			end();
			cancel.run();
		});
		// A tap beside it would throw away a minute of work.
		dialog.setCanceledOnTouchOutside(false);
		if (dialog.getWindow() != null) {
			dialog.getWindow().addFlags(
					WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		}
		setDone(done);
		orientation = activity.getRequestedOrientation();
		holds = orientation != ActivityInfo.SCREEN_ORIENTATION_LOCKED;
		activity.setRequestedOrientation(
				ActivityInfo.SCREEN_ORIENTATION_LOCKED);
	}

	/** So much is done, of 100. */
	void setDone(int percent) {
		done = percent;
		if (dialog != null && percent > 0) {
			WaitDialog.setDone(dialog, percent);
		}
	}

	/** Nothing is waited for now. */
	void end() {
		main.removeCallbacks(open);
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
			if (holds) {
				activity.setRequestedOrientation(orientation);
			}
		}
	}
}
