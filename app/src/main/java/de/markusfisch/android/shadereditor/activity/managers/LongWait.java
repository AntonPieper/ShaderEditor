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
 * does not turn, as a screen made again would not hear of the end. Main
 * thread only, but for {@link #isCancelled}.
 */
final class LongWait {
	private final AppCompatActivity activity;
	private final String title;
	private final Runnable cancel;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final Runnable open = this::open;
	private volatile boolean cancelled;
	@Nullable
	private AlertDialog dialog;
	private int orientation;

	LongWait(@NonNull AppCompatActivity activity, int title,
			@NonNull Runnable cancel) {
		this.activity = activity;
		this.title = activity.getString(title);
		this.cancel = cancel;
	}

	/** Shows it after a moment, unless it was ended by then. */
	void show() {
		if (!cancelled && dialog == null) {
			main.removeCallbacks(open);
			main.postDelayed(open, WaitDialog.SHOW_AFTER_MILLIS);
		}
	}

	private void open() {
		if (activity.isFinishing() || activity.isDestroyed()) {
			return;
		}
		dialog = WaitDialog.show(activity, title, this::cancel);
		// A tap beside it would throw away a minute of work.
		dialog.setCanceledOnTouchOutside(false);
		if (dialog.getWindow() != null) {
			dialog.getWindow().addFlags(
					WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		}
		orientation = activity.getRequestedOrientation();
		activity.setRequestedOrientation(
				ActivityInfo.SCREEN_ORIENTATION_LOCKED);
	}

	/** Gives up what is waited for. */
	void cancel() {
		if (!cancelled) {
			cancelled = true;
			end();
			cancel.run();
		}
	}

	boolean isCancelled() {
		return cancelled;
	}

	/** Nothing is waited for now. */
	void end() {
		main.removeCallbacks(open);
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
			activity.setRequestedOrientation(orientation);
		}
	}
}
