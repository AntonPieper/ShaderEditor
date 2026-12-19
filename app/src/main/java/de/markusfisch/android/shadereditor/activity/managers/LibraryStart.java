package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.DatabaseBackup;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * What a start of the main screen does in project mode: move the
 * shaders of the database that are not files yet into the library, or,
 * where the database is not moved, list them all after its files, then
 * open the library and show the file it showed last. Nothing is
 * asked. Call it on the main thread; nothing it hears after the screen
 * is gone does anything.
 */
public final class LibraryStart {
	/** What the screen shows of the start. */
	public interface Listener {
		/** The move found shaders to move; say so until it is done. */
		void onMoving();

		/** The library is open, as the session key. */
		void onLibrary(@NonNull String key);

		/**
		 * Show the file at path of the folder opened before with key:
		 * the library, or the folder the editor showed a file of last.
		 *
		 * @param single whether that is a single file, not a folder
		 * @param chosen whether the folder showed it last; else it is
		 *               shown in place of one that is gone or was
		 *               never chosen, and runs as a file that is
		 *               tapped does
		 */
		void onShow(@NonNull String key, @NonNull ProjectPath path,
				boolean single, boolean chosen);

		/** The library has no file to show. */
		void onEmpty(@NonNull String key);

		/** The library could not be opened, for message. */
		void onFailed(@NonNull String message);

		/** Tell once what the move did, as message. */
		void onMoved(@NonNull String message);

		/** The shaders of the database that could not be moved. */
		void onNotMoved(@NonNull List<LibraryMove.Failed> failed);
	}

	private final Activity activity;
	private final Projects projects;
	private final ProjectHolds holds;
	private final Listener listener;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final ExecutorService listing =
			Executors.newSingleThreadExecutor();
	private boolean destroyed;
	// What a move that ended after its screen was gone has to tell;
	// the screen made in its place tells it. On the main thread.
	@Nullable
	private static String untold;
	// The move was redone for a screen that is gone: the folder open
	// last is the library that was put aside, so the next screen shows
	// the library itself.
	private static boolean redone;

	public LibraryStart(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull Listener listener) {
		this.activity = activity;
		this.projects = holds.projects();
		this.holds = holds;
		this.listener = listener;
	}

	/**
	 * Move what is left, then open the library.
	 *
	 * @param show  whether to show the file it showed last; a screen
	 *              made again shows the file it showed before
	 * @param moves whether to move; else every shader of the database
	 *              is listed as not moved, and nothing is written
	 */
	public void start(@NonNull DataSource database, boolean show,
			boolean moves) {
		if (!moves) {
			list(database, show);
			return;
		}
		// Posted before the result, so it shows before the move ends.
		Runnable found = () -> handler.post(() -> {
			if (show && !destroyed) {
				listener.onMoving();
			}
		});
		moveLibrary(projects, database, UniformTable.builtins().names(),
				activity.getString(R.string.nav_untitled), chosen(), found,
				result -> {
					String told = describe(activity, result.problem(),
							result.moved());
					if (destroyed) {
						// Said once all the same: by the next screen,
						// whose own move finds nothing left to tell.
						untold = told != null ? told : untold;
						return;
					}
					if (told == null) {
						told = untold;
					}
					untold = null;
					if (told != null) {
						listener.onMoved(told);
					}
					listener.onNotMoved(result.failed());
					boolean library = redone;
					redone = false;
					open(show, library);
				});
	}

