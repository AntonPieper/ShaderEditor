package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.content.UriPermission;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Handler;
import android.text.format.DateFormat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Contents;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.FolderListing;
import de.markusfisch.android.shadereditor.navigation.Holdings;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Latest;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.NameOrder;
import de.markusfisch.android.shadereditor.navigation.PathText;
import de.markusfisch.android.shadereditor.navigation.Reading;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Rereads;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.navigation.WordLine;
import de.markusfisch.android.shadereditor.navigation.Source;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.SafProjectFiles;
import de.markusfisch.android.shadereditor.project.SafProjects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.Shot;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * The levels of one folder or file opened before. Its project opens
 * when a level is first listed, and each folder is read off the main
 * thread when it is entered; looking starts nothing else. A folder that
 * cannot be listed because its files are gone or its grant is lost is
 * lost and has to be chosen again. Call it on the main thread.
 */
final class FolderSource {
	// Whether what was opened can still be read, whether it is a single
	// file, and where it is, for choosing it again.
	private record Access(boolean granted, boolean file, Uri uri) {
	}

	/** Opens a file of it in the editor. */
	interface Opener {
		/**
		 * Return whether the file is being opened, so that the drawer
		 * closes.
		 *
		 * @param single whether what was opened is a single file
		 */
		boolean open(@NonNull ProjectPath path, boolean single);

		/** Show the image of row, in the folder of level, in its sheet. */
		void image(@NonNull Level level, @NonNull Row row);
	}

	/**
	 * What a list shows of the files of a folder besides their names
	 * and when each was changed: the pictures of its shaders that ran,
	 * and in the library the files the wallpaper shows. Read off the
	 * main thread.
	 */
	interface Looks {
		/** Say which picture is kept of the file at path, or null. */
		@Nullable
		Shot picture(@NonNull ProjectPath path);

		/** To ask for the pictures of many files, off the main thread. */
		@NonNull
		default Looks listed() {
			return this;
		}

		/** Return the files the wallpaper shows, or null. */
		@Nullable
		Shown wallpaper();
	}

	/**
	 * What a folder's source adds to its listings that is no file of
	 * it, as the library's root lists the shaders not moved.
	 */
	interface Decoration {
		/** The rows of other folders before those of its root. */
		@NonNull
		default List<Row> mounts() {
			return List.of();
		}

		/** And after them. */
		@NonNull
		default List<Row> places() {
			return List.of();
		}

		@NonNull
		Listing decorate(@NonNull Level level, @NonNull Listing listing);
	}

	// Where a tapped file's first bytes are read: never on the queue
	// projects save on, nor behind the listings or the images. A test holds
	// them back.
	static Executor LOOKS = Executors.newCachedThreadPool(
			job -> {
				Thread thread = new Thread(job, "looks");
				thread.setDaemon(true);
				return thread;
			});
	private final Context context;
	private final ProjectHolds holds;
	@Nullable
	private final Opener opener;
	private final Executor listings;
	private final Handler handler;
	private final String key;
	private final StorageRoot folders;
	private final Runnable changed;
	// What its listings say, in the user's language.
	private final FolderListing.Words words;
	@NonNull
	private Looks looks;
	@Nullable
	private Decoration decoration;
	// The pictures of the files read, by path, and the wallpaper's files.
	private final Map<String, Shot> pictures = new HashMap<>();
	private Shown wallpaper;
	// What the manifests of the folders say, by the folder's path.
	private final Map<String, OpenProject.Manifest> manifests =
			new HashMap<>();
	// How far each folder is read, by its path; the root is "".
	private final Map<String, Reading> readings = new HashMap<>();
	// Whether nothing of it can be changed, as the examples', once its
	// root was read.
	private boolean readOnly;
	// Where the libraries in a lib/ were copied from, by their folder.
	private final Map<String, Listing.Intro> origins = new HashMap<>();
	// How each folder's README orders it and what it says first, by the
	// folder's path, with the files it was read from and when each was
	// changed. Null for a folder read without one.
	private record Ordered(List<OpenProject.Item> files,
			Listing.Intro intro, List<Readme.Linked> linked,
			String key) {
	}

	// Reads what its folders hold, or null where that is not shown.
	@Nullable
	private final ContentsReader contents;
	private final Holdings holdings;
	// Whether the level of all shaders is shown, whose pictures are read.
	private boolean viewingAll;
	// Whether the root is the level shown.
	private boolean atRoot;
	// Whether files may have come, gone or changed since contents read.
	private final Rereads rereads = new Rereads();

	private final Map<String, Ordered> readmes = new HashMap<>();
	// The paths of the folders that can be changed.
	private final Set<String> writable = new HashSet<>();
	// And of those whose files can be moved.
	private final Set<String> movable = new HashSet<>();
	private String name;
	private String location;
	private OpenProject project;
	private Said problem;
	private boolean opening;
	private boolean closed;
	// Counts the taps, on its rows and elsewhere: a file read for one before
	// the last does not open.
	private int taps;
	// Whether it lists the examples, assets of the app: nothing of them
	// changes, so what was read of them stands, and reading them is not
	// something to stop.
	private final boolean examples;
	private boolean file;
	private Uri uri;

