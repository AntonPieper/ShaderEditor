package de.markusfisch.android.shadereditor.project;

import android.app.ActivityManager;
import android.content.Context;
import android.net.Uri;

import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.community.CommunityOpening;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Recent;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/**
 * The projects the app opened: folders granted through the system
 * picker and folders of its own files. Each is a session with its
 * drafts, listed among the recent projects, so screens pass only its id
 * and a project reopens with its drafts also after the process died.
 * Removing one releases its grant and keeps unsaved drafts, never
 * touching its files. Call it on the main thread: everything that reads
 * or writes runs on the one queue the projects of the process work on,
 * in order, and answers on main. Nothing waits for the queue.
 */
public final class Projects {
	public interface Change {
		ProjectStore.Change make(ProjectStore files);
	}

	// problem says why it is closed. part: for a folder or file of the app's
	// own storage opened where it already is, its path there, "" for the root.
	public record Opened(String id, OpenProject project, String problem,
			String part) {
		public Opened(String id, OpenProject project, String problem) {
			this(id, project, problem, null);
		}
	}

	public interface LibraryWork<T> {
		T run(Library library, Library.Relocation relocation);
	}

	public interface Failure<T> {
		T of(String problem);
	}

	private static final String EXAMPLES = "examples";
	private static final String COMMUNITY = "community";
	private static final long COMMUNITY_CACHE = 20L << 20;
	// The one queue every project of the process works on storage on.
	private static final Executor QUEUE =
			Executors.newSingleThreadExecutor();
	private static LiveProjects live;
	private static Shelf shelf;
	// Listed once a process under that name, until removed. On the queue.
	private static String examplesId;
	private static String examplesName;
	// Once an opening of it told; none while it is put aside and made anew.
	// Written on main.
	private static volatile String libraryId;
	// Once storage() found it.
	private static volatile String storageId;

	// Where what is picked in the app's own storage is: the path in the
	// library, or in the storage beside it, "" for the root of either.
	record Home(boolean library, String path) {
	}

	// The file at path of the project with the session id; single: of a
	// project of that one file.
	public record Shown(String id, ProjectPath path, boolean single) {
	}

	private final Context context;
	private final ProjectSessions sessions;
	private final Handler main = new Handler(Looper.getMainLooper());

	public Projects(Context context) {
		this.context = context.getApplicationContext();
		sessions = new ProjectSessions(new File(
				this.context.getNoBackupFilesDir(), "projects"));
	}

	// Use them off the main thread.
	public ProjectSessions sessions() {
		return sessions;
	}

	// From ACTION_OPEN_DOCUMENT_TREE: keep its grant, start or find its
	// session, and list it among the recent projects. A folder of the app's
	// own storage opens where it already is.
	public void openTree(Uri tree, int resultFlags, Callback<Opened> done) {
		Callback<Opened> answer = counted(done);
		QUEUE.execute(() -> {
			Locator locator = SafProjects.locate(context, tree);
			if (openOwn(locator, locator, answer)) {
				return;
			} else if (locator != null && locator.kind() == Kind.TREE) {
				SafProjects.keepGrant(context.getContentResolver(), tree,
						resultFlags);
			}
			openNew(locator, answer);
		});
	}

	// Where it has its home; false when it has none. On the queue.
	private boolean openOwn(Locator picked, Locator old,
			Callback<Opened> done) {
		Home home = home(sessions, picked, old,
				UserFilesProvider.getUserFilesDir(context),
				library().folder());
		if (home == null) {
			return false;
		}
		Callback<Opened> there = opened -> done.done(new Opened(opened.id(),
				opened.project(), opened.problem(), home.path()));
		main.post(() -> {
			if (home.library()) {
				openLibrary(there);
			} else {
				storage(id -> look(id, there));
			}
		});
		return true;
	}

	// Null for what opens as a project of its own: what is elsewhere, and what
	// an earlier build's project is over, located at old, while that has
	// unsaved text, which nothing else leads to once it is not listed.
	static Home home(ProjectSessions sessions, Locator picked, Locator old,
			File storage, File library) {
		String inLibrary = partOf(picked, library);
		String path = inLibrary != null ? inLibrary : partOf(picked, storage);
		String own = path != null && !path.isEmpty()
				? sessions.find(old)
				: null;
		return path == null || own != null && sessions.holdsText(own)
				? null
				: new Home(inLibrary != null, path);
	}

