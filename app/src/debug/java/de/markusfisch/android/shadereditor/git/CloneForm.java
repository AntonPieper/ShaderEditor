package de.markusfisch.android.shadereditor.git;

import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.Spanned;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.core.util.Consumer;

import com.google.android.material.textfield.TextInputLayout;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.widget.NewSheet;

/** The fields of the dialog Clone repository. */
final class CloneForm {
	interface Changed {
		void to(String address, String folder);
	}

	private final View view;
	private final EditText address;
	private final EditText folder;
	private final TextInputLayout addressLayout;
	private final TextInputLayout folderLayout;
	private final TextView elsewhere;
	private Naming naming;
	// What the address gave as the folder's name: the field follows the
	// address as long as it holds that.
	private String followed;
	private Login held;
	private Consumer<Login> given;
	// While the form itself writes the address, which is nobody emptying it.
	private boolean takingOut;

	CloneForm(View view) {
		this.view = view;
		address = view.findViewById(R.id.git_address);
		folder = view.findViewById(R.id.git_folder);
		addressLayout = view.findViewById(R.id.git_address_layout);
		folderLayout = view.findViewById(R.id.git_folder_layout);
		elsewhere = view.findViewById(R.id.git_problem);
	}

	View view() {
		return view;
	}

	/**
	 * A name or token in the address never stays in the field, where it
	 * would be saved, shown and read aloud: given is told. held is what was
	 * taken out before.
	 */
	void bind(String typed, String name, Login held, Consumer<Login> given,
			Changed changed) {
		this.held = held;
		this.given = given;
		followed = Address.folderOf(typed);
		address.setText(typed);
		folder.setText(name);
		Runnable tell = () -> changed.to(address.getText().toString(),
				folder.getText().toString());
		takesOut();
		address.addTextChangedListener(watch(() -> {
			// What came letter by letter; a paste is clean already.
			Address.Taken taken = Address.takeOutTyped(
					address.getText().toString());
			if (!taken.text().equals(address.getText().toString())) {
				if (taken.login() != null) {
					hold(taken.login());
				}
				takingOut = true;
				address.setText(taken.text());
				takingOut = false;
				address.setSelection(address.length());
				return;
			}
			bindHost();
			boolean follows = folder.getText().toString().equals(followed);
			followed = Address.folderOf(address.getText().toString());
			if (follows) {
				folder.setText(followed);
			}
			tell.run();
		}));
		folder.addTextChangedListener(watch(tell));
		address.requestFocus();
	}

	private void hold(Login login) {
		held = login;
		given.accept(login);
	}

	// A token typed before its host belongs to the first host that is typed
	// after it, and to none once the address is emptied.
	private void bindHost() {
		if (takingOut || held == null || held.origin != null) {
			return;
		}
		String text = address.getText().toString();
		String host = Address.hostTyped(text);
		if (text.isEmpty()) {
			hold(null);
		} else if (host != null) {
			hold(new Login(host, held.user, held.secret));
		}
	}

	// Before a paste lands, or anything is told of it.
	private void takesOut() {
		InputFilter clean = (source, start, end, dest, from, to) -> {
			if (end - start < 2) {
				return null;
			}
			// Another address over the whole one: not the token's.
			if (from == 0 && to == dest.length() && to > 0 && held != null &&
					held.origin == null) {
				hold(null);
			}
			String before = dest.subSequence(0, from).toString();
			String after = dest.subSequence(to, dest.length()).toString();
			String whole = before + source.subSequence(start, end) + after;
			Address.Taken taken = Address.takeOut(whole);
			String text = taken.text();
			if (text.equals(whole) || !text.startsWith(before) ||
					!text.endsWith(after) ||
					text.length() < before.length() + after.length()) {
				return null;
			}
			if (taken.login() != null) {
				hold(taken.login());
			}
			return text.substring(before.length(),
					text.length() - after.length());
		};
		InputFilter[] set = address.getFilters();
		InputFilter[] all = java.util.Arrays.copyOf(set, set.length + 1);
		all[set.length] = clean;
		address.setFilters(all);
	}

	/** The names the folder, at the top of the library, may not have. */
	void takenAre(List<String> names) {
		naming = new Naming(names);
	}

	/** Say under Folder why its name cannot be taken; whether it can. */
	boolean checkName(Context context) {
		String name = folder.getText().toString().trim();
		String problem = naming == null || name.isEmpty()
				? null
				: NewSheet.describe(context, naming.check(name), name);
		folderLayout.setError(problem);
		return naming != null && problem == null;
	}

	/** Under Address, and above the buttons where no field is at fault. */
	void tell(String ofAddress, String other) {
		addressLayout.setError(ofAddress);
		elsewhere.setText(other);
		elsewhere.setVisibility(other != null ? View.VISIBLE : View.GONE);
	}

	private static TextWatcher watch(Runnable changed) {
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
				changed.run();
			}
		};
	}
}
