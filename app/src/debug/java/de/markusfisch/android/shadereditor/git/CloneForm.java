package de.markusfisch.android.shadereditor.git;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.widget.NewSheet;

/** The fields of the dialog Clone repository. */
final class CloneForm {
	interface Changed {
		void to(String address, String folder, boolean folderEdited);
	}

	private final View view;
	private final EditText address;
	private final EditText folder;
	private final TextInputLayout addressLayout;
	private final TextInputLayout folderLayout;
	private final TextView elsewhere;
	private Naming naming;
	private boolean edited;
	// While the folder follows the address.
	private boolean following;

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

	void bind(String typed, String name, Changed changed, boolean kept) {
		edited = kept;
		address.setText(typed);
		folder.setText(name);
		address.addTextChangedListener(watch(() -> {
			if (!edited) {
				following = true;
				folder.setText(Address.folderOf(address.getText().toString()));
				following = false;
			}
			changed.to(address.getText().toString(),
					folder.getText().toString(), edited);
		}));
		folder.addTextChangedListener(watch(() -> {
			if (!following) {
				edited = true;
				changed.to(address.getText().toString(),
						folder.getText().toString(), true);
			}
		}));
		address.requestFocus();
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
