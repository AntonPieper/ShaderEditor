package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * How far the files of one folder are read: being read, read, or not,
 * and how many of its rows are shown. A result that comes after
 * reading was stopped changes nothing, nor does one of a read asked
 * for before the last: each read has its generation.
 */
public record Reading(Phase phase, List<Entry> entries, String reason,
		int shown, int generation) {
	/** Rows come in pages of this many. */
	public static final int PAGE = 200;

	public enum Phase {
		READING,
		STOPPED,
		LISTED,
		FAILED,
		LOST_FOLDER,
		LOST_FILE
	}

	/**
	 * A file or folder as the listing of its folder tells it: its
	 * name, when it was changed and how many bytes it has, 0 when not
	 * told; and what the folder is called other than that, or null.
	 */
	public record Entry(String name, boolean folder, long modified,
			long size, String called) {
		/** An entry called by its name. */
		public Entry(String name, boolean folder, long modified, long size) {
			this(name, folder, modified, size, null);
		}

		/** The name its row shows. */
		String shown() {
			return called != null ? called : name;
		}

		/** An entry of which the listing told no time. */
		public Entry(String name, boolean folder) {
			this(name, folder, 0, 0);
		}

		/** As {@link Row#group()} of its row. */
		Row.Group group() {
			return folder
					? Row.Group.FOLDER
					: size <= Face.LARGEST && Naming.namesShader(name)
					? Row.Group.SHADER
					: Row.Group.FILE;
		}

		/** An entry of which the listing told no size. */
		public Entry(String name, boolean folder, long modified) {
			this(name, folder, modified, 0);
		}
	}

	public Reading(Phase phase, List<Entry> entries, String reason,
			int shown) {
		this(phase, entries, reason, shown, 0);
	}

	public static Reading started() {
		return new Reading(Phase.READING, List.of(), null, PAGE);
	}

	public Reading stopped() {
		return isReading() ? with(Phase.STOPPED) : this;
	}

	/**
	 * Reads the folder again while what was read stays shown, with as
	 * many rows as were shown, until the new entries come or reading
	 * fails: the list does not empty and jump to its top.
	 */
	public Reading again() {
		return new Reading(Phase.READING, entries, null, shown,
				generation + 1);
	}

	/**
	 * Whether what the read of generation found is still wanted: not
	 * once it was stopped, nor once a newer read was asked for.
	 */
	public boolean awaits(int generation) {
		return phase != Phase.STOPPED && generation == this.generation;
	}

	/** Takes the entries of the folder, folders first. */
	public Reading listed(List<Entry> entries) {
		return listed(entries, generation);
	}

	/**
	 * Takes the entries a read of generation found: only of the last
	 * read asked for, so that an older read that ends later is never
	 * taken for the newer one.
	 */
	public Reading listed(List<Entry> entries, int generation) {
		return isReading() && generation == this.generation
				? new Reading(Phase.LISTED, entries, null, shown, generation)
				: this;
	}

	public Reading failed(String reason) {
		return failed(reason, true, true, false);
	}

	/**
	 * Reading ends without entries, for reason. When the files of what
	 * was opened cannot be reached or the grant to them is gone, it is
	 * lost and has to be chosen again; else reading can be tried again.
	 *
	 * @param file whether what was opened is a single file
	 */
	public Reading failed(String reason, boolean reachable, boolean granted,
			boolean file) {
		return failed(reason, reachable, granted, file, generation);
	}

	/** As failed, for the read of generation only; see listed. */
	public Reading failed(String reason, boolean reachable, boolean granted,
			boolean file, int generation) {
		Phase phase = reachable && granted
				? Phase.FAILED
				: file ? Phase.LOST_FILE : Phase.LOST_FOLDER;
		return isReading() && generation == this.generation
				? new Reading(phase, List.of(), reason, shown, generation)
				: this;
	}

	/** Whether what was opened has to be chosen again. */
	public boolean isLost() {
		return phase == Phase.LOST_FOLDER || phase == Phase.LOST_FILE;
	}

	/** The same, its folders called as names says, by path; in is this one. */
	public Reading called(String in, Map<String, String> names) {
		if (names.isEmpty()) {
			return this;
		}
		List<Entry> named = new ArrayList<>(entries.size());
		for (Entry entry : entries) {
			named.add(entry.folder ? new Entry(entry.name, true,
					entry.modified, entry.size, names.get(in.isEmpty()
							? entry.name
							: in + "/" + entry.name)) : entry);
		}
		return new Reading(phase, named, reason, shown, generation);
	}

	/** Shows the next page of rows. */
	public Reading more() {
		return new Reading(phase, entries, reason, shown + PAGE, generation);
	}

	/**
	 * The rows of the folder at level, without names that start with
	 * a dot; past the rows shown, one more row offers the rest.
	 *
	 * @param more     what that row is called
	 * @param shownOf  how it says how many of all rows are shown, like
	 *                 "%1$d of %2$d"
	 */
	public List<Row> rows(Level level, String more, String shownOf) {
		return rows(level, more, shownOf, null);
	}

	/**
	 * The rows as {@link #rows(Level, String, String)}, in order when
	 * it is not null: all of them are ordered before the first are
	 * shown, so that the newest file is never behind Show more.
	 */
	public List<Row> rows(Level level, String more, String shownOf,
			Order order) {
		return rows(level, more, shownOf, order, Set.of());
	}

	/**
	 * The rows as {@link #rows(Level, String, String, Order)} without
	 * the entries named taken, which are shown elsewhere, as a README's
	 * sections show them: pages count only the rest.
	 */
	public List<Row> rows(Level level, String more, String shownOf,
			Order order, Set<String> taken) {
		List<Entry> visible = new ArrayList<>();
		for (Entry entry : visible()) {
			if (!taken.contains(entry.name)) {
				visible.add(entry);
			}
		}
		// Ordered whole, then only the rows shown are made.
		List<Entry> ordered = order != null
				? order.sortEntries(visible)
				: visible;
		List<Row> rows = new ArrayList<>();
		for (Entry entry : ordered.subList(0, Math.min(shown,
				ordered.size()))) {
			rows.add(row(level, entry));
		}
		if (visible.size() > shown) {
			rows.add(more("", more, shownOf, shown, visible.size()));
		}
		return rows;
	}

	/**
	 * How many entries of each group the folder has without those named
	 * taken, shown or not.
	 */
	Map<Row.Group, Integer> counts(Set<String> taken) {
		Map<Row.Group, Integer> counts = new EnumMap<>(Row.Group.class);
		for (Row.Group group : Row.Group.values()) {
			counts.put(group, 0);
		}
		for (Entry entry : visible()) {
			if (!taken.contains(entry.name)) {
				Row.Group group = entry.group();
				counts.put(group, counts.get(group) + 1);
			}
		}
		return counts;
	}

	// The row that offers the rest of size rows; see rows.
	static Row more(String key, String more, String shownOf, int shown,
			int size) {
		return new Row(key, Row.Kind.MORE, Face.of(Row.Kind.MORE, more, null),
				more, String.format(Locale.getDefault(), shownOf, shown,
						size), 0, null, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/**
	 * The rows of the entries named names that are in the folder, in
	 * the order of names, wherever they would sort.
	 */
	public List<Row> rowsNamed(Level level, List<String> names) {
		Map<String, Entry> byName = new HashMap<>();
		for (Entry entry : visible()) {
			byName.put(entry.name, entry);
		}
		List<Row> rows = new ArrayList<>();
		for (String name : names) {
			Entry entry = byName.get(name);
			if (entry != null) {
				rows.add(row(level, entry));
			}
		}
		return rows;
	}

	// The row of an entry of the folder at level, before its face and
	// line are known.
	static Row row(Level level, Entry entry) {
		String name = entry.name;
		String path = level.path();
		// A hint from the name, for the face: what the file is, is read
		// from its bytes when it is opened or used. A file larger than
		// the editor opens cannot be opened here, but for a saved state,
		// which is not opened in it.
		Row.Kind kind = entry.folder
				? Row.Kind.FOLDER
				: entry.size > Face.LARGEST && !name.endsWith(FileKind.STATE)
				? Row.Kind.OTHER
				: FileKind.hint(name, null) == FileKind.PICTURE
				? Row.Kind.IMAGE
				: Row.Kind.TEXT;
		return new Row(path != null ? path + "/" + name : name,
				kind,
				Face.of(kind, name, null),
				entry.shown(),
				null,
				Math.max(0, entry.modified),
				entry.folder ? level.enter(name) : null,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/** What stands under the rows, or null. */
	public Notice notice() {
		return switch (phase) {
			case READING -> new Notice(Notice.Kind.READING, null);
			case STOPPED -> new Notice(Notice.Kind.STOPPED, null);
			case FAILED -> new Notice(Notice.Kind.FAILED, reason);
			case LOST_FOLDER -> new Notice(Notice.Kind.LOST_FOLDER, reason);
			case LOST_FILE -> new Notice(Notice.Kind.LOST_FILE, reason);
			case LISTED -> visible().isEmpty()
					? new Notice(Notice.Kind.EMPTY, null)
					: null;
		};
	}

	private boolean isReading() {
		return phase == Phase.READING;
	}

	private Reading with(Phase phase) {
		return new Reading(phase, entries, reason, shown, generation);
	}

	private List<Entry> visible() {
		List<Entry> visible = new ArrayList<>();
		for (Entry entry : entries) {
			if (!ProjectPath.isHidden(entry.name)) {
				visible.add(entry);
			}
		}
		return visible;
	}

}
