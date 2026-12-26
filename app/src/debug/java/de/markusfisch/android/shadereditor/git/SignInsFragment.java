package de.markusfisch.android.shadereditor.git;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.eclipse.jgit.util.FS;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;

/**
 * What this device keeps for signing in, and the hosts it knows: tokens and
 * passwords, the ssh keys, and the hosts of ssh. Each can be removed.
 */
@RequiresApi(26)
public final class SignInsFragment extends Fragment {
	private static final ExecutorService READ =
			Executors.newSingleThreadExecutor();
	private static final Handler MAIN = new Handler(Looper.getMainLooper());

	private static final String ASKED = "asked";

	private ViewGroup list;
	private AlertDialog dialog;
	// What the open question would remove, or null; and what it was when the
	// screen turned, asked again once the list is there.
	private String asked;
	private String turned;
	private Logins logins;
	private HostKeys hosts;

	private record Kept(List<Login> logins, List<String> keys,
			List<HostKeys.Known> hosts) {
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle state) {
		View view = inflater.inflate(R.layout.fragment_git_sign_ins,
				container, false);
		list = view.findViewById(R.id.git_sign_ins);
		turned = state != null ? state.getString(ASKED) : null;
		Context context = requireContext();
		logins = Logins.in(context);
		hosts = new HostKeys(new File(userHome(context), "known_hosts"));
		load();
		return view;
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle state) {
		super.onSaveInstanceState(state);
		state.putString(ASKED, asked != null ? asked : turned);
	}

	@Override
	public void onDestroyView() {
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
		list = null;
		super.onDestroyView();
	}

	/** Where ssh keeps what it knows, as the drawer tells JGit. */
	static File userHome(Context context) {
		FS.DETECTED.setUserHome(new File(context.getFilesDir(), "git"));
		return FS.DETECTED.userHome();
	}

	private void load() {
		Logins logins = this.logins;
		HostKeys hosts = this.hosts;
		READ.execute(() -> {
			List<String> keys = List.of();
			try {
				keys = PhoneKey.repositories();
			} catch (GeneralSecurityException | IOException |
					RuntimeException e) {
				// A key store that does not answer lists no key.
			}
			Kept kept = new Kept(logins.all(), keys, hosts.known());
			MAIN.post(() -> show(kept));
		});
	}

	private void show(Kept kept) {
		if (list == null) {
			return;
		}
		list.removeAllViews();
		if (!kept.logins.isEmpty()) {
			heading(R.string.git_signed_in_to);
		}
		for (Login login : kept.logins) {
			String forge = forge(login.origin.substring("https://".length()));
			boolean token = login.origin.equals("https://github.com");
			row(login.origin, forge, token
							? getString(R.string.git_token_of,
							DateUtils.formatDateTime(requireContext(),
									login.since, DateUtils.FORMAT_SHOW_DATE))
							: getString(R.string.git_password_of, login.user),
					forge, R.string.git_sign_out, () -> ask(
							getString(R.string.git_sign_out_title, forge),
							getString(token ? R.string.git_sign_out_token
									: R.string.git_sign_out_password, forge),
							R.string.git_sign_out,
							() -> logins.forget(login.origin)));
		}
		if (!kept.keys.isEmpty()) {
			heading(R.string.git_keys_heading);
		}
		for (String repository : kept.keys) {
			// github.com/owner/name, or user@host:port/path.
			int slash = repository.indexOf('/');
			String name = repository.substring(slash + 1);
			String place = repository.substring(0, slash);
			// Two users of a host have a key each: told apart by the user,
			// except git, which is what all are at most hosts.
			String forge = forge(place.startsWith("git@")
					? place.substring("git@".length()) : place);
			row("key " + repository, name, forge, name + ", " + forge,
					R.string.delete, () -> ask(
					getString(R.string.git_delete_key_title, name),
					getString(R.string.git_delete_key_message, forge),
					R.string.delete, () -> {
						try {
							PhoneKey.delete(repository);
						} catch (GeneralSecurityException | IOException |
								RuntimeException e) {
							// Then it is listed still.
						}
					}));
		}
		if (!kept.hosts.isEmpty()) {
			heading(R.string.git_hosts_heading);
		}
		for (HostKeys.Known host : kept.hosts) {
			row("host " + host.host(), host.host(), host.fingerprint(),
					host.host(), R.string.git_forget,
					() -> {
						asked = null;
						change(() -> {
						try {
							hosts.forget(host.host());
						} catch (IOException e) {
							// Then it is listed still.
						}
						});
					});
		}
		// Gone meanwhile: nothing to ask about.
		turned = null;
		if (list.getChildCount() == 0) {
			((TextView) add(R.layout.git_sign_ins_row)
					.findViewById(R.id.git_row_title))
					.setText(R.string.git_sign_ins_none);
			list.findViewById(R.id.git_row_detail).setVisibility(View.GONE);
			list.findViewById(R.id.git_row_action).setVisibility(View.GONE);
		}
	}

	private static String forge(String host) {
		return host.equals("github.com") ? "GitHub" : host;
	}

	private View add(int layout) {
		View view = getLayoutInflater().inflate(layout, list, false);
		list.addView(view);
		return view;
	}

	private void heading(@StringRes int text) {
		((TextView) add(R.layout.git_sign_ins_heading)).setText(text);
	}

	// what names the thing for good: two rows may read alike.
	private void row(String what, String title, String detail, String spoken,
			@StringRes int action, Runnable tapped) {
		View row = add(R.layout.git_sign_ins_row);
		((TextView) row.findViewById(R.id.git_row_title)).setText(title);
		((TextView) row.findViewById(R.id.git_row_detail)).setText(detail);
		TextView button = row.findViewById(R.id.git_row_action);
		button.setText(action);
		// Alone, the word would not say of what.
		button.setContentDescription(getString(action) + ", " + spoken);
		button.setOnClickListener(v -> {
			asked = what;
			tapped.run();
		});
		if (what.equals(turned)) {
			asked = what;
			turned = null;
			tapped.run();
		}
	}

	private void ask(String title, String message, @StringRes int go,
			Runnable removes) {
		dialog = new MaterialAlertDialogBuilder(requireContext())
				.setTitle(title)
				.setMessage(message)
				.setNegativeButton(android.R.string.cancel, null)
				.setPositiveButton(go, (d, which) -> change(removes))
				// Not where the screen goes: that dialog keeps the question.
				.setOnDismissListener(d -> {
					if (list != null) {
						asked = null;
					}
				})
				.show();
	}

	private void change(Runnable removes) {
		READ.execute(removes);
		load();
	}
}
