package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The shaders, folders and files marked in the list of all shaders, in the
 * order they were, wherever they are listed: one marked in Last opened is
 * marked in its folder too.
 */
public final class Chosen {
	/**
	 * One of them: the folder opened before it lies in, by its key, and its
	 * path there, "" for all of that folder or file; one of somebody else
	 * is in {@link Others#PLACE}, by what the site calls it.
	 *
	 * @param name   what it is called in the list
	 * @param folder whether it is a folder
	 * @param runs   the shader a tap on it opens, or null
	 * @param kept   whether it is one of somebody else on the phone
	 */
	public record Entry(String key, String path, String name,
			boolean folder, String runs, boolean kept) {
		/** Whether it is a shader of somebody else. */
		public boolean isOther() {
			return Others.PLACE.equals(key);
		}

		/** Whether it is all of what was opened from elsewhere. */
		public boolean isPlace() {
			return path.isEmpty();
		}

		/** The path of what lies in an opened folder. */
		public ProjectPath at() {
			return ProjectPath.of(path);
		}
	}

	private final Map<String, Entry> entries = new LinkedHashMap<>();

	/**
	 * What row, listed at place, stands for, or null for a line that is
	 * nothing one can do something with. examples says that its place is
	 * the app's own, of which only the shaders are.
	 */
	public static Entry of(Row row, Item.Place place, boolean examples) {
		if (row.kind() == Row.Kind.MORE || row.key().isEmpty() ||
				Explore.isLine(row)) {
			return null;
		}
		if (row.actions().contains(Row.Action.REMOVE)) {
			return new Entry(row.key(), "", row.name(),
					row.actions().contains(Row.Action.SHARE), null, false);
		}
		String key = place.level().key();
		String path = place.key();
		if (Others.PLACE.equals(key)) {
			return !row.actions().contains(Row.Action.ABOUT) ? null
					: new Entry(key, path, row.name(), false, path,
							row.marks().contains(Row.Mark.KEPT));
		}
		if (key == null || !ProjectPath.parse(path).isSuccess()) {
			return null;
		}
		boolean folder = row.kind() == Row.Kind.FOLDER;
		if (examples) {
			String runs = folder ? below(path, row) : path;
			return runs == null || Others.example(runs) == null ? null
					: new Entry(key, runs, row.name(), false, runs, false);
		} else if (folder) {
			return new Entry(key, path, row.name(), true, below(path, row),
					false);
		}
		return of(key, path, row.name(), row.group() == Row.Group.SHADER);
	}

	/**
	 * What the shader at path of key, opened before, stands for: site is
	 * what Community calls it, or null; examples is as above.
	 */
	public static Entry seen(String key, String path, String name,
			String site, boolean examples) {
		return site != null ? new Entry(Others.PLACE, site, name, false,
				site, true)
				: examples ? new Entry(key, path, name, false, path, false)
				: of(key, path, name, true);
	}

	/**
	 * What the file at path of key stands for where it is called name: a
	 * main shader called as its folder is means all of that, also while
	 * what the folder holds is not known.
	 */
	private static Entry of(String key, String path, String name,
			boolean runs) {
		String folder = Kept.of(key).folder(path);
		if (folder != null && !("/" + path).endsWith("/" + name)) {
			return new Entry(key, folder, name, true, path, false);
		}
		return new Entry(key, path, name, false, runs ? path : null, false);
	}

	// A folder found by a search is listed with a longer key than its path.
	private static String below(String path, Row row) {
		return row.main() == null ? null
				: path + row.main().substring(row.key().length());
	}

	/**
	 * Whether shown has another called as the one at path of key is, which
	 * a question about it has to tell apart.
	 */
	public static boolean twin(List<Entry> shown, String key, String path) {
		for (Entry one : shown) {
			if (one.key.equals(key) && one.path.equals(path)) {
				for (Entry other : shown) {
					if (other.name.equals(one.name) &&
							!id(other).equals(id(one))) {
						return true;
					}
				}
				return false;
			}
		}
		return false;
	}

	/** The folder path lies in, by its name; place where that is all. */
	public static String holder(String path, String place) {
		int slash = path.lastIndexOf('/');
		return slash < 0 ? place
				: path.substring(path.lastIndexOf('/', slash - 1) + 1, slash);
	}

	private static String id(Entry entry) {
		return entry.key + "\n" + entry.path;
	}

	public boolean has(Entry entry) {
		return entries.containsKey(id(entry));
	}

	/** Mark entry, or no longer. */
	public void toggle(Entry entry) {
		if (entries.remove(id(entry)) == null) {
			entries.put(id(entry), entry);
		}
	}

	/** Those at paths of key are gone. */
	public void drop(String key, Collection<String> paths) {
		for (String path : paths) {
			entries.remove(key + "\n" + path);
		}
	}

	public void clear() {
		entries.clear();
	}

	public int size() {
		return entries.size();
	}

	public List<Entry> all() {
		return new ArrayList<>(entries.values());
	}

	/** The only one, or null. */
	public Entry one() {
		return entries.size() == 1 ? entries.values().iterator().next()
				: null;
	}

	/** The opened folder all of them lie in, or null. */
	public String key() {
		String key = null;
		for (Entry entry : entries.values()) {
			if (entry.isOther() || entry.isPlace() ||
					key != null && !key.equals(entry.key)) {
				return null;
			}
			key = entry.key;
		}
		return key;
	}

	/**
	 * Their paths, all in one opened folder: what lies in a folder that is
	 * marked goes with that.
	 */
	public List<ProjectPath> paths() {
		List<ProjectPath> folders = new ArrayList<>();
		for (Entry entry : entries.values()) {
			if (entry.folder) {
				folders.add(entry.at());
			}
		}
		List<ProjectPath> paths = new ArrayList<>();
		for (Entry entry : entries.values()) {
			String in = entry.at().getFolder();
			if (in.isEmpty() || !Moves.within(ProjectPath.of(in), folders)) {
				paths.add(entry.at());
			}
		}
		return paths;
	}
}
