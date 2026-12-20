package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/**
 * What the top level, the library's root, lists that leads elsewhere:
 * the examples before the user's folders, and what was opened from
 * elsewhere after them. Without the library it lists these alone.
 */
final class StorageRoot {
	// The key of the row of the examples, which is told apart from a
	// folder named like them: no file name holds the character it
	// starts with.
	private static final String EXAMPLES = "\u0000examples";

	private final Context context;
	// What was found to be lost when it was gone into.
	private final Set<String> lost = new HashSet<>();
	private List<ProjectSessions.Recent> places = List.of();
	// The picture of what runs in each place, by its session, the
	// examples' among them.
	private Map<String, byte[]> pictures = Map.of();
	// The session of the examples, or null while it is not known, and
	// how many shaders they hold, or -1 while that is not known.
	@Nullable
	private String examples;
	private int exampleShaders = -1;
	// Why the examples cannot be opened, or null.
	@Nullable
	private String examplesFailed;
	// What the top says until the library is open, and when it cannot be.
	private Notice waiting = new Notice(Notice.Kind.READING, null);

	StorageRoot(@NonNull Context context) {
		this.context = context;
	}

	/** Takes what the top says while the library is not open. */
	void setWaiting(@NonNull Notice notice) {
		waiting = notice;
	}

	/**
	 * The top while the library is not open: what leads out of it needs
	 * none.
	 */
	@NonNull
	Listing list() {
		List<Row> rows = new ArrayList<>(mounts());
		rows.addAll(places());
		return new Listing(UserFilesProvider.TITLE, null, false, false,
				Listing.Bar.OPEN, List.of(Listing.Section.listed(null, rows)),
				waiting);
	}

	@NonNull
	Map<String, byte[]> pictures() {
		return pictures;
	}

	/**
	 * Takes the picture of what runs in each place, by its session, the
	 * examples' among them.
	 */
	void setPictures(@NonNull Map<String, byte[]> pictures) {
		this.pictures = pictures;
	}

	/**
	 * Takes the session of the examples, which the row Examples leads
	 * into like any folder, and how many shaders they hold, -1 when
	 * that is not known.
	 */
	void setExamples(@Nullable String key, int shaders) {
		examples = key;
		exampleShaders = shaders;
	}

	/** Takes why the examples cannot be opened, or null. */
	void setExamplesFailed(@Nullable String problem) {
		examplesFailed = problem;
	}

	/** Takes what was opened from elsewhere. */
	void setPlaces(@NonNull List<ProjectSessions.Recent> places) {
		this.places = places;
	}

	void setLost(@NonNull String key, boolean isLost) {
		if (isLost) {
			lost.add(key);
		} else {
			lost.remove(key);
		}
	}

	/** The folder or file opened from elsewhere with key, or null. */
	Recent find(@NonNull String key) {
		for (Recent place : recent()) {
			if (place.key().equals(key)) {
				return place;
			}
		}
		return null;
	}

	/**
	 * The row of the examples: it leads nowhere until their session is
	 * known; its line says what it waits for, or why it cannot be had,
	 * and a tap says the same.
	 */
	@NonNull
	List<Row> mounts() {
		String builtIn = context.getString(R.string.nav_built_in);
		if (examples == null) {
			builtIn = examplesFailed != null
					? examplesFailed
					: context.getString(R.string.nav_examples_opening);
		} else if (exampleShaders > -1) {
			builtIn += " \u00b7 " + context.getString(
					R.string.nav_examples_count, exampleShaders);
		}
		return List.of(examples(examples,
				context.getString(R.string.load_sample), builtIn,
				examples != null ? pictures.get(examples) : null));
	}

	// They come with the app: nothing of them is changed.
	@NonNull
	static Row examples(@Nullable String session, @NonNull String name,
			@NonNull String line, @Nullable byte[] picture) {
		return new Row(EXAMPLES, Row.Kind.FOLDER,
				Face.of(Face.Of.EXAMPLES, null, picture, true), name, line, 0,
				session != null ? Level.root(session) : null,
				EnumSet.of(Row.Mark.READ_ONLY),
				EnumSet.noneOf(Row.Action.class));
	}

	/** What was opened from elsewhere, the one opened last first. */
	@NonNull
	List<Row> places() {
		return Recent.rows(recent(), pictures,
				context.getString(R.string.nav_single_file),
				context.getString(R.string.nav_cannot_be_opened));
	}

	@NonNull
	private List<Recent> recent() {
		List<Recent> recent = new ArrayList<>();
		for (ProjectSessions.Recent place : places) {
			recent.add(new Recent(place.id(), place.locator().kind() ==
					ProjectSessions.Kind.DOCUMENT, place.shownName(),
					place.location(), place.opened(), place.unsaved(),
					lost.contains(place.id())));
		}
		return recent;
	}

	// The shaders in folder: a file that names one, and a folder with a
	// main.frag. A folder without one, such as a subject of the examples,
	// is counted in. -1 when folder cannot be listed.
	static int shaders(@NonNull ProjectStore files,
			@Nullable ProjectPath folder) {
		if (!(files.list(folder) instanceof ProjectStore.Entries entries)) {
			return -1;
		}
		int count = 0;
		for (ProjectStore.Entry entry : entries.entries()) {
			String name = entry.name();
			if (entry.folder()) {
				ProjectPath in = ProjectPath.parse((folder != null
						? folder + "/"
						: "") + name).value();
				ProjectPath main = ProjectPath.parse(in + "/" +
						ProjectManifest.MAIN).value();
				if (main != null && files.head(main, 1) != null) {
					++count;
				} else if (in != null) {
					count += Math.max(0, shaders(files, in));
				}
			} else if (Naming.namesShader(name)) {
				++count;
			}
		}
		return count;
	}
}
