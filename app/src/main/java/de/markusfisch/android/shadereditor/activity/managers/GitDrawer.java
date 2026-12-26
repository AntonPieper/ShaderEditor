package de.markusfisch.android.shadereditor.activity.managers;

import android.view.Menu;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;

/**
 * What Git adds to the drawer. Debug builds have it from Android 8 on;
 * elsewhere {@code GitFeature.of} gives none.
 */
public interface GitDrawer {
	/** What the drawer does for it. */
	interface Host {
		/** Go into level and show the drawer. */
		void goTo(@NonNull Level level);

		/** The line under the path is known now: list the level again. */
		void relist();

		/** Files of the library changed: read its folders again. */
		void readAgain();

		/** Open the file at path of the library and show its text. */
		void edit(@NonNull ProjectPath path);

		/** Build what runs again: the same files are read otherwise. */
		void buildAgain();

		/** The code of the file in the editor, or null without one. */
		@Nullable
		CodeView code();

		/** Whether something lies over the code and what is at its foot. */
		boolean isCodeCovered();
	}

	/**
	 * Why the file in the editor is gone: the branch changed, and only the
	 * one left has it.
	 */
	final class Away {
		public final String sentence;
		// What action says, and does.
		public final String action;
		public final Runnable go;

		public Away(@NonNull String sentence, @NonNull String action,
				@NonNull Runnable go) {
			this.sentence = sentence;
			this.action = action;
			this.go = go;
		}
	}

	/**
	 * The editor shows the file at path of the library, or with null
	 * another one or none; drawn where it is part of the picture.
	 */
	void setShown(@Nullable ProjectPath path, boolean drawn);

	/** The last entry of the Open menu. */
	void addClone(@NonNull Menu menu);

	/**
	 * Commit, Push and Pull, where the folder at path of the library is a
	 * repository itself; with path null, where level is in one.
	 */
	void addActions(@NonNull Menu menu, @Nullable String path,
			@NonNull Level level);

	/**
	 * listing of the level that shows with the address of the repository it
	 * is in; line, which shows it, is told how TalkBack says it, and
	 * action beside it says what is to be done there, or is not seen.
	 */
	@NonNull
	Listing decorate(@NonNull Level level, @NonNull Listing listing,
			@NonNull View line, @NonNull TextView action);

	/** The screen goes; what runs goes on. */
	void destroy();
}
