package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;

/**
 * What a search below a folder has collected, and what of it a query
 * finds: every file and folder whose path from that folder holds the
 * query, ignoring case. Nothing is read here but the pictures of the
 * rows shown. Used by one thread at a time.
 */
public final class Finding {
	/**
	 * What the results say, in the user's language; shownOf is like
	 * "%1$d of %2$d".
	 */
	public record Words(String files, String folders, String more,
			String shownOf) {
	}

	/** Reads the picture of a file, or of what a folder shows, or null. */
	public interface Pictures {
		byte[] of(OpenProject.Item item);
	}

	/**
	 * A folder that is searched: the folder at in, null for the root, of
	 * the folder opened before with id; what the rows' keys start with
	 * before the path from that root, as the keys of
	 * {@link Item.Place#of} do, and what their paths start with before
	 * the path from in; and what is known of its files, by their paths
	 * from the root.
	 */
	public record Root(String id, String in, String key, String path,
			Set<String> unsaved, Set<String> outside, Set<String> passes,
			String wallpaper, Pictures pictures) {
	}

	/**
	 * What query finds: how much, the first rows of it in sections, and
	 * the row of the only file or folder whose path is the query, or
	 * null.
	 */
	public record Result(String query, int count,
			List<Listing.Section> sections, Row exact) {
	}

	// An entry of root, or the row that leads into another root.
	private record Found(Root root, OpenProject.Item item, Row mount,
			String path) {
		boolean folder() {
			return mount != null || item.folder();
		}
	}

	private record Match(Found found, boolean inName, int depth) {
	}

	private final Words words;
	private final Set<String> mounts = new HashSet<>();
	private final List<Found> found = new ArrayList<>();
	// Of the rows shown last, null for those without one.
	private Map<String, byte[]> pictures = new HashMap<>();

	/**
	 * @param mounts the rows that stand for folders of other roots,
	 *               which are left out where they are found
	 */
	public Finding(Words words, List<Row> mounts) {
		this.words = words;
		for (Row mount : mounts) {
			this.mounts.add(mount.key());
		}
	}

	/** Takes the row that leads into a root. */
	public void add(Row mount) {
		found.add(new Found(null, null, mount, mount.name()));
	}

	/** Takes the items of one folder of root. */
	public void add(Root root, List<OpenProject.Item> items) {
		int cut = root.in() != null ? root.in().length() + 1 : 0;
		for (OpenProject.Item item : items) {
			String path = item.path().toString();
			if (!mounts.contains(root.key() + path)) {
				// Mostly the same string, not kept twice.
				found.add(new Found(root, item, null,
						cut == 0 && root.path().isEmpty()
								? path
								: root.path() + path.substring(cut)));
			}
		}
	}

	/**
	 * The files query finds, then the folders, each with those first that
	 * hold it in their name, then the nearest, then by path.
	 *
	 * @param shown how many rows are made; one more offers the rest
	 */
	public Result find(String query, int shown) {
		List<Match> files = new ArrayList<>();
		List<Match> folders = new ArrayList<>();
		String typed = query.endsWith("/")
				? query.substring(0, query.length() - 1)
				: query;
		List<Found> exact = new ArrayList<>();
		for (Found entry : found) {
			String path = entry.path;
			if (path.equals(typed)) {
				exact.add(entry);
			}
			int at = at(path, query);
			if (at > -1) {
				int depth = 0;
				for (int i = path.indexOf('/'); i > -1;
						i = path.indexOf('/', i + 1)) {
					++depth;
				}
				(entry.folder() ? folders : files).add(new Match(entry,
						at + query.length() > path.lastIndexOf('/') + 1,
						depth));
			}
		}
		Map<String, byte[]> before = pictures;
		pictures = new HashMap<>();
		List<Listing.Section> sections = new ArrayList<>();
		List<Row> first = rows(files, shown, before);
		if (!first.isEmpty()) {
			sections.add(new Listing.Section(words.files(), first));
		}
		List<Row> last = rows(folders, shown - first.size(), before);
		if (!last.isEmpty()) {
			sections.add(new Listing.Section(words.folders(), last));
		}
		int count = files.size() + folders.size();
		if (count > shown) {
			sections.get(sections.size() - 1).rows().add(Reading.more(
					words.more(), words.shownOf(), shown, count));
		}
		return new Result(query, count, sections, exact.size() == 1
				? row(exact.get(0), before)
				: null);
	}

	/**
	 * Where path holds query, ignoring case, or -1: the last place, as a
	 * name says more than the folders it is in.
	 */
	public static int at(String path, String query) {
		int at = path.length() - query.length();
		while (at > -1 && !path.regionMatches(true, at, query, 0,
				query.length())) {
			--at;
		}
		return Math.max(-1, at);
	}

	private List<Row> rows(List<Match> matches, int most,
			Map<String, byte[]> before) {
		Collections.sort(matches, (a, b) -> {
			int order = Boolean.compare(b.inName, a.inName);
			if (order == 0) {
				order = Integer.compare(a.depth, b.depth);
			}
			if (order == 0) {
				order = String.CASE_INSENSITIVE_ORDER.compare(a.found.path,
						b.found.path);
			}
			return order != 0 ? order : a.found.path.compareTo(b.found.path);
		});
		List<Row> rows = new ArrayList<>();
		for (Match match : matches.subList(0, Math.min(most,
				matches.size()))) {
			rows.add(row(match.found, before));
		}
		return rows;
	}

	// As its own folder lists it, a file named by its path from the folder
	// searched, a folder with its path as its line, and no menu.
	private Row row(Found entry, Map<String, byte[]> before) {
		Root root = entry.root;
		Row row = entry.mount;
		String key = row != null ? row.key() : root.key() + entry.item.path();
		if (row == null) {
			String path = entry.item.path().toString();
			byte[] picture = before.containsKey(key)
					? before.get(key)
					: root.pictures().of(entry.item);
			pictures.put(key, picture);
			row = FolderListing.dressed(Reading.row(
					Item.Place.file(root.id(), path).level(),
					new Reading.Entry(entry.item.path().getFileName(),
							entry.item.folder(), entry.item.modified(),
							entry.item.size())), picture,
					root.passes().contains(path),
					path.equals(root.wallpaper()), null);
			row = FileMarks.outside(FileMarks.unsaved(List.of(row),
					root.unsaved()), root.outside()).get(0);
		}
		boolean file = entry.mount == null &&
				row.kind() != Row.Kind.FOLDER;
		return new Row(key, row.kind(), row.picture(),
				file ? entry.path : row.name(), file ? null : entry.path,
				row.changed(), row.enters(), row.marks(),
				EnumSet.noneOf(Row.Action.class));
	}
}
