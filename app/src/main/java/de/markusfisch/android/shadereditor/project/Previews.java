package de.markusfisch.android.shadereditor.project;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The preview pictures of the shaders of one project: one PNG a path,
 * kept with the revision of the content it was made from, so that who
 * shows it can tell a picture of the file as it is from one of what
 * it was. App data, not project files.
 * <p>
 * Anyone may read a picture, off the main thread; one that cannot be
 * read shows as none. Only the queue the projects work on changes
 * them. A picture names its path, so that the pictures of a renamed
 * or deleted folder are found, and none is shown for another file.
 */
public final class Previews implements PictureStore.Follower {
	/** A picture and the revision of the content it shows. */
	public record Picture(byte[] png, String revision) {
		/** Whether it shows the text stored as stored, or any (null). */
		public boolean shows(String stored) {
			return !NOT_CAPTURED.equals(revision) &&
					(stored == null || stored.equals(revision));
		}
	}

	/**
	 * A picture kept, read when it is asked for. The same one as long as
	 * it is, also where a rename took it, so that who has it decoded
	 * shows it at once.
	 */
	private static final class Taken implements Shot {
		// The file it is in and the path that one names. Only a rename
		// changes them, and looking it up never does.
		private record At(File file, ProjectPath path) {
		}

		private volatile At at;

		private Taken(At at) {
			this.at = at;
		}

		@Override
		public byte[] read() {
			// Of the file itself: a rename being followed leads the path
			// elsewhere before the picture is there.
			At read;
			Picture picture;
			do {
				read = at;
				picture = Previews.read(read.file(), read.path());
			} while (picture == null && read != at);
			return picture != null ? picture.png() : null;
		}
	}

	/** Whether a picture shows nothing, as the old placeholder. */
	public interface Blank {
		boolean is(byte[] png);
	}

	/**
	 * The revision of a picture not captured of this text here: one that
	 * came with the app or from the old app's database. It is shown
	 * until the shader has run once, then replaced.
	 */
	public static final String NOT_CAPTURED = "bundled";

	private static final int MAGIC = 0x53455033;
	// As earlier versions wrote them, forced to disk and without the
	// length of the picture.
	private static final int UNSIZED = 0x53455032;
	private static final String SUFFIX = ".preview";
	// In the folder once no picture in it is a blank one.
	private static final String SETTLED = "settled";
	// Pictures of blanks take less, with the path they are of.
	private static final int BLANK_BYTES = 8192;
	// The picture each file holds, of those asked for or kept since this
	// app started: only this app changes them.
	private static final ConcurrentMap<File, Taken> TAKEN =
			new ConcurrentHashMap<>();
	private static final char[] HEX = "0123456789abcdef".toCharArray();

	private final File folder;
	// What has not followed a rename or deletion yet, or null.
	private final Following following;
	// The names of its files where they were asked for once, or null.
	private final Set<String> names;
	Previews(File folder) {
		this(folder, null);
	}

	Previews(File folder, Following following) {
		this(folder, following, null);
	}

	private Previews(File folder, Following following, Set<String> names) {
		this.folder = folder;
		this.following = following;
		this.names = names;
	}

	/**
	 * These pictures to look for many: which there are, and which moves are
	 * noted, is asked of storage once, now, and not for each.
	 */
	public Previews listed() {
		String[] there = folder.list();
		return new Previews(folder,
				following != null ? following.now() : null, there != null
				? new HashSet<>(Arrays.asList(there))
				: Set.of());
	}

	/**
	 * Return the store of a session's folder, in app data beside its
	 * journal, whose pictures follow its moves, or null for no folder.
	 */
	static PictureStore store(File folder) {
		return folder != null
				? new PictureStore(folder, null,
						List.of(follower(folder),
								new ChosenValues(folder),
								BeforeStates.follower(folder),
								new KeptStore(folder, null),
								new OpenTimes(folder)))
				: null;
	}

	/** The pictures in the folder of a store, as one of its followers. */
	static PictureStore.Follower follower(File folder) {
		return new Previews(new File(folder, "previews"), null);
	}

	/** The pictures of store, as they are kept under its noted moves. */
	static Previews of(PictureStore store) {
		return new Previews(new File(store.folder(), "previews"),
				store.following());
	}

	/**
	 * Keep png as the picture of path in store, made from its content
	 * at revision. Return why it is not kept, or null.
	 */
	static Said put(PictureStore store, ProjectPath path, String revision,
			byte[] png) {
		Said refused = store.enter();
		return refused != null ? refused
				: of(store).put(path, revision, png)
				? null
				: Said.of(Said.Kind.PICTURE_NOT_KEPT);
	}

	// Where the picture of path is kept while a rename has not been
	// followed; null for a path a file left, which has no picture.
	private ProjectPath stored(ProjectPath path) {
		return following != null ? following.stored(path) : path;
	}

	private boolean has(File file) {
		return names != null ? names.contains(file.getName()) : file.isFile();
	}

	/**
	 * Which picture is kept for path, or null when there is none. Nothing of
	 * it is read, so one cut short shows as none only once it was.
	 */
	public Shot shot(ProjectPath path) {
		ProjectPath stored = stored(path);
		File file = stored != null ? file(stored) : null;
		if (file == null || !has(file)) {
			return null;
		}
		Taken taken = TAKEN.get(file);
		if (taken == null) {
			Taken first = new Taken(new Taken.At(file, stored));
			taken = TAKEN.putIfAbsent(file, first);
			taken = taken != null ? taken : first;
		}
		return taken;
	}

