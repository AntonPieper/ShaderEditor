package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Handler;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.navigation.Contents;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * Reads what all the folders of a place hold, by one walk of their
 * listings: no file is opened. What was read stays known until the next
 * walk has ended. Call it on the main thread.
 */
final class ContentsReader {
	// Past this many files and folders it gives up, as Go to file does:
	// more do not fit into the smallest heap.
	private static final int MOST = 50_000;

	private final Handler handler;
	@Nullable
	private volatile Contents known;
	// Which walk is the last one asked for; those before it end.
	private volatile int asked;
	private boolean tooMuch;

	ContentsReader(@NonNull Handler handler) {
		this.handler = handler;
	}

	/** What was read last, or null. Any thread. */
	@Nullable
	Contents known() {
		return known;
	}

	/** Whether there was more than it reads: nothing is known then. */
	boolean isTooMuch() {
		return tooMuch;
	}

	/** Reads all of project again; done is called unless it was stopped. */
	void read(@NonNull OpenProject project, @NonNull Runnable done) {
		int walk = ++asked;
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
					? new Contents("", items)
					: null;
			handler.post(() -> {
				if (walk == asked) {
					known = read;
					tooMuch = read == null;
					done.run();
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
		return new Contents(path, items).of(path);
	}
}
