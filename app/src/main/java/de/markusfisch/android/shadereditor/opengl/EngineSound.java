package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The sound of what an engine draws. Where the plan has none, nothing is
// made for it: no thread, no context, no loudspeaker.
final class EngineSound implements SoundTexture.Samples {
	private final EngineHost host;
	private final EngineInputs inputs;
	private final SoundContext.Factory contexts;
	private final Runnable told;
	private final Consumer<SoundPlayer.Loss> silenced;
	@Nullable
	private BlockMaker maker;
	@Nullable
	private ProjectPath file;
	// Another sound begins with this frame: what a film left out before it
	// is not of it.
	private boolean begun;
	@Nullable
	private SoundPlayer.Tap tap;
	// Whether the picture may be made of the room, and the sound reads it.
	private boolean room;
	@NonNull
	private Tried tried = Tried.NONE;
	// Where the first one begins.
	private int begins;
	private boolean readsPicture;
	private boolean audible;
	private boolean paused;
	private boolean read;
	private boolean sourcesPaused;
	private boolean hidden;

	// told and silenced are run on any thread: when problems() or
	// runs() has news, and when something else silences it.
	EngineSound(@NonNull EngineHost host, @NonNull EngineInputs inputs,
			@NonNull SoundContext.Factory contexts, @NonNull Runnable told,
			@NonNull Consumer<SoundPlayer.Loss> silenced) {
		this.host = host;
		this.inputs = inputs;
		this.contexts = contexts;
		this.told = told;
		this.silenced = silenced;
	}

	synchronized void setAudible(boolean audible) {
		this.audible = audible;
		if (maker != null) {
			maker.setAudible(audible);
		}
	}

	synchronized boolean isAudible() {
		return audible;
	}

	synchronized void tryOut(@NonNull Tried tried) {
		this.tried = tried;
		if (maker instanceof SoundMaker sounds) {
			sounds.tryOut(tried);
		}
	}

	// What gets the samples the loudspeaker gets, and silence for those that
	// may be made of the room (BlockMaker.hearsRoom).
	synchronized void setTap(@Nullable SoundPlayer.Tap tap) {
		this.tap = tap;
		if (maker != null) {
			maker.player.setTap(tap);
		}
	}

	// Whether the picture may be made of what the microphone or other apps
	// say (ShaderEngine.room).
	synchronized void setRoom(boolean room) {
		this.room = room;
	}

	// Pairs a second of what a tap gets, heard now or once it is turned on;
	// 0 where there is no sound or a tap would get silence of it.
	synchronized int tapRate() {
		return sounds() && !hearsRoom() ? host.speaker().rate() : 0;
	}

	// Whether there is a sound, of which a tap gets silence.
	synchronized boolean isWithheld() {
		return sounds() && hearsRoom();
	}

	private boolean sounds() {
		return maker != null && !Boolean.FALSE.equals(maker.runs());
	}

	private boolean hearsRoom() {
		return room && readsPicture || maker.hearsRoom();
	}

	// As SoundPlayer.hold(), for nanos that a film left out.
	synchronized void hold(long nanos, boolean silent) {
		if (maker != null) {
			maker.player.hold(begun ? 0 : nanos / 1e9, silent);
		}
		begun = false;
	}

	// As SoundPlayer.place(); without a sound everything was heard.
	synchronized long place() {
		return maker == null ? Long.MAX_VALUE : maker.player.place();
	}

	// Whether a pass reads the samples, so that they are made unheard too.
	synchronized void setRead(boolean read) {
		this.read = read;
		if (maker != null) {
			maker.setRead(read && !hidden);
		}
	}

	// Out of sight nobody reads it, and it is silent until the host says so
	// again: it makes nothing, holds no sensor and stays at its sample.
	// The host knows that it went, so nothing took the sound: not a Loss.
	synchronized void setHidden(boolean hidden) {
		this.hidden = hidden;
		setRead(read);
		if (hidden) {
			setAudible(false);
		}
	}

	// When the picture's sources rest, so do the sound's.
	synchronized void rest(boolean paused) {
		this.sourcesPaused = paused;
		if (maker != null) {
			maker.setRests(paused);
		}
	}

	synchronized void setPaused(boolean paused) {
		this.paused = paused;
		if (maker != null) {
			maker.player.setPlaying(!paused);
		}
	}

