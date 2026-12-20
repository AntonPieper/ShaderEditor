package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.List;

/**
 * How a level is shown in pictures: a folder that has one and every
 * shader are tiles, side by side; whatever else there is stays a row.
 */
public final class Tiles {
	private Tiles() {
	}

	/** Whether row is a tile: a shader is one before it ran, too. */
	static boolean is(Row row) {
		return switch (row.group()) {
			case FOLDER -> row.picture().png() != null ||
					row.picture().resource() != 0;
			case SHADER -> true;
			case FILE -> false;
		};
	}

	/**
	 * How many tiles are side by side: three, and two from Android's
	 * first large text on, where a name would break at every word.
	 */
	public static int perLine(float fontScale) {
		return fontScale < 1.5f ? 3 : 2;
	}

	/**
	 * What is left free before and after the tile at index of count in a
	 * line with edge at both its ends and gap between two, so that all
	 * are as wide, as each has the same part of the line.
	 */
	public static int[] sides(int index, int count, int edge, int gap) {
		int each = (2 * edge + (count - 1) * gap) / count;
		int before = edge + index * (gap - each);
		return new int[]{before, each - before};
	}

	/**
	 * The lines as they are seen in pictures: under each heading the
	 * tiles, then the rows, so that no row breaks a line of tiles.
	 */
	public static List<Item> arrange(List<Item> items) {
		List<Item> arranged = new ArrayList<>(items.size());
		List<Item> rows = new ArrayList<>();
		for (Item item : items) {
			if (item.tile()) {
				arranged.add(item);
				continue;
			} else if (item.row() == null) {
				arranged.addAll(rows);
				rows.clear();
				arranged.add(item);
				continue;
			}
			rows.add(item);
		}
		arranged.addAll(rows);
		return arranged;
	}
}
