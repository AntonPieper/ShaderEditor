package de.markusfisch.android.shadereditor.activity;

import static android.view.KeyEvent.*;

import android.content.Context;
import android.os.Build;
import android.view.KeyboardShortcutGroup;
import android.view.KeyboardShortcutInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.MainMenuManager;
import de.markusfisch.android.shadereditor.widget.CodeView;

// The app's own keys for Android's list (Meta+/), those that do something
// now; a key for the name at the caret wherever the text has names. The
// keys of every text field are left out.
@RequiresApi(Build.VERSION_CODES.N)
final class KeyList {
	private final Context context;
	private KeyboardShortcutGroup group;

	private KeyList(Context context) {
		this.context = context;
	}

	// code is null before there is one, fileBefore where Ctrl+Tab goes
	// nowhere. The keys the code takes itself need its focus, which it does
	// not have out of sight; the screen takes the others wherever it is.
	static void add(@NonNull Context context,
			@NonNull List<KeyboardShortcutGroup> groups,
			@NonNull MainMenuManager.EditorActions actions, boolean canSave,
			@Nullable String fileBefore, @Nullable CodeView code) {
		KeyList list = new KeyList(context);
		list.begin(R.string.shader);
		list.key(canSave, R.string.save_shader, KEYCODE_S, META_CTRL_ON);
		if (fileBefore != null) {
			list.key(context.getString(R.string.a11y_back_to, fileBefore),
					KEYCODE_TAB, META_CTRL_ON);
		}
		list.end(groups);
		list.begin(R.string.code);
		boolean edits = code != null && !code.isReadOnly();
		list.key(actions.canFind(), R.string.find, KEYCODE_F, META_CTRL_ON);
		list.key(actions.canFind() && edits, R.string.replace, KEYCODE_H,
				META_CTRL_ON);
		list.key(actions.canGoTo(), R.string.go_to, KEYCODE_G, META_CTRL_ON);
		if (code != null && code.isFocused()) {
			list.key(edits && actions.canUndo(), R.string.undo, KEYCODE_Z,
					META_CTRL_ON);
			list.key(edits && actions.canRedo(), R.string.redo, KEYCODE_Z,
					META_CTRL_ON | META_SHIFT_ON);
			if (code.takesLineKeys()) {
				list.lines(code);
			}
			if (code.takesNameKeys()) {
				list.names(code, actions.canGoTo());
			}
		}
		list.end(groups);
	}

	private void lines(CodeView code) {
		int comment = code.commentKeyWord();
		if (comment != 0) {
			// By its character: '/' lies elsewhere on other layouts.
			group.addItem(new KeyboardShortcutInfo(context.getString(comment),
					'/', META_CTRL_ON));
		}
		key(true, R.string.a11y_lines_up, KEYCODE_DPAD_UP, META_ALT_ON);
		key(true, R.string.a11y_lines_down, KEYCODE_DPAD_DOWN, META_ALT_ON);
	}

	// goesTo: where names are gone to, as with Go to.
	private void names(CodeView code, boolean goesTo) {
		key(goesTo, R.string.definition, KEYCODE_F12, 0);
		key(goesTo, R.string.uses, KEYCODE_F12, META_SHIFT_ON);
		key(goesTo && !code.isReadOnly(), R.string.nav_rename, KEYCODE_F2, 0);
		key(true, R.string.look_up, KEYCODE_Q, META_CTRL_ON);
		String back = code.wayBack();
		if (back != null) {
			key(back, KEYCODE_DPAD_LEFT, META_ALT_ON);
		}
		List<String> fixes = code.caretLineFixes();
		if (!fixes.isEmpty() && !code.isReadOnly()) {
			key(fixes.get(0), KEYCODE_ENTER, META_ALT_ON);
		}
	}

	private void begin(int title) {
		group = new KeyboardShortcutGroup(context.getString(title));
	}

	private void end(List<KeyboardShortcutGroup> groups) {
		if (!group.getItems().isEmpty()) {
			groups.add(group);
		}
	}

	private void key(boolean works, int label, int keyCode, int modifiers) {
		if (works) {
			key(context.getString(label), keyCode, modifiers);
		}
	}

	private void key(CharSequence label, int keyCode, int modifiers) {
		group.addItem(new KeyboardShortcutInfo(label, keyCode, modifiers));
	}
}
