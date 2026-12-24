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

import de.markusfisch.android.shadereditor.navigation.ProjectRow;
import de.markusfisch.android.shadereditor.navigation.Tap;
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
		void showImage(@NonNull ProjectPath path);

		/** Asks for a new file in the folder at path, "" for the root. */
		void add(@NonNull String path);
	}

	/** Shows a file of the project in the editor; what runs stays. */
	interface Opener {
		void open(@NonNull ProjectPath path);
	}

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Host host;
	@Nullable
	private Opener opener;
	// What is listed, and for which file, once it was asked for.
	@Nullable
	private OpenProject project;
	@Nullable
	private ProjectPath of;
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
	private boolean stale;
	// The reads and the taps asked for; an answer to one before is void.
	private volatile int asked;
	private int tapped;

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
				? project.unsaved()
				: Collections.emptySet();
		List<FileRow.Entry> entries = new ArrayList<>(row.size());
		for (int i = 0; i < row.size(); ++i) {
			ProjectPath one = row.get(i);
			entries.add(new FileRow.Entry(one, names.get(i),
					one.equals(path), unsaved.contains(one)));
		}
		return entries;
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

	/** A picture shows as one, whatever its name; any other file opens. */
	void open(@NonNull ProjectPath path) {
		int tap = ++tapped;
		OpenProject in = project;
		if (in == null) {
			return;
		}
		Tap.OPEN.read(in, path, FolderSource.LOOKS, handler::post, does -> {
			if (tap != tapped || in != project || opener == null) {
				return;
			} else if (does == Tap.SHOW_IMAGE) {
				host.showImage(path);
			} else {
				opener.open(path);
			}
		});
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

	// Reads again where another file runs or is shown, as one just made is,
	// and after a file was renamed, deleted or put back.
	private void follow(@NonNull OpenProject project,
			@NonNull ProjectPath path) {
		ProjectPath of = project.running() != null ? project.running() : path;
		List<OpenProject.Event> events = project.events(
				project == this.project ? event : 0);
		if (!events.isEmpty()) {
			event = events.get(events.size() - 1).number();
		} else if (project == this.project && !stale &&
				of.equals(this.of) && path.equals(shown)) {
			return;
		} else if (project != this.project) {
			event = 0;
		}
		if (project != this.project || !files.contains(of)) {
			clear();
		}
		this.project = project;
		this.of = of;
		shown = path;
		stale = false;
		read(project, of);
	}

	private void read(@NonNull OpenProject project, @NonNull ProjectPath of) {
		int read = ++asked;
		FolderSource.LOOKS.execute(() -> {
			String folder = project.projectFolder(of);
			if (folder == null) {
				handler.post(() -> take(read, null, false, List.of()));
				return;
			}
			ProjectPath at = folder.isEmpty()
					? null
					: ProjectPath.parse(folder).value();
			List<ProjectPath> found = new ArrayList<>();
			project.walk(at, listed -> {
				for (OpenProject.Item item : listed.items()) {
					if (!item.folder()) {
						found.add(item.path());
					}
				}
				return read == asked && found.size() <= ContentsReader.MOST;
			});
			if (read != asked) {
				return;
			}
			Set<ProjectPath> there = new HashSet<>(found);
			OpenProject.Manifest manifest = project.manifest(folder);
			List<ProjectPath> ordered = ProjectRow.order(found,
					ProjectManifest.mainShader(folder, manifest != null
							? manifest.entry()
							: null, there::contains));
			boolean creates = project.offers(at).create();
			handler.post(() -> take(read, folder, creates, ordered));
		});
	}

	private void take(int read, @Nullable String folder, boolean adds,
			@NonNull List<ProjectPath> files) {
		if (read != asked || changed == null) {
			return;
		}
		boolean same = this.adds == adds && files.equals(this.files);
		this.folder = folder;
		this.adds = adds;
		this.files = files;
		if (!same) {
			changed.run();
		}
	}
}
