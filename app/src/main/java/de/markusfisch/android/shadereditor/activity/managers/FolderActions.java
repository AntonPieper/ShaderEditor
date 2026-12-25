package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.DialogInterface;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Moves;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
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
	/** What the drawer does for the actions. */
	interface Host {
		/** Open the file at path of key, as a tap does. */
		void open(@NonNull String key, @NonNull ProjectPath path);

		/** Choose what to share of folder of key. */
		void share(@NonNull String key, @NonNull ProjectPath folder);

		/** The folder that holds path changed. */
		void changed(@NonNull String key, @NonNull ProjectPath path);

		/** Show the file at path of key again, as before it was deleted. */
		void show(@NonNull String key, @NonNull ProjectPath path);

		/**
		 * Let the user choose the folder to move the file called file,
		 * of from, to.
		 */
		void chooseFolder(@NonNull Level from, @NonNull String file,
				@NonNull Chosen chosen);

		/**
		 * Tell message over the drawer, with Undo when not null; gone
		 * runs once it went, if not null.
		 */
		void tell(@NonNull String message, @Nullable Runnable undo,
				@Nullable Runnable gone);

		default void tell(@NonNull String message) {
			tell(message, null, null);
		}
	}

	/** Takes the folder of level, named name, chosen in chooser. */
	interface Chosen {
		void use(@NonNull FolderChooser chooser, @NonNull Level level,
				@NonNull String name);
	}

	/** The line of a deletion about who reads what goes. */
	private interface Uses {
		@Nullable
		CharSequence of(@NonNull OpenProject.Readers readers);
	}

	private final Activity activity;
	private final ProjectHolds holds;
	private final Projects projects;
	private final Host host;

	FolderActions(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull Host host) {
		this.activity = activity;
		this.holds = holds;
		projects = holds.projects();
		this.host = host;
	}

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
			case RUN -> {
				project.runThisFile(path);
				host.open(key, path);
			}
			case SHARE -> host.share(key, path);
			case SAVE_COPY -> saveCopy(key, project, path,
					source.namesBeside(path), row.kind() == Row.Kind.FOLDER);
			case RENAME -> rename(key, project, path,
					source.namesBeside(path), row.kind() == Row.Kind.FOLDER
							? both(row, path) : null);
			case MOVE -> move(key, project, path, level);
			case DELETE -> delete(key, project, path,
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

	// A copy beside it with the texts it has now, unsaved or not; of a
	// folder with all it holds.
	private void saveCopy(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull List<String> names,
			boolean folder) {
		Naming naming = new Naming(names);
		ProjectPath copy = sibling(path, folder
				? naming.unused(path.getFileName() + " copy", "")
				: naming.copyOf(path.getFileName()));
		if (copy == null) {
			return;
		}
		projects.copyBeside(project.moment(), key, path, copy, folder,
				UniformTable.builtins(), copied -> {
					if (copied.problem() != null) {
						host.tell(activity.getString(R.string.copy_not_saved,
								SaidWords.of(activity, Said.of(
								Said.Kind.NAMED, path.getFileName(),
								copied.problem()))));
					} else if (copied.unkept() != null) {
						host.tell(activity.getString(R.string.library_not_kept,
								SaidWords.of(activity, copied.unkept())));
					}
					host.changed(key, copy);
				});
	}

	void rename(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull List<String> names,
			@Nullable String shownAs) {
		Reading asked = take(project, path);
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
										? ShaderLanguage.vertexOf(old) : name);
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
					OpenProject.Readers told = asked.told;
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
			OpenProject.Readers told = asked.told;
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

	// What the rename dialog says above the name.
	@Nullable
	private CharSequence aboveName(@NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull OpenProject.Readers told) {
		return told.givenUp() ? readers(told)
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

	// The lines that name it, and its own that name others, change with
	// it: without them it is broken.
	void move(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull Level from) {
		// The folders of the chooser are listed on the queue the reading
		// takes: who names the file is read once a folder is chosen.
		menuClosed();
		last(null);
		String file = path.getFileName();
		host.chooseFolder(from, file, (chooser, level, name) -> {
			Reading asked = new Reading(project, path);
			last(asked);
			chooser.onGone(level, asked::end);
			if (asked.told == null) {
				chooser.refuse(activity.getString(R.string.nav_reading_by));
			}
			asked.whenTold(() -> {
				// Not when the user left, or went on to another folder.
				if (chooser.shows(level)) {
					move(key, project, path, level, name, chooser,
							asked.told);
				}
			});
		});
	}

	private void move(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull Level level,
			@NonNull String name, @NonNull FolderChooser chooser,
			@NonNull OpenProject.Readers told) {
		List<HostDirectives.Reference> named = told.all();
		String file = path.getFileName();
		ProjectPath to = ProjectPath.parse(level.path() != null
				? level.path() + "/" + file
				: file).value();
		ProjectPath running = project.running();
		// Until Undo is gone, which needs the documents changed.
		holds.hold(project);
		var rename = new RenameReferences.Rename(key, project, path, to,
				told.beside());
		FileTexts.Callback<OpenProject.Moved> done = moved -> {
			if (moved instanceof OpenProject.Renamed) {
				RenameReferences.change(project, named, rename.from,
						rename.to, rename,
						() -> rename.otherLibraries(other ->
						host.tell(moved(file, name, told, other),
								() -> undo(rename),
								() -> holds.release(project))));
				follow(project, running, rename.from, rename.to);
				host.changed(key, to);
			} else {
				holds.release(project);
			}
			if (moved instanceof OpenProject.Refused refused &&
					refused.refusal() == ProjectStore.Refusal.EXISTS) {
				chooser.refuse(activity.getString(
						R.string.nav_name_taken, taken(refused, file)));
				return;
			}
			chooser.dismiss();
			answered(key, path, moved, R.string.nav_cannot_move);
		};
		RenameReferences.load(project, named, rename, () ->
				rename.run(done));
	}

	@NonNull
	private static String taken(@NonNull OpenProject.Refused refused,
			@NonNull String chosen) {
		return refused.taken() != null
				? refused.taken().getFileName()
				: chosen;
	}

	private String moved(@NonNull String file, @NonNull String to,
			@NonNull OpenProject.Readers told, boolean otherLibraries) {
		String moved = activity.getString(otherLibraries
				? R.string.nav_moved_libraries
				: R.string.nav_moved, file, to);
		return told.givenUp() ? moved + ". " + readers(told) : moved;
	}

	// One Undo in a file whose lines the rename changed renames the file
	// back and takes back those lines in every file, or does nothing and
	// says why: a file changed since, or the old name is taken. A move is
	// taken back likewise, also from its message.
	void undo(@NonNull Document.Link link) {
		if (!(link instanceof RenameReferences.Rename rename) ||
				rename.taking) {
			return;
		}
		OpenProject project = rename.project;
		boolean moves = rename.moves();
		ProjectPath changed = RenameReferences.changedSince(rename);
		if (changed != null) {
			host.tell(activity.getString(moves
							? R.string.nav_move_not_undone
							: R.string.rename_not_undone,
					rename.from.getFileName(), changed.getFileName()));
			return;
		}
		holds.hold(project);
		ProjectPath running = project.running();
		RenameReferences.takeBack(rename, moved -> {
			if (moved instanceof OpenProject.Renamed) {
				follow(project, running, rename.to, rename.from);
				host.tell(activity.getString(moves
								? R.string.nav_moved_back
								: R.string.rename_undone,
						rename.from.getFileName()));
				if (moves) {
					host.changed(rename.key, rename.from);
				}
			}
			answered(rename.key, rename.to, moved, moves
					? R.string.nav_cannot_move
					: R.string.nav_cannot_rename);
			holds.release(project);
		});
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
	private void answered(@NonNull String key, @NonNull ProjectPath path,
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

	// What the row's menu asks: who reads what Delete, Rename or Move
	// would take, whether Undo could bring it back, and whether the
	// wallpaper is in it. Asked while the menu is open; each answer is
	// shown once it is there.
	private final class Reading {
		// Asked off the main thread.
		volatile boolean wanted = true;
		// Nothing more is done with an answer.
		private boolean ended;
		OpenProject.Readers told;
		// More than is looked through before a deletion goes ahead.
		boolean beyond;
		// Null until it is known.
		Boolean undoable;
		// Only asked while the app is the wallpaper.
		final boolean wallpapers =
				ShaderWallpaperService.isActive(activity);
		boolean wallpaperKnown;
		ProjectPath wallpaper;
		private Runnable then = () -> {
		};

		Reading(OpenProject project, ProjectPath path) {
			// Before the reading, on the one queue.
			if (wallpapers) {
				holds.projects().onLibrary(library ->
								library.wallpaperFile(holds.projects()
												.wallpaper().current(),
										ShaderEditorApp.preferences
												.getWallpaperShader()),
						problem -> null, file -> {
							wallpaper = file;
							wallpaperKnown = true;
							news();
						});
			}
			project.undoable(path, kept -> {
				undoable = kept;
				news();
			});
			project.readers(path, () -> wanted, () -> {
				beyond = true;
				news();
			}, told -> {
				this.told = told;
				news();
			});
		}

		private void news() {
			if (!ended && !activity.isFinishing() && !activity.isDestroyed()) {
				then.run();
			}
		}

		void end() {
			ended = true;
			wanted = false;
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

	// The menu's, and the one of what was chosen last.
	private Reading reading;
	private Reading chosen;
	private boolean destroyed;

	// Only what was asked last is acted on.
	private void last(@Nullable Reading next) {
		if (chosen != null) {
			chosen.end();
		}
		chosen = next;
	}

	/** End what is being read, as the screen goes. */
	void destroy() {
		destroyed = true;
		menuClosed();
		last(null);
	}

	/** The menu of the row of path opened: one of them may be chosen. */
	void menuOpened(@NonNull OpenProject project, @NonNull ProjectPath path) {
		reading = new Reading(project, path);
	}

	/** The menu closed; an action chosen in it took the reading before. */
	void menuClosed() {
		if (reading != null) {
			reading.end();
			reading = null;
		}
	}

	// What the menu read for the chosen action, or a new reading.
	@NonNull
	private Reading take(@NonNull OpenProject project,
			@NonNull ProjectPath path) {
		Reading asked = reading != null ? reading : new Reading(project, path);
		reading = null;
		last(asked);
		return asked;
	}

	/** Ask whether to delete the file or folder at path, shown as name. */
	void delete(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull String name, boolean folder) {
		question(key, project, path, name, folder, this::readers);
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
		question(key, project, path, path.getFileName(), true, told -> {
			List<HostDirectives.Reference> lines = new ArrayList<>();
			for (HostDirectives.Reference line : told.lines()) {
				if (!Moves.within(line.file().toString(), path.toString())) {
					lines.add(line);
				}
			}
			if (lines.isEmpty()) {
				return readers(told);
			}
			String included = activity.getString(R.string.library_included,
					RenameReferences.lines(activity, lines));
			// There may be more lines than those read.
			return told.givenUp()
					? join(included, activity.getString(
							R.string.nav_read_by_unknown))
					: included;
		});
	}

	// Asks at once. Who uses it and the wallpaper are told in the same
	// dialog as they are known. What Undo cannot bring back is deleted
	// only once all that was told, or that who uses it is not known.
	private void question(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull String name, boolean folder,
			@NonNull Uses uses) {
		Reading asked = take(project, path);
		boolean library = holds.projects().isLibrary(key);
		AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(R.string.delete_shader_title,
						name))
				// Replaced once the dialog is there.
				.setMessage(activity.getString(R.string.nav_reading_by))
				.setPositiveButton(R.string.nav_delete, (d, which) ->
						Deleting.delete(activity, holds, project, path, moved -> {
							if (moved instanceof OpenProject.Deleted deleted &&
									deleted.undo() != null) {
								offer(R.string.nav_deleted, null, key,
										project, deleted.undo());
							}
							answered(key, path, moved,
									R.string.nav_cannot_delete);
						}))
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
			CharSequence used = null;
			if (asked.told != null) {
				used = uses.of(asked.told);
				if (used == null) {
					used = activity.getString(R.string.nav_read_by_nothing);
				}
			} else if (asked.beyond) {
				// Read no further: the person is told it is not known.
				asked.wanted = false;
				used = activity.getString(R.string.nav_read_by_unknown);
			}
			ProjectPath its = asked.wallpaper;
			boolean in = library && its != null && (its.equals(path) ||
					folder && its.toString().startsWith(path + "/"));
			// Room for three lines while it is read.
			CharSequence told = used != null ? used
					: activity.getString(R.string.nav_reading_by) + "\n\n";
			if (in) {
				told = join(activity.getString(
						R.string.delete_is_wallpaper), told);
			}
			if (Boolean.FALSE.equals(asked.undoable)) {
				told = join(activity.getString(
						R.string.nav_delete_no_undo), told);
			}
			if (folder) {
				told = join(activity.getString(
						R.string.nav_delete_folder), told);
			}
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

	// Once the message goes, so does Undo.
	private void offer(int message, @Nullable String reason,
			@NonNull String key, @NonNull OpenProject project,
			@NonNull OpenProject.Undo undo) {
		holds.offer(new ProjectHolds.Offer(key, project, undo,
				activity.getString(message, undo.path().getFileName(),
						reason)));
	}

	/** Tell what can be undone, also what the screen before offered. */
	void sayOffered() {
		ProjectHolds.Offer offer = holds.offered();
		if (offer == null || destroyed) {
			return;
		}
		host.tell(offer.said(), () -> {
			if (holds.take(offer)) {
				putBack(offer);
			}
		}, () -> {
			// A message that goes with its screen ends nothing.
			if (!destroyed) {
				holds.end(offer);
			}
		});
	}

	private void putBack(@NonNull ProjectHolds.Offer offer) {
		OpenProject.Undo undo = offer.undo();
		offer.project().restore(undo, moved -> {
			ProjectPath at = undo.path();
			if (moved instanceof OpenProject.Refused refused) {
				offer(R.string.nav_not_put_back,
						SaidWords.of(activity, refused.said()),
						offer.key(), offer.project(), undo);
			} else {
				at = ((OpenProject.Restored) moved).path();
				if (undo.shown() != null && at.equals(undo.path())) {
					host.show(offer.key(), undo.shown());
				}
			}
			host.changed(offer.key(), at);
			holds.release(offer.project());
		});
	}

	// The shaders that read it, the running one first, two named; nothing
	// where none does.
	@Nullable
	private CharSequence readers(@NonNull OpenProject.Readers readers) {
		List<ProjectPath> users = readers.users();
		if (users.isEmpty()) {
			return readers.givenUp()
					? activity.getString(R.string.nav_read_by_unknown)
					: null;
		}
		String named = users.get(0).getFileName() + (users.size() > 1
				? ", " + users.get(1).getFileName() : "");
		return users.size() > 2
				? activity.getString(R.string.nav_read_by_more, named,
				users.size() - 2)
				: activity.getString(R.string.nav_read_by, named);
	}

	// What the running shader would miss, said before it happens.
	@Nullable
	private CharSequence uses(@NonNull OpenProject project,
			@NonNull ProjectPath path) {
		ProjectPath running = project.running();
		return running != null && !running.equals(path) &&
				project.uses(path)
				? activity.getString(R.string.nav_used_by,
						running.getFileName())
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