	/**
	 * @param folders where it is listed, if it was opened from elsewhere,
	 *                and told when it is lost
	 * @param opener  opens its files in the editor, or null where none is
	 *                opened, as no default shader is offered then
	 * @param looks   what its rows show besides names
	 * @param contents reads what its folders hold, or null where they do
	 *                not say it
	 * @param changed called when what a level lists changed
	 */
	FolderSource(@NonNull Context context, @NonNull ProjectHolds holds,
			@NonNull Executor listings, @NonNull Handler handler,
			@NonNull String key, @NonNull StorageRoot folders,
			@Nullable Opener opener, @NonNull Looks looks,
			@Nullable ContentsReader contents, @NonNull Runnable changed) {
		this.contents = contents;
		holdings = contents != null ? contents.holdings() : new Holdings();
		this.looks = looks;
		this.context = context;
		this.holds = holds;
		this.opener = opener;
		this.listings = listings;
		this.handler = handler;
		this.key = key;
		examples = holds.projects().isExamples(key);
		this.folders = folders;
		this.changed = changed;
		words = words(context);
		Recent known = folders.find(key);
		if (examples) {
			// In the language of now, where a project opened before a
			// change of it has the old name. And no recent place may say it
			// yet: the path must not wait.
			name = context.getString(R.string.nav_explore);
		} else if (known != null) {
			name = known.name();
			location = known.location();
			file = known.file();
		} else if (holds.projects().isLibrary(key)) {
			name = UserFilesProvider.TITLE;
		}
	}

	@NonNull
	String key() {
		return key;
	}

	/** Whether it was made knowing that it lists the examples. */
	boolean isExamples() {
		return examples;
	}

	@NonNull
	String name() {
		return name != null ? name : "";
	}

	/** Whether it is a single file rather than a folder. */
	boolean isFile() {
		return file;
	}

	/** Its project, once it is open, else null. */
	@Nullable
	OpenProject project() {
		return project;
	}

	/**
	 * The names in the folder that holds path, as far as it was read;
	 * a row under "Not in this folder" is not in the folder it is listed in.
	 */
	@NonNull
	List<String> namesBeside(@NonNull ProjectPath path) {
		String at = path.toString();
		int slash = at.lastIndexOf('/');
		List<String> names = new ArrayList<>();
		Reading reading = readings.get(slash < 0 ? "" : at.substring(0, slash));
		if (reading != null) {
			for (Reading.Entry entry : reading.entries()) {
				names.add(entry.name());
			}
		}
		return names;
	}

	/**
	 * What the README of its reader's language calls the folder, or null:
	 * for a shader, a library, and what is not known to be neither.
	 */
	@Nullable
	String called(@Nullable String path) {
		return path == null
				? null
				: Kept.of(key).called.get(examples
						? Explore.below(path)
						: path);
	}

	/**
	 * The page a tap on the README with key shows: its reader's, but its
	 * own where it has unsaved text.
	 */
	@NonNull
	String page(@NonNull String key) {
		Ordered ordered = readmes.get(parent(key));
		return ordered != null && Readme.isPlain(
				key.substring(key.lastIndexOf('/') + 1)) &&
				!(project != null && paths(project.unsaved()).contains(key))
				? ordered.key()
				: key;
	}

	@NonNull
	private static String parent(@NonNull String path) {
		return path.substring(0, Math.max(0, path.lastIndexOf('/')));
	}

	/**
	 * The name of the folder of level, with its path from the root but in
	 * Explore.
	 */
	@NonNull
	String title(@NonNull Level level) {
		List<String> names = new ArrayList<>();
		names.add(name != null ? name : "");
		String path = level.path() != null ? level.path() : "";
		for (int end = path.isEmpty() ? -1 : 0; end > -1; ) {
			int from = end > 0 ? end + 1 : 0;
			end = path.indexOf('/', from);
			String called = called(end < 0 ? path : path.substring(0, end));
			names.add(called != null ? called : path.substring(from,
					end < 0 ? path.length() : end));
		}
		return examples || names.size() == 1
				? names.get(names.size() - 1)
				: PathText.join(names.toArray(new String[0]));
	}

	/** Where it was, to start choosing it again from, or null. */
	@Nullable
	Uri uri() {
		return uri;
	}

	/**
	 * Takes the project the picker just opened, or why it is not, and
	 * whether it is a single file.
	 */
	void adopt(@Nullable OpenProject project, @Nullable Said problem,
			boolean file) {
		this.file = file;
		if (project != null) {
			holds.hold(project);
		}
		readings.clear();
		rereads.stale();
		opened(project, problem);
	}

	@NonNull
	Source at(@NonNull Level level) {
		return new Source() {
			@Override
			public Listing list() {
				return FolderSource.this.list(level);
			}

			@Override
			public boolean open(Row row, boolean run) {
				// Whether it runs is decided once its text is known.
				var path = ProjectPath.parse(row.file());
				OpenProject in = project;
				if (!path.isSuccess()) {
					return false;
				} else if (in == null) {
					return opener.open(path.value(), file);
				}
				// What it is comes from its bytes; its name only chose the
				// icon.
				int tap = taps;
				Tap.of(row.kind(), false).read(in, path.value(), LOOKS,
						handler::post, does -> {
					if (closed || tap != taps) {
						return;
					} else if (does == Tap.SHOW_IMAGE) {
						opener.image(level, row);
					} else {
						opener.open(path.value(), file);
					}
				});
				return false;
			}
		};
	}

	/** What was tapped before does not open anymore. */
	void forgetTap() {
		++taps;
	}

	void more(@NonNull Level level) {
		if (level.isAll()) {
			holdings.more();
			hold();
			return;
		}
		Reading reading = readings.get(path(level));
		if (reading != null) {
			put(path(level), reading.more());
		}
	}

	void stop(@NonNull Level level) {
		Reading reading = readings.get(path(level));
		if (reading != null) {
			put(path(level), reading.stopped());
		}
	}

	/**
	 * Reads the folder of level again, as after a rename here or to try
	 * again, showing what was read until then.
	 */
	void reread(@NonNull Level level) {
		invalidate();
		String path = path(level);
		Reading reading = readings.get(path);
		if (reading == null) {
			changed.run();
			return;
		}
		put(path, reading.again());
		handler.post(() -> read(path));
		// A folder above has a row for a main shader in here, which may be
		// gone.
		String in = path.isEmpty() ? "" : path + "/";
		for (String above : new ArrayList<>(readings.keySet())) {
			String main = holdings.main(above);
			if (!above.equals(path) && main != null && main.startsWith(in)) {
				put(above, readings.get(above).again());
				handler.post(() -> read(above));
			}
		}
	}