	// The path of what is located in folder, "" for folder itself; null when
	// it is not in it.
	static String partOf(Locator locator, File folder) {
		return locator != null && locator.kind() == Kind.DIRECTORY
				? LibraryGuard.below(folder, new File(locator.value()))
				: null;
	}

	// As a project of that one file, which runs whatever its name; a file of
	// the app's own storage in the project that has it.
	public void openDocument(Uri uri, int resultFlags,
			Callback<Opened> done) {
		Callback<Opened> answer = counted(done);
		QUEUE.execute(() -> {
			Locator document = new Locator(Kind.DOCUMENT, uri.toString());
			if (!openOwn(SafProjects.locateDocument(context, uri), document,
					answer)) {
				SafProjects.keepGrant(context.getContentResolver(), uri,
						resultFlags);
				openNew(document, answer);
			}
		});
	}

	// Like a folder the picker granted.
	public void openDirectory(File dir, Callback<Opened> done) {
		Callback<Opened> answer = counted(done);
		QUEUE.execute(() -> openNew(directory(dir), answer));
	}

	// Made when it is not there. While a redo of the move is not finished it
	// is not opened, and problem says why.
	public void openLibrary(Callback<Opened> done) {
		Callback<Opened> answer = counted(opened -> {
			if (opened.id() != null) {
				libraryId = opened.id();
			}
			done.done(opened);
		});
		QUEUE.execute(() -> {
			String barrier = guarded(() -> library().finishRedo(
					this::relocated), problem -> problem);
			File folder = library().folder();
			if (barrier == null) {
				folder.mkdirs();
			}
			main.post(() -> {
				if (barrier != null) {
					answer.done(new Opened(null, null, barrier));
				} else {
					openDirectory(folder, answer);
				}
			});
		});
	}

	// The app's own storage but the library in it, which is a project of its
	// own; done gets its id, or null when it cannot be kept. A project that
	// was opened over that folder before is this one, with all it holds.
	public void storage(Callback<String> done) {
		QUEUE.execute(() -> {
			Locator locator = storageLocator();
			String id = locator != null ? sessions.open(locator) : null;
			if (id != null) {
				new File(locator.value()).mkdirs();
				sessions.remember(id, UserFilesProvider.TITLE, "",
						System.currentTimeMillis());
			}
			storageId = id;
			main.post(() -> done.done(id));
		});
	}

	// Null until it was found once in this process.
	public String storageKey() {
		return storageId;
	}

	// Where a file is shown: one of the library that the storage's project
	// names, as by an #include, is the library's.
	public Shown shown(String id, ProjectPath path) {
		return shown(id, path, false, id.equals(storageId) ? libraryId : null);
	}

	// library: its session for a file of the storage's project, else null.
	static Shown shown(String id, ProjectPath path, boolean single,
			String library) {
		String folder = Library.FOLDER + "/";
		return library != null && path.toString().startsWith(folder)
				? new Shown(library, ProjectPath.parse(path.toString()
						.substring(folder.length())).value(), false)
				: new Shown(id, path, single);
	}

	// What is listed as opened from elsewhere, the one opened last first.
	// Off the main thread.
	public List<Recent> places() {
		return places(sessions.recent(), storageLocator(), libraryLocator());
	}

	static List<Recent> places(List<Recent> recent, Locator storage,
			Locator library) {
		List<Recent> places = new ArrayList<>();
		for (Recent session : recent) {
			Locator locator = session.locator();
			if (locator.kind() != Kind.DATABASE &&
					locator.kind() != Kind.EXAMPLES &&
					locator.kind() != Kind.COMMUNITY &&
					!locator.equals(storage) && !locator.equals(library) &&
					!isSpent(session, storage, library)) {
				places.add(session);
			}
		}
		return places;
	}

	// What the project open last showed, to show it again; null when there is
	// none. A file of the library is the library's, unless the storage's
	// project has unsaved text for it. Off the main thread.
	public Shown lastShown() {
		return lastShown(sessions, storageLocator(), libraryLocator());
	}

