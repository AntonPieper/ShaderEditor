package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// Makes the sound of a shader in a GL context of its own: draws a block and
// reads it back. A new build takes over at the edge of a block, which both
// draw, so that one fades into the other; so does a tuned value.
final class SoundMaker extends BlockMaker {
	// What a build reads when every block of it can be made long before it
	// is heard. Not the block before: what is thrown away for a new build
	// would be in it.
	private static final List<String> NOT_IN_A_SOUND = List.of(
			"micAmplitude", "cameraBack", "cameraFront", "cameraOrientation",
			"cameraAddent");
	private static final Set<String> AHEAD = Set.of("soundPosition",
			"soundRate", "time", "runtime", "second", "subsecond", "ftime",
			"frame", "timeDelta", "frameRate", "resolution", "startRandom",
			"wallpaperMode");
	private static final int BLOCK = SoundPlayer.BLOCK;

	private final EngineHost host;
	private final EngineInputs inputs;
	private final SoundContext context;
	private final GlDevice device;
	private final UniformSources sources;
	private final int rate;
	private final Consumer<SoundPlayer.Loss> silenced;
	private final AtomicBoolean tuned = new AtomicBoolean();
	// Guarded by this.
	private boolean stands;
	private boolean sourcesPaused;
	private volatile boolean readsTouch;
	// Whether a block was made of what may have the room in it, so that
	// each after it may: by its own past, or one that fades into the next.
	// Until a sound begins that has nothing of the one before.
	private volatile boolean room;
	// The thread's own.
	private final FrameInputs frame = new FrameInputs();
	private final FloatBuffer pixels = ByteBuffer
			.allocateDirect(BLOCK * 4 * 4)
			.order(ByteOrder.nativeOrder())
			.asFloatBuffer();
	private final float[] block = new float[2 * BLOCK];
	private final float[] other = new float[2 * BLOCK];
	private TargetFormats formats = TargetFormats.of(2, "");
	@Nullable
	private Said refusal;
	private List<ProjectDiagnostic> built = List.of();
	// That next reads black.
	private List<ProjectDiagnostic> black = List.of();
	@Nullable
	private PlanRuntime current;
	@Nullable
	private ActiveBuiltins builtins;
	// Built and not heard yet.
	@Nullable
	private PlanRuntime next;
	// The first sample after the block drawn last.
	private long due;
	// A tuned value moved and is not heard yet.
	private boolean retuned;

	SoundMaker(@NonNull EngineHost host, @NonNull EngineInputs inputs,
			@NonNull SoundContext context, @NonNull Runnable told,
			@NonNull Consumer<SoundPlayer.Loss> silenced) {
		super(new SoundPlayer(host.speaker(), silenced, true), told);
		this.host = host;
		this.inputs = inputs;
		this.context = context;
		this.silenced = silenced;
		device = context.device();
		sources = new UniformSources(host);
		sources.ears = inputs.ears;
		rate = host.speaker().rate();
	}

	@Override
	void leave(@NonNull Offer offer) {
		if (offer.copies() != null) {
			offer.copies().leave(device);
		}
	}

	@Override
	synchronized void setRests(boolean stands, boolean paused) {
		this.stands = stands;
		this.sourcesPaused = paused;
		player.wake();
	}

	@Override
	void applyTuning() {
		tuned.set(true);
		player.wake();
	}

	@Override
	boolean hearsTouch() {
		return readsTouch;
	}

	@Override
	boolean hearsRoom() {
		return room;
	}

	@Override
	void open() {
		refusal = refusal();
	}

	@Override
	boolean makes() {
		return current != null;
	}

	@Override
	void close() {
		sources.stop();
		release(next);
		release(current);
		context.close();
	}

	// Why there is no sound on this device, or null.
	@Nullable
	private Said refusal() {
		int version = context.open();
		if (version == 0) {
			return Said.of(Said.Kind.SOUND_NO_CONTEXT);
		}
		device.disable(GLES20.GL_CULL_FACE);
		device.disable(GLES20.GL_BLEND);
		device.disable(GLES20.GL_DEPTH_TEST);
		device.setClearColor(0f, 0f, 0f, 1f);
		device.createContextResources(version);
		formats = device.tried(device.targetFormats(version),
				List.of(HostDirective.Format.RGBA16F));
		return version < 3 ||
				!formats.drawn().contains(HostDirective.Format.RGBA16F)
				? Said.of(Said.Kind.SOUND_NEEDS_HALF)
				: null;
	}

