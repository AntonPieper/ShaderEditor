package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * Adds a library to the project of a file (SPEC 8.1): its files, and
 * those of the libraries it names, into {@code lib/}, and their lines
 * into the manifest. Either all of it is done or nothing. On the
 * projects' queue.
 */
public final class LibraryAdding {
	// The folder of the app's assets that holds its libraries.
	public static final String BUNDLED = "libraries";
	private static final String OFFICIAL = "shadereditor/";
	// What lies above a library's folder and goes along.
	private static final Pattern NOTICE = Pattern.compile(
			"(?i)(licen[cs]e|notice|copying)([.-].*)?");

	/**
	 * A library: the folder of files it lies in and its name. value is
	 * what a manifest says of where it came from, null for a folder of
	 * one's own; beside says that files are those of the project, so
	 * that such a folder is named by its path. unsaved are the files of
	 * files that have unsaved text.
	 */
	public record Source(ProjectStore files, ProjectPath folder, String name,
			String value, boolean beside, Set<ProjectPath> unsaved) {
		// One the app brings, of the folder BUNDLED as files.
		public static Source bundled(ProjectStore files, String name) {
			return new Source(files, ProjectPath.of(name), name,
					OFFICIAL + name + "@1", false, Set.of());
		}
	}

	// A file to include, with the names of its functions.
	public record Include(String file, List<String> functions) {
	}

	/**
	 * What adding a library would bring: the first paragraph of its
	 * comment or null, its files to include, the one an include line is
	 * written for unless another is chosen, and the libraries that come
	 * with it.
	 */
	public record Look(String comment, List<Include> files, String entry,
			List<String> needed) {
	}

	private record Found(Source source, Map<String, byte[]> files,
			Map<String, String> needs) {
	}

