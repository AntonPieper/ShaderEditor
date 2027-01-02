package de.markusfisch.android.shadereditor;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.ViewGroup;

import androidx.core.content.FileProvider;

import org.junit.rules.ExternalResource;
import org.robolectric.Robolectric;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import de.markusfisch.android.shadereditor.activity.managers.LibraryAdd;
import de.markusfisch.android.shadereditor.activity.managers.NothingOpen;
import de.markusfisch.android.shadereditor.activity.managers.OpenItem;
import de.markusfisch.android.shadereditor.activity.managers.ProjectFile;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The screens of a test and the engines of the wallpaper, ended with it. All
// tests of an Android version run in one process: a screen left alive stays in
// memory until the last of them, as Android keeps every list it shows, and an
// engine is still one of the service's, which asks it in a later test.
public final class Screens extends ExternalResource {
	private final List<ActivityController<?>> built = new ArrayList<>();
	private static final List<Object> held = new ArrayList<>();

	public <T extends Activity> ActivityController<T> build(Class<T> type) {
		return build(type, null);
	}

	public <T extends Activity> ActivityController<T> build(Class<T> type,
			Intent intent) {
		ActivityController<T> screen = Robolectric.buildActivity(type, intent);
		built.add(screen);
		return screen;
	}

	// Text as large as the font scale says, as up to Android 13: from 14 on
	// large text grows less, which would hide what a phone before cuts.
	// Before the font scale is set; hand the answer back after the test.
	public static float growTextLinearly() {
		float curves = ReflectionHelpers.getStaticField(curvesFactory(),
				CURVES_FROM);
		ReflectionHelpers.setStaticField(curvesFactory(), CURVES_FROM,
				Float.MAX_VALUE);
		return curves;
	}

	public static void growTextAsBefore(Object curves) {
		ReflectionHelpers.setStaticField(curvesFactory(), CURVES_FROM, curves);
	}

	private static final String CURVES_FROM = "sMinScaleBeforeCurvesApplied";

	private static Class<?> curvesFactory() {
		return ReflectionHelpers.loadClass(Screens.class.getClassLoader(),
				"android.content.res.FontScaleConverterFactory");
	}

	// The first start moves the database's shader to a file on a thread,
	// then opens that file, which takes the focus and may say a message: a
	// test that acts before this has all of it arrive in its middle.
	public static void awaitFirstFile(ActivityController<?> screen) {
		until(() -> "the first file is open; " + answer(library(screen)),
				() -> ReflectionHelpers.getField(library(screen), "open")
						instanceof ProjectFile);
	}