	static Shown lastShown(ProjectSessions sessions, Locator storage,
			Locator library) {
		String id = sessions.last();
		Recent session = id != null ? sessions.recent(id) : null;
		ProjectPath path = id != null ? sessions.shown(id) : null;
		if (path == null || session != null &&
				isSpent(session, storage, library)) {
			return null;
		}
		Locator locator = sessions.locator(id);
		return shown(id, path, locator.kind() == Kind.DOCUMENT,
				locator.equals(storage) && library != null &&
						!sessions.unsaved(id).contains(path)
						? sessions.find(library)
						: null);
	}

	// Opened over a folder or file of the app's own storage before those
	// opened where they are, and without unsaved text: nothing leads to it
	// anymore. One with unsaved text stays, and nothing of either is deleted.
	private static boolean isSpent(Recent session, Locator storage,
			Locator library) {
		Locator locator = session.locator();
		return !session.unsaved() && !locator.equals(storage) &&
				!locator.equals(library) &&
				(locator.kind() == Kind.DIRECTORY || locator.value()
						.startsWith("content://" +
								UserFilesProvider.AUTHORITY + "/"));
	}

	// A read-only folder of the assets, listed as name; done gets its id,
	// or null when it cannot be kept. It is not listed among the recent
	// projects.
	public void examples(String name, Callback<String> done) {
		QUEUE.execute(() -> {
			if (examplesId == null || !name.equals(examplesName)) {
				String id = sessions.open(new Locator(Kind.EXAMPLES,
						EXAMPLES));
				examplesId = id != null && sessions.remember(id, name, "",
						System.currentTimeMillis()) ? id : null;
				examplesName = name;
			}
			String id = examplesId;
			main.post(() -> done.done(id));
		});
	}

	/**
	 * What of Community is on the phone: one for the process, as its
	 * files are cleaned up once. Off the main thread.
	 */
	public Shelf shelf() {
		synchronized (Projects.class) {
			if (shelf == null) {
				shelf = new Shelf(new File(context.getCacheDir(), COMMUNITY),
						new File(context.getNoBackupFilesDir(), COMMUNITY),
						COMMUNITY_CACHE, System::currentTimeMillis);
			}
			return shelf;
		}
	}

	private CommunityShaders community() {
		return new CommunityShaders(sessions, shelf());
	}

	/**
	 * The session of a shader of Community that was fetched, and the file
	 * of it that runs; like the examples it is not listed among the recent
	 * projects. {@link CommunityOpening} asks for it. On main.
	 */
	public void community(Site.Fetched fetched, CommunityOpening.Kept done) {
		Set<String> open = live().ids();
		QUEUE.execute(() -> {
			try {
				Shown shown = community().open(fetched, open);
				main.post(() -> done.done(shown, null));
			} catch (Site.Failure e) {
				main.post(() -> done.done(null, e));
			}
		});
	}

	/**
	 * Save a copy of paths of project, a read-only folder, in the library,
	 * where {@link Library#places} says, with the text each has now; a file
	 * the library has already is used as it is. A copy that fails halfway
	 * is removed again. Entry is the file that runs, shown the one in the
	 * editor; each comes back at its place, a kept file at its own. The
	 * file that runs keeps looks, so its first frame has them; when they
	 * cannot be written the copy stands and problem says so.
	 */
	public void saveCopy(OpenProject project, ProjectPath entry,
			ProjectPath shown, Collection<ProjectPath> paths, Looks looks,
			Callback<Library.Copied> done) {
		QUEUE.execute(() -> {
			Library library = library();
			Map<ProjectPath, ProjectPath> places = guarded(() ->
					library.enter(this::relocated) == null
							? library.places(entry, paths)
							: null, problem -> null);
			Library.Copy copy = places != null ? library.copy(places) : null;
			main.post(() -> {
				if (copy == null) {
					done.done(new Library.Copied(null, null, List.of(),
							List.of(), "the library cannot be listed"));
					return;
				}
				// Every path: those the library has are compared, not written.
				project.copyTo(copy, paths, problems -> {
					String failed = null;
					for (Map.Entry<ProjectPath, String> problem :
							problems.entrySet()) {
						if (problem.getValue() != null) {
							failed = problem.getKey() + ": " +
									problem.getValue();
							break;
						}
					}
					if (failed == null) {
						QUEUE.execute(() -> {
							ProjectPath runs = places.get(entry);
							String unkept = guarded(() -> library.keepLooks(
									runs, looks.quality(),
									looks.frameRateLimit(), this::relocated),
									problem -> problem);
							main.post(() -> done.done(new Library.Copied(runs,
									places.containsKey(shown)
											? places.get(shown) : shown,
									copy.copied(), copy.kept(), unkept)));
						});
						return;
					}
					// A copy that failed halfway leaves nothing.
					String reason = failed;
					QUEUE.execute(() -> {
						String left = guarded(copy::undo, problem -> problem);
						main.post(() -> done.done(new Library.Copied(null,
								null, List.of(), copy.kept(), left != null
										? reason + "; " + left
										: reason)));
					});
				});
			});
		});
	}

