package de.markusfisch.android.shadereditor.activity;

import androidx.annotation.NonNull;

import java.util.List;

/**
 * Which of the app's tasks is the main screen, whatever is on top of it.
 * A launcher entry starts the app in a task of its own, so the running
 * one is found by what started it: MainActivity, or a launcher entry
 * (the task of a version before the icons were aliases has one).
 */
final class MainTask {
	/** A task of the app, as getAppTasks() describes it. */
	record Task(int id, @NonNull String component, boolean launcher) {
	}

	private MainTask() {
	}

	/** The task to bring to the front, or -1 when there is none. */
	static int find(@NonNull List<Task> tasks, int ownId,
			@NonNull String mainActivity) {
		for (Task task : tasks) {
			if (task.id() != ownId &&
					(task.component().equals(mainActivity) ||
							task.launcher())) {
				return task.id();
			}
		}
		return -1;
	}
}
