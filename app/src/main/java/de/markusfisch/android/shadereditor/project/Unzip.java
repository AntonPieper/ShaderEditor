package de.markusfisch.android.shadereditor.project;

import androidx.core.util.Supplier;

import java.io.File;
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
	private LibraryImport.Archive archive;
	// The one folder everything is in, with its slash, or "".
	private String top;
	private String name;

	/** @param staging a folder of its own, which need not be there */
	Unzip(File staging) {
		this.staging = staging;
	}

	public void cancel() {
		cancelled = true;
	}

	boolean isCancelled() {
		return cancelled;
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
							return super.read(bytes, offset, length);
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
					: top.substring(0, top.length() - 1), untitled);
			archive = read;
			files = read.files().size();
			return null;
		} catch (Refused e) {
			discard();
			return e.said();
		}
	}

	/**
	 * Why the ZIP in file cannot be unpacked where its own list of entries
	 * says so before any is read: it has no shader. Else null, also where
	 * there is no list to be had, as of a pipe.
	 */
	static Said refusal(FileChannel file) {
		List<String> names = listed(file);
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

	/** Whether the list of entries of the ZIP in file has a state. */
	static boolean carriesState(FileChannel file) {
		List<String> names = listed(file);
		return names != null && names.contains(SharedState.LIST);
	}

	// The names the list at the end has, or null.
	private static List<String> listed(FileChannel file) {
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
		String first = archive.files().get(0).path().toString();
		String top = first.substring(0, first.indexOf('/') + 1);
		for (Staged staged : archive.files()) {
			if (!staged.path().toString().startsWith(top)) {
				return "";
			}
		}
		for (ProjectPath folder : archive.folders()) {
			if (!folder.toString().startsWith(top)) {
				return "";
			}
		}
		return top;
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
		return new Writing(store, in, reserved, barrier, qualities,
				unfinished);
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

		/** Do the next step; return null while there are more. */
		Result step() {
			try {
				if (cancelled) {
					return failed(null);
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
				return failed(cancelled ? null : e.said());
			} catch (RuntimeException | OutOfMemoryError e) {
				return failed(cancelled ? null
						: e instanceof OutOfMemoryError
						? Said.of(Said.Kind.OUT_OF_MEMORY)
						: Said.reason(e.getMessage()));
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
			check(begun.begin(), null, null);
			made = begun;
			List<String> planned = new ArrayList<>();
			for (Staged staged : archive.files()) {
				planned.add(inside(staged.path()).toString());
			}
			for (ProjectPath empty : archive.folders()) {
				planned.add(inside(empty) + "/");
			}
			if (!unfinished.note(begun.at(), planned)) {
				throw new Refused(Said.of(Said.Kind.NO_ROOM_TO_UNPACK));
			}
		}

		private Result end() throws Refused {
			for (ProjectPath empty : archive.folders()) {
				check(made.createFolder(inside(empty)),
						Said.Kind.NOT_CREATED, empty);
			}
			mayChange();
			check(made.end(), null, null);
			unfinished.forget();
			Map<ProjectPath, Float> kept = new LinkedHashMap<>();
			for (Staged staged : archive.files()) {
				Float quality = archive.facts().qualities().get(
						staged.path().toString());
				kept.put(ProjectPath.of(folder + "/" +
						inside(staged.path())), quality != null
						? quality : 1f);
			}
			return new Result(folder, null,
					qualities != null && !qualities.keep(kept));
		}

		private Result failed(Said problem) {
			if (made != null) {
				if (made.undo() instanceof ProjectStore.Refused refused) {
					Said left = Said.of(Said.Kind.NOT_REMOVED_SAYS,
							made.at().toString(), refused.said());
					problem = problem != null
							? Said.of(Said.Kind.ALSO, problem, left) : left;
				} else {
					unfinished.forget();
				}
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
	 * so that the next process removes what this one leaves. The file goes
	 * only once the new folder is whole or known to be gone.
	 */
	static final class Unfinished {
		private final File folder;
		private final String key;
		private File note;

		/** @param key the session of the folder it is made in */
		Unfinished(File folder, String key) {
			this.folder = folder;
			this.key = key;
		}

		/** @param inside see {@link ProjectStore#deleteUnfinished} */
		boolean note(ProjectPath at, Collection<String> inside) {
			StringBuilder text = new StringBuilder(key).append('\n')
					.append(at);
			for (String path : inside) {
				text.append('\n').append(path);
			}
			note = new File(folder, UUID.randomUUID().toString());
			return StateFile.replace(note,
					text.toString().getBytes(StandardCharsets.UTF_8));
		}

		void forget() {
			if (note != null) {
				StateFile.remove(note);
			}
		}

		interface Stores {
			ProjectStore of(String key);
		}

		/** The notes in folder, which the caller sweeps one by one. */
		static List<File> notes(File folder) {
			File[] there = folder.listFiles();
			return there != null ? Arrays.asList(there) : new ArrayList<>();
		}

		/**
		 * Remove what note says was left, from the store it is in; the note
		 * stays for the next time while that is refused.
		 */
		static void sweep(File note, Stores stores) {
			byte[] bytes;
			try {
				bytes = StateFile.read(note);
			} catch (IOException e) {
				return;
			}
			if (bytes == null) {
				return;
			}
			String[] left = new String(bytes, StandardCharsets.UTF_8)
					.split("\n");
			if (left.length >= 2 && stores.of(left[0]).deleteUnfinished(
					ProjectPath.of(left[1]), Arrays.asList(left)
							.subList(2, left.length))
					instanceof ProjectStore.Refused) {
				return;
			}
			StateFile.remove(note);
		}
	}
}
