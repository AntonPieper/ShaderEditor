package de.markusfisch.android.shadereditor.activity.managers;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Supplier;

import java.util.HashSet;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;

/**
 * What was tapped last in the row at the keyboard. A key whose tap makes it
 * go must not leave its place to another, which a second tap would then
 * type: it stays with what stands behind it, pale and without effect, until
 * the next edit, move of the caret or tap on another key.
 */
final class TappedKey {
	private final ViewGroup row;
	private final View end;
	private final Supplier<Document> text;
	private final Runnable changed;
	private final Set<View> stay = new HashSet<>();
	private boolean acting;
	// Where the tap left the text and the caret.
	@Nullable
	private Document document;
	private int revision;
	@Nullable
	private Document.Selection selection;

	TappedKey(@NonNull ViewGroup row, @NonNull Supplier<Document> text,
			@NonNull Runnable changed) {
		this.row = row;
		this.text = text;
		this.changed = changed;
		end = row.findViewById(R.id.tool_end);
	}

	/** Do act for a tap on key, of the row's things behind the signs. */
	void act(@NonNull View key, @NonNull Runnable act) {
		letGo();
		View part = key;
		while (part.getParent() != row) {
			part = (View) part.getParent();
		}
		for (int i = row.indexOfChild(part); i < row.getChildCount(); ++i) {
			if (row.getChildAt(i).getVisibility() == View.VISIBLE) {
				stay.add(row.getChildAt(i));
			}
		}
		stay.add(key);
		// What it says may change at any time, but not where the key is.
		end.setMinimumWidth(end.getWidth());
		run(act);
	}

	/** Do act for a tap in list; stays says whether its front does. */
	void type(@NonNull View list, boolean stays, @NonNull Runnable act) {
		letGo();
		if (stays) {
			stay.add(list);
		}
		run(act);
	}

	private void run(@NonNull Runnable act) {
		acting = true;
		act.run();
		acting = false;
		remember(text.get());
		changed.run();
	}

	boolean stays(@NonNull View key) {
		return stay.contains(key);
	}

	/** Let go where the text or the caret is another; whether it did. */
	boolean follow() {
		if (stay.isEmpty() || acting) {
			return false;
		}
		Document now = text.get();
		if (now != document) {
			// Another file was opened, by the tap or behind it.
			remember(now);
			return false;
		}
		if (now == null || now.revision() == revision &&
				now.selection().equals(selection)) {
			return false;
		}
		letGo();
		return true;
	}

	private void remember(@Nullable Document now) {
		document = now;
		revision = now != null ? now.revision() : 0;
		selection = now != null ? now.selection() : null;
	}

	private void letGo() {
		stay.clear();
		end.setMinimumWidth(0);
	}
}