	/**
	 * Reads again what was read, as pictures were kept for its files or
	 * the wallpaper changed since; a read on its way, which may have missed
	 * that, is replaced.
	 */
	void readAll() {
		if (closed) {
			return;
		}
		for (String path : new ArrayList<>(readings.keySet())) {
			put(path, readings.get(path).again());
			handler.post(() -> read(path));
		}
		hold();
	}

	/**
	 * Takes what its rows show besides names when it is known only
	 * after the source was made, as the library's wallpaper is after a
	 * start: what was read is read again.
	 */
	void setLooks(@NonNull Looks looks, @NonNull Level shown) {
		if (this.looks != looks) {
			this.looks = looks;
			// The level shown keeps its rows, and the place in them.
			forgetBut(shown);
		}
	}

	/**
	 * Takes the picture kept for the file at path, and for the folder it
	 * is the main shader of; its rows change, and what the folders above
	 * it show.
	 */
	void setPicture(@NonNull ProjectPath path, @NonNull Shot shot) {
		String file = path.toString();
		pictures.put(file, shot);
		String folder = Kept.of(key).folder(file);
		if (folder != null) {
			pictures.put(folder, shot);
		}
		hold(above(file), false);
	}

	/** Takes what its listings add that is no file of it, or null. */
	void setDecoration(@Nullable Decoration decoration) {
		this.decoration = decoration;
		changed.run();
	}

	/**
	 * Reads the root before it is shown, so that it stands whole when it
	 * is entered.
	 */
	void warm() {
		if (!readings.containsKey("")) {
			readings.put("", Reading.started());
			read("");
		}
	}

	/** Left, but kept: it comes into view anew when entered again. */
	void away() {
		if (viewingAll) {
			holdings.collapse();
		}
		atRoot = false;
		viewingAll = false;
	}

	/** Forgets every folder read, so that each is read again. */
	void forget() {
		if (examples) {
			return;
		}
		readings.clear();
		invalidate();
		changed.run();
	}

	/**
	 * Forgets what was read, as {@link #forget()}, but the level shown
	 * keeps its rows until it is read again, so that its list stays
	 * where it was scrolled to.
	 */
	void forgetBut(@NonNull Level shown) {
		if (examples) {
			return;
		}
		String path = key.equals(shown.key()) ? path(shown) : null;
		Reading reading = path != null ? readings.get(path) : null;
		if (reading == null) {
			forget();
			return;
		}
		readings.clear();
		readings.put(path, reading);
		reread(shown);
	}

	/**
	 * Forgets the folders that are not level or above it, so that they
	 * are read again when entered again, and let the folders of level
	 * stand anew, as it comes into view.
	 */
	void keep(@NonNull Level level) {
		holdings.settle();
		retain(level);
	}

	private void retain(@NonNull Level level) {
		if (examples) {
			return;
		}
		List<String> kept = new ArrayList<>();
		for (Level at = level; at != null && key.equals(at.key());
				at = at.up()) {
			kept.add(path(at));
		}
		readings.keySet().retainAll(kept);
	}

	/**
	 * The level shown is now level, which this source lists: what comes
	 * into view settles, and the level of all shaders reads the pictures
	 * of what it shows, where leaving it begins it at its first page.
	 */
	void enter(@NonNull Level level) {
		holdings.settle();
		again(level);
	}

	/**
	 * The same for a level that was shown before the screen was made
	 * again: what stood there stands, all shaders with as many as shown.
	 */
	void again(@NonNull Level level, int shown) {
		holdings.showAtLeast(shown);
		again(level);
	}

	int shownOfAll() {
		return holdings.shown();
	}

	private void again(@NonNull Level level) {
		retain(level);
		if (viewingAll && !level.isAll()) {
			holdings.collapse();
		}
		boolean all = level.isAll();
		if (all) {
			// A screen made again may begin here, where no folder is
			// listed that would open the project and start the walk.
			open();
		}
		boolean root = path(level).isEmpty();
		if (root && !atRoot && exploring()) {
			// Its examples' pictures are read when the root comes into view.
			handler.post(this::hold);
		}
		atRoot = root;
		if (all && !viewingAll) {
			handler.post(this::hold);
		}
		viewingAll = all;
	}

	/** Lets the project go; nothing it does later shows anymore. */
	void close() {
		closed = true;
		if (contents != null) {
			contents.stop();
		}
		if (project != null) {
			holds.release(project);
			project = null;
		}
	}

