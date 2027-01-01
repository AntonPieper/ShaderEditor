package de.markusfisch.android.shadereditor.project;

import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import de.markusfisch.android.shadereditor.project.LibraryArchive.Refused;
import de.markusfisch.android.shadereditor.project.LibraryImport.Staged;

/**
 * A ZIP that is opened like a folder: read whole and checked as an
 * archive of a library is, see {@link LibraryImport}, and then written
 * into a new folder of any store. What it was read into stays until it
 * is discarded, so that another folder can be chosen where one refuses
 * it. {@link #cancel} is for any thread, the rest for the one that does
 * the work.
 */
public final class Unzip {
	static final Said NO_SHADER = Said.of(Said.Kind.NO_SHADER);

	/**
	 * What became of it: the new folder, or null with the problem, or
	 * with none when it was cancelled. unkept: the files are there,
	 * their qualities could not be kept.
	 */
	public record Result(ProjectPath folder, Said problem,
			boolean unkept) {
	}

	/** Keeps the qualities; returns whether they are kept. */
	interface Qualities {
		boolean keep(Map<ProjectPath, Float> qualities);
	}

	private final File staging;
	private volatile boolean cancelled;
	private volatile int files;
	// How large it is and how much of it was read, 0 where nobody knows.
	private volatile long size;
	private long taken;
	private volatile Consumer<Integer> onDone;
	private volatile int done;
	private volatile KeptStore.Arrived added;
	private LibraryImport.Archive archive;
	// The one folder everything is in, with its slash, or "".
	private String top;
	private String name;
	private Writing last;
	// What it holds, or null, and where that is kept of its new folder.
	private ZipRecord record;
	private File records;

	/** @param staging a folder of its own, which need not be there */
	Unzip(File staging) {
		this.staging = staging;
	}

	public void cancel() {
		cancelled = true;
	}

	public boolean isCancelled() {
		return cancelled;
	}

	/**
	 * onDone hears, on any thread, how far taking its state in is, of 100:
	 * half of it is reading the ZIP, half keeping what was in it.
	 */
	public void setOnDone(Consumer<Integer> onDone) {
		this.onDone = onDone;
	}

	void setSize(long size) {
		this.size = size;
	}

	/** A screen made again finds the state this ZIP added: still as new. */
	public KeptStore.Arrived added(KeptStore.Arrived now) {
		added = now.added() ? now : added;
		return added != null && added.number() == now.number() ? added : now;
	}

	/** So many bytes of all of the state are kept. */
	public void kept(long bytes, long all) {
		done(50 + 50 * bytes / Math.max(1, all));
	}

	private void done(long percent) {
		int now = (int) Math.min(100, percent);
		Consumer<Integer> hears = onDone;
		if (now != done && hears != null) {
			done = now;
			hears.accept(now);
		}
	}

	/** The state it carries, or null; null until it was read. */
	public SharedState state() {
		return archive != null ? archive.state() : null;
	}

	LibraryImport.Archive archive() {
		return archive;
	}

	/** How many files it holds; 0 until it was read. */
	public int files() {
		return files;
	}

	/**
	 * Read the ZIP in, which is not closed. The new folder is named as
	 * the one folder everything in it is in, else as file, the name of
	 * the ZIP, else untitled. Returns why it cannot be unpacked, or null.
	 */
	Said read(InputStream in, String file, String untitled) {
		try {
			LibraryImport.Archive read = LibraryImport.read(
					new FilterInputStream(in) {
						@Override
						public int read(byte[] bytes, int offset, int length)
								throws IOException {
							if (cancelled) {
								throw new IOException("cancelled");
							}
							int count = super.read(bytes, offset, length);
							taken += Math.max(0, count);
							if (size > 0) {
								done(Math.min(50, 50 * taken / size));
							}
							return count;
						}
					}, staging);
			if (!holdsShader(read)) {
				throw new Refused(NO_SHADER);
			}
			top = top(read);
			String stem = file != null &&
					file.toLowerCase(Locale.ROOT).endsWith(".zip")
					? file.substring(0, file.length() - 4)
					: file;
			name = Naming.stem(top.isEmpty() ? stem
					: ProjectPath.of(top + "-").getFolder()
							.replaceFirst(".*/", ""), untitled);
			archive = read;
			files = read.files().size();
			record = record(file);
			return null;
		} catch (Refused e) {
			discard();
			return e.said();
		}
	}

