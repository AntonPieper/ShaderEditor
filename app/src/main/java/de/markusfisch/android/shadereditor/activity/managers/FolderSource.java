package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Handler;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.FolderListing;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Order;
import de.markusfisch.android.shadereditor.navigation.Reading;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Source;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.SafProjects;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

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
	 * and in the library the file the wallpaper shows. Read off the
	 * main thread.
	 */
	interface Looks {
		/** Return the picture of the file at path, or null. */
		@Nullable
		byte[] picture(@NonNull ProjectPath path);

		/** Return the file the wallpaper shows, or null. */
		@Nullable
		ProjectPath wallpaper();
	}

	/**
	 * What a folder's source adds to its listings that is no file of
	 * it, as the library's root lists the shaders not moved.
	 */
	interface Decoration {
		@NonNull
		Listing decorate(@NonNull Level level, @NonNull Listing listing);
	}

	/** Does what the menu of a row offers. */
	interface Actor {
		void act(@NonNull FolderSource source, @NonNull Level level,
				@NonNull Row row, @NonNull Row.Action action);
	}

	// Where a tapped file's first bytes are read: never on the queue
	// projects save on, nor behind the listings or the images.
	private static final Executor LOOKS = Executors.newCachedThreadPool(
			job -> {
				Thread thread = new Thread(job, "looks");
				thread.setDaemon(true);
				return thread;
			});
	private final Context context;
	private final ProjectHolds holds;
	private final Opener opener;
	private final Actor actor;
	private final Executor listings;
	private final Handler handler;
	private final String key;
	private final FoldersSource folders;
	private final Runnable changed;
	// What its listings say, in the user's language.
	private final FolderListing.Words words;
	@NonNull
	private Looks looks;
	@Nullable
	private Decoration decoration;
	// The pictures of the files read, by path, and the wallpaper's file.
	private final Map<String, byte[]> pictures = new HashMap<>();
	private String wallpaper;
	// What the manifest at the root says, or null without one.
	@Nullable
	private OpenProject.Manifest manifest;
	// How far each folder is read, by its path; the root is "".
	private final Map<String, Reading> readings = new HashMap<>();
	// Whether nothing of it can be changed, as the examples', once its
	// root was read.
	private boolean readOnly;
	// How each folder's README orders it, by the folder's path, with
	// the time the README was changed when it was read.
	private record Ordered(long modified, List<Readme.Section> sections) {
	}

	private final Map<String, Ordered> readmes = new HashMap<>();
	// The paths whose pictures were asked for beside a listing, for the
	// Running section, and whether it shows all of its files.
	private final Set<String> asked = new HashSet<>();
	private boolean allRunning;
	// The paths of the folders that can be changed.
	private final Set<String> writable = new HashSet<>();
	private String name;
	private String location;
	private OpenProject project;
	private String problem;
	private boolean opening;
	private boolean closed;
	private boolean file;
	private Uri uri;

	/**
	 * @param folders where it is listed under Recent and told when it
	 *                is lost
	 * @param opener  opens its files in the editor
	 * @param actor   does what the menus of its rows offer
	 * @param looks   what its rows show besides names
	 * @param changed called when what a level lists changed
	 */
	FolderSource(@NonNull Context context, @NonNull ProjectHolds holds,
			@NonNull Executor listings, @NonNull Handler handler,
			@NonNull String key, @NonNull FoldersSource folders,
			@NonNull Opener opener, @NonNull Actor actor,
			@NonNull Looks looks, @NonNull Runnable changed) {
		this.looks = looks;
		this.context = context;
		this.holds = holds;
		this.opener = opener;
		this.actor = actor;
		this.listings = listings;
		this.handler = handler;
		this.key = key;
		this.folders = folders;
		this.changed = changed;
		words = words(context);
		Recent known = folders.find(key);
		if (known != null) {
			name = known.name();
			location = known.location();
			file = known.file();
		}
	}

	@NonNull
	String key() {
		return key;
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
	 * a row of Running may not be in the folder it is listed in.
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

	/** The name of the folder of level, with its path from the root. */
	@NonNull
	String title(@NonNull Level level) {
		String title = name != null ? name : "";
		return level.path() != null
				? title + " / " + level.path().replace("/", " / ")
				: title;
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
	void adopt(@Nullable OpenProject project, @Nullable String problem,
			boolean file) {
		this.file = file;
		if (project != null) {
			holds.hold(project);
		}
		readings.clear();
		opened(project, problem);
	}

	@NonNull
	Source at(@NonNull Level level) {
		return new Source() {
			@Override
			public Listing list(Order order) {
				return FolderSource.this.list(level, order);
			}

			@Override
			public boolean open(Row row, boolean run) {
				// Whether it runs is decided once its text is known.
				var path = ProjectPath.parse(row.key());
				OpenProject in = project;
				if (!path.isSuccess()) {
					return false;
				} else if (in == null) {
					return opener.open(path.value(), file);
				}
				// What it is comes from its bytes; its name only chose the
				// icon.
				Tap.of(row.kind(), false).read(in, path.value(), LOOKS,
						handler::post, tap -> {
					if (closed) {
						return;
					} else if (tap == Tap.SHOW_IMAGE) {
						opener.image(level, row);
					} else {
						opener.open(path.value(), file);
					}
				});
				return false;
			}

			// A row acts in its own folder, which is another for a file
			// under Running.
			@Override
			public void act(Row row, Row.Action action) {
				actor.act(FolderSource.this, row.kind() == Row.Kind.MORE
						? level
						: Item.Place.file(key, row.key()).level(), row,
						action);
			}
		};
	}

	/** The Running section shows all of its files. */
	void showAllRunning() {
		allRunning = true;
		changed.run();
	}

	void more(@NonNull Level level) {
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

	void retry(@NonNull Level level) {
		readings.remove(path(level));
		changed.run();
	}

	/**
	 * Reads the folder of level again after it was changed here, as by
	 * a rename, showing what was read until then.
	 */
	void reread(@NonNull Level level) {
		// A rename tells this once its pictures followed; the listing at
		// the rename asked for Running's under the new paths before.
		asked.clear();
		String path = path(level);
		Reading reading = readings.get(path);
		if (reading == null) {
			changed.run();
			return;
		}
		put(path, reading.again());
		handler.post(() -> read(path));
		slowAfter(path);
	}

	/**
	 * Takes what its rows show besides names when it is known only
	 * after the source was made, as the library's wallpaper is after a
	 * start: what was read is read again.
	 */
	void setLooks(@NonNull Looks looks) {
		if (this.looks != looks) {
			this.looks = looks;
			forget();
		}
	}

	/**
	 * Takes the picture kept for the file at path, and for its folder
	 * when it is that folder's main.frag; its rows change, and nothing
	 * is read again.
	 */
	void setPicture(@NonNull ProjectPath path, @NonNull byte[] png) {
		String file = path.toString();
		pictures.put(file, png);
		if (path.getFileName().equals(ProjectManifest.MAIN.toString())) {
			int slash = file.lastIndexOf('/');
			if (slash > 0) {
				pictures.put(file.substring(0, slash), png);
			}
		}
		changed.run();
	}

	/** Takes what its listings add that is no file of it, or null. */
	void setDecoration(@Nullable Decoration decoration) {
		this.decoration = decoration;
		changed.run();
	}

	/** Forgets every folder read, so that each is read again. */
	void forget() {
		readings.clear();
		changed.run();
	}

	/**
	 * Forgets what was read, as {@link #forget()}, but the level shown
	 * keeps its rows until it is read again, so that its list stays
	 * where it was scrolled to.
	 */
	void forgetBut(@NonNull Level shown) {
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
	 * are read again when entered again.
	 */
	void keep(@NonNull Level level) {
		List<String> kept = new ArrayList<>();
		for (Level at = level; at != null && key.equals(at.key());
				at = at.up()) {
			kept.add(path(at));
		}
		readings.keySet().retainAll(kept);
	}

	/** Lets the project go; nothing it does later shows anymore. */
	void close() {
		closed = true;
		if (project != null) {
			holds.release(project);
			project = null;
		}
	}

	@NonNull
	private Listing list(@NonNull Level level, @NonNull Order order) {
		String path = path(level);
		Reading reading = readings.get(path);
		if (reading == null) {
			reading = Reading.started();
			readings.put(path, reading);
			// After this listing is shown, since reading changes it.
			handler.post(() -> read(path));
			slowAfter(path);
		}
		// The level as FolderListing builds it from what is known.
		Ordered ordered = readmes.get(path);
		ProjectPath runs = project != null ? project.running() : null;
		List<OpenProject.Used> used = runs != null && project.reads(runs)
				? project.used()
				: List.of();
		readPictures(used);
		// What the root's manifest says: what it runs, or why not.
		String manifestLine = manifest == null
				? null
				: manifest.entry() != null
				? words.runs(manifest.entry().toString())
				: context.getString(R.string.nav_manifest_invalid,
						manifest.problem());
		// What runs by the rule of SPEC 1 before it was built here: the
		// root offers it as its default shader.
		String defaultShader = path.isEmpty() && runs != null &&
				project.used().isEmpty() && !project.reads(runs)
				? runs.toString()
				: null;
		List<Listing.Section> sections = FolderListing.sections(
				new FolderListing.Facts(level, order, reading, pictures,
						wallpaper, manifestLine, defaultShader, ordered != null
								? ordered.sections()
								: List.of(), used, allRunning, running(),
						this::runs, !file && writable.contains(path),
						writableRead(), unsaved(), outside(), gone()), words);
		// A folder that cannot be changed, such as the examples, says
		// so; New there makes a shader in the library.
		boolean readOnly = !file && !reading.isLost() && isReadOnly();
		String where = location == null || location.isEmpty()
				? null
				: location;
		if (readOnly) {
			String said = context.getString(R.string.nav_read_only);
			where = where != null ? where + " \u00b7 " + said : said;
		}
		Listing listing = new Listing(title(level),
				where,
				readOnly,
				true,
				// A single file's folder can be opened to load the rest;
				// nothing can be created in a folder that is lost.
				file ? Listing.Bar.OPEN_FOLDER : reading.isLost()
						? Listing.Bar.NONE
						: readOnly
						? Listing.Bar.NEW_SHADER
						: Listing.Bar.NEW,
				sections,
				reading.notice());
		return decoration != null
				? decoration.decorate(level, listing)
				: listing;
	}

	// The pictures of the files under Running that are outside the
	// folders read: read once each, off the main thread.
	private void readPictures(@NonNull List<OpenProject.Used> used) {
		List<ProjectPath> paths = new ArrayList<>();
		for (OpenProject.Used file : used) {
			if (!file.image() && asked.add(file.path().toString())) {
				paths.add(file.path());
			}
		}
		if (paths.isEmpty()) {
			return;
		}
		try {
			listings.execute(() -> {
				Map<String, byte[]> read = new HashMap<>();
				for (ProjectPath path : paths) {
					byte[] png = looks.picture(path);
					if (png != null) {
						read.put(path.toString(), png);
					}
				}
				handler.post(() -> {
					if (!closed && !read.isEmpty()) {
						pictures.putAll(read);
						changed.run();
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Closed.
		}
	}

	// What is known of whether the file at key, named name, can run: a
	// name of a language that does not run says so, and the text of a
	// file in memory does; of any other file it is told when it runs.
	@Nullable
	private OpenProject.Runs runs(@NonNull String key, @NonNull String name) {
		ShaderLanguage language = ShaderLanguage.listed(name);
		var path = ProjectPath.parse(key);
		if (language != null && !language.runs()) {
			return OpenProject.Runs.NO;
		} else if (project != null && path.isSuccess() &&
				project.document(path.value()) != null) {
			return project.runs(path.value());
		}
		return null;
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

	// The files with unsaved text, by their paths.
	@NonNull
	private Set<String> unsaved() {
		Set<String> unsaved = new HashSet<>();
		if (project != null) {
			for (ProjectPath path : project.unsaved()) {
				unsaved.add(path.toString());
			}
		}
		return unsaved;
	}

	// The files with unsaved text whose file is gone, or whose storage
	// cannot be asked: no listing leads to them.
	@NonNull
	private Set<String> gone() {
		Set<String> gone = new HashSet<>();
		if (project != null) {
			for (ProjectPath path : project.missing()) {
				gone.add(path.toString());
			}
		}
		return gone;
	}

	// The files with unsaved text another app changed or deleted.
	@NonNull
	private Set<String> outside() {
		Set<String> outside = new HashSet<>();
		if (project != null) {
			for (ProjectPath path : project.conflicts().keySet()) {
				outside.add(path.toString());
			}
		}
		return outside;
	}

	private void read(@NonNull String path) {
		if (closed || !readings.containsKey(path)) {
			return;
		} else if (project == null && problem == null) {
			if (!opening) {
				opening = true;
				holds.look(key, opened -> opened(opened.project(),
						opened.problem()));
			}
			return;
		}
		OpenProject listed = project;
		String closedFor = problem;
		boolean reachable = listed != null && listed.storage().access() !=
				OpenProject.Access.UNAVAILABLE;
		// What was read of its README before, from here: the cache is
		// written on this thread only.
		Ordered was = readmes.get(path);
		// Which read this is: one asked for later replaces it.
		int generation = readings.get(path).generation();
		ProjectPath folder = path.isEmpty()
				? null
				: ProjectPath.parse(path).value();
		try {
			listings.execute(() -> {
				OpenProject.Folder items = listed != null
						? listed.list(folder)
						: new OpenProject.Folder(List.of(), closedFor);
				Access access = items.problem() != null ? access() : null;
				boolean changes = listed != null && reachable &&
						listed.offers(folder).create();
				// Nothing of a folder whose root offers nothing changes.
				boolean fixed = folder == null && listed != null &&
						reachable && !listed.offers(null).any();
				Map<String, byte[]> read = new HashMap<>();
				for (OpenProject.Item item : items.items()) {
					// A folder shows its default shader's picture.
					ProjectPath shows = item.folder()
							? ProjectPath.parse(item.path() + "/" +
									ProjectManifest.MAIN).value()
							: item.path();
					byte[] png = shows != null ? looks.picture(shows) : null;
					if (png != null) {
						read.put(item.path().toString(), png);
					}
				}
				ProjectPath wallpaperFile = looks.wallpaper();
				OpenProject.Manifest said = folder == null && listed != null
						? listed.manifest()
						: null;
				// The README, read again only when it was changed.
				Ordered ordered = null;
				for (OpenProject.Item item : items.items()) {
					String name = item.path().getFileName();
					if (item.folder() || !Readme.is(name)) {
						continue;
					}
					if (was != null && was.modified() == item.modified() &&
							item.modified() != 0) {
						ordered = was;
						break;
					}
					byte[] head = listed != null
							? listed.files().head(item.path(), Readme.HEAD)
							: null;
					if (head != null) {
						Set<String> names = new HashSet<>();
						for (OpenProject.Item entry : items.items()) {
							names.add(entry.path().getFileName());
						}
						ordered = new Ordered(item.modified(),
								Readme.sections(new String(head,
										StandardCharsets.UTF_8), names));
					}
					break;
				}
				Ordered readme = ordered;
				handler.post(() -> {
					Reading now = readings.get(path);
					if (now == null || now.generation() != generation) {
						// A newer read was asked for: this one is old.
						return;
					}
					// What was read replaces the folder's pictures: a
					// file made again under a gone file's name never shows
					// the gone file's picture.
					forgetPictures(path);
					pictures.putAll(read);
					if (readme != null) {
						readmes.put(path, readme);
					} else {
						readmes.remove(path);
					}
					if (folder == null) {
						manifest = said;
					}
					wallpaper = wallpaperFile != null
							? wallpaperFile.toString()
							: null;
					if (folder == null) {
						readOnly = fixed;
					}
					if (changes) {
						writable.add(path);
					} else {
						writable.remove(path);
					}
					listed(path, items, reachable, access, generation);
				});
			});
		} catch (RejectedExecutionException e) {
			// Closed.
		}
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
		} else if (locator.kind() == ProjectSessions.Kind.EXAMPLES) {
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
			@Nullable String problem) {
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
				: problem != null ? problem : "it cannot be opened";
		if (project != null && project.name() != null) {
			name = project.name();
			location = project.location();
		}
		for (String path : new ArrayList<>(readings.keySet())) {
			read(path);
		}
		changed.run();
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
			reading = reading.failed(folder.problem(), reachable,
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
	}

	// Reading that takes long may be stopped.
	private void slowAfter(@NonNull String path) {
		handler.postDelayed(() -> {
			Reading slow = readings.get(path);
			if (!closed && slow != null) {
				put(path, slow.slow());
			}
		}, Reading.SLOW_MILLIS);
	}

	private void put(@NonNull String path, @NonNull Reading reading) {
		readings.put(path, reading);
		changed.run();
	}

	@NonNull
	private static FolderListing.Words words(@NonNull Context context) {
		return new FolderListing.Words() {
			@Override
			public String running(String shader) {
				return context.getString(R.string.nav_running_shader, shader);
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
			public String readmeOrders() {
				return context.getString(R.string.nav_readme_orders);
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
			public String showAllRunning(int count) {
				return context.getString(R.string.nav_running_show_all,
						count);
			}

			@Override
			public String role(FileRole.Kind kind, String of) {
				return switch (kind) {
					case RUNS -> context.getString(R.string.nav_role_runs);
					case PASS -> context.getString(R.string.nav_role_pass);
					case FIRST_FRAME -> context.getString(
							R.string.nav_role_first_frame, of);
					case INCLUDE -> context.getString(
							R.string.nav_role_include, of);
					case TEXTURE -> context.getString(
							R.string.nav_role_texture, of);
				};
			}

			@Override
			public String cannotOpen(long bytes) {
				return context.getString(R.string.nav_cannot_open_size,
						SizeWords.of(context, bytes));
			}

			@Override
			public String runs(String entry) {
				return context.getString(R.string.nav_runs, entry);
			}

			@Override
			public String defaultShader() {
				return context.getString(R.string.nav_default_shader);
			}

			@Override
			public String defaultShaderLine() {
				return context.getString(R.string.nav_default_shader_line);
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
		};
	}

	@NonNull
	private static String path(@NonNull Level level) {
		return level.path() != null ? level.path() : "";
	}
}