	@NonNull
	private Listing list(@NonNull Level level) {
		if (level.isAll()) {
			return listAll(level);
		} else if (examples &&
				Explore.COMMUNITY.equals(Explore.place(level.path()))) {
			// Nothing of it is a folder here.
			Listing none = new Listing(title(level), null, false, false,
					Listing.Bar.SEARCH, List.of(), null);
			return decoration != null
					? decoration.decorate(level, none)
					: none;
		}
		// The place the level is shown in is not a folder.
		Level in = real(level);
		String path = path(level);
		Reading reading = readings.get(path);
		if (reading == null) {
			reading = Reading.started();
			readings.put(path, reading);
			// After this listing is shown, since reading changes it.
			handler.post(() -> read(path));
		}
		// The level as FolderListing builds it from what is known.
		Ordered ordered = readmes.get(path);
		List<OpenProject.Used> used = used(project);
		// What the manifest says: what it runs, or why not.
		OpenProject.Manifest manifest = manifests.get(path);
		String main = holdings.main(path);
		ProjectPath entry = manifest != null ? manifest.entry() : null;
		String names = entry == null ? null : entry.toString().substring(
				path.isEmpty() ? 0 : path.length() + 1);
		// Without its main.frag it is no shader, as a library is none.
		String manifestLine = manifest == null || main == null &&
				ProjectManifest.MAIN.toString().equals(names)
				? null
				: entry != null && entry.toString().equals(main)
				? words.runs(names)
				: context.getString(R.string.nav_manifest_invalid,
						SaidWords.of(context, entry == null
								? manifest.problem()
								: Said.of(Said.Kind.ENTRY_MISSING, names,
										ProjectManifest.FILE.toString())));
		if (readsBelow()) {
			holdings.setOpened(folders.opened());
		}
		List<Listing.Section> sections = FolderListing.sections(
				new FolderListing.Facts(in, reading.called(path,
						Kept.of(key).called), pictures,
						wallpaper, manifestLine, main, ordered != null
								? ordered.linked()
								: List.of(), used, running(),
						this::runs, !file && writable.contains(path),
						writableRead(), movable, stuck(), outside(), gone(),
						failed(),
						decoration != null ? decoration.mounts() : List.of(),
						decoration != null ? decoration.places() : List.of(),
						readsBelow() && !contents.isTooMuch()
								? holdings
								: null),
				words);
		if (exploring()) {
			// Its examples are shaders here, and its root lists them all.
			Latest read = readsBelow() ? holdings.latest() : null;
			Map<String, Shot> shots = new HashMap<>(holdings.pictures());
			shots.putAll(pictures);
			sections = Explore.level(sections, path.isEmpty(),
					read != null ? read.all() : null, shots, wallpaper,
					words.folders(),
					context.getString(R.string.nav_explore_all));
		}
		// A folder that cannot be changed, such as the examples, says
		// so; New there makes a shader in the library.
		boolean readOnly = !file && !reading.isLost() && isReadOnly();
		// The path says where the library is.
		String where = location == null || location.isEmpty() ||
				holds.projects().isLibrary(key)
				? null
				: location;
		if (exploring()) {
			where = path.isEmpty() ? folders.hint() : null;
		} else if (readOnly) {
			String said = context.getString(R.string.nav_read_only);
			where = where != null ? where + " \u00b7 " + said : said;
		}
		Listing listing = new Listing(title(level),
				where,
				readOnly,
				true,
				exploring()
						? Listing.Bar.SEARCH
						: Listing.Bar.of(file, reading.isLost(), readOnly),
				origins.containsKey(path) ? origins.get(path)
						// Not in landscape, so that a file shows at once there.
						: ordered == null || context.getResources()
						.getConfiguration().orientation ==
						Configuration.ORIENTATION_LANDSCAPE
						? null
						: ordered.intro(),
				sections,
				// The app reads its own examples at once: nobody could press
				// Stop in time.
				examples && reading.phase() == Reading.Phase.READING
						? null
						: reading.notice());
		return decoration != null
				? decoration.decorate(level, listing)
				: listing;
	}

	// Every shader of mine by the day it was changed, as far as it is
	// read: the reading that stood when the level came into view.
	@NonNull
	private Listing listAll(@NonNull Level level) {
		Latest latest = readsBelow() ? holdings.latest() : null;
		Notice notice = latest != null
				? null
				: new Notice(contents != null && !contents.isTooMuch() &&
				!file && (project != null ? readsBelow() : problem == null)
				? Notice.Kind.READING
				: Notice.Kind.EMPTY, null);
		List<Listing.Section> sections = new ArrayList<>();
		if (latest != null) {
			FolderListing.Facts facts = new FolderListing.Facts(level,
					Reading.started(), pictures, wallpaper,
					null, null, List.of(), List.of(), running(), this::runs,
					false, writableRead(), movable, stuck(), outside(),
					gone(), failed(), List.of(), List.of(), holdings);
			for (Listing.Section section : latest.sections(
					holdings.shown(), 0, holdings.pictures(), words,
					words.showMore(), words.shownOf())) {
				sections.add(new Listing.Section(section.heading(),
						section.count(), false, false,
						FolderListing.dress(facts, section.rows())));
			}
		}
		return Latest.listing(title(level), sections, notice);
	}

	// A file in memory or of the project says it; any other by its name.
	private boolean runs(@NonNull String key, @NonNull String name) {
		var path = ProjectPath.parse(key);
		return project != null && path.isSuccess()
				? project.offersRun(path.value())
				: ShaderLanguage.shown(name) == ShaderLanguage.GLSL;
	}

	// The folders that can be changed and whose names are read, for
	// the menus of rows of other folders.
	@NonNull
	private Set<String> writableRead() {
		Set<String> read = new HashSet<>();
		if (!file) {
			for (String folder : writable) {
				if (readings.containsKey(folder)) {
					read.add(folder);
				}
			}
		}
		return read;
	}

	/**
	 * Whether files can be created in the folder of level, as New asks
	 * too; false until it was read.
	 */
	boolean creates(@NonNull Level level) {
		return !file && writable.contains(path(level));
	}

	/** Whether nothing of it can be changed, as the examples'. */
	boolean isReadOnly() {
		return readOnly || project != null && project.storage().access() ==
				OpenProject.Access.READ_ONLY;
	}

	@Nullable
	private String running() {
		ProjectPath running = project != null ? project.running() : null;
		return running != null ? running.toString() : null;
	}

	// What the running file of project was last built from here.
	@NonNull
	static List<OpenProject.Used> used(@Nullable OpenProject project) {
		ProjectPath runs = project != null ? project.running() : null;
		return runs != null && project.reads(runs)
				? project.used()
				: List.of();
	}

	// The picture a row of item shows: a folder its default shader's.
	@Nullable
	static Shot picture(@NonNull Looks looks,
			@NonNull OpenProject.Item item) {
		ProjectPath shows = item.folder()
				? ProjectPath.parse(item.path() + "/" + ProjectManifest.MAIN)
						.value()
				: item.path();
		return shows != null ? looks.picture(shows) : null;
	}