	/**
	 * What was done: whether files were copied, the paths to include, and
	 * the entries that a manifest that was there before still has to get,
	 * see {@link #named}.
	 */
	public record Added(boolean copied, List<String> includes,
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
	 * A new library of one's own: folder with its file of functions and
	 * a main.frag, main, that includes it by the folder's name for %s.
	 */
	public static ProjectStore.Change create(ProjectStore files,
			ProjectPath folder, String library, String main) {
		String name = folder.getFileName();
		ProjectStore.Change made = files.createFolder(folder);
		if (!(made instanceof ProjectStore.Refused)) {
			made = files.write(ProjectPath.of(folder + "/" + name + ".glsl"),
					library.getBytes(StandardCharsets.UTF_8), null);
		}
		return made instanceof ProjectStore.Refused ? made : files.write(
				ProjectPath.of(folder + "/" + ProjectManifest.MAIN),
				main.replace("%s", name).getBytes(StandardCharsets.UTF_8),
				null);
	}

	/** What adding library would bring; bundled holds the app's. */
	public static Look look(Source library, ProjectStore bundled)
			throws Refused {
		List<Found> found = found(library, bundled, Map.of());
		Map<String, byte[]> own = found.get(0).files();
		String entry = entry(library.name(), own.keySet());
		List<Include> files = new ArrayList<>();
		String comment = null;
		for (Map.Entry<String, byte[]> file : own.entrySet()) {
			String text = file.getKey().endsWith(".glsl")
					? SourceText.decode(file.getValue()) : null;
			if (text == null) {
				continue;
			}
			Set<String> functions = new LinkedHashSet<>();
			for (Knowledge.Symbol symbol : GlslKnowledge.outline(
					ShaderTree.read(text), text, new int[0])) {
				if (symbol.kind() == Knowledge.Kind.FUNCTION) {
					functions.add(symbol.name());
				}
			}
			files.add(new Include(file.getKey(), List.copyOf(functions)));
			if (file.getKey().equals(entry)) {
				comment = IncludedNames.comment(
						Arrays.asList(text.split("\r\n|\r|\n", -1)));
			}
		}
		List<String> needed = new ArrayList<>();
		for (Found one : found.subList(1, found.size())) {
			needed.add(one.source().name());
		}
		return new Look(comment, files, entry, needed);
	}

	/**
	 * Add library to the project of file. chosen are the files of it to
	 * include, none for its entry; bundled holds the app's libraries.
	 */
	public static Added add(ProjectStore files, ProjectPath file,
			Edited edited, Source library, ProjectStore bundled,
			List<String> chosen) throws Refused {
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
				? parse(manifest, at).libraries() : Map.of();
		// The folders in lib/ by their names in lower case: those stay.
		Map<String, String> there = new HashMap<>();
		for (String name : names(files, lib)) {
			there.put(name.toLowerCase(Locale.ROOT), name);
		}

		Map<ProjectPath, ProjectPath> places = new LinkedHashMap<>();
		Map<ProjectPath, byte[]> written = new LinkedHashMap<>();
		Map<String, String> entries = new LinkedHashMap<>();
		List<String> includes = new ArrayList<>();
		for (Found one : found(library, bundled, there)) {
			Source source = one.source();
			String value = source.value() != null ? source.value()
					: source.beside() ? path(at, source.folder()) : null;
			String taken = there.get(source.name().toLowerCase(Locale.ROOT));
			List<String> own;
			if (taken != null) {
				requireSame(source.name(), value, taken, named, at);
				own = names(files, lib + "/" + taken);
			} else {
				own = new ArrayList<>(one.files().keySet());
				for (Map.Entry<String, byte[]> copy : one.files().entrySet()) {
					ProjectPath path = ProjectPath.of(lib + "/" +
							source.name() + "/" + copy.getKey());
					places.put(path, path);
					written.put(path, copy.getValue());
				}
				if (value != null) {
					entries.put(source.name(), value);
				}
			}
			// The added library is the first.
			if (source == library) {
				String folder = taken != null ? taken : source.name();
				for (String include : chosen.isEmpty()
						? List.of(entry(source.name(), own)) : chosen) {
					if (file.toString().equals(
							lib + "/" + folder + "/" + include)) {
						throw new Refused(file.getFileName() +
								" is that library's own file");
					}
					includes.add(folder + "/" + include);
				}
			}
		}
		if (written.isEmpty()) {
			return new Added(false, includes, at, Map.of(),
					new Library.Copy(files, Map.of()), Map.of());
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
			return new Added(true, includes, at, entries, made, written);
		}
		if (!entries.isEmpty()) {
			byte[] bytes = named("{}\n", at, entries)
					.getBytes(StandardCharsets.UTF_8);
			// Not through the copy, which takes own paths out.
			write(files, made, at, bytes);
			places.put(at, at);
			made.wrote(at);
			written.put(at, bytes);
		}
		return new Added(true, includes, at, Map.of(), made, written);
	}

	/**
	 * The text of the manifest at, which is manifest now, with entries.
	 */
	public static String named(String manifest, ProjectPath at,
			Map<String, String> entries) throws Refused {
		parse(manifest, at);
		for (Map.Entry<String, String> entry : entries.entrySet()) {
			manifest = ProjectManifest.add(manifest, entry.getKey(),
					entry.getValue());
		}
		return manifest;
	}

	// The library and those it names, itself first, each with what is
	// copied of it. there: those the project has, which need no source.
	private static List<Found> found(Source library, ProjectStore bundled,
			Map<String, String> there) throws Refused {
		List<Found> found = new ArrayList<>();
		Map<String, Source> names = new HashMap<>();
		List<Source> wanted = new ArrayList<>(List.of(library));
		long[] left = {ZipProjectFiles.LIMITS.bytes()};
		for (int i = 0; i < wanted.size(); ++i) {
			Source source = wanted.get(i);
			Source before = names.put(
					source.name().toLowerCase(Locale.ROOT), source);
			if (before != null) {
				if (!unversioned(String.valueOf(before.value())).equals(
						unversioned(String.valueOf(source.value()))) ||
						!before.folder().equals(source.folder())) {
					throw new Refused("two libraries are named " +
							source.name());
				}
				continue;
			}
			Map<String, byte[]> files = files(source, left);
			Map<String, String> needs = needs(source);
			check(source, files, needs);
			found.add(new Found(source, files, needs));
			for (Map.Entry<String, String> need : needs.entrySet()) {
				Source next = need(source, need.getKey(), need.getValue(),
						bundled);
				if (next != null) {
					wanted.add(next);
				} else if (!there.containsKey(
						need.getKey().toLowerCase(Locale.ROOT))) {
					throw new Refused(source.name() + " needs " +
							need.getValue() + ", which is not here");
				}
			}
		}
		return found;
	}

	// Where the library name that from says is value comes from, or null.
	private static Source need(Source from, String name, String value,
			ProjectStore bundled) {
		if (value.startsWith("../")) {
			ProjectParseResult<ProjectPath> folder = ProjectPath.resolve(
					ProjectPath.of(from.folder() + "/" + ProjectManifest.FILE),
					value);
			return folder.isSuccess() && from.files().list(folder.value())
					instanceof ProjectStore.Entries
					? new Source(from.files(), folder.value(), name, null,
					from.beside(), from.unsaved())
					: null;
		}
		return value.startsWith(OFFICIAL + name + "@") &&
				bundled.list(ProjectPath.of(name))
						instanceof ProjectStore.Entries
				? Source.bundled(bundled, name) : null;
	}

	// The path to folder as the manifest at says it, or null where it
	// does not begin with "../".
	private static String path(ProjectPath manifest, ProjectPath folder) {
		String[] from = manifest.getFolder().isEmpty() ? new String[0]
				: manifest.getFolder().split("/");
		String[] to = folder.toString().split("/");
		int same = 0;
		while (same < from.length && same < to.length - 1 &&
				from[same].equals(to[same])) {
			++same;
		}
		if (same == from.length) {
			return null;
		}
		StringBuilder path = new StringBuilder();
		for (int i = same; i < from.length; ++i) {
			path.append("../");
		}
		for (int i = same; i < to.length; ++i) {
			path.append(to[i]).append(i < to.length - 1 ? "/" : "");
		}
		return path.toString();
	}

	private static ProjectManifest parse(String text, ProjectPath at)
			throws Refused {
		ProjectParseResult<ProjectManifest> read = ProjectManifest.parse(text);
		if (!read.isSuccess()) {
			throw new Refused(at + " line " + read.diagnostic().line() + ": " +
					read.diagnostic().message());
		}
		return read.value();
	}

	// The libraries the library's own manifest names.
	private static Map<String, String> needs(Source source) throws Refused {
		ProjectPath at = ProjectPath.of(source.folder() + "/" +
				ProjectManifest.FILE);
		ProjectFiles.Read read = source.files().read(at);
		if (read == null) {
			return Map.of();
		}
		String text = read instanceof ProjectFiles.Content content
				? SourceText.decode(content.bytes()) : null;
		if (text == null) {
			throw new Refused(at + " cannot be read");
		}
		ProjectManifest manifest = parse(text, at);
		if (manifest.problem() != null) {
			throw new Refused(at + " line " + manifest.problem().line() +
					": " + manifest.problem().message());
		}
		return manifest.libraries();
	}

	// Every file a copied file names is copied too, or is of a library
	// that comes along.
	private static void check(Source source, Map<String, byte[]> copy,
			Map<String, String> needs) throws Refused {
		for (Map.Entry<String, byte[]> file : copy.entrySet()) {
			String text = ShaderLanguage.of(file.getKey())
					== ShaderLanguage.GLSL
					? SourceText.decode(file.getValue()) : null;
			if (text == null) {
				continue;
			}
			// Read as below a folder, so that a way out of the library
			// ends beside it, where nothing is copied.
			ProjectPath path = ProjectPath.of("_/" + file.getKey());
			for (PreprocessorScan.Directive directive : PreprocessorScan.scan(
					Arrays.asList(text.split("\r\n|\r|\n", -1)), path)
					.directives()) {
				String argument = directive.argument();
				boolean outside = false;
				if (directive.kind() == PreprocessorScan.Kind.INCLUDE &&
						argument.startsWith("<")) {
					String library = argument.substring(1).split("[/>]", 2)[0];
					outside = !library.equals(source.name()) &&
							!needs.containsKey(library);
				} else if (directive.kind() == PreprocessorScan.Kind.INCLUDE &&
						argument.startsWith("\"")) {
					int close = argument.indexOf('"', 1);
					ProjectParseResult<ProjectPath> target = close < 0 ? null
							: ProjectPath.resolve(path,
							argument.substring(1, close));
					outside = target != null && (!target.isSuccess() ||
							!inside(copy, target.value()));
				} else if (directive.kind() == PreprocessorScan.Kind.PRAGMA &&
						HostDirective.isHostPragma(argument)) {
					ProjectPath target = HostDirective.parse(argument,
							new SourceLocation(path, directive.line(), null))
							.path();
					outside = target != null && !inside(copy, target);
				}
				if (outside) {
					throw new Refused(source.name() + "/" + file.getKey() +
							" line " + directive.line() + " names a file " +
							"that is not part of the library");
				}
			}
		}
	}

	private static boolean inside(Map<String, byte[]> copy,
			ProjectPath target) {
		String path = target.toString();
		return path.startsWith("_/") && copy.containsKey(path.substring(2));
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
	private static void requireSame(String name, String value, String there,
			Map<String, String> named, ProjectPath at) throws Refused {
		for (Map.Entry<String, String> entry : named.entrySet()) {
			if (entry.getKey().equalsIgnoreCase(there)) {
				if (value != null && unversioned(entry.getValue())
						.equals(unversioned(value))) {
					return;
				}
				throw new Refused("lib/" + there + " is " + entry.getValue() +
						", so " + (value != null ? value : "your " + name) +
						" was not added");
			}
		}
		throw new Refused("lib/" + there + " is there already and " + at +
				" does not say it is " + name);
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
	// files and the manifest, main.frag and lib/ at its top, with the
	// licence and notices from above.
	private static Map<String, byte[]> files(Source library, long[] left)
			throws Refused {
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
		if (paths.size() > ZipProjectFiles.LIMITS.entries()) {
			throw new Refused(library.name() + " holds more than " +
					ZipProjectFiles.LIMITS.entries() + " files");
		}
		Map<String, byte[]> copy = new TreeMap<>();
		for (String path : paths.keySet()) {
			String file = path.substring(library.folder().toString()
					.length() + 1);
			if (!file.equals(ProjectManifest.FILE.toString()) &&
					!file.equals(ProjectManifest.MAIN.toString()) &&
					!file.startsWith("lib/")) {
				copy.put(file, read(library, walk, path, left));
			}
		}
		for (ProjectPath above = library.folder(); above != null; ) {
			String parent = above.getFolder();
			above = parent.isEmpty() ? null : ProjectPath.of(parent);
			boolean found = false;
			if (walk.list(above) instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					if (!entry.folder() &&
							NOTICE.matcher(entry.name()).matches()) {
						found = true;
						if (!copy.containsKey(entry.name())) {
							copy.put(entry.name(), read(library, walk,
									(above != null ? parent + "/" : "") +
											entry.name(), left));
						}
					}
				}
			}
			if (found) {
				break;
			}
		}
		return copy;
	}

	private static byte[] read(Source library, ProjectStore files,
			String path, long[] left) throws Refused {
		ProjectPath at = ProjectPath.of(path);
		// What is on disk is not what the user last saw.
		if (library.unsaved().contains(at)) {
			throw new Refused(path + " has unsaved changes");
		}
		ProjectFiles.Read read = files.read(at, left[0]);
		if (!(read instanceof ProjectFiles.Content content)) {
			throw new Refused(CapturedFiles.problem(at, read));
		}
		left[0] -= content.bytes().length;
		return content.bytes();
	}
}
