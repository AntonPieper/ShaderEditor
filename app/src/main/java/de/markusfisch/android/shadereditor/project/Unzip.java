package de.markusfisch.android.shadereditor.project;

import androidx.core.util.Supplier;

import java.io.File;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
	/**
	 * What became of it: the new folder, or null with the problem, or
	 * with none when it was cancelled. unkept: the files are there,
	 * their qualities could not be kept.
	 */
	public record Result(ProjectPath folder, String problem,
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

	/** How many files it holds; 0 until it was read. */
	public int files() {
		return files;
	}

	/**
	 * Read the ZIP in, which is not closed. The new folder is named as
	 * the one folder everything in it is in, else as file, the name of
	 * the ZIP, else untitled. Returns why it cannot be unpacked, or null.
	 */
	String read(InputStream in, String file, String untitled) {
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
				throw new Refused("there is no shader in it");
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
			return e.getMessage();
		}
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
			String name = staged.path().getFileName();
			if (ShaderLanguage.listed(name) == ShaderLanguage.GLSL ||
					name.equals(ProjectManifest.FILE.toString())) {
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
			Collection<String> reserved, Supplier<String> barrier,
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
		private final Supplier<String> barrier;
		private final Qualities qualities;
		private final Unfinished unfinished;
		private ProjectPath folder;
		private ProjectStore.NewFolder made;
		private int next;

		private Writing(ProjectStore store, ProjectPath in,
				Collection<String> reserved, Supplier<String> barrier,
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
							staged.modified()), staged.path() +
							" cannot be written: ");
					++next;
					return null;
				}
				return end();
			} catch (Refused e) {
				return failed(cancelled ? null : e.getMessage());
			} catch (RuntimeException | OutOfMemoryError e) {
				return failed(e instanceof OutOfMemoryError
						? Projects.NO_MEMORY
						: String.valueOf(e.getMessage()));
			}
		}

		private void begin() throws Refused {
			mayChange();
			if (!(store.list(in) instanceof ProjectStore.Entries entries)) {
				throw new Refused("the folder it goes into cannot be listed");
			}
			List<String> names = new ArrayList<>(reserved);
			for (ProjectStore.Entry entry : entries.entries()) {
				names.add(entry.name());
			}
			String free = new Naming(names).unused(name, "");
			folder = ProjectPath.of(in != null ? in + "/" + free : free);
			ProjectStore.NewFolder begun = store.newFolder(folder);
			if (begun == null) {
				throw new Refused("nothing can be created in this folder");
			}
			check(begun.begin(), "");
			made = begun;
			if (!unfinished.note(begun.at())) {
				throw new Refused("there is no room to unpack it");
			}
		}

		private Result end() throws Refused {
			for (ProjectPath empty : archive.folders()) {
				check(made.createFolder(inside(empty)), empty +
						" cannot be created: ");
			}
			mayChange();
			check(made.end(), "");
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

		private Result failed(String problem) {
			if (made != null) {
				if (made.undo() instanceof ProjectStore.Refused refused) {
					problem = (problem != null ? problem + "; " : "") +
							made.at() + " could not be removed: " +
							refused.reason();
				}
				unfinished.forget();
			}
			return new Result(null, problem, false);
		}

		private void mayChange() throws Refused {
			String problem = barrier.get();
			if (problem != null) {
				throw new Refused(problem);
			}
		}

		private ProjectPath inside(ProjectPath path) {
			return ProjectPath.of(path.toString().substring(top.length()));
		}

		private void check(ProjectStore.Change change, String what)
				throws Refused {
			if (change instanceof ProjectStore.Refused refused) {
				throw new Refused(what + refused.reason());
			}
		}
	}

	/**
	 * What is being unpacked, in a small file, so that the next process
	 * removes what this one leaves when it ends in between.
	 */
	static final class Unfinished {
		private final File file;
		private final String key;
		// What this one wrote into it.
		private byte[] own;

		/** @param key the session of the folder it is unpacked into */
		Unfinished(File file, String key) {
			this.file = file;
			this.key = key;
		}

		boolean note(ProjectPath at) {
			own = (key + "\n" + at).getBytes(StandardCharsets.UTF_8);
			return StateFile.replace(file, own);
		}

		// Only its own: the next one may have begun.
		void forget() {
			try {
				if (Arrays.equals(StateFile.read(file), own)) {
					StateFile.remove(file);
				}
			} catch (IOException e) {
				// The next process sees what it names.
			}
		}

		interface Stores {
			ProjectStore of(String key);
		}

		/** Remove what file says was left, from the store it is in. */
		static void sweep(File file, Stores stores) {
			byte[] note;
			try {
				note = StateFile.read(file);
			} catch (IOException e) {
				return;
			}
			if (note == null) {
				return;
			}
			String[] left = new String(note, StandardCharsets.UTF_8)
					.split("\n", 2);
			if (left.length == 2) {
				stores.of(left[0]).deleteUnfinished(ProjectPath.of(left[1]));
			}
			// Once: later it may be somebody's folder.
			StateFile.remove(file);
		}
	}
}
