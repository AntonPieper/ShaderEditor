package de.markusfisch.android.shadereditor.git;

import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import androidx.annotation.RequiresApi;

import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.Message;

/** A pull, told by the messages at the bottom. */
@RequiresApi(26)
final class PullMessage {
	private static final class Pulling {
		final String path;
		final AtomicBoolean cancelled = new AtomicBoolean();
		// The files are being changed: there is no Cancel any more.
		boolean merging;
		// What to tell once it ended.
		Repo.Pulled pulled;
		Repo.Failure failure;

		Pulling(String path) {
			this.path = path;
		}

		String name() {
			return path.substring(path.lastIndexOf('/') + 1);
		}

		boolean runs() {
			return pulled == null && failure == null;
		}
	}

	private static Pulling pulling;

	private final DrawerGit git;
	Snackbar bar;

	PullMessage(DrawerGit git) {
		this.git = git;
	}

	private static PullMessage shownBy() {
		return DrawerGit.screen != null ? DrawerGit.screen.pull : null;
	}

	/** The screen goes. */
	void destroy() {
		if (bar != null) {
			bar.dismiss();
			bar = null;
		}
	}

	void start(String repository) {
		if (pulling != null && pulling.runs()) {
			return;
		}
		Pulling pull = new Pulling(repository);
		pulling = pull;
		show();
		File folder = new File(git.library, repository);
		DrawerGit.NETWORK.execute(() -> {
			try {
				Repo.fetch(folder, new Repo.Progress() {
					@Override
					public void step(Repo.Step step, int done, int total) {
					}

					@Override
					public boolean cancelled() {
						return pull.cancelled.get();
					}
				});
				DrawerGit.MAIN.post(() -> merge(pull, folder));
			} catch (Repo.Failure e) {
				DrawerGit.MAIN.post(() -> pulled(pull, null, e));
			}
		});
	}

	private void merge(Pulling pull, File folder) {
		if (pull.cancelled.get()) {
			return;
		}
		pull.merging = true;
		PullMessage on = shownBy();
		if (on != null) {
			on.show();
		}
		git.projects.<Object>onLibrary(files -> {
			try {
				return Repo.merge(folder);
			} catch (Repo.Failure e) {
				return e;
			}
		}, problem -> new Repo.Failure(Repo.Problem.OTHER,
				new IllegalStateException(problem)), result -> {
			if (result instanceof Repo.Pulled done) {
				pulled(pull, done, null);
			} else {
				pulled(pull, null, (Repo.Failure) result);
			}
		});
	}

	private static void pulled(Pulling pull, Repo.Pulled done,
			Repo.Failure failure) {
		if (pulling != pull || pull.cancelled.get()) {
			return;
		}
		pull.pulled = done;
		pull.failure = failure;
		if (failure != null && failure.ssh != null) {
			pulling = null;
			AccessScreen.ask(failure, R.string.git_pull, git -> {
				git.pull.start(pull.path);
				git.clone.showClone();
			});
			return;
		}
		PullMessage on = shownBy();
		if (on == null) {
			return;
		}
		// A merge that failed half way changed files too.
		if (pull.merging) {
			on.git.lookAgain(null);
		}
		on.show();
	}

	void show() {
		Pulling pull = pulling;
		if (bar != null) {
			bar.dismiss();
			bar = null;
		}
		if (pull == null) {
			return;
		}
		Message.letGo();
		if (pull.runs()) {
			bar = Message.make(git.activity, git.activity.getString(
					R.string.git_pulling, pull.name()),
					Snackbar.LENGTH_INDEFINITE);
			if (!pull.merging) {
				bar.setAction(android.R.string.cancel, v -> {
					// The bar takes clicks while it goes away, too.
					if (!pull.merging) {
						pull.cancelled.set(true);
						pulling = null;
					}
				});
			}
			Message.hold(bar);
			return;
		}
		// Told once.
		pulling = null;
		Snackbar told = Message.make(git.activity, outcome(pull),
				Snackbar.LENGTH_LONG);
		if (pull.failure != null && offline(pull.failure.problem)) {
			told.setAction(R.string.nav_try_again, v -> start(pull.path));
		} else if (pull.failure == null && !pull.pulled.changed().isEmpty()) {
			told.setAction(R.string.git_commit_more,
					v -> git.commit.start(pull.path));
		}
		told.show();
	}

	private static boolean offline(Repo.Problem problem) {
		return problem == Repo.Problem.UNREACHABLE ||
				problem == Repo.Problem.BROKEN;
	}

	private String outcome(Pulling pull) {
		Repo.Failure failure = pull.failure;
		if (failure != null) {
			if (offline(failure.problem)) {
				return git.activity.getString(R.string.git_not_pulled_offline);
			}
			return git.activity.getString(R.string.git_not_pulled,
					switch (failure.problem) {
						case NO_STORAGE -> git.activity.getString(
								R.string.git_storage_full);
						case NO_REPOSITORY -> git.activity.getString(
								R.string.git_none_there);
						case MERGE_OPEN -> git.activity.getString(
								R.string.git_merge_open);
						default -> failure.getMessage();
					});
		}
		List<String> changed = pull.pulled.changed();
		if (changed.size() == 1) {
			return git.activity.getString(R.string.git_changed_here,
					changed.get(0));
		} else if (!changed.isEmpty()) {
			return git.activity.getResources().getQuantityString(
					R.plurals.git_changed_here_more, changed.size() - 1,
					changed.get(0), changed.size() - 1);
		}
		int files = pull.pulled.files();
		return files == 0
				? git.activity.getString(R.string.git_up_to_date)
				: git.activity.getResources().getQuantityString(
						R.plurals.git_pulled, files, files);
	}
}
