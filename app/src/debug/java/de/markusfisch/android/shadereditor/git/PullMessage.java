package de.markusfisch.android.shadereditor.git;

import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.RequiresApi;

import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.Message;

/** A pull or a push, told by the messages at the bottom; one at a time. */
@RequiresApi(26)
final class PullMessage {
	// What was asked for; MERGED pushes a merge just made.
	enum Task { PULL, PUSH, PULL_AND_PUSH, MERGED, FETCH }

	/** A pull or push to go on with once a question is answered. */
	record Again(String path, Task task, boolean key, String first)
			implements AccessScreen.Then {
		private static final String PATH = "path";
		private static final String TASK = "task";
		private static final String KEY = "key";
		private static final String FIRST = "first";

		@Override
		public void go(DrawerGit git, Login typed, boolean key) {
			git.pull.start(path, task, typed, key || this.key, first);
			git.clone.showClone();
		}

		@Override
		public void save(Bundle into) {
			into.putString(PATH, path);
			into.putString(TASK, task.name());
			into.putBoolean(KEY, key);
			into.putString(FIRST, first);
		}

		/** As saved, or null where what was asked for is no pull or push. */
		static Again of(Bundle saved) {
			String path = saved.getString(PATH);
			return path == null ? null : new Again(path,
					Task.valueOf(saved.getString(TASK)),
					saved.getBoolean(KEY), saved.getString(FIRST));
		}

		// What the button of the question says.
		int go() {
			return task == Task.PUSH || task == Task.MERGED
					? R.string.git_push
					: R.string.git_pull;
		}
	}

	private static final class Pulling {
		final String path;
		final Task task;
		final boolean push;
		final AtomicBoolean cancelled = new AtomicBoolean();
		// The files are being changed: there is no Cancel any more.
		boolean merging;
		// What it changed was looked at; only the message may be left.
		boolean looked;
		Login given;
		// The key was chosen instead of https, and is not yet kept.
		boolean key;
		// The address of a first push, which the repository has not yet.
		String first;
		// What to tell once it ended.
		Repo.Pulled pulled;
		Repo.Pushed pushed;
		Repo.Failure failure;
		// A file in the way that Commit does not list, as an ignored one.
		String unlisted;

		Pulling(String path, Task task) {
			this.path = path;
			this.task = task;
			push = task == Task.PUSH || task == Task.MERGED;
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
			Message.dismiss(bar);
			bar = null;
		}
	}

	void start(String repository) {
		start(repository, Task.PULL);
	}

	/** Push; before anything went anywhere it is asked where to. */
	void push(String repository) {
		if (git.lines.unpublished(repository)) {
			git.publish.ask(repository);
		} else {
			start(repository, Task.PUSH);
		}
	}

	/** The first push, to url, signing in with given where it is typed. */
	void publish(String repository, String url, Login given) {
		start(repository, Task.PUSH, given, false, url);
	}

	/** Fetch, for the branches the host has. */
	void fetch(String repository) {
		start(repository, Task.FETCH);
	}

	/** Whether something of the network runs for repository. */
	boolean runs(String repository) {
		return pulling != null && pulling.runs() &&
				pulling.path.equals(repository);
	}

	void pullAndPush(String repository) {
		start(repository, Task.PULL_AND_PUSH);
	}

	/** A merge was committed: push it, or say how many commits wait. */
	void merged(String repository, int commits, boolean push) {
		if (push) {
			start(repository, Task.MERGED);
			return;
		}
		Message.letGo();
		Message.make(git.activity, git.activity.getResources()
						.getQuantityString(R.plurals.git_merged_waiting,
								commits, commits), Snackbar.LENGTH_LONG)
				.setAction(R.string.git_push,
						v -> start(repository, Task.MERGED)).show();
	}

	private void start(String repository, Task task) {
		start(repository, task, null, false, null);
	}

	private void start(String repository, Task task, Login given,
			boolean key, String first) {
		start(repository, task, given, key, first, true);
	}

