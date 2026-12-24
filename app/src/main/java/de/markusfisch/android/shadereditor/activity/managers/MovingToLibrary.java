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
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.LibrarySheet;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.NewSheet;

/**
 * To library: from the functions selected in the editor to a library of
 * one's own beside one's shaders, which the shader then has a copy of
 * ({@link AddingLibrary}). Main thread only.
 */
final class MovingToLibrary {
	private static final String STATE = "to_library";
	private static final String PATH = "path";
	private static final String FROM = "from";
	private static final String TO = "to";
	private static final String FUNCTIONS = "functions";
	private static final String SHEET = "sheet";
	private static final String KEYBOARD = "keyboard";

	private final Activity activity;
	private final ProjectHolds holds;
	private final Supplier<String> key;
	private final Supplier<ProjectFile> shown;
	private final AddingLibrary adding;
	@Nullable
	private BottomSheetDialog sheet;
	// A second tap while the first is read opens no second sheet.
	private boolean reading;
	// Run when a sheet of the screen before comes back, or will not.
	private final Runnable changed;
	// What the sheet asks about, and what the one before a turn did.
	@Nullable
	private Bundle asked;
	@Nullable
	private Bundle left;

	MovingToLibrary(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull Supplier<String> key,
			@NonNull Supplier<ProjectFile> shown,
			@NonNull AddingLibrary adding, @NonNull Runnable changed) {
		this.changed = changed;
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

	void save(@NonNull Bundle state) {
		if (sheet != null && sheet.isShowing()) {
			asked.putBundle(SHEET, sheet.onSaveInstanceState());
			asked.putBoolean(KEYBOARD, SoftKeyboard.isOpen(
					sheet.findViewById(R.id.library_new)));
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

	// A file is shown: what was asked of it before a turn is asked again,
	// if its functions are still there; the sheet of another file goes.
	void resume(@NonNull ProjectFile file) {
		String path = key.get() + "/" + file.getPath();
		if (isOver(path)) {
			return;
		}
		close();
		Bundle again = left;
		Document document = file.getProject().document(file.getPath());
		if (again == null || document == null ||
				!path.equals(again.getString(PATH)) ||
				again.getInt(TO) > document.text().length() ||
				!ask(again.getInt(FROM), again.getInt(TO), again)) {
			left(null);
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
			cut[0] = ToLibrary.of(text, from, to);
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
			ProjectFile current = shown.get();
			// Not over another file than the one chosen from.
			boolean there = current != null &&
					current.getProject() == file.getProject() &&
					current.getPath().equals(path);
			if (!there || again != null &&
					(change instanceof ProjectStore.Refused ||
							document.revision() != revision ||
							!cut[0].functions().equals(again
									.getStringArrayList(FUNCTIONS)))) {
				left(null);
				return;
			}
			String problem = problem(cut[0]);
			if (problem != null) {
				Message.show(activity, problem);
			} else if (change instanceof ProjectStore.Refused refused) {
				fail(name(cut[0]), refused.reason());
			} else if (document.revision() != revision) {
				// Typed meanwhile: what was chosen is not there to move.
				fail(name(cut[0]), path + " was changed");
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
				asked = new Bundle();
				asked.putString(PATH, in + "/" + path);
				asked.putInt(FROM, from);
				asked.putInt(TO, to);
				asked.putStringArrayList(FUNCTIONS,
						new ArrayList<>(cut[0].functions()));
				if (again != null) {
					sheet.onRestoreInstanceState(again.getBundle(SHEET));
					NewSheet.keyboard(sheet, again.getBoolean(KEYBOARD));
				}
				left(null);
			}
		});
		return true;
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
