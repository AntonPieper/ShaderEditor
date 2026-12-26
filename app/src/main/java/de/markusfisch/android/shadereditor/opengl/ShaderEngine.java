package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// The only class a host talks to. Hosts set the plan and post input
// from any thread; the GL thread calls the context, surface and frame
// methods.
public final class ShaderEngine {
	public interface Listener {
		// Called on the GL thread; empty when the shader built.
		void onDiagnostics(@NonNull List<ProjectDiagnostic> diagnostics);

		// Called on the GL thread before onDiagnostics: whether the picture
		// is the last that worked, while the diagnostics are a newer one's.
		// Also alone, with true, when that picture draws again in a new
		// context or engine after the newer one failed there.
		default void onLastPicture(boolean shown) {
		}

		// The frames drawn per second, 0 when no picture runs any more.
		void onFramesPerSecond(int fps);

		// Instead of a rate: the picture is drawn only when something it
		// reads changes.
		default void onDrawnOnChange() {
		}

		// Called on the GL thread, as every call of this listener, when what
		// draws changes. A pause or detach ends the GL thread first, so
		// passes() turns empty then without a call; the build that draws
		// next calls it again.
		default void onPasses(@NonNull RunningPasses passes) {
		}

		// Called on the GL thread when a build starts to draw, and with
		// null when nothing draws any more, but not for a lost context:
		// how its running file wants the screen held.
		default void onOrientation(
				@Nullable HostDirective.Orientation orientation) {
		}

		// Called on the GL thread, once for every context, when the GPU ran
		// the first frame of the newest request, or when it will never draw
		// one; after the diagnostics that say why. See requested().
		default void onSettled(int request, boolean drew) {
		}

		// Called on any thread: the sound setAudible() let out is silent,
		// as why says, until a host lets it out again. Not told for a lost
		// context, after which it is silent too.
		default void onSilenced(@NonNull SoundPlayer.Loss why) {
		}

		// Called on the GL thread for every build that starts to draw, once
		// it is known, and when nothing draws any more, but not for a lost
		// context: whether it has a sound that this device can make.
		default void onSound(boolean has) {
		}

		// Called on the GL thread when a finger left a place for which the
		// se ask pass says Save (save) or Open. The app does it; the shader
		// learns nothing of it.
		default void onAsk(boolean save) {
		}

		// Called on the GL thread once a Restart was made: whether what the
		// shader kept (keep=yes) is aside, and undoRestart() brings it back.
		default void onRestarted(boolean undoable) {
		}
	}

	private static final float[] MIDDLE = {.5f, .5f};

	public interface ValueListener {
		// Called on the GL thread once a second at most, and at once for a
		// new ask, vertex or pixel: the value of the name asked.
		void onValue(@NonNull ValueFacts facts);
	}

	public interface PassWatcher {
		// Called on the GL thread while the shown file is a vertex shader,
		// at most once a second and when the chosen vertex changes. paused:
		// they are of the very mesh on the screen, which stands.
		default void onVertices(@NonNull VertexFacts facts, boolean paused) {
		}

		// Called on the GL thread about four times a second, and after every
		// frame drawn while paused: each drawing row of passes(), in order, as
		// the screen would show it. The next call fills the list and its
		// pixels again: copy what is kept. Once watchPasses() replaced this
		// watcher no call starts, but one under way ends first, so a call
		// must not wait for the thread that calls watchPasses().
		void onPictures(@NonNull List<PassPicture> pictures);

		// Called on the GL thread right before onPictures(): the frame the
		// pictures are of. While paused it is the frame shown, as Playback's
		// table has it.
		default void onFrame(int frame) {
		}

		// Called on the GL thread right after onPictures(), at most once
		// a second, and after every frame drawn while paused: facts of
		// every row of passes(), in their order.
		default void onFacts(@NonNull List<PassFacts> facts) {
		}

		// Called on the GL thread at most once a second, and for a frame
		// drawn while paused, a new build or a pause: what the passes cost.
		default void onTimes(@NonNull PassTimes times) {
		}
	}

	public interface ThumbnailCallback {
		// Called on the GL thread with a WebP of the shader requested last
		// when it was asked for, or null when it cannot be encoded or that
		// shader will not draw. After the view was detached, null comes on
		// the detaching or asking thread.
		void onThumbnail(@Nullable byte[] png);
	}

	public interface Started {
		// Called exactly once: null when the shader goes on from the state,
		// else why not. What ran runs on then, unless the device failed at
		// the textures: that is found out with the past half written, so the
		// shader starts anew, as the refusal says. On the GL thread; on the
		// asking or detaching thread when nothing is set to run, another
		// state is asked for or the view goes.
		void onStarted(@Nullable StateRefused refused);
	}

	// A state for the plan set last, which has world, as has what goes on
	// from it or has another quality.
	private static final class Start {
		final ShaderState state;
		final Object world;
		final Started started;
		// Of the shader it is for, where that keeps, and its Keep.turn() when
		// this was asked for.
		@Nullable
		final Keep keep;
		final int turn;
		// Until when another size may still come, 0 before one was asked for.
		long until;

		Start(@NonNull ShaderState state, @NonNull Object world,
				@NonNull Started started, @Nullable Keep keep) {
			this.state = state;
			this.world = world;
			this.started = started;
			this.keep = keep;
			turn = keep != null ? keep.turn() : -1;
		}
	}

	// How a host shows what the engine reports about a plan it set.
	public interface Reporting {
		// The diagnostics where the user edits what they are about.
		@NonNull
		List<ProjectDiagnostic> locate(@NonNull List<ProjectDiagnostic> diagnostics);

		// The fix for a sampler that reads no image, formatted with its name.
		@NonNull
		String textureFix();
	}

	// What a host set. origin owns the runtime; picture is what it is a
	// revision of. world, compared by identity, is what goes on while it is
	// the same: time, frame, histories and a kept state. A quality change
	// keeps all but the shader.
	private record Offer(
			@NonNull PlanShader shader,
			@NonNull Object origin,
			long runtimeNanos,
			@NonNull Reporting reporting,
			@NonNull Object picture,
			@NonNull Object world) {
		// To be kept: who heard of its build does not.
		@NonNull
		Offer unheard() {
			return new Offer(shader.unheard(), origin, 0, reporting,
					picture, world);
		}
	}

	/**
	 * What an engine drew last, to hand to the next one: the sources and
	 * files it was built from, nothing of the context, and the state of a
	 * shader whose view paused.
	 */
	public static final class Drawn {
		private final Offer offer;
		// With a state, the one set last, which may not have drawn.
		private final Offer last;

		// Moves into the engine it is handed to.
		@Nullable
		private volatile ShaderState state;
		// A Restart that waits for Play goes with the state.
		private final boolean restarts;
		private final int restartTurn;

		private Drawn(@NonNull Offer offer, @NonNull Offer last,
				@Nullable ShaderState state, boolean restarts,
				int restartTurn) {
			this.offer = offer;
			this.last = last;
			this.state = state;
			this.restarts = restarts;
			this.restartTurn = restartTurn;
		}

		// About what it holds: its state, the files, and the lines of the
		// shaders at two bytes a character, each a string with its place.
		public long bytes() {
			var state = this.state;
			long bytes = state != null ? state.bytes() : 0;
			var drew = offer.shader().preparation();
			var set = last.shader().preparation();
			var files = new HashSet<>(drew.files().values());
			files.addAll(set.files().values());
			for (var file : files) {
				bytes += file.bytes().length *
						(FileKind.picture(file.bytes()) == null ? 3L : 1L);
			}
			bytes += lineBytes(drew);
			return set == drew ? bytes : bytes + lineBytes(set);
		}

		private static long lineBytes(@NonNull Preparation preparation) {
			var plan = preparation.plan();
			if (plan == null) {
				return 0;
			}
			long bytes = lineBytes(plan);
			if (plan.sound() != null) {
				bytes += lineBytes(plan.sound().plan());
			}
			return bytes;
		}

		private static long lineBytes(@NonNull RenderPlan plan) {
			long bytes = 0;
			for (var program : plan.programs()) {
				bytes += 64L * (program.lines().size() +
						(program.vertex() != null
								? program.vertex().lines().size() : 0));
			}
			return bytes;
		}
	}

	// A host that draws by itself, told how often it is to.
	public interface Pacer {
		// Called on the GL thread when what draws changes. fps is how many
		// frames a second its running file asks for at most, 0 for any.
		// With rests, nothing it reads changes by itself from frame to
		// frame: the host asks for a frame only when one is due or
		// requested.
		void onPace(int fps, boolean rests);

		// Called on any thread, for a picture that rests: the next frame
		// is due at at, of EngineHost.nanoTime(), or as soon as the limits
		// allow once that is over; Long.MAX_VALUE when nothing is due.
		void onFrameDue(long at);
	}

	private record Reported(@NonNull ShaderSwap.Revision<Offer> revision,
			@NonNull List<ProjectDiagnostic> diagnostics) {
	}

	// The ceiling of PictureLimit, of 1, and whether the picture eases there.
	private record Limit(float ceiling, boolean fade) {
	}

	// Diagnostics in the project files, with the fix for project files.
	private static final Reporting AS_PREPARED = new Reporting() {
		@NonNull
		@Override
		public List<ProjectDiagnostic> locate(
				@NonNull List<ProjectDiagnostic> diagnostics) {
			return diagnostics;
		}

		@NonNull
		@Override
		public String textureFix() {
			return UniformWarnings.ADD_INPUT;
		}
	};

	private static final Set<Change> NOTHING_DRAWS = Set.of(Change.ALWAYS);
	private static final float DEFAULT_FTIME_MAX = 3f;
	private static final long PICTURE_INTERVAL_NS = 250000000L;
	private static final long FACT_INTERVAL_NS = 1000000000L;
	// How long a state waits for a size that comes in two steps.
	private static final long SIZE_NS = 1000000000L;

