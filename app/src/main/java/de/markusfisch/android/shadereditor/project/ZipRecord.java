package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * What a ZIP held: a later one is known by it as of the same shader, and an
 * update of the folder merges from it. It is kept for the folder the ZIP was
 * unpacked into, a file for each beside what else is kept by path, which it
 * follows (FILES 5.1c). One that is not whole counts as none. Each ZIP the
 * folder was shared as has one beside that, and none takes another's place.
 *
 * @param folder   null for a ZIP that is not unpacked
 * @param zip      the ZIP's own name
 * @param newest   the latest time in it, or {@link ProjectStore#UNKNOWN}
 * @param unpacked when it was read
 * @param files    the revision of each file, by its path in the folder
 * @param texts    what those hold that are text, as far as {@link #TEXTS}
 */
record ZipRecord(ProjectPath folder, String zip, long newest, long unpacked,
		Map<String, String> files, Map<String, byte[]> texts) {
	enum Age {
		SAME, NEWER, OLDER
	}

	/** The most bytes of texts that are kept of a ZIP. */
	static final int TEXTS = 2 << 20;

	private static final int MAGIC = 0x5a495031;
	// What a browser adds to the name of what it saved before.
	private static final String AGAIN = "( \\(\\d+\\))?(\\.zip)?$";
	// Lines that say nothing of a shader, as the app's own new one has them.
	private static final Pattern ANY = Pattern.compile(
			".{0,3}|#(if|else|endif|version|extension).*|precision .*|" +
					"void main.*|out vec4 .*|" +
					"uniform (vec2 resolution|float time)\\b.*");

	/** Of files as they were staged, without the first top characters. */
	static ZipRecord of(String zip, List<LibraryImport.Staged> staged,
			int top) throws IOException {
		Map<String, String> files = new TreeMap<>();
		Map<String, byte[]> texts = new TreeMap<>();
		long newest = ProjectStore.UNKNOWN;
		int left = TEXTS;
		// The smallest first, or one large text leaves no room for the shader.
		Map<LibraryImport.Staged, Long> sizes = new HashMap<>();
		for (LibraryImport.Staged one : staged) {
			sizes.put(one, one.file().length());
		}
		List<LibraryImport.Staged> bySize = new ArrayList<>(staged);
		Collections.sort(bySize, (a, b) -> sizes.get(a).compareTo(
				sizes.get(b)));
		for (LibraryImport.Staged one : bySize) {
			String path = one.path().toString().substring(top);
			newest = Math.max(newest, one.modified());
			try (InputStream in = new FileInputStream(one.file())) {
				files.put(path, DirectoryProjectFiles.revision(in));
			}
			if (sizes.get(one) <= left && !ShaderLanguage.isSoundName(
					path) && FileKind.hint(path, null) != FileKind.PICTURE) {
				byte[] text = StateFile.read(one.file());
				if (text != null && LineMerge.isText(text)) {
					texts.put(path, text);
					left -= text.length;
				}
			}
		}
		return new ZipRecord(null, zip != null ? zip : "", newest,
				System.currentTimeMillis(), files, texts);
	}

	ZipRecord in(ProjectPath folder) {
		return new ZipRecord(folder, zip, newest, unpacked, files, texts);
	}

	/** Returns whether it is kept, in state, where the store's facts are. */
	boolean keep(File state) {
		return keepAs(file(state, folder));
	}

	/** Beside that of the ZIP the folder came from, which stays. */
	boolean keepBeside(File state) {
		return keepAs(beside(state));
	}

	private File beside(File state) {
		return new File(file(state, folder).getPath() + "-" + name(
				bare(zip) + "\n" + new TreeMap<>(files)));
	}

	/**
	 * Keep now, of the same folder, in the place of was, or beside it where
	 * was is of a ZIP the folder was shared as: another answer to that one
	 * may still come. back: all is as before that.
	 */
	static boolean replace(File state, ZipRecord was, ZipRecord now,
			boolean back) throws IOException {
		ZipRecord first = read(file(state, now.folder));
		if (first != null && (first.is(was) || first.is(now))) {
			return (back ? was : now).keep(state);
		}
		return back ? StateFile.remove(now.beside(state))
				: now.keepBeside(state);
	}

	private boolean is(ZipRecord other) {
		return other != null && unpacked == other.unpacked &&
				zip.equals(other.zip) && files.equals(other.files);
	}

	boolean keepAs(File as) {
		return StateFile.replace(as, to -> {
			DataOutputStream out = new DataOutputStream(to);
			out.writeInt(MAGIC);
			out.writeUTF(folder.toString());
			out.writeUTF(zip);
			out.writeLong(newest);
			out.writeLong(unpacked);
			out.writeInt(files.size());
			for (Map.Entry<String, String> file : files.entrySet()) {
				byte[] text = texts.get(file.getKey());
				out.writeUTF(file.getKey());
				out.writeUTF(file.getValue());
				out.writeInt(text != null ? text.length : -1);
				out.write(text != null ? text : new byte[0]);
			}
			out.writeInt(MAGIC);
		});
	}

	// Null where it is not whole.
	static ZipRecord read(File file) throws IOException {
		byte[] bytes = StateFile.read(file);
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(bytes != null ? bytes
						: new byte[0]))) {
			boolean ours = in.readInt() == MAGIC;
			ZipRecord record = new ZipRecord(ProjectPath.of(in.readUTF()),
					in.readUTF(), in.readLong(), in.readLong(),
					new TreeMap<>(), new TreeMap<>());
			for (int i = in.readInt(); i > 0; --i) {
				String path = in.readUTF();
				record.files.put(path, in.readUTF());
				int size = in.readInt();
				if (size >= 0) {
					byte[] text = new byte[Math.min(size, in.available())];
					in.readFully(text);
					record.texts.put(path, text);
				}
			}
			return ours && in.readInt() == MAGIC ? record : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Of folder: a new one there replaces what was left of another. */
	static File file(File state, ProjectPath folder) {
		return new File(new File(state, "unzipped"), name(folder.toString()));
	}

	private static String name(String of) {
		return ProjectFiles.revision(of.getBytes(StandardCharsets.UTF_8))
				.replace("sha256:", "");
	}

	// To be read one by one: together they may be more than the memory.
	private static File[] all(File state) {
		// One with a dot was being written.
		File[] files = new File(state, "unzipped").listFiles(
				(in, name) -> name.indexOf('.') < 0);
		return files != null ? files : new File[0];
	}

	/** The folder one of records is of by now in state, or null. */
	static ProjectPath now(File state, ZipRecord... records)
			throws IOException {
		for (File file : all(state)) {
			ZipRecord is = read(file);
			for (ZipRecord record : records) {
				if (is != null && is.is(record)) {
					return is.folder;
				}
			}
		}
		return null;
	}

	static boolean any(PictureStore store) {
		return all(store.folder()).length > 0;
	}

	static PictureStore.Follower follower(File state) {
		return move -> {
			try {
				for (File file : all(state)) {
					ZipRecord record = read(file);
					if (record == null) {
						continue;
					}
					ProjectPath now = move.moved(record.folder);
					// What tells those of one folder apart stays.
					String own = file.getName().replaceFirst("^[^-]*", "");
					// The old one last: a process may end in between.
					if (!record.folder.equals(now) &&
							(now != null && !record.in(now).keepAs(new File(
									file(state, now).getPath() + own)) ||
									!StateFile.remove(new File(file(state,
											record.folder).getPath() +
											own)))) {
						return false;
					}
				}
				return true;
			} catch (IOException e) {
				return false;
			}
		};
	}

	/**
	 * The record of the folder of files, whose facts are in store, that this
	 * ZIP is of, or null. Of several folders that of the same ZIP, then of
	 * the latest, then of the one unpacked last; of it the record this ZIP
	 * was made from, see {@link #nearest}.
	 */
	ZipRecord find(PictureStore store, ProjectFiles files)
			throws IOException {
		store.enter();
		Following following = store.following().now();
		ProjectFiles walk = files.walk();
		ZipRecord best = null;
		for (File file : all(store.folder())) {
			ZipRecord record = read(file);
			ProjectPath folder = record == null ? null
					: following.current(record.folder);
			if (folder != null && !Asides.holds(folder) &&
					isOf(record) &&
					record.in(folder).isIn(walk) &&
					(best == null || isNearer(record, best))) {
				best = record.in(folder);
			}
		}
		return best == null || this.files.isEmpty() ? best
				: nearest(store, following, best);
	}

	// Of the records of the folder of found the one this ZIP differs least
	// from, whatever it is called. From a later one what the user changed in
	// between would look undone by others, so of two as near it is the older.
	private ZipRecord nearest(PictureStore store, Following following,
			ZipRecord found) throws IOException {
		ZipRecord nearest = found;
		int least = distance(found);
		for (File file : all(store.folder())) {
			ZipRecord record = read(file);
			if (record == null || !found.folder.equals(
					following.current(record.folder))) {
				continue;
			}
			int distance = distance(record);
			if (distance < least || distance == least &&
					record.unpacked < nearest.unpacked) {
				nearest = record.in(found.folder);
				least = distance;
			}
		}
		return nearest;
	}

	// How many files differ, and how many lines of those only one has.
	private int distance(ZipRecord other) {
		Set<String> all = new HashSet<>(files.keySet());
		all.addAll(other.files.keySet());
		int distance = 0;
		for (String file : all) {
			if (Objects.equals(files.get(file), other.files.get(file))) {
				continue;
			}
			++distance;
			Set<String> lines = lines(file);
			Set<String> others = other.lines(file);
			if (lines != null && others != null) {
				Set<String> both = new HashSet<>(lines);
				both.retainAll(others);
				distance += lines.size() + others.size() - 2 * both.size();
			}
		}
		return distance;
	}

	// None of a file that is not there, null of one that is no text.
	private Set<String> lines(String file) {
		byte[] text = texts.get(file);
		return text != null ? new HashSet<>(SourceText.split(text))
				: files.containsKey(file) ? null : Set.of();
	}

	private boolean isNearer(ZipRecord one, ZipRecord other) {
		boolean same = age(one) == Age.SAME;
		return same != (age(other) == Age.SAME) ? same
				: one.newest != other.newest ? one.newest > other.newest
				: one.unpacked > other.unpacked;
	}

	/** How this ZIP is to the one before; its times are only a hint. */
	Age age(ZipRecord before) {
		return files.equals(before.files) ? Age.SAME
				: newest < before.newest ? Age.OLDER : Age.NEWER;
	}

	/** One of which only the name is known: it is of any called alike. */
	static ZipRecord called(String zip) {
		return new ZipRecord(null, zip, ProjectStore.UNKNOWN, 0, Map.of(),
				Map.of());
	}

	// One half: no two of 53 strangers share as much, versions nearly always.
	boolean isOf(ZipRecord before) {
		return bare(zip).equals(bare(before.zip)) &&
				(files.isEmpty() || age(before) == Age.SAME ||
						isHalf(paths(), before.paths()) &&
								isHalf(lines(), before.lines()));
	}

	private static String bare(String zip) {
		return StoreProblem.nfc(zip).toLowerCase(Locale.ROOT)
				.replaceFirst(AGAIN, "");
	}

	// Whether half of the shorter one is in the other.
	private static boolean isHalf(Set<String> one, Set<String> other) {
		Set<String> both = new HashSet<>(one);
		both.retainAll(other);
		return !both.isEmpty() &&
				2 * both.size() >= Math.min(one.size(), other.size());
	}

	private Set<String> paths() {
		Set<String> paths = new HashSet<>();
		for (String path : files.keySet()) {
			paths.add(path.toLowerCase(Locale.ROOT));
		}
		return paths;
	}

	// Of the file that runs, or of all shaders where none does by itself,
	// without those any shader has.
	private Set<String> lines() {
		byte[] json = texts.get(ProjectManifest.FILE.toString());
		ProjectManifest manifest = json == null ? null : ProjectManifest
				.parse(SourceText.decode(json)).value();
		ProjectPath runs = ProjectManifest.mainShader("",
				manifest != null ? manifest.entry() : null,
				path -> files.containsKey(path.toString()));
		Set<String> lines = new HashSet<>();
		for (Map.Entry<String, byte[]> text : texts.entrySet()) {
			if (runs != null ? text.getKey().equals(runs.toString())
					: ShaderLanguage.listed(text.getKey()) ==
							ShaderLanguage.GLSL) {
				for (String line : SourceText.split(text.getValue())) {
					if (!ANY.matcher(line.trim()).matches()) {
						lines.add(line.trim());
					}
				}
			}
		}
		return lines;
	}

	// Not where the folder was emptied, or went without the app knowing.
	private boolean isIn(ProjectFiles walk) {
		for (String file : files.keySet()) {
			if (walk.exists(LibraryUpdate.below(folder, file))) {
				return true;
			}
		}
		return false;
	}
}
