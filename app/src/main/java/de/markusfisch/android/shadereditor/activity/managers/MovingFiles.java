package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.NewVertex;
import de.markusfisch.android.shadereditor.navigation.FolderChoice;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Moves files and folders of one project into another folder of it, one as
 * many: all of them or none, and one Undo takes all back. The lines that
 * name what moves, and its own that name others, change with it: without
 * them it is broken. Call it on the main thread.
 */
final class MovingFiles {
	/** One action, whose Undo in any of the files changed takes back all. */
	private static final class Moves implements Document.Link {
		final List<RenameReferences.Rename> done = new ArrayList<>();
		// Those chosen that moved, as they were called: fewer than chosen
		// where one went, and two for one rename of X.frag and X.vert.
		final List<ProjectPath> moved = new ArrayList<>();
		final Map<Document, Set<Integer>> rewritten = new HashMap<>();
	}

	/** Several moves under way to the folder of level, called name. */
	private record Job(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<ProjectPath> paths,
			@NonNull List<OpenProject.Readers> told, @NonNull Level level,
			@NonNull String name, @NonNull FolderChooser chooser,
			@NonNull Moves moves) {
		// Where path, of before, is by now.
		@NonNull
		ProjectPath now(@NonNull ProjectPath path) {
			for (RenameReferences.Rename move : moves.done) {
				path = move.moved(path);
			}
			return path;
		}

		// As they were read before the first moved.
		@NonNull
		List<HostDirectives.Reference> lines(int i) {
			List<HostDirectives.Reference> lines = new ArrayList<>(
					told.get(i).all());
			lines.addAll(told.get(i).leaving());
			List<HostDirectives.Reference> now = new ArrayList<>();
			for (HostDirectives.Reference line : lines) {
				now.add(new HostDirectives.Reference(now(line.path()),
						now(line.file()), line.line()));
			}
			return now;
		}
	}

	private final Activity activity;
	private final ProjectHolds holds;
	private final FolderActions actions;
	private final FolderActions.Host host;

	MovingFiles(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull FolderActions actions, @NonNull FolderActions.Host host) {
		this.activity = activity;
		this.holds = holds;
		this.actions = actions;
		this.host = host;
	}

	/**
	 * Ask where to move what is at paths of project, beginning at from.
	 */
	void move(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<ProjectPath> paths, @NonNull Level from) {
		// The folders of the chooser are listed on the queue the reading
		// takes: who names the files is read once a folder is chosen.
		actions.last(null);
		host.chooseFolder(from, new FolderChoice.Moving(key, paths),
				actions.name(paths), (chooser, level, name) -> {
			String taken = taken(paths, level, chooser.names());
			if (taken != null) {
				chooser.refuse(activity.getString(R.string.nav_name_taken,
						taken));
				return;
			}
			FolderActions.Reading asked = actions.read(project, paths);
			chooser.onGone(level, asked::end);
			if (asked.told == null) {
				chooser.refuse(actions.say(paths.size(),
						R.string.nav_reading_by,
						R.string.nav_reading_by_several));
			}
			asked.whenTold(() -> {
				// Not when the user left, or went on to another folder.
				if (chooser.shows(level)) {
					// Until Undo is gone, which needs the documents changed.
					holds.hold(project);
					holds.changing(key);
					chooser.setBusy(activity.getString(R.string.nav_moving));
					run(new Job(key, project, paths, asked.told, level, name,
							chooser, new Moves()), 0);
				}
			});
		});
	}

	// The first name that two of them have, or one there, where it is known:
	// storage has the last word.
	@Nullable
	private static String taken(@NonNull List<ProjectPath> paths,
			@NonNull Level level, @NonNull List<String> there) {
		Set<String> names = new HashSet<>(there);
		for (ProjectPath path : paths) {
			String name = path.getFileName();
			if (!isIn(path, level) && !names.add(name)) {
				return name;
			}
		}
		return null;
	}

	private static boolean isIn(@NonNull ProjectPath path,
			@NonNull Level level) {
		return path.getFolder().equals(level.path() != null
				? level.path() : "");
	}

