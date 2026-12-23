package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.navigation.NameCut;

/**
 * How the editor's toolbar shares the room: across, between its title
 * and the quality chip, where the title comes first; down, with the code
 * while a keyboard is open, where the code comes first. Find, in the
 * toolbar's place, gives the code the same room.
 */
final class ToolbarSpace {
	/** Fewer lines of code than this make the toolbar step aside. */
	static final int MIN_LINES = 3;
	/** The width of a text; Android 6 has no ToIntFunction. */
	interface Width {
		int of(@NonNull String text);
	}

	/** Characters of a name's start the title always shows. */
	static final int NAME_START = 6;

	private ToolbarSpace() {
	}

	/**
	 * Return whether the toolbar steps aside for the code: only while an
	 * on-screen keyboard is open over code that is shown, and the code
	 * would show fewer than {@link #MIN_LINES} lines with the toolbar in
	 * its place.
	 *
	 * @param typing     an on-screen keyboard is open over code shown
	 * @param room       height of the code with the toolbar in its place
	 * @param lineHeight height of one line of code
	 */
	static boolean stepsAside(boolean typing, int room, int lineHeight) {
		return typing && isShort(room, lineHeight);
	}

	/**
	 * Return whether the extra keys step aside for the code, after the
	 * toolbar: only while an on-screen keyboard is open over code that is
	 * shown, and not even one line of it would be left with them. They are
	 * typed with, so they stay longer than the toolbar.
	 *
	 * @param typing     an on-screen keyboard is open over code shown
	 * @param room       height of the code with the extra keys in their
	 *                   place
	 * @param lineHeight height of one line of code
	 */
	static boolean keysStepAside(boolean typing, int room, int lineHeight) {
		return typing && room < lineHeight;
	}

	/**
	 * Return whether Find puts its row that replaces beside the find row
	 * instead of under it: only while it replaces, and the code would
	 * show fewer than {@link #MIN_LINES} lines with the rows one under
	 * the other.
	 *
	 * @param replacing  the row that replaces shows
	 * @param room       height of the code with the rows one under the
	 *                   other
	 * @param lineHeight height of one line of code
	 */
	static boolean findInOneRow(boolean replacing, int room,
			int lineHeight) {
		return replacing && isShort(room, lineHeight);
	}

	private static boolean isShort(int room, int lineHeight) {
		return room < MIN_LINES * lineHeight;
	}

	/**
	 * Return whether the chip may be long: with the frame rate in it, or
	 * with "4 passes" where it names the passes. Only when the title then
	 * keeps the width it needs, or titleMin when it needs more.
	 *
	 * @param room         width of the title and the chip together
	 * @param chipWithRate width of the long chip
	 * @param titleNeeds   width of the whole title with its unsaved mark
	 * @param titleMin     the width the title always gets first
	 */
	static boolean frameRateFits(int room, int chipWithRate, int titleNeeds,
			int titleMin) {
		return room - chipWithRate >= Math.min(titleNeeds, titleMin);
	}

	/**
	 * Return the least width of the title for name, by width: what shows
	 * its first {@link #NAME_START} characters, cut in the middle by
	 * {@link NameCut}, or with atEnd at its end.
	 */
	static int nameRoom(@NonNull String name, boolean atEnd,
			@NonNull Width width) {
		int whole = width.of(name);
		String ending = NameCut.ending(name);
		int stem = name.length() - ending.length();
		int count = name.codePointCount(0, stem);
		String start = name.substring(0, name.offsetByCodePoints(0,
				Math.min(NAME_START, count)));
		if (atEnd) {
			return Math.min(whole, width.of(start + NameCut.ELLIPSIS));
		}
		// The least width whose cut in the middle still begins with the
		// start; narrower, NameCut keeps first letters without the ending.
		int low = 0;
		int high = whole;
		while (low < high) {
			int mid = (low + high) >>> 1;
			String cut = NameCut.cut(name, t -> width.of(t) <= mid);
			if (cut.startsWith(start) && cut.endsWith(ending)) {
				high = mid;
			} else {
				low = mid + 1;
			}
		}
		return high;
	}

	/**
	 * Return how many of the controls yielding, by their widths in their
	 * order, give way so that the title keeps need of room, where room
	 * holds the title and them.
	 */
	static int away(int room, int need, int... yielding) {
		int left = room;
		for (int width : yielding) {
			left -= width;
		}
		int away = 0;
		for (; left < need && away < yielding.length; ++away) {
			left += yielding[away];
		}
		return away;
	}

	/**
	 * Return which of the chip, Adjust and Run give way, in this order, so
	 * that the title keeps need of room, where room holds the title and
	 * them; a width of 0 is one that is not there. While its panel is open
	 * Adjust stays and Run is away.
	 */
	static boolean[] yielding(int room, int need, int chip, int adjust,
			boolean adjusting, int run) {
		if (adjusting) {
			return new boolean[]{away(room - adjust, need, chip) > 0, false,
					run > 0};
		}
		int away = away(room, need, chip, adjust, run);
		return new boolean[]{away > 0, away > 1, away > 2};
	}

	/**
	 * Return how much wider a pass's chip is with the whole name, up to
	 * most, than with the shown part of it; a compact chip also takes
	 * back padding.
	 */
	static int grows(float name, float shown, float most, float padding) {
		return Math.round(Math.min(name, most) - shown + padding);
	}
}
