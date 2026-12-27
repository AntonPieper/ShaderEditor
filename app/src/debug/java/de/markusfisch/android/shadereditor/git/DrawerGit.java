package de.markusfisch.android.shadereditor.git;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.savedstate.SavedStateRegistry;
import androidx.savedstate.SavedStateRegistryOwner;

import org.eclipse.jgit.util.FS;

import java.io.File;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.Deciding;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.view.MenuFocus;

/**
 * Git in the drawer: a folder of the library that holds .git is a
 * repository. Only the network has threads of its own, and what changes the
 * library's files runs on the queue of the projects. On the main thread.
 */
@RequiresApi(26)
final class DrawerGit implements GitDrawer {
	static final Executor NETWORK = Executors.newCachedThreadPool();
	static final Handler MAIN = new Handler(Looper.getMainLooper());
	// The screen that shows what runs, or null.
	static DrawerGit screen;
	// Whether a screen of this process was there before: what it had saved
	// is older than what the process holds, then.
	private static boolean begun;

	final Activity activity;
	final ProjectHolds holds;
	final Projects projects;
	final Host host;
	final File library;
	final Logins logins;
	final AccessScreen access;
	final CloneScreen clone;
	final CommitSheet commit;
	final MergeSheet merge;
	final Deciding deciding;
	final OpenMerge open;
	final PullMessage pull;
	final InTheWayPage inTheWay;
	final RepoLines lines;
	final CommunityEntry community;
	final DiffPage diff;
	final CommitsPage commits;
	final Discarded discarded;
	final PublishScreen publish;
	final BranchSheet branches;
	final ActivityResultLauncher<String> localNetwork;

	static DrawerGit attach(Activity activity, ProjectHolds holds,
			Host host) {
		// Where JGit keeps what it measured of the disk, which it does
		// beside the first clone.
		FS.DETECTED.setUserHome(new File(activity.getFilesDir(), "git"));
		FS.FileStoreAttributes.setBackground(true);
		LocalNetwork.context = activity.getApplicationContext();
		DrawerGit git = new DrawerGit(activity, holds, host);
		screen = git;
		MAIN.post(git::show);
		// Also what an ended process discarded.
		MAIN.post(git.discarded::offer);
		return git;
	}

	private DrawerGit(Activity activity, ProjectHolds holds, Host host) {
		this.activity = activity;
		this.holds = holds;
		projects = holds.projects();
		this.host = host;
		library = UserFilesProvider.getUserFilesDir(activity);
		// Where no backup takes it.
		logins = Logins.in(activity);
		access = new AccessScreen(this);
		clone = new CloneScreen(this);
		commit = new CommitSheet(this);
		merge = new MergeSheet(this);
		deciding = new Deciding(activity, host, this::withLibrary);
		open = new OpenMerge(this);
		pull = new PullMessage(this);
		inTheWay = new InTheWayPage(this);
		lines = new RepoLines(this);
		community = new CommunityEntry(this);
		diff = new DiffPage(this);
		commits = new CommitsPage(this);
		discarded = new Discarded(this);
		publish = new PublishScreen(this);
		branches = new BranchSheet(this);
		localNetwork = LocalNetwork.launcher(activity);
		begun = true;
	}

	/**
	 * Keep under state what save gives: a question leads into the browser,
	 * behind which Android may end the process. The first screen of the next
	 * one gets it back. Never a password or token.
	 */
	void keep(String state, Consumer<Bundle> restore, Supplier<Bundle> save) {
		if (!(activity instanceof SavedStateRegistryOwner owner)) {
			return;
		}
		SavedStateRegistry registry = owner.getSavedStateRegistry();
		Bundle saved = registry.consumeRestoredStateForKey(state);
		if (!begun && saved != null) {
			restore.accept(saved);
		}
		registry.unregisterSavedStateProvider(state);
		registry.registerSavedStateProvider(state, save::get);
	}

	/** Whether the repository at path is still there. */
	boolean has(String path) {
		return new File(library, path + "/.git").exists();
	}

	@Override
	public void addClone(@NonNull Menu menu) {
		clone.addEntry(menu);
	}

