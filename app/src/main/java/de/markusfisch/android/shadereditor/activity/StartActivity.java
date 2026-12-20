package de.markusfisch.android.shadereditor.activity;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;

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
		var manager = getSystemService(ActivityManager.class);
		var tasks = new ArrayList<MainTask.Task>();
		var appTasks = manager.getAppTasks();
		for (ActivityManager.AppTask appTask : appTasks) {
			var info = appTask.getTaskInfo();
			Intent base = info.baseIntent;
			if (base != null && base.getComponent() != null) {
				tasks.add(new MainTask.Task(info.persistentId,
						base.getComponent().getClassName(),
						base.hasCategory(Intent.CATEGORY_LAUNCHER)));
			}
		}
		int id = MainTask.find(tasks, getTaskId(),
				MainActivity.class.getName());
		for (ActivityManager.AppTask appTask : appTasks) {
			if (appTask.getTaskInfo().persistentId == id) {
				try {
					appTask.moveToFront();
					return true;
				} catch (RuntimeException e) {
					// The task ended meanwhile.
					return false;
				}
			}
		}
		return false;
	}
}
