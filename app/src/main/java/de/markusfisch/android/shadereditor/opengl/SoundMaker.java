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

// Makes the sound of a shader, on a thread and in a GL context of its own:
// draws a block where SoundPlayer has room, reads it back and gives it
// away. A new build takes over at the edge of a block, which both draw, so
// that one fades into the other; so does a tuned value.
final class SoundMaker {
	// What a build reads when every block of it can be made long before it
	// is heard. Not the block before: what is thrown away for a new build
	// would be in it.
	private static final List<String> NOT_IN_A_SOUND = List.of(
			"micAmplitude", "cameraBack", "cameraFront", "cameraOrientation",
			"cameraAddent");
	private static final Set<String> AHEAD = Set.of("soundSample",
			"soundRate", "time", "runtime", "second", "subsecond", "ftime",
			"frame", "timeDelta", "frameRate", "resolution", "startRandom",
			"wallpaper");
	private static final int BLOCK = SoundPlayer.BLOCK;

	// shader draws the sound of picture, which reads copies of its passes.
	record Offer(@NonNull PlanShader shader, @NonNull RenderPlan picture,
			@Nullable PassCopies copies, boolean restarts) {
	}

	final SoundPlayer player;
	private final EngineHost host;
	private final EngineInputs inputs;
	private final SoundContext context;
	private final GlDevice device;
	private final UniformSources sources;
	private final int rate;
	private final Runnable told;
	private final Consumer<SoundPlayer.Loss> silenced;
	private final AtomicBoolean tuned = new AtomicBoolean();
	// Guarded by this.
	@Nullable
	private Offer offered;
	@NonNull
	private List<ProjectDiagnostic> diagnostics = List.of();
	private boolean fresh;
	private boolean audible;
	private boolean read;
	private boolean stands;
	private boolean sourcesPaused;
	private boolean ready;
	// Null until its first build is over.
	@Nullable
	private Boolean runs;
	private boolean freshlyKnown;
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
	@Nullable
	private Offer asked;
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

	// told is run on the sound's thread when diagnostics() or runs() is new.
	SoundMaker(@NonNull EngineHost host, @NonNull EngineInputs inputs,
			@NonNull SoundContext context, @NonNull Runnable told,
			@NonNull Consumer<SoundPlayer.Loss> silenced) {
		this.host = host;
		this.inputs = inputs;
		this.context = context;
		this.told = told;
		this.silenced = silenced;
		device = context.device();
		sources = new UniformSources(host);
		var speaker = host.speaker();
		rate = speaker.rate();
		player = new SoundPlayer(speaker, silenced);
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

	// It was not taken, and is not going to be.
	private synchronized void leaveOffered() {
		if (offered != null && offered.copies != null) {
			offered.copies.leave(device);
		}
	}

	// Any thread. Only a sound that was built opens the loudspeaker.
	synchronized void setAudible(boolean audible) {
		this.audible = audible;
		player.setAudible(audible && ready);
		player.wake();
	}

	// Any thread. As the picture's: its sources rest when those do.
	synchronized void setRests(boolean stands, boolean paused) {
		this.stands = stands;
		this.sourcesPaused = paused;
		player.wake();
	}

	// Any thread. Whether the picture reads it, heard or not.
	synchronized void setRead(boolean read) {
		this.read = read;
		player.setRead(read && ready);
		player.wake();
	}

	// Any thread. After a tuned value changed.
	void applyTuning() {
		tuned.set(true);
		player.wake();
	}

	// Any thread. Whether a movement of the finger is heard.
	boolean hearsTouch() {
		return readsTouch;
	}

	// Any thread. Whether what is heard may be made of the microphone or
	// of other apps.
	boolean hearsRoom() {
		return room;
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

	// Any thread. Whether that became known since this was asked last.
	synchronized boolean takeKnown() {
		boolean result = freshlyKnown;
		freshlyKnown = false;
		return result;
	}

	private void run() {
		refusal = open();
		while (true) {
			long first = current != null ? player.next() : player.sleep();
			if (first == SoundPlayer.ENDED) {
				break;
			} else if (first == SoundPlayer.WOKEN) {
				take();
			} else {
				make(first);
			}
		}
		sources.stop();
		release(next);
		release(current);
		context.close();
	}

	// Why there is no sound on this device, or null.
	@Nullable
	private Said open() {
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

	private void take() {
		Offer offer;
		synchronized (this) {
			offer = offered;
			offered = null;
		}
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
		asked = offer;
		release(next);
		next = null;
		if (offer.restarts) {
			player.restart();
			stop();
			room = false;
		}
		if (refusal != null) {
			fail(List.of(atLine(Said.of(Said.Kind.NO_SOUND, refusal))));
			return;
		}
		black = offer.copies != null ? offer.copies.problems() : List.of();
		if (Preparation.hasErrors(black)) {
			fail(black);
			return;
		}
		var errors = new ArrayList<ProjectDiagnostic>();
		next = PlanRuntime.link(device, offer.shader, current,
				formats, () -> false, errors);
		if (next == null) {
			fail(errors);
			return;
		}
		var refused = notInASound(next);
		refused.addAll(PlanSupport.refusalsOfSound(offer.picture, formats));
		if (!refused.isEmpty()) {
			release(next);
			next = null;
			fail(refused);
			return;
		}
		next.setCopies(offer.copies);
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
	private void make(long first) {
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
		frame.soundSample = (int) (first & Integer.MAX_VALUE);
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
			if (sources.takeWarned()) {
				tell(sources.withWarnings(built));
			}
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
			wanted = audible || read;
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

	private synchronized void setReady(boolean ready) {
		this.ready = ready;
		player.setAudible(audible && ready);
		player.setRead(read && ready);
	}

	@NonNull
	private ProjectDiagnostic atLine(@NonNull Said message) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				message, asked.picture.sound().file(),
				asked.picture.sound().line());
	}

	// The sound before it, if any, is heard on.
	private void fail(@NonNull List<ProjectDiagnostic> problems) {
		if (asked.copies != null) {
			asked.copies.leave(device);
		}
		tell(problems);
		if (current == null) {
			tellRuns(false);
		}
	}

	// Unless a newer one was offered that begins anew.
	private void tellRuns(boolean now) {
		synchronized (this) {
			if (runs != null && runs == now ||
					offered != null && offered.restarts) {
				return;
			}
			runs = now;
			freshlyKnown = true;
		}
		told.run();
	}

	// Unless a newer one was offered.
	private void tell(@NonNull List<ProjectDiagnostic> problems) {
		synchronized (this) {
			if (offered != null || problems.equals(diagnostics)) {
				return;
			}
			diagnostics = List.copyOf(problems);
			fresh = true;
		}
		told.run();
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