	// When this shader draws. A new build of the same picture and sound
	// goes on from the sample heard. copies is what it reads of the passes of
	// the picture, if anything.
	synchronized void show(@NonNull PlanShader shader, boolean samePicture,
			@Nullable PassCopies copies) {
		var preparation = shader.preparation();
		var plan = preparation.plan();
		var sound = plan != null ? plan.sound() : null;
		if (sound == null) {
			end();
			return;
		}
		boolean song = sound.song() != null;
		var named = song ? sound.song()
				: sound.plan().programs().get(0).file();
		if (maker != null && maker instanceof SongMaker != song) {
			end();
		}
		boolean restarts = maker != null &&
				!(samePicture && named.equals(file));
		file = named;
		boolean starts = maker == null;
		begun |= starts || restarts;
		if (starts) {
			maker = song ? new SongMaker(host, told, this::silence)
					: new SoundMaker(host, inputs, contexts.create(), told,
							this::silence);
			maker.player.setPlaying(!paused);
			maker.setAudible(audible);
			tryOut(tried);
			maker.player.startAt(begins);
			maker.setRead(read && !hidden);
			maker.setRests(sourcesPaused);
		}
		readsPicture = copies != null;
		maker.player.setTap(tap);
		if (copies != null) {
			copies.setOnWanted(told);
		}
		maker.offer(new BlockMaker.Offer(song ? shader
				: new PlanShader(new Preparation(sound.plan(), List.of(),
						List.of(), preparation.files()), 1f,
						shader.textureFix(), shader.tunings(), null), plan,
				copies, restarts));
		if (starts) {
			maker.start();
		}
	}

	// Nothing draws any more.
	synchronized void end() {
		if (maker != null) {
			maker.end();
			maker = null;
		}
	}

	// The view and its context are gone: silent until the host says so again.
	synchronized void lost() {
		end();
		audible = false;
	}

	synchronized void restart() {
		if (maker != null) {
			maker.restart();
		}
	}

	// The sample heard last, 0 without a sound.
	synchronized int position() {
		return maker == null ? 0 : (int) (maker.player.heard(0) &
				Integer.MAX_VALUE);
	}

	// The sound goes on at sample, as the picture does; one that reads the
	// block before has none and begins anew (SoundMaker.make()).
	synchronized void goOnAt(int sample) {
		if (maker != null && (sample != begins || sample == 0)) {
			maker.player.startAt(sample);
		}
	}

	// Before the first is shown, of which no block before sample is made;
	// goOnAt(sample) then leaves it as it is.
	synchronized void beginAt(int sample) {
		begins = sample;
	}

	// Null without a song, and for one that does not play here.
	@Nullable
	synchronized SongPlace song() {
		return maker instanceof SongMaker song && sounds()
				? new SongPlace(file, song.micros(), song.place(),
						!hearsRoom()) : null;
	}

	synchronized void playSongFrom(double micros) {
		if (maker instanceof SongMaker song) {
			song.playFrom(micros);
		}
	}

	synchronized void applyTuning() {
		if (maker != null) {
			maker.applyTuning();
		}
	}

	// Once for every frame drawn: the sample heard now. A Step is silent
	// and leaves the sound where it is.
	synchronized int heard(@NonNull Playback.Draw draw, float timeDelta) {
		return maker == null ? 0 : (int) (maker.player.heard(
				draw == Playback.Draw.FRAME ? timeDelta : 0) &
				Integer.MAX_VALUE);
	}

	// After heard(): up to the sample heard now, in the same frame.
	@Override
	public synchronized long newest(@NonNull float[] left,
			@NonNull float[] right) {
		if (maker == null) {
			Arrays.fill(left, 0f);
			Arrays.fill(right, 0f);
			return 0;
		}
		return maker.player.samples(left, right);
	}

	synchronized boolean hearsTouch() {
		return audible && maker != null && maker.hearsTouch();
	}

	// Whether problems() changed since this was asked last.
	synchronized boolean takeFresh() {
		return maker != null && maker.takeFresh();
	}

	// Whether there is a sound that was built and that this device can make;
	// null while that is not known yet.
	@Nullable
	synchronized Boolean runs() {
		return maker != null ? maker.runs() : Boolean.FALSE;
	}

	// Waits until what is due is made; see SoundPlayer.awaitMade(). False
	// where a sound that could be made no longer is.
	boolean awaitMade() throws InterruptedException {
		BlockMaker maker;
		synchronized (this) {
			maker = this.maker;
		}
		return maker == null || !maker.awaitRuns() ||
				maker.player.awaitMade();
	}

	// Whether that became known since this was asked last.
	synchronized boolean takeKnown() {
		return maker != null && maker.takeKnown();
	}

	@NonNull
	synchronized List<ProjectDiagnostic> problems() {
		return maker != null ? maker.diagnostics() : List.of();
	}

	private void silence(@NonNull SoundPlayer.Loss why) {
		synchronized (this) {
			if (!audible) {
				return;
			}
			setAudible(false);
		}
		silenced.accept(why);
	}
}
