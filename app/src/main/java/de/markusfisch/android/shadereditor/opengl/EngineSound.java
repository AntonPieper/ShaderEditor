package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.List;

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
	private final Runnable silenced;
	@Nullable
	private SoundMaker maker;
	@Nullable
	private ProjectPath file;
	private boolean audible;
	private boolean paused;
	private boolean read;
	private boolean stands;
	private boolean sourcesPaused;
	private boolean hidden;

	// told and silenced are run on any thread: when problems() has news,
	// and when it is silent other than by setAudible().
	EngineSound(@NonNull EngineHost host, @NonNull EngineInputs inputs,
			@NonNull SoundContext.Factory contexts, @NonNull Runnable told,
			@NonNull Runnable silenced) {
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

	// Whether a pass reads the samples, so that they are made unheard too.
	synchronized void setRead(boolean read) {
		this.read = read;
		if (maker != null) {
			maker.setRead(read && !hidden);
		}
	}

	// Out of sight nobody reads it, and it is silent until the host says so
	// again: it makes nothing, holds no sensor and stays at its sample.
	void setHidden(boolean hidden) {
		synchronized (this) {
			this.hidden = hidden;
			setRead(read);
		}
		if (hidden) {
			silence();
		}
	}

	// When the picture's sources rest, so do the sound's.
	synchronized void rest(boolean stands, boolean paused) {
		this.stands = stands;
		this.sourcesPaused = paused;
		if (maker != null) {
			maker.setRests(stands, paused);
		}
	}

	synchronized void setPaused(boolean paused) {
		this.paused = paused;
		if (maker != null) {
			maker.player.setPlaying(!paused);
		}
	}

	// When this shader draws. A new build of the same picture and sound
	// goes on from the sample heard.
	synchronized void show(@NonNull PlanShader shader, boolean samePicture) {
		var preparation = shader.preparation();
		var plan = preparation.plan();
		var sound = plan != null ? plan.sound() : null;
		if (sound == null) {
			end();
			return;
		}
		var named = sound.plan().programs().get(0).file();
		boolean restarts = maker != null &&
				!(samePicture && named.equals(file));
		file = named;
		boolean starts = maker == null;
		if (starts) {
			maker = new SoundMaker(host, inputs, contexts.create(), told,
					this::silence);
			maker.player.setPlaying(!paused);
			maker.setAudible(audible);
			maker.setRead(read && !hidden);
			maker.setRests(stands, sourcesPaused);
		}
		maker.offer(new SoundMaker.Offer(new PlanShader(new Preparation(
				sound.plan(), List.of(), List.of(), preparation.files()),
				1f, shader.textureFix(), shader.tunings(), null), sound,
				restarts));
		if (starts) {
			maker.start();
		}
	}

	// Nothing draws any more.
	synchronized void end() {
		if (maker != null) {
			maker.player.end();
			maker = null;
		}
	}

	// The view and its context are gone: silent until the host says so again.
	void lost() {
		synchronized (this) {
			end();
		}
		silence();
	}

	synchronized void restart() {
		if (maker != null) {
			maker.player.restart();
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
		if (maker != null) {
			maker.player.startAt(sample);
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

	@NonNull
	synchronized List<ProjectDiagnostic> problems() {
		return maker != null ? maker.diagnostics() : List.of();
	}

	private void silence() {
		synchronized (this) {
			if (!audible) {
				return;
			}
			setAudible(false);
		}
		silenced.run();
	}
}
