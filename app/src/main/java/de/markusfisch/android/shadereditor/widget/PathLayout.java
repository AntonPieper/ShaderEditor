package de.markusfisch.android.shadereditor.widget;

/** What {@link FlowLayout} and {@link Breadcrumbs} decide, in pixels. */
final class PathLayout {
	private PathLayout() {
	}

	/**
	 * The line each child goes to when they are laid in a row and break
	 * after the one that does not fit; a child is never split from its
	 * own end, and a line holds at least one.
	 */
	static int[] lines(int[] widths, int room) {
		int[] lines = new int[widths.length];
		int line = 0;
		int x = 0;
		for (int i = 0; i < widths.length; ++i) {
			if (x > 0 && x + widths[i] > room) {
				++line;
				x = 0;
			}
			lines[i] = line;
			x += widths[i];
		}
		return lines;
	}

	/**
	 * As {@link #lines}, but filled from the last child back, so that the
	 * last line holds as many as fit and the first what is left.
	 */
	static int[] linesFromEnd(int[] widths, int room) {
		int[] back = new int[widths.length];
		for (int i = 0; i < widths.length; ++i) {
			back[i] = widths[widths.length - 1 - i];
		}
		int[] filled = lines(back, room);
		int[] lines = new int[widths.length];
		for (int i = 0; i < widths.length; ++i) {
			lines[i] = filled[widths.length - 1] - filled[widths.length - 1 - i];
		}
		return lines;
	}

	/**
	 * How tall a path may be: half of what there is, less where the list
	 * under it and the bar would then keep less than reserve, and never
	 * less than one line. Beyond it the path scrolls.
	 */
	static int maxHeight(int available, int reserve, int line) {
		return Math.max(line, Math.min(available / 2, available - reserve));
	}

	/**
	 * How much a part on line of last+1 lines is made taller above and
	 * below: the first line takes edge above, the last below, so that
	 * the room of the header's padding is part of their tap targets.
	 */
	static int[] edges(int line, int last, int edge) {
		return new int[]{line == 0 ? edge : 0, line == last ? edge : 0};
	}

	/**
	 * Whether the path may stay above the field while a file is searched
	 * for: it, the line under the list's first row, and the bar with the
	 * field have to fit in what is left of the height, the keyboard
	 * taken off. If not, the path gives way; the line "In ... and its
	 * folders" says where is searched.
	 */
	static boolean pathFits(int available, int header, int row, int bar) {
		return header + row + bar <= available;
	}
}
