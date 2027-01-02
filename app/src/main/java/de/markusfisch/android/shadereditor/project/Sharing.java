package de.markusfisch.android.shadereditor.project;

import android.os.Process;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.editor.NewSound;

/**
 * What is shared of a project: entry and every file it reads, with the
 * bytes it had when asked, the libraries it uses whole, and nothing else
 * of the folder.
 *
 * @param files   by path, in their order
 * @param missing the paths of those that do not go along: absent,
 *                unreadable or too large, or with a dot name
 * @param naming  where entry reads nothing, the manifests that name it, by
 *                their paths: an archive has them, a text cannot
 */
public record Sharing(ProjectPath entry, Map<String, byte[]> files,
		List<String> missing, Map<String, byte[]> naming) {
	// A mail app may read what it was given only when the mail is sent.
	private static final long KEPT_MILLIS = 24 * 60 * 60 * 1000L;
	// What the name of a ZIP ends with while it is written.
	private static final String MAKING = ".part";
	private static final String PUT_AWAY = "it was put away";
	// The site puts the notices of others beside a licence so, too.
	private static final Pattern TERMS = Pattern.compile("(?i)third-party" +
			"(\\.(md|txt))?|" + LibraryAdding.NOTICE.pattern());

	Sharing(ProjectPath entry, Map<String, byte[]> files,
			List<String> missing) {
		this(entry, files, missing, Map.of());
	}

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
			throw refused(CapturedFiles.said(entry, read.read(entry)));
		}
		Sharing all = collect(files, read, entry, Set.of());
		ProjectStore walk = files.walk();
		if (all.files.size() > 1) {
			origin(walk, entry.getFolder(), all.files);
		}
		long left = ZipProjectFiles.LIMITS.bytes();
		Iterator<Map.Entry<String, byte[]>> each =
				all.files.entrySet().iterator();
		while (each.hasNext()) {
			Map.Entry<String, byte[]> file = each.next();
			byte[] bytes = file.getValue();
			if (bytes == null) {
				ProjectPath path = ProjectPath.of(file.getKey());
				// A file of which only the first bytes were read.
				ProjectFiles.Content song = read.contents().get(path);
				ProjectFiles.Read whole = song != null ? song.all()
						: walk.read(path, left);
				if (song == null && whole instanceof ProjectFiles.Failed failed &&
						ProjectFiles.TOO_LARGE.equals(failed.said())) {
					throw refused(Said.of(Said.Kind.LIBRARIES_TOO_LARGE,
							String.valueOf(
									ZipProjectFiles.LIMITS.bytes() >> 20)));
				} else if (!(whole instanceof ProjectFiles.Content content)) {
					all.missing.add(file.getKey());
					each.remove();
					continue;
				} else {
					bytes = content.bytes();
				}
				left -= song == null ? bytes.length : 0;
			}
			file.setValue(isManifest(file.getKey())
					? sent(bytes) : bytes);
		}
		return all;
	}

	private static IOException refused(Said said) {
		return new StoreProblem(ProjectStore.Refusal.FAILED, said);
	}

	private static IOException refused(Said said, Exception cause) {
		IOException problem = refused(said);
		problem.initCause(cause);
		return problem;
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
	static byte[] sent(byte[] manifest) {
		return SourceText.decode(manifest) == null ? manifest
				: ProjectManifest.sent(new String(manifest,
						StandardCharsets.UTF_8))
				.getBytes(StandardCharsets.UTF_8);
	}

	/**
	 * What a copy of what entry read takes (SPEC 10): those files; of each
	 * library one of them or of built is in and its project's manifest
	 * names, the whole folder, as null: not read yet; the manifest of each
	 * project whose libraries are read, one that makes entry portable where
	 * the project has none.
	 */
	static Sharing collect(ProjectStore files, CapturedFiles read,
			ProjectPath entry, Set<ProjectPath> built) {
		Map<String, byte[]> taken = new TreeMap<>();
		List<String> missing = new ArrayList<>();
		Set<ProjectPath> manifests = new LinkedHashSet<>();
		for (SourceAssembly.Dependency used : read.dependencies()) {
			ProjectPath path = used.path();
			ProjectFiles.Content content = read.contents().get(path);
			if (used.marks()) {
				manifests.add(ProjectManifest.beside(path));
			} else if (content == null || !path.equals(entry) &&
					("/" + path).contains("/.")) {
				missing.add(path.toString());
			} else {
				// A sound or a large OpenEXR file was not read whole.
				taken.put(path.toString(), content.whole() == null
						? content.bytes() : null);
			}
		}
		ProjectStore walk = files.walk();
		Set<String> paths = new LinkedHashSet<>(taken.keySet());
		for (ProjectPath path : built) {
			paths.add(path.toString());
		}
		Set<ProjectPath> whole = libraries(walk, paths, manifests);
		for (ProjectPath folder : whole) {
			add(walk, folder, taken, missing, Integer.MAX_VALUE, null);
		}
		notices(walk, paths, whole, taken);
		// The manifest that is to name entry: the one of its project, and
		// the top's where the top is a project that holds it.
		ProjectPath marker = ProjectManifest.marker(entry, walk.noProject(),
				walk::exists);
		ProjectPath project = marker != null
				? ProjectManifest.beside(marker) : null;
		// Entry is the main shader of what holds it by the manifests that
		// name it, but where that is so by its name.
		Map<String, byte[]> naming = new TreeMap<>();
		String path = entry.toString();
		for (int end = walk.noProject() == null ? 0 : path.indexOf('/');
				end > -1; end = path.indexOf('/', end + 1)) {
			String folder = path.substring(0, end);
			OpenProject.Manifest names = path.substring(end > 0 ? end + 1 : 0)
					.equals(ProjectManifest.MAIN.toString()) ? null
					: OpenProject.manifest(folder, walk);
			if (names == null || !entry.equals(names.entry())) {
				continue;
			}
			ProjectPath manifest = ProjectPath.of((end > 0 ? folder + "/"
					: "") + ProjectManifest.FILE);
			if (taken.size() > 1) {
				manifests.add(manifest);
			} else if (!taken.containsKey(manifest.toString()) &&
					walk.read(manifest) instanceof
							ProjectFiles.Content content) {
				naming.put(manifest.toString(), sent(content.bytes()));
			}
		}
		for (ProjectPath manifest : manifests) {
			String at = manifest.toString();
			// entry as this manifest names it, or null where it names none.
			ProjectPath named = manifest.equals(ProjectManifest.FILE) ? entry
					: manifest.equals(project) ? ProjectPath.of(entry.toString()
					.substring(manifest.getFolder().length() + 1)) : null;
			ProjectFiles.Read own = walk.read(manifest);
			// A main.frag marks the folder. It does so in the copy too
			// where it is there, and where it runs or runs nothing.
			if (own instanceof ProjectFiles.Content content) {
				taken.put(at, named != null ? naming(content.bytes(), named)
						: content.bytes());
				continue;
			} else if (own != null) {
				missing.add(at);
			}
			if (named != null && !named.equals(ProjectManifest.MAIN) ||
					!taken.containsKey(at.replace(
							ProjectManifest.FILE.toString(),
							ProjectManifest.MAIN.toString()))) {
				taken.put(at, named != null
						? ProjectManifest.standIn(ProjectManifest.FILE, named)
						: ProjectManifest.standIn(manifest, entry));
			}
		}
		return new Sharing(entry, taken, missing, naming);
	}

	// The folders in lib/ that hold one of paths and are named by the
	// manifest of their project, which is added to manifests.
	private static Set<ProjectPath> libraries(ProjectStore files,
			Set<String> paths, Set<ProjectPath> manifests) {
		Set<ProjectPath> folders = new LinkedHashSet<>();
		Map<ProjectPath, ProjectManifest> read = new HashMap<>();
		for (String path : paths) {
			for (int lib = -1; (lib = ("/" + path).indexOf("/lib/",
					lib + 1)) > -1; ) {
				int end = path.indexOf('/', lib + 4);
				if (end < 0 || lib == 0 && files.noProject() != null) {
					continue;
				}
				ProjectPath manifest = ProjectPath.of(
						path.substring(0, lib) + ProjectManifest.FILE);
				if (!read.containsKey(manifest)) {
					read.put(manifest, files.read(manifest)
							instanceof ProjectFiles.Content content
							? parse(content.bytes()) : null);
				}
				ProjectManifest own = read.get(manifest);
				if (own != null && own.libraries().containsKey(
						path.substring(lib + 4, end))) {
					manifests.add(manifest);
					folders.add(ProjectPath.of(path.substring(0, end)));
				}
			}
		}
		return folders;
	}

	// A folder in lib/ that no manifest names goes file by file, but the
	// licence and notices of what is taken from it go along.
	private static void notices(ProjectStore files, Set<String> paths,
			Set<ProjectPath> whole, Map<String, byte[]> taken) {
		Set<ProjectPath> folders = new LinkedHashSet<>();
		for (String path : paths) {
			for (int lib = -1; (lib = ("/" + path).indexOf("/lib/",
					lib + 1)) > -1; ) {
				int end = path.indexOf('/', lib + 4);
				// The library's folder, or lib/ for a file directly in it.
				folders.add(ProjectPath.of(path.substring(0,
						end > 0 ? end : lib + 3)));
			}
		}
		folders.removeAll(whole);
		for (ProjectPath folder : folders) {
			if (files.list(folder) instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					String path = folder + "/" + entry.name();
					if (!entry.folder() && LibraryAdding.NOTICE
							.matcher(entry.name()).matches() &&
							!taken.containsKey(path)) {
						taken.put(path, null);
					}
				}
			}
		}
	}

	// Where the shader in folder is a copy of somebody else's, what says so
	// goes along, with the nearest licence and notices.
	private static void origin(ProjectStore files, String folder,
			Map<String, byte[]> taken) {
		Set<String> said = CommunityShaders.origins(files, folder,
				names(files, folder)).keySet();
		take(folder, said, taken);
		// Not the library's own, at its top.
		for (String in = folder; !said.isEmpty() && !in.isEmpty();
				in = ProjectPath.of(in).getFolder()) {
			List<String> terms = new ArrayList<>();
			for (String name : names(files, in)) {
				if (TERMS.matcher(name).matches()) {
					terms.add(name);
				}
			}
			if (!terms.isEmpty()) {
				take(in, terms, taken);
				return;
			}
		}
	}

	private static void take(String folder, Collection<String> names,
			Map<String, byte[]> taken) {
		for (String name : names) {
			String path = folder.isEmpty() ? name : folder + "/" + name;
			if (!taken.containsKey(path)) {
				taken.put(path, null);
			}
		}
	}

	private static List<String> names(ProjectStore files, String folder) {
		List<String> names = new ArrayList<>();
		if (files.list(folder.isEmpty() ? null : ProjectPath.of(folder))
				instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				if (!entry.folder()) {
					names.add(entry.name());
				}
			}
		}
		return names;
	}

	// Null for one that is not valid.
	private static ProjectManifest parse(byte[] manifest) {
		String text = SourceText.decode(manifest);
		return text != null ? ProjectManifest.parse(text).value() : null;
	}

	// Every file below folder that is not hidden; a folder that cannot be
	// listed stands for itself, and fails when it is read.
	// Stops once more than max files are taken; the folder skip is left.
	static void add(ProjectStore files, ProjectPath folder,
			Map<String, byte[]> taken, List<String> missing, int max,
			String skip) {
		if (!(files.list(folder) instanceof ProjectStore.Entries entries)) {
			taken.put(folder.toString(), null);
			return;
		}
		for (ProjectStore.Entry entry : entries.entries()) {
			String path = folder != null ? folder + "/" + entry.name()
					: entry.name();
			if (taken.size() > max) {
				return;
			} else if (ProjectPath.isHidden(entry.name())) {
				continue;
			} else if (!ProjectPath.parse(path).isSuccess()) {
				missing.add(path);
			} else if (entry.folder() && !path.equals(skip)) {
				add(files, ProjectPath.of(path), taken, missing, max, skip);
			} else if (!entry.folder() && !taken.containsKey(path)) {
				taken.put(path, null);
			}
		}
	}

	// A project's manifest with entry as its entry.
	private static byte[] naming(byte[] manifest, ProjectPath entry) {
		ProjectManifest read = parse(manifest);
		if (read == null || read.entry().equals(entry) ||
				isManifest(entry.toString())) {
			return manifest;
		}
		String own = new String(manifest, StandardCharsets.UTF_8);
		ProjectManifest.Edit edit = ProjectManifest.retarget(own,
				read.entry().toString(), entry.toString());
		return (own.substring(0, edit.start()) + edit.text() +
				own.substring(edit.end())).getBytes(StandardCharsets.UTF_8);
	}

	// What leaves, with numbers in it; this one stays as it was read.
	Sharing with(OwnNumbers numbers) {
		Map<String, byte[]> written = new TreeMap<>(files);
		for (Map.Entry<String, byte[]> file : written.entrySet()) {
			file.setValue(numbers.into(ProjectPath.of(file.getKey()),
					file.getValue()));
		}
		return new Sharing(entry, written, missing, naming);
	}

	/** A song that goes along, its file's name and size. */
	public record Song(String name, int bytes) {
	}

	/** The one entry names as its sound, or null. */
	public Song song() {
		byte[] shader = files.get(entry.toString());
		String text = shader != null ? SourceText.decode(shader) : null;
		HostDirective line = text != null ? NewSound.in(text, entry) : null;
		byte[] song = NewSound.isSong(line)
				? files.get(line.paths().get(0).toString()) : null;
		return song == null ? null
				: new Song(line.paths().get(0).getFileName(), song.length);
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
	 * @param project the name of the project's folder, or null
	 * @param library what the files are of, which then says in the archive
	 *                what it was made from, or null for another folder
	 * @param quality of entry where library is null
	 * @throws IOException with why there is none; then nothing is left
	 */
	public File write(File shared, String name, String project,
			Library library, float quality, String app, long time)
			throws IOException {
		return write(null, List.of(), OwnNumbers.NONE, () -> true, shared,
				name, project, library, quality, app, time);
	}

	/**
	 * As write(), with a state of the shader in it, which is given up, with
	 * nothing left, once it is not wanted any more.
	 */
	public File write(File shared, String name, String project,
			LibrarySettings library, float quality, String app, long time,
			SharedState.Outgoing state, ShareList.Wanted wanted)
			throws IOException {
		return write(null, List.of(), OwnNumbers.NONE, wanted, shared, name,
				project, null, library, quality, app, time, state);
	}

	// With the files at the paths of more, hidden ones too, each read from
	// store when it is written, so that memory holds one of them, and with
	// numbers in it.
	File write(ProjectStore store, Collection<String> more,
			OwnNumbers numbers, ShareList.Wanted wanted, File shared,
			String name, String project,
			Library library, float quality, String app, long time)
			throws IOException {
		return write(store, more, numbers, wanted, shared, name, project,
				library, library != null ? library.settings() : null, quality,
				app, time, null);
	}

	private File write(ProjectStore store, Collection<String> more,
			OwnNumbers numbers, ShareList.Wanted wanted, File shared,
			String name, String project, Library of,
			LibrarySettings library, float quality, String app, long time,
			SharedState.Outgoing state) throws IOException {
		sweep(shared, time);
		Map<String, Float> qualities = new TreeMap<>();
		File folder = new File(shared, String.valueOf(time));
		File zip = new File(folder, name + ".zip");
		File making = new File(folder, Process.myPid() + MAKING);
		folder.mkdirs();
		try (OutputStream out = new FileOutputStream(making)) {
			LibraryArchive.Names names = new LibraryArchive.Names();
			List<String> all = new ArrayList<>(files.keySet());
			all.addAll(more);
			for (String manifest : naming.keySet()) {
				if (!more.contains(manifest)) {
					all.add(manifest);
				}
			}
			// In a ZIP every project lies in a folder; the library's top is
			// no project.
			String in = library == null && (all.contains(
					ProjectManifest.MAIN.toString()) || all.contains(
					ProjectManifest.FILE.toString()))
					? (project != null ? Naming.stem(project, name) : name) + "/"
					: "";
			Map<String, byte[]> zipped = new TreeMap<>();
			for (String file : all) {
				if (file.endsWith("/")) {
					names.folder(file);
					zipped.put(in + file, null);
					continue;
				}
				ProjectPath path = names.file(file);
				if (path == null) {
					if (files.containsKey(file)) {
						throw new LibraryArchive.Refused(
								Said.of(Said.Kind.IS_HIDDEN, file));
					}
					zipped.put(in + file, null);
					continue;
				}
				float kept = library != null ? library.quality(path)
						: path.equals(entry) ? quality : 1f;
				if (kept != 1f) {
					qualities.put(in + file, kept);
				}
				zipped.put(in + file, files.containsKey(file)
						? files.get(file) : naming.get(file));
			}
			Map<String, KeptStore.Value> pictures =
					state != null ? add(state, in, zipped) : Map.of();
			List<String> paths = new ArrayList<>(zipped.keySet());
			// Last, as it tells what the others held. One that was in the
			// folder is of another ZIP.
			String top = of != null ? ZipOrigin.common(paths.get(0),
					paths.get(paths.size() - 1)) : "";
			String from = top + ZipOrigin.FILE;
			Map<String, String> held = new TreeMap<>();
			if (!top.isEmpty()) {
				paths.remove(from);
				paths.add(from);
			}
			LibraryExport.zip(paths,
					new LibraryArchive.Facts(null, qualities), app, time,
					more.isEmpty() ? LibraryArchive.Limits.DEFAULT.bytes()
							: ShareList.MOST_BYTES,
					new LibraryExport.Source() {
						@Override
						public long modified(String path) {
							return time;
						}

						@Override
						public InputStream open(String path)
								throws LibraryArchive.Refused {
							if (!wanted.still()) {
								throw new LibraryArchive.Refused(
										Said.reason(PUT_AWAY));
							}
							byte[] bytes = pictures.containsKey(path)
									? picture(state, pictures.get(path))
									: !top.isEmpty() && path.equals(from)
									? origin(of, top, zip.getName(), held)
									: zipped.get(path);
							if (bytes == null) {
								bytes = read(store, numbers,
										path.substring(in.length()));
							}
							if (!top.isEmpty() && !("/" + path).contains("/.")) {
								held.put(path.substring(top.length()),
										ProjectFiles.revision(bytes));
							}
							return new ByteArrayInputStream(bytes) {
								@Override
								public int read(byte[] buffer, int at, int most) {
									return wanted.still()
											? super.read(buffer, at, most) : -1;
								}
							};
						}
					}, out);
			if (!wanted.still()) {
				throw new LibraryArchive.Refused(Said.reason(PUT_AWAY));
			} else if (!making.renameTo(zip)) {
				throw new IOException();
			}
			return zip;
		} catch (LibraryArchive.Refused e) {
			throw refused(e.said(), e);
		} catch (IOException e) {
			throw refused(e.getMessage() != null
					? Said.of(Said.Kind.FILE_NOT_WRITTEN_SAYS, Said.words(e))
					: Said.of(Said.Kind.FILE_NOT_WRITTEN), e);
		} finally {
			// Whatever ended the writing.
			if (!zip.isFile()) {
				remove(folder);
			}
		}
	}

	// What the archive zip of the folder top says it was made from.
	private static byte[] origin(Library library, String top, String zip,
			Map<String, String> held) {
		List<String> ids;
		try {
			ProjectPath folder = ProjectPath.of(top.substring(0,
					top.length() - 1));
			Map<String, byte[]> there = new TreeMap<>();
			add(library.files().walk(), folder, there, new ArrayList<>(),
					Integer.MAX_VALUE, null);
			boolean part = false;
			for (String path : there.keySet()) {
				part |= !held.containsKey(path.substring(top.length()));
			}
			ids = ZipRecord.ids(library.store().folder(), folder, zip, held,
					part);
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			// It goes out all the same: an answer is asked about more.
			ids = ZipOrigin.next(List.of());
			ids.add(ZipOrigin.PART);
		}
		return ZipOrigin.text(ids, held);
	}

	// The parts of state into zipped, its names with the paths of the ZIP;
	// returns the entries whose bytes are read when they are written.
	private Map<String, KeptStore.Value> add(SharedState.Outgoing state,
			String in, Map<String, byte[]> zipped) throws IOException {
		Map<String, KeptStore.Value> values = new LinkedHashMap<>();
		Map<String, KeptStore.Value> pictures = new HashMap<>();
		for (Map.Entry<String, KeptStore.Value> value :
				state.values().entrySet()) {
			String key = value.getKey();
			// A pass that does not go along takes nothing along.
			if (files.containsKey(key.substring(0, key.indexOf('\n')))) {
				values.put(KeptStore.renamed(key,
						file -> ProjectPath.of(in + file)), value.getValue());
				List<KeptStore.Value> pieces = new ArrayList<>();
				pieces.add(value.getValue());
				KeptWorld world = KeptWorld.isWorld(key)
						? KeptWorld.parse(state.pinned().bytes(value.getValue()))
						: null;
				if (world != null) {
					pieces.addAll(world.pages().values());
				}
				for (KeptStore.Value piece : pieces) {
					String at = SharedState.FOLDER + piece.content();
					pictures.put(at, piece);
					zipped.put(at, null);
				}
			}
		}
		if (values.isEmpty()) {
			throw new StoreProblem(ProjectStore.Refusal.FAILED,
					Said.of(Said.Kind.NO_STATE_TO_SEND));
		}
		zipped.put(SharedState.ENTRY, (in + entry)
				.getBytes(StandardCharsets.UTF_8));
		zipped.put(SharedState.LIST, KeptStore.serialize(values));
		String name = SharedState.called(state.name());
		if (name != null) {
			zipped.put(SharedState.NAME,
					name.getBytes(StandardCharsets.UTF_8));
		}
		if (state.shot() != null) {
			zipped.put(SharedState.SHOT, state.shot());
		}
		return pictures;
	}

	private static byte[] picture(SharedState.Outgoing state,
			KeptStore.Value value) throws LibraryArchive.Refused {
		byte[] bytes = null;
		try {
			bytes = state.pinned().bytes(value);
		} catch (IOException e) {
			// As one that is gone.
		}
		if (bytes == null) {
			throw new LibraryArchive.Refused(
					Said.of(Said.Kind.FILE_NOT_WRITTEN));
		}
		return bytes;
	}

	private static byte[] read(ProjectStore store, OwnNumbers numbers,
			String path) throws LibraryArchive.Refused {
		ProjectPath file = ProjectPath.of(path);
		ProjectFiles.Read read = store.read(file, ShareList.MOST_BYTES);
		if (read instanceof ProjectFiles.Content content) {
			return isManifest(path) ? sent(content.bytes())
					: numbers.into(file, content.bytes());
		}
		throw new LibraryArchive.Refused(CapturedFiles.said(file, read));
	}

	/** Where a file called name goes that is shared at time. */
	public static File file(File shared, String name, long time) {
		return new File(new File(shared, String.valueOf(time)), name);
	}

	public interface Content {
		void write(OutputStream out) throws IOException;
	}

	/** Write the file at {@link #file}. */
	public static void write(File file, Content content, long time)
			throws IOException {
		sweep(file.getParentFile().getParentFile(), time);
		file.getParentFile().mkdirs();
		File making = new File(file.getParentFile(), Process.myPid() + MAKING);
		try (OutputStream out = new FileOutputStream(making)) {
			content.write(out);
		} catch (IOException | OutOfMemoryError e) {
			discard(file);
			throw e;
		}
		if (!making.renameTo(file)) {
			discard(file);
			throw new IOException(file.getName());
		}
	}

	/**
	 * Remove what is older than a day, and at once what a process that ended
	 * left half made.
	 */
	public static void sweep(File shared, long time) {
		for (File old : list(shared)) {
			if (time - old.lastModified() > KEPT_MILLIS || leftHalf(old)) {
				remove(old);
			}
		}
	}

	// Whether it holds a ZIP in the making that nobody writes any more.
	private static boolean leftHalf(File folder) {
		for (File file : list(folder)) {
			String name = file.getName();
			if (name.endsWith(MAKING) &&
					!name.equals(Process.myPid() + MAKING)) {
				return true;
			}
		}
		return false;
	}

	/** Remove what {@link #write} returned; nobody gets it. */
	public static void discard(File zip) {
		remove(zip.getParentFile());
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
