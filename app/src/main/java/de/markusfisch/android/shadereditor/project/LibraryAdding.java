package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Adds a library to the project of a file (SPEC 8.1): its files into
 * {@code lib/} and its line into the manifest. Either all of it is done
 * or nothing. On the projects' queue.
 */
public final class LibraryAdding {
	// The folder of the app's assets that holds its libraries.
	public static final String BUNDLED = "libraries";

	/**
	 * A library: the folder of files it lies in, its name, and what a
	 * manifest says of where it came from.
	 */
	public record Source(ProjectStore files, ProjectPath folder, String name,
			String value) {
	}

	/**
	 * What was done: whether files were copied, the path to include, and
	 * the entries that a manifest that was there before still has to get,
	 * see {@link #named}.
	 */
	public record Added(boolean copied, String include,
			ProjectPath manifest, Map<String, String> names,
			Library.Copy copy, Map<ProjectPath, byte[]> written) {
		public boolean wrote(ProjectPath path) {
			return written.containsKey(path);
		}

		/**
		 * Removes what was written, or returns the file that was changed
		 * since and leaves all of it.
		 */
		public String takeBack(ProjectStore files) {
			for (Map.Entry<ProjectPath, byte[]> file : written.entrySet()) {
				if (!(files.read(file.getKey())
						instanceof ProjectFiles.Content content &&
						Arrays.equals(content.bytes(), file.getValue()))) {
					return file.getKey().toString();
				}
			}
			return copy.undo();
		}
	}

	/** The text of a manifest that has unsaved text, else null. */
	public interface Edited {
		String text(ProjectPath manifest);
	}

	// Why nothing was added.
	public static final class Refused extends Exception {
		Refused(String message) {
			super(message);
		}
	}

	private LibraryAdding() {
	}