	// The one place that knows, so that no screen keeps a copy to hold in
	// step. False until the library was opened once in this process, and
	// while it is put aside and made anew. On main.
	public boolean isLibrary(String key) {
		return key != null && key.equals(libraryId);
	}

	public Library library() {
		return new Library(UserFilesProvider.getUserFilesDir(context),
				context.getFilesDir());
	}

	/**
	 * See {@link Library#create}. done gets its path, and what of its
	 * quality and picture could not be kept; {@link #dressNewShader} tries
	 * that again without a second file. To show the shader, open the
	 * library, have its project {@link OpenProject#refresh} when it was open
	 * before, and show and run the path.
	 */
	public void newShader(String title, String untitled, byte[] builtIn,
			byte[] picture, Callback<Library.Created> done) {
		QUEUE.execute(() -> {
			Library.Created created = guarded(() -> library().create(
					title, untitled, builtIn, picture, this::relocated),
					problem -> new Library.Created(null, problem));
			main.post(() -> done.done(created));
		});
	}

	// done gets what still could not be kept, or null.
	public void dressNewShader(ProjectPath path, byte[] builtIn,
			byte[] picture, Callback<String> done) {
		change(() -> library().dress(path, builtIn, picture,
				this::relocated), done);
	}

	// frameRateLimit: none for 0.
	public record Looks(float quality, int frameRateLimit) {
	}

	// On the queue, so after every change asked before.
	public void looks(ProjectPath path, Callback<Looks> done) {
		QUEUE.execute(() -> {
			LibrarySettings settings = library().settings();
			Looks looks = new Looks(settings.quality(path),
					settings.frameRateLimit(path));
			main.post(() -> done.done(looks));
		});
	}

	public void setQuality(ProjectPath path, float quality,
			Callback<String> done) {
		change(() -> library().setQuality(path, quality, this::relocated),
				done);
	}

	// None for 0. The editor and the wallpaper draw it at most that fast.
	public void setFrameRateLimit(ProjectPath path, int limit,
			Callback<String> done) {
		change(() -> library().setFrameRateLimit(path, limit,
				this::relocated), done);
	}

	// Both of from, for path too: a pass added draws as large and as often
	// as the shader it reads.
	public void copyLooks(ProjectPath from, ProjectPath path,
			Callback<String> done) {
		change(() -> {
			Library library = library();
			LibrarySettings settings = library.settings();
			return library.keepLooks(path, settings.quality(from),
					settings.frameRateLimit(from), this::relocated);
		}, done);
	}

	// A file in the library's root, none when null.
	public void setTemplate(ProjectPath path, Callback<String> done) {
		change(() -> library().setTemplate(path, this::relocated), done);
	}

	// Null for an id that names none. Off the main thread.
	public Previews previews(String id) {
		PictureStore store = store(id);
		return store != null ? Previews.of(store) : null;
	}

	// Any folder keeps the pictures of its shaders, in app data, never among
	// its files.
	public void setPreview(String id, ProjectPath path, String revision,
			byte[] png, Callback<String> done) {
		change(() -> {
			PictureStore store = store(id);
			return store != null
					? Previews.put(store, path, revision, png)
					: "the folder is not known";
		}, done);
	}

	// The one place that tells the library's store from any other folder's,
	// which are of the same kind; null for an id that names no session.
	private PictureStore store(String id) {
		Locator locator = sessions.locator(id);
		if (locator == null) {
			return null;
		}
		return locator.equals(libraryLocator())
				? library().store(this::relocated)
				: Previews.store(sessions.folder(id));
	}

	// Off the main thread.
	public WallpaperSnapshots wallpaper() {
		return WallpaperSnapshots.of(context.getFilesDir());
	}

