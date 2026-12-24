package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.NewSheet;

/**
 * A sheet about the file shown, over a turn: what it asks about is kept,
 * and its owner asks it again once the file is shown, then the sheet has
 * what was typed and ticked. Main thread only.
 */
final class ReturningSheet {
	// In what is asked: the folder and path of the file.
	static final String PATH = "path";
	private static final String SHEET = "sheet";
	private static final String KEYBOARD = "keyboard";

	// Where it is saved.
	private final String state;
	// Run when a sheet of the screen before comes back, or will not.
	private final Runnable changed;
	@Nullable
	private BottomSheetDialog sheet;
	// What the sheet asks about, and what the one before a turn did.
	@Nullable
	private Bundle asked;
	@Nullable
	private Bundle left;
	// Ends what the sheet waits for before it can show, null for nothing.
	@Nullable
	private Runnable waiting;

	ReturningSheet(@NonNull String state, @NonNull Runnable changed) {
		this.state = state;
		this.changed = changed;
	}

	// sheet is up and asks about asked; what was left of the one before
	// the turn goes into it.
	void show(@NonNull BottomSheetDialog sheet, @NonNull Bundle asked) {
		this.sheet = sheet;
		this.asked = asked;
		// Turned while it waited, there was no sheet yet.
		if (left != null && left.containsKey(SHEET)) {
			sheet.onRestoreInstanceState(left.getBundle(SHEET));
			if (left.containsKey(KEYBOARD)) {
				NewSheet.keyboard(sheet, left.getBoolean(KEYBOARD));
			}
		}
		forget();
	}

	// The sheet about asked comes later: a turn asks again meanwhile, and
	// end is run when it is closed before.
	void await(@NonNull Bundle asked, @NonNull Runnable end) {
		close();
		this.asked = asked;
		waiting = end;
	}

	// Whether what is asked is still waited for.
	boolean awaits(@NonNull Bundle asked) {
		return waiting != null && this.asked == asked;
	}

	void awaited() {
		waiting = null;
	}

	void close() {
		Runnable end = waiting;
		waiting = null;
		if (end != null) {
			end.run();
		}
		if (sheet != null) {
			sheet.dismiss();
		}
	}

	void save(@NonNull Bundle out) {
		if (sheet != null && sheet.isShowing()) {
			asked.putBundle(SHEET, sheet.onSaveInstanceState());
			View name = sheet.findViewById(R.id.library_new);
			if (name != null) {
				asked.putBoolean(KEYBOARD, SoftKeyboard.isOpen(name));
			}
			out.putBundle(state, asked);
		} else if (waiting != null && left == null) {
			out.putBundle(state, asked);
		} else {
			out.putBundle(state, left);
		}
	}

	void restore(@NonNull Bundle in) {
		left(in.getBundle(state));
	}

	// What a sheet of the screen before asked about, until it is back.
	@Nullable
	Bundle left() {
		return left;
	}

	// Whether a sheet of the screen before is still to come back.
	boolean returns() {
		return left != null;
	}

	// It will not come back.
	void forget() {
		left(null);
	}

	// No sheet is to come back, and none stays.
	void drop() {
		forget();
		close();
	}

	// Whether the sheet stands over the file it asks about, or will.
	boolean isOver(@NonNull String path) {
		return (waiting != null || sheet != null && sheet.isShowing()) &&
				path.equals(asked.getString(PATH));
	}

	private void left(@Nullable Bundle bundle) {
		left = bundle;
		changed.run();
	}
}
