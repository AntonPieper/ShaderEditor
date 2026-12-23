package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The places the editor jumped from, the last on top, at most
 * {@link #MOST}: lines of one file, and where Uses was. Between files the
 * row of files and its key lead back. A place is offered in the file its
 * jump went to, and dropped on arriving elsewhere. A place keeps its offset in its document as the text
 * changes, as line marks do, and is dropped when the text around it is
 * removed: a place that cannot be told apart is better missing than
 * wrong. What follows going back, Uses showing again, belongs to the
 * screen that put it there; another screen, made after a configuration
 * change, goes back to the place alone. Main thread only.
 */
final class WayBack {
	static final int MOST = 20;

	static final class Place {
		@NonNull
		ProjectPath path;
		// The file the jump went to.
		@NonNull
		ProjectPath to;
		@NonNull
		final Document document;
		int offset;
		@Nullable
		Runnable then;

		private Place(@NonNull ProjectPath path, @NonNull ProjectPath to,
				@NonNull Document document, int offset,
				@Nullable Runnable then) {
			this.path = path;
			this.to = to;
			this.document = document;
			this.offset = offset;
			this.then = then;
		}
	}

	private final ArrayDeque<Place> places = new ArrayDeque<>();
	private final Map<Document, Document.Listener> listening =
			new IdentityHashMap<>();
	// The screen whose then the places hold.
	@Nullable
	private Object owner;

	void push(@NonNull Object owner, @NonNull ProjectPath path,
			@NonNull ProjectPath to, @NonNull Document document, int offset,
			@Nullable Runnable then) {
		adopt(owner);
		if (places.size() == MOST) {
			places.removeFirst();
			stopListening();
		}
		places.addLast(new Place(path, to, document, offset, then));
		if (!listening.containsKey(document)) {
			Document.Listener listener = new Document.Listener() {
				@Override
				public void onChange(Document.Change change, Text before) {
					moved(document, change, before.length());
				}
			};
			listening.put(document, listener);
			document.addListener(listener);
		}
	}

	@Nullable
	Place top(@NonNull Object owner) {
		adopt(owner);
		return places.peekLast();
	}

	void pop() {
		places.pollLast();
		stopListening();
	}

	// What follows going back belonged to owner and is dropped.
	void release(@NonNull Object owner) {
		if (this.owner == owner) {
			adopt(new Object());
		}
	}

	private void adopt(@NonNull Object owner) {
		if (this.owner != owner) {
			this.owner = owner;
			// Without what followed, a place in another file is none.
			for (Iterator<Place> it = places.iterator(); it.hasNext(); ) {
				Place place = it.next();
				if (place.then != null && !place.path.equals(place.to)) {
					it.remove();
				}
				place.then = null;
			}
			stopListening();
		}
	}

	// Drops places whose text around was removed, and all of them when the
	// whole text was replaced, as on a reload.
	private void moved(@NonNull Document document,
			@NonNull Document.Change change, int length) {
		int from = change.start();
		int to = from + change.removed().length();
		boolean whole = from == 0 && to == length;
		boolean dropped = false;
		for (Iterator<Place> it = places.iterator(); it.hasNext(); ) {
			Place place = it.next();
			if (place.document != document) {
				continue;
			}
			if (whole || (from < place.offset && place.offset < to)) {
				it.remove();
				dropped = true;
			} else {
				place.offset = change.map(place.offset);
			}
		}
		if (dropped) {
			stopListening();
		}
	}

	private void stopListening() {
		for (Iterator<Map.Entry<Document, Document.Listener>> it =
				listening.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<Document, Document.Listener> entry = it.next();
			boolean used = false;
			for (Place place : places) {
				used |= place.document == entry.getKey();
			}
			if (!used) {
				entry.getKey().removeListener(entry.getValue());
				it.remove();
			}
		}
	}
}
