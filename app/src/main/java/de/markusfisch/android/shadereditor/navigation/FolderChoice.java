package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * What a level lists while a folder is chosen to create in or to move a
 * file to, instead of a file to open: the same rows, of which only
 * folders go in. Files, and folders nothing can be created in, are there
 * to be recognised: they are dimmed and do nothing, and what the README
 * says is left out, and so is Explore, which holds no folder of one's
 * own. A folder that was lost is dimmed too and goes in,
 * where it can be chosen again.
 */
public final class FolderChoice {
	/** Finds what was opened from elsewhere by its key, else null. */
	public interface Places {
		Recent find(String key);
	}

	/** The files and folders at paths of the project key, to be moved. */
	public record Moving(String key, List<ProjectPath> paths) {
		// They stay in their project, and no folder goes into itself.
		private boolean goesTo(Level to) {
			if (!key.equals(to.key())) {
				return false;
			}
			for (ProjectPath path : paths) {
				if (to.path() != null && Moves.within(to.path(),
						path.toString())) {
					return false;
				}
			}
			return true;
		}

		private boolean allIn(Level level) {
			String at = level.path() != null ? level.path() : "";
			for (ProjectPath path : paths) {
				if (!path.getFolder().equals(at)) {
					return false;
				}
			}
			return true;
		}
	}

	/** Whether the folder shown can be chosen. */
	public enum Use {
		OFFERED,
		/** Not read, as its notice says. */
		UNKNOWN,
		/** Nothing can be created in it. */
		REFUSED,
		/** What moves is in it, or it is no place for that to go to. */
		NOT_HERE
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
	 * @param moving    what moves, or null when something is created
	 * @param stays     what stands under main.frag while a library is
	 *                  chosen, its files shown plain, else null
	 */
	public static List<Item> items(Listing listing, Level level,
			Places places, String elsewhere, Moving moving, String stays) {
		List<Item> items = new ArrayList<>();
		for (Item item : Item.of(listing, level, null, null, Set.of())) {
			// Nothing can be moved into Explore, nor made there.
			if (item.tap() == Tap.READ_README ||
					item.tap() == Tap.COMPARE || item.tap() == Tap.UPDATE ||
					item.tap() == Tap.GO_ON || item.tap() == Tap.MERGE_ON ||
					item.row() != null && Explore.isLine(item.row())) {
				continue;
			}
			if (item.row() == null) {
				dropHeading(items);
			}
			items.add(item.row() == null || item.row().kind() == Row.Kind.MORE
					? item
					: choosing(item, listing.readOnly(), places, moving,
							stays));
		}
		dropHeading(items);
		if (elsewhere != null) {
			items.add(new Item(null, new Row(ELSEWHERE, Row.Kind.FOLDER,
					Row.Picture.of(Row.Picture.Icon.ELSEWHERE), elsewhere,
					null, 0, null, EnumSet.noneOf(Row.Mark.class),
					EnumSet.noneOf(Row.Action.class)), false,
					EnumSet.noneOf(Row.Mark.class), Tap.ELSEWHERE));
		}
		return items;
	}

	// The heading at the end, under which nothing was left.
	private static void dropHeading(List<Item> items) {
		int last = items.size() - 1;
		if (last >= 0 && items.get(last).row() == null) {
			items.remove(last);
		}
	}

	// readOnly: nothing of the folder listed can be changed.
	private static Item choosing(Item item, boolean readOnly,
			Places places, Moving moving, String stays) {
		Row row = item.row();
		Level into = row.enters();
		Recent place = into != null && into.path() == null
				? places.find(into.key())
				: null;
		boolean goes = into != null && !readOnly &&
				!row.marks().contains(Row.Mark.READ_ONLY) &&
				(place == null || !place.file()) &&
				(moving == null || moving.goesTo(into));
		boolean comes = stays != null && row.kind() != Row.Kind.FOLDER;
		return new Item(null, new Row(row.key(), row.kind(),
				comes || goes && (place == null || !place.lost())
						? row.picture()
						: row.picture().dimmed(), row.name(),
				comes && row.name().equals(ProjectManifest.MAIN.toString())
						? stays : row.detail(),
				row.changed(), goes ? into : null, row.marks(),
				EnumSet.noneOf(Row.Action.class)), false, item.marks(),
				goes ? Tap.ENTER : Tap.NOTHING);
	}

	/**
	 * What stands under the rows for notice: nothing is made or removed
	 * here, only read or, unless a file moves, chosen again.
	 */
	public static Notice notice(Notice notice, Moving moving,
			List<Item> items) {
		if (notice == null) {
			return null;
		}
		// That there is no shader is said to who browses the library; here
		// it is only true of a folder that lists nothing at all.
		if (notice.kind() == Notice.Kind.NO_SHADERS) {
			for (Item item : items) {
				if (item.row() != null && item.tap() != Tap.ELSEWHERE) {
					return null;
				}
			}
			notice = new Notice(Notice.Kind.EMPTY, notice.reason());
		}
		List<Notice.Action> actions = new ArrayList<>(notice.actions());
		actions.retainAll(EnumSet.of(Notice.Action.STOP,
				Notice.Action.TRY_AGAIN, Notice.Action.CHOOSE_AGAIN));
		if (moving != null) {
			actions.remove(Notice.Action.CHOOSE_AGAIN);
		}
		return new Notice(notice.kind(), notice.reason(), actions);
	}

	/**
	 * Whether the folder of level, with notice, can be chosen.
	 *
	 * @param creates whether files can be created in it, as far as it
	 *                was read
	 * @param moving  as for {@link #items}
	 */
	public static Use use(Notice notice, boolean creates, Level level,
			Moving moving) {
		if (moving != null &&
				(!moving.goesTo(level) || moving.allIn(level))) {
			return Use.NOT_HERE;
		}
		return notice != null && notice.kind() != Notice.Kind.EMPTY &&
				notice.kind() != Notice.Kind.NO_SHADERS
				? Use.UNKNOWN
				: creates ? Use.OFFERED : Use.REFUSED;
	}
}
