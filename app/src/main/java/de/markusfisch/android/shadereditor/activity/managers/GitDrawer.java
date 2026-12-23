package de.markusfisch.android.shadereditor.activity.managers;

import android.view.Menu;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.navigation.Level;

/**
 * What Git adds to the drawer. Debug builds have it from Android 8 on;
 * elsewhere {@code GitFeature.of} gives none.
 */
public interface GitDrawer {
	/** What the drawer does for it. */
	interface Host {
		/** Go into level and show the drawer. */
		void goTo(@NonNull Level level);

		/** Files of the library changed: read its folders again. */
		void readAgain();
	}

	/** The last entry of the Open menu. */
	void addClone(@NonNull Menu menu);

	/** The screen goes; what runs goes on. */
	void destroy();
}
