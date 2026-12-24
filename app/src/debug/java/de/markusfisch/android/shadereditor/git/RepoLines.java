package de.markusfisch.android.shadereditor.git;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Row;

/**
 * The line under the path: which repository a folder of the library is in,
 * read off the main thread and kept.
 */
@RequiresApi(26)
final class RepoLines {
	// The repository a folder of the library is in, and where that came
	// from; repository null where it is in none.
	private record Line(String repository, String address) {
	}

	// Reads for the line under the path.
	private static final Executor READER = Executors.newSingleThreadExecutor();
	// By a folder's path in the library, as last read.
	private static final Map<String, Line> KNOWN = new HashMap<>();
	private static final Set<String> READING = new HashSet<>();

	private final DrawerGit git;
	// The folder of the library that shows, or null.
	private String shown;

	RepoLines(DrawerGit git) {
		this.git = git;
	}

	/** What a clone just made of url is, without reading it. */
	static void put(String path, String url) {
		KNOWN.put(path, new Line(path, Address.shown(url)));
	}

	/**
	 * The repository Pull is offered for: the folder at path, where it is
	 * one itself; with path null, the one level is in.
	 */
	@Nullable
	String repository(@Nullable String path, @NonNull Level level) {
		String at = path != null ? path : libraryPath(level);
		Line line = at != null ? KNOWN.get(at) : null;
		return line == null || path != null && !path.equals(line.repository())
				? null
				: line.repository();
	}

	@NonNull
	Listing decorate(@NonNull Level level, @NonNull Listing listing,
			@NonNull View view) {
		view.setContentDescription(null);
		shown = libraryPath(level);
		String key = git.projects.libraryKey();
		if (key == null || !key.equals(level.key())) {
			return listing;
		}
		// The folders it shows are read ahead, so that their line is there
		// when they are gone into and nothing moves.
		for (Row row : listing.rows(true)) {
			Level to = row.enters();
			String child = to != null ? libraryPath(to) : null;
			if (child != null && !KNOWN.containsKey(child)) {
				read(child);
			}
		}
		if (shown == null) {
			return listing;
		}
		read(shown);
		Line line = KNOWN.get(shown);
		if (line == null || line.repository() == null) {
			return listing;
		}
		view.setContentDescription(line.address().equals(
				git.activity.getString(R.string.git_repository))
				? line.address()
				: git.activity.getString(R.string.git_repository_spoken,
						line.address()));
		return new Listing(listing.title(), line.address(),
				listing.readOnly(), listing.sortable(), listing.bar(),
				listing.intro(), listing.sections(), listing.notice());
	}

	/** Where the repository at path came from, or null if unknown. */
	@Nullable
	String address(String path) {
		Line line = KNOWN.get(path);
		return line == null || git.activity.getString(R.string.git_repository)
				.equals(line.address())
				? null
				: line.address();
	}

	@Nullable
	private String libraryPath(Level level) {
		String key = git.projects.libraryKey();
		return key != null && key.equals(level.key()) ? level.path() : null;
	}

	private void read(String path) {
		if (!READING.add(path)) {
			return;
		}
		String unnamed = git.activity.getString(R.string.git_repository);
		File library = git.library;
		READER.execute(() -> {
			String repository = Repo.of(library, path);
			String remote = repository != null
					? Repo.remote(new File(library, repository))
					: null;
			Line line = new Line(repository, repository == null ? null
					: remote != null ? Address.shown(remote) : unnamed);
			DrawerGit.MAIN.post(() -> {
				READING.remove(path);
				Line before = KNOWN.put(path, line);
				// Where there was no line and is none, nothing changed.
				// Only what shows is listed again, not what was read ahead.
				if (!Objects.equals(before, line) && DrawerGit.screen != null &&
						path.equals(DrawerGit.screen.lines.shown) &&
						(before != null || repository != null)) {
					DrawerGit.screen.host.relist();
				}
			});
		});
	}
}
