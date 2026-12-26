package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.List;

/**
 * How a level is shown in pictures: every folder and every shader is a
 * tile, side by side and as high as each other; whatever else there is
 * stays a row.
 */
public final class Tiles {
	// What is left free, in dp: beside the picture, with the gap to the next
	// tile (R.dimen.tile_edge, tile_gap), and at both ends of a line.
	private static final int AROUND = 12;
	private static final int ENDS = 20;

	private Tiles() {
	}

	/** Whether row is a tile: a shader is one before it ran, too. */
	static boolean is(Row row) {
		return switch (row.group()) {
			case FOLDER -> row.picture().inside() != null
					? row.picture().inside().tile()
					: row.picture().shot() != null ||
							row.picture().resource() != 0;
			case SHADER -> true;
			case FILE -> false;
		};
	}

	/** Whether the text is as large as Android's first large one. */
	public static boolean isLarge(float fontScale) {
		return fontScale >= 1.5f;
	}

	/**
	 * How many tiles are side by side in a list so many dp wide: as many as
	 * fit with a picture of 88 dp, which are three on a phone. Large text
	 * needs more, or a name would break at every word.
	 */
	public static int perLine(float width, float fontScale) {
		return Math.max(2, (int) ((width - ENDS) /
				((isLarge(fontScale) ? 138 : 88) + AROUND)));
	}

	/** How wide the picture of a tile is in such a list. */
	public static float picture(float width, float fontScale) {
		return (width - ENDS) / perLine(width, fontScale) - AROUND;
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
	 * Where the picture at index stands in a folder's frame of width by
	 * height, gap between two: left, top, width and height. Each has a
	 * quarter.
	 */
	public static int[] place(int index, int width, int height, int gap) {
		int wide = (width - gap) / 2;
		int high = (height - gap) / 2;
		return new int[]{index % 2 * (wide + gap),
				index / 2 * (high + gap), wide, high};
	}

	/**
	 * The lines as they are seen in pictures: under each heading the
	 * tiles, then the rows, so that no row breaks a line of tiles; and so
	 * again for each batch of them.
	 */
	public static List<Item> arrange(List<Item> items) {
		List<Item> arranged = new ArrayList<>(items.size());
		List<Item> rows = new ArrayList<>();
		int batch = 0;
		for (Item item : items) {
			if (item.batch() != batch) {
				batch = item.batch();
				arranged.addAll(rows);
				rows.clear();
			}
			if (item.tile()) {
				arranged.add(item);
				continue;
			} else if (item.row() == null || Explore.isLine(item.row()) ||
					WordLine.isLine(item.row())) {
				// A heading, or the row of a place, stands where it is.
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
