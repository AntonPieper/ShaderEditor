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
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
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
		int revision = document.revision();
		Document.Selection selection = document.selection();
		ProjectPath path = file.getPath();
		LibraryAdding.Edited edited = AddingLibrary.edited(file.getProject());
		ToLibrary[] cut = {null};
		ProjectStore[] store = {null};
		LibraryAdding.Home[] home = {null};
		boolean[] shows = {false};
		List<String> names = new ArrayList<>(NewFile.LIBRARY_NAMES);
		names.add("lib");
		// What the library is written into, and what is there and in the
		// project.
		holds.projects().change(mine, files -> {
			store[0] = files;
			cut[0] = ToLibrary.of(text, selection.start(), selection.end());
			if (cut[0].problem() != ToLibrary.Problem.NONE) {
				return new ProjectStore.Done(null);
			}
			if (files.list(null) instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					names.add(entry.name());
				}
			}
			ProjectStore own = file.getProject().files();
			String vertex = ShaderLanguage.vertexOf(path.toString());
			shows[0] = vertex != null && !own.exists(ProjectPath.of(vertex));
			try {
				home[0] = LibraryAdding.home(own, path, name(cut[0]));
				if (home[0] == null) {
					names.addAll(LibraryAdding.names(own, path, edited));
				} else if (in.equals(mine)) {
					// Its own folder is not there yet.
					names.add(home[0].main().getFolder());
				}
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.getMessage());
			}
		}, change -> {
			reading = false;
			String problem = problem(cut[0]);
			if (problem != null) {
				Message.show(activity, problem);
			} else if (change instanceof ProjectStore.Refused refused) {
				fail(name(cut[0]), refused.reason());
			} else if (!activity.isFinishing() && !activity.isDestroyed()) {
				close();
				sheet = LibrarySheet.name(activity, new Naming(names),
						name(cut[0]), path.getFileName(), cut[0].functions(),
						home[0], name -> {
							var own = new LibraryAdding.Own(
									new LibraryAdding.Source(store[0],
											ProjectPath.of(name), name, null,
											in.equals(mine), Set.of()),
									cut[0].file(name),
									shows[0] ? cut[0].main(name) : null);
							ProjectFile now = shown.get();
							if (now == null || now.getProject() !=
									file.getProject() ||
									!now.getPath().equals(path) ||
									document.revision() != revision) {
								fail(name, path + " was changed");
								return;
							}
							adding.add(in, now.getProject(), path, home[0],
									own.source(), List.of(own.file()),
									new AddingLibrary.Made(mine, own, cut[0],
											document));
						});
			}
		});
	}

	// The name suggested: that of its first function.
	@NonNull
	private static String name(@NonNull ToLibrary cut) {
		String first = cut.functions().get(0);
		return first.substring(0, first.length() - 2);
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
			case NEEDS -> activity.getString(R.string.to_library_needs, names);
		};
	}
}
