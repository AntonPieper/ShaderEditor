package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;

/**
 * What the shaders of one folder keep (keep=yes), in app data and never in
 * the folder, which may be somebody's Git. What a shader keeps are bytes
 * under names, each the file of a pass, a line end and what that calls it
 * with its type, such as "Pond/sand.frag\nheight 512x512 R16F". A shader
 * can have several states, each a number and a list of its own, "list" for
 * the first and "list-2" on, replaced in one rename once all it names is
 * whole, so that all in it is of one frame. Which one runs is in "now", also
 * replaced in one rename. Beside a list there can be "aside", what was kept
 * before Restart, "name" and "shot", its picture, and "deleted", what a
 * deleted list was until nobody can undo that. The list says of what kind
 * each entry is: named values and the clocks can be more kinds. The bytes
 * lie beside the lists, each in a file named by its content, written before
 * a list names it and deleted once none does: states share what they have
 * alike. What keep=shared marks is in one more list, "shared", which belongs
 * to no state: its names end in SHARED.
 */
public final class KeptStore implements PictureStore.Follower {
	/** Bytes, as the list names them: by their content. */
	public record Value(String content, int length) {
		public static Value of(byte[] bytes) {
			return new Value(LARGE + ProjectFiles.revision(bytes)
					.substring("sha256:".length()), bytes.length);
		}
	}

	/**
	 * One of a shader's states; name is null until it was given one, written
	 * is 0 while nothing was kept.
	 */
	public record State(int number, String name, long written) {
	}

	/** damaged: whether the list was there and could not be read. */
	public record Kept(Map<String, Value> values, boolean damaged) {
	}

	/** Gives the bytes of a value that is not in the store yet. */
	public interface Bytes {
		/** Null where they are nowhere: the value is left out. */
		byte[] of(Value value);
	}

	static final String FOLDER = "kept";
	private static final String LIST = "list";
	private static final String ASIDE = "aside";
	private static final String NAME = "name";
	private static final String SHOT = "shot";
	private static final String DELETED = "deleted";
	private static final String NOW = "now";
	// There while nobody has touched the state since it was begun.
	private static final String NEW = "new";
	// What all states have in common, and what of it went aside.
	private static final String COMMON = "shared";
	private static final String COMMON_ASIDE = "aside-shared";
	// Those that name bytes.
	private static final String[] LISTS =
			{LIST, ASIDE, DELETED, COMMON, COMMON_ASIDE};
	/** How a name ends that all states of a shader share. */
	public static final String SHARED = "\nshared";
	// The only kind of entry there is.
	private static final String PICTURE = "picture";
	private static final String LARGE = "p-";
	private static final int VERSION = 1;

	private static final int BUFFER = 1 << 14;

	/** A shader that runs, wherever its file goes meanwhile. */
	public static final class Open {
		private final PictureStore.Open file;

		private Open(PictureStore.Open file) {
			this.file = file;
		}
	}

	private final ShaderPlaces places;
	// Null for the follower itself.
	private final PictureStore store;

	/** store is null for the follower itself. */
	KeptStore(File folder, PictureStore store) {
		places = new ShaderPlaces(new File(folder, FOLDER), store);
		this.store = store;
	}

	public Open open(ProjectPath shader) {
		return new Open(store.open(shader));
	}

