package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.os.Bundle;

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
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.widget.LibrarySheet;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Extract: from what is selected in the editor to a new file beside the
 * shader, or to a library of one's own beside one's shaders, which the
 * shader then has a copy of ({@link AddingLibrary}). Main thread only.
 */
final class MovingToLibrary {
	private static final String STATE = "to_library";
	private static final String FROM = "from";
	private static final String TO = "to";
	private static final String FUNCTIONS = "functions";

	private final Activity activity;
	private final ProjectHolds holds;
	private final Supplier<String> key;
	private final Supplier<ProjectFile> shown;
	private final AddingLibrary adding;
	final ReturningSheet sheet;
	// A second tap while the first is read opens no second sheet.
	private boolean reading;

	MovingToLibrary(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull Supplier<String> key,
			@NonNull Supplier<ProjectFile> shown,
			@NonNull AddingLibrary adding, @NonNull Runnable changed) {
		sheet = new ReturningSheet(STATE, changed);
		this.activity = activity;
		this.holds = holds;
		this.key = key;
		this.shown = shown;
		this.adding = adding;
	}

	// A file is shown: what was asked of it before a turn is asked again,
	// if its functions are still there; the sheet of another file goes.
	void resume(@NonNull ProjectFile file) {
		String path = key.get() + "/" + file.getPath();
		if (sheet.isOver(path)) {
			return;
		}
		sheet.close();
		Bundle again = sheet.left();
		Document document = file.getProject().document(file.getPath());
		if (again == null || document == null ||
				!path.equals(again.getString(ReturningSheet.PATH)) ||
				again.getInt(TO) > document.text().length() ||
				!ask(again.getInt(FROM), again.getInt(TO), again)) {
			sheet.forget();
		}
	}

	void start() {
		ProjectFile file = shown.get();
		Document document = file != null
				? file.getProject().document(file.getPath()) : null;
		if (document != null) {
			ask(document.selection().start(), document.selection().end(),
					null);
		}
	}