	private final GlDevice device;
	// Of the newest context; any size before there is one.
	private volatile int maxTextureSize = Integer.MAX_VALUE;
	private final ShaderRenderPipeline renderPipeline;
	private final EngineInputs inputs = new EngineInputs();
	private final ShaderSwap<Offer, PlanRuntime> shaders = new ShaderSwap<>(
			(a, b) -> a.picture().equals(b.picture()));
	private final UniformSources sources;
	private final EngineHost host;
	private final EngineSound sound;
	private final Builder builder;
	// GL thread: the build whose programs are being made, one at a time.
	@Nullable
	private Making making;
	// file: the pass of that file is what the picture is of, else the
	// running one.
	private record Thumbnail(@Nullable ProjectPath file,
			@NonNull ThumbnailCallback callback) {
	}

	private final ThumbnailRequests<Thumbnail> thumbnails =
			new ThumbnailRequests<>();
	// Made once: drawFrame() asks it every frame.
	private final ThumbnailRequests.Revisions drawable = shaders::canDraw;

	@Nullable
	private volatile Listener listener;
	@Nullable
	private volatile Runnable renderRequester;
	@Nullable
	private volatile Pacer pacer;
	// What the picture that draws reads; as one that never rests while
	// none does.
	@NonNull
	private volatile Set<Change> reads = NOTHING_DRAWS;
	@Nullable
	private ActiveBuiltins activeBuiltins;
	// The current build's report, used again when a source warns later.
	@NonNull
	private List<ProjectDiagnostic> built = List.of();
	@Nullable
	private volatile Reported reported;
	@NonNull
	private TargetFormats formats = TargetFormats.of(2, "");
	@NonNull
	private volatile RunningPasses passes = RunningPasses.NONE;
	// The file of the pass shown instead of the output, or null.
	@Nullable
	private volatile ProjectPath shown;
	private volatile int shownLocation;
	private final AtomicInteger chosenVertex = new AtomicInteger(-1);
	// For askValue(): the last vertex chosen and place touched, in the
	// surface's pixels from the top left, or null.
	private volatile int lastVertex;
	@Nullable
	private volatile float[] lastTouch;
	@Nullable
	private volatile ValueAsk valueAsk;
	@Nullable
	private volatile ValueListener valueListener;
	private final AtomicReference<float[]> pickAsked = new AtomicReference<>();
	private volatile float[] lookView = {1f, 0f, 0f};
	private volatile boolean paused;
	// How fast the clock goes (SPEC 3.3), and what the GL thread told
	// the inputs and the host of it last.
	private volatile float speed = 1f;
	private float pacedSpeed = 1f;
	private int pacedFps;
	private volatile boolean stands;
	private volatile boolean goesOnOverResize;
	// GL thread: what the sources that rest were told of stands and paused.
	private boolean wasStands;
	private boolean wasSourcesPaused;
	private volatile int glesVersion;
	private volatile int language;
	@Nullable
	private volatile Fit fit;
	// Who watches the passes, and who was told last; GL thread only:
	// what makes their pictures, and when it did.
	private final PassWatching watching = new PassWatching();
	@Nullable
	private PassWatcher told;
	@Nullable
	private PassInspector inspector;
	private long lastPictures;
	private long lastFacts;
	private final PassTimer timer;
	// GL thread: reads what the shader keeps (keep=yes), when it began to
	// last, and whether anything came since that may have changed it, so a
	// picture that rests is not drawn for looking alone.
	private final KeepLook look;
	// Of the builds made since one drew.
	private final Set<Keep> asked = new HashSet<>();
	private long looked;
	// GL thread. What was told of it last.
	@Nullable
	private ProjectDiagnostic keepTold;
	private volatile boolean stirred;
	// Whether nothing of a picture that rests asks for the next frame, only
	// who watches its passes.
	private volatile boolean forTimes;
	private long lastTimes;
	private final AtomicInteger steps = new AtomicInteger();
	private final AtomicBoolean restartAsked = new AtomicBoolean();
	private volatile boolean restartsAgain;
	// The Keep of what draws, for any thread; and its turn when the Restart
	// was asked, -1 for any: one asked in a state that was left empties no
	// other.
	@Nullable
	private volatile Keep keeping;
	private volatile int restartTurn = -1;
	private final AtomicBoolean undoAsked = new AtomicBoolean();
	// Asked for before the Restart that waits.
	private volatile boolean undoFirst;
	private final AtomicBoolean againAsked = new AtomicBoolean();
	private final AtomicBoolean paceChanged = new AtomicBoolean();
	// The most frames a second the host asks for, 0 for any.
	private volatile int frameLimit;
	// The state a build takes once it fits; and the one keepState() took
	// in this context, kept once that is lost.
	@Nullable
	private volatile ShaderState kept;
	@Nullable
	private ShaderState captured;
	private boolean took;
	// GL thread. A state was put back under a pause while the camera gave
	// nothing: until a new frame, it stays for another size. putBack: and
	// its picture came from a camera, so drawn again it would be black.
	private boolean waits;
	private boolean putBack;
	// A source replaced since the last new frame had answered.
	private boolean cameraGave;
	// GL thread. The picture drawn last under a pause, shown while the build
	// that replaced its own waits for the camera.
	@Nullable
	private PassTarget standing;
	// GL thread. The camera was waited for, so a frame is to be drawn.
	private boolean awaited;
	// The state the host asked to start from.
	private final AtomicReference<Start> start = new AtomicReference<>();
	// The formats that formats says are drawn into, for any thread.
	private volatile Set<HostDirective.Format> drawn =
			Set.of(HostDirective.Format.RGBA8);
	private float fTimeMax = DEFAULT_FTIME_MAX;
	// GL thread only.
	private final FrameRateReport rate = new FrameRateReport();
	private boolean wasPaused;
	// From onHidden() until the next frame: the context may be there, but
	// is not current. Written while the GL thread is paused, and by it.
	private volatile boolean hidden;
	// GL thread. The first frame after onHidden() is the last one drawn.
	private boolean cameBack;
	// GL thread. A tuned value changed since onHidden().
	private boolean tunedHidden;
	// The request drawn last in this context, and the one told settled.
	private volatile int framed;
	// How far the finger of a tap may move, in pixels; 0 where the app
	// cannot save and open.
	private volatile float tapSlop;
	// Whether the build that draws has an se ask pass to read.
	private volatile boolean asking;
	private int settled;
	@NonNull
	private volatile Limit limit = new Limit(1f, false);
	// The limit the frames drawn last ease to, the ceiling they eased
	// from, the one they are at, and since when.
	@Nullable
	private Limit limitShown;
	private float limitFrom;
	private float limitCeiling = 1f;
	private long limitSince;

	private record Making(@NonNull ShaderSwap.Revision<Offer> revision,
			@NonNull PlanLink link) {
	}

	public ShaderEngine(@NonNull EngineHost host) {
		this(host, new GlDevice(), new BuildThread());
	}

	// Builds in place, for a host that has no threads.
	ShaderEngine(@NonNull EngineHost host, @NonNull GlDevice device) {
		this(host, device, Builder.IN_PLACE);
	}

	ShaderEngine(@NonNull EngineHost host, @NonNull GlDevice device,
			@NonNull Builder builder) {
		this.builder = builder;
		this.host = host;
		this.device = device;
		renderPipeline = new ShaderRenderPipeline(device, host.thumbnailWidth());
		timer = new PassTimer(device);
		look = new KeepLook(device);
		sources = new UniformSources(host);
		sources.setOnChange(() -> changed(Change.TOLD));
		sources.onPicture = this::requestRender;
		sound = new EngineSound(host, inputs, SoundContext.Egl::new,
				this::requestRender, why -> {
			var listener = this.listener;
			if (listener != null) {
				listener.onSilenced(why);
			}
		});
	}

	// Any thread. Whether the sound of what runs, if it has one, is heard.
	// Silent until a host says so, and again when the context is lost or
	// something else silences it: see Listener.onSilenced().
	public void setAudible(boolean audible) {
		sound.setAudible(audible);
	}

	// Any thread. Whether a movement is heard, so that it must not wait for
	// the next picture.
	public boolean hearsTouch() {
		return sound.hearsTouch();
	}

	// Any thread. The host draws only when asked, to save power: motion
	// sensors, microphone and camera rest.
	public void setStands(boolean stands) {
		this.stands = stands;
		requestRender();
	}

	// Any thread, for a host that changes the size by itself. With it the
	// clock, the frame number and the histories run on over a new size,
	// the histories stretched; without, as at first, all start again.
	public void setGoesOnOverResize(boolean goesOn) {
		goesOnOverResize = goesOn;
	}

	// Any thread. picture is equal for the revisions of what runs, such as
	// the edits of one file; the preparation's diagnostics come with the
	// build's. The current plan draws until this one links and uploads its
	// images; if this one fails, the current one goes on only when it is of
	// the same picture. earlier, if not null, is what drew last of picture,
	// here or in the engine before: unless that draws here now, earlier
	// draws if this one fails. It starts anew, but where a state comes with
	// earlier and the author changed no file since: then it is what was set
	// last there, set again.
	public void setPlan(@NonNull Preparation preparation, float quality,
			@NonNull Object picture, @Nullable Drawn earlier) {
		// Only the first plan of an engine takes it, after another file it
		// starts anew; and it is set before the plan, which may draw at once.
		var state = earlier != null && shaders.requested() == 0
				? earlier.state : null;
		var world = state != null && Preparation.sameFiles(
				earlier.last.shader().preparation().author(),
				preparation.author()) ? earlier.last.world() : new Object();
		if (earlier != null) {
			earlier.state = null;
		}
		if (state != null) {
			kept = state;
			if (earlier.restarts) {
				restartTurn = earlier.restartTurn;
				restartAsked.set(true);
			}
		}
		shaders.offer(new Offer(
				new PlanShader(preparation, quality, AS_PREPARED.textureFix()),
				preparation, 0, AS_PREPARED, picture, world),
				earlier != null ? earlier.offer : null);
	}

