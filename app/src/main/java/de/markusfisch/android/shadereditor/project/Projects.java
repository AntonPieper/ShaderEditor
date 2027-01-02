package de.markusfisch.android.shadereditor.project;

import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.provider.OpenableColumns;

import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.community.CommunityOpening;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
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

	// problem says why it is closed. part: for a folder or file of the
	// library opened where it already is, its path there, "" for the root.
	public record Opened(String id, OpenProject project, Said problem,
			String part) {
		public Opened(String id, OpenProject project, Said problem) {
			this(id, project, problem, null);
		}
	}

	public interface LibraryWork<T> {
		T run(Library library);
	}

	public interface Failure<T> {
		T of(String problem);
	}

	/** The folder of the assets with the examples. */
	public static final String EXAMPLES = "examples";
	// Where a copy of a shader somebody else made is put together; the
	// app's own, on the disk of the library.
	private static final String COPYING = "copying";
	private static final String COMMUNITY = "community";
	public static final String NO_MEMORY = "it does not fit into memory";
	private static final long COMMUNITY_CACHE = 20L << 20;
	// The one queue every project of the process works on storage on.
	private static final Executor QUEUE =
			Executors.newSingleThreadExecutor();
	// Keeps what shaders were, so that no save waits for it.
	private static final ExecutorService KEEPING =
			Executors.newSingleThreadExecutor(task -> {
				Thread thread = new Thread(task);
				thread.setPriority(Thread.MIN_PRIORITY);
				return thread;
			});
	// Of each store by its folder. On the queue.
	private static final Map<String, VersionKeeper> VERSIONS =
			new HashMap<>();
	private static final Executor READER =
			Executors.newSingleThreadExecutor();
	// Reads what was chosen to be opened: a provider that does not answer
	// holds up nothing else.
	private static final Executor OPENING = Executors.newCachedThreadPool();
	private static LiveProjects live;
	private static Shelf shelf;
	// Listed once a process under that name, until removed. On the queue.
	private static String examplesId;
	private static String examplesName;
	// Whether what the process before left was removed. On the queue.
	private static boolean swept;
	// Once an opening of it told. Written on main.
	private static volatile String libraryId;
	// How many ZIPs this process read. On main.
	private static int unzips;
	// How many updates it wrote. On the queue.
	private static int updates;

	// The file at path of the project with the session id; single: of a
	// project of that one file.
	public record Shown(String id, ProjectPath path, boolean single) {
	}

	private final Context context;
	private final ProjectSessions sessions;
	private final Handler main = new Handler(Looper.getMainLooper());
	private volatile Callback<Copies.On> onWallpaper = on -> {
	};
	private volatile Callback<Said> onStays = why -> {
	};

	public Projects(Context context) {
		this.context = context.getApplicationContext();
		sessions = new ProjectSessions(
				new File(context.getNoBackupFilesDir(), "projects"));
	}

	// Use them off the main thread.
	public ProjectSessions sessions() {
		return sessions;
	}

	// From ACTION_OPEN_DOCUMENT_TREE: keep its grant, start or find its
	// session, and list it among the recent projects. A folder of the
	// library opens where it already is.
	public void openTree(Uri tree, int resultFlags, Callback<Opened> done) {
		QUEUE.execute(() -> {
			Locator locator = SafProjects.locate(context, tree);
			if (openOwn(locator, locator, done)) {
				return;
			} else if (locator != null && locator.kind() == Kind.TREE) {
				SafProjects.keepGrant(context.getContentResolver(), tree,
						resultFlags);
			}
			openNew(locator, done);
		});
	}

	// Where it has its home; false when it has none. On the queue.
	private boolean openOwn(Locator picked, Locator old,
			Callback<Opened> done) {
		String home = home(sessions, picked, old, library().folder());
		if (home == null) {
			return false;
		}
		main.post(() -> openLibrary(opened -> done.done(new Opened(
				opened.id(), opened.project(), opened.problem(), home))));
		return true;
	}

	// The path of what is picked in the library, "" for its root; null for
	// what opens as a project of its own: what is elsewhere, and what
	// an earlier build's project is over, located at old, while that has
	// unsaved text, which nothing else leads to once it is not listed.
	static String home(ProjectSessions sessions, Locator picked, Locator old,
			File library) {
		String path = partOf(picked, library);
		String own = path != null && !path.isEmpty()
				? sessions.find(old)
				: null;
		return path == null || own != null && sessions.holdsText(own)
				? null
				: path;
	}

	// The path of what is located in folder, "" for folder itself; null when
	// it is not in it.
	static String partOf(Locator locator, File folder) {
		return locator != null && locator.kind() == Kind.DIRECTORY
				? below(folder, new File(locator.value()))
				: null;
	}

	/**
	 * Return the path of file in folder, "" for folder itself, as the file
	 * system resolves both, or null when it is not in folder.
	 */
	static String below(File folder, File file) {
		try {
			File in = folder.getCanonicalFile();
			String path = "";
			for (File f = file.getCanonicalFile(); f != null;
					f = f.getParentFile()) {
				if (f.equals(in)) {
					return path;
				}
				String name = Normalizer.normalize(f.getName(),
						Normalizer.Form.NFC);
				path = path.isEmpty() ? name : name + "/" + path;
			}
		} catch (IOException e) {
			// Not known to be in it.
		}
		return null;
	}

	// As a project of that one file, which runs whatever its name; a file of
	// the library in the library.
	public void openDocument(Uri uri, int resultFlags,
			Callback<Opened> done) {
		QUEUE.execute(() -> {
			Locator document = new Locator(Kind.DOCUMENT, uri.toString());
			if (!openOwn(SafProjects.locateDocument(context, uri), document,
					done)) {
				SafProjects.keepGrant(context.getContentResolver(), uri,
						resultFlags);
				openNew(document, done);
			}
		});
	}

	/** The name of a ZIP as its provider says it, or null; zip: it is one. */
	public record Named(String name, boolean zip) {
	}

	/** Tell uri by its first bytes, whatever its name. */
	public void name(Uri uri, Callback<Named> done) {
		OPENING.execute(() -> {
			ContentResolver resolver = context.getContentResolver();
			String name = displayName(resolver, uri);
			boolean zip = false;
			try (InputStream in = resolver.openInputStream(uri)) {
				byte[] head = in != null
						? DirectoryProjectFiles.head(in, 4)
						: new byte[0];
				zip = head.length == 4 && head[0] == 'P' &&
						head[1] == 'K' && (head[2] == 3 && head[3] == 4 ||
						head[2] == 5 && head[3] == 6);
			} catch (IOException | RuntimeException e) {
				// Who opens it is told why.
			}
			Named named = new Named(name, zip);
			main.post(() -> done.done(named));
		});
	}

	/**
	 * What the provider of uri calls it, or null. It asks another app: never
	 * on the main thread.
	 */
	@Nullable
	public static String displayName(ContentResolver resolver, Uri uri) {
		String name = column(resolver, uri, OpenableColumns.DISPLAY_NAME);
		if (name == null) {
			// Android 6 has no display name for a file of MediaStore's
			// files, only its path, which is read for the name alone.
			String path = column(resolver, uri, "_data");
			name = path != null
					? path.substring(path.lastIndexOf('/') + 1)
					: null;
		}
		return name != null && !name.trim().isEmpty() ? name : null;
	}

	/** As {@link #displayName}: its bytes, or 0 where nobody says. */
	public static long size(ContentResolver resolver, Uri uri) {
		String size = column(resolver, uri, OpenableColumns.SIZE);
		return size != null && size.matches("[0-9]{1,18}")
				? Long.parseLong(size) : 0;
	}

	// Each is asked alone: a provider may refuse a column it lacks.
	@Nullable
	private static String column(ContentResolver resolver, Uri uri,
			String column) {
		try (Cursor cursor = resolver.query(uri, new String[]{column}, null,
				null, null)) {
			int at = cursor != null && cursor.moveToFirst()
					? cursor.getColumnIndex(column)
					: -1;
			return at < 0 ? null : cursor.getString(at);
		} catch (RuntimeException e) {
			return null;
		}
	}

	/**
	 * Read the ZIP at uri, called name unless its provider says another,
	 * which named gets, to {@link #unpack} it; done gets why it cannot be,
	 * or null. {@link #discard} it in the end.
	 */
	public Unzip unzip(Uri uri, String name, String untitled,
			Callback<String> named, Callback<Boolean> peeked,
			Callback<Said> done) {
		File folder = Leftovers.staging(context);
		String own = Process.myPid() + "-";
		Unzip zip = new Unzip(new File(folder, own + unzips++));
		OPENING.execute(() -> {
			Said problem = guarded(() -> {
				String told = displayName(context.getContentResolver(), uri);
				if (told != null) {
					main.post(() -> named.done(told));
				}
				boolean state = carriesState(context.getContentResolver(), uri);
				main.post(() -> peeked.done(state));
				Said refusal = refusal(context.getContentResolver(), uri);
				if (refusal == null && state) {
					refusal = lacksRoom(context.getContentResolver(), uri,
							context.getNoBackupFilesDir().getUsableSpace(),
							zip);
				}
				if (refusal != null) {
					return refusal;
				}
				try (InputStream in = context.getContentResolver()
						.openInputStream(uri)) {
					if (in == null) {
						return Said.of(Said.Kind.NOT_OPENED_FILE);
					}
					Said read = zip.read(in, told != null ? told : name,
							untitled);
					// What it wrote after it was discarded.
					if (zip.isCancelled()) {
						zip.discard();
					}
					return read;
				} catch (IOException e) {
					return Said.of(Said.Kind.NOT_READ_FILE, Said.words(e));
				}
			}, Projects::said);
			main.post(() -> done.done(problem));
		});
		return zip;
	}

	/** Keep what zip, as which something was shared, holds of the library. */
	public void shared(File zip) {
		Unzip read = new Unzip(new File(Leftovers.staging(context),
				Process.myPid() + "-" + unzips++));
		OPENING.execute(() -> {
			// A save does not wait for that.
			read.readShared(zip);
			QUEUE.execute(() -> {
				try {
					read.keepShared(library());
				} catch (IOException | RuntimeException | OutOfMemoryError e) {
					// Nobody is told: an answer is asked about more.
				}
			});
		});
	}

	// Whether the ZIP at uri says that it carries a state. Off the main
	// thread.
	private static boolean carriesState(ContentResolver resolver, Uri uri) {
		try (ParcelFileDescriptor file = resolver.openFileDescriptor(uri, "r");
				FileInputStream in = file != null
						? new FileInputStream(file.getFileDescriptor())
						: null) {
			return in != null && Unzip.carriesState(in.getChannel());
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	// See Unzip.lacksRoom; zip is told its size. Off the main thread.
	private static Said lacksRoom(ContentResolver resolver, Uri uri,
			long free, Unzip zip) {
		try (ParcelFileDescriptor file = resolver.openFileDescriptor(uri, "r");
				FileInputStream in = file != null
						? new FileInputStream(file.getFileDescriptor())
						: null) {
			if (in == null) {
				return null;
			}
			zip.setSize(in.getChannel().size());
			return Unzip.lacksRoom(in.getChannel(), free);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Where a shared state went: entry runs in the folder key. */
	public record Arrival(String key, ProjectPath entry,
			Map<String, KeptStore.Value> values, boolean added,
			Said problem) {
	}

	/**
	 * Find the shader the state of zip, once it was read, belongs to, or add
	 * it to the library. library is the key of that.
	 */
	public void arrive(Unzip zip, String library, Callback<Arrival> done) {
		QUEUE.execute(() -> {
			// Cancelled before it came to the library: nothing is added.
			StateArrival.Place place = zip.isCancelled()
					? new StateArrival.Place(false, null, null, false, null)
					: guarded(() -> StateArrival.place(
							zip.archive(), library(),
							examplesId != null ? AssetProjectFiles.of(
									context.getAssets(), EXAMPLES) : null),
							problem -> new StateArrival.Place(false, null,
									null, false, Said.reason(problem)));
			String key = place.examples() ? examplesId : library;
			main.post(() -> done.done(new Arrival(key, place.entry(),
					place.values(), place.added(), place.problem())));
		});
	}

	// What is known of a ZIP before it is unpacked, see Unzip.refusal. A
	// provider that gives no file is left to the reading.
	public static Said refusal(ContentResolver resolver, Uri uri) {
		try (ParcelFileDescriptor file = resolver.openFileDescriptor(uri, "r");
				FileInputStream in = file != null
						? new FileInputStream(file.getFileDescriptor())
						: null) {
			return in != null ? Unzip.refusal(in.getChannel()) : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	public void discard(Unzip zip) {
		zip.cancel();
		OPENING.execute(zip::discard);
	}

	/**
	 * Write zip, once it was read, into a new folder of in, the root when
	 * null, of the folder opened before with id. Each file is a storage
	 * operation of its own, so nothing waits for all of them; written gets
	 * how many there are.
	 *
	 * @param reserved names the new folder may not have
	 */
	public void unpack(Unzip zip, String id, ProjectPath in,
			Collection<String> reserved, Callback<Integer> written,
			Callback<Unzip.Result> done) {
		boolean own = isLibrary(id);
		QUEUE.execute(() -> {
			Library library = own ? library() : null;
			List<String> taken = new ArrayList<>(reserved);
			// Unsaved text of a folder that is gone would be text of the
			// new one.
			String above = in != null ? in + "/" : "";
			for (ProjectPath path : sessions.unsaved(id)) {
				if (path.toString().startsWith(above)) {
					taken.add(path.toString().substring(above.length())
							.split("/")[0]);
				}
			}
			zip.recordIn(store(id));
			step(zip.into(files(id), in, taken,
					own ? library::enter : () -> null,
					own ? qualities -> library.settings().adopt(qualities,
							null) : null,
					new Unzip.Unfinished(unfinished(), id)), written, done);
		});
	}

	/**
	 * unkept: the copy stands, why without something kept beside it: a
	 * state, a chosen value, its quality or its frame limit.
	 */
	public record Beside(Said problem, Said unkept) {
	}

	/**
	 * Save a copy of the file or folder at from of the project with key
	 * beside it, at to, see {@link OpenProject.Moment#copyBeside}. In the
	 * library it draws as large and as often as what it is a copy of.
	 */
	public void copyBeside(OpenProject.Moment moment, String key,
			ProjectPath from, ProjectPath to, boolean folder,
			Builtins builtins, Callback<Beside> done) {
		boolean own = isLibrary(key);
		OpenProject project = moment.project();
		var copied = new Journal.Move(from, to);
		boolean writable = project.storage().access() !=
				OpenProject.Access.READ_ONLY;
		Set<ProjectPath> unsaved = project.unsaved();
		// What each shader in the copy has chosen; only what the one that
		// runs chose is written into the text, as another's would change
		// every shader that reads the same file.
		Map<ProjectPath, Map<Control.Key, double[]>> chosen =
				new LinkedHashMap<>();
		OwnNumbers.Source source = (files, entry) -> {
			PictureStore store = store(project.id());
			if (store == null) {
				return OwnNumbers.NONE;
			}
			for (ProjectPath shader : ChosenValues.shaders(store, copied)) {
				if (!shader.equals(entry)) {
					chosen.put(shader, OwnNumbers.of(store, files, shader,
							writable, unsaved, builtins).values());
				}
			}
			if (entry == null) {
				return OwnNumbers.NONE;
			}
			OwnNumbers numbers = OwnNumbers.of(store, files, entry, writable,
					unsaved, builtins);
			chosen.put(entry, numbers.values());
			return numbers;
		};
		moment.copyBeside(() -> files(key), from, to, folder, source,
				new Unzip.Unfinished(unfinished(), key), problem -> {
					if (problem != null) {
						done.done(new Beside(problem, null));
						return;
					}
					QUEUE.execute(() -> {
						Said lost = keepStates(key, from, to);
						Said unchosen = keepChosen(store(key), files(key),
								copied::moved, chosen, builtins);
						if (lost == null) {
							lost = unchosen;
						}
						Said unkept = lost;
						main.post(() -> {
							if (!own) {
								done.done(new Beside(null, unkept));
								return;
							}
							copyLooks(from, to, unlooked -> done.done(
									new Beside(null, unlooked != null
											? unlooked : unkept)));
						});
					});
				});
	}

	// What the text of a copy does not say, as of a shader that does not
	// run, is kept for the copy as it was for the one it is of. The speed
	// stays the author's (SPEC 3.3 rule 7). Returns why not, or null.
	private Said keepChosen(PictureStore store, ProjectFiles files,
			KeptStore.Places at,
			Map<ProjectPath, Map<Control.Key, double[]>> chosen,
			Builtins builtins) {
		Said problem = null;
		for (Map.Entry<ProjectPath, Map<Control.Key, double[]>> shader :
				chosen.entrySet()) {
			if (shader.getValue().isEmpty()) {
				continue;
			}
			ProjectPath to = at.of(shader.getKey());
			Map<Control.Key, double[]> values = new HashMap<>();
			for (Map.Entry<Control.Key, double[]> value :
					shader.getValue().entrySet()) {
				if (!value.getKey().constant().equals(Control.TIME)) {
					values.put(new Control.Key(at.of(value.getKey().file()),
							value.getKey().constant()), value.getValue());
				}
			}
			Said refused = guarded(() -> ChosenValues.keep(store, to,
					PassGraph.discover(new CapturedFiles(files,
							ProjectLimits.DEFAULT), to, ProjectLimits.DEFAULT,
							builtins).controls, values),
					Projects::said);
			if (problem == null) {
				problem = refused;
			}
		}
		return problem;
	}

	// A copy of all of the folder of id, entry at runs in library, has only
	// entry's numbers in its text: what every other shader chose is kept
	// beside it. Returns why not, or null; the copy stands by then.
	private Said keepOthers(String id, ProjectFiles files, ProjectPath entry,
			Library library, ProjectPath runs, Builtins builtins) {
		return guarded(() -> {
			Map<ProjectPath, Map<Control.Key, double[]>> chosen =
					new LinkedHashMap<>();
			PictureStore store = store(id);
			if (store != null) {
				for (ProjectPath shader : ChosenValues.shaders(store, null)) {
					if (!shader.equals(entry)) {
						chosen.put(shader, OwnNumbers.of(store, files, shader,
								false, Set.of(), builtins).values());
					}
				}
			}
			return keepChosen(library.store(), library.files(),
					under(entry, runs), chosen, builtins);
		}, problem -> Said.of(Said.Kind.CHOSEN_NOT_KEPT));
	}

	// On the queue: what the shaders at and under from keep, for their
	// copies at to. Returns why not, or null.
	private Said keepStates(String id, ProjectPath from, ProjectPath to) {
		return stateKept(() -> {
			KeptStore kept = kept(id);
			if (kept != null) {
				kept.copyBeside(from, to);
			}
		});
	}

	private interface StateCopy {
		void run() throws IOException;
	}

	// The files are copied by then, so nothing it throws may say that they
	// are not.
	private static Said stateKept(StateCopy copy) {
		try {
			copy.run();
			return null;
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			return Said.of(Said.Kind.STATE_NOT_KEPT);
		}
	}

	/** A shader that came in a ZIP. */
	public record Came(String key, ProjectPath folder) {
	}

	private interface Look<T> {
		T in(String key, PictureStore store) throws IOException;
	}

	// In the library first, then in the places opened last.
	private <T> T look(Look<T> look) {
		List<String> keys = new ArrayList<>();
		keys.add(libraryId);
		for (Recent place : places()) {
			keys.add(place.id());
		}
		for (String key : keys) {
			T found = guarded(() -> {
				PictureStore store = key != null ? store(key) : null;
				try {
					return store != null && ZipRecord.any(store)
							? look.in(key, store) : null;
				} catch (IOException e) {
					return null;
				}
			}, why -> null);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	/** done gets what came in a ZIP called name, or null. */
	public void came(String name, Callback<Came> done) {
		came(ZipRecord.called(name), done);
	}

	/** The same of zip, once it was read, whatever it is called. */
	public void came(Unzip zip, Callback<Came> done) {
		came(zip.record(), done);
	}

	private void came(ZipRecord zip, Callback<Came> done) {
		OPENING.execute(() -> {
			Came came = zip == null ? null : look((key, store) -> {
				ZipRecord of = zip.find(store, files(key));
				return of != null ? new Came(key, of.folder()) : null;
			});
			main.post(() -> done.done(came));
		});
	}

	/** done gets the shader of which zip, once read, is a version, or null. */
	public void find(Unzip zip, Builtins builtins, Callback<ZipFound> done) {
		QUEUE.execute(() -> {
			ZipFound found = found(zip, builtins);
			main.post(() -> done.done(found));
		});
	}

	private ZipFound found(Unzip zip, Builtins builtins) {
		Map<String, Said> half = endUpdates(builtins);
		ZipFound found = zip.record() == null ? null : look((key, store) -> {
			ZipFound of = ZipFound.of(key, store, files(key), zip.record(),
					builtins);
			return of != null && libraryLocator().equals(
					sessions.locator(key)) ? of.shownBy(copies(0)) : of;
		});
		// What is half there is nothing to compare with.
		Said why = found == null ? null : half.containsKey("")
				? half.get("") : half.get(found.key());
		return why == null ? found : found.refused(why);
	}

	/**
	 * What became of an update. Written, where there is a writing, it is to
	 * be {@link #endUpdate ended}; else why says why not, or found is what
	 * it would do now.
	 */
	public record Updated(ZipFound found, Said why, ZipWriting writing) {
		/** Whether the wallpaper is updated too. */
		public boolean wallpaper() {
			return !writing.renewed.isEmpty() && notWallpaper() == null;
		}

		/** Why the wallpaper is not though it was to be, or null. */
		public Said notWallpaper() {
			return writing.notRenewed;
		}
	}

	/**
	 * Update what zip was found for, if that is still as it was shown.
	 *
	 * @param wallpaper the copies of it that the wallpaper has as well
	 */
	public void update(Unzip zip, ZipFound shown, boolean wallpaper,
			Builtins builtins, Callback<Updated> done) {
		QUEUE.execute(() -> {
			Updated updated = guarded(() -> {
				ZipFound now = found(zip, builtins);
				if (now == null || !shown.shows(now)) {
					return changed(shown, now);
				}
				File dir = new File(updates(), Process.myPid() + "-" +
						updates++);
				ProjectStore files = files(now.key());
				PictureStore store = store(now.key());
				try {
					ZipWriting writing = ZipWriting.of(dir, now.key(), store,
							files, now.update(), now.came(), zip,
							context.getNoBackupFilesDir().getUsableSpace());
					if (wallpaper) {
						writing.renew(wallpapers(builtins), now.copies());
					}
					Said why = writing.write(files, store);
					if (why != null) {
						writing.discard();
					}
					return new Updated(now, why, why == null ? writing
							: null);
				} catch (LibraryAdding.Refused e) {
					return new Updated(now, e.said(), null);
				}
			}, e -> new Updated(shown, said(e), null));
			main.post(() -> done.done(updated));
		});
	}

	/**
	 * Get the texts ready in which the user decides what shown asks, or, where
	 * choice is not null, take that side of clash. done gets what the update
	 * would do now, or why not.
	 */
	public void decide(Unzip zip, ZipFound shown, HalfUpdate.Clash clash,
			HalfUpdate.Choice choice, Builtins builtins,
			Callback<Updated> done) {
		QUEUE.execute(() -> {
			Updated decided = guarded(() -> {
				ZipFound now = found(zip, builtins);
				// Of two sides tapped quickly the second counts as well.
				if (now == null || (choice == null ? !shown.shows(now)
						: !now.key().equals(shown.key()) ||
						!now.folder().equals(shown.folder()) ||
						!now.has(clash))) {
					return changed(shown, now);
				}
				try {
					ProjectStore files = files(now.key());
					now.update().half().write(files, now.clashes());
					if (choice != null) {
						HalfUpdate.choose(files, now.folder(), clash.file(),
								clash.yours(), choice);
					}
					return new Updated(found(zip, builtins), null, null);
				} catch (LibraryAdding.Refused e) {
					return new Updated(now, e.said(), null);
				}
			}, e -> new Updated(shown, said(e), null));
			main.post(() -> done.done(decided));
		});
	}

	private static Updated changed(ZipFound shown, ZipFound now) {
		return new Updated(now, now != null ? now.why() : Said.of(
				Said.Kind.CHANGED_SINCE, shown.folder().toString()), null);
	}

	/** Take updated back, which ends it; done gets why not, or null. */
	public void undo(Updated updated, Callback<Said> done) {
		changeStore(updated.found().key(), store -> updated.writing().undo(
				files(updated.found().key()), store), done);
		endUpdate(updated);
	}

	/** It is not taken back any more. */
	public void endUpdate(Updated updated) {
		QUEUE.execute(updated.writing()::discard);
	}

	private File updates() {
		return new File(context.getNoBackupFilesDir(), "zip-updates");
	}

	// Go on with what was cut off; what this process wrote whole can be taken
	// back still. Returns why one cannot be finished, by its session, "" where
	// that is not known.
	private Map<String, Said> endUpdates(Builtins builtins) {
		Map<String, Said> half = new LinkedHashMap<>();
		File[] dirs = updates().listFiles();
		for (File dir : dirs != null ? dirs : new File[0]) {
			String[] of = {""};
			Said why = dir.getName().startsWith(
					Process.myPid() + "-") && !ZipWriting.isHalf(dir)
					? null : guarded(() ->
					ZipWriting.resume(dir, new ZipWriting.Stores() {
						@Override
						public ProjectStore files(String key) {
							of[0] = key;
							return sessions.locator(key) != null
									? Projects.this.files(key) : null;
						}

						@Override
						public PictureStore store(String key) {
							return Projects.this.store(key);
						}
					}, wallpapers(builtins)), Projects::said);
			if (why != null) {
				half.put(of[0], why);
			}
		}
		return half;
	}

	/** tell gets where the wallpaper changed along with an update. */
	public void setOnWallpaper(Callback<Copies.On> tell) {
		onWallpaper = tell;
	}

	private ZipWriting.Wallpapers wallpapers(Builtins builtins) {
		return new ZipWriting.Wallpapers() {
			@Override
			public WallpaperSnapshots of(Copies.On on) {
				return on == Copies.On.LOCK ? lockScreen() : wallpaper();
			}

			@Override
			public Said install(Copies.On on, ProjectPath file) {
				Library library = library();
				return guarded(() -> Projects.this.install(of(on),
						library.prepareSaved(file, builtins), file,
						library.settings().quality(file),
						library.settings().frameRateLimit(file), file, null,
						savedNumbers(builtins), null), Projects::said);
			}

			@Override
			public void changed(Copies.On on) {
				main.post(() -> onWallpaper.done(on));
			}

			@Override
			public void stays(Said why) {
				main.post(() -> onStays.done(Said.of(
						Said.Kind.WALLPAPER_NOT_SET, why)));
			}
		};
	}

	/**
	 * Remove what zip was written into last, when nobody wants it any more
	 * after its last step; done gets whether all of it is gone.
	 */
	public void takeBack(Unzip zip, Callback<ProjectStore.Change> done) {
		OPENING.execute(() -> {
			ProjectStore.Change gone = zip.undo();
			main.post(() -> done.done(gone));
		});
	}

	// On the queue; the next step waits its turn there. What a failed one
	// made is removed beside it.
	private void step(Unzip.Writing writing, Callback<Integer> written,
			Callback<Unzip.Result> done) {
		Unzip.Result result = writing.step();
		if (writing.isFailed()) {
			OPENING.execute(() -> {
				Unzip.Result undone = writing.undone();
				main.post(() -> done.done(undone));
			});
			return;
		}
		int count = writing.written();
		main.post(() -> {
			if (result != null) {
				done.done(result);
			} else {
				written.done(count);
			}
		});
		if (result == null) {
			QUEUE.execute(() -> step(writing, written, done));
		}
	}

	// Of notes, one for each folder being made.
	private File unfinished() {
		return new File(context.getNoBackupFilesDir(), "unfinished");
	}

	/**
	 * Remove what a process that ended left of a ZIP it unpacked or a
	 * folder it copied. Before this one makes any. stays gets why something
	 * could not be removed, once for each, and why the wallpaper did not come
	 * along with an update that is finished then or later.
	 */
	public void sweepUnzips(Builtins builtins, Callback<Said> stays) {
		onStays = stays;
		QUEUE.execute(() -> {
			if (!swept) {
				swept = true;
				for (Said half : endUpdates(builtins).values()) {
					main.post(() -> stays.done(half));
				}
				// Listed here, before this process makes any; each removed
				// beside the queue and the others, as a provider may not
				// answer.
				for (File note : Unzip.Unfinished.notes(unfinished())) {
					OPENING.execute(() -> {
						Said why = guarded(() -> Unzip.Unfinished.sweep(note,
								id -> sessions.locator(id) != null
										? files(id) : null), problem -> null);
						if (why != null) {
							main.post(() -> stays.done(why));
						}
					});
				}
			}
		});
	}

	// Like a folder the picker granted.
	public void openDirectory(File dir, Callback<Opened> done) {
		QUEUE.execute(() -> openNew(directory(dir), done));
	}

	// Made when it is not there.
	public void openLibrary(Callback<Opened> done) {
		QUEUE.execute(() -> {
			File folder = library().folder();
			folder.mkdirs();
			main.post(() -> openDirectory(folder, opened -> {
				if (opened.id() != null) {
					libraryId = opened.id();
				}
				done.done(opened);
			}));
		});
	}

	// What is listed as opened from elsewhere, the one opened last first.
	// Off the main thread.
	public List<Recent> places() {
		return places(sessions.recent(), libraryLocator());
	}

	static List<Recent> places(List<Recent> recent, Locator library) {
		List<Recent> places = new ArrayList<>();
		for (Recent session : recent) {
			Locator locator = session.locator();
			if (locator.kind() != Kind.DATABASE &&
					locator.kind() != Kind.EXAMPLES &&
					locator.kind() != Kind.COMMUNITY &&
					!locator.equals(library) && !isSpent(session, library)) {
				places.add(session);
			}
		}
		return places;
	}

	// What the project open last showed, to show it again; null when there is
	// none. Off the main thread.
	public Shown lastShown() {
		return lastShown(sessions, libraryLocator());
	}

	static Shown lastShown(ProjectSessions sessions, Locator library) {
		String id = sessions.last();
		Recent session = id != null ? sessions.recent(id) : null;
		ProjectPath path = id != null ? sessions.shown(id) : null;
		return path == null || session != null && isSpent(session, library)
				? null
				: new Shown(id, path, sessions.locator(id).kind() ==
						Kind.DOCUMENT);
	}

	// Opened over a folder or file of the app's own storage before those
	// opened where they are, and without unsaved text: nothing leads to it
	// anymore. One with unsaved text stays, and nothing of either is deleted.
	private static boolean isSpent(Recent session, Locator library) {
		Locator locator = session.locator();
		return !session.unsaved() && !locator.equals(library) &&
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
		community(fetched, true, done);
	}

	/** See {@link CommunityShaders#versions}. On main. */
	public void communityVersions(Index.Shader shader,
			Consumer<CommunityShaders.Versions> done) {
		ask(community -> community.versions(shader), done);
	}

	/** See {@link CommunityShaders#reopen}. On main. */
	public void communityReopen(String session, Consumer<Shown> done) {
		ask(community -> community.reopen(session), done);
	}

	private interface Question<T> {
		T ask(CommunityShaders community);
	}

	// Community on the queue, after what was typed a moment ago is written;
	// done gets the answer on main.
	private <T> void ask(Question<T> question, Consumer<T> done) {
		live().persist();
		QUEUE.execute(() -> {
			T answer = question.ask(community());
			main.post(() -> done.accept(answer));
		});
	}

	/** See {@link CommunityShaders#held}. On main. */
	public void communityHeld(List<Index.Shader> shaders,
			Consumer<List<CommunityShaders.Versions>> done) {
		ask(community -> community.held(shaders), done);
	}

	/** See {@link CommunityShaders#remove}. On main. */
	public void communityRemove(List<CommunityShaders.Versions> going,
			Consumer<List<Index.Shader>> done) {
		Set<String> open = live().ids();
		ask(community -> community.remove(going, open), done);
	}

	/**
	 * Lets the shaders of Community kept beyond {@link Shelf#SHADERS} go,
	 * once one was fetched with no session. On main.
	 */
	public void trimCommunity() {
		Set<String> open = live().ids();
		QUEUE.execute(() -> community().trim(open));
	}

	private void community(Site.Fetched fetched, boolean show,
			CommunityOpening.Kept done) {
		Set<String> open = live().ids();
		QUEUE.execute(() -> {
			try {
				Shown shown = community().open(fetched, open, show);
				main.post(() -> done.done(shown, null));
			} catch (Site.Failure e) {
				main.post(() -> done.done(null, e));
			}
		});
	}

	/**
	 * Save a copy of paths of a read-only folder in the library, where
	 * {@link Library#places} says, with the text each had at moment; a file
	 * the library has already is used as it is. A copy that fails halfway
	 * is removed again. Entry is the file that runs, shown the one in the
	 * editor; each comes back at its place, a kept file at its own. The
	 * file that runs keeps looks, so its first frame has them; when they
	 * cannot be written the copy stands and problem says so.
	 */
	public void saveCopy(OpenProject.Moment moment, ProjectPath entry,
			ProjectPath shown, Collection<ProjectPath> paths, Looks looks,
			Builtins builtins, Callback<Library.Copied> done) {
		OwnNumbers.Source source = numbers(moment.project(), builtins);
		String name = moment.project().name();
		String root = isLibrary(moment.project().id())
				? null : name != null ? name : entry.getFileName();
		QUEUE.execute(() -> {
			Library library = library();
			// A copy without what is chosen is none that was asked for.
			Said[] why = {Said.of(Said.Kind.NO_LIBRARY_LISTING)};
			OwnNumbers numbers = guarded(() -> moment.numbers(source, entry),
					problem -> {
						why[0] = Said.told(problem);
						return null;
					});
			Map<ProjectPath, ProjectPath> places = guarded(() ->
					numbers != null && library.enter() == null
							? library.places(entry,
									moment.project().mainFolder(entry),
									paths, root, numbers)
							: null, problem -> null);
			Library.Copy copy = places != null ? library.copy(places) : null;
			main.post(() -> {
				if (copy == null) {
					done.done(new Library.Copied(null, null, List.of(),
							List.of(), why[0]));
					return;
				}
				// Every path: those the library has are compared, not written.
				moment.copyTo(copy, paths, numbers, problems -> {
					Said failed = null;
					for (Map.Entry<ProjectPath, Said> problem :
							problems.entrySet()) {
						if (problem.getValue() != null) {
							failed = Said.of(Said.Kind.NAMED,
									problem.getKey().toString(),
									problem.getValue());
							break;
						}
					}
					if (failed == null) {
						QUEUE.execute(() -> {
							ProjectPath runs = places.get(entry);
							Said lost = keepStates(moment.project().id(),
									entry, library, runs,
									file -> places.containsKey(file)
											? places.get(file) : file);
							Said unlooked = guarded(() -> library.keepLooks(
									runs, looks.quality(),
									looks.frameRateLimit()),
									Projects::said);
							Said unkept = unlooked != null ? unlooked : lost;
							main.post(() -> done.done(new Library.Copied(runs,
									places.containsKey(shown)
											? places.get(shown) : shown,
									copy.copied(), copy.kept(), unkept)));
						});
						return;
					}
					// A copy that failed halfway leaves nothing.
					Said reason = failed;
					QUEUE.execute(() -> {
						Said left = guarded(copy::undo, Projects::said);
						main.post(() -> done.done(new Library.Copied(null,
								null, List.of(), copy.kept(), left != null
										? Said.of(Said.Kind.ALSO, reason, left)
										: reason)));
					});
				});
			});
		});
	}

	/**
	 * A shader somebody else made, or an example, as one answer: entry
	 * runs in zip, a ZIP fetched, or else in the folder opened before with
	 * key; name names its copy, and about says who made it, for the copy;
	 * null for an example. With a zip, key finds the session it was opened
	 * in before, if it was.
	 */
	public record Whole(String key, ZipProjectFiles zip, ProjectPath entry,
			String name, String about) {
	}

	/**
	 * Save a copy of whole: of a shader of Community every file of its ZIP,
	 * the licence and notices with them ({@link Library#copyWhole}), of an
	 * example what it reads ({@link Library#copyExample}). done gets where
	 * it runs in the library.
	 */
	public void copy(Whole whole, Builtins builtins,
			Callback<Library.Created> done) {
		QUEUE.execute(() -> {
			Library.Created made = guarded(() -> {
				try {
					Map<ProjectPath, byte[]> files = contents(whole, builtins);
					Library.Created copy = whole.zip() == null
							? library().copyExample(files, whole.entry(),
									whole.name())
							: library().copyWhole(new File(context.getFilesDir(),
									COPYING), files, whole.entry(), whole.about(),
									whole.name());
					ProjectPath runs = copy.path();
					// One that was open before may keep something.
					String id = sessionOf(whole);
					if (runs == null || id == null) {
						return copy;
					}
					Said lost = keepStates(id, whole.entry(), library(), runs,
							whole.zip() == null ? beside(whole.entry(), runs)
									: under(whole.entry(), runs));
					Said unchosen = whole.zip() == null ? null : keepOthers(
							id, whole.zip(), whole.entry(), library(), runs,
							builtins);
					return new Library.Created(runs,
							lost != null ? lost : unchosen);
				} catch (IOException e) {
					return new Library.Created(null, StoreProblem.said(e));
				}
			}, problem -> new Library.Created(null, problem));
			main.post(() -> done.done(made));
		});
	}

	/**
	 * Save a copy of a shader somebody else made, with the text each file
	 * had at moment, see {@link Library#bringIn}: every file of its ZIP,
	 * never a file of the library; about says who made it, name names it.
	 * Entry is the file that runs, shown the one in the editor; each comes
	 * back at its place in the copy, which copied lists as project has them.
	 * The file that runs keeps looks, as for {@link #saveCopy}.
	 */
	public void saveWhole(OpenProject.Moment moment, ProjectPath entry,
			ProjectPath shown, String about, String name, Looks looks,
			Builtins builtins, Callback<Library.Copied> done) {
		OwnNumbers.Source source = numbers(moment.project(), builtins);
		QUEUE.execute(() -> {
			Library library = library();
			File aside = new File(context.getFilesDir(), COPYING);
			ProjectStore out = guarded(() -> library.aside(aside),
					problem -> null);
			List<ProjectPath> copied =
					files(moment.project().id()) instanceof ZipProjectFiles zip
					? new ArrayList<>(zip.paths())
					: null;
			Said[] why = {Said.of(out == null
					? Said.Kind.NO_LIBRARY_LISTING
					: Said.Kind.SHADER_GONE)};
			OwnNumbers numbers = guarded(() -> moment.numbers(source, entry),
					problem -> {
						why[0] = Said.told(problem);
						return null;
					});
			main.post(() -> {
				if (out == null || copied == null || numbers == null) {
					done.done(new Library.Copied(null, null, List.of(),
							List.of(), why[0]));
					return;
				}
				moment.copyTo(out, copied, numbers, problems -> QUEUE.execute(() -> {
					Said failed = null;
					for (Map.Entry<ProjectPath, Said> problem :
							problems.entrySet()) {
						if (failed == null && problem.getValue() != null) {
							failed = Said.of(Said.Kind.NAMED,
									problem.getKey().toString(),
									problem.getValue());
						}
					}
					if (failed != null) {
						Library.clear(aside);
					}
					Library.Created made = failed != null
							? new Library.Created(null, failed)
							: guarded(() -> library.bringIn(aside, entry,
									about, name),
									problem -> new Library.Created(null,
											problem));
					ProjectPath runs = made.path();
					String id = moment.project().id();
					Said lost = runs == null ? null : keepStates(id, entry,
							library, runs, under(entry, runs));
					Said unchosen = runs == null ? null : keepOthers(id,
							files(id), entry, library, runs, builtins);
					if (lost == null) {
						lost = unchosen;
					}
					Said unlooked = runs == null ? made.problem() : guarded(
							() -> library.keepLooks(runs, looks.quality(),
									looks.frameRateLimit()),
							Projects::said);
					Said unkept = unlooked != null ? unlooked : lost;
					ProjectPath copy = runs == null ? null : ProjectPath.parse(
							runs.toString().substring(0, runs.toString()
									.length() - entry.toString().length()) +
									shown).value();
					main.post(() -> done.done(new Library.Copied(runs, copy,
							runs != null ? copied : List.of(), List.of(),
							unkept)));
				}));
			});
		});
	}

	// Where each file is in a copy that has all of them under a folder of
	// its own, entry at runs.
	private static KeptStore.Places under(ProjectPath entry, ProjectPath runs) {
		String top = runs.toString().substring(0,
				runs.toString().length() - entry.toString().length());
		return file -> ProjectPath.parse(top + file).value();
	}

	// Where each file is in a copy that keeps them as they lie beside
	// entry, which is at runs.
	private static KeptStore.Places beside(ProjectPath entry,
			ProjectPath runs) {
		String from = entry.getFolder().isEmpty() ? ""
				: entry.getFolder() + "/";
		String to = runs.getFolder().isEmpty() ? "" : runs.getFolder() + "/";
		return file -> file.equals(entry) ? runs
				: file.toString().startsWith(from) ? ProjectPath.parse(
						to + file.toString().substring(from.length())).value()
				: file;
	}

	// The copy at runs in library goes on with what entry of the project of
	// id keeps. Returns why not, or null.
	private Said keepStates(String id, ProjectPath entry, Library library,
			ProjectPath runs, KeptStore.Places at) {
		return stateKept(() -> {
			KeptStore from = kept(id);
			if (from != null) {
				PictureStore store = library.store();
				KeptStore to = new KeptStore(store.folder(), store);
				from.copyRunning(from.open(entry), to, to.open(runs), at);
			}
		});
	}

	// Of a ZIP all of it, of a folder what entry reads.
	private Map<ProjectPath, byte[]> contents(Whole whole, Builtins builtins)
			throws IOException {
		Map<ProjectPath, byte[]> files = new LinkedHashMap<>();
		if (store(whole) instanceof ZipProjectFiles zip) {
			OwnNumbers numbers = numbers(whole, builtins)
					.of(zip, whole.entry());
			for (ProjectPath path : zip.paths()) {
				files.put(path, numbers.into(path,
						((ProjectFiles.Content) zip.read(path)).bytes()));
			}
			return files;
		}
		for (Map.Entry<String, byte[]> file : read(whole, builtins).files()
				.entrySet()) {
			files.put(ProjectPath.parse(file.getKey()).value(),
					file.getValue());
		}
		return files;
	}

	/**
	 * Make whole what the wallpaper shows, at that quality and most frames
	 * a second, on on; done gets why not, or null.
	 */
	public void setWallpaper(Copies.On on, Whole whole, float quality, int frameRateLimit,
			Builtins builtins, Callback<Said> done) {
		boolean own = whole.zip() == null && isLibrary(whole.key());
		OwnNumbers.Source numbers = own ? savedNumbers(builtins)
				: (files, entry) -> numbers(whole, builtins).of(files, entry);
		changeWallpaper(() -> installed(on(on, to -> install(to,
				Preparation.prepare(
				store(whole), whole.entry(), ProjectLimits.DEFAULT, builtins),
				whole.entry(), quality, frameRateLimit,
				own ? whole.entry() : null, own ? null : whole.name(), numbers,
				own ? null : sessionOf(whole))), whole.entry(), own,
				own ? null : sessionOf(whole)), done);
	}

	/** What is shared of whole: its entry and what it reads. */
	public void share(Whole whole, Builtins builtins,
			OpenProject.Shared done) {
		QUEUE.execute(() -> {
			Sharing sharing = null;
			Said problem = null;
			try {
				sharing = read(whole, builtins);
			} catch (IOException e) {
				problem = StoreProblem.said(e);
			} catch (RuntimeException e) {
				problem = Said.caught(e);
			} catch (OutOfMemoryError e) {
				problem = Said.of(Said.Kind.OUT_OF_MEMORY);
			}
			Sharing shared = sharing;
			Said reason = problem;
			main.post(() -> done.done(shared, reason));
		});
	}

	private Sharing read(Whole whole, Builtins builtins) throws IOException {
		ProjectStore files = store(whole);
		return Sharing.of(files, whole.entry(), whole.entry(), builtins)
				.with(numbers(whole, builtins).of(files, whole.entry()));
	}

	/** The numbers chosen for what leaves project; on main. */
	public OwnNumbers.Source numbers(OpenProject project, Builtins builtins) {
		return numbers(project.id(), project.storage().access() !=
				OpenProject.Access.READ_ONLY, project.unsaved(), builtins);
	}

	private OwnNumbers.Source numbers(Whole whole, Builtins builtins) {
		return numbers(sessionOf(whole), false, Set.of(), builtins);
	}

	// The id of the folder whole was opened in, or null.
	private String sessionOf(Whole whole) {
		return whole.zip() == null ? whole.key()
				: sessions.find(new Locator(Kind.COMMUNITY, whole.key()));
	}

	// Of the folder id, null for none; asked on the queue.
	private OwnNumbers.Source numbers(String id, boolean writable,
			Set<ProjectPath> unsaved, Builtins builtins) {
		return (files, entry) -> {
			PictureStore store = id != null ? store(id) : null;
			return store != null
					? OwnNumbers.of(store, files, entry, writable, unsaved,
							builtins)
					: OwnNumbers.NONE;
		};
	}

	private ProjectStore store(Whole whole) {
		return whole.zip() != null ? whole.zip() : files(whole.key());
	}

	// The one place that knows, so that no screen keeps a copy to hold in
	// step. False until the library was opened once in this process. On main.
	public boolean isLibrary(String key) {
		return key != null && key.equals(libraryId);
	}

	// Whether key is the session of the examples, which are assets of the
	// app: what they hold never changes while it runs. On main.
	public boolean isExamples(String key) {
		return key != null && key.equals(examplesId);
	}

	// What the list of recents calls the place of the session id, null for
	// one that no list was read of. Reads nothing.
	public String shownName(String id) {
		return sessions.shownName(id);
	}

	// Null while isLibrary() is false for every key.
	public String libraryKey() {
		return libraryId;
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
					title, untitled, builtIn, picture),
					problem -> new Library.Created(null, problem));
			main.post(() -> done.done(created));
		});
	}

	// done gets what still could not be kept, or null.
	public void dressNewShader(ProjectPath path, byte[] builtIn,
			byte[] picture, Callback<Said> done) {
		change(() -> library().dress(path, builtIn, picture), done);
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
			Callback<Said> done) {
		change(() -> library().setQuality(path, quality),
				done);
	}

	// None for 0. The editor and the wallpaper draw it at most that fast.
	public void setFrameRateLimit(ProjectPath path, int limit,
			Callback<Said> done) {
		change(() -> library().setFrameRateLimit(path, limit), done);
	}

	// Both of from, for path too: a pass added draws as large and as often
	// as the shader it reads.
	public void copyLooks(ProjectPath from, ProjectPath path,
			Callback<Said> done) {
		change(() -> library().copyLooks(from, path), done);
	}

	// A file in the library's root, none when null.
	public void setTemplate(ProjectPath path, Callback<Said> done) {
		change(() -> library().setTemplate(path), done);
	}

	// Null for an id that names none. Off the main thread.
	public Previews previews(String id) {
		PictureStore store = store(id);
		return store != null ? Previews.of(store) : null;
	}

	/** As {@link #previews}: what its shaders keep. */
	public KeptStore kept(String id) {
		PictureStore store = store(id);
		return store != null ? new KeptStore(store.folder(), store) : null;
	}

	/** As {@link #previews}: what its shaders were. */
	public Versions versions(String id) {
		PictureStore store = store(id);
		return store != null ? new Versions(store.folder(), store) : null;
	}

	// On the queue; null for no store.
	private static VersionKeeper keeper(PictureStore store) {
		if (store == null) {
			return null;
		}
		String folder = store.folder().getPath();
		VersionKeeper keeper = VERSIONS.get(folder);
		if (keeper == null) {
			keeper = new VersionKeeper(store, new Versions(store.folder(),
					store), UniformTable.builtins(), KEEPING,
					System::currentTimeMillis);
			VERSIONS.put(folder, keeper);
		}
		return keeper;
	}

	// As install: problem, once entry became the wallpaper without one. On
	// the queue.
	private Said installed(Said problem, ProjectPath entry, boolean ofLibrary,
			String keptBy) {
		PictureStore store = ofLibrary ? library().store()
				: keptBy != null ? store(keptBy) : null;
		if (problem == null && store != null) {
			keeper(store).installed(() -> ofLibrary ? library().files()
					: files(keptBy), entry);
		}
		return problem;
	}

	// Any folder keeps the pictures of its shaders, in app data, never among
	// its files.
	public void setPreview(String id, ProjectPath path, String revision,
			byte[] png, Callback<Said> done) {
		changeStore(id, store -> Previews.put(store, path, revision, png),
				done);
	}

	/**
	 * The person opened the shader at path of the folder id now; it is one
	 * if text, unless null, can run.
	 */
	public void noteOpened(String id, ProjectPath path, Text text) {
		long now = System.currentTimeMillis();
		changeStore(id, store -> {
			if (text != null && !OpenProject.opensRunning(path, text)) {
				return null;
			}
			// The number of the last opening, of all folders.
			File last = new File(context.getFilesDir(), "opening");
			try {
				byte[] bytes = StateFile.read(last);
				long order = bytes != null && bytes.length == 8
						? Math.max(now, ByteBuffer.wrap(bytes).getLong() + 1)
						: now;
				return StateFile.replace(last, ByteBuffer.allocate(8)
						.putLong(order).array()) && store.enter() == null &&
						new OpenTimes(store.folder()).note(path,
								new OpenTimes.Time(now, order))
						? null : Said.reason("not kept");
			} catch (IOException e) {
				return Said.reason("not kept");
			}
		}, done -> {
		});
	}

	/** Forgets the opening only if its folder, being there, lacks the file. */
	public void forgetOpened(String id, ProjectPath path) {
		changeStore(id, store -> isGone(files(id), path) &&
				store.enter() == null &&
				new OpenTimes(store.folder()).follow(
						new Journal.Move(path, null))
				? null : Said.reason("not forgotten"), done -> {
		});
	}

	// A folder that is away or may not be read says nothing.
	private static boolean isGone(ProjectStore files, ProjectPath path) {
		files.forgetListings();
		String name = path.toString();
		while (true) {
			int slash = name.lastIndexOf('/');
			ProjectStore.Listing listing = files.list(slash < 0 ? null
					: ProjectPath.of(name.substring(0, slash)));
			if (listing instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					if (entry.name().equals(name.substring(slash + 1))) {
						return false;
					}
				}
				return true;
			} else if (listing != null || slash < 0) {
				return false;
			}
			// No folder there: the one above says whether it is gone.
			name = name.substring(0, slash);
		}
	}

	/**
	 * A shader opened before, with its folder's name and kind; site is what
	 * the site of Community calls one of it, else null.
	 */
	public record Seen(String id, ProjectPath path, long opened,
			long order, Kind kind, String name, String site, Shot shot) {
		/** Its picture where lastOpened was asked to read it, or null. */
		public byte[] png() {
			return shot instanceof Shot.Bytes bytes ? bytes.png() : null;
		}
	}

	/** The shaders opened, the one opened last first, of every folder. */
	public void lastOpened(Callback<List<Seen>> done) {
		lastOpened(0, done);
	}

	/**
	 * The same.
	 *
	 * @param read of how many the pictures are read now, for who shows them
	 *             at once
	 */
	public void lastOpened(int read, Callback<List<Seen>> done) {
		// After what was asked before, but no build waits for the reading.
		QUEUE.execute(() -> READER.execute(() -> {
			Locator library = libraryLocator();
			List<Seen> opened = new ArrayList<>();
			// Another app may have taken files of the library. A folder
			// opened from elsewhere is not asked for each list: what is
			// gone there goes when tapped.
			ProjectStore mine = library().files();
			for (Recent session : sessions.recent()) {
				PictureStore store = store(session.id());
				if (store == null) {
					continue;
				}
				Kind kind = session.locator().equals(library)
						? null : session.locator().kind();
				try {
					for (Map.Entry<ProjectPath, OpenTimes.Time> one :
							new OpenTimes(store.folder()).read().entrySet()) {
						// Deleted, though Undo can still bring it back.
						if (Asides.holds(one.getKey()) || kind == null &&
								isGone(mine, one.getKey())) {
							continue;
						}
						opened.add(new Seen(session.id(), one.getKey(),
								one.getValue().at(),
								one.getValue().order(), kind,
								session.shownName(), kind == Kind.COMMUNITY
										? session.location() : null, null));
					}
				} catch (IOException e) {
					// Of this folder none for now.
				}
			}
			Collections.sort(opened, (a, b) ->
					Long.compare(b.order, a.order));
			List<Seen> shown = new ArrayList<>();
			for (Seen one : opened.subList(0,
					Math.min(OpenTimes.MOST, opened.size()))) {
				// Its folder may have left the list meanwhile.
				PictureStore store = store(one.id);
				if (store == null) {
					continue;
				}
				Shot shot = Previews.of(store).shot(one.path);
				if (shot != null && shown.size() < read) {
					shot = Shot.of(shot.read());
				}
				shown.add(new Seen(one.id, one.path, one.opened, one.order,
						one.kind, one.name, one.site, shot));
			}
			main.post(() -> done.done(shown));
		}));
	}

	/** Makes something of what is chosen, on the queue. */
	public interface Chosen<T> {
		T of(Map<Control.Key, double[]> values);
	}

	/**
	 * Hand done what make makes of the values chosen for the controls of
	 * a build of project, so that it starts with them. One whose number
	 * was typed over since goes, see {@link ChosenValues#take}. Only a
	 * build with controls needs to ask.
	 */
	public <T> void chosen(OpenProject project, ProjectPath shader,
			List<Control> controls, Chosen<T> make, Callback<T> done) {
		boolean writable = project.storage().access() !=
				OpenProject.Access.READ_ONLY;
		Set<ProjectPath> unsaved = project.unsaved();
		QUEUE.execute(() -> {
			T made = guarded(() -> {
				PictureStore store = store(project.id());
				return make.of(store != null
						? ChosenValues.take(store, shader, controls, writable,
								unsaved)
						: Map.of());
			}, problem -> make.of(Map.of()));
			main.post(() -> done.done(made));
		});
	}

	/**
	 * Keep the values chosen for controls of shader in the folder id, those
	 * that were changed; see {@link ChosenValues#keep}. When a finger lifts
	 * or a choice is made; done gets why it is not kept, or null.
	 */
	public void setChosen(String id, ProjectPath shader,
			List<Control> controls, Map<Control.Key, double[]> values,
			Callback<Said> done) {
		changeStore(id, store -> {
			keeper(store).changes(() -> files(id), null, shader);
			return ChosenValues.keep(store, shader, controls, values);
		}, done);
	}

	/** A constant that files declare got another name in their text. */
	public void constantRenamed(String id, Collection<ProjectPath> files,
			String from, String to, Callback<Said> done) {
		changeStore(id, store -> ChosenValues.renamed(store, files, from, to),
				done);
	}

	private interface StoreChange {
		Said make(PictureStore store);
	}

	private void changeStore(String id, StoreChange change,
			Callback<Said> done) {
		QUEUE.execute(() -> {
			Said problem = guarded(() -> {
				PictureStore store = store(id);
				return store != null ? change.make(store)
						: Said.of(Said.Kind.FOLDER_NOT_KNOWN);
			}, Projects::said);
			main.post(() -> done.done(problem));
		});
	}

	// The one place that tells the library's store from any other folder's,
	// which are of the same kind; null for an id that names no session.
	private PictureStore store(String id) {
		Locator locator = sessions.locator(id);
		if (locator == null) {
			return null;
		}
		return locator.equals(libraryLocator())
				? library().store()
				: Previews.store(sessions.folder(id));
	}

	// Off the main thread.
	public WallpaperSnapshots wallpaper() {
		return WallpaperSnapshots.of(context.getFilesDir());
	}

	// Off the main thread.
	public WallpaperSnapshots screensaver() {
		return WallpaperSnapshots.screensaver(context.getFilesDir());
	}

	// Off the main thread.
	public WallpaperSnapshots lockScreen() {
		return WallpaperSnapshots.lockScreen(context.getFilesDir());
	}

	// A file of the library into to, the screensaver's folder.
	public void setCopy(WallpaperSnapshots to, Preparation preparation,
			ProjectPath entry, float quality, int frameRateLimit,
			OwnNumbers.Source numbers, Callback<Said> done) {
		changeWallpaper(() -> install(to, preparation, entry, quality,
				frameRateLimit, entry, null, numbers, null), done);
	}

	// The screensaver's or the lock screen's shows the wallpaper's again.
	public void removeCopy(WallpaperSnapshots of, Callback<Said> done) {
		changeWallpaper(of::uninstall, done);
	}

	// The lock screen has again what it had before the copy it has.
	public void undoLockScreen(Callback<Said> done) {
		changeWallpaper(() -> {
			WallpaperSnapshots lock = lockScreen();
			WallpaperSnapshots.Snapshot now = lock.current();
			return now == null || lock.reject(now) ? null : lock.uninstall();
		}, done);
	}

	// Off the main thread. id: of the wallpaper's shader in the database.
	public Copies copies(long id) {
		WallpaperSnapshots.Snapshot atHome = wallpaper().current();
		ProjectPath home = library().wallpaperFile(atHome, id);
		WallpaperSnapshots.Snapshot lock = lockScreen().current();
		return new Copies(home, lock == null ? home
				: library().wallpaperFile(lock, id), lock != null,
				isSameElsewhere(atHome, lock) ? null : atHome);
	}

	// Whether both are copies of one shader of no file of the library, as of
	// an example: the home screen then keeps nothing the other has not.
	private static boolean isSameElsewhere(WallpaperSnapshots.Snapshot home,
			WallpaperSnapshots.Snapshot lock) {
		return home != null && lock != null && home.origin() == null &&
				lock.origin() == null && home.entry().equals(lock.entry()) &&
				Objects.equals(home.source(), lock.source());
	}

	private interface Install {
		Said into(WallpaperSnapshots to);
	}

	// On the queue.
	private Said on(Copies.On on, Install install) {
		Said problem = on == Copies.On.LOCK ? null : install.into(wallpaper());
		return problem != null || on == Copies.On.HOME ? problem
				: on == Copies.On.BOTH ? lockScreen().uninstall()
				: install.into(lockScreen());
	}

	// See WallpaperSnapshots.install and LibraryLooks.showsInstalled, which
	// has the wallpaper service look again. keptBy: the id of
	// the project outside the library that this is of, or null.
	public void setWallpaper(Copies.On on, Preparation preparation, ProjectPath entry,
			float quality, int frameRateLimit, ProjectPath origin,
			String source, OwnNumbers.Source numbers, String keptBy,
			Callback<Said> done) {
		changeWallpaper(() -> installed(on(on, to -> install(to, preparation,
				entry, quality, frameRateLimit, origin, source, numbers,
				keptBy)), entry, origin != null, keptBy), done);
	}

	/**
	 * What the wallpaper shows with values for its controls, see
	 * WallpaperSnapshots.turn; nothing the app keeps changes. done gets why
	 * not, or null.
	 */
	public void turnWallpaper(WallpaperSnapshots in,
			WallpaperSnapshots.Snapshot of,
			Map<Control.Key, double[]> values, Builtins builtins,
			Callback<Said> done) {
		changeWallpaper(() -> in.turn(of, values, builtins), done);
	}

	// On the queue.
	private Said install(WallpaperSnapshots to, Preparation preparation,
			ProjectPath entry, float quality, int frameRateLimit,
			ProjectPath origin, String source, OwnNumbers.Source numbers,
			String keptBy) {
		return to.install(preparation, entry, quality,
				frameRateLimit, origin, source, preparation != null
						? numbers.of(preparation.reading(
								preparation.files()), entry)
						: OwnNumbers.NONE, start(origin, keptBy));
	}

	// The wallpaper starts from a copy of the state that runs.
	private WallpaperSnapshots.Start start(ProjectPath origin, String keptBy) {
		KeptStore from;
		if (origin != null) {
			PictureStore store = library().store();
			from = new KeptStore(store.folder(), store);
		} else {
			from = keptBy != null ? kept(keptBy) : null;
		}
		return from == null ? null : (to, entry) -> from.copyRunning(
				from.open(entry), to, to.open(entry), file -> file, true);
	}

	/** The numbers chosen for a file of the library as it is saved. */
	public OwnNumbers.Source savedNumbers(Builtins builtins) {
		return (files, entry) -> OwnNumbers.of(library().store(), files,
				entry, true, Set.of(), builtins);
	}

	// See WallpaperSnapshots.uninstall; done gets why a snapshot is still
	// installed, or null.
	public void clearWallpaper(Callback<Said> done) {
		changeWallpaper(() -> wallpaper().uninstall(), done);
	}

	private static Said said(String problem) {
		return Said.told(problem);
	}

	// Nothing it throws leaves the queue.
	private interface Task<T> {
		T run();
	}

	private static <T> T guarded(Task<T> task, Failure<T> failure) {
		try {
			return task.run();
		} catch (RuntimeException | OutOfMemoryError e) {
			Said system = Said.system(e);
			return failure.of(e instanceof OutOfMemoryError
					? NO_MEMORY
					// Its English is read back as the same kind.
					: system != null ? system.english()
					: e.getMessage() != null
							? e.getMessage()
							: e.getClass().getSimpleName());
		}
	}

	private void change(Task<Said> task, Callback<Said> done) {
		QUEUE.execute(() -> {
			Said problem = guarded(task, Projects::said);
			main.post(() -> done.done(problem));
		});
	}

	private void changeWallpaper(Task<Said> task, Callback<Said> done) {
		QUEUE.execute(() -> {
			Said problem = guarded(task, Projects::said);
			main.post(() -> done.done(problem));
		});
	}

	// After what was asked before; failure gets why it threw.
	public <T> void onLibrary(LibraryWork<T> work, Failure<T> failure,
			Callback<T> done) {
		QUEUE.execute(() -> {
			T result = guarded(() -> work.run(library()),
					failure);
			main.post(() -> done.done(result));
		});
	}

	// Reads the disk.
	public Locator libraryLocator() {
		return directory(library().folder());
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

	private void open(String id, boolean remember, Callback<Opened> done) {
		QUEUE.execute(() -> main.post(() -> opened(id, remember, done)));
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

					@Override
					public VersionKeeper versions(String id) {
						return keeper(store(id));
					}
				},
				project -> {
					if (project == null) {
						done.done(new Opened(id, null,
								Said.of(Said.Kind.UNKNOWN_PROJECT)));
						return;
					}
					if (remember) {
						project.remember();
					}
					done.done(new Opened(id, project,
							project.storage().reason()));
				});
	}

	/**
	 * What Android gives an app that asks for no large heap: what is only
	 * kept to be fast is measured by it, as the rest is for large texts.
	 */
	public static long usualMemory(Context context) {
		ActivityManager manager = (ActivityManager)
				context.getSystemService(Context.ACTIVITY_SERVICE);
		return manager.getMemoryClass() * 1024L * 1024;
	}

	private LiveProjects live() {
		synchronized (Projects.class) {
			if (live == null) {
				live = new LiveProjects(sessions, QUEUE, main::post,
						main::postDelayed, OpenProject.budget(
								usualMemory(context)));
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
				? opened.files() instanceof ZipProjectFiles ? opened.files()
				: WaitingUpdates.in(opened.files(), sessions.updates(id))
				: new ProjectStore() {
					@Override
					public Read read(ProjectPath path) {
						return new Failed(Said.of(Said.Kind.CANNOT_OPEN));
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
		String[] description = locator != null
				? SafProjects.describe(context, locator)
				: null;
		String id = description != null ? sessions.open(locator) : null;
		if (id == null || !sessions.remember(id, description[0],
				description[1], System.currentTimeMillis())) {
			main.post(() -> done.done(new Opened(null, null,
					Said.of(Said.Kind.NOT_OPENABLE))));
		} else {
			main.post(() -> look(id, done));
		}
	}
}
