package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ConflictWords;

/**
 * What a merge gives of the file in the editor, whose conflicts are decided
 * there by {@link Deciding}. The file has Git's marks, whoever merges.
 */
public interface FileMerge {
	/**
	 * Whose lines: its name, what is said behind it, and whether its file
	 * ends without a line break.
	 */
	record Side(@NonNull String name, @DrawableRes int icon,
			@NonNull String more, boolean cut) {
	}

	/** The file before both, and of each side; equal where these are. */
	interface Texts {
		/** Off the main thread. */
		@NonNull
		ConflictWords read() throws IOException;
	}

	@NonNull
	Side yours();

	@NonNull
	Side theirs();

	@NonNull
	Texts texts();

	/** What ends its conflicts, behind the mark: others may be text. */
	@NonNull
	String name();

	/** Whether all marks but its own are text. */
	boolean isSettled();

	/**
	 * Whether it is the one file of its merge: then only Undo brings its
	 * conflicts back, and there is no list to show.
	 */
	default boolean isAlone() {
		return false;
	}

	/**
	 * The lines that look like marks and are text, where the app wrote the
	 * marks: any other is left of a conflict. Null where nobody can tell.
	 */
	@Nullable
	default Set<String> own() {
		return null;
	}

	/** What more is said once no conflict is left, or nothing. */
	@NonNull
	default String took() {
		return "";
	}

	/** What is behind the last conflict: the next file, or the end. */
	@NonNull
	String onwards();

	// What follows is done once the text is saved, but for bringBack.

	void goOn();

	/** The marks that are left belong to the text. */
	void settle();

	void showFiles();

	/** {@link Deciding#put} the text as the merge wrote it. */
	void bringBack();
}
