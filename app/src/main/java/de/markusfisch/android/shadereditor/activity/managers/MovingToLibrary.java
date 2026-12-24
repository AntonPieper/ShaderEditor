package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Supplier;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.ToLibrary;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.widget.LibrarySheet;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * To library: from the functions selected in the editor to a library of
 * one's own beside one's shaders, which the shader then has a copy of
 * ({@link AddingLibrary}). Main thread only.
 */
final class MovingToLibrary {
	private final Activity activity;
	private final ProjectHolds holds;
	private final Supplier<String> key;
	private final Supplier<ProjectFile> shown;
	private final AddingLibrary adding;
	@Nullable
	private BottomSheetDialog sheet;
	// A second tap while the first is read opens no second sheet.
	private boolean reading;

	MovingToLibrary(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull Supplier<String> key,
			@NonNull Supplier<ProjectFile> shown,
			@NonNull AddingLibrary adding) {
		this.activity = activity;
		this.holds = holds;
		this.key = key;
		this.shown = shown;
		this.adding = adding;
	}

	void close() {
		if (sheet != null) {
			sheet.dismiss();
		}
	}

	void start() {
		ProjectFile file = shown.get();
		String in = key.get();
		String mine = holds.projects().libraryKey();
		Document document = file != null
				? file.getProject().document(file.getPath()) : null;
		if (document == null || in == null || mine == null || reading) {
			return;
		}
		reading = true;
		String text = document.text().toString();
		Document.Selection selection = document.selection();
		ToLibrary[] cut = {null};
		ProjectStore[] store = {null};
		List<String> names = new ArrayList<>(NewFile.LIBRARY_NAMES);
		names.add("lib");
		// What the library is written into, and what is there.
		holds.projects().change(mine, files -> {
			store[0] = files;
			cut[0] = ToLibrary.of(text, selection.start(), selection.end());
			if (files.list(null) instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					names.add(entry.name());
				}
			}
			return new ProjectStore.Done(null);
		}, done -> {
			reading = false;
			String problem = problem(cut[0]);
			if (problem != null) {
				Message.show(activity, problem);
			} else {
				ask(file, in, mine, store[0], cut[0], names);
			}
		});
	}

	private void ask(@NonNull ProjectFile file, @NonNull String in,
			@NonNull String mine, @NonNull ProjectStore store,
			@NonNull ToLibrary cut, @NonNull List<String> names) {
		LibraryAdding.Edited edited = AddingLibrary.edited(file.getProject());
		LibraryAdding.Home[] home = {null};
		String first = cut.functions().get(0);
		String suggested = first.substring(0, first.length() - 2);
		holds.projects().change(in, files -> {
			try {
				home[0] = LibraryAdding.home(files, file.getPath(), suggested);
				if (home[0] == null) {
					names.addAll(LibraryAdding.names(files, file.getPath(),
							edited));
				} else if (in.equals(mine)) {
					// Its own folder is not there yet.
					String folder = home[0].main().getFolder();
					if (folder.indexOf('/') < 0) {
						names.add(folder);
					}
				}
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.getMessage());
			}
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				fail(suggested, refused.reason());
			} else if (!activity.isFinishing() && !activity.isDestroyed()) {
				close();
				sheet = LibrarySheet.name(activity, new Naming(names),
						suggested, file.getPath().getFileName(),
						cut.functions(), home[0], name -> move(file, in,
								home[0], new AddingLibrary.Made(mine,
								new LibraryAdding.Own(new LibraryAdding.Source(
										store, ProjectPath.of(name), name,
										null, in.equals(mine), Set.of()),
										cut.file(name)), cut)));
			}
		});
	}

	private void move(@NonNull ProjectFile file, @NonNull String in,
			@Nullable LibraryAdding.Home home,
			@NonNull AddingLibrary.Made made) {
		ProjectFile now = shown.get();
		if (now != null && now.getProject() == file.getProject() &&
				now.getPath().equals(file.getPath())) {
			adding.move(in, now.getProject(), now.getPath(), home, made);
		} else {
			fail(made.own().source().name(), file.getPath() + " was closed");
		}
	}

	private void fail(@NonNull String name, @NonNull String reason) {
		Message.show(activity, activity.getString(
				R.string.library_cannot_add, name, reason));
	}

	// Why the selection is no library, or null.
	@Nullable
	private String problem(@NonNull ToLibrary cut) {
		String names = String.join(", ", cut.names());
		return switch (cut.problem()) {
			case NONE -> null;
			case NO_FUNCTION -> activity.getString(R.string.to_library_none);
			case UNREAD -> activity.getString(R.string.to_library_unread);
			case STAYS -> activity.getString(R.string.to_library_stays, names);
			case NEEDS -> activity.getString(R.string.to_library_needs,
					cut.by(), names);
		};
	}
}
