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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * What a ZIP held: a later one is known by it as of the same shader, and an
 * update of the folder merges from it. It is kept for the folder the ZIP was
 * unpacked into, a file for each beside what else is kept by path, which it
 * follows (FILES 5.1c). One that is not whole counts as none. Each ZIP the
 * folder was shared as or updated by has one beside that.
 *
 * @param folder   null for a ZIP that is not unpacked
 * @param zip      the ZIP's own name
 * @param newest   the latest time in it, or {@link ProjectStore#UNKNOWN}
 * @param unpacked when it was read
 * @param files    the revision of each file, by its path in the folder
 * @param texts    what those hold that are text, as far as {@link #TEXTS}
 * @param ids      its own and those it was made from, see {@link ZipOrigin},
 *                 or none
 */
record ZipRecord(ProjectPath folder, String zip, long newest, long unpacked,
		Map<String, String> files, Map<String, byte[]> texts,
		List<String> ids) {
	enum Age {
		SAME, NEWER, OLDER
	}

	/** The most bytes of texts that are kept of a ZIP. */
	static final int TEXTS = 2 << 20;

	// Of one folder; tests set it.
	static int most = 6;
	private static final long MOST_BYTES = 4 << 20;
	private static final int MAGIC = 0x5a495031;
	// End the name of the file of one the folder was shared as, of one that
	// was passed on as it came, so that no word in it is the user's, and of
	// one received where this or one before left files out.
	private static final String SHARED = "-shared";
	private static final String PASSED = "-passed";
	private static final String LACKS = "-part";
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
				System.currentTimeMillis(), files, texts, List.of());
	}

	ZipRecord from(List<String> ids) {
		return new ZipRecord(folder, zip, newest, unpacked, files, texts, ids);
	}

	ZipRecord in(ProjectPath folder) {
		return new ZipRecord(folder, zip, newest, unpacked, files, texts, ids);
	}

	/** Returns whether it is kept in state, as the first of a new folder. */
	boolean keep(File state) {
		for (File left : of(state, folder)) {
			StateFile.remove(left);
		}
		return keepAs(file(state, folder));
	}

	/** Keep it beside those of its folder, updated by it or shared as it. */
	boolean keepBeside(File state, boolean shared) throws IOException {
		List<File> all = of(state, folder);
		ZipRecord newest = all.isEmpty() ? null : read(all.get(0));
		File came = last(all, false);
		ZipRecord last = came != null ? read(came) : null;
		if (shared ? newest != null && newest.ids.indexOf(ids.get(0)) == 0
				: last != null && isOne(last) && age(last) == Age.SAME) {
			// The same, shared again, or an update that goes on.
			return true;
		}
		// In the order they are kept in, whatever the clock says.
		String[] name = all.isEmpty() ? new String[0]
				: all.get(0).getName().split("-");
		long number = name.length > 1 ? Long.parseLong(name[1], 16) + 1 : 1;
		if (!keepAs(new File(file(state, folder).getPath() + String.format(
				Locale.ROOT, "-%016x-%s", number, ids.isEmpty() ||
						ids.get(0).equals(ZipOrigin.CHANGED)
						? name(zip + files) : ids.get(0)) +
				(!shared ? ids.contains(ZipOrigin.PART) || lacks(came)
						? LACKS : ""
						: last != null && last.files.entrySet().containsAll(
						files.entrySet()) ? PASSED : SHARED)))) {
			return false;
		}
		// Without one of them more is asked. The first stays, the last two
		// it received, for an Undo, and the last it was shared as, also
		// before the last it received.
		all = of(state, folder);
		int first = all.size() - 1;
		long bytes = all.get(first).length();
		int received = 0;
		boolean sent = false;
		for (int i = 0; i < first; ++i) {
			File one = all.get(i);
			bytes += one.length();
			boolean stays = false;
			if (one.getName().endsWith(SHARED)) {
				stays = !sent;
				sent = true;
			} else if (isReceived(one)) {
				stays = ++received <= 2;
				sent &= received > 1;
			}
			if (!stays && (i > most || bytes > MOST_BYTES)) {
				StateFile.remove(one);
			}
		}
		return true;
	}

	/** Take it away again, and all the folder was shared as since. */
	boolean undo(File state) throws IOException {
		List<File> since = new ArrayList<>();
		for (File file : of(state, folder)) {
			since.add(file);
			ZipRecord record = isReceived(file) ? read(file) : null;
			if (record != null && isOne(record) && age(record) == Age.SAME) {
				boolean gone = true;
				for (File one : since) {
					gone &= StateFile.remove(one);
				}
				return gone;
			}
		}
		return true;
	}

	private boolean isOne(ZipRecord record) {
		return unpacked == record.unpacked && zip.equals(record.zip);
	}

	private static boolean isReceived(File file) {
		return !file.getName().endsWith(SHARED) &&
				!file.getName().endsWith(PASSED);
	}

	// Whether its owner may not know what a folder lacks that received came.
	private static boolean lacks(File came) throws IOException {
		ZipRecord record = came != null ? read(came) : null;
		return record != null && (came.getName().endsWith(LACKS) ||
				record.ids.contains(ZipOrigin.PART));
	}

	// The last of one folder's that it was shared as, or received, or null.
	private static File last(List<File> all, boolean shared) {
		for (File file : all) {
			if (shared ? file.getName().endsWith(SHARED) : isReceived(file)) {
				return file;
			}
		}
		return null;
	}

	private static List<File> of(File state, ProjectPath folder) {
		String name = file(state, folder).getName();
		List<File> files = new ArrayList<>();
		for (File file : all(state)) {
			if ((file.getName() + "-").startsWith(name + "-")) {
				files.add(file);
			}
		}
		return files;
	}

	/**
	 * The ids a ZIP called zip gets that folder is shared as and that holds
	 * files: those it had if nothing changed since. part: files of it are
	 * left out, or were when it came here.
	 */
	static List<String> ids(File state, ProjectPath folder, String zip,
			Map<String, String> files, boolean part) throws IOException {
		List<ZipRecord> records = new ArrayList<>();
		List<File> all = of(state, folder);
		for (File file : all) {
			ZipRecord record = read(file);
			if (record != null) {
				records.add(record);
			}
		}
		ZipRecord last = records.isEmpty() ? null : records.get(0);
		List<String> ids = new ArrayList<>(last != null &&
				last.isNamed(last.ids) && last.files.equals(files) &&
				bare(last.zip).equals(bare(zip)) ? last.ids
				: ZipOrigin.next(records));
		ids.remove(ZipOrigin.PART);
		if (part || lacks(last(all, false))) {
			ids.add(ZipOrigin.PART);
		}
		return ids;
	}

	// Whether ids has its own.
	private boolean isNamed(List<String> ids) {
		return !this.ids.isEmpty() && ids.contains(this.ids.get(0)) &&
				!this.ids.get(0).equals(ZipOrigin.CHANGED);
	}

	boolean keepAs(File as) {
		return StateFile.replace(as, to -> {
			DataOutputStream out = new DataOutputStream(to);
			out.writeInt(MAGIC);
			out.writeUTF(folder.toString());
			// One of before there were ids has the name alone.
			out.writeUTF(zip.replace('\n', ' ') + (ids.isEmpty() ? "" : "\n") +
					String.join("\n", ids));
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
			ProjectPath folder = ProjectPath.of(in.readUTF());
			List<String> said = Arrays.asList(in.readUTF().split("\n", -1));
			ZipRecord record = new ZipRecord(folder, said.get(0), in.readLong(),
					in.readLong(), new TreeMap<>(), new TreeMap<>(),
					said.subList(1, said.size()));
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

	// To be read one by one: together they may be more than the memory. Of
	// each folder the newest first and that it came from last.
	private static List<File> all(File state) {
		// One with a dot was being written.
		File[] files = new File(state, "unzipped").listFiles(
				(in, name) -> name.indexOf('.') < 0);
		List<File> all = new ArrayList<>(Arrays.asList(
				files != null ? files : new File[0]));
		Collections.sort(all, Collections.reverseOrder());
		return all;
	}

	/** The folder one of records is of by now in state, or null. */
	static ProjectPath now(File state, ZipRecord... records)
			throws IOException {
		for (File file : all(state)) {
			ZipRecord is = read(file);
			for (ZipRecord record : records) {
				// Of one it is not merged from record has no files.
				if (is != null && record != null &&
						is.isOne(record)) {
					return is.folder;
				}
			}
		}
		return null;
	}

	static boolean any(PictureStore store) {
		return !all(store.folder()).isEmpty();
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
									!StateFile.remove(file))) {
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
	 * ZIP is of, or null: what an update merges from. Without files where
	 * whatever differs is the user's to decide.
	 */
	ZipRecord find(PictureStore store, ProjectFiles files)
			throws IOException {
		store.enter();
		File state = store.folder();
		List<File> all = all(state);
		if (ids.isEmpty()) {
			List<File> received = new ArrayList<>();
			Set<String> folders = new HashSet<>();
			for (File file : all) {
				if (isReceived(file) &&
						folders.add(file.getName().split("-")[0])) {
					received.add(file);
				}
			}
			ZipRecord last = nearest(received, store, files);
			if (last != null) {
				return last;
			}
		}
		ZipRecord best = nearest(all, store, files);
		if (best == null) {
			return null;
		}
		boolean same = age(best) == Age.SAME;
		List<File> own = of(state, best.folder);
		File sent = last(own, true);
		File came = last(own, false);
		ZipRecord last = came == null ? null : told(read(came));
		if (last != null && (same ? !isIn(own.subList(0, own.indexOf(came)))
				// Else it is another friend's, or misses words of the user's.
				: (last.isNamed(ids) || !(best.isNamed(ids) &&
						last.isNewTo(ids)) && (sent == null ||
						ids.contains(sent.getName().split("-")[2]))) &&
						last.isAsCame(files.walk()))) {
			return last;
		}
		return same || best.isNamed(ids) ? best : new ZipRecord(best.folder,
				best.zip, best.newest, best.unpacked, Map.of(), Map.of(),
				List.of());
	}

	// Whether one of files has what this has.
	private boolean isIn(List<File> files) throws IOException {
		for (File file : files) {
			ZipRecord record = told(read(file));
			if (record != null && age(record) == Age.SAME) {
				return true;
			}
		}
		return false;
	}

	// Whether who made the ZIP of by did not have what this was made from.
	private boolean isNewTo(List<String> by) {
		int first = ids.indexOf(ZipOrigin.CHANGED) + 1;
		return first >= ids.size() || !by.contains(ids.get(first));
	}

	// Whether nobody wrote in its files since.
	private boolean isAsCame(ProjectFiles walk) {
		for (Map.Entry<String, String> file : files.entrySet()) {
			if (!file.getValue().equals(walk.digest(LibraryUpdate.below(
					folder, file.getKey())))) {
				return false;
			}
		}
		return true;
	}

	// Record without the files that this leaves out and says nothing of.
	private ZipRecord told(ZipRecord record) {
		if (record != null && ids.contains(ZipOrigin.PART)) {
			record.files.keySet().retainAll(files.keySet());
			record.texts.keySet().retainAll(files.keySet());
		}
		return record;
	}

	/** Whether this, which came is the base of, is an earlier text again. */
	boolean isOlder(File state, ZipRecord came) throws IOException {
		return age(came) == Age.OLDER || !ids.isEmpty() &&
				isIn(of(state, came.folder));
	}

	private ZipRecord nearest(List<File> records, PictureStore store,
			ProjectFiles files) throws IOException {
		Following following = store.following().now();
		ProjectFiles walk = files.walk();
		ZipRecord best = null;
		for (File file : records) {
			ZipRecord record = read(file);
			ProjectPath folder = record == null ? null
					: following.current(record.folder);
			if (folder != null && !Asides.holds(folder) &&
					(record.isNamed(ids) || isOf(record)) &&
					told(record).in(folder).isIn(walk) &&
					(best == null || isNearer(record, best))) {
				best = record.in(folder);
			}
		}
		return best;
	}

	private boolean isNearer(ZipRecord one, ZipRecord other) {
		boolean same = age(one) == Age.SAME;
		int nearer = named(one) - named(other);
		return nearer != 0 ? nearer < 0
				: same != (age(other) == Age.SAME) ? same
				: one.newest != other.newest ? one.newest > other.newest
				// Of one folder the newest is first.
				: !one.folder.equals(other.folder) &&
						one.unpacked > other.unpacked;
	}

	// Where this names record, before all where record is of this very ZIP.
	private int named(ZipRecord record) {
		return record.ids.equals(ids) && age(record) == Age.SAME ? -1
				: record.isNamed(ids) ? ids.indexOf(record.ids.get(0))
				: ids.size();
	}

	/** How this ZIP is to the one before; its times are only a hint. */
	Age age(ZipRecord before) {
		return files.equals(before.files) ? Age.SAME
				: newest < before.newest ? Age.OLDER : Age.NEWER;
	}

	/** One of which only the name is known: it is of any called alike. */
	static ZipRecord called(String zip) {
		return new ZipRecord(null, zip, ProjectStore.UNKNOWN, 0, Map.of(),
				Map.of(), List.of());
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
