package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.NewVertex;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;

/**
 * The library: the app's own user files, which are the user's shaders,
 * one file each in its root, and what the app keeps about them beside
 * the user files. An ordinary project as far as its
 * files go.
 * <p>
 * Anyone may read from it, off the main thread. Whatever changes its
 * names or what is kept about it is done by {@link Projects}, on the one
 * queue the projects work on, and by nobody else: the app is one
 * process, and that queue is the one owner.
 */
public final class Library {
	/**
	 * With a path the file is there, and problem says what of its quality
	 * and picture could not be kept: {@link #dress} tries that again.
	 * Without a path no file was made, and problem says why.
	 */
	public record Created(ProjectPath path, Said problem) {
		// With a reason in words.
		public Created(ProjectPath path, String problem) {
			this(path, Said.told(problem));
		}
	}

	private static final String STATE = "library";

	private final File userFiles;
	private final File appFiles;

	// userFiles: the folder other apps see; appFiles: the one they do not.
	public Library(File userFiles, File appFiles) {
		this.userFiles = userFiles;
		this.appFiles = appFiles;
	}

	public record RootFile(String name, long modified) {
	}

	// It may not be there yet. Only this layer has it: a screen reads the
	// library through the readers below and changes it through Projects.
	File folder() {
		return userFiles;
	}

