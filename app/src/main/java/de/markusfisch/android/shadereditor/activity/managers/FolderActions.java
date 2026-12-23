package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Moves;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.NewSheet;
import de.markusfisch.android.shadereditor.widget.RenameDialog;

/**
 * Does what the menu of a row of a folder offers. Files are renamed
 * and deleted by their project, together with what it holds of them,
 * and duplicated on the queue of the projects. Call it on the main
 * thread.
 */
final class FolderActions {
	/** What the drawer does for the actions. */
	interface Host {
		/** Open the file at path of key, as a tap does. */
		void open(@NonNull String key, @NonNull ProjectPath path);

		/** Show the New sheet for folder of key. */
		void showNew(@NonNull String key, @NonNull ProjectPath folder);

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
			case NEW_HERE -> host.showNew(key, path);
			case DUPLICATE -> duplicate(key, project, path,
					source.namesBeside(path));
			case RENAME -> {
				List<String> names = source.namesBeside(path);
				ask(project, path, told ->
						rename(key, project, path, names, told));
			}
			case MOVE -> ask(project, path, told ->
					move(key, project, path, level, told));
			case DELETE -> delete(key, project, path, row.name(),
					row.kind() == Row.Kind.FOLDER);
			default -> {
			}
		}
	}

	// A copy of the text it has now, unsaved or not, beside it.
	private void duplicate(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull List<String> names) {
		ProjectPath copy = sibling(path,
				new Naming(names).copyOf(path.getFileName()));
		if (copy == null) {
			return;
		}
		project.copyTo(new ProjectStore() {
			@Override
			public Read read(ProjectPath read) {
				return null;
			}

			@Override
			public Change write(ProjectPath written, Source source,
					String expected) {
				return projects.files(key).write(copy, source, null);
			}

			@Override
			public Change write(ProjectPath written, byte[] bytes,
					String expected) {
				return projects.files(key).write(copy, bytes, null);
			}
		}, List.of(path), problems -> {
			String problem = problems.get(path);
			if (problem != null) {
				host.tell(activity.getString(R.string.nav_cannot_duplicate,
						path.getFileName(), problem));
			}
			host.changed(key, copy);
		});
	}

	private void rename(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull List<String> names,
			@NonNull OpenProject.Readers told) {
		List<HostDirectives.Reference> named = told.lines();
		// Its own name, also where a row names it by its path.
		String old = path.getFileName();
		names.remove(old);
		Naming naming = new Naming(names);
		RenameDialog.Shown[] shown = {null};
		// The lines of every file of the folder that name it change with it.
		CharSequence also = RenameReferences.sentence(activity, named);
		shown[0] = RenameDialog.show(activity, R.string.nav_rename,
				R.string.nav_rename, old, name ->
						NewSheet.describe(activity, naming.check(name), name),
				told.givenUp() ? readers(told)
						: also == null ? uses(project, path) : null,
				also, name -> {
					ProjectPath to = sibling(path, name);
					if (to == null || name.equals(old)) {
						shown[0].dismiss();
						return;
					}
					boolean follow = shown[0].also();
					// What the project holds there, the open file too,
					// follows; the editor learns it from the project.
					ProjectPath running = project.running();
					var rename = new RenameReferences.Rename(key, project,
							path, to);
					FileTexts.Callback<OpenProject.Moved> done = moved -> {
						if (moved instanceof OpenProject.Refused refused &&
								refused.refusal() ==
										ProjectStore.Refusal.EXISTS) {
							shown[0].fail(activity.getString(
									R.string.nav_name_taken, name));
							return;
						}
						shown[0].dismiss();
						if (moved instanceof OpenProject.Renamed) {
							// The lines of a file under a folder that leave
							// it and come in again change unasked.
							RenameReferences.change(project,
									follow ? named : List.of(), path, to,
									rename, () -> {
										if (rename.named != null) {
											tellEntry(rename.named);
										} else {
											project.manifestNamed(
													this::tellEntry);
										}
									});
							follow(project, running, path, to);
						}
						answered(key, path, moved, R.string.nav_cannot_rename);
					};
					// In memory before it is renamed, so that no build finds
					// the old lines.
					RenameReferences.load(project, follow ? named : List.of(),
							rename, () -> project.rename(path, to, done));
				});
	}

	private void tellEntry(@Nullable ProjectPath file) {
		if (file != null) {
			host.tell(activity.getString(R.string.nav_manifest_names,
					file.getFileName()));
		}
	}

	// The lines that name it, and its own that name others, change with
	// it: without them it is broken.
	private void move(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull Level from,
			@NonNull OpenProject.Readers told) {
		List<HostDirectives.Reference> named = told.lines();
		String file = path.getFileName();
		host.chooseFolder(from, file, (chooser, level, name) -> {
			ProjectPath to = ProjectPath.parse(level.path() != null
					? level.path() + "/" + file
					: file).value();
			ProjectPath running = project.running();
			// Until Undo is gone, which needs the documents changed.
			holds.hold(project);
			var rename = new RenameReferences.Rename(key, project, path, to);
			FileTexts.Callback<OpenProject.Moved> done = moved -> {
				if (moved instanceof OpenProject.Renamed) {
					RenameReferences.change(project, named, path, to, rename,
							() -> project.otherLibraries(path, to, other ->
							host.tell(moved(file, name, told, other),
									() -> undo(rename),
									() -> holds.release(project))));
					follow(project, running, path, to);
					host.changed(key, to);
				} else {
					holds.release(project);
				}
				if (moved instanceof OpenProject.Refused refused &&
						refused.refusal() == ProjectStore.Refusal.EXISTS) {
					chooser.refuse(activity.getString(
							R.string.nav_name_taken, file));
					return;
				}
				chooser.dismiss();
				answered(key, path, moved, R.string.nav_cannot_move);
			};
			RenameReferences.load(project, named, rename, () ->
					project.rename(path, to, done));
		});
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
					refused.reason()));
			if (refused.refusal() != ProjectStore.Refusal.ABSENT &&
					refused.refusal() != ProjectStore.Refusal.PARTIAL) {
				return;
			}
		}
		host.changed(key, path);
	}

	// Who reads what Delete, Rename or Move would take: read while the row's
	// menu is open, and told with the dialog once it is known, or at once.
	private final class Reading {
		// Asked off the main thread.
		volatile boolean wanted = true;
		OpenProject.Readers told;
		Runnable then;

		Reading(OpenProject project, ProjectPath path) {
			project.readers(path, () -> wanted, told -> {
				this.told = told;
				if (then != null) {
					then.run();
				}
			});
		}
	}

	private Reading reading;

	/** The menu of the row of path opened: one of them may be chosen. */
	void menuOpened(@NonNull OpenProject project, @NonNull ProjectPath path) {
		reading = new Reading(project, path);
	}

	/** The menu closed; an action chosen in it took the reading before. */
	void menuClosed() {
		if (reading != null) {
			reading.wanted = false;
			reading = null;
		}
	}

	// What the chosen action needs of the reading, once it is known.
	private void ask(@NonNull OpenProject project, @NonNull ProjectPath path,
			@NonNull FileTexts.Callback<OpenProject.Readers> then) {
		Reading asked = reading != null ? reading
				: new Reading(project, path);
		reading = null;
		asked.then = () -> {
			if (!activity.isFinishing() && !activity.isDestroyed()) {
				then.done(asked.told);
			}
		};
		if (asked.told != null) {
			asked.then.run();
		}
	}

	/** Ask whether to delete the file or folder at path, shown as name. */
	void delete(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull String name, boolean folder) {
		ask(project, path, told -> {
			CharSequence uses = readers(told);
			if (!holds.projects().isLibrary(key)) {
				delete(key, project, path, name, folder, uses);
				return;
			}
			// Where the files are, the home screen keeps its own copy of the
			// wallpaper: the question says so when this is it.
			holds.projects().onLibrary(library ->
							library.wallpaperFile(holds.projects().wallpaper()
									.current(), ShaderEditorApp.preferences
									.getWallpaperShader()),
					problem -> null, wallpaper -> {
						boolean its = wallpaper != null && (wallpaper.equals(path) ||
								folder && wallpaper.toString()
										.startsWith(path + "/")) &&
								ShaderWallpaperService.isActive(activity);
						delete(key, project, path, name, folder, its
								? join(activity.getString(
										R.string.delete_is_wallpaper), uses != null
										? uses
										: folder
										? activity.getString(
										R.string.nav_delete_folder)
										: null)
								: uses);
					});
		});
	}

	@NonNull
	private static CharSequence join(@NonNull String first,
			@Nullable CharSequence then) {
		return then != null ? first + "\n\n" + then : first;
	}

	/**
	 * As Delete for the folder path of a library, but its message has Undo,
	 * and the question names the lines that include it. changed runs after
	 * the files went and after they came back.
	 */
	void remove(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull Runnable changed) {
		String name = path.getFileName();
		ask(project, path, told -> {
			List<HostDirectives.Reference> lines = new ArrayList<>();
			for (HostDirectives.Reference line : told.lines()) {
				if (!Moves.within(line.file().toString(), path.toString())) {
					lines.add(line);
				}
			}
			CharSequence uses = lines.isEmpty() ? readers(told) : join(
					activity.getString(R.string.nav_delete_folder),
					activity.getString(R.string.library_included,
							RenameReferences.lines(activity, lines)));
			confirm(name, true, uses, () -> removeKept(key, project, path,
					changed));
		});
	}

	// Kept first, since Delete keeps nothing of a folder.
	private void removeKept(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull Runnable changed) {
		List<Map<ProjectPath, byte[]>> kept = new ArrayList<>();
		holds.hold(project);
		projects.change(key, store -> {
			try {
				kept.add(LibraryAdding.kept(store, path));
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.getMessage());
			}
		}, read -> {
			holds.release(project);
			if (read instanceof ProjectStore.Refused refused) {
				host.tell(activity.getString(R.string.nav_cannot_delete,
						path.getFileName(), refused.reason()));
				return;
			}
			Deleting.delete(activity, holds, project, path, moved -> {
				answered(key, path, moved, R.string.nav_cannot_delete);
				if (moved instanceof OpenProject.Deleted) {
					changed.run();
					host.tell(activity.getString(R.string.nav_deleted,
							path.getFileName()), () -> putBack(key, path,
							kept.get(0), changed), null);
				}
			});
		});
	}

	private void putBack(@NonNull String key, @NonNull ProjectPath path,
			@NonNull Map<ProjectPath, byte[]> kept,
			@NonNull Runnable changed) {
		projects.change(key, store -> LibraryAdding.putBack(store, path,
				kept), made -> {
			if (made instanceof ProjectStore.Refused refused) {
				host.tell(activity.getString(R.string.nav_not_put_back,
						path.getFileName(), refused.reason()));
			}
			host.changed(key, path);
			changed.run();
		});
	}

	private void delete(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull String name, boolean folder,
			@Nullable CharSequence uses) {
		confirm(name, folder, uses, () ->
				Deleting.delete(activity, holds, project, path, moved -> {
					if (moved instanceof OpenProject.Deleted deleted &&
							deleted.undo() != null) {
						offer(R.string.nav_deleted, null, key,
								deleted.undo());
					}
					answered(key, path, moved, R.string.nav_cannot_delete);
				}));
	}

	private void confirm(@NonNull String name, boolean folder,
			@Nullable CharSequence uses, @NonNull Runnable yes) {
		new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(R.string.delete_shader_title,
						name))
				.setMessage(uses != null
						? uses
						: folder
						? activity.getString(R.string.nav_delete_folder)
						: null)
				.setPositiveButton(R.string.nav_delete, (d, which) ->
						yes.run())
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	// The message alone holds the file: once it goes, so does Undo.
	private void offer(int message, @Nullable String reason,
			@NonNull String key, @NonNull OpenProject.Undo undo) {
		host.tell(activity.getString(message, undo.path().getFileName(),
				reason), () -> putBack(key, undo), null);
	}

	// The project may have been closed since, with the file it showed.
	private void putBack(@NonNull String key,
			@NonNull OpenProject.Undo undo) {
		holds.look(key, opened -> {
			OpenProject project = opened.project();
			if (project == null) {
				offer(R.string.nav_not_put_back, opened.problem(), key, undo);
				return;
			}
			project.restore(undo, moved -> {
				if (moved instanceof OpenProject.Refused refused) {
					offer(R.string.nav_not_put_back, refused.reason(), key,
							undo);
				} else if (undo.shown()) {
					host.show(key, undo.path());
				}
				host.changed(key, undo.path());
				holds.release(project);
			});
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
