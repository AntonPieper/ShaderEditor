package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Looper;
import android.os.Handler;
import android.app.Activity;
import android.content.DialogInterface;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.core.util.Consumer;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.NewVertex;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.navigation.FolderChoice;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Moves;
import de.markusfisch.android.shadereditor.navigation.ProjectRow;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.NewSheet;
import de.markusfisch.android.shadereditor.widget.RenameDialog;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Does what the menu of a row of a folder offers. Files are renamed
 * and deleted by their project, together with what it holds of them,
 * and copied on the queue of the projects. Call it on the main
 * thread.
 */
final class FolderActions {
	// How long Delete waits to learn whether it has to ask. Not final for
	// tests: their clock is run by frames, storage answers in real time.
	static long answersMs = 500;

	// The files a copy is being saved of, and whether to tell it.
	private final Set<String> copying = new HashSet<>();
	/** What the drawer does for the actions. */
	interface Host {
		/** The folder that holds path changed. */
		void changed(@NonNull String key, @NonNull ProjectPath path);

		/** Several folders of the project of key changed. */
		void changed(@NonNull String key);

		/** A file to bring into sight is being made. */
		default void awaits() {
		}

		/** Bring the file at path into sight once it is listed. */
		default void comes(@NonNull ProjectPath path) {
		}

		/** Show the file at path of key again, as before it was deleted. */
		void show(@NonNull String key, @NonNull ProjectPath path);

		/**
		 * Let the user choose the folder that moving, called name, goes to,
		 * beginning at from.
		 */
		void chooseFolder(@NonNull Level from,
				@NonNull FolderChoice.Moving moving, @NonNull String name,
				@NonNull ChosenFolder chosen);

		/**
		 * Tell message over the drawer, with Undo when not null; gone
		 * runs once it went, if not null.
		 */
		void tell(@NonNull String message, @Nullable Runnable undo,
				@Nullable Runnable gone);

		default void tell(@NonNull String message) {
			tell(message, null, null);
		}

		/**
		 * Runs then once what the running shader keeps is written as it is
		 * drawn now, so that a copy of it is of this moment.
		 */
		default void written(@NonNull Runnable then) {
			then.run();
		}

		/**
		 * The line a question about the file at path of key, called name,
		 * begins with where the name does not say which is meant, or null.
		 */
		@Nullable
		default String where(@NonNull String key, @NonNull ProjectPath path,
				@NonNull String name) {
			return null;
		}
	}

	/** Takes the folder of level, named name, chosen in chooser. */
	interface ChosenFolder {
		void use(@NonNull FolderChooser chooser, @NonNull Level level,
				@NonNull String name);
	}

	/** The line of a deletion about who reads what goes. */
	private interface Uses {
		@Nullable
		CharSequence of(@NonNull List<OpenProject.Readers> readers);
	}

	private final Activity activity;
	private final ProjectHolds holds;
	private final Projects projects;
	private final Host host;
	private final MovingFiles moving;

	FolderActions(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull Host host) {
		this.activity = activity;
		this.holds = holds;
		projects = holds.projects();
		this.host = host;
		moving = new MovingFiles(activity, holds, this, host);
	}

	/** Rename or delete the file or folder of row in the folder of source. */
	void act(@NonNull FolderSource source, @NonNull Level level,
			@NonNull Row row, @NonNull Row.Action action) {
		OpenProject project = source.project();
		var parsed = ProjectPath.parse(row.key());
		if (project == null || !parsed.isSuccess()) {
			return;
		}
		ProjectPath path = parsed.value();
		String key = source.key();
		switch (action) {
			case RENAME -> rename(key, project, path,
					source.namesBeside(path), row.kind() == Row.Kind.FOLDER
							? both(row, path) : null);
			case DELETE -> delete(key, project, List.of(path),
					row.kind() == Row.Kind.FOLDER ? both(row, path) : row.name(),
					row.kind() == Row.Kind.FOLDER);
			default -> {
			}
		}
	}

	// What a folder is called with the name of its file, on which these act.
	@NonNull
	private static String both(@NonNull Row folder, @NonNull ProjectPath path) {
		return Finding.both(folder.name(), path.getFileName());
	}

	/** How paths are called: one by its name, several by how many. */
	@NonNull
	String name(@NonNull List<ProjectPath> paths) {
		int count = paths.size();
		return count == 1 ? paths.get(0).getFileName()
				: activity.getResources().getQuantityString(
						R.plurals.nav_items, count, count);
	}

	@NonNull
	String say(int count, int one, int several) {
		return activity.getString(count == 1 ? one : several);
	}

	/**
	 * Save a copy beside each of paths of project, of the texts it has now,
	 * unsaved or not; of a folder with all it holds.
	 */
	void saveCopies(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<ProjectPath> paths) {
		host.awaits();
		holds.hold(project);
		host.written(() -> saveCopy(key, project, paths, 0, new ArrayList<>(),
				new ArrayList<>(), new HashMap<>()));
	}

