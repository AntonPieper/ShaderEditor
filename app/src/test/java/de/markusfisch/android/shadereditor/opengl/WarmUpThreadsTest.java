package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.SurfaceTexture;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Looper;
import android.view.SurfaceHolder;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.MediaCodecInfoBuilder;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGL11;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;
import javax.microedition.khronos.opengles.GL;
import javax.microedition.khronos.opengles.GL10;

import de.markusfisch.android.shadereditor.film.ExactFilm;
import de.markusfisch.android.shadereditor.film.Film;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// ShaderView.warmUp() and startExactFilm() on GLSurfaceView's own GL thread,
// over a fake EGL.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, application = Application.class,
		shadows = {WarmUpThreadsTest.FakeEgl.class,
				WarmUpThreadsTest.Driver.class,
				WarmUpThreadsTest.Encoders.class,
				WarmUpThreadsTest.NoContext.class,
				WarmUpThreadsTest.Pauses.class})
public class WarmUpThreadsTest {
	// Only what never comes takes this long.
	private static final long SECONDS = 60;

	// Robolectric's own leaves onPause() and onResume() empty.
	@Implements(android.opengl.GLSurfaceView.class)
	public static class Pauses extends
			org.robolectric.shadows.ShadowSurfaceView {
	}

	// Android 6 asks GL for the renderer, and Android how many contexts there
	// may be.
	@Implements(className = "android.opengl.GLSurfaceView$GLThreadManager",
			isInAndroidSdk = false)
	public static class Driver {
		@RealObject
		private Object real;

		@Implementation(maxSdk = 23)
		protected void checkGLDriver(GL10 gl) {
		}

		// As every phone says.
		@Implementation(maxSdk = 23)
		protected void checkGLESVersion() {
			ReflectionHelpers.setField(real, "mMultipleGLESContextsAllowed",
					true);
		}
	}

	// A device with these alone, which notes when a film asks for one.
	@Implements(MediaCodecList.class)
	public static class Encoders {
		static volatile Runnable onAsked;
		static volatile MediaCodecInfo[] all = {};

		@Implementation
		protected void __constructor__(int kind) {
		}

		@Implementation
		protected MediaCodecInfo[] getCodecInfos() {
			onAsked.run();
			return all;
		}

		// Android 6 asks it for each encoder's sizes.
		@Implementation
		protected static Map<String, Object> getGlobalSettings() {
			return Map.of();
		}
	}

	// For a film of its own; Robolectric's is only half a one.
	@Implements(value = SoundContext.Egl.class, isInAndroidSdk = false)
	public static class NoContext {
		@Implementation
		protected int open() {
			return 0;
		}
	}

	// All of GLSurfaceView but where it asks Android for EGL.
	@Implements(className = "android.opengl.GLSurfaceView$EglHelper",
			isInAndroidSdk = false)
	public static class FakeEgl {
		static EGL10 egl;
		static EGLDisplay display;
		static EGLConfig config;
		static ShaderView view;
		@RealObject
		private Object real;

		@Implementation
		protected void start() {
			ReflectionHelpers.setField(real, "mEgl", egl);
			ReflectionHelpers.setField(real, "mEglDisplay", display);
			ReflectionHelpers.setField(real, "mEglConfig", config);
			ReflectionHelpers.setField(real, "mEglSurface", null);
			ReflectionHelpers.setField(view, "contextVersion", 3);
		}

		@Implementation
		protected GL createGL() {
			return null;
		}
	}

	private static final class Display extends EGLDisplay {
	}

	private static final class Conf extends EGLConfig {
	}

	private static final class Surf extends EGLSurface {
		boolean unseen;
	}

	private final Display display = made(Display.class);
	private final Conf config = made(Conf.class);
	private final AtomicInteger swapsUnseen = new AtomicInteger();
	private final AtomicInteger swapsSeen = new AtomicInteger();
	private final AtomicInteger surfaces = new AtomicInteger();
	private volatile int unseenError = EGL10.EGL_SUCCESS;
	private volatile int error = EGL10.EGL_SUCCESS;
	private volatile boolean refuseUnseen;

