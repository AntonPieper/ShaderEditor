package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.DialogInterface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

/** Asks for a new name in an outlined field, with the keyboard up. */
public final class RenameDialog {
	public interface Listener {
		void onRename(@NonNull String name);
	}

	/** A dialog that asks with a checker; it stays until dismissed. */
	public interface Shown {
		/** Say why the name was not taken; the dialog stays open. */
		void fail(@NonNull String reason);

		/**
		 * Say line, of name, quietly under the field, or nothing for 0.
		 * A screen reader reads it when it appears, not again while only
		 * the name in it changes.
		 */
		void note(@StringRes int line, @NonNull String name,
				@Nullable CharSequence above);

		/** Show also in the check box, hidden when null. */
		void tells(@Nullable CharSequence also);

		/** Return whether the check box of also is checked. */
		boolean also();

		/** Say message above the field, where one was given to show. */
		void say(@Nullable CharSequence message);

		/** Keep the room of the message and the check box while empty. */
		void holdRoom();

		/** Take no other input until {@link #confirm}. */
		void await();

		/** Take input again. */
		void resume();

		/** Confirm the name in the field. */
		void confirm();

		boolean showing();

		@NonNull
		String name();

		void onDismiss(@NonNull Runnable gone);

		void dismiss();
	}

	/** Says why a name cannot be taken, or null when it can. */
	public interface Checker {
		@Nullable
		String check(@NonNull String name);
	}

	private RenameDialog() {
	}

	public static void show(@NonNull Context context, @NonNull String name,
			@NonNull Listener listener) {
		show(context, R.string.rename_shader, R.string.nav_rename, name, null,
				null, null, listener);
	}

	/**
	 * Ask under title, confirmed by confirm, with message above the field
	 * when not null; a name checker refuses cannot be confirmed, and the
	 * field says why. Of a name with an extension, the part before it is
	 * selected.
	 * With a checker the dialog stays open after Rename until the
	 * returned {@link Shown} is dismissed, so that a name the storage
	 * refuses can be told under the field. Under the field, also is a
	 * check box, checked, when not null.
	 */
	@NonNull
	public static Shown show(@NonNull Context context, @StringRes int title,
			@StringRes int confirm, @NonNull String name,
			@Nullable Checker checker, @Nullable CharSequence message,
			@Nullable CharSequence also,
			@NonNull Listener listener) {
		View view = LayoutInflater.from(context).inflate(
				R.layout.dialog_rename_shader, null);
		TextInputLayout nameLayout = view.findViewById(R.id.name_layout);
		EditText nameView = view.findViewById(R.id.name);
		CompoundButton alsoView = view.findViewById(R.id.also);
		TextView told = view.findViewById(R.id.name_message);
		told.setText(message);
		told.setVisibility(message != null ? View.VISIBLE : View.GONE);
		nameView.setText(name);
		int dot = checker != null ? name.lastIndexOf('.') : -1;
		nameView.setSelection(0, dot > 0 ? dot : name.length());
		// Material's 80dp above and below leave no room for the error
		// between the keyboard and the status bar.
		int inset = context.getResources().getDimensionPixelSize(
				R.dimen.se_margin_sheet);
		AlertDialog dialog = new MaterialAlertDialogBuilder(context)
				.setBackgroundInsetTop(inset)
				.setBackgroundInsetBottom(inset)
				.setTitle(title)
				.setView(view)
				.setPositiveButton(confirm, (d, which) -> {
					SoftKeyboard.hide(context, nameView);
					listener.onRename(nameView.getText().toString());
				})
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		nameView.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId != EditorInfo.IME_ACTION_DONE ||
					!dialog.getButton(DialogInterface.BUTTON_POSITIVE)
							.isEnabled()) {
				return false;
			}
			dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
			return true;
		});
		Window window = dialog.getWindow();
		if (window != null) {
			window.setSoftInputMode(
					WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
		}
		dialog.show();
		// Gone in the tap itself: a dialog's own buttons dismiss it a
		// message later, after an answer that waits there.
		dialog.getButton(DialogInterface.BUTTON_NEGATIVE)
				.setOnClickListener(v -> dialog.dismiss());
		nameView.requestFocus();
		View rename = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
		Shown shown = new Shown() {
			private boolean room;
			private int noted;

			@Override
			public void fail(@NonNull String reason) {
				nameView.setEnabled(true);
				nameLayout.setError(reason);
				rename.setEnabled(false);
			}

			@Override
			public void note(@StringRes int line, @NonNull String name,
					@Nullable CharSequence above) {
				// The view first, so that it is announced as said here
				// once the text is set.
				nameLayout.setHelperTextEnabled(line != 0);
				View view = nameLayout.findViewById(com.google.android
						.material.R.id.textinput_helper_text);
				if (view != null) {
					// Material hides the line from screen readers.
					view.setImportantForAccessibility(
							View.IMPORTANT_FOR_ACCESSIBILITY_YES);
					view.setAccessibilityLiveRegion(line == noted
							? View.ACCESSIBILITY_LIVE_REGION_NONE
							: View.ACCESSIBILITY_LIVE_REGION_POLITE);
				}
				noted = line;
				String text = line != 0 ? context.getString(line, name) : null;
				nameLayout.setHelperText(above != null
						? above + "\n" + text
						: text);
			}

			@Override
			public void tells(@Nullable CharSequence also) {
				alsoView.setText(also);
				alsoView.setVisibility(also != null ? View.VISIBLE
						: room ? View.INVISIBLE : View.GONE);
			}

			@Override
			public void say(@Nullable CharSequence message) {
				told.setText(message);
				if (message == null && !room) {
					told.setVisibility(View.GONE);
				}
			}

			@Override
			public void holdRoom() {
				room = true;
				told.setMinLines(3);
				told.setAccessibilityLiveRegion(
						View.ACCESSIBILITY_LIVE_REGION_POLITE);
				alsoView.setMinLines(2);
				alsoView.setVisibility(View.INVISIBLE);
			}

			@Override
			public void await() {
				nameView.setEnabled(false);
				rename.setEnabled(false);
			}

			@Override
			public void resume() {
				nameView.setEnabled(true);
				rename.setEnabled(true);
			}

			@Override
			public void confirm() {
				resume();
				rename.performClick();
			}

			@Override
			public boolean showing() {
				return dialog.isShowing();
			}

			@Override
			@NonNull
			public String name() {
				return nameView.getText().toString().trim();
			}

			@Override
			public void onDismiss(@NonNull Runnable gone) {
				dialog.setOnDismissListener(d -> gone.run());
			}

			@Override
			public boolean also() {
				return alsoView.getVisibility() == View.VISIBLE &&
						alsoView.isChecked();
			}

			@Override
			public void dismiss() {
				SoftKeyboard.hide(context, nameView);
				dialog.dismiss();
			}
		};
		shown.tells(also);
		if (checker == null) {
			return shown;
		}
		rename.setOnClickListener(v -> listener.onRename(
				nameView.getText().toString().trim()));
		Runnable check = () -> {
			String problem = checker.check(nameView.getText().toString()
					.trim());
			nameLayout.setError(problem != null && !problem.isEmpty()
					? problem
					: null);
			rename.setEnabled(problem == null);
		};
		nameView.addTextChangedListener(new TextWatcher() {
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
				check.run();
			}
		});
		check.run();
		return shown;
	}
}
