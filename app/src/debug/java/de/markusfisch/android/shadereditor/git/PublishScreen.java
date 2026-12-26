package de.markusfisch.android.shadereditor.git;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.DialogInterface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;

import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * A folder becomes a repository, in Git's steps: Initialize, then where the
 * first push goes, and what to do where something is there already.
 */
@RequiresApi(26)
final class PublishScreen {
	// Push where, for one repository; typed is without a token.
	private static final class Where {
		final String path;
		String typed;
		Login given;

		Where(String path, String typed) {
			this.path = path;
			this.typed = typed;
		}
	}

	private record Full(String path, Repo.Held held) {
	}

	// A repository just made, which Undo removes.
	private record Made(String path, List<String> inside) {
	}

	private static final String STATE = "git-where";
	private static final String PATH = "path";
	private static final String TYPED = "typed";

	// They belong to the process: a turn, or a visit to a browser, keeps
	// what was asked.
	private static Where where;
	private static Full full;
	private static Made made;
	// The address typed last for a repository, offered again.
	private static Where last;

	private final DrawerGit git;
	AlertDialog dialog;
	Snackbar bar;

	PublishScreen(DrawerGit git) {
		this.git = git;
		git.keep(STATE, state -> {
			String path = state.getString(PATH);
			if (path != null && git.has(path)) {
				where = new Where(path, state.getString(TYPED));
			}
		}, () -> {
			Bundle state = new Bundle();
			if (where != null) {
				state.putString(PATH, where.path);
				state.putString(TYPED, Address.toSave(where.typed));
			}
			return state;
		});
	}

	/** Make a repository of the folder at path of the library. */
	void init(String path) {
		File folder = new File(git.library, path);
		git.projects.<Object>onLibrary(files -> {
			try {
				return Init.init(git.library, folder);
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			DrawerGit on = DrawerGit.screen;
			if (result instanceof Repo.Failure failure) {
				if (on != null) {
					on.publish.tell(on.activity.getString(
							R.string.git_not_initialized,
							MergeSheet.reason(on.activity, failure)));
				}
				return;
			}
			@SuppressWarnings("unchecked")
			List<String> inside = (List<String>) result;
			made = new Made(path, inside);
			changed(path);
			if (on != null) {
				on.publish.show();
			}
		});
	}

	// The lines under the paths are read anew.
	private static void changed(String path) {
		RepoLines.forget(path);
		if (DrawerGit.screen != null) {
			DrawerGit.screen.host.relist();
		}
	}

	private void undo(String path) {
		File folder = new File(git.library, path);
		git.projects.<Object>onLibrary(files -> {
			try {
				return Init.undo(git.library, folder);
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			changed(path);
			DrawerGit on = DrawerGit.screen;
			if (on != null && !Boolean.TRUE.equals(result)) {
				on.publish.tell(on.activity.getString(R.string.git_undo_failed,
						result instanceof Repo.Failure failure
								? MergeSheet.reason(on.activity, failure)
								: on.activity.getString(
										R.string.git_has_commits)));
			}
		});
	}

	private void tell(String message) {
		Message.letGo();
		Message.make(git.activity, message, Snackbar.LENGTH_LONG).show();
	}

	/** Where shall the repository at path, which has no remote, go? */
	void ask(String path) {
		if (last != null && last.path.equals(path)) {
			where = new Where(path, last.typed);
			show();
			return;
		}
		File folder = new File(git.library, path);
		// The address as it is kept, not as the line shows it.
		git.projects.<String>onLibrary(files -> {
			String kept = Repo.remote(folder);
			return kept != null ? Address.toSave(kept) : "";
		}, problem -> "", kept -> {
			DrawerGit on = DrawerGit.screen;
			where = new Where(path, kept);
			if (on != null) {
				on.publish.show();
			}
		});
	}

	/** Undo of Initialize is over: something is being done with it. */
	void forgetUndo() {
		made = null;
		if (bar != null) {
			Message.dismiss(bar);
			bar = null;
		}
	}

	/**
	 * The host already holds something where the push would go; asked by
	 * the screen there is, or by the next one.
	 */
	static void held(String path, Repo.Held held) {
		full = new Full(path, held);
		if (DrawerGit.screen != null) {
			DrawerGit.screen.publish.show();
		}
	}

	/** The screen goes; what is asked stays. */
	void destroy() {
		if (git.activity.isFinishing()) {
			where = null;
			full = null;
			made = null;
		}
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
		if (bar != null) {
			Message.dismiss(bar);
			bar = null;
		}
	}

	void show() {
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
		if (made != null) {
			showMade(made);
		}
		if (full != null) {
			showFull(full);
		} else if (where != null) {
			showWhere(where);
		}
	}

	private void showMade(Made done) {
		if (bar != null) {
			Message.dismiss(bar);
		}
		String name = done.path().substring(done.path().lastIndexOf('/') + 1);
		String text = done.inside().isEmpty()
				? git.activity.getString(R.string.git_initialized, name)
				: git.activity.getResources().getQuantityString(
						R.plurals.git_initialized_inside,
						done.inside().size(), name,
						String.join(", ", done.inside()));
		Message.letGo();
		Snackbar told = Message.make(git.activity, text,
				Snackbar.LENGTH_LONG);
		told.setAction(R.string.undo, v -> {
			made = null;
			bar = null;
			undo(done.path());
		});
		told.addCallback(new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar dismissed, int event) {
				// Not where the screen goes, which shows it again.
				if (event != DISMISS_EVENT_MANUAL && made == done) {
					made = null;
				}
			}
		});
		bar = told;
		Message.hold(told);
	}