	// The process's own. It may be older than the shadows here, and hold the
	// GL thread of a test before, so each test gets another.
	private Object manager;

	private final Gpu gpu = new Gpu();
	private ShaderView view;
	private ShaderEngine engine;
	private SurfaceHolder holder;

	// Compiling waits for the latch, if any.
	private static final class Gpu extends FakeGlDevice {
		volatile CountDownLatch compiling;
		final CountDownLatch entered = new CountDownLatch(1);
		volatile boolean asked;
		volatile boolean ready = true;

		@Override
		GlProgramBuildResult finishProgram(@androidx.annotation.NonNull
				Started started) {
			var wait = compiling;
			if (wait != null) {
				entered.countDown();
				try {
					wait.await();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
			beingMade.remove(started);
			return super.finishProgram(started);
		}

		@Override
		boolean isMade(@androidx.annotation.NonNull Started started) {
			asked = true;
			return ready;
		}
	}

	@Before
	public void start() throws ClassNotFoundException {
		manager = ReflectionHelpers.getStaticField(
				android.opengl.GLSurfaceView.class, "sGLThreadManager");
		manager(ReflectionHelpers.callConstructor(Class.forName(
				"android.opengl.GLSurfaceView$GLThreadManager")));
		FakeEgl.egl = (EGL10) Proxy.newProxyInstance(
				EGL10.class.getClassLoader(), new Class<?>[]{EGL11.class},
				(proxy, method, args) -> egl(method, args));
		view();
	}

	private Object egl(java.lang.reflect.Method method, Object[] args) {
		return switch (method.getName()) {
			case "eglGetDisplay" -> display;
			case "eglCreateWindowSurface" -> {
				var surface = made(Surf.class);
				surface.unseen = args[2] instanceof SurfaceTexture;
				if (surface.unseen && refuseUnseen) {
					error = EGL10.EGL_BAD_ALLOC;
					yield null;
				}
				surfaces.incrementAndGet();
				yield surface;
			}
			case "eglDestroySurface" -> {
				surfaces.decrementAndGet();
				yield true;
			}
			case "eglSwapBuffers" -> {
				boolean unseen = ((Surf) args[1]).unseen;
				(unseen ? swapsUnseen : swapsSeen).incrementAndGet();
				error = unseen ? unseenError : EGL10.EGL_SUCCESS;
				yield error == EGL10.EGL_SUCCESS;
			}
			case "eglGetError" -> error;
			default -> method.getReturnType() == boolean.class
					? (Object) true : null;
		};
	}

	private void view() {
		view = new ShaderView(RuntimeEnvironment.getApplication());
		FakeEgl.view = view;
		FakeEgl.display = display;
		FakeEgl.config = config;
		holder = view.getHolder();
		engine(Builder.IN_PLACE);
		view.onPause();
	}

	private void engine(Builder builder) {
		engine = new ShaderEngine(ReflectionHelpers.getField(view, "host"),
				gpu, builder);
		ReflectionHelpers.setField(view, "engine", engine);
		ReflectionHelpers.callInstanceMethod(ShaderView.class, view,
				"connect");
	}

	@After
	public void end() {
		Encoders.all = new MediaCodecInfo[0];
		if (gpu.compiling != null) {
			gpu.compiling.countDown();
		}
		gpu.ready = true;
		ReflectionHelpers.callInstanceMethod(ReflectionHelpers.getField(view,
				"mGLThread"), "requestExitAndWait");
		manager(manager);
	}

	private static void manager(Object manager) {
		ReflectionHelpers.setStaticField(android.opengl.GLSurfaceView.class,
				"sGLThreadManager", manager);
	}

	private void surface() {
		view.surfaceCreated(holder);
		view.surfaceChanged(holder, 1, 8, 4);
	}

	private void set(String text) {
		view.setPlan(prepare("main.frag", lines(
				"uniform float time; // " + text,
				"void main() { gl_FragColor = vec4(time); }")), 1f);
	}

	@Test
	public void itEndsByItselfAndTheUnlockDraws() {
		surface();
		set("");
		view.warmUp();
		ended();
		assertEquals(0, surfaces.get());
		assertEquals(0, gpu.draws.size());
		int programs = gpu.programs.size();
		assertTrue(programs > 0);
		view.onResume();
		draws();
		assertEquals(programs, gpu.programs.size());
	}

	// The GL thread is still busy as a film is asked for. That begins once the
	// view has handed on what it keeps; where it cannot, the view goes on.
	@Test
	public void aFilmBeginsBehindTheLastStateOfTheView() {
		surface();
		set("");
		view.onResume();
		draws();
		engine.setAudible(true);
		var asked = new AtomicInteger();
		var busy = new AtomicBoolean(true);
		var kept = new AtomicBoolean();
		Encoders.onAsked = () -> {
			// Hidden is what it is once the GL thread did all it was told,
			// at last to keep the state.
			kept.set(!busy.get() && ReflectionHelpers.<Boolean>getField(
					engine, "hidden"));
			asked.incrementAndGet();
		};
		var main = Thread.currentThread();
		view.queueEvent(() -> {
			// Until the main thread waits for it, or did not.
			while (main.getState() != Thread.State.WAITING &&
					asked.get() == 0) {
				Thread.yield();
			}
			busy.set(false);
		});
		assertFalse(view.startExactFilm("film", new ExactFilm.Shot(30, 1, 1,
				new ExactRun.Start(0, 0, 0)), new ExactFilm.Listener() {
			@Override
			public void onPicture(int drawn, int all) {
			}

			@Override
			public void onBegun() {
			}

			@Override
			public void onEnded(File film, Film.Problem problem) {
				throw new AssertionError("there was none");
			}
		}));
		assertEquals(1, asked.get());
		assertTrue(kept.get());
		assertTrue(engine.isAudible());
		draws();
	}

	private static final class Ended implements ExactFilm.Listener {
		int times;
		File film;
		Film.Problem problem;

		@Override
		public void onPicture(int drawn, int all) {
		}

		@Override
		public void onBegun() {
		}

		@Override
		public void onEnded(File film, Film.Problem problem) {
			++times;
			this.film = film;
			this.problem = problem;
		}
	}

	// Plays for a moment, with a finger down.
	private Played played() {
		var begun = new ArrayList<Boolean>();
		view.startPlay(60, begun::add);
		onMain("the play begins", () -> !begun.isEmpty());
		assertEquals(List.of(true), begun);
		Played played = ReflectionHelpers.<AtomicReference<Played>>getField(
				view, "played").get();
		engine.pointer(new Touch(Touch.DOWN, new float[]{1, 1, 0}, 1, null,
				List.of()));
		// The one it begins behind, and one more.
		onMain("the play has a picture", () -> played.again(30).size() > 1);
		assertFalse(isForgotten(played));
		return played;
	}

	private void onMain(String what, Now done) {
		until(what, () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			return done.is();
		});
	}

