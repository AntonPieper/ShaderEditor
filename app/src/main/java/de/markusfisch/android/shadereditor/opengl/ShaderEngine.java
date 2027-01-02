package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.hardware.AbstractListener;
import de.markusfisch.android.shadereditor.hardware.InputLog;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.Said;

// The only class a host talks to. Hosts set the plan and post input
// from any thread; the GL thread calls the context, surface and frame
// methods.
public final class ShaderEngine {
	/** What withheldSound() says could be heard. */
	public static final int HEARS_MICROPHONE = 1;
	public static final int HEARS_PLAYBACK = 2;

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

		// Called on the GL thread for every build that starts to draw: the
		// uniforms it reads that tryOut() can stand in for, by their names.
		default void onTriable(@NonNull Set<String> names) {
		}

		// Called on the GL thread once a Restart was made: whether what the
		// shader kept (keep=yes) is an earlier picture, and undoRestart() brings
		// it back.
		default void onRestarted(boolean undoable) {
		}

		// On the GL thread: a Restart was not made, as what was painted
		// could not be read and would be lost.
		default void onRestartHeld() {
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
		// every row of passes(), in their order, and what they take.
		default void onFacts(@NonNull List<PassFacts> facts,
				@NonNull PassMemory memory) {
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
			// Whose runtime it is: of what it goes on from.
			@NonNull Object clock,
			long runtimeNanos,
			@NonNull Reporting reporting,
			@NonNull Object picture,
			@NonNull Object world) {
		Offer(@NonNull PlanShader shader, @NonNull Object origin,
				long runtimeNanos, @NonNull Reporting reporting,
				@NonNull Object picture, @NonNull Object world) {
			this(shader, origin, origin, runtimeNanos, reporting, picture,
					world);
		}

		// To be kept: who heard of its build does not.
		@NonNull
		Offer unheard() {
			return new Offer(shader.unheard(), origin, clock, 0, reporting,
					picture, world);
		}
	}

	/**
	 * What drew last of a picture, for when it runs again: the sources and
	 * files it was built from, nothing of the context.
	 */
	public static final class Drawn {
		private final Offer offer;

		private Drawn(@NonNull Offer offer) {
			this.offer = offer;
		}

		// About what it holds: the files, and the lines of the shaders at
		// two bytes a character, each a string with its place.
		public long bytes() {
			var drew = offer.shader().preparation();
			long bytes = lineBytes(drew);
			for (var file : new HashSet<>(drew.files().values())) {
				bytes += file.bytes().length *
						(FileKind.picture(file.bytes()) == null ? 3L : 1L);
			}
			return bytes;
		}

		private static long lineBytes(@NonNull Preparation preparation) {
			var plan = preparation.plan();
			if (plan == null) {
				return 0;
			}
			long bytes = lineBytes(plan);
			if (plan.sound() != null && plan.sound().plan() != null) {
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

		// Called on the GL thread after every two seconds of a picture that
		// moved and was held to limit, 0 for none; of: its requested().
		default void onSteady(float perSecond, int limit, int of) {
		}
	}

	private record Reported(@NonNull ShaderSwap.Revision<Offer> revision,
			@NonNull List<ProjectDiagnostic> diagnostics) {
	}

	/** Gets every frame that is drawn on the screen. GL thread. */
	public interface FrameTaker {
		/**
		 * Before the frame drawn at nanos is swapped to the screen, when
		 * the loudspeaker was at soundPlace. False where it was left out: if
		 * the picture stands from now on, it comes again until it is taken.
		 */
		boolean frame(long nanos, long soundPlace);

		/** The context went, and with it what this made there; the last. */
		void lost();
	}

	// The ceiling of PictureLimit, of 1, and whether the picture eases there.
	private record Limit(float ceiling, boolean fade) {
	}

	// Diagnostics in the project files, with the fix for project files.
	public static final Reporting AS_PREPARED = new Reporting() {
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
	// What a wallpaper that stands to save power may take to come to rest
	// after something changed it, before it counts as one that moves: of
	// time, as screens draw 30 to 120 frames a second.
	static final long SETTLE_NS = 30000000000L;
	private static final long PICTURE_INTERVAL_NS = 250000000L;
	private static final long FACT_INTERVAL_NS = 1000000000L;

	// What another screen set, equal to what the one before it did: owner
	// stands for origin, whose build goes on.
	private record Stands(@NonNull Object owner, @NonNull Object origin) {
	}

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
	@Nullable
	private LivePicture.Again again;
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
	// Whether the pictures that go on from the one before stand (Rest).
	private volatile boolean still = true;
	// GL thread, for a host that draws only when asked (stands): the time of
	// the first frame since something changed after which the picture did
	// not rest, 0 for none, and whether it was found to move by itself.
	// That time stands while the view is hidden: away is how long it was.
	private volatile long unsettled;
	private long hiddenAt;
	private long away;
	private volatile boolean moves;
	// What the host was told last.
	private boolean toldRests;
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
	private volatile boolean saves;
	private volatile boolean goesOnOverResize;
	// GL thread: what the sources that rest were told of stands and paused.
	private boolean wasStands;
	private boolean wasSourcesPaused;
	private volatile int glesVersion;
	@Nullable
	private FrameTaker frameTaker;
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
	// Null but for a wallpaper.
	@Nullable
	private volatile FrameCount count;
	// GL thread: reads what the shader keeps (keep=yes), when it began to
	// last, and whether anything came since that may have changed it, so a
	// picture that rests is not drawn for looking alone.
	private final KeepLook look;
	// Of the builds made since one drew.
	private final Set<Keep> asked = new HashSet<>();
	// A Keep outlives the screen: it hears of this engine until it is
	// detached. redraw is one object, so that it can be taken back.
	private final Set<Keep> heard =
			Collections.newSetFromMap(new WeakHashMap<>());
	private final Runnable redraw = this::requestRender;
	private long looked;
	// When a look that writes began last (Keep.writePause()).
	private long wrote = Long.MIN_VALUE;
	// GL thread. While the way back is looked at (preview()): of which build,
	// what ran, null while that is what shows, and who hears that the engine
	// ended it.
	@Nullable
	private Preview preview;

	private record Preview(@NonNull PlanRuntime build,
			@Nullable ShaderState ran, @NonNull Runnable ended) {
	}
	// GL thread. What was told of it last.
	@Nullable
	private ProjectDiagnostic keepTold;
	private volatile boolean stirred;
	// Whether nothing of a picture that rests asks for the next frame, only
	// who watches its passes.
	private volatile boolean forTimes;
	private long lastTimes;
	private final AtomicInteger steps = new AtomicInteger();
	// How often a frame was asked for as something changed, and when first
	// since the last one. GL thread: how often before that, and until when a
	// picture that rests is the same, drawn again only for its sound.
	private final AtomicInteger asks = new AtomicInteger();
	private volatile int asksSeen;
	private volatile long askedAt;
	private long sameUntil = Long.MIN_VALUE;
	private final AtomicBoolean restartAsked = new AtomicBoolean();
	private volatile boolean restartsAgain;
	private volatile boolean restartsAnyway;
	// GL thread: of what the last held Restart was said, its state by turn.
	@Nullable
	private Keep heldOf;
	private int heldTurn;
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
	// Whether it was drawn by another picture than the current one.
	private boolean standingOfAnother;
	// GL thread. Whether what draws may be made of what the microphone or
	// other apps say: a build of this picture read them, by what GL says is
	// used, and its passes, its sound or its state may still have some of
	// it; or it keeps, and nobody knows what was read when that was
	// written. Until another picture draws, also over a turn or a build
	// that failed.
	boolean room;
	// Which of them, as far as it is known; 0 once room is false.
	private volatile int roomHeard;
	@Nullable
	private Object roomOf;
	// GL thread. The camera was waited for, so a frame is to be drawn.
	private boolean awaited;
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
	// From stepUnseen() until onHidden().
	private volatile boolean unseen;
	// Whether what draws reads screenLocked.
	private volatile boolean readsLock;
	// GL thread. Since when what draws is in sight and not counted by Keep.
	private long seenSince;
	// GL thread. The first frame after onHidden() is the last one drawn.
	private boolean cameBack;
	// GL thread. A tuned value changed since onHidden().
	private boolean tunedHidden;
	// The request drawn last in this context, and the one told settled.
	private volatile int framed;
	private int settled;
	// The request made ready last in this context, and what was wrong with its
	// images, which is said once it replaces what draws.
	private volatile int warmed;
	private final List<ProjectDiagnostic> warmErrors = new ArrayList<>();
	@NonNull
	private volatile Limit limit = new Limit(1f, false);
	// The limit the frames drawn last ease to, the ceiling they eased
	// from, the one they are at, and since when.
	@Nullable
	private Limit limitShown;
	private float limitFrom;
	private float limitCeiling = 1f;
	private long limitSince;

	// From leaveScreen() until the next screen set what is to run.
	private volatile boolean goesOver;
	@Nullable
	private volatile Stands stood;
	// The host is to hear again what draws and what was reported.
	private final AtomicBoolean tellAsked = new AtomicBoolean();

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
		inputs.clockRate = host.clockRate();
		inputs.random = host::startRandom;
		renderPipeline = new ShaderRenderPipeline(device, host.thumbnailWidth());
		timer = new PassTimer(device);
		look = new KeepLook(device);
		sources = new UniformSources(host);
		sources.ears = inputs.ears;
		sources.setOnChange(this::changed);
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

	/** Any thread. What setAudible() was told, unless it was silenced since. */
	public boolean isAudible() {
		return sound.isAudible();
	}

	/** Any thread. The song that sounds, or would; null for none. */
	@Nullable
	public SongPlace song() {
		return sound.song();
	}

	/** Any thread. Let that song go on from there. */
	public void playSongFrom(double micros) {
		sound.playSongFrom(micros);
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

	// Any thread. The host allows fewer pictures to save power, which say
	// nothing of how the shader runs.
	public void setSaves(boolean saves) {
		this.saves = saves;
	}

	/** Before it draws: count the pictures from now on, for Ran. */
	public void startCounts() {
		count = new FrameCount();
	}

	/** Any thread. What was counted since this was asked last, or null. */
	@Nullable
	public long[] takeCounts() {
		var count = this.count;
		return count != null ? count.take(host.nanoTime()) : null;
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
	// the same picture. earlier, if not null, is what drew last of picture:
	// unless that draws now, earlier draws if this one fails. It starts
	// anew, but for the first plan of another screen: where the author
	// changed no file since, what the screen before set goes on, and with
	// the same files at the same quality nothing is built.
	public void setPlan(@NonNull Preparation preparation, float quality,
			@NonNull Object picture, @Nullable Drawn earlier) {
		var last = takeOver();
		boolean same = last != null && last.picture().equals(picture) &&
				Preparation.sameFiles(last.shader().preparation().author(),
						preparation.author());
		if (same && last.shader().isAs(preparation, quality)) {
			stand(preparation, last);
			return;
		}
		shaders.offer(new Offer(
				new PlanShader(preparation, quality, AS_PREPARED.textureFix()),
				preparation, 0, AS_PREPARED, picture,
				same ? last.world() : new Object()),
				earlier != null ? earlier.offer : null);
	}

	// Any thread, before request(): whether an equal owner at the same
	// quality is what the screen before set, which goes on then.
	public boolean goesOn(@NonNull Object owner, float quality) {
		var last = takeOver();
		if (last == null || !last.origin().equals(owner) ||
				last.shader().quality() != quality) {
			return false;
		}
		stand(owner, last);
		return true;
	}

	// What the screen before set last, once.
	@Nullable
	private Offer takeOver() {
		var last = goesOver ? shaders.newest() : null;
		goesOver = false;
		return last;
	}

	private void stand(@NonNull Object owner, @NonNull Offer last) {
		stood = new Stands(owner, last.origin());
		tellAsked.set(true);
		requestRender();
	}

	// Main thread, once the view that drew is gone and its context lasts for
	// the next one: holds nothing of the screen any more. No context is
	// current, so what is to be released waits for the next frame.
	public void leaveScreen() {
		onHidden();
		var camera = sources.get(CameraSource.KEY);
		if (camera != null) {
			camera.leaveScreen();
		}
		// What no frame answered would hold who asked.
		answerThumbnails(thumbnails.close(), null);
		thumbnails.open();
		shaders.cancel();
		// One that ended may be drawn at another size.
		goesOver = making != null || shaders.hasNext() ||
				shaders.current() != null;
		listener = null;
		renderRequester = null;
		pacer = null;
		watching.set(null);
		told = null;
		askValue(null, null);
		setFit(null);
		showPass(null);
		lookAtVertex(-1);
		setLookView(1f, 0f, 0f);
		limitPicture(255, false);
	}

	// GL thread, after a frame. Whether what was set last is still built or
	// waits for its images; a frame is asked for once it goes on.
	public boolean isMaking() {
		return making != null || shaders.hasNext();
	}

	// Main thread, right after leaveScreen() by the next screen: whether
	// what was set last drew, or will not.
	public boolean isSettled() {
		return goesOver && making == null && !shaders.hasNext();
	}

	// Any thread, also once the context is lost. What draws or drew last,
	// null when that is not of picture.
	@Nullable
	public Drawn drawn(@NonNull Object picture) {
		var offer = shaders.drew();
		if (offer == null || !offer.picture().equals(picture)) {
			return null;
		}
		return new Drawn(offer.unheard());
	}

	/**
	 * Any thread. Sets what draws, or drew last, on another engine, which
	 * starts it anew as it is now: its controls, its speed, what is tried.
	 * What it keeps is read and not written. Null where nothing drew.
	 */
	@Nullable
	public Consumer<ShaderEngine> again() {
		return again(null);
	}

	// From state on, if that is not null.
	@Nullable
	private Consumer<ShaderEngine> again(@Nullable ShaderState state) {
		var offer = shaders.drew();
		if (offer == null) {
			return null;
		}
		var keep = offer.picture() instanceof Keep.Holder holder
				? holder.keep().onlyRead() : null;
		Object picture = keep == null ? new Object()
				: (Keep.Holder) () -> keep;
		var same = new Offer(offer.shader().apart(), picture, 0,
				offer.reporting(), picture,
				state != null ? state.world : new Object());
		float speed = this.speed;
		var tried = sources.triedNext;
		return other -> {
			other.setSpeed(speed);
			other.tryOut(tried);
			if (state != null) {
				other.kept = state.again();
				other.sound.beginAt(state.sample);
			}
			other.shaders.offer(same, null);
		};
	}

	/**
	 * GL thread. Writes down what the shader is, then draws a frame, and from
	 * that on each and what comes in, for at most nanos, until stopPlaying().
	 * Null where it cannot be drawn again: nothing plays, it reads the camera,
	 * has world=, count= or where=, or its past cannot be copied.
	 */
	@Nullable
	public Played play(long nanos) {
		var build = shaders.current();
		if (paused || hidden || build == null || build.needsFrame() ||
				!build.canDrawAgain() ||
				sources.get(CameraSource.KEY) != null) {
			return null;
		}
		var played = new Played(host, nanos);
		build.beginPlay();
		try {
			var pasts = build.capturePasts(false);
			if (pasts == null) {
				return null;
			}
			played.shader = again(state(build, pasts));
		} catch (OutOfMemoryError e) {
			// There is no room for them.
			return null;
		}
		inputs.writeDown(played);
		sources.writeDown(played.log);
		writeDown(played.log);
		for (int i = 0; i < build.tunings.size(); ++i) {
			build.tunings.get(i).writeDown(played, build.tuned.get(i));
		}
		drawFrame();
		if (!played.again(1).isEmpty()) {
			return played;
		}
		stopPlaying();
		// The controls still know it.
		played.forget();
		return null;
	}

	// Of what was set last.
	@NonNull
	List<Tuning> tunings() {
		return shaders.latest().shader().tunings();
	}

	/** Any thread. Nothing is written down any more. */
	public void stopPlaying() {
		inputs.writeDown(null);
		writeDown(null);
	}

	private void writeDown(@Nullable InputLog log) {
		for (var ear : sources.ears) {
			ear.writeDown(log);
		}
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

	// GL thread, instead of keepState() where the context lasts for the next
	// screen: no state has to be read. What keep= marks is written all the
	// same, as the app may end before that screen draws.
	public void endScreen() {
		var build = shaders.current();
		if (!hidden) {
			lookNow(build, null, true);
			saveSeconds(build);
		}
	}

	// GL thread, before the context goes, as when the view pauses: takes
	// the state of a shader with a past, or of any while paused, for a build
	// in the next context.
	public void keepState() {
		dropPreview();
		var build = shaders.current();
		// Hidden, it was taken already.
		if (hidden || build == null) {
			return;
		} else if (build.needsFrame()) {
			lookNow(build, null, true);
			saveSeconds(build);
			return;
		}
		ShaderState state = null;
		try {
			state = state(paused);
		} catch (OutOfMemoryError e) {
			// It starts anew.
		}
		long seen = host.nanoTime() - seenSince;
		seenSince += seen;
		if (build.keep() == null || build.keep().isDue(seen)) {
			lookNow(build, state != null ? state.pasts() : null, true);
		}
		saveSeconds(build);
		captured = state;
		took = true;
	}

	// The app is left.
	private static void saveSeconds(@Nullable PlanRuntime build) {
		var keep = build != null ? build.keep() : null;
		if (keep != null && !keep.isReadOnly()) {
			keep.saveSeconds();
		}
	}

	// The state of what draws, paused or not; null for a shader without a
	// past or without a frame, or where this device cannot read one back.
	@Nullable
	ShaderState state(boolean paused) {
		var build = shaders.current();
		var revision = shaders.currentRevision();
		if (hidden || build == null || revision == null ||
				build.needsFrame()) {
			return null;
		}
		var pasts = build.capturePasts(paused);
		// Paused, also the clock of a picture that is drawn again.
		if (pasts == null || pasts.isEmpty() && !paused) {
			return null;
		}
		var state = state(build, pasts);
		state.ofCamera = ofCamera();
		state.drawnIn(build.keep(), build.stateTurn());
		return state;
	}

	@NonNull
	private ShaderState state(@NonNull PlanRuntime build,
			@NonNull List<ShaderState.Past> pasts) {
		var offer = shaders.currentRevision().shader();
		var state = new ShaderState(offer.world(),
				offer.shader().unheard(), pasts, build.copyClocks(),
				inputs.keep(), sound.position());
		state.window = build.keepWindow();
		return state;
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
		goesOver = false;
		var before = shaders.latest();
		boolean same = before != null && before.picture().equals(picture);
		shaders.offer(request(), new Offer(
				new PlanShader(preparation, quality, AS_PREPARED.textureFix(),
						tunings, heard),
				preparation, same ? before.clock() : preparation,
				same ? before.runtimeNanos() : 0, AS_PREPARED, picture,
				same ? before.world() : new Object()));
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

	// Any thread, while hidden and paused. As step(), for a frame out of
	// sight: no sensor starts for it. Ends with onHidden().
	public void stepUnseen() {
		unseen = true;
		step();
	}

	// Any thread.
	public boolean readsLock() {
		return readsLock;
	}

	// Any thread. The picture and the sound read tried in place of what is
	// so, until this is NONE.
	public void tryOut(@NonNull Tried tried) {
		if (!sources.tryOut(tried)) {
			return;
		}
		sound.tryOut(tried);
		changed(Change.TOLD);
		// A shader may read the clock alone.
		changed(Change.CLOCK_SECOND);
		if (paused) {
			againAsked.set(true);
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
		restart(false, false);
	}

	// The same; again: while the one before can still be undone, and is to
	// stay the one that undoRestart() takes back; anyway: also where what was
	// painted cannot be read, which is lost then.
	public void restart(boolean again, boolean anyway) {
		// Of two before a frame, the first one's.
		if (!restartAsked.get()) {
			restartsAgain = again;
			restartsAnyway = anyway;
			undoFirst = undoAsked.get();
			restartTurn = turnAsked();
		}
		restartAsked.set(true);
		requestRender();
	}

	// Any thread. What the last Restart left is kept again, and the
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
		return inputs.getRuntimeNanos(originOf(owner));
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
				offer.clock(),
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
		if (frameTaker != null) {
			frameTaker.lost();
			frameTaker = null;
		}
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
		boolean draws = build != null && !build.needsFrame();
		// With no past of another size there; and under a pause what a
		// camera showed, as no other picture comes.
		boolean stays = draws && build.goesOnAt(
				EngineInputs.renderSize(width, build.quality()),
				EngineInputs.renderSize(height, build.quality()));
		boolean goesOn = stays || draws &&
				(goesOnOverResize || paused && ofCamera());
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
		if (camera != null && (renderSizeChanged || turned ||
				camera.isClosed())) {
			camera.reopen();
			// Nothing comes from it under a pause: what it gave stands.
			putBack |= goesOn && paused && ofCamera();
		}
		// Time and frame number start again with the histories.
		if (renderSizeChanged) {
			if (build != null) {
				// What stands is of the size before.
				build.getBack(true, null);
				build = endLost() ? null : build;
			}
			dropPreview();
			if (!goesOnOverResize) {
				// A lifted finger is not where it was.
				inputs.release();
			}
			thumbnails.onFramesLost();
			timer.restart();
			if (build != null && !stays && !build.staysKept()) {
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

	/**
	 * Any thread. Whether what was set last neither drew in this context nor
	 * was made ready by warmUp(); also before anything was set.
	 */
	public boolean isCold() {
		int request = shaders.requested();
		return request == 0 || request != framed && request != warmed;
	}

	/**
	 * GL thread, instead of a frame, while hidden: makes the programs, images
	 * and targets of what was set last, for a surface of this size. It does not
	 * replace what drew, so no source starts and no clock or kept state moves.
	 * True once nothing is left to do; else it asks for the next frame itself.
	 */
	public boolean warmUp(int width, int height) {
		int request = shaders.requested();
		buildNewest();
		var next = shaders.next();
		if (making != null || shaders.newest() == null) {
			return false;
		}
		if (next != null) {
			next.upload(warmErrors);
			if (!next.hasFailed() && !next.isComplete()) {
				// Its images are still being decoded.
				return false;
			}
			// What goes on from the one before takes its targets over, as it
			// replaces that.
			if (next.isComplete() && (shaders.current() == null ||
					!continues(next) && next.keep() == null)) {
				next.createTargets(
						EngineInputs.renderSize(width, next.quality()),
						EngineInputs.renderSize(height, next.quality()),
						new ArrayList<>());
			}
		}
		warmed = request;
		// Tells of one that did not build.
		settle();
		return !isCold();
	}

	// GL thread. Whether next goes on from what draws.
	private boolean continues(@NonNull PlanRuntime next) {
		var drawing = shaders.current();
		return drawing != null && shaders.nextRevision().shader().world() ==
				shaders.currentRevision().shader().world() &&
				next.quality() == drawing.quality() &&
				next.stateTurn() == drawing.stateTurn();
	}

	// GL thread.
	public void drawFrame() {
		if (showsLast()) {
			return;
		}
		long now = host.nanoTime();
		drawNextFrame();
		if (endLost()) {
			device.bindFramebuffer(null);
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
			renderPipeline.nothingShown();
			tellRate(rate.none());
		}
		if (frameTaker != null && !frameTaker.frame(now, sound.place()) &&
				(paused || rests())) {
			requestRender();
		}
	}

	// GL thread. What drawExactly() draws from now on, for an engine that
	// again() set up with what was played.
	void setAgain(@NonNull LivePicture.Again again) {
		this.again = again;
	}

	// GL thread. Whether those after a picture need not know it was drawn,
	// but for the one right after.
	boolean standsAlone() {
		return shaders.current().standsAlone();
	}

	// GL thread, instead of setAgain() and drawExactly(), for one that one saw.
	void skip(@NonNull LivePicture.Again picture) {
		activeBuiltins.skip(picture.next());
		if (picture.before().tuned != picture.next().tuned) {
			shaders.current().applyTuning(picture.next().tuned);
		}
	}

	// GL thread, for a host whose clock waits for the picture: draws the
	// frame once its sound is made, and waits for the GPU, so that what comes
	// back from it comes with the same frame every time. False where nothing
	// draws and nothing is built, or the sound broke off.
	boolean drawExactly() throws InterruptedException {
		boolean sounds = awaitSound();
		drawFrame();
		device.finish();
		return sounds && (shaders.current() != null || isMaking());
	}

	// As EngineSound.awaitMade().
	boolean awaitSound() throws InterruptedException {
		return sound.awaitMade();
	}

	/** GL thread. */
	public void setFrameTaker(@Nullable FrameTaker taker) {
		frameTaker = taker;
	}

	/** Any thread. As {@link SoundPlayer#setTap}. */
	public void setSoundTap(@Nullable SoundPlayer.Tap tap) {
		sound.setTap(tap);
	}

	/**
	 * Any thread. Pairs a second of what a sound tap gets, also while the
	 * sound is off; 0 for no sound, or one that may be made of what the
	 * microphone or other apps say, of which a tap gets silence.
	 */
	public int tapRate() {
		return sound.tapRate();
	}

	/**
	 * Any thread. Whether it is 0 for that last reason: what could be heard,
	 * HEARS_MICROPHONE, HEARS_PLAYBACK or both, as where nobody knows; else 0.
	 */
	public int withheldSound() {
		int from = roomHeard;
		return !sound.isWithheld() ? 0 : from != 0 ? from
				: HEARS_MICROPHONE | HEARS_PLAYBACK;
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
		// Before anything is read that is set first and then asked for.
		int asks = this.asks.get();
		if (hidden) {
			hidden = false;
			seenSince = host.nanoTime();
			cameBack = true;
			tellAsked.set(false);
			comeBack();
		} else if (tellAsked.getAndSet(false)) {
			tell();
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
		var build = shaders.current();
		var revision = shaders.currentRevision();
		var builtins = activeBuiltins;
		if (build == null ||
				revision == null ||
				builtins == null ||
				!renderPipeline.hasSurfaceProgram() ||
				!build.hasTargets()) {
			inputs.release();
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
			renderPipeline.nothingShown();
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
			if (preview == null) {
				lookNow(build, null, false);
			}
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
		// "Restart anyway" is of the shader and state it was said of.
		if (canRestart && restartAsked.getAndSet(false) &&
				!isOfStateLeft(restartTurn) && (!restartsAnyway ||
				heldOf == build.keep() && heldOf != null &&
						heldTurn == heldOf.turn())) {
			// Back to how it was the first time.
			if (lookNow(build, null, false) || restartsAnyway) {
				boolean undoable = build.keep() != null &&
						build.keep().restart(restartsAgain, restartTurn >= 0
								? restartTurn : build.keep().turn());
				if (listener != null) {
					listener.onRestarted(undoable);
				}
				startAnew(build, now);
			} else if (listener != null) {
				heldOf = Objects.requireNonNull(build.keep());
				heldTurn = heldOf.turn();
				listener.onRestartHeld();
			}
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
		var film = this.again;
		var frame = film != null ? inputs.again(film)
				: inputs.capture(draw, now, fTimeMax);
		int heard = sound.heard(draw, soundSeconds(frame));
		frame.soundPosition = film != null ? frame.soundPosition : heard;
		var played = inputs.played();
		// Once for every program the frame draws.
		synchronized (played != null ? played.log : sources) {
			sources.update(now);
			for (var ear : played != null ? sources.ears
					: List.<AbstractListener>of()) {
				played.log.seen(ear, now);
			}
		}
		builtins.again = film;
		var live = builtins.live = played == null ? null : played.picture(
				frame, now, draw == Playback.Draw.FRAME && frame.frame > 0 &&
						swap == Playback.Swap.NONE);
		if (film != null) {
			build.drawAgain(!film.isBetween());
			// Only where it was done then, as it draws what stands.
			if (film.before().tuned != film.next().tuned) {
				build.applyTuning(film.isBetween()
						? Tuning.copies(build.tunings) : film.next().tuned);
			}
		}
		// Not where something was asked for until here, which this frame may
		// have; nor is the next, which may have it first.
		boolean seen = this.asks.get() == asksSeen;
		build.drawSame(seen && now < sameUntil);
		if (live != null) {
			live.since = seen ? sameUntil : Math.min(askedAt, sameUntil);
		}
		asksSeen = asks;
		sameUntil = Long.MIN_VALUE;
		// Watched, the pictures are read from the textures: drawing to the
		// screen would draw the running pass a second time for them.
		var watcher = watching.get();
		if (watcher != told) {
			// Also one that came before a frame saw the last one leave.
			timer.stop();
		}
		boolean watched = watcher != null;
		var count = this.count;
		boolean timed = (watched || count != null) &&
				draw == Playback.Draw.FRAME;
		build.timeWith(timed ? timer : null);
		if (timed) {
			timer.start(build.passes().size(), now, rests && forTimes);
		}
		build.draw(renderPipeline, builtins, frame, shownPass, draw,
				watched);
		if (live != null) {
			live.tuned = build.tuned;
			played.add(live);
		}
		build.showLook(inputs.getSurfaceWidth(), inputs.getSurfaceHeight(),
				lookView);
		// The touch of this very frame, or one posted since, may have
		// come before the host was told that it rests: one more frame.
		boolean cameToRest = settle(build, now - away);
		// What is kept is looked at once more: no frame comes for it.
		stirred |= cameToRest;
		rests = rests();
		if (count != null && draw == Playback.Draw.FRAME) {
			if (swap == Playback.Swap.NEW) {
				// Of the shader before, while this one was made.
				count.take(now);
				// Refused under that one, it is asked anew for this.
				timer.stop();
			}
			count.drew(now, rests, stands || saves, frameLimit);
			if (count.wantsTimes()) {
				count.time(build.times(timer).sum());
			}
		}
		tellValue(build);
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
		builtins.sayLate(build);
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
		float steady = rate.steady();
		// Under a limit set meanwhile, it is of the one before.
		if (steady > 0 && pacer != null && !paceChanged.get()) {
			pacer.onSteady(steady, frameLimit, revision.number());
		}
		if (rests && !paused && pacer != null) {
			// Once more where this frame is not the whole answer: to settle,
			// for a pass that was not due, as mouse.w is positive only in
			// the frame a touch began in, and a lifted finger is in one.
			// And until it is known what the passes take, or that the
			// GPU cannot tell.
			boolean again = first || build.holds() ||
					cameToRest || !still ||
					(frame.touchBegan || frame.lifted > 0) &&
							reads.contains(Change.TOUCH);
			again |= look.isBusy();
			long next = Math.min(nextLook(build, now),
					Math.min(sources.next(now, wall),
							Change.next(reads, now, frame.time, wall, speed)));
			if (!again) {
				sameUntil = next;
				again = build.owes();
			}
			boolean waiting = watched && timer.isWaiting();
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
		if (keep == null || !keep.looks() || preview != null) {
			return;
		} else if (look.isBusy()) {
			if (!look.step()) {
				build.missedKept();
			}
		} else if (!canLook()) {
			// Android 6 waits for the GPU at each move too. Else nothing
			// is written while it runs, and a world stands once it is full.
			// The first time at once, as the world stands until it is through.
			if (!keep.isSaving() && (build.isUrgent(false) ||
					build.isUrgent(true) && now - looked >= keep.pause())) {
				looked = now;
				lookNow(build, null, false);
			}
		} else if (build.drewKept() && !keep.isSaving() &&
				(now - looked >= keep.pause() || build.isUrgent(false))) {
			looked = now;
			stirred = false;
			var parts = build.looksAt();
			var world = build.looksAtWorld();
			// A world and the rest are of one frame, also on the storage.
			boolean write = wrote == Long.MIN_VALUE || world != null ||
					now - wrote >= keep.writePause();
			if (write) {
				wrote = now;
			}
			if (!look.begin(parts, keep, build.stateTurn(), write,
					write ? build.shootSmall(renderPipeline,
							inputs.getSurfaceWidth(),
							inputs.getSurfaceHeight()) : null, world)) {
				build.missedKept();
			}
		}
	}

	// GL thread. Shows picture, by the names of the store, in place of what
	// keep's shader keeps, and draws it; null for what runs, as endPreview().
	// ended runs where the engine ends it, as for a new size or build. False
	// where that shader does not draw or what runs could not be put back.
	public boolean preview(@NonNull Keep keep,
			@Nullable Map<String, byte[]> picture, @NonNull Runnable ended) {
		var build = shaders.current();
		if (build == null || build.keep() != keep || !build.hasTargets() ||
				build.isOfAnotherState()) {
			return false;
		}
		if (picture == null) {
			endPreview();
			look.drop();
			preview = new Preview(build, null, ended);
			return true;
		}
		var ran = preview != null ? preview.ran() : null;
		if (ran == null) {
			try {
				ran = state(true);
			} catch (OutOfMemoryError e) {
				// Nothing is shown that could not be taken back.
			}
			if (ran == null) {
				return false;
			}
			look.drop();
		}
		preview = new Preview(build, ran, ended);
		build.showKept(picture);
		steps.set(1);
		requestRender();
		return true;
	}

	// GL thread. What ran is put back whole, as after a lost context: also
	// the clocks and the passes that are not kept.
	public void endPreview() {
		var was = preview;
		preview = null;
		var revision = shaders.currentRevision();
		if (was == null || was.ran() == null || revision == null ||
				was.build() != shaders.current() ||
				!was.build().hasTargets() || was.ran().isOfAnotherState()) {
			return;
		}
		steps.set(0);
		was.build().restart();
		resume(was.ran(), was.build(), revision,
				Objects.requireNonNull(activeBuiltins), host.nanoTime(),
				true);
		requestRender();
	}

	// The same, told to who showed it.
	private void dropPreview() {
		var was = preview;
		if (was != null) {
			endPreview();
			was.ended().run();
		}
	}

	// Whether it can be read without a frame waiting; else only lookNow().
	private boolean canLook() {
		return glesVersion >= 3 && device.copiesTexels();
	}

	// When a picture that rests is drawn next for what it keeps.
	private long nextLook(@NonNull PlanRuntime build, long now) {
		var keep = build.keep();
		return keep != null && keep.looks() && build.drewKept() &&
				(stirred || keep.isChanging()) && canLook()
				// None begins while a world is written: asked again later.
				? Math.max(looked + keep.pause(), keep.isSaving()
						? now + 1000000000L : 0) : Long.MAX_VALUE;
	}

	// What the frame drawn last kept, at once: before its textures go or
	// the app leaves, where no next frame is waited for. pasts: what was
	// read of that frame already; needed: a build may ask for it soon.
	private boolean lookNow(@Nullable PlanRuntime build,
			@Nullable List<ShaderState.Past> pasts, boolean needed) {
		dropPreview();
		var keep = build != null ? build.keep() : null;
		if (keep != null && !keep.isReadOnly() &&
				(build.drewKept() || look.isBusy() || keep.isChanging()) &&
				build.hasTargets()) {
			look.drop();
			keep.ranTo(inputs.ran());
			var parts = build.looksAt();
			if (!look.now(parts, keep, build.stateTurn(), pasts, needed,
					build.needsFrame() || keep.isCopy() ? null
							: renderPipeline.shoot(build.picture()),
					build.looksAtWorld())) {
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
			renderPipeline.nothingShown();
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
				build.keep().undo()) {
			startAnew(build, now);
		}
	}

	private void startAnew(@NonNull PlanRuntime build, long now) {
		drop();
		wrote = Long.MIN_VALUE;
		var shown = preview;
		if (shown != null) {
			// Its textures start anew from what is kept.
			preview = null;
			shown.ended().run();
		}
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
		if (pasts == null || !build.fits(pasts, paused) ||
				!resume(state, build, revision, builtins, now, paused)) {
			return false;
		}
		if (!waits) {
			drop();
		}
		return true;
	}

	// Puts a state that fits into the build; it starts anew when the
	// device cannot. all: every picture, as nothing may draw it again.
	private boolean resume(@NonNull ShaderState state,
			@NonNull PlanRuntime build,
			@NonNull ShaderSwap.Revision<Offer> revision,
			@NonNull ActiveBuiltins builtins, long now, boolean all) {
		inputs.goOn(state.clock, revision.shader().clock(), now);
		// The state may remember fingers: the files that ask begin again.
		skipLists();
		var frame = inputs.capture(Playback.Draw.AGAIN, now, fTimeMax);
		frame.soundPosition = state.sample;
		sources.update(now);
		if (!build.resume(renderPipeline, builtins, frame, state, all)) {
			drop();
			inputs.restart(now);
			return false;
		}
		sound.goOnAt(state.sample);
		waits = all && sources.cameraUnseen();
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
		if (!hidden) {
			hiddenAt = host.nanoTime();
		}
		hidden = true;
		unseen = false;
		sound.setHidden(true);
		sources.hide();
		inputs.setPaused(true, host.nanoTime());
		wasPaused = true;
		inputs.release();
	}

	/**
	 * GL thread, with its context, for a host that stays out of sight: what
	 * draws frees the images and targets that can be made again. Programs,
	 * pasts, clocks and the last picture stay. See showsLast().
	 */
	public void letGo() {
		var build = shaders.current();
		if (hidden && build != null) {
			build.letGo(build.shown(shown));
			settled = 0;
		}
	}

	// GL thread, instead of a frame, while what letGo() freed is on its way:
	// the last picture. It is still hidden, so the clocks and sources rest;
	// a newer shader is built meanwhile.
	private boolean showsLast() {
		var build = shaders.current();
		if (build == null || build.getBack(false, this::requestRender)) {
			return false;
		}
		buildNewest();
		if (build != shaders.current()) {
			return false;
		}
		int width = inputs.getSurfaceWidth();
		int height = inputs.getSurfaceHeight();
		build.present(renderPipeline, width, height, build.shown(shown));
		build.showLook(width, height, lookView);
		// Only its images are missing: the host is not to call that a build.
		settle();
		return true;
	}

	// GL thread, before the first frame after onHidden(). The host may have
	// dropped what it was told last, so it is told again.
	private void comeBack() {
		boolean stands = this.stands;
		boolean paused = this.paused;
		inputs.setPaused(paused, host.nanoTime());
		wasStands = stands;
		wasSourcesPaused = paused;
		sources.comeBack(stands, paused, unseen);
		inputs.skipPlaces();
		sound.rest(stands, paused);
		sound.setHidden(false);
		// Nor is the time away one in which it moved.
		away += host.nanoTime() - hiddenAt;
		if (shaders.current() != null) {
			// GLSurfaceView hears that the context is lost only after a
			// frame: the kept state is dropped with the next one, which
			// comes also where the picture rests.
			requestRender();
			// The time away is no frame's.
			timer.pause();
			if (tunedHidden) {
				applyTuning();
			}
		}
		tunedHidden = false;
		tell();
	}

	// GL thread. All that a host is told only when it changes.
	private void tell() {
		settled = 0;
		var last = reported;
		var build = shaders.current();
		if (build == null) {
			// One that failed; else the build on its way tells.
			if (last != null && glesVersion > 0 && shaders.settled(0) != 0 &&
					!shaders.isSuperseded(last.revision())) {
				submitErrors(last.diagnostics());
			}
			return;
		}
		pace(reads, pacedFps);
		var listener = this.listener;
		if (listener != null) {
			listener.onPasses(passes);
		}
		tellOrientation(build.orientation());
		tellSound();
		tellTriable(build);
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
		shaders.cancel();
		answerThumbnails(thumbnails.close(), null);
		for (var keep : heard) {
			keep.dropOnProblem(redraw);
		}
		heard.clear();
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
		inputs.post(touch);
		// Also a wallpaper that stands draws none, unless it rests.
		if (paused || hidden || stands && !rests() ||
				!reads.contains(Change.TOUCH)) {
			// No frame comes for it: what another shader, or this one
			// played again, draws later has no tap of long ago.
			inputs.release();
		}
		if (paused || hidden || stands && !rests()) {
			inputs.skipPlaces();
		}
		changed(Change.TOUCH);
	}

	public void offset(float x, float y) {
		inputs.postOffset(x, y);
		changed(Change.OFFSET);
	}

	// Nothing changes by itself: whether nothing it reads does and its
	// pictures stand. A wallpaper that stands to save power is asked for
	// frames until they do, unless it was found to move.
	private boolean rests() {
		return Change.rests(reads, speed) && (stands ? !moves : still);
	}

	// GL thread, after a frame of build. True when it came to rest.
	private boolean settle(@NonNull PlanRuntime build, long time) {
		boolean was = still;
		boolean now = build.isStill();
		long since = unsettled;
		if (!stands || now || paused) {
			unsettled = 0;
			moves &= stands;
		} else if (since == 0) {
			unsettled = time;
		} else if (time - since > SETTLE_NS) {
			moves = true;
		}
		still = now;
		if (was && !now) {
			// The time it rested is in no rate.
			rate.start();
		}
		if (rests() != toldRests) {
			pace(reads, pacedFps);
		}
		return now && !was;
	}

	// Any thread. Paused, the next frame played has the new value.
	private void changed(@NonNull Change change) {
		stirred = true;
		if (reads.contains(change)) {
			ask();
			unsettled = 0;
		}
		var keep = keeping;
		if (keep != null && change.fromHand() && reads.contains(change)) {
			keep.hand();
		}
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
		requestThumbnail(file, callback, false);
	}

	// Any thread. As requestThumbnail(), but only of the picture once it
	// stands: after PICTURE_FRAMES frames or at rest, and with the camera's
	// first picture. Leaving does not answer it with an earlier frame, which
	// is often black.
	public void requestStandingThumbnail(@NonNull ThumbnailCallback callback) {
		requestThumbnail(null, callback, true);
	}

	private void requestThumbnail(@Nullable ProjectPath file,
			@NonNull ThumbnailCallback callback, boolean waits) {
		if (!thumbnails.add(shaders.requested(),
				new Thumbnail(file, callback), waits)) {
			callback.onThumbnail(null);
			return;
		}
		var requester = renderRequester;
		if (requester != null) {
			requester.run();
		}
	}

	/**
	 * The pixels off the screen. png: opaque, null without the memory for
	 * it; it takes long. rounded: whether a pass holds more (readValues()).
	 */
	public record Screenshot(@NonNull Supplier<byte[]> png, boolean rounded) {
	}

	// GL thread, between frames. What is on the screen, at the surface's
	// size, or null where it is not the picture asked for, or nothing. No
	// frame is made for it, so nothing moves on; one that went straight to
	// the screen is drawn once more into its texture, as for a thumbnail.
	public void takePicture(@NonNull Object picture,
			@NonNull Consumer<Screenshot> taken) {
		var build = drawing(picture);
		if (build == null) {
			taken.accept(null);
			return;
		}
		build.keepPicture();
		int width = inputs.getSurfaceWidth();
		int height = inputs.getSurfaceHeight();
		var pixels = renderPipeline.readScreen(width, height);
		taken.accept(pixels == null ? null : new Screenshot(() ->
				ShaderRenderPipeline.encodeScreen(pixels, width, height),
				build.isExact()));
	}

	// The build that draws picture, null while another is on the screen.
	@Nullable
	private PlanRuntime drawing(@Nullable Object picture) {
		var revision = shaders.currentRevision();
		return revision == null ||
				!revision.shader().picture().equals(picture) ||
				standing != null && standingOfAnother
				? null : shaders.current();
	}

	// GL thread, between frames. The numbers of pass as its frame drawn last
	// left them, all of one frame; null for the only exact one. Nothing
	// moves on, as with takePicture().
	public void readValues(@Nullable Object picture,
			@Nullable PassValues.Pass pass,
			@NonNull Consumer<PassValues> read) {
		var build = drawing(picture);
		read.accept(build != null ? build.exactValues(pass)
				: PassValues.notRead(Said.Kind.VALUES_NOT_READ));
		if (hidden) {
			// Where the last picture stood, its images are back now.
			requestRender();
		}
	}

	// A picture that goes on from the one before, such as a simulation's,
	// is often empty at first: while it runs, its thumbnail waits for this
	// many frames, or until the picture is left.
	private static final int PICTURE_FRAMES = 60;

	private void answerDueThumbnails() {
		var build = shaders.current();
		boolean rested = build == null || paused || rests() && still;
		boolean stood = rested || inputs.lastFrame() >= PICTURE_FRAMES;
		// A request that waits wants this of every shader, and a camera's
		// first picture too; and of this build, as one that goes on still
		// shows what the one before painted.
		if ((rested || thumbnails.frames() > PICTURE_FRAMES) &&
				!sources.cameraComing()) {
			encodeThumbnails(host.thumbnailEncoder());
		} else if (stood || !build.hasPast()) {
			encodeThumbnails(host.thumbnailEncoder(), true);
		}
	}

	// GL thread; called before it pauses and before another state runs, and
	// gets the frame as it is then. No picture runs on that could stutter, so
	// it is encoded right here, before the screen goes on.
	public void answerThumbnails() {
		if (hidden) {
			answerThumbnails(thumbnails.take(), null);
			return;
		}
		encodeThumbnails(Runnable::run, true);
		if (endLost()) {
			requestRender();
		}
	}

	// GL thread. Reads what is asked for and leaves the rest to encoder.
	private void encodeThumbnails(@NonNull Executor encoder) {
		encodeThumbnails(encoder, false);
	}

	private void encodeThumbnails(@NonNull Executor encoder,
			boolean notWaiting) {
		var requests = thumbnails.take(notWaiting);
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
		dropPreview();
		var errors = new ArrayList<>(warmErrors);
		warmErrors.clear();
		next.upload(errors);
		var drawing = shaders.current();
		var before = shaders.currentRevision();
		boolean continues = continues(next);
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
		if (paused && drawing != null && drawing.hasTargets() &&
				!drawing.needsFrame()) {
			releaseStanding();
			standing = drawing.keepOutput();
			standingOfAnother = !samePicture;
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
			seenSince = now;
			long ran = shown.shader().runtimeNanos();
			inputs.showRuntime(shown.shader().clock(),
					next.keep() != null ? next.keep().ranFrom(ran) : ran);
			inputs.restart(next.quality(), now);
		}
		sources.setRenderSize(inputs.getRenderWidth(), inputs.getRenderHeight());
		fTimeMax = next.fTimeMax();
		cameraGave |= sources.cameraSeen();
		runSources(next);
		showPasses(next.running());
		tellOrientation(next.orientation());
		var picture = shown.shader().picture();
		room &= continues || picture.equals(roomOf);
		roomOf = picture;
		roomHeard = (room ? roomHeard : 0) | activeBuiltins.heard();
		room |= activeBuiltins.hearsRoom() || next.keep() != null;
		next.setRoom(room);
		sound.setRoom(room);
		next.setOwnSound(sound);
		sound.setRead(next.readsOwnSound());
		if (drawing != null) {
			next.handOnAsBefore(drawing);
		}
		sound.show(shown.shader().shader(), samePicture, next.handedOn());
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
		var handedOn = build.handedOn();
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
		} else if (build.handedOn() != handedOn) {
			sound.show(shaders.currentRevision().shader().shader(), true,
					build.handedOn());
			// What was wrong with the one before is no longer said.
			if (build.handedOn().problems().isEmpty()) {
				report(shaders.currentRevision(), diagnostics());
			}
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
			if (link.next()) {
				requestRender();
			}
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
			build.keep().setOnProblem(redraw);
			heard.add(build.keep());
			asked.add(build.keep());
		}
		warmErrors.clear();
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

	@Nullable
	private Object originOf(@Nullable Object owner) {
		var stands = stood;
		return stands != null && stands.owner() == owner
				? stands.origin() : owner;
	}

	// Any thread, so a host tells a late report of an older plan apart.
	public boolean reported(@Nullable Object owner,
			@NonNull ProjectDiagnostic diagnostic) {
		var last = reported;
		return last != null &&
				last.revision().shader().origin() == originOf(owner) &&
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
	private void tellTriable(@NonNull PlanRuntime build) {
		var listener = this.listener;
		if (listener != null && activeBuiltins != null) {
			listener.onTriable(activeBuiltins.triable(build));
		}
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
		if (fresh || first || rests() && still ||
				now - lastFacts >= FACT_INTERVAL_NS) {
			lastFacts = now;
			watching.facts(watcher, inspector.facts(build.running(), now,
					formats.glesVersion() >= 3, shown, shownLocation),
					build.memory());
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
		if (count == null) {
			timer.stop();
		}
	}

	private boolean takeStep() {
		for (int n; (n = steps.get()) > 0; ) {
			if (steps.compareAndSet(n, n - 1)) {
				return true;
			}
		}
		return false;
	}

	private void ask() {
		if (asks.getAndIncrement() == asksSeen) {
			askedAt = host.nanoTime();
		}
	}

	// Any thread, as something changed: from now on the next one is wanted.
	public void requestRender() {
		ask();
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
			readsLock = false;
			sources.stop();
			sources.setCameraBinding(null);
			still = true;
			moves = false;
			pace(NOTHING_DRAWS, 0);
			return;
		}
		sources.setCameraBinding(build.getCameraBinding());
		// Before they start: what rests opens nothing new.
		sources.rest(stands, paused);
		activeBuiltins = new ActiveBuiltins(device, build, sources);
		readsLock = sources.get(SystemSources.LockScreen.KEY) != null;
		tellTriable(build);
		wasStands = stands;
		wasSourcesPaused = paused;
		sources.rest(stands, paused);
		sound.rest(stands, paused);
		still = build.isStill();
		unsettled = 0;
		moves = false;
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
		boolean rests = rests();
		toldRests = rests;
		inputs.setRests(rests);
		var pacer = this.pacer;
		if (pacer != null) {
			pacer.onPace(fps, rests);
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
		inputs.release();
		shaders.contextLost();
		took = false;
		captured = null;
		framed = 0;
		warmed = 0;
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