	/**
	 * As {@link #saveCopies} for the file at path, one copy at a time.
	 */
	void saveCopyOf(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		if (copying.add(key + "/" + path)) {
			saveCopies(key, project, List.of(path));
		}
	}

	/**
	 * Tell which copy was saved, or how many where name is null, and why
	 * one was not, or null.
	 */
	void copied(int copies, @Nullable String name,
			@Nullable String failed) {
		if (copies == 0 && failed == null) {
			// The file went meanwhile: there is nothing to say.
			return;
		}
		String said = copies == 0 ? "" : copies == 1 && name != null
				? activity.getString(R.string.copy_saved_named, name)
				: activity.getString(R.string.nav_copies_saved, copies);
		host.tell(failed == null ? said : said.isEmpty() ? failed
				: said + ". " + failed);
	}

	private void saveCopy(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<ProjectPath> paths, int i,
			@NonNull List<ProjectPath> copies, @NonNull List<String> failed,
			@NonNull Map<String, Map<String, Boolean>> folders) {
		if (i == paths.size()) {
			if (!copies.isEmpty()) {
				host.comes(copies.get(0));
			}
			changed(key, copies);
			copying.remove(key + "/" + paths.get(0));
			copied(copies.size(), copies.isEmpty() ? null
					: Kept.of(key).called(copies.get(0).toString(), null),
					failed.isEmpty() ? null : failed.get(0));
			holds.release(project);
			return;
		}
		ProjectPath path = paths.get(i);
		Consumer<Map<String, Boolean>> save = there -> {
			Runnable next = () -> saveCopy(key, project, paths, i + 1, copies,
					failed, folders);
			String name = path.getFileName();
			if (!there.containsKey(name)) {
				// It went meanwhile.
				next.run();
				return;
			}
			boolean folder = Boolean.TRUE.equals(there.get(name));
			Naming naming = new Naming(new ArrayList<>(there.keySet()));
			ProjectPath copy = sibling(path, naming.copyOf(name, folder,
					activity.getString(R.string.copy_name)));
			there.put(copy.getFileName(), folder);
			projects.copyBeside(project.moment(), key, path, copy, folder,
					UniformTable.builtins(), copied -> {
						if (copied.problem() != null) {
							failed.add(activity.getString(
									R.string.copy_not_saved,
									SaidWords.of(activity, Said.of(
											Said.Kind.NAMED, path.getFileName(),
											copied.problem()))));
						} else {
							copies.add(copy);
						}
						if (copied.unkept() != null) {
							failed.add(activity.getString(
									R.string.library_not_kept,
									SaidWords.of(activity, copied.unkept())));
						}
						if (folder && copied.problem() == null) {
							keepLibrary(key, project, name, copy, next);
						} else {
							next.run();
						}
					});
		};
		// Read once: of three hundred beside each other each reading takes
		// longer than its copy.
		Map<String, Boolean> read = folders.get(path.getFolder());
		if (read != null) {
			save.accept(read);
			return;
		}
		Map<String, Boolean> names = new HashMap<>();
		folders.put(path.getFolder(), names);
		projects.change(key, store -> {
			if (store.list(path.getFolder().isEmpty() ? null
					: ProjectPath.of(path.getFolder()))
					instanceof ProjectStore.Entries listed) {
				for (ProjectStore.Entry entry : listed.entries()) {
					names.put(entry.name(), entry.folder());
				}
			}
			return new ProjectStore.Done(null);
		}, listed -> save.accept(names));
	}

	// A folder is a library by the file named like it (Contents): in the
	// copy of one, that file takes the copy's name, and so do the lines
	// that name it.
	private void keepLibrary(@NonNull String key,
			@NonNull OpenProject project, @NonNull String name,
			@NonNull ProjectPath copy, @NonNull Runnable next) {
		ProjectPath from = ProjectPath.of(
				copy + "/" + name + ShaderLanguage.INCLUDE);
		boolean[] library = {false};
		projects.change(key, store -> {
			library[0] = store.exists(from);
			return new ProjectStore.Done(null);
		}, asked -> {
			if (!library[0]) {
				next.run();
				return;
			}
			// Not a Reading: it says nothing once the screen is gone, and
			// the copy is made also then.
			project.readers(from, () -> true, told -> {
				if (told.givenUp() || told.unchecked() != null) {
					// The lines are not known: alone, the rename would break
					// them.
					next.run();
					return;
				}
				var rename = new RenameReferences.Rename(key, project, from,
						sibling(from, copy.getFileName() +
								ShaderLanguage.INCLUDE), told.beside());
				RenameReferences.load(project, told.all(), rename,
						() -> rename.run(moved -> {
							if (!(moved instanceof OpenProject.Renamed)) {
								next.run();
								return;
							}
							RenameReferences.change(project, told.all(),
									rename.from, rename.to, rename, () -> {
										// Making the copy is no step to undo.
										for (Document changed :
												rename.changed.keySet()) {
											changed.forgetHistory();
										}
										next.run();
									});
						}));
			});
		});
	}