	// Any thread, also once the context is lost. What draws or drew last,
	// null when that is not of picture.
	@Nullable
	public Drawn drawn(@NonNull Object picture) {
		var offer = shaders.drew();
		if (offer == null || !offer.picture().equals(picture)) {
			return null;
		}
		var last = shaders.latest();
		var state = kept;
		boolean restarts = restartAsked.get();
		// A Restart drops the state, unless it waits for Play.
		boolean goesOn = state != null && (!restarts || state.ofCamera) &&
				!state.isOfAnotherState() &&
				state.world == offer.world() &&
				last != null && last.picture().equals(picture);
		offer = offer.unheard();
		return new Drawn(offer, goesOn ? last.unheard() : offer,
				goesOn ? state : null, restarts, restartTurn);
	}

	// GL thread, before another state of keep is gone to, or one is copied:
	// hands it what was drawn last of it. False where that cannot be read,
	// and then nothing is to be done.
	public boolean keepNow(@NonNull Keep keep) {
		var build = shaders.current();
		return build == null || build.keep() != keep || lookNow(build, null,
				false);
	}

	// GL thread. What keep=yes marks in the shader of keep that runs, by the
	// names of the store; empty where another one runs.
	@NonNull
	public Set<String> keptNames(@NonNull Keep keep) {
		var build = shaders.current();
		return build != null && build.keep() == keep
				? build.keptNames() : Set.of();
	}

	// GL thread, before the context goes, as when the view pauses: takes
	// the state of a shader with a past, or of any while paused, for a build
	// in the next context.
	public void keepState() {
		var build = shaders.current();
		// Hidden, it was taken already.
		if (hidden || build == null) {
			return;
		} else if (build.needsFrame()) {
			lookNow(build, null, true);
			return;
		}
		ShaderState state = null;
		try {
			state = state(Long.MAX_VALUE, paused);
		} catch (StateRefused e) {
			// It starts anew.
		}
		lookNow(build, state != null ? state.pasts() : null, true);
		captured = state;
		took = true;
	}

	// GL thread, between two frames. The state of what draws, for a file
	// (ShaderStateFile, on another thread), which holds this frame while it
	// is read back; null for a shader without a past or without a frame.
	// Paused or not, it holds the same: what a playing one goes on from.
	@Nullable
	public ShaderState state() throws StateRefused {
		return state(ShaderStateFile.most());
	}

	@Nullable
	ShaderState state(long most) throws StateRefused {
		return state(most, false);
	}

	@Nullable
	private ShaderState state(long most, boolean paused)
			throws StateRefused {
		var build = shaders.current();
		var revision = shaders.currentRevision();
		if (hidden || build == null || revision == null ||
				build.needsFrame()) {
			return null;
		}
		try {
			var pasts = build.capturePasts(paused);
			var offer = revision.shader();
			// Paused, also the clock of a picture that is drawn again.
			if (pasts.isEmpty() && !paused) {
				return null;
			}
			var state = new ShaderState(offer.world(),
					offer.shader().unheard(), pasts, build.copyClocks(),
					inputs.keep(), sound.position(), null);
			state.ofCamera = ofCamera();
			state.drawnIn(build.keep(), build.stateTurn());
			if (state.bytes() > most) {
				throw StateRefused.tooLarge();
			}
			return state;
		} catch (OutOfMemoryError e) {
			throw StateRefused.tooLarge();
		}
	}

	// Any thread, after the plan it is for was set. That plan goes on from
	// state, at once or with its first frame, if it fits; a new quality on
	// its way is waited for. started is told, and the state let go.
	public void startFrom(@NonNull ShaderState state,
			@NonNull Started started) {
		var last = shaders.latest();
		overtake(last != null ? new Start(state, last.world(), started,
				last.picture() instanceof Keep.Holder holder
						? holder.keep() : null)
				: null);
		if (last == null) {
			started.onStarted(StateRefused.noShader());
		} else {
			requestRender();
		}
	}

	private void overtake(@Nullable Start next) {
		var before = start.getAndSet(next);
		if (before != null) {
			before.started.onStarted(StateRefused.overtaken());
		}
	}

	// Any thread, before the host prepares the plan. From then on,
	// thumbnails are of this revision, quality changes apply to it, and
	// plans of older revisions are not built.
	public int request() {
		return shaders.request();
	}

	// Any thread. The newest request, a new quality's too; 0 before any.
	public int requested() {
		return shaders.requested();
	}

	// Any thread. As setPlan above, for a revision of request(); owner's
	// runtime starts at runtimeNanos once the plan is shown. False, and the
	// plan dropped, when a newer revision was requested meanwhile.
	public boolean setPlan(
			int request,
			@NonNull Preparation preparation,
			float quality,
			@NonNull Reporting reporting,
			@NonNull Object owner,
			long runtimeNanos,
			@NonNull Object picture) {
		return shaders.offer(request, new Offer(
				new PlanShader(preparation, quality, reporting.textureFix()),
				owner, runtimeNanos, reporting, picture, new Object()));
	}

	// Any thread. As setPlan, for what goes on from the plan set before it,
	// as the builds of one tuning session: time, frame, timeDelta and
	// frameRate go on, and so do the passes' previous frames when no target
	// changes its size or format. It starts again when that plan was of
	// another picture or quality, or had not drawn and started anew itself.
	// tunings are the uniforms that replaced tuned numbers of the text; once
	// the build draws, applyTuning() writes new values into them. heard, if
	// not null, hears whether it draws; a refusal goes to heard only, and the
	// build before keeps drawing.
	public void continuePlan(@NonNull Preparation preparation, float quality,
			@NonNull Object picture, @NonNull List<Tuning> tunings,
			@Nullable Tuning.Listener heard) {
		var before = shaders.latest();
		shaders.offer(request(), new Offer(
				new PlanShader(preparation, quality, AS_PREPARED.textureFix(),
						tunings, heard),
				preparation, 0, AS_PREPARED, picture,
				before != null && before.picture().equals(picture)
						? before.world() : new Object()));
	}

	// GL thread, after a tuned value changed; it costs nothing per frame.
	public void applyTuning() {
		var build = shaders.current();
		if (hidden) {
			tunedHidden = true;
		} else if (build != null) {
			build.applyTuning();
			sound.applyTuning();
			// Paused, the frame drawn last shows the value, also when the
			// pause comes before the next frame: a playing one forgets this.
			againAsked.set(true);
		}
	}

	// Any thread. Shows the pass of file full size instead of the output,
	// when a build of any revision drew it (every frame, or as a first
	// frame); else, and for null, the output. Nothing that runs changes,
	// and thumbnails stay of the output.
	public void showPass(@Nullable ProjectPath file) {
		showPass(file, 0);
	}

	// As above, of a pass with several out variables the one at location.
	public void showPass(@Nullable ProjectPath file, int location) {
		shown = file;
		shownLocation = location;
		requestRender();
	}

	// Any thread. The vertex whose values the watcher is told, by its
	// index among all (VertexFacts), or none with -1, while showPass shows a
	// vertex shader: the net of what it hands on is drawn over the screen.
	public void lookAtVertex(int index) {
		chosenVertex.set(index);
		if (index >= 0) {
			lastVertex = index;
		}
		pickAsked.set(null);
		requestRender();
	}

	// Any thread. The vertex of the look nearest to x, y within the radius,
	// all in the picture's clip space over w, is chosen from now on as by
	// lookAtVertex(), and none with none near; the watcher is told.
	public void pickVertex(float x, float y, float radiusX, float radiusY) {
		pickAsked.set(new float[]{x, y, radiusX, radiusY});
		requestRender();
	}

	// Any thread. Where the net of a vertex shader is drawn: the picture's
	// clip space times scale, moved by x and y.
	public void setLookView(float scale, float x, float y) {
		lookView = new float[]{scale, x, y};
		requestRender();
	}

	// Any thread. The name whose value listener is told while the shader
	// runs, with null none: of a vertex shader that of the vertex last
	// chosen (lookAtVertex), else the first; of a fragment shader that of
	// the pixel last touched, else the middle one.
	public void askValue(@Nullable ValueAsk ask,
			@Nullable ValueListener listener) {
		valueListener = listener;
		valueAsk = ask;
		requestRender();
	}

	// Any thread. See Playback. The host draws only on demand while paused.
	public void setPaused(boolean paused) {
		setPaused(paused, paused);
	}

	// Any thread. As above; without silent, a sound that is heard goes on
	// while the picture stands.
	public void setPaused(boolean paused, boolean silent) {
		this.paused = paused;
		sound.setPaused(silent);
		if (!paused) {
			steps.set(0);
		}
		requestRender();
	}

	// Any thread. How fast time, timeDelta, ftime, second and subsecond go
	// in every pass, from the next frame, with no jump: 1 as the wall's
	// clock, 0 stands, and a picture that reads nothing else rests. Kept
	// for the builds after this one. Not a number, or below 0, is not
	// taken. frame, frameRate, runtime and the date are not of it.
	public void setSpeed(float speed) {
		if (speed >= 0 && !Float.isInfinite(speed)) {
			this.speed = speed;
			requestRender();
		}
	}

	// Any thread. While paused, every pass advances one frame together.
	public void step() {
		if (paused) {
			steps.incrementAndGet();
			requestRender();
		}
	}

