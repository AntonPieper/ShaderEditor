package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;
import javax.microedition.khronos.opengles.GL10;

import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.film.ExactFilm;
import de.markusfisch.android.shadereditor.film.Film;
import de.markusfisch.android.shadereditor.opengl.ExactRun;
import de.markusfisch.android.shadereditor.opengl.Fit;
import de.markusfisch.android.shadereditor.opengl.Pace;
import de.markusfisch.android.shadereditor.opengl.PassValues;
import de.markusfisch.android.shadereditor.opengl.Played;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.ValueAsk;
import de.markusfisch.android.shadereditor.opengl.Touch;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.DatabaseProjectFiles;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;
import de.markusfisch.android.shadereditor.receiver.LowPower;

public class ShaderView extends GLSurfaceView {
	// Diagnostics at the lines of the stored text, not the converted one.
	private record Stored(@Nullable LegacyShaderConverter.Result conversion)
			implements ShaderEngine.Reporting {
		@NonNull
		@Override
		public List<ProjectDiagnostic> locate(
				@NonNull List<ProjectDiagnostic> diagnostics) {
			return conversion != null
					? conversion.toOriginal(diagnostics)
					: diagnostics;
		}

		@NonNull
		@Override
		public String textureFix() {
			return LegacyShaderConverter.ADD_TEXTURE;
		}
	}

	// What a shader set as text belongs to; its runtime is told by identity.
	private record TextOwner(@NonNull String text) {
	}

	/** A screen whose picture is the wallpaper's, and told so (SPEC 4). */
	public interface AsWallpaper {
	}

	/** A wallpaper that asks for nothing and hears no microphone. */
	public interface AsScreensaver extends AsWallpaper {
	}

	/** Hears that a touch held back from the shader goes on to it. */
	public interface HandedOn {
		void heard(boolean sideways);
	}

	// What shaders set as text, and plans set without a picture, are
	// revisions of: one that fails keeps what is shown.
	public static final Object ONE_PICTURE = new Object();
	// Of two seconds each, so that a few stalls are none of its own.
	private static final int MISSES = 5;
	private static final ExecutorService PREPARER =
			Executors.newSingleThreadExecutor(runnable -> {
				var thread = new Thread(runnable, "ShaderPreparer");
				thread.setDaemon(true);
				return thread;
			});

	// The newest shader request that waits to be prepared.
	private final AtomicReference<Runnable> waiting = new AtomicReference<>();
	private final ContextFactory contexts = new ContextFactory();
	private ShaderEngine engine;
	private ContextEngineHost host;
	private PictureCover cover;
	// Of a screen whose engine lasts over a turn.
	@Nullable
	private LastingEngine lasting;
	// What the runtime of the shader set last belongs to.
	@Nullable
	private volatile Object runtimeOwner;
	// Written by the context factory on the GL thread; 0 for the context of
	// the view before, which has all that was made in it.
	private int contextVersion = 2;
	// Whether the GL thread ends because the view goes, not for a context
	// that was lost.
	private volatile boolean goes;
	private int requestedRenderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY;
	private boolean paused;
	// Nothing of the picture is in sight, so it stands as if paused.
	private boolean unseen;
	// While an earlier picture is looked at.
	private boolean held;
	// While one frame is drawn out of sight.
	private volatile boolean still;
	private final Runnable stillDrawn = this::onPause;
	// During warmUp(). Written while the GL thread is paused.
	private volatile boolean warming;
	// What moves over it gets the time its frames take.
	private boolean yields;
	// Frames a second, 0 for as fast as the screen: what the user chose,
	// and what the file that runs says.
	private int frameRateLimit;
	private int fileLimit;
	// What the host allows at most, 0 for any.
	private int mostFrames;
	private boolean saves;
	// Frames a second of what moves while nothing is saved, 0 for unknown,
	// and what the limit is a third of. Unknown, that is set once while it
	// saves: the quickest of MISSES rates in a row that missed the limit.
	private float full;
	private float reached;
	private int misses;
	private float quickest;
	// What all that came to, and the engine was told.
	private int limit;
	// Whether frames come only when one is due (ShaderEngine.Pacer).
	private boolean rests;
	// When the next frame of the limit is due.
	private long due;
	private boolean resumed = true;
	// Whether there is a surface, so the GL thread's context is current.
	private boolean surface;
	// Not attached only after it was detached: the wallpaper's view is
	// never in a window.
	private boolean attached = true;
	private boolean pacing;
	// Not post(): the wallpaper's view is never in a window.
	private final Handler main = new Handler(Looper.getMainLooper());
	private final Runnable frameDue = this::drawOnChange;
	// Main thread. The film being made.
	@Nullable
	private Film film;
	private int filmWidth;
	private int filmHeight;
	// The one drawn picture by picture, for which the view is paused.
	@Nullable
	private ExactRun exact;
	// What is played for a film, once the GL thread began to write it down.
	private final AtomicReference<Played> played = new AtomicReference<>();
	private final EdgeHold edge = new EdgeHold();
	private final Runnable edgeTimeUp =
			() -> handOn(edge.timeUp());
	// Only where the host asks for it, see holdAtSides().
	private boolean holdsSides;
	@Nullable
	private HandedOn handedOn;
	// Asks for the next frame on the first display frame after a frame
	// of the limit is over: the GL thread draws only then. A picture that
	// rests goes on when the next frame is due.
	private final Choreographer.FrameCallback pace = frameTimeNanos -> {
		if (pacing) {
			requestRender();
			due = Pace.next(due, frameTimeNanos, limit);
			if (rests) {
				pacing = false;
			} else {
				schedulePace();
				// The screen's own rate may be another now.
				limitChanged();
			}
		}
	};

