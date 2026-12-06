package de.markusfisch.android.shadereditor.project;

import android.app.ActivityManager;
import android.content.Context;
import android.net.Uri;

import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.legacy.KeptText;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/**
 * The projects the app opened: folders granted through the system
 * picker and folders of its own files. Each is a session with its
 * drafts, listed among the recent projects, so screens pass only its
 * id and a project reopens with its drafts also after the process
 * died. Removing one releases its grant and keeps unsaved drafts,
 * never touching its files. Call it on the main thread: everything
 * that reads or writes runs on the one queue the projects of the
 * process work on, after what was given to it before, and answers on
 * main. Nothing waits for the queue.
 */
public final class Projects {
	/** A change of the files of a project, made on the queue. */
	public interface Change {
		ProjectStore.Change make(ProjectStore files);
	}

	/** An opened project with its session id, or why it is closed. */
	public record Opened(String id, OpenProject project, String problem) {
	}

	/**
	 * What a redo of the move did: why the library could not be put
	 * aside, and then moved is null, or what the move into the new one
	 * did.
	 */
	public record Redone(String problem, LibraryMove.Result moved) {
	}

	// The folder of the assets that holds the examples.
	private static final String EXAMPLES = "examples";
	// The one queue every project of the process works on storage on.
	private static final Executor QUEUE =
			Executors.newSingleThreadExecutor();
	private static LiveProjects live;
	// The session of the library, once an opening of it told; none
	// while it is put aside and made anew. Written on main.
	private static volatile String libraryId;

	private final Context context;
	private final ProjectSessions sessions;
	private final Handler main = new Handler(Looper.getMainLooper());

	public Projects(Context context) {
		this.context = context.getApplicationContext();
		sessions = new ProjectSessions(new File(
				this.context.getNoBackupFilesDir(), "projects"));
	}

	/** Return the sessions; use them off the main thread. */
	public ProjectSessions sessions() {
		return sessions;
	}

	/**
	 * Open a tree from ACTION_OPEN_DOCUMENT_TREE with the flags of the
	 * picker's result: keep its grant, start its session or find the
	 * one it has, and list it among the recent projects.
	 */
	public void openTree(Uri tree, int resultFlags, Callback<Opened> done) {
		Callback<Opened> answer = counted(done);
		QUEUE.execute(() -> {
			Locator locator = SafProjects.locate(context, tree);
			if (locator != null && locator.kind() == Kind.TREE) {
				SafProjects.keepGrant(context.getContentResolver(), tree,
						resultFlags);
			}
			openNew(locator, answer);
		});
	}

	/**
	 * Open a document from ACTION_OPEN_DOCUMENT or an intent with the
	 * flags of its grant as a project of that one file, which runs
	 * whatever its name.
	 */
	public void openDocument(Uri uri, int resultFlags,
			Callback<Opened> done) {
		Callback<Opened> answer = counted(done);
		QUEUE.execute(() -> {
			SafProjects.keepGrant(context.getContentResolver(), uri,
					resultFlags);
			openNew(new Locator(Kind.DOCUMENT, uri.toString()), answer);
		});
	}

	/**
	 * Open a folder of the app's own files like a folder the picker
	 * granted.
	 */
	public void openDirectory(File dir, Callback<Opened> done) {
		Callback<Opened> answer = counted(done);
		QUEUE.execute(() -> {
			Locator locator;
			try {
				locator = new Locator(Kind.DIRECTORY,
						dir.getCanonicalPath());
			} catch (IOException e) {
				locator = null;
			}
			openNew(locator, answer);
		});
	}

	/**
	 * Open the library, the folder of the app's own files that holds
	 * the user's shaders, like any folder; it is made when it is not
	 * there. While a redo of the move is not finished it is not
	 * opened, and problem says why.
	 */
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

	/**
	 * Find the session of the examples that come with the app, a
	 * read-only folder of its assets, or start it, listed as name;
	 * done gets its id, or null when it cannot be kept. Open it as any
	 * other: it is not listed among the recent projects.
	 */
	public void examples(String name, Callback<String> done) {
		QUEUE.execute(() -> {
			Locator locator = new Locator(Kind.EXAMPLES, EXAMPLES);
			String id = sessions.open(locator);
			boolean kept = id != null && sessions.remember(id, name, "",
					System.currentTimeMillis());
			main.post(() -> done.done(kept ? id : null));
		});
	}

