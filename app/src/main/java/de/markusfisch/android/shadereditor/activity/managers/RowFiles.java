package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.navigation.ProjectRow;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

/**
 * What the row over the code lists: every file of the project folder of
 * the shader that runs, or of the file in the editor while nothing does,
 * then the files opened in it that lie elsewhere. The folder is read off
 * the main thread; until it answers, the files opened are there. Main
 * thread only.
 */
final class RowFiles {
	/** Does what a tap in the row asks for. */
	interface Host {
		/** A file in the row was tapped. */
		default void onTap() {
		}

		void showImage(@NonNull ProjectPath path);

		/** Asks for a new file in the folder at path, "" for the root. */
		void add(@NonNull String path);

		/**
		 * What can be done with the file at path, in groups; alone where
		 * there is no row, and so no "+" for a new one.
		 */
		@NonNull
		default List<List<Act>> acts(@NonNull OpenProject project,
				@NonNull ProjectPath path, @NonNull Can can, boolean open,
				boolean alone) {
			return List.of();
		}
	}

	/**
	 * What storage says of a file: whether its folder takes changes,
	 * whether it can be moved, whether it is one of the shader's own
	 * folder, the folder it is in where that is a copy of a library of
	 * one's own, else null, and of a text of an update that waits the folder
	 * it updates, else null; copy is that one then.
	 */
	record Can(boolean write, boolean movable, boolean own,
			@Nullable ProjectPath copy, @Nullable ProjectPath waits) {
		Can(boolean write, boolean movable, boolean own) {
			this(write, movable, own, null, null);
		}
	}

	/** Shows a file of the project in the editor; what runs stays. */
	interface Opener {
		void open(@NonNull ProjectPath path);

		/** One was tapped, and is read before open is called, if ever. */
		default void onAsked(@NonNull ProjectPath path) {
		}

		/** What was tapped does not open. */
		default void onForgotten() {
		}
	}

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Host host;
	@Nullable
	private Opener opener;
	// What is listed, and for which file, once it was asked for.
	@Nullable
	private OpenProject project;
	@Nullable
	private volatile ProjectPath of;
	@Nullable
	private ProjectPath shown;
	// The project folder, null where of is in none, whether files can be
	// made there, and all it holds, in the order of the row.
	@Nullable
	private String folder;
	private boolean adds;
	private List<ProjectPath> files = List.of();
	// Whether each folder in it answered.
	private boolean whole;
	// Files and those from elsewhere, and what they are called.
	private List<ProjectPath> row = List.of();
	private List<String> names = List.of();
	// For each file listed, once storage was asked.
	private Map<ProjectPath, Can> cans = Map.of();
	private final Set<ProjectPath> asking = new HashSet<>();
	@Nullable
	private Runnable changed;
	private boolean destroyed;
	private int event;
	// Whether the folder is being read, and is to be read again.
	private boolean reading;
	private boolean stale;
	// The projects followed and the taps; an answer to one before is void.
	private volatile int asked;
	private int tapped;
	// Whether the opener was told of a tap and waits for its end.
	private boolean told;
	// Whether storage is asked which texts of an update are over, and is
	// to be asked again: it may have answered before one ended.
	private boolean dropping;
	private boolean again;
	// The texts whose unsaved text went to the library's files, or could not.
	private final Set<ProjectPath> carried = new HashSet<>();
	// The text the editor was asked to leave.
	@Nullable
	private ProjectPath left;

	RowFiles(@NonNull Host host) {
		this.host = host;
	}

	void setOpener(@NonNull Opener opener) {
		this.opener = opener;
	}

