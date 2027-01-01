package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.os.Handler;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.LastOpened;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.Shot;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * What the library's root, the top level, lists besides its files, which
 * its source adds and no other folder has: the rows of other folders
 * ({@link StorageRoot}), the notice of a library without a
 * shader (NAVIGATION 6.7), and the shaders of the database that could
 * not be moved, or all of them where none is moved, after the files,
 * where a tap opens them. Call it on the main thread.
 */
final class LibraryRoot implements FolderSource.Decoration {
	// The key of a row of a shader that was not moved; no file name
	// holds the character it starts with.
	private static final String NOT_MOVED = "\u0000not moved ";

	private final Context context;
	private final StorageRoot folders;
	private final Executor executor;
	private final Handler handler;
	private final Runnable changed;
	@NonNull
	private List<LibraryMove.Failed> notMoved = Collections.emptyList();
	@NonNull
	private Map<Long, Shot> pictures = Collections.emptyMap();

	/** @param changed called when what it adds changed */
	LibraryRoot(@NonNull Context context, @NonNull StorageRoot folders,
			@NonNull Executor executor, @NonNull Handler handler,
			@NonNull Runnable changed) {
		this.context = context;
		this.folders = folders;
		this.executor = executor;
		this.handler = handler;
		this.changed = changed;
	}

	/** The key of the row of the shader of the database with id. */
	@NonNull
	static String key(long id) {
		return NOT_MOVED + id;
	}

	/**
	 * The id of the shader of the database a row's key stands for, or one
	 * below 0: of a texture, or none.
	 */
	static long shader(@Nullable String key) {
		return key != null && key.startsWith(NOT_MOVED)
				? Long.parseLong(key.substring(NOT_MOVED.length()))
				: -1;
	}

	/**
	 * Takes the shaders of the database that could not be moved, each
	 * with its database thumbnail (NAVIGATION 11.2), read off the main
	 * thread; the database's grey square is none.
	 */
	void setNotMoved(@NonNull List<LibraryMove.Failed> failed) {
		notMoved = failed;
		changed.run();
		readPictures();
	}

	/** Reads the thumbnails again: a run or a save may have kept one. */
	void readPictures() {
		List<LibraryMove.Failed> failed = notMoved;
		if (failed.isEmpty()) {
			return;
		}
		Context app = context.getApplicationContext();
		try {
			executor.execute(() -> {
				Map<Long, Shot> read = new HashMap<>();
				DataSource database = Database.getInstance(app)
						.getDataSource();
				for (LibraryMove.Failed shader : failed) {
					Shot shot = Shot.of(
							database.shader.getPicture(shader.id()));
					if (shot != null) {
						read.put(shader.id(), shot);
					}
				}
				handler.post(() -> {
					if (notMoved == failed) {
						pictures = read;
						changed.run();
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}

	@NonNull
	@Override
	public List<Row> mounts() {
		return folders.mounts();
	}

	@NonNull
	@Override
	public List<Row> places() {
		return folders.places();
	}

	@NonNull
	@Override
	public Listing decorate(@NonNull Level level, @NonNull Listing listing) {
		return level.path() == null
				? withNotMoved(withoutShaders(staying(listing)))
				: listing;
	}

	// It is not chosen again nor removed, as a folder that is lost is.
	@NonNull
	static Listing staying(@NonNull Listing listing) {
		Notice notice = listing.notice();
		return notice != null && notice.kind() == Notice.Kind.LOST_FOLDER
				? listing.with(listing.sections(), new Notice(
						Notice.Kind.FAILED, notice.reason()))
				: listing;
	}

	// A library without a shader says so and offers to make one; its
	// folders, such as textures, may be there (NAVIGATION 6.7).
	@NonNull
	private Listing withoutShaders(@NonNull Listing listing) {
		Notice notice = listing.notice();
		for (LibraryMove.Failed failed : notMoved) {
			if (failed.id() > 0) {
				return listing;
			}
		}
		if (notice != null && notice.kind() != Notice.Kind.EMPTY) {
			return listing;
		}
		for (Listing.Section section : listing.sections()) {
			for (Row row : section.rows()) {
				if (row.kind() != Row.Kind.FOLDER &&
						LastOpened.place(row.key()) == null) {
					return listing;
				}
			}
		}
		return listing.with(listing.sections(),
				new Notice(Notice.Kind.NO_SHADERS, null));
	}

	// The shaders that could not be moved, by title and why, after
	// the files.
	@NonNull
	private Listing withNotMoved(@NonNull Listing listing) {
		if (notMoved.isEmpty()) {
			return listing;
		}
		List<Row> rows = new ArrayList<>();
		for (LibraryMove.Failed failed : notMoved) {
			String title = failed.title();
			boolean shader = failed.id() > 0;
			// The tap on a texture says why, as there is none to open.
			rows.add(new Row(key(failed.id()),
					shader ? Row.Kind.SHADER : Row.Kind.OTHER,
					// A shader of the database, named as a shader is.
					Face.of(Face.Of.FILE, shader ? ShaderLanguage.PASS : "",
							pictures.get(failed.id()), true),
					title != null && !title.isEmpty()
							? title
							: context.getString(R.string.nav_untitled),
					failed.reason() != null
							? SaidWords.of(context, failed.reason()) : null,
					0, null, Collections.emptySet(),
					Collections.emptySet()));
		}
		List<Listing.Section> sections = new ArrayList<>(listing.sections());
		// Without a reason, no move was tried. A reason is read whole, so
		// these stay rows.
		boolean failed = notMoved.get(0).reason() != null;
		sections.add(new Listing.Section(context.getString(failed
						? R.string.library_not_moved_section
						: R.string.library_database_section,
				rows.size()), -1, false, failed, rows));
		// Its rows make the folder no longer empty.
		Notice notice = listing.notice();
		return listing.with(sections, notice != null &&
				notice.kind() == Notice.Kind.EMPTY
				? null
				: notice);
	}
}
