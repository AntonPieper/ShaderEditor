package de.markusfisch.android.shadereditor.project;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * What ran in the shaders of one folder before a saved state was opened
 * in them, of each the last two the person had touched and the last one
 * they had not: a file with its picture, beside the folder's pictures in
 * app data, never in the folder, which may be somebody's Git. It is put
 * aside first and is one of them only once the state has started, so what
 * is refused costs nothing. Only the queue the projects work on changes
 * it. Each may take megabytes and is no text
 * of a user's: one whose shader is deleted goes with it for good.
 */
public final class BeforeStates implements PictureStore.Follower {
	static final String FOLDER = "before";
	// So many shaders, those opened in last.
	private static final int MOST = 10;
	// Of one shader, touched, each a file named by the time it was left.
	private static final int KEPT = 2;
	private static final String ASIDE = "aside";
	// Until it is whole: the app may end while it is written.
	private static final String CUT = "aside.tmp";
	// Ends the name of one that was not touched.
	private static final String IDLE = ".idle";

	private final ShaderPlaces places;
	// Null for the follower itself.
	private final PictureStore store;

	private BeforeStates(File folder, PictureStore store) {
		places = new ShaderPlaces(new File(folder, FOLDER), store);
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

	/**
	 * Puts the state source writes, and its picture or null, aside; touched
	 * is whether the person changed it.
	 */
	public void put(ProjectPath shader, ProjectStore.Source source,
			byte[] picture, boolean touched) throws IOException {
		Said refused = store.enter();
		File place = refused == null ? places.make(shader) : null;
		if (place == null) {
			throw new IOException(refused != null ? refused.english()
					: "the app's storage cannot be written");
		}
		File cut = new File(place, CUT);
		File aside = new File(place, touched ? ASIDE : ASIDE + IDLE);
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
			new File(place, touched ? ASIDE + IDLE : ASIDE).delete();
		} catch (IOException | RuntimeException | Error e) {
			drop(shader);
			throw e;
		}
	}

	/**
	 * What was put aside, if anything, is what ran before in shader. It
	 * takes the place of the oldest that was touched as it was, or not. The
	 * one left at opened, which runs now, stays and does not count this
	 * time: the app may end before what runs is put aside.
	 *
	 * @return when it was left, or 0
	 */
	public long take(ProjectPath shader, long opened) {
		File place = places.stored(shader);
		if (place == null) {
			return 0;
		}
		boolean touched = new File(place, ASIDE).isFile();
		String end = touched ? "" : IDLE;
		File aside = new File(place, ASIDE + end);
		if (!aside.isFile()) {
			return 0;
		}
		List<Long> before = left(place);
		// The clock may have been set back.
		long now = Math.max(System.currentTimeMillis(),
				before.isEmpty() ? 1 : before.get(0) + 1);
		if (!aside.renameTo(new File(place, now + end))) {
			return 0;
		}
		int free = touched ? KEPT - 1 : 0;
		for (long left : before) {
			File state = new File(place, left + end);
			if (left != opened && state.isFile() && --free < 0) {
				state.delete();
			}
		}
		File[] all = places.all();
		if (all.length > MOST) {
			Arrays.sort(all, (a, b) -> Long.compare(last(a), last(b)));
			for (int i = 0; i < all.length - MOST; ++i) {
				ShaderPlaces.delete(all[i]);
			}
		}
		return now;
	}

	/** What was put aside is not needed. */
	public void drop(ProjectPath shader) {
		File place = places.stored(shader);
		if (place != null) {
			new File(place, CUT).delete();
			new File(place, ASIDE).delete();
			new File(place, ASIDE + IDLE).delete();
		}
	}

	/** When what ran before was left, the last first. */
	public List<Long> left(ProjectPath shader) {
		File place = places.stored(shader);
		return place != null ? left(place) : new ArrayList<>();
	}

	private static List<Long> left(File place) {
		List<Long> left = new ArrayList<>();
		String[] names = place.list();
		for (String name : names != null ? names : new String[0]) {
			try {
				left.add(Long.parseLong(name.endsWith(IDLE) ? name.substring(
						0, name.length() - IDLE.length()) : name));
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
		File touched = new File(place, Long.toString(left));
		return touched.isFile() ? touched : new File(place, left + IDLE);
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

	@Override
	public boolean follow(Journal.Move move) {
		return places.follow(move);
	}

	private DataInputStream open(ProjectPath shader, long left)
			throws IOException {
		File place = places.stored(shader);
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
}
