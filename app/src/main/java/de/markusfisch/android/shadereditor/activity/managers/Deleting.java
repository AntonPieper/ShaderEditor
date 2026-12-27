package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.util.Consumer;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * Deletes files and folders through their project, which deletes no
 * unsaved text it was not asked to: when files there have some, they
 * are named in one question, and only a yes deletes them, with the text
 * they had when asked. Text typed meanwhile asks again. Nor does it delete
 * what Undo cannot bring back unless the user was told: that is asked
 * about once the others went. All of it is one deletion with one Undo,
 * told when the last question is answered, or the screen goes under it.
 * Call it on the main thread, once the deletion itself is decided:
 * confirmed, or of a file that needs no question.
 */
final class Deleting {
	private final Context context;
	private final ProjectHolds holds;
	private final OpenProject project;
	private final String name;
	// How many are called name.
	private final int count;
	// The user was told that Undo may not bring them back.
	private boolean forGood;
	private final Consumer<Map<ProjectPath, OpenProject.Moved>> done;
	private final Map<ProjectPath, OpenProject.Moved> results =
			new LinkedHashMap<>();
	// Not deleted, as they would have no Undo.
	private final List<ProjectPath> stayed = new ArrayList<>();

	private Deleting(@NonNull Context context, @NonNull ProjectHolds holds,
			@NonNull OpenProject project, @NonNull String name, int count,
			boolean forGood,
			@NonNull Consumer<Map<ProjectPath, OpenProject.Moved>> done) {
		this.context = context;
		this.holds = holds;
		this.project = project;
		this.name = name;
		this.count = count;
		this.forGood = forGood;
		this.done = done;
	}

	/**
	 * Delete what is at paths, called name; done gets once what became of
	 * each, and is not called when all stays as the user wants it to.
	 * forGood: the user was told that Undo may not bring them back; else
	 * what it cannot is asked about.
	 */
	static void delete(@NonNull Context context, @NonNull ProjectHolds holds,
			@NonNull OpenProject project, @NonNull List<ProjectPath> paths,
			@NonNull String name, boolean forGood,
			@NonNull Consumer<Map<ProjectPath, OpenProject.Moved>> done) {
		if (project.closed()) {
			// It went while the question stood: nothing answers anymore.
			return;
		}
		// The editor lets its project go with the file, before it answers.
		holds.hold(project);
		holds.changing(project.id());
		new Deleting(context, holds, project, name, paths.size(), forGood,
				done).ask(paths, Map.of());
	}

	// left: what is still to go; discard: the unsaved text that may.
	private void ask(@NonNull List<ProjectPath> left,
			@NonNull Map<ProjectPath, Integer> discard) {
		project.unsaved(left, unsaved -> {
			if (discard.entrySet().containsAll(unsaved.texts().entrySet())) {
				delete(left, 0, discard);
				return;
			}
			question(name, unsavedText(unsaved),
					() -> ask(left, unsaved.texts()),
					// Typed while the others went, which can come back.
					() -> rest(discard));
		});
	}

	private void delete(@NonNull List<ProjectPath> paths, int i,
			@NonNull Map<ProjectPath, Integer> discard) {
		if (i == paths.size()) {
			rest(discard);
			return;
		}
		ProjectPath path = paths.get(i);
		if (ProjectPath.isHidden(path.getFileName()) && !(results.get(
				HalfUpdate.library(path)) instanceof OpenProject.Deleted)) {
			// The update of a library that stays.
			delete(paths, i + 1, discard);
			return;
		}
		FileTexts.Callback<OpenProject.Moved> next = moved -> {
			if (moved instanceof OpenProject.Unsaved) {
				ask(paths.subList(i, paths.size()), discard);
				return;
			} else if (moved instanceof OpenProject.NoUndo) {
				stayed.add(path);
			} else {
				results.put(path, moved);
			}
			delete(paths, i + 1, discard);
		};
		if (forGood) {
			project.deleteForGood(path, discard, next);
		} else {
			project.delete(path, discard, next);
		}
	}

	// Ask about those that could be undone when they were asked for, and
	// not anymore.
	private void rest(@NonNull Map<ProjectPath, Integer> discard) {
		if (stayed.isEmpty()) {
			end();
			return;
		}
		List<ProjectPath> left = new ArrayList<>(stayed);
		stayed.clear();
		int size = left.size();
		String called = size == count ? name
				: size == 1 ? left.get(0).getFileName()
				: context.getResources().getQuantityString(
						R.plurals.nav_items, size, size);
		question(called, context.getString(R.string.nav_delete_no_undo),
				() -> {
					forGood = true;
					ask(left, discard);
				}, this::end);
	}

	private void end() {
		holds.still(project.id());
		// Before the project may close: done may let its Undo go.
		if (!results.isEmpty()) {
			done.accept(results);
		}
		holds.release(project);
	}

	@NonNull
	private String unsavedText(@NonNull OpenProject.Unsaved unsaved) {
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
		return message;
	}

	// One of yes and no is run, no also where the screen goes.
	private void question(@NonNull String called, @NonNull String message,
			@NonNull Runnable yes, @NonNull Runnable no) {
		Lifecycle screen = ((LifecycleOwner) context).getLifecycle();
		if (screen.getCurrentState() == Lifecycle.State.DESTROYED) {
			// Nobody is there to ask.
			no.run();
			return;
		}
		boolean[] stands = {true};
		Consumer<Runnable> answer = then -> {
			if (stands[0]) {
				stands[0] = false;
				then.run();
			}
		};
		AlertDialog dialog = new MaterialAlertDialogBuilder(context)
				.setTitle(context.getString(R.string.delete_shader_title,
						called))
				.setMessage(message)
				.setPositiveButton(R.string.nav_delete,
						(d, which) -> answer.accept(yes))
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> answer.accept(no))
				.setOnCancelListener(d -> answer.accept(no))
				.create();
		DefaultLifecycleObserver goes = new DefaultLifecycleObserver() {
			@Override
			public void onDestroy(@NonNull LifecycleOwner owner) {
				dialog.dismiss();
				answer.accept(no);
			}
		};
		screen.addObserver(goes);
		dialog.setOnDismissListener(d -> screen.removeObserver(goes));
		dialog.show();
	}
}
