package de.markusfisch.android.shadereditor.view;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.view.PointerIconCompat;
import androidx.core.view.ViewCompat;

/** What a mouse has that a finger has not. */
public final class Mouse {
	private Mouse() {
	}

	/**
	 * Over tile, a tile or a row of the list of shaders, the mouse is a
	 * hand, and its other button does what holding it does.
	 */
	public static void onTile(@NonNull View tile) {
		ViewCompat.setPointerIcon(tile, PointerIconCompat.getSystemIcon(
				tile.getContext(), PointerIconCompat.TYPE_HAND));
		tile.setOnContextClickListener(v -> v.isLongClickable() &&
				v.performLongClick());
	}

	/**
	 * A row that was one of those leads nowhere now: it is no hand, and,
	 * as one that hears the other button, is not tinted under the mouse.
	 */
	public static void offTile(@NonNull View row) {
		ViewCompat.setPointerIcon(row, null);
		row.setOnContextClickListener(null);
		row.setContextClickable(false);
	}
}
