package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * How the folders of the levels shown say what they hold. What is known
 * later never moves what stands there: a folder not read yet is a tile
 * with nothing in its frame, and a folder stays the tile or the row it
 * was first until {@link #settle()}.
 */
public final class Holdings {
	/** The most pictures a folder shows. */
	static final int MOST = 4;

	/** Reads the picture kept for the file at path, or null. */
	public interface Pictures {
		byte[] of(String path);
	}

	/**
	 * What a folder holds: how many shaders, or how many files where it
	 * is one shader or has none; the rows of the files whose pictures it
	 * shows; and the names said of it.
	 */
	public record Held(int shaders, int files, boolean one,
			List<Row> pictures, List<String> names) {
	}

	private final Map<String, Held> held = new HashMap<>();
	private final Map<String, Boolean> tiles = new HashMap<>();

	/**
	 * What folder holds, with the pictures of the shaders changed last, or
	 * of the one it is and its first parts, of those that have one. Off
	 * the main thread.
	 */
	public static Held hold(Contents.Folder folder, Pictures pictures) {
		List<Row> shown = new ArrayList<>();
		List<String> names = new ArrayList<>();
		Contents.Entry main = folder.main;
		byte[] large = main != null ? pictures.of(main.path()) : null;
		if (large != null) {
			shown.add(picture(main, large));
		}
		// One shader that never ran shows nothing of its parts.
		if (main == null || large != null) {
			for (Contents.Entry entry : folder.entries) {
				byte[] png = entry.image() ? null : pictures.of(entry.path());
				if (png != null || entry.image()) {
					shown.add(picture(entry, png));
					names.add(entry.name());
				}
				if (shown.size() == MOST) {
					break;
				}
			}
		}
		if (names.isEmpty()) {
			for (Contents.Entry entry : folder.entries.subList(0,
					Math.min(MOST, folder.entries.size()))) {
				names.add(entry.name());
			}
		}
		return new Held(main != null ? 0 : folder.entries.size(),
				folder.files, main != null, shown, names);
	}

	/** Takes what folders hold, by their paths. */
	public void put(Map<String, Held> read) {
		held.putAll(read);
	}

	/** The pictures of shaders shown, by the paths of their files. */
	public Map<String, byte[]> pictures() {
		Map<String, byte[]> pictures = new HashMap<>();
		for (Held folder : held.values()) {
			for (Row row : folder.pictures()) {
				if (row.picture().png() != null) {
					pictures.put(row.key(), row.picture().png());
				}
			}
		}
		return pictures;
	}

	/** Nobody sees them now: each may stand anew. */
	public void settle() {
		tiles.clear();
	}

	/**
	 * The row of a folder, saying what it holds.
	 *
	 * @param main the picture of its main.frag, or null: it is known
	 *             before what else is there
	 * @param part whether it lies in a folder that is one shader, where
	 *             folders hold parts and have no picture as a rule
	 */
	Row row(Row row, byte[] main, boolean part, FolderListing.Words words) {
		Held in = held.get(row.key());
		List<Row> pictures = in != null
				? in.pictures()
				: main != null
				? List.of(picture(new Contents.Entry(row.key() + "/" +
						ProjectManifest.MAIN, false, 0), main))
				: List.of();
		Boolean stands = tiles.get(row.key());
		if (stands == null) {
			stands = in == null ? main != null || !part : !pictures.isEmpty();
			tiles.put(row.key(), stands);
		}
		// Its line has its place before it is known.
		String count = in == null
				? ""
				: in.shaders() > 0
				? words.holdsShaders(in.shaders())
				: in.files() > 0
				? words.holdsFiles(in.files())
				: words.holdsNothing();
		return new Row(row.key(), row.kind(), row.picture().with(
				count, new Row.Inside(stands, in != null, in != null
						? in.one()
						: main != null, pictures)), row.name(),
				in == null || in.names().isEmpty()
						? count
						: count + " \u00b7 " + String.join(", ", in.names()),
				row.changed(), row.enters(), row.marks(), row.actions());
	}

	private static Row picture(Contents.Entry entry, byte[] png) {
		Row.Kind kind = entry.image() ? Row.Kind.IMAGE : Row.Kind.TEXT;
		return new Row(entry.path(), kind, Face.of(kind, entry.name(), png),
				entry.name(), null, entry.changed(), null,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}
}
