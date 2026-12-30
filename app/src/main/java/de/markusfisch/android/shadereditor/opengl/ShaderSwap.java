package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

// Hands the shaders hosts set on any thread to the GL thread. Every
// request is a revision, numbered in request order even while its shader
// is still being made. One a newer request supersedes is not built and
// never replaces the current build. The newest builds as next while the
// current one draws, and replaces it once complete. A failed build keeps
// the picture drawn only when it is of the same picture.
final class ShaderSwap<S, B extends ShaderSwap.Build> {
	interface Build {
		// Whether everything it draws with is uploaded.
		boolean isComplete();

		// Deletes its GL objects and stops its texture loads.
		void release();

		// Stops its texture loads; its GL objects went with the context.
		void discard();
	}

	interface Change<S> {
		@NonNull
		S apply(@NonNull S shader);
	}

	// Whether the targets of a build were made, were there at these
	// sizes already, are invalid for its plan, or could not be allocated.
	enum Allocation {
		MADE,
		KEPT,
		INVALID,
		FAILED
	}

	interface Targets<B> {
		// Makes the targets of build beside those of other builds.
		@NonNull
		Allocation make(@NonNull B build);

		// False when build held none.
		boolean release(@NonNull B build);
	}

	record Revision<S>(@NonNull S shader, int number) {
	}

	// Whether two shaders are revisions of one picture. Not BiPredicate,
	// which Android 6 does not have.
	interface Pictures<S> {
		boolean same(@NonNull S a, @NonNull S b);
	}

	@NonNull
	private final Pictures<S> samePicture;

	// Guarded by this.
	private int requested;
	// The newest request that failed or lost its targets: it will not draw.
	private int ended;
	// What changes the shader of the newest request once it is offered.
	@Nullable
	private Change<S> change;
	@Nullable
	private Revision<S> pending;
	@Nullable
	private Revision<S> latest;
	@Nullable
	private Revision<S> taken;
	// What drew last before the context was lost, or before another picture
	// ran: built again when nothing newer can draw, until something draws
	// or its own build fails.
	@Nullable
	private Revision<S> fallback;
	// GL thread only.
	@Nullable
	private Revision<S> nextRevision;
	@Nullable
	private Revision<S> currentRevision;
	@Nullable
	private B next;
	@Nullable
	private B current;
	private int reported;

	// Every shader a revision of one picture.
	ShaderSwap() {
		this((a, b) -> true);
	}

	ShaderSwap(@NonNull Pictures<S> samePicture) {
		this.samePicture = samePicture;
	}

	// Any thread, before the shader is made; supersedes older revisions.
	synchronized int request() {
		change = null;
		return ++requested;
	}

	// Any thread. False, and dropped, when a newer request superseded it.
	synchronized boolean offer(int number, @NonNull S shader) {
		if (number != requested) {
			return false;
		}
		if (change != null) {
			shader = change.apply(shader);
			change = null;
		}
		latest = new Revision<>(shader, number);
		pending = latest;
		return true;
	}

	// Any thread.
	synchronized void offer(@NonNull S shader) {
		offer(request(), shader);
	}

	// Any thread. earlier is what drew last of the picture of shader, in
	// this engine or another: it draws when shader cannot, as after a lost
	// context. What draws or waits here of that picture is newer and stays.
	synchronized void offer(@NonNull S shader, @Nullable S earlier) {
		if (fallback != null &&
				!samePicture.same(fallback.shader(), shader)) {
			fallback = null;
		}
		if (earlier != null && fallback == null &&
				(currentRevision == null || !samePicture.same(
						currentRevision.shader(), shader))) {
			fallback = new Revision<>(earlier, request());
		}
		offer(shader);
	}

	// Any thread. What draws or drew last of the picture asked for last;
	// what waits to be built again is of it, what still draws may not be.
	@Nullable
	synchronized S drew() {
		var revision = fallback != null ? fallback : currentRevision;
		return revision != null ? revision.shader() : null;
	}

