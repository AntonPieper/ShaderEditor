package de.markusfisch.android.shadereditor.widget;

/** Holds a list with its path and the field to search with. */
public interface SearchColumn {
	/**
	 * Take whether a file is searched for: the path gives way to the
	 * field, in the drawer to one line or altogether.
	 */
	void setSearching(boolean searching);
}
