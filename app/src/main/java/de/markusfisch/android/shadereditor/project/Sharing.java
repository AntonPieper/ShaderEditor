package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What is shared of a project: entry and every file it reads, with the
 * bytes it had when asked, the libraries it uses whole, and nothing else
 * of the folder.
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
	 * alone, which need not run. Nothing is compiled. What leaves has no
	 * path to a library of one's own.
	 *
	 * @throws IOException when the file itself cannot be read
	 */
	static Sharing of(ProjectStore files, ProjectPath running,
			ProjectPath shown, Builtins builtins) throws IOException {
		CapturedFiles read = running != null
				? read(files, running, builtins)
				: null;
		ProjectPath entry = running;
		if (read == null || !read.contents().containsKey(shown)) {
			read = read(files, shown, builtins);
			entry = shown;
		}
		if (!read.contents().containsKey(entry)) {
			throw new IOException(CapturedFiles.problem(entry,
					read.read(entry)));
		}
		Sharing all = collect(files, read, entry);
		for (Map.Entry<String, byte[]> file : all.files.entrySet()) {
			if (isManifest(file.getKey())) {
				file.setValue(relink(file.getValue(),
						path -> path.startsWith("../") ? null : path));
			}
		}
		return all;
	}

	static CapturedFiles read(ProjectFiles files, ProjectPath entry,
			Builtins builtins) {
		CapturedFiles read = new CapturedFiles(files, ProjectLimits.DEFAULT);
		PassGraph.discover(read, entry, ProjectLimits.DEFAULT, builtins);
		return read;
	}

	static boolean isManifest(String path) {
		return ("/" + path).endsWith("/" + ProjectManifest.FILE);
	}

	// A manifest that is not UTF-8 stays as it is.
	static byte[] relink(byte[] manifest, ProjectManifest.Relink relink) {
		return SourceText.decode(manifest) == null ? manifest
				: ProjectManifest.relink(new String(manifest,
						StandardCharsets.UTF_8), relink)
				.getBytes(StandardCharsets.UTF_8);
	}

	/**
	 * What a copy of what entry read takes (SPEC 10): those files; of each
	 * library one of them is in and its project's manifest names, the whole
	 * folder; the manifest of each project whose libraries are read, one
	 * that makes entry portable where the project has none.
	 */
	static Sharing collect(ProjectStore files, CapturedFiles read,
			ProjectPath entry) {
		Map<String, byte[]> taken = new TreeMap<>();
		Set<String> missing = new LinkedHashSet<>();
		List<ProjectPath> markers = new ArrayList<>();
		for (SourceAssembly.Dependency used : read.dependencies()) {
			ProjectPath path = used.path();
			if (used.marks()) {
				markers.add(path);
				continue;
			}
			ProjectFiles.Content content = read.contents().get(path);
			if (content == null || !path.equals(entry) &&
					("/" + path).contains("/.")) {
				missing.add(path.toString());
				continue;
			}
			taken.put(path.toString(), content.bytes());
		}
		ProjectStore walk = files.walk();
		Set<ProjectPath> manifests = new LinkedHashSet<>();
		for (ProjectPath folder : libraries(walk, taken.keySet(), manifests)) {
			add(walk, folder, taken, missing);
		}
		for (ProjectPath marker : markers) {
			manifests.add(ProjectManifest.beside(marker));
		}
		for (ProjectPath manifest : manifests) {
			ProjectFiles.Read own = walk.read(manifest);
			if (own instanceof ProjectFiles.Content content) {
				taken.put(manifest.toString(),
						manifest.equals(ProjectManifest.FILE)
								? naming(content.bytes(), entry)
								: content.bytes());
				continue;
			} else if (own != null) {
				missing.add(manifest.toString());
			}
			// A main.frag marks the folder. It does so in the copy too
			// where it is there, and where it runs or runs nothing.
			String main = manifest.toString().replace(
					ProjectManifest.FILE.toString(),
					ProjectManifest.MAIN.toString());
			if (!taken.containsKey(main) ||
					manifest.equals(ProjectManifest.FILE) &&
							!entry.equals(ProjectManifest.MAIN)) {
				taken.put(manifest.toString(),
						ProjectManifest.standIn(manifest, entry));
			}
		}
		return new Sharing(entry, taken, new ArrayList<>(missing));
	}

	// The folders in lib/ that hold one of paths and are named by the
	// manifest of their project, which is added to manifests.
	private static Set<ProjectPath> libraries(ProjectStore files,
			Set<String> paths, Set<ProjectPath> manifests) {
		Set<ProjectPath> folders = new LinkedHashSet<>();
		Map<ProjectPath, Set<String>> named = new HashMap<>();
		for (String path : paths) {
			String[] parts = path.split("/");
			String project = "";
			for (int i = 0; i + 2 < parts.length; ++i) {
				if (parts[i].equals("lib") && (!project.isEmpty() ||
						files.noProject() == null)) {
					ProjectPath manifest = ProjectPath.of(project +
							ProjectManifest.FILE);
					Set<String> keys = named.get(manifest);
					if (keys == null) {
						keys = libraries(files, manifest);
						named.put(manifest, keys);
					}
					if (keys.contains(parts[i + 1])) {
						manifests.add(manifest);
						folders.add(ProjectPath.of(project + "lib/" +
								parts[i + 1]));
					}
				}
				project += parts[i] + "/";
			}
		}
		return folders;
	}

	private static Set<String> libraries(ProjectStore files,
			ProjectPath manifest) {
		if (files.read(manifest) instanceof ProjectFiles.Content content) {
			String text = SourceText.decode(content.bytes());
			ProjectParseResult<ProjectManifest> read = text != null
					? ProjectManifest.parse(text)
					: null;
			if (read != null && read.isSuccess()) {
				return read.value().libraries().keySet();
			}
		}
		return Set.of();
	}

	// Every file below folder that is not hidden.
	private static void add(ProjectStore files, ProjectPath folder,
			Map<String, byte[]> taken, Set<String> missing) {
		ProjectStore.Listing listing = files.list(folder);
		if (!(listing instanceof ProjectStore.Entries entries)) {
			missing.add(folder.toString());
			return;
		}
		for (ProjectStore.Entry entry : entries.entries()) {
			ProjectParseResult<ProjectPath> path = ProjectPath.parse(
					folder + "/" + entry.name());
			if (ProjectPath.isHidden(entry.name())) {
				continue;
			} else if (!path.isSuccess()) {
				missing.add(folder + "/" + entry.name());
			} else if (entry.folder()) {
				add(files, path.value(), taken, missing);
			} else if (!taken.containsKey(path.value().toString())) {
				if (files.read(path.value())
						instanceof ProjectFiles.Content content) {
					taken.put(path.value().toString(), content.bytes());
				} else {
					missing.add(path.value().toString());
				}
			}
		}
	}

	// The root's manifest with entry as its entry.
	private static byte[] naming(byte[] manifest, ProjectPath entry) {
		String text = SourceText.decode(manifest);
		ProjectParseResult<ProjectManifest> read = text != null
				? ProjectManifest.parse(text)
				: null;
		if (read == null || !read.isSuccess() || isManifest(entry.toString())) {
			return manifest;
		}
		String own = new String(manifest, StandardCharsets.UTF_8);
		ProjectManifest.Edit edit = ProjectManifest.retarget(own,
				read.value().entry().toString(), entry.toString());
		return edit == null || read.value().entry().equals(entry) ? manifest
				: (own.substring(0, edit.start()) + edit.text() +
				own.substring(edit.end())).getBytes(StandardCharsets.UTF_8);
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
			// In a ZIP every project lies in a folder; the library's top is
			// no project.
			String in = library == null && (files.containsKey(
					ProjectManifest.MAIN.toString()) || files.containsKey(
					ProjectManifest.FILE.toString())) ? name + "/" : "";
			Map<String, byte[]> zipped = new TreeMap<>();
			for (String file : files.keySet()) {
				ProjectPath path = names.file(file);
				if (path == null) {
					throw new LibraryArchive.Refused(file + " is hidden");
				}
				float kept = library != null ? library.quality(path)
						: path.equals(entry) ? quality : 1f;
				if (kept != 1f) {
					qualities.put(in + file, kept);
				}
				zipped.put(in + file, files.get(file));
			}
			LibraryExport.zip(new ArrayList<>(zipped.keySet()),
					new LibraryArchive.Facts(null, qualities), app, time,
					LibraryArchive.Limits.DEFAULT, new LibraryExport.Source() {
						@Override
						public long modified(String path) {
							return time;
						}

						@Override
						public InputStream open(String path) {
							return new ByteArrayInputStream(zipped.get(path));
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