	// Any thread. The shader offered last, whether it drew or not.
	@Nullable
	synchronized S latest() {
		return latest != null ? latest.shader() : null;
	}

	// Any thread. The same, unless a newer one was requested and not offered.
	@Nullable
	synchronized S newest() {
		return latest != null && latest.number() == requested
				? latest.shader() : null;
	}

	// Any thread. Offers a change of the shader requested last, if any;
	// one that is still being made changes once it is offered.
	synchronized void offerChanged(@NonNull Change<S> change) {
		if (latest != null && latest.number() == requested) {
			offer(change.apply(latest.shader()));
		} else if (requested > 0) {
			var first = this.change;
			this.change = first == null
					? change
					: shader -> change.apply(first.apply(shader));
		}
	}

	// Any thread, when the host goes away: the shader of a request that
	// is still being made is dropped once it is offered.
	synchronized void cancel() {
		change = null;
		if (requested > 0 && (latest == null || latest.number() != requested)) {
			++requested;
		}
	}

	// Any thread; 0 before any request.
	synchronized int requested() {
		return requested;
	}

	// GL thread, at a frame boundary: the revision to build, or null.
	@Nullable
	synchronized Revision<S> take() {
		var revision = pending;
		pending = null;
		if (revision != null && superseded(revision)) {
			revision = null;
		}
		if (revision == null) {
			return current == null && next == null ? fallback : null;
		}
		if (taken == null || revision.number() > taken.number()) {
			taken = revision;
		}
		return revision;
	}

	// GL thread. This revision did not build. When it is the newest
	// request and of another picture than the one drawn, or built again
	// after the context was lost, that one goes too and nothing draws
	// until a newer revision does; returns whether a build went.
	boolean failed(@NonNull Revision<S> revision) {
		B ended;
		synchronized (this) {
			if (is(fallback, revision.number())) {
				fallback = null;
			}
			end(revision.number());
			if (superseded(revision)) {
				return false;
			}
			if (fallback != null &&
					!samePicture.same(fallback.shader(), revision.shader())) {
				fallback = null;
			}
			if (current == null || currentRevision == null ||
					samePicture.same(currentRevision.shader(),
							revision.shader())) {
				return false;
			}
			ended = current;
			current = null;
			currentRevision = null;
		}
		ended.release();
		return true;
	}

	// GL thread. Supersedes a next build that is still waiting.
	void built(@NonNull Revision<S> revision, @NonNull B build) {
		if (next != null) {
			next.release();
		}
		next = build;
		nextRevision = revision;
	}

	// GL thread. When the next build's targets cannot be allocated beside
	// the current build's, those go and they are made once more; the
	// current build has nothing to draw into then.
	boolean makeNextTargets(@NonNull Targets<B> targets) {
		if (next == null) {
			return false;
		}
		var allocation = targets.make(next);
		if (allocation == Allocation.FAILED &&
				current != null &&
				targets.release(current)) {
			allocation = targets.make(next);
		}
		return allocation == Allocation.MADE ||
				allocation == Allocation.KEPT;
	}

	// GL thread. Swaps the next build in once complete and still the newest
	// request. The check and the swap are one step under the lock request()
	// takes, so what becomes current is the newest revision at that moment,
	// or nothing changes. The replaced build is released after that step.
	@Nullable
	B swapIfComplete() {
		B replaced;
		B superseded = null;
		synchronized (this) {
			if (next == null || !next.isComplete()) {
				return null;
			}
			replaced = current;
			if (nextRevision != null && superseded(nextRevision)) {
				superseded = next;
				replaced = null;
			} else {
				current = next;
				currentRevision = nextRevision;
				fallback = null;
			}
			next = null;
			nextRevision = null;
		}
		if (superseded != null) {
			superseded.release();
			return null;
		}
		if (replaced != null) {
			replaced.release();
		}
		return current;
	}

