package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * What the live wallpaper shows when it was set from a file: a copy of
 * the files the shader was made of, in the app's own storage, so that it
 * does not depend on where they came from or what became of them. One
 * snapshot is installed at a time. The one before stays until the next
 * install after that, so that a reader just told of it still finds its
 * files; a reader that finds them gone reads {@link #current} again. Use
 * it off the main thread.
 */
public final class WallpaperSnapshots {
	/** Puts what a snapshot starts from where the wallpaper reads it. */
	interface Start {
		void keep(KeptStore store, ProjectPath entry) throws java.io.IOException;
	}

	private static final String KEPT = ".kept";
	// The texts that values were turned in over the wallpaper, as they were
	// when it was set; see turn.
	private static final String SET = ".set";

	// origin: the file of the library it was taken of, or null when taken
	// elsewhere. speed: of the clock, the one thing chosen that no file holds.
	// setAs: the folder's name of the copy that was set as the wallpaper, which
	// this is or was turned from: with the same, only values differ.
	// project: the id of the folder it was taken of where origin is null and
	// that is known, as of an example, else null.
	public record Snapshot(File folder, ProjectPath entry, float quality,
			ProjectPath origin, String source, int frameRateLimit,
			float speed, String setAs, String project) {
		public ProjectFiles files() {
			return new DirectoryProjectFiles(folder);
		}

		/**
		 * What the shader keeps, beside the files and none of them: the state
		 * that ran when it was set, and from then on the wallpaper's own.
		 */
		public KeptStore kept() {
			return store(folder, KeptStore.FREE);
		}

		// The file at path as it was when the wallpaper was set.
		private ProjectFiles.Read asSet(ProjectPath path) {
			return set(folder).read(path) instanceof
					ProjectFiles.Content content
					? content
					: files().read(path);
		}
	}

	private static final String CURRENT = "current";
	// What current was before the install that replaced it; see reject.
	private static final String PREVIOUS = "previous";
	// How long a shader ran here, in a place of its file, also once another
	// is installed; that of a copy of no file is in root, for that one only.
	private static final String RUNTIME = "runtime";
	// install and reject run on different threads and read-then-replace
	// current.
	private static final Object PUBLISHING = new Object();

	private final File root;
	private final KeptStore.Full full;

	public WallpaperSnapshots(File root) {
		this(root, KeptStore.FREE);
	}

	WallpaperSnapshots(File root, KeptStore.Full full) {
		this.root = root;
		this.full = full;
	}

	public static WallpaperSnapshots of(File filesDir) {
		return new WallpaperSnapshots(new File(filesDir, "wallpaper"));
	}

	// What the screensaver shows where it is not the wallpaper's.
	public static WallpaperSnapshots screensaver(File filesDir) {
		return new WallpaperSnapshots(new File(filesDir, "screensaver"));
	}

	// What the wallpaper shows on the lock screen where it is not the same.
	public static WallpaperSnapshots lockScreen(File filesDir) {
		return new WallpaperSnapshots(new File(filesDir, "lockscreen"));
	}

	public Snapshot current() {
		String[] lines = linesOrNone(new File(root, CURRENT));
		if (lines.length < 9) {
			return null;
		}
		File folder = new File(root, lines[0]);
		ProjectParseResult<ProjectPath> entry = ProjectPath.parse(lines[2]);
		ProjectParseResult<ProjectPath> origin = lines[3].isEmpty()
				? null
				: ProjectPath.parse(lines[3]);
		float quality;
		try {
			quality = Float.parseFloat(lines[1]);
		} catch (NumberFormatException e) {
			return null;
		}
		return folder.isDirectory() && entry.isSuccess()
				? new Snapshot(folder, entry.value(), quality,
						origin != null && origin.isSuccess()
								? origin.value()
								: null,
						lines[4].isEmpty() ? null : lines[4],
						limit(lines[5]), speed(lines[6]), lines[7],
						lines[8].isEmpty() ? null : lines[8])
				: null;
	}

	/** What runtime of a copy of goes on from; 0 where none was saved. */
	public long runtimeNanos(Snapshot of) {
		return of.origin() != null
				? runtime(runtimes(root).place(of.origin()), "")
				: runtime(root, copy(of));
	}

	/**
	 * Keeps how long of ran, for the file it is of now: of may be older than
	 * a rename. Where two engines show it, the one that ran longer counts.
	 * counts: what to add to how it ran, see Ran, or null.
	 */
	public void saveRuntime(Snapshot of, long nanos, long[] counts) {
		synchronized (PUBLISHING) {
			for (String name : new String[]{CURRENT, PREVIOUS}) {
				String[] lines = linesOrNone(new File(root, name));
				if (lines.length < 8 || !lines[7].equals(of.setAs())) {
					continue;
				}
				ProjectPath origin = origin(lines);
				File place = origin != null ? runtimes(root).make(origin) : root;
				String copy = origin != null ? "" : copy(of);
				if (place != null && nanos > runtime(place, copy)) {
					StateFile.replace(new File(place, RUNTIME), (nanos + "\n" +
							copy).getBytes(StandardCharsets.UTF_8));
				}
				if (place != null && counts != null &&
						counts[Ran.PICTURES] > 0) {
					Ran.add(place, copy(of), of.source() != null
							? of.source() : of.entry().toString(), counts);
				}
				return;
			}
		}
	}

	/** Pictures a second the copy of reached while it moved, 0 for unknown. */
	public float perSecond(Snapshot of) {
		Ran ran = Ran.read(of.origin() != null
				? runtimes(root).place(of.origin()) : root, null, copy(of));
		return ran != null ? Math.max(0, ran.perSecond()) : 0;
	}

	/**
	 * How the last eight of this screen ran, the newest first; a file whose
	 * copy was set anew only as that one ran.
	 */
	public List<Ran> ran() {
		Snapshot now = current();
		List<Ran> all = new ArrayList<>();
		all.add(Ran.read(root, null, null));
		for (File place : runtimes(root).all()) {
			ProjectPath shader = ShaderPlaces.shader(place);
			all.add(Ran.read(place, shader, now != null && shader != null &&
					shader.equals(now.origin()) ? copy(now) : null));
		}
		all.removeAll(Collections.singleton(null));
		Collections.sort(all, (a, b) -> Long.compare(b.at(), a.at()));
		return all.subList(0, Math.min(8, all.size()));
	}

	private static long runtime(File place, String copy) {
		String[] lines = linesOrNone(new File(place, RUNTIME));
		try {
			return lines.length == 2 && lines[1].equals(copy)
					? Math.max(0, Long.parseLong(lines[0])) : 0;
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private static ShaderPlaces runtimes(File root) {
		return new ShaderPlaces(new File(root, "runtimes"), null);
	}

	// Told apart from the screensaver's, which are numbered too.
	private static String copy(Snapshot of) {
		return of.folder().getParentFile().getName() + "/" + of.setAs();
	}

	static String[] linesOrNone(File file) {
		byte[] bytes = readOrNull(file);
		return bytes != null
				? new String(bytes, StandardCharsets.UTF_8).split("\n", -1)
				: new String[0];
	}

	// 1 for no number.
	private static float speed(String line) {
		try {
			return Float.parseFloat(line);
		} catch (NumberFormatException e) {
			return 1f;
		}
	}

	/**
	 * What saving paths means for the installed snapshot: reads, it was
	 * taken of a file of the library and is made of one of them, the file
	 * or a file it reads (they are in the snapshot's folder under the same
	 * names); ofRunning, that file is running, so that what is made of
	 * running is what the wallpaper shows. Off the main thread.
	 */
	public record Touched(boolean reads, boolean ofRunning) {
	}

	public Touched touched(java.util.Collection<ProjectPath> paths,
			ProjectPath running) {
		Snapshot installed = current();
		if (installed == null || installed.origin() == null) {
			return new Touched(false, false);
		}
		for (ProjectPath path : paths) {
			if (path.equals(installed.origin()) ||
					new File(installed.folder(), path.toString()).isFile()) {
				return new Touched(true,
						installed.origin().equals(running));
			}
		}
		return new Touched(false, false);
	}

	/**
	 * As {@link #touched}, for what preparation read of paths, which need
	 * not be stored yet: reads, one of them is not what an install of it
	 * now would write, with the numbers chosen for running. What was turned
	 * over the wallpaper since is no difference, nor is what it shows
	 * already. of: the id of the folder of paths, null for the library. On
	 * the queue the projects work on.
	 */
	public Touched differs(Preparation preparation,
			java.util.Set<ProjectPath> paths, ProjectPath running,
			OwnNumbers.Source numbers, String of) {
		Snapshot installed = current();
		// The file it was taken of: the library's by its origin, of another
		// folder the one that was copied.
		ProjectPath origin = installed == null ? null
				: of == null ? installed.origin()
				: of.equals(installed.project()) &&
						running.equals(installed.entry()) ? running : null;
		if (origin == null) {
			return new Touched(false, false);
		}
		OwnNumbers chosen = numbers.of(
				preparation.reading(preparation.files()), running);
		for (ProjectPath path : paths) {
			ProjectFiles.Content now = preparation.files().get(path);
			// Renamed since, the file has its old name in the snapshot.
			ProjectPath at = path.equals(origin)
					? installed.entry()
					: path;
			String text = now != null
					? SourceText.decode(chosen.into(path, now.bytes()))
					: null;
			if (text != null && isOther(text, installed.asSet(at)) &&
					isOther(text, installed.files().read(at))) {
				return new Touched(true, origin.equals(running));
			}
		}
		return new Touched(false, false);
	}

	private static boolean isOther(String text, ProjectFiles.Read file) {
		return file instanceof ProjectFiles.Content content &&
				!text.equals(SourceText.decode(content.bytes()));
	}

	/**
	 * Follows the renames and deletions of the library's files like its
	 * settings: the origin of the installed snapshot is the file's path now,
	 * or none when the file was deleted, also of the one before, which may be
	 * installed again. Nothing else in the manifest
	 * changes, so the wallpaper is not loaded again. The runtimes follow too.
	 */
	static PictureStore.Follower follower(File root) {
		return new PictureStore.Follower() {
			@Override
			public boolean follow(Journal.Move move) {
				synchronized (PUBLISHING) {
					return follow(new File(root, CURRENT), move) &&
							follow(new File(root, PREVIOUS), move) &&
							runtimes(root).follow(move);
				}
			}

			private boolean follow(File manifest, Journal.Move move) {
				String[] lines;
				try {
					lines = lines(manifest);
				} catch (java.io.IOException e) {
					// It is there and cannot be read: not followed.
					return false;
				}
				ProjectPath origin = origin(lines);
				return lines == null || origin == null
						|| !move.touches(origin)
						|| write(manifest, lines, move.moved(origin));
			}
		};
	}

	// The manifest's lines, or null when there is none; throws when it is
	// there and cannot be read.
	private static String[] lines(File manifest) throws java.io.IOException {
		byte[] bytes = StateFile.read(manifest);
		return bytes == null ? null
				: new String(bytes, StandardCharsets.UTF_8).split("\n", -1);
	}

	private static ProjectPath origin(String[] lines) {
		ProjectParseResult<ProjectPath> origin = lines != null
				&& lines.length > 3 && !lines[3].isEmpty()
				? ProjectPath.parse(lines[3])
				: null;
		return origin != null && origin.isSuccess() ? origin.value() : null;
	}

	private static boolean write(File manifest, String[] lines,
			ProjectPath origin) {
		lines[3] = origin != null ? origin.toString() : "";
		return StateFile.replace(manifest,
				String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
	}

	// 0 for none or no number.
	private static int limit(String line) {
		try {
			return Math.max(0, Integer.parseInt(line));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	/**
	 * The files the shader of a build is made of, as that build read them.
	 * A build with errors is refused, so that the wallpaper never shows an
	 * older picture than the one asked for. The snapshot before stays
	 * installed until this one is whole, and its files stay until the
	 * install after this one. Returns why it was not installed, or null.
	 * origin: the file of the library this is, or null. source: the name of
	 * the folder it was taken from, to say where it is from, or null.
	 * frameRateLimit: as fast as the screen for 0. numbers: what was chosen
	 * for its controls, which the snapshot has from then on as its own.
	 */
	Said install(Preparation preparation, ProjectPath entry,
			float quality, int frameRateLimit, ProjectPath origin,
			String source, OwnNumbers numbers) {
		return install(preparation, entry, quality, frameRateLimit, origin,
				source, numbers, null);
	}

	// start: null where the shader keeps nothing.
	Said install(Preparation preparation, ProjectPath entry,
			float quality, int frameRateLimit, ProjectPath origin,
			String source, OwnNumbers numbers, Start start) {
		return install(preparation, entry, quality, frameRateLimit, origin,
				source, numbers, start, (String) null);
	}

	// project: see Snapshot.
	Said install(Preparation preparation, ProjectPath entry,
			float quality, int frameRateLimit, ProjectPath origin,
			String source, OwnNumbers numbers, Start start,
			String project) {
		return install(preparation, entry, quality, frameRateLimit, origin,
				source, numbers, start, project, null);
	}

	/**
	 * Installs of, which is installed, once more with values for its
	 * controls, by what each has in it now where values has none. All else
	 * of it stays. Returns why it was not, or null; so it is not where
	 * another was installed since.
	 */
	Said turn(Snapshot of, Map<Control.Key, double[]> values,
			Builtins builtins) {
		Snapshot now = current();
		if (now == null || !now.folder().equals(of.folder())) {
			return Said.of(Said.Kind.SNAPSHOT_NOT_PUBLISHED);
		}
		Preparation preparation = Preparation.prepare(now.files(),
				now.entry(), ProjectLimits.DEFAULT, builtins);
		KeptStore from = now.kept();
		return install(preparation, now.entry(), now.quality(),
				now.frameRateLimit(), now.origin(), now.source(),
				OwnNumbers.turned(preparation, values, now.speed()),
				(to, entry) -> from.copyRunning(from.open(entry), to,
						to.open(entry), file -> file, true), now.project(),
				now);
	}

	// turned: the one this is of with other values, or null.
	private Said install(Preparation preparation, ProjectPath entry,
			float quality, int frameRateLimit, ProjectPath origin,
			String source, OwnNumbers numbers, Start start, String project,
			Snapshot turned) {
		if (preparation == null || preparation.plan() == null) {
			return Said.of(Said.Kind.SNAPSHOT_HAS_ERRORS);
		}
		// What runs while a number is tuned is not what the files say.
		if (preparation.temporary()) {
			return Said.of(Said.Kind.SNAPSHOT_TUNING);
		}
		Snapshot before = current();
		int number = 1;
		String[] names = root.list();
		for (String name : names != null ? names : new String[0]) {
			try {
				// Past what a process that was ended left of one, too.
				number = Math.max(number, Integer.parseInt(
						name.replace(KEPT, "").replace(SET, "")) + 1);
			} catch (NumberFormatException e) {
				// Not a snapshot.
			}
		}
		File folder = new File(root, String.valueOf(number));
		if (!folder.mkdirs()) {
			return Said.of(Said.Kind.SNAPSHOT_NOT_MADE);
		}
		ProjectStore files = new DirectoryProjectFiles(folder);
		Map<ProjectPath, ProjectFiles.Content> read = preparation.files();
		for (SourceAssembly.Dependency used : preparation.uses()) {
			ProjectFiles.Content content = read.get(used.path());
			if (content != null && content.whole() != null) {
				ProjectFiles.Read all = content.all();
				if (!(all instanceof ProjectFiles.Content whole)) {
					discard(folder);
					return FileKind.picture(content.bytes()) != null
							? FileKind.unread(used.path(), all)
							: FileKind.unreadSound(used.path(), all);
				}
				content = whole;
			}
			ProjectPath path = used.marks()
					? ProjectManifest.beside(used.path()) : used.path();
			byte[] bytes = used.marks() ? ProjectManifest.standIn(path, entry)
					: content != null ? numbers.into(path, content.bytes())
					: null;
			Said refused = bytes != null ? copy(files, path, bytes) : null;
			if (refused == null && turned != null && !used.marks() &&
					content != null) {
				byte[] asSet = set(turned.folder()).read(path) instanceof
						ProjectFiles.Content was ? was.bytes()
						: numbers.touches(path) ? content.bytes()
						: null;
				if (asSet != null) {
					new File(folder.getPath() + SET).mkdir();
					refused = copy(set(folder), path, asSet);
				}
			}
			if (refused != null) {
				discard(folder);
				return refused;
			}
		}
		if (start != null) {
			try {
				start.keep(store(folder, full), entry);
			} catch (java.io.IOException e) {
				discard(folder);
				return StoreProblem.said(e);
			}
		}
		// Published in one rename; whoever reads sees the old one or the new one
		// whole.
		synchronized (PUBLISHING) {
			File previous = new File(root, PREVIOUS);
			byte[] was = before != null
					? readOrNull(new File(root, CURRENT))
					: null;
			if (was != null) {
				StateFile.replace(previous, was);
			} else {
				previous.delete();
			}
			if (!StateFile.replace(new File(root, CURRENT),
					(folder.getName() + "\n" + quality + "\n" + entry + "\n" +
							(origin != null ? origin : "") + "\n" +
							(source != null ? source.replace('\n', ' ') : "") +
							"\n" + Math.max(0, frameRateLimit) + "\n" +
							numbers.speed() + "\n" + (turned != null
							? turned.setAs() : folder.getName()) + "\n" +
							(project != null ? project : "") + "\n").getBytes(
							StandardCharsets.UTF_8))) {
				discard(folder);
				return Said.of(Said.Kind.SNAPSHOT_NOT_PUBLISHED);
			}
		}
		// The one installed until now stays for who is reading it; those before
		// it go.
		for (String name : names != null ? names : new String[0]) {
			if (name.matches("[0-9]+(\\.kept|\\.set)?") &&
					(before == null || !before.folder().getName().equals(
							name.replace(KEPT, "").replace(SET, "")))) {
				delete(new File(root, name));
			}
		}
		return null;
	}

	/**
	 * The service could not draw failed, which only the GPU's compiler
	 * can tell: the snapshot installed before it is installed again, so
	 * that the home screen is never left without a picture that worked
	 * (a process that ends starts with whatever is installed). Returns
	 * whether it was; false when failed is not the installed one any more
	 * or there is no earlier one whose files are still there.
	 */
	public boolean reject(Snapshot failed) {
		synchronized (PUBLISHING) {
			Snapshot now = current();
			File previous = new File(root, PREVIOUS);
			byte[] bytes = readOrNull(previous);
			if (now == null || bytes == null ||
					!now.folder().equals(failed.folder())) {
				return false;
			}
			File folder = new File(root, new String(bytes,
					StandardCharsets.UTF_8).split("\n", -1)[0]);
			if (!folder.isDirectory() ||
					!StateFile.replace(new File(root, CURRENT), bytes)) {
				return false;
			}
			previous.delete();
			return true;
		}
	}

	/**
	 * Where the one installed last was refused and nothing is installed
	 * since, install the one before it again if that is was, the name of its
	 * folder. Returns whether it is.
	 */
	boolean putBack(String was) {
		synchronized (PUBLISHING) {
			File previous = new File(root, PREVIOUS);
			byte[] bytes = readOrNull(previous);
			if (new File(root, CURRENT).exists() || bytes == null ||
					!new File(root, was).isDirectory() ||
					!new String(bytes, StandardCharsets.UTF_8).split("\n",
							-1)[0].equals(was) ||
					!StateFile.replace(new File(root, CURRENT), bytes)) {
				return false;
			}
			previous.delete();
			return true;
		}
	}

	// The wallpaper shows the database shader again. The files of the one
	// installed stay for who reads them, until the next install. Returns why
	// it is still installed, or null.
	public Said uninstall() {
		synchronized (PUBLISHING) {
			Said why = remove();
			if (why == null) {
				// Nobody is to bring back what the user took off.
				new File(root, PREVIOUS).delete();
			}
			return why;
		}
	}

	private Said remove() {
		File current = new File(root, CURRENT);
		return !current.exists() || current.delete()
				? null
				: Said.of(Said.Kind.SNAPSHOT_NOT_REMOVED);
	}

	/**
	 * As uninstall(), of failed only, which the GPU refused: false where
	 * another is installed. The one before can be {@link #putBack put back}.
	 */
	public boolean uninstall(Snapshot failed) {
		synchronized (PUBLISHING) {
			Snapshot now = current();
			return now != null && now.folder().equals(failed.folder()) &&
					remove() == null;
		}
	}

	private static KeptStore store(File folder, KeptStore.Full full) {
		PictureStore store = Previews.store(new File(folder.getPath() + KEPT));
		return new KeptStore(store.folder(), store, full);
	}

	private static ProjectStore set(File folder) {
		return new DirectoryProjectFiles(new File(folder.getPath() + SET));
	}

	// Null, or why it was not written; one that is there already was.
	private static Said copy(ProjectStore to, ProjectPath path,
			byte[] bytes) {
		return to.write(path, bytes, null)
				instanceof ProjectStore.Refused refused &&
				refused.refusal() != ProjectStore.Refusal.CONFLICT
				? Said.of(Said.Kind.SNAPSHOT_NOT_COPIED, path.toString(),
						refused.said())
				: null;
	}

	// What was made for a snapshot that is not installed.
	private static void discard(File folder) {
		delete(folder);
		delete(new File(folder.getPath() + KEPT));
		delete(new File(folder.getPath() + SET));
	}

	private static byte[] readOrNull(File file) {
		try {
			return StateFile.read(file);
		} catch (java.io.IOException e) {
			return null;
		}
	}

	// A copy the app made; never a file of the user.
	private static void delete(File file) {
		File[] children = file.listFiles();
		for (File child : children != null ? children : new File[0]) {
			delete(child);
		}
		file.delete();
	}
}
