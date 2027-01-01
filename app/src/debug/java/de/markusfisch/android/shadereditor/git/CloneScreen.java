package de.markusfisch.android.shadereditor.git;

import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.view.MenuFocus;

/** The dialog Clone repository and the clone that runs. */
@RequiresApi(26)
final class CloneScreen {
	// A clone being typed, running or failed.
	private static final class Cloning {
		String address = "";
		String folder = "";
		// Address.Problem or Repo.Problem, or null.
		Object problem;
		String reason = "";
		// What signs in to this clone: typed here, not kept yet.
		Login given;
		String host = "";
		// Null unless it runs.
		AtomicBoolean cancelled;
		volatile At at;
	}

	// How far the clone that runs has come.
	private record At(Repo.Step step, int done, int total) {
	}

	private static final String STATE = "git-clone";
	private static final String ADDRESS = "address";
	private static final String FOLDER = "folder";

	// What runs belongs to the process, so it goes on over a new screen.
	private static Cloning cloning;

	private final DrawerGit git;
	private androidx.appcompat.app.AlertDialog dialog;
	private CloneForm form;
	// The view of the dialog of the clone that runs, or null.
	private View running;

	CloneScreen(DrawerGit git) {
		this.git = git;
		git.keep(STATE, typed -> {
			if (typed.containsKey(ADDRESS)) {
				cloning = new Cloning();
				cloning.address = typed.getString(ADDRESS);
				cloning.folder = typed.getString(FOLDER);
			}
		}, () -> {
			Bundle state = new Bundle();
			if (cloning != null) {
				String address = Address.toSave(cloning.address);
				state.putString(ADDRESS, address);
				// A folder that follows the address follows what is saved.
				state.putString(FOLDER, cloning.folder.equals(
						Address.folderOf(cloning.address))
						? Address.folderOf(address) : cloning.folder);
			}
			return state;
		});
	}

	// Goes on with the clone there is; in another process from url, as what
	// was typed is saved only as far as no token may be in it.
	static AccessScreen.Then again(String url) {
		return (git, typed, key) -> {
			Cloning clone = cloning;
			if (clone == null) {
				return;
			}
			if (url != null) {
				if (clone.folder.equals(Address.folderOf(clone.address))) {
					clone.folder = Address.folderOf(url);
				}
				clone.address = url;
			}
			clone.given = typed;
			if (key) {
				clone.address = overSsh(clone);
			}
			git.clone.start(clone);
		};
	}

	// The clone dialog of the screen that shows, or null.
	private static CloneScreen shownBy() {
		return DrawerGit.screen != null ? DrawerGit.screen.clone : null;
	}

	void addEntry(@NonNull Menu menu) {
		menu.add(Menu.NONE, R.string.git_clone_more, Menu.NONE,
				R.string.git_clone_more).setOnMenuItemClickListener(item -> {
			MenuFocus.keep();
			if (cloning == null) {
				cloning = new Cloning();
			}
			showClone();
			return true;
		});
	}