	public int maxTextureSize() {
		return maxTextureSize;
	}

	// Any thread, when the host changed how often it asks for frames: the
	// rate is measured again, and told even when it is the same.
	public void paceChanged(int limit) {
		frameLimit = limit;
		paceChanged.set(true);
	}

	// What is asked for now is of this state: Keep.turn(), -1 before anything
	// that keeps drew.
	private int turnAsked() {
		var keep = keeping;
		return keep != null ? keep.turn() : -1;
	}

	private boolean isOfStateLeft(int turn) {
		var keep = keeping;
		return keep != null && turn >= 0 && turn != keep.turn();
	}

	// Any thread. Clears the histories and the clock, without a build;
	// under a pause of a camera's picture, with Play.
	public void restart() {
		restart(false);
	}

	// The same; again: while the one before can still be undone, and is to
	// stay the one that undoRestart() takes back.
	public void restart(boolean again) {
		// Of two before a frame, the first one's.
		if (!restartAsked.get()) {
			restartsAgain = again;
			undoFirst = undoAsked.get();
			restartTurn = turnAsked();
		}
		restartAsked.set(true);
		requestRender();
	}

	// Any thread. What the last Restart put aside is kept again, and the
	// shader starts with it, as when it is opened; see onKeptAside().
	public void undoRestart() {
		undoAsked.set(true);
		requestRender();
	}

	// Any thread. Maps the pass on the screen and its small picture when it
	// is fit's file. Thumbnails are never fitted.
	public void setFit(@Nullable Fit fit) {
		this.fit = fit;
		requestRender();
	}

	// Any thread. With null nothing of it costs anything: what made the
	// pictures goes with the next frame.
	public void watchPasses(@Nullable PassWatcher watcher) {
		watching.set(watcher);
		requestRender();
	}

	// Any thread.
	@NonNull
	public RunningPasses passes() {
		return passes;
	}

	// Any thread. -1 unless the plan set with owner is shown.
	public long getRuntimeNanos(@NonNull Object owner) {
		return inputs.getRuntimeNanos(owner);
	}

	// Any thread; false before there is a context.
	public Set<HostDirective.Format> drawnFormats() {
		return drawn;
	}

	// The OpenGL ES major version; 0 before there is a context.
	public int glesVersion() {
		return glesVersion;
	}

	/**
	 * The newest GLSL ES its context compiles, as CompiledSource.language;
	 * 0 before it has one.
	 */
	public int language() {
		return language;
	}

	// Any thread. Builds the shader requested last again at this quality,
	// or once it is prepared.
	public void setQuality(float quality) {
		shaders.offerChanged(offer -> new Offer(
				offer.shader().withQuality(quality),
				offer.origin(),
				offer.runtimeNanos(),
				offer.reporting(),
				offer.picture(),
				offer.world()));
	}

	// Any thread. The brightest a pixel may be on the surface, of 255,
	// at once or over PictureLimit.FADE_NANOS. Thumbnails are not limited.
	public void limitPicture(int ceiling, boolean fade) {
		limit = new Limit(ceiling / 255f, fade);
		requestRender();
	}

	public void setListener(@Nullable Listener listener) {
		this.listener = listener;
	}

	// Called when decoded textures are ready, so a view that renders only
	// when dirty draws the frame that waited for them.
	public void setRenderRequester(@Nullable Runnable requester) {
		renderRequester = requester;
	}

	public void setPacer(@Nullable Pacer pacer) {
		this.pacer = pacer;
	}

	public void setCompileHint(@Nullable CompileHint hint) {
		device.setCompileHint(hint);
	}

	// GL thread, for every new context.
	public void onContextCreated(int version) {
		device.disable(GLES20.GL_CULL_FACE);
		device.disable(GLES20.GL_BLEND);
		device.disable(GLES20.GL_DEPTH_TEST);
		device.setClearColor(0f, 0f, 0f, 1f);

		cameBack = false;
		discardContextResources();
		device.createContextResources(version);
		language = CompiledSource.language(version, device.minorVersion());
		maxTextureSize = device.getMaxTextureSize();
		formats = device.targetFormats(version);
		glesVersion = formats.glesVersion();
		drawn = formats.drawn();
		var errors = renderPipeline.createContextResources();
		if (!errors.isEmpty()) {
			submitErrors(errors);
		}
	}

	// GL thread.
	public void onSurfaceChanged(int width, int height) {
		// It draws again: what was taken before is of an older frame.
		took = false;
		captured = null;
		long now = host.nanoTime();
		rate.setRefreshRate(host.refreshRate());
		var build = shaders.current();
		boolean goesOn = goesOnOverResize && build != null &&
				!build.needsFrame();
		if (goesOn) {
			inputs.stretchTouches(width, height);
		}
		boolean renderSizeChanged = inputs.resize(width, height);
		int turn = host.screenTurn();
		boolean turned = turn != sources.getDeviceRotation();
		sources.setDeviceRotation(turn);
		sources.setRenderSize(inputs.getRenderWidth(), inputs.getRenderHeight());
		var camera = sources.get(CameraSource.KEY);
		// At the same size it goes on with the picture it gave last.
		if (camera != null && (renderSizeChanged || turned)) {
			camera.reopen();
		}
		// Time and frame number start again with the histories.
		if (renderSizeChanged) {
			// What the finger went down on is elsewhere now.
			inputs.cancelTap();
			if (!goesOn) {
				// Nor is a lifted finger where it was.
				inputs.release();
			}
			thumbnails.onFramesLost();
			timer.restart();
			if (build != null && !build.staysKept()) {
				lookNow(build, null, true);
			}
			if (createCurrentTargets(goesOn) && !goesOn) {
				inputs.restart(now);
			}
			if (goesOn && paused) {
				// The frame it stands at, at the new size.
				againAsked.set(true);
			}
		}

		rate.start();
	}

	// GL thread.
	public void drawFrame() {
		drawNextFrame();
		if (endLost()) {
			device.bindFramebuffer(null);
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
			tellRate(rate.none());
		}
	}

	// Once a pass was looked at, or no longer is: whether that left the
	// current build no texture to draw into, which ends it.
	private boolean endLost() {
		var build = shaders.current();
		var lost = build != null ? build.lost() : null;
		if (lost == null) {
			return false;
		}
		report(shaders.currentRevision(), lost);
		endCurrentWithoutTargets();
		return true;
	}