	// given signs in over https; with key, the key does from now on. asked:
	// the user did, else it goes on from what ran before.
	private void start(String repository, Task task, Login given,
			boolean key, String first, boolean asked) {
		if (pulling != null && pulling.runs()) {
			// One at a time: say which, also where its bar was replaced.
			if (bar == null || !bar.isShownOrQueued()) {
				show(true);
			}
			return;
		}
		Pulling pull = new Pulling(repository, task);
		pull.given = given;
		pull.key = key;
		pull.first = first;
		pulling = pull;
		show(asked);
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
		Logins logins = git.logins;
		DrawerGit.NETWORK.execute(() -> {
			try {
				if (pull.push) {
					Repo.Held held = first == null ? null : Repo.look(folder,
							first, progress, logins, given, key);
					if (held != null) {
						DrawerGit.MAIN.post(() -> held(pull, held));
						return;
					}
					Repo.Pushed done = Repo.push(folder, progress, logins,
							given, key, first);
					DrawerGit.MAIN.post(() -> {
						pull.pushed = done;
						ended(pull);
					});
				} else {
					Repo.fetch(folder, progress, logins, given, key);
					DrawerGit.MAIN.post(() -> {
						if (pull.task == Task.FETCH) {
							pull.pulled = new Repo.Pulled(0, List.of());
							ended(pull);
						} else {
							merge(pull, folder);
						}
					});
				}
			} catch (Repo.Failure e) {
				DrawerGit.MAIN.post(() -> {
					pull.failure = e;
					ended(pull);
				});
			}
		});
	}

	// The host is not empty: asked before anything goes there.
	private static void held(Pulling pull, Repo.Held held) {
		if (pulling != pull || pull.cancelled.get()) {
			return;
		}
		pulling = null;
		PullMessage on = shownBy();
		if (on != null) {
			on.show();
		}
		PublishScreen.held(pull.path, held);
	}

	private void merge(Pulling pull, File folder) {
		if (pull.cancelled.get()) {
			return;
		}
		pull.merging = true;
		PullMessage on = shownBy();
		if (on != null && on.bar != null) {
			// Too late to cancel. The same bar: another one would wait for
			// this one to go, and the merge may be done before.
			on.bar.setAction(null, null);
		}
		git.unsaved(pull.path, unsaved ->
				git.projects.<Object>onLibrary(files -> {
					try {
						Repo.Pulled done = Repo.merge(folder, unsaved);
						if (!done.changed().isEmpty()) {
							try {
								pull.unlisted = unlisted(Changes.look(folder,
										unsaved), done.changed());
							} catch (Repo.Failure e) {
								// What stopped the pull is still told.
							}
						}
						return done;
					} catch (Repo.Failure e) {
						return e;
					}
				}, CommitSheet::failure, result -> {
					if (result instanceof Repo.Pulled done) {
						pull.pulled = done;
					} else {
						pull.failure = (Repo.Failure) result;
					}
					ended(pull);
				}));
	}

	// The first of paths that no commit can take, or null.
	private static String unlisted(Changes.Look look, List<String> paths) {
		next:
		for (String path : paths) {
			for (Changes.Change change : look.files()) {
				if (path.equals(change.path()) ||
						path.equals(change.from()) ||
						change.path().startsWith(path + "/")) {
					continue next;
				}
			}
			return path;
		}
		return null;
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
		if (failure != null &&
				(failure.ssh != null || failure.https != null)) {
			pulling = null;
			Again again = new Again(pull.path, pull.task, pull.key, pull.first);
			AccessScreen.ask(failure, again.go(), pull.given, again);
			return;
		}
		if (on == null) {
			return;
		}
		if (failure != null &&
				failure.problem == Repo.Problem.LOCAL_NETWORK) {
			LocalNetwork.ask(on.git, granted -> {
				PullMessage now = shownBy();
				if (now == null) {
					return;
				}
				if (granted) {
					// What was told meanwhile is over.
					if (pulling == pull) {
						pulling = null;
					}
					now.start(pull.path, pull.task, pull.given, pull.key,
							pull.first);
				} else {
					now.show();
				}
			});
			return;
		}
		on.show();
	}

	void show() {
		show(false);
	}

