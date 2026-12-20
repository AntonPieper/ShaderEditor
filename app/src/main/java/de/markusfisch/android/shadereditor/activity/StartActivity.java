package de.markusfisch.android.shadereditor.activity;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Where every launcher entry starts. It has a task of its own (no
 * affinity, see the manifest), so it brings the running main screen to
 * the front as it was left, with what is on top of it, or starts it.
 */
public class StartActivity extends AppCompatActivity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);

		// It's important _not_ to inflate a layout file here
		// because that would happen after the app is fully
		// initialized what is too late.

		if (!moveMainTaskToFront()) {
			startActivity(new Intent(this, MainActivity.class));
		}
		finish();
	}

	private boolean moveMainTaskToFront() {
		for (ActivityManager.AppTask appTask :
				getSystemService(ActivityManager.class).getAppTasks()) {
			try {
				var info = appTask.getTaskInfo();
				Intent base = info.baseIntent;
				if (base != null && base.getComponent() != null &&
						MainTask.is(new MainTask.Task(info.persistentId,
										base.getComponent().getClassName(),
										base.hasCategory(
												Intent.CATEGORY_LAUNCHER),
										info.numActivities),
								getTaskId(), MainActivity.class.getName())) {
					appTask.moveToFront();
					return true;
				}
			} catch (IllegalArgumentException e) {
				// The platform's "task not found": it ended meanwhile.
			}
		}
		return false;
	}
}
