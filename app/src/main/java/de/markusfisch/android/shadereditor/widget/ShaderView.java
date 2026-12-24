package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.opengl.EGL14;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.SurfaceHolder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.opengles.GL10;

import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.opengl.Fit;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.Touch;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.DatabaseProjectFiles;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;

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

	// What shaders set as text, and plans set without a picture, are
	// revisions of: one that fails keeps what is shown.
	private static final Object ONE_PICTURE = new Object();
	private static final ExecutorService PREPARER =
			Executors.newSingleThreadExecutor(runnable -> {
				var thread = new Thread(runnable, "ShaderPreparer");
				thread.setDaemon(true);
				return thread;
			});

	// The newest shader request that waits to be prepared.
	private final AtomicReference<Runnable> waiting = new AtomicReference<>();
	private ShaderEngine engine;
	// What the runtime of the shader set last belongs to.
	@Nullable
	private volatile Object runtimeOwner;
	// Written by the context factory on the GL thread.
	private int contextVersion = 2;
	// Whether the host asks for no frames by itself, to save power.
	private boolean stands;
	private boolean paused;
	// Frames a second, 0 for as fast as the screen: what the user chose,
	// and what the file that runs says.
	private int frameRateLimit;
	private int fileLimit;
	// Whether frames come only when one is due (ShaderEngine.Pacer).
	private boolean rests;
	private boolean resumed = true;
	// Whether there is a surface, so the GL thread's context is current.
	private boolean surface;
	// Not attached only after it was detached: the wallpaper's view is
	// never in a window.
	private boolean attached = true;
	private final DisplayFrames frames = new DisplayFrames(this::requestRender);
	// Not post(): the wallpaper's view is never in a window.
	private final Handler main = new Handler(Looper.getMainLooper());
	private final Runnable frameDue = this::drawOnChange;

	public ShaderView(Context context) {
		super(context);
		init(context);
	}

	public ShaderView(Context context, AttributeSet attrs) {
		super(context, attrs);
		init(context);
	}

	@Override
	public void onPause() {
		// Queued events run before the GL thread pauses, while the last
		// frame is still there.
		queueEvent(engine::answerThumbnails);
		keepState();
		super.onPause();
		engine.onContextLost();
		resumed = false;
		applyFrames();
	}

	@Override
	public void surfaceCreated(SurfaceHolder holder) {
		surface = true;
		super.surfaceCreated(holder);
		applyFrames();
	}

	// An activity's surface goes before its view pauses, as it stops.
	@Override
	public void surfaceDestroyed(SurfaceHolder holder) {
		keepState();
		surface = false;
		applyFrames();
		super.surfaceDestroyed(holder);
	}

	// Run on the GL thread before what pauses it or takes its surface.
	private void keepState() {
		if (surface) {
			queueEvent(engine::keepState);
		}
	}

	@Override
	public void onResume() {
		super.onResume();
		resumed = true;
		applyFrames();
	}

	// timeDelta and frameRate say what really happens. Main thread.
	public void setFrameRateLimit(int limit) {
		setPace(Math.max(0, limit), fileLimit, rests);
	}

	private void setPace(int user, int file, boolean rests) {
		int before = limit(frameRateLimit, fileLimit);
		frameRateLimit = user;
		fileLimit = file;
		this.rests = rests;
		if (limit(user, file) != before) {
			// The rate it tells was of the limit before.
			engine.paceChanged(limit(user, file));
		}
		applyFrames();
		if (limit(user, file) != before) {
			// The frame that waited may have been for a change.
			drawOnChange();
		}
	}

	// Main thread. Draws what rests, when the limit allows; also while the
	// host asks for no frames by itself, as a wallpaper on a low battery:
	// what rests costs next to nothing, and a clock must not be wrong.
	private void drawOnChange() {
		if (!rests || !isPlaying()) {
			return;
		}
		if (limit(frameRateLimit, fileLimit) == 0) {
			requestRender();
		} else {
			frames.next();
		}
	}

	// Main thread. One that is not over waits in place of the one before.
	private void drawAt(long at) {
		long wait = at - System.nanoTime();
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

	private boolean isPlaying() {
		return !paused && resumed && attached && surface;
	}

	/**
	 * Return the limit that holds: what the user chose, higher or lower than
	 * what the file says, else the file's; 0 is none.
	 */
	public static int limit(int chosen, int file) {
		return chosen > 0 ? chosen : file;
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		engine.onAttached();
		attached = true;
		applyFrames();
	}

	@Override
	protected void onDetachedFromWindow() {
		super.onDetachedFromWindow();
		waiting.set(null);
		engine.onDetached();
		// A detached view asks for no frames, nor keeps its callback,
		// which would keep the view.
		attached = false;
		applyFrames();
	}

	// Click handling is implemented in the engine.
	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(MotionEvent event) {
		pointer(event);
		if (event.getActionMasked() == MotionEvent.ACTION_DOWN &&
				engine.hearsTouch()) {
			requestUnbufferedDispatch(event);
		}
		return true;
	}

	public void pointer(@NonNull MotionEvent event) {
		int count = Math.min(event.getPointerCount(), Touch.MAX_POINTERS);
		float[] pointers = new float[count * 3];
		for (int i = 0, p = 0; i < count; ++i) {
			pointers[p++] = event.getX(i);
			pointers[p++] = event.getY(i);
			pointers[p++] = event.getTouchMajor(i);
		}
		engine.pointer(new Touch(event.getActionMasked(), pointers, count));
	}

	public void setShader(@NonNull String text, float quality) {
		setShader(text, quality, 0);
	}

	// The runtime starts at runtimeNanos once this replaces what is shown.
	public void setShader(
			@NonNull String text,
			float quality,
			long runtimeNanos) {
		var owner = new Object();
		runtimeOwner = owner;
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
		applyFrames();
		engine.setPaused(paused);
	}

	// While paused: see ShaderEngine.step().
	public void step() {
		engine.step();
	}

	public void restart() {
		engine.restart();
	}

	// With it the host asks for no frames by itself: one is drawn only when
	// something asks for it.
	public void setStands(boolean stands) {
		this.stands = stands;
		engine.setStands(stands);
		applyFrames();
	}

	private void applyFrames() {
		if (!isPlaying()) {
			frames.stop();
		} else {
			frames.run(limit(frameRateLimit, fileLimit), !rests && !stands);
		}
		if (!rests || !isPlaying()) {
			// Play and a return draw a frame, which says when the next is due.
			main.removeCallbacks(frameDue);
		}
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

	// After the value of a tuning set with the plan changed.
	public void applyTuning() {
		queueEvent(engine::applyTuning);
		requestRender();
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
			preparation = new Preparation(null, List.of(ProjectDiagnostic.error(
					"Cannot load the textures: " + e.getMessage())),
					List.of(), Map.of());
		} catch (OutOfMemoryError e) {
			preparation = Preparation.noMemory(LegacyShaderConverter.SHADER);
		}
		if (engine.setPlan(request, preparation, quality,
				new Stored(conversion), owner, runtimeNanos, ONE_PICTURE)) {
			requestRender();
		}
	}

	private void init(Context context) {
		engine = new ShaderEngine(new ContextEngineHost(context));
		engine.setRenderRequester(this::requestRender);
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
				main.post(() -> setPace(frameRateLimit, fps, rests));
			}

			@Override
			public void onFrameDue(long at) {
				main.post(() -> drawAt(at));
			}
		});
		engine.setCompileHint(new MissingSemicolonHint());

		// On some devices it's important to setEGLContextClientVersion()
		// even if the docs say it's not used when setEGLContextFactory()
		// is called. Not doing so will crash the app (e.g. on the FP1).
		setEGLContextClientVersion(2);
		// Nothing on the screen is hidden behind anything: no depth buffer.
		setEGLConfigChooser(false);
		setEGLContextFactory(new ContextFactory());
		setRenderer(new Renderer() {
			@Override
			public void onSurfaceCreated(GL10 gl, EGLConfig config) {
				engine.onContextCreated(contextVersion);
				// Frames come as the display shows them: of two that wait it
				// takes the newer. With an interval it shows both in turn,
				// and after one slow frame all are late for good.
				EGL14.eglSwapInterval(EGL14.eglGetCurrentDisplay(), 0);
			}

			@Override
			public void onSurfaceChanged(GL10 gl, int width, int height) {
				engine.onSurfaceChanged(width, height);
			}

			@Override
			public void onDrawFrame(GL10 gl) {
				engine.drawFrame(frames.startedAt());
				// Handed over when it is done: else one that is still drawn
				// replaces the one that waits to be shown.
				GLES20.glFinish();
			}
		});
		setRenderMode(RENDERMODE_WHEN_DIRTY);
	}

	private class ContextFactory implements GLSurfaceView.EGLContextFactory {
		@Override
		public EGLContext createContext(EGL10 egl, EGLDisplay display,
				EGLConfig eglConfig) {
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
			egl.eglDestroyContext(display, context);
		}
	}
}
