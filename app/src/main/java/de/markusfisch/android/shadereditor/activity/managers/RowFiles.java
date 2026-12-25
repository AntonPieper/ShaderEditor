package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.navigation.ProjectRow;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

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

		/** Opens a saved state in its shader. */
		void openState(@NonNull ProjectPath path);

		/** Asks for a new file in the folder at path, "" for the root. */
		void add(@NonNull String path);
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
	// Files and those from elsewhere, and what they are called.
	private List<ProjectPath> row = List.of();
	private List<String> names = List.of();
	@Nullable
	private Runnable changed;
	private int event;
	// Whether the folder is being read, and is to be read again.
	private boolean reading;
	private boolean stale;
	// The projects followed and the taps; an answer to one before is void.
	private volatile int asked;
	private int tapped;
	// Whether the opener was told of a tap and waits for its end.
	private boolean told;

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
		this.changed = changed;
		if (project == null || path == null) {
			forget();
			return List.of();
		}
		follow(project, path);
		List<ProjectPath> opened = project.row();
		if (files.isEmpty()) {
			name(opened);
		} else {
			Set<ProjectPath> inside = new HashSet<>(files);
			List<ProjectPath> all = new ArrayList<>(files);
			for (ProjectPath one : opened) {
				if (!inside.contains(one)) {
					all.add(one);
				}
			}
			name(all);
		}
		Set<ProjectPath> unsaved = row.size() > 1
				? project.stuck()
				: Collections.emptySet();
		List<FileRow.Entry> entries = new ArrayList<>(row.size());
		for (int i = 0; i < row.size(); ++i) {
			ProjectPath one = row.get(i);
			entries.add(new FileRow.Entry(one, names.get(i),
					one.equals(path), unsaved.contains(one)));
		}
		return entries;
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
		changed = null;
		++asked;
		++tapped;
	}

	/**
	 * A saved state opens in its shader, a picture shows as one, whatever
	 * its name; any other file opens.
	 */
	void open(@NonNull ProjectPath path) {
		host.onTap();
		forgetTap();
		int tap = tapped;
		OpenProject in = project;
		if (in == null) {
			return;
		} else if (path.getFileName().endsWith(FileKind.STATE)) {
			host.openState(path);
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
		FolderSource.LOOKS.execute(() -> {
			String folder = project.projectFolder(of);
			if (folder == null) {
				handler.post(() -> take(read, of, null, false, List.of()));
				return;
			}
			ProjectPath at = folder.isEmpty()
					? null
					: ProjectPath.parse(folder).value();
			List<ProjectPath> found = new ArrayList<>();
			AtomicBoolean left = new AtomicBoolean();
			project.walk(at, listed -> {
				for (OpenProject.Item item : listed.items()) {
					if (!item.folder()) {
						found.add(item.path());
					}
				}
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
			OpenProject.Manifest manifest = project.manifest(folder);
			List<ProjectPath> ordered = ProjectRow.order(found,
					ProjectManifest.mainShader(folder, manifest != null
							? manifest.entry()
							: null, there::contains));
			boolean creates = project.offers(at).create();
			handler.post(() -> take(read, of, folder, creates, ordered));
		});
	}

	// What was found for the file at first, unless another project's file
	// runs by now.
	private void take(int read, @NonNull ProjectPath first,
			@Nullable String folder, boolean adds,
			@NonNull List<ProjectPath> files) {
		if (read != asked || changed == null) {
			return;
		}
		reading = false;
		boolean same = true;
		if (first.equals(of) || isIn(folder, of)) {
			same = this.adds == adds && files.equals(this.files);
			this.folder = folder;
			this.adds = adds;
			this.files = files;
		}
		stale |= !first.equals(of) && !isBeside(of);
		if (!same || stale) {
			changed.run();
		}
	}
}
