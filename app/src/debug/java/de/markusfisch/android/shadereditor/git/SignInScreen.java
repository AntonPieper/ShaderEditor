package de.markusfisch.android.shadereditor.git;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.RequiresApi;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;

import de.markusfisch.android.shadereditor.R;

/**
 * The sign-in over https: a token or a name and password to type, or what to
 * change at the host where the one it took may not do what was asked.
 */
@RequiresApi(26)
final class SignInScreen {
	// What is typed; it outlives a turn, in memory only.
	static final class Typed {
		String user = "";
		String secret = "";
		// Another token is typed where the one kept may not.
		boolean other;
	}

	private final DrawerGit git;
	private final Https https;
	private final Repo.Problem at;
	private final Typed typed;
	@StringRes
	private final int go;
	private final AccessScreen.Then then;
	private final Runnable cancel;
	private AlertDialog dialog;

	SignInScreen(DrawerGit git, Repo.Failure failure, Typed typed,
			@StringRes int go, AccessScreen.Then then, Runnable cancel) {
		this.git = git;
		https = failure.https;
		at = failure.problem;
		this.typed = typed;
		this.go = go;
		this.then = then;
		this.cancel = cancel;
	}

	// GitHub takes a token alone, whatever the name.
	private static boolean tokenOnly(Address address) {
		return address.gitHub();
	}

	private boolean mayNot() {
		return at == Repo.Problem.MAY_NOT_WRITE ||
				at == Repo.Problem.NOT_FOR_REPOSITORY;
	}

	private boolean asksForIt() {
		return !mayNot() || typed.other;
	}