	/**
	 * The row for the file at path of project; changed is called when it
	 * has to be asked again.
	 */
	@NonNull
	List<FileRow.Entry> entries(@Nullable OpenProject project,
			@Nullable ProjectPath path, @NonNull Runnable changed) {
		if (destroyed) {
			// A save tells its screen also after a turn. The project is the
			// next screen's by then, whose row hears of no text dropped here.
			return List.of();
		}
		this.changed = changed;
		if (project == null || path == null) {
			forget();
			return List.of();
		}
		follow(project, path);
		drop(project, path);
		List<ProjectPath> opened = project.row();
		if (files.isEmpty()) {
			name(once(opened, path));
		} else {
			Set<ProjectPath> inside = new HashSet<>(files);
			List<ProjectPath> all = new ArrayList<>(files);
			// One of the folder that it does not list went, unless its text
			// is still to be saved.
			boolean whole = this.whole && !reading;
			Set<ProjectPath> unsaved = project.unsaved();
			for (ProjectPath one : opened) {
				if (!inside.contains(one) && (!whole || !isIn(folder, one) ||
						one.equals(path) || unsaved.contains(one) ||
						HalfUpdate.copyOf(one) != null)) {
					all.add(one);
				}
			}
			name(once(all, path));
		}
		if (!reading) {
			ask(project);
		}
		Set<ProjectPath> unsaved = row.size() > 1
				? project.stuck()
				: Collections.emptySet();
		List<FileRow.Entry> entries = new ArrayList<>(row.size());
		for (int i = 0; i < row.size(); ++i) {
			ProjectPath one = row.get(i);
			boolean selected = one.equals(path);
			Can can = cans.get(one);
			entries.add(new FileRow.Entry(one, names.get(i), selected,
					unsaved.contains(one),
					can != null && (can.write() || can.own() || selected ||
							project.offersRun(one))));
		}
		return entries;
	}

	// While a file of a copy waits to be merged, the text that waits stands
	// for it: two of one name, alike to the eye, hid which has the conflict.
	// The file in the editor stays.
	@NonNull
	private static List<ProjectPath> once(@NonNull List<ProjectPath> paths,
			@NonNull ProjectPath shown) {
		Set<ProjectPath> waiting = new HashSet<>();
		for (ProjectPath path : paths) {
			if (HalfUpdate.copyOf(path) != null) {
				waiting.add(HalfUpdate.target(path));
			}
		}
		waiting.remove(shown);
		List<ProjectPath> once = new ArrayList<>(paths);
		for (int i = once.size(); i-- > 0; ) {
			if (waiting.contains(once.get(i))) {
				once.remove(i);
			}
		}
		return once;
	}

	/**
	 * What can be done with the file at path, none until storage was
	 * asked about it.
	 */
	@NonNull
	List<List<Act>> acts(@NonNull ProjectPath path, boolean alone) {
		Can can = cans.get(path);
		return project != null && can != null
				? host.acts(project, path, can, path.equals(shown), alone)
				: List.of();
	}

	/** The project whose files are listed, if there is one. */
	@Nullable
	OpenProject project() {
		return project;
	}

	/** Whether the row offers to make a file. */
	boolean adds() {
		return adds;
	}

	/** Files may have come or gone: reads the folder again. */
	void reread() {
		stale = true;
		if (changed != null) {
			changed.run();
		}
	}

	void destroy() {
		destroyed = true;
		changed = null;
		++asked;
		++tapped;
	}

	/**
	 * A picture shows as one, whatever its name; any other file opens.
	 */
	void open(@NonNull ProjectPath path) {
		stay();
		int tap = tapped;
		OpenProject in = project;
		if (in == null) {
			return;
		}
		if (opener != null) {
			told = true;
			opener.onAsked(path);
		}
		Tap.OPEN.read(in, path, FolderSource.LOOKS, handler::post, does -> {
			if (tap != tapped) {
				return;
			} else if (in != project || opener == null) {
				forgetTap();
			} else if (does == Tap.SHOW_IMAGE) {
				forgetTap();
				host.showImage(path);
			} else {
				told = false;
				opener.open(path);
			}
		});
	}

	/** A tap that opens nothing, and ends what was asked for before. */
	void stay() {
		host.onTap();
		forgetTap();
	}

	/** What was tapped before does not open anymore. */
	void forgetTap() {
		++tapped;
		if (told) {
			told = false;
			opener.onForgotten();
		}
	}

	void add() {
		if (folder != null) {
			host.add(folder);
		}
	}

	private void forget() {
		++asked;
		asking.clear();
		cans = Map.of();
		project = null;
		of = null;
		shown = null;
		reading = false;
		clear();
	}

	private void clear() {
		folder = null;
		adds = false;
		files = List.of();
	}

