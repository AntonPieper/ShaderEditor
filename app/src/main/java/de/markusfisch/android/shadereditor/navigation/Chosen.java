package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Arrays;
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
	 * What holds the place of an entry, the outermost first and the place
	 * itself last; nothing for an entry without a place.
	 */
	public interface Places {
		List<String> of(Entry entry);
	}

	/**
	 * Where the thing at path of key lies, as far as it takes to tell it
	 * from the others of shown that are called as it is; null if none is,
	 * or it has no place. path may be that of the file a folder runs, and
	 * said is what the person is told it is called.
	 */
	public static String where(List<Entry> shown, String key, String path,
			String said, Places places) {
		// Listed more than once, it may be called by its file in one list
		// and by its folder in another.
		List<Entry> listed = new ArrayList<>();
		boolean file = false;
		for (Entry entry : shown) {
			if (entry.key.equals(key) && entry.path.equals(path)) {
				listed.add(entry);
			}
		}
		if (listed.isEmpty()) {
			file = true;
			for (Entry entry : shown) {
				if (entry.key.equals(key) && path.equals(entry.runs)) {
					listed.add(entry);
				}
			}
		}
		if (listed.isEmpty()) {
			return null;
		}
		Entry one = listed.get(0);
		List<String> names = new ArrayList<>();
		for (Entry entry : listed) {
			names.add(entry.name);
			if (isCalled(said, entry)) {
				one = entry;
			}
		}
		names.add(said);
		// Asked about a file, the others are told apart by theirs.
		file |= !one.folder;
		// A place called as what it holds itself would tell nothing.
		String needless = isCalled(said, one) ? one.name : null;
		List<String> mine = holders(one, file, places, needless);
		if (mine.isEmpty()) {
			return null;
		}
		List<List<String>> others = new ArrayList<>();
		for (Entry other : shown) {
			// The row of a place is what lies right in it, listed again.
			boolean itself = other.isPlace() && other.key.equals(key) &&
					!one.folder && path.indexOf('/') < 0;
			if (names.contains(other.name) && !itself &&
					!id(other).equals(id(one))) {
				others.add(holders(other, file, places, needless));
			}
		}
		if (others.isEmpty()) {
			return null;
		}
		int count = 1;
		while (count < mine.size() && sameEnd(mine, others, count)) {
			++count;
		}
		return String.join("/", end(mine, count));
	}

	// Whether said is entry's name, alone or with its file in brackets.
	private static boolean isCalled(String said, Entry entry) {
		return said.equals(entry.name) || said.equals(Finding.both(entry.name,
				entry.path.substring(entry.path.lastIndexOf('/') + 1)));
	}

	// The place of entry and the folders down to the one it lies in; of
	// the file it runs where that is what is asked about.
	private static List<String> holders(Entry entry, boolean file,
			Places places, String needless) {
		List<String> holders = new ArrayList<>(places.of(entry));
		if (!holders.isEmpty()) {
			int last = holders.size() - 1;
			if (last > 0 && (!entry.folder || entry.isPlace()) &&
					entry.path.indexOf('/') < 0 &&
					holders.get(last).equals(needless)) {
				holders.remove(last);
			}
			String[] parts = (file && entry.runs != null ? entry.runs
					: entry.path).split("/");
			holders.addAll(Arrays.asList(parts).subList(0, parts.length - 1));
		}
		return holders;
	}

	private static List<String> end(List<String> holders, int count) {
		return holders.subList(Math.max(0, holders.size() - count),
				holders.size());
	}

	private static boolean sameEnd(List<String> mine,
			List<List<String>> others, int count) {
		for (List<String> other : others) {
			if (end(other, count).equals(end(mine, count))) {
				return true;
			}
		}
		return false;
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