	private static boolean isForgotten(Played played) {
		return played.shader == null && ReflectionHelpers.<Map<?, ?>>getField(
				played.log, "channels").isEmpty();
	}

	private void plays() {
		surface();
		set("");
		view.onResume();
		draws();
	}

	@Test
	public void whatIsPlayedIsForgottenWhereNoFilmFollows() {
		plays();
		for (Runnable end : List.<Runnable>of(view::dropPlay,
				() -> view.surfaceChanged(holder, 1, 4, 8),
				() -> view.surfaceDestroyed(holder), view::onPause)) {
			view.onPause();
			surface();
			view.onResume();
			draws();
			var played = played();
			end.run();
			until("it is forgotten", () -> isForgotten(played));
			assertFalse(view.startPlayedFilm("film", 30, new Ended()));
		}
	}

	@Test
	public void withoutAnEncoderThePlayIsForgottenAndTheViewGoesOn() {
		plays();
		Encoders.onAsked = () -> {
		};
		var played = played();
		var ended = new Ended();
		assertFalse(view.startPlayedFilm("film", 30, ended));
		assertTrue(isForgotten(played));
		assertEquals(0, ended.times);
		draws();
	}

	// No place for it, and no context to draw it in. FilmEndsTest has that
	// each other way to end is said too, ExactFilmTest one that is given up.
	@Test
	public void howeverThePlayedFilmEndsThePlayIsForgotten()
			throws IOException {
		plays();
		Encoders.onAsked = () -> {
		};
		Encoders.all = new MediaCodecInfo[]{avc()};
		// A film is not smaller than 160.
		view.layout(0, 0, 320, 640);
		var films = new File(RuntimeEnvironment.getApplication()
				.getFilesDir(), "film");
		for (var why : List.of(Film.Problem.SPACE, Film.Problem.SHADER)) {
			var played = played();
			var ended = new Ended();
			if (why == Film.Problem.SPACE) {
				// Nothing can be written below a file.
				assertTrue(!films.exists() || films.delete());
				assertTrue(films.createNewFile());
			}
			assertTrue("" + why, view.startPlayedFilm("film", 30, ended));
			onMain("the film ends", () -> ended.times > 0);
			if (why == Film.Problem.SPACE) {
				assertTrue(films.delete());
			}
			assertEquals(why, ended.problem);
			assertNull(ended.film);
			assertTrue(isForgotten(played));
			draws();
			assertEquals(1, ended.times);
		}
	}