	/** The names in the folder of path, as storage has them now. */
	void namesBeside(@NonNull String key, @NonNull ProjectPath path,
			@NonNull Consumer<List<String>> done) {
		List<String> names = new ArrayList<>();
		String folder = path.getFolder();
		projects.change(key, store -> {
			if (store.list(folder.isEmpty() ? null : ProjectPath.of(folder))
					instanceof ProjectStore.Entries listed) {
				for (ProjectStore.Entry entry : listed.entries()) {
					names.add(entry.name());
				}
			}
			return new ProjectStore.Done(null);
		}, listed -> done.accept(names));
	}

	void rename(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull List<String> names,
			@Nullable String shownAs) {
		if (deletionAsked(key, List.of(path))) {
			return;
		}
		Reading asked = read(project, List.of(path));
		// Its own name, also where a row names it by its path.
		String old = path.getFileName();
		names.remove(old);
		// Only a folder's row says what it is shown as: its name is as
		// typed, also where it ends like a shader's.
		boolean folder = shownAs != null;
		// The field has the name of the file.
		String called = old.equals(shownAs) ? null : shownAs;
		Naming naming = new Naming(names);
		RenameDialog.Shown[] shown = {null};
		// The lines of every file of the folder that name it change with it.
		CharSequence[] also = {null, null};
		// Whether the name was confirmed before the lines were known.
		boolean[] waiting = {false};
		// The name a vertex shader's pass is read for.
		String[] asking = {old};
		shown[0] = RenameDialog.show(activity, R.string.nav_rename,
				R.string.nav_rename, old, typed -> {
					String name = folder ? typed : Naming.renamed(old, typed);
					ProjectPath to = sibling(path, name);
					// Not yet there when the dialog opens, with the old name.
					if (shown[0] != null && to != null) {
						shown[0].tells(also[
								RenameReferences.Rename.follows(path, to)
										? 0 : 1]);
					}
					Naming.Problem problem = naming.check(name);
					if (shown[0] != null) {
						// An error wins over the line.
						Naming.Note note = folder ||
								problem != Naming.Problem.NONE
								? Naming.Note.NONE : naming.note(old, typed);
						shown[0].note(line(note),
								note == Naming.Note.VERTEX_LEFT
										? ShaderLanguage.vertexOf(old) : name,
								null);
					}
					asking[0] = name;
					if (!folder && to != null && !name.equals(old) &&
							problem == Naming.Problem.NONE &&
							ShaderLanguage.passOf(name) != null) {
						// What is added stays said above it.
						tellOlderPass(key, project, to, shown, asking,
								naming.note(old, typed) ==
										Naming.Note.ENDING_ADDED
										? activity.getString(
												R.string.nav_name_becomes, name)
										: null);
					}
					return NewSheet.describe(activity, problem, name);
				},
				under(called, activity.getString(R.string.nav_reading_by)),
				null, typed -> {
					String name = folder ? typed : Naming.renamed(old, typed);
					ProjectPath to = sibling(path, name);
					if (to == null || name.equals(old)) {
						shown[0].dismiss();
						return;
					}
					OpenProject.Readers told = asked.first();
					if (told == null) {
						waiting[0] = true;
						shown[0].await();
						return;
					}
					List<HostDirectives.Reference> named = told.all();
					boolean follow = shown[0].also();
					// What the project holds there, the open file too,
					// follows; the editor learns it from the project.
					ProjectPath running = project.running();
					var rename = new RenameReferences.Rename(key, project,
							path, to, told.beside());
					FileTexts.Callback<OpenProject.Moved> done = moved -> {
						if (moved instanceof OpenProject.Refused refused &&
								refused.refusal() ==
										ProjectStore.Refusal.EXISTS) {
							shown[0].fail(activity.getString(
									R.string.nav_name_taken,
									taken(refused, name)));
							return;
						}
						shown[0].dismiss();
						if (moved instanceof OpenProject.Renamed) {
							// The lines of a file under a folder that leave
							// it and come in again change unasked.
							RenameReferences.change(project,
									follow ? named : List.of(), rename.from,
									rename.to, rename, () -> {
										if (rename.named != null) {
											tellEntry(rename.named);
										} else {
											project.manifestNamed(
													this::tellEntry);
										}
									});
							follow(project, running, rename.from, rename.to);
						}
						answered(key, path, moved, R.string.nav_cannot_rename);
					};
					// In memory before it is renamed, so that no build finds
					// the old lines.
					RenameReferences.load(project, follow ? named : List.of(),
							rename, () -> rename.run(done));
				});
		if (asked.told == null) {
			shown[0].holdRoom();
		}
		shown[0].onDismiss(asked::end);
		asked.whenTold(() -> {
			// Cancel closes the dialog before it is heard of here.
			if (!shown[0].showing()) {
				return;
			}
			OpenProject.Readers told = asked.first();
			also[0] = RenameReferences.sentence(activity, told.all());
			also[1] = RenameReferences.sentence(activity, told.lines());
			shown[0].say(under(called, aboveName(project, path, told)));
			ProjectPath to = sibling(path, folder ? shown[0].name()
					: Naming.renamed(old, shown[0].name()));
			CharSequence lines = also[to != null &&
					!RenameReferences.Rename.follows(path, to) ? 1 : 0];
			shown[0].tells(lines);
			if (!waiting[0]) {
				return;
			}
			// What was not shown when it was confirmed is confirmed again.
			if (lines != null || told.givenUp()) {
				shown[0].resume();
			} else {
				shown[0].confirm();
			}
		});
	}