	// Null where it cannot be made: a ZIP without one is unpacked as ever.
	private ZipRecord record(String file) {
		try {
			ZipRecord read = state() != null ? null
					: ZipRecord.of(file, archive.files(), top.length());
			ZipOrigin from = archive.from();
			// Of another folder: the paths are not those it was made with.
			return read == null || from == null || !from.top().equals(top)
					? read : read.from(from.of(read.files()));
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			return null;
		}
	}

	/** What it holds, once it was read, or null. */
	ZipRecord record() {
		return record;
	}

	/** Read zip, which the library was shared as, for {@link #keepShared}. */
	void readShared(File zip) {
		try (InputStream in = new FileInputStream(zip)) {
			read(in, zip.getName(), "");
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			// As one that holds nothing.
		} finally {
			discard();
		}
	}

	/** Keep what it held for the folder of library it is of, if any. */
	void keepShared(Library library) throws IOException {
		recordIn(library.store());
		if (record != null && records != null && !record.ids().isEmpty()) {
			ProjectPath folder = ProjectPath.of(
					top.substring(0, top.length() - 1));
			if (library.files().list(folder) instanceof ProjectStore.Entries) {
				record.in(folder).keepBeside(records, true);
			}
		}
	}

	/** Where the file is that goes to path in the folder. */
	File file(String path) {
		for (Staged staged : archive.files()) {
			if (staged.path().toString().equals(top + path)) {
				return staged.file();
			}
		}
		throw new IllegalArgumentException(path);
	}

	/** Keep what it held for the folder it goes into, in store, or null. */
	void recordIn(PictureStore store) {
		// One written while a move waits would go where that folder went.
		records = store != null && store.enter() == null ? store.folder()
				: null;
	}

	/**
	 * Why the ZIP in file cannot be unpacked where its own list of entries
	 * says so before any is read: it has no shader. Else null, also where
	 * there is no list to be had, as of a pipe.
	 */
	static Said refusal(FileChannel file) {
		List<String> names = listed(file, new long[1]);
		if (names == null) {
			// What does not add up is for read() to tell.
			return null;
		}
		for (String path : names) {
			// A library's export may hold no shader, it has this.
			if (isShader(path) || path.equals(LibraryArchive.FACTS)) {
				return null;
			}
		}
		return names.isEmpty() ? null : NO_SHADER;
	}

	/**
	 * Why the ZIP in file, which carries a state, is not taken where there
	 * are free bytes: what it says it holds is there twice until it is in.
	 * Else null. One that says less than it holds is stopped as it is read.
	 */
	static Said lacksRoom(FileChannel file, long free) {
		long[] bytes = {0};
		if (listed(file, bytes) == null || bytes[0] <= free / 2) {
			return null;
		}
		return Said.of(Said.Kind.NEEDS_ROOM,
				(2 * bytes[0] + 999_999) / 1_000_000);
	}

	/** Whether the list of entries of the ZIP in file has a state. */
	static boolean carriesState(FileChannel file) {
		List<String> names = listed(file, new long[1]);
		return names != null && names.contains(SharedState.LIST);
	}

