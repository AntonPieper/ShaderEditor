package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Supplier;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.HashSet;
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
	@Nullable
	private BottomSheetDialog sheet;

	LibraryPicking(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull NavigationDrawer drawer,
			@NonNull Supplier<ProjectFile> shown,
			@NonNull AddingLibrary adding) {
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
		if (!name.isEmpty()) {
			look(key, file, LibraryAdding.Source.bundled(bundled(), name),
					activity.getString(R.string.library_official));
			return;
		}
		drawer.chooseLibrary(level -> own(key, file, level));
	}

	void close() {
		if (sheet != null) {
			sheet.dismiss();
		}
	}

	private ProjectStore bundled() {
		return AssetProjectFiles.of(activity.getAssets(),
				LibraryAdding.BUNDLED);
	}

	private void own(@NonNull String key, @NonNull ProjectFile file,
			@NonNull Level level) {
		String from = level.key();
		ProjectPath folder = level.path() != null
				? ProjectPath.parse(level.path()).value() : null;
		if (folder == null) {
			// The top holds everything, not one library.
			fail(activity.getString(R.string.library_mine),
					activity.getString(R.string.library_top));
			return;
		}
		// Its unsaved text, as the project that edits it knows it.
		holds.look(from, opened -> {
			OpenProject looked = opened.project();
			if (looked == null) {
				fail(folder.getFileName(), String.valueOf(opened.problem()));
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
					folder, folder.getFileName(), null, beside, unsaved),
					folder.toString()));
		});
	}

	// What it brings, read on the queue, then asked about.
	private void look(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source, @NonNull String from) {
		ProjectStore bundled = bundled();
		LibraryAdding.Look[] look = {null};
		holds.projects().change(key, store -> {
			try {
				look[0] = LibraryAdding.look(source, bundled);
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
			sheet = LibrarySheet.show(activity, source.name(), from,
					file.getPath().getFileName(), look[0], chosen -> {
						ProjectFile now = shown.get();
						if (now != null && now.getProject() ==
								file.getProject() &&
								now.getPath().equals(file.getPath())) {
							adding.add(key, now.getProject(), now.getPath(),
									source, bundled, chosen);
						} else {
							fail(source.name(),
									file.getPath() + " was closed");
						}
					});
		});
	}

	private void fail(@NonNull String name, @NonNull String reason) {
		Message.show(activity, activity.getString(
				R.string.library_cannot_add, name, reason));
	}
}
