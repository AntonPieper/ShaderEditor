package de.markusfisch.android.shadereditor.widget;

/** Holds the path over a list and the field to search with under it. */
public interface SearchColumn {
	/**
	 * Take whether a file is searched for: the path is one line, its
	 * beginning giving way, and may give way altogether.
	 */
	void setSearching(boolean searching);
}