	// What the line under the name says, or 0 for none.
	@StringRes
	private static int line(@NonNull Naming.Note note) {
		return switch (note) {
			case NONE -> 0;
			case ENDING_ADDED -> R.string.nav_name_becomes;
			case NOT_LISTED -> R.string.nav_name_not_listed;
			case VERTEX_LEFT -> R.string.nav_name_vertex_left;
		};
	}

	// As New says it: a vertex shader beside a shader of an older version
	// makes that one an error, and its text is the person's.
	private void tellOlderPass(@NonNull String key,
			@NonNull OpenProject project, @NonNull ProjectPath vertex,
			@NonNull RenameDialog.Shown[] shown,
			@NonNull String[] asking, @Nullable String above) {
		ProjectFiles files = project.edited();
		ProjectPath[] pass = {null};
		projects.change(key, store -> {
			pass[0] = NewVertex.olderPass(vertex, files);
			return new ProjectStore.Done(null);
		}, read -> {
			// Only of the name that is typed still.
			if (pass[0] != null &&
					vertex.getFileName().equals(asking[0])) {
				shown[0].note(R.string.nav_new_vertex_needs,
						pass[0].getFileName(), above);
			}
		});
	}

	// What the rename dialog says above the name.
	@Nullable
	private CharSequence aboveName(@NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull OpenProject.Readers told) {
		return told.givenUp() ? readers(List.of(told))
				: told.all().isEmpty() ? uses(project, path) : null;
	}

	@Nullable
	private static CharSequence under(@Nullable String called,
			@Nullable CharSequence then) {
		return called != null ? join(called, then) : then;
	}

	private void tellEntry(@Nullable ProjectPath file) {
		if (file != null) {
			host.tell(activity.getString(R.string.nav_manifest_names,
					file.getFileName()));
		}
	}

	/** Ask where to move paths to. */
	void move(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<ProjectPath> paths, @NonNull Level from) {
		if (deletionAsked(key, paths)) {
			return;
		}
		moving.move(key, project, paths, from);
	}

	/** See {@link MovingFiles#undo}. */
	void undo(@NonNull Document.Link link) {
		moving.undo(link);
	}

	@NonNull
	static String taken(@NonNull OpenProject.Refused refused,
			@NonNull String chosen) {
		return refused.taken() != null
				? refused.taken().getFileName()
				: chosen;
	}

	/** The folders that hold paths changed. */
	void changed(@NonNull String key, @NonNull List<ProjectPath> paths) {
		Set<String> folders = new HashSet<>();
		for (ProjectPath path : paths) {
			folders.add(path.getFolder());
		}
		// Each folder told reads the library once more.
		if (folders.size() > 1) {
			host.changed(key);
		} else if (!paths.isEmpty()) {
			host.changed(key, paths.get(0));
		}
	}

	// What ran by the rule, as main.frag, keeps running under its new
	// name.
	static void follow(@NonNull OpenProject project,
			@Nullable ProjectPath running, @NonNull ProjectPath from,
			@NonNull ProjectPath to) {
		if (running == null ||
				!Moves.within(running.toString(), from.toString())) {
			return;
		}
		ProjectPath runs = ProjectPath.parse(Moves.renamed(
				running.toString(), from.toString(), to.toString())).value();
		if (!runs.equals(project.running())) {
			project.runThisFile(runs);
		}
	}

	// What a rename or deletion did, told and shown in the list.
	void answered(@NonNull String key, @NonNull ProjectPath path,
			@NonNull OpenProject.Moved moved, int failed) {
		if (moved instanceof OpenProject.Refused refused) {
			host.tell(activity.getString(failed, path.getFileName(),
					SaidWords.of(activity, refused.said())));
			if (refused.refusal() != ProjectStore.Refusal.ABSENT &&
					refused.refusal() != ProjectStore.Refusal.PARTIAL) {
				return;
			}
		}
		host.changed(key, path);
	}