	// fps 0: no gap is one.
	@Test
	public void aFilmWithoutAGapIsTheOneOfTheScreen() throws IOException {
		endsWithTheFilmOfTheScreen(0);
	}

	// Here as there is no context to draw it in.
	@Test
	public void whereTheSmoothFilmFailsTheOneOfTheScreenStays()
			throws IOException {
		endsWithTheFilmOfTheScreen(10000);
	}

	private void endsWithTheFilmOfTheScreen(int fps) throws IOException {
		plays();
		Encoders.onAsked = () -> {
		};
		Encoders.all = new MediaCodecInfo[]{avc()};
		view.layout(0, 0, 320, 640);
		var ended = new Ended();
		assertTrue(view.startSmoothFilm("film", fps, ended));
		Film film = ReflectionHelpers.getField(view, "film");
		AtomicReference<Played> its = ReflectionHelpers.getField(view,
				"played");
		onMain("it plays", () -> its.get() != null &&
				its.get().again(10000).size() > 10 &&
				its.get().lacks(fps) == fps > 0);
		var played = its.get();
		// Longer than the film, which may end with what rested until then.
		assertTrue(played.log.holds(System.nanoTime() + Film.LONGEST));
		assertEquals(fps > 0, played.lacks(fps));
		// Only the test says how that one ends, whose encoder is none here.
		ReflectionHelpers.setField(film, "over", true);
		view.endFilm();
		var ending = new CountDownLatch(1);
		view.queueEvent(ending::countDown);
		until("nothing is written down", () -> ending.getCount() == 0);
		int had = played.again(0).size();
		draws();
		assertEquals(had, played.again(0).size());
		var whole = new File(RuntimeEnvironment.getApplication()
				.getFilesDir(), "whole/film.mp4");
		assertTrue(whole.getParentFile().mkdirs());
		Files.write(whole.toPath(), new byte[]{1, 2, 3});
		Film.Listener listener = ReflectionHelpers.getField(film, "listener");
		listener.onEnded(whole, null);
		// At once without a gap.
		assertEquals(fps > 0 ? 0 : 1, ended.times);
		onMain("it ends", () -> ended.times > 0);
		assertEquals(whole, ended.film);
		assertNull(ended.problem);
		assertArrayEquals(new byte[]{1, 2, 3},
				Files.readAllBytes(whole.toPath()));
		assertTrue(isForgotten(played));
		draws();
		assertEquals(1, ended.times);
	}

