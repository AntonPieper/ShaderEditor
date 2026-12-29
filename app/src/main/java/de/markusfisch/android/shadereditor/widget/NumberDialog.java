package de.markusfisch.android.shadereditor.widget;

import android.app.Dialog;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;

import java.io.Serializable;
import java.text.Normalizer;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

/**
 * Other…: the one field in which a number of one's own is typed. The line
 * under it says what comes out, or in red why there is none, and Set is
 * off then. It survives a turn with what was typed; the value goes to the
 * fragment result listener of its key, as {@link #VALUE}.
 */
public final class NumberDialog extends DialogFragment {
	public static final String VALUE = "value";
	/** What was typed, to offer it again. */
	public static final String TYPED = "typed";
	/** The rule it was read by, which may say what it was asked about. */
	public static final String RULE = "rule";
	private static final String KEY = "key";
	private static final String TITLE = "title";
	private static final String LABEL = "label";
	private static final String TEXT = "text";
	private static final String INPUT = "input";
	// Whether the keyboard was open before a turn.
	private static final String KEYBOARD = "keyboard";

	/** What the field accepts. */
	public interface Rule extends Serializable {
		@NonNull
		Reading read(@NonNull Context context, @NonNull String text);
	}

	/**
	 * What a text comes to: value, null when it is none, and the line that
	 * says so.
	 */
	public record Reading(@Nullable String value, @NonNull CharSequence line) {
	}

	/**
	 * Return text as every rule reads it, however a keyboard wrote it:
	 * digits of any script and width as 0 to 9, a decimal mark as a
	 * point, and no spaces or direction marks.
	 */
	@NonNull
	public static String plain(@NonNull String text) {
		String narrow = Normalizer.normalize(text, Normalizer.Form.NFKC);
		var plain = new StringBuilder();
		for (int i = 0, c; i < narrow.length(); i += Character.charCount(c)) {
			c = narrow.codePointAt(i);
			int digit = Character.digit(c, 10);
			if (digit >= 0) {
				plain.append(digit);
			} else if (c == ',' || c == '\u066b' || c == '\u3002') {
				plain.append('.');
			} else if (c == '\u066a') {
				plain.append('%');
			} else if (!Character.isWhitespace(c) &&
					!Character.isSpaceChar(c) &&
					Character.getType(c) != Character.FORMAT) {
				plain.appendCodePoint(c);
			}
		}
		return plain.toString();
	}

	private EditText field;
	// The keyboard was asked for and not seen yet: a quick turn is not to
	// take it for closed.
	private boolean coming;
	private TextInputLayout layout;
	// Set, and the line under the row of the layout for landscape, null in
	// portrait.
	private Button accept;
	private TextView line;

	/** Ask under key, with text in the field. */
	public static void show(@NonNull FragmentManager fragments,
			@NonNull String key, @StringRes int title, @StringRes int label,
			@NonNull String text, int inputType, @NonNull Rule rule) {
		if (fragments.findFragmentByTag(key) != null ||
				fragments.isStateSaved()) {
			return;
		}
		var args = new Bundle();
		args.putString(KEY, key);
		args.putInt(TITLE, title);
		args.putInt(LABEL, label);
		args.putString(TEXT, text);
		args.putInt(INPUT, inputType);
		args.putSerializable(RULE, rule);
		var dialog = new NumberDialog();
		dialog.setArguments(args);
		dialog.show(fragments, key);
	}

	/** Close the field asked under key, if it is there. */
	public static void dismiss(@NonNull FragmentManager fragments,
			@NonNull String key) {
		if (fragments.findFragmentByTag(key) instanceof DialogFragment open) {
			open.dismissAllowingStateLoss();
		}
	}