	private void drawNextFrame() {
		if (hidden) {
			hidden = false;
			cameBack = true;
			comeBack();
		} else if (cameBack) {
			cameBack = false;
			var build = shaders.current();
			if (build != null && !build.needsFrame() && !waits) {
				// The context stayed, and the picture in it.
				drop();
			}
		}
		float speed = this.speed;
		if (speed != pacedSpeed) {
			// A picture of the clock rests at 0 and runs at any other.
			pacedSpeed = speed;
			inputs.setSpeed(speed);
			pace(reads, pacedFps);
		}
		// Before a newer shader replaces the frame it was asked for.
		if (shaders.requested() != framed) {
			encodeThumbnails(host.thumbnailEncoder());
		} else {
			answerDueThumbnails();
		}
		var swap = swapInNewestShader();
		if (swap == Playback.Swap.NEW) {
			// Not the build a picture was put back into.
			putBack = false;
		}
		answerThumbnails(thumbnails.drop(drawable), null);
		settle();
		refuseStart();
		var build = shaders.current();
		var revision = shaders.currentRevision();
		var builtins = activeBuiltins;
		if (build == null ||
				revision == null ||
				builtins == null ||
				!renderPipeline.hasSurfaceProgram() ||
				!build.hasTargets()) {
			asking = false;
			inputs.release();
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
			if (watching.get() == null) {
				stopWatching();
			}
			releaseStanding();
			awaited = false;
			// No picture runs, as after a build that failed: the rate
			// of the one before is not this one's.
			tellRate(rate.none());
			return;
		}

		long now = host.nanoTime();
		// Before the sources update: see Change.next().
		long wall = host.wallClock().millis();
		boolean rests = rests();
		boolean paused = this.paused;
		inputs.setPaused(paused, now);
		asking = canSave() && build.asks();
		if (paused) {
			inputs.release();
		}
		boolean pauseChanged = paused != wasPaused;
		wasPaused = paused;
		if (pauseChanged && !paused) {
			// Play: the stopped time is in no sample.
			rate.start();
		} else if (pauseChanged) {
			timer.pause();
			lookNow(build, null, false);
		}
		if (paceChanged.getAndSet(false)) {
			// A new limit: no sample is of the pace before.
			rate.start();
			inputs.setFps(frameLimit);
		}
		// Under a pause the camera is closed, and what it gave cannot be
		// drawn again: that picture stands, and Restart waits for Play.
		boolean showsCamera = ofCamera() ||
				kept != null && kept.ofCamera;
		boolean canRestart = !(paused && showsCamera);
		// Another state runs, also one another window went to.
		if (canRestart && build.isOfAnotherState()) {
			startAnew(build, now);
		}
		if (canRestart && undoFirst) {
			undoFirst = false;
			undoRestart(build, now);
		}
		keeping = build.keep();
		if (canRestart && restartAsked.getAndSet(false) &&
				!isOfStateLeft(restartTurn)) {
			// Back to how it was the first time.
			boolean undoable = false;
			if (build.keep() != null) {
				lookNow(build, null, false);
				undoable = build.keep().restart(restartsAgain,
						restartTurn >= 0 ? restartTurn : build.keep().turn());
			}
			if (listener != null) {
				listener.onRestarted(undoable);
			}
			startAnew(build, now);
		}
		if (canRestart) {
			undoRestart(build, now);
		}
		if (sound.takeKnown()) {
			tellSound();
		}
		if (sound.takeFresh() ||
				!Objects.equals(keepTold, build.keepProblem())) {
			report(revision, diagnostics());
		}
		if (making == null && shaders.next() == null && !build.needsFrame()) {
			// Also what builds that never drew asked for.
			for (var keep : asked) {
				keep.done();
			}
			asked.clear();
			if (build.keep() != null && build.keep().isNeeded()) {
				build.keep().done();
			}
		}
		if (kept != null && kept.isOfAnotherState()) {
			drop();
		}
		var state = kept;
		if (state != null && goOn(state, build, revision, builtins, now)) {
			swap = state.shader.goOnTo(revision.shader().shader());
		}
		var start = this.start.get();
		if (start != null && start.keep != null &&
				start.turn != start.keep.turn()) {
			// It is of the state that was left.
			overtake(null);
			start = null;
		}
		if (start != null && startFrom(start, build, revision, builtins, now)) {
			// Paused, it is shown as it was.
			swap = Playback.Swap.NONE;
		}
		// Nor does a Step draw while Restart waits.
		if (paused && restartAsked.get()) {
			steps.set(0);
		}
		if (stands != wasStands || paused != wasSourcesPaused) {
			wasStands = stands;
			wasSourcesPaused = paused;
			sources.rest(stands, paused);
			sound.rest(stands, paused);
		}
		if (swap == Playback.Swap.CONTINUED && paused && !build.needsFrame()) {
			putBack |= cameraGave && sources.cameraUnseen();
		}
		// A shader that starts anew under a pause is drawn once the camera
		// gives it a picture; what was put back stands without it.
		if (paused && !putBack &&
				(swap != Playback.Swap.NONE || build.needsFrame())) {
			sources.awaitPicture();
		}
		if (sources.awaitsPicture(now)) {
			awaited = true;
			steps.set(0);
			presentStanding(build);
			tellRate(rests ? rate.rests() : rate.paused(inputs.frameRate()));
			return;
		}
		// A look that begins is at what is drawn from here on: paused, the
		// frame drawn last is drawn again for it.
		if (build.lookAt(shown)) {
			againAsked.set(true);
		}
		if (askValue(build, now)) {
			againAsked.set(true);
		}
		// The picture that was waited for is drawn like a tuned value.
		var draw = Playback.decide(paused, steps.get() > 0,
				againAsked.getAndSet(false) || awaited,
				inputs.restarted(), build.needsFrame(), swap);
		awaited = false;
		releaseStanding();
		if (draw == Playback.Draw.FIRST || draw == Playback.Draw.FRAME ||
				draw == Playback.Draw.STEP && !putBack) {
			cameraGave = false;
			putBack = false;
			if (waits) {
				waits = false;
				drop();
			}
		}
		if (putBack && (draw == Playback.Draw.STEP ||
				draw == Playback.Draw.AGAIN)) {
			steps.set(0);
			draw = Playback.Draw.PRESENT;
		}
		if (draw == Playback.Draw.STEP) {
			takeStep();
		}
		renderPipeline.setLimit(limitAt(now));
		int shownPass = build.shown(shown);
		build.showOutput(shownLocation);
		var fit = this.fit;
		renderPipeline.setFit(fit != null &&
				fit.file().equals(build.fileOf(shownPass)) ? fit : null);
		if (draw == Playback.Draw.PRESENT) {
			build.present(renderPipeline, inputs.getSurfaceWidth(),
					inputs.getSurfaceHeight(), shownPass);
			if (build.owes()) {
				requestRender();
			}
			build.showLook(inputs.getSurfaceWidth(), inputs.getSurfaceHeight(),
					lookView);
			tellValue(build);
			thumbnails.onFrame(revision.number());
			encodeThumbnails(host.thumbnailEncoder());
			if (framed != revision.number()) {
				// Gone on to without a draw: it settles as a drawn one.
				framed = revision.number();
				requestRender();
			}
			tellRate(rests ? rate.rests() : rate.paused(inputs.frameRate()));
			watch(build, now, pauseChanged);
			return;
		}
		var frame = inputs.capture(draw, now, fTimeMax);
		frame.soundSample = sound.heard(draw, soundSeconds(frame));
		frame.canSave = canSave();
		// Once for every program the frame draws.
		sources.update(now);
		// Watched, the pictures are read from the textures: drawing to the
		// screen would draw the running pass a second time for them.
		var watcher = watching.get();
		if (watcher != told) {
			// Also one that came before a frame saw the last one leave.
			timer.stop();
		}
		boolean watched = watcher != null;
		boolean timed = watched && draw == Playback.Draw.FRAME;
		build.timeWith(timed ? timer : null);
		if (timed) {
			timer.start(build.passes().size(), now, rests && forTimes);
		}
		build.draw(renderPipeline, builtins, frame, shownPass, draw,
				watched);
		build.showLook(inputs.getSurfaceWidth(), inputs.getSurfaceHeight(),
				lookView);
		tellValue(build);
		if (frame.tap >= 0) {
			answerTap(build, revision.number(), frame);
		}
		if (timed) {
			timer.finish();
		}
		// A source that failed after it started, such as a camera that
		// did not open.
		// Or samples that could not be had any more: said as the build's.
		var late = build.takeLate();
		if (!late.isEmpty()) {
			var all = new ArrayList<>(built);
			all.addAll(late);
			built = all;
		}
		if (sources.takeWarned() || !late.isEmpty()) {
			report(revision, diagnostics());
		}
		thumbnails.onFrame(revision.number());
		answerDueThumbnails();
		boolean first = framed != revision.number();
		if (first) {
			framed = revision.number();
			if (paused) {
				// It settles with the next frame.
				requestRender();
			}
		}
		if (paused && build.owes()) {
			// Until its sound has this frame, which the next ones present.
			requestRender();
		}
		look(build, now);
		long unseen = watch(build, now, draw != Playback.Draw.FRAME ||
				swap != Playback.Swap.NONE || pauseChanged);

		tellRate(rests
				? rate.rests()
				: draw == Playback.Draw.FRAME
				? rate.frame(now)
				: rate.paused(inputs.frameRate()));
		var pacer = this.pacer;
		if (rests && !paused && pacer != null) {
			// Once more where this frame is not the whole answer: to settle,
			// for a pass that was not due, as mouse.w is positive only in
			// the frame a touch began in, and a lifted finger is in one.
			// And until it is known what the passes take, or that the
			// GPU cannot tell.
			boolean again = first || build.holds() || build.owes() ||
					(frame.touchBegan || frame.lifted > 0) &&
							reads.contains(Change.TOUCH);
			again |= look.isBusy();
			long next = Math.min(nextLook(build),
					Change.next(reads, now, frame.time, wall, speed));
			boolean waiting = timer.isWaiting();
			forTimes = !again && (waiting || unseen < next);
			pacer.onFrameDue(again || waiting ? now : Math.min(unseen, next));
		}
		// Steps asked for faster than frames come are drawn one a frame.
		if (paused && steps.get() > 0) {
			requestRender();
		}
	}

	// Reads what build keeps and hands it on, a step a frame, so that no
	// frame waits for it; the pause between two looks is Keep's.
	private void look(@NonNull PlanRuntime build, long now) {
		var keep = build.keep();
		if (keep == null || keep.isReadOnly()) {
			return;
		} else if (look.isBusy()) {
			if (!look.step()) {
				build.missedKept();
			}
		} else if (build.drewKept() && now - looked >= keep.pause() &&
				canLook()) {
			looked = now;
			stirred = false;
			if (!look.begin(build.looksAt(), keep, build.stateTurn())) {
				build.missedKept();
			}
		}
	}

	// Whether it can be read without a frame waiting; else only lookNow().
	private boolean canLook() {
		return glesVersion >= 3 && device.copiesTexels();
	}

	// When a picture that rests is drawn next for what it keeps.
	private long nextLook(@NonNull PlanRuntime build) {
		var keep = build.keep();
		return keep != null && !keep.isReadOnly() && build.drewKept() &&
				(stirred || keep.isChanging()) && canLook()
				? looked + keep.pause() : Long.MAX_VALUE;
	}

	// What the frame drawn last kept, at once: before its textures go or
	// the app leaves, where no next frame is waited for. pasts: what was
	// read of that frame already; needed: a build may ask for it soon.
	private boolean lookNow(@Nullable PlanRuntime build,
			@Nullable List<ShaderState.Past> pasts, boolean needed) {
		var keep = build != null ? build.keep() : null;
		if (keep != null && !keep.isReadOnly() &&
				(build.drewKept() || look.isBusy()) &&
				build.hasTargets()) {
			look.drop();
			if (!look.now(build.looksAt(), keep, build.stateTurn(), pasts, needed)) {
				build.missedKept();
				keep.missed();
				return false;
			}
		}
		return true;
	}

	private void presentStanding(@NonNull PlanRuntime build) {
		if (standing != null) {
			build.presentKept(renderPipeline, standing,
					inputs.getSurfaceWidth(), inputs.getSurfaceHeight());
		} else if (!build.needsFrame()) {
			build.present(renderPipeline, inputs.getSurfaceWidth(),
					inputs.getSurfaceHeight(), build.shown(shown));
		} else {
			device.bindFramebuffer(null);
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
		}
	}

	// Where askValue() asks a fragment shader, from the bottom left, 0 to 1.
	@NonNull
	private float[] askedPixel() {
		var at = lastTouch;
		int width = inputs.getSurfaceWidth();
		int height = inputs.getSurfaceHeight();
		if (at == null || width <= 0 || height <= 0) {
			return MIDDLE.clone();
		}
		return new float[]{Math.max(0f, Math.min(1f, at[0] / width)),
				Math.max(0f, Math.min(1f, 1f - at[1] / height))};
	}