	private void list(@NonNull DataSource database, boolean show) {
		try {
			listing.execute(() -> {
				List<LibraryMove.Failed> rows = rows(new DatabaseBackup(
						database, ProjectLimits.DEFAULT, Set.of()));
				handler.post(() -> {
					if (!destroyed) {
						listener.onNotMoved(rows);
						boolean library = redone;
						redone = false;
						open(show, library);
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}

	/**
	 * Every shader of database as one that was not moved, without a
	 * reason, in its order; none when it cannot be read, and the files
	 * are shown all the same.
	 */
	@NonNull
	static List<LibraryMove.Failed> rows(
			@NonNull LibraryMove.Source database) {
		List<LibraryMove.Failed> rows = new ArrayList<>();
		try {
			for (LibraryMove.Shader shader : database.shaders()) {
				rows.add(new LibraryMove.Failed(shader.id(), shader.title(),
						null));
			}
		} catch (RuntimeException e) {
			rows.clear();
		}
		return rows;
	}

	/**
	 * Put the library aside and move every shader of the database into
	 * a new one, then show that. Nothing may hold the library open.
	 */
	public void redo(@NonNull DataSource database) {
		// The library may be open without a holder, where the start
		// only learned its session while another file came back: it
		// is let go. One that is held stays open, and the move says so.
		projects.openLibrary(opened -> {
			OpenProject library = opened.project();
			if (library != null) {
				holds.hold(library);
				holds.release(library);
			}
			redoMove(database);
		});
	}

	private void redoMove(@NonNull DataSource database) {
		redoLibraryMove(projects, database, UniformTable.builtins().names(),
				activity.getString(R.string.nav_untitled), chosen(),
				done -> {
					LibraryMove.Result result = done.moved();
					String told = describe(activity, done.problem() != null
									? done.problem()
									: result != null ? result.problem() : null,
							result != null ? result.moved() : List.of());
					if (destroyed) {
						// The next screen tells it and shows the new
						// library.
						untold = told != null ? told : untold;
						redone |= result != null;
						return;
					}
					if (told != null) {
						listener.onMoved(told);
					}
					// Refused, the shaders that were not moved are
					// those they were.
					if (result != null) {
						listener.onNotMoved(result.failed());
					}
					// The library itself: the folder that was open
					// last is the one that was just put aside.
					open(true, true);
				});
	}

	/**
	 * Show the file the library showed last, as a start does after
	 * the move.
	 */
	public void show() {
		open(true, true);
	}

	public void destroy() {
		destroyed = true;
		handler.removeCallbacksAndMessages(null);
		listing.shutdownNow();
	}

	@NonNull
	private static LibraryMove.Chosen chosen() {
		return new LibraryMove.Chosen(
				ShaderEditorApp.preferences.getDefaultNewShader(),
				ShaderEditorApp.preferences.getLastOpenedShader());
	}

	// library: whether only a file of the library is shown, not the
	// file of another folder that was open last.
	private void open(boolean show, boolean library) {
		projects.openLibrary(opened -> {
			if (destroyed) {
				return;
			} else if (opened.project() == null || opened.id() == null) {
				// Never swallowed: without the library the screen
				// has to say why it shows none.
				listener.onFailed(activity.getString(
						R.string.library_not_opened,
						opened.problem() != null
								? opened.problem()
								: ""));
			} else if (show) {
				show(opened, library);
			} else {
				listener.onLibrary(opened.id());
			}
		});
	}

	// What the move did that is told: how many became files, or why
	// it could not begin. Shaders that failed are listed in the
	// library, not told.
	@Nullable
	public static String describe(@NonNull Context context,
			@Nullable String problem, @NonNull List<LibraryMove.Moved> files) {
		if (problem != null) {
			return context.getString(R.string.library_not_moved, problem);
		}
		int moved = files.size();
		return moved > 0
				? context.getResources().getQuantityString(
						R.plurals.library_moved, moved, moved)
				: null;
	}

	// The file the editor showed last: of another folder when that was
	// open last, else the file the library showed last, else its newest
	// file.
	private void show(@NonNull Projects.Opened opened, boolean library) {
		OpenProject project = opened.project();
		String key = opened.id();
		if (project == null || key == null) {
			return;
		}
		listener.onLibrary(key);
		ProjectPath shown = project.shown();
		// Unsaved text of a file that is gone is still there to show.
		boolean held = shown != null && project.unsaved().contains(shown);
		ProjectSessions sessions = projects.sessions();
		try {
			listing.execute(() -> {
				String last = library ? null : sessions.last();
				ProjectPath other = last != null && !last.equals(key)
						? sessions.shown(last)
						: null;
				ProjectSessions.Recent recent = other != null
						? sessions.recent(last)
						: null;
				boolean single = recent != null && recent.locator().kind() ==
						ProjectSessions.Kind.DOCUMENT;
				// A file that went since shows the newest instead.
				ProjectPath start = other == null
						? Library.startFile(project, shown, held)
						: null;
				handler.post(() -> {
					if (destroyed) {
						return;
					} else if (other != null) {
						listener.onShow(last, other, single, true);
					} else if (start != null) {
						// The newest comes as tapped, so that it runs.
						listener.onShow(key, start, false,
								start.equals(shown));
					} else {
						listener.onEmpty(key);
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}

	/**
	 * What a redo of the move did: why the library could not be put
	 * aside, and then moved is null, or what the move into the new one
	 * did.
	 */
	public record Redone(String problem, LibraryMove.Result moved) {
	}

	/**
	 * Move the shaders of the database that are not moved yet into the
	 * library, on the queue; done gets what became of every shader, or
	 * why nothing could be moved. The database is only read. Asking
	 * again, at every start, is cheap and moves nothing twice.
	 *
	 * @param reserved the names of the builtin uniforms
	 * @param untitled the stem of the name of a shader without a title
	 * @param found    runs on the queue before the first shader is
	 *                 moved, when there is one to move, or null
	 */
	public static void moveLibrary(@NonNull Projects projects,
			@NonNull DataSource database, @NonNull Set<String> reserved,
			@NonNull String untitled, @NonNull LibraryMove.Chosen chosen,
			@Nullable Runnable found,
			@NonNull Callback<LibraryMove.Result> done) {
		projects.onLibrary((library, relocation) -> move(projects,
						relocation, database, reserved, untitled, chosen,
						found),
				LibraryMove.Result::blocked, done);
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
	private static void redoLibraryMove(@NonNull Projects projects,
			@NonNull DataSource database, @NonNull Set<String> reserved,
			@NonNull String untitled, @NonNull LibraryMove.Chosen chosen,
			@NonNull Callback<Redone> done) {
		// The library's session is looked up on the queue, which reads
		// the disk; what is open only main knows.
		projects.onLibrary((library, relocation) -> {
			Locator locator = projects.libraryLocator();
			return locator != null
					? projects.sessions().find(locator)
					: null;
		}, problem -> null, id -> redo(projects, id, database, reserved,
				untitled, chosen, done));
	}

	// On main, with the library's session id, null when it has none.
	private static void redo(@NonNull Projects projects, @Nullable String id,
			@NonNull DataSource database, @NonNull Set<String> reserved,
			@NonNull String untitled, @NonNull LibraryMove.Chosen chosen,
			@NonNull Callback<Redone> done) {
		if (!projects.letLibraryGo(id)) {
			done.done(new Redone("the library is open or being opened; " +
					"close it first", null));
			return;
		}
		ProjectSessions sessions = projects.sessions();
		projects.onLibrary((library, relocation) -> {
			// A journal that cannot be read counts as text too.
			ProjectSessions.Recent recent = id != null
					? sessions.recent(id)
					: null;
			String problem = id != null && (recent == null
					? !sessions.unsaved(id).isEmpty()
					: recent.unsaved())
					? "the library has unsaved text; open it and " +
							"save or discard it first"
					: library.putAside(relocation);
			return new Redone(problem, problem == null
					? move(projects, relocation, database, reserved,
							untitled, chosen, null)
					: null);
		}, problem -> new Redone(problem, null), done);
	}

	// On the queue.
	private static LibraryMove.Result move(@NonNull Projects projects,
			@NonNull Library.Relocation relocation,
			@NonNull DataSource database, @NonNull Set<String> reserved,
			@NonNull String untitled, @NonNull LibraryMove.Chosen chosen,
			@Nullable Runnable found) {
		ProjectSessions sessions = projects.sessions();
		return projects.library().move(new DatabaseBackup(database,
				ProjectLimits.DEFAULT, reserved), untitled, chosen,
				new LibraryMove.Selector() {
					@Override
					public boolean select(ProjectPath path) {
						Locator locator = projects.libraryLocator();
						String id = locator != null
								? sessions.open(locator)
								: null;
						return id != null && sessions.setShown(id, path) &&
								sessions.setRunning(id, path);
					}

					@Override
					public boolean shows() {
						Locator locator = projects.libraryLocator();
						String id = locator != null
								? sessions.find(locator)
								: null;
						return id != null && sessions.shown(id) != null;
					}
				}, found, relocation);
	}
}
