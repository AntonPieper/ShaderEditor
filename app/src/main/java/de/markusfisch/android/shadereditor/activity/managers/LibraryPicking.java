package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Supplier;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.widget.LibrarySheet;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * From the library chosen on the page to the one added: for a folder of
 * one's own the drawer's chooser first, then the sheet that says what
 * comes. Main thread only.
 */
final class LibraryPicking {
	private static final String STATE = "add_library";
	private static final String PATH = "path";
	private static final String LEVEL = "level";
	private static final String NAME = "name";
	private static final String SHEET = "sheet";

	private final Activity activity;
	private final ProjectHolds holds;
	private final NavigationDrawer drawer;
	private final Supplier<ProjectFile> shown;
	private final AddingLibrary adding;
	@Nullable
	private BottomSheetDialog sheet;
	// Run when a sheet of the screen before comes back, or will not.
	private final Runnable changed;
	// What the sheet asks about, and what the one before a turn did.
	@Nullable
	private Bundle asked;
	@Nullable
	private Bundle left;

	LibraryPicking(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull NavigationDrawer drawer,
			@NonNull Supplier<ProjectFile> shown,
			@NonNull AddingLibrary adding, @NonNull Runnable changed) {
		this.changed = changed;
		this.activity = activity;
		this.holds = holds;
		this.drawer = drawer;
		this.shown = shown;
		this.adding = adding;
	}

	// name is that of one the app brings, or empty for a folder of one's
	// own; key is the folder of the file in the editor.
	void pick(@NonNull String key, @NonNull String name) {
		ProjectFile file = shown.get();
		if (file == null) {
			return;
		}
		ask(key, file, name);
	}

	void save(@NonNull Bundle state) {
		if (sheet != null && sheet.isShowing()) {
			asked.putBundle(SHEET, sheet.onSaveInstanceState());
			state.putBundle(STATE, asked);
		} else {
			state.putBundle(STATE, left);
		}
	}

	void restore(@NonNull Bundle state) {
		left(state.getBundle(STATE));
	}

	// Whether a sheet of the screen before is still to come back.
	boolean returns() {
		return left != null;
	}

	// No sheet is to come back, and none stays.
	void drop() {
		left(null);
		close();
	}

	private void left(@Nullable Bundle state) {
		left = state;
		changed.run();
	}

	// Whether the sheet stands over the file it asks about.
	private boolean isOver(@NonNull String path) {
		return sheet != null && sheet.isShowing() &&
				path.equals(asked.getString(PATH));
	}

	// A file is shown: what was asked for it before a turn is asked again;
	// the sheet of another file goes.
	void resume(@NonNull String key, @NonNull ProjectFile file) {
		String path = key + "/" + file.getPath();
		if (isOver(path)) {
			return;
		}
		close();
		if (left == null || !path.equals(left.getString(PATH))) {
			left(null);
		} else if (left.getString(LEVEL) == null) {
			ask(key, file, left.getString(NAME));
		} else {
			own(key, file, Level.of(left.getString(LEVEL)),
					left.getString(NAME));
		}
	}

	private void ask(@NonNull String key, @NonNull ProjectFile file,
			@NonNull String name) {
		asked = new Bundle();
		asked.putString(PATH, key + "/" + file.getPath());
		asked.putString(NAME, name);
		if (!name.isEmpty()) {
			look(key, file, LibraryAdding.Source.bundled(AssetProjectFiles.of(
					activity.getAssets(), LibraryAdding.BUNDLED), name),
					activity.getString(R.string.library_official));
			return;
		}
		drawer.chooseLibrary((level, folder) ->
				own(key, file, level, folder));
	}

	void close() {
		if (sheet != null) {
			sheet.dismiss();
		}
	}

	// folder is the one chosen, its name that of the folder opened where
	// it is that one.
	private void own(@NonNull String key, @NonNull ProjectFile file,
			@NonNull Level level, @NonNull String name) {
		asked = new Bundle();
		asked.putString(PATH, key + "/" + file.getPath());
		asked.putString(NAME, name);
		asked.putString(LEVEL, level.name());
		String from = level.key();
		ProjectPath folder = level.path() != null
				? ProjectPath.parse(level.path()).value() : null;
		// Its unsaved text, as the project that edits it knows it.
		holds.look(from, opened -> {
			OpenProject looked = opened.project();
			if (looked == null) {
				fail(name, String.valueOf(opened.problem()));
				left(null);
				return;
			}
			Set<ProjectPath> unsaved = new HashSet<>(looked.unsaved());
			holds.release(looked);
			boolean beside = from.equals(key);
			ProjectStore[] files = {null};
			holds.projects().change(from, store -> {
				files[0] = store;
				return new ProjectStore.Done(null);
			}, done -> look(key, file, new LibraryAdding.Source(files[0],
					folder, name, null, beside, unsaved),
					folder != null ? folder.toString() : name));
		});
	}

	// What it brings, read on the queue, then asked about; a folder of
	// one's own with nothing to choose or to know is added at once.
	private void look(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source, @NonNull String from) {
		LibraryAdding.Edited edited = AddingLibrary.edited(file.getProject());
		LibraryAdding.Look[] look = {null};
		holds.projects().change(key, store -> {
			try {
				look[0] = LibraryAdding.look(store, file.getPath(), edited,
						source);
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.getMessage());
			}
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				fail(source.name(), refused.reason());
				left(null);
				return;
			}
			if (activity.isFinishing() || activity.isDestroyed()) {
				return;
			}
			LibraryAdding.Look found = look[0];
			Bundle again = left;
			// No sheet over another file than the one it is about.
			if (!shows(file)) {
				fail(source.name(), file.getPath() + " was closed");
				left(null);
				return;
			}
			if (again == null && source.value() == null &&
					found.files().size() == 1 && found.needed().isEmpty() &&
					found.taken() == null && found.home() == null &&
					found.there() == null) {
				add(key, file, source, List.of(found.entry()), null);
				return;
			}
			sheet = LibrarySheet.show(activity, source.name(), from,
					file.getPath().getFileName(), found,
					chosen -> add(key, file, source, chosen, found.home()),
					() -> drawer.remove(key, file.getProject(), found.there()));
			if (again != null) {
				sheet.onRestoreInstanceState(again.getBundle(SHEET));
			}
			left(null);
		});
	}

	private void add(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source,
			@NonNull List<String> chosen,
			@Nullable LibraryAdding.Home home) {
		if (shows(file)) {
			ProjectFile now = shown.get();
			adding.add(key, now.getProject(), now.getPath(), home, source,
					chosen, null);
		} else {
			fail(source.name(), file.getPath() + " was closed");
		}
	}

	private boolean shows(@NonNull ProjectFile file) {
		ProjectFile now = shown.get();
		return now != null && now.getProject() == file.getProject() &&
				now.getPath().equals(file.getPath());
	}

	private void fail(@NonNull String name, @NonNull String reason) {
		Message.show(activity, activity.getString(
				R.string.library_cannot_add, name, reason));
	}
}
