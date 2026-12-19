package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The pages a link was followed from, the last on top, each as its screen
 * keeps it. A page stays only while files are opened by links, by going
 * back, or by restoring what a screen made again showed: any other file
 * opened forgets them. Main thread only.
 */
final class Back<T> {
	private final ArrayList<T> pages = new ArrayList<>();
	// The page of the link being followed, added once its file is open.
	@Nullable
	private T following;
	// The file being opened is no other way: going back, or restored.
	private boolean kept;

	boolean isEmpty() {
		return pages.isEmpty();
	}

	@NonNull
	List<T> pages() {
		return pages;
	}

	void follow(@NonNull T page) {
		following = page;
	}

	// Null when there is none.
	@Nullable
	T pop() {
		if (pages.isEmpty()) {
			return null;
		}
		kept = true;
		return pages.remove(pages.size() - 1);
	}

	void restore(@Nullable List<T> saved) {
		pages.clear();
		if (saved != null) {
			pages.addAll(saved);
		}
		kept = !pages.isEmpty();
	}

	// What was asked for is not to be opened, or by another way.
	void cancel() {
		following = null;
		kept = false;
	}

	// A file was opened.
	void opened() {
		if (following != null) {
			pages.add(following);
		} else if (!kept) {
			pages.clear();
		}
		cancel();
	}
}
