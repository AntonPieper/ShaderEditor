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
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.google.android.material.color.MaterialColors;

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

	// The files changed in a repository and its commits not pushed.
	private record Count(int files, int waiting) {
	}

	// Counts so many wide are reckoned with for the room of what is to be
	// done.
	private static final int WIDEST = 99;
	// Reads for the line under the path, beside the projects' queue: a file
	// that is opened or saved does not wait for it.
	private static final Executor READER = Executors.newSingleThreadExecutor();
	// By a folder's path in the library, as last read.
	private static final Map<String, Line> KNOWN = new HashMap<>();
	private static final Set<String> READING = new HashSet<>();
	// By a repository's path, as last counted.
	private static final Map<String, Count> COUNTS = new HashMap<>();
	// The repositories being counted; true when asked for once more.
	private static final Map<String, Boolean> COUNTING = new HashMap<>();

	private final DrawerGit git;
	// The folder of the library that shows, or null.
	private String shown;
	// The level is listed for a new count, not to be counted again.
	private boolean telling;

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
			@NonNull View view, @NonNull TextView action) {
		view.setContentDescription(null);
		action.setVisibility(View.GONE);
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
		if (!telling) {
			count(line.repository());
		}
		String waiting = show(line.repository(), action);
		view.setContentDescription((line.address().equals(
				git.activity.getString(R.string.git_repository))
				? line.address()
				: git.activity.getString(R.string.git_repository_spoken,
						line.address())) +
				(waiting != null ? ", " + waiting : ""));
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

	// What is to be done in repository goes on action. Its room is kept from
	// the start and is as wide for every count, so that what comes moves
	// neither the action under the address nor the list. Where nothing is
	// changed, it says what waits to be pushed, which comes back: said with
	// the address, as it is no button yet.
	@Nullable
	private String show(String repository, TextView action) {
		Count count = COUNTS.get(repository);
		int files = count != null ? count.files() : 0;
		int waiting = count != null && files == 0 ? count.waiting() : 0;
		String text = files > 0
				? words(R.plurals.git_commit_files, files)
				: waiting > 0 ? words(R.plurals.git_waiting, waiting) : "";
		float room = 0;
		for (String wide : new String[]{text,
				words(R.plurals.git_commit_files, WIDEST),
				words(R.plurals.git_waiting, WIDEST)}) {
			room = Math.max(room, action.getPaint().measureText(wide));
		}
		action.setMinWidth((int) Math.ceil(room) + action.getPaddingLeft() +
				action.getPaddingRight());
		action.setText(text);
		action.setVisibility(text.isEmpty() ? View.INVISIBLE : View.VISIBLE);
		action.setTextColor(MaterialColors.getColor(action, files > 0
				? androidx.appcompat.R.attr.colorPrimary
				: com.google.android.material.R.attr.colorOnSurfaceVariant));
		action.setOnClickListener(v -> git.commit.start(repository));
		action.setClickable(files > 0);
		action.setFocusable(files > 0);
		action.setImportantForAccessibility(files > 0
				? View.IMPORTANT_FOR_ACCESSIBILITY_YES
				: View.IMPORTANT_FOR_ACCESSIBILITY_NO);
		return waiting > 0 ? text : null;
	}

	private String words(int plural, int count) {
		return git.activity.getResources().getQuantityString(plural, count,
				count);
	}

	private void count(String repository) {
		if (COUNTING.containsKey(repository)) {
			COUNTING.put(repository, true);
			return;
		}
		COUNTING.put(repository, false);
		File folder = new File(git.library, repository);
		READER.execute(() -> {
			Count count;
			try {
				Changes.Look look = Changes.look(folder, Set.of());
				count = new Count(look.files().size(), look.waiting());
			} catch (Repo.Failure e) {
				// Commit says why.
				count = new Count(0, 0);
			}
			Count counted = count;
			DrawerGit.MAIN.post(() -> counted(repository, counted));
		});
	}

	private static void counted(String repository, Count count) {
		boolean again = COUNTING.remove(repository);
		boolean changed = !count.equals(COUNTS.put(repository, count));
		DrawerGit on = DrawerGit.screen;
		if (on == null) {
			return;
		}
		Line line = KNOWN.get(on.lines.shown);
		if (line == null || !repository.equals(line.repository())) {
			return;
		}
		if (changed) {
			on.lines.telling = true;
			on.host.relist();
			on.lines.telling = false;
		}
		if (again) {
			on.lines.count(repository);
		}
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