	public ShaderView(Context context, int renderMode) {
		super(context);
		init(context, renderMode);
	}

	public ShaderView(Context context) {
		super(context);
		init(context, GLSurfaceView.RENDERMODE_CONTINUOUSLY);
	}

	public ShaderView(Context context, AttributeSet attrs) {
		super(context, attrs);
		init(context, GLSurfaceView.RENDERMODE_CONTINUOUSLY);
	}

	/**
	 * Go on with the engine of the screen before, which lasts there, or leave
	 * this one for the next. First of all, as the engine of before is not the
	 * one this view was made with. Returns whether what was set last on it
	 * drew already.
	 */
	public boolean lastIn(@NonNull LastingEngine lasting) {
		this.lasting = lasting;
		if (lasting.engine == null || lasting.host == null) {
			lasting.engine = engine;
			lasting.host = host;
			return false;
		}
		engine = lasting.engine;
		// Of a screen that was never in sight, whose view tells nothing.
		engine.leaveScreen();
		host = lasting.host;
		host.moveTo(getContext(), cover);
		connect();
		setRenderMode(requestedRenderMode);
		applyStop();
		return engine.isSettled();
	}

	/** As yieldTo, for a sheet the picture goes on under. */
	public void holdCover(boolean moving) {
		cover.hold(moving);
	}

	/**
	 * What lies over a picture that is in no window, as a wallpaper, in
	 * pixels from its edges; a view in a window finds out by itself.
	 */
	public void setCovered(int left, int bottom, int right, int top) {
		cover.tell(left, bottom, right, top);
	}

	/**
	 * While paused, put the next frame on the surface, a moment after the
	 * last one, and pause again; no camera, microphone or sensor starts for
	 * it.
	 */
	public void drawStill() {
		if (still) {
			onPause();
		}
		setHeld(true);
		engine.stepUnseen();
		still = true;
		resume();
	}

	/** Whether that frame is still to come. */
	public boolean isStill() {
		return still;
	}

	private void endStill() {
		if (still) {
			still = false;
			main.removeCallbacks(stillDrawn);
			setHeld(false);
		}
	}

	/**
	 * While paused, make what was set last ready to draw, on a surface nobody
	 * sees, and pause again; see ShaderEngine.warmUp().
	 */
	public void warmUp() {
		if (!warming && !resumed && engine.isCold()) {
			warming = true;
			super.onResume();
		}
	}

	/** While paused, and for long: see ShaderEngine.letGo(). */
	public void letGo() {
		if (!resumed) {
			var engine = this.engine;
			queueEvent(() -> contexts.use(engine::letGo));
		}
	}

	/** Leave it where it is; warmUp() or onResume() goes on. */
	public void endWarmUp() {
		if (warming) {
			super.onPause();
			warming = false;
			if (surface) {
				// GLSurfaceView would take the holder's surface for bad too
				// if the unseen one was, until another comes.
				super.surfaceDestroyed(getHolder());
				super.surfaceCreated(getHolder());
			}
		}
	}

	@Override
	public void onPause() {
		endExactFilm();
		exact = null;
		pause();
	}

	private void pause() {
		endWarmUp();
		endFilm();
		dropPlay();
		// Queued events run before the GL thread pauses, while the last
		// frame is still there.
		queueEvent(engine::answerThumbnails);
		keepState();
		super.onPause();
		engine.onHidden();
		resumed = false;
		endStill();
		// In sight again it may run as before.
		setReached(full);
	}

	@Override
	public void surfaceCreated(SurfaceHolder holder) {
		surface = true;
		super.surfaceCreated(holder);
	}

	// An activity's surface goes before its view pauses, as it stops.
	@Override
	public void surfaceDestroyed(SurfaceHolder holder) {
		endFilm();
		dropPlay();
		keepState();
		surface = false;
		super.surfaceDestroyed(holder);
	}

	@Override
	public void surfaceChanged(SurfaceHolder holder, int format, int w,
			int h) {
		if (w != filmWidth || h != filmHeight) {
			endFilm();
			dropPlay();
		}
		super.surfaceChanged(holder, format, w, h);
	}

	/**
	 * Tells whether this device can film a picture of this size. To be
	 * asked beside the main thread: Android looks through its encoders.
	 */
	@NonNull
	public Supplier<Boolean> canFilm() {
		boolean drawn = surface && engine.glesVersion() >= 3;
		int width = getWidth();
		int height = getHeight();
		return () -> drawn && Film.isPossible(width, height);
	}

	/**
	 * Record what is shown and heard from now on into a file called name,
	 * see Film.of(); false where that cannot be.
	 */
	public boolean startFilm(@NonNull String name,
			@NonNull Film.Listener listener) {
		return startFilm(name, listener, () -> {
		});
	}

	// begun: on the GL thread, before its first picture.
	private boolean startFilm(@NonNull String name,
			@NonNull Film.Listener listener, @NonNull Runnable begun) {
		if (film != null || !surface || engine.glesVersion() < 3) {
			return false;
		}
		filmWidth = getWidth();
		filmHeight = getHeight();
		var its = new Film[1];
		var film = its[0] = Film.of(filmWidth, filmHeight,
				engine.tapRate(), getContext(), name,
				() -> main.post(() -> endFilm(its[0])), listener);
		if (film == null) {
			return false;
		}
		this.film = film;
		engine.setSoundTap(film);
		film.open(() -> queueEvent(() -> {
			if (film.begin()) {
				engine.setFrameTaker(film);
				begun.run();
				requestRender();
			}
		}));
		return true;
	}