	// Return whether the file is read for a sheet.
	private boolean ask(int from, int to, @Nullable Bundle again) {
		ProjectFile file = shown.get();
		String in = key.get();
		String mine = holds.projects().libraryKey();
		Document document = file != null
				? file.getProject().document(file.getPath()) : null;
		if (document == null || in == null || mine == null || reading) {
			return false;
		}
		reading = true;
		String text = document.text().toString();
		int revision = document.revision();
		ProjectPath path = file.getPath();
		LibraryAdding.Edited edited = AddingLibrary.edited(file.getProject());
		Set<ProjectPath> unsaved = file.getProject().unsaved();
		ToLibrary[] out = {null};
		ToLibrary[] cut = {null};
		List<String> beside = new ArrayList<>();
		Said[] noFile = {null};
		Said[] refusal = {null};
		ProjectStore[] store = {null};
		LibraryAdding.Home[] home = {null};
		boolean[] shows = {false};
		List<String> names = new ArrayList<>(NewFile.LIBRARY_NAMES);
		names.add("lib");
		// What the library is written into, and what is there and in the
		// project.
		holds.projects().change(mine, files -> {
			store[0] = files;
			out[0] = ToLibrary.file(text, from, to,
					ShaderLanguage.passOf(path.toString()) != null);
			if (out[0].problem() != ToLibrary.Problem.NONE) {
				return new ProjectStore.Done(null);
			}
			ProjectStore own = file.getProject().files();
			try {
				beside.addAll(LibraryAdding.beside(own, path));
			} catch (LibraryAdding.Refused e) {
				// As beside a text of an update that waits.
				noFile[0] = e.said();
			}
			for (ProjectPath other : unsaved) {
				// Unsaved text of a file that is gone still has its name.
				if (other.getFolder().equals(path.getFolder())) {
					beside.add(other.getFileName());
				}
			}
			cut[0] = ToLibrary.of(text, from, to);
			if (cut[0].problem() != ToLibrary.Problem.NONE) {
				return new ProjectStore.Done(null);
			}
			if (files.list(null) instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					names.add(entry.name());
				}
			}
			String vertex = ShaderLanguage.vertexOf(path.toString());
			shows[0] = vertex != null && !own.exists(ProjectPath.of(vertex));
			try {
				home[0] = LibraryAdding.home(own, path, cut[0].name());
				if (home[0] == null) {
					names.addAll(LibraryAdding.names(own, path, edited));
				} else if (in.equals(mine)) {
					// Its own folder is not there yet.
					names.add(home[0].main().getFolder());
				}
			} catch (LibraryAdding.Refused e) {
				refusal[0] = e.said();
			}
			return new ProjectStore.Done(null);
		}, change -> {
			reading = false;
			ProjectFile current = shown.get();
			// Not over another file than the one chosen from.
			boolean there = current != null &&
					current.getProject() == file.getProject() &&
					current.getPath().equals(path);
			if (!there || again != null &&
					(document.revision() != revision ||
							!out[0].functions().equals(again
									.getStringArrayList(FUNCTIONS)))) {
				sheet.forget();
				return;
			}
			String problem = problem(out[0]);
			String why = cut[0] == null ? null : problem(cut[0]);
			if (refusal[0] != null) {
				why = activity.getString(R.string.library_cannot_add,
						cut[0].name(), SaidWords.of(activity, refusal[0]));
			}
			String beyond = noFile[0] == null ? null : activity.getString(
					R.string.nav_cannot_create, out[0].name() +
							ShaderLanguage.INCLUDE,
					SaidWords.of(activity, noFile[0]));
			if (problem != null) {
				Message.show(activity, problem);
			} else if (beyond != null && why != null) {
				Message.show(activity, beyond);
			} else if (document.revision() != revision) {
				// Typed meanwhile: what was chosen is not there to move.
				fail(out[0].name(), path + " was changed");
			} else if (!activity.isFinishing() && !activity.isDestroyed()) {
				sheet.close();
				Naming files = new Naming(beside);
				Naming libraries = new Naming(names);
				BottomSheetDialog dialog = LibrarySheet.name(activity,
						new LibrarySheet.Into(files, files.unused(
								out[0].name(), ShaderLanguage.INCLUDE),
								out[0].functions(), beyond),
						new LibrarySheet.Into(libraries, libraries.unused(
								out[0].name(), ""), cut[0].functions(), why),
						path.getFileName(), home[0], (name, library) -> {
							ProjectFile now = shown.get();
							if (now == null || now.getProject() !=
									file.getProject() ||
									!now.getPath().equals(path) ||
									document.revision() != revision) {
								fail(name, path + " was changed");
								return;
							} else if (!library) {
								String folder = path.getFolder();
								adding.takeOut(in, now.getProject(), path,
										ProjectPath.of((folder.isEmpty() ? ""
												: folder + "/") + name),
										out[0], document);
								return;
							}
							var own = new LibraryAdding.Own(
									new LibraryAdding.Source(store[0],
											ProjectPath.of(name), name, null,
											in.equals(mine), Set.of()),
									cut[0].file(name),
									shows[0] ? cut[0].main(name) : null);
							adding.add(in, now.getProject(), path, home[0],
									own.source(), List.of(own.file()),
									new AddingLibrary.Made(mine, own, cut[0],
											document));
						});
				Bundle asked = new Bundle();
				asked.putString(ReturningSheet.PATH, in + "/" + path);
				asked.putInt(FROM, from);
				asked.putInt(TO, to);
				asked.putStringArrayList(FUNCTIONS,
						new ArrayList<>(out[0].functions()));
				sheet.show(dialog, asked);
			}
		});
		return true;
	}

	private void fail(@NonNull String name, @NonNull String reason) {
		Message.show(activity, activity.getString(
				R.string.library_cannot_add, name, reason));
	}

	// Why the selection cannot go, or null.
	@Nullable
	private String problem(@NonNull ToLibrary cut) {
		String names = String.join(", ", cut.names());
		return switch (cut.problem()) {
			case NONE -> null;
			case NO_FUNCTION -> activity.getString(R.string.to_library_none);
			case UNREAD -> activity.getString(R.string.to_library_unread);
			case LARGE -> activity.getString(R.string.names_too_large);
			case STAYS -> activity.getString(R.string.to_library_stays, names);
			case NEEDS -> activity.getString(R.string.to_library_needs, names);
		};
	}
}
