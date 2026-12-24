package de.markusfisch.android.shadereditor.project;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * What ran in the shaders of one folder before a saved state was opened
 * in them, the last two of each: a file with its picture, beside the
 * folder's pictures in app data, never in the folder, which may be
 * somebody's Git. It is put aside first and is one of the two only once
 * the state has started, so what is refused costs nothing. Only the queue
 * the projects work on changes it. Each may take megabytes and is no text
 * of a user's: one whose shader is deleted goes with it for good.
 */
public final class BeforeStates implements PictureStore.Follower {
	static final String FOLDER = "before";
	// So many shaders, those opened in last.
	private static final int MOST = 10;
	// Of one shader, each a file named by the time it was left.
	private static final int KEPT = 2;
	private static final String PATH = "path";
	private static final String ASIDE = "aside";
	// Until it is whole: the app may end while it is written.
	private static final String CUT = "aside.tmp";

	private final File folder;
	// The store they follow in, or null for the follower itself.
	private final PictureStore store;

	private BeforeStates(File folder, PictureStore store) {
		this.folder = new File(folder, FOLDER);
		this.store = store;
	}

	/** Those in the folder of a store, as one of its followers. */
	static PictureStore.Follower follower(File folder) {
		return new BeforeStates(folder, null);
	}

	/** Those of store, as they are kept under its noted moves. */
	static BeforeStates of(PictureStore store) {
		return new BeforeStates(store.folder(), store);
	}

	/** Puts the state source writes, and its picture or null, aside. */
	public void put(ProjectPath shader, ProjectStore.Source source,
			byte[] picture) throws IOException {
		String refused = store.enter();
		File place = place(shader);
		if (refused != null || !place.isDirectory() && !place.mkdirs() ||
				!shader.equals(shader(place)) && !name(place, shader)) {
			throw new IOException(refused != null ? refused
					: "the app's storage cannot be written");
		}
		File cut = new File(place, CUT);
		File aside = new File(place, ASIDE);
		try {
			try (var out = new DataOutputStream(new FileOutputStream(cut))) {
				out.writeInt(picture != null ? picture.length : 0);
				if (picture != null) {
					out.write(picture);
				}
				source.writeTo(out);
			}
			// Not every storage replaces a file.
			if (!cut.renameTo(aside) &&
					!(aside.delete() && cut.renameTo(aside))) {
				throw new IOException("the app's storage cannot be written");
			}
		} catch (IOException | RuntimeException | Error e) {
			drop(shader);
			throw e;
		}
	}

	/**
	 * What was put aside, if anything, is what ran before in shader. It
	 * takes the place of the one left at opened, which runs now, or of the
	 * oldest.
	 *
	 * @return when it was left, or 0
	 */
	public long take(ProjectPath shader, long opened) {
		File place = stored(shader);
		File aside = place != null ? new File(place, ASIDE) : null;
		if (aside == null || !aside.isFile()) {
			return 0;
		}
		List<Long> before = left(place);
		// The clock may have been set back.
		long now = Math.max(System.currentTimeMillis(),
				before.isEmpty() ? 1 : before.get(0) + 1);
		if (!aside.renameTo(state(place, now))) {
			return 0;
		}
		if (before.remove(opened)) {
			state(place, opened).delete();
		}
		for (int i = KEPT - 1; i < before.size(); ++i) {
			state(place, before.get(i)).delete();
		}
		File[] all = folder.listFiles();
		if (all != null && all.length > MOST) {
			Arrays.sort(all, (a, b) -> Long.compare(last(a), last(b)));
			for (int i = 0; i < all.length - MOST; ++i) {
				delete(all[i]);
			}
		}
		return now;
	}

	/** What was put aside is not needed. */
	public void drop(ProjectPath shader) {
		File place = stored(shader);
		if (place != null) {
			new File(place, CUT).delete();
			new File(place, ASIDE).delete();
		}
	}

	/** When what ran before was left, the last first. */
	public List<Long> left(ProjectPath shader) {
		File place = stored(shader);
		return place != null ? left(place) : new ArrayList<>();
	}

	private static List<Long> left(File place) {
		List<Long> left = new ArrayList<>();
		String[] names = place.list();
		for (String name : names != null ? names : new String[0]) {
			try {
				left.add(Long.parseLong(name));
			} catch (NumberFormatException e) {
				// Another file of ours.
			}
		}
		Collections.sort(left, Collections.reverseOrder());
		return left;
	}

	private static long last(File place) {
		List<Long> left = left(place);
		return left.isEmpty() ? 0 : left.get(0);
	}

	private static File state(File place, long left) {
		return new File(place, Long.toString(left));
	}

	public byte[] picture(ProjectPath shader, long left) {
		try (var in = open(shader, left)) {
			byte[] picture = pictureOf(in);
			return picture.length > 0 ? picture : null;
		} catch (IOException e) {
			return null;
		}
	}

	/** What source wrote; an EOFException where it is damaged. */
	public DataInputStream read(ProjectPath shader, long left)
			throws IOException {
		DataInputStream in = open(shader, left);
		try {
			pictureOf(in);
			return in;
		} catch (IOException e) {
			in.close();
			throw e;
		}
	}

	/** Follow a file or folder that was renamed or deleted. */
	@Override
	public boolean follow(Journal.Move move) {
		File[] all = folder.listFiles();
		boolean followed = true;
		for (File place : all != null ? all : new File[0]) {
			ProjectPath shader = shader(place);
			if (shader == null || !move.touches(shader)) {
				continue;
			}
			ProjectPath now = move.moved(shader);
			File there = now != null ? place(now) : null;
			if (there == null) {
				delete(place);
			} else {
				// One already there was of a file this one replaced.
				followed &= there.equals(place) ||
						delete(there) && place.renameTo(there);
				followed = followed && name(there, now);
			}
		}
		return followed;
	}

	private DataInputStream open(ProjectPath shader, long left)
			throws IOException {
		File place = stored(shader);
		if (place == null) {
			throw new IOException("there is none");
		}
		return new DataInputStream(new FileInputStream(state(place, left)));
	}

	private static byte[] pictureOf(DataInputStream in)
			throws IOException {
		int length = in.readInt();
		if (length < 0 || length > in.available()) {
			throw new EOFException();
		}
		byte[] picture = new byte[length];
		in.readFully(picture);
		return picture;
	}

	// Where it is kept while a rename has not been followed; null for a
	// path a file left.
	private File stored(ProjectPath shader) {
		ProjectPath stored = store.following().stored(shader);
		return stored != null ? place(stored) : null;
	}

	// Named by a hash of the whole path, so that no path is a name here.
	private File place(ProjectPath shader) {
		return new File(folder, ProjectFiles.revision(bytes(shader))
				.substring("sha256:".length()));
	}

	private static boolean name(File place, ProjectPath shader) {
		File path = new File(place, PATH);
		return StateFile.remove(path) &&
				StateFile.replace(path, bytes(shader));
	}

	private static ProjectPath shader(File place) {
		try {
			byte[] bytes = StateFile.read(new File(place, PATH));
			var path = bytes != null ? ProjectPath.parse(new String(bytes,
					StandardCharsets.UTF_8)) : null;
			return path != null && path.isSuccess() ? path.value() : null;
		} catch (IOException e) {
			return null;
		}
	}

	private static byte[] bytes(ProjectPath shader) {
		return shader.toString().getBytes(StandardCharsets.UTF_8);
	}

	private static boolean delete(File place) {
		File[] files = place.listFiles();
		for (File file : files != null ? files : new File[0]) {
			file.delete();
		}
		return StateFile.remove(place);
	}
}
