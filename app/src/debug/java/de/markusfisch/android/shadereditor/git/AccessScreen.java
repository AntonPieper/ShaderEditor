package de.markusfisch.android.shadereditor.git;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.RequiresApi;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.core.os.BundleCompat;
import androidx.core.util.Consumer;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;

import de.markusfisch.android.shadereditor.R;

/**
 * What stands between this phone and a repository: over https a sign-in,
 * over ssh its key, which somebody has to add there, or the host's, which
 * somebody has to know.
 */
@RequiresApi(26)
final class AccessScreen {
	/**
	 * What goes on once nothing stands between any more: with what was
	 * typed for a sign-in over https, or with the key instead of it.
	 */
	interface Then {
		void go(DrawerGit git, Login typed, boolean key);

		/** Put in what makes the same again in another process. */
		default void save(Bundle into) {
		}
	}

	// go names what then does.
	private record Asked(Repo.Failure failure, @StringRes int go,
			Then then, SignInScreen.Typed typed) {
	}

	// One after the other. Belongs to the process, as what failed does.
	private static final Deque<Asked> ASKED = new ArrayDeque<>();

	private static final String STATE = "git-access";
	private static final String QUESTIONS = "questions";
	// What a question is saved as; never a password or token.
	private static final String URL = "url";
	private static final String PROBLEM = "problem";
	private static final String USER = "user";
	private static final String OTHER = "other";
	private static final String HOST_KEY = "host-key";

	private final DrawerGit git;
	private AlertDialog dialog;

	AccessScreen(DrawerGit git) {
		this.git = git;
		if (git.activity instanceof LifecycleOwner owner) {
			// Back from the settings, where the key may be deleted.
			owner.getLifecycle().addObserver((LifecycleEventObserver)
					(on, event) -> {
				if (event == Lifecycle.Event.ON_START) {
					checkKey();
				}
			});
		}
		git.keep(STATE, state -> {
			ArrayList<Bundle> questions = BundleCompat.getParcelableArrayList(
					state, QUESTIONS, Bundle.class);
			for (Bundle question : questions) {
				Asked ask = restore(git, question);
				if (ask != null) {
					ASKED.add(ask);
				}
			}
		}, () -> {
			ArrayList<Bundle> questions = new ArrayList<>();
			for (Asked ask : ASKED) {
				questions.add(save(ask));
			}
			Bundle all = new Bundle();
			all.putParcelableArrayList(QUESTIONS, questions);
			return all;
		});
	}

	private static Bundle save(Asked ask) {
		Bundle into = new Bundle();
		Https https = ask.failure.https;
		into.putString(URL, https != null
				? https.address.url()
				: ask.failure.ssh.address.url());
		into.putString(PROBLEM, ask.failure.problem.name());
		if (https != null) {
			// The name, unless a token was typed where it goes.
			into.putString(USER, Address.toSave(ask.typed.user));
			into.putBoolean(OTHER, ask.typed.other);
		} else {
			// Public, and what its fingerprint is made of.
			into.putString(HOST_KEY, ask.failure.ssh.hosts.met());
		}
		ask.then.save(into);
		return into;
	}

	// The question as saved, the password or token not typed any more; null
	// where there is nothing left to ask.
	private static Asked restore(DrawerGit git, Bundle saved) {
		PullMessage.Again pull = PullMessage.Again.of(saved);
		if (pull != null && !git.has(pull.path())) {
			return null;
		}
		int go = pull != null ? pull.go() : R.string.git_clone;
		Repo.Problem problem = Repo.Problem.valueOf(saved.getString(PROBLEM));
		String url = saved.getString(URL);
		Then then = pull != null ? pull : CloneScreen.again(url);
		SignInScreen.Typed typed = new SignInScreen.Typed();
		Https https = Https.of(url, git.logins, null);
		if (https != null) {
			typed.user = saved.getString(USER);
			typed.other = saved.getBoolean(OTHER);
			return new Asked(new Repo.Failure(problem, null, https), go,
					then, typed);
		}
		try {
			Ssh ssh = Ssh.of(url);
			if (ssh == null) {
				return null;
			}
			ssh.hosts.met(saved.getString(HOST_KEY));
			return new Asked(new Repo.Failure(problem, null, ssh), go, then,
					typed);
		} catch (Repo.Failure e) {
			// The key is gone and another one made: that one is to be added.
			return e.ssh != null ? new Asked(e, go, then, typed) : null;
		}
	}

	static void ask(Repo.Failure failure, @StringRes int go, Login given,
			Then then) {
		SignInScreen.Typed typed = new SignInScreen.Typed();
		// A name the address had is filled in, and a token the host did
		// not take stays in the field.
		if (failure.https != null && given != null) {
			typed.user = given.user;
			if (failure.problem == Repo.Problem.REFUSED) {
				typed.secret = given.secret;
			}
		}
		ASKED.add(new Asked(failure, go, then, typed));
		if (DrawerGit.screen != null) {
			DrawerGit.screen.show();
		}
	}

	static boolean asks() {
		return !ASKED.isEmpty();
	}

	/** The screen goes; where that ends it, nobody is asked any more. */
	void destroy() {
		if (git.activity.isFinishing()) {
			ASKED.clear();
		}
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
	}

