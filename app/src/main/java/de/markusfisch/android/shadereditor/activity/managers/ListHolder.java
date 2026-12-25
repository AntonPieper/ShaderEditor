package de.markusfisch.android.shadereditor.activity.managers;

import android.view.View;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.navigation.Listing;

/**
 * Holds the list of all shaders on the screen: its views, its way in and
 * out, the keys and Back while it is in front. What the list shows and does
 * is {@link NavigationDrawer}'s, which knows no more of where it is held
 * than these methods.
 */
interface ListHolder {
	/** Take list, before anything else is asked. Its browser comes later. */
	void hold(@NonNull NavigationDrawer list);

	/** Holds the path and the lists, for the {@link FolderBrowser}. */
	@NonNull
	View view();

	/** What the menu of the level hangs on. */
	@NonNull
	View menu();

	void open();

	void close();

	/**
	 * Something else comes in front: if the list is there, it goes. One
	 * that a turn is just bringing back stays.
	 */
	void giveWay();

	/**
	 * Whether the list is what one looks at, also on its way in or out:
	 * where it stands is then not changed behind one's back.
	 */
	boolean isShown();

	/** Shows whether the level is being read again. */
	void setReloading(boolean reloading);

	/** Shows around the list what listing lets one do. */
	void show(@NonNull Listing listing);

	/** Whether Open has a button of its own; else the menu has it. */
	default boolean hasOpen() {
		return true;
	}

	/** Whether Last opened stands there already, above the list. */
	default boolean hasRecent() {
		return false;
	}
}