	/**
	 * Take "Building" off the bar, as once the picture is built: no GL runs
	 * here, so no build ends by itself. Nothing else follows, as the first
	 * picture's Full screen would.
	 */
	public static void built(ActivityController<?> screen) {
		ShaderEngine engine = ((ShaderView) screen.get()
				.findViewById(R.id.preview)).getEngine();
		// The plan of what just opened may still be on its way.
		until("a build was asked for", () -> engine.requested() > 0);
		ReflectionHelpers.callInstanceMethod(ReflectionHelpers
				.<Object>getField(screen.get(), "shaderViewManager"),
				"endBuild");
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	/**
	 * Run until no thread of the app has work and nothing is due here: what
	 * a screen shows is read on many threads, which answer late. The one
	 * wait for all of them, so that no test keeps a list that lacks one.
	 */
	public static void settle(Activity screen) {
		ShadowLooper main = Shadows.shadowOf(Looper.getMainLooper());
		// Twice, as a thread hands work to another without the main one:
		// what was opened last is read behind the storage.
		for (int still = 0; still < 2; ) {
			main.idle();
			finishThreads(screen);
			still = main.isIdle() ? still + 1 : 0;
		}
	}

	/**
	 * threads have a job that ends only when the test lets it: no wait here
	 * is for them, until the test is over.
	 */
	public static void holdBack(Object threads) {
		held.add(threads);
	}

	/** What each of the app's threads was given is done. */
	public static void finishThreads(Activity screen) {
		// No object of the app leads to those that read pictures.
		finishThreads(List.of(screen, screen.getWindow().getDecorView(),
				threads("activity.managers.ExamplePictures", "READING"),
				threads("adapter.NavigationAdapter", "DECODERS")));
	}

	private static Object threads(String type, String field) {
		return ReflectionHelpers.getStaticField(ReflectionHelpers.loadClass(
				Screens.class.getClassLoader(),
				"de.markusfisch.android.shadereditor." + type), field);
	}

	private static Object library(ActivityController<?> screen) {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	// What the start answered instead of a file.
	private static String answer(Object library) {
		OpenItem open = ReflectionHelpers.getField(library, "open");
		if (!(open instanceof NothingOpen nothing)) {
			return "open is " + open.getClass().getSimpleName();
		}
		LibraryAdd add = ReflectionHelpers.getField(library, "libraryAdd");
		if (add.awaits()) {
			return "the start leaves the screen to a shader asked for before";
		}
		Object root = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(library, "drawer"), "storageRoot");
		return "the start is at " + nothing.state().kind() +
				(ReflectionHelpers.getStaticField(Projects.class,
						"libraryId") != null
						? ", the library is open"
						: ", the library is not open: " +
								ReflectionHelpers.getField(root, "waiting"));
	}

	/**
	 * Run what is posted to the main thread until done. The end is only for
	 * a fault, which would otherwise hang the run: nothing takes so long.
	 */
	public static void until(String what, BooleanSupplier done) {
		until(() -> what, done);
	}

	/**
	 * As {@link #until}, for what another thread counts down: a message
	 * tells the main thread when it has.
	 */
	public static void until(String what, CountDownLatch latch) {
		Handler handler = new Handler(Looper.getMainLooper());
		Thread waker = new Thread(() -> {
			try {
				latch.await();
				handler.post(() -> {
				});
			} catch (InterruptedException e) {
				// The wait is over.
			}
		});
		waker.start();
		try {
			until(what, () -> latch.getCount() == 0);
		} finally {
			waker.interrupt();
		}
	}

	private static void until(Supplier<String> what, BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			sleep(main, end, what);
		}
	}

	// Until a message is there, which is all that wakes the main thread. One
	// that slept until the end fails, also where what it waits for is there
	// by now: nothing told it, so the test would only have passed late.
	private static void sleep(ShadowPausedLooper main, long end,
			Supplier<String> what) {
		long left = end - System.nanoTime();
		if (left > 0) {
			// Rounded up: woken by the time means past the end.
			main.poll(TimeUnit.NANOSECONDS.toMillis(left) + 1);
		}
		if (System.nanoTime() >= end) {
			throw new AssertionError("not after two minutes: " + what.get());
		}
	}

