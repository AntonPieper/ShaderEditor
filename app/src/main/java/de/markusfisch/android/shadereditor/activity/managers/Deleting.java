package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * Deletes files and folders through their project, which deletes no
 * unsaved text it was not asked to: when files there have some, they
 * are named in one question, and only a yes deletes them, with the text
 * they had when asked. Text typed meanwhile asks again. Call it on the
 * main thread, once the deletion itself is decided: confirmed, or of a
 * file that needs no question.
 */
final class Deleting {
	private Deleting() {
	}

	/**
	 * Delete what is at paths, called name; done gets what became of each,
	 * and is not called when the user kept the unsaved text: all stays then.
	 */
	static void delete(@NonNull Context context, @NonNull ProjectHolds holds,
			@NonNull OpenProject project, @NonNull List<ProjectPath> paths,
			@NonNull String name,
			@NonNull Consumer<Map<ProjectPath, OpenProject.Moved>> done) {
		ask(context, holds, project, paths, name, Map.of(),
				new LinkedHashMap<>(), done);
	}

	// left: what is still to go; discard: the unsaved text that may.
	private static void ask(@NonNull Context context,
			@NonNull ProjectHolds holds, @NonNull OpenProject project,
			@NonNull List<ProjectPath> left, @NonNull String name,
			@NonNull Map<ProjectPath, Integer> discard,
			@NonNull Map<ProjectPath, OpenProject.Moved> results,
			@NonNull Consumer<Map<ProjectPath, OpenProject.Moved>> done) {
		// The editor lets its project go with the file, before it answers.
		holds.hold(project);
		project.unsaved(left, unsaved -> {
			if (discard.entrySet().containsAll(unsaved.texts().entrySet())) {
				delete(context, holds, project, left, 0, name, discard,
						results, done);
				return;
			}
			holds.release(project);
			question(context, project, unsaved, name, () -> ask(context, holds,
					project, left, name, unsaved.texts(), results, done), () -> {
						// Typed while the others went, which can come back.
						if (!results.isEmpty()) {
							done.accept(results);
						}
					});
		});
	}

	private static void delete(@NonNull Context context,
			@NonNull ProjectHolds holds, @NonNull OpenProject project,
			@NonNull List<ProjectPath> paths, int i, @NonNull String name,
			@NonNull Map<ProjectPath, Integer> discard,
			@NonNull Map<ProjectPath, OpenProject.Moved> results,
			@NonNull Consumer<Map<ProjectPath, OpenProject.Moved>> done) {
		if (i == paths.size()) {
			// Before the project may close: done may let its Undo go.
			done.accept(results);
			holds.release(project);
			return;
		}
		project.delete(paths.get(i), discard, moved -> {
			if (moved instanceof OpenProject.Unsaved) {
				holds.release(project);
				ask(context, holds, project, paths.subList(i, paths.size()),
						name, discard, results, done);
				return;
			}
			results.put(paths.get(i), moved);
			delete(context, holds, project, paths, i + 1, name, discard,
					results, done);
		});
	}

	private static void question(@NonNull Context context,
			@NonNull OpenProject project,
			@NonNull OpenProject.Unsaved unsaved, @NonNull String name,
			@NonNull Runnable yes, @NonNull Runnable no) {
		List<String> names = new ArrayList<>();
		for (ProjectPath file : unsaved.texts().keySet()) {
			names.add(file.toString());
		}
		Collections.sort(names);
		int count = names.size();
		String message = context.getResources().getQuantityString(
				R.plurals.nav_delete_unsaved, count, count,
				TextUtils.join(", ", names));
		// What another app wrote there goes too, unseen.
		List<String> changed = new ArrayList<>();
		for (ProjectPath file : project.conflicts().keySet()) {
			if (unsaved.texts().containsKey(file) &&
					project.seen(file) != null) {
				changed.add(file.toString());
			}
		}
		if (!changed.isEmpty()) {
			Collections.sort(changed);
			message += "\n\n" + context.getString(
					R.string.nav_delete_changed,
					TextUtils.join(", ", changed));
		}
		new MaterialAlertDialogBuilder(context)
				.setTitle(context.getString(R.string.delete_shader_title,
						name))
				.setMessage(message)
				.setPositiveButton(R.string.nav_delete, (d, which) -> yes.run())
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> no.run())
				.setOnCancelListener(d -> no.run())
				.show();
	}
}
