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
import de.markusfisch.android.shadereditor.navigation.Order;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/**
 * What the root of the app's own storage, the top level, lists besides
 * its files: the library in place of its folder, the examples among its
 * folders, and, under Other places, the folders and files opened from
 * elsewhere.
 */
final class StorageRoot implements FolderSource.Decoration {
	// The key of the row of the examples, which is told apart from a
	// folder named like them: no file name holds the character it
	// starts with, and it sorts before any.
	private static final String EXAMPLES = "\u0000examples";

	private final Context context;
	// The library's session, or null while it is not known, and how
	// many shaders it holds, or -1 while that is not known.
	private String library;
	private int shaders = -1;
	// What was found to be lost when it was gone into.
	private final Set<String> lost = new HashSet<>();
	private List<ProjectSessions.Recent> places = List.of();
	// The picture of what runs in each place, by its session, the
	// library's and the examples' among them.
	private Map<String, byte[]> pictures = Map.of();
	// The session of the examples, or null while it is not known, and
	// how many shaders they hold, or -1 while that is not known.
	@Nullable
	private String examples;
	private int exampleShaders = -1;
	// Why the examples cannot be opened, or null.
	@Nullable
	private String examplesFailed;
	// What the top says until the session of the app's own storage is
	// known, and when it cannot be.
	private Notice waiting = new Notice(Notice.Kind.READING, null);

	StorageRoot(@NonNull Context context) {
		this.context = context;
	}

	/** Takes what the top says while it has no session of the storage. */
	void setWaiting(@NonNull Notice notice) {
		waiting = notice;
	}

	/**
	 * The top while the storage has no session: what leads out of it
	 * needs none.
	 */
	@NonNull
	Listing list(@NonNull Order order) {
		return decorate(Level.TOP, new Listing(UserFilesProvider.TITLE,
				null, false, false, Listing.Bar.OPEN,
				List.of(new Listing.Section(null, order.sort(mounts()))),
				waiting));
	}

	/**
	 * Takes the session of the library, which the row Shaders leads
	 * into, and how many shaders it holds, -1 when that is not known.
	 */
	void setLibrary(@Nullable String key, int shaders) {
		library = key;
		this.shaders = shaders;
	}

	/**
	 * Takes the picture of what runs in each place, by its session, the
	 * library's and the examples' among them.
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

	// Each stands where it will be until its session is known, and
	// leads nowhere yet; its line says what it waits for, or why it
	// cannot be had, and a tap says the same.
	@NonNull
	@Override
	public List<Row> mounts() {
		String count = library == null
				? context.getString(R.string.library_moving)
				: shaders < 0
				? null
				: shaders == 0
				? context.getString(R.string.nav_no_shaders)
				: context.getResources().getQuantityString(
						R.plurals.nav_shaders_count, shaders, shaders);
		String builtIn = context.getString(R.string.nav_built_in);
		if (examples == null) {
			builtIn = examplesFailed != null
					? examplesFailed
					: context.getString(R.string.nav_examples_opening);
		} else if (exampleShaders > -1) {
			builtIn += " \u00b7 " + context.getString(
					R.string.nav_examples_count, exampleShaders);
		}
		return List.of(library(library, count, picture(library)),
				examples(examples, context.getString(R.string.load_sample),
						builtIn, picture(examples)));
	}

	// Never renamed, moved or deleted: only a file is made in it.
	@NonNull
	static Row library(@Nullable String session, @Nullable String line,
			@Nullable byte[] picture) {
		return new Row(Library.FOLDER, Row.Kind.FOLDER,
				Face.of(Face.Of.LIBRARY, null, picture, true),
				Library.FOLDER, line, 0,
				session != null ? Level.root(session) : null,
				EnumSet.noneOf(Row.Mark.class), session != null
						? EnumSet.of(Row.Action.NEW_HERE)
						: EnumSet.noneOf(Row.Action.class));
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

	@NonNull
	@Override
	public Listing decorate(@NonNull Level level, @NonNull Listing listing) {
		return withPlaces(level, listing,
				context.getString(R.string.nav_other_places),
				Recent.rows(recent(), pictures,
						context.getString(R.string.nav_single_file),
						context.getString(R.string.nav_cannot_be_opened)));
	}

	// The storage is never empty, and not chosen again nor removed, as a
	// folder that is lost is.
	@NonNull
	static Listing withPlaces(@NonNull Level level, @NonNull Listing listing,
			@NonNull String heading, @NonNull List<Row> places) {
		if (level.path() != null) {
			return listing;
		}
		List<Listing.Section> sections = new ArrayList<>(listing.sections());
		if (!places.isEmpty()) {
			sections.add(new Listing.Section(heading, places));
		}
		Notice notice = listing.notice();
		Notice.Kind kind = notice != null ? notice.kind() : null;
		return new Listing(listing.title(), listing.subtitle(),
				listing.readOnly(), listing.sortable(), listing.bar(),
				sections, kind == Notice.Kind.EMPTY
						? null
						: kind == Notice.Kind.LOST_FOLDER
						? new Notice(Notice.Kind.FAILED, notice.reason())
						: notice);
	}

	@Nullable
	private byte[] picture(@Nullable String session) {
		return session != null ? pictures.get(session) : null;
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
}