	// GL thread. Costs nothing while none is asked.
	private boolean askValue(@NonNull PlanRuntime build, long now) {
		var ask = valueAsk;
		return build.askValue(ask, ask != null ? askedPixel() : MIDDLE,
				lastVertex, now);
	}

	// GL thread.
	private void tellValue(@NonNull PlanRuntime build) {
		var facts = build.valueFacts();
		var listener = valueListener;
		if (facts != null && listener != null) {
			listener.onValue(facts);
		}
	}

	private void releaseStanding() {
		if (standing != null) {
			standing.release();
			standing = null;
		}
	}

	// Taken or not to be taken: nobody gets it anymore, also not who holds
	// it in a Drawn.
	private void undoRestart(@NonNull PlanRuntime build, long now) {
		if (undoAsked.getAndSet(false) && build.keep() != null &&
				build.keep().back()) {
			startAnew(build, now);
		}
	}

	private void startAnew(@NonNull PlanRuntime build, long now) {
		drop();
		// Taken before, it is of what ran then.
		took = false;
		captured = null;
		build.restart();
		inputs.restart(now);
		sound.restart();
		thumbnails.onFramesLost();
	}

	private void drop() {
		if (kept != null) {
			kept.spend();
			kept = null;
		}
	}

	// Gives the kept state back to the build that draws, when it is of its
	// world and has drawn nothing yet. One of another world drops it; one of
	// another size leaves it for a second, as a size may come in two steps.
	private boolean goOn(@NonNull ShaderState state,
			@NonNull PlanRuntime build,
			@NonNull ShaderSwap.Revision<Offer> revision,
			@NonNull ActiveBuiltins builtins, long now) {
		if (!build.needsFrame()) {
			// A second of the picture that started anew: no size that
			// came in two steps.
			if (!waits && !cameBack && inputs.lastTime() > 1) {
				drop();
			}
			return false;
		}
		if (state.world != revision.shader().world()) {
			drop();
			return false;
		}
		var pasts = state.pasts();
		if (pasts == null || build.refuses(pasts, paused) != null ||
				!resume(state, build, revision, builtins, now)) {
			return false;
		}
		if (!waits) {
			drop();
		}
		return true;
	}

	// Answers a start whose plan another replaced, or that will not draw.
	private void refuseStart() {
		var start = this.start.get();
		if (start == null) {
			return;
		}
		var last = shaders.latest();
		if (last == null || last.world() != start.world) {
			answer(start, StateRefused.overtaken());
		} else if (!shaders.canDraw(shaders.requested()) ||
				!renderPipeline.hasSurfaceProgram()) {
			answer(start, StateRefused.noShader());
		}
	}

	// Once: not when another took its place, which told it.
	private void answer(@NonNull Start start, @Nullable StateRefused refused) {
		if (this.start.compareAndSet(start, null)) {
			start.started.onStarted(refused);
		}
	}

	// Whether the build that draws now goes on from the state of start.
	private boolean startFrom(@NonNull Start start,
			@NonNull PlanRuntime build,
			@NonNull ShaderSwap.Revision<Offer> revision,
			@NonNull ActiveBuiltins builtins, long now) {
		if (revision.shader() != shaders.latest()) {
			// The one set last is still being built.
			return false;
		}
		// A saved state is never stretched: false also under a pause.
		var refused = build.refuses(
				Objects.requireNonNull(start.state.pasts()), false);
		if (refused != null) {
			if (start.until == 0 && build.needsFrame()) {
				start.until = now + SIZE_NS;
			}
			if (refused.bySize && now < start.until) {
				requestRender();
			} else {
				answer(start, refused);
			}
			return false;
		}
		drop();
		// Opened after a Restart that still waits, it is what is wanted.
		restartAsked.set(false);
		// The state holds no camera picture: paused after a turn, the passes
		// that read it keep what they show.
		var state = paused && sources.cameraUnseen()
				? start.state.with(build.cameraPictures(), ofCamera())
				: start.state;
		build.restart();
		thumbnails.onFramesLost();
		boolean goesOn = resume(state, build, revision, builtins, now);
		if (goesOn && start.keep != null) {
			// It holds a picture somebody wanted.
			start.keep.touched();
		}
		answer(start, goesOn ? null : StateRefused.startedAnew());
		return goesOn;
	}

	// Puts a state that fits into the build; it starts anew when the
	// device cannot.
	private boolean resume(@NonNull ShaderState state,
			@NonNull PlanRuntime build,
			@NonNull ShaderSwap.Revision<Offer> revision,
			@NonNull ActiveBuiltins builtins, long now) {
		inputs.goOn(state.clock, revision.shader().origin(), now);
		// The state may remember fingers: the files that ask begin again.
		skipLists();
		var frame = inputs.capture(Playback.Draw.AGAIN, now, fTimeMax);
		frame.soundSample = state.sample;
		frame.canSave = canSave();
		sources.update(now);
		if (!build.resume(renderPipeline, builtins, frame, state, paused)) {
			drop();
			inputs.restart(now);
			return false;
		}
		sound.goOnAt(state.sample);
		waits = paused && sources.cameraUnseen();
		putBack = waits && state.ofCamera;
		return true;
	}

	// What fingers and sensors did until now is told to nobody; also for a
	// host that asked for no frames for a while, as a page out of sight.
	void skipLists() {
		inputs.skipPlaces();
		sources.skipLists();
	}

	// Whether what a camera's shader shows came from a camera.
	private boolean ofCamera() {
		return putBack || cameraGave || sources.cameraSeen();
	}

	// After the host's view paused; the GL thread is not running. What
	// draws stands at its frame and holds no sensor, camera or sound until
	// the next one. The state taken before is for when the context goes
	// meanwhile, which onContextCreated() or onDetached() tells.
	public void onHidden() {
		keepTaken();
		hidden = true;
		sound.setHidden(true);
		sources.hide();
		inputs.setPaused(true, host.nanoTime());
		wasPaused = true;
		asking = false;
		inputs.release();
	}

	// GL thread, before the first frame after onHidden(). The host may have
	// dropped what it was told last, so it is told again.
	private void comeBack() {
		boolean stands = this.stands;
		boolean paused = this.paused;
		inputs.setPaused(paused, host.nanoTime());
		wasStands = stands;
		wasSourcesPaused = paused;
		sources.comeBack(stands, paused);
		inputs.skipPlaces();
		sound.rest(stands, paused);
		sound.setHidden(false);
		settled = 0;
		var last = reported;
		var build = shaders.current();
		boolean tuned = tunedHidden;
		tunedHidden = false;
		if (build == null) {
			// One that failed; else the build on its way tells.
			if (last != null && glesVersion > 0 && shaders.settled(0) != 0 &&
					!shaders.isSuperseded(last.revision())) {
				submitErrors(last.diagnostics());
			}
			return;
		}
		// GLSurfaceView hears that the context is lost only after a frame:
		// the kept state is dropped with the next one, which comes also
		// where the picture rests.
		requestRender();
		// The time away is no frame's.
		timer.pause();
		if (tuned) {
			applyTuning();
		}
		var listener = this.listener;
		if (listener != null) {
			listener.onPasses(passes);
		}
		tellOrientation(build.orientation());
		tellSound();
		if (sources.takeWarned()) {
			report(shaders.currentRevision(), diagnostics());
		}
		// Unless that was told now, or another shader is on its way.
		if (last != null && last == reported &&
				!shaders.isSuperseded(last.revision())) {
			submitErrors(last.diagnostics(), shaders.showsEarlier());
		}
	}

	// After the host's view was detached and the context released; the GL
	// thread is not running. A plan still being prepared is dropped once
	// set; thumbnails get null until onAttached().
	public void onDetached() {
		keepTaken();
		sound.lost();
		discardContextResources();
		overtake(null);
		shaders.cancel();
		answerThumbnails(thumbnails.close(), null);
	}

	// A shader with nothing to keep drops what an earlier one left.
	private void keepTaken() {
		if (took) {
			kept = captured;
			took = false;
			captured = null;
		}
	}

	public void onAttached() {
		thumbnails.open();
	}

	public void pointer(@NonNull Touch touch) {
		var keep = this.keeping;
		if (keep != null) {
			keep.touched();
		}
		if (touch.count() > 0) {
			lastTouch = new float[]{touch.pointers()[0], touch.pointers()[1]};
			if (valueAsk != null) {
				requestRender();
			}
		}
		// A picture that stands does not see a touch, so it asks nothing.
		boolean waits = inputs.post(touch, asking && !paused ? tapSlop : 0,
				framed);
		// Also a wallpaper that stands draws none, unless it rests.
		if (paused || hidden || stands && !rests() ||
				!asking && !reads.contains(Change.TOUCH)) {
			// No frame comes for it: what another shader, or this one
			// played again, draws later has no tap of long ago.
			inputs.release();
		}
		if (paused || hidden || stands && !rests()) {
			inputs.skipPlaces();
		}
		changed(Change.TOUCH);
		if (waits) {
			// Also where nothing else would draw the frame.
			requestRender();
		}
	}

	// Any thread, for a host that can save and open the state of what
	// runs: canSave is 1 for a shader with a past, and a tap asks its
	// se ask pass. slop: how far the finger of a tap may move, in pixels.
	public void setTapSlop(float slop) {
		tapSlop = slop;
		requestRender();
	}

	private boolean canSave() {
		return tapSlop > 0 && passes.remembers();
	}

