package de.markusfisch.android.shadereditor.activity;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

public class StartActivity extends AppCompatActivity {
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
			finish();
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
}
