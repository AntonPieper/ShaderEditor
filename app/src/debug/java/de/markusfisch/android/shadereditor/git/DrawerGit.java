package de.markusfisch.android.shadereditor.git;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.Menu;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.util.FS;

import java.io.File;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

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

	final Activity activity;
	final Projects projects;
	final Host host;
	final File library;
	final CloneScreen clone;

	static DrawerGit attach(Activity activity, Projects projects, Host host) {
		// Where JGit keeps what it measured of the disk, which it does
		// beside the first clone.
		FS.DETECTED.setUserHome(new File(activity.getFilesDir(), "git"));
		FS.FileStoreAttributes.setBackground(true);
		DrawerGit git = new DrawerGit(activity, projects, host);
		screen = git;
		MAIN.post(git::show);
		return git;
	}

	private DrawerGit(Activity activity, Projects projects, Host host) {
		this.activity = activity;
		this.projects = projects;
		this.host = host;
		library = UserFilesProvider.getUserFilesDir(activity);
		clone = new CloneScreen(this);
	}

	@Override
	public void addClone(@NonNull Menu menu) {
		clone.addEntry(menu);
	}

	@Override
	public void destroy() {
		if (screen == this) {
			screen = null;
		}
		clone.destroy();
	}

	// What the screen shows of what runs.
	private void show() {
		if (screen == this && !activity.isFinishing() &&
				!activity.isDestroyed()) {
			clone.showClone();
		}
	}

	// The library's project reads its files again, open ones follow as they
	// do when changed elsewhere, then the drawer lists them.
	void lookAgain(Runnable then) {
		String key = projects.libraryKey();
		if (key == null) {
			return;
		}
		projects.look(key, opened -> {
			if (opened.project() == null) {
				return;
			}
			opened.project().refresh(read -> {
				opened.project().close();
				DrawerGit on = screen;
				if (on != null) {
					on.host.readAgain();
					then.run();
				}
			});
		});
	}
}
