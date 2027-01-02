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
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * Adds a library to the project of a file (SPEC 8.1): its files, and
 * from its own {@code lib/} those of the libraries it needs, into
 * {@code lib/}, and their lines into the manifest. Either all of it is done
 * or nothing. A folder gets its name once it is whole, so a kill leaves no
 * half of it, and adding again ends what the kill cut off. On the projects'
 * queue. One class at some 800 lines: what may be copied, what is in the way
 * and what is written are one rule, read together.
 */
public final class LibraryAdding {
	// The folder of the app's assets that holds its libraries.
	public static final String BUNDLED = "libraries";
	/** What BUNDLED held before, see BundledVersions. */
	public static final String EARLIER = "library-old";
	private static final String OFFICIAL = "shadereditor/";
	// A folder in lib/ while it is written; hidden, so no list shows it.
	private static final String ADDING = ".adding-";
	// A function declared at the start of a line, where no body is around it:
	// its head, type and name.
	private static final Pattern DECLARED = Pattern.compile(
			"(?m)^((?:(?:lowp|mediump|highp)\\s+)?" +
			"(void|float|u?int|bool|[biu]?vec[234]|mat[234](?:x[234])?)\\s+" +
			"(\\w+)\\s*\\([^(){};]*\\))\\s*;");
	// What lies above a library's folder and goes along.
	static final Pattern NOTICE = Pattern.compile(
			"(?i)(licen[cs]e|notice|copying)([.-].*)?(?<!\\.(frag|glsl|vert))");

	/**
	 * A library: the folder of files it lies in and its name. value is
	 * what a manifest says of where it came from, null for a folder of
	 * one's own; beside says that files are those of the project, so
	 * that such a folder is named by its path. unsaved are the files of
	 * files that have unsaved text.
	 */
	public record Source(ProjectStore files, ProjectPath folder, String name,
			String value, boolean beside, Set<ProjectPath> unsaved) {
		/** The same in a folder of another name. */
		public Source as(String name) {
			return new Source(files, folder, name, value, beside, unsaved);
		}

		// One the app brings, of the folder BUNDLED as files.
		public static Source bundled(ProjectStore files, String name) {
			return new Source(files, ProjectPath.of(name), name,
					OFFICIAL + name + "@" + BundledVersions.version(name),
					false, Set.of());
		}
	}

	/**
	 * Whether value, what a manifest says of a library, is one the app
	 * brings, which no site has.
	 */
	public static boolean isBundled(String value) {
		return value.startsWith(OFFICIAL);
	}

	/** A pass of a library the app brings, as one name. */
	public static String pass(String library, String pass) {
		return OFFICIAL + library + "/" + pass;
	}

	/** Whether file, chosen of a library, is read as a pass, not included. */
	public static boolean isPass(String file) {
		return file.endsWith(ShaderLanguage.PASS);
	}

	// A file to include, with the names of its functions, or a pass.
	public record Include(String file, List<String> functions) {
	}

	/**
	 * What adding a library would bring: the first paragraph of its
	 * comment or null, its files to include or read, the one an include line is
	 * written for unless another is chosen, the libraries that come
	 * with it, and why it cannot be added where its name or one of
	 * theirs is taken, else null; where a shader in no project moves to
	 * take it, else null; and the folder of its name that the project has
	 * already, else null; and those of the library and the libraries it
	 * needs that are there in an older version, which stay.
	 */
	public record Look(String comment, List<Include> files, String entry,
			List<String> needed, Said taken, Home home, ProjectPath there,
			List<Older> older) {
		/** The same with other words about it. */
		public Look saying(String comment) {
			return new Look(comment, files, entry, needed, taken, home, there,
					older);
		}
	}

	/** A library in lib/ in version has, where version is what would come. */
	public record Older(String name, int has, int version) {
	}

	// The main.frag of a new folder, and whether a vertex shader goes along.
	public record Home(ProjectPath main, boolean vertex) {
	}

	// A library to copy, with what the project's manifest says of where
	// it came from, or null.
	record Found(String name, String value,
			Map<String, byte[]> files) {
	}

	// The project of a file: its manifest, the text of that or null, what
	// it names, and the folders in lib/ by their names in lower case.
	record Into(ProjectPath at, String lib, String manifest,
			Map<String, String> named, Map<String, String> there) {
		String there(String name) {
			return there.get(name.toLowerCase(Locale.ROOT));
		}

		// What the manifest says of the folder, or null.
		String entry(String folder) {
			return LibraryAdding.entry(named, folder);
		}
	}

	/**
	 * A function that include calls and leaves to its user, with the comment
	 * on it and a body to begin from: without one no shader builds.
	 */
	public record Owed(String include, String name, String text) {
	}

