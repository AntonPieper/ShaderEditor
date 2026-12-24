package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.navigation.Contents;
import de.markusfisch.android.shadereditor.navigation.Holdings;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * Reads what all the folders of a place hold, by one walk of their
 * listings: no file is opened. What was read stays known until the next
 * walk has ended. Call it on the main thread.
 */
final class ContentsReader {
	// Past this many files and folders it gives up, as Go to file does:
	// more do not fit into the smallest heap.
	static final int MOST = 50_000;

	private final Handler handler = new Handler(Looper.getMainLooper());
	// What was read stays with the place, past this screen.
	private final Kept kept;
	// Told when what is known changed.
	private final Runnable changed;
	// Which walk is the last one asked for; those before it end.
	private volatile int asked;

	ContentsReader(@NonNull String key, @NonNull Runnable changed) {
		kept = Kept.of(key);
		this.changed = changed;
	}

	/** What the folders of the place hold, said by the drawer. */
	Holdings holdings() {
		return kept.holdings;
	}

	/** What was read last, or null. Any thread. */
	@Nullable
	Contents known() {
		return kept.known;
	}

	/** Whether there was more than it reads: nothing is known then. */
	boolean isTooMuch() {
		return kept.tooMuch;
	}

	/** Reads all of project again; done is called unless it was stopped. */
	void read(@NonNull OpenProject project, @NonNull Runnable done) {
		int walk = ++asked;
		long began = System.currentTimeMillis();
		FolderSource.LOOKS.execute(() -> {
			List<OpenProject.Item> items = new ArrayList<>();
			project.walk(null, folder -> {
				items.addAll(folder.items());
				return walk == asked && items.size() <= MOST;
			});
			if (walk != asked) {
				return;
			}
			Contents read = items.size() <= MOST
					? Contents.told("", items, named(project, items,
							kept.named), kept.touched)
					: null;
			handler.post(() -> {
				if (walk == asked) {
					kept.items = read != null ? items : null;
					kept.known = read;
					// It saw the files saved before it began.
					Contents.forgetSaves(kept.touched, began);
					kept.tooMuch = read == null;
					done.run();
					changed.run();
				}
			});
		});
	}

	/**
	 * The file at path was saved here at time: what is known changes at
	 * once, from the last walk, without a new one (a pass over what it
	 * listed; of storage only a manifest that was saved is read); done is
	 * called then. Nothing is known before a walk ended: the walk to come
	 * sees the file.
	 */
	void touch(@NonNull OpenProject project, @NonNull String path, long time,
			@NonNull Runnable done) {
		kept.touched.put(path, time);
		kept.named.remove(path);
		List<OpenProject.Item> had = kept.items;
		if (had == null) {
			return;
		}
		FolderSource.LOOKS.execute(() -> {
			Contents read = Contents.told("", had, named(project, had,
					kept.named), kept.touched);
			handler.post(() -> {
				if (kept.items == had) {
					kept.known = read;
					done.run();
					changed.run();
				}
			});
		});
	}

	void stop() {
		++asked;
	}

	/**
	 * What the folder at path of project holds, from contents, or read
	 * now where it was made after them. Off the main thread.
	 */
	@Nullable
	static Contents.Folder folder(@NonNull Contents contents,
			@NonNull OpenProject project, @NonNull String path) {
		Contents.Folder folder = contents.of(path);
		ProjectPath at = ProjectPath.parse(path).value();
		if (folder != null || at == null) {
			return folder;
		}
		List<OpenProject.Item> items = new ArrayList<>();
		project.walk(at, made -> {
			items.addAll(made.items());
			return items.size() <= MOST;
		});
		return new Contents(path, items, named(project, items,
				new HashMap<>())).of(path);
	}

	// The shaders the manifests among items name, by their folders. Only
	// a manifest that is not in read as it is now is opened.
	@NonNull
	private static Map<String, ProjectPath> named(@NonNull OpenProject project,
			@NonNull List<OpenProject.Item> items,
			@NonNull Map<String, Kept.Named> read) {
		Map<String, ProjectPath> entries = new HashMap<>();
		for (OpenProject.Item item : items) {
			String path = item.path().toString();
			String folder = item.path().getFolder();
			if (item.folder() || folder.isEmpty() || !item.path().getFileName()
					.equals(ProjectManifest.FILE.toString())) {
				continue;
			}
			Kept.Named named = read.get(path);
			if (named == null || !named.file().equals(item)) {
				OpenProject.Manifest manifest = project.manifest(folder);
				named = new Kept.Named(item, manifest != null
						? manifest.entry()
						: null);
				read.put(path, named);
			}
			if (named.entry() != null) {
				entries.put(folder, named.entry());
			}
		}
		return entries;
	}
}
