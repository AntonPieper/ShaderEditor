package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.DataFormatException;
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
 * replaced in one rename. Beside a list there can be "earlier", its earlier
 * pictures (Earlier), "name" and "shot", its picture, and "deleted", what a
 * deleted list was until nobody can undo that. The list says of what kind
 * each entry is: named values and the clocks can be more kinds. The bytes
 * lie beside the lists, each in a file named by its content, written before
 * a list names it and deleted once none does: states share what they have
 * alike. Of a world (KeptWorld) the list names one file, which names a file
 * for every page of it. What keep=shared marks is in one more list, "shared",
 * which belongs to no state: its names end in SHARED. The last seconds of a
 * state (Seconds) are a file a step, "step1.17" for the state 1, written as the app is left.
 * "thumb1.<hash>" is a small picture of the bytes that hash is of, held by the
 * list of state 1 or by one of its earlier pictures.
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

	/**
	 * What happened since the write before, for the earlier pictures: at now
	 * (the clock on the wall, which may have been set back), the picture
	 * changed for run milliseconds, the one before stood until stoodUntil
	 * (0: it was still changing), and handAt is when something first came in
	 * from a hand (0: nothing).
	 */
	public record Since(long now, long run, long stoodUntil, long handAt) {
		public static Since nothing() {
			return new Since(System.currentTimeMillis(), 0, 0, 0);
		}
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
	private static final String EARLIER = "earlier";
	private static final String NAME = "name";
	private static final String SHOT = "shot";
	private static final String DELETED = "deleted";
	private static final String NOW = "now";
	// There while nobody has touched the state since it was begun.
	private static final String NEW = "new";
	private static final String STEP = "step";
	private static final String THUMB = "thumb";
	// What all states have in common.
	private static final String COMMON = "shared";
	// Those that name bytes, beside EARLIER.
	private static final String[] LISTS = {LIST, DELETED, COMMON};
	/** How a name ends that all states of a shader share. */
	public static final String SHARED = "\nshared";
	// The kinds of entries there are.
	private static final String PICTURE = "picture";
	private static final String WORLD = "world";
	private static final String LARGE = "p-";
	private static final int VERSION = 1;

	private static final int BUFFER = 1 << 14;
	// So many files are deleted before the lock is let go.
	private static final int SOME = 256;
	// More than the largest picture takes.
	private static final long ROOM = 1 << 25;
	// What a world that grows leaves to the phone.
	private static final long SPARE = 1 << 30;
	static final Full FREE = (place, bytes) -> place.getUsableSpace() < bytes;

	/** Whether the storage that place is on has less than bytes free. */
	interface Full {
		boolean is(File place, long bytes);
	}

	/** What runs was never written, for lack of room. */
	public static final class NoRoom extends IOException {
		/** What waits to be written. */
		public final long bytes;

		public NoRoom(long bytes) {
			this.bytes = bytes;
		}
	}

	/** A state takes more than a file to be sent may have. */
	public static final class TooLarge extends IOException {
		/** Of all that would be sent of the state, each piece once. */
		public final long bytes;
		/** Whether it is the number of its pages rather than its size. */
		public final boolean parts;

		private TooLarge(long bytes) {
			super("the state is too large to be sent");
			this.bytes = bytes;
			parts = bytes <= SharedState.MOST_STATE;
		}
	}

	/** Written by a newer app: it is left as it is. */
	static final class Newer extends IOException {
		private Newer() {
			super("what is kept is of a newer app");
		}
	}

	/** A shader that runs, wherever its file goes meanwhile. */
	public static final class Open {
		private final PictureStore.Open file;

		private Open(PictureStore.Open file) {
			this.file = file;
		}
	}

	// Files found not to hold what their name says, which the next write of
	// that content writes over: deleted, the earlier pictures that name them
	// would go. Of the process, as each caller has a KeptStore of its own.
	private static final Set<String> DAMAGED =
			Collections.synchronizedSet(new HashSet<String>());

	private final ShaderPlaces places;
	// Null for the follower itself.
	private final PictureStore store;
	private final Full full;

	/** store is null for the follower itself. */
	KeptStore(File folder, PictureStore store) {
		this(folder, store, FREE);
	}

	KeptStore(File folder, PictureStore store, Full full) {
		places = new ShaderPlaces(new File(folder, FOLDER), store);
		this.store = store;
		this.full = full;
	}

	/** Whether a world may go on to land nobody has seen. */
	public boolean hasRoom() {
		return !lacks(SPARE);
	}

	/** Whether fewer than bytes are free. */
	public boolean lacks(long bytes) {
		File there = store.folder();
		while (!there.exists() && there.getParentFile() != null) {
			there = there.getParentFile();
		}
		return full.is(there, bytes);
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
			// A copy's own list has what is shared too, and is the newer.
			common.values.keySet().removeAll(own.values.keySet());
			own.values.putAll(common.values);
			return new Kept(own.values, own.damaged || common.damaged);
		}
	}

	/** Null when they are gone or are not what the list says. */
	public byte[] bytes(Open shader, Value value) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			if (place == null) {
				return null;
			}
			File file = new File(place, value.content);
			byte[] bytes = unpack(file, value);
			if (bytes == null && file.isFile()) {
				DAMAGED.add(file.getPath());
			}
			return bytes;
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
			return unpacked(in, value);
		} finally {
			inflater.end();
		}
	}

	// Null where the packing in is broken or holds something else.
	static byte[] unpacked(InputStream in, Value value) throws IOException {
		try {
			byte[] bytes = new byte[value.length];
			new DataInputStream(in).readFully(bytes);
			return value.equals(Value.of(bytes)) ? bytes : null;
		} catch (EOFException | ZipException e) {
			return null;
		} catch (IOException e) {
			// Android 6 says broken packing like this.
			if (e.getCause() instanceof DataFormatException) {
				return null;
			}
			throw e;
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
						!= values.size() || !hasPages(place, values)) {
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

	private static boolean hasPages(File place, Map<String, Value> values)
			throws IOException {
		Set<String> pages = new HashSet<>();
		nameAll(place, pages, values);
		for (String page : pages) {
			if (!new File(place, page).isFile()) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Which state holds what arrived, the one that ran, whether it is new,
	 * and its name, or null.
	 */
	public record Arrived(int number, int ran, boolean added, String name) {
	}

	// One arrives at a time: a screen made again starts over what the one
	// before still does, and is to find it there.
	private static final Object ARRIVING = new Object();

	/**
	 * A state from elsewhere: the one that holds the same already, of
	 * several the one that runs, else a new one. The one that runs stays. fresh: the shader is new, so that
	 * what arrives is its first state. What runs is written meanwhile: the
	 * lock is let go after each piece, and the pieces stay until the list,
	 * which comes last, names them.
	 */
	public Arrived arrive(Open shader, Map<String, Value> values, Bytes bytes,
			String name, byte[] shot, boolean fresh) throws IOException {
		synchronized (ARRIVING) {
			int ran;
			ShaderPlaces.Pin pin;
			synchronized (store.lock()) {
				ran = running(shader);
				State same = null;
				for (State state : states(shader)) {
					// What waits under other names beside it says nothing.
					if ((same == null || state.number() == ran) &&
							values(shader, state.number()).entrySet()
									.containsAll(values.entrySet())) {
						same = state;
					}
				}
				if (same != null) {
					return new Arrived(same.number(), ran, false, same.name());
				}
				File place = make(shader);
				if (place == null) {
					throw unwritable();
				}
				pin = ShaderPlaces.pin(place);
			}
			try {
				Set<Value> pieces = new LinkedHashSet<>();
				for (var one : values.entrySet()) {
					var world = KeptWorld.isWorld(one.getKey())
							? KeptWorld.parse(bytes.of(one.getValue())) : null;
					if (world != null) {
						pieces.addAll(world.pages().values());
					}
					pieces.add(one.getValue());
				}
				for (Value piece : pieces) {
					byte[] all = bytes.of(piece);
					if (all == null) {
						throw unwritable();
					}
					synchronized (store.lock()) {
						if (make(shader) == null) {
							throw unwritable();
						}
						pin.hold(piece.content);
						put(pin.place, piece, value -> all, values);
					}
				}
				synchronized (store.lock()) {
					ran = running(shader);
					int number = fresh && isEmpty(shader) ? ran : next(shader);
					add(shader, number, values, bytes, name, shot);
					return new Arrived(number, ran, true, name);
				}
			} finally {
				letGo(pin);
			}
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
			for (String kind : new String[]{LIST, EARLIER, NAME, SHOT, NEW}) {
				StateFile.remove(new File(place, file(kind, number)));
			}
			removeSteps(place, number);
			removeThumbs(place, number);
			clean(place);
		}
	}

	/**
	 * What the state number keeps under one of names, as it is now, with its
	 * name (called where it has none of its own) and picture. Its files stay
	 * until it is discarded. Counted as SharedState does when it arrives, by
	 * the pictures as they are, not as the storage packs them.
	 */
	public SharedState.Outgoing pin(Open shader, int number,
			Set<String> names, String called) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			if (place == null) {
				throw unwritable();
			}
			Map<String, Value> values = new LinkedHashMap<>();
			Set<Value> sent = new HashSet<>();
			boolean parts = false;
			for (var value : read(place, file(LIST, number)).values()
					.entrySet()) {
				if (!names.contains(KeptWorld.among(names, value.getKey()))) {
					continue;
				}
				values.put(value.getKey(), value.getValue());
				sent.add(value.getValue());
				var world = KeptWorld.isWorld(value.getKey())
						? world(place, value.getValue()) : null;
				if (world != null) {
					sent.addAll(world.pages().values());
					parts |= world.pages().size() > SharedState.MOST_PAGES;
				}
			}
			long all = 0;
			for (Value value : sent) {
				all += value.length();
			}
			if (parts || all > SharedState.MOST_STATE || sent.size() >
					SharedState.MOST_PICTURES + SharedState.MOST_PAGES) {
				throw new TooLarge(all);
			}
			byte[] name = StateFile.read(new File(place, file(NAME, number)));
			byte[] shot = StateFile.read(new File(place, file(SHOT, number)));
			return new SharedState.Outgoing(values,
					new Pinned(place, sent, all), name != null
					? new String(name, StandardCharsets.UTF_8) : called, shot);
		}
	}

	/** Files that stay until release(), while their shader does. */
	public final class Pinned {
		// What an entry of a ZIP takes beside its bytes, twice its name.
		private static final int ENTRY = 512;
		private final ShaderPlaces.Pin pin;
		private final long all;
		private volatile long read;

		private Pinned(File place, Set<Value> values, long all) {
			pin = ShaderPlaces.pin(place);
			for (Value value : values) {
				pin.hold(value.content);
			}
			this.all = all;
		}

		/** Null where they are gone or damaged. */
		byte[] bytes(Value value) throws IOException {
			synchronized (store.lock()) {
				read += value.length;
				return unpack(new File(pin.place, value.content), value);
			}
		}

		/** How much of it was read, of 100. */
		public int percent() {
			// The list of a world's pages is read twice.
			return (int) Math.min(100, 100 * read / Math.max(1, all));
		}

		/** The bytes a ZIP of it takes where there is no room, else 0. */
		public long lacks() {
			synchronized (store.lock()) {
				long bytes = 0;
				for (String file : pin.files) {
					bytes += new File(pin.place, file).length() + ENTRY;
				}
				return full.is(pin.place, bytes) ? bytes : 0;
			}
		}

		/** Deletes what nothing names by now: not on the main thread. */
		public void release() {
			letGo(pin);
		}
	}

	private void letGo(ShaderPlaces.Pin pin) {
		synchronized (store.lock()) {
			ShaderPlaces.release(pin);
		}
		sweep(pin.place);
	}

	// A world can leave thousands of files: the lock is let go between some
	// of them, for what runs.
	private void sweep(File place) {
		for (boolean more = true; more; ) {
			File[] files = files(place);
			synchronized (store.lock()) {
				more = clean(place, files, SOME);
			}
		}
	}

	/** Deletes what an ended process left: files that no list names. */
	void sweep() {
		for (File place : places.all()) {
			sweep(place);
		}
	}

	/**
	 * All of values, in place of what the state that runs kept. Returns those
	 * it holds now: without the ones whose bytes are nowhere. Null when the
	 * shader is gone.
	 */
	public Map<String, Value> write(Open shader,
			Map<String, Value> values, Bytes bytes) throws IOException {
		return write(shader, values, bytes, Since.nothing());
	}

	/**
	 * since: what the earlier pictures are to say of the one before, null of a
	 * wallpaper's copy: that has none, nor states, so what is shared is in the
	 * one list and of the same moment.
	 */
	public Map<String, Value> write(Open shader, Map<String, Value> values,
			Bytes bytes, Since since) throws IOException {
		// One at a time, as a world has many: who reads one, such as the
		// window that moves on, waits for none but that.
		for (var one : values.entrySet()) {
			var world = KeptWorld.isWorld(one.getKey())
					? KeptWorld.parse(bytes.of(one.getValue())) : null;
			for (Value page : world != null ? world.pages().values()
					: List.<Value>of()) {
				byte[] all = bytes.of(page);
				synchronized (store.lock()) {
					File place = all != null ? make(shader) : null;
					if (place != null) {
						put(place, page, value -> all, values);
					}
				}
			}
		}
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null) {
				return null;
			}
			if (since == null) {
				var all = write(place, file(LIST, running(place)), values,
						bytes);
				if (new File(place, COMMON).delete()) {
					clean(place);
				}
				return all;
			}
			Map<String, Value> common = part(values, true);
			// Else there is none to replace.
			if (!common.isEmpty() || new File(place, COMMON).isFile()) {
				common = write(place, COMMON, common, bytes);
			}
			common.putAll(write(place, file(LIST, running(place)),
					part(values, false), bytes, since, running(place)));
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

	private Map<String, Value> write(File place, int number,
			Map<String, Value> values, Bytes bytes) throws IOException {
		return write(place, file(LIST, number), part(values, false), bytes,
				Since.nothing(), number);
	}

	private Map<String, Value> write(File place, String list,
			Map<String, Value> values, Bytes bytes) throws IOException {
		return write(place, list, values, bytes, null, 0);
	}

	// since: null where no earlier picture is kept of the list, as of what is
	// shared.
	private Map<String, Value> write(File place, String list,
			Map<String, Value> values, Bytes bytes, Since since,
			int number) throws IOException {
		Map<String, Value> whole = new LinkedHashMap<>();
		for (Map.Entry<String, Value> entry : values.entrySet()) {
			Value value = entry.getValue();
			if (KeptWorld.isWorld(entry.getKey())) {
				// Its pages first. One that is nowhere is new land again.
				byte[] all = bytes.of(value);
				var world = all != null ? KeptWorld.parse(all)
						: world(place, value);
				Set<String> there = new HashSet<>();
				for (File file : files(place)) {
					there.add(file.getName());
				}
				for (Value page : world != null ? world.pages().values()
						: List.<Value>of()) {
					if (!there.contains(page.content) || DAMAGED.contains(
							new File(place, page.content).getPath())) {
						put(place, page, bytes, values);
					}
				}
			}
			if (put(place, value, bytes, values)) {
				whole.put(entry.getKey(), value);
			}
		}
		if (since != null) {
			try {
				remember(place, number, whole, since);
			} catch (IOException e) {
				// The past cannot be read now: it stays as it is.
			}
		}
		list(place, list, whole);
		clean(place);
		return whole;
	}

	// Whether the bytes of value are there now, else they are nowhere.
	private boolean put(File place, Value value, Bytes bytes,
			Map<String, Value> values) throws IOException {
		File file = new File(place, value.content);
		// One that is there is whole, as it was named in one rename, unless
		// it was found damaged since.
		if (file.isFile() && !DAMAGED.contains(file.getPath())) {
			return true;
		}
		byte[] all = bytes.of(value);
		if (all == null) {
			return file.isFile();
		}
		if (!replace(place, file, out -> pack(all, out), values)) {
			// What was written of it before may be the room it lacks.
			clean(place);
			throw unwritable();
		}
		DAMAGED.remove(file.getPath());
		return true;
	}

	// As StateFile.replace(), but where the storage is full earlier pictures
	// go until there is room: what runs matters more. The bytes of needed
	// stay, which no list may name yet. A world takes no room of others: it
	// grows without end.
	private boolean replace(File place, File file, StateFile.Content content,
			Map<String, Value> needed) throws IOException {
		while (!StateFile.replace(file, content)) {
			if (!full.is(place, ROOM) || KeptWorld.isIn(needed.keySet()) ||
					!forget(place, needed)) {
				return false;
			}
		}
		return true;
	}

	// Deletes the bytes of one earlier picture, of the shader in place if it
	// has any, the one left last. It is still named, as a full storage takes
	// no new list: see past().
	private boolean forget(File place, Map<String, Value> needed)
			throws IOException {
		List<File> all = new ArrayList<>(Arrays.asList(places.all()));
		all.remove(place);
		all.add(0, place);
		// The last seconds first: they are the least.
		for (File each : all) {
			boolean freed = false;
			for (File file : files(each)) {
				if (file.getName().startsWith(STEP)) {
					freed |= file.delete();
				}
			}
			if (freed) {
				return true;
			}
		}
		for (File each : all) {
			for (File file : files(each)) {
				if (number(file.getName(), EARLIER) == 0) {
					continue;
				}
				Set<String> named = named(each, file);
				if (each.equals(place)) {
					name(named, needed);
				}
				Earlier earlier = past(file);
				for (var it = earlier.shots.iterator(); it.hasNext(); ) {
					var shot = it.next();
					if (shot.holdsWorld()) {
						name(named, shot);
						it.remove();
					}
				}
				while (!earlier.shots.isEmpty()) {
					var gone = earlier.dropWeakest(System.currentTimeMillis());
					Set<String> contents = new HashSet<>();
					name(contents, gone);
					contents.removeAll(named);
					contents.removeAll(ShaderPlaces.pinned(each));
					for (var shot : earlier.shots) {
						Set<String> others = new HashSet<>();
						name(others, shot);
						contents.removeAll(others);
					}
					boolean freed = false;
					for (String content : contents) {
						freed |= new File(each, content).delete();
					}
					if (freed) {
						return true;
					}
				}
			}
		}
		return false;
	}

	// The earlier pictures in file, without those whose bytes are gone.
	private static Earlier past(File file) throws IOException {
		Earlier earlier = Earlier.read(file);
		for (var it = earlier.shots.iterator(); it.hasNext(); ) {
			Set<String> contents = new HashSet<>();
			name(contents, it.next());
			for (String content : contents) {
				if (!new File(file.getParentFile(), content).isFile()) {
					it.remove();
					break;
				}
			}
		}
		return earlier;
	}

	// What the list of number held and whole does not stays as an earlier
	// picture. One that cannot be written is given up: what runs matters more.
	private static void remember(File place, int number,
			Map<String, Value> whole, Since since) throws IOException {
		File list = new File(place, file(LIST, number));
		File file = new File(place, file(EARLIER, number));
		// The first write of all replaces nothing.
		if (!list.isFile() && !file.isFile()) {
			return;
		}
		Kept before = read(place, list.getName());
		if (before.values().equals(whole)) {
			return;
		}
		Earlier earlier = past(file);
		// The first picture of all: it was written, and got, when the list
		// was. With no time of arriving, what stood would count from 1970.
		if (earlier.when == 0) {
			long written = list.lastModified();
			earlier.put(written, written);
		}
		earlier.replaced(before.values(), !before.values().isEmpty() &&
				!whole.values().containsAll(before.values().values()), since);
		thin(place, number, earlier, whole, since.now());
		StateFile.replace(file, earlier.serialize());
	}

	private static void thin(File place, int number, Earlier earlier,
			Map<String, Value> current, long now) throws IOException {
		// By list of pages: what those take that the world of now lacks.
		Map<Value, Long> beside = new LinkedHashMap<>();
		Set<String> present = new HashSet<>();
		if (KeptWorld.isIn(current.keySet())) {
			nameAll(place, present, current);
		}
		for (var shot : earlier.shots) {
			for (var one : shot.values.entrySet()) {
				if (!KeptWorld.isWorld(one.getKey()) || shot.left || shot.was) {
					continue;
				}
				var world = world(place, one.getValue());
				long bytes = 0;
				for (Value page : world != null ? world.pages().values()
						: List.<Value>of()) {
					bytes += present.contains(page.content) ? 0
							: new File(place, page.content).length();
				}
				beside.put(one.getValue(), bytes);
			}
		}
		earlier.thin(current, now,
				value -> new File(place, value.content).length(),
				values -> {
					long bytes = thumb(place, number, values).length();
					for (Value value : values.values()) {
						Long pages = beside.get(value);
						bytes += pages != null ? pages : 0;
					}
					return bytes;
				});
	}

	/** An earlier picture of the state that runs. */
	public record Picture(int id, long when, long stood, boolean left,
			Map<String, Value> values) {
	}

	/** The earlier pictures of the state that runs, the newest first. */
	public List<Picture> earlier(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			return place != null ? pictures(past(new File(place,
					file(EARLIER, running(place)))),
					System.currentTimeMillis()) : new ArrayList<>();
		}
	}

	static List<Picture> pictures(Earlier earlier, long now) {
		List<Picture> pictures = new ArrayList<>();
		for (int i = earlier.shots.size() - 1; i >= 0; --i) {
			var shot = earlier.shots.get(i);
			Map<String, Value> values = new LinkedHashMap<>(shot.values);
			if (shot.common != null && shot.restarted) {
				values.putAll(shot.common);
			}
			pictures.add(new Picture(shot.id, shot.when, shot.stoodAt(now),
					shot.left, values));
		}
		return pictures;
	}

	/**
	 * Restart: what the state that runs keeps stays as the picture that was
	 * left, and nothing is kept of it now. again: a Restart while the one
	 * before can be undone, so that one stays marked.
	 */
	public void leave(Open shader, boolean again) throws IOException {
		synchronized (store.lock()) {
			File place = store.enter() == null ? stored(shader) : null;
			if (place == null) {
				return;
			}
			int running = running(place);
			File list = new File(place, file(LIST, running));
			File common = new File(place, COMMON);
			if (!list.isFile() && !common.isFile()) {
				return;
			}
			File file = new File(place, file(EARLIER, running));
			Earlier earlier = past(file);
			long now = System.currentTimeMillis();
			boolean marked = !again || earlier.left() == null;
			Map<String, Value> values = read(place, list.getName()).values();
			if (marked || !values.isEmpty()) {
				var shot = earlier.add(values,
						marked ? read(place, COMMON).values() : null,
						now, 0, 0, marked);
				if (marked) {
					for (var other : earlier.shots) {
						other.restarted = false;
					}
					shot.restarted = true;
				}
			}
			earlier.put(now, now);
			thin(place, running, earlier, new LinkedHashMap<>(), now);
			byte[] bytes = earlier.serialize();
			if (!replace(place, file, out -> out.write(bytes), Map.of()) ||
					!StateFile.remove(list) || !StateFile.remove(common)) {
				throw unwritable();
			}
			clean(place);
		}
	}

	/** The files of the last seconds of the state that runs, oldest first. */
	public List<byte[]> seconds(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			List<byte[]> steps = new ArrayList<>();
			if (place != null) {
				for (File file : steps(place, running(place)).values()) {
					byte[] bytes = StateFile.read(file);
					if (bytes != null) {
						steps.add(bytes);
					}
				}
			}
			return steps;
		}
	}

	/**
	 * Of the state that runs, only the steps of ids stay, and fresh are
	 * written, by their id. A crash can leave one cut short, which ends the
	 * steps there (Seconds.read()).
	 */
	public void saveSeconds(Open shader, List<Integer> ids,
			Map<Integer, byte[]> fresh) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null) {
				throw unwritable();
			}
			int running = running(place);
			Set<Integer> kept = new HashSet<>(ids);
			for (var step : steps(place, running).entrySet()) {
				if (!kept.contains(step.getKey())) {
					step.getValue().delete();
				}
			}
			for (var one : fresh.entrySet()) {
				if (!StateFile.replace(new File(place,
						STEP + running + "." + one.getKey()), one.getValue(),
						false)) {
					throw unwritable();
				}
			}
		}
	}

	private static void removeThumbs(File place, int number) {
		String start = THUMB + number + ".";
		for (File file : files(place)) {
			if (file.getName().startsWith(start)) {
				file.delete();
			}
		}
	}

	// Those of pictures that no list and no earlier one holds any more.
	private static void cleanThumbs(File place) throws IOException {
		Map<Integer, Set<String>> known = new LinkedHashMap<>();
		for (File file : files(place)) {
			String name = file.getName();
			int dot = name.indexOf('.');
			if (!name.startsWith(THUMB) || dot < 0 || name.endsWith(".tmp")) {
				continue;
			}
			int number;
			try {
				number = Integer.parseInt(
						name.substring(THUMB.length(), dot));
			} catch (NumberFormatException e) {
				continue;
			}
			Set<String> keys = known.get(number);
			if (keys == null) {
				keys = new HashSet<>();
				File list = new File(place, file(LIST, number));
				if (list.isFile()) {
					keys.add(shown(read(place, list.getName()).values()));
				}
				for (var shot : Earlier.read(new File(place,
						file(EARLIER, number))).shots) {
					keys.add(shown(shot.values));
				}
				known.put(number, keys);
			}
			if (!keys.contains(name.substring(dot + 1))) {
				file.delete();
			}
		}
	}

	// What a small picture is filed under: the bytes it shows, whatever they
	// are called and whatever list holds them. So it can neither get lost
	// where they move nor show others.
	private static String shown(Map<String, Value> values) {
		var contents = new TreeSet<String>();
		for (Value value : part(values, false).values()) {
			contents.add(value.content);
		}
		return Value.of(contents.toString().getBytes(StandardCharsets.UTF_8))
				.content;
	}

	/** The small picture of what the state that runs holds now. */
	public void setThumb(Open shader, byte[] picture) throws IOException {
		synchronized (store.lock()) {
			File place = make(shader);
			if (place == null) {
				throw unwritable();
			}
			int running = running(place);
			File list = new File(place, file(LIST, running));
			if (list.isFile() && !StateFile.replace(thumb(place, running,
					read(place, list.getName()).values()), picture, false)) {
				throw unwritable();
			}
		}
	}

	/** Whether what the state that runs holds now has its small picture. */
	public boolean hasThumb(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			if (place == null) {
				return false;
			}
			int running = running(place);
			File list = new File(place, file(LIST, running));
			return list.isFile() && thumb(place, running,
					read(place, list.getName()).values()).isFile();
		}
	}

	/** The small picture of values in the state that runs, or null. */
	public byte[] thumb(Open shader, Map<String, Value> values)
			throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			return place != null ? StateFile.read(
					thumb(place, running(place), values)) : null;
		}
	}

	private static File thumb(File place, int number,
			Map<String, Value> values) {
		return new File(place, THUMB + number + "." + shown(values));
	}

	// The files of the steps of the state number, by their id.
	private static TreeMap<Integer, File> steps(File place, int number) {
		var steps = new TreeMap<Integer, File>();
		String start = STEP + number + ".";
		for (File file : files(place)) {
			String name = file.getName();
			if (name.startsWith(start)) {
				try {
					steps.put(Integer.parseInt(
							name.substring(start.length())), file);
				} catch (NumberFormatException e) {
					// One that was being written.
				}
			}
		}
		return steps;
	}

	private static void removeSteps(File place, int number) {
		for (File file : steps(place, number).values()) {
			file.delete();
		}
	}

	/** Undo of leave() or goBack(): back to the picture that was left. */
	public void undo(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			var left = place == null ? null : past(new File(place,
					file(EARLIER, running(place)))).left();
			if (left == null) {
				throw unwritable();
			}
			goBack(shader, left.id, true);
		}
	}

	/**
	 * The state that runs keeps the earlier picture id again, which keeps
	 * its own time. What it kept until then stays, marked as the one that
	 * was left. What is shared comes back only with the picture the last
	 * Restart left. Each step leaves all of both on the storage.
	 */
	public void goBack(Open shader, int id) throws IOException {
		goBack(shader, id, false);
	}

	private void goBack(Open shader, int id, boolean whole)
			throws IOException {
		synchronized (store.lock()) {
			File place = store.enter() == null ? stored(shader) : null;
			if (place == null) {
				throw unwritable();
			}
			int running = running(place);
			File file = new File(place, file(EARLIER, running));
			Earlier earlier = past(file);
			var target = earlier.shot(id);
			if (target == null) {
				throw unwritable();
			}
			var common = whole || target.restarted ? target.common : null;
			put(place, running, earlier, target.values, common, target.when,
					target.id);
		}
	}

	/**
	 * The state that runs keeps values, a picture of when that is no earlier
	 * one, such as of the last seconds. What it kept until then stays,
	 * marked as the one that was left. What is shared stays.
	 */
	public void goBack(Open shader, Map<String, Value> values, Bytes bytes,
			long when) throws IOException {
		synchronized (store.lock()) {
			File place = store.enter() == null ? stored(shader) : null;
			if (place == null) {
				throw unwritable();
			}
			Map<String, Value> own = part(values, false);
			for (var value : own.values()) {
				if (!put(place, value, bytes, own)) {
					throw unwritable();
				}
			}
			int running = running(place);
			put(place, running, past(new File(place, file(EARLIER, running))),
					own, null, when, -1);
		}
	}

	// id: the earlier picture that values are, -1 for none.
	private void put(File place, int running, Earlier earlier,
			Map<String, Value> values, Map<String, Value> common, long when,
			int id) throws IOException {
		File file = new File(place, file(EARLIER, running));
		File list = new File(place, file(LIST, running));
		long now = System.currentTimeMillis();
		if (list.isFile()) {
			earlier.add(read(place, list.getName()).values(),
					common != null ? read(place, COMMON).values() : null,
					earlier.when != 0 ? earlier.when : now, 0, 0, true);
			if (!StateFile.replace(file, earlier.serialize())) {
				throw unwritable();
			}
		}
		File shared = new File(place, COMMON);
		if (common != null && !(common.isEmpty() ? StateFile.remove(shared)
				: StateFile.replace(shared, serialize(common)))) {
			throw unwritable();
		}
		if (!StateFile.replace(list, serialize(values))) {
			throw unwritable();
		}
		// It is done: what fails now leaves it in the past too.
		if (id >= 0) {
			earlier.shots.remove(earlier.shot(id));
		}
		earlier.put(when, now);
		thin(place, running, earlier, values, now);
		StateFile.replace(file, earlier.serialize());
		clean(place);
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
			for (String kind : new String[]{LIST, EARLIER, DELETED, NAME, SHOT}) {
				last = Math.max(last, number(file.getName(), kind));
			}
		}
		return last + 1;
	}

	/**
	 * number runs from now on; one that has no list starts anew. What runs
	 * until then has to be written: its list stays, empty if there was
	 * none.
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
				for (String kind : new String[]{DELETED, EARLIER, NAME, SHOT, NEW}) {
					StateFile.remove(new File(place, file(kind, number)));
				}
				removeSteps(place, number);
				removeThumbs(place, number);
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
		copyRunning(from, to, shader, at, false);
	}

	/** still: of a world only the window, as it does not go on in to. */
	void copyRunning(Open from, KeptStore to, Open shader, Places at,
			boolean still) throws IOException {
		// Nothing is written of from meanwhile: what its list names stays.
		synchronized (store.lock()) {
			copy(from, to, shader, at, still);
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

	private void copy(Open from, KeptStore to, Open shader, Places at,
			boolean still) throws IOException {
		var values = read(from).values();
		if (values.isEmpty() || to.size(shader) > 0) {
			return;
		}
		if (!still && KeptWorld.isIn(values.keySet()) && !to.hasRoom()) {
			throw unwritable();
		}
		Map<String, Value> named = new LinkedHashMap<>();
		Map<Value, byte[]> windows = new LinkedHashMap<>();
		for (var value : values.entrySet()) {
			var kept = value.getValue();
			var world = still && KeptWorld.isWorld(value.getKey())
					? KeptWorld.parse(bytes(from, kept)) : null;
			if (world != null) {
				byte[] window = world.window().bytes();
				kept = Value.of(window);
				windows.put(kept, window);
			}
			named.put(renamed(value.getKey(), at), kept);
		}
		IOException[] failed = {null};
		to.write(shader, named, value -> {
			if (windows.containsKey(value)) {
				return windows.get(value);
			}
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

	/** Whether content is a name Value.of() gives, and no path. */
	static boolean isContent(String content) {
		return content.matches(LARGE + "[0-9a-f]{64}");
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
	static Kept parse(byte[] list) throws Newer {
		try (var data = opened(list)) {
			return new Kept(values(data), false);
		} catch (Newer e) {
			throw e;
		} catch (IOException e) {
			return new Kept(new LinkedHashMap<>(), true);
		}
	}

	// What sealed() was given; throws where file is not whole.
	static DataInputStream opened(byte[] file) throws IOException {
		var in = new DataInputStream(new ByteArrayInputStream(file));
		String said = in.readUTF();
		byte[] body = StateFile.read(in, in.available());
		var data = new DataInputStream(new ByteArrayInputStream(body));
		if (!said.equals(ProjectFiles.revision(body))) {
			throw new IOException("what is kept is damaged");
		} else if (data.readInt() != VERSION) {
			throw new Newer();
		}
		return data;
	}

	static byte[] sealed(ByteArrayOutputStream content) throws IOException {
		var body = new ByteArrayOutputStream();
		new DataOutputStream(body).writeInt(VERSION);
		content.writeTo(body);
		var file = new ByteArrayOutputStream();
		new DataOutputStream(file).writeUTF(
				ProjectFiles.revision(body.toByteArray()));
		body.writeTo(file);
		return file.toByteArray();
	}

	static Map<String, Value> values(DataInputStream data)
			throws IOException {
		Map<String, Value> values = new LinkedHashMap<>();
		for (int i = data.readInt(); i > 0; --i) {
			String kind = data.readUTF();
			if (!kind.equals(PICTURE) && !kind.equals(WORLD)) {
				throw new Newer();
			}
			values.put(data.readUTF(), new Value(data.readUTF(),
					data.readInt()));
		}
		return values;
	}

	private void list(File place, String name,
			Map<String, Value> values) throws IOException {
		byte[] list = serialize(values);
		if (!replace(place, new File(place, name), out -> out.write(list),
				values)) {
			throw unwritable();
		}
	}

	static byte[] serialize(Map<String, Value> values) throws IOException {
		var body = new ByteArrayOutputStream();
		write(new DataOutputStream(body), values);
		return sealed(body);
	}

	static void write(DataOutputStream data, Map<String, Value> values)
			throws IOException {
		data.writeInt(values.size());
		for (Map.Entry<String, Value> value : values.entrySet()) {
			data.writeUTF(KeptWorld.isWorld(value.getKey()) ? WORLD : PICTURE);
			data.writeUTF(value.getKey());
			data.writeUTF(value.getValue().content);
			data.writeInt(value.getValue().length);
		}
	}

	// Deletes what no list names and no pin holds; nothing while one of them
	// cannot be read.
	// Never fails: what was to be said is said by then.
	private static void clean(File place) {
		clean(place, files(place), Integer.MAX_VALUE);
	}

	// Of files, most at a time; returns whether there may be more.
	private static boolean clean(File place, File[] files, int most) {
		Set<String> named;
		try {
			cleanThumbs(place);
			named = named(place, null);
			named.addAll(ShaderPlaces.pinned(place));
		} catch (IOException e) {
			return false;
		}
		int gone = 0;
		for (File file : files) {
			if (file.getName().startsWith(LARGE) &&
					!named.contains(file.getName()) &&
					StateFile.remove(file) && ++gone == most) {
				return true;
			}
		}
		return false;
	}

	// The contents all lists in place name, but for the file besides.
	private static Set<String> named(File place, File besides)
			throws IOException {
		Set<String> named = new HashSet<>();
		for (File file : files(place)) {
			if (file.equals(besides)) {
				continue;
			} else if (isList(file.getName())) {
				nameAll(place, named, read(place, file.getName()).values);
			} else if (number(file.getName(), EARLIER) > 0) {
				for (var shot : Earlier.read(file).shots) {
					nameAll(place, named, shot.values);
					if (shot.common != null) {
						name(named, shot.common);
					}
				}
			}
		}
		return named;
	}

	private static void name(Set<String> named, Earlier.Shot shot) {
		name(named, shot.values);
		if (shot.common != null) {
			name(named, shot.common);
		}
	}

	// With the pages of worlds.
	private static void nameAll(File place, Set<String> named,
			Map<String, Value> values) throws IOException {
		for (var one : values.entrySet()) {
			if (!named.add(one.getValue().content) ||
					!KeptWorld.isWorld(one.getKey())) {
				continue;
			}
			var world = world(place, one.getValue());
			for (Value page : world != null ? world.pages().values()
					: List.<Value>of()) {
				named.add(page.content);
			}
		}
	}

	// Null where it is gone or damaged: then nothing can tell its pages.
	private static KeptWorld world(File place, Value value)
			throws IOException {
		return KeptWorld.parse(unpack(new File(place, value.content), value));
	}

	private static void name(Set<String> named, Map<String, Value> values) {
		for (Value value : values.values()) {
			named.add(value.content);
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
			String now = renamed(name, file -> renamed(file, from, to));
			if (!now.equals(name)) {
				moved.add(now);
			} else if (moved.contains(KeptWorld.among(moved, now))) {
				continue;
			}
			// To the end, where it is in values. A world that had the name
			// may have its outputs in another order.
			renamed.remove(KeptWorld.among(renamed.keySet(), now));
			renamed.put(now, value.getValue());
		}
		return renamed;
	}

	/** name once its files are where at says: that of a world has several. */
	static String renamed(String name, Places at) {
		String[] lines = name.split("\n", -1);
		for (int i = 0; i < (KeptWorld.isWorld(name) ? lines.length : 1);
				i += 2) {
			var file = ProjectPath.parse(lines[i]);
			if (file.isSuccess()) {
				lines[i] = at.of(file.value()).toString();
			}
		}
		return String.join("\n", lines);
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
					if (number(list, EARLIER) > 0) {
						follow(file, move);
						continue;
					} else if (!isList(list)) {
						continue;
					}
					Kept kept = read(place, list);
					var renamed = renamed(kept.values, move.from(),
							move.to());
					if (!renamed.keySet().equals(kept.values.keySet())) {
						list(place, list, renamed);
					}
				}
			} catch (Newer e) {
				// It waits for its app under the names it has.
			} catch (IOException e) {
				followed = false;
			}
		}
		return followed;
	}

	private static void follow(File file, Journal.Move move)
			throws IOException {
		Earlier earlier = Earlier.read(file);
		boolean changed = false;
		for (var shot : earlier.shots) {
			changed |= follow(shot.values, move);
			if (shot.common != null) {
				changed |= follow(shot.common, move);
			}
		}
		if (changed && !StateFile.replace(file, earlier.serialize())) {
			throw unwritable();
		}
	}

	private static boolean follow(Map<String, Value> values,
			Journal.Move move) {
		var renamed = renamed(values, move.from(), move.to());
		if (renamed.keySet().equals(values.keySet())) {
			return false;
		}
		values.clear();
		values.putAll(renamed);
		return true;
	}
}