	// GL thread, after the frame that has the finger of a tap where it
	// left: reads what se ask says of that place, once.
	private void answerTap(@NonNull PlanRuntime build, int revision,
			@NonNull FrameInputs frame) {
		// The frame without it.
		requestRender();
		var listener = this.listener;
		if (frame.tap != revision || !canSave() || listener == null) {
			return;
		}
		int pixel = build.readAsk();
		boolean save = (pixel & 0xff) > 127;
		if (save || (pixel >> 8 & 0xff) > 127) {
			listener.onAsk(save);
		}
	}

	public void offset(float x, float y) {
		inputs.postOffset(x, y);
		changed(Change.OFFSET);
	}

	private boolean rests() {
		return Change.rests(reads, speed);
	}

	// Any thread. Paused, the next frame played has the new value.
	private void changed(@NonNull Change change) {
		stirred = true;
		var pacer = this.pacer;
		if (pacer != null && !paused && rests() && reads.contains(change)) {
			forTimes = false;
			pacer.onFrameDue(host.nanoTime());
		}
	}

	// Any thread.
	public void requestThumbnail(@NonNull ThumbnailCallback callback) {
		requestThumbnail(null, callback);
	}

	// Any thread. Of the pass of file as it drew last, for what the
	// running pass is not; null when there is none to show.
	public void requestThumbnail(@Nullable ProjectPath file,
			@NonNull ThumbnailCallback callback) {
		if (!thumbnails.add(shaders.requested(),
				new Thumbnail(file, callback))) {
			callback.onThumbnail(null);
			return;
		}
		var requester = renderRequester;
		if (requester != null) {
			requester.run();
		}
	}

	// A picture that goes on from the one before, such as a simulation's,
	// is often empty at first: while it runs, its thumbnail waits for this
	// many frames, or until the picture is left.
	private static final int PICTURE_FRAMES = 60;

	private void answerDueThumbnails() {
		var build = shaders.current();
		if (build == null || paused || rests() || !build.hasPast() ||
				inputs.lastFrame() >= PICTURE_FRAMES) {
			encodeThumbnails(host.thumbnailEncoder());
		}
	}

	// GL thread; the driver calls it before the GL thread pauses, and gets
	// the frame as it is then. No picture runs on that could stutter, so
	// it is encoded right here, before the screen goes on.
	public void answerThumbnails() {
		if (hidden) {
			answerThumbnails(thumbnails.take(), null);
			return;
		}
		encodeThumbnails(Runnable::run);
		if (endLost()) {
			requestRender();
		}
	}

	// GL thread. Reads what is asked for and leaves the rest to encoder.
	private void encodeThumbnails(@NonNull Executor encoder) {
		var requests = thumbnails.take();
		if (requests.isEmpty()) {
			return;
		}
		var build = shaders.current();
		if (build != null) {
			build.keepPicture();
		}
		var running = new ArrayList<Thumbnail>();
		for (var request : requests) {
			if (request.file() == null) {
				running.add(request);
				continue;
			}
			var pass = build != null ? build.lastOf(request.file()) : null;
			encode(encoder, pass != null
					? renderPipeline.readThumbnail(pass)
					: null, List.of(request));
		}
		if (!running.isEmpty()) {
			encode(encoder, renderPipeline.readThumbnail(null), running);
		}
	}

	private void encode(@NonNull Executor encoder, @Nullable int[] pixels,
			@NonNull List<Thumbnail> requests) {
		if (pixels == null) {
			answerThumbnails(requests, null);
			return;
		}
		encoder.execute(() -> answerThumbnails(requests,
				renderPipeline.encodeThumbnail(pixels)));
	}

	private static void answerThumbnails(
			@NonNull List<Thumbnail> requests, @Nullable byte[] png) {
		for (var request : requests) {
			request.callback().onThumbnail(png);
		}
	}

	// Swapping, after drawFrame() returned, only queues the first frame,
	// so wait until the GPU has run it. This blocks once.
	private void settle() {
		int request = shaders.settled(framed);
		if (request == 0 || request == settled) {
			return;
		}
		settled = request;
		boolean drew = request == framed;
		if (drew) {
			device.finish();
		} else if (shaders.current() == null && shaders.next() == null) {
			tellSound();
		}
		var listener = this.listener;
		if (listener != null) {
			listener.onSettled(request, drew);
		}
	}

	@NonNull
	private Playback.Swap swapInNewestShader() {
		buildNewest();
		// A next build that a newer request superseded is gone.
		var next = shaders.next();
		if (next == null) {
			return Playback.Swap.NONE;
		}
		var errors = new ArrayList<ProjectDiagnostic>();
		next.upload(errors);
		var drawing = shaders.current();
		var before = shaders.currentRevision();
		boolean continues = drawing != null && shaders.nextRevision()
				.shader().world() == before.shader().world() &&
				next.quality() == drawing.quality() &&
				next.stateTurn() == drawing.stateTurn();
		// Its targets come before the current build goes, so a build
		// that cannot draw leaves the current one drawing.
		var targetErrors = new ArrayList<ProjectDiagnostic>();
		boolean made = !next.hasFailed() && next.isComplete();
		boolean ready = made && shaders.makeNextTargets(new ShaderSwap.Targets<>() {
					@NonNull
					@Override
					public ShaderSwap.Allocation make(@NonNull PlanRuntime build) {
						targetErrors.clear();
						return build.createTargets(
								EngineInputs.renderSize(inputs.getSurfaceWidth(),
										build.quality()),
								EngineInputs.renderSize(inputs.getSurfaceHeight(),
										build.quality()),
								continues ? drawing : null, drawing,
								targetErrors);
					}

					@Override
					public boolean release(@NonNull PlanRuntime build) {
						lookNow(build, null, build.keep() == next.keep());
						return build.releaseTargets();
					}
				});
		errors.addAll(targetErrors);
		if (drawing != null && (ready ? !drawing.handsOnKept(next)
				: (next.hasFailed() || next.isComplete()) &&
						!shaders.nextIsSamePicture())) {
			lookNow(drawing, null, drawing.keep() == next.keep());
		}
		if (!ready) {
			if (next.hasFailed() || next.isComplete()) {
				var drawn = shaders.current();
				report(shaders.nextFailed(), errors);
				if (drawn != null && shaders.current() == null) {
					// A failed build of another picture ended it.
					endPicture();
				}
			}
			endCurrentWithoutTargets();
			return Playback.Swap.NONE;
		}
		boolean samePicture = shaders.nextIsSamePicture();
		// Its targets go with it: what it showed stays for the next one.
		if (paused && drawing != null && !drawing.needsFrame()) {
			releaseStanding();
			standing = drawing.keepOutput();
		}
		// Unless a newer request superseded it while it uploaded.
		if (shaders.swapIfComplete() == null) {
			endCurrentWithoutTargets();
			return Playback.Swap.NONE;
		}
		thumbnails.onFramesLost();
		timer.restart();
		var shown = Objects.requireNonNull(shaders.currentRevision());
		next.begin();
		var heard = shown.shader().shader().heard();
		if (heard != null) {
			heard.onLive();
		}
		long now = host.nanoTime();
		if (!continues) {
			inputs.showRuntime(
					shown.shader().origin(),
					shown.shader().runtimeNanos());
			inputs.restart(next.quality(), now);
		}
		sources.setRenderSize(inputs.getRenderWidth(), inputs.getRenderHeight());
		fTimeMax = next.fTimeMax();
		cameraGave |= sources.cameraSeen();
		runSources(next);
		showPasses(next.running());
		tellOrientation(next.orientation());
		next.setOwnSound(sound);
		sound.setRead(next.readsOwnSound());
		sound.show(shown.shader().shader(), samePicture, next.copies());
		tellSound();
		built = errors;
		if (!host.hasPlayback()) {
			var all = new ArrayList<>(built);
			all.addAll(next.withoutPlayback());
			built = all;
		}
		sources.takeWarned();
		rate.start();
		report(shown, diagnostics());
		var listener = this.listener;
		if (listener != null && shaders.showsEarlier()) {
			listener.onLastPicture(true);
		}
		return continues
				? before.shader().shader().goOnTo(shown.shader().shader())
				: Playback.Swap.NEW;
	}

	// After a resize. False when no target changed its size, so they keep
	// what they hold.
	private boolean createCurrentTargets(boolean goesOn) {
		var build = shaders.current();
		if (build == null) {
			return true;
		}
		var errors = new ArrayList<ProjectDiagnostic>();
		int width = inputs.getRenderWidth();
		int height = inputs.getRenderHeight();
		var allocation = goesOn
				? build.resizeTargets(width, height, renderPipeline, errors)
				: build.createTargets(width, height, errors);
		if (allocation == ShaderSwap.Allocation.KEPT) {
			return false;
		} else if (allocation != ShaderSwap.Allocation.MADE) {
			report(shaders.currentRevision(), errors);
			endCurrentWithoutTargets();
		}
		return true;
	}

	// A current build without targets can no longer draw: it goes with its
	// sources, and its thumbnail requests are answered with null.
	private void endCurrentWithoutTargets() {
		var build = shaders.current();
		if (build != null && !build.hasTargets()) {
			shaders.currentFailed();
			endPicture();
		}
	}

	// The newest waits while programs are made, for a frame that comes
	// once they are; what it replaces stops by itself.
	private void buildNewest() {
		if (making != null && making.link().next()) {
			requestRender();
		}
		while (making == null || making.link().isDone()) {
			if (making != null) {
				var made = making;
				making = null;
				built(made.revision(), made.link());
			}
			var revision = shaders.take();
			if (revision == null) {
				return;
			}
			build(revision);
		}
	}

