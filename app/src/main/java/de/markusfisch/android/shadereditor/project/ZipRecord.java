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

	// Of one folder.
	private static final int MOST = 8;
	private static final long MOST_BYTES = 4 << 20;
	// One that knows no ids.
	private static final int OLD = 0x5a495031;
	private static final int MAGIC = 0x5a495032;
	// Ends the name of the file of one the folder was shared as.
	private static final String SHARED = "-shared";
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

	/**
	 * Keep it beside those of its folder, which was updated by it or shared
	 * as it.
	 */
	boolean keepBeside(File state, boolean shared) {
		List<File> all = of(state, folder);
		for (File one : all) {
			if (isNamed(ids) && one.getName().contains("-" + ids.get(0))) {
				// The same, shared again.
				return true;
			}
		}
		File file = new File(beside(state) + (shared ? SHARED : ""));
		if (!keepAs(file)) {
			return false;
		}
		all.remove(file);
		all.add(0, file);
		// Without one of them more is asked. The first stays, the last two
		// it received, for an Undo, and the last it was shared as.
		List<File> old = new ArrayList<>();
		int received = 0;
		int sent = 0;
		long bytes = 0;
		for (File one : all) {
			bytes += one.length();
			if ((one.getName().endsWith(SHARED) ? ++sent > 1
					: ++received > 2) && one != file &&
					one != all.get(all.size() - 1)) {
				old.add(one);
			}
		}
		for (int count = all.size(); !old.isEmpty() &&
				(count > MOST || bytes > MOST_BYTES); --count) {
			File one = old.remove(old.size() - 1);
			bytes -= one.length();
			StateFile.remove(one);
		}
		return true;
	}

	/** Its name has the time, so that they are in order unread. */
	File beside(File state) {
		return new File(file(state, folder).getPath() + String.format(
				Locale.ROOT, "-%016x-%s", unpacked, ids.isEmpty() ||
						ids.get(0).equals(ZipOrigin.CHANGED)
						? name(zip + files) : ids.get(0)));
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
	 * files: those it had if nothing changed since. None is of a ZIP with a
	 * file that is here and not in files: it would look deleted here.
	 */
	static List<String> ids(File state, ProjectPath folder, String zip,
			Map<String, String> files, ProjectFiles walk)
			throws IOException {
		List<ZipRecord> records = new ArrayList<>();
		Set<String> left = new HashSet<>();
		for (File file : of(state, folder)) {
			ZipRecord record = read(file);
			if (record != null && record.leaves(files, folder, walk)) {
				left.add(record.ids.isEmpty() ? "" : record.ids.get(0));
			} else if (record != null) {
				records.add(record);
			}
		}
		ZipRecord last = records.isEmpty() ? null : records.get(0);
		if (last != null && last.isNamed(last.ids) &&
				last.files.equals(files) && bare(last.zip).equals(bare(zip)) &&
				Collections.disjoint(last.ids, left)) {
			return last.ids;
		}
		// Another may name it.
		List<String> ids = ZipOrigin.next(records);
		ids.removeAll(left);
		return ids;
	}

	private boolean leaves(Map<String, String> sent, ProjectPath folder,
			ProjectFiles walk) {
		for (String file : files.keySet()) {
			if (!sent.containsKey(file) &&
					walk.exists(LibraryUpdate.below(folder, file))) {
				return true;
			}
		}
		return false;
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
			out.writeInt(ids.size());
			for (String id : ids) {
				out.writeUTF(id);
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
			int magic = in.readInt();
			ZipRecord record = new ZipRecord(ProjectPath.of(in.readUTF()),
					in.readUTF(), in.readLong(), in.readLong(),
					new TreeMap<>(), new TreeMap<>(), new ArrayList<>());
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
			for (int i = magic == MAGIC ? in.readInt() : 0; i > 0; --i) {
				record.ids.add(in.readUTF());
			}
			return (magic == MAGIC || magic == OLD) &&
					in.readInt() == magic ? record : null;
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
						is.unpacked == record.unpacked &&
						is.zip.equals(record.zip)) {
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
	 * ZIP is of, or null. It is of this very ZIP, or the one it names first,
	 * or has the same files, or is the latest; without files where whatever
	 * differs is the user's to decide. Where this says nothing of itself or
	 * nobody wrote in the folder it is the last that one received.
	 */
	ZipRecord find(PictureStore store, ProjectFiles files)
			throws IOException {
		store.enter();
		List<File> all = all(store.folder());
		if (ids.isEmpty()) {
			List<File> last = new ArrayList<>();
			List<File> shared = new ArrayList<>();
			Set<String> folders = new HashSet<>();
			for (File file : all) {
				if (file.getName().endsWith(SHARED)) {
					shared.add(file);
				} else if (folders.add(file.getName().split("-")[0])) {
					last.add(file);
				}
			}
			ZipRecord received = nearest(last, store, files);
			if (received != null) {
				return received;
			}
			all = shared;
		}
		ZipRecord best = nearest(all, store, files);
		ZipRecord only = best == null ? null
				: best.untouched(store.folder(), files);
		return only != null ? only : best == null || best.isNamed(ids) || age(best) == Age.SAME
				? best : new ZipRecord(best.folder, best.zip, best.newest,
				best.unpacked, Map.of(), Map.of(), List.of());
	}

	// The last of its folder, where that was never shared and has the files
	// of it as they came: no word in there is the user's. Else null.
	private ZipRecord untouched(File state, ProjectFiles walk)
			throws IOException {
		ZipRecord last = this;
		for (File one : of(state, folder)) {
			ZipRecord next = read(one);
			if (next == null || one.getName().endsWith(SHARED)) {
				return null;
			}
			last = next.unpacked > last.unpacked ? next.in(folder) : last;
		}
		for (String file : last.files.keySet()) {
			if (!last.files.get(file).equals(walk.digest(
					LibraryUpdate.below(folder, file)))) {
				return null;
			}
		}
		return last;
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
					record.in(folder).isIn(walk) &&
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
				: one.unpacked > other.unpacked;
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