	private void showWhere(Where asked) {
		View view = LayoutInflater.from(git.activity).inflate(
				R.layout.dialog_git_where, null);
		EditText field = view.findViewById(R.id.git_where_address);
		TextInputLayout layout = view.findViewById(R.id.git_where_layout);
		field.setText(asked.typed);
		field.setSelection(field.length());
		String name = asked.path.substring(asked.path.lastIndexOf('/') + 1);
		page(view, R.id.git_where_github,
				"https://github.com/new?name=" + forPage(name));
		page(view, R.id.git_where_gitlab,
				"https://gitlab.com/projects/new");
		page(view, R.id.git_where_codeberg,
				"https://codeberg.org/repo/create");
		dialog = new MaterialAlertDialogBuilder(git.activity)
				.setTitle(R.string.git_where_title)
				.setView(view)
				.setPositiveButton(R.string.git_push, null)
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> where = null)
				.setOnCancelListener(d -> where = null)
				.show();
		Button push = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
		push.setEnabled(!asked.typed.isBlank());
		field.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				// A token in the address never stays in the field.
				Address.Taken taken = Address.takeOutTyped(s.toString());
				if (!taken.text().equals(s.toString())) {
					asked.given = taken.login() != null
							? taken.login() : asked.given;
					s.replace(0, s.length(), taken.text());
					return;
				}
				asked.typed = s.toString();
				layout.setError(null);
				push.setEnabled(!asked.typed.isBlank());
			}
		});
		push.setOnClickListener(v -> push(asked, layout));
	}

	private void push(Where asked, TextInputLayout layout) {
		Address.Taken taken = Address.takeOut(asked.typed);
		Address address;
		try {
			address = Address.of(taken.text());
		} catch (Address.Refused e) {
			layout.setError(git.activity.getString(
					e.problem == Address.Problem.OTHER_SCHEME
							? R.string.git_not_https
							: R.string.git_not_an_address));
			return;
		}
		Login given = taken.login() != null ? taken.login() : asked.given;
		where = null;
		last = new Where(asked.path, taken.text());
		dialog.dismiss();
		dialog = null;
		git.pull.publish(asked.path, address.url(), given);
	}

	// GitHub takes only these in a name.
	static String forPage(String name) {
		return name.replaceAll("[^A-Za-z0-9._-]", "-");
	}

	private void page(View view, int chip, String url) {
		view.findViewById(chip).setOnClickListener(v -> {
			try {
				git.activity.startActivity(new Intent(Intent.ACTION_VIEW,
						Uri.parse(url)));
			} catch (ActivityNotFoundException e) {
				tell(git.activity.getString(R.string.about_no_browser));
			}
		});
	}

	private void showFull(Full asked) {
		Repo.Held held = asked.held();
		String shown = Address.shown(held.url());
		String forge = shown;
		try {
			forge = Address.of(held.url()).forge();
		} catch (Address.Refused e) {
			// The address says it.
		}
		List<String> files = held.files();
		String list = String.join(", ", files.subList(0,
				Math.min(3, files.size())));
		if (files.size() > 3) {
			list = git.activity.getResources().getQuantityString(
					R.plurals.git_held_more, files.size() - 3, list,
					files.size() - 3);
		}
		dialog = new MaterialAlertDialogBuilder(git.activity)
				.setTitle(R.string.git_held_title)
				.setMessage(git.activity.getString(R.string.git_held,
						shown.substring(shown.indexOf('/') + 1), forge,
						list))
				.setPositiveButton(R.string.git_pull_push,
						(d, which) -> join(asked))
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> full = null)
				.setOnCancelListener(d -> full = null)
				.show();
	}

	private void join(Full asked) {
		full = null;
		File folder = new File(git.library, asked.path());
		git.projects.<Object>onLibrary(files -> {
			try {
				Init.join(folder, asked.held().url(), asked.held().branch());
				return true;
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			DrawerGit on = DrawerGit.screen;
			changed(asked.path());
			if (on == null) {
				return;
			}
			if (result instanceof Repo.Failure failure) {
				on.publish.tell(on.activity.getString(R.string.git_not_pushed,
						MergeSheet.reason(on.activity, failure)));
				return;
			}
			on.pull.pullAndPush(asked.path());
		});
	}
}
