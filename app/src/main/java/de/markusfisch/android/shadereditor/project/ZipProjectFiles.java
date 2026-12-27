package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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

		private final Said said;

		private Unusable(Said said, boolean tooLarge) {
			super(said.english());
			this.said = said;
			this.tooLarge = tooLarge;
		}

		/** It holds more files or bytes than the limits allow. */
		public Said said() {
			return said;
		}

		public boolean tooLarge() {
			return tooLarge;
		}
	}

	// Of one shader: the files a build reads (ProjectLimits) and 128
	// that it does not, such as texts and pictures.
	static final Limits LIMITS = new Limits(
			ProjectLimits.DEFAULT.filesRead() + 128, 16L << 20);

	private final Map<ProjectPath, byte[]> files;

	private ZipProjectFiles(Map<ProjectPath, byte[]> files) {
		this.files = files;
	}

	public static ZipProjectFiles of(byte[] zip) throws Unusable {
		return of(zip, LIMITS.bytes());
	}

	/** As above, where its files may have most bytes together. */
	public static ZipProjectFiles of(byte[] zip, long most) throws Unusable {
		return of(zip, new Limits(LIMITS.entries(), most));
	}

	static ZipProjectFiles of(byte[] zip, Limits limits) throws Unusable {
		try {
			return new ZipProjectFiles(LibraryImport.contents(
					new ByteArrayInputStream(zip), limits));
		} catch (LibraryArchive.TooLarge | LibraryArchive.TooMany e) {
			throw new Unusable(e.said(), true);
		} catch (LibraryArchive.Refused e) {
			throw new Unusable(e.said(), false);
		} catch (OutOfMemoryError e) {
			throw new Unusable(Said.of(Said.Kind.OUT_OF_MEMORY), true);
		}
	}

	/**
	 * The library name with those it needs, as a library of one's own has
	 * them: its folder with a manifest that says named, and the others in
	 * its lib/. parts are their ZIPs by the folder each gets, the library's
	 * own among them.
	 */
	public static ZipProjectFiles library(String name,
			Map<String, String> named, Map<String, ZipProjectFiles> parts) {
		Map<ProjectPath, byte[]> files = new HashMap<>();
		for (Map.Entry<String, ZipProjectFiles> part : parts.entrySet()) {
			String folder = part.getKey().equals(name) ? name + "/"
					: name + "/lib/" + part.getKey() + "/";
			for (Map.Entry<ProjectPath, byte[]> file :
					part.getValue().files.entrySet()) {
				String path = file.getKey().toString();
				String inside = path.substring(path.indexOf('/') + 1);
				// Only the site says what it needs, and where that is.
				if (!inside.startsWith("lib/") && !inside.equals(
						ProjectManifest.FILE.toString())) {
					files.put(ProjectPath.of(folder + inside),
							file.getValue());
				}
			}
		}
		String manifest = "{}\n";
		for (Map.Entry<String, String> one : named.entrySet()) {
			manifest = ProjectManifest.add(manifest, one.getKey(),
					one.getValue());
		}
		files.put(ProjectPath.of(name + "/" + ProjectManifest.FILE),
				manifest.getBytes(StandardCharsets.UTF_8));
		return new ZipProjectFiles(files);
	}

	/** What its files hold together. */
	public long bytes() {
		long bytes = 0;
		for (byte[] file : files.values()) {
			bytes += file.length;
		}
		return bytes;
	}

	/** Whether all its files are in the one folder name. */
	public boolean isFolder(String name) {
		for (ProjectPath path : files.keySet()) {
			if (!path.toString().startsWith(name + "/")) {
				return false;
			}
		}
		return !files.isEmpty();
	}

	/** The one folder all its files are in, or null. */
	public String folder() {
		for (ProjectPath path : files.keySet()) {
			String text = path.toString();
			int slash = text.indexOf('/');
			return slash > 0 && isFolder(text.substring(0, slash))
					? text.substring(0, slash) : null;
		}
		return null;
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