	// The pictures of items by path, and that of runs, the file that runs,
	// when it is in a folder below them. mains: the main shaders known of
	// folders, by their paths.
	@NonNull
	static Map<String, Shot> pictures(@NonNull Looks looks,
			@NonNull List<OpenProject.Item> items,
			@Nullable ProjectPath runs, @NonNull Map<String, String> mains) {
		Map<String, Shot> read = new HashMap<>();
		for (OpenProject.Item item : items) {
			// What the folder was seen to run, else its main.frag.
			String main = item.folder() ? mains.get(item.path().toString())
					: null;
			Shot shot = main != null ? looks.picture(ProjectPath.of(main))
					: picture(looks, item);
			if (shot != null) {
				read.put(item.path().toString(), shot);
			}
		}
		Shot shot = runs != null && runs.toString().indexOf('/') >= 0
				? looks.picture(runs)
				: null;
		if (shot != null) {
			read.put(runs.toString(), shot);
		}
		return read;
	}

	/**
	 * Whether the rows of level are still to grow: Explore's root lists
	 * its examples at once, from all folders, and its own folders and
	 * files when it is read; a place in it that was restored before
	 * then moves with the rows that come.
	 */
	boolean awaitsRows(@NonNull Level level) {
		Reading reading = exploring() ? readings.get(path(level)) : null;
		return reading != null && reading.phase() == Reading.Phase.READING;
	}

	// Whether it is Explore: what comes with the app, shown as examples,
	// and not one shader of somebody else.
	private boolean exploring() {
		return project != null && project.fromElsewhere() &&
				project.madeAs() == null;
	}

	// All shaders of the place by last change, as Recent and All shaders show
	// them, or null while they are not read.
	@Nullable
	Latest latest() {
		return readsBelow() ? holdings.latest() : null;
	}

	// Whether what its folders hold is read before they are entered: not
	// through a provider of the system, which can be slow or ask a server
	// for every folder.
	private boolean readsBelow() {
		return contents != null && project != null && !file &&
				!(project.files().stored() instanceof SafProjectFiles);
	}

	// What the folders at paths of project hold, as far as it is known.
	// Off the main thread.
	@NonNull
	private static Map<String, Holdings.Held> held(@Nullable Contents known,
			@NonNull OpenProject project, @NonNull Looks looks,
			@NonNull List<String> paths) {
		Map<String, Holdings.Held> held = new HashMap<>();
		for (String path : known != null ? paths : List.<String>of()) {
			Contents.Folder folder = ContentsReader.folder(known, project,
					path);
			if (folder != null) {
				held.put(path, Holdings.hold(folder, file -> {
					ProjectPath at = ProjectPath.parse(file).value();
					return at != null ? looks.picture(at) : null;
				}));
			}
		}
		return held;
	}

	// Says what the folders listed hold, as far as that was read.
	private void hold() {
		hold(null, false);
	}

	// The same for the folders in only, where that is not null: what a
	// save changed lies in the folders above the file. follow: what this
	// app did shows at once.
	private void hold(@Nullable Set<String> only, boolean follow) {
		Contents known = readsBelow() ? contents.known() : null;
		if (known == null) {
			changed.run();
			return;
		}
		List<String> paths = new ArrayList<>();
		for (Map.Entry<String, Reading> level : readings.entrySet()) {
			String in = level.getKey().isEmpty() ? "" : level.getKey() + "/";
			for (Reading.Entry entry : level.getValue().entries()) {
				if (entry.folder() && (only == null ||
						only.contains(in + entry.name()))) {
					paths.add(in + entry.name());
				}
			}
		}
		OpenProject in = project;
		Looks looks = this.looks;
		Latest read = Latest.of(known);
		// Pictures and menus for what stands and for what comes to, as
		// many as are shown.
		// The root of Explore shows every example.
		Set<Contents.Entry> wanted = Latest.wanted(holdings.wanted(read),
				read, viewingAll ? holdings.shown()
				: atRoot && exploring() && read != null
				? read.all().size()
				: Latest.FIRST);
		LOOKS.execute(() -> {
			// For a few it is asked of each.
			Looks listed = only != null && wanted.size() <= Latest.FIRST
					? looks
					: looks.listed();
			Map<String, Holdings.Held> held = held(known, in, listed,
					paths);
			Map<String, Shot> shots = new HashMap<>();
			Set<String> write = new HashSet<>();
			Set<String> move = new HashSet<>();
			for (Contents.Entry entry : wanted) {
				ProjectPath at = ProjectPath.parse(entry.path()).value();
				Shot shot = at != null ? listed.picture(at) : null;
				if (shot != null) {
					shots.put(entry.path(), shot);
				}
				// Where its menu may change it.
				String folder = at != null && at.toString().indexOf('/') > 0
						? at.toString().substring(0,
						at.toString().lastIndexOf('/'))
						: "";
				if (at != null && !write.contains(folder) &&
						!move.contains(folder)) {
					ProjectPath where = folder.isEmpty()
							? null
							: ProjectPath.parse(folder).value();
					if (in.offers(where).create()) {
						write.add(folder);
					}
					if (in.offers(at).move()) {
						move.add(folder);
					}
				}
			}
			handler.post(() -> {
				if (!closed) {
					holdings.put(held);
					holdings.put(read, shots, follow);
					holdings.putChanges(write, move);
					changed.run();
				}
			});
		});
	}

	/**
	 * The files at paths were saved here: what the folders hold and what
	 * was changed last say so before it is read again (a pass over what
	 * was listed, and the pictures of the few shown).
	 */
	void saved(@NonNull Set<ProjectPath> paths) {
		if (!readsBelow()) {
			return;
		}
		Set<String> saved = paths(paths);
		Set<String> above = new HashSet<>();
		for (String path : saved) {
			above.addAll(above(path));
		}
		contents.touch(project, saved, System.currentTimeMillis(),
				() -> hold(above, false));
	}

