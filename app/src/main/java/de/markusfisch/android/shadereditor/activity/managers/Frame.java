package de.markusfisch.android.shadereditor.activity.managers;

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
	 * The row of pictures the shader's name opens, where the shaders are
	 * files: whether it can be opened now, what it lists, and the two
	 * things the name and the bar do with it.
	 */
	interface Stepping {
		boolean canStep();

		/** What the row lists, as its heading says it. */
		@Nullable
		String heading();

		/** Whether the row is shown. */
		boolean isOpen();

		void toggle();

		void close();

		/** The code came into sight or went: the ground follows it. */
		void codeShown(boolean shown);
	}

	/**
	 * Name what is open, with a line of its own, null for none, what is
	 * left of that without room, longest first, and a mark while there are
	 * unsaved changes.
	 */
	void showOpen(@Nullable CharSequence name, @Nullable CharSequence line,
			@NonNull List<String> shorter, boolean unsaved);

	/** Set the frame rate, null for none; any thread. */
	void setFrameRate(@Nullable String frameRate);

	/** Say text for a while where the line of what is open stands. */
	void showNotice(@NonNull CharSequence text, long millis);

	/** Take what the newest build reported, none while that is not known. */
	void setProblems(@NonNull List<ProjectDiagnostic> problems);

	/**
	 * Put the message that tells a problem where it hides none of what
	 * leads to that problem; false where there is no room for it.
	 */
	boolean place(@NonNull Snackbar problem);

	/** Take what opens the controls of what runs, or closes them. */
	void setOnAdjust(@NonNull Runnable adjusts);

	/**
	 * Take whether what runs has controls, whether their panel is open,
	 * and whether a value differs from the author's.
	 */
	void setAdjust(boolean wanted, boolean open, boolean changed);

	/** Take whether a number is tuned. */
	void setTuning(boolean on);

	/** Take the page the file shown has beside its text, null for none. */
	void setPage(@Nullable EditorFragment.Page page);

	/**
	 * Take whether the text of the file shown cannot change the picture: it
	 * stands on an opaque ground while it is shown.
	 */
	void setOpaqueText(boolean opaque);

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

	/** Whether the frame itself has the button for that now. */
	boolean hasFullScreenButton();

	@NonNull
	FullScreen fullScreen();

	void setStepping(@NonNull Stepping stepping);

	/** The row came or went, or the shader it is for changed. */
	void stepChanged();

	/** The keyboard's focus goes to the name, as the row it came from closes. */
	void focusName();
}
