package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.os.Bundle;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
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
	private static final String KEY = "key";
	private static final String PATH = "path";
	private static final String LEVEL = "level";
	private static final String NAME = "name";
	private static final String FROM = "from";
	private static final String CHECKED = "checked";

	// What a library was read to bring, or null for nothing.
	private interface Read {
		void take(@Nullable LibraryAdding.Source source,
				@Nullable LibraryAdding.Look found);
	}

	private interface Answered {
		void take(@NonNull String key, @NonNull ProjectFile file,
				@NonNull LibraryAdding.Source source,
				@NonNull LibraryAdding.Look found, @Nullable String level,
				@NonNull String name, @NonNull String from);
	}

	private final Activity activity;
	private final ProjectHolds holds;
	private final NavigationDrawer drawer;
	private final Supplier<ProjectFile> shown;
	private final AddingLibrary adding;
	@Nullable
	private BottomSheetDialog sheet;
	// What the sheet asks about, as a screen made again shows it.
	@Nullable
	private Bundle asked;
	@Nullable
	private LibraryAdding.Look about;
	// What its answer does, once the library is read: after a turn the
	// sheet is up before that, and an answer given meanwhile waits.
	@Nullable
	private Consumer<List<String>> add;
	@Nullable
	private Runnable remove;
	@Nullable
	private Runnable answer;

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
			look(key, file, bundled(name), (source, found) ->
					answered(key, file, source, found, null, name,
							activity.getString(R.string.library_official)),
					true);
			return;
		}
		drawer.chooseLibrary((level, folder) ->
				own(key, file, level, folder, this::answered));
	}

	void save(@NonNull Bundle state) {
		if (sheet == null || !sheet.isShowing() || asked == null) {
			return;
		}
		Bundle saved = new Bundle(asked);
		saved.putStringArrayList(CHECKED, new ArrayList<>(checked()));
		state.putBundle(STATE, saved);
	}

	// Shows the sheet as the screen before left it, at once, so that no
	// key reaches the code; resume() then reads what it asks about.
	void restore(@NonNull Bundle state) {
		Bundle saved = state.getBundle(STATE);
		if (saved == null) {
			return;
		}
		show(saved, LookState.read(saved));
		List<String> checked = saved.getStringArrayList(CHECKED);
		LinearLayout boxes = sheet.findViewById(R.id.library_files);
		for (int i = 0; i < boxes.getChildCount(); ++i) {
			((CompoundButton) boxes.getChildAt(i)).setChecked(
					checked.contains(about.files().get(i).file()));
		}
	}

	// A file is shown: where the library would no longer bring into it
	// what the sheet says, the sheet goes, and nothing is written.
	void resume(@NonNull String key, @NonNull ProjectFile file) {
		if (sheet == null || add != null || asked == null ||
				!sheet.isShowing() && answer == null) {
			return;
		}
		if (!key.equals(asked.getString(KEY)) ||
				!file.getPath().toString().equals(asked.getString(PATH))) {
			close();
			return;
		}
		BottomSheetDialog waiting = sheet;
		Read read =
				(source, found) -> {
					if (sheet != waiting ||
							!waiting.isShowing() && answer == null) {
						return;
					}
					if (found == null || !found.equals(about)) {
						close();
						return;
					}
					ready(key, file, source, found);
				};
		String level = asked.getString(LEVEL);
		if (level == null) {
			look(key, file, bundled(asked.getString(NAME)), read, false);
		} else {
			own(key, file, Level.of(level), asked.getString(NAME), read);
		}
	}

	void close() {
		if (sheet != null) {
			sheet.dismiss();
		}
	}

	@NonNull
	private LibraryAdding.Source bundled(@NonNull String name) {
		return LibraryAdding.Source.bundled(AssetProjectFiles.of(
				activity.getAssets(), LibraryAdding.BUNDLED), name);
	}

	// folder is the one chosen, its name that of the folder opened where
	// it is that one. read takes what it brings, or null for nothing; a
	// first time it says why, and remembers the folder.
	private void own(@NonNull String key, @NonNull ProjectFile file,
			@NonNull Level level, @NonNull String name,
			@NonNull Read read) {
		own(key, file, level, name, read, false);
	}

	private void own(@NonNull String key, @NonNull ProjectFile file,
			@NonNull Level level, @NonNull String name,
			@NonNull Answered answered) {
		own(key, file, level, name, (source, found) -> answered.take(key,
				file, source, found, level.name(), name,
				source.folder() != null ? source.folder().toString() : name),
				true);
	}

	private void own(@NonNull String key, @NonNull ProjectFile file,
			@NonNull Level level, @NonNull String name,
			@NonNull Read read,
			boolean first) {
		String from = level.key();
		ProjectPath folder = level.path() != null
				? ProjectPath.parse(level.path()).value() : null;
		// Its unsaved text, as the project that edits it knows it.
		holds.look(from, opened -> {
			OpenProject looked = opened.project();
			if (looked == null) {
				if (first) {
					fail(name, String.valueOf(opened.problem()));
				} else {
					read.take(null, null);
				}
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
					folder, name, null, beside, unsaved), read, first));
		});
	}

	// What it brings, read on the queue.
	private void look(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source,
			@NonNull Read read,
			boolean first) {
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
				if (first) {
					fail(source.name(), refused.reason());
				} else {
					read.take(source, null);
				}
				return;
			}
			if (!activity.isFinishing() && !activity.isDestroyed()) {
				read.take(source, look[0]);
			}
		});
	}

	// Asked about; a folder of one's own with nothing to choose or to know
	// is added at once. level is that of such a folder, else null.
	private void answered(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source,
			@NonNull LibraryAdding.Look found, @Nullable String level,
			@NonNull String name, @NonNull String from) {
		if (source.value() == null && found.files().size() == 1 &&
				found.needed().isEmpty() && found.taken() == null &&
				found.home() == null && found.there() == null) {
			add(key, file, source, List.of(found.entry()), null);
			return;
		}
		Bundle about = new Bundle();
		about.putString(KEY, key);
		about.putString(PATH, file.getPath().toString());
		about.putString(LEVEL, level);
		about.putString(NAME, name);
		about.putString(FROM, from);
		LookState.write(about, found);
		close();
		show(about, found);
		ready(key, file, source, found);
	}

	private void show(@NonNull Bundle saved,
			@NonNull LibraryAdding.Look found) {
		asked = saved;
		about = found;
		add = null;
		remove = null;
		answer = null;
		sheet = LibrarySheet.show(activity, saved.getString(NAME),
				saved.getString(FROM),
				ProjectPath.of(saved.getString(PATH)).getFileName(), found,
				chosen -> answer(() -> add.accept(chosen)),
				() -> answer(() -> remove.run()));
	}

	private void answer(@NonNull Runnable given) {
		if (add != null) {
			given.run();
		} else {
			answer = given;
		}
	}

	private void ready(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source,
			@NonNull LibraryAdding.Look found) {
		add = chosen -> add(key, file, source, chosen, found.home());
		remove = () -> drawer.remove(key, file.getProject(), found.there());
		if (answer != null) {
			answer.run();
		}
	}

	@NonNull
	private List<String> checked() {
		List<String> checked = new ArrayList<>();
		LinearLayout boxes = sheet.findViewById(R.id.library_files);
		for (int i = 0; i < boxes.getChildCount(); ++i) {
			if (((CompoundButton) boxes.getChildAt(i)).isChecked()) {
				checked.add(about.files().get(i).file());
			}
		}
		return checked;
	}

	private void add(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source,
			@NonNull List<String> chosen,
			@Nullable LibraryAdding.Home home) {
		ProjectFile now = shown.get();
		if (now != null && now.getProject() == file.getProject() &&
				now.getPath().equals(file.getPath())) {
			adding.add(key, now.getProject(), now.getPath(), home, source,
					chosen, null);
		} else {
			fail(source.name(), file.getPath() + " was closed");
		}
	}

	private void fail(@NonNull String name, @NonNull String reason) {
		Message.show(activity, activity.getString(
				R.string.library_cannot_add, name, reason));
	}
}
