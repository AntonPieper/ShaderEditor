package de.markusfisch.android.shadereditor.editor;

/** Changes what {@link Room} keeps, for tests of other packages. */
public final class RoomKept {
	private RoomKept() {
	}

	public static void set(long bytes) {
		Room.kept = bytes;
	}
}