	private void run(@NonNull Job job, int i) {
		if (i == job.paths.size()) {
			job.chooser.dismiss();
			done(job, 0, false);
			return;
		}
		ProjectPath was = job.paths.get(i);
		ProjectPath path = job.now(was);
		if (isIn(path, job.level)) {
			// There already, or it came with the other of X.frag and X.vert.
			run(job, i + 1);
			return;
		}
		OpenProject project = job.project;
		ProjectPath to = ProjectPath.of(job.level.path() != null
				? job.level.path() + "/" + path.getFileName()
				: path.getFileName());
		ProjectPath beside = job.told.get(i).beside();
		List<HostDirectives.Reference> named = job.lines(i);
		ProjectPath running = project.running();
		var rename = new RenameReferences.Rename(job.key, project, path, to,
				beside != null ? job.now(beside) : null);
		rename.of = job.paths.size() > 1 ? job.moves : null;
		rename.rewritten = job.moves.rewritten;
		RenameReferences.load(project, named, rename, () ->
				rename.run(change -> {
			if (change instanceof OpenProject.Renamed) {
				job.moves.done.add(rename);
				FolderActions.follow(project, running, rename.from, rename.to);
				RenameReferences.change(project, named, rename.from,
						rename.to, rename, () -> run(job, i + 1));
				return;
			}
			var refused = (OpenProject.Refused) change;
			if (refused.refusal() == ProjectStore.Refusal.ABSENT &&
					job.paths.size() > 1) {
				// It went meanwhile: the others move.
				run(job, i + 1);
				return;
			}
			takeBack(job.moves.done, (stuck, at) -> {
				holds.still(job.key);
				changed(job.key, job.moves.done);
				holds.release(project);
				if (stuck == null && job.chooser.shows(job.level) &&
						refused.refusal() == ProjectStore.Refusal.EXISTS) {
					job.chooser.refuse(activity.getString(
							R.string.nav_name_taken, FolderActions.taken(
									refused, path.getFileName())));
					return;
				}
				job.chooser.dismiss();
				actions.answered(job.key, at != null ? at : was,
						stuck != null ? stuck : refused,
						R.string.nav_cannot_move);
			});
		}));
	}

	// Tell it, once it is known whether <...> lines mean others from now on.
	private void done(@NonNull Job job, int i, boolean otherLibraries) {
		List<RenameReferences.Rename> done = job.moves.done;
		if (!otherLibraries && i < done.size()) {
			done.get(i).otherLibraries(other -> done(job, i + 1, other));
			return;
		}
		holds.still(job.key);
		changed(job.key, done);
		if (done.isEmpty()) {
			// All of it went meanwhile.
			holds.release(job.project);
			return;
		}
		List<ProjectPath> moved = job.moves.moved;
		for (ProjectPath path : job.paths) {
			if (!job.now(path).equals(path)) {
				moved.add(path);
			}
		}
		String said = activity.getString(!otherLibraries ? R.string.nav_moved
				: moved.size() > 1 ? R.string.nav_moved_libraries_several
				: R.string.nav_moved_libraries, actions.name(moved),
				job.name);
		for (OpenProject.Readers told : job.told) {
			if (told.givenUp()) {
				said += ". " + actions.readers(job.told);
				break;
			}
		}
		tellMoved(job, said);
	}

	// Told on the screen there is by now, also where this one went. As Rename
	// says it: a vertex shader that moved without its pass beside an older
	// one makes that one an error.
	private void tellMoved(@NonNull Job job, @NonNull String said) {
		RenameReferences.Rename first = job.moves.done.get(0);
		List<ProjectPath> vertices = new ArrayList<>();
		for (ProjectPath path : job.moves.moved) {
			String pass = ShaderLanguage.passOf(path.toString());
			if (pass != null && !job.moves.moved.contains(
					ProjectPath.of(pass))) {
				vertices.add(job.now(path));
			}
		}
		if (vertices.isEmpty()) {
			offer(first, job.moves, said);
			holds.release(job.project);
			return;
		}
		ProjectFiles files = job.project.edited();
		ProjectPath[] older = {null};
		holds.projects().change(job.key, store -> {
			for (int i = 0; older[0] == null && i < vertices.size(); ++i) {
				older[0] = NewVertex.olderPass(vertices.get(i), files);
			}
			return new ProjectStore.Done(null);
		}, read -> {
			offer(first, job.moves, older[0] == null ? said : said + ". " +
					activity.getString(R.string.nav_new_vertex_needs,
							older[0].getFileName()));
			holds.release(job.project);
		});
	}

	private void offer(@NonNull RenameReferences.Rename of,
			@NonNull Document.Link link, @NonNull String said) {
		holds.offer(new ProjectHolds.Offer(of.key, of.project, List.of(),
				link, said));
	}

	private void changed(@NonNull String key,
			@NonNull List<RenameReferences.Rename> moves) {
		List<ProjectPath> paths = new ArrayList<>();
		for (RenameReferences.Rename move : moves) {
			paths.add(move.to);
			paths.add(move.from);
		}
		actions.changed(key, paths);
	}

