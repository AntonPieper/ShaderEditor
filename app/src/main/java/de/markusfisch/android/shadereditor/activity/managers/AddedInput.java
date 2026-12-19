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

	final ProjectPath path;
	final Runnable add;
	private boolean asked;

	AddedInput(@NonNull ProjectPath path, @NonNull Runnable add) {
		this.path = path;
		this.add = add;
	}

	@NonNull
	Step at(@Nullable ProjectPath shown) {
		if (shown == null) {
			return Step.HOLD;
		} else if (path.equals(shown)) {
			return Step.ADD;
		} else if (asked) {
			return Step.DROP;
		}
		asked = true;
		return Step.OPEN;
	}
}
