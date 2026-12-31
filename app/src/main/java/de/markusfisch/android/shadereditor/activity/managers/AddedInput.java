package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * What Add uniform/texture wrote for a file, held until that file is in
 * the editor: after a rotation the answer comes before the screen has a
 * file again, and the file that comes back first is not the asked one.
 */
final class AddedInput {
	enum Step {ADD, OPEN, HOLD, DROP}

	// Of the folder of a shader that opens as by a tap; null is a file of
	// the one shown.
	@Nullable
	final String key;
	final ProjectPath path;
	final Runnable add;
	private boolean asked;

	AddedInput(@Nullable String key, @NonNull ProjectPath path,
			@NonNull Runnable add) {
		this.key = key;
		this.path = path;
		this.add = add;
	}

	@NonNull
	Step at(@Nullable String in, @Nullable ProjectPath shown) {
		if (shown == null) {
			return Step.HOLD;
		} else if (path.equals(shown) &&
				(key == null || key.equals(in))) {
			return Step.ADD;
		} else if (asked) {
			return Step.DROP;
		}
		asked = true;
		return Step.OPEN;
	}
}
