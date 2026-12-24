package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * How the folders of the levels shown say what they hold, and when each
 * was changed. What is known later never moves what stands there: a
 * folder not read yet is a tile with nothing in its frame, and it keeps
 * the time it was first ordered by until {@link #settle()}.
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
	 * shows; the names said of it; whether it is a library; and when the
	 * newest file in it was changed, or 0.
	 */
	public record Held(int shaders, int files, boolean one,
			List<Row> pictures, List<String> names, boolean library,
			long changed) {
	}

	private final Map<String, Held> held = new HashMap<>();
	// When each folder and file listed was changed, as it stands.
	private final Map<String, Long> times = new HashMap<>();
	// My shaders by when they were changed: the reading that stands, and
	// the last one, which stands from the next settle. And the pictures
	// kept of the first of them, and how many of them are shown.
	private Latest latest;
	private Latest later;
	private Map<String, byte[]> shots = new HashMap<>();
	private int shown = Latest.PAGE;
	// The folders of those shaders where files can be changed, and moved.
	private final Set<String> writes = new HashSet<>();
	private final Set<String> moves = new HashSet<>();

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
				folder.files, main != null, shown, names,
				folder.library, folder.changed);
	}

	/** Takes what folders hold, by their paths. */
	public void put(Map<String, Held> read) {
		held.putAll(read);
	}

	/**
	 * Takes the last reading of all shaders with the pictures read for
	 * the first of them. It stands once nobody sees what stood before,
	 * or at once where follow says that this app did what it shows: what
	 * one does oneself is no surprise.
	 */
	public void put(Latest read, Map<String, byte[]> pictures,
			boolean follow) {
		later = read;
		shots = pictures;
		if (follow) {
			latest = read;
			times.clear();
		}
	}

	/** Takes the folders where files can be changed and where moved. */
	public void putChanges(Set<String> write,
			Set<String> move) {
		writes.addAll(write);
		moves.addAll(move);
	}

	/** Whether the files of the folder at path can be changed. */
	boolean writes(String path) {
		return writes.contains(path);
	}

	/** Whether they can be moved. */
	boolean moves(String path) {
		return moves.contains(path);
	}

	/** The level of all shaders was left: it begins at its first page. */
	public void collapse() {
		shown = Latest.PAGE;
	}

	/** What stands: the first reading since {@link #settle()}, or null. */
	public Latest latest() {
		if (latest == null) {
			latest = later;
		}
		return latest;
	}

	/** What pictures are to be read for: what stands, else what is read. */
	public Latest wanted(Latest read) {
		return latest != null ? latest : read;
	}

	/** How many of all shaders are shown with their pictures. */
	public int shown() {
		return shown;
	}

	/** Shows one page more of all shaders. */
	public void more() {
		shown += Latest.PAGE;
	}

	/** The pictures of shaders shown, by the paths of their files. */
	public Map<String, byte[]> pictures() {
		Map<String, byte[]> pictures = new HashMap<>(shots);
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
		times.clear();
		latest = null;
	}

	/**
	 * When the folder at path was changed: as the newest file in it, or
	 * when the folder itself was where that is not known. A file stands
	 * by its own time.
	 */
	long changed(String path, long itself) {
		Long stands = times.get(path);
		if (stands == null) {
			Held in = held.get(path);
			stands = in != null && in.changed() > 0 ? in.changed() : itself;
			times.put(path, stands);
		}
		return stands;
	}

	/**
	 * The reading of the folder at path with what is in it as new as it
	 * stands: what is read or saved later moves nothing in view.
	 */
	public Reading stand(String path, Reading reading) {
		Map<String, Long> stands = new HashMap<>();
		for (Reading.Entry entry : reading.entries()) {
			stands.put(entry.name(), changed(path == null ? entry.name()
					: path + "/" + entry.name(), entry.modified()));
		}
		return reading.with(stands);
	}

	/**
	 * The row of a folder, saying what it holds.
	 *
	 * @param main the picture of its main.frag, or null: it is known
	 *             before what else is there
	 */
	Row row(Row row, byte[] main, FolderListing.Words words) {
		Held in = held.get(row.key());
		List<Row> pictures = in != null
				? in.pictures()
				: main != null
				? List.of(picture(new Contents.Entry(row.key() + "/" +
						ProjectManifest.MAIN, false, 0), main))
				: List.of();
		// Its line has its place before it is known.
		boolean library = in != null && in.library();
		String count = in == null
				? ""
				: library
				? words.library()
				: in.shaders() > 0
				? words.holdsShaders(in.shaders())
				: in.files() > 0
				? words.holdsFiles(in.files())
				: words.holdsNothing();
		Row.Picture face = library
				? row.picture().ofLibrary()
				: row.picture();
		return new Row(row.key(), row.kind(), face.with(
				count, new Row.Inside(true, in != null, in != null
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