	@Override
	void take(@Nullable Offer offer) {
		if (offer != null) {
			build(offer);
		}
		if (next != null && !next.isComplete()) {
			upload(next);
		}
		if (tuned.getAndSet(false) && current != null) {
			retuned = true;
			player.setAhead(isAhead(current));
		}
		rest();
	}

	private void build(@NonNull Offer offer) {
		release(next);
		next = null;
		if (offer.restarts()) {
			player.restart();
			stop();
			room = false;
		}
		if (refusal != null) {
			fail(List.of(atLine(Said.of(Said.Kind.NO_SOUND, refusal))));
			return;
		}
		black = offer.copies() != null ? offer.copies().problems()
				: List.of();
		if (Preparation.hasErrors(black)) {
			fail(black);
			return;
		}
		var errors = new ArrayList<ProjectDiagnostic>();
		next = PlanRuntime.link(device, offer.shader(), current,
				formats, () -> false, errors);
		if (next == null) {
			fail(errors);
			return;
		}
		var refused = notInASound(next);
		refused.addAll(PlanSupport.refusalsOfSound(offer.picture(), formats));
		if (!refused.isEmpty()) {
			release(next);
			next = null;
			fail(refused);
			return;
		}
		next.setCopies(offer.copies());
		next.forgetSources();
		next.loadTextures(player::wake);
	}

	// Does nothing until its pictures are decoded.
	private void upload(@NonNull PlanRuntime build) {
		var errors = new ArrayList<ProjectDiagnostic>();
		build.upload(errors);
		if (!build.isComplete() && !build.hasFailed()) {
			return;
		}
		if (build.hasFailed() || build.createTargets(BLOCK, 1, current,
				errors) != ShaderSwap.Allocation.MADE) {
			release(build);
			next = null;
			fail(errors);
			return;
		}
		errors.addAll(black);
		built = errors;
		if (current == null || current.needsFrame() || lacksPast(next)) {
			swap();
		} else {
			// What was made ahead of it is made again.
			player.setAhead(false);
			tell(errors);
		}
	}

	private void swap() {
		var before = current;
		current = next;
		next = null;
		release(before);
		// Where the one before drew, what both read keeps running; else its
		// first block starts it: unheard, it holds no sensor.
		if (builtins != null) {
			startSources();
		}
		current.begin();
		readsTouch = current.changes().contains(Change.TOUCH);
		tell(sources.withWarnings(built));
		rest();
		player.setAhead(isAhead(current));
		setReady(true);
		tellRuns(true);
	}

	private void stop() {
		setReady(false);
		release(current);
		current = null;
		readsTouch = false;
		stopSources();
	}

	// A sound that reads the block before begins anew at sample 0 where
	// first does not follow the one it drew last.
	@Override
	void make(long first) {
		// After a time in which it was not made there is nothing to fade
		// from: what waits takes over, and says what it needs of the past.
		// A sample before due is one made again, which both draw.
		if (first > due) {
			if (next != null && next.isComplete()) {
				swap();
			}
			retune();
		}
		if (first != 0 && (lacksPast(current) ||
				first != due && current.readsItself())) {
			player.restart();
			return;
		}
		due = first + BLOCK;
		if (first == 0) {
			current.restart();
			if (next != null) {
				next.restart();
			}
		}
		inputs.copyTo(frame);
		frame.soundPosition = (int) (first & Integer.MAX_VALUE);
		frame.frame = (int) (first / BLOCK);
		frame.time = frame.runtime = (float) (first / (double) rate);
		frame.timeDelta = BLOCK / (float) rate;
		frame.frameRate = rate / (float) BLOCK;
		if (!draw(false, block)) {
			return;
		}
		// One that would read black before the picture's first frame waits.
		boolean swaps = next != null && next.isComplete() &&
				(next.copies() == null || next.copies().hasArrived(device));
		if (swaps || retuned) {
			if (swaps) {
				swap();
			}
			retune();
			if (!draw(true, other)) {
				return;
			}
			for (int i = 0; i < block.length; ++i) {
				float t = (i / 2 + 1f) / BLOCK;
				block[i] += (other[i] - block[i]) * t;
			}
		}
		player.put(first, block, room);
	}