	/**
	 * What could be heard in a film, which is silent for it though the shader
	 * has a sound: ShaderEngine.HEARS_MICROPHONE, HEARS_PLAYBACK or both; 0
	 * where nothing is withheld.
	 */
	public int withheldSound() {
		return engine.withheldSound();
	}

	/** End the film being made, if any; its listener gets it. */
	public void endFilm() {
		if (film != null) {
			endFilm(film);
		}
	}

	private void endFilm(@NonNull Film film) {
		if (this.film != film) {
			return;
		}
		this.film = null;
		engine.setSoundTap(null);
		queueEvent(() -> {
			engine.setFrameTaker(null);
			long now = now();
			if (film.wantsLast(now)) {
				engine.drawFrame();
			}
			engine.stopPlaying();
			film.end(now);
		});
	}

	/**
	 * As startFilm(), until endFilm(). Then, where Played.lacks(fps), drawn with
	 * those between and its sound. The listener gets that, else the first.
	 */
	public boolean startSmoothFilm(@NonNull String name, int fps,
			@NonNull ExactFilm.Listener listener) {
		var mine = new Played[1];
		return startFilm(name, new ExactFilm.Listener() {
			// The first, while the second is drawn.
			private File whole;

			@Override
			public void onPicture(int drawn, int all) {
				listener.onPicture(drawn, all);
			}

			@Override
			public void onBegun() {
				if (whole == null) {
					listener.onBegun();
				}
			}

			@Override
			public void onEnded(@Nullable File film,
					@Nullable Film.Problem problem) {
				var its = mine[0];
				if (its == null) {
					// It may be about to begin.
					dropPlay();
				} else if (played.compareAndSet(its, null)) {
					// Else it was dropped, or this is the second.
					whole = film;
					if (film != null && its.lacks(fps) && film(name,
							new ExactRun(host, its, fps), its.pictures(fps),
							engine -> {
							}, its::forget, film, this)) {
						return;
					}
					its.forget();
				} else if (whole != null && film != null) {
					whole.delete();
					whole.getParentFile().delete();
				}
				listener.onEnded(film != null ? film : whole,
						whole != null ? null : problem);
			}
		}, () -> setPlayed(mine[0] = engine.play(2 * Film.LONGEST)));
	}

	private void setPlayed(@Nullable Played its) {
		var old = played.getAndSet(its);
		if (old != null) {
			old.forget();
		}
	}

	/**
	 * Film what is shown picture by picture, from its start; see ExactFilm.
	 * Meanwhile the view stands and has let go of its images, and goes on
	 * before the listener hears of the end. False where that cannot be.
	 */
	public boolean startExactFilm(@NonNull String name,
			@NonNull ExactFilm.Shot shot,
			@NonNull ExactFilm.Listener listener) {
		var shader = engine.again();
		return shader != null && film(name, new ExactRun(host, shot.start(),
				shot.fps(), shot.day()), shot.seconds() * shot.fps(), shader,
				() -> {
				}, null, listener);
	}

	/**
	 * Write down what comes in from now on, for at most so many seconds, for
	 * startPlayedFilm(). It is in memory alone, and gone once the view pauses
	 * or its picture gets another size. begun hears on the main thread
	 * whether that can be, see ShaderEngine.play().
	 */
	public void startPlay(int seconds, @NonNull Consumer<Boolean> begun) {
		filmWidth = getWidth();
		filmHeight = getHeight();
		var engine = this.engine;
		boolean runs = surface && resumed;
		queueEvent(() -> {
			var its = runs ? engine.play(seconds * 1000000000L) : null;
			setPlayed(its);
			main.post(() -> begun.accept(its != null));
		});
	}

	/** Forget what was played, and write down no more. */
	public void dropPlay() {
		engine.stopPlaying();
		// Behind one that only begins.
		queueEvent(() -> setPlayed(null));
	}

	/**
	 * End what is played and film it picture by picture, fps a second, as
	 * startExactFilm() does. It is forgotten however that ends.
	 */
	public boolean startPlayedFilm(@NonNull String name, int fps,
			@NonNull ExactFilm.Listener listener) {
		engine.stopPlaying();
		var its = played.getAndSet(null);
		if (its == null) {
			return false;
		}
		int all = its.pictures(fps);
		if (all > 0 && film(name, new ExactRun(host, its, fps), all,
				engine -> {
				}, its::forget, null, listener)) {
			return true;
		}
		its.forget();
		return false;
	}

	// over: run as the film is whole or given up, not where this is false.
	private boolean film(@NonNull String name, @NonNull ExactRun run, int all,
			@NonNull Consumer<ShaderEngine> shader, @NonNull Runnable over,
			@Nullable File sound, @NonNull ExactFilm.Listener listener) {
		if (film != null || exact != null || !surface || !resumed ||
				engine.glesVersion() < 3) {
			return false;
		}
		boolean audible = engine.isAudible();
		int rate = engine.tapRate();
		// First: once it returns, what the view keeps is on its way to the
		// storage, and the film reads behind that.
		pause();
		letGo();
		var its = new ExactRun[1];
		exact = its[0] = ExactFilm.start(host, name, run, all, getWidth(),
				getHeight(), rate, shader, sound,
				new ExactFilm.Listener() {
			@Override
			public void onPicture(int drawn, int all) {
				listener.onPicture(drawn, all);
			}

			@Override
			public void onBegun() {
				listener.onBegun();
			}

			@Override
			public void onEnded(@Nullable File film,
					@Nullable Film.Problem problem) {
				over.run();
				if (exact == its[0]) {
					exact = null;
					goOn(audible);
				}
				listener.onEnded(film, problem);
			}
		});
		if (exact == null) {
			goOn(audible);
		}
		return exact != null;
	}