	/**
	 * As {@link #until}, where what is waited for also needs the clock, as a
	 * slide does: the clock goes to each thing due, and only with nothing
	 * due a thread is waited for. In {@link #until} the clock stands.
	 */
	public static void untilOnClock(String what, BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			Duration next = main.getNextScheduledTaskTime();
			if (next.isZero()) {
				sleep(main, end, () -> what);
			} else if (System.nanoTime() >= end) {
				throw new AssertionError("not after two minutes: " + what);
			} else {
				main.idleFor(next.minusMillis(SystemClock.uptimeMillis()));
			}
		}
	}

	/**
	 * As {@link #until}, but one message at a time: the test goes on before
	 * what follows the one that brought it has run.
	 */
	public static void untilJust(String what, BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
		while (!done.getAsBoolean()) {
			sleep(main, end, () -> what);
			main.runOneTask();
		}
	}

	/**
	 * As {@link #until}, for what must be there before the clock gets far:
	 * a deletion's answers before Delete's half second is over, or a
	 * message before its time is up. finishThreads returns once the app's
	 * threads did what they were given, then the clock moves by one frame,
	 * so it goes no further on a slow machine than on a fast one. In
	 * {@link #until} it moves with every frame drawn while the threads are
	 * waited for. then runs while the clock is still held, as a tap on the
	 * message that was waited for.
	 */
	public static void byFrames(String what, int rounds,
			Runnable finishThreads, BooleanSupplier done, Runnable then) {
		boolean held = ShadowChoreographer.isPaused();
		ShadowChoreographer.setPaused(true);
		Duration frame = ShadowChoreographer.getFrameDelay();
		try {
			for (int round = 0; !done.getAsBoolean(); ++round) {
				if (round == rounds) {
					throw new AssertionError("never there: " + what);
				}
				finishThreads.run();
				Shadows.shadowOf(Looper.getMainLooper()).idleFor(frame);
			}
			then.run();
		} finally {
			if (!held) {
				ShadowChoreographer.setPaused(false);
				// A frame asked for meanwhile waits on the clock, and no
				// other is asked for until it was drawn.
				Shadows.shadowOf(Looper.getMainLooper()).idleFor(frame);
			}
		}
	}

	// What waits on each of the app's threads, done when this returns. Every
	// executor that the app's objects under roots hold is found, so that no
	// list of them goes out of date.
	public static void finishThreads(Collection<?> roots) {
		Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		seen.addAll(held);
		Deque<Object> next = new ArrayDeque<>(roots);
		while (!next.isEmpty()) {
			Object object = next.pop();
			// An enum leads to no thread, but each of its constants to all
			// the others: with those of Said a walk took 90 ms.
			if (object instanceof Enum || !seen.add(object)) {
				continue;
			} else if (object instanceof ExecutorService threads) {
				if (!threads.isShutdown()) {
					finish(threads);
				}
			} else if (object instanceof ViewGroup group) {
				for (int i = 0; i < group.getChildCount(); ++i) {
					next.add(group.getChildAt(i));
				}
			}
			for (Class<?> type = object.getClass(); type != null;
					type = type.getSuperclass()) {
				if (!type.getName().startsWith("de.markusfisch")) {
					continue;
				}
				for (Field field : type.getDeclaredFields()) {
					if (!field.getType().isPrimitive()) {
						Object value = value(field, object);
						if (value != null) {
							next.add(value);
						}
					}
				}
			}
		}
	}

	private static Object value(Field field, Object object) {
		try {
			field.setAccessible(true);
			return field.get(object);
		} catch (IllegalAccessException e) {
			throw new AssertionError(e);
		}
	}

	// Returns once what threads were given is done. A pool that starts a
	// thread for a job that finds none free would run an empty job beside
	// the work waited for: it is done when no thread is left, and each
	// leaves as soon as it has nothing to do.
	public static void finish(ExecutorService threads) {
		if (threads instanceof ThreadPoolExecutor pool) {
			pool.setKeepAliveTime(1, TimeUnit.NANOSECONDS);
			pool.allowCoreThreadTimeOut(true);
			while (pool.getPoolSize() > 0) {
				Thread.yield();
			}
		} else {
			try {
				threads.submit(() -> {
				}).get();
			} catch (InterruptedException | ExecutionException e) {
				throw new AssertionError(e);
			}
		}
	}

	@Override
	protected void before() {
		held.clear();
		forgetProjects();
		forgetAdded();
		forgetMessages();
		// Else the database of the test before stays, whose shader makes
		// the screen one of somebody who updates, with a held message.
		ReflectionHelpers.setStaticField(Database.class, "instance", null);
		// It keeps the folders of the first test that shared a file.
		ReflectionHelpers.<Map<?, ?>>getStaticField(FileProvider.class,
				"sCache").clear();
		forgetAndroid6Frame();
	}

	// Material's one queue of snackbars is the process's. A screen ended
	// here leaves its bar in it, as the post that takes it out goes with the
	// test: the next test's bar would wait behind it.
	private static void forgetMessages() {
		ReflectionHelpers.setStaticField(ReflectionHelpers.loadClass(
						Screens.class.getClassLoader(),
						"com.google.android.material.snackbar.SnackbarManager"),
				"snackbarManager", null);
	}

	@Override
	protected void after() {
		for (ActivityController<?> screen : built) {
			screen.close();
		}
		endWallpapers();
		shadersArePrepared();
		storageIsDone();
		forgetProjects();
		// Kept for the process too: its shaders would be moved into the
		// library of the next test.
		ReflectionHelpers.setStaticField(Database.class, "instance", null);
		forgetAndroid6Frame();
	}

	// Also those a test started and did not end, as where its process is
	// killed.
	private static void endWallpapers() {
		Set<WallpaperService.Engine> engines = ReflectionHelpers.getStaticField(
				ShaderWallpaperService.class, "engines");
		if (engines.isEmpty()) {
			return;
		}
		// What is being read for an engine comes to it before it ends, and
		// what it saves as it ends is written before the next test.
		ExecutorService loader = (ExecutorService) threads(
				"service.WallpaperSnapshotLoader", "LOADER");
		finish(loader);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		engines.forEach(WallpaperService.Engine::onDestroy);
		finish(loader);
	}

	/**
	 * What was set with ShaderView.setShader() is prepared. A test that sets
	 * one and does not wait for it calls this at its end, as after() does:
	 * the first to read a new database scales its textures on a looper's
	 * thread, and Robolectric empties the queue of that between two tests.
	 * Preparing would wait for the lost answer for ever, and with it each
	 * later test that waits for a shader.
	 */
	public static void shadersArePrepared() {
		finish(ReflectionHelpers.<ExecutorService>getStaticField(
				ShaderView.class, "PREPARER"));
	}

	// What still waits for the storage would open a project of this test
	// after it is forgotten, and the next test would ask that for its own.
	private static void storageIsDone() {
		try {
			ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
					"QUEUE").submit(() -> {
			}).get();
		} catch (InterruptedException | ExecutionException e) {
			throw new AssertionError(e);
		}
		finish(ReflectionHelpers.<ExecutorService>getStaticField(
				Projects.class, "KEEPING"));
	}

	// What Projects keeps for the process: the storage of the test that
	// opened the first, the screens still waiting for a project, and which
	// one is the library, which makes its root the drawer's top.
	public static void forgetProjects() {
		for (String field : new String[]{"live", "shelf", "examplesId",
				"examplesName", "libraryId"}) {
			ReflectionHelpers.setStaticField(Projects.class, field, null);
		}
		ReflectionHelpers.<Map<?, ?>>getStaticField(Projects.class,
				"VERSIONS").clear();
	}

	// The shaders asked for and not made yet, which LibraryAdd counts for the
	// process: a test may end once its file is written, and the main thread's
	// answer that ends the count goes with the test. Every start after it
	// would leave the screen to that shader and show no file.
	private static void forgetAdded() {
		ReflectionHelpers.setStaticField(LibraryAdd.class, "asking", 0);
		ReflectionHelpers.setStaticField(LibraryAdd.class, "copying", false);
		for (String field : new String[]{"lateAdded", "lateNotice",
				"lateFailed"}) {
			ReflectionHelpers.setStaticField(LibraryAdd.class, field, null);
		}
	}

	// Android 6 keeps per thread what waits for the next frame, and between
	// tests that frame is dropped: the posted actions would hold their screen
	// for good, and the animations would wait for it and never run again.
	private static void forgetAndroid6Frame() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
			return;
		}
		ReflectionHelpers.setStaticField(ValueAnimator.class,
				"sAnimationHandler", new ThreadLocal<>());
		Object queue = ReflectionHelpers.callStaticMethod(
				ReflectionHelpers.loadClass(Screens.class.getClassLoader(),
						"android.view.ViewRootImpl"), "getRunQueue");
		ReflectionHelpers.<List<?>>getField(queue, "mActions").clear();
	}
}