	/**
	 * What was done: whether files were copied, the paths to include, what
	 * these leave to write, and
	 * the entries that a manifest that was there before still has to get,
	 * see {@link #named}.
	 */
	public record Added(boolean copied, List<String> includes, List<Owed> owed,
			ProjectPath manifest, Map<String, String> names,
			Map<String, String> was, Library.Copy copy,
			Map<ProjectPath, byte[]> written) {
		/** The same with a file of text at path, which goes with the rest. */
		public Added with(ProjectStore files, ProjectPath path, String text)
				throws Refused {
			byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
			write(files, copy, path, bytes);
			copy.wrote(path);
			written.put(path, bytes);
			return new Added(true, includes, owed, manifest, names, was, copy,
					written);
		}

		public boolean wrote(ProjectPath path) {
			return written.containsKey(path);
		}

		/**
		 * Why what was written cannot go: a file of it was changed since,
		 * or cannot be read; or null.
		 */
		public Said changed(ProjectStore files) {
			for (Map.Entry<ProjectPath, byte[]> file : written.entrySet()) {
				ProjectFiles.Read read = files.read(file.getKey());
				if (read instanceof ProjectFiles.Failed failed) {
					return Said.of(Said.Kind.NOT_READ_SAYS,
							file.getKey().toString(), failed.said());
				}
				if (!(read instanceof ProjectFiles.Content content &&
						Arrays.equals(content.bytes(), file.getValue()))) {
					return Said.of(Said.Kind.CHANGED_AFTER,
							file.getKey().toString());
				}
			}
			return null;
		}

		/**
		 * Removes what was written, or returns why not and leaves all of
		 * it.
		 */
		public Said takeBack(ProjectStore files) {
			Said changed = changed(files);
			return changed != null ? changed : copy.undo();
		}
	}

	/** The text of a manifest that has unsaved text, else null. */
	public interface Edited {
		String text(ProjectPath manifest);
	}

	// Why nothing was added.
	public static final class Refused extends Exception {
		private final Said said;

		Refused(Said said) {
			super(said.english());
			this.said = said;
		}

		/** What a screen words. */
		public Said said() {
			return said;
		}
	}

	/**
	 * A new library of one's own with one file, made of text a shader has,
	 * and that shader as its main.frag, or null for none. On the queue.
	 */
	public static final class Own {
		private final Source source;
		private final String text;
		private final String main;
		private boolean made;

		public Own(Source source, String text, String main) {
			this.source = source;
			this.text = text;
			this.main = main;
		}

		public Source source() {
			return source;
		}

		/** Its file, by its path in the library. */
		public String file() {
			return source.name() + ShaderLanguage.INCLUDE;
		}

		public void create() throws Refused {
			if (LibraryAdding.create(source.files(), source.folder(), text,
					main) instanceof ProjectStore.Refused refused) {
				throw new Refused(Said.of(Said.Kind.NAMED,
						source.folder().toString(), refused.said()));
			}
			made = true;
		}

		/** Removes it; return whether it is gone: not once it changed. */
		public boolean takeBack() {
			ProjectStore files = source.files();
			if (!made) {
				return true;
			}
			if (!only(files, source.folder(), "", main != null
					? Set.of(file(), ProjectManifest.MAIN.toString())
					: Set.of(file())) || !isStill(file(), text) ||
					main != null && !isStill(ProjectManifest.MAIN.toString(),
							main) || files.delete(source.folder())
							instanceof ProjectStore.Refused) {
				return false;
			}
			made = false;
			return true;
		}

		// What is not there any more was not changed.
		private boolean isStill(String file, String was) {
			ProjectFiles.Read read = source.files().read(
					ProjectPath.of(source.folder() + "/" + file));
			return read == null || read
					instanceof ProjectFiles.Content content &&
					Arrays.equals(content.bytes(),
							was.getBytes(StandardCharsets.UTF_8));
		}
	}

	private LibraryAdding() {
	}

	/**
	 * A new library of one's own: folder with its file of functions and
	 * a main.frag, main, that includes it, or null for none.
	 */
	public static ProjectStore.Change create(ProjectStore files,
			ProjectPath folder, String library, String main) {
		String name = folder.getFileName();
		ProjectStore.Change made = files.createFolder(folder);
		if (made instanceof ProjectStore.Refused) {
			return made;
		}
		made = files.write(ProjectPath.of(folder + "/" + name + ".glsl"),
				library.getBytes(StandardCharsets.UTF_8), null);
		if (main != null && !(made instanceof ProjectStore.Refused)) {
			made = files.write(ProjectPath.of(folder + "/" +
					ProjectManifest.MAIN), main.getBytes(StandardCharsets.UTF_8), null);
		}
		// Or the name would be taken at the next try.
		if (made instanceof ProjectStore.Refused) {
			files.delete(folder);
		}
		return made;
	}