	private void goOn(boolean audible) {
		onResume();
		engine.setAudible(audible);
	}

	/** Give up that film, if any; its listener hears of no problem. */
	public void endExactFilm() {
		if (exact != null) {
			exact.end();
		}
	}

	/**
	 * What is on the screen, if that is picture; see
	 * ShaderEngine.takePicture(). The answer comes on another thread.
	 */
	public void requestPicture(@NonNull Object picture,
			@NonNull Consumer<ShaderEngine.Screenshot> taken) {
		if (surface) {
			queueEvent(() -> engine.takePicture(picture, taken));
		} else {
			taken.accept(null);
		}
	}

	/** The same for ShaderEngine.readValues(). */
	public void requestValues(@Nullable Object picture,
			@Nullable PassValues.Pass pass,
			@NonNull Consumer<PassValues> read) {
		if (surface) {
			queueEvent(() -> engine.readValues(picture, pass, read));
		} else {
			read.accept(PassValues.notRead(Said.Kind.VALUES_NOT_READ));
		}
	}

	// Run on the GL thread before what pauses it or takes its surface.
	private void keepState() {
		if (surface) {
			queueEvent(lasting != null && getContext() instanceof Activity a &&
					a.isChangingConfigurations()
					? engine::endScreen : engine::keepState);
		}
	}

	@Override
	public void onResume() {
		if (still) {
			// Its sensors rest until it was paused.
			onPause();
		}
		resume();
	}

	private void resume() {
		endWarmUp();
		super.onResume();
		resumed = true;
		applyRenderMode();
	}

	// A limit draws on demand, asked from the display's frame callback;
	// timeDelta and frameRate say what really happens. Not told to the
	// surface: Surface.setFrameRate() slows the whole display, so all that
	// is over the picture too, also while it is touched. Main thread.
	public void setFrameRateLimit(int limit) {
		setPace(Math.max(0, limit), fileLimit, rests);
	}

	/** Never draw more frames a second than most, whatever is chosen. */
	public void setMostFrames(int most) {
		mostFrames = most;
		limitChanged();
	}

	/**
	 * To save power, draw a third of the frames a second that are drawn else
	 * while the picture moves. One that rests goes on as ever.
	 */
	public void setSaves(boolean saves) {
		this.saves = saves;
		engine.setSaves(saves);
		if (saves) {
			limitChanged();
		} else {
			setReached(full);
		}
	}

	/** What is set next ran so many frames a second before, 0 for unknown. */
	public void setReached(float perSecond) {
		full = reached = perSecond;
		misses = 0;
		limitChanged();
	}

	private void setPace(int user, int file, boolean rests) {
		frameRateLimit = user;
		fileLimit = file;
		this.rests = rests;
		limitChanged();
	}

	private void limitChanged() {
		int now = limit();
		if (now != limit) {
			limit = now;
			// The rate it tells was of the limit before.
			engine.paceChanged(limit);
			// Paced again from now: the frame that waits may be far away.
			stopPacing();
			due = now();
			// The frame that waited may have been for a change.
			drawOnChange();
		}
		applyRenderMode();
	}

	// Main thread. Draws what rests, when the limit allows; also while the
	// host asks for no frames by itself, as a wallpaper on a low battery:
	// what rests costs next to nothing, and a clock must not be wrong.
	private void drawOnChange() {
		if (!rests || !isPlaying()) {
			return;
		}
		if (limit == 0) {
			requestRender();
		} else if (!pacing) {
			pacing = true;
			schedulePace();
		}
	}

	// Main thread. One that is not over waits in place of the one before.
	private void drawAt(long at) {
		long wait = at - now();
		if (wait <= 0) {
			drawOnChange();
			return;
		}
		main.removeCallbacks(frameDue);
		if (rests && isPlaying() && at != Long.MAX_VALUE) {
			// Not before: the second must have turned.
			main.postDelayed(frameDue, (wait + 999999L) / 1000000L);
		}
	}

	// The clock of the display's frames.
	protected long now() {
		return System.nanoTime();
	}

	private boolean isPlaying() {
		return !stopped() && resumed && attached;
	}

	/**
	 * Return the limit that holds: what the user chose, higher or lower than
	 * what the file says, else the file's; 0 is none.
	 */
	public static int limit(int chosen, int file) {
		return chosen > 0 ? chosen : file;
	}

	private int limit() {
		int limit = limit(frameRateLimit, fileLimit);
		if (mostFrames > 0 && (limit == 0 || limit > mostFrames)) {
			limit = mostFrames;
		}
		return !saves || rests ? limit
				: LowPower.third(limit, reached, host.refreshRate());
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		getViewTreeObserver().addOnPreDrawListener(cover);
		engine.onAttached();
		goes = false;
		if (lasting != null) {
			lasting.shown = true;
		}
		attached = true;
		applyRenderMode();
	}

