package de.markusfisch.android.shadereditor.navigation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * The list a shader was opened from, as it stood then: which list it
 * was, and its shaders in the order they had, each by the folder opened
 * before it lies in and its path. The files are not remembered, only
 * where they were: what has gone since is left out when the list is
 * used ({@link #left}), and nothing is read to keep it. It is a
 * snapshot, not the place: the same place would list the shader first
 * after a save (Recent), or not at all (a search whose words no longer
 * find it).
 *
 * It also keeps the level the shader was tapped on, so that the drawer
 * opens there again while the shader is the one in the editor.
 *
 * @param label the name of the folder, the words of the search, or the
 *              subject of Explore; null for Recent and All shaders
 * @param level the name of the level tapped on, null for none (a search
 *              opens in the folder of the shader)
 */
public record OpenedFrom(@NonNull Kind kind, @Nullable String label,
		@NonNull List<Entry> entries, @Nullable String level) {
	public OpenedFrom(@NonNull Kind kind, @Nullable String label,
			@NonNull List<Entry> entries) {
		this(kind, label, entries, null);
	}

	public enum Kind {
		/** A folder of mine, or of one opened from elsewhere. */
		FOLDER,
		/** All of mine by last change, as the first level shows it. */
		RECENT,
		/** The same, under All shaders. */
		ALL,
		SEARCH,
		/** A folder of Explore. */
		EXPLORE
	}

	/** A shader: the key of its folder opened before, and its path. */
	public record Entry(@NonNull String key, @NonNull String path) {
		/** Its name; a shader with parts is called as its folder is. */
		@NonNull
		public String name() {
			int slash = path.lastIndexOf('/');
			String shown = Order.isMain(path.substring(slash + 1)) &&
					slash > 0 ? path.substring(0, slash) : path;
			return shown.substring(shown.lastIndexOf('/') + 1);
		}

		/** The folder its file lies in, "" for the root. */
		@NonNull
		public String parent() {
			return path.substring(0, Math.max(0, path.lastIndexOf('/')));
		}

		/** The folder it lies in, a shader with parts above its own. */
		@NonNull
		public String folder() {
			int slash = path.lastIndexOf('/');
			String in = path.substring(0, Math.max(0, slash));
			return Order.isMain(path.substring(slash + 1))
					? in.substring(0, Math.max(0, in.lastIndexOf('/')))
					: in;
		}
	}

	/**
	 * The most entries kept: what a Bundle holds without trouble. A longer
	 * list keeps this many around the shader opened.
	 */
	public static final int MOST = 400;

	private static final char FIELD = '\u001f';
	private static final char ENTRY = '\u001e';

	/**
	 * The list of the shaders among rows, as level lists them, with
	 * open the one that was tapped; null when open is not among them.
	 *
	 * @param mounts the rows of level that lead into other folders
	 */
	@Nullable
	public static OpenedFrom of(@NonNull Kind kind, @Nullable String label,
			@NonNull List<Row> rows, @NonNull Level level,
			@NonNull List<Row> mounts, @NonNull Item.Place open) {
		List<Entry> entries = new ArrayList<>();
		for (Row row : rows) {
			Entry entry = entry(row, level, mounts);
			if (entry != null) {
				entries.add(entry);
			}
		}
		return of(kind, label, entries, open);
	}

	/**
	 * The list the shader of item, tapped in the level shown, stands in:
	 * Explore's folder, Recent or All shaders (all of mine by last
	 * change, from latest), else the folder with its rows. Recent is what
	 * the section of the item says, not where the same file is listed
	 * again below: loose shaders stand under the folders of the first
	 * level as well. Null for what is no shader.
	 *
	 * @param rows   the rows of the level, in the order they stand
	 * @param latest all shaders by last change, or null when not read
	 * @param folder the name of the folder opened before
	 * @param called what the folder of shown is called, or null for its own
	 *               name
	 */
	@Nullable
	public static OpenedFrom tapped(@NonNull Item item, @NonNull Level shown,
			@NonNull List<Row> rows, @NonNull List<Row> mounts,
			@Nullable Latest latest, boolean explore,
			@NonNull String folder, @Nullable String called) {
		return tapped(item, shown, rows, mounts, latest, explore, folder,
				called, List.of());
	}

	/** As above, where Recent begins with what was opened. */
	@Nullable
	public static OpenedFrom tapped(@NonNull Item item, @NonNull Level shown,
			@NonNull List<Row> rows, @NonNull List<Row> mounts,
			@Nullable Latest latest, boolean explore,
			@NonNull String folder, @Nullable String called,
			@NonNull List<LastOpened> opened) {
		Row row = item.row();
		if (row == null) {
			return null;
		}
		Item.Place at = Item.Place.of(shown, row.key(), mounts);
		String label = called != null
				? called
				: shown.path() != null && !shown.isAll()
				? shown.path().substring(shown.path().lastIndexOf('/') + 1)
				: null;
		if (explore) {
			return of(Kind.EXPLORE, label, rows, shown, List.of(), at);
		}
		boolean recent = item.link() != null;
		if (latest != null && (shown.isAll() || recent)) {
			List<Entry> all = new ArrayList<>();
			for (LastOpened one : LastOpened.order(
					shown.isAll() ? List.of() : opened, latest.all(),
					shown.key())) {
				all.add(new Entry(one.from() == null ? shown.key()
						: one.key(), one.path()));
			}
			return of(shown.isAll() ? Kind.ALL : Kind.RECENT, null, all, at);
		}
		return of(Kind.FOLDER, label != null ? label : folder, rows, shown,
				mounts, at);
	}

	/** As above, for entries read in one go. */
	@Nullable
	public static OpenedFrom of(@NonNull Kind kind, @Nullable String label,
			@NonNull List<Entry> entries, @NonNull Item.Place open) {
		String key = open.level().key();
		int at = key != null ? entries.indexOf(new Entry(key, open.key())) : -1;
		if (at < 0) {
			return null;
		}
		int from = Math.max(0, Math.min(at - MOST / 2,
				entries.size() - MOST));
		List<Entry> kept = new ArrayList<>(entries.subList(from,
				Math.min(entries.size(), from + MOST)));
		// A name with a line end or a separator in it cannot be kept.
		for (Iterator<Entry> it = kept.iterator(); it.hasNext(); ) {
			Entry entry = it.next();
			if (!line(entry.key).equals(entry.key) ||
					!line(entry.path).equals(entry.path)) {
				it.remove();
			}
		}
		return kept.contains(new Entry(key, open.key()))
				? new OpenedFrom(kind, label == null ? null : line(label),
				kept, null)
				: null;
	}

	/**
	 * This list after from was renamed or moved to in the folder opened
	 * before with key: the shaders under it, and the folder it was tapped
	 * in, stay in it under their new names. A folder's list loses what was
	 * moved out of that folder; Recent, All shaders and a search follow.
	 */
	@NonNull
	public OpenedFrom renamed(@NonNull String key, @NonNull String from,
			@NonNull String to) {
		List<Entry> now = new ArrayList<>(entries.size());
		for (Entry entry : entries) {
			now.add(key.equals(entry.key)
					? new Entry(key, Moves.renamed(entry.path, from, to))
					: entry);
		}
		Level tapped = level != null ? Level.of(level) : null;
		String path = tapped != null && key.equals(tapped.key()) &&
				!tapped.isAll() ? tapped.path() : null;
		String moved = path != null ? Moves.renamed(path, from, to) : null;
		boolean renamed = moved != null && !moved.equals(path);
		String at = renamed ? Level.folder(key, moved).name() : level;
		if (kind != Kind.FOLDER) {
			return new OpenedFrom(kind, label, now, at);
		}
		if (tapped != null && key.equals(tapped.key()) && !tapped.isAll()) {
			String folder = moved != null ? moved : "";
			// A shader with parts lies in the folder above its own, and is
			// also tapped inside its own.
			for (Iterator<Entry> i = now.iterator(); i.hasNext(); ) {
				Entry entry = i.next();
				if (key.equals(entry.key) &&
						!folder.equals(entry.folder()) &&
						!folder.equals(entry.parent())) {
					i.remove();
				}
			}
		}
		return new OpenedFrom(kind, renamed
				? line(moved.substring(moved.lastIndexOf('/') + 1))
				: label, now, at);
	}

	/** This list, tapped on in level. */
	@NonNull
	public OpenedFrom at(@NonNull Level level) {
		String name = level.name();
		return new OpenedFrom(kind, label, entries,
				line(name).equals(name) ? name : null);
	}

	/**
	 * The level the shader open was tapped on, null when this list was not
	 * made for it or has no level.
	 */
	@Nullable
	public Level comeback(@NonNull Item.Place open) {
		String key = open.level().key();
		return level != null && key != null &&
				entries.contains(new Entry(key, open.key()))
				? Level.of(level)
				: null;
	}

	/**
	 * The shader a row stands for: a file named as one, or a folder that
	 * is one shader, by its main.frag. Null for anything else.
	 */
	@Nullable
	static Entry entry(@NonNull Row row, @NonNull Level level,
			@NonNull List<Row> mounts) {
		String key = row.key();
		if (row.kind() == Row.Kind.MORE || key.isEmpty()) {
			return null;
		}
		Row.Inside inside = row.picture().inside();
		if (row.kind() == Row.Kind.FOLDER) {
			if (inside == null || !inside.one()) {
				return null;
			}
			key += "/" + ProjectManifest.MAIN;
		} else if (row.group() != Row.Group.SHADER) {
			return null;
		}
		Item.Place place = Item.Place.of(level, key, mounts);
		return place.level().key() != null
				? new Entry(place.level().key(), place.key())
				: null;
	}

	/**
	 * The entries that are still there, in their order: where a place was
	 * read, those it lists as shaders now, by its key and their paths;
	 * a place that was not read stands as it was. The shader open is
	 * always left, as it is in the editor whatever the files say.
	 */
	@NonNull
	public List<Entry> left(@NonNull Map<String, Set<String>> there,
			@NonNull Entry open) {
		List<Entry> left = new ArrayList<>();
		for (Entry entry : entries) {
			Set<String> paths = there.get(entry.key());
			if (paths == null || entry.equals(open) ||
					paths.contains(entry.path())) {
				left.add(entry);
			}
		}
		return left;
	}

	/** The paths of the shaders of the places read, by their keys. */
	@NonNull
	public Map<String, Set<String>> read(
			@NonNull Map<String, Contents> known) {
		Map<String, Set<String>> there = new HashMap<>();
		for (Entry entry : entries) {
			Contents contents = known.get(entry.key());
			Latest latest = contents != null ? Latest.of(contents) : null;
			if (latest != null && !there.containsKey(entry.key())) {
				Set<String> paths = new HashSet<>();
				for (Contents.Entry shader : latest.all()) {
					paths.add(shader.path());
				}
				there.put(entry.key(), paths);
			}
		}
		return there;
	}

	/** The text to keep it as, or the empty text for none. */
	@NonNull
	public static String encode(@Nullable OpenedFrom from) {
		if (from == null) {
			return "";
		}
		StringBuilder text = new StringBuilder(from.kind.name()).append(FIELD)
				.append(from.label != null ? from.label : "")
				.append(FIELD).append(from.level != null ? from.level : "");
		for (Entry entry : from.entries) {
			text.append(ENTRY).append(entry.key).append(FIELD)
					.append(entry.path);
		}
		return text.toString();
	}

	/** What encode kept; null for an empty or unreadable text. */
	@Nullable
	public static OpenedFrom decode(@Nullable String text) {
		if (text == null || text.isEmpty()) {
			return null;
		}
		String[] parts = text.split(String.valueOf(ENTRY), -1);
		String[] head = parts[0].split(String.valueOf(FIELD), -1);
		if (head.length != 3) {
			return null;
		}
		Kind kind;
		try {
			kind = Kind.valueOf(head[0]);
		} catch (IllegalArgumentException e) {
			return null;
		}
		List<Entry> entries = new ArrayList<>();
		for (int i = 1; i < parts.length; ++i) {
			String[] fields = parts[i].split(String.valueOf(FIELD), -1);
			if (fields.length != 2 || fields[0].isEmpty() ||
					fields[1].isEmpty()) {
				return null;
			}
			entries.add(new Entry(fields[0], fields[1]));
		}
		return new OpenedFrom(kind, head[1].isEmpty() ? null : head[1],
				entries, head[2].isEmpty() ? null : head[2]);
	}

	// The separators and line ends are no part of a name that is kept.
	private static String line(String text) {
		return text.replace('\n', ' ').replace(FIELD, ' ')
				.replace(ENTRY, ' ');
	}
}
