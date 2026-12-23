package de.markusfisch.android.shadereditor.git;

import android.content.Context;
import android.net.ConnectivityManager;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Level;

/** The dialog Clone repository and the clone that runs. */
@RequiresApi(26)
final class CloneScreen {
	// A clone being typed, running or failed.
	private static final class Cloning {
		String address = "";
		String folder = "";
		boolean folderEdited;
		// Address.Problem or Repo.Problem, or null.
		Object problem;
		String reason = "";
		String host = "";
		// Null unless it runs.
		AtomicBoolean cancelled;
		Repo.Step step = Repo.Step.CONNECTING;
		int done;
		int total;
	}

	// What runs belongs to the process, so it goes on over a new screen.
	private static Cloning cloning;

	private final DrawerGit git;
	private androidx.appcompat.app.AlertDialog dialog;
	private CloneForm form;
	private CloneProgress progress;

	CloneScreen(DrawerGit git) {
		this.git = git;
	}

	// The clone dialog of the screen that shows, or null.
	private static CloneScreen shownBy() {
		return DrawerGit.screen != null ? DrawerGit.screen.clone : null;
	}

	void addEntry(@NonNull Menu menu) {
		menu.add(Menu.NONE, R.string.git_clone_more, Menu.NONE,
				R.string.git_clone_more).setOnMenuItemClickListener(item -> {
			if (cloning == null) {
				cloning = new Cloning();
			}
			showClone();
			return true;
		});
	}

	/** The screen goes; a form that only waited is not kept for another. */
	void destroy() {
		if (!git.activity.isChangingConfigurations() && cloning != null &&
				cloning.cancelled == null) {
			cloning = null;
		}
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
	}