	AlertDialog show() {
		Address address = https.address;
		// The port is part of the host.
		String forge = address.gitHub() ? address.forge()
				: Login.originOf(address.url()).substring("https://".length());
		View view = LayoutInflater.from(git.activity).inflate(
				R.layout.dialog_git_sign_in, null);
		String title = !asksForIt()
				? git.activity.getString(at == Repo.Problem.MAY_NOT_WRITE
				? R.string.git_no_push_title
				: R.string.git_no_access_title)
				: git.activity.getString(R.string.git_sign_in_title);
		dialog = new MaterialAlertDialogBuilder(git.activity)
				.setTitle(title)
				.setView(view)
				.setPositiveButton(go, null)
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> cancel.run())
				.setOnCancelListener(d -> cancel.run())
				.show();
		problem(view.findViewById(R.id.git_sign_in_problem), address, forge);
		how(view.findViewById(R.id.git_sign_in_how), address, forge);
		page(view.findViewById(R.id.git_sign_in_page), address, forge);
		Button confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
		boolean field = asksForIt();
		View other = view.findViewById(R.id.git_sign_in_other);
		other.setVisibility(field ? View.GONE : View.VISIBLE);
		other.setOnClickListener(v -> {
			typed.other = true;
			git.show();
		});
		View key = view.findViewById(R.id.git_sign_in_key);
		key.setVisibility(field ? View.VISIBLE : View.GONE);
		key.setOnClickListener(v -> then.go(git, null, true));
		fields(view, address, forge, field, confirm);
		confirm.setOnClickListener(v -> then.go(git, field ? login() : null,
				false));
		return dialog;
	}

	// GitHub reads no name, but wants one.
	private Login login() {
		return new Login(Login.originOf(https.address.url()),
				tokenOnly(https.address) ? "git" : typed.user.trim(),
				typed.secret.trim());
	}

	private void problem(TextView view, Address address, String forge) {
		boolean alone = tokenOnly(address);
		String text = switch (at) {
			case EXPIRED -> git.activity.getString(alone
					? R.string.git_token_expired
					: R.string.git_password_expired, forge);
			case MAY_NOT_WRITE -> git.activity.getString(
					R.string.git_token_no_write, address.name());
			case NOT_FOR_REPOSITORY -> git.activity.getString(
					R.string.git_token_not_for, address.name());
			default -> null;
		};
		view.setText(text);
		view.setVisibility(text != null && !(mayNot() && typed.other)
				? View.VISIBLE : View.GONE);
	}

	private void how(TextView view, Address address, String forge) {
		String text = null;
		if (mayNot() && !typed.other) {
			text = at == Repo.Problem.MAY_NOT_WRITE
					? git.activity.getString(address.gitHub()
					? R.string.git_token_no_write_github
					: R.string.git_token_no_write_how, forge)
					: git.activity.getString(R.string.git_token_add,
					address.folder(), forge);
		} else if (at != Repo.Problem.EXPIRED) {
			boolean push = go == R.string.git_push;
			// A sentence on what is in the way, then where a token is
			// made where the host takes no password.
			// The title does not say which host this is.
			String why = mayNot() && tokenOnly(address) ? null : push
					? git.activity.getString(R.string.git_sign_in_push, forge)
					: git.activity.getString(R.string.git_sign_in_private,
					tokenOnly(address) ? address.name()
							: forge + "/" + address.name());
			String make = !tokenOnly(address) ? null
					: push && why != null ? git.activity.getString(
					R.string.git_sign_in_make_there, address.folder())
					: git.activity.getString(R.string.git_sign_in_make, forge,
					address.folder());
			text = why == null ? make
					: make == null ? why : why + " " + make;
		}
		view.setText(text);
		view.setVisibility(text != null ? View.VISIBLE : View.GONE);
	}

	private void page(Button button, Address address, String forge) {
		boolean change = mayNot() && !typed.other;
		String url = change || at == Repo.Problem.EXPIRED
				? address.tokensPage() : address.tokenPage();
		button.setVisibility(url != null ? View.VISIBLE : View.GONE);
		button.setText(git.activity.getString(change
				? R.string.git_token_change
				: at == Repo.Problem.EXPIRED ? R.string.git_token_renew
				: R.string.git_token_create, forge));
		button.setOnClickListener(v -> {
			try {
				git.activity.startActivity(new Intent(Intent.ACTION_VIEW,
						Uri.parse(url)));
			} catch (ActivityNotFoundException e) {
				button.setText(R.string.about_no_browser);
			}
		});
	}

	private void fields(View view, Address address, String forge,
			boolean field, Button confirm) {
		boolean alone = tokenOnly(address);
		boolean expired = at == Repo.Problem.EXPIRED;
		TextInputLayout userLayout = view.findViewById(
				R.id.git_sign_in_user_layout);
		TextInputLayout secretLayout = view.findViewById(
				R.id.git_sign_in_secret_layout);
		EditText user = view.findViewById(R.id.git_sign_in_user);
		EditText secret = view.findViewById(R.id.git_sign_in_secret);
		userLayout.setVisibility(field && !alone ? View.VISIBLE : View.GONE);
		secretLayout.setVisibility(field ? View.VISIBLE : View.GONE);
		secretLayout.setHint(git.activity.getString(alone
				? expired ? R.string.git_token_new : R.string.git_token
				: expired ? R.string.git_password_new : R.string.git_password));
		secretLayout.setHelperText(expired ? null : alone
				? git.activity.getString(R.string.git_token_kept, forge)
				: git.activity.getString(R.string.git_password_kept));
		if (typed.user.isEmpty()) {
			typed.user = https.user();
		}
		user.setText(typed.user);
		secret.setText(typed.secret);
		if (at == Repo.Problem.REFUSED) {
			secretLayout.setError(git.activity.getString(alone
					? R.string.git_token_refused
					: R.string.git_password_refused, forge));
		}
		Runnable check = () -> confirm.setEnabled(!field ||
				!typed.secret.trim().isEmpty() &&
						(alone || !typed.user.trim().isEmpty()));
		user.addTextChangedListener(changed(() -> {
			typed.user = user.getText().toString();
			check.run();
		}));
		secret.addTextChangedListener(changed(() -> {
			typed.secret = secret.getText().toString();
			secretLayout.setError(null);
			check.run();
		}));
		check.run();
	}

	private static TextWatcher changed(Runnable then) {
		return new TextWatcher() {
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
				then.run();
			}
		};
	}
}