	@Override
	public void addActions(@NonNull Menu menu, @Nullable String path,
			@NonNull Level level) {
		String repository = lines.repository(path, level);
		if (repository == null) {
			String plain = path == null ? lines.plain(level) : null;
			if (plain != null) {
				add(menu, false, R.string.git_init, R.drawable.ic_git_commit,
						() -> publish.init(plain));
			}
			return;
		}
		boolean remote = lines.address(repository) != null;
		add(menu, path != null, R.string.git_commit_more,
				R.drawable.ic_git_commit, () -> commit.start(repository));
		// Without a remote, Push asks where to, once there is a commit.
		if (remote || lines.unpublished(repository)) {
			add(menu, path != null, R.string.git_push, R.drawable.ic_git_push,
					() -> pull.push(repository));
		}
		if (remote) {
			add(menu, path != null, R.string.git_pull, R.drawable.ic_git_pull,
					() -> pull.start(repository));
		}
		add(menu, path != null, R.string.git_commits_more,
				R.drawable.ic_git_history, () -> commits.open(repository));
		String gitHub = CommunityEntry.gitHubOf(lines.address(repository));
		if (gitHub != null) {
			boolean listed = community.isListed(gitHub);
			add(menu, path != null, listed
							? R.string.git_community_mine
							: R.string.git_community_new,
					R.drawable.ic_git_community,
					() -> community.open(repository, gitHub, listed));
		}
	}

	// Above a choice, in a group of its own, and there without a picture.
	private static void add(Menu menu, boolean ofRow, int title, int icon,
			Runnable action) {
		MenuItem item = menu.add(ofRow ? Menu.NONE : 2, title, Menu.NONE,
				title);
		if (ofRow) {
			item.setIcon(icon);
		}
		item.setOnMenuItemClickListener(chosen -> {
			// Those two open nothing: a bar says how it goes.
			if (title != R.string.git_push && title != R.string.git_pull) {
				MenuFocus.keep();
			}
			action.run();
			return true;
		});
	}

	@NonNull
	@Override
	public Listing decorate(@NonNull Level level, @NonNull Listing listing,
			@NonNull View line, @NonNull TextView action) {
		return lines.decorate(level, listing, line, action);
	}

	@Override
	public void setShown(@Nullable ProjectPath path, boolean drawn) {
		open.setShown(path, drawn);
	}

	@Override
	public void destroy() {
		if (screen == this) {
			screen = null;
		}
		access.destroy();
		clone.destroy();
		commit.destroy();
		merge.destroy();
		open.setShown(null, false);
		pull.destroy();
		publish.destroy();
		branches.destroy();
		community.destroy();
		diff.destroy();
		commits.destroy();
		inTheWay.destroy();
		discarded.dismiss();
	}

	// What the screen shows of what runs.
	void show() {
		if (screen == this && !activity.isFinishing() &&
				!activity.isDestroyed()) {
			clone.showClone();
			commit.show();
			// The lines over the commits.
			commits.show();
			inTheWay.show();
			diff.show();
			merge.show();
			pull.show();
			publish.show();
			branches.show();
			// Last: a question lies over every page and sheet.
			access.show();
		}
	}

	// The library's project reads its files again, open ones follow as they
	// do when changed elsewhere, then the drawer lists them.
	void lookAgain(@Nullable Runnable then) {
		lookAgain(Set.of(), then);
	}

	// Undo of the files at anew, paths in the library, ends at what they
	// hold then.
	void lookAgain(Set<ProjectPath> anew, @Nullable Runnable then) {
		withLibrary(project -> {
			if (project == null) {
				return;
			}
			// Held until it has: nothing else may hold it.
			holds.hold(project);
			project.refresh(read -> {
				project.forgetHistory(anew);
				holds.release(project);
				DrawerGit on = screen;
				if (on != null) {
					on.host.readAgain();
					if (then != null) {
						then.run();
					}
				}
			});
		});
	}

	/** Whether one of paths, as Git names them, is among unsaved. */
	static boolean isAmong(Set<String> unsaved, String... paths) {
		for (String path : paths) {
			if (path != null && unsaved.contains(
					Normalizer.normalize(path, Normalizer.Form.NFC))) {
				return true;
			}
		}
		return false;
	}

	// The files of the repository at path with text that is not saved, by
	// their paths in it.
	void unsaved(String path, Consumer<Set<String>> then) {
		withLibrary(project -> {
			Set<String> unsaved = new HashSet<>();
			String inside = path + "/";
			for (ProjectPath file : project != null
					? project.unsaved()
					: Set.<ProjectPath>of()) {
				if (file.toString().startsWith(inside)) {
					unsaved.add(file.toString().substring(inside.length()));
				}
			}
			then.accept(unsaved);
		});
	}

	// The library's project, which the editor may have open as well, or
	// null where it cannot be opened. Held while work runs, by the screen
	// there is then: this one may be gone, and work comes all the same.
	void withLibrary(Consumer<OpenProject> work) {
		String key = projects.libraryKey();
		if (key == null) {
			work.accept(null);
			return;
		}
		projects.look(key, opened -> {
			OpenProject project = opened.project();
			if (project == null) {
				work.accept(null);
				return;
			}
			ProjectHolds by = (screen != null ? screen : this).holds;
			by.hold(project);
			work.accept(project);
			by.release(project);
		});
	}
}
