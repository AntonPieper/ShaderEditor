package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import de.markusfisch.android.shadereditor.R;

/**
 * One thing that can be done with what is open, as a list draws it: its
 * words, its sign, what it stands at now or null, whether it takes
 * something away, and what a tap does, null where it only tells something.
 * What cannot be done is not in the list.
 */
public record Act(@NonNull CharSequence title, @DrawableRes int icon,
		@Nullable CharSequence value, boolean danger,
		@Nullable Runnable run) {
	Act(@NonNull CharSequence title, @DrawableRes int icon,
			@NonNull Runnable run) {
		this(title, icon, null, false, run);
	}

	// What is done with a file, in the sheet of the open one and in the menu
	// of one in the row: the words and signs of choose's foot.
	@NonNull
	static Act rename(@NonNull Context context, @NonNull Runnable run) {
		return new Act(context.getString(R.string.nav_rename),
				R.drawable.ic_edit, run);
	}

	@NonNull
	static Act newFileHere(@NonNull Context context, @NonNull Runnable run) {
		return new Act(context.getString(R.string.nav_new_file_here),
				R.drawable.ic_add, run);
	}

	@NonNull
	static Act saveCopy(@NonNull Context context, @NonNull Runnable run) {
		return new Act(context.getString(R.string.duplicate_shader),
				R.drawable.ic_content_copy, run);
	}

	/** in is the folder it is in now, where that is said. */
	@NonNull
	static Act move(@NonNull Context context, @Nullable CharSequence in,
			@NonNull Runnable run) {
		return new Act(context.getString(R.string.nav_move),
				R.drawable.ic_file_move, in, false, run);
	}

	@NonNull
	static Act runThisFile(@NonNull Context context, @NonNull Runnable run) {
		return new Act(context.getString(R.string.nav_run_this_file),
				R.drawable.ic_play_arrow, run);
	}

	/** Compare the folder of the file, a copy, with its library. */
	@NonNull
	static Act compare(@NonNull Context context, @NonNull Runnable run) {
		return new Act(context.getString(R.string.library_compare),
				R.drawable.kind_library, run);
	}

	/** Go on with what waits, a merge with the own library or an update. */
	@NonNull
	static Act goOn(@NonNull Context context, boolean merge,
			@NonNull Runnable run) {
		return new Act(context.getString(merge ? R.string.library_merge_go_on
				: R.string.library_go_on), R.drawable.kind_library, run);
	}

	/** title is what CodeView.foldsAll says. */
	@NonNull
	static Act folds(@NonNull Context context, @StringRes int title,
			@NonNull Runnable run) {
		return new Act(context.getString(title), title == R.string.fold_all
				? R.drawable.ic_fold : R.drawable.ic_unfold, run);
	}

	@NonNull
	static Act delete(@NonNull Context context, @NonNull Runnable run) {
		return new Act(context.getString(R.string.nav_delete),
				R.drawable.ic_delete, null, true, run);
	}

	private static final Runnable NOTHING = () -> {
	};

	/** Equal for two that a list draws the same. */
	@NonNull
	Act look() {
		return new Act(title, icon, value, danger,
				run != null ? NOTHING : null);
	}
}
