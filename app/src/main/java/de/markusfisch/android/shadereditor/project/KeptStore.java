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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;

/**
 * What the shaders of one folder keep (keep=yes), in app data and never in
 * the folder, which may be somebody's Git. What a shader keeps are bytes
 * under names, each the file of a pass, a line end and what that calls it
 * with its type, such as "Pond/sand.frag\nheight 512x512 R16F". Of each
 * shader there is one list, replaced in one rename once all it names is
 * whole, so that all in it is of one frame, and a second one of what was
 * kept before Restart. The list says of what kind each entry is: named
 * values and the clocks can be more kinds. The bytes lie beside the lists,
 * each in a file named by its content, written before a list names it and
 * deleted once none does.
 */
public final class KeptStore implements PictureStore.Follower {
	/** Bytes, as the list names them: by their content. */
	public record Value(String content, int length) {
		public static Value of(byte[] bytes) {
			return new Value(LARGE + ProjectFiles.revision(bytes)
					.substring("sha256:".length()), bytes.length);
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
	private static final String ASIDE = "aside";
	// The only kind of entry there is.
	private static final String PICTURE = "picture";
	private static final String[] LISTS = {LIST, ASIDE};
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

	/** An IOException is the storage's: it may be readable later. */
	public Kept read(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			return place != null ? read(place, LIST)
					: new Kept(new LinkedHashMap<>(), false);
		}
	}

	/** Null when they are gone or are not what the list says. */
	public byte[] bytes(Open shader, Value value) throws IOException {
		synchronized (store.lock()) {
			File place = stored(shader);
			File file = new File(place, value.content);
			if (place == null || !file.isFile()) {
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
	}

	/**
	 * All of values, in place of what was kept of shader. Returns those it
	 * holds now: without the ones whose bytes are nowhere. Null when the
	 * shader is gone.
	 */
	public Map<String, Value> write(Open shader,
			Map<String, Value> values, Bytes bytes) throws IOException {
		synchronized (store.lock()) {
			// What was not followed yet would later take the place of this.
			ProjectPath path = store.now(shader.file);
			if (path == null) {
				return null;
			}
			File place = store.enter() == null ? places.make(path) : null;
			if (place == null) {
				throw new IOException("the app's storage cannot be written");
			}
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
						throw new IOException(
								"the app's storage cannot be written");
					}
				}
				whole.put(entry.getKey(), value);
			}
			list(place, LIST, whole);
			clean(place);
			return whole;
		}
	}

	/**
	 * What is kept of shader is what was kept before its Restart, in place
	 * of what was so far, and nothing is kept of it now. again: a Restart
	 * while the one before can be undone: what that put aside stays, and
	 * what is kept since goes.
	 */
	public void setAside(Open shader, boolean again) throws IOException {
		synchronized (store.lock()) {
			File place = store.enter() == null ? stored(shader) : null;
			File list = new File(place, LIST);
			if (place == null || !list.isFile()) {
				return;
			}
			File aside = new File(place, ASIDE);
			// In one rename: it is one or the other.
			if (!(again && aside.isFile() ? list.delete()
					: list.renameTo(aside))) {
				throw new IOException("the app's storage cannot be written");
			}
			clean(place);
		}
	}

	/** Undo: what went aside is kept again, in place of what is now. */
	public void back(Open shader) throws IOException {
		synchronized (store.lock()) {
			File place = store.enter() == null ? stored(shader) : null;
			if (place == null || !new File(place, ASIDE).renameTo(
					new File(place, LIST))) {
				throw new IOException("the app's storage cannot be written");
			}
			clean(place);
		}
	}

	private File stored(Open shader) {
		ProjectPath path = store.now(shader.file);
		return path != null ? places.stored(path) : null;
	}

	private static Kept read(File place, String name) throws IOException {
		Map<String, Value> values = new LinkedHashMap<>();
		byte[] list = StateFile.read(new File(place, name));
		if (list == null) {
			return new Kept(values, false);
		}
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
		if (!StateFile.replace(new File(place, name), list.toByteArray())) {
			throw new IOException("the app's storage cannot be written");
		}
	}

	// Deletes what no list names.
	private static void clean(File place) throws IOException {
		Set<String> named = new HashSet<>();
		for (String list : LISTS) {
			for (Value value : read(place, list).values.values()) {
				named.add(value.content);
			}
		}
		File[] files = place.listFiles();
		for (File file : files != null ? files : new File[0]) {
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
				for (String list : LISTS) {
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