	// The folders the file at path is in.
	@NonNull
	private static Set<String> above(@NonNull String path) {
		Set<String> above = new HashSet<>();
		for (String at = path; at.indexOf('/') > 0; ) {
			at = at.substring(0, at.lastIndexOf('/'));
			above.add(at);
		}
		return above;
	}

	/**
	 * Something was done here, by the user, in the drawer: a file made,
	 * renamed, moved or deleted. What is read next shows at once.
	 */
	void deed() {
		rereads.deed();
	}

	// Files may have changed: all folders are read again now, though the
	// level shown, such as all shaders, is no folder that is listed again.
	private void invalidate() {
		rereads.stale();
		readBelow();
	}

	private void readBelow() {
		Integer walk = rereads.due(readsBelow());
		if (walk != null) {
			contents.read(project,
					() -> hold(null, rereads.follows(walk)));
		}
	}

	// The files that ran and failed with the text they have now.
	@NonNull
	Set<String> failed() {
		return project != null ? paths(project.failed()) : Set.of();
	}

	// The files whose unsaved text no save takes by itself.
	@NonNull
	private Set<String> stuck() {
		return project != null ? paths(project.stuck()) : Set.of();
	}

	@NonNull
	static Set<String> paths(@NonNull Set<ProjectPath> files) {
		Set<String> paths = new HashSet<>();
		for (ProjectPath path : files) {
			paths.add(path.toString());
		}
		return paths;
	}

	// The files with unsaved text whose file is gone, or whose storage
	// cannot be asked: no listing leads to them.
	@NonNull
	private Set<String> gone() {
		return project != null ? paths(project.missing()) : Set.of();
	}

	// The files with unsaved text another app changed or deleted.
	@NonNull
	private Set<String> outside() {
		return project != null
				? paths(project.conflicts().keySet())
				: Set.of();
	}

	// Opens the project, once, where it is not: a listing of a folder
	// asks for it, and so does a level that lists none, as all shaders.
	private void open() {
		if (!opening && project == null && problem == null && !closed) {
			opening = true;
			holds.look(key, opened -> opened(opened.project(),
					opened.problem()));
		}
	}