	// What Delete, Rename and Move ask: who reads what they would take,
	// whether Undo could bring it back, and whether the wallpaper is in it.
	// Each answer is shown once it is there.
	final class Reading {
		// Asked off the main thread.
		volatile boolean wanted = true;
		// Nothing more is done with an answer.
		private boolean ended;
		// Held for a Delete until it ends: what asked for it may let it go.
		private OpenProject held;
		// Of each path, in their order.
		List<OpenProject.Readers> told;
		// More than is looked through before a deletion goes ahead.
		boolean beyond;
		// Null until it is known.
		Boolean undoable;
		// Whether an update of a library waits in one and goes too: known by
		// then.
		boolean waiting;
		// Asked for one file that may go without a question.
		Boolean there;
		// Only asked while the app is the wallpaper.
		final boolean wallpapers =
				ShaderWallpaperService.isActive(activity);
		boolean wallpaperKnown;
		Shown wallpaper;
		private Runnable then = () -> {
		};

		Reading(OpenProject project, List<ProjectPath> paths) {
			// Before the reading, on the one queue.
			if (wallpapers) {
				holds.projects().onLibrary(library ->
								holds.projects().copies(
										ShaderEditorApp.preferences
												.getWallpaperShader()),
						problem -> Copies.NONE, copies -> {
							wallpaper = LiveWallpaper.shown(activity, copies);
							wallpaperKnown = true;
							news();
						});
			}
			project.waiting(paths, waiting -> this.waiting = waiting);
			boolean[] all = {true};
			int[] waiting = {paths.size()};
			for (ProjectPath path : paths) {
				project.undoable(path, kept -> {
					all[0] &= kept;
					if (--waiting[0] == 0) {
						undoable = all[0];
						news();
					}
				});
			}
			project.readers(paths, () -> wanted, () -> {
				beyond = true;
				news();
			}, told -> {
				this.told = left(told, paths);
				news();
			});
		}

		OpenProject.Readers first() {
			return told != null ? told.get(0) : null;
		}

		private void news() {
			if (!ended && !activity.isFinishing() && !activity.isDestroyed()) {
				then.run();
			}
		}

		void end() {
			ended = true;
			wanted = false;
			OpenProject project = held;
			held = null;
			if (project != null) {
				holds.release(project);
			}
		}

		// Whether all is told that says whether one file has to be asked
		// about.
		private boolean answered() {
			return told != null && undoable != null && there != null &&
					(!wallpapers || wallpaperKnown);
		}

		// Run shown now and after each answer.
		void follow(Runnable shown) {
			then = shown;
			news();
		}

		// Run action once, when the readers are known.
		void whenTold(Runnable action) {
			follow(() -> {
				if (told != null) {
					then = () -> {
					};
					action.run();
				}
			});
		}
	}

	// told without those among paths and below as users.
	@NonNull
	private static List<OpenProject.Readers> left(
			@NonNull List<OpenProject.Readers> told,
			@NonNull List<ProjectPath> paths) {
		List<OpenProject.Readers> left = new ArrayList<>();
		for (OpenProject.Readers readers : told) {
			List<ProjectPath> users = new ArrayList<>();
			for (ProjectPath user : readers.users()) {
				if (!Moves.within(user, paths)) {
					users.add(user);
				}
			}
			left.add(new OpenProject.Readers(readers.lines(), users,
					readers.givenUp(), readers.unchecked(), readers.beside(),
					readers.besideLines(), readers.leaving()));
		}
		return left;
	}

	// Of what was asked last.
	private Reading chosen;
	// The one Delete that waits to learn whether it has to ask, and of which
	// file; null when none does.
	private Runnable settle;
	private String settles;
	// Of the Deletes that ask, which go on when something else is asked.
	private final List<Reading> forced = new ArrayList<>();
	private boolean destroyed;

	/** Whether a Delete neither asks nor has deleted yet. */
	boolean deletionWaits() {
		return settle != null;
	}

	/** A Delete that waits is not wanted any more. */
	void cancelDeletion() {
		if (settle != null) {
			settle = null;
			last(null);
		}
	}

	// Whether one of paths is what a Delete waits for. Until it asks or the
	// file goes, nothing else is begun with that file: its name would change
	// under the question, or be gone when confirmed.
	private boolean deletionAsked(@NonNull String key,
			@NonNull List<ProjectPath> paths) {
		for (ProjectPath path : paths) {
			if (settle != null && (key + "/" + path).equals(settles)) {
				return true;
			}
		}
		return false;
	}

	// Only what was asked last is acted on.
	void last(@Nullable Reading next) {
		// A Delete that still waits is not lost to what is asked next.
		if (settle != null) {
			settle.run();
		}
		if (chosen != null) {
			chosen.end();
		}
		chosen = next;
	}

	/** End what is being read, as the screen goes. */
	void destroy() {
		destroyed = true;
		settle = null;
		for (Reading asking : forced) {
			asking.end();
		}
		last(null);
	}

	@NonNull
	Reading read(@NonNull OpenProject project,
			@NonNull List<ProjectPath> paths) {
		Reading asked = new Reading(project, paths);
		last(asked);
		return asked;
	}

