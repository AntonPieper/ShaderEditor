package de.markusfisch.android.shadereditor.git;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.widget.ButtonRow;

/**
 * The line under the path: which repository a folder of the library is in,
 * read off the main thread and kept.
 */
@RequiresApi(26)
final class RepoLines {
	// The repository a folder of the library is in, and where that came
	// from; repository null where it is in none.
	private record Line(String repository, String address, String branch) {
	}

	// The files changed in a repository and its commits not pushed, or that
	// a merge is open.
	private record Count(int files, int waiting, boolean merging,
			boolean unpublished) {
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

	/** Read anew what the folder at path, and those in it, are. */
	static void forget(String path) {
		KNOWN.keySet().removeIf(known ->
				known.equals(path) || known.startsWith(path + "/"));
		COUNTS.remove(path);
	}

	/** The files of repository changed: count them anew. */
	static void forgetCount(String repository) {
		COUNTS.remove(repository);
	}

	/** What a clone just made of url is, without reading it. */
	static void put(String path, String url) {
		KNOWN.put(path, new Line(path, Address.shown(url), ""));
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

	/**
	 * The folder level shows, where Initialize is offered: one of the
	 * library in no repository.
	 */
	@Nullable
	String plain(@NonNull Level level) {
		String at = libraryPath(level);
		Line line = at != null && !at.isEmpty() ? KNOWN.get(at) : null;
		return line != null && line.repository() == null ? at : null;
	}

	/** Whether repository has commits and nowhere to push them to yet. */
	boolean unpublished(String repository) {
		Count count = COUNTS.get(repository);
		return count != null && count.unpublished();
	}

	/** The branch of repository, as last read, or "". */
	String branch(String repository) {
		Line line = KNOWN.get(repository);
		return line != null && line.branch() != null ? line.branch() : "";
	}

	@NonNull
	Listing decorate(@NonNull Level level, @NonNull Listing listing,
			@NonNull View view, @NonNull TextView action) {
		view.setContentDescription(null);
		action.setVisibility(View.GONE);
		plain(view, action);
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
			if (child == null) {
				continue;
			}
			if (!KNOWN.containsKey(child)) {
				read(child);
			} else {
				// Its menu may offer the Community entry.
				git.community.ready(address(child));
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
		show(line.repository(), action);
		String branch = line.branch();
		String spoken = line.address().equals(
				git.activity.getString(R.string.git_repository))
				? line.address()
				: git.activity.getString(R.string.git_repository_spoken,
						line.address());
		if (branch.isEmpty()) {
			view.setContentDescription(spoken);
		} else {
			chip(view, action, line.repository(), branch, spoken);
		}
		return new Listing(listing.title(),
				branch.isEmpty() ? line.address() : branch,
				listing.readOnly(), listing.sortable(), listing.bar(),
				listing.intro(), listing.sections(), listing.notice());
	}

	// The line is the branch, and a tap on it lists the others.
	private void chip(View view, TextView action, String repository,
			String branch, String spoken) {
		TextView line = (TextView) view;
		view.setContentDescription(git.activity.getString(
				R.string.git_branch_spoken, branch, spoken));
		int accent = git.activity.getColor(R.color.se_accent);
		line.setTextColor(accent);
		line.setSingleLine();
		line.setEllipsize(TextUtils.TruncateAt.MIDDLE);
		line.setGravity(Gravity.CENTER_VERTICAL);
		line.setMinHeight(dp(48));
		line.setCompoundDrawablesRelative(sign(R.drawable.ic_git_branch,
				accent, 18), null, sign(R.drawable.ic_arrow_drop_down,
				accent, 20), null);
		line.setOnClickListener(v -> git.branches.open(repository));
		ViewCompat.replaceAccessibilityAction(line,
				AccessibilityNodeInfoCompat.AccessibilityActionCompat
						.ACTION_CLICK,
				git.activity.getString(R.string.git_show_branches), null);
		// The line, high enough to be tapped, takes the room below it too:
		// the row is as high as with an address, so nothing moves. Side by
		// side both stand in its middle.
		bottom((View) line.getParent(), 0);
		bottom(action, 0);
		action.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
		if (action.getParent() instanceof ButtonRow row) {
			// A long name is cut before the action goes below.
			row.setShrinks(dp(140));
		}
	}

	// As the layout has it, for a folder in no repository.
	private void plain(View view, TextView action) {
		if (!(view instanceof TextView line)) {
			return;
		}
		line.setOnClickListener(null);
		ViewCompat.replaceAccessibilityAction(line,
				AccessibilityNodeInfoCompat.AccessibilityActionCompat
						.ACTION_CLICK, null, null);
		line.setClickable(false);
		line.setFocusable(false);
		line.setSingleLine(false);
		line.setEllipsize(null);
		line.setMinHeight(0);
		line.setCompoundDrawablesRelative(null, null, null, null);
		line.setTextColor(MaterialColors.getColor(line,
				com.google.android.material.R.attr.colorOnSurfaceVariant));
		if (line.getParent() instanceof View around) {
			bottom(around, dp(8));
		}
		bottom(action, dp(8));
		action.setGravity(Gravity.END | Gravity.TOP);
		if (action.getParent() instanceof ButtonRow row) {
			row.setShrinks(0);
		}
	}

	private static void bottom(View view, int room) {
		view.setPaddingRelative(view.getPaddingStart(), view.getPaddingTop(),
				view.getPaddingEnd(), room);
	}

	private Drawable sign(@DrawableRes int icon, int color, int size) {
		Drawable drawable = AppCompatResources
				.getDrawable(git.activity, icon).mutate();
		drawable.setTint(color);
		drawable.setBounds(0, 0, dp(size), dp(size));
		return drawable;
	}

	private int dp(int value) {
		return Math.round(value * git.activity.getResources()
				.getDisplayMetrics().density);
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

	/** Who the repository at path came from, by the name people know. */
	String forge(String path) {
		String address = address(path);
		if (address == null) {
			return git.activity.getString(R.string.git_repository);
		}
		try {
			return Address.of("https://" + address).forge();
		} catch (Address.Refused e) {
			return address;
		}
	}

	// What is to be done in repository goes on action: Continue merge, or
	// Commit, and where nothing is changed, Push for the commits that wait.
	// Its room is kept from the start and is as wide for every count, so that
	// what comes moves neither the action under the address nor the list.
	private void show(String repository, TextView action) {
		Count count = COUNTS.get(repository);
		int files = count != null ? count.files() : 0;
		int waiting = count != null && files == 0 ? count.waiting() : 0;
		boolean first = count != null && files == 0 && count.unpublished();
		String push = git.activity.getString(R.string.git_push);
		boolean merging = count != null && count.merging();
		String more = git.activity.getString(R.string.git_continue_merge);
		String text = merging
				? more
				: files > 0
				? words(R.plurals.git_commit_files, files)
				: waiting > 0 || first ? push : "";
		float room = 0;
		for (String wide : new String[]{text, push, more,
				words(R.plurals.git_commit_files, WIDEST)}) {
			room = Math.max(room, action.getPaint().measureText(wide));
		}
		action.setMinWidth((int) Math.ceil(room) + action.getPaddingLeft() +
				action.getPaddingRight());
		action.setText(text);
		action.setContentDescription(waiting > 0
				? push + ", " + words(R.plurals.git_waiting, waiting)
				: null);
		action.setVisibility(text.isEmpty() ? View.INVISIBLE : View.VISIBLE);
		action.setOnClickListener(v -> {
			if (merging) {
				git.merge.start(repository);
			} else if (waiting > 0 || first) {
				git.pull.push(repository);
			} else {
				git.commit.start(repository);
			}
		});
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
			if (Branches.unfinished(folder)) {
				DrawerGit.MAIN.post(() -> finish(repository));
			}
			Count count;
			try {
				Changes.Look look = Changes.look(folder, Set.of());
				count = new Count(look.files().size(), look.waiting(),
						false, look.unpublished());
			} catch (Repo.Failure e) {
				// Of anything else Commit says why.
				count = new Count(0, 0,
						e.problem == Repo.Problem.MERGE_OPEN, false);
			}
			Count counted = count;
			DrawerGit.MAIN.post(() -> counted(repository, counted));
		});
	}

	// A change of branches that was cut short, on the queue.
	private static void finish(String repository) {
		DrawerGit on = DrawerGit.screen;
		if (on == null) {
			return;
		}
		File folder = new File(on.library, repository);
		on.projects.<Object>onLibrary(files -> {
			try {
				return Branches.finish(folder);
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			DrawerGit screen = DrawerGit.screen;
			if (screen != null && result instanceof Branches.Changed changed
					&& changed.done()) {
				forgetCount(repository);
				screen.lookAgain(null);
				screen.host.relist();
			}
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
					: remote != null ? Address.shown(remote) : unnamed,
					repository == null ? null
							: Repo.branch(new File(library, repository)));
			DrawerGit.MAIN.post(() -> {
				READING.remove(path);
				DrawerGit on = DrawerGit.screen;
				String shown = on != null ? on.lines.shown : null;
				Line before = KNOWN.get(shown);
				KNOWN.put(path, line);
				// A folder within may show first: Push and the Community
				// entry ask for the repository's own address.
				if (repository != null) {
					KNOWN.put(repository, line);
				}
				if (DrawerGit.screen != null) {
					DrawerGit.screen.community.ready(line.address());
				}
				// Only the line that shows matters, also where a folder
				// within brought it. Where there was none and is none,
				// nothing changed.
				Line now = KNOWN.get(shown);
				if (now != null && !now.equals(before) &&
						(before != null || now.repository() != null)) {
					on.host.relist();
				}
			});
		});
	}
}
