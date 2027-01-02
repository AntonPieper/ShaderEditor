package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Room;

/**
 * What the shaders of one folder were, in app data: the files each was made
 * of, what was chosen for its controls and its picture, as
 * {@link VersionKeeper} found them. One directory a shader, which follows its
 * renames and goes with it: "list" names every content by its hash, and each
 * is there once. A version is there once the list names it, so whole or not
 * at all. Off the main thread.
 */
public final class Versions implements PictureStore.Follower {
	/**
	 * time: when it was last changed, or became the wallpaper. files: what
	 * each held, as {@link #bytes} takes it, "" where it was not there or is
	 * not kept, as one too large. picture: the same, "" for none that is
	 * surely of these files. values: as {@link ChosenValues#held} has them.
	 */
	public record Version(long time, boolean wallpaper, String picture,
			String values, Map<ProjectPath, String> files) {
	}

	/** When a shader was last changed, and which day that was there. */
	record Saved(long time, long day) {
	}

	static final int MOST = 30;
	static final long MOST_BYTES = 20 << 20;
	// Left to the phone: no save may fail for what is kept here.
	static final long SPARE = 100 << 20;
	private static final String LIST = "list";
	private static final String SAVED = "saved";

	private final PictureStore store;
	private final ShaderPlaces places;
	private final KeptStore.Full full;

	/** store is null for the follower itself. */
	Versions(File folder, PictureStore store) {
		this(folder, store, KeptStore.FREE);
	}

	Versions(File folder, PictureStore store, KeptStore.Full full) {
		places = new ShaderPlaces(new File(folder, "versions"), store);
		this.store = store;
		this.full = full;
	}

	/**
	 * The newest first. The last is the first there ever was, which always
	 * stays: of a copy, what it is a copy of.
	 */
	public List<Version> list(ProjectPath shader) {
		synchronized (store.lock()) {
			File place = places.stored(shader);
			try {
				List<Version> versions = place != null ? read(place)
						: new ArrayList<>();
				Collections.reverse(versions);
				return versions;
			} catch (IOException e) {
				return List.of();
			}
		}
	}

	/** Null where it is not kept. */
	public byte[] bytes(ProjectPath shader, String content) {
		synchronized (store.lock()) {
			File place = places.stored(shader);
			try {
				byte[] bytes = place == null || content.isEmpty() ? null
						: StateFile.read(new File(place, content));
				return bytes != null && name(bytes).equals(content)
						? bytes : null;
			} catch (IOException e) {
				return null;
			}
		}
	}

	/** The shaders whose newest version names path. */
	List<ProjectPath> readers(ProjectPath path) {
		List<ProjectPath> readers = new ArrayList<>();
		synchronized (store.lock()) {
			for (File place : places.all()) {
				ProjectPath shader = ShaderPlaces.shader(place);
				try {
					List<Version> all = shader != null ? read(place)
							: List.of();
					if (!all.isEmpty() && all.get(all.size() - 1).files()
							.containsKey(path)) {
						readers.add(shader);
					}
				} catch (IOException e) {
					// It has none that can be told.
				}
			}
		}
		return readers;
	}

	/** Null where that is not known. */
	Saved saved(ProjectPath shader) {
		try {
			byte[] bytes = StateFile.read(new File(places.place(shader),
					SAVED));
			ByteBuffer in = bytes != null && bytes.length == 16
					? ByteBuffer.wrap(bytes) : null;
			return in != null ? new Saved(in.getLong(), in.getLong()) : null;
		} catch (IOException e) {
			return null;
		}
	}

	/** Only for a shader that has a version: another file needs none. */
	void save(PictureStore.Open shader, Saved saved) {
		synchronized (store.lock()) {
			ProjectPath now = store.still(shader);
			File place = now != null ? places.place(now) : null;
			if (place != null && place.isDirectory()) {
				StateFile.replace(new File(place, SAVED), ByteBuffer
						.allocate(16).putLong(saved.time())
						.putLong(saved.day()).array(), false);
			}
		}
	}

	/**
	 * Keep what made read as a version of shader. Not where anything moved
	 * since shader was opened, as the files may be of both names then.
	 * picture is the one there was, of whatever files.
	 */
	void keep(PictureStore.Open shader, Preparation made, String values,
			Previews.Picture picture, boolean wallpaper, long time)
			throws IOException {
		ProjectPath entry = store.still(shader);
		ProjectFiles.Content own = entry != null
				? made.author().get(entry) : null;
		if (own == null) {
			return;
		}
		Map<String, byte[]> contents = new LinkedHashMap<>();
		Map<ProjectPath, String> files = new LinkedHashMap<>();
		Map<String, String> others = new LinkedHashMap<>();
		for (SourceAssembly.Dependency used : made.uses()) {
			if (!used.path().equals(entry)) {
				others.put(used.path().toString(),
						String.valueOf(used.revision()));
			}
			if (!used.marks()) {
				ProjectFiles.Content content = made.author().get(used.path());
				ProjectFiles.Read all = content == null ? null
						: Room.orElse(content::all, null);
				files.put(used.path(), all instanceof ProjectFiles.Content
						whole && whole.bytes().length <= MOST_BYTES
						? add(contents, whole.bytes()) : "");
			}
		}
		String shown = picture != null && picture.revision().equals(
				Previews.revision(own.revision(), others))
				? add(contents, picture.png()) : "";
		// Written beside it first, which may take long: who renames or takes
		// a picture waits for the lock.
		File there = places.place(entry);
		File staged = new File(there.getParentFile(), "new");
		ShaderPlaces.delete(staged);
		long bytes = SPARE;
		for (String name : new ArrayList<>(contents.keySet())) {
			if (new File(there, name).isFile()) {
				contents.remove(name);
			} else {
				bytes += contents.get(name).length;
			}
		}
		if (new KeptStore(store.folder(), store, full).lacks(bytes)) {
			return;
		}
		for (Map.Entry<String, byte[]> content : contents.entrySet()) {
			if (!StateFile.replace(new File(staged, content.getKey()),
					content.getValue())) {
				ShaderPlaces.delete(staged);
				return;
			}
		}
		synchronized (store.lock()) {
			if (store.enter() == null && store.still(shader) != null &&
					places.make(entry) != null) {
				add(there, staged, contents.keySet(), new Version(time,
						wallpaper, shown, values, files));
			}
		}
		ShaderPlaces.delete(staged);
	}