	@NonNull
	@Override
	public Dialog onCreateDialog(@Nullable Bundle state) {
		Bundle args = requireArguments();
		Context context = requireContext();
		View view = View.inflate(context, R.layout.dialog_number, null);
		layout = view.findViewById(R.id.number_layout);
		// Above a keyboard in landscape there is room for one row and the
		// line under it: that layout has its own buttons, and the label says
		// what the title would.
		accept = view.findViewById(R.id.number_set);
		line = view.findViewById(R.id.number_line);
		boolean compact = accept != null;
		layout.setHint(args.getInt(compact ? TITLE : LABEL));
		layout.setErrorIconDrawable(null);
		field = view.findViewById(R.id.number);
		// Only which keyboard comes: a number one would drop what it does
		// not know, so that 0,4 would be set as 4. The rule says what is
		// wrong.
		field.setRawInputType(args.getInt(INPUT));
		// A field that comes back keeps what was typed: its state is put
		// over this.
		field.setText(args.getString(TEXT));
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
				read();
			}
		});
		// The line under the field comes into sight above the keyboard, and
		// as much of the field as fits.
		ScrollView scroll = view.findViewById(R.id.number_scroll);
		View.OnLayoutChangeListener reveal = (v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> scroll.post(
				() -> scroll.scrollTo(0, layout.getBottom()));
		scroll.addOnLayoutChangeListener(reveal);
		layout.addOnLayoutChangeListener(reveal);
		int inset = getResources().getDimensionPixelSize(compact
				? R.dimen.number_dialog_inset_compact
				: R.dimen.se_margin_sheet);
		var builder = new MaterialAlertDialogBuilder(context)
				.setBackgroundInsetTop(inset)
				.setBackgroundInsetBottom(inset)
				.setView(view);
		if (compact) {
			accept.setOnClickListener(v -> {
				set();
				dismiss();
			});
			view.findViewById(R.id.number_cancel)
					.setOnClickListener(v -> dismiss());
		} else {
			builder.setTitle(args.getInt(TITLE))
					.setNegativeButton(android.R.string.cancel, null)
					.setPositiveButton(R.string.number_set, (d, w) -> set());
		}
		var dialog = builder.create();
		field.setOnEditorActionListener((v, action, event) -> {
			if (action != EditorInfo.IME_ACTION_DONE) {
				return false;
			}
			if (read().value() != null) {
				set();
				dismiss();
			}
			return true;
		});
		field.requestFocus();
		// After a turn the keyboard is as it was; a window that asked for it
		// each time would bring back one closed by hand.
		boolean open = state == null || state.getBoolean(KEYBOARD);
		var window = dialog.getWindow();
		if (window != null) {
			window.setSoftInputMode(WindowManager.LayoutParams
					.SOFT_INPUT_ADJUST_RESIZE | (state == null
					? WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
					: WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED));
			if (!open) {
				SoftKeyboard.keepClosed(window, field);
			}
		}
		coming = open;
		// Drawn as the keyboard moves it, and at each blink of the caret.
		field.getViewTreeObserver().addOnPreDrawListener(() -> {
			// Without the focus it may still be that of the window before.
			if (coming && field.hasWindowFocus() && isKeyboardOpen()) {
				coming = false;
			}
			return true;
		});
		if (open) {
			// What the window asks for Android refuses in landscape, where a
			// keyboard may take the whole screen.
			SoftKeyboard.restore(field, true);
		}
		return dialog;
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle state) {
		super.onSaveInstanceState(state);
		if (field != null) {
			state.putBoolean(KEYBOARD, coming || isKeyboardOpen());
		}
	}

	// This window floats above the keyboard and is given no height of it, so
	// only whether it is shown is asked. Before Android 11 it is not told at
	// all; the screen behind it is.
	private boolean isKeyboardOpen() {
		return Build.VERSION.SDK_INT < Build.VERSION_CODES.R
				? SoftKeyboard.isOpen(
						requireActivity().getWindow().getDecorView())
				: SoftKeyboard.isVisible(field);
	}

	@Override
	public void onStart() {
		super.onStart();
		var dialog = (AlertDialog) requireDialog();
		if (line == null) {
			// The buttons exist from now on.
			accept = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
		} else {
			// All the width, or the buttons squeeze the field.
			dialog.getWindow().setLayout(
					ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		// A screen made again is laid out by the time the post runs, so that
		// the line has its pixels.
		read();
		field.post(this::read);
	}

	// Say what the text comes to, and whether it can be set.
	private Reading read() {
		String text = plain(field.getText().toString());
		var rule = (Rule) requireArguments().getSerializable(RULE);
		Reading reading = rule.read(requireContext(), text);
		boolean wrong = reading.value() == null && !text.isEmpty();
		if (line == null) {
			layout.setHelperText(wrong ? null : reading.line());
			layout.setError(wrong ? reading.line() : null);
		} else {
			// Under the whole row: the field alone is too narrow for it.
			int error = MaterialColors.getColor(line,
					androidx.appcompat.R.attr.colorError);
			line.setText(reading.line());
			line.setTextColor(wrong ? error : MaterialColors.getColor(line,
					com.google.android.material.R.attr.colorOnSurfaceVariant));
			layout.setBoxStrokeColor(wrong ? error : MaterialColors.getColor(
					line, androidx.appcompat.R.attr.colorPrimary));
		}
		if (accept != null) {
			accept.setEnabled(reading.value() != null);
		}
		return reading;
	}

	private void set() {
		String value = read().value();
		if (value != null) {
			var result = new Bundle();
			result.putString(VALUE, value);
			result.putString(TYPED, field.getText().toString());
			result.putSerializable(RULE,
					requireArguments().getSerializable(RULE));
			getParentFragmentManager().setFragmentResult(
					requireArguments().getString(KEY), result);
		}
	}
}
