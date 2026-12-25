package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * What the shaders of one folder keep (keep=yes), in app data and never in
 * the folder, which may be somebody's Git. What a shader keeps are bytes
 * under names, each the file of a pass, a line end and what that calls it.
 * Of each shader there is one list, replaced in one rename once it is
 * whole, so that all in it is of one frame. What is large lies beside it, in
 * a file named by its content, written before the list that names it and
 * deleted after the list that no longer does.
 */
public final class KeptStore implements PictureStore.Follower {
	/** damaged: whether some or all of it could not be read. */
	public record Kept(Map<String, byte[]> values, boolean damaged) {
	}

	static final String FOLDER = "kept";
	private static final String LIST = "list";
	private static final int VERSION = 1;
	// Bytes that stand in the list itself.
	private static final int SMALL = 1024;
	// It is written on another thread than the files are moved on.
	private static final Object LOCK = new Object();

	private final ShaderPlaces places;

	/** store is null for the follower itself. */
	KeptStore(File folder, PictureStore store) {
		places = new ShaderPlaces(new File(folder, FOLDER), store);
	}

	/** An IOException is the storage's; what is damaged is left out. */
	public Kept read(ProjectPath shader) throws IOException {
		synchronized (LOCK) {
			File place = places.stored(shader);
			return place != null ? read(place)
					: new Kept(new LinkedHashMap<>(), false);
		}
	}

	/** All of values, in place of what was kept of shader. */
	public void write(ProjectPath shader, Map<String, byte[]> values)
			throws IOException {
		synchronized (LOCK) {
			File place = places.make(shader);
			if (place == null) {
				throw new IOException("the app's storage cannot be written");
			}
			write(place, values);
		}
	}

	private static Kept read(File place) throws IOException {
		Map<String, byte[]> values = new LinkedHashMap<>();
		byte[] list = StateFile.read(new File(place, LIST));
		if (list == null) {
			return new Kept(values, false);
		}
		boolean damaged = false;
		try (var in = new DataInputStream(new ByteArrayInputStream(list))) {
			String said = in.readUTF();
			byte[] body = StateFile.read(in, in.available());
			if (!said.equals(ProjectFiles.revision(body))) {
				return new Kept(values, true);
			}
			var data = new DataInputStream(new ByteArrayInputStream(body));
			if (data.readInt() != VERSION) {
				return new Kept(values, true);
			}
			for (int i = data.readInt(); i > 0; --i) {
				String name = data.readUTF();
				int length = data.readInt();
				byte[] bytes;
				if (length <= SMALL) {
					bytes = new byte[length];
					data.readFully(bytes);
				} else {
					bytes = large(place, data.readUTF(), length);
				}
				if (bytes != null) {
					values.put(name, bytes);
				} else {
					damaged = true;
				}
			}
		} catch (IOException | RuntimeException e) {
			return new Kept(values, true);
		}
		return new Kept(values, damaged);
	}

	// Null when it is not what the list says.
	private static byte[] large(File place, String name, int length) {
		try {
			byte[] packed = StateFile.read(new File(place, name));
			if (packed == null) {
				return null;
			}
			byte[] bytes = StateFile.read(new InflaterInputStream(
					new ByteArrayInputStream(packed)), length);
			return name.equals(name(bytes)) ? bytes : null;
		} catch (IOException e) {
			return null;
		}
	}

	private static void write(File place, Map<String, byte[]> values)
			throws IOException {
		var body = new ByteArrayOutputStream();
		var data = new DataOutputStream(body);
		Set<String> named = new HashSet<>();
		data.writeInt(VERSION);
		data.writeInt(values.size());
		for (Map.Entry<String, byte[]> value : values.entrySet()) {
			byte[] bytes = value.getValue();
			data.writeUTF(value.getKey());
			data.writeInt(bytes.length);
			if (bytes.length <= SMALL) {
				data.write(bytes);
				continue;
			}
			String name = name(bytes);
			data.writeUTF(name);
			File file = new File(place, name);
			// One that is there is whole: it was named in one rename.
			if (named.add(name) && !file.isFile()) {
				replace(file, packed(bytes));
			}
		}
		var list = new ByteArrayOutputStream();
		var out = new DataOutputStream(list);
		out.writeUTF(ProjectFiles.revision(body.toByteArray()));
		body.writeTo(out);
		replace(new File(place, LIST), list.toByteArray());
		File[] files = place.listFiles();
		for (File file : files != null ? files : new File[0]) {
			if (file.getName().startsWith(LARGE) &&
					!named.contains(file.getName())) {
				file.delete();
			}
		}
	}

	private static final String LARGE = "p-";

	private static String name(byte[] bytes) {
		return LARGE + ProjectFiles.revision(bytes)
				.substring("sha256:".length());
	}

	private static byte[] packed(byte[] bytes) throws IOException {
		var packed = new ByteArrayOutputStream();
		var deflater = new Deflater(Deflater.BEST_SPEED);
		try (var out = new DeflaterOutputStream(packed, deflater, 1 << 14)) {
			out.write(bytes);
		} finally {
			deflater.end();
		}
		return packed.toByteArray();
	}

	private static void replace(File file, byte[] bytes) throws IOException {
		if (!StateFile.replace(file, bytes)) {
			throw new IOException("the app's storage cannot be written");
		}
	}

	/** values as they are named once from is called to, null for deleted. */
	public static Map<String, byte[]> renamed(Map<String, byte[]> values,
			ProjectPath from, ProjectPath to) {
		var move = new Journal.Move(from, to);
		Map<String, byte[]> renamed = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> value : values.entrySet()) {
			String name = value.getKey();
			int end = name.indexOf('\n');
			var file = ProjectPath.parse(name.substring(0, end));
			var now = file.isSuccess() ? move.moved(file.value()) : null;
			// A deleted one may come back.
			renamed.put(now != null ? now + name.substring(end) : name,
					value.getValue());
		}
		return renamed;
	}

	@Override
	public boolean follow(Journal.Move move) {
		synchronized (LOCK) {
			boolean followed = places.follow(move);
			for (File place : move.to() != null ? places.all()
					: new File[0]) {
				try {
					Kept kept = read(place);
					var renamed = renamed(kept.values, move.from(), move.to());
					if (!renamed.keySet().equals(kept.values.keySet())) {
						write(place, renamed);
					}
				} catch (IOException e) {
					followed = false;
				}
			}
			return followed;
		}
	}
}
