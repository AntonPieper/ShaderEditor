package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.text.Normalizer;
import java.util.List;

/**
 * The files of a folder that overlaps the library's without being it,
 * such as the root of the app's own files, or a folder in the library
 * opened as a project of its own before such folders opened in the
 * library. Nothing is created, renamed, moved or deleted at or under the
 * library's folder from here: only the library changes its names, and
 * only it follows them with its unsaved text, pictures, wallpaper and
 * running file. Saving a file that is there stays, as the write checks
 * the revision that was read, and so does reading. The root lists nothing
 * in the library's folder, whose files are the library's.
 */
final class LibraryGuard implements ProjectStore {
	static final String REASON =
			"the library's files change only in the library";

	private final ProjectStore files;
	// The library's folder in the root; null when the root is in it.
	private final ProjectPath library;

	private LibraryGuard(ProjectStore files, ProjectPath library) {
		this.files = files;
		this.library = library;
	}

	// The files of root as they are when root is the library's folder or
	// does not overlap it.
	static ProjectStore of(ProjectStore files, File root, File library) {
		String inLibrary = below(library, root);
		if (inLibrary != null) {
			return inLibrary.isEmpty()
					? files
					: new LibraryGuard(files, null);
		}
		String inRoot = below(root, library);
		if (inRoot == null) {
			return files;
		}
		ProjectParseResult<ProjectPath> path = ProjectPath.parse(inRoot);
		return new LibraryGuard(files, path.isSuccess() ? path.value() : null);
	}

	/**
	 * Return the path of file in folder, "" for folder itself, as the file
	 * system resolves both, or null when it is not in folder.
	 */
	static String below(File folder, File file) {
		try {
			File in = folder.getCanonicalFile();
			String path = "";
			for (File f = file.getCanonicalFile(); f != null;
					f = f.getParentFile()) {
				if (f.equals(in)) {
					return path;
				}
				String name = Normalizer.normalize(f.getName(),
						Normalizer.Form.NFC);
				path = path.isEmpty() ? name : name + "/" + path;
			}
		} catch (IOException e) {
			// Not known to be in it.
		}
		return null;
	}

	@Override
	public Read read(ProjectPath path) {
		return files.read(path);
	}

	@Override
	public Read read(ProjectPath path, long limit) {
		return files.read(path, limit);
	}

	@Override
	public byte[] head(ProjectPath path, int count) {
		return files.head(path, count);
	}

	// Nothing in a folder of the library, whose files are not of this project;
	// what is no folder, or cannot be read, is told as it is.
	@Override
	public Listing list(ProjectPath folder) {
		Listing listing = files.list(folder);
		return library != null && guards(folder) && listing instanceof Entries
				? new Entries(List.of())
				: listing;
	}

	@Override
	public ProjectStore walk() {
		return new LibraryGuard(files.walk(), library);
	}

	// A folder there offers writing for its files, so that a project in the
	// library still saves and is not read-only.
	@Override
	public Offers offers(ProjectPath path) {
		Offers offers = files.offers(path);
		return guards(path)
				? new Offers(offers.write() || offers.create(), false, false,
						false, false)
				: offers;
	}

	@Override
	public void forgetListings() {
		files.forgetListings();
	}

	// Only to a file that is there at that revision.
	@Override
	public Change write(ProjectPath path, byte[] bytes,
			String expectedRevision) {
		return expectedRevision == null && guards(path)
				? refused()
				: files.write(path, bytes, expectedRevision);
	}

	@Override
	public Change write(ProjectPath path, Source source,
			String expectedRevision) {
		return expectedRevision == null && guards(path)
				? refused()
				: files.write(path, source, expectedRevision);
	}

	@Override
	public Change createFolder(ProjectPath folder) {
		return guards(folder) ? refused() : files.createFolder(folder);
	}

	// Neither out of nor into the library.
	@Override
	public Change rename(ProjectPath from, ProjectPath to) {
		return guards(from) || guards(to)
				? refused()
				: files.rename(from, to);
	}

	@Override
	public Change delete(ProjectPath path) {
		return guards(path) ? refused() : files.delete(path);
	}

	// Why the project of files renames no name in the texts at paths, or null
	// when it may: it does not list the library's shaders that use the name.
	static String refusesRename(ProjectStore files, List<ProjectPath> paths) {
		if (files instanceof LibraryGuard guard && guard.library != null) {
			for (ProjectPath path : paths) {
				if (guard.guards(path)) {
					return REASON;
				}
			}
		}
		return null;
	}

	// At or under the library's folder; the root is when it is in it.
	private boolean guards(ProjectPath path) {
		return library == null || path != null && (path.equals(library) ||
				path.toString().startsWith(library + "/"));
	}

	private static Change refused() {
		return new Refused(Refusal.UNSUPPORTED, REASON);
	}
}