	// GL thread. The next build can never complete: it is released, and the
	// current build keeps drawing unless failed() ends it.
	@Nullable
	Revision<S> nextFailed() {
		var revision = nextRevision;
		if (revision != null) {
			failed(revision);
		}
		if (next != null) {
			next.release();
		}
		next = null;
		nextRevision = null;
		return revision;
	}

	// GL thread. The current build lost its targets for good: it is
	// released and nothing draws until a newer revision does.
	void currentFailed() {
		if (current != null) {
			current.release();
		}
		synchronized (this) {
			if (currentRevision != null) {
				end(currentRevision.number());
			}
			current = null;
			currentRevision = null;
		}
	}

	@Nullable
	B current() {
		return current;
	}

	// GL thread. Whether what draws is another revision than this one:
	// the last that worked while this one, newer, did not.
	boolean showsEarlier(@NonNull Revision<S> revision) {
		return currentRevision != null &&
				currentRevision.number() != revision.number();
	}

	// GL thread. Whether what draws was built again after a newer revision
	// was reported, which did not draw.
	synchronized boolean showsEarlier() {
		return currentRevision != null &&
				currentRevision.number() < reported;
	}

	@Nullable
	Revision<S> currentRevision() {
		return currentRevision;
	}

	// GL thread.
	boolean nextIsSamePicture() {
		return next != null && nextRevision != null &&
				currentRevision != null && current != null &&
				samePicture.same(nextRevision.shader(),
						currentRevision.shader());
	}

	// GL thread.
	@Nullable
	Revision<S> nextRevision() {
		return next != null ? nextRevision : null;
	}

	// Main thread, while no GL thread runs. Whether next() has one: it
	// releases nothing, as no context is current.
	boolean hasNext() {
		return nextRevision != null && !isSuperseded(nextRevision);
	}

	// GL thread. One that a newer request superseded is released.
	@Nullable
	B next() {
		if (nextRevision != null && isSuperseded(nextRevision)) {
			next.release();
			next = null;
			nextRevision = null;
		}
		return next;
	}

	// GL thread. An older build that replaces the picture after a newer
	// revision failed, or one a newer request superseded, does not take
	// that newer outcome off the screen.
	synchronized boolean report(@NonNull Revision<S> revision) {
		if (revision.number() < reported || superseded(revision)) {
			return false;
		}
		reported = revision.number();
		return true;
	}

	// GL thread. The newest request that has not failed, what draws, or
	// what is built again after the context was lost.
	synchronized boolean canDraw(int number) {
		return (number == requested && number != ended) ||
				is(currentRevision, number) ||
				is(fallback, number);
	}

	// GL thread. The newest request once it drew, framed being the one
	// drawn last in this context, or once it will never draw; else 0.
	synchronized int settled(int framed) {
		return !is(nextRevision, requested) &&
				(framed == requested || !canDraw(requested))
				? requested
				: 0;
	}

	// After the context was lost. Its builds go with it, and the newest
	// revision taken is built again, unless a newer one waits. When that
	// cannot draw, the revision that drew last is built again.
	synchronized void contextLost() {
		if (fallback == null) {
			fallback = currentRevision;
		}
		if (next != null) {
			next.discard();
		}
		if (current != null) {
			current.discard();
		}
		next = null;
		current = null;
		nextRevision = null;
		currentRevision = null;
		if (pending == null) {
			pending = taken;
		}
	}

	// Any thread. Whether it will never draw, so its build can stop. What
	// drew last and is made again is finished, though a newer one waits.
	synchronized boolean isSuperseded(@NonNull Revision<S> revision) {
		return superseded(revision);
	}

	// Guarded by this. The revision that drew last stays the one to
	// build again until something newer draws.
	private boolean superseded(@NonNull Revision<S> revision) {
		return revision.number() < requested &&
				!is(fallback, revision.number());
	}

	// Guarded by this.
	private void end(int number) {
		if (number == requested) {
			ended = number;
		}
	}

	private static boolean is(@Nullable Revision<?> revision, int number) {
		return revision != null && revision.number() == number;
	}
}
