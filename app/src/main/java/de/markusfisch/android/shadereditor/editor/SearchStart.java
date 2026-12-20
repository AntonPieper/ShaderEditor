package de.markusfisch.android.shadereditor.editor;

// Where a search began: the caret when Find opened, then wherever the person
// went by Next, Previous or a tap in the code. The match Find shows for a
// query depends on this and the query, and on nothing typed in between, so
// shortening a query goes back to the first match from here.
public final class SearchStart {
	private int at;
	// The match Find selected itself, or -1.
	private int shownStart = -1;
	private int shownEnd = -1;

	public int at() {
		return at;
	}

	// The search begins at offset.
	public void begin(int offset) {
		at = offset;
	}

	// Find is about to select start to end, to show a match. That is no
	// move of the person's.
	public void shows(int start, int end) {
		shownStart = start;
		shownEnd = end;
	}

	// The selection is start to end now. Unless it is the match Find
	// showed, someone moved it, and the search begins there.
	public void selected(int start, int end) {
		if (start != shownStart || end != shownEnd) {
			at = start;
			shownStart = -1;
			shownEnd = -1;
		}
	}
}