	// What comes by itself takes no other message's place; asked, the user
	// just did something.
	private void show(boolean asked) {
		Pulling pull = pulling;
		boolean another = !asked && Message.holdsAnother(bar);
		if (bar != null) {
			Message.dismiss(bar);
			bar = null;
		}
		if (pull == null) {
			return;
		}
		if (pull.runs()) {
			if (another) {
				return;
			}
			Message.letGo();
			bar = Message.make(git.activity, git.activity.getString(
					pull.push ? R.string.git_pushing : R.string.git_pulling,
					pull.name()),
					Snackbar.LENGTH_INDEFINITE);
			if (!pull.merging) {
				bar.setAction(android.R.string.cancel, v -> {
					pull.cancelled.set(true);
					pulling = null;
				});
			}
			Message.hold(bar);
			return;
		}
		if (!pull.looked) {
			pull.looked = true;
			if (pull.task == Task.FETCH) {
				git.branches.refresh();
			}
			// A merge that failed half way changed files too. The picture
			// is built again: it may only read one of them.
			if (pull.merging) {
				git.lookAgain(() -> {
					if (DrawerGit.screen != null) {
						DrawerGit.screen.host.buildAgain();
					}
				});
			}
			Repo.Pulled pulled = pull.pulled;
			if (pulled != null && pulled.open()) {
				pulling = null;
				git.merge.start(pull.path, true);
				return;
			} else if (pulled != null && pulled.changed().isEmpty() &&
					pull.task == Task.PULL_AND_PUSH) {
				pulling = null;
				start(pull.path, pulled.merged() ? Task.MERGED : Task.PUSH,
						null, false, null, false);
				return;
			}
		}
		if (pull.task == Task.FETCH && pull.failure == null) {
			pulling = null;
			return;
		}
		if (LocalNetwork.asks() && pull.failure != null &&
				pull.failure.problem == Repo.Problem.LOCAL_NETWORK) {
			// It is not refused yet: a turn of the screen comes here.
			return;
		}
		if (another) {
			// Another action's Undo goes first.
			Message.whenFree(() -> {
				PullMessage on = shownBy();
				if (on != null && pulling == pull) {
					on.show();
				}
			});
			return;
		}
		// Told once, by the screen there is, which may have come since.
		pulling = null;
		Message.letGo();
		Repo.Pulled pulled = pull.pulled;
		Snackbar told = Message.make(git.activity, outcome(pull),
				Snackbar.LENGTH_LONG);
		Repo.Problem problem = pull.failure != null
				? pull.failure.problem
				: null;
		if (problem == Repo.Problem.LOCAL_NETWORK) {
			told.setAction(R.string.settings,
					v -> LocalNetwork.settings(git.activity));
		} else if (offline(problem)) {
			told.setAction(pull.task == Task.MERGED
							? R.string.git_push
							: R.string.nav_try_again,
					v -> start(pull.path, pull.task, pull.given, pull.key,
							pull.first));
		} else if (pull.first != null && (problem == Repo.Problem.BEHIND ||
				problem == Repo.Problem.PARTED)) {
			// Somebody pushed there since it was looked at. There is no
			// remote to pull from yet: it is looked at again.
			told.setAction(R.string.nav_try_again,
					v -> start(pull.path, pull.task, pull.given, pull.key,
							pull.first));
		} else if (problem == Repo.Problem.BEHIND) {
			told.setAction(R.string.git_pull,
					v -> start(pull.path, Task.PULL));
		} else if (problem == Repo.Problem.NOT_PUSHED) {
			told.setAction(R.string.git_push,
					v -> start(pull.path, Task.PUSH));
		} else if (problem == Repo.Problem.PARTED) {
			told.setAction(R.string.git_pull_push,
					v -> start(pull.path, Task.PULL_AND_PUSH));
		} else if (problem == Repo.Problem.MERGE_OPEN) {
			told.setAction(R.string.git_merge_more,
					v -> git.merge.start(pull.path));
		} else if (problem == Repo.Problem.UNSAVED) {
			told.setAction(R.string.git_commit_more,
					v -> git.commit.start(pull.path));
		} else if (pull.unlisted != null) {
			// Read as long as the other ones about files.
			Message.hold(told);
			return;
		} else if (pulled != null && !pulled.changed().isEmpty()) {
			inTheWay(told, pull.path, pulled.changed());
			return;
		}
		if (problem == Repo.Problem.LOCAL_NETWORK) {
			// Four lines and a button take longer to read than one.
			Message.hold(told);
		} else {
			told.show();
		}
	}

