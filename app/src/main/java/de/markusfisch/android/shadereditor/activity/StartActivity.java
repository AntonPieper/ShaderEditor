package de.markusfisch.android.shadereditor.activity;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

public class StartActivity extends AppCompatActivity {
	// Whether it only waits for its window to go.
	private boolean goesOnFocus;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);

		// It's important _not_ to inflate a layout file here
		// because that would happen after the app is fully
		// initialized what is too late.

		// A launch into the task where the app already runs, with an
		// intent other than the one that started the task (as some
		// launchers and the shell send), would put a second main
		// screen on top. Show the running one instead.
		if (!isTaskRoot() &&
				Intent.ACTION_MAIN.equals(getIntent().getAction())) {
			// If that one has to be made anew (the process was gone), only
			// once this window has the focus, and so has replaced its
			// start window. Android 16 gives a start window that still
			// stands to the screen below, which then counts as visible
			// through it alone and is hidden by the next turn, until Home
			// (ActivityRecord.postWindowRemoveStartingWindowCleanup).
			if (MainActivity.isAlive()) {
				finish();
			} else {
				goesOnFocus = true;
			}
			return;
		}

		// Every launcher entry is an alias of this activity, and Android
		// removes a task whose base intent names a component that was
		// just disabled, which a choice of another icon does. CLEAR_TASK
		// makes MainActivity the root of the task, and
		// relinquishTaskIdentity in the manifest, which every alias
		// takes over, lets the task take its base intent from there, so
		// the choice leaves the task alone; RESET marks the task as
		// started from its front door, so that a later tap on any entry
		// only brings it forward as it is.
		startActivity(new Intent(this, MainActivity.class)
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK |
						Intent.FLAG_ACTIVITY_CLEAR_TASK |
						Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
		finish();
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		if (hasFocus && goesOnFocus) {
			finish();
		}
	}
}