	/**
	 * Take back what link did, a rename or the moves of one action: the
	 * files get their names again and the lines in every file change back,
	 * or nothing does and it is said why: a file changed since, or an old
	 * name is taken. A move is taken back likewise from its message.
	 */
	void undo(@NonNull Document.Link link) {
		if (link instanceof Moves moves) {
			undo(moves.done, moves.moved);
		} else if (link instanceof RenameReferences.Rename rename) {
			undo(List.of(rename), List.of(rename.from));
		}
	}

	// moved: what is told to be back.
	private void undo(@NonNull List<RenameReferences.Rename> renames,
			@NonNull List<ProjectPath> moved) {
		RenameReferences.Rename first = renames.get(0);
		// The one taken back last.
		if (first.taking) {
			return;
		}
		boolean moves = first.moves();
		// Also where only one of them is left.
		boolean several = first.of != null;
		ProjectPath changed = RenameReferences.changedSince(renames);
		if (changed != null) {
			host.tell(several
					? activity.getString(R.string.nav_moves_not_undone,
							changed.getFileName())
					: activity.getString(moves
									? R.string.nav_move_not_undone
									: R.string.rename_not_undone,
							first.from.getFileName(), changed.getFileName()));
			return;
		}
		OpenProject project = first.project;
		holds.hold(project);
		holds.changing(first.key);
		first.taking = true;
		TakenBack told = (stuck, at) -> {
			holds.still(first.key);
			first.taking = false;
			if (stuck == null) {
				host.tell(activity.getString(moves
								? R.string.nav_moved_back
								: R.string.rename_undone,
						actions.name(moved)));
				changed(first.key, renames);
			} else if (several) {
				changed(first.key, renames);
				// What went back is done: Undo once more takes the rest.
				int last = renames.size() - 1;
				while (!renames.get(last).to.equals(at)) {
					renames.remove(last--);
				}
				offer(first, first.of, activity.getString(
						R.string.nav_cannot_move, at.getFileName(),
						SaidWords.of(activity, stuck.said())));
			} else {
				actions.answered(first.key, at, stuck, moves
						? R.string.nav_cannot_move
						: R.string.nav_cannot_rename);
			}
			holds.release(project);
		};
		if (!several) {
			takeBack(renames, told);
			return;
		}
		// Before the first goes back: one that went since, or a name taken
		// since, stops them all.
		holds.projects().change(first.key, store -> {
			for (RenameReferences.Rename rename : renames) {
				ProjectStore.Refused refused = inTheWay(store, rename.to,
						rename.from);
				if (refused == null && rename.beside != null) {
					refused = inTheWay(store, rename.besideTo, rename.beside);
				}
				if (refused != null) {
					return refused;
				}
			}
			return new ProjectStore.Done(null);
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				holds.still(first.key);
				first.taking = false;
				host.tell(activity.getString(refused.refusal() ==
								ProjectStore.Refusal.ABSENT
								? R.string.nav_moves_gone
								: R.string.nav_moves_taken,
						refused.reason()));
				changed(first.key, renames);
				holds.release(project);
			} else {
				takeBack(renames, told);
			}
		});
	}

	// Why what is at now cannot go back to was, with the file as the reason;
	// or null.
	@Nullable
	private static ProjectStore.Refused inTheWay(@NonNull ProjectStore store,
			@NonNull ProjectPath now, @NonNull ProjectPath was) {
		return !store.exists(now)
				? new ProjectStore.Refused(ProjectStore.Refusal.ABSENT,
						now.toString())
				: store.exists(was)
				? new ProjectStore.Refused(ProjectStore.Refusal.EXISTS,
						was.toString())
				: null;
	}

	// The last first; done gets null, or why one could not go back and which.
	private void takeBack(@NonNull List<RenameReferences.Rename> renames,
			@NonNull TakenBack done) {
		takeBack(renames, renames.size() - 1, done);
	}

	private void takeBack(@NonNull List<RenameReferences.Rename> renames,
			int i, @NonNull TakenBack done) {
		if (i < 0) {
			done.done(null, null);
			return;
		}
		RenameReferences.Rename rename = renames.get(i);
		ProjectPath running = rename.project.running();
		RenameReferences.takeBack(rename, moved -> {
			if (moved instanceof OpenProject.Refused refused) {
				done.done(refused, rename.to);
				return;
			}
			FolderActions.follow(rename.project, running, rename.to,
					rename.from);
			takeBack(renames, i - 1, done);
		});
	}

	private interface TakenBack {
		void done(@Nullable OpenProject.Refused stuck,
				@Nullable ProjectPath at);
	}
}
