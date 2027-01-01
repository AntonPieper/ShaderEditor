package de.markusfisch.android.shadereditor.activity.managers;

import android.graphics.Bitmap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.snackbar.Snackbar;

import java.util.List;

import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.widget.PassesSheet;

/**
 * What stands round the code: it names what is open, says how it runs and
 * leads to everything else. The activity and its screens tell it what
 * happens and do not know how it looks. Main thread only, unless a method
 * says otherwise.
 */
public interface Frame extends PassesSheet.Line {
	/**
	 * Take the file that runs while another is in the editor, null for
	 * none; said before {@link #showOpen} with its line.
	 */
	default void setRunsElsewhere(@Nullable String file) {
	}

	/**
	 * Name what is open, with a line of its own, null for none, what is
	 * left of that without room, longest first, and a mark while there are
	 * unsaved changes.
	 */
	void showOpen(@Nullable CharSequence name, @Nullable CharSequence line,
			@NonNull List<String> shorter, boolean unsaved);

	/**
	 * Name a shader tapped, which is read, over what is open, null for
	 * none. Only where the name stands alone: what can be done with what
	 * is open stays named as that is.
	 */
	default void showTapped(@Nullable CharSequence name) {
	}

	/** Set the frame rate, null for none; any thread. */
	void setFrameRate(@Nullable String frameRate);

	/**
	 * Say in place of the rate that the newest build is still being made;
	 * opened, to a screen reader too.
	 */
	default void setBuilding(boolean building, boolean opened) {
	}

	/** Say text for a while where the line of what is open stands. */
	void showNotice(@NonNull CharSequence text, long millis);

	/** Take what the newest build reported, none while that is not known. */
	void setProblems(@NonNull List<ProjectDiagnostic> problems);

	/**
	 * Put the message that tells a problem where it hides none of what
	 * leads to that problem; false where there is no room for it.
	 */
	boolean place(@NonNull Snackbar problem);

	/**
	 * Take whether what is open waits to be run: its text was changed
	 * since, or it is held back.
	 */
	default void setWaits(boolean waits) {
	}

	/** The text was changed, or another one is shown. */
	default void textChanged() {
	}

	/** What can be done with what is open is not what it was. */
	default void changed() {
	}

	/** What was opened, or what of it is still there, was read again. */
	default void openedChanged() {
	}

	/** What the folders hold was read: what lies in one may be its shader. */
	default void namesRead() {
	}

	/** What runs drew its first picture: more can be done with it now. */
	default void drawn() {
	}

	/**
	 * Whether the text of the file shown cannot change the picture: it
	 * stands on an opaque ground while it is shown.
	 */
	default void setOpaqueText(boolean opaque) {
	}

	/** Take the picture kept of what runs, null for none. */
	default void setStoredPicture(@Nullable Bitmap picture) {
	}

	/** Take what opens the controls of what runs, or closes them. */
	default void setOnAdjust(@NonNull Runnable adjusts) {
	}

	/** Take what is run when what runs may have a song, or none now. */
	default void setOnSong(@NonNull Runnable changed) {
	}

	/** Let that song go on from there, in microseconds. */
	default void playSongFrom(double micros) {
	}

	/** What a film would have of that song, or null. */
	@Nullable
	default String filmSays() {
		return null;
	}

	/**
	 * Take whether what runs has controls, whether their panel is open,
	 * and whether a value differs from the author's. While awaited, as the
	 * controls of a shader tapped are not known yet, the way to them keeps
	 * its place, unseen and out of reach.
	 */
	default void setAdjust(boolean wanted, boolean awaited, boolean open,
			boolean changed) {
	}

	/** Take the words for what is tried with it, null for nothing. */
	default void setTried(@Nullable String tried) {
	}

	/** Take whether a number is tuned. */
	default void setTuning(boolean on) {
	}

	/** Take the page the file shown has beside its text, null for none. */
	default void setPage(@Nullable EditorFragment.Page page) {
	}

	/** Show the code, or what is behind it. */
	void toggleCodeVisibility();

	/** Follow the preferences, which may have changed. */
	void toPreferences();

	/** The activity restored its views. */
	void onPostCreate();

	/** Close what the frame opened over the code. */
	void closeTop();

	/** Whether a picture runs behind the code, to take alone. */
	boolean canFullScreen();

	@NonNull
	FullScreen fullScreen();

	/** Whether something lies over the code and what stands at its foot. */
	default boolean isCodeCovered() {
		return false;
	}

	/** Whether the code is in sight and gets the keys. */
	default boolean isCodeInFront() {
		return !fullScreen().isActive();
	}
}