	// See WallpaperSnapshots.install. The wallpaper service looks again
	// when the preference of the wallpaper shader changes.
	public void setWallpaper(Preparation preparation, ProjectPath entry,
			float quality, ProjectPath origin, Callback<String> done) {
		setWallpaper(preparation, entry, quality, origin, null, done);
	}

	// source: the name of the folder the shader is from, to show.
	public void setWallpaper(Preparation preparation, ProjectPath entry,
			float quality, ProjectPath origin, String source,
			Callback<String> done) {
		setWallpaper(preparation, entry, quality, 0, origin, source, done);
	}

	// As fast as the screen for 0.
	public void setWallpaper(Preparation preparation, ProjectPath entry,
			float quality, int frameRateLimit, ProjectPath origin,
			String source, Callback<String> done) {
		change(() -> wallpaper().install(preparation, entry, quality,
				frameRateLimit, origin, source), done);
	}

	// See WallpaperSnapshots.uninstall; done gets why a snapshot is still
	// installed, or null.
	public void clearWallpaper(Callback<String> done) {
		change(() -> wallpaper().uninstall(), done);
	}

	// Nothing it throws leaves the queue.
	private interface Task<T> {
		T run();
	}

	private static <T> T guarded(Task<T> task, Failure<T> failure) {
		try {
			return task.run();
		} catch (RuntimeException | OutOfMemoryError e) {
			return failure.of(e instanceof OutOfMemoryError
					? "it does not fit into memory"
					: e.getMessage() != null
							? e.getMessage()
							: e.getClass().getSimpleName());
		}
	}

	private void change(Task<String> task, Callback<String> done) {
		QUEUE.execute(() -> {
			String problem = guarded(task, reason -> reason);
			main.post(() -> done.done(problem));
		});
	}

	// After what was asked before, with the relocation that keeps a session
	// with a folder put aside; failure gets why it threw.
	public <T> void onLibrary(LibraryWork<T> work, Failure<T> failure,
			Callback<T> done) {
		QUEUE.execute(() -> {
			T result = guarded(() -> work.run(library(), this::relocated),
					failure);
			main.post(() -> done.done(result));
		});
	}

	// On main, before the library's folder is put aside; false while the
	// library, session id or null, is open or an opening is under way.
	public boolean letLibraryGo(String id) {
		// An opening asked for and not come to a session yet counts: it would
		// get the folder that is put aside.
		if (live().busy() || (id != null && live().isOpen(id))) {
			return false;
		}
		// The next opening tells the session of the new one.
		libraryId = null;
		return true;
	}

	// The session goes with the folder put aside, so that the new library
	// starts a session of its own.
	private boolean relocated(File from, File to) {
		try {
			return sessions.relocate(
					new Locator(Kind.DIRECTORY, from.getCanonicalPath()),
					new Locator(Kind.DIRECTORY, to.getCanonicalPath()));
		} catch (IOException e) {
			return false;
		}
	}

	// Reads the disk.
	public Locator libraryLocator() {
		return directory(library().folder());
	}

	private Locator storageLocator() {
		return directory(UserFilesProvider.getUserFilesDir(context));
	}

	static Locator directory(File dir) {
		try {
			return new Locator(Kind.DIRECTORY, dir.getCanonicalPath());
		} catch (IOException e) {
			return null;
		}
	}

	/**
	 * Open session id with the unsaved text it kept, and remember it as the
	 * one open last; done gets the project already open when there is one.
	 * A project whose files cannot be reached opens with its unsaved text,
	 * and problem tells why. It stays open until {@link OpenProject#close}.
	 */
	public void open(String id, Callback<Opened> done) {
		open(id, true, done);
	}

	// To look into its folders: it keeps its place among the recent
	// projects and is not remembered as the one open last.
	public void look(String id, Callback<Opened> done) {
		open(id, false, done);
	}

	// Every opening comes through here, so here the library is kept shut
	// while a redo of the move is unfinished.
	private void open(String id, boolean remember, Callback<Opened> done) {
		Callback<Opened> answer = counted(done);
		QUEUE.execute(() -> {
			String barrier = guarded(() -> {
				Locator locator = sessions.locator(id);
				return locator != null && locator.equals(libraryLocator())
						? library().finishRedo(this::relocated)
						: null;
			}, problem -> problem);
			main.post(() -> {
				if (barrier != null) {
					answer.done(new Opened(id, null, barrier));
				} else {
					opened(id, remember, answer);
				}
			});
		});
	}

