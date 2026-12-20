package de.markusfisch.android.shadereditor.activity;

import androidx.annotation.NonNull;

/**
 * Which of the app's tasks is the main screen, whatever is on top of it.
 * A launcher entry starts the app in a task of its own, so the running
 * one is found by what started it: MainActivity, or a launcher entry
 * (the task of a version before the icons were aliases has one).
 */
final class MainTask {
	/** A task of the app, as getAppTasks() describes it. */
	record Task(int id, @NonNull String component, boolean launcher,
			int activities) {
	}

	private MainTask() {
	}

	/**
	 * Whether the task is one to bring to the front. One without an
	 * activity (the user left it by Back) would only be started again
	 * from its base intent, the file it was opened with.
	 */
	static boolean is(@NonNull Task task, int ownId,
			@NonNull String mainActivity) {
		return task.id() != ownId && task.activities() > 0 &&
				(task.component().equals(mainActivity) || task.launcher());
	}
}