	// The names the list at the end has, or null; unpacked gets the bytes it
	// says they take.
	private static List<String> listed(FileChannel file, long[] unpacked) {
		try {
			// The record at the end, after which only a comment may come.
			ByteBuffer tail = bytes(file, Math.max(0, file.size() - 0x10015),
					(int) Math.min(file.size(), 0x10015));
			int end = tail.limit() - 22;
			while (end >= 0 && (tail.getInt(end) != 0x06054b50 ||
					end + 22 + (tail.getShort(end + 20) & 0xffff) !=
							tail.limit())) {
				--end;
			}
			if (end < 0) {
				return null;
			}
			int entries = tail.getShort(end + 10) & 0xffff;
			int size = tail.getInt(end + 12);
			if (size > file.size()) {
				return null;
			}
			ByteBuffer list = bytes(file,
					tail.getInt(end + 16) & 0xffffffffL, size);
			List<String> names = new ArrayList<>();
			for (int i = 0, at = 0; i < entries; ++i) {
				if (list.getInt(at) != 0x02014b50) {
					return null;
				}
				byte[] name = new byte[list.getShort(at + 28) & 0xffff];
				list.position(at + 46);
				list.get(name);
				names.add(new String(name, StandardCharsets.UTF_8));
				unpacked[0] += list.getInt(at + 24) & 0xffffffffL;
				at += 46 + name.length + (list.getShort(at + 30) & 0xffff) +
						(list.getShort(at + 32) & 0xffff);
			}
			return names;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private static ByteBuffer bytes(FileChannel file, long from, int count)
			throws IOException {
		ByteBuffer bytes = ByteBuffer.allocate(count)
				.order(ByteOrder.LITTLE_ENDIAN);
		while (bytes.hasRemaining() &&
				file.read(bytes, from + bytes.position()) >= 0) {
			// Until it is full or the file ends.
		}
		bytes.flip();
		return bytes;
	}

	// Whether it is of the app's: an export of a library, or with a shader.
	static boolean isOurs(LibraryImport.Archive archive) {
		return archive.facts() != LibraryArchive.Facts.NONE ||
				holdsShader(archive);
	}

	// A path of an entry: a shader, or what makes a project of its folder.
	private static boolean isShader(String path) {
		String name = path.substring(path.lastIndexOf('/') + 1);
		return ShaderLanguage.listed(name) == ShaderLanguage.GLSL ||
				name.equals(ProjectManifest.FILE.toString());
	}

	/** Remove what it was read into. */
	void discard() {
		Library.remove(staging);
	}

	private OutputStream untilCancelled(OutputStream out) {
		return new FilterOutputStream(out) {
			@Override
			public void write(byte[] bytes, int offset, int count)
					throws IOException {
				if (cancelled) {
					throw new IOException("cancelled");
				}
				out.write(bytes, offset, count);
			}
		};
	}

	private static boolean holdsShader(LibraryImport.Archive archive) {
		for (Staged staged : archive.files()) {
			if (isShader(staged.path().toString())) {
				return true;
			}
		}
		return false;
	}

	private static String top(LibraryImport.Archive archive) {
		ZipOrigin from = archive.from();
		if (from != null && isTop(from.top(), archive)) {
			return from.top();
		}
		String first = archive.files().get(0).path().toString();
		String top = first.substring(0, first.indexOf('/') + 1);
		return isTop(top, archive) ? top : "";
	}

	// Whether all of it is in the folder top, which has its slash.
	private static boolean isTop(String top, LibraryImport.Archive archive) {
		for (Staged staged : archive.files()) {
			if (!staged.path().toString().startsWith(top)) {
				return false;
			}
		}
		for (ProjectPath folder : archive.folders()) {
			if (!folder.toString().startsWith(top)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Write it into a new folder of in, the root when null.
	 *
	 * @param reserved  names the new folder may not have, besides those
	 *                  that are there
	 * @param barrier   says why nothing may be changed now, or null
	 * @param qualities where the qualities go, or null
	 * @param unfinished remembers what an ended process leaves
	 */
	Writing into(ProjectStore store, ProjectPath in,
			Collection<String> reserved, Supplier<Said> barrier,
			Qualities qualities, Unfinished unfinished) {
		return last = new Writing(store, in, reserved, barrier, qualities,
				unfinished);
	}

	/**
	 * Remove the folder it was written into last, with what was made in it,
	 * when nobody wants it any more after the last step.
	 */
	ProjectStore.Change undo() {
		if (records != null) {
			StateFile.remove(ZipRecord.file(records, last.folder));
		}
		return last.made.undo();
	}

	/**
	 * Writes one file a step, so that whatever else waits for the
	 * storage is done between two. When a step fails or it is cancelled,
	 * all it made is removed again.
	 */
	final class Writing {
		private final ProjectStore store;
		private final ProjectPath in;
		private final Collection<String> reserved;
		private final Supplier<Said> barrier;
		private final Qualities qualities;
		private final Unfinished unfinished;
		private ProjectPath folder;
		private ProjectStore.NewFolder made;
		private int next;
		// It ended without the folder, why is null when it was cancelled.
		private boolean failed;
		private Said why;

		private Writing(ProjectStore store, ProjectPath in,
				Collection<String> reserved, Supplier<Said> barrier,
				Qualities qualities, Unfinished unfinished) {
			this.store = store;
			this.in = in;
			this.reserved = reserved;
			this.barrier = barrier;
			this.qualities = qualities;
			this.unfinished = unfinished;
		}

		/** How many files are written. */
		int written() {
			return next;
		}

		/**
		 * Do the next step; return null while there are more, or while
		 * {@link #undone} is due.
		 */
		Result step() {
			try {
				if (cancelled) {
					return fail(null);
				} else if (made == null) {
					begin();
					return null;
				} else if (next < archive.files().size()) {
					Staged staged = archive.files().get(next);
					check(made.write(inside(staged.path()), out ->
									staged.writeTo(untilCancelled(out)),
							staged.modified()), Said.Kind.NOT_WRITTEN,
							staged.path());
					++next;
					return null;
				}
				return end();
			} catch (Refused e) {
				return fail(cancelled ? null : e.said());
			} catch (RuntimeException | OutOfMemoryError e) {
				return fail(cancelled ? null
						: e instanceof OutOfMemoryError
						? Said.of(Said.Kind.OUT_OF_MEMORY)
						: Said.caught(e));
			}
		}

		private void begin() throws Refused {
			mayChange();
			if (!(store.list(in) instanceof ProjectStore.Entries entries)) {
				throw new Refused(Said.of(Said.Kind.TARGET_NOT_LISTED));
			}
			List<String> names = new ArrayList<>(reserved);
			for (ProjectStore.Entry entry : entries.entries()) {
				names.add(entry.name());
			}
			String free = new Naming(names).unused(name, "");
			folder = ProjectPath.of(in != null ? in + "/" + free : free);
			ProjectStore.NewFolder begun = store.newFolder(folder);
			if (begun == null) {
				throw new Refused(Said.of(Said.Kind.NOTHING_CREATED));
			}
			begun = unfinished.noting(begun, Said.Kind.NO_ROOM_TO_UNPACK);
			ProjectStore.Change change = begun.begin();
			if (change instanceof ProjectStore.Refused refused &&
					refused.refusal() == ProjectStore.Refusal.PARTIAL) {
				// Something stays: told also when it is cancelled.
				why = refused.said();
			}
			check(change, null, null);
			made = begun;
		}

		private Result end() throws Refused {
			for (ProjectPath empty : archive.folders()) {
				check(made.createFolder(inside(empty)),
						Said.Kind.NOT_CREATED, empty);
			}
			mayChange();
			check(made.end(), null, null);
			Map<ProjectPath, Float> kept = new LinkedHashMap<>();
			for (Staged staged : archive.files()) {
				Float quality = archive.facts().qualities().get(
						staged.path().toString());
				kept.put(ProjectPath.of(folder + "/" +
						inside(staged.path())), quality != null
						? quality : 1f);
			}
			if (record != null && records != null) {
				try {
					record.in(folder).keep(records);
				} catch (RuntimeException | OutOfMemoryError e) {
					// The folder stands, whether that is kept or not.
				}
			}
			return new Result(folder, null,
					qualities != null && !qualities.keep(kept));
		}

		private Result fail(Said problem) {
			failed = true;
			if (why == null) {
				why = problem;
			}
			return null;
		}

		/** Whether the next is {@link #undone} instead of a step. */
		boolean isFailed() {
			return failed;
		}

		/**
		 * Remove what it made. Nothing else has to do with that, so
		 * nothing need wait for it.
		 */
		Result undone() {
			Said problem = why;
			if (made != null &&
					made.undo() instanceof ProjectStore.Refused refused) {
				Said left = Said.of(Said.Kind.NOT_REMOVED_SAYS,
						made.at().toString(), refused.said());
				problem = problem != null
						? Said.of(Said.Kind.ALSO, problem, left) : left;
			}
			return new Result(null, problem, false);
		}

		private void mayChange() throws Refused {
			Said problem = barrier.get();
			if (problem != null) {
				throw new Refused(problem);
			}
		}

		private ProjectPath inside(ProjectPath path) {
			return ProjectPath.of(path.toString().substring(top.length()));
		}

		// what: the sentence about path, or null for the reason alone.
		private void check(ProjectStore.Change change, Said.Kind what,
				ProjectPath path) throws Refused {
			if (change instanceof ProjectStore.Refused refused) {
				throw new Refused(what == null ? refused.said()
						: Said.of(what, path.toString(), refused.said()));
			}
		}
	}

	/**
	 * What is being made, in a small file of its own in a folder of them,
	 * so that the next process removes what this one leaves. It is there
	 * before the new folder is, and goes only once that is whole or known to
	 * be gone. A line is added before and after each file, so it tells
	 * the app's from what others put there. NUL ends each field, as no name
	 * has one: the session, where it is, its mark, and then pairs of a path
	 * and its proof, see {@link ProjectStore#deleteUnfinished}.
	 */
	static final class Unfinished {
		private static final String TOLD = "";

		private final File folder;
		private final String key;

		/** @param key the session of the folder it is made in */
		Unfinished(File folder, String key) {
			this.folder = folder;
			this.key = key;
		}

		/** made, noted; noRoom is why it is refused where that fails. */
		ProjectStore.NewFolder noting(ProjectStore.NewFolder made,
				Said.Kind noRoom) {
			File note = new File(folder, UUID.randomUUID().toString());
			return new ProjectStore.NewFolder() {
				@Override
				public ProjectStore.Change begin() {
					if (!StateFile.replace(note, fields(key,
							made.at().toString(), made.mark()))) {
						return full();
					}
					ProjectStore.Change change = made.begin();
					if (change instanceof ProjectStore.Refused) {
						StateFile.remove(note);
					}
					return change;
				}

				@Override
				public ProjectPath at() {
					return made.at();
				}

				@Override
				public ProjectStore.Change write(ProjectPath inside,
						ProjectStore.Source source, long modified) {
					if (!add(note, inside.toString(), "")) {
						return full();
					}
					ProjectStore.Change change = made.write(inside, source,
							modified);
					if (change instanceof ProjectStore.Done done &&
							done.revision() != null &&
							!add(note, inside.toString(), done.revision())) {
						return full();
					}
					return change;
				}

				@Override
				public ProjectStore.Change createFolder(ProjectPath inside) {
					return add(note, inside + "/", "")
							? made.createFolder(inside) : full();
				}

				@Override
				public ProjectStore.Change end() {
					return forget(made.end());
				}

				@Override
				public ProjectStore.Change undo() {
					ProjectStore.Change change = forget(made.undo());
					if (change instanceof ProjectStore.Refused &&
							note.exists()) {
						// By who asked for it.
						add(note, TOLD, "");
					}
					return change;
				}

				private ProjectStore.Change forget(
						ProjectStore.Change change) {
					if (change instanceof ProjectStore.Done) {
						StateFile.remove(note);
					}
					return change;
				}

				private ProjectStore.Change full() {
					return new ProjectStore.Refused(
							ProjectStore.Refusal.FAILED, Said.of(noRoom));
				}
			};
		}

		private static byte[] fields(String... fields) {
			return (String.join("\0", fields) + "\0").getBytes(
					StandardCharsets.UTF_8);
		}

		// Not forced to the disk: it is for a process that ends.
		private static boolean add(File note, String path, String proof) {
			try {
				Disk.REAL.write(note, out -> out.write(fields(path, proof)),
						true);
				return true;
			} catch (IOException e) {
				return false;
			}
		}

		interface Stores {
			/** Null where there is no such session any more. */
			ProjectStore of(String key);
		}

		/** The notes in folder, which the caller sweeps one by one. */
		static List<File> notes(File folder) {
			File[] there = folder.listFiles();
			return there != null ? Arrays.asList(there) : new ArrayList<>();
		}

		/**
		 * Remove what note says was left, from the store it is in; the note
		 * stays for the next time while that is refused. Returns why, for
		 * the user, unless that was told before; else null.
		 */
		static Said sweep(File note, Stores stores) {
			byte[] bytes;
			try {
				bytes = StateFile.read(note);
			} catch (IOException e) {
				return null;
			}
			if (bytes == null) {
				return null;
			}
			String[] fields = new String(bytes, StandardCharsets.UTF_8)
					.split("\0", -1);
			// Else it was cut short before the folder was made.
			ProjectStore store = fields.length > 3 ? stores.of(fields[0])
					: null;
			if (store == null) {
				StateFile.remove(note);
				return null;
			}
			Map<String, String> made = new HashMap<>();
			for (int i = 3; i + 2 < fields.length; i += 2) {
				made.put(fields[i], fields[i + 1]);
			}
			boolean told = made.remove(TOLD) != null;
			if (!(store.deleteUnfinished(ProjectPath.of(fields[1]), fields[2],
					made) instanceof ProjectStore.Refused refused)) {
				StateFile.remove(note);
				return null;
			} else if (told) {
				return null;
			}
			add(note, TOLD, "");
			return Said.of(Said.Kind.NOT_REMOVED_SAYS, fields[1],
					refused.said());
		}
	}
}
