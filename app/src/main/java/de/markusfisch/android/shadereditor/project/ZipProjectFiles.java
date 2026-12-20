package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.LibraryArchive.Limits;

/**
 * The files of one shader that came as a ZIP, read-only. The ZIP is
 * read whole and checked as an archive of a library is, so one entry
 * that cannot be a file of a project refuses all of it. Its files stay
 * in memory: nothing is unpacked to the disk, and the ZIP may go while
 * this is open.
 */
public final class ZipProjectFiles implements ProjectStore {
	/** Why there is no project in it, for the user. */
	public static final class Unusable extends Exception {
		private final boolean tooLarge;

		private Unusable(String reason, boolean tooLarge) {
			super(reason);
			this.tooLarge = tooLarge;
		}

		/** It holds more files or bytes than the limits allow. */
		public boolean tooLarge() {
			return tooLarge;
		}
	}

	// Of one shader, far above what one needs.
	static final Limits LIMITS = new Limits(200, 16L << 20);

	private final Map<ProjectPath, byte[]> files;

	private ZipProjectFiles(Map<ProjectPath, byte[]> files) {
		this.files = files;
	}

	public static ZipProjectFiles of(byte[] zip) throws Unusable {
		try {
			return new ZipProjectFiles(LibraryImport.contents(
					new ByteArrayInputStream(zip), LIMITS));
		} catch (LibraryArchive.TooLarge | LibraryArchive.TooMany e) {
			throw new Unusable(e.getMessage(), true);
		} catch (LibraryArchive.Refused e) {
			throw new Unusable(e.getMessage(), false);
		} catch (OutOfMemoryError e) {
			throw new Unusable("it does not fit into memory", true);
		}
	}

	/** The paths of its files. */
	public Set<ProjectPath> paths() {
		return files.keySet();
	}

	@Override
	public Read read(ProjectPath path) {
		byte[] bytes = files.get(path);
		return bytes == null
				? null
				: new Content(bytes, ProjectFiles.revision(bytes));
	}

	@Override
	public Read read(ProjectPath path, long limit) {
		byte[] bytes = files.get(path);
		return bytes != null && bytes.length > limit
				? new Failed(TOO_LARGE)
				: read(path);
	}

	@Override
	public byte[] head(ProjectPath path, int count) {
		byte[] bytes = files.get(path);
		return bytes == null
				? null
				: Arrays.copyOf(bytes,
						Math.min(count, bytes.length));
	}

	@Override
	public Listing list(ProjectPath folder) {
		String above = folder != null ? folder + "/" : "";
		List<Entry> entries = new ArrayList<>();
		Set<String> folders = new HashSet<>();
		for (Map.Entry<ProjectPath, byte[]> file : files.entrySet()) {
			String path = file.getKey().toString();
			if (!path.startsWith(above)) {
				continue;
			}
			String name = path.substring(above.length());
			int slash = name.indexOf('/');
			if (slash < 0) {
				entries.add(new Entry(name, false, file.getValue().length,
						UNKNOWN));
			} else if (folders.add(name.substring(0, slash))) {
				entries.add(new Entry(name.substring(0, slash), true));
			}
		}
		// It tells of no empty folder.
		return entries.isEmpty() && folder != null
				? null
				: new Entries(entries);
	}
}
