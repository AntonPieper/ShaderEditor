package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * What a level lists while a folder is chosen to create in, instead of
 * a file to open: the same rows, of which only folders go in. Files,
 * and folders nothing can be created in, are there to be recognised:
 * they are dimmed and do nothing, and what the README says is left
 * out. A folder that was lost is dimmed too and goes in, where it can
 * be chosen again.
 */
public final class FolderChoice {
	/** Finds what was opened from elsewhere by its key, else null. */
	public interface Places {
		Recent find(String key);
	}

	/** Whether the folder shown can be chosen. */
	public enum Use {
		OFFERED,
		/** Not read, as its notice says. */
		UNKNOWN,
		/** Nothing can be created in it. */
		REFUSED
	}

	// No file name holds the character it starts with.
	private static final String ELSEWHERE = "\u0000elsewhere";

	private FolderChoice() {
	}

	/**
	 * The lines of listing, what level lists.
	 *
	 * @param elsewhere the name of the last row, which chooses a folder
	 *                  the app was not granted yet, or null for none
	 */
	public static List<Item> items(Listing listing, Level level,
			Places places, String elsewhere) {
		List<Item> items = new ArrayList<>();
		for (Item item : Item.of(listing, level, null, null, Set.of())) {
			if (item.tap() == Tap.READ_README) {
				continue;
			}
			items.add(item.row() == null || item.row().kind() == Row.Kind.MORE
					? item
					: choosing(item, listing.readOnly(), places));
		}
		if (elsewhere != null) {
			items.add(new Item(null, new Row(ELSEWHERE, Row.Kind.FOLDER,
					Row.Picture.of(Row.Picture.Icon.ELSEWHERE), elsewhere,
					null, 0, null, EnumSet.noneOf(Row.Mark.class),
					EnumSet.noneOf(Row.Action.class)), false,
					EnumSet.noneOf(Row.Mark.class), Tap.ELSEWHERE));
		}
		return items;
	}

	// readOnly: nothing of the folder listed can be changed.
	private static Item choosing(Item item, boolean readOnly,
			Places places) {
		Row row = item.row();
		Level into = row.enters();
		Recent place = into != null && into.path() == null
				? places.find(into.key())
				: null;
		boolean goes = into != null && !readOnly &&
				!row.marks().contains(Row.Mark.READ_ONLY) &&
				(place == null || !place.file());
		return new Item(null, new Row(row.key(), row.kind(),
				goes && (place == null || !place.lost())
						? row.picture()
						: row.picture().dimmed(), row.name(), row.detail(),
				row.changed(), goes ? into : null, row.marks(),
				EnumSet.noneOf(Row.Action.class)), false, item.marks(),
				goes ? Tap.ENTER : Tap.NOTHING);
	}

	/**
	 * What stands under the rows for notice: nothing is made or removed
	 * here, only read or chosen again.
	 */
	public static Notice notice(Notice notice) {
		if (notice == null) {
			return null;
		}
		List<Notice.Action> actions = new ArrayList<>(notice.actions());
		actions.retainAll(EnumSet.of(Notice.Action.STOP,
				Notice.Action.TRY_AGAIN, Notice.Action.CHOOSE_AGAIN));
		return new Notice(notice.kind(), notice.reason(), actions);
	}

	/**
	 * Whether the folder with notice can be chosen.
	 *
	 * @param creates whether files can be created in it, as far as it
	 *                was read
	 */
	public static Use use(Notice notice, boolean creates) {
		return notice != null && notice.kind() != Notice.Kind.EMPTY &&
				notice.kind() != Notice.Kind.NO_SHADERS
				? Use.UNKNOWN
				: creates ? Use.OFFERED : Use.REFUSED;
	}
}
