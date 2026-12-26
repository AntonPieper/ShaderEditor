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
import de.markusfisch.android.shadereditor.widget.LookSheet;

/**
 * The places the editor jumped from, the last on top, at most
 * {@link #MOST}: lines of one file, and where Uses was. Between files the
 * row of files and its key lead back. A place is offered in the file its
 * jump went to, and dropped on arriving elsewhere. A place keeps its offset in its document as the text
 * changes, as line marks do, and is dropped when the text around it is
 * removed: a place that cannot be told apart is better missing than
 * wrong. Main thread only.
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
		// The list the jump was asked from, which shows again.
		@Nullable
		final LookSheet.Origin from;

		private Place(@NonNull ProjectPath path, @NonNull ProjectPath to,
				@NonNull Document document, int offset,
				@Nullable LookSheet.Origin from) {
			this.path = path;
			this.to = to;
			this.document = document;
			this.offset = offset;
			this.from = from;
		}
	}

	private final ArrayDeque<Place> places = new ArrayDeque<>();
	private final Map<Document, Document.Listener> listening =
			new IdentityHashMap<>();

	void push(@NonNull ProjectPath path, @NonNull ProjectPath to,
			@NonNull Document document, int offset,
			@Nullable LookSheet.Origin from) {
		if (places.size() == MOST) {
			places.removeFirst();
			stopListening();
		}
		places.addLast(new Place(path, to, document, offset, from));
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
	Place top() {
		return places.peekLast();
	}

	void pop() {
		places.pollLast();
		stopListening();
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