	/**
	 * Add library to the project of file.
	 */
	public static Added add(ProjectStore files, ProjectPath file,
			Edited edited, Source library)
			throws Refused {
		if (ShaderLanguage.of(file.toString()) != ShaderLanguage.GLSL) {
			throw new Refused(file.getFileName() + " is no shader");
		}
		ProjectPath marker = ProjectManifest.marker(file, files.noProject(),
				files::exists);
		if (marker == null) {
			throw new Refused(files.noProject() != null
					? files.noProject() : ProjectManifest.NONE);
		}
		ProjectPath at = ProjectManifest.beside(marker);
		String lib = (at.getFolder().isEmpty() ? "" : at.getFolder() + "/") +
				"lib";
		String manifest = edited.text(at);
		if (manifest == null) {
			ProjectFiles.Read read = files.read(at);
			if (read instanceof ProjectFiles.Content content) {
				manifest = SourceText.decode(content.bytes());
			}
			if (read != null && manifest == null) {
				throw new Refused(at + " cannot be read");
			}
		}
		Map<String, String> named = manifest != null
				? libraries(manifest, at) : Map.of();
		for (String there : names(files, lib)) {
			if (there.equalsIgnoreCase(library.name())) {
				// The one that is there stays as it is.
				requireSame(library, there, named, at);
				String include = there + "/" + entry(library.name(),
						names(files, lib + "/" + there));
				if (file.toString().equals(lib + "/" + include)) {
					throw new Refused(file.getFileName() +
							" is that library's own file");
				}
				return new Added(false, include, at, Map.of(),
						new Library.Copy(files, Map.of()), Map.of());
			}
		}
		Map<String, byte[]> copy = files(library);
		String include = library.name() + "/" + entry(library.name(),
				copy.keySet());

		Map<ProjectPath, ProjectPath> places = new LinkedHashMap<>();
		Map<ProjectPath, byte[]> written = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> one : copy.entrySet()) {
			ProjectPath path = ProjectPath.of(lib + "/" + library.name() +
					"/" + one.getKey());
			places.put(path, path);
			written.put(path, one.getValue());
		}
		if (!files.offers(at.getFolder().isEmpty() ? null
				: ProjectPath.of(at.getFolder())).create()) {
			throw new Refused("this folder cannot be changed");
		}
		Library.Copy made = new Library.Copy(files, places);
		for (Map.Entry<ProjectPath, byte[]> one : written.entrySet()) {
			write(made, made, one.getKey(), one.getValue());
			// A manifest below is changed by the copy.
			if (one.getKey().getFileName().equals(
					ProjectManifest.FILE.toString()) &&
					files.read(one.getKey())
							instanceof ProjectFiles.Content content) {
				one.setValue(content.bytes());
			}
		}
		if (manifest != null) {
			return new Added(true, include, at,
					Map.of(library.name(), library.value()), made, written);
		}
		byte[] bytes = ProjectManifest.add("{}\n", library.name(),
				library.value()).getBytes(StandardCharsets.UTF_8);
		// Not through the copy, which takes own paths out.
		write(files, made, at, bytes);
		places.put(at, at);
		made.wrote(at);
		written.put(at, bytes);
		return new Added(true, include, at, Map.of(), made, written);
	}

	/**
	 * The text of the manifest at, which is manifest now, with entries.
	 */
	public static String named(String manifest, ProjectPath at,
			Map<String, String> entries) throws Refused {
		libraries(manifest, at);
		for (Map.Entry<String, String> entry : entries.entrySet()) {
			manifest = ProjectManifest.add(manifest, entry.getKey(),
					entry.getValue());
		}
		return manifest;
	}

	private static Map<String, String> libraries(String manifest,
			ProjectPath at) throws Refused {
		ProjectParseResult<ProjectManifest> read =
				ProjectManifest.parse(manifest);
		if (!read.isSuccess()) {
			throw new Refused(at + " line " + read.diagnostic().line() +
					": " + read.diagnostic().message());
		}
		return read.value().libraries();
	}

	// A write that fails takes back what copy wrote before it.
	private static void write(ProjectStore into, Library.Copy copy,
			ProjectPath path, byte[] bytes) throws Refused {
		if (into.write(path, bytes, null)
				instanceof ProjectStore.Refused refused) {
			String left = copy.undo();
			throw new Refused(path + " cannot be written: " +
					refused.reason() + (left != null ? "; " + left : ""));
		}
	}

	// The folder there is the library itself, of whatever version.
	private static void requireSame(Source library, String there,
			Map<String, String> named, ProjectPath at) throws Refused {
		for (Map.Entry<String, String> entry : named.entrySet()) {
			if (entry.getKey().equalsIgnoreCase(there)) {
				if (unversioned(entry.getValue())
						.equals(unversioned(library.value()))) {
					return;
				}
				throw new Refused("lib/" + there + " is " + entry.getValue() +
						", so " + library.value() + " was not added");
			}
		}
		throw new Refused("lib/" + there + " is there already and " + at +
				" does not say it is " + library.name());
	}

	private static String unversioned(String value) {
		int at = value.lastIndexOf('@');
		return value.startsWith("../") || at < 0
				? value : value.substring(0, at);
	}

	// Of the files and folders in folder; none when there is none.
	private static List<String> names(ProjectStore files, String folder) {
		List<String> names = new ArrayList<>();
		if (files.list(ProjectPath.of(folder))
				instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				names.add(entry.name());
			}
		}
		return names;
	}

	// The file an include line is written for: name.glsl, else the first
	// of the folder's .glsl files.
	private static String entry(String name, Collection<String> files)
			throws Refused {
		String first = null;
		for (String file : files) {
			if (file.equals(name + ".glsl")) {
				return file;
			} else if (file.endsWith(".glsl") && file.indexOf('/') < 0 &&
					(first == null || file.compareTo(first) < 0)) {
				first = file;
			}
		}
		if (first == null) {
			throw new Refused(name + " holds no .glsl file");
		}
		return first;
	}

	// What is copied, by its path in the library's folder: all but hidden
	// files and the manifest, main.frag and lib/ at its top.
	private static Map<String, byte[]> files(Source library) throws Refused {
		ProjectStore walk = library.files().walk();
		if (!(walk.list(library.folder()) instanceof ProjectStore.Entries)) {
			throw new Refused(library.folder() + " cannot be read");
		}
		Map<String, byte[]> paths = new TreeMap<>();
		List<String> missing = new ArrayList<>();
		Sharing.add(walk, library.folder(), paths, missing);
		if (!missing.isEmpty()) {
			throw new Refused(missing.get(0) + " cannot be copied");
		}
		Map<String, byte[]> copy = new TreeMap<>();
		long left = ZipProjectFiles.LIMITS.bytes();
		for (String path : paths.keySet()) {
			String file = path.substring(library.folder().toString()
					.length() + 1);
			if (file.equals(ProjectManifest.FILE.toString()) ||
					file.equals(ProjectManifest.MAIN.toString()) ||
					file.startsWith("lib/")) {
				continue;
			}
			ProjectFiles.Read read = walk.read(ProjectPath.of(path), left);
			if (!(read instanceof ProjectFiles.Content content)) {
				throw new Refused(CapturedFiles.problem(
						ProjectPath.of(path), read));
			}
			left -= content.bytes().length;
			copy.put(file, content.bytes());
		}
		return copy;
	}
}
