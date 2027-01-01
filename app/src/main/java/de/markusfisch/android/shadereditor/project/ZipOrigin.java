package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * What a ZIP says it was made from, in a hidden file in the folder of its
 * shader (FILES 5.1c): its own id, and those of the ZIPs its text descends
 * from, the newest first. They are random and say nothing of anybody. A line
 * before them is of what the ZIP held: one somebody changed by hand has the
 * file still, but is not the ZIP of that id, only made from it.
 *
 * @param top    the folder the file is in, with its slash, or ""
 * @param digest as {@link #digest} of what it held
 */
record ZipOrigin(String top, String digest, List<String> ids) {
	static final String FILE = ".shadereditor-from";
	/** The id of one changed by hand, which nobody can name. */
	static final String CHANGED = "";

	// Of a longer list those in the middle go: the base is then older.
	private static final int MOST = 16;
	private static final Pattern ID = Pattern.compile("[0-9a-f]{32}");

	/** The one of the file name of a ZIP, or null where it is none. */
	static ZipOrigin of(String name, byte[] text) {
		String top = name.substring(0, name.length() - FILE.length());
		List<String> ids = new ArrayList<>();
		String digest = null;
		for (String line : new String(text, StandardCharsets.UTF_8)
				.split("\\s+")) {
			if (line.startsWith("sha256:")) {
				digest = line;
			} else if (ids.size() < MOST && ID.matcher(line).matches()) {
				ids.add(line);
			}
		}
		return ids.isEmpty() ? null : new ZipOrigin(top, digest, ids);
	}

	static boolean isFile(String name) {
		// Not in a hidden folder.
		return ("/" + name).indexOf("/.") == name.length() - FILE.length() &&
				name.endsWith(FILE);
	}

	/** The ids of the ZIP that says this and holds files. */
	List<String> of(Map<String, String> files) {
		if (digest(files).equals(digest)) {
			return ids;
		}
		List<String> changed = new ArrayList<>(ids);
		changed.add(0, CHANGED);
		return changed;
	}

	/** The text of the file of a ZIP with these ids that holds files. */
	static byte[] text(List<String> ids, Map<String, String> files) {
		return ("The ZIPs this one was made from, for ShaderEditor:\n" +
				digest(files) + "\n" + String.join("\n", ids) + "\n")
				.getBytes(StandardCharsets.UTF_8);
	}

	/** A new id, then those of records, the newest record first. */
	static List<String> next(List<ZipRecord> records) {
		Set<String> all = new LinkedHashSet<>();
		all.add(UUID.randomUUID().toString().replace("-", ""));
		for (ZipRecord record : records) {
			all.addAll(record.ids());
			if (!record.ids().isEmpty()) {
				// That all others come from stays the last.
				String first = record.ids().get(record.ids().size() - 1);
				all.remove(first);
				all.add(first);
			}
		}
		all.remove(CHANGED);
		List<String> ids = new ArrayList<>(all);
		if (ids.size() > MOST) {
			ids.subList(MOST - 1, ids.size() - 1).clear();
		}
		return ids;
	}

	private static String digest(Map<String, String> files) {
		return ProjectFiles.revision(new TreeMap<>(files).toString()
				.getBytes(StandardCharsets.UTF_8));
	}

	/** The deepest folder both are in, with its slash, or "". */
	static String common(String path, String other) {
		int same = 0;
		while (same < path.length() && same < other.length() &&
				path.charAt(same) == other.charAt(same)) {
			++same;
		}
		return path.substring(0, path.lastIndexOf('/', same - 1) + 1);
	}
}
