package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// Thumbnails asked for on any thread, each of the revision requested
// last. The GL thread answers a request from a complete frame of that
// revision, or with nothing once that revision can no longer draw or the
// requests are closed.
final class ThumbnailRequests<C> {
	interface Revisions {
		boolean canDraw(int revision);
	}

	private record Request<C>(int revision, @NonNull C callback) {
	}

	// Guarded by this.
	private final ArrayList<Request<C>> requests = new ArrayList<>();
	private boolean closed;
	// GL thread only. The revision of the last complete frame, or 0.
	private int framed;

	// Any thread, with the number of the revision requested last. False
	// when the requests are closed, so the caller answers it with nothing.
	synchronized boolean add(int revision, @NonNull C callback) {
		if (closed) {
			return false;
		}
		requests.add(new Request<>(revision, callback));
		return true;
	}

	// GL thread, after a frame of this revision was drawn completely.
	void onFrame(int revision) {
		framed = revision;
	}

	// GL thread, when the frames drawn so far are gone: another shader
	// or render size, or a lost context.
	void onFramesLost() {
		framed = 0;
	}

	// GL thread. Removes and returns the requests the last complete frame
	// answers. Called twice a frame, so nothing is made while none waits.
	@NonNull
	synchronized List<C> take() {
		if (framed == 0 || requests.isEmpty()) {
			return Collections.emptyList();
		}
		var answered = new ArrayList<C>();
		for (var it = requests.iterator(); it.hasNext(); ) {
			var request = it.next();
			if (request.revision() == framed) {
				answered.add(request.callback());
				it.remove();
			}
		}
		return answered;
	}

	// GL thread. Removes and returns the requests of revisions that can
	// no longer draw.
	@NonNull
	synchronized List<C> drop(@NonNull Revisions revisions) {
		if (requests.isEmpty()) {
			return Collections.emptyList();
		}
		var dropped = new ArrayList<C>();
		for (var it = requests.iterator(); it.hasNext(); ) {
			var request = it.next();
			if (!revisions.canDraw(request.revision())) {
				dropped.add(request.callback());
				it.remove();
			}
		}
		return dropped;
	}

	// Removes and returns every request, when nothing will draw anymore,
	// and refuses new ones until open() is called.
	@NonNull
	synchronized List<C> close() {
		closed = true;
		var all = new ArrayList<C>();
		for (var request : requests) {
			all.add(request.callback());
		}
		requests.clear();
		return all;
	}

	synchronized void open() {
		closed = false;
	}
}
