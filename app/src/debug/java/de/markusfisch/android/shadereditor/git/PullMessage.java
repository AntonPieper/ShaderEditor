package de.markusfisch.android.shadereditor.git;

import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import androidx.annotation.RequiresApi;

import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.Message;

/** A pull or a push, told by the messages at the bottom; one at a time. */
@RequiresApi(26)
final class PullMessage {
	private static final class Pulling {
		final String path;
		final boolean push;
		final AtomicBoolean cancelled = new AtomicBoolean();
		// The files are being changed: there is no Cancel any more.
		boolean merging;
		// What to tell once it ended.
		Repo.Pulled pulled;
		Repo.Pushed pushed;
		Repo.Failure failure;

		Pulling(String path, boolean push) {
			this.path = path;
			this.push = push;
		}

		String name() {
			return path.substring(path.lastIndexOf('/') + 1);
		}

		boolean runs() {
			return pulled == null && pushed == null && failure == null;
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
		start(repository, false);
	}

	void push(String repository) {
		start(repository, true);
	}

	private void start(String repository, boolean push) {
		if (pulling != null && pulling.runs()) {
			return;
		}
		Pulling pull = new Pulling(repository, push);
		pulling = pull;
		show();
		File folder = new File(git.library, repository);
		Repo.Progress progress = new Repo.Progress() {
			@Override
			public void step(Repo.Step step, int done, int total) {
			}

			@Override
			public boolean cancelled() {
				return pull.cancelled.get();
			}
		};
		DrawerGit.NETWORK.execute(() -> {
			try {
				if (push) {
					Repo.Pushed done = Repo.push(folder, progress);
					DrawerGit.MAIN.post(() -> {
						pull.pushed = done;
						ended(pull);
					});
				} else {
					Repo.fetch(folder, progress);
					DrawerGit.MAIN.post(() -> merge(pull, folder));
				}
			} catch (Repo.Failure e) {
				DrawerGit.MAIN.post(() -> {
					pull.failure = e;
					ended(pull);
				});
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
				pull.pulled = done;
			} else {
				pull.failure = (Repo.Failure) result;
			}
			ended(pull);
		});
	}

	private static void ended(Pulling pull) {
		PullMessage on = shownBy();
		if (pull.push && on != null) {
			// Cancelled too late, too: what waits is counted again.
			on.git.host.relist();
		}
		if (pulling != pull || pull.cancelled.get()) {
			return;
		}
		Repo.Failure failure = pull.failure;
		if (failure != null && failure.ssh != null) {
			pulling = null;
			AccessScreen.ask(failure, pull.push
					? R.string.git_push
					: R.string.git_pull, git -> {
				git.pull.start(pull.path, pull.push);
				git.clone.showClone();
			});
			return;
		}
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
					pull.push ? R.string.git_pushing : R.string.git_pulling,
					pull.name()),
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
			told.setAction(R.string.nav_try_again,
					v -> start(pull.path, pull.push));
		} else if (pull.failure != null &&
				pull.failure.problem == Repo.Problem.BEHIND) {
			told.setAction(R.string.git_pull, v -> start(pull.path));
		} else if (pull.pulled != null && !pull.pulled.changed().isEmpty()) {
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
				return git.activity.getString(pull.push
						? R.string.git_not_pushed_offline
						: R.string.git_not_pulled_offline);
			}
			return git.activity.getString(pull.push
							? R.string.git_not_pushed
							: R.string.git_not_pulled,
					switch (failure.problem) {
						case NO_STORAGE -> git.activity.getString(
								R.string.git_storage_full);
						case NO_REPOSITORY -> git.activity.getString(
								R.string.git_none_there);
						case MERGE_OPEN -> git.activity.getString(
								R.string.git_merge_open);
						case BEHIND -> git.activity.getString(
								R.string.git_behind, failure.getMessage());
						case PARTED -> git.activity.getString(
								R.string.git_parted, failure.getMessage());
						case HOST_ED25519 -> git.activity.getString(
								R.string.git_host_ed25519, failure.getMessage());
						default -> failure.getMessage();
					});
		}
		if (pull.push) {
			int commits = pull.pushed.commits();
			return !pull.pushed.moved()
					? git.activity.getString(R.string.git_up_to_date)
					: commits > 0
					? git.activity.getResources().getQuantityString(
							R.plurals.git_pushed, commits, commits)
					// Another branch there had them all.
					: git.activity.getString(R.string.git_pushed_branch,
							pull.pushed.branch());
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