	@NonNull
	private Reading readToDelete(@NonNull OpenProject project,
			@NonNull List<ProjectPath> paths) {
		Reading asked = read(project, paths);
		holds.hold(project);
		asked.held = project;
		return asked;
	}

	/**
	 * Delete the files and folders at paths, one shown as name. One file
	 * that Undo brings back, that nothing reads and that is not the
	 * wallpaper goes without a question; anything else is asked about.
	 */
	void delete(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<ProjectPath> paths, @NonNull String name,
			boolean folders) {
		delete(key, project, paths, name, folders ? paths.size() : 0, () -> {
		});
	}

	/**
	 * The same; settled runs once it asks or the file goes, but not where
	 * that is cancelled or the screen goes before.
	 */
	void delete(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<ProjectPath> paths, @NonNull String name,
			int folders, @NonNull Runnable settled) {
		String where = paths.size() == 1
				? host.where(key, paths.get(0), name) : null;
		if (folders > 0 || paths.size() > 1) {
			settled.run();
			question(key, project, paths, paths.size() == 1 ? name
					: name(paths), where, folders, this::readers,
					readToDelete(project, paths));
			return;
		}
		ProjectPath path = paths.get(0);
		String id = key + "/" + path;
		if (settle != null && id.equals(settles)) {
			// The second tap of one.
			settled.run();
			return;
		}
		Reading asked = readToDelete(project, paths);
		settles = id;
		// By the question, or the file goes.
		Runnable now = () -> {
			settle = null;
			settled.run();
			if (asked.ended) {
				return;
			} else if (project.closed()) {
				asked.end();
			} else if (Boolean.FALSE.equals(asked.there)) {
				// It went before; the list did not show that yet.
				asked.end();
				if (project.unsaved().contains(path)) {
					host.tell(activity.getString(R.string.nav_cannot_delete,
							path.getFileName(), SaidWords.of(activity,
									Said.of(Said.Kind.IS_GONE))));
				}
				host.changed(key, path);
			} else if (asked.answered() && asked.undoable &&
					// The app reads the manifest.
					!path.getFileName().equals(
							ProjectManifest.FILE.toString()) &&
					readers(asked.told) == null &&
					uses(project, path) == null &&
					!isIn(key, asked, true, paths) &&
					!isIn(key, asked, false, paths)) {
				Deleting.delete(activity, holds, project, paths, name, where,
						false,
						results -> deleted(key, project, results));
				asked.end();
			} else {
				// The dialog follows its answers, whatever is asked next.
				if (chosen == asked) {
					chosen = null;
					forced.add(asked);
				}
				question(key, project, paths, name, where, 0, this::readers,
						asked);
			}
		};
		settle = now;
		project.exists(path, there -> {
			asked.there = there;
			asked.news();
		});
		asked.follow(() -> {
			if (asked.answered() || asked.beyond) {
				now.run();
			}
		});
		// Where the answers take long, the question comes without them.
		new Handler(Looper.getMainLooper()).postDelayed(() -> {
			if (settle == now) {
				now.run();
			}
		}, answersMs);
	}

	// Whether what the wallpaper shows at home, or else what only the lock
	// screen shows, is at or under one of paths.
	private boolean isIn(@NonNull String key, @NonNull Reading asked,
			boolean home, @NonNull List<ProjectPath> paths) {
		Shown shown = asked.wallpaper;
		ProjectPath file = shown == null ? null
				: home ? shown.home()
				: shown.onlyLocked(shown.lock()) ? shown.lock() : null;
		if (!holds.projects().isLibrary(key) || file == null) {
			return false;
		}
		for (ProjectPath path : paths) {
			if (Moves.within(file.toString(), path.toString())) {
				return true;
			}
		}
		return false;
	}

	@NonNull
	private static CharSequence after(@Nullable String where,
			@NonNull CharSequence text) {
		return where != null ? join(where, text) : text;
	}

	@NonNull
	private static CharSequence join(@NonNull String first,
			@Nullable CharSequence then) {
		return then != null ? first + "\n\n" + then : first;
	}

	/**
	 * Delete for the folder path of a library, where the question names the
	 * lines that include it.
	 */
	void remove(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		// The library was read meanwhile; a closed project answers nothing.
		if (project.closed()) {
			host.tell(activity.getString(R.string.nav_cannot_delete,
					path.getFileName(), SaidWords.of(activity,
					Said.of(Said.Kind.FOLDER_CLOSED))));
			return;
		}
		question(key, project, List.of(path), path.getFileName(),
				host.where(key, path, path.getFileName()), 1, all -> {
			OpenProject.Readers told = all.get(0);
			List<HostDirectives.Reference> lines = new ArrayList<>();
			for (HostDirectives.Reference line : told.lines()) {
				if (!Moves.within(line.file().toString(), path.toString())) {
					lines.add(line);
				}
			}
			if (lines.isEmpty()) {
				return readers(all);
			}
			String included = activity.getString(R.string.library_included,
					RenameReferences.lines(activity, lines));
			CharSequence missing = notChecked(all);
			// There may be more lines than those read.
			return missing != null ? join(included, missing) : included;
		}, read(project, List.of(path)));
	}

