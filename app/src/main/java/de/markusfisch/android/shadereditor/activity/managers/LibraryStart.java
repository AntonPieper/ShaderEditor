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
import de.markusfisch.android.shadereditor.graphics.OldPlaceholder;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.DatabaseBackup;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.SaidWords;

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

		/** What onShow shows next is the first file this app ever shows. */
		void onFirst();

		/** The library has no file to show. */
		void onEmpty(@NonNull String key);

		/** The library could not be opened, for message. */
		void onFailed(@NonNull String message);

		/**
		 * Tell once what the move did, as message.
		 *
		 * @param guide whether to offer the first steps beside it: the
		 *              shaders of somebody who had the app became files
		 */
		void onMoved(@NonNull String message, boolean guide);

		/** The shaders of the database that could not be moved. */
		void onNotMoved(@NonNull List<LibraryMove.Failed> failed);
	}

	private final Activity activity;
	private final Projects projects;
	private final Listener listener;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final ExecutorService listing =
			Executors.newSingleThreadExecutor();
	private boolean destroyed;
	// What a move that ended after its screen was gone has to tell;
	// the screen made in its place tells it. On the main thread.
	@Nullable
	private static String untold;
	private static boolean untoldGuide;

	public LibraryStart(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull Listener listener) {
		this.activity = activity;
		this.projects = holds.projects();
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
		FirstSteps.install(activity, projects, database);
		Context app = activity.getApplicationContext();
		projects.onLibrary(library -> {
			library.settlePictures(png ->
					OldPlaceholder.real(app, png) == null);
			return null;
		}, problem -> null, done -> {
		});
		moveLibrary(projects, database, UniformTable.builtins().names(),
				activity.getString(R.string.nav_untitled), chosen(), found,
				result -> {
					boolean done = result.problem() == null;
					String told = describe(activity, result.problem(),
							result.moved());
					if (destroyed) {
						// Said once all the same: by the next screen,
						// whose own move finds nothing left to tell.
						if (told != null) {
							untold = told;
							untoldGuide = done;
						}
						return;
					}
					boolean guide = done;
					if (told == null) {
						told = untold;
						guide = untoldGuide;
					}
					untold = null;
					if (told != null) {
						listener.onMoved(told, guide);
					}
					listener.onNotMoved(result.failed());
					open(show, false);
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
						open(show, false);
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
	 * Show the file the library showed last, as a start does after
	 * the move.
	 */
	public void show() {
		open(true, true);
	}

	/**
	 * Show what the start shows, the file of another folder that was open
	 * last included: a link that gave nothing leaves the screen as it
	 * would have been without it.
	 */
	public void showStart() {
		open(true, false);
	}

	/** Open the library after that failed, and show nothing by itself. */
	public void openAgain() {
		open(false, false);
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
								? SaidWords.of(activity, opened.problem())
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
			@Nullable Said problem, @NonNull List<LibraryMove.Moved> files) {
		if (problem != null) {
			return context.getString(R.string.library_not_moved,
					SaidWords.of(context, problem));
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
		Set<ProjectPath> unsaved = project.unsaved();
		try {
			listing.execute(() -> {
				Projects.Shown last = library ? null : projects.lastShown();
				boolean other = last != null && !key.equals(last.id());
				ProjectPath own = last != null && !other ? last.path() : shown;
				// A file that went since shows the newest instead.
				ProjectPath start = other
						? null
						: Library.startFile(project, own,
								unsaved.contains(own));
				boolean first = shown == null &&
						projects.lastShown() == null;
				handler.post(() -> {
					if (destroyed) {
						return;
					}
					if (other) {
						listener.onShow(last.id(), last.path(), last.single(),
								true);
					} else if (start != null) {
						if (first) {
							listener.onFirst();
						}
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
		projects.onLibrary(library -> move(projects, database, reserved,
						untitled, chosen, found),
				problem -> LibraryMove.Result.blocked(Said.told(problem)),
				done);
	}

	// On the queue.
	private static LibraryMove.Result move(@NonNull Projects projects,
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
				}, found);
	}
}