	private static String add(Map<String, byte[]> contents, byte[] bytes) {
		String name = name(bytes);
		contents.put(name, bytes);
		return name;
	}

	private static String name(byte[] bytes) {
		return ProjectFiles.revision(bytes).substring("sha256:".length());
	}

	private static void add(File place, File staged, Set<String> contents,
			Version added) throws IOException {
		List<Version> versions = read(place);
		Version last = versions.isEmpty() ? null
				: versions.get(versions.size() - 1);
		if (last != null && last.files().equals(added.files()) &&
				last.values().equals(added.values())) {
			// The same once more: it only tells more of it.
			added = new Version(added.wallpaper() ? added.time()
					: last.time(), added.wallpaper() || last.wallpaper(),
					added.picture().isEmpty() ? last.picture()
							: added.picture(), last.values(), last.files());
			if (versions.size() > 1 ||
					added.wallpaper() == last.wallpaper()) {
				versions.remove(versions.size() - 1);
			}
		}
		for (String name : contents) {
			if (!new File(staged, name).renameTo(new File(place, name))) {
				return;
			}
		}
		versions.add(added);
		while (versions.size() > MOST || versions.size() > 2 &&
				bytes(place, versions) > MOST_BYTES) {
			versions.remove(1);
		}
		if (!write(place, versions)) {
			return;
		}
		Set<String> named = names(versions);
		named.addAll(Arrays.asList(ShaderPlaces.PATH, LIST, SAVED));
		File[] all = place.listFiles();
		for (File file : all != null ? all : new File[0]) {
			if (!named.contains(file.getName())) {
				StateFile.remove(file);
			}
		}
	}

	private static long bytes(File place, List<Version> versions) {
		long bytes = 0;
		for (String name : names(versions)) {
			bytes += new File(place, name).length();
		}
		return bytes;
	}

	private static Set<String> names(List<Version> versions) {
		Set<String> names = new HashSet<>();
		for (Version version : versions) {
			names.add(version.picture());
			names.addAll(version.files().values());
		}
		names.remove("");
		return names;
	}

	/**
	 * Follow a file or folder that was renamed or deleted. What moved with
	 * its shader has its new path in every version; a file renamed alone
	 * keeps its old one there, as the texts of then read it by that.
	 */
	@Override
	public boolean follow(Journal.Move move) {
		for (File place : places.all()) {
			ProjectPath shader = ShaderPlaces.shader(place);
			if (shader == null || move.moved(shader) == null ||
					!move.touches(shader)) {
				continue;
			}
			try {
				List<Version> moved = new ArrayList<>();
				for (Version one : read(place)) {
					Map<ProjectPath, String> files = new LinkedHashMap<>();
					for (Map.Entry<ProjectPath, String> file :
							one.files().entrySet()) {
						files.put(move.moved(file.getKey()), file.getValue());
					}
					moved.add(new Version(one.time(), one.wallpaper(),
							one.picture(), ChosenValues.moved(one.values(),
							move), files));
				}
				if (!write(place, moved)) {
					return false;
				}
			} catch (IOException e) {
				return false;
			}
		}
		return places.follow(move);
	}

	// The oldest first. Throws when it is there and cannot be read now; what
	// is no list is none, or nothing would ever follow again.
	private static List<Version> read(File place) throws IOException {
		List<Version> versions = new ArrayList<>();
		byte[] bytes = StateFile.read(new File(place, LIST));
		if (bytes == null) {
			return versions;
		}
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(bytes))) {
			while (in.available() > 0) {
				long time = in.readLong();
				boolean wallpaper = in.readBoolean();
				String picture = in.readUTF();
				byte[] values = new byte[Math.min(in.readInt(),
						in.available())];
				in.readFully(values);
				Map<ProjectPath, String> files = new LinkedHashMap<>();
				for (int i = in.readInt(); i > 0; --i) {
					files.put(ProjectPath.of(in.readUTF()), in.readUTF());
				}
				versions.add(new Version(time, wallpaper, picture,
						new String(values, StandardCharsets.UTF_8), files));
			}
		} catch (IOException | RuntimeException e) {
			versions.clear();
		}
		return versions;
	}

	private static boolean write(File place, List<Version> versions)
			throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		for (Version version : versions) {
			out.writeLong(version.time());
			out.writeBoolean(version.wallpaper());
			out.writeUTF(version.picture());
			byte[] values = version.values().getBytes(StandardCharsets.UTF_8);
			out.writeInt(values.length);
			out.write(values);
			out.writeInt(version.files().size());
			for (Map.Entry<ProjectPath, String> file :
					version.files().entrySet()) {
				out.writeUTF(file.getKey().toString());
				out.writeUTF(file.getValue());
			}
		}
		return StateFile.replace(new File(place, LIST), bytes.toByteArray());
	}
}