	private void retune() {
		if (retuned) {
			retuned = false;
			current.applyTuning();
		}
	}

	private boolean draw(boolean again, @NonNull float[] pairs) {
		pixels.clear();
		if (builtins == null) {
			startSources();
		}
		builtins.sayLate(current);
		if (sources.takeWarned()) {
			tell(sources.withWarnings(built));
		}
		sources.update(host.nanoTime());
		var problem = current.drawBlock(builtins, frame, again, pixels);
		if (problem != null) {
			stop();
			silenced.accept(SoundPlayer.Loss.FAILED);
			tell(List.of(atLine(Said.of(
					Said.Kind.SOUND_STOPPED, GlDevice.said(problem)))));
			return false;
		}
		var copies = current.copies();
		room |= builtins.hearsRoom() || copies != null && copies.tookRoom();
		for (int i = 0; i < BLOCK; ++i) {
			pairs[2 * i] = pixels.get(4 * i);
			pairs[2 * i + 1] = pixels.get(4 * i + 1);
		}
		return true;
	}

	// Any thread.
	void tryOut(@NonNull Tried tried) {
		sources.tryOut(tried);
	}

	private void startSources() {
		builtins = new ActiveBuiltins(device, current, sources);
		synchronized (this) {
			sources.rest(stands, sourcesPaused);
		}
	}

	private void stopSources() {
		sources.stop();
		builtins = null;
	}

	// Nothing draws until it is heard or read: no sensor at all, until
	// the next block it draws. Else they rest when the picture's do.
	private void rest() {
		boolean wanted;
		synchronized (this) {
			wanted = isWanted();
			if (!wanted) {
				stopSources();
			}
			sources.rest(stands, sourcesPaused);
		}
		want(current, wanted);
		want(next, wanted);
	}

	private static void want(@Nullable PlanRuntime build, boolean wanted) {
		if (build != null && build.copies() != null) {
			build.copies().want(wanted);
		}
	}

	@NonNull
	private ProjectDiagnostic atLine(@NonNull Said message) {
		return atLine(ProjectDiagnostic.Severity.WARNING, message);
	}

	@Override
	void fail(@NonNull List<ProjectDiagnostic> problems) {
		leave(asked);
		super.fail(problems);
	}

	// What GL says the sound reads and it cannot: the loudspeaker would
	// feed the microphone, and a camera belongs to the picture's context.
	@NonNull
	private static List<ProjectDiagnostic> notInASound(
			@NonNull PlanRuntime build) {
		var errors = new ArrayList<ProjectDiagnostic>();
		for (var pass : build.passes()) {
			for (var name : NOT_IN_A_SOUND) {
				if (pass.uniforms.containsKey(name)) {
					errors.add(pass.error(name, name.startsWith("mic")
							? Said.of(Said.Kind.SOUND_MIC)
							: Said.of(Said.Kind.SOUND_CAMERA, name)));
				}
			}
		}
		return errors;
	}

	// Whether it reads the block before and has none: its targets are new.
	private static boolean lacksPast(@NonNull PlanRuntime build) {
		return build.needsFrame() && build.readsItself();
	}

	private static boolean isAhead(@NonNull PlanRuntime build) {
		var pass = build.passes().get(0);
		if (pass.table != UniformTable.BUILTINS ||
				!pass.bindings.drawn.isEmpty()) {
			return false;
		}
		for (var builtin : UniformTable.BUILTINS) {
			if (pass.uniforms.containsKey(builtin.getName()) &&
					!AHEAD.contains(builtin.getName())) {
				return false;
			}
		}
		return true;
	}

	private static void release(@Nullable PlanRuntime build) {
		if (build != null) {
			build.release();
		}
	}
}
