package de.markusfisch.android.shadereditor.git;

import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;

import androidx.annotation.RequiresApi;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;

/** The files that stopped a pull; one opens its lines, as in Commit. */
@RequiresApi(26)
final class InTheWayPage {
	// It belongs to the process, so it goes on over a new screen.
	private static final class Stopped {
		final String repository;
		final List<String> paths;
		// What is not committed, by path, once it is read.
		final Map<String, Changes.Change> changes = new HashMap<>();
		int first;

		Stopped(String repository, List<String> paths) {
			this.repository = repository;
			this.paths = paths;
		}
	}

	private static Stopped stopped;

	private final DrawerGit git;
	PageDialog dialog;

	InTheWayPage(DrawerGit git) {
		this.git = git;
	}

	void open(String repository, List<String> paths) {
		if (stopped != null) {
			return;
		}
		Stopped of = new Stopped(repository, paths);
		stopped = of;
		show();
		File folder = new File(git.library, repository);
		git.projects.<Changes.Look>onLibrary(files -> {
			try {
				return Changes.look(folder, Set.of());
			} catch (Repo.Failure e) {
				// The names stay, without what happened to them.
				return null;
			}
		}, problem -> null, look -> {
			if (stopped != of || look == null) {
				return;
			}
			for (Changes.Change change : look.files()) {
				of.changes.put(change.path(), change);
			}
			InTheWayPage on = DrawerGit.screen != null
					? DrawerGit.screen.inTheWay : null;
			if (on != null) {
				on.show();
			}
		});
	}

	/** The screen goes. */
	void destroy() {
		if (dialog != null) {
			if (stopped != null) {
				stopped.first = dialog.list().getFirstVisiblePosition();
			}
			dialog.dismiss();
			dialog = null;
		}
		if (!git.activity.isChangingConfigurations() &&
				git.activity.isFinishing()) {
			stopped = null;
		}
	}

	private void close() {
		stopped = null;
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
	}

	void show() {
		Stopped of = stopped;
		if (of == null) {
			return;
		}
		if (dialog == null) {
			dialog = new PageDialog(git.activity);
			dialog.setOnCancelListener(d -> {
				dialog = null;
				stopped = null;
			});
			dialog.back(this::close);
			dialog.title(git.activity.getString(R.string.git_in_the_way),
					of.repository.substring(
							of.repository.lastIndexOf('/') + 1));
			ListView list = dialog.list();
			// Rows on the page's own ground; the darker one is code's.
			list.setBackgroundColor(Color.TRANSPARENT);
			list.setAdapter(new Files(of));
			list.setSelection(of.first);
			dialog.action().setVisibility(View.VISIBLE);
			dialog.action().setText(R.string.git_commit_more);
			dialog.action().setOnClickListener(v -> {
				close();
				git.commit.start(of.repository);
			});
			dialog.show();
		} else {
			((Files) dialog.list().getAdapter()).notifyDataSetChanged();
		}
	}

	private final class Files extends CommitsPage.Rows {
		private final Stopped of;

		Files(Stopped of) {
			this.of = of;
		}

		@Override
		public int getCount() {
			return of.paths.size();
		}

		@Override
		public View getView(int position, View row, ViewGroup parent) {
			String path = of.paths.get(position);
			Changes.Change change = of.changes.get(path);
			return CommitsPage.row(git.activity, row, parent,
					change != null ? CommitsPage.name(change) : path,
					change != null
							? git.activity.getString(CommitsPage.state(change))
							: "",
					R.color.se_shared,
					change != null
							? () -> git.diff.open(of.repository, change, null)
							: null);
		}
	}
}
