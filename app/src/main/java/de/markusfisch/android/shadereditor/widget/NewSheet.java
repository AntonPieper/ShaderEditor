package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.TextInputLayout;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

/**
 * The sheet that creates something new: its kind, where a folder can
 * hold more than shaders, its name and where it goes. A name the
 * folder cannot take is refused under the field.
 */
public final class NewSheet {
	public enum Kind {
		SHADER,
		// A folder of functions with a shader that tries them.
		LIBRARY,
		EMPTY,
		FOLDER
	}

	public interface Listener {
		/** Create kind as name; the sheet stays until dismissed. */
		void onCreate(@NonNull Kind kind, @NonNull String name);

		/** Choose another folder to create in. */
		void onChangeLocation();

		void onDismissed();
	}

	/** Knows what a name needs of the folder's other files. */
	public interface Advisor {
		/** Answer through {@link #say}, on the main thread. */
		void advise(@NonNull String name);
	}

	private static final String KIND = "kind";
	private static final String NAME = "name";
	private static final String KEYBOARD = "keyboard";
	private static final String ENDING = "ending";

	private final Context context;
	private final BottomSheetDialog dialog;
	private final ChipGroup kinds;
	private final TextInputLayout nameLayout;
	private final EditText nameView;
	private final FileNameView location;
	private final View create;
	private final String untitled;
	// The names in the folder, or null while they are read.
	@Nullable
	private Naming naming;
	private boolean ready;
	// Whether the name is the one suggested, which follows the kind.
	private boolean suggested = true;
	private boolean filling;
	// The field shows what was typed and behind it this, the kind's ending
	// while what was typed has none of its own, else ""; null once the
	// person changed that ending, so that all of it is theirs.
	@Nullable
	private String ending;
	// Whether what was asked is being made: Create waits for it.
	private boolean busy;
	// Whether the keyboard is open when the sheet is in front again.
	private boolean keyboard = true;
	// Whether it makes a pass beside the shader it reads.
	private boolean pass;
	@Nullable
	private Advisor advisor;
	// The name the advisor was asked about, and what it said.
	@Nullable
	private String advised;
	@Nullable
	private String advice;
	// Why nothing can be created in the folder, or null.
	@Nullable
	private String refused;

	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	public NewSheet(@NonNull Context context, @NonNull Kind kind,
			@NonNull Listener listener) {
		this.context = context;
		untitled = context.getString(R.string.nav_untitled);
		View view = LayoutInflater.from(context).inflate(R.layout.sheet_new,
				null);
		kinds = view.findViewById(R.id.new_kind);
		nameLayout = view.findViewById(R.id.new_name_layout);
		nameView = view.findViewById(R.id.new_name);
		location = view.findViewById(R.id.new_location);
		create = view.findViewById(R.id.new_create);
		location.setWholeOnLongPress(true);
		kinds.setOnCheckedStateChangeListener((group, ids) -> {
			suggest();
			check();
		});
		check(kind);
		follow(nameView, create, () -> {
			if (!filling) {
				suggested = false;
				showEnding();
			}
			check();
		});
		create.setOnClickListener(v -> listener.onCreate(kind(), name()));
		view.findViewById(R.id.new_change).setOnClickListener(v -> {
			setKeyboard(SoftKeyboard.isOpen(nameView));
			listener.onChangeLocation();
		});
		// The sheet stands on the keyboard: where that leaves it too
		// little room, the end of it, with its buttons, is what shows,
		// as far as the field stays in view.
		if (view instanceof NestedScrollView scroll) {
			scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
				if (b - t < ob - ot) {
					int end = scroll.getChildAt(0).getHeight() - (b - t);
					scroll.scrollTo(0, Math.max(0, Math.min(end,
							nameLayout.getTop() - nameLayout.getHeight() / 2)));
				}
			});
		}
		dialog = new BottomSheetDialog(context);
		view.findViewById(R.id.new_cancel).setOnClickListener(v ->
				dialog.dismiss());
		dialog.setContentView(view);
		dialog.setOnDismissListener(d -> listener.onDismissed());
		BottomSheetBehavior<?> behavior = dialog.getBehavior();
		behavior.setSkipCollapsed(true);
		behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		setKeyboard(true);
	}

	/**
	 * What was typed and chosen, to show a sheet made anew as this one,
	 * or null while what Create asked for is being made.
	 *
	 * @param covered whether another sheet is over this one
	 */
	@Nullable
	public Bundle save(boolean covered) {
		if (busy) {
			return null;
		}
		Bundle state = new Bundle();
		state.putString(KIND, kind().name());
		state.putString(NAME, suggested ? null : nameView.getText().toString());
		state.putString(ENDING, ending);
		state.putBoolean(KEYBOARD, covered
				? keyboard
				: SoftKeyboard.isOpen(nameView));
		return state;
	}

	public void setAdvisor(@NonNull Advisor advisor) {
		this.advisor = advisor;
	}

	/** What there is to know before name is made. */
	public void say(@NonNull String name, @NonNull String advice) {
		if (name.equals(advised)) {
			this.advice = advice;
			check();
		}
	}

	/** For a pass beside the shader it reads: only its name is asked. */
	public void showPass() {
		pass = true;
		check();
		dialog.<TextView>findViewById(R.id.new_title).setText(
				R.string.passes_add_pass);
		kinds.setVisibility(View.GONE);
		dialog.findViewById(R.id.new_change).setVisibility(View.GONE);
	}

	public void restore(@NonNull Bundle state) {
		check(Kind.valueOf(state.getString(KIND)));
		String name = state.getString(NAME);
		if (name != null) {
			nameView.setText(name);
			nameView.setSelection(nameView.length());
			ending = state.getString(ENDING);
		}
		setKeyboard(state.getBoolean(KEYBOARD));
	}

	/**
	 * Creates in the folder at {@link #setLocation} once its names are
	 * known through {@link #setNames}.
	 */
	public void showFolder() {
		busy = false;
		naming = null;
		advised = null;
		advice = null;
		refused = null;
		ready = false;
		check();
		show();
	}

	/** Says where it creates, by the names of the path to it. */
	public void setLocation(@NonNull List<String> path) {
		location.setName(TextUtils.join(" \u203a ", path));
		// The sign between the parts would be read out.
		location.setContentDescription(TextUtils.join(", ", path));
	}

	/** Takes the names in the folder, so that the name can be checked. */
	public void setNames(@NonNull Naming naming) {
		this.naming = naming;
		ready = true;
		if (suggested) {
			suggest();
		} else {
			check();
		}
	}

	/**
	 * While busy, what Create asked for is being made: Create waits, so
	 * that a second tap makes nothing.
	 */
	public void setBusy(boolean busy) {
		this.busy = busy;
		check();
	}

	/**
	 * Says why nothing can be created in the folder, until another one is
	 * shown.
	 */
	public void refuseFolder(@NonNull String reason) {
		refused = reason;
		check();
	}

	/** Says why creating failed; the sheet stays open. */
	public void fail(@NonNull String reason) {
		nameLayout.setError(reason);
	}

	public void dismiss() {
		dialog.dismiss();
	}

	/** Runs changed for each change of field, whose Done taps button. */
	static void follow(@NonNull EditText field, @NonNull View button,
			@NonNull Runnable changed) {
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
				changed.run();
			}
		});
		field.setOnEditorActionListener((v, action, event) ->
				action == EditorInfo.IME_ACTION_DONE && button.isEnabled() &&
						button.performClick());
	}

	private void show() {
		if (!dialog.isShowing()) {
			dialog.show();
		}
		nameView.requestFocus();
	}

	private void setKeyboard(boolean open) {
		keyboard = open;
		keyboard(dialog, open);
	}

	/**
	 * Say before dialog is shown whether the keyboard is open for its
	 * focused field.
	 */
	public static void keyboard(@NonNull BottomSheetDialog dialog, boolean open) {
		if (dialog.getWindow() != null) {
			// The sheet stands on the keyboard, so that its buttons stay
			// in view.
			dialog.getWindow().setSoftInputMode((open
					? WindowManager.LayoutParams
							.SOFT_INPUT_STATE_ALWAYS_VISIBLE
					: WindowManager.LayoutParams
							.SOFT_INPUT_STATE_ALWAYS_HIDDEN) |
					WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		}
	}

	private void check(@NonNull Kind kind) {
		kinds.check(switch (kind) {
			case SHADER -> R.id.new_shader;
			case LIBRARY -> R.id.new_library;
			case EMPTY -> R.id.new_empty;
			case FOLDER -> R.id.new_folder;
		});
	}

	@NonNull
	private Kind kind() {
		int id = kinds.getCheckedChipId();
		return id == R.id.new_folder ? Kind.FOLDER
				: id == R.id.new_library ? Kind.LIBRARY
				: id == R.id.new_empty ? Kind.EMPTY : Kind.SHADER;
	}

	// An unused name, with the part before the extension selected; a typed
	// name only gets the ending of its kind.
	private void suggest() {
		if (!suggested) {
			showEnding();
		} else if (naming != null) {
			String extension = extension();
			fill(naming.unused(untitled, extension), extension);
			return;
		}
		check();
	}

	// Names by convention only: a shader that runs is .frag, a file
	// that starts empty is taken for code to include.
	@NonNull
	private String extension() {
		return switch (kind()) {
			case FOLDER, LIBRARY -> "";
			case SHADER -> ShaderLanguage.PASS;
			default -> ShaderLanguage.INCLUDE;
		};
	}

	// Puts the ending behind what was typed, where it is still ours, and
	// leaves the caret where it is in that.
	private void showEnding() {
		Editable field = nameView.getText();
		String text = field.toString();
		if (ending == null || !text.endsWith(ending)) {
			ending = null;
			return;
		}
		String typed = text.substring(0, text.length() - ending.length());
		String shown = hasEnding(typed) ? "" : extension();
		if (!shown.equals(ending)) {
			int start = Math.min(nameView.getSelectionStart(), typed.length());
			int end = Math.min(nameView.getSelectionEnd(), typed.length());
			ending = shown;
			boolean before = filling;
			filling = true;
			field.replace(typed.length(), text.length(), shown);
			nameView.setSelection(start, end);
			filling = before;
		}
		// A folder has none, so a dot typed for one is theirs.
		if (kind() == Kind.FOLDER && typed.indexOf('.') >= 0) {
			ending = null;
		}
	}

	private void fill(@NonNull String name, @NonNull String extension) {
		filling = true;
		nameView.setText(name);
		filling = false;
		int dot = name.lastIndexOf('.');
		nameView.setSelection(0, dot > 0 ? dot : name.length());
		suggested = true;
		ending = extension;
		check();
	}

	/**
	 * Say why name cannot be taken, for problem: null when it can, empty
	 * when nothing needs to be said. For NO_PASS, name is the pass that is
	 * wanted (see {@link Naming#passNamed}).
	 */
	@Nullable
	public static String describe(@NonNull Context context,
			@NonNull Naming.Problem problem, @NonNull String name) {
		return switch (problem) {
			case NONE -> null;
			case EMPTY -> "";
			case INVALID_CHARACTER -> context.getString(
					R.string.nav_name_invalid);
			case HIDDEN -> context.getString(R.string.nav_name_hidden);
			case TAKEN -> context.getString(R.string.nav_name_taken, name);
			case NO_PASS -> context.getString(R.string.nav_name_no_pass,
					name);
		};
	}

	// Whether name ends in an ending the app knows: Naming leaves it.
	private static boolean hasEnding(String name) {
		return !name.isEmpty() && Naming.shader(name).equals(name);
	}

	// What would be made.
	@NonNull
	private String name() {
		String name = nameView.getText().toString().trim();
		return kind() == Kind.SHADER ? Naming.shader(name) : name;
	}

	// Asks once for each name; null for one that needs nothing.
	private void advise(@Nullable String name) {
		if (TextUtils.equals(name, advised)) {
			return;
		}
		advised = name;
		advice = null;
		if (advisor != null && name != null) {
			advisor.advise(name);
		}
	}

	private void check() {
		String name = name();
		Naming.Problem problem = naming == null
				? Naming.Problem.NONE
				: pass ? naming.checkPass(name) : naming.check(name);
		String says = describe(context, problem,
				problem == Naming.Problem.NO_PASS
						? naming.passNamed(name) : name);
		nameLayout.setError(refused != null ? refused
				: says != null && !says.isEmpty() ? says : null);
		create.setEnabled(!busy && ready && problem == Naming.Problem.NONE &&
				!name.isEmpty());
		advise(ready && problem == Naming.Problem.NONE &&
				(kind() == Kind.SHADER || kind() == Kind.EMPTY) ? name : null);
		CharSequence helper = kind() == Kind.LIBRARY
				? context.getString(R.string.nav_new_library_says) : advice;
		// Set again it would fade in again, at every letter.
		if (!TextUtils.equals(helper, nameLayout.getHelperText())) {
			nameLayout.setHelperText(helper);
		}
	}
}