	@Override
	protected void onDetachedFromWindow() {
		getViewTreeObserver().removeOnPreDrawListener(cover);
		goes = true;
		super.onDetachedFromWindow();
		waiting.set(null);
		main.removeCallbacks(edgeTimeUp);
		edge.drop();
		if (lasting != null && lasting.leave()) {
			engine.leaveScreen();
			host.leaveScreen();
			// What the screen that ended still says reaches nobody.
			engine = new ShaderEngine(host);
		}
		engine.onDetached();
		// A detached view asks for no frames, nor keeps its callback,
		// which would keep the view.
		attached = false;
		applyRenderMode();
	}

	/**
	 * Whether a touch that begins where Android takes Back waits until it
	 * is clear that it is none. A touch held already goes on as before.
	 */
	public void holdAtSides(boolean hold) {
		holdsSides = hold;
	}

	/**
	 * Say when a touch held back from the shader goes on to it; sideways
	 * where it moved as Android's Back does.
	 */
	public void setOnHandedOn(@Nullable HandedOn heard) {
		handedOn = heard;
	}

	/** Whether the touch under way is still held back from the shader. */
	public boolean holdsTouch() {
		return edge.isHolding();
	}

	// Click handling is implemented in the engine.
	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(MotionEvent event) {
		touched(event);
		if (event.getActionMasked() == MotionEvent.ACTION_DOWN &&
				engine.hearsTouch()) {
			requestUnbufferedDispatch(event);
		}
		return true;
	}

	public void pointer(@NonNull MotionEvent event) {
		engine.pointer(touch(event));
	}

	// Where Android may take a stroke for Back, it waits (EdgeHold).
	private void touched(@NonNull MotionEvent event) {
		Touch touch = touch(event);
		long timeout = Math.min(EdgeHold.BACK_TIMEOUT,
				ViewConfiguration.getLongPressTimeout());
		if (touch.action() == Touch.DOWN) {
			main.removeCallbacks(edgeTimeUp);
			if (holdsSides && isInBackStrip(event.getX(), event.getY())) {
				edge.down(touch, EdgeHold.SLOP_SHARE *
						ViewConfiguration.get(getContext())
								.getScaledTouchSlop());
				awaitAndroid(event.getDownTime(), timeout);
				return;
			}
			edge.drop();
		}
		if (!edge.isHolding()) {
			engine.pointer(touch);
			return;
		}
		main.removeCallbacks(edgeTimeUp);
		List<Touch> touches = edge.next(touch,
				event.getEventTime() - event.getDownTime(), timeout);
		if (edge.isHolding()) {
			awaitAndroid(event.getDownTime(), timeout);
		} else {
			handOn(touches);
		}
	}

	// Hands the held touch on once Android's time for it is over.
	private void awaitAndroid(long downTime, long timeout) {
		main.postAtTime(edgeTimeUp, downTime + edge.until(timeout) + 1);
	}

	private void handOn(@NonNull List<Touch> touches) {
		if (touches.isEmpty()) {
			return;
		}
		for (Touch touch : touches) {
			engine.pointer(touch);
		}
		if (handedOn != null) {
			handedOn.heard(edge.isSideways());
		}
	}