	/**
	 * What the state that runs keeps. An IOException is the storage's: it may
	 * be readable later.
	 */
	public Kept read(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			if (place == null) {
				return new Kept(new LinkedHashMap<>(), false);
			}
			Kept own = read(place, file(LIST, running(place)));
			Kept common = read(place, COMMON);
			own.values.putAll(common.values);
			return new Kept(own.values, own.damaged || common.damaged);
		}
	}

	/** Null when they are gone or are not what the list says. */
	public byte[] bytes(Open shader, Value value) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			return place != null
					? unpack(new File(place, value.content), value) : null;
		}
	}

	// Null where file is not there or does not hold value.
	static byte[] unpack(File file, Value value) throws IOException {
		if (!file.isFile()) {
			return null;
		}
		var inflater = new Inflater();
		// Android's Inflater copies all of bytes at each buffer: with the
		// 512 bytes of its own a large picture takes seconds.
		try (var in = new InflaterInputStream(new FileInputStream(file),
				inflater, BUFFER)) {
			byte[] bytes = new byte[value.length];
			new DataInputStream(in).readFully(bytes);
			return value.equals(Value.of(bytes)) ? bytes : null;
		} catch (EOFException | ZipException e) {
			return null;
		} finally {
			inflater.end();
		}
	}

	/** What the state number keeps. */
	public Map<String, Value> values(Open shader, int number)
			throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			return place != null
					? read(place, file(LIST, number)).values()
					: new LinkedHashMap<>();
		}
	}

	/** Whether no state of shader has a list: nothing was ever kept. */
	public boolean isEmpty(Open shader) throws IOException {
		synchronized (store.lock()) {
			for (File file : files(stored(shader))) {
				if (number(file.getName(), LIST) > 0) {
					return false;
				}
			}
			return true;
		}
	}

	/**
	 * A state number that arrived whole, with its name and picture, either
	 * of which may be null. The list is written last, so that there is no
	 * state until all of it is; one that fails leaves what was there.
	 */
	public void add(Open shader, int number, Map<String, Value> values,
			Bytes bytes, String name, byte[] shot) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null) {
				throw unwritable();
			}
			File named = new File(place, file(NAME, number));
			File pictured = new File(place, file(SHOT, number));
			boolean written = false;
			try {
				if (name != null && !StateFile.replace(named,
						name.getBytes(StandardCharsets.UTF_8)) ||
						shot != null && !StateFile.replace(pictured, shot)) {
					throw unwritable();
				}
				if (write(place, number, values, bytes).size()
						!= values.size()) {
					throw unwritable();
				}
				written = true;
			} finally {
				if (!written) {
					StateFile.remove(named);
					StateFile.remove(pictured);
					StateFile.remove(new File(place, file(LIST, number)));
					clean(place);
				}
			}
		}
	}

	/** Which state holds what arrived, the one that ran, and whether new. */
	public record Arrived(int number, int ran, boolean added) {
	}

	/**
	 * A state from elsewhere: the one that holds the same already, else a
	 * new one. The one that runs stays. fresh: the shader is new, so that
	 * what arrives is its first state.
	 */
	public Arrived arrive(Open shader, Map<String, Value> values, Bytes bytes,
			String name, byte[] shot, boolean fresh) throws IOException {
		synchronized (store.lock()) {
			int ran = running(shader);
			for (State state : states(shader)) {
				// What waits under other names beside it says nothing.
				if (values(shader, state.number()).entrySet()
						.containsAll(values.entrySet())) {
					return new Arrived(state.number(), ran, false);
				}
			}
			int number = fresh && isEmpty(shader) ? ran : next(shader);
			add(shader, number, values, bytes, name, shot);
			return new Arrived(number, ran, true);
		}
	}

	/**
	 * Takes back add(): for good. The one that runs cannot go while there is
	 * another one to run.
	 */
	public void remove(Open shader, int number) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null || number == running(place) &&
					states(shader).size() > 1) {
				throw unwritable();
			}
			for (String kind : new String[]{LIST, ASIDE, NAME, SHOT, NEW}) {
				StateFile.remove(new File(place, file(kind, number)));
			}
			clean(place);
		}
	}

	/**
	 * Puts what the state number keeps under one of names into folder, as
	 * it is now, with its name (called where it has none of its own) and
	 * picture.
	 */
	public SharedState.Outgoing export(Open shader, int number,
			Set<String> names, String called, File folder) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			if (place == null || !folder.isDirectory() && !folder.mkdirs()) {
				throw unwritable();
			}
			boolean whole = false;
			try {
				var state = export(place, number, names, called, folder);
				whole = true;
				return state;
			} finally {
				// A part copy would hold the room that was lacking.
				if (!whole) {
					Library.remove(folder);
				}
			}
		}
	}

	private static SharedState.Outgoing export(File place, int number,
			Set<String> names, String called, File folder) throws IOException {
		Map<String, Value> values = new LinkedHashMap<>();
		for (var value : read(place, file(LIST, number)).values()
				.entrySet()) {
			if (!names.contains(value.getKey())) {
				continue;
			}
			var content = value.getValue().content;
			var from = new File(place, content);
			if (!from.isFile()) {
				throw new IOException("what is kept is damaged");
			}
			var to = new File(folder, content);
			if (!to.isFile() && !StateFile.replace(to, out -> {
				try (var in = new FileInputStream(from)) {
					byte[] buffer = new byte[BUFFER];
					for (int n; (n = in.read(buffer)) > -1; ) {
						out.write(buffer, 0, n);
					}
				}
			})) {
				throw unwritable();
			}
			values.put(value.getKey(), value.getValue());
		}
		byte[] name = StateFile.read(new File(place, file(NAME, number)));
		return new SharedState.Outgoing(values, folder, name != null
				? new String(name, StandardCharsets.UTF_8) : called,
				StateFile.read(new File(place, file(SHOT, number))));
	}

	/**
	 * All of values, in place of what the state that runs kept. Returns those
	 * it holds now: without the ones whose bytes are nowhere. Null when the
	 * shader is gone.
	 */
	public Map<String, Value> write(Open shader,
			Map<String, Value> values, Bytes bytes) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null) {
				return null;
			}
			Map<String, Value> common = part(values, true);
			// Else there is none to replace.
			if (!common.isEmpty() || new File(place, COMMON).isFile()) {
				common = write(place, COMMON, common, bytes);
			}
			common.putAll(write(place, running(place), values, bytes));
			return common;
		}
	}

	/** The names that are shared, or those that are not. */
	public static <T> Map<String, T> part(Map<String, T> values,
			boolean shared) {
		Map<String, T> part = new LinkedHashMap<>();
		for (Map.Entry<String, T> value : values.entrySet()) {
			if (value.getKey().endsWith(SHARED) == shared) {
				part.put(value.getKey(), value.getValue());
			}
		}
		return part;
	}

	/**
	 * As write(), of the state number, whether it runs or not: what is
	 * shared stays as it is.
	 */
	public Map<String, Value> write(Open shader, int number,
			Map<String, Value> values, Bytes bytes) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			return place != null ? write(place, number, values, bytes) : null;
		}
	}

	private static Map<String, Value> write(File place, int number,
			Map<String, Value> values, Bytes bytes) throws IOException {
		return write(place, file(LIST, number), part(values, false), bytes);
	}

	private static Map<String, Value> write(File place, String list,
			Map<String, Value> values, Bytes bytes) throws IOException {
		Map<String, Value> whole = new LinkedHashMap<>();
		for (Map.Entry<String, Value> entry : values.entrySet()) {
			Value value = entry.getValue();
			File file = new File(place, value.content);
			// One that is there is whole: it was named in one rename.
			if (!file.isFile()) {
				byte[] all = bytes.of(value);
				if (all == null) {
					continue;
				}
				if (!StateFile.replace(file, out -> pack(all, out))) {
					// What was written of it before may be the room it
					// lacks.
					clean(place);
					throw unwritable();
				}
			}
			whole.put(entry.getKey(), value);
		}
		list(place, list, whole);
		clean(place);
		return whole;
	}

	/**
	 * What the state that runs keeps is what was kept before its Restart, in
	 * place of what was so far, and nothing is kept of it now. again: a
	 * Restart while the one before can be undone: what that put aside stays,
	 * and what is kept since goes.
	 */
	public void setAside(Open shader, boolean again) throws IOException {
		synchronized (store.lock()) {
			File place = store.enter() == null ? stored(shader) : null;
			if (place == null) {
				return;
			}
			int running = running(place);
			File list = new File(place, file(LIST, running));
			File common = new File(place, COMMON);
			if (!list.isFile()) {
				if (!common.isFile()) {
					return;
				}
				// A state just begun has only what is shared.
				list(place, list.getName(), new LinkedHashMap<>());
			}
			File aside = new File(place, file(ASIDE, running));
			boolean stays = again && aside.isFile();
			File commonAside = new File(place, COMMON_ASIDE);
			if (common.isFile()) {
				if (!(stays ? common.delete() : common.renameTo(commonAside))) {
					throw unwritable();
				}
			} else if (!stays && !StateFile.remove(commonAside)) {
				throw unwritable();
			}
			// In one rename: it is one or the other.
			if (!(stays ? list.delete() : list.renameTo(aside))) {
				throw unwritable();
			}
			clean(place);
		}
	}

	/** Undo: what went aside is kept again, in place of what is now. */
	public void back(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = store.enter() == null ? stored(shader) : null;
			if (place == null) {
				throw unwritable();
			}
			int running = running(place);
			File aside = new File(place, file(ASIDE, running));
			if (!aside.isFile()) {
				throw unwritable();
			}
			File common = new File(place, COMMON);
			File commonAside = new File(place, COMMON_ASIDE);
			// Where there was none before, there is none again.
			if (commonAside.isFile() ? !commonAside.renameTo(common)
					: !StateFile.remove(common)) {
				throw unwritable();
			}
			if (!aside.renameTo(new File(place, file(LIST, running)))) {
				throw unwritable();
			}
			clean(place);
		}
	}

	/** The number of the state that runs: 1 while nothing says otherwise. */
	public int running(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			return place != null ? running(place) : 1;
		}
	}

	/** In the order they were made, with the one that runs. */
	public List<State> states(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			var numbers = new TreeSet<Integer>();
			numbers.add(place != null ? running(place) : 1);
			for (File file : files(place)) {
				int number = number(file.getName(), LIST);
				if (number > 0) {
					numbers.add(number);
				}
			}
			List<State> states = new ArrayList<>();
			for (int number : numbers) {
				byte[] name = place != null ? StateFile.read(
						new File(place, file(NAME, number))) : null;
				states.add(new State(number, name != null
						? new String(name, StandardCharsets.UTF_8) : null,
						place != null ? new File(place, file(LIST, number))
								.lastModified() : 0));
			}
			return states;
		}
	}

	/** A number no state has, nor had one that may come back. */
	public int next(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			return place != null ? next(place) : 2;
		}
	}

	// Whatever is left of a state keeps its number taken: another one would
	// get its name or its picture.
	private static int next(File place) throws IOException {
		int last = running(place);
		for (File file : files(place)) {
			for (String kind : new String[]{LIST, ASIDE, DELETED, NAME, SHOT}) {
				last = Math.max(last, number(file.getName(), kind));
			}
		}
		return last + 1;
	}

	/**
	 * number runs from now on; one that has no list starts anew. What runs
	 * until then has to be written: its list stays, empty if there was
	 * none, and no Restart of it can be undone.
	 */
	public void run(Open shader, int number) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null) {
				throw unwritable();
			}
			int before = running(place);
			if (before == number) {
				return;
			}
			if (!new File(place, file(LIST, before)).isFile()) {
				list(place, file(LIST, before), new LinkedHashMap<>());
			}
			// The one rename that makes it so.
			if (!StateFile.replace(new File(place, NOW), Integer.toString(number)
					.getBytes(StandardCharsets.US_ASCII))) {
				throw unwritable();
			}
			StateFile.remove(new File(place, file(ASIDE, before)));
			StateFile.remove(new File(place, COMMON_ASIDE));
			clean(place);
		}
	}

	/**
	 * A twin of the state number, under the number returned: the list alone
	 * is copied, as the bytes are shared.
	 */
	public int copy(Open shader, int number) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null) {
				throw unwritable();
			}
			int twin = next(place);
			byte[] shot = StateFile.read(new File(place, file(SHOT, number)));
			if (shot != null && !StateFile.replace(
					new File(place, file(SHOT, twin)), shot)) {
				throw unwritable();
			}
			byte[] list = StateFile.read(new File(place, file(LIST, number)));
			if (list == null) {
				list(place, file(LIST, twin), new LinkedHashMap<>());
			} else if (!StateFile.replace(new File(place, file(LIST, twin)),
					list)) {
				throw unwritable();
			}
			return twin;
		}
	}

	/**
	 * The state number is gone until restore(); what was deleted before is
	 * gone for good. The one that runs cannot be deleted.
	 */
	public void delete(Open shader, int number) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null || number == running(place)) {
				throw unwritable();
			}
			purge(place);
			var list = new File(place, file(LIST, number));
			if (!list.isFile()) {
				list(place, list.getName(), new LinkedHashMap<>());
			}
			if (!list.renameTo(new File(place, file(DELETED, number)))) {
				throw unwritable();
			}
		}
	}

	public void restore(Open shader, int number) throws IOException {
		synchronized (store.lock()) {
			File place = store.enter() == null ? stored(shader) : null;
			if (place == null) {
				throw unwritable();
			}
			var deleted = new File(place, file(DELETED, number));
			var list = new File(place, file(LIST, number));
			// Back already, where an Undo is asked again.
			if (!(!deleted.exists() && list.isFile()) &&
					!deleted.renameTo(list)) {
				throw unwritable();
			}
		}
	}

	private static void purge(File place) throws IOException {
		for (File file : files(place)) {
			int number = number(file.getName(), DELETED);
			if (number > 0) {
				for (String kind : new String[]{DELETED, ASIDE, NAME, SHOT, NEW}) {
					StateFile.remove(new File(place, file(kind, number)));
				}
			}
		}
		clean(place);
	}

	public boolean isNew(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			return place != null &&
					new File(place, file(NEW, running(place))).isFile();
		}
	}

	/** Whether nobody has touched the state that runs since it was begun. */
	public void setNew(Open shader, boolean untouched) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null) {
				throw unwritable();
			}
			File mark = new File(place, file(NEW, running(place)));
			if (!(untouched ? StateFile.replace(mark, new byte[0])
					: StateFile.remove(mark))) {
				throw unwritable();
			}
		}
	}

	public void name(Open shader, int number, String name)
			throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null || !StateFile.replace(
					new File(place, file(NAME, number)),
					name.getBytes(StandardCharsets.UTF_8))) {
				throw unwritable();
			}
		}
	}

	/** The state's picture, as it was set, or null. */
	public byte[] picture(Open shader, int number) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			return place != null ? StateFile.read(
					new File(place, file(SHOT, number))) : null;
		}
	}

	public void setPicture(Open shader, int number, byte[] picture)
			throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null || !StateFile.replace(
					new File(place, file(SHOT, number)), picture)) {
				throw unwritable();
			}
		}
	}

	/** Where a file of a shader is in its copy. */
	public interface Places {
		ProjectPath of(ProjectPath file);
	}

	/**
	 * What the state that runs of from keeps is kept of shader in to as
	 * well, a copy of it, under the names of the copy's files. Nothing where
	 * something is kept of shader already: it is another one's.
	 */
	public void copyRunning(Open from, KeptStore to, Open shader, Places at)
			throws IOException {
		// Nothing is written of from meanwhile: what its list names stays.
		synchronized (store.lock()) {
			copy(from, to, shader, at);
		}
	}

	/**
	 * The files at and under from were copied to to: each shader among them
	 * goes on in its copy with what its state that runs keeps. One that
	 * fails stops no other. The lock is let go between two, as what runs is
	 * written meanwhile.
	 */
	public void copyBeside(ProjectPath from, ProjectPath to)
			throws IOException {
		if (store.enter() != null) {
			throw unwritable();
		}
		var copied = new Journal.Move(from, to);
		IOException failed = null;
		for (File place : places.all()) {
			ProjectPath shader = ShaderPlaces.shader(place);
			if (shader != null && copied.touches(shader)) {
				try {
					copyRunning(open(shader), this,
							open(copied.moved(shader)),
							file -> renamed(file, from, to));
				} catch (IOException e) {
					failed = e;
				}
			}
		}
		if (failed != null) {
			throw failed;
		}
	}

	private void copy(Open from, KeptStore to, Open shader, Places at)
			throws IOException {
		var values = read(from).values();
		if (values.isEmpty() || to.size(shader) > 0) {
			return;
		}
		Map<String, Value> named = new LinkedHashMap<>();
		for (var value : values.entrySet()) {
			String name = value.getKey();
			int end = name.indexOf('\n');
			var file = ProjectPath.parse(name.substring(0, end));
			named.put((file.isSuccess() ? at.of(file.value()).toString()
					: name.substring(0, end)) + name.substring(end),
					value.getValue());
		}
		IOException[] failed = {null};
		to.write(shader, named, value -> {
			try {
				return bytes(from, value);
			} catch (IOException e) {
				failed[0] = e;
				return null;
			}
		});
		if (failed[0] != null) {
			throw failed[0];
		}
	}

	/** Bytes all states of shader take, as they lie on the storage. */
	public long size(Open shader) {
		synchronized (store.lock()) {
			long size = 0;
			for (File file : files(stored(shader))) {
				size += file.length();
			}
			return size;
		}
	}

	// The folder of shader, made if it was not there; null when the shader is
	// gone.
	private File make(Open shader) throws IOException {
		// What was not followed yet would later take the place of this.
		ProjectPath path = store.now(shader.file);
		if (path == null) {
			return null;
		}
		File place = store.enter() == null ? places.make(path) : null;
		if (place == null) {
			throw unwritable();
		}
		return place;
	}

	private File stored(Open shader) {
		ProjectPath path = store.now(shader.file);
		return path != null ? places.stored(path) : null;
	}

	private static IOException unwritable() {
		return new IOException("the app's storage cannot be written");
	}

	private static File[] files(File place) {
		File[] files = place != null ? place.listFiles() : null;
		return files != null ? files : new File[0];
	}

	private static String file(String kind, int number) {
		return number == 1 ? kind : kind + "-" + number;
	}

	// The number of the file of kind, or 0 when it is another.
	private static int number(String file, String kind) {
		if (file.equals(kind)) {
			return 1;
		}
		if (file.startsWith(kind + "-")) {
			try {
				return Integer.parseInt(file.substring(kind.length() + 1));
			} catch (NumberFormatException e) {
				// One that was being written.
			}
		}
		return 0;
	}

	private static boolean isList(String file) {
		for (String kind : LISTS) {
			if (number(file, kind) > 0) {
				return true;
			}
		}
		return false;
	}

	// A "now" that cannot be understood throws, as writing into the first
	// state then would take the place of what it keeps.
	private static int running(File place) throws IOException {
		byte[] now = StateFile.read(new File(place, NOW));
		if (now == null) {
			return 1;
		}
		try {
			int number = Integer.parseInt(
					new String(now, StandardCharsets.US_ASCII));
			if (number > 0) {
				return number;
			}
		} catch (NumberFormatException e) {
			// As below.
		}
		throw new IOException("which state runs cannot be read");
	}

	private static Kept read(File place, String name) throws IOException {
		byte[] list = StateFile.read(new File(place, name));
		return list != null ? parse(list)
				: new Kept(new LinkedHashMap<>(), false);
	}

	// Of a list as list() writes it, wherever it comes from.
	static Kept parse(byte[] list) {
		Map<String, Value> values = new LinkedHashMap<>();
		try (var in = new DataInputStream(new ByteArrayInputStream(list))) {
			String said = in.readUTF();
			byte[] body = StateFile.read(in, in.available());
			var data = new DataInputStream(new ByteArrayInputStream(body));
			if (!said.equals(ProjectFiles.revision(body)) ||
					data.readInt() != VERSION) {
				return new Kept(values, true);
			}
			for (int i = data.readInt(); i > 0; --i) {
				String kind = data.readUTF();
				values.put(data.readUTF(), new Value(data.readUTF(),
						data.readInt()));
				if (!kind.equals(PICTURE)) {
					return new Kept(new LinkedHashMap<>(), true);
				}
			}
			return new Kept(values, false);
		} catch (IOException e) {
			return new Kept(new LinkedHashMap<>(), true);
		}
	}

	private static void list(File place, String name,
			Map<String, Value> values) throws IOException {
		if (!StateFile.replace(new File(place, name), serialize(values))) {
			throw new IOException("the app's storage cannot be written");
		}
	}

	static byte[] serialize(Map<String, Value> values) throws IOException {
		var body = new ByteArrayOutputStream();
		var data = new DataOutputStream(body);
		data.writeInt(VERSION);
		data.writeInt(values.size());
		for (Map.Entry<String, Value> value : values.entrySet()) {
			data.writeUTF(PICTURE);
			data.writeUTF(value.getKey());
			data.writeUTF(value.getValue().content);
			data.writeInt(value.getValue().length);
		}
		var list = new ByteArrayOutputStream();
		var out = new DataOutputStream(list);
		out.writeUTF(ProjectFiles.revision(body.toByteArray()));
		body.writeTo(out);
		return list.toByteArray();
	}

	// Deletes what no list names; nothing while one of them cannot be read.
	// Never fails: what was to be said is said by then.
	private static void clean(File place) {
		Set<String> named = new HashSet<>();
		File[] files = files(place);
		for (File file : files) {
			if (isList(file.getName())) {
				try {
					for (Value value : read(place, file.getName()).values
							.values()) {
						named.add(value.content);
					}
				} catch (IOException e) {
					return;
				}
			}
		}
		for (File file : files) {
			if (file.getName().startsWith(LARGE) &&
					!named.contains(file.getName())) {
				file.delete();
			}
		}
	}

	private static void pack(byte[] bytes, OutputStream out)
			throws IOException {
		var deflater = new Deflater(Deflater.BEST_SPEED);
		try {
			var packed = new DeflaterOutputStream(out, deflater, BUFFER);
			packed.write(bytes);
			packed.finish();
		} finally {
			deflater.end();
		}
	}

	/**
	 * values under the names they have once from is called to: what is
	 * under a name another one gets is of a file that is gone.
	 */
	public static <T> Map<String, T> renamed(Map<String, T> values,
			ProjectPath from, ProjectPath to) {
		Map<String, T> renamed = new LinkedHashMap<>();
		Set<String> moved = new HashSet<>();
		for (Map.Entry<String, T> value : values.entrySet()) {
			String name = value.getKey();
			int end = name.indexOf('\n');
			var file = ProjectPath.parse(name.substring(0, end));
			String now = file.isSuccess() ? renamed(file.value(), from, to) +
					name.substring(end) : name;
			if (!now.equals(name)) {
				moved.add(now);
			} else if (moved.contains(now)) {
				continue;
			}
			// To the end, where it is in values.
			renamed.remove(now);
			renamed.put(now, value.getValue());
		}
		return renamed;
	}

	/** Where file is once from is called to. */
	public static ProjectPath renamed(ProjectPath file, ProjectPath from,
			ProjectPath to) {
		var moved = new Journal.Move(from, to).moved(file);
		return moved != null ? moved : file;
	}

	@Override
	public boolean follow(Journal.Move move) {
		boolean followed = places.follow(move);
		// What a deleted pass kept waits, as it may come back.
		for (File place : move.to() != null ? places.all() : new File[0]) {
			try {
				for (File file : files(place)) {
					String list = file.getName();
					if (!isList(list)) {
						continue;
					}
					Kept kept = read(place, list);
					var renamed = renamed(kept.values, move.from(),
							move.to());
					if (!renamed.keySet().equals(kept.values.keySet())) {
						list(place, list, renamed);
					}
				}
			} catch (IOException e) {
				followed = false;
			}
		}
		return followed;
	}
}
