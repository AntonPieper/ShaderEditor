package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What is shared of a project: entry and every file it reads, with the
 * bytes it had when asked, and nothing else of the folder.
 *
 * @param files   by path, in their order
 * @param missing the paths of those that do not go along: absent,
 *                unreadable or too large, or with a dot name
 */
public record Sharing(ProjectPath entry, Map<String, byte[]> files,
		List<String> missing) {
	// A mail app may read what it was given only when the mail is sent.
	private static final long KEPT_MILLIS = 24 * 60 * 60 * 1000L;

	/**
	 * Of running, null for none, when it is or reads shown, else of shown
	 * alone, which need not run. Nothing is compiled.
	 *
	 * @throws IOException when the file itself cannot be read
	 */
	static Sharing of(ProjectFiles files, ProjectPath running,
			ProjectPath shown, Builtins builtins) throws IOException {
		CapturedFiles read = running != null
				? read(files, running, builtins)
				: null;
		return read != null && read.contents().containsKey(shown)
				? of(read, running)
				: of(read(files, shown, builtins), shown);
	}

	static CapturedFiles read(ProjectFiles files, ProjectPath entry,
			Builtins builtins) {
		CapturedFiles read = new CapturedFiles(files, ProjectLimits.DEFAULT);
		PassGraph.discover(read, entry, ProjectLimits.DEFAULT, builtins);
		return read;
	}

	private static Sharing of(CapturedFiles read, ProjectPath entry)
			throws IOException {
		if (!read.contents().containsKey(entry)) {
			throw new IOException(CapturedFiles.problem(entry,
					read.read(entry)));
		}
		Map<String, byte[]> files = new TreeMap<>();
		List<String> missing = new ArrayList<>();
		for (SourceAssembly.Dependency used : read.dependencies()) {
			ProjectPath path = used.path();
			ProjectFiles.Content content = read.contents().get(path);
			if (used.marks()) {
				ProjectPath manifest = ProjectManifest.beside(path);
				files.put(manifest.toString(),
						ProjectManifest.standIn(manifest, entry));
				continue;
			}
			if (content == null || !path.equals(entry) &&
					("/" + path).contains("/.")) {
				missing.add(path.toString());
				continue;
			}
			files.put(path.toString(), content.bytes());
		}
		return new Sharing(entry, files, missing);
	}

	/** Return the text of the only file, or null. */
	public String text() {
		return files.size() == 1
				? SourceText.decode(files.get(entry.toString()))
				: null;
	}

	/**
	 * Write an archive Import library reads to a folder of its own below
	 * shared, where those older than a day go. On the projects' queue.
	 *
	 * @param name    of the file, without its ending
	 * @param quality of entry where library, null for another folder,
	 *                keeps none
	 * @throws IOException with why there is none; then nothing is left
	 */
	public File write(File shared, String name, LibrarySettings library,
			float quality, String app, long time) throws IOException {
		for (File old : list(shared)) {
			if (time - old.lastModified() > KEPT_MILLIS) {
				remove(old);
			}
		}
		Map<String, Float> qualities = new TreeMap<>();
		File folder = new File(shared, String.valueOf(time));
		File zip = new File(folder, name + ".zip");
		folder.mkdirs();
		try (OutputStream out = new FileOutputStream(zip)) {
			LibraryArchive.Names names = new LibraryArchive.Names();
			for (String file : files.keySet()) {
				ProjectPath path = names.file(file);
				if (path == null) {
					throw new LibraryArchive.Refused(file + " is hidden");
				}
				float kept = library != null ? library.quality(path)
						: path.equals(entry) ? quality : 1f;
				if (kept != 1f) {
					qualities.put(file, kept);
				}
			}
			LibraryExport.zip(new ArrayList<>(files.keySet()),
					new LibraryArchive.Facts(null, qualities), app, time,
					LibraryArchive.Limits.DEFAULT, new LibraryExport.Source() {
						@Override
						public long modified(String path) {
							return time;
						}

						@Override
						public InputStream open(String path) {
							return new ByteArrayInputStream(files.get(path));
						}
					}, out);
			return zip;
		} catch (LibraryArchive.Refused e) {
			remove(folder);
			throw new IOException(e.getMessage(), e);
		} catch (IOException e) {
			remove(folder);
			throw new IOException("the file cannot be written" +
					(e.getMessage() != null ? ": " + e.getMessage() : ""), e);
		}
	}

	// A folder of one file.
	private static void remove(File folder) {
		for (File file : list(folder)) {
			file.delete();
		}
		folder.delete();
	}

	private static File[] list(File folder) {
		File[] files = folder.listFiles();
		return files != null ? files : new File[0];
	}
}