	/** What adding library to the project of file would bring. */
	public static Look look(ProjectStore files, ProjectPath file,
			Edited edited, Source library) throws Refused {
		Home home = home(files, file, library.name());
		Into into;
		if (home == null) {
			into = into(files, file, edited);
		} else {
			// The folder is not there yet, and nothing is in its way.
			into = new Into(ProjectManifest.beside(home.main()),
					prefix(home.main().getFolder()) + "lib", null, Map.of(),
					Map.of());
		}
		List<Found> found = found(library, into.at());
		Map<String, byte[]> own = found.get(0).files();
		String entry = entry(library.name(), own.keySet());
		List<Include> includes = new ArrayList<>();
		Set<String> brought = new LinkedHashSet<>();
		String comment = null;
		for (Map.Entry<String, byte[]> one : own.entrySet()) {
			String text = one.getKey().endsWith(".glsl")
					? SourceText.decode(one.getValue()) : null;
			if (text == null) {
				continue;
			}
			// In 3.00, so that what only that has is told too.
			Set<String> functions = new LinkedHashSet<>();
			for (Knowledge.Symbol symbol : GlslKnowledge.outline(
					ShaderTree.readIn(text, 300), text, new int[0])) {
				if (symbol.kind() == Knowledge.Kind.FUNCTION) {
					functions.add(symbol.name());
				}
			}
			includes.add(new Include(one.getKey(), List.copyOf(functions)));
			for (PreprocessorScan.Directive line : PreprocessorScan.scan(
					Arrays.asList(text.split("\r\n|\r|\n", -1)), null)
					.directives()) {
				if (line.kind() == PreprocessorScan.Kind.PRAGMA &&
						HostDirective.isHostPragma(line.argument())) {
					for (ProjectPath path : HostDirective.parse(
							line.argument(), new SourceLocation(
									ProjectPath.of(one.getKey()), line.line(),
									null)).paths()) {
						brought.add(path.toString());
					}
				}
			}
			if (one.getKey().equals(entry)) {
				comment = IncludedNames.commentWithCode(
						Arrays.asList(text.split("\r\n|\r|\n", -1)));
			}
		}
		// Its passes come after, but for one its include brings; main.frag is
		// its demo. An include reads none.
		boolean reads = !file.toString().endsWith(ShaderLanguage.INCLUDE);
		for (String path : own.keySet()) {
			if (reads && isPass(path) && path.indexOf('/') < 0 &&
					!path.equals(ProjectManifest.MAIN.toString()) &&
					!brought.contains(path)) {
				includes.add(new Include(path, List.of()));
			}
		}
		List<String> needed = new ArrayList<>();
		List<Older> older = new ArrayList<>();
		Said taken = null;
		for (Found one : found) {
			if (into.there(one.name()) != null &&
					!unfinished(files, one, into)) {
				try {
					requireSame(files, one, into);
					older(one, into, older);
				} catch (Refused e) {
					taken = e.said();
				}
			} else if (one != found.get(0)) {
				needed.add(one.name());
			}
		}
		// Only the library itself, in its folder, is one to remove.
		String there = taken == null &&
				!unfinished(files, found.get(0), into)
				? into.there(library.name()) : null;
		ProjectPath at = there != null
				? ProjectPath.of(into.lib() + "/" + there) : null;
		return new Look(comment, includes, entry, needed, taken, home,
				at != null && files.list(at) instanceof ProjectStore.Entries
				? at : null, older);
	}

	/**
	 * Where file moves to take library; null where it is in a project, or
	 * alone in a folder, which becomes its project, or is no shader at
	 * all.
	 */
	public static Home home(ProjectStore files, ProjectPath file,
			String library) throws Refused {
		if (ShaderLanguage.of(file.toString()) != ShaderLanguage.GLSL ||
				ProjectManifest.marker(file, files.noProject(),
						files::exists) != null) {
			return null;
		}
		String name = file.getFileName();
		ProjectStore.Offers offers = files.offers(file);
		if (!offers.move() || !offers.rename()) {
			// A file opened alone says which folder to open.
			String alone = files.noProject();
			throw new Refused(alone != null &&
					!alone.equals(ProjectManifest.NONE)
					? Said.told(alone) : Said.of(Said.Kind.MOVE_BY_HAND,
					ProjectManifest.MAIN.toString()));
		} else if (!name.endsWith(ShaderLanguage.PASS)) {
			throw new Refused(Said.of(Said.Kind.ADD_TO_SHADER, library));
		}
		if (alone(files, file)) {
			return null;
		}
		String parent = file.getFolder();
		ProjectPath at = parent.isEmpty() ? null : ProjectPath.of(parent);
		if (!files.offers(at).create() || !(files.list(at)
				instanceof ProjectStore.Entries entries)) {
			throw new Refused(Said.of(Said.Kind.READ_ONLY_FOLDER));
		}
		List<String> names = new ArrayList<>();
		for (ProjectStore.Entry entry : entries.entries()) {
			names.add(entry.name());
		}
		Naming naming = new Naming(names);
		// A folder of that name holds libraries.
		naming.take("lib");
		String folder = prefix(parent) + naming.unused(Naming.stem(
				name.substring(0, name.length() -
						ShaderLanguage.PASS.length()), "shader"), "");
		return new Home(ProjectPath.of(folder + "/" + ProjectManifest.MAIN),
				files.exists(ProjectPath.of(
						ShaderLanguage.vertexOf(file.toString()))));
	}