	/** The screen goes; where that ends it, a form that only waited too. */
	void destroy() {
		// Not while Android only took it, as it may behind the browser
		// somebody adds the key in.
		if (git.activity.isFinishing() && cloning != null &&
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
			running = null;
		}
		// Behind a question it waits.
		if (clone == null || AccessScreen.asks()) {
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
				.setNeutralButton(R.string.git_use_key, null)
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
		shown.bind(clone.address, clone.folder, clone.given,
				login -> clone.given = login,
				(address, folder) -> {
			if (!clone.address.equals(address) ||
					!clone.folder.equals(folder)) {
				clone.problem = null;
			}
			clone.address = address;
			clone.folder = folder;
			check(clone, shown, confirm);
		});
		confirm.setOnClickListener(v -> start(clone));
		dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)
				.setOnClickListener(v -> {
					clone.address = overSsh(clone);
					start(clone);
				});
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
		dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)
				.setVisibility(clone.problem == Repo.Problem.NO_REPOSITORY &&
						overSsh(clone) != null ? View.VISIBLE : View.GONE);
		confirm.setEnabled(named && !clone.address.trim().isEmpty() &&
				!clone.folder.trim().isEmpty());
	}

	// The address for a key where the one typed is not, or null.
	private static String overSsh(Cloning clone) {
		try {
			Address address = Address.of(clone.address);
			return address.ssh() ? null : address.overSsh().url();
		} catch (Address.Refused e) {
			return null;
		}
	}

	private String problemOfAddress(Cloning clone) {
		if (clone.problem == Address.Problem.NOT_AN_ADDRESS) {
			return git.activity.getString(R.string.git_not_an_address);
		} else if (clone.problem == Address.Problem.OTHER_SCHEME) {
			return git.activity.getString(R.string.git_not_https);
		}
		return clone.problem == Repo.Problem.NO_REPOSITORY
				? git.activity.getString(overSsh(clone) != null
						? R.string.git_no_repository
						: R.string.git_no_repository_key, clone.host)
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
			case HOST_ED25519 -> git.activity.getString(
					R.string.git_host_ed25519, clone.host);
			case NO_STORAGE -> git.activity.getString(R.string.git_no_storage);
			case NO_KEY_STORE -> git.activity.getString(
					R.string.git_key_store_retry);
			case LOCAL_NETWORK -> git.activity.getString(
					R.string.git_local_network);
			case OTHER_SIGN_IN -> git.activity.getString(
					R.string.git_other_sign_in, clone.host);
			case OTHER -> git.activity.getString(R.string.git_not_cloned,
					clone.reason);
			// Said elsewhere, or not of a clone.
			case NO_REPOSITORY, CANCELLED, MERGE_OPEN, CHANGED, UNSAVED,
					SIGN_IN, REFUSED, EXPIRED, MAY_NOT_WRITE,
					NOT_FOR_REPOSITORY,
					FILE_AND_FOLDER, SUBMODULE, IN_PLACE_OF_FOLDER, UNRELATED,
					BEHIND, PARTED, KEY_NEW, KEY_UNKNOWN, KEY_REPLACED,
					HOST_UNKNOWN, HOST_CHANGED, NOT_PUSHED -> null;
		};
	}

	private boolean connected() {
		ConnectivityManager manager = (ConnectivityManager)
				git.activity.getSystemService(Context.CONNECTIVITY_SERVICE);
		return manager.getActiveNetwork() != null;
	}

	private void showProgress(Cloning clone) {
		running = LayoutInflater.from(git.activity).inflate(
				R.layout.dialog_git_progress, null);
		dialog = new MaterialAlertDialogBuilder(git.activity)
				.setTitle(R.string.git_cloning)
				.setMessage(clone.folder.trim())
				.setView(running)
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> cancel(clone))
				// Back is Cancel.
				.setOnCancelListener(d -> cancel(clone))
				.create();
		dialog.setCanceledOnTouchOutside(false);
		dialog.show();
		tellProgress(clone);
	}

	// The bar and the line of the clone that runs, in Git's own words.
	private void tellProgress(Cloning clone) {
		LinearProgressIndicator bar = running.findViewById(R.id.git_progress);
		TextView line = running.findViewById(R.id.git_step);
		At at = clone.at;
		boolean counted = at.step() != Repo.Step.CONNECTING && at.total() > 0;
		// The indicator changes between the two kinds only while hidden.
		if (bar.isIndeterminate() == counted) {
			bar.setVisibility(View.INVISIBLE);
			bar.setIndeterminate(!counted);
			bar.setVisibility(View.VISIBLE);
		}
		if (counted) {
			bar.setMax(at.total());
			bar.setProgressCompat(at.done(), false);
		}
		line.setText(!counted
				? git.activity.getString(R.string.git_connecting, clone.host)
				: git.activity.getString(switch (at.step()) {
					case RESOLVING -> R.string.git_resolving;
					case CHECKING_OUT -> R.string.git_checking_out;
					default -> R.string.git_receiving;
				}, at.done(), at.total()));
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
		// A token in a query waited for the address to be whole.
		Address.Taken taken = Address.takeOut(clone.address);
		if (taken.login() != null) {
			clone.address = taken.text();
			clone.given = taken.login();
		}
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
		clone.host = address.ssh() ? address.forge() : address.host();
		clone.at = new At(Repo.Step.CONNECTING, 0, 0);
		showClone();
		File library = git.library;
		Logins logins = git.logins;
		Login given = clone.given;
		DrawerGit.NETWORK.execute(() -> {
			File staged = null;
			try {
				staged = Repo.stage(library);
				Repo.clone(address.url(), staged, watch(clone, cancelled),
						logins, given);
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
				clone.at = new At(step, done, total);
				if (posted.compareAndSet(false, true)) {
					DrawerGit.MAIN.post(() -> {
						posted.set(false);
						CloneScreen on = shownBy();
						if (on != null && on.running != null &&
								cloning == clone) {
							on.tellProgress(clone);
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
				// Cancelled between the rename and its answer.
				if (problem != null && problem.isEmpty()) {
					git.projects.onLibrary(files -> {
						Repo.delete(folder);
						return null;
					}, failed -> null, done -> {
					});
				}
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
		if (failure.ssh != null || failure.https != null) {
			AccessScreen.ask(failure, R.string.git_clone, clone.given,
					again(null));
			return;
		}
		CloneScreen on = shownBy();
		if (on == null) {
			return;
		}
		on.showClone();
		if (failure.problem == Repo.Problem.LOCAL_NETWORK) {
			LocalNetwork.ask(on.git, granted -> {
				CloneScreen now = shownBy();
				if (granted && now != null && cloning == clone) {
					now.start(clone);
				}
			});
		}
	}
}
