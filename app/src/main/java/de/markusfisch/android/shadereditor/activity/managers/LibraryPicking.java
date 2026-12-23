package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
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
	private final Activity activity;
	private final ProjectHolds holds;
	private final NavigationDrawer drawer;
	private final Supplier<ProjectFile> shown;
	private final AddingLibrary adding;
	private final Consumer<String> changed;
	@Nullable
	private BottomSheetDialog sheet;

	LibraryPicking(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull NavigationDrawer drawer,
			@NonNull Supplier<ProjectFile> shown,
			@NonNull AddingLibrary adding, @NonNull Consumer<String> changed) {
		this.activity = activity;
		this.holds = holds;
		this.drawer = drawer;
		this.shown = shown;
		this.adding = adding;
		this.changed = changed;
	}

	// name is that of one the app brings, or empty for a folder of one's
	// own; key is the folder of the file in the editor.
	void pick(@NonNull String key, @NonNull String name) {
		ProjectFile file = shown.get();
		if (file == null) {
			return;
		}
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
		String from = level.key();
		ProjectPath folder = level.path() != null
				? ProjectPath.parse(level.path()).value() : null;
		// Its unsaved text, as the project that edits it knows it.
		holds.look(from, opened -> {
			OpenProject looked = opened.project();
			if (looked == null) {
				fail(name, String.valueOf(opened.problem()));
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
				return;
			}
			if (activity.isFinishing() || activity.isDestroyed()) {
				return;
			}
			LibraryAdding.Look found = look[0];
			if (source.value() == null && found.files().size() == 1 &&
					found.needed().isEmpty() && found.taken() == null &&
					found.home() == null && found.there() == null) {
				add(key, file, source, List.of(found.entry()), null);
				return;
			}
			sheet = LibrarySheet.show(activity, source.name(), from,
					file.getPath().getFileName(), found,
					chosen -> add(key, file, source, chosen, found.home()),
					() -> drawer.remove(key, file.getProject(), found.there(),
							() -> changed.accept(key)));
		});
	}

	private void add(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source,
			@NonNull List<String> chosen,
			@Nullable LibraryAdding.Home home) {
		ProjectFile now = shown.get();
		if (now != null && now.getProject() == file.getProject() &&
				now.getPath().equals(file.getPath())) {
			if (home == null) {
				adding.add(key, now.getProject(), now.getPath(), source,
						chosen);
			} else {
				adding.moveAndAdd(key, now.getProject(), now.getPath(), home,
						source, chosen);
			}
		} else {
			fail(source.name(), file.getPath() + " was closed");
		}
	}

	private void fail(@NonNull String name, @NonNull String reason) {
		Message.show(activity, activity.getString(
				R.string.library_cannot_add, name, reason));
	}
}