	// Last changed first: no folders, and no dot names. For the lists
	// outside the drawer. Off the main thread.
	public List<RootFile> rootFiles() {
		File[] files = folder().listFiles();
		files = files != null ? files : new File[0];
		Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(),
				a.lastModified()));
		List<RootFile> root = new ArrayList<>();
		for (File file : files) {
			if (file.isFile() && !file.getName().startsWith(".")) {
				root.add(new RootFile(file.getName(), file.lastModified()));
			}
		}
		return root;
	}

	/**
	 * The files of the library and its folders that a tap would run, last
	 * changed first, each by its path from the root: a .frag, .fs or .fsh,
	 * and a .glsl or unlisted file with a {@code main} or {@code mainImage},
	 * so no picture, no text that is only included and no file of another
	 * language. A file read by a pass is
	 * not told from one that runs of its own here. No dot names, and no
	 * links, as in every project. Off the main thread.
	 */
	public List<RootFile> runnableFiles() {
		List<RootFile> found = new ArrayList<>();
		try {
			// Canonical, so that only a link below is told by its path.
			collect(folder().getCanonicalFile(), "", found);
		} catch (IOException e) {
			// What was found until it could not be read is the list.
		}
		// By name where the time is the same, as in what a clone wrote.
		Collections.sort(found, (a, b) -> a.modified() != b.modified()
				? Long.compare(b.modified(), a.modified())
				: a.name().compareTo(b.name()));
		return found;
	}

	private static void collect(File folder, String prefix,
			List<RootFile> found) throws IOException {
		File[] files = folder.listFiles();
		for (File file : files != null ? files : new File[0]) {
			String name = file.getName();
			if (name.startsWith(".") || DirectoryProjectFiles.isLink(file)) {
				continue;
			} else if (file.isDirectory()) {
				collect(file, prefix + name + "/", found);
			} else if (file.isFile() && ShaderLanguage.tapRule(name) !=
					ShaderLanguage.TapRule.OPENS && starts(file)) {
				found.add(new RootFile(prefix + name, file.lastModified()));
			}
		}
	}

	private static boolean starts(File file) {
		if (file.length() > Document.MAX_BYTES) {
			return false;
		}
		try {
			byte[] bytes = StateFile.read(file);
			if (bytes == null || FileKind.picture(Arrays.copyOf(bytes,
					Math.min(bytes.length, FileKind.HEAD))) != null) {
				return false;
			}
			String text = SourceText.decode(bytes);
			return text != null && EditorLanguage.runsTapped(file.getName(),
					Text.of(text));
		} catch (IOException e) {
			return false;
		} catch (OutOfMemoryError e) {
			// Its build tells more, as OpenProject.runs has it.
			return true;
		}
	}

	// As it is saved, for what shows it outside the editor. Off the main
	// thread.
	public Preparation prepareSaved(ProjectPath path, Builtins builtins) {
		return Preparation.prepare(new SideThatRuns(
						DirectoryProjectFiles.own(folder())), path, ProjectLimits.DEFAULT, builtins);
	}

	/**
	 * The file a start shows of the library: shown, the one it showed last,
	 * while the folder still lists it or held says it has unsaved text;
	 * else the newest file of the root, and null for a library without
	 * files. Off the main thread.
	 */
	public static ProjectPath startFile(OpenProject project,
			ProjectPath shown, boolean held) {
		return shown != null && (held || exists(project, shown))
				? shown
				: newest(project.list(null));
	}

	// One that cannot be listed is left to the opening to tell.
	private static boolean exists(OpenProject project, ProjectPath path) {
		String text = path.toString();
		int slash = text.lastIndexOf('/');
		var parent = slash > 0
				? ProjectPath.parse(text.substring(0, slash))
				: null;
		OpenProject.Folder folder = project.list(parent != null &&
				parent.isSuccess() ? parent.value() : null);
		if (folder.problem() != null) {
			return true;
		}
		for (OpenProject.Item item : folder.items()) {
			if (!item.folder() && item.path().equals(path)) {
				return true;
			}
		}
		return false;
	}

	static ProjectPath newest(OpenProject.Folder folder) {
		OpenProject.Item newest = null;
		for (OpenProject.Item item : folder.items()) {
			if (!item.folder() && (newest == null ||
					item.modified() > newest.modified())) {
				newest = item;
			}
		}
		return newest != null ? newest.path() : null;
	}

	public MoveNote note() {
		return new MoveNote(MoveNote.file(state()));
	}

	public LibrarySettings settings() {
		return new LibrarySettings(new File(state(), "settings"),
				following());
	}

	public Previews previews() {
		return Previews.of(store());
	}

	// Its settings and pictures by path, which follow its renames together.
	PictureStore store() {
		return new PictureStore(state(),
				this::enter, List.of(new LibrarySettings(
				new File(state(), "settings"), null),
				new ChosenValues(state()),
				ZipRecord.follower(state()),
				Previews.follower(state()),
				new KeptStore(state(), null),
				new OpenTimes(state()),
				MoveNote.follower(state()),
				WallpaperSnapshots.follower(
						new File(appFiles, "wallpaper")),
				WallpaperSnapshots.follower(
						new File(appFiles, "screensaver")),
				WallpaperSnapshots.follower(
						new File(appFiles, "lockscreen"))));
	}

	/**
	 * The file the live wallpaper shows, or null: the file the installed
	 * snapshot was taken of, or, while the wallpaper still shows the
	 * database shader with this id, the file that shader was moved to. The
	 * file may have changed since, or be gone.
	 */
	public ProjectPath wallpaperFile(WallpaperSnapshots.Snapshot installed,
			long databaseId) {
		// Where it is now, also while a rename has not been followed.
		ProjectPath noted = installed == null ? note().moved(databaseId)
				: installed.origin();
		ProjectPath file = noted == null ? null : following().current(noted);
		return file != null && Asides.holds(file) ? null : file;
	}

	/**
	 * Whether the text is converted from ShaderToy's form, as a database
	 * shader's was: a file of the library's root is a shader of its own.
	 * Files in folders are not, here or elsewhere, where a port from
	 * ShaderToy has files that must not be rewritten one by one.
	 */
	public static boolean convertsShaderToy(ProjectPath path) {
		return path.toString().indexOf('/') < 0;
	}

	// Of a folder that is made if needed.
	DirectoryProjectFiles files() {
		File folder = folder();
		folder.mkdirs();
		return DirectoryProjectFiles.own(folder);
	}

	// hidden: files and folders with a dot name left out.
	public record Exported(int files, int hidden, Said problem) {
	}

	// One zip, see LibraryArchive: the files as saved, and what is kept
	// beside them. What was written before a problem is of no use.
	public Exported export(String app, long time, OutputStream out) {
		Said barrier = enter();
		if (barrier != null) {
			return new Exported(0, 0, barrier);
		}
		LibrarySettings.State settings;
		try {
			settings = settings().read();
		} catch (IOException e) {
			return new Exported(0, 0, Said.of(Said.Kind.SETTINGS_NOT_READ));
		}
		try {
			LibraryExport.Written written = LibraryExport.write(files(),
					settings, app, time, LibraryArchive.Limits.DEFAULT, out);
			return new Exported(written.files(), written.hidden(), null);
		} catch (LibraryArchive.Refused e) {
			return new Exported(0, 0, e.said());
		} catch (IOException e) {
			return new Exported(0, 0, e.getMessage() != null
					? Said.of(Said.Kind.FILE_NOT_WRITTEN_SAYS, Said.words(e))
					: Said.of(Said.Kind.FILE_NOT_WRITTEN));
		}
	}

	/**
	 * there: files that were there already; renamed: what came in under
	 * another name, by its path in the archive; kept: files the library has
	 * with other bytes, kept as they are; plus skipped dot names, and
	 * whether the qualities of the new files could not be kept. With a
	 * problem nothing was imported.
	 */
	public record Imported(int shaders, int files, int there,
			Map<ProjectPath, ProjectPath> renamed, List<ProjectPath> kept,
			int hidden, boolean unkept, Said problem) {
		public Imported {
			renamed = Collections.unmodifiableMap(
					new LinkedHashMap<>(renamed));
			kept = List.copyOf(kept);
		}

		public static Imported refused(Said problem) {
			return new Imported(0, 0, 0, Map.of(), List.of(), 0, false,
					problem);
		}
	}

	/**
	 * See {@link LibraryImport} and {@link LibraryMerge}: the zip is read
	 * whole into staging, removed again after, and only an archive good as
	 * a whole is added. It may unpack to half of the room there is, as its
	 * files are there twice until it is done.
	 */
	public Imported take(InputStream in, File staging) {
		Said barrier = enter();
		if (barrier != null) {
			return Imported.refused(barrier);
		}
		// One left by a process that died.
		remove(staging);
		try {
			LibraryImport.Archive archive = LibraryImport.read(in, staging);
			if (!Unzip.isOurs(archive)) {
				return Imported.refused(Unzip.NO_SHADER);
			}
			return add(archive);
		} catch (LibraryArchive.Refused e) {
			return Imported.refused(e.said());
		} finally {
			remove(staging);
		}
	}

	// A checked archive, added to the library, see LibraryMerge.
	Imported add(LibraryImport.Archive archive) {
		File folder = folder();
		LibraryMerge.Result merged = LibraryMerge.place(files(), archive,
				settings(), (path, time) -> new File(folder,
						path.toString()).setLastModified(time));
		return new Imported(merged.shaders(), merged.files(), merged.there(),
				merged.renamed(), merged.kept(), archive.hidden(),
				merged.unkept(), merged.problem());
	}

	// With everything in it.
	static void remove(File file) {
		File[] inside = file.listFiles();
		for (File child : inside != null ? inside : new File[0]) {
			remove(child);
		}
		file.delete();
	}

	// The settings and the pictures kept by path follow a rename or
	// deletion of the project.
	FileTexts.Kept kept() {
		return store().kept();
	}

	// In the order noted. Returns whether none is left to follow.
	boolean follow() {
		return store().follow();
	}

	private Following following() {
		return new Following(new File(state(), "following"));
	}

	/**
	 * The one way in for whatever changes the library or what is kept about
	 * it: what is kept follows the renames it has not followed yet. Returns
	 * why nothing may be changed now, or null.
	 */
	Said enter() {
		return follow() ? null : Said.of(Said.Kind.LIBRARY_NOT_FOLLOWED);
	}

	// Returns why it is not kept, or null.
	Said setQuality(ProjectPath path, float quality) {
		Said refused = enter();
		return refused != null ? refused
				: settings().setQuality(path, quality) ? null
				: Said.of(Said.Kind.SETTINGS_NOT_WRITTEN);
	}

	// None for 0. Returns why it is not kept, or null.
	Said setFrameRateLimit(ProjectPath path, int limit) {
		Said refused = enter();
		return refused != null ? refused
				: settings().setFrameRateLimit(path, limit) ? null
				: Said.of(Said.Kind.SETTINGS_NOT_WRITTEN);
	}

	// The quality and the most frames a second of path together, as a
	// copy keeps what its original runs at. Returns why it is not kept,
	// or null.
	Said keepLooks(ProjectPath path, float quality, int limit) {
		Said problem = setQuality(path, quality);
		return problem != null ? problem
				: setFrameRateLimit(path, limit);
	}

	// What is kept for from, or a file under it, for its copy at to.
	Said copyLooks(ProjectPath from, ProjectPath to) {
		Said refused = enter();
		return refused != null ? refused : settings().copy(from, to) ? null
				: Said.of(Said.Kind.SETTINGS_NOT_WRITTEN);
	}

	// png is made from its content at revision. Returns why it is not kept,
	// or null.
	Said setPreview(ProjectPath path, String revision, byte[] png) {
		return Previews.put(store(), path, revision, png);
	}

	// See LibraryMove. untitled: the name stem of a shader without a title.
	public LibraryMove.Result move(LibraryMove.Source source, String untitled,
			LibraryMove.Chosen chosen, LibraryMove.Selector selector,
			Runnable found) {
		Said barrier = enter();
		if (barrier != null) {
			return LibraryMove.Result.blocked(barrier);
		}
		File folder = folder();
		return new LibraryMove(source, files(), note(), settings(),
				previews(), (path, time) -> new File(folder,
						path.toString()).setLastModified(time),
				selector, untitled, chosen, found).run();
	}

	/**
	 * Keep path as the shader new ones are copied from, none when null. A
	 * file in a folder is refused: a copy of it in the root would look for
	 * its includes and textures in the wrong place.
	 */
	Said setTemplate(ProjectPath path) {
		Said barrier = enter();
		if (barrier != null) {
			return barrier;
		} else if (path != null && path.toString().indexOf('/') > -1) {
			return Said.of(Said.Kind.TEMPLATE_NOT_ROOT);
		}
		return settings().setTemplate(path)
				? null
				: Said.of(Said.Kind.SETTINGS_NOT_WRITTEN);
	}

	/**
	 * A copy of the template with its quality and picture, or of builtIn
	 * when none is chosen or the chosen file is gone or no text. Named
	 * after title, or untitled when null, with a number when taken; no file
	 * is written over. picture belongs to builtIn, or is null.
	 */
	Created create(String title, String untitled, byte[] builtIn,
			byte[] picture) {
		Said barrier = enter();
		if (barrier != null) {
			return new Created(null, barrier);
		}
		ProjectStore files = files();
		Template template;
		try {
			template = template(files);
		} catch (IOException e) {
			return new Created(null, StoreProblem.said(e));
		}
		byte[] bytes = template != null ? template.bytes : builtIn;
		return write(files, Naming.stem(title, untitled),
				path -> joined(path, files, bytes),
				path -> dress(path, template, builtIn, picture));
	}

	/**
	 * A shader of the database's form, such as a copy of one still in the
	 * database, converted as the move converts: its textures go to
	 * textures/, where one with the same bytes is used and another is never
	 * written over, and the file gets quality and the converted picture.
	 * Named as by {@link #create}.
	 */
	public Created add(String title, String untitled,
			LibraryMove.Converted converted, float quality) {
		Said barrier = enter();
		if (barrier != null) {
			return new Created(null, barrier);
		} else if (converted.text() == null) {
			return new Created(null, converted.loss() != null
					? converted.loss()
					: Said.of(Said.Kind.NO_TEXT));
		}
		byte[] bytes = converted.text().getBytes(StandardCharsets.UTF_8);
		if (bytes.length > Document.MAX_BYTES) {
			return new Created(null, Said.of(Said.Kind.TOO_LARGE_TEXT,
					String.valueOf(Document.MAX_BYTES >> 20)));
		}
		ProjectStore files = files();
		Said problem = dependencies(files, converted);
		if (problem != null) {
			return new Created(null, problem);
		}
		byte[] picture = converted.thumbnail();
		return write(files, Naming.stem(title, untitled), path -> bytes,
				path -> {
			boolean kept = settings().setQuality(path, quality);
			boolean drawn = picture == null || previews().put(path,
					ProjectFiles.revision(bytes), picture);
			return kept && drawn
					? null
					: Said.of(Said.Kind.LOOKS_NOT_KEPT, path.toString());
		});
	}

	// The file a link opened before made of this text, or null: one in the
	// root, named as add would name it, that holds just this.
	public Created same(String title, String untitled, String text) {
		return same(title, untitled, ShaderLanguage.PASS,
				Map.of("", text), "");
	}

	// As same, and its textures are seen to as add does.
	public Created same(String title, String untitled,
			LibraryMove.Converted converted) {
		Created there = same(title, untitled, converted.text());
		if (there == null) {
			return null;
		}
		Said problem = dependencies(files(), converted);
		return problem == null ? there : new Created(null, problem);
	}

	// As same, of the folder addFolder made of texts.
	public Created sameFolder(String title, String untitled,
			Map<String, String> texts, String entry) {
		return same(title, untitled, "", texts, "/" + entry);
	}

	private Created same(String title, String untitled, String extension,
			Map<String, String> texts, String entry) {
		if (enter() != null ||
				!(files().list(null) instanceof ProjectStore.Entries entries)) {
			return null;
		}
		ProjectStore files = files();
		Pattern named = Pattern.compile(
				Pattern.quote(Naming.stem(title, untitled)) + "( \\d+)?" +
						Pattern.quote(extension),
				Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
		for (ProjectStore.Entry listed : entries.entries()) {
			if (!named.matcher(listed.name()).matches()) {
				continue;
			}
			boolean holds = true;
			for (Map.Entry<String, String> text : texts.entrySet()) {
				ProjectParseResult<ProjectPath> path = ProjectPath.parse(
						text.getKey().isEmpty() ? listed.name()
								: listed.name() + "/" + text.getKey());
				holds = holds && path.isSuccess() && holds(files, path.value(),
						text.getValue().getBytes(StandardCharsets.UTF_8));
			}
			if (holds) {
				return new Created(ProjectPath.parse(listed.name() + entry)
						.value(), (Said) null);
			}
		}
		return null;
	}

	/**
	 * A shader of today made elsewhere, such as a shared text with host
	 * directives: its text as it is. Named as by {@link #create}.
	 */
	public Created addAsIs(String title, String untitled, String text) {
		Said barrier = enter();
		if (barrier != null) {
			return new Created(null, barrier);
		}
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		return write(files(), Naming.stem(title, untitled), path -> bytes,
				path -> dress(path, (Template) null, bytes, null));
	}

	/**
	 * Text as the file title.frag of the root, with picture. A file of
	 * that name that is there stays as it is, and its path is returned.
	 */
	Created keep(String title, String text, byte[] picture) {
		Said barrier = enter();
		if (barrier != null) {
			return new Created(null, barrier);
		}
		String name = Naming.stem(title, "shader") + ShaderLanguage.PASS;
		ProjectParseResult<ProjectPath> path = ProjectPath.parse(name);
		if (!path.isSuccess()) {
			return new Created(null,
					Said.of(Said.Kind.NOT_A_FILE_NAME, name));
		}
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		ProjectStore.Change change = files().write(path.value(), bytes,
				null);
		if (change instanceof ProjectStore.Done) {
			return new Created(path.value(), dress(path.value(),
					(Template) null, bytes, picture));
		}
		ProjectStore.Refused refused = (ProjectStore.Refused) change;
		return refused.refusal() == ProjectStore.Refusal.EXISTS ||
				refused.refusal() == ProjectStore.Refusal.CONFLICT
				? new Created(path.value(), (Said) null)
				: new Created(null, Said.of(Said.Kind.NOT_WRITTEN, name,
						refused.said()));
	}

	/**
	 * A folder of texts, by their paths in it: a shader of several files
	 * made elsewhere, such as one imported from ShaderToy. Named as by
	 * {@link #create}, so nothing is written over. A folder that cannot be
	 * written whole is removed again. Returns the path of entry in it.
	 */
	public Created addFolder(String title, String untitled,
			Map<String, String> texts, String entry) {
		Said barrier = enter();
		if (barrier != null) {
			return new Created(null, barrier);
		}
		ProjectStore files = files();
		if (!(files.list(null) instanceof ProjectStore.Entries entries)) {
			return new Created(null,
					Said.of(Said.Kind.NO_LIBRARY_LISTING));
		}
		List<String> names = new ArrayList<>();
		for (ProjectStore.Entry listed : entries.entries()) {
			names.add(listed.name());
		}
		String folder = new Naming(names).unused(
				Naming.stem(title, untitled), "");
		Map<ProjectPath, ProjectPath> places = new LinkedHashMap<>();
		Map<ProjectPath, String> placed = new LinkedHashMap<>();
		for (Map.Entry<String, String> text : texts.entrySet()) {
			String path = folder + "/" + text.getKey();
			ProjectParseResult<ProjectPath> place = ProjectPath.parse(path);
			if (!place.isSuccess() || !place.value().toString().equals(path)) {
				return new Created(null,
						Said.of(Said.Kind.NOT_A_FILE_PATH, path));
			}
			places.put(place.value(), place.value());
			placed.put(place.value(), text.getValue());
		}
		Copy copy = copy(places);
		for (Map.Entry<ProjectPath, String> text : placed.entrySet()) {
			if (copy.write(text.getKey(), text.getValue().getBytes(
					StandardCharsets.UTF_8), null)
					instanceof ProjectStore.Refused refused) {
				Said left = copy.undo();
				Said why = Said.of(Said.Kind.NOT_WRITTEN,
						text.getKey().toString(), refused.said());
				return new Created(null, left != null
						? Said.of(Said.Kind.ALSO, why, left) : why);
			}
		}
		return new Created(ProjectPath.parse(folder + "/" + entry).value(),
				(Said) null);
	}

	/**
	 * Where Save a copy puts the files of a read-only folder: entry in its
	 * root becomes a root file named as a new shader is ("Tilt 2.frag"
	 * when "Tilt.frag" is taken). The main shader of of takes that folder
	 * along, wherever it lies, under its own name unless that is taken
	 * ("Wallpapers/Ink/main.frag" becomes "Ink/main.frag", then "Ink
	 * 2/main.frag"); when nothing else of that folder is copied it
	 * becomes one file ("Horizon.frag"). Any other entry in a folder takes
	 * the first folder of its path along. The other files keep their
	 * paths, so that a shared lib/ or textures/ is reached as before; one
	 * the library has already is used as it is and left out, never written
	 * over, unless numbers go into it: then all go into one folder, named
	 * root or else as entry's folder or entry. Where the folder that paths
	 * are of is itself a project with libraries, all of them go into one
	 * folder named root: the top of the library is no project; null when it
	 * is none. Null when the root cannot be listed.
	 */
	Map<ProjectPath, ProjectPath> places(ProjectPath entry, String of,
			Collection<ProjectPath> paths, String root, OwnNumbers numbers) {
		ProjectStore files = files();
		ProjectStore.Listing listing = files.list(null);
		if (!(listing instanceof ProjectStore.Entries entries)) {
			return null;
		}
		List<String> names = new ArrayList<>();
		for (ProjectStore.Entry listed : entries.entries()) {
			names.add(listed.name());
		}
		Naming naming = new Naming(names);
		boolean lib = false;
		for (ProjectPath copied : paths) {
			lib |= copied.toString().startsWith("lib/");
		}
		if (root != null && (paths.contains(ProjectManifest.FILE) ||
				lib && paths.contains(ProjectManifest.MAIN))) {
			return together(naming, root, paths);
		}
		String path = entry.toString();
		int slash = path.indexOf('/');
		// The folder that is taken along, with its slash, and its own name.
		String folder = of != null
				? of + "/"
				: slash > 0 ? path.substring(0, slash + 1) : null;
		String own = folder != null
				? folder.substring(folder.lastIndexOf('/', folder.length() - 2)
				+ 1, folder.length() - 1)
				: null;
		// A shader of one file in its folder is one file in the library.
		boolean alone = of != null;
		for (ProjectPath copied : paths) {
			alone = alone && (copied.equals(entry) ||
					!copied.toString().startsWith(folder));
		}
		String renamed = folder != null && !alone
				? naming.unused(own, "") + "/"
				: null;
		Map<ProjectPath, ProjectPath> places = new LinkedHashMap<>();
		for (ProjectPath copied : paths) {
			String at = copied.toString();
			ProjectParseResult<ProjectPath> place;
			if (copied.equals(entry) && (folder == null || alone)) {
				String file = alone ? own : entry.getFileName();
				// A file that is no shader, as a README, keeps its ending.
				int dot = alone ? -1 : file.lastIndexOf('.');
				boolean other = dot > 0 && !Naming.namesShader(file);
				place = ProjectPath.parse(naming.unused(Naming.stem(
						other ? file.substring(0, dot) : file, "Untitled"),
						other ? file.substring(dot) : ShaderLanguage.PASS));
			} else if (renamed != null && at.startsWith(folder)) {
				place = ProjectPath.parse(renamed + at.substring(folder.length()));
			} else if (files.head(copied, 1) != null ||
					files.list(copied) != null) {
				// What the library has would not have what is chosen.
				if (numbers.touches(copied)) {
					return together(naming, root != null ? root
							: own != null ? own : entry.getFileName(), paths);
				}
				continue;
			} else {
				place = ProjectParseResult.success(copied);
			}
			if (place.isSuccess()) {
				places.put(copied, place.value());
			}
		}
		return places;
	}

	// Every path at its place in one new folder.
	private static Map<ProjectPath, ProjectPath> together(Naming naming,
			String name, Collection<ProjectPath> paths) {
		String in = naming.unused(Naming.stem(name, "Untitled"), "");
		Map<ProjectPath, ProjectPath> places = new LinkedHashMap<>();
		for (ProjectPath copied : paths) {
			places.put(copied, ProjectPath.parse(in + "/" + copied).value());
		}
		return places;
	}

	// runs: the copy of the file that ran, null when nothing was copied;
	// shown: the copy of the file in the editor; kept: files the library
	// has with other bytes, kept as they are, which the copy now reads;
	// problem: why nothing was copied, or with runs, why its quality or
	// limit is not kept.
	public record Copied(ProjectPath runs, ProjectPath shown,
			List<ProjectPath> copied,
			List<ProjectPath> kept, Said problem) {
		public Copied {
			copied = List.copyOf(copied);
			kept = List.copyOf(kept);
		}
	}

	/**
	 * Save a copy of a shader somebody else made, whole, see
	 * {@link #bringIn}: files at their paths, put together in aside first.
	 */
	Created copyWhole(File aside, Map<ProjectPath, byte[]> files,
			ProjectPath entry, String about, String name) {
		ProjectStore out = aside(aside);
		if (out == null) {
			return new Created(null,
					Said.of(Said.Kind.NO_LIBRARY_LISTING));
		}
		for (Map.Entry<ProjectPath, byte[]> file : files.entrySet()) {
			if (out.write(file.getKey(), file.getValue(), null)
					instanceof ProjectStore.Refused refused) {
				clear(aside);
				return new Created(null, Said.of(Said.Kind.NOT_WRITTEN,
						file.getKey().toString(), refused.said()));
			}
		}
		return bringIn(aside, entry, about, name);
	}

	/**
	 * Save a copy of an example, whose files are by their paths among all
	 * the examples: each at the place {@link #places} gives it, as for the
	 * one open. A copy that fails halfway is removed again.
	 */
	Created copyExample(Map<ProjectPath, byte[]> files, ProjectPath entry,
			String name) {
		Map<ProjectPath, ProjectPath> places = enter() == null
				? places(entry, entry.getFolder(), files.keySet(), name,
						OwnNumbers.NONE)
				: null;
		if (places == null) {
			return new Created(null,
					Said.of(Said.Kind.NO_LIBRARY_LISTING));
		}
		Copy copy = copy(places);
		for (Map.Entry<ProjectPath, byte[]> file : files.entrySet()) {
			if (copy.write(file.getKey(), file.getValue(), null)
					instanceof ProjectStore.Refused refused) {
				copy.undo();
				return new Created(null, Said.of(Said.Kind.NOT_WRITTEN,
						file.getKey().toString(), refused.said()));
			}
		}
		return new Created(places.get(entry), (Said) null);
	}

	/**
	 * Where a copy of a shader somebody else made is put together: aside,
	 * a folder of the app's own on the disk of the library. What it held
	 * was left by a copy a process ended, and goes first. Null when the
	 * library cannot be listed.
	 */
	Copy aside(File aside) {
		if (enter() != null) {
			return null;
		}
		aside.mkdirs();
		DirectoryProjectFiles out = new DirectoryProjectFiles(aside);
		empty(out);
		return new Copy(out, null);
	}

	/**
	 * Brings what was put together in aside into the library with one
	 * rename, in a folder of its own named as name ("name 2" where that
	 * is taken), with about, who made it, beside entry in ABOUT.txt
	 * ("ABOUT 2.txt" where a file or folder has that name in any case, as
	 * an archive of the library tells names apart; none for null).
	 * Nothing of the library is written over or deleted; a copy that does
	 * not come in leaves aside empty. The path is where entry is in it.
	 */
	Created bringIn(File aside, ProjectPath entry, String about,
			String name) {
		DirectoryProjectFiles out = new DirectoryProjectFiles(aside);
		Said problem = null;
		if (about != null) {
			Set<String> taken = new HashSet<>();
			// It goes where the shader goes.
			String in = entry.getFolder();
			String[] beside = new File(aside, in).list();
			for (String one : beside != null ? beside : new String[0]) {
				taken.add(LibraryArchive.Names.fold(one));
			}
			String note = "ABOUT.txt";
			for (int n = 2; taken.contains(LibraryArchive.Names.fold(note));
					++n) {
				note = "ABOUT " + n + ".txt";
			}
			if (out.write(ProjectPath.of(in.isEmpty() ? note
					: in + "/" + note),
					about.getBytes(StandardCharsets.UTF_8), null)
					instanceof ProjectStore.Refused refused) {
				problem = Said.of(Said.Kind.NOT_WRITTEN, note,
						refused.said());
			}
		}
		String[] names = folder().list();
		String unused = new Naming(names != null ? Arrays.asList(names)
				: List.of()).unused(Naming.stem(name, "Untitled"), "");
		File copy = new File(folder(), unused);
		if (problem == null && (!folder().isDirectory() && !folder().mkdirs() ||
				copy.exists() || !aside.renameTo(copy))) {
			problem = Said.of(Said.Kind.NOT_MOVED_IN);
		}
		if (problem != null) {
			empty(out);
			return new Created(null, problem);
		}
		return new Created(ProjectPath.parse(unused + "/" + entry).value(),
				(Said) null);
	}

	/** Empties aside, where a copy was not put together. */
	static void clear(File aside) {
		empty(new DirectoryProjectFiles(aside));
	}

	private static void empty(ProjectStore folder) {
		if (folder.list(null) instanceof ProjectStore.Entries left) {
			for (ProjectStore.Entry entry : left.entries()) {
				folder.delete(ProjectPath.parse(entry.name()).value());
			}
		}
	}

	/**
	 * A file with a place is written there, never over another, and noted
	 * as copied; any other is one the library has, which stays and is
	 * noted as kept when the copy's bytes differ. One thread at a time.
	 */
	Copy copy(Map<ProjectPath, ProjectPath> places) {
		return new Copy(files(), places);
	}

	static final class Copy implements ProjectStore {
		private final ProjectStore files;
		// Null: each file at its own path.
		private final Map<ProjectPath, ProjectPath> places;
		private final List<ProjectPath> copied =
				Collections.synchronizedList(new ArrayList<>());
		private final List<ProjectPath> kept =
				Collections.synchronizedList(new ArrayList<>());

		// What the copied files moved by, as one move: a folder, or the one
		// file; null when none moved.
		private final Journal.Move move;
		// The folders a write made, the outer first: an undo removes those
		// and no other.
		private final List<ProjectPath> made =
				Collections.synchronizedList(new ArrayList<>());
		Copy(ProjectStore files, Map<ProjectPath, ProjectPath> places) {
			this.files = files;
			this.places = places;
			Journal.Move found = null;
			for (Map.Entry<ProjectPath, ProjectPath> place : places != null
					? places.entrySet()
					: Map.<ProjectPath, ProjectPath>of().entrySet()) {
				// Where all go into one folder, each still names the others.
				if (!place.getKey().equals(place.getValue()) && !place
						.getValue().toString().endsWith("/" + place.getKey())) {
					found = moved(place.getKey(), place.getValue());
					break;
				}
			}
			move = found;
		}

		// A file moved with its folder keeps its name there; a file alone,
		// as Horizon/main.frag to Horizon.frag, was moved alone.
		private static Journal.Move moved(ProjectPath from, ProjectPath to) {
			String[] was = from.toString().split("/");
			String[] now = to.toString().split("/");
			int n = was.length;
			int m = now.length;
			while (n > 1 && m > 1 && was[n - 1].equals(now[m - 1])) {
				--n;
				--m;
			}
			ProjectPath folder = ProjectPath.parse(String.join("/",
					Arrays.copyOf(was, n))).value();
			ProjectPath target = ProjectPath.parse(String.join("/",
					Arrays.copyOf(now, m))).value();
			return new Journal.Move(folder, target);
		}

		// The lines of a copied text that name another file, so that they
		// still do from its place, as a move of the file writes them.
		private byte[] retargeted(ProjectPath path, byte[] bytes) {
			if (Sharing.isManifest(path.toString())) {
				return Sharing.sent(bytes);
			}
			if (move == null ||
					FileKind.hint(path.getFileName(), null) == FileKind.PICTURE) {
				return bytes;
			}
			String text;
			try {
				text = StandardCharsets.UTF_8.newDecoder().decode(
						ByteBuffer.wrap(bytes)).toString();
			} catch (CharacterCodingException e) {
				return bytes;
			}
			String[] lines = text.split("\n", -1);
			boolean changed = false;
			for (int i = 0; i < lines.length; ++i) {
				HostCompletion.Choice choice = HostCompletion.retarget(
						lines[i], path, move.from(), move.to());
				if (choice != null) {
					lines[i] = lines[i].substring(0, choice.start()) +
							choice.text() + lines[i].substring(choice.end());
					changed = true;
				}
			}
			return changed
					? String.join("\n", lines).getBytes(StandardCharsets.UTF_8)
					: bytes;
		}

		@Override
		public Read read(ProjectPath path) {
			return null;
		}

		@Override
		public Change write(ProjectPath path, byte[] bytes,
				String expectedRevision) {
			ProjectPath place = places != null ? places.get(path) : path;
			if (place != null) {
				making(place.toString());
				Change change = files.write(place,
						retargeted(path, bytes), null);
				if (change instanceof Done) {
					copied.add(path);
				}
				return change;
			}
			if (!(files.read(path) instanceof Content content &&
					Arrays.equals(content.bytes(), bytes))) {
				kept.add(path);
			}
			return new Done(null);
		}

		@Override
		public Change createFolder(ProjectPath folder) {
			making(folder + "/");
			return files.createFolder(folder);
		}

		// The folders of at that are not there yet.
		private void making(String at) {
			for (int slash = at.indexOf('/'); slash > 0;
					slash = at.indexOf('/', slash + 1)) {
				ProjectPath folder = ProjectPath.parse(
						at.substring(0, slash)).value();
				if (!made.contains(folder) && files.list(folder) == null) {
					made.add(folder);
				}
			}
		}

		// What lies, or will be written, in the folder from is in to.
		void relocate(ProjectPath from, ProjectPath to) {
			for (Map.Entry<ProjectPath, ProjectPath> place :
					places.entrySet()) {
				place.setValue(in(place.getValue(), from, to));
			}
			for (int i = 0; i < made.size(); ++i) {
				made.set(i, in(made.get(i), from, to));
			}
		}

		private static ProjectPath in(ProjectPath path, ProjectPath from,
				ProjectPath to) {
			String at = path.toString();
			return path.equals(from) ? to : at.startsWith(from + "/")
					? ProjectPath.of(to + at.substring(from.toString().length()))
					: path;
		}

		// A file written beside the copy goes with it in an undo.
		void wrote(ProjectPath path) {
			copied.add(path);
		}

		List<ProjectPath> copied() {
			return new ArrayList<>(copied);
		}

		List<ProjectPath> kept() {
			return new ArrayList<>(kept);
		}

		// So that a copy that failed halfway leaves nothing: every file it
		// wrote, and the folder it made. Returns why something stayed, or null.
		Said undo() {
			List<String> left = new ArrayList<>();
			for (ProjectPath path : copied()) {
				ProjectPath place = places.get(path);
				if (files.delete(place) instanceof Refused) {
					left.add(place.toString());
				}
			}
			// The folders it made, the inner first.
			for (int i = made.size() - 1; i >= 0; --i) {
				if (isEmpty(made.get(i))) {
					files.delete(made.get(i));
				}
			}
			made.clear();
			copied.clear();
			StringBuilder sb = new StringBuilder();
			for (String path : left) {
				sb.append(sb.length() > 0 ? ", " : "").append(path);
			}
			return left.isEmpty()
					? null
					: Said.of(Said.Kind.NOT_REMOVED, sb.toString());
		}

		private boolean isEmpty(ProjectPath folder) {
			ProjectStore.Listing listing = files.list(folder);
			return listing instanceof ProjectStore.Entries entries &&
					entries.entries().isEmpty();
		}
	}

	private interface Dress {
		Said of(ProjectPath path);
	}

	// What is written depends on the name it gets.
	private interface Bytes {
		byte[] of(ProjectPath path);
	}

	// The template's text as a file of that name starts (NewVertex); its
	// own bytes where that changes nothing.
	private static byte[] joined(ProjectPath path, ProjectFiles files,
			byte[] template) {
		String text = SourceText.decode(template);
		String joined = NewVertex.or(path, files, text);
		return joined.equals(text)
				? template
				: joined.getBytes(StandardCharsets.UTF_8);
	}

	// A name another writer took meanwhile is passed over.
	private static Created write(ProjectStore files, String stem,
			Bytes bytes, Dress dress) {
		ProjectStore.Listing listing = files.list(null);
		if (!(listing instanceof ProjectStore.Entries entries)) {
			return new Created(null,
					listing instanceof ProjectStore.Unlisted failed
							? Said.of(Said.Kind.LIBRARY_NOT_LISTED_SAYS,
									failed.said())
							: Said.of(Said.Kind.NO_LIBRARY_LISTING));
		}
		List<String> names = new ArrayList<>();
		for (ProjectStore.Entry entry : entries.entries()) {
			names.add(entry.name());
		}
		Naming naming = new Naming(names);
		for (int tries = 0; tries < 16; ++tries) {
			String name = naming.unused(stem, ShaderLanguage.PASS);
			ProjectParseResult<ProjectPath> path = ProjectPath.parse(name);
			if (!path.isSuccess()) {
				return new Created(null,
						Said.of(Said.Kind.NOT_A_FILE_NAME, name));
			}
			ProjectStore.Change change = files.write(path.value(),
					bytes.of(path.value()), null);
			if (change instanceof ProjectStore.Done) {
				return new Created(path.value(), dress.of(path.value()));
			} else if (!exists((ProjectStore.Refused) change)) {
				return new Created(null, Said.of(Said.Kind.NOT_WRITTEN, name,
						((ProjectStore.Refused) change).said()));
			}
			naming.take(name);
		}
		return new Created(null, Said.of(Said.Kind.NO_UNUSED_NAME, stem));
	}

	private static Said dependencies(ProjectStore files,
			LibraryMove.Converted converted) {
		LegacyShaderConverter.Result conversion = converted.conversion();
		for (Map.Entry<ProjectPath, String> file :
				conversion.files().entrySet()) {
			if (!file.getKey().equals(LegacyShaderConverter.SHADER)) {
				Said problem = dependency(files, file.getKey(),
						file.getValue().getBytes(StandardCharsets.UTF_8));
				if (problem != null) {
					return problem;
				}
			}
		}
		for (LegacyShaderConverter.TextureFile texture :
				conversion.textures()) {
			ProjectFiles.Read read = converted.files().read(texture.path());
			if (!(read instanceof ProjectFiles.Content content)) {
				return read instanceof ProjectFiles.Failed failed
						? failed.said()
						: Said.of(Said.Kind.TEXTURE_GONE, texture.name());
			}
			Said problem = dependency(files, texture.path(),
					content.bytes());
			if (problem != null) {
				return problem;
			}
		}
		return null;
	}

	// One that is there with these bytes is used; another stays.
	private static Said dependency(ProjectStore files, ProjectPath path,
			byte[] bytes) {
		ProjectStore.Change change = files.write(path, bytes, null);
		if (!(change instanceof ProjectStore.Refused refused)) {
			return null;
		} else if (!exists(refused)) {
			return Said.of(Said.Kind.NOT_WRITTEN, path.toString(),
					refused.said());
		}
		return holds(files, path, bytes)
				? null
				: Said.of(Said.Kind.OTHER_FILE_READ, path.toString());
	}

	private static boolean holds(ProjectFiles files, ProjectPath path,
			byte[] bytes) {
		return files.read(path) instanceof ProjectFiles.Content content &&
				Arrays.equals(content.bytes(), bytes);
	}

	private static boolean exists(ProjectStore.Refused refused) {
		return refused.refusal() == ProjectStore.Refusal.EXISTS ||
				refused.refusal() == ProjectStore.Refusal.CONFLICT;
	}

	// After they could not be kept; no file is made. Returns what still
	// could not be kept, or null.
	Said dress(ProjectPath path, byte[] builtIn, byte[] picture) {
		Said barrier = enter();
		if (barrier != null) {
			return barrier;
		}
		try {
			return dress(path, template(files()), builtIn, picture);
		} catch (IOException e) {
			return StoreProblem.said(e);
		}
	}

	private record Template(byte[] bytes, float quality,
			Previews.Picture picture) {
	}

	// Null for the built-in one: none is chosen, or the chosen file is gone
	// or no text.
	private Template template(ProjectFiles files) throws IOException {
		LibrarySettings.State settings;
		try {
			settings = settings().read();
		} catch (IOException e) {
			throw new StoreProblem(ProjectStore.Refusal.FAILED,
					Said.of(Said.Kind.SETTINGS_NOT_READ));
		}
		ProjectPath path = settings.template();
		ProjectFiles.Read read = path != null
				? files.read(path, Document.MAX_BYTES)
				: null;
		if (read instanceof ProjectFiles.Failed failed) {
			throw new StoreProblem(ProjectStore.Refusal.FAILED,
					Said.of(Said.Kind.TEMPLATE_NOT_READ, path.toString(),
							failed.said()));
		}
		return read instanceof ProjectFiles.Content content &&
				FileKind.of(content.bytes()) == FileKind.TEXT
				? new Template(content.bytes(), settings.quality(path),
						previews().get(path))
				: null;
	}

	// A copied picture stays a picture of what it was made from; the
	// built-in one is of the built-in text.
	private Said dress(ProjectPath path, Template template,
			byte[] builtIn, byte[] picture) {
		Previews.Picture shown = template != null
				? template.picture
				: picture != null
						? new Previews.Picture(picture,
								ProjectFiles.revision(builtIn))
						: null;
		boolean kept = settings().setQuality(path,
				template != null ? template.quality : 1f);
		boolean drawn = shown == null || previews().put(path,
				shown.revision(), shown.png());
		return kept && drawn ? null : Said.of(kept
				? Said.Kind.PICTURE_OF_LOST : drawn
				? Said.Kind.QUALITY_OF_LOST : Said.Kind.BOTH_LOST,
				path.toString());
	}

	private File state() {
		return new File(appFiles, STATE);
	}
}