	// Asks at once. Who uses it and the wallpaper are told in the same
	// dialog as they are known. What Undo cannot bring back is deleted
	// only once all that was told, or that who uses it is not known.
	private void question(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<ProjectPath> paths, @NonNull String name,
			@Nullable String where, int folders, @NonNull Uses uses,
			@NonNull Reading asked) {
		int count = paths.size();
		AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(R.string.delete_shader_title,
						name))
				// Replaced once the dialog is there.
				.setMessage(after(where, say(count, R.string.nav_reading_by,
						R.string.nav_reading_by_several)))
				.setPositiveButton(R.string.nav_delete, (d, which) ->
						// Asked again where Undo went since this was told.
						Deleting.delete(activity, holds, project, paths, name,
								where, Boolean.FALSE.equals(asked.undoable),
								results -> deleted(key, project, results)))
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		// What asked for it, a sheet or a menu, closes as this opens: the
		// second tap of a double tap comes down beside it.
		dialog.setCanceledOnTouchOutside(false);
		dialog.setOnDismissListener(d -> asked.end());
		dialog.show();
		View delete = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
		TextView message = dialog.findViewById(android.R.id.message);
		boolean early = asked.told == null;
		asked.follow(() -> {
			if (Boolean.FALSE.equals(asked.there)) {
				// Learned late: there is nothing to ask about.
				dialog.dismiss();
				host.changed(key, paths.get(0));
				return;
			}
			CharSequence used = null;
			if (asked.told != null) {
				used = uses.of(asked.told);
				if (used == null) {
					used = say(count, R.string.nav_read_by_nothing,
							R.string.nav_read_by_nothing_several);
				}
			} else if (asked.beyond) {
				// Read no further: the person is told it is not known.
				asked.wanted = false;
				used = say(count, R.string.nav_read_by_unknown,
						R.string.nav_read_by_unknown_several);
			}
			// Room for three lines while it is read.
			CharSequence told = used != null ? used
					: say(count, R.string.nav_reading_by,
							R.string.nav_reading_by_several) + "\n\n";
			if (isIn(key, asked, false, paths)) {
				told = join(say(count, R.string.delete_is_lock_screen,
						R.string.delete_has_lock_screen), told);
			}
			if (isIn(key, asked, true, paths)) {
				told = join(say(count, R.string.delete_is_wallpaper,
						R.string.delete_has_wallpaper), told);
			}
			if (Boolean.FALSE.equals(asked.undoable)) {
				told = join(activity.getString(
						R.string.nav_delete_no_undo), told);
			}
			if (asked.waiting) {
				told = join(activity.getString(
						R.string.library_delete_update), told);
			}
			if (folders > 0) {
				told = join(say(folders, R.string.nav_delete_folder,
						R.string.nav_delete_folders), told);
			}
			told = after(where, told);
			if (message != null && !TextUtils.equals(message.getText(),
					told)) {
				dialog.setMessage(told);
			}
			delete.setEnabled(asked.undoable != null &&
					(asked.undoable || used != null));
		});
		if (early && message != null) {
			// What comes now is said once.
			message.setAccessibilityLiveRegion(
					View.ACCESSIBILITY_LIVE_REGION_POLITE);
		}
	}

	// What went is told with one Undo, which goes with the message.
	private void deleted(@NonNull String key, @NonNull OpenProject project,
			@NonNull Map<ProjectPath, OpenProject.Moved> results) {
		if (results.size() == 1) {
			ProjectPath path = results.keySet().iterator().next();
			OpenProject.Moved moved = results.get(path);
			if (moved instanceof OpenProject.Deleted deleted &&
					deleted.undo() != null) {
				holds.offer(new ProjectHolds.Offer(key, project,
						List.of(deleted.undo()), activity.getString(
								R.string.nav_deleted, path.getFileName())));
			}
			answered(key, path, moved, R.string.nav_cannot_delete);
			return;
		}
		List<ProjectPath> gone = new ArrayList<>();
		List<OpenProject.Undo> undos = new ArrayList<>();
		String failed = null;
		for (Map.Entry<ProjectPath, OpenProject.Moved> result :
				results.entrySet()) {
			if (result.getValue() instanceof OpenProject.Deleted deleted) {
				gone.add(result.getKey());
				if (deleted.undo() != null) {
					undos.add(deleted.undo());
				}
			} else if (failed == null && result.getValue()
					instanceof OpenProject.Refused refused &&
					// It went before, as was asked.
					refused.refusal() != ProjectStore.Refusal.ABSENT) {
				failed = activity.getString(R.string.nav_cannot_delete,
						result.getKey().getFileName(),
						SaidWords.of(activity, refused.said()));
			}
		}
		String said = gone.isEmpty() ? failed : activity.getString(
				R.string.nav_deleted, name(gone)) +
				(failed != null ? ". " + failed : "");
		if (!undos.isEmpty()) {
			holds.offer(new ProjectHolds.Offer(key, project, undos, said));
		} else if (said != null) {
			host.tell(said);
		}
		changed(key, new ArrayList<>(results.keySet()));
	}

	/** Tell what can be undone, also what the screen before offered. */
	void sayOffered() {
		ProjectHolds.Offer offer = holds.offered();
		if (offer == null || destroyed) {
			return;
		}
		host.tell(offer.said(), () -> {
			if (!holds.take(offer)) {
				return;
			}
			if (offer.moves() != null) {
				moving.undo(offer.moves());
				holds.release(offer.project());
			} else {
				holds.changing(offer.key());
				putBack(offer, offer.undos().size() - 1,
						new ArrayList<>(), null);
			}
		}, () -> {
			// A message that goes with its screen ends nothing.
			if (!destroyed) {
				holds.end(offer);
			}
		});
	}

	// The last deleted first, so that what was shown before is shown again.
	// What cannot go back now can be asked for once more.
	private void putBack(@NonNull ProjectHolds.Offer offer, int i,
			@NonNull List<OpenProject.Undo> left, @Nullable String why) {
		if (i < 0) {
			holds.still(offer.key());
			List<ProjectPath> paths = new ArrayList<>();
			for (OpenProject.Undo undo : left) {
				paths.add(undo.path());
			}
			if (!left.isEmpty()) {
				holds.offer(new ProjectHolds.Offer(offer.key(),
						offer.project(), left, activity.getString(
								R.string.nav_not_put_back, name(paths), why)));
			}
			for (OpenProject.Undo undo : offer.undos()) {
				paths.add(undo.path());
			}
			changed(offer.key(), paths);
			holds.release(offer.project());
			return;
		}
		OpenProject.Undo undo = offer.undos().get(i);
		offer.project().restore(undo, moved -> {
			String reason = why;
			if (moved instanceof OpenProject.Refused refused) {
				left.add(0, undo);
				reason = SaidWords.of(activity, refused.said());
			} else if (undo.shown() != null &&
					((OpenProject.Restored) moved).path().equals(undo.path())) {
				host.show(offer.key(), undo.shown());
			}
			putBack(offer, i - 1, left, reason);
		});
	}

	// Why who reads them may not be all that is told, or null.
	@Nullable
	private CharSequence notChecked(@NonNull List<OpenProject.Readers> told) {
		boolean givenUp = false;
		for (OpenProject.Readers readers : told) {
			if (readers.unchecked() != null) {
				return activity.getString(R.string.nav_not_checked,
						readers.unchecked());
			}
			givenUp |= readers.givenUp();
		}
		return givenUp ? say(told.size(), R.string.nav_read_by_unknown,
				R.string.nav_read_by_unknown_several) : null;
	}

	// The shaders that read it, the running one first, two named; nothing
	// where none does.
	@Nullable
	CharSequence readers(@NonNull List<OpenProject.Readers> told) {
		Set<ProjectPath> all = new LinkedHashSet<>();
		for (OpenProject.Readers readers : told) {
			all.addAll(readers.users());
		}
		List<ProjectPath> users = new ArrayList<>(all);
		if (users.isEmpty()) {
			return notChecked(told);
		}
		String named = named(users, 0) + (users.size() > 1
				? ", " + named(users, 1) : "");
		return users.size() > 2
				? activity.getString(R.string.nav_read_by_more, named,
				users.size() - 2)
				: activity.getString(R.string.nav_read_by, named);
	}

	// As the row over the code tells files apart; every folder shader has a
	// main.frag, so that one is told with its folder also when alone.
	@NonNull
	static String named(@NonNull List<ProjectPath> users, int at) {
		String name = ProjectRow.names(users).get(at);
		String folder = users.get(at).getFolder();
		return name.equals(ProjectManifest.MAIN.toString()) &&
				!folder.isEmpty()
				? folder.substring(folder.lastIndexOf('/') + 1) + "/" + name
				: name;
	}

	// What the running shader would miss, said before it happens.
	@Nullable
	private CharSequence uses(@NonNull OpenProject project,
			@NonNull ProjectPath path) {
		ProjectPath running = project.running();
		return running != null && !running.equals(path) &&
				project.uses(path)
				? activity.getString(R.string.nav_used_by,
						named(List.of(running), 0))
				: null;
	}

	@Nullable
	private static ProjectPath sibling(@NonNull ProjectPath path,
			@NonNull String name) {
		String at = path.toString();
		int slash = at.lastIndexOf('/');
		var parsed = ProjectPath.parse(slash < 0
				? name
				: at.substring(0, slash + 1) + name);
		return parsed.isSuccess() ? parsed.value() : null;
	}
}
