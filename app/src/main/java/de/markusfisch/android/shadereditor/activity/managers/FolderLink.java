package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

// What a link in a Markdown file goes into.
final class FolderLink {
	private FolderLink() {
	}

	// Whether path is a folder, as the files list it: not as its name
	// reads, for a folder may be called "x.frag" and a file "sub". Reads
	// storage: off the main thread.
	static boolean isFolder(@NonNull ProjectStore files,
			@NonNull ProjectPath path) {
		return files.list(path) instanceof ProjectStore.Entries;
	}
}