	void showClone() {
		Cloning clone = cloning;
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
			form = null;
			progress = null;
		}
		if (clone == null) {
			return;
		}
		if (clone.cancelled == null) {
			showForm(clone);
		} else {
			showProgress(clone);
		}
	}

	private void showForm(Cloning clone) {
		form = new CloneForm(LayoutInflater.from(git.activity).inflate(
				R.layout.dialog_git_clone, null));
		dialog = new MaterialAlertDialogBuilder(git.activity)
				.setTitle(R.string.git_clone_title)
				.setView(form.view())
				.setPositiveButton(R.string.git_clone, null)
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> cloning = null)
				.setOnCancelListener(d -> cloning = null)
				.create();
		if (dialog.getWindow() != null) {
			dialog.getWindow().setSoftInputMode(
					WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
		}
		dialog.show();
		View confirm = dialog.getButton(
				androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE);
		CloneForm shown = form;
		shown.bind(clone.address, clone.folder, (address, folder, edited) -> {
			if (!clone.address.equals(address) ||
					!clone.folder.equals(folder)) {
				clone.problem = null;
			}
			clone.address = address;
			clone.folder = folder;
			clone.folderEdited = edited;
			check(clone, shown, confirm);
		}, clone.folderEdited);
		confirm.setOnClickListener(v -> start(clone));
		check(clone, shown, confirm);
		// The names the new folder may not have.
		File root = git.library;
		git.projects.onLibrary(files -> {
			String[] names = root.list();
			return names != null ? Arrays.asList(names) : List.<String>of();
		}, problem -> List.<String>of(), names -> {
			if (form == shown) {
				shown.takenAre(names);
				check(clone, shown, confirm);
			}
		});
	}

	private void check(Cloning clone, CloneForm shown, View confirm) {
		boolean named = shown.checkName(git.activity);
		shown.tell(problemOfAddress(clone), problemElsewhere(clone));
		confirm.setEnabled(named && !clone.address.trim().isEmpty() &&
				!clone.folder.trim().isEmpty());
	}

	private String problemOfAddress(Cloning clone) {
		if (clone.problem == Address.Problem.NOT_AN_ADDRESS) {
			return git.activity.getString(R.string.git_not_an_address);
		} else if (clone.problem == Address.Problem.NOT_HTTPS) {
			return git.activity.getString(R.string.git_not_https);
		}
		return clone.problem == Repo.Problem.NO_REPOSITORY
				? git.activity.getString(R.string.git_no_repository, clone.host)
				: null;
	}

	private String problemElsewhere(Cloning clone) {
		if (!(clone.problem instanceof Repo.Problem problem)) {
			return null;
		}
		return switch (problem) {
			case UNREACHABLE -> connected()
					? git.activity.getString(R.string.git_unreachable, clone.host)
					: git.activity.getString(R.string.git_no_connection);
			case BROKEN -> git.activity.getString(R.string.git_broken);
			case NO_STORAGE -> git.activity.getString(R.string.git_no_storage);
			case OTHER -> git.activity.getString(R.string.git_not_cloned,
					clone.reason);
			case NO_REPOSITORY, CANCELLED -> null;
		};
	}

	private boolean connected() {
		ConnectivityManager manager = (ConnectivityManager)
				git.activity.getSystemService(Context.CONNECTIVITY_SERVICE);
		return manager.getActiveNetwork() != null;
	}

	private void showProgress(Cloning clone) {
		progress = new CloneProgress(LayoutInflater.from(git.activity).inflate(
				R.layout.dialog_git_progress, null));
		dialog = new MaterialAlertDialogBuilder(git.activity)
				.setTitle(git.activity.getString(R.string.git_cloning,
						clone.folder.trim()))
				.setView(progress.view())
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> cancel(clone))
				// Back is Cancel.
				.setOnCancelListener(d -> cancel(clone))
				.create();
		dialog.setCanceledOnTouchOutside(false);
		dialog.show();
		progress.show(clone.step, clone.done, clone.total, clone.host);
	}

	private static void cancel(Cloning clone) {
		if (clone.cancelled != null) {
			clone.cancelled.set(true);
		}
		if (cloning == clone) {
			cloning = null;
		}
	}

	private void start(Cloning clone) {
		Address address;
		try {
			address = Address.of(clone.address);
		} catch (Address.Refused e) {
			clone.problem = e.problem;
			check(clone, form, dialog.getButton(
					androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE));
			return;
		}
		AtomicBoolean cancelled = new AtomicBoolean();
		clone.cancelled = cancelled;
		clone.problem = null;
		clone.host = address.host();
		clone.step = Repo.Step.CONNECTING;
		showClone();
		File library = git.library;
		DrawerGit.NETWORK.execute(() -> {
			File staged = null;
			try {
				staged = Repo.stage(library);
				Repo.clone(address.url(), staged, watch(clone, cancelled));
				File whole = staged;
				DrawerGit.MAIN.post(
						() -> place(clone, cancelled, whole, address.url()));
			} catch (Repo.Failure e) {
				if (staged != null) {
					Repo.discard(staged);
				}
				DrawerGit.MAIN.post(() -> failed(clone, cancelled, e));
			}
		});
	}

	// Told to the screen at most once for each pass of the main thread.
	private static Repo.Progress watch(Cloning clone, AtomicBoolean cancelled) {
		AtomicBoolean posted = new AtomicBoolean();
		return new Repo.Progress() {
			@Override
			public void step(Repo.Step step, int done, int total) {
				synchronized (clone) {
					clone.step = step;
					clone.done = done;
					clone.total = total;
				}
				if (posted.compareAndSet(false, true)) {
					DrawerGit.MAIN.post(() -> {
						posted.set(false);
						if (shownBy() != null && shownBy().progress != null &&
								cloning == clone) {
							synchronized (clone) {
								shownBy().progress.show(clone.step, clone.done,
										clone.total, clone.host);
							}
						}
					});
				}
			}

			@Override
			public boolean cancelled() {
				return cancelled.get();
			}
		};
	}

	private void place(Cloning clone, AtomicBoolean cancelled, File staged,
			String url) {
		String name = clone.folder.trim();
		File folder = new File(git.library, name);
		git.projects.onLibrary(files -> {
			// Cancel may have been the last thing done.
			try {
				if (!cancelled.get() && Repo.place(staged, folder)) {
					return "";
				}
			} catch (java.io.IOException e) {
				Repo.discard(staged);
				return e.getMessage();
			}
			Repo.discard(staged);
			return null;
		}, problem -> problem, problem -> {
			if (cancelled.get()) {
				return;
			}
			if (problem == null || !problem.isEmpty()) {
				// A name taken meanwhile is said under its field.
				clone.cancelled = null;
				clone.problem = problem == null ? null : Repo.Problem.OTHER;
				clone.reason = problem;
			} else if (cloning == clone) {
				cloning = null;
				// Its line is there when the drawer goes into it.
				RepoLines.put(name, url);
			}
			CloneScreen on = shownBy();
			if (on == null) {
				return;
			}
			on.showClone();
			if (cloning != clone) {
				on.git.lookAgain(() -> {
					String key = on.git.projects.libraryKey();
					if (key != null) {
						on.git.host.goTo(Level.folder(key, name));
					}
				});
			}
		});
	}

	private void failed(Cloning clone, AtomicBoolean cancelled,
			Repo.Failure failure) {
		if (cancelled.get() || cloning != clone) {
			return;
		}
		clone.cancelled = null;
		clone.problem = failure.problem;
		clone.reason = failure.getMessage();
		CloneScreen on = shownBy();
		if (on != null) {
			on.showClone();
		}
	}
}
