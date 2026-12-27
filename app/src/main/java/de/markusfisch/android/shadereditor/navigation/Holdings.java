package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.Shot;

/**
 * How the folders of the levels shown say what they hold. What is known
 * later never moves what stands there: a folder not read yet is a tile
 * with nothing in its frame, and every folder is one, whatever it holds.
 */
public final class Holdings {
	/** The most pictures a folder shows. */
	static final int MOST = 4;

	/** Reads the picture kept for the file at path, or null. */
	public interface Pictures {
		Shot of(String path);
	}

	/**
	 * What a folder holds: how many shaders, or how many files where it
	 * is one shader or has none; the path of its main shader, if it is
	 * one, else null; whether it should have one and has not; the rows of
	 * the files whose pictures it shows, only that one's where it is one;
	 * the names said of it; and whether it is a library.
	 */
	public record Held(int shaders, int files, String main,
			boolean lacksMain, List<Row> pictures, List<String> names,
			boolean library) {
	}

	private final Map<String, Held> held = new HashMap<>();
	// The main shaders of folders listed or tapped, null for none.
	final Map<String, String> mains = new HashMap<>();
	// My shaders by when they were changed: the reading that stands, and
	// the last one, which stands from the next settle. And the pictures
	// kept of the first of them, and how many of them are shown.
	private Latest latest;
	private Latest later;
	private Map<String, Shot> shots = new HashMap<>();
	private int shown = Latest.PAGE;
	// What the person opened, the last one first.
	private List<LastOpened> opened = List.of();
	// The folders of those shaders where files can be changed, and moved.
	private final Set<String> writes = new HashSet<>();
	private final Set<String> moves = new HashSet<>();

	/**
	 * What folder holds, with the pictures of the shaders changed last, of
	 * those that have one, or of the one it is. Off the main thread.
	 */
	public static Held hold(Contents.Folder folder, Pictures pictures) {
		List<Row> shown = new ArrayList<>();
		List<String> names = new ArrayList<>();
		Contents.Entry main = folder.main;
		Shot large = main != null ? pictures.of(main.path()) : null;
		if (large != null) {
			shown.add(picture(main, large));
		}
		if (main == null) {
			for (Contents.Entry entry : folder.entries) {
				Shot shot = pictures.of(entry.path());
				if (shot != null) {
					shown.add(picture(entry, shot));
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
				folder.files, main != null ? main.path() : null,
				folder.lacksMain(), shown, names, folder.library);
	}

	/** Takes what folders hold, by their paths. */
	public void put(Map<String, Held> read) {
		held.putAll(read);
	}

	/** The main shader of the folder at path as it was listed, or null. */
	public String main(String path) {
		return mains.get(path);
	}

	/** Those of all folders that have one and were listed, by path. */
	public Map<String, String> mains() {
		Map<String, String> known = new HashMap<>(mains);
		known.values().removeAll(Collections.singleton(null));
		return known;
	}

	/** Takes main, the main shader of the folder at path, or null. */
	public void putMain(String path, String main) {
		mains.put(path, main);
	}

	/**
	 * Takes the last reading of all shaders with the pictures read for
	 * the first of them. It stands once nobody sees what stood before,
	 * or at once where follow says that this app did what it shows: what
	 * one does oneself is no surprise.
	 */
	public void put(Latest read, Map<String, Shot> pictures,
			boolean follow) {
		later = read;
		shots = pictures;
		if (follow) {
			latest = read;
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

	/** Takes what the person opened, the last one first. */
	public void setOpened(List<LastOpened> opened) {
		this.opened = opened;
	}

	public List<LastOpened> opened() {
		return opened;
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

	/**
	 * How many shaders are mine, by the last reading: a number moves
	 * nothing, and the list beside it has them already. Zero until read.
	 */
	int count() {
		return later != null ? later.all().size() : 0;
	}

	/** What pictures are to be read for: what stands, else what is read. */
	public Latest wanted(Latest read) {
		return latest != null ? latest : read;
	}

	/** How many of all shaders are shown with their pictures. */
	public int shown() {
		return shown;
	}

	/** Shows as many as before the end of the process. */
	public void showAtLeast(int before) {
		shown = Math.max(shown, before);
	}

	/** Shows one page more of all shaders. */
	public void more() {
		shown += Latest.PAGE;
	}

	/** The pictures of shaders shown, by the paths of their files. */
	public Map<String, Shot> pictures() {
		Map<String, Shot> pictures = new HashMap<>(shots);
		for (Held folder : held.values()) {
			for (Row row : folder.pictures()) {
				if (row.picture().shot() != null) {
					pictures.put(row.key(), row.picture().shot());
				}
			}
		}
		return pictures;
	}

	/** Nobody sees them now: each may stand anew. */
	public void settle() {
		latest = null;
	}

	/**
	 * The row of a folder, saying what it holds. One that is one shader
	 * has the face of that; until it is read, any is a folder.
	 *
	 * @param picture that of its main.frag, or null: it is known before
	 *                what else is there
	 */
	Row row(Row row, Shot picture, FolderListing.Words words) {
		Held in = held.get(row.key());
		String main = in != null ? in.main() : mains.get(row.key());
		// Its line has its place before it is known.
		boolean library = in != null && in.library();
		String count = in == null
				? ""
				: library
				? words.library()
				: in.lacksMain()
				? words.noMainShader()
				: in.shaders() > 0
				? words.holdsShaders(in.shaders())
				: in.files() > 0
				? words.holdsFiles(in.files())
				: words.holdsNothing();
		Row.Picture face = main != null
				? Face.of(Row.Kind.TEXT, main, in == null
						? picture
						: in.pictures().isEmpty()
						? null
						: in.pictures().get(0).picture().shot())
				: Face.of(row.kind(), row.name(), in == null ? picture : null);
		if (library) {
			face = face.ofLibrary();
		}
		return row.with(face.with(count, new Row.Inside(true, in != null,
				main, in == null || main != null
						? List.of()
						: in.pictures())),
				in == null || in.names().isEmpty()
						? count
						: count + " \u00b7 " + String.join(", ", in.names()));
	}

	private static Row picture(Contents.Entry entry, Shot shot) {
		Row.Kind kind = entry.image() ? Row.Kind.IMAGE : Row.Kind.TEXT;
		return new Row(entry.path(), kind, Face.of(kind, entry.name(), shot),
				entry.name(), null, entry.changed(), null,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}
}