	private void name(@NonNull List<ProjectPath> paths) {
		if (!paths.equals(row)) {
			row = paths;
			names = ProjectRow.names(paths);
		}
	}

	// Reads again where a file of another folder runs, where one of this
	// folder is shown that was not there, as one just made is, and after a
	// file was renamed, deleted or put back. A read under way goes on, so
	// that the row fills however fast files are shown.
	private void follow(@NonNull OpenProject project,
			@NonNull ProjectPath path) {
		if (project != this.project) {
			forget();
			this.project = project;
			event = 0;
			stale = true;
		}
		List<OpenProject.Event> events = project.events(event);
		if (!events.isEmpty()) {
			event = events.get(events.size() - 1).number();
			stale = true;
		}
		ProjectPath of = project.running() != null ? project.running() : path;
		if (!of.equals(this.of)) {
			// While it is read, take says whether that was of its folder.
			stale |= !reading && !isBeside(of);
			this.of = of;
		}
		if (stale && !files.contains(of) || !isIn(folder, of)) {
			// Also while it is read again: these are another project's.
			clear();
		}
		if (!path.equals(shown)) {
			shown = path;
			stale |= isIn(folder, path) && !files.contains(path);
		}
		if (stale && !reading) {
			stale = false;
			reading = true;
			read(project, of);
		}
	}

	// Surely of the project folder listed: one deeper may have its own.
	private boolean isBeside(@NonNull ProjectPath path) {
		return path.getFolder().equals(folder);
	}

	private static boolean isIn(@Nullable String folder,
			@Nullable ProjectPath path) {
		return folder != null && path != null && (folder.isEmpty() ||
				path.toString().startsWith(folder + "/"));
	}

	private void read(@NonNull OpenProject project, @NonNull ProjectPath of) {
		int read = asked;
		// Those opened here from elsewhere are in the row as well.
		List<ProjectPath> opened = new ArrayList<>(project.row());
		FolderSource.LOOKS.execute(() -> {
			String folder = project.projectFolder(of);
			if (folder == null) {
				Map<ProjectPath, Can> cans = cans(project, null, opened);
				handler.post(() -> take(read, of, null, false, List.of(),
						false, cans));
				return;
			}
			ProjectPath at = folder.isEmpty()
					? null
					: ProjectPath.parse(folder).value();
			List<ProjectPath> found = new ArrayList<>();
			AtomicBoolean left = new AtomicBoolean();
			AtomicBoolean failed = new AtomicBoolean();
			project.walk(at, listed -> {
				for (OpenProject.Item item : listed.items()) {
					if (!item.folder()) {
						found.add(item.path());
					}
				}
				failed.set(failed.get() || listed.said() != null);
				left.set(left.get() || !isIn(folder, this.of));
				return read == asked && !left.get() &&
						found.size() <= ContentsReader.MOST;
			});
			if (read != asked) {
				return;
			} else if (left.get()) {
				// A file of another folder runs: that is the one to read.
				handler.post(() -> {
					if (read == asked) {
						reading = false;
						reread();
					}
				});
				return;
			}
			Set<ProjectPath> there = new HashSet<>(found);
			List<ProjectPath> ordered = ProjectRow.order(found,
					project.mainShader(folder, there::contains));
			boolean creates = project.offers(at).create();
			Set<ProjectPath> all = new LinkedHashSet<>(ordered);
			all.addAll(opened);
			Map<ProjectPath, Can> cans = cans(project, folder, all);
			handler.post(() -> take(read, of, folder, creates, ordered,
					!failed.get() && found.size() <= ContentsReader.MOST, cans));
		});
	}

