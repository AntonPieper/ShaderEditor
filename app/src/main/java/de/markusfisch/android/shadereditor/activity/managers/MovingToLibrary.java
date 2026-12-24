package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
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
	private static final String IN = "in";
	private static final String PATH = "path";
	private static final String FROM = "from";
	private static final String TO = "to";
	private static final String FUNCTIONS = "functions";
	private static final String NAMES = "names";
	private static final String MAIN = "main";
	private static final String VERTEX = "vertex";
	private static final String NAME = "name";
	private static final String NAME_FROM = "name_from";
	private static final String NAME_TO = "name_to";
	private static final String KEYBOARD = "keyboard";

	// What a read of the selected functions gives.
	private static final class Found {
		final ProjectFile file;
		final String in;
		final String mine;
		final Document document;
		final int revision;
		final ArrayList<String> names = new ArrayList<>();
		ToLibrary cut;
		ProjectStore store;
		@Nullable
		LibraryAdding.Home home;
		boolean shows;
		@Nullable
		String refused;

		Found(ProjectFile file, String in, String mine, Document document,
				int revision) {
			this.file = file;
			this.in = in;
			this.mine = mine;
			this.document = document;
			this.revision = revision;
		}
	}

	private final Activity activity;
	private final ProjectHolds holds;
	private final Supplier<String> key;
	private final Supplier<ProjectFile> shown;
	private final AddingLibrary adding;
	@Nullable
	private BottomSheetDialog sheet;
	// A second tap while the first is read opens no second sheet.
	private boolean reading;
	// What the sheet asks about, as a screen made again shows it.
	@Nullable
	private Bundle asked;
	// Whether the keyboard is on its way back to the sheet.
	private boolean returning;
	// What Move does, once the file is read: after a turn the sheet is
	// up before that, and a name given meanwhile waits.
	@Nullable
	private LibrarySheet.Named move;
	@Nullable
	private String named;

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

	void save(@NonNull Bundle state) {
		if (sheet == null || !sheet.isShowing() || asked == null) {
			return;
		}
		EditText field = sheet.findViewById(R.id.library_new);
		Bundle saved = new Bundle(asked);
		saved.putString(NAME, field.getText().toString());
		saved.putInt(NAME_FROM, field.getSelectionStart());
		saved.putInt(NAME_TO, field.getSelectionEnd());
		saved.putBoolean(KEYBOARD, returning || SoftKeyboard.isOpen(field));
		state.putBundle(STATE, saved);
	}

	// Shows the sheet as the screen before left it, at once, so that no
	// key reaches the code; resume() then reads what it asks about.
	void restore(@NonNull Bundle state) {
		Bundle saved = state.getBundle(STATE);
		if (saved == null) {
			return;
		}
		String main = saved.getString(MAIN);
		show(saved, main != null ? new LibraryAdding.Home(
				ProjectPath.of(main), saved.getBoolean(VERTEX)) : null);
		EditText field = sheet.findViewById(R.id.library_new);
		field.setText(saved.getString(NAME));
		field.setSelection(saved.getInt(NAME_FROM), saved.getInt(NAME_TO));
		returning = saved.getBoolean(KEYBOARD);
		NewSheet.keyboard(sheet, returning);
	}

	// A file is shown: where the sheet's functions are not in it as they
	// were, the sheet goes, and nothing is written.
	void resume(@NonNull ProjectFile file) {
		if (sheet == null || move != null ||
				!sheet.isShowing() && named == null) {
			return;
		}
		Bundle saved = asked;
		BottomSheetDialog waiting = sheet;
		String in = key.get();
		Document document = file.getProject().document(file.getPath());
		if (saved == null || in == null || !in.equals(saved.getString(IN)) ||
				!file.getPath().toString().equals(saved.getString(PATH)) ||
				document == null ||
				saved.getInt(TO) > document.text().length()) {
			close();
			return;
		}
		read(file, in, document, saved.getInt(FROM), saved.getInt(TO),
				found -> {
					if (sheet != waiting ||
							!waiting.isShowing() && named == null) {
						// Left before the file was read.
						return;
					}
					if (found.refused != null ||
							found.cut.problem() != ToLibrary.Problem.NONE ||
							!found.cut.functions().equals(
									saved.getStringArrayList(FUNCTIONS))) {
						close();
						return;
					}
					ready(found);
				});
	}

	void start() {
		ProjectFile file = shown.get();
		String in = key.get();
		Document document = file != null
				? file.getProject().document(file.getPath()) : null;
		if (document == null || in == null || reading ||
				holds.projects().libraryKey() == null) {
			return;
		}
		reading = true;
		Document.Selection selection = document.selection();
		read(file, in, document, selection.start(), selection.end(), found -> {
			reading = false;
			String problem = problem(found.cut);
			if (problem != null) {
				Message.show(activity, problem);
			} else if (found.refused != null) {
				fail(name(found.cut), found.refused);
			} else if (!activity.isFinishing() && !activity.isDestroyed()) {
				close();
				Bundle about = new Bundle();
				about.putString(IN, in);
				about.putString(PATH, file.getPath().toString());
				about.putInt(FROM, selection.start());
				about.putInt(TO, selection.end());
				about.putStringArrayList(FUNCTIONS,
						new ArrayList<>(found.cut.functions()));
				about.putStringArrayList(NAMES, found.names);
				about.putString(NAME, name(found.cut));
				if (found.home != null) {
					about.putString(MAIN, found.home.main().toString());
					about.putBoolean(VERTEX, found.home.vertex());
				}
				returning = false;
				show(about, found.home);
				ready(found);
			}
		});
	}

	private void show(@NonNull Bundle about,
			@Nullable LibraryAdding.Home home) {
		asked = about;
		move = null;
		named = null;
		sheet = LibrarySheet.name(activity,
				new Naming(about.getStringArrayList(NAMES)),
				about.getString(NAME),
				ProjectPath.of(about.getString(PATH)).getFileName(),
				about.getStringArrayList(FUNCTIONS), home, name -> {
					if (move != null) {
						move.name(name);
					} else {
						named = name;
					}
				});
		BottomSheetDialog dialog = sheet;
		View field = dialog.findViewById(R.id.library_new);
		field.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
			if (SoftKeyboard.isOpen(field)) {
				returning = false;
			}
		});
	}

	// What the functions selected from start to end make, read with what
	// the library is written into, and what is there and in the project.
	private void read(@NonNull ProjectFile file, @NonNull String in,
			@NonNull Document document, int start, int end,
			@NonNull Consumer<Found> done) {
		String mine = holds.projects().libraryKey();
		if (mine == null) {
			close();
			return;
		}
		String text = document.text().toString();
		int revision = document.revision();
		ProjectPath path = file.getPath();
		LibraryAdding.Edited edited = AddingLibrary.edited(file.getProject());
		Found found = new Found(file, in, mine, document, revision);
		found.names.addAll(NewFile.LIBRARY_NAMES);
		found.names.add("lib");
		holds.projects().change(mine, files -> {
			found.store = files;
			found.cut = ToLibrary.of(text, start, end);
			if (found.cut.problem() != ToLibrary.Problem.NONE) {
				return new ProjectStore.Done(null);
			}
			if (files.list(null) instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					found.names.add(entry.name());
				}
			}
			ProjectStore own = file.getProject().files();
			String vertex = ShaderLanguage.vertexOf(path.toString());
			found.shows = vertex != null &&
					!own.exists(ProjectPath.of(vertex));
			try {
				found.home = LibraryAdding.home(own, path, name(found.cut));
				if (found.home == null) {
					found.names.addAll(LibraryAdding.names(own, path, edited));
				} else if (in.equals(mine)) {
					// Its own folder is not there yet.
					found.names.add(found.home.main().getFolder());
				}
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.getMessage());
			}
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				found.refused = refused.reason();
			}
			done.accept(found);
		});
	}

	// Move moves what was found, also the Move tapped before this.
	private void ready(@NonNull Found found) {
		move = name -> {
			ProjectPath path = found.file.getPath();
			var own = new LibraryAdding.Own(
					new LibraryAdding.Source(found.store,
							ProjectPath.of(name), name, null,
							found.in.equals(found.mine), Set.of()),
					found.cut.file(name),
					found.shows ? found.cut.main(name) : null);
			ProjectFile now = shown.get();
			if (now == null || now.getProject() != found.file.getProject() ||
					!now.getPath().equals(path) ||
					found.document.revision() != found.revision) {
				fail(name, path + " was changed");
				return;
			}
			adding.add(found.in, now.getProject(), path, found.home,
					own.source(), List.of(own.file()),
					new AddingLibrary.Made(found.mine, own, found.cut,
							found.document));
		};
		if (named != null) {
			move.name(named);
		}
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