	/**
	 * Return how many shaders the root of session id holds: the files
	 * named as shaders that run, and the folders with a main.frag, or
	 * -1 when it cannot be listed. Reads storage: off the main thread.
	 */
	public int shaderCount(String id) {
		Locator locator = sessions.locator(id);
		SafProjects.Opened opened = locator != null
				? SafProjects.open(context, locator)
				: null;
		ProjectStore files = opened != null ? opened.files() : null;
		if (files == null ||
				!(files.list(null) instanceof ProjectStore.Entries entries)) {
			return -1;
		}
		int count = 0;
		for (ProjectStore.Entry entry : entries.entries()) {
			String name = entry.name();
			if (entry.folder()) {
				ProjectPath main = ProjectPath.parse(name + "/" +
						ProjectManifest.MAIN).value();
				count += main != null && files.head(main, 1) != null ? 1 : 0;
			} else if (Naming.namesShader(name)) {
				++count;
			}
		}
		return count;
	}

	/**
	 * Save a copy of paths of project, a read-only folder, in the
	 * library, where {@link Library#places} says, with the text each
	 * has now; a file the library has already is used as it is, and
	 * named among the kept when its bytes differ. Nothing of project
	 * changes. A copy that fails half way is removed again. done gets
	 * what was copied, see {@link Library.Copied}. To show it, as for
	 * {@link #newShader}.
	 */
	public void saveCopy(OpenProject project, ProjectPath entry,
			Collection<ProjectPath> paths, Callback<Library.Copied> done) {
		QUEUE.execute(() -> {
			Library library = library();
			Map<ProjectPath, ProjectPath> places = guarded(() ->
					library.enter(this::relocated) == null
							? library.places(entry, paths)
							: null, problem -> null);
			Library.Copy copy = places != null ? library.copy(places) : null;
			main.post(() -> {
				if (copy == null) {
					done.done(new Library.Copied(null, List.of(), List.of(),
							"the library cannot be listed"));
					return;
				}
				// Every path: those the library has are compared, not
				// written.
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
						done.done(new Library.Copied(places.get(entry),
								copy.copied(), copy.kept(), null));
						return;
					}
					// A copy that failed half way leaves nothing.
					String reason = failed;
					QUEUE.execute(() -> {
						String left = guarded(copy::undo, problem -> problem);
						main.post(() -> done.done(new Library.Copied(null,
								List.of(), copy.kept(), left != null
										? reason + "; " + left
										: reason)));
					});
				});
			});
		});
	}

	/**
	 * Return the library, to read from off the main thread: where it
	 * is, the settings and pictures of its files, and which file a
	 * shader of the database became. What changes it are the calls
	 * here, which run on the queue.
	 */
	/**
	 * Return whether key is the session of the library: the one place
	 * that knows, so that no screen keeps a copy to hold in step. False
	 * until the library was opened once in this process, and while it
	 * is put aside and made anew. On main.
	 */
	public boolean isLibrary(String key) {
		return key != null && key.equals(libraryId);
	}

	public Library library() {
		return new Library(UserFilesProvider.getUserFilesDir(context),
				context.getFilesDir());
	}

	/**
	 * Move the shaders of the database that are not moved yet into the
	 * library, on the queue; done gets what became of every shader, or
	 * why nothing could be moved. The database is only read. Asking
	 * again, at every start, is cheap and moves nothing twice.
	 *
	 * @param reserved the names of the builtin uniforms
	 * @param untitled the stem of the name of a shader without a title
	 */
	public void moveLibrary(DataSource database, Set<String> reserved,
			String untitled, LibraryMove.Chosen chosen,
			Callback<LibraryMove.Result> done) {
		QUEUE.execute(() -> {
			LibraryMove.Result result = guarded(() -> move(database,
					reserved, untitled, chosen), LibraryMove.Result::blocked);
			main.post(() -> done.done(result));
		});
	}

	/**
	 * Put the library aside under another name and move every shader
	 * of the database into a new one; nothing is deleted. Call it on
	 * main. It is refused while the library is open, also without
	 * unsaved text: close its project first. The library that was put
	 * aside keeps its session, with its undo histories, and its
	 * settings and pictures lie beside it; the new one starts without
	 * any.
	 */
	public void redoLibraryMove(DataSource database, Set<String> reserved,
			String untitled, LibraryMove.Chosen chosen,
			Callback<Redone> done) {
		// The library's session is looked up on the queue, which reads
		// the disk; what is open only main knows.
		QUEUE.execute(() -> {
			Locator locator = libraryLocator();
			String id = locator != null ? sessions.find(locator) : null;
			main.post(() -> redo(id, database, reserved, untitled, chosen,
					done));
		});
	}

	// On main, with the library's session id, null when it has none.
	private void redo(String id, DataSource database, Set<String> reserved,
			String untitled, LibraryMove.Chosen chosen,
			Callback<Redone> done) {
		// An opening that was asked for and has not come to a session
		// yet counts: it would get the folder that is put aside.
		if (live().busy() || (id != null && live().isOpen(id))) {
			done.done(new Redone("the library is open or being opened; " +
					"close it first", null));
			return;
		}
		// The folder with this session is put aside; the next opening
		// tells the session of the new one.
		libraryId = null;
		QUEUE.execute(() -> {
			Redone redone = guarded(() -> {
				// A journal that cannot be read counts as text too.
				ProjectSessions.Recent recent = id != null
						? sessions.recent(id)
						: null;
				String problem = id != null && (recent == null
						? !sessions.unsaved(id).isEmpty()
						: recent.unsaved())
						? "the library has unsaved text; open it and " +
								"save or discard it first"
						: library().putAside(this::relocated);
				return new Redone(problem, problem == null
						? move(database, reserved, untitled, chosen)
						: null);
			}, problem -> new Redone(problem, null));
			main.post(() -> done.done(redone));
		});
	}

	/**
	 * Make a new shader in the library, on the queue: see
	 * {@link Library#create}. done gets its path, and what of its
	 * quality and picture could not be kept; {@link #dressNewShader}
	 * tries that again and makes no second file. To show the shader,
	 * open the library ({@link #openLibrary}), have its project look
	 * again ({@link OpenProject#refresh}) when it was open before, and
	 * show and run the path.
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

	/**
	 * Make a new shader in the library from the text of a shader as the
	 * database held it, on the queue: an example, text another app
	 * shared, or a copy of a shader that is still in the database. It
	 * is converted as the move converts, with the textures it reads
	 * from the database's textures: see {@link Library#add}. done gets
	 * its path, or why it was not made, and what of its quality and
	 * picture could not be kept. To show it, as for {@link #newShader}.
	 *
	 * @param reserved the names of the builtin uniforms
	 * @param title    its title, null for none
	 * @param untitled the stem of the name of a shader without a title
	 * @param picture  its picture as a PNG, or null
	 */
	public void addShader(DataSource database, Set<String> reserved,
			String title, String untitled, String text, float quality,
			byte[] picture, Callback<Library.Created> done) {
		QUEUE.execute(() -> {
			Library.Created created = guarded(() -> {
				DatabaseProjectFiles files = DatabaseProjectFiles.convert(
						database.texture, text, ProjectLimits.DEFAULT,
						reserved);
				KeptText.Kept kept = KeptText.of(text, files.conversion());
				return library().add(title, untitled,
						new LibraryMove.Converted(files.conversion(),
								kept.shader(), kept.loss(), files, picture),
						quality, this::relocated);
			}, problem -> new Library.Created(null, problem));
			main.post(() -> done.done(created));
		});
	}

	/**
	 * What became of a shader from ShaderToy: the path of its running
	 * shader in the library, or null with why it was not imported,
	 * its title, and what the import did not carry over.
	 */
	public record Imported(ProjectPath path, String name,
			List<String> warnings, String problem) {
	}

	/**
	 * Make a folder in the library from text, a shader in ShaderToy's
	 * JSON, on the queue, where it is read, converted and written: see
	 * {@link ShaderToyProject} and {@link Library#addFolder}. To show
	 * it, as for {@link #newShader}.
	 *
	 * @param untitled the name of the folder of a shader without a title
	 */
	public void importShaderToy(String text, String untitled,
			Callback<Imported> done) {
		QUEUE.execute(() -> {
			Imported imported = guarded(() -> {
				ShaderToyProject.Converted converted =
						ShaderToyProject.ofJson(text);
				if (converted.refusal() != null) {
					return new Imported(null, converted.name(), List.of(),
							converted.refusal());
				}
				Library.Created created = library().addFolder(
						converted.name(), untitled, converted.files(),
						ShaderToyProject.ENTRY, this::relocated);
				return new Imported(created.path(), converted.name(),
						converted.warnings(), created.problem());
			}, problem -> new Imported(null, null, List.of(), problem));
			main.post(() -> done.done(imported));
		});
	}

	/** Where an export is written to, opened on the queue. */
	public interface Output {
		OutputStream open() throws IOException;
	}

	/** Where an import is read from, opened on the queue. */
	public interface Input {
		InputStream open() throws IOException;
	}

	/**
	 * What an export of the library did, see {@link Library.Exported},
	 * and what is not in it: how many of its files have text that is
	 * not saved, which were written as saved last, and how many
	 * shaders are still in the database.
	 */
	public record Exported(Library.Exported written, int unsaved,
			int unmoved) {
	}

	/**
	 * Write the library as one zip to output, on the queue, so that
	 * nothing changes a file between two that are written: see
	 * {@link Library#export}. The database is only read. With a
	 * problem, what output holds is of no use.
	 *
	 * @param app the version of the app
	 */
	public void exportLibrary(DataSource database, String app,
			Output output, Callback<Exported> done) {
		QUEUE.execute(() -> {
			Exported exported = guarded(() -> {
				Library library = library();
				Library.Exported written = null;
				try (OutputStream out = output.open()) {
					written = out != null
							? library.export(app, System.currentTimeMillis(),
									out, this::relocated)
							: new Library.Exported(0, 0,
									"the file cannot be opened");
				} catch (IOException e) {
					written = new Library.Exported(0, 0, "the file cannot " +
							"be written: " + e.getMessage());
				}
				if (written.problem() != null) {
					return new Exported(written, 0, 0);
				}
				Locator locator = libraryLocator();
				String id = locator != null ? sessions.find(locator) : null;
				MoveNote note = library.note();
				int unmoved = 0;
				for (DataRecords.ShaderRow row :
						database.shader.getShaderRows()) {
					unmoved += note.moved(row.id()) == null ? 1 : 0;
				}
				return new Exported(written, id != null
						? sessions.unsaved(id).size()
						: 0, unmoved);
			}, problem -> new Exported(new Library.Exported(0, 0, problem),
					0, 0));
			main.post(() -> done.done(exported));
		});
	}

	/**
	 * Add the files of the zip input gives to the library, on the
	 * queue: see {@link Library#take}. It only adds, and an archive
	 * that is not good as a whole adds nothing. The library's project
	 * sees the new files once it looks again, as with any change made
	 * elsewhere: {@link OpenProject#refresh}.
	 */
	public void importLibrary(Input input, Callback<Library.Imported> done) {
		QUEUE.execute(() -> {
			Library.Imported imported = guarded(() -> {
				Library.Imported taken = null;
				try (InputStream in = input.open()) {
					taken = in != null
							? library().take(in, new File(
									context.getCacheDir(), "library-import"),
									this::relocated)
							: Library.Imported.refused(
									"the file cannot be opened");
				} catch (IOException e) {
					// What was read whole is not undone by its close.
					if (taken == null) {
						taken = Library.Imported.refused("the file cannot " +
								"be read: " + e.getMessage());
					}
				}
				return taken;
			}, Library.Imported::refused);
			main.post(() -> done.done(imported));
		});
	}

	/**
	 * Give a shader {@link #newShader} made its quality and picture
	 * again, on the queue; done gets what still could not be kept, or
	 * null.
	 */
	public void dressNewShader(ProjectPath path, byte[] builtIn,
			byte[] picture, Callback<String> done) {
		change(() -> library().dress(path, builtIn, picture,
				this::relocated), done);
	}

	/**
	 * What the library keeps for a file of it: the quality it runs at
	 * and the most frames a second it is drawn at, none for 0.
	 */
	public record Looks(float quality, int frameRateLimit) {
	}

	/**
	 * Read what the library keeps for the file at path on the queue, so
	 * after every change asked before; done gets it on main.
	 */
	public void looks(ProjectPath path, Callback<Looks> done) {
		QUEUE.execute(() -> {
			LibrarySettings settings = library().settings();
			Looks looks = new Looks(settings.quality(path),
					settings.frameRateLimit(path));
			main.post(() -> done.done(looks));
		});
	}

	/**
	 * Keep quality for the file of the library at path, on the queue;
	 * done gets why it is not kept, or null.
	 */
	public void setQuality(ProjectPath path, float quality,
			Callback<String> done) {
		change(() -> library().setQuality(path, quality, this::relocated),
				done);
	}

	/**
	 * Keep the most frames a second for the file of the library at
	 * path, none for 0, on the queue; done gets why it is not kept, or
	 * null. The editor and the wallpaper draw it at most that fast.
	 */
	public void setFrameRateLimit(ProjectPath path, int limit,
			Callback<String> done) {
		change(() -> library().setFrameRateLimit(path, limit,
				this::relocated), done);
	}

	/**
	 * Keep path, a file in the library's root, as the shader new ones
	 * are copied from, none when null, on the queue; done gets why it
	 * is not kept, or null.
	 */
	public void setTemplate(ProjectPath path, Callback<String> done) {
		change(() -> library().setTemplate(path, this::relocated), done);
	}

	/**
	 * Return the pictures of the files of session id, null for an id
	 * that names none. Off the main thread.
	 */
	public Previews previews(String id) {
		PictureStore store = store(id);
		return store != null ? store.previews() : null;
	}

	/**
	 * Keep png as the picture of the file at path of session id, made
	 * from its content at revision, on the queue; done gets why it is
	 * not kept, or null. Any folder keeps the pictures of its shaders,
	 * in app data, never among its files.
	 */
	public void setPreview(String id, ProjectPath path, String revision,
			byte[] png, Callback<String> done) {
		change(() -> {
			PictureStore store = store(id);
			return store != null
					? store.put(path, revision, png)
					: "the folder is not known";
		}, done);
	}

	// What is kept by path about the files of session id: the one place
	// that knows the library's store from any other folder's, which are
	// of the same kind; null for an id that names no session.
	private PictureStore store(String id) {
		Locator locator = sessions.locator(id);
		if (locator == null) {
			return null;
		}
		return locator.equals(libraryLocator())
				? library().store(this::relocated)
				: sessions.pictures(id);
	}

	/**
	 * Return what the live wallpaper shows when it was set from a
	 * file, to read from off the main thread.
	 */
	public WallpaperSnapshots wallpaper() {
		return WallpaperSnapshots.of(context.getFilesDir());
	}

	/**
	 * Make the shader of a build what the live wallpaper shows, on the
	 * queue: see {@link WallpaperSnapshots#install}. done gets why it
	 * was not installed, or null. The wallpaper service looks again
	 * when the preference of the wallpaper shader changes.
	 */
	public void setWallpaper(Preparation preparation, ProjectPath entry,
			float quality, ProjectPath origin, Callback<String> done) {
		setWallpaper(preparation, entry, quality, origin, null, done);
	}

	/**
	 * As {@link #setWallpaper(Preparation, ProjectPath, float,
	 * ProjectPath, Callback)}, keeping source, the name of the folder
	 * the shader is from, to show where the wallpaper is from.
	 */
	public void setWallpaper(Preparation preparation, ProjectPath entry,
			float quality, ProjectPath origin, String source,
			Callback<String> done) {
		setWallpaper(preparation, entry, quality, 0, origin, source, done);
	}

	/**
	 * As {@link #setWallpaper(Preparation, ProjectPath, float,
	 * ProjectPath, String, Callback)}, drawn at most frameRateLimit
	 * frames a second, as fast as the screen for 0.
	 */
	public void setWallpaper(Preparation preparation, ProjectPath entry,
			float quality, int frameRateLimit, ProjectPath origin,
			String source, Callback<String> done) {
		change(() -> wallpaper().install(preparation, entry, quality,
				frameRateLimit, origin, source), done);
	}

	/**
	 * Have the live wallpaper show the shader of the database again, on
	 * the queue: see {@link WallpaperSnapshots#uninstall}. done gets
	 * why a snapshot is still installed, or null.
	 */
	public void clearWallpaper(Callback<String> done) {
		change(() -> wallpaper().uninstall(), done);
	}

	// What a task of the queue answers; nothing it throws leaves the
	// queue.
	private interface Task<T> {
		T run();
	}

	private interface Failure<T> {
		T of(String problem);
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

	// On the queue.
	private LibraryMove.Result move(DataSource database,
			Set<String> reserved, String untitled,
			LibraryMove.Chosen chosen) {
		return library().move(new DatabaseBackup(database,
				ProjectLimits.DEFAULT, reserved), untitled, chosen,
				new LibraryMove.Selector() {
					@Override
					public boolean select(ProjectPath path) {
						Locator locator = libraryLocator();
						String id = locator != null
								? sessions.open(locator)
								: null;
						return id != null && sessions.setShown(id, path) &&
								sessions.setRunning(id, path);
					}

					@Override
					public boolean shows() {
						Locator locator = libraryLocator();
						String id = locator != null
								? sessions.find(locator)
								: null;
						return id != null && sessions.shown(id) != null;
					}
				}, this::relocated);
	}

	// The session of the library goes with the folder that is put
	// aside, so that the new library starts a session of its own.
	private boolean relocated(File from, File to) {
		try {
			return sessions.relocate(
					new Locator(Kind.DIRECTORY, from.getCanonicalPath()),
					new Locator(Kind.DIRECTORY, to.getCanonicalPath()));
		} catch (IOException e) {
			return false;
		}
	}

	private Locator libraryLocator() {
		try {
			return new Locator(Kind.DIRECTORY,
					library().folder().getCanonicalPath());
		} catch (IOException e) {
			return null;
		}
	}

	/**
	 * Open the project of session id again, with the unsaved text it
	 * kept, and remember it as the one open last; done gets the project
	 * that is open already when there is one. A project whose files
	 * cannot be reached opens with its unsaved text, and problem tells
	 * why. It stays open until {@link OpenProject#close}.
	 */
	public void open(String id, Callback<Opened> done) {
		open(id, true, done);
	}

	/**
	 * Open the project of session id like {@link #open}, to look into
	 * its folders: it keeps its place among the recent projects and is
	 * not remembered as the one open last.
	 */
	public void look(String id, Callback<Opened> done) {
		open(id, false, done);
	}

	// Every opening comes through here, so here the library is kept
	// shut while a redo of the move is unfinished.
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

	// On main: an opening that was asked for counts until it is
	// answered, so that no redo of the move begins in the middle of
	// one.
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
						return SafProjects.open(context, locator);
					}

					// The settings and pictures of the library follow
					// its files, and the pictures of any other folder
					// its files.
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

	/**
	 * Remove project id from the recent projects and release its grant;
	 * its files stay where they are, and so do its drafts until the
	 * project is opened again and they are saved or discarded. done
	 * gets whether it is no longer listed.
	 */
	public void remove(String id, Callback<Boolean> done) {
		QUEUE.execute(() -> {
			Locator locator = sessions.locator(id);
			if (locator != null && locator.kind() == Kind.TREE) {
				SafProjects.releaseGrant(context.getContentResolver(),
						Uri.parse(locator.value()));
			}
			boolean removed = sessions.remove(id);
			main.post(() -> done.done(removed));
		});
	}

	/**
	 * Make change to the files of session id on the queue, after what
	 * was asked of its project before, so that it is one storage
	 * operation of its own; done gets what it did on main. Its project
	 * sees the change once it looks again, as with any change made
	 * elsewhere: {@link OpenProject#refresh}.
	 */
	public void change(String id, Change change,
			Callback<ProjectStore.Change> done) {
		QUEUE.execute(() -> {
			ProjectStore.Change made = change.make(files(id));
			main.post(() -> done.done(made));
		});
	}

	/**
	 * Return the files of session id, to be used on the queue only: in
	 * a {@link Change}, or as the destination of
	 * {@link OpenProject#copyTo}. Files that cannot be reached refuse
	 * every change.
	 */
	public ProjectStore files(String id) {
		Locator locator = sessions.locator(id);
		SafProjects.Opened opened = locator != null
				? SafProjects.open(context, locator)
				: null;
		return opened != null && opened.files() != null
				? opened.files()
				: new ProjectStore() {
					@Override
					public Read read(ProjectPath path) {
						return new Failed("it cannot be opened");
					}
				};
	}

	// On the queue.
	private void openNew(Locator locator, Callback<Opened> done) {
		// Before a session is found for the library's folder: a redo
		// that is finished here gives the old one to the folder that
		// was put aside.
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