	private void build(@NonNull ShaderSwap.Revision<Offer> revision) {
		var plan = revision.shader().shader().preparation().plan();
		if (plan != null) {
			formats = device.tried(formats, PlanSupport.formats(plan));
			drawn = formats.drawn();
		}
		var link = new PlanLink(device, revision.shader().shader(),
				shaders.current(), formats,
				() -> shaders.isSuperseded(revision));
		making = new Making(revision, link);
		if (link.compiles()) {
			builder.build(link, glesVersion, this::requestRender);
		} else {
			// Not behind a build of another engine.
			link.run(false);
		}
	}

	private void built(@NonNull ShaderSwap.Revision<Offer> revision,
			@NonNull PlanLink link) {
		var errors = new ArrayList<ProjectDiagnostic>();
		var build = link.end(errors);
		if (build == null) {
			if (shaders.isSuperseded(revision)) {
				// Like one replaced while its images load: nobody hears.
				return;
			}
			var drawing = shaders.currentRevision();
			if (drawing != null && !drawing.shader().picture().equals(
					revision.shader().picture())) {
				// It may go.
				lookNow(shaders.current(), null, false);
			}
			if (shaders.failed(revision)) {
				endPicture();
			}
			report(revision, errors);
			return;
		}
		build.forgetSources();
		if (revision.shader().picture() instanceof Keep.Holder holder) {
			build.setKeep(holder.keep(), shaders.current());
		}
		if (build.keep() != null) {
			build.keep().setOnProblem(this::requestRender);
			asked.add(build.keep());
		}
		shaders.built(revision, build);
		build.loadTextures(renderRequester);
	}

	// Only the outcome of the newest revision reported so far. A build
	// someone hears tells them instead, who decide.
	private void report(
			@Nullable ShaderSwap.Revision<Offer> revision,
			@NonNull List<ProjectDiagnostic> errors) {
		var heard = revision != null
				? revision.shader().shader().heard()
				: null;
		if (heard != null && !Objects.equals(revision,
				shaders.currentRevision())) {
			heard.onRefused(errors);
			return;
		}
		if (revision != null && shaders.report(revision)) {
			var located = ProjectDiagnostic.distinct(
					revision.shader().reporting().locate(errors));
			reported = new Reported(revision, located);
			submitErrors(located, shaders.showsEarlier(revision));
		}
	}

	// Any thread, so a host tells a late report of an older plan apart.
	public boolean reported(@Nullable Object owner,
			@NonNull ProjectDiagnostic diagnostic) {
		var last = reported;
		return last != null && last.revision().shader().origin() == owner &&
				last.diagnostics().contains(diagnostic);
	}

	private float limitAt(long now) {
		var limit = this.limit;
		if (limit != limitShown) {
			limitShown = limit;
			limitFrom = limitCeiling;
			limitSince = now;
		}
		float t = limit.fade()
				? Math.min(1f, (now - limitSince) /
						(float) PictureLimit.FADE_NANOS)
				: 1f;
		limitCeiling = limitFrom + (limit.ceiling() - limitFrom) * t;
		if (t < 1f && (paused || rests())) {
			requestRender();
		}
		return PictureLimit.strength(limitCeiling);
	}

	private void submitErrors(@NonNull List<ProjectDiagnostic> errors) {
		submitErrors(errors, false);
	}

	private void submitErrors(@NonNull List<ProjectDiagnostic> errors,
			boolean lastPicture) {
		var listener = this.listener;
		if (listener != null) {
			listener.onLastPicture(lastPicture);
			listener.onDiagnostics(errors);
		}
	}

	// Of the current build, its sources and its sound.
	@NonNull
	private List<ProjectDiagnostic> diagnostics() {
		var diagnostics = sources.withWarnings(built);
		diagnostics.addAll(sound.problems());
		var build = shaders.current();
		keepTold = build != null ? build.keepProblem() : null;
		if (keepTold != null) {
			diagnostics.add(keepTold);
		}
		return diagnostics;
	}

	private void clearConfiguration() {
		sound.end();
		inputs.pause();
		fTimeMax = DEFAULT_FTIME_MAX;
		runSources(null);
	}

	// GL thread. Nothing draws any more.
	private void endPicture() {
		timer.restart();
		clearConfiguration();
		showPasses(RunningPasses.NONE);
		tellOrientation(null);
		tellSound();
	}

	// GL thread.
	private void tellSound() {
		var listener = this.listener;
		var runs = sound.runs();
		if (listener != null && runs != null) {
			listener.onSound(runs);
		}
	}

	// GL thread.
	private void tellOrientation(
			@Nullable HostDirective.Orientation orientation) {
		var listener = this.listener;
		if (listener != null) {
			listener.onOrientation(orientation);
		}
	}

	// GL thread. fresh: the watcher has not seen this frame, such as one
	// drawn while paused. Returns when a watcher that has not seen it yet
	// may be shown it, or NEVER.
	private long watch(@NonNull PlanRuntime build, long now,
			boolean fresh) {
		var watcher = watching.get();
		if (watcher == null) {
			stopWatching();
			told = null;
			return Change.NEVER;
		}
		// Before the pictures' pace: a vertex chosen is told at once.
		int asked = chosenVertex.get();
		var pick = pickAsked.getAndSet(null);
		var vertices = build.vertexFacts(now, asked, pick,
				paused || rests(), fresh || watcher != told);
		if (pick != null && vertices != null) {
			var chosen = vertices.chosen();
			// Unless another was asked for meanwhile.
			chosenVertex.compareAndSet(asked,
					chosen != null ? chosen.number() : -1);
			if (chosen != null) {
				lastVertex = chosen.number();
			}
		}
		if (vertices != null && !watching.vertices(watcher, vertices, paused)) {
			return Change.NEVER;
		}
		if (!fresh && watcher == told &&
				now - lastPictures < PICTURE_INTERVAL_NS) {
			return lastPictures + PICTURE_INTERVAL_NS;
		}
		boolean first = watcher != told;
		told = watcher;
		lastPictures = now;
		if (inspector == null) {
			inspector = new PassInspector(device);
		}
		build.lastFrames(inspector.sources());
		var pictures = inspector.pictures(fit, shownLocation);
		// Not to one that stopped watching meanwhile, nor after.
		if (!watching.frame(watcher, inputs.lastFrame()) ||
				!watching.pictures(watcher, pictures)) {
			return Change.NEVER;
		}
		// Where no frame may follow, the facts are of this one.
		if (fresh || first || rests() ||
				now - lastFacts >= FACT_INTERVAL_NS) {
			lastFacts = now;
			watching.facts(watcher, inspector.facts(build.running(), now,
					formats.glesVersion() >= 3, shown, shownLocation));
		}
		if (!fresh && !first && now - lastTimes < FACT_INTERVAL_NS) {
			return timer.isAvailable()
					? lastTimes + FACT_INTERVAL_NS : Change.NEVER;
		}
		lastTimes = now;
		watching.times(watcher, build.times(timer));
		return Change.NEVER;
	}

	private void stopWatching() {
		if (inspector != null) {
			inspector.release();
			inspector = null;
		}
		timer.stop();
	}

	private boolean takeStep() {
		for (int n; (n = steps.get()) > 0; ) {
			if (steps.compareAndSet(n, n - 1)) {
				return true;
			}
		}
		return false;
	}

	private void requestRender() {
		var requester = renderRequester;
		if (requester != null) {
			requester.run();
		}
	}

	// GL thread.
	private void showPasses(@NonNull RunningPasses running) {
		if (passes.equals(running)) {
			return;
		}
		passes = running;
		var listener = this.listener;
		if (listener != null) {
			listener.onPasses(running);
		}
	}

	// The sources the current shader reads, or none. A lost context and a
	// detached view end the shader.
	private void runSources(@Nullable PlanRuntime build) {
		if (build == null) {
			activeBuiltins = null;
			sources.stop();
			sources.setCameraBinding(null);
			pace(NOTHING_DRAWS, 0);
			return;
		}
		sources.setCameraBinding(build.getCameraBinding());
		// Before they start: what rests opens nothing new.
		sources.rest(stands, paused);
		activeBuiltins = new ActiveBuiltins(device, build, sources);
		wasStands = stands;
		wasSourcesPaused = paused;
		sources.rest(stands, paused);
		sound.rest(stands, paused);
		var changes = build.changes();
		if (sources.moves()) {
			changes = EnumSet.copyOf(changes);
			changes.add(Change.ALWAYS);
		}
		pace(changes, build.running().fps());
	}

	// How far a sound that is not heard goes in this frame: as far as
	// the picture's time.
	static float soundSeconds(@NonNull FrameInputs frame) {
		return frame.frame > 0 ? frame.timeDelta * frame.speed : 0;
	}

	private void pace(@NonNull Set<Change> reads, int fps) {
		this.reads = reads;
		pacedFps = fps;
		inputs.setRests(rests());
		var pacer = this.pacer;
		if (pacer != null) {
			pacer.onPace(fps, rests());
		}
	}

	// After the GL thread ended, on the host's thread: passes() is empty
	// without a call, as the listener is called on the GL thread only.
	private void discardContextResources() {
		clearConfiguration();
		passes = RunningPasses.NONE;
		if (making != null) {
			making.link().drop();
			making = null;
		}
		asking = false;
		inputs.release();
		shaders.contextLost();
		took = false;
		captured = null;
		framed = 0;
		settled = 0;
		renderPipeline.discardContextResources();
		if (standing != null) {
			standing.discard();
			standing = null;
		}
		thumbnails.onFramesLost();
		if (inspector != null) {
			inspector.discard();
			inspector = null;
		}
		timer.discard();
		look.discard();
		told = null;
	}

	private void tellRate(int fps) {
		var listener = this.listener;
		if (listener == null) {
			return;
		}
		if (fps == FrameRateReport.ON_CHANGE) {
			listener.onDrawnOnChange();
		} else if (fps != FrameRateReport.NOTHING) {
			listener.onFramesPerSecond(fps);
		}
	}
}
