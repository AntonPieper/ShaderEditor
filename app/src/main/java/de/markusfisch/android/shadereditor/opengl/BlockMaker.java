package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.CallSuper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.Said;

// Makes the blocks a player plays, on a thread of its own, where that has
// room for them. Of what they are made only a subclass knows; what is
// heard, read, wrong and known of a sound is the same for each.
abstract class BlockMaker {
	// shader draws the sound of picture, which reads copies of its passes;
	// of a song it is the picture's, whose files have it.
	record Offer(@NonNull PlanShader shader, @NonNull RenderPlan picture,
			@Nullable PassCopies copies, boolean restarts) {
	}

	final SoundPlayer player;
	private final Runnable told;
	// Guarded by this.
	@Nullable
	private Offer offered;
	@NonNull
	private List<ProjectDiagnostic> diagnostics = List.of();
	private boolean fresh;
	private boolean audible;
	private boolean read;
	private boolean ready;
	// Null until its first build is over.
	@Nullable
	private Boolean runs;
	private boolean freshlyKnown;
	// The thread's own: what was offered last and taken.
	@Nullable
	Offer asked;

	// told is run on the thread when diagnostics() or runs() is new.
	BlockMaker(@NonNull SoundPlayer player, @NonNull Runnable told) {
		this.player = player;
		this.told = told;
	}

	// All of these on the thread. open() is the first, close() the last.
	abstract void open();

	// Whether there is something to make blocks of.
	abstract boolean makes();

	// When woken: offer is new, or null.
	abstract void take(@Nullable Offer offer);

	// The block that begins at first goes to the player; without one, the
	// thread asks the player again.
	abstract void make(long first);

	abstract void close();

	// Any thread. It was not taken, and is not going to be.
	void leave(@NonNull Offer offer) {
	}

	void start() {
		var thread = new Thread(this::run, "SoundMaker");
		thread.setDaemon(true);
		thread.start();
	}

	// Any thread. What is heard goes on until this one is built, unless it
	// restarts: then it ends now, and this one begins at sample 0.
	synchronized void offer(@NonNull Offer offer) {
		leaveOffered();
		offered = new Offer(offer.shader, offer.picture, offer.copies,
				offer.restarts ||
				offered != null && offered.restarts);
		diagnostics = List.of();
		fresh = false;
		if (offer.restarts) {
			runs = null;
		}
		player.wake();
	}

	// Any thread. Its own ends once it is through with what it does.
	void end() {
		player.end();
		leaveOffered();
	}

	private synchronized void leaveOffered() {
		if (offered != null) {
			leave(offered);
		}
	}

	// Any thread. It begins at sample 0.
	void restart() {
		player.restart();
	}

	// Any thread. Only a sound that was built opens the loudspeaker.
	synchronized void setAudible(boolean audible) {
		this.audible = audible;
		player.setAudible(audible && ready);
		player.wake();
	}

	// Any thread. Whether the picture reads it, heard or not.
	synchronized void setRead(boolean read) {
		this.read = read;
		player.setRead(read && ready);
		player.wake();
	}

	// Any thread. As the picture's: its sources rest when those do.
	void setRests(boolean stands, boolean paused) {
	}

	// Any thread. After a tuned value changed.
	void applyTuning() {
	}

	// Any thread. Whether a movement of the finger is heard.
	boolean hearsTouch() {
		return false;
	}

	// Any thread. Whether what is heard may be made of the microphone or
	// of other apps.
	boolean hearsRoom() {
		return false;
	}

	// Any thread. What is wrong with the newest sound.
	@NonNull
	synchronized List<ProjectDiagnostic> diagnostics() {
		return diagnostics;
	}

	// Any thread. Whether that changed since this was asked last.
	synchronized boolean takeFresh() {
		boolean result = fresh;
		fresh = false;
		return result;
	}

	// Any thread. Whether there is a sound to hear: one that was built, on a
	// device that can make it; null until that is known.
	@Nullable
	synchronized Boolean runs() {
		return runs;
	}

	// Any thread but the maker's. The same, once it is known.
	synchronized boolean awaitRuns() throws InterruptedException {
		while (runs == null) {
			wait();
		}
		return runs;
	}

	// Any thread. Whether that became known since this was asked last.
	synchronized boolean takeKnown() {
		boolean result = freshlyKnown;
		freshlyKnown = false;
		return result;
	}

	private void run() {
		open();
		while (true) {
			long first = makes() ? player.next() : player.sleep();
			if (first == SoundPlayer.ENDED) {
				break;
			} else if (first == SoundPlayer.WOKEN) {
				Offer offer;
				synchronized (this) {
					offer = offered;
					offered = null;
				}
				if (offer != null) {
					asked = offer;
				}
				take(offer);
			} else {
				make(first);
			}
		}
		close();
	}

	// Any thread. Whether it is heard or read.
	synchronized boolean isWanted() {
		return audible || read;
	}

	final synchronized void setReady(boolean ready) {
		this.ready = ready;
		player.setAudible(audible && ready);
		player.setRead(read && ready);
	}

	@NonNull
	final ProjectDiagnostic atLine(
			@NonNull ProjectDiagnostic.Severity severity,
			@NonNull Said message) {
		return new ProjectDiagnostic(severity, message,
				asked.picture.sound().file(), asked.picture.sound().line());
	}

	// The sound before it, if any, is heard on.
	@CallSuper
	void fail(@NonNull List<ProjectDiagnostic> problems) {
		tell(problems);
		if (!makes()) {
			tellRuns(false);
		}
	}

	// Unless a newer one was offered that begins anew.
	final void tellRuns(boolean now) {
		synchronized (this) {
			if (runs != null && runs == now ||
					offered != null && offered.restarts) {
				return;
			}
			runs = now;
			freshlyKnown = true;
			notifyAll();
		}
		told.run();
	}

	// Unless a newer one was offered.
	final void tell(@NonNull List<ProjectDiagnostic> problems) {
		synchronized (this) {
			if (offered != null || problems.equals(diagnostics)) {
				return;
			}
			diagnostics = List.copyOf(problems);
			fresh = true;
		}
		told.run();
	}
}
