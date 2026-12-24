package de.markusfisch.android.shadereditor.project;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * What ran in the shaders of one folder before a saved state was opened
 * in them, one each: a file with its picture, beside the folder's pictures
 * in app data, never in the folder, which may be somebody's Git. It is put
 * aside first and takes the place of the one before only once the state has
 * started, so what is refused costs nothing. Only the queue the projects
 * work on changes it. Each may take megabytes and is no text of a user's:
 * one whose shader is deleted goes with it for good.
 */
public final class BeforeStates implements PictureStore.Follower {
	static final String FOLDER = "before";
	// So many shaders, those opened in last.
	private static final int MOST = 10;
	private static final String PATH = "path";
	private static final String STATE = "state";
	private static final String ASIDE = "aside";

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
		try (var out = new DataOutputStream(new FileOutputStream(
				new File(place, ASIDE)))) {
			out.writeInt(picture != null ? picture.length : 0);
			if (picture != null) {
				out.write(picture);
			}
			source.writeTo(out);
		} catch (IOException | RuntimeException | Error e) {
			drop(shader);
			throw e;
		}
	}

	/** What was put aside, if anything, is what ran before in shader. */
	public void take(ProjectPath shader) {
		File place = stored(shader);
		if (place == null) {
			return;
		}
		File aside = new File(place, ASIDE);
		File state = new File(place, STATE);
		// Not every storage replaces a file.
		if (!aside.isFile() || !aside.renameTo(state) &&
				!(state.delete() && aside.renameTo(state))) {
			return;
		}
		File[] all = folder.listFiles();
		if (all != null && all.length > MOST) {
			Arrays.sort(all, (a, b) -> Long.compare(
					new File(a, STATE).lastModified(),
					new File(b, STATE).lastModified()));
			for (int i = 0; i < all.length - MOST; ++i) {
				delete(all[i]);
			}
		}
	}

	/** What was put aside is not needed. */
	public void drop(ProjectPath shader) {
		File place = stored(shader);
		if (place != null) {
			new File(place, ASIDE).delete();
		}
	}

	/** When what ran before was left, or 0 where there is none. */
	public long left(ProjectPath shader) {
		File place = stored(shader);
		return place != null ? new File(place, STATE).lastModified() : 0;
	}

	public byte[] picture(ProjectPath shader) {
		try (var in = open(shader)) {
			byte[] picture = pictureOf(in);
			return picture.length > 0 ? picture : null;
		} catch (IOException e) {
			return null;
		}
	}

	/** What source wrote; an EOFException where it is damaged. */
	public DataInputStream read(ProjectPath shader) throws IOException {
		DataInputStream in = open(shader);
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

	private DataInputStream open(ProjectPath shader) throws IOException {
		File place = stored(shader);
		if (place == null) {
			throw new IOException("there is none");
		}
		return new DataInputStream(new FileInputStream(
				new File(place, STATE)));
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