	private void read(@NonNull String path) {
		Reading reading = readings.get(path);
		if (closed || reading == null ||
				reading.phase() == Reading.Phase.STOPPED) {
			return;
		} else if (project == null && problem == null) {
			open();
			return;
		}
		OpenProject listed = project;
		Said closedFor = problem;
		boolean reachable = listed != null && listed.storage().access() !=
				OpenProject.Access.UNAVAILABLE;
		// What was read of its README before, from here: the cache is
		// written on this thread only.
		Ordered was = readmes.get(path);
		Contents known = readsBelow() ? contents.known() : null;
		// Which read this is: one asked for later replaces it.
		int generation = reading.generation();
		Map<String, String> mains = holdings.mains();
		ProjectPath folder = path.isEmpty()
				? null
				: ProjectPath.parse(path).value();
		// The text the editor has, which may not be saved yet.
		ProjectPath namedIn = folder != null && listed != null
				? LibraryUpdate.manifestOf(folder) : null;
		Document named = namedIn != null ? listed.document(namedIn)
				: null;
		Text naming = named != null ? named.text() : null;
		try {
			listings.execute(() -> {
				String says = namedIn == null ? null : naming != null
						? naming.toString() : listed.text(namedIn);
				String origin = namedIn != null ? LibraryUpdate.origin(says,
						folder.getFileName()) : null;
				String entry = namedIn != null ? LibraryUpdate.published(says,
						folder.getFileName()) : null;
				// Also where nothing names it any more, so that it can be
				// given up.
				boolean waits = folder != null && listed != null &&
						HalfUpdate.isIn(listed.files(), folder);
				// One the app brings needs no site.
				String published = entry != null && (waits || LibraryAdding
						.isBundled(entry) || CommunityHold.isOffered(context))
						? entry : null;
				OpenProject.Folder items = listed != null
						? byName(listed.list(folder))
						: new OpenProject.Folder(List.of(), closedFor);
				Access access = items.problem() != null ? access() : null;
				boolean changes = listed != null && reachable &&
						listed.offers(folder).create();
				boolean moves = changes && moves(listed, items);
				// Nothing of a folder whose root offers nothing changes.
				boolean fixed = folder == null && listed != null &&
						reachable && !listed.offers(null).any();
				Looks looks = this.looks.listed();
				OpenProject.Manifest said = listed != null && has(items,
						ProjectManifest.FILE.toString())
						? listed.manifest(path)
						: null;
				// The folder shows it first, also from a folder below: that
				// picture is read too.
				ProjectPath main = listed != null
						? ProjectManifest.mainShader(path, said != null
								? said.entry()
								: null, at -> at.getFolder().equals(path)
								? has(items, at.getFileName())
								: listed.files().isFile(at))
						: null;
				Map<String, Shot> read = pictures(looks, items.items(), main,
						mains);
				List<String> folders = new ArrayList<>();
				for (OpenProject.Item item : items.items()) {
					if (item.folder()) {
						folders.add(item.path().toString());
					}
				}
				Map<String, Holdings.Held> held = held(known, listed, looks,
						folders);
				Shown shown = looks.wallpaper();
				// The README, read again only when it was changed.
				Map<String, OpenProject.Item> files = new HashMap<>();
				Set<String> names = new HashSet<>();
				for (OpenProject.Item item : items.items()) {
					String name = item.path().getFileName();
					names.add(name);
					if (!item.folder() && Readme.is(name)) {
						files.put(name, item);
					}
				}
				List<OpenProject.Item> from = new ArrayList<>();
				boolean timed = true;
				List<String> readmeNames = Readme.of(files.keySet(),
						words.locale());
				for (String name : readmeNames) {
					from.add(files.get(name));
					timed &= files.get(name).modified() != 0;
				}
				Readme.Page page = null;
				boolean same = was != null && timed && was.files().equals(from);
				if (!same && listed != null) {
					page = Readme.page(readmeNames, names, name ->
							listed.files().head(files.get(name).path(),
									Readme.HEAD));
				}
				Ordered readme = same ? was : ordered(from, page, files);
				handler.post(() -> {
					Reading now = readings.get(path);
					if (now == null || !now.awaits(generation)) {
						// Stopped, or a newer read was asked for.
						return;
					}
					// What was read replaces the folder's pictures: a
					// file made again under a gone file's name never shows
					// the gone file's picture.
					forgetPictures(path);
					pictures.putAll(read);
					if (folder != null && main != null) {
						Shot shows = read.get(main.toString());
						if (shows != null) {
							pictures.put(path, shows);
						} else {
							pictures.remove(path);
						}
					}
					holdings.put(held);
					readmes.put(path, readme);
					if (origin != null) {
						origins.put(path, new Listing.Intro(context.getString(
								R.string.library_copied_from,
								UpdatingLibrary.shown(folder, origin)), path,
								true, false, waits && changes));
					} else if (published != null && changes) {
						origins.put(path, new Listing.Intro(context.getString(
								R.string.library_by_version,
								published.substring(0, published.indexOf('/')),
								LibraryAdding.version(published)), path, true,
								true, waits));
					} else if (waits && changes) {
						origins.put(path, new Listing.Intro(context.getString(
								R.string.library_waits), path, true, true,
								true));
					} else {
						origins.remove(path);
					}
					manifests.put(path, said);
					holdings.putMain(path, main != null ? main.toString()
							: null);
					wallpaper = shown;
					if (folder == null) {
						readOnly = fixed;
					}
					if (changes) {
						writable.add(path);
					} else {
						writable.remove(path);
					}
					if (moves) {
						movable.add(path);
					} else {
						movable.remove(path);
					}
					listed(path, items, reachable, access, generation);
					if (readsBelow() && contents.known() != known) {
						// Read while this was.
						hold();
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Closed.
		}
	}

	/**
	 * Asks for the main shader of the folder at path alone, as a tap may
	 * come before the walk told what the folders hold; its row has it, if
	 * there is one, when done is called.
	 */
	void findMain(@NonNull String path, @NonNull Runnable done) {
		OpenProject in = project;
		if (in == null) {
			return;
		}
		try {
			listings.execute(() -> {
				ProjectPath main = in.mainShader(path);
				handler.post(() -> {
					if (!closed) {
						holdings.putMain(path, main != null
								? main.toString()
								: null);
						done.run();
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Closed.
		}
	}

	private static boolean has(@NonNull OpenProject.Folder folder,
			@NonNull String name) {
		for (OpenProject.Item item : folder.items()) {
			if (!item.folder() && item.path().getFileName().equals(name)) {
				return true;
			}
		}
		return false;
	}

	@Nullable
	private Ordered ordered(@NonNull List<OpenProject.Item> from,
			@Nullable Readme.Page page,
			@NonNull Map<String, OpenProject.Item> files) {
		if (page == null) {
			return null;
		}
		String key = files.get(page.name()).path().toString();
		return new Ordered(from, page.intro() != null
				? new Listing.Intro(page.intro(), key)
				: null, examples ? page.linked() : List.of(), key);
	}

	// Asked of one file: a storage moves all of a folder's or none.
	private static boolean moves(@NonNull OpenProject project,
			@NonNull OpenProject.Folder folder) {
		for (OpenProject.Item item : folder.items()) {
			if (!item.folder()) {
				return project.offers(item.path()).move();
			}
		}
		return false;
	}

	// The pictures of the files directly in the folder at path.
	private void forgetPictures(@NonNull String path) {
		for (Iterator<String> it = pictures.keySet().iterator();
				it.hasNext(); ) {
			String file = it.next();
			int slash = file.lastIndexOf('/');
			if ((slash > -1 ? file.substring(0, slash) : "").equals(path)) {
				it.remove();
			}
		}
	}

	// Off the main thread.
	@NonNull
	private Access access() {
		ProjectSessions.Locator locator = holds.projects().sessions()
				.locator(key);
		if (locator == null) {
			return new Access(false, false, null);
		} else if (locator.kind() == ProjectSessions.Kind.DIRECTORY) {
			return new Access(new File(locator.value()).isDirectory(),
					false, null);
		} else if (locator.kind() == ProjectSessions.Kind.EXAMPLES ||
				locator.kind() == ProjectSessions.Kind.COMMUNITY) {
			return new Access(true, false, null);
		}
		Uri uri = Uri.parse(locator.value());
		boolean granted = UserFilesProvider.AUTHORITY.equals(
				uri.getAuthority());
		for (UriPermission permission :
				context.getContentResolver().getPersistedUriPermissions()) {
			granted |= permission.getUri().equals(uri) &&
					permission.isReadPermission();
		}
		// A folder or file deleted under a project that opened before
		// keeps its grant; it is lost all the same.
		return new Access(granted && SafProjects.open(context, locator)
				.problem() == null,
				locator.kind() == ProjectSessions.Kind.DOCUMENT, uri);
	}

	private void opened(@Nullable OpenProject project,
			@Nullable Said problem) {
		opening = false;
		if (closed) {
			if (project != null) {
				holds.release(project);
			}
			return;
		}
		if (this.project != null) {
			holds.release(this.project);
		}
		this.project = project;
		this.problem = project != null
				? null
				: problem != null
						? problem
						: Said.of(Said.Kind.CANNOT_OPEN);
		if (project != null && project.name() != null && !examples) {
			name = project.name();
			location = project.location();
		}
		for (String path : new ArrayList<>(readings.keySet())) {
			read(path);
		}
		// A level that lists no folder, as all shaders, has none to start
		// the walk: the project is open now, so it begins.
		readBelow();
		changed.run();
	}

	@NonNull
	private static OpenProject.Folder byName(
			@NonNull OpenProject.Folder folder) {
		return new OpenProject.Folder(NameOrder.sort(folder.items(),
				item -> item.path().getFileName()), folder.said());
	}

	// Null when all of it was listed.
	@Nullable
	private String words(@NonNull OpenProject.Folder folder) {
		return folder.said() != null
				? SaidWords.of(context, folder.said())
				: null;
	}

	private void listed(@NonNull String path,
			@NonNull OpenProject.Folder folder, boolean reachable,
			@Nullable Access access, int generation) {
		Reading reading = readings.get(path);
		if (closed || reading == null) {
			return;
		} else if (access != null) {
			file = access.file();
			uri = access.uri();
			reading = reading.failed(words(folder), reachable,
					access.granted(), file, generation);
			folders.setLost(key, reading.isLost());
			put(path, reading);
			return;
		}
		folders.setLost(key, false);
		List<Reading.Entry> entries = new ArrayList<>();
		for (OpenProject.Item item : folder.items()) {
			entries.add(new Reading.Entry(item.path().getFileName(),
					item.folder(), item.modified(), item.size()));
		}
		put(path, reading.listed(entries, generation));
		readBelow();
	}

	private void put(@NonNull String path, @NonNull Reading reading) {
		readings.put(path, reading);
		changed.run();
	}

	@NonNull
	private static FolderListing.Words words(@NonNull Context context) {
		return new FolderListing.Words() {
			@Override
			public String recent() {
				return context.getString(R.string.nav_recent);
			}

			@Override
			public String allLink(int count) {
				return context.getString(R.string.nav_all_link, count);
			}

			@Override
			public long now() {
				return System.currentTimeMillis();
			}

			@Override
			public TimeZone zone() {
				return TimeZone.getDefault();
			}

			@Override
			public Locale locale() {
				return Locale.getDefault();
			}

			@Override
			public String today() {
				return context.getString(R.string.nav_today);
			}

			@Override
			public String thisWeek() {
				return context.getString(R.string.nav_this_week);
			}

			@Override
			public String lastWeek() {
				return context.getString(R.string.nav_last_week);
			}

			@Override
			public String undated() {
				return context.getString(R.string.nav_undated);
			}

			@Override
			public String in(String folder) {
				return context.getString(R.string.nav_in_folder, folder);
			}

			@Override
			public String datePattern() {
				return DateFormat.getBestDateTimePattern(locale(), "MMMd");
			}

			@Override
			public String allFiles() {
				return context.getString(R.string.nav_all_files);
			}

			@Override
			public String otherFiles() {
				return context.getString(R.string.nav_other_files);
			}

			@Override
			public String showMore() {
				return context.getString(R.string.nav_show_more);
			}

			@Override
			public String shownOf() {
				return context.getString(R.string.nav_shown_of);
			}

			@Override
			public String cannotOpen(long bytes) {
				return context.getString(R.string.nav_cannot_open_size,
						SizeWords.of(context, bytes));
			}

			@Override
			public String noMainShader() {
				return context.getString(R.string.nav_no_main_shader);
			}

			@Override
			public String runs(String entry) {
				return context.getString(R.string.nav_runs, entry);
			}

			@Override
			public String changed(long time) {
				return ChangeTimes.describe(context, time,
						System.currentTimeMillis());
			}

			@Override
			public String notInFolder() {
				return context.getString(R.string.file_not_in_folder);
			}

			@Override
			public String myShaders() {
				return context.getString(R.string.nav_my_shaders);
			}

			@Override
			public String folders() {
				return context.getString(R.string.nav_search_folders);
			}

			@Override
			public String explore() {
				return context.getString(R.string.nav_explore);
			}

			@Override
			public String holdsShaders(int count) {
				return context.getResources().getQuantityString(
						R.plurals.nav_holds_shaders, count, count);
			}

			@Override
			public String holdsFiles(int count) {
				return context.getResources().getQuantityString(
						R.plurals.nav_holds_files, count, count);
			}

			@Override
			public String library() {
				return context.getString(R.string.nav_new_library);
			}

			@Override
			public String holdsNothing() {
				return context.getString(R.string.nav_holds_nothing);
			}

			@Override
			public String mainShader() {
				return context.getString(R.string.nav_main_shader);
			}
		};
	}

	// The level of the folder that level of the examples is, without the
	// place it is shown in. A level of words is in none: it lists from all.
	@NonNull
	private Level real(@NonNull Level level) {
		if (!examples ||
				!Explore.EXAMPLES.equals(Explore.place(level.path()))) {
			return level;
		}
		String below = Explore.below(level.path());
		return Level.folder(key, WordLine.isLevel(below) ? "" : below);
	}

	/**
	 * Where to put a new folder while level is shown: there, or beside the
	 * outermost shader's folder on the way, as far as folders were listed,
	 * which also tells it where nothing walks them. Null where that is a
	 * picked folder itself, which has nothing beside it.
	 */
	@Nullable
	Level besideShaders(@NonNull Level level, boolean picked) {
		Level beside = level;
		for (Level at = level; !at.equals(Level.TOP); at = at.up()) {
			Reading reading = readings.get(path(at));
			// The library's root is no shader's: a main.frag there is one of
			// many.
			if (reading == null || !picked && at.path() == null) {
				continue;
			}
			for (Reading.Entry entry : reading.entries()) {
				if (!entry.folder() && (ProjectManifest.MAIN.toString()
						.equals(entry.name()) || ProjectManifest.FILE.toString()
						.equals(entry.name()))) {
					beside = at.path() != null ? at.up() : null;
				}
			}
		}
		return beside;
	}

	@NonNull
	private String path(@NonNull Level level) {
		String path = real(level).path();
		return path != null ? path : "";
	}
}