	// On main: an opening counts until it is answered, so that no redo of
	// the move begins in the middle of one.
	private Callback<Opened> counted(Callback<Opened> done) {
		LiveProjects live = live();
		live.begin();
		return opened -> {
			live.end();
			done.done(opened);
		};
	}

	private void opened(String id, boolean remember, Callback<Opened> done) {
		live().open(id, new LiveProjects.Opener() {
					@Override
					public SafProjects.Opened open(Locator locator) {
						return openStore(locator);
					}

					// The library's settings and pictures follow its files, and the
					// pictures of any other folder its files.
					@Override
					public FileTexts.Kept kept(String id, Locator locator) {
						PictureStore store = store(id);
						return store != null ? store.kept() : null;
					}
				},
				project -> {
					if (project == null) {
						done.done(new Opened(id, null,
								"it is not a known project"));
						return;
					}
					if (remember) {
						project.remember();
					}
					done.done(new Opened(id, project,
							project.storage().reason()));
				});
	}

	private LiveProjects live() {
		synchronized (Projects.class) {
			if (live == null) {
				ActivityManager manager = (ActivityManager)
						context.getSystemService(Context.ACTIVITY_SERVICE);
				live = new LiveProjects(sessions, QUEUE, main::post,
						main::postDelayed, OpenProject.budget(
								manager.getMemoryClass() * 1024L * 1024));
			}
			return live;
		}
	}

	// Its files stay, and so do its drafts until the project is opened again
	// and they are saved or discarded.
	public void remove(String id, Callback<Boolean> done) {
		QUEUE.execute(() -> {
			Locator locator = sessions.locator(id);
			if (locator != null && locator.kind() == Kind.TREE) {
				SafProjects.releaseGrant(context.getContentResolver(),
						Uri.parse(locator.value()));
			}
			boolean removed = sessions.remove(id);
			if (id.equals(examplesId)) {
				examplesId = null;
			}
			main.post(() -> done.done(removed));
		});
	}

	/**
	 * After what was asked of its project before, so that it is one storage
	 * operation of its own. Its project sees the change once it looks again,
	 * as with any change made elsewhere.
	 */
	public void change(String id, Change change,
			Callback<ProjectStore.Change> done) {
		QUEUE.execute(() -> {
			ProjectStore.Change made = change.make(files(id));
			main.post(() -> done.done(made));
		});
	}

	// On the queue only: in a Change, or as the destination of copyTo.
	// Files that cannot be reached refuse every change.
	public ProjectStore files(String id) {
		SafProjects.Opened opened = openFiles(id);
		return opened != null && opened.files() != null
				? opened.files()
				: new ProjectStore() {
					@Override
					public Read read(ProjectPath path) {
						return new Failed("it cannot be opened");
					}
				};
	}

	// Off the main thread; null for an id that names none.
	public SafProjects.Opened openFiles(String id) {
		Locator locator = sessions.locator(id);
		return locator != null ? openStore(locator) : null;
	}

	// The examples, assets of the app, open here beside examples(), and the
	// shaders of Community from what is kept of them; every other folder and
	// document as SafProjects opens it.
	private SafProjects.Opened openStore(Locator locator) {
		if (locator.kind() == Kind.COMMUNITY) {
			return community().files(locator);
		}
		return locator.kind() == Kind.EXAMPLES
				? new SafProjects.Opened(AssetProjectFiles.of(
						context.getAssets(), locator.value()), null, null)
				: SafProjects.open(context, locator);
	}

	// On the queue.
	private void openNew(Locator locator, Callback<Opened> done) {
		// Before a session is found for the library's folder: a redo finished
		// here gives the old one to the folder that was put aside.
		String barrier = locator != null && locator.equals(libraryLocator())
				? guarded(() -> library().finishRedo(this::relocated),
						problem -> problem)
				: null;
		if (barrier != null) {
			main.post(() -> done.done(new Opened(null, null, barrier)));
			return;
		}
		String[] description = locator != null
				? SafProjects.describe(context, locator)
				: null;
		String id = description != null ? sessions.open(locator) : null;
		if (id == null || !sessions.remember(id, description[0],
				description[1], System.currentTimeMillis())) {
			main.post(() -> done.done(new Opened(null, null,
					"this folder cannot be opened")));
		} else {
			main.post(() -> look(id, done));
		}
	}
}