	// Whether file has a folder to itself, with its vertex shader, which a
	// manifest naming it can make its project: nothing has to move.
	private static boolean alone(ProjectStore files, ProjectPath file) {
		String folder = file.getFolder();
		String name = file.getFileName();
		if (folder.isEmpty() || !name.endsWith(ShaderLanguage.PASS) ||
				!files.offers(ProjectPath.of(folder)).create() ||
				!(files.list(ProjectPath.of(folder))
						instanceof ProjectStore.Entries entries)) {
			return false;
		}
		String vertex = ShaderLanguage.vertexOf(name);
		for (ProjectStore.Entry entry : entries.entries()) {
			if (!entry.name().equals(name) && !entry.name().equals(vertex)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Add library to the project of file, with an include of each of the
	 * chosen files of it.
	 */
	public static Added add(ProjectStore files, ProjectPath file,
			Edited edited, Source library, List<String> chosen)
			throws Refused {
		Into into = into(files, file, edited);
		ProjectPath at = into.at();
		// A file alone in its folder: the manifest written names it.
		boolean marked = ProjectManifest.marker(file, files.noProject(),
				files::exists) != null;
		Map<ProjectPath, ProjectPath> places = new LinkedHashMap<>();
		// The folders in lib/ to write, each with whether it is new.
		Map<String, Boolean> copies = new LinkedHashMap<>();
		Map<ProjectPath, byte[]> written = new LinkedHashMap<>();
		Map<String, String> entries = new LinkedHashMap<>();
		List<String> includes = new ArrayList<>();
		List<Owed> owed = new ArrayList<>();
		for (Found one : found(library, at)) {
			String there = into.there(one.name());
			String folder = there != null ? there : one.name();
			boolean kept = there != null && !unfinished(files, one, into);
			if (kept) {
				requireSame(files, one, into);
				// A kill came between the files and their line.
				if (one.value() != null && into.entry(there) == null) {
					entries.put(there, one.value());
				}
			} else {
				copies.put(folder, there == null);
				for (Map.Entry<String, byte[]> copy : one.files().entrySet()) {
					ProjectPath path = ProjectPath.of(into.lib() + "/" +
							folder + "/" + copy.getKey());
					places.put(path, path);
					written.put(path, copy.getValue());
				}
				if (one.value() != null) {
					entries.put(folder, one.value());
				}
			}
			// The added library is the first.
			if (!includes.isEmpty()) {
				continue;
			}
			for (String include : chosen) {
				ProjectPath path = ProjectPath.of(into.lib() + "/" + folder +
						"/" + include);
				if (file.equals(path)) {
					throw new Refused(Said.of(Said.Kind.LIBRARY_OWN_FILE,
							file.getFileName()));
				} else if (kept && !files.exists(path)) {
					List<Older> older = new ArrayList<>();
					older(one, into, older);
					// An update brings it, and the shader's lines stay right.
					throw new Refused(older.isEmpty()
							? Said.of(Said.Kind.COPY_LACKS, path.toString(),
									folder)
							: Said.of(HalfUpdate.isIn(files,
									ProjectPath.of(into.lib() + "/" + folder))
									? Said.Kind.COPY_WAITS
									: Said.Kind.COPY_OLDER, path.toString(),
									folder, older.get(0).has()));
				}
				includes.add(folder + "/" + include);
				owed.addAll(owed(one.files(), include, folder));
			}
		}
		if (written.isEmpty() && entries.isEmpty()) {
			return new Added(false, includes, owed, at, Map.of(), Map.of(),
					new Library.Copy(files, new LinkedHashMap<>()),
					new LinkedHashMap<>());
		}
		if (!files.offers(at.getFolder().isEmpty() ? null
				: ProjectPath.of(at.getFolder())).create()) {
			throw new Refused(Said.of(Said.Kind.READ_ONLY_FOLDER));
		}
		Library.Copy made = new Library.Copy(files, places);
		for (Map.Entry<String, Boolean> one : copies.entrySet()) {
			copy(files, made, ProjectPath.of(into.lib() + "/" + one.getKey()),
					one.getValue(), written);
		}
		boolean copied = !copies.isEmpty();
		if (into.manifest() != null) {
			return new Added(copied, includes, owed, at, entries, into.named(),
					made, written);
		}
		if (!marked || !entries.isEmpty()) {
			byte[] bytes = named(marked ? "{}\n" : "{\"entry\": " +
					ProjectManifest.quoted(file.getFileName()) + "}\n",
					at, entries)
					.getBytes(StandardCharsets.UTF_8);
			// Not through the copy, which takes own paths out.
			write(files, made, at, bytes);
			made.wrote(at);
			written.put(at, bytes);
		}
		return new Added(copied, includes, owed, at, Map.of(), Map.of(), made,
				written);
	}

	/**
	 * Writes the files of written that lie in target. A new folder is
	 * written beside its place and renamed to it, so that it is never there
	 * in part. In a storage that cannot rename it, and where a part is there
	 * already, the files are written in place, see {@link #unfinished}.
	 */
	private static void copy(ProjectStore files, Library.Copy made,
			ProjectPath target, boolean fresh,
			Map<ProjectPath, byte[]> written) throws Refused {
		ProjectPath beside = ProjectPath.of(target.getFolder() + "/" + ADDING +
				target.getFileName());
		// What a kill left there.
		if (files.list(beside) != null && files.delete(beside)
				instanceof ProjectStore.Refused refused) {
			refuse(made, beside, refused);
		}
		if (fresh) {
			if (made.createFolder(beside)
					instanceof ProjectStore.Refused refused) {
				refuse(made, beside, refused);
			}
			if (!files.offers(beside).rename()) {
				files.delete(beside);
				fresh = false;
			}
		}
		if (fresh) {
			made.relocate(target, beside);
		}
		for (Map.Entry<ProjectPath, byte[]> one : written.entrySet()) {
			if (!one.getKey().toString().startsWith(target + "/")) {
				continue;
			}
			// Part of it, or the whole, from a copy that was cut off.
			if (!fresh && files.exists(one.getKey()) && files.delete(
					one.getKey()) instanceof ProjectStore.Refused refused) {
				refuse(made, one.getKey(), refused);
			}
			write(made, made, one.getKey(), one.getValue());
		}
		if (fresh) {
			if (files.rename(beside, target)
					instanceof ProjectStore.Refused refused) {
				refuse(made, target, refused);
			}
			made.relocate(beside, target);
		}
		for (Map.Entry<ProjectPath, byte[]> one : written.entrySet()) {
			// A manifest below is changed by the copy.
			if (one.getKey().toString().startsWith(target + "/") &&
					one.getKey().getFileName().equals(
							ProjectManifest.FILE.toString()) &&
					files.read(one.getKey())
							instanceof ProjectFiles.Content content) {
				one.setValue(content.bytes());
			}
		}
	}

	/**
	 * Whether the folder of library in lib/ holds no file, whatever is said of
	 * it, or is what a copy that was cut off left: something of the library is
	 * missing or ends early, and nothing there is anything else. The manifest
	 * then names no source for it, or this very version, left from before the
	 * folder was removed. A file that only ends early may as well be one the
	 * user cut: it counts where it is empty, or where the manifest still waits
	 * for the line that a whole copy gets.
	 */
	static boolean unfinished(ProjectStore files, Found library,
			Into into) {
		String there = into.there(library.name());
		if (there == null) {
			return false;
		} else if (isEmpty(files, into, there)) {
			return true;
		}
		String named = into.entry(there);
		if (named != null && (!named.equals(library.value()) ||
				named.startsWith("../"))) {
			return false;
		}
		boolean waits = named == null && library.value() != null;
		ProjectPath folder = ProjectPath.of(into.lib() + "/" + there);
		if (!only(files, folder, "", library.files().keySet())) {
			return false;
		}
		boolean part = false;
		for (Map.Entry<String, byte[]> one : library.files().entrySet()) {
			ProjectPath path = ProjectPath.of(folder + "/" + one.getKey());
			byte[] whole = Sharing.isManifest(path.toString())
					? Sharing.sent(one.getValue()) : one.getValue();
			ProjectFiles.Read read = files.read(path);
			if (read == null) {
				part = true;
			} else if (!(read instanceof ProjectFiles.Content content &&
					content.bytes().length <= whole.length &&
					(waits || content.bytes().length == 0 ||
							content.bytes().length == whole.length) &&
					Arrays.equals(content.bytes(), Arrays.copyOf(whole,
							content.bytes().length)))) {
				return false;
			} else if (content.bytes().length < whole.length) {
				part = true;
			}
		}
		return part;
	}

	// Whether there, a folder in lib/, holds no file: as good as none.
	static boolean isEmpty(ProjectStore files, Into into, String there) {
		return only(files, ProjectPath.of(into.lib() + "/" + there), "",
				Set.of());
	}

	// Whether folder, which is prefix in the library, holds no file that is
	// not one of names. Hidden ones are not looked at.
	private static boolean only(ProjectStore files, ProjectPath folder,
			String prefix, Set<String> names) {
		if (!(files.list(folder) instanceof ProjectStore.Entries entries)) {
			return false;
		}
		for (ProjectStore.Entry entry : entries.entries()) {
			String path = prefix + entry.name();
			if (!ProjectPath.isHidden(entry.name()) && (entry.folder()
					? !only(files, ProjectPath.of(folder + "/" + entry.name()),
					path + "/", names)
					: !names.contains(path))) {
				return false;
			}
		}
		return true;
	}

	/**
	 * The first of readers that is not in the project of file, or null: a
	 * {@code <...>} line of file means another lib/ there.
	 */
	public static ProjectPath elsewhere(ProjectStore files, ProjectPath file,
			Collection<ProjectPath> readers) {
		ProjectPath at = ProjectManifest.marker(file, files.noProject(),
				files::exists);
		for (ProjectPath reader : readers) {
			if (ShaderLanguage.of(reader.toString()) == ShaderLanguage.GLSL &&
					!Objects.equals(at, ProjectManifest.marker(reader,
							files.noProject(), files::exists))) {
				return reader;
			}
		}
		return null;
	}

	/** The names that lib/ of the project of file has. */
	public static Collection<String> names(ProjectStore files,
			ProjectPath file, Edited edited) throws Refused {
		return into(files, file, edited).there().values();
	}

	// The project whose manifest is at, as files has the text of that.
	static Into into(ProjectStore files, ProjectPath at) throws Refused {
		return into(files, path -> null, at);
	}

	private static Into into(ProjectStore files, ProjectPath file,
			Edited edited) throws Refused {
		if (ShaderLanguage.of(file.toString()) != ShaderLanguage.GLSL) {
			throw new Refused(Said.of(Said.Kind.NOT_A_SHADER,
					file.getFileName()));
		}
		ProjectPath marker = ProjectManifest.marker(file, files.noProject(),
				files::exists);
		if (marker == null && alone(files, file)) {
			marker = file;
		}
		if (marker == null) {
			throw new Refused(Said.told(files.noProject() != null
					? files.noProject() : ProjectManifest.NONE));
		}
		return into(files, edited, ProjectManifest.beside(marker));
	}

	private static Into into(ProjectStore files, Edited edited,
			ProjectPath at) throws Refused {
		String lib = prefix(at.getFolder()) + "lib";
		String manifest = edited.text(at);
		if (manifest == null) {
			ProjectFiles.Read read = files.read(at);
			if (read instanceof ProjectFiles.Content content) {
				manifest = SourceText.decode(content.bytes());
			}
			if (read != null && manifest == null) {
				throw new Refused(Said.of(Said.Kind.NOT_READ,
						at.toString()));
			}
		}
		Map<String, String> there = new HashMap<>();
		if (files.list(ProjectPath.of(lib))
				instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				there.put(entry.name().toLowerCase(Locale.ROOT), entry.name());
			}
		}
		return new Into(at, lib, manifest, manifest != null
				? parse(manifest, at).libraries() : Map.of(), there);
	}

	/**
	 * The text of the manifest at, which is manifest now, with entries, and
	 * without those that are null.
	 */
	public static String named(String manifest, ProjectPath at,
			Map<String, String> entries) throws Refused {
		parse(manifest, at);
		for (Map.Entry<String, String> entry : entries.entrySet()) {
			if (ProjectManifest.isTwice(manifest, entry.getKey())) {
				// Nobody says which of them is meant.
				throw new Refused(Said.of(Said.Kind.NAMED_TWICE,
						at.toString(), entry.getKey()));
			}
			manifest = entry.getValue() == null
					? ProjectManifest.without(manifest, entry.getKey())
					: ProjectManifest.add(manifest, entry.getKey(),
							entry.getValue());
		}
		return manifest;
	}

	/** What the manifest at, which is manifest now, says of the libraries. */
	public static Map<String, String> libraries(String manifest,
			ProjectPath at) throws Refused {
		return parse(manifest, at).libraries();
	}

	/** As {@link #libraries}, and what it says that nobody understands. */
	public static Map<String, String> entries(String manifest,
			ProjectPath at) throws Refused {
		parse(manifest, at);
		return ProjectManifest.entries(manifest);
	}

	/**
	 * Whether a manifest that says now of the libraries says something else
	 * of one of entries than it did when they were planned, which was is, or
	 * than they will: somebody changed that line meanwhile.
	 */
	public static boolean saysElse(Map<String, String> now,
			Map<String, String> entries, Map<String, String> was) {
		for (Map.Entry<String, String> entry : entries.entrySet()) {
			String says = entry(now, entry.getKey());
			if (!entry.getValue().equals(says) &&
					!Objects.equals(entry(was, entry.getKey()), says)) {
				return true;
			}
		}
		return false;
	}

	static String entry(Map<String, String> named, String folder) {
		for (Map.Entry<String, String> entry : named.entrySet()) {
			if (ProjectManifest.isSame(entry.getKey(), folder)) {
				return entry.getValue();
			}
		}
		return null;
	}

	// The library and those it needs, itself first, each with what is
	// copied of it: what its manifest names and what its files include.
	// Those lie in its lib/, all side by side.
	static List<Found> found(Source library, ProjectPath at)
			throws Refused {
		String name = library.name();
		if (ProjectManifest.folderName(name) == null) {
			throw new Refused(Said.of(Said.Kind.INCLUDE_CANNOT_SAY, name));
		}
		long[] left = {ZipProjectFiles.LIMITS.bytes()};
		String folder = library.folder() != null
				? library.folder().toString() : "";
		Map<String, String> named = needs(library, prefix(folder));
		List<String> wanted = new ArrayList<>(named.keySet());
		List<Found> found = new ArrayList<>();
		String value = library.value() != null ? library.value()
				: library.beside() && library.folder() != null
				? path(at, library.folder()) : null;
		found.add(new Found(name, value, check(name,
				files(library, library.folder(), true, left), wanted)));
		Set<String> done = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		done.add(name);
		for (int i = 0; i < wanted.size(); ++i) {
			String need = wanted.get(i);
			if (!done.add(need)) {
				continue;
			}
			ProjectPath copy = ProjectPath.of(prefix(folder) + "lib/" + need);
			if (!(library.files().list(copy)
					instanceof ProjectStore.Entries)) {
				throw new Refused(Said.of(Said.Kind.NEEDS_ADDED, name,
						need));
			}
			value = named.get(need);
			if (value != null && value.startsWith("../")) {
				value = library.beside() ? path(at, ProjectPath.resolve(
						ProjectPath.of(prefix(folder) + ProjectManifest.FILE),
						value).value()) : null;
			}
			found.add(new Found(need, value, check(need,
					files(library, copy, false, left), wanted)));
		}
		return found;
	}

	private static String prefix(String folder) {
		return folder.isEmpty() ? "" : folder + "/";
	}

	// The path to folder as the manifest at says it, or null where it
	// does not begin with "../".
	static String path(ProjectPath manifest, ProjectPath folder) {
		if (folder == null) {
			return null;
		}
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
			throw wrong(at, read.diagnostic());
		}
		return read.value();
	}

	private static Refused wrong(ProjectPath at, ProjectDiagnostic problem) {
		Said why = problem.words();
		return new Refused(Said.of(why.namesItsStep()
				? Said.Kind.LINE_SAYS : Said.Kind.LINE_WRONG, at.toString(),
				String.valueOf(problem.line()), why));
	}

	// The libraries the library's own manifest names.
	private static Map<String, String> needs(Source source, String folder)
			throws Refused {
		ProjectPath at = ProjectPath.of(folder + ProjectManifest.FILE);
		if (source.unsaved().contains(at)) {
			throw new Refused(Said.of(Said.Kind.SAVE_FIRST, at.toString()));
		}
		ProjectFiles.Read read = source.files().read(at);
		if (read == null) {
			return Map.of();
		}
		String text = read instanceof ProjectFiles.Content content
				? SourceText.decode(content.bytes()) : null;
		if (text == null) {
			throw new Refused(Said.of(Said.Kind.NOT_READ, at.toString()));
		}
		ProjectManifest manifest = parse(text, at);
		if (manifest.problem() != null) {
			throw wrong(at, manifest.problem());
		}
		return manifest.libraries();
	}

	// Every file a copied file names is copied too, or is of a library
	// that comes along; those join wanted.
	static Map<String, byte[]> check(String name,
			Map<String, byte[]> copy, List<String> wanted) throws Refused {
		for (Map.Entry<String, byte[]> file : copy.entrySet()) {
			String text = ShaderLanguage.of(file.getKey())
					== ShaderLanguage.GLSL
					? SourceText.decode(file.getValue()) : null;
			if (text == null) {
				continue;
			}
			if (file.getKey().contains(">")) {
				throw new Refused(Said.of(Said.Kind.INCLUDE_CANNOT_SAY,
						file.getKey()));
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
					outside = ProjectManifest.folderName(library) == null;
					if (!outside) {
						wanted.add(library);
					}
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
					for (ProjectPath target : HostDirective.parse(argument,
							new SourceLocation(path, directive.line(), null))
							.paths()) {
						outside |= !inside(copy, target);
					}
				}
				if (outside) {
					throw new Refused(Said.of(Said.Kind.OUTSIDE_LIBRARY,
							name + "/" + file.getKey(),
							String.valueOf(directive.line())));
				}
			}
		}
		return copy;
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
			refuse(copy, path, refused);
		}
	}

	private static void refuse(Library.Copy copy, ProjectPath path,
			ProjectStore.Refused refused) throws Refused {
		Said left = copy.undo();
		Said why = Said.of(Said.Kind.NOT_WRITTEN, path.toString(),
				refused.said());
		throw new Refused(left != null
				? Said.of(Said.Kind.ALSO, why, left) : why);
	}

	// The folder in lib/ of the name of library is that library, of
	// whatever version.
	static void requireSame(ProjectStore files, Found library,
			Into into) throws Refused {
		String there = into.there(library.name());
		String value = library.value();
		String named = into.entry(there);
		if (named != null) {
			if (value != null && unversioned(named)
					.equals(unversioned(value))) {
				return;
			}
			throw new Refused(value != null
					? Said.of(Said.Kind.OTHER_SOURCE, there, named, value)
					: Said.of(Said.Kind.OTHER_SOURCE_OWN, there, named,
							library.name()));
		}
		// The manifest names no source: the same files are the library.
		for (Map.Entry<String, byte[]> one : library.files().entrySet()) {
			ProjectPath path = ProjectPath.of(into.lib() + "/" + there + "/" +
					one.getKey());
			if (!path.getFileName().equals(ProjectManifest.FILE.toString()) &&
					!(files.read(path)
							instanceof ProjectFiles.Content content &&
							Arrays.equals(content.bytes(), one.getValue()))) {
				throw new Refused(Said.of(Said.Kind.LIBRARY_KEPT, there));
			}
		}
	}

	// Adds library to older where the one there is an older version of it.
	static void older(Found library, Into into, List<Older> older) {
		String there = into.there(library.name());
		int has = version(into.entry(there));
		int now = version(library.value());
		if (has > 0 && has < now) {
			older.add(new Older(there, has, now));
		}
	}

	/** The version a manifest says of a published library, 0 of another. */
	public static int version(String value) {
		int at = value == null || value.startsWith("../") ? -1
				: value.lastIndexOf('@');
		if (at < 0) {
			return 0;
		}
		// The manifest allows any number of digits.
		return value.length() - at > 10 ? Integer.MAX_VALUE
				: Integer.parseInt(value.substring(at + 1));
	}

	static String unversioned(String value) {
		int at = value.lastIndexOf('@');
		return value.startsWith("../") || at < 0
				? value : value.substring(0, at);
	}

	// What include, of files, declares and none of them defines.
	private static List<Owed> owed(Map<String, byte[]> files, String include,
			String folder) {
		String text = include.endsWith(ShaderLanguage.INCLUDE)
				? SourceText.decode(files.get(include)) : null;
		List<Owed> owed = new ArrayList<>();
		if (text == null) {
			return owed;
		}
		// At the same offsets.
		String code = PreprocessorScan.code(text);
		Matcher declared = DECLARED.matcher(code);
		while (declared.find()) {
			String type = declared.group(2), name = declared.group(3);
			Pattern defined = Pattern.compile("\\b" + name +
					"\\s*\\([^(){};]*\\)\\s*\\{");
			boolean open = true;
			for (Map.Entry<String, byte[]> one : files.entrySet()) {
				String other = one.getKey().endsWith(ShaderLanguage.INCLUDE)
						? SourceText.decode(one.getValue()) : null;
				open &= other == null || !defined.matcher(
						PreprocessorScan.code(other)).find();
			}
			if (!open) {
				continue;
			}
			// The comment right above it says what to write.
			int from = declared.start(1);
			while (from > 0) {
				int line = text.lastIndexOf('\n', from - 2) + 1;
				if (!text.substring(line, from).trim().startsWith("//")) {
					break;
				}
				from = line;
			}
			owed.add(new Owed(folder + "/" + include, name, text.substring(
					from, declared.end(1)) + " {\n" + (type.equals("void")
					? "" : "\treturn " + type + "(0);\n") + "}"));
		}
		return owed;
	}

	// The file an include line is written for: name.glsl, else the first
	// of the folder's .glsl files.
	public static String entry(String name, Collection<String> files)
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
			throw new Refused(Said.of(Said.Kind.NO_GLSL, name));
		}
		return first;
	}

	// What is copied of folder, by its path there: all but hidden files
	// and the manifest, main.frag and lib/ at its top, and, with notices,
	// the licence and notices from above.
	static Map<String, byte[]> files(Source library,
			ProjectPath folder, boolean notices, long[] left) throws Refused {
		return files(library, folder, notices, left,
				ZipProjectFiles.LIMITS.entries());
	}

	static Map<String, byte[]> files(Source library, ProjectPath folder,
			boolean notices, long[] left, int most) throws Refused {
		ProjectStore walk = library.files().walk();
		if (!(walk.list(folder) instanceof ProjectStore.Entries)) {
			throw new Refused(Said.of(Said.Kind.NOT_READ,
					String.valueOf(folder)));
		}
		Map<String, byte[]> paths = new TreeMap<>();
		List<String> missing = new ArrayList<>();
		Sharing.add(walk, folder, paths, missing, most,
				(folder != null ? folder + "/" : "") + "lib");
		if (!missing.isEmpty()) {
			throw new Refused(Said.of(Said.Kind.NOT_COPIED,
					missing.get(0)));
		}
		if (paths.size() > most) {
			throw new Refused(Said.of(Said.Kind.HOLDS_TOO_MANY, library.name(),
					String.valueOf(most)));
		}
		Map<String, byte[]> copy = new TreeMap<>();
		int top = folder != null ? folder.toString().length() + 1 : 0;
		for (String path : paths.keySet()) {
			String file = path.substring(top);
			if (!file.equals(ProjectManifest.FILE.toString()) &&
					!file.equals(ProjectManifest.MAIN.toString())) {
				copy.put(file, read(library, walk, path, left));
			}
		}
		for (ProjectPath above = folder; notices && above != null; ) {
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
									prefix(parent) + entry.name(), left));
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
			throw new Refused(Said.of(Said.Kind.SAVE_FIRST, path));
		}
		ProjectFiles.Read read = files.read(at, left[0]);
		if (!(read instanceof ProjectFiles.Content content)) {
			throw new Refused(CapturedFiles.said(at, read));
		} else if (StoredMerge.isOpen(content)) {
			throw new Refused(Said.of(Said.Kind.CHANGED_ELSEWHERE, path));
		}
		left[0] -= content.bytes().length;
		return content.bytes();
	}
}