	// Only gesture navigation has strips to speak of, from Android 10 on.
	private boolean isInBackStrip(float x, float y) {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(this);
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || insets == null) {
			return false;
		}
		Insets strips = insets.getInsets(
				WindowInsetsCompat.Type.systemGestures());
		return EdgeHold.inStrip(x, y, getWidth(), getHeight(),
				strips.left, strips.right, strips.bottom);
	}

	// A finger that lifts beside others is reported one last time, and then
	// only with the next event of the others, which may rest: it is no
	// longer one of them, but told as the one that lifted.
	@NonNull
	static Touch touch(@NonNull MotionEvent event) {
		int lifted = event.getActionMasked() == MotionEvent.ACTION_POINTER_UP
				? event.getActionIndex()
				: -1;
		int all = event.getPointerCount();
		int count = Math.min(lifted < 0 ? all : all - 1, Touch.MAX_POINTERS);
		float[] pointers = new float[count * 3];
		for (int i = 0, p = 0; p < pointers.length; ++i) {
			if (i != lifted) {
				pointers[p++] = event.getX(i);
				pointers[p++] = event.getY(i);
				pointers[p++] = event.getTouchMajor(i);
			}
		}
		// A palm that Android rejects beside other fingers was no touch.
		boolean told = lifted >= 0 &&
				(event.getFlags() & MotionEvent.FLAG_CANCELED) == 0;
		return new Touch(event.getActionMasked(), pointers, count,
				!told ? null : new float[]{event.getX(lifted),
						event.getY(lifted), event.getTouchMajor(lifted)},
				places(event));
	}

	// Android's axes in the order of Touch.AXES.
	private static final int[] AXES = {MotionEvent.AXIS_X,
			MotionEvent.AXIS_Y, MotionEvent.AXIS_PRESSURE,
			MotionEvent.AXIS_SIZE, MotionEvent.AXIS_TOUCH_MAJOR,
			MotionEvent.AXIS_TOUCH_MINOR, MotionEvent.AXIS_TOOL_MAJOR,
			MotionEvent.AXIS_TOOL_MINOR, MotionEvent.AXIS_ORIENTATION,
			MotionEvent.AXIS_TILT, MotionEvent.AXIS_DISTANCE};

	// What each finger did, the places Android held back since the event
	// before too.
	@NonNull
	private static List<Touch.Place> places(@NonNull MotionEvent event) {
		var places = new ArrayList<Touch.Place>();
		int action = event.getActionMasked();
		int at = event.getActionIndex();
		switch (action) {
			case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
					places.add(place(event, at, -1, Touch.COMES));
			case MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
					places.add(place(event, at, -1,
							(event.getFlags() & MotionEvent.FLAG_CANCELED) != 0
									? Touch.GONE : Touch.GOES));
			case MotionEvent.ACTION_CANCEL -> {
				for (int i = 0; i < event.getPointerCount(); ++i) {
					places.add(place(event, i, -1, Touch.GONE));
				}
			}
			case MotionEvent.ACTION_MOVE -> {
				for (int h = 0; h <= event.getHistorySize(); ++h) {
					int past = h < event.getHistorySize() ? h : -1;
					for (int i = 0; i < event.getPointerCount(); ++i) {
						places.add(place(event, i, past, Touch.THERE));
					}
				}
			}
			default -> {
			}
		}
		return places;
	}

	// Of the pointer at index, at the place held back at past, or now.
	@NonNull
	private static Touch.Place place(@NonNull MotionEvent event, int index,
			int past, int what) {
		var values = new float[AXES.length];
		for (int a = 0; a < AXES.length; ++a) {
			values[a] = past < 0 ? event.getAxisValue(AXES[a], index)
					: event.getHistoricalAxisValue(AXES[a], index, past);
		}
		long millis = past < 0 ? event.getEventTime()
				: event.getHistoricalEventTime(past);
		return new Touch.Place(event.getPointerId(index), what,
				millis * 1000000L, values);
	}

	public void setShader(@NonNull String text, float quality) {
		setShader(text, quality, 0);
	}

	// The runtime starts at runtimeNanos once this replaces what is shown.
	public void setShader(
			@NonNull String text,
			float quality,
			long runtimeNanos) {
		var owner = new TextOwner(text);
		runtimeOwner = owner;
		if (engine.goesOn(owner, quality)) {
			return;
		}
		setReached(0);
		// Thumbnails and quality changes from now on are of this shader.
		int request = engine.request();
		// Converting reads the textures it names from the database.
		if (waiting.getAndSet(() -> prepare(request, text, quality, owner,
				runtimeNanos)) == null) {
			PREPARER.execute(() -> {
				var preparation = waiting.getAndSet(null);
				if (preparation != null) {
					preparation.run();
				}
			});
		}
	}

	// Revisions of one picture, as the shaders set as text are.
	public void setPlan(@NonNull Preparation preparation, float quality) {
		setPlan(preparation, quality, ONE_PICTURE, null);
	}

	// If it fails, what is shown stays only when it is of picture too; see
	// ShaderEngine.setPlan() for earlier.
	public void setPlan(@NonNull Preparation preparation, float quality,
			@NonNull Object picture, @Nullable ShaderEngine.Drawn earlier) {
		runtimeOwner = preparation;
		engine.setPlan(preparation, quality, picture, earlier);
		requestRender();
	}

	// As above; the runtime starts at runtimeNanos once it is shown.
	public void setPlan(@NonNull Preparation preparation, float quality,
			@NonNull Object picture, long runtimeNanos) {
		runtimeOwner = preparation;
		engine.setPlan(engine.request(), preparation, quality,
				ShaderEngine.AS_PREPARED, preparation, runtimeNanos, picture);
		requestRender();
	}

	// A build of a tuning session goes on from the one shown, its runtime
	// too: see ShaderEngine.continuePlan().
	public void continuePlan(@NonNull Preparation preparation, float quality,
			@NonNull Object picture, @NonNull List<Tuning> tunings,
			@Nullable Tuning.Listener heard) {
		engine.continuePlan(preparation, quality, picture, tunings, heard);
		requestRender();
	}

	// Paused, the picture stays at the frame drawn last.
	public void setPaused(boolean paused) {
		this.paused = paused;
		applyStop();
	}

	// Whether something opaque hides the whole picture: it does not run
	// then, and goes on from there once seen, also if paused stayed.
	public void setUnseen(boolean unseen) {
		if (this.unseen != unseen) {
			this.unseen = unseen;
			applyStop();
		}
	}

	/**
	 * While something moves over a picture that draws at fps, one that is
	 * too slow to share the GPU with it stands, and goes on from there. Its
	 * sound costs next to nothing and goes on. What lies over it is told once
	 * that rests.
	 */
	public void yieldTo(boolean moves, int fps) {
		cover.hold(moves);
		boolean yields = moves && (this.yields ||
				isSlow(fps, limit));
		if (this.yields != yields) {
			this.yields = yields;
			applyStop();
		}
	}

	// Of more than 25 ms a frame. One that keeps its limit may be quick; a
	// rate of 0 is none.
	static boolean isSlow(int fps, int limit) {
		return fps > 0 && fps < 40 && (limit == 0 || fps < limit * .9f);
	}

	private void applyStop() {
		applyRenderMode();
		engine.setPaused(stopped(), paused || unseen || held);
	}

	private boolean stopped() {
		return paused || unseen || yields || held;
	}

	/** Let the picture stand, as while the way back is looked at. */
	public void setHeld(boolean held) {
		this.held = held;
		applyStop();
	}

	// While paused: see ShaderEngine.step().
	public void step() {
		engine.step();
	}

	// See ShaderEngine.restart(boolean, boolean) and undoRestart().
	public void restart(boolean again, boolean anyway) {
		engine.restart(again, anyway);
	}

	public void undoRestart() {
		engine.undoRestart();
	}

	// The mode a host asks for is kept for when the view plays again.
	@Override
	public void setRenderMode(int renderMode) {
		requestedRenderMode = renderMode;
		engine.setStands(renderMode == GLSurfaceView.RENDERMODE_WHEN_DIRTY);
		applyRenderMode();
	}

	private void applyRenderMode() {
		super.setRenderMode(renderMode(stopped() || !resumed, limit,
				requestedRenderMode, rests));
		if (rests && isPlaying()) {
			return;
		}
		// Play and a return draw a frame, which says when the next is due.
		main.removeCallbacks(frameDue);
		boolean pace = !rests && paces(stopped(), limit, requestedRenderMode,
				resumed, attached);
		if (!pace) {
			stopPacing();
		} else if (!pacing) {
			pacing = true;
			requestRender();
			long now = now();
			due = Pace.next(now, now, limit);
			schedulePace();
		}
	}

	private void stopPacing() {
		if (pacing) {
			pacing = false;
			Choreographer.getInstance().removeFrameCallback(pace);
		}
	}

	static int renderMode(boolean paused, int limit, int requested,
			boolean rests) {
		return paused || rests || paced(paused, limit, requested)
				? GLSurfaceView.RENDERMODE_WHEN_DIRTY
				: requested;
	}

	static boolean paces(boolean paused, int limit, int requested,
			boolean resumed, boolean attached) {
		return paced(paused, limit, requested) && resumed && attached;
	}

	private static boolean paced(boolean paused, int limit, int requested) {
		return !paused && limit > 0 &&
				requested == GLSurfaceView.RENDERMODE_CONTINUOUSLY;
	}

	// Timed from the display frame, not from when its callback ran, so a
	// late callback does not make the next frame late; 4 ms, a quarter of
	// a 60 Hz frame, early, as display frames do not come exactly evenly.
	private void schedulePace() {
		Choreographer.getInstance().postFrameCallbackDelayed(pace, Math.max(0,
				(due - 4000000L - now()) / 1000000L));
	}

	public void setFit(@Nullable Fit fit) {
		engine.setFit(fit);
	}

	public void watchPasses(@Nullable ShaderEngine.PassWatcher watcher) {
		engine.watchPasses(watcher);
	}

	// null shows the output.
	public void showPass(@Nullable ProjectPath file) {
		engine.showPass(file);
	}

	// Of a pass with several out variables, the one at location.
	public void showPass(@Nullable ProjectPath file, int location) {
		engine.showPass(file, location);
	}

	// ShaderEngine.askValue().
	public void askValue(@Nullable ValueAsk ask,
			@Nullable ShaderEngine.ValueListener listener) {
		engine.askValue(ask, listener);
	}

	public void lookAtVertex(int index) {
		engine.lookAtVertex(index);
	}

	public void pickVertex(float x, float y, float radiusX, float radiusY) {
		engine.pickVertex(x, y, radiusX, radiusY);
	}

	public void setLookView(float scale, float x, float y) {
		engine.setLookView(scale, x, y);
	}

	// After the value of a tuning set with the plan changed.
	public void applyTuning() {
		queueEvent(engine::applyTuning);
		engine.requestRender();
	}

	// The runtime of the shader set last while it is shown, or -1.
	public long getRuntimeNanos() {
		var owner = runtimeOwner;
		return owner != null ? engine.getRuntimeNanos(owner) : -1;
	}

	// Applies to the shader set last, also while it is prepared.
	public void setQuality(float quality) {
		engine.setQuality(quality);
		requestRender();
	}

	@NonNull
	public ShaderEngine getEngine() {
		return engine;
	}

	private void prepare(
			int request,
			@NonNull String text,
			float quality,
			@NonNull Object owner,
			long runtimeNanos) {
		var limits = ProjectLimits.DEFAULT;
		Preparation preparation;
		LegacyShaderConverter.Result conversion = null;
		try {
			var builtins = UniformTable.builtins();
			var files = DatabaseProjectFiles.convert(Database.getInstance(
					getContext()).getDataSource().texture, text, limits,
					builtins.names());
			conversion = files.conversion();
			preparation = Preparation.prepare(files,
					LegacyShaderConverter.SHADER, limits, builtins);
		} catch (RuntimeException e) {
			preparation = new Preparation(null, List.of(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR, Said.of(
					Said.Kind.LOAD_TEXTURES, Said.words(e)),
					null, 0)), List.of(), Map.of());
		} catch (OutOfMemoryError e) {
			preparation = Preparation.noMemory(LegacyShaderConverter.SHADER);
		}
		if (engine.setPlan(request, preparation, quality,
				new Stored(conversion), owner, runtimeNanos, ONE_PICTURE)) {
			requestRender();
		}
	}

	private void init(Context context, int renderMode) {
		cover = new PictureCover(this);
		host = new ContextEngineHost(context, cover);
		engine = new ShaderEngine(host);
		engine.setCompileHint(new MissingSemicolonHint());
		connect();

		// On some devices it's important to setEGLContextClientVersion()
		// even if the docs say it's not used when setEGLContextFactory()
		// is called. Not doing so will crash the app (e.g. on the FP1).
		setEGLContextClientVersion(2);
		// Nothing on the screen is hidden behind anything: no depth buffer.
		setEGLConfigChooser(false);
		setEGLContextFactory(contexts);
		setEGLWindowSurfaceFactory(new SurfaceFactory());
		// Programs take seconds to compile: they stay while the view is
		// paused, unless the system takes the context (onContextCreated).
		setPreserveEGLContextOnPause(true);
		setRenderer(new Renderer() {
			private int warmWidth;
			private int warmHeight;

			@Override
			public void onSurfaceCreated(GL10 gl, EGLConfig config) {
				if (contextVersion > 0) {
					engine.onContextCreated(contextVersion);
				}
			}

			@Override
			public void onSurfaceChanged(GL10 gl, int width, int height) {
				if (warming) {
					warmWidth = width;
					warmHeight = height;
				} else {
					engine.onSurfaceChanged(width, height);
				}
			}

			@Override
			public void onDrawFrame(GL10 gl) {
				if (!warming) {
					engine.drawFrame();
					if (still && !engine.isMaking()) {
						// Pausing waits until this frame is on the surface.
						main.post(stillDrawn);
					}
				} else if (engine.warmUp(warmWidth, warmHeight)) {
					// Unless something else is set until then.
					main.post(() -> {
						if (!engine.isCold()) {
							endWarmUp();
						}
					});
				}
			}
		});
		setRenderMode(renderMode);
	}

	// The engine asks this view for frames.
	private void connect() {
		engine.setRenderRequester(() -> {
			if (warming) {
				// No display makes the unseen surface wait.
				main.postDelayed(this::requestRender, 16);
			} else {
				requestRender();
			}
		});
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
				main.post(() -> setPace(frameRateLimit, fps, rests));
			}

			@Override
			public void onFrameDue(long at) {
				main.post(() -> drawAt(at));
			}

			@Override
			public void onSteady(float perSecond, int held, int of) {
				main.post(() -> {
					if (of == engine.requested() && held == limit) {
						ran(perSecond);
					}
					limitChanged();
				});
			}
		});
	}

	// Main thread. What it came to under the limit in two seconds.
	private void ran(float perSecond) {
		if (!saves) {
			// Only up, as a slow moment is not what it can do.
			full = reached = Math.max(full, perSecond);
		} else if (reached == 0) {
			misses = perSecond < limit * .9f ? misses + 1 : 0;
			quickest = misses > 1 ? Math.max(quickest, perSecond) : perSecond;
			reached = misses < MISSES ? 0 : quickest;
		}
	}

	// GL thread. As GLSurfaceView's own, but during warmUp(), as the picture
	// in front has the holder's surface.
	private class SurfaceFactory implements
			GLSurfaceView.EGLWindowSurfaceFactory {
		@Nullable
		private SurfaceTexture unseen;

		@Override
		public EGLSurface createWindowSurface(EGL10 egl, EGLDisplay display,
				EGLConfig config, Object window) {
			if (warming) {
				unseen = new SurfaceTexture(0);
				unseen.setDefaultBufferSize(1, 1);
				window = unseen;
			}
			try {
				return egl.eglCreateWindowSurface(display, config, window,
						null);
			} catch (IllegalArgumentException e) {
				// It went and nobody was told yet; GLSurfaceView knows null.
				Log.e("ShaderView", "eglCreateWindowSurface", e);
				return null;
			}
		}

		@Override
		public void destroySurface(EGL10 egl, EGLDisplay display,
				EGLSurface surface) {
			egl.eglDestroySurface(display, surface);
			if (unseen != null) {
				unseen.release();
				unseen = null;
			}
		}
	}

	private class ContextFactory implements GLSurfaceView.EGLContextFactory {
		// GL thread. The context there is, and what it was made with.
		@Nullable
		private EGLContext context;
		private EGL10 egl;
		private EGLDisplay display;
		private EGLConfig config;

		// While paused, when the context has no surface: with one nobody
		// sees, as not every device can without.
		void use(@NonNull Runnable task) {
			if (context == null) {
				return;
			}
			var unseen = new SurfaceTexture(0);
			unseen.setDefaultBufferSize(1, 1);
			var surface = egl.eglCreateWindowSurface(display, config, unseen,
					null);
			if (surface != null && surface != EGL10.EGL_NO_SURFACE) {
				if (egl.eglMakeCurrent(display, surface, surface, context)) {
					task.run();
				}
				egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE,
						EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
				egl.eglDestroySurface(display, surface);
			}
			unseen.release();
		}

		@Override
		public EGLContext createContext(EGL10 egl, EGLDisplay display,
				EGLConfig eglConfig) {
			this.egl = egl;
			this.display = display;
			config = eglConfig;
			return context = create(egl, display, eglConfig);
		}

		private EGLContext create(EGL10 egl, EGLDisplay display,
				EGLConfig eglConfig) {
			EGLContext before = lasting != null ? lasting.take(egl) : null;
			if (before != null) {
				contextVersion = 0;
				return before;
			}
			int EGL_CONTEXT_CLIENT_VERSION = 0x3098;
			EGLContext context = egl.eglCreateContext(display, eglConfig,
					EGL10.EGL_NO_CONTEXT, new int[]{
							EGL_CONTEXT_CLIENT_VERSION,
							3,
							EGL10.EGL_NONE
					});
			if (context != null && context != EGL10.EGL_NO_CONTEXT &&
					context.getGL() != null) {
				contextVersion = 3;
				return context;
			}
			contextVersion = 2;
			return egl.eglCreateContext(display, eglConfig,
					EGL10.EGL_NO_CONTEXT, new int[]{
							EGL_CONTEXT_CLIENT_VERSION,
							2,
							EGL10.EGL_NONE
					});
		}

		@Override
		public void destroyContext(EGL10 egl, EGLDisplay display,
				EGLContext context) {
			this.context = null;
			if (!goes || lasting == null ||
					!lasting.keep(egl, display, context)) {
				egl.eglDestroyContext(display, context);
			}
		}
	}
}