	// The encoder fails while the GL thread is about to play.
	@Test
	public void aPlayThatBeginsAfterItsFilmEndedIsLetGo() {
		plays();
		Encoders.onAsked = () -> {
		};
		Encoders.all = new MediaCodecInfo[]{avc()};
		view.layout(0, 0, 320, 640);
		var goesOn = new CountDownLatch(1);
		var stands = new CountDownLatch(1);
		view.queueEvent(() -> {
			stands.countDown();
			try {
				goesOn.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		until("the GL thread stands", () -> stands.getCount() == 0);
		var ended = new Ended();
		assertTrue(view.startSmoothFilm("film", 30, ended));
		Film film = ReflectionHelpers.getField(view, "film");
		List<?> queued = ReflectionHelpers.getField(ReflectionHelpers
				.getField(view, "mGLThread"), "mEventQueue");
		until("its begin is queued", () -> !queued.isEmpty());
		Film.Listener listener = ReflectionHelpers.getField(film, "listener");
		listener.onEnded(null, Film.Problem.FAILED);
		var begun = new CountDownLatch(1);
		view.queueEvent(begun::countDown);
		goesOn.countDown();
		until("it began", () -> begun.getCount() == 0);
		assertEquals(Film.Problem.FAILED, ended.problem);
		assertNull(ReflectionHelpers.<AtomicReference<Played>>getField(view,
				"played").get());
	}

	// While a picture is drawn, and not once that is done.
	@Test
	public void aPictureIsWantedFromWhenAControlIsSet() {
		plays();
		var goesOn = new CountDownLatch(1);
		var stands = new CountDownLatch(1);
		view.queueEvent(() -> {
			stands.countDown();
			try {
				goesOn.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		until("the GL thread stands", () -> stands.getCount() == 0);
		Object engine = ReflectionHelpers.getField(view, "engine");
		AtomicInteger asks = ReflectionHelpers.getField(engine, "asks");
		int before = asks.get();
		view.applyTuning();
		int after = asks.get();
		goesOn.countDown();
		assertEquals(before + 1, after);
		draws();
	}

	private static MediaCodecInfo avc() {
		var format = MediaFormat.createVideoFormat(
				MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1920);
		return MediaCodecInfoBuilder.newBuilder().setName("avc")
				.setIsEncoder(true).setCapabilities(MediaCodecInfoBuilder
						.CodecCapabilitiesBuilder.newBuilder()
						.setMediaFormat(format).setIsEncoder(true)
						.setColorFormats(new int[]{MediaCodecInfo
								.CodecCapabilities.COLOR_FormatSurface})
						.setProfileLevels(new MediaCodecInfo
								.CodecProfileLevel[0])
						.build())
				.build();
	}

	// The unseen surface fails once; the seen one is fine.
	@Test
	public void afterABadUnseenSurfaceTheUnlockDraws() {
		unseenError = EGL10.EGL_BAD_ALLOC;
		surface();
		set("");
		view.warmUp();
		until("swapped", () -> swapsUnseen.get() > 0);
		view.onResume();
		draws();
	}

	@Test
	public void afterARefusedUnseenSurfaceTheUnlockDraws() {
		refuseUnseen = true;
		surface();
		set("");
		view.warmUp();
		until("refused", () -> error == EGL10.EGL_BAD_ALLOC);
		view.onResume();
		draws();
	}

	@Test
	public void aLostContextInTheMidstOfItDraws() {
		unseenError = EGL11.EGL_CONTEXT_LOST;
		surface();
		set("");
		view.warmUp();
		until("swapped", () -> swapsUnseen.get() > 0);
		view.onResume();
		draws();
	}

	@Test
	public void theSurfaceGoesAndComesInTheMidstOfIt() {
		surface();
		// Nothing is set yet: it waits.
		view.warmUp();
		until("swapped", () -> swapsUnseen.get() > 0);
		view.surfaceDestroyed(holder);
		assertEquals(0, surfaces.get());
		surface();
		set("");
		ended();
		assertEquals(0, surfaces.get());
		view.onResume();
		draws();
	}

	// Where no second context compiles, the main thread waits for the program
	// the GL thread is at.
	@Test
	public void anUnlockWhileTheGlThreadCompilesDraws() throws Exception {
		engine(Builder.BETWEEN_FRAMES);
		gpu.compiling = new CountDownLatch(1);
		surface();
		set("");
		view.warmUp();
		assertTrue(gpu.entered.await(SECONDS, TimeUnit.SECONDS));
		var resumed = new CountDownLatch(1);
		var main = new Thread(() -> {
			ReflectionHelpers.callInstanceMethod(ShaderView.class, view,
					"endWarmUp");
			resumed.countDown();
		});
		main.start();
		gpu.compiling.countDown();
		assertTrue(resumed.await(SECONDS, TimeUnit.SECONDS));
		view.onResume();
		draws();
	}

	// Nothing else holds back the frames in which a driver is asked whether
	// a program is made.
	@Test
	public void askingTheDriverWaitsBetweenFrames() throws Exception {
		engine(Builder.BETWEEN_FRAMES);
		gpu.tellsWhenMade = true;
		gpu.ready = false;
		surface();
		set("");
		view.warmUp();
		until("asked", () -> gpu.asked);
		for (int i = 0; i < 100; ++i) {
			var ran = new CountDownLatch(1);
			view.queueEvent(ran::countDown);
			assertTrue(ran.await(SECONDS, TimeUnit.SECONDS));
		}
		assertTrue("" + swapsUnseen.get(), swapsUnseen.get() <= 3);
		view.onResume();
	}

	// The programs are made beside the GL thread: nobody waits.
	@Test
	public void anUnlockWhileProgramsAreMadeGoesOnFromThere() {
		var link = new java.util.concurrent.atomic.AtomicReference<Runnable>();
		engine((made, version, told) -> link.set(() -> {
			made.run(false);
			told.run();
		}));
		surface();
		set("");
		view.warmUp();
		until("built", () -> link.get() != null);
		view.onResume();
		assertEquals(0, gpu.draws.size());
		link.get().run();
		draws();
	}

	private interface Now {
		boolean is();
	}

	private static void until(String what, Now now) {
		long end = System.nanoTime() +
				TimeUnit.SECONDS.toNanos(SECONDS);
		while (!now.is()) {
			assertTrue("never " + what, System.nanoTime() < end);
			Thread.yield();
		}
	}

	private void ended() {
		until("made ready", () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			return !ReflectionHelpers.<Boolean>getField(view, "warming");
		});
	}

	private void draws() {
		assertFalse(ReflectionHelpers.<Boolean>getField(view, "warming"));
		int swaps = swapsSeen.get();
		long end = System.nanoTime() +
				TimeUnit.SECONDS.toNanos(SECONDS);
		while (System.nanoTime() < end && (swapsSeen.get() == swaps ||
				gpu.draws.isEmpty())) {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			Thread.yield();
		}
		assertTrue("nothing draws after the unlock",
				swapsSeen.get() > swaps && !gpu.draws.isEmpty());
	}

	private static <T> T made(Class<T> type) {
		try {
			Class<?> maker = Class.forName("sun.misc.Unsafe");
			Field only = maker.getDeclaredField("theUnsafe");
			only.setAccessible(true);
			return type.cast(maker.getMethod("allocateInstance", Class.class)
					.invoke(only.get(null), type));
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}
}
