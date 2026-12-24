package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Bundle;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** What adding a library would bring, as a saved state keeps it. */
final class LookState {
	private static final String COMMENT = "comment";
	private static final String FILES = "files";
	private static final String FUNCTIONS = "functions ";
	private static final String ENTRY = "entry";
	private static final String NEEDED = "needed";
	private static final String TAKEN = "taken";
	private static final String MAIN = "main";
	private static final String VERTEX = "vertex";
	private static final String THERE = "there";

	private LookState() {
	}

	static void write(@NonNull Bundle state, @NonNull LibraryAdding.Look look) {
		ArrayList<String> files = new ArrayList<>();
		for (LibraryAdding.Include include : look.files()) {
			files.add(include.file());
			state.putStringArrayList(FUNCTIONS + include.file(),
					new ArrayList<>(include.functions()));
		}
		state.putStringArrayList(FILES, files);
		state.putString(COMMENT, look.comment());
		state.putString(ENTRY, look.entry());
		state.putStringArrayList(NEEDED, new ArrayList<>(look.needed()));
		state.putString(TAKEN, look.taken());
		if (look.home() != null) {
			state.putString(MAIN, look.home().main().toString());
			state.putBoolean(VERTEX, look.home().vertex());
		}
		if (look.there() != null) {
			state.putString(THERE, look.there().toString());
		}
	}

	@NonNull
	static LibraryAdding.Look read(@NonNull Bundle state) {
		List<LibraryAdding.Include> files = new ArrayList<>();
		for (String file : state.getStringArrayList(FILES)) {
			files.add(new LibraryAdding.Include(file,
					state.getStringArrayList(FUNCTIONS + file)));
		}
		String main = state.getString(MAIN);
		String there = state.getString(THERE);
		return new LibraryAdding.Look(state.getString(COMMENT), files,
				state.getString(ENTRY), state.getStringArrayList(NEEDED),
				state.getString(TAKEN), main != null
				? new LibraryAdding.Home(ProjectPath.of(main),
						state.getBoolean(VERTEX))
				: null, there != null ? ProjectPath.of(there) : null);
	}
}