	/** Return the picture kept for path, or null when there is none. */
	public Picture get(ProjectPath path) {
		path = stored(path);
		if (path == null) {
			return null;
		}
		File file = file(path);
		return has(file) ? read(file, path) : null;
	}

	private static Picture read(File file, ProjectPath path) {
		try (DataInputStream in = new DataInputStream(
				new FileInputStream(file))) {
			// A file named alike that is of another path is not shown.
			int magic = in.readInt();
			if (magic != MAGIC && magic != UNSIZED ||
					!in.readUTF().equals(path.toString())) {
				return null;
			}
			String revision = in.readUTF();
			int length = magic == MAGIC ? in.readInt() : -1;
			byte[] png = StateFile.read(in, file.length());
			// One cut short is none, and so made again.
			return length < 0 || length == png.length
					? new Picture(png, revision)
					: null;
		} catch (IOException e) {
			return null;
		}
	}

	/**
	 * Keep png as the picture of path, made from its content at
	 * revision, in place of the one kept before. Return whether it is
	 * kept.
	 */
	boolean put(ProjectPath path, String revision, byte[] png) {
		return put(path, revision, png, true, null);
	}

	// moved is the picture where it was, or null for another one.
	private boolean put(ProjectPath path, String revision, byte[] png,
			boolean forced, Taken moved) {
		// What its folders are named has no picture: one kept there is of
		// a file that went without the app knowing, and follow() must not
		// take it for all there is of the folder.
		String at = path.toString();
		for (int i = at.indexOf('/'); i >= 0; i = at.indexOf('/', i + 1)) {
			if (!StateFile.remove(file(ProjectPath.of(at.substring(0, i))))) {
				return false;
			}
		}
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(MAGIC);
			out.writeUTF(path.toString());
			out.writeUTF(revision != null ? revision : "");
			out.writeInt(png.length);
			out.write(png);
		} catch (IOException e) {
			return false;
		}
		File file = file(path);
		if (!StateFile.replace(file, bytes.toByteArray(), forced)) {
			return false;
		}
		if (moved != null) {
			moved.at = new Taken.At(file, path);
			TAKEN.put(file, moved);
		} else {
			// Another, though nobody may have asked for the one before.
			TAKEN.remove(file);
		}
		return true;
	}

	/**
	 * Remove, once for all, the pictures blank says are none: earlier
	 * versions kept them as pictures. Each kept since is one.
	 */
	void settle(Blank blank) {
		File settled = new File(folder, SETTLED);
		if (settled.exists()) {
			return;
		}
		File[] files = folder.listFiles((d, name) -> name.endsWith(SUFFIX));
		for (File file : files != null ? files : new File[0]) {
			ProjectPath path = file.length() < BLANK_BYTES ? path(file) : null;
			Picture picture = path != null ? read(file, path) : null;
			if (picture != null && blank.is(picture.png()) &&
					!StateFile.remove(file)) {
				return;
			}
		}
		StateFile.replace(settled, new byte[0]);
	}

	/**
	 * Follow a file or folder that was renamed or deleted: its picture,
	 * and the picture of every file under it, is kept for where the
	 * file is now, or removed. Return whether none is left behind.
	 * <p>
	 * Nothing is forced to disk: a picture that a crash loses or cuts
	 * short counts as none and is made again when its shader runs, and
	 * one names its path, so none can turn into another's.
	 */
	@Override
	public boolean follow(Journal.Move move) {
		if (!folder.exists()) {
			return true;
		}
		// A file's picture is found by its name, without a look at any
		// other; only a folder's have to be looked for.
		ProjectPath from = move.from();
		File own = file(from);
		if (from.equals(path(own))) {
			return follow(move, own, from);
		}
		File[] files = folder.listFiles((d, name) -> name.endsWith(SUFFIX));
		if (files == null) {
			return false;
		}
		boolean followed = true;
		for (File file : files) {
			ProjectPath path = path(file);
			if (path != null && move.touches(path)) {
				followed &= follow(move, file, path);
			}
		}
		return followed;
	}

	// The picture of path, which move touches, kept in file.
	private boolean follow(Journal.Move move, File file, ProjectPath path) {
		ProjectPath now = move.moved(path);
		Picture picture = now != null ? get(path) : null;
		if (picture != null && !put(now, picture.revision(), picture.png(),
				false, TAKEN.get(file))) {
			return false;
		}
		// A moved one is left under its old file, for who still looks
		// there while the move is noted.
		if (now == null) {
			TAKEN.remove(file);
		}
		return file.delete();
	}

	// The path a picture file names, read without its picture; null when
	// nothing here wrote it, or it cannot be read: whose it is cannot be
	// told then, it is shown for nobody and holds nothing up.
	private static ProjectPath path(File file) {
		try (DataInputStream in = new DataInputStream(
				new BufferedInputStream(new FileInputStream(file), 256))) {
			int magic = in.readInt();
			if (magic != MAGIC && magic != UNSIZED) {
				return null;
			}
			ProjectParseResult<ProjectPath> path =
					ProjectPath.parse(in.readUTF());
			return path.isSuccess() ? path.value() : null;
		} catch (IOException e) {
			return null;
		}
	}

	// Named by a hash of the whole path, so that no path is a file
	// name here.
	private File file(ProjectPath path) {
		StringBuilder name = new StringBuilder();
		for (byte b : ProjectFiles.sha256().digest(path.toString().getBytes(
				StandardCharsets.UTF_8))) {
			name.append(HEX[(b >> 4) & 15]).append(HEX[b & 15]);
		}
		return new File(folder, name + SUFFIX);
	}
}