	// Texts of an update that no longer waits, left where the screen that
	// applied it turned or ended, are no files: they leave the row, and the
	// editor goes to the library's.
	private void drop(@NonNull OpenProject project,
			@NonNull ProjectPath path) {
		Set<ProjectPath> texts = new LinkedHashSet<>(project.row());
		texts.add(path);
		// Also what an ended process left unsaved.
		texts.addAll(project.unsaved());
		for (Iterator<ProjectPath> i = texts.iterator(); i.hasNext(); ) {
			if (HalfUpdate.copyOf(i.next()) == null) {
				i.remove();
			}
		}
		if (HalfUpdate.copyOf(path) == null) {
			left = null;
		}
		if (texts.isEmpty()) {
			return;
		} else if (dropping) {
			again = true;
			return;
		}
		dropping = true;
		project.waits(texts, waiting -> {
			texts.removeAll(waiting);
			dropping = false;
			if (changed == null || project != this.project) {
				again = false;
				return;
			}
			// Only what is new is done: changed asks here again.
			boolean gone = false;
			for (ProjectPath text : texts) {
				if (carried.add(text)) {
					project.carry(text);
				}
				if (project.row().contains(text)) {
					project.forget(text);
					gone = true;
				}
			}
			if (texts.contains(shown) && !shown.equals(left) &&
					opener != null) {
				left = shown;
				opener.open(HalfUpdate.target(shown));
			}
			boolean ask = again;
			again = false;
			if (gone) {
				changed.run();
			} else if (ask && shown != null) {
				drop(project, shown);
			}
		});
	}

	// About a file of the row that the reading of the folder did not have,
	// as one opened from elsewhere since: the folder is not read for it.
	private void ask(@NonNull OpenProject project) {
		List<ProjectPath> missing = new ArrayList<>();
		for (ProjectPath one : row) {
			if (!cans.containsKey(one) && asking.add(one)) {
				missing.add(one);
			}
		}
		if (missing.isEmpty()) {
			return;
		}
		int read = asked;
		String in = folder;
		FolderSource.LOOKS.execute(() -> {
			Map<ProjectPath, Can> found = cans(project, in, missing);
			handler.post(() -> {
				if (read != asked || changed == null) {
					return;
				}
				asking.removeAll(missing);
				Map<ProjectPath, Can> all = new HashMap<>(cans);
				all.putAll(found);
				cans = all;
				changed.run();
			});
		});
	}

	// Off the main thread. Each folder is asked once.
	@NonNull
	private static Map<ProjectPath, Can> cans(@NonNull OpenProject project,
			@Nullable String folder, @NonNull Iterable<ProjectPath> paths) {
		Map<String, Boolean> writes = new HashMap<>();
		// Lists each folder once, however many of its files are asked about.
		ProjectStore walk = project.walk();
		Map<ProjectPath, Can> cans = new HashMap<>();
		for (ProjectPath path : paths) {
			String parent = path.getFolder();
			Boolean write = writes.get(parent);
			if (write == null) {
				write = walk.offers(parent.isEmpty()
						? null
						: ProjectPath.of(parent)).create();
				writes.put(parent, write);
			}
			ProjectPath waits = HalfUpdate.copyOf(path);
			cans.put(path, new Can(write, Choosing.movable(write, path,
					() -> walk.offers(path)), isIn(folder, path),
					copy(project, waits != null ? waits.toString() : parent),
					waits));
		}
		return cans;
	}

	// folder, where it is lib/<name> and its shader has that from a library
	// of one's own.
	@Nullable
	private static ProjectPath copy(@NonNull OpenProject project,
			@NonNull String folder) {
		if (folder.isEmpty()) {
			return null;
		}
		ProjectPath at = ProjectPath.of(folder);
		ProjectPath manifest = LibraryUpdate.manifestOf(at);
		return manifest != null && LibraryUpdate.origin(
				project.text(manifest), at.getFileName()) != null ? at : null;
	}

	// What was found for the file at first, unless another project's file
	// runs by now.
	private void take(int read, @NonNull ProjectPath first,
			@Nullable String folder, boolean adds,
			@NonNull List<ProjectPath> files, boolean whole,
			@NonNull Map<ProjectPath, Can> cans) {
		if (read != asked || changed == null) {
			return;
		}
		reading = false;
		boolean same = true;
		if (first.equals(of) || isIn(folder, of)) {
			same = this.adds == adds && files.equals(this.files) &&
					cans.equals(this.cans);
			this.cans = cans;
			this.folder = folder;
			this.adds = adds;
			this.files = files;
			this.whole = whole;
		}
		stale |= !first.equals(of) && !isBeside(of);
		if (!same || stale || whole && !files.containsAll(row)) {
			changed.run();
		}
	}
}