	void show() {
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
		Asked ask = ASKED.peek();
		if (ask == null) {
			return;
		}
		if (ask.failure.https != null) {
			dialog = new SignInScreen(git, ask.failure, ask.typed, ask.go,
					(on, login, key) -> {
						// It has been answered; what was typed goes on.
						dialog.dismiss();
						dialog = null;
						answer(next -> ask.then.go(next, login, key));
					}, () -> answer(null)).show();
			return;
		}
		Ssh ssh = ask.failure.ssh;
		String forge = ssh.address.forge();
		MaterialAlertDialogBuilder builder =
				new MaterialAlertDialogBuilder(git.activity)
						.setNegativeButton(android.R.string.cancel,
								(d, which) -> answer(null))
						.setOnCancelListener(d -> answer(null));
		switch (ask.failure.problem) {
			case HOST_UNKNOWN -> builder
					.setTitle(R.string.git_host_unknown)
					.setMessage(git.activity.getString(
							R.string.git_host_compare, forge,
							ssh.hosts.fingerprint(), ssh.hosts.kind()))
					.setPositiveButton(R.string.git_host_same, (d, which) -> {
						try {
							ssh.hosts.trust();
						} catch (IOException e) {
							// Not kept, so it is asked again.
						}
						answer(on -> ask.then.go(on, null, false));
					});
			case HOST_CHANGED -> builder
					.setTitle(R.string.git_host_changed)
					.setMessage(git.activity.getString(
							R.string.git_host_stop, forge,
							ssh.hosts.fingerprint()));
			default -> builder
					.setTitle(R.string.git_key_title)
					.setView(keyPage(LayoutInflater.from(git.activity)
							.inflate(R.layout.dialog_git_key, null), ask.failure))
					.setPositiveButton(ask.go, (d, which) -> answer(
							on -> ask.then.go(on, null, false)));
		}
		dialog = builder.show();
		checkKey();
	}

	// The page stands while the key store, which may be slow, is asked.
	private void checkKey() {
		Asked ask = ASKED.peek();
		if (ask == null || dialog == null ||
				dialog.findViewById(R.id.git_key) == null) {
			return;
		}
		DrawerGit.NETWORK.execute(() -> {
			try {
				PhoneKey kept = PhoneKey.kept();
				if (kept == null || !kept.line().equals(
						ask.failure.ssh.key.line())) {
					DrawerGit.MAIN.post(() -> renewKey(ask));
				}
			} catch (Exception e) {
				// It may be there all the same.
			}
		});
	}

	// No key is made for a question that was answered meanwhile.
	private static void renewKey(Asked ask) {
		if (ASKED.peek() != ask) {
			return;
		}
		DrawerGit.NETWORK.execute(() -> {
			Ssh ssh;
			try {
				ssh = Ssh.of(ask.failure.ssh.address.url());
			} catch (Repo.Failure e) {
				ssh = e.ssh;
			}
			Repo.Failure now = new Repo.Failure(
					Repo.Problem.KEY_REPLACED, null, ssh);
			DrawerGit.MAIN.post(() -> replace(ask, now));
		});
	}

	private static void replace(Asked ask, Repo.Failure now) {
		if (ASKED.peek() != ask || now.ssh == null) {
			return;
		}
		ASKED.poll();
		ASKED.addFirst(new Asked(now, ask.go, ask.then, ask.typed));
		DrawerGit on = DrawerGit.screen;
		if (on != null && on.access.dialog != null) {
			on.access.keyPage(on.access.dialog.findViewById(R.id.git_key)
					.getRootView(), now);
		}
	}

	private void answer(Consumer<DrawerGit> then) {
		ASKED.poll();
		if (then != null) {
			then.accept(git);
		}
		if (then == null || asks()) {
			// What waited behind the question.
			git.show();
		}
	}

	private View keyPage(View view, Repo.Failure failure) {
		Ssh ssh = failure.ssh;
		String forge = ssh.address.forge();
		TextView problem = view.findViewById(R.id.git_key_problem);
		problem.setText(failure.problem == Repo.Problem.KEY_REPLACED
				? git.activity.getString(R.string.git_key_replaced)
				: git.activity.getString(R.string.git_key_unknown, forge));
		problem.setVisibility(failure.problem != Repo.Problem.KEY_NEW
				? View.VISIBLE : View.GONE);
		String page = ssh.address.keyPage();
		TextView how = view.findViewById(R.id.git_key_how);
		how.setText(git.activity.getString(page != null
				? R.string.git_key_add : R.string.git_key_add_server, forge));
		TextView key = view.findViewById(R.id.git_key);
		key.setText(ssh.key.line());
		// Nobody wants to hear all of it.
		key.setContentDescription(git.activity.getString(
				R.string.git_key_spoken));
		Button copy = view.findViewById(R.id.git_key_copy);
		copy.setText(R.string.git_key_copy);
		copy.setOnClickListener(v -> {
			ClipboardManager clipboard = (ClipboardManager) git.activity
					.getSystemService(Context.CLIPBOARD_SERVICE);
			clipboard.setPrimaryClip(ClipData.newPlainText(
					git.activity.getString(R.string.git_key_title),
					ssh.key.line()));
			copy.setText(R.string.git_key_copied);
		});
		Button open = view.findViewById(R.id.git_key_open);
		open.setVisibility(page != null ? View.VISIBLE : View.GONE);
		open.setText(git.activity.getString(R.string.git_key_open, forge));
		open.setOnClickListener(v -> {
			try {
				git.activity.startActivity(new Intent(Intent.ACTION_VIEW,
						Uri.parse(page)));
			} catch (ActivityNotFoundException e) {
				open.setText(R.string.about_no_browser);
			}
		});
		return view;
	}
}
