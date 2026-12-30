package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import de.markusfisch.android.shadereditor.project.LibraryArchive.Facts;
import de.markusfisch.android.shadereditor.project.LibraryArchive.Limits;
import de.markusfisch.android.shadereditor.project.LibraryArchive.Refused;

/**
 * Writes the library as an archive, see {@link LibraryArchive}: every
 * file and folder of it that has no dot name, in the order of the
 * paths, each streamed, so that memory does not grow with the library.
 * The same library gives the same bytes, but for the time of the
 * export. Use it on the queue the projects work on.
 */
final class LibraryExport {
	/**
	 * What was written: how many files, and how many files and folders
	 * with a dot name were left out.
	 */
	record Written(int files, int hidden) {
	}

	private final DirectoryProjectFiles files;
	// The paths of the files, and of the empty folders with a slash.
	private final List<String> paths = new ArrayList<>();
	private int hidden;

	private LibraryExport(DirectoryProjectFiles files) {
		this.files = files;
	}

	/**
	 * Write the library of files to out, which is not closed, with what
	 * settings keeps of the files written.
	 *
	 * @param app  the version of the app
	 * @param time the time of the export
	 * @throws Refused     when the library cannot be an archive
	 * @throws IOException when out cannot be written
	 */
	static Written write(DirectoryProjectFiles files,
			LibrarySettings.State settings, String app, long time,
			Limits limits, OutputStream out) throws Refused, IOException {
		LibraryExport export = new LibraryExport(files);
		export.list(null, new LibraryArchive.Names(), limits);
		if (export.paths.isEmpty()) {
			throw new Refused(Said.of(Said.Kind.LIBRARY_EMPTY));
		}
		Collections.sort(export.paths);
		return new Written(zip(export.paths, export.facts(settings), app,
				time, limits.bytes(), new Source() {
					@Override
					public long modified(String path) throws Refused {
						return export.file(path).lastModified();
					}

					@Override
					public InputStream open(String path)
							throws Refused, IOException {
						return new FileInputStream(export.file(path));
					}
				}, out), export.hidden);
	}

	/** Where the files of an archive come from. */
	interface Source {
		long modified(String path) throws Refused;

		InputStream open(String path) throws Refused, IOException;
	}

	/**
	 * Write paths, sorted and checked, a folder with its last slash, to
	 * out, which is not closed: at most most bytes of them. Return how many
	 * files were written.
	 */
	static int zip(List<String> paths, Facts facts, String app, long time,
			long most, Source files, OutputStream out)
			throws Refused, IOException {
		ZipOutputStream zip = new ZipOutputStream(out);
		put(zip, LibraryArchive.FACTS, time);
		zip.write(LibraryArchive.text(app, time, facts));
		long left = most;
		byte[] buffer = new byte[8192];
		int written = 0;
		for (String path : paths) {
			if (path.endsWith("/")) {
				put(zip, path, files.modified(path.substring(0,
						path.length() - 1)));
				continue;
			}
			// What is kept is that of somebody who waits.
			zip.setLevel(path.startsWith(SharedState.FOLDER)
					? Deflater.BEST_SPEED : Deflater.DEFAULT_COMPRESSION);
			put(zip, path, files.modified(path));
			try (InputStream in = open(files, path)) {
				for (int n; (n = read(in, buffer, path)) > -1; ) {
					if ((left -= n) < 0) {
						throw new LibraryArchive.TooLarge(most);
					}
					zip.write(buffer, 0, n);
				}
			}
			++written;
		}
		zip.finish();
		return written;
	}

	private static Said unread(String path) {
		return Said.of(Said.Kind.NAMED, path,
				Said.of(Said.Kind.CANNOT_BE_READ));
	}

	// What cannot be read is told apart from an archive that cannot be
	// written.
	private static InputStream open(Source files, String path)
			throws Refused {
		try {
			return files.open(path);
		} catch (IOException e) {
			throw new Refused(unread(path));
		}
	}

	private static int read(InputStream in, byte[] buffer, String path)
			throws Refused {
		try {
			return in.read(buffer);
		} catch (IOException e) {
			throw new Refused(unread(path));
		}
	}

	private static void put(ZipOutputStream zip, String name, long time)
			throws IOException {
		ZipEntry entry = new ZipEntry(name);
		entry.setTime(time);
		zip.putNextEntry(entry);
	}

	// What is kept of the files that are written.
	private Facts facts(LibrarySettings.State settings) {
		Map<String, Float> qualities = new HashMap<>();
		for (Map.Entry<String, Float> quality :
				settings.qualities().entrySet()) {
			if (Collections.binarySearch(paths, quality.getKey()) > -1) {
				qualities.put(quality.getKey(), quality.getValue());
			}
		}
		ProjectPath template = settings.template();
		return new Facts(template != null && Collections.binarySearch(
				paths, template.toString()) > -1
				? template.toString()
				: null, qualities);
	}

	private void list(ProjectPath folder, LibraryArchive.Names names,
			Limits limits) throws Refused {
		if (!(files.list(folder) instanceof ProjectStore.Entries entries)) {
			throw new Refused(folder != null
					? Said.of(Said.Kind.NOT_LISTED_NAME, folder.toString())
					: Said.of(Said.Kind.NO_LIBRARY_LISTING));
		}
		String prefix = folder != null ? folder + "/" : "";
		boolean empty = true;
		for (ProjectStore.Entry entry : entries.entries()) {
			String name = prefix + entry.name();
			if (entry.name().startsWith(".")) {
				// Nobody misses what only the app put there.
				hidden += entry.name().equals(LibraryUpdate.ASIDE) ? 0 : 1;
				continue;
			}
			empty = false;
			if (entry.folder()) {
				names.folder(name);
				list(ProjectPath.parse(name).value(), names, limits);
			} else {
				names.file(name);
				add(name, limits);
			}
		}
		if (empty && folder != null) {
			add(prefix, limits);
		}
	}

	private void add(String path, Limits limits) throws Refused {
		if (paths.size() >= limits.entries() - 1) {
			throw new Refused(Said.of(Said.Kind.HOLDS_MORE_FILES,
					limits.entries()));
		}
		paths.add(path);
	}

	private File file(String path) throws Refused {
		File file;
		try {
			file = files.find(ProjectPath.parse(path).value());
		} catch (IOException e) {
			file = null;
		}
		if (file == null) {
			throw new Refused(unread(path));
		}
		return file;
	}
}