	// Up to two files are named, more are counted and listed by a tap. So
	// are names too long for three lines, which is known once laid out.
	private void inTheWay(Snackbar told, String repository,
			List<String> changed) {
		View.OnClickListener list =
				v -> git.inTheWay.open(repository, changed);
		if (changed.size() > 2) {
			told.setAction(R.string.git_show_files, list);
		} else {
			told.setAction(R.string.git_commit_more,
					v -> git.commit.start(repository));
			TextView text = told.getView().findViewById(
					com.google.android.material.R.id.snackbar_text);
			String counted = counted(changed.size());
			text.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
				if (text.getLineCount() > 3 &&
						!counted.contentEquals(text.getText())) {
					v.post(() -> told.setText(counted)
							.setAction(R.string.git_show_files, list));
				}
			});
		}
		Message.hold(told);
	}

	private String counted(int files) {
		return git.activity.getResources().getQuantityString(
				R.plurals.git_changed_here_count, files, files);
	}

	private static boolean offline(Repo.Problem problem) {
		return problem == Repo.Problem.UNREACHABLE ||
				problem == Repo.Problem.BROKEN;
	}

	private String outcome(Pulling pull) {
		Repo.Failure failure = pull.failure;
		if (failure != null) {
			if (offline(failure.problem)) {
				return git.activity.getString(pull.task == Task.MERGED
						? R.string.git_merged_offline
						: pull.push
						? R.string.git_not_pushed_offline
						: R.string.git_not_pulled_offline);
			}
			return git.activity.getString(pull.task == Task.MERGED
							? R.string.git_merged_not_pushed
							: pull.push
							? R.string.git_not_pushed
							: R.string.git_not_pulled,
					switch (failure.problem) {
						case NO_REPOSITORY -> pull.first == null
								? git.activity.getString(
										R.string.git_none_there)
								: pull.key || !Repo.overHttps(pull.first)
								? git.activity.getString(
										R.string.git_no_repository_key,
										Repo.forge(pull.first))
								: git.activity.getString(
										R.string.git_none_at_address);
						case MERGE_OPEN -> git.activity.getString(
								R.string.git_merge_open);
						case BEHIND -> git.activity.getString(
								R.string.git_behind, failure.getMessage());
						case PARTED -> git.activity.getString(
								R.string.git_parted, failure.getMessage());
						case HOST_ED25519 -> git.activity.getString(
								R.string.git_host_ed25519, failure.getMessage());
						case OTHER_SIGN_IN -> git.activity.getString(
								R.string.git_other_sign_in,
								failure.getMessage());
						case UNRELATED -> git.activity.getString(
								R.string.git_unrelated);
						case NOT_PUSHED -> git.activity.getString(
								R.string.git_not_on_host,
								git.lines.branch(pull.path),
								failure.getMessage());
						case NO_KEY_STORE -> git.activity.getString(
								R.string.git_key_store_retry);
						case LOCAL_NETWORK -> git.activity.getString(
								R.string.git_local_network);
						default -> MergeSheet.reason(git.activity, failure);
					});
		}
		if (pull.push) {
			int commits = pull.pushed.commits();
			return !pull.pushed.moved()
					? git.activity.getString(R.string.git_up_to_date)
					: pull.task == Task.MERGED
					? git.activity.getString(R.string.git_merged_pushed)
					: commits > 0
					? git.activity.getResources().getQuantityString(
							R.plurals.git_pushed, commits, commits)
					// Another branch there had them all.
					: git.activity.getString(R.string.git_pushed_branch,
							pull.pushed.branch());
		}
		List<String> changed = pull.pulled.changed();
		if (pull.unlisted != null) {
			// The drawer lists no hidden file: it cannot be moved here.
			boolean hidden = pull.unlisted.startsWith(".") ||
					pull.unlisted.contains("/.");
			return git.activity.getString(hidden
					? R.string.git_not_pulled_hidden
					: R.string.git_not_pulled_move, pull.unlisted);
		} else if (changed.size() == 1) {
			return git.activity.getString(R.string.git_changed_here,
					changed.get(0));
		} else if (changed.size() == 2) {
			return git.activity.getString(R.string.git_changed_here_two,
					changed.get(0), changed.get(1));
		} else if (!changed.isEmpty()) {
			return counted(changed.size());
		}
		int files = pull.pulled.files();
		return files == 0
				? git.activity.getString(R.string.git_up_to_date)
				: git.activity.getResources().getQuantityString(
						pull.pulled.merged()
								? R.plurals.git_pulled_merged
								: R.plurals.git_pulled, files, files);
	}
}
