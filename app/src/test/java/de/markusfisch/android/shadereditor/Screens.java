package de.markusfisch.android.shadereditor;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Looper;

import androidx.core.content.FileProvider;

import org.junit.rules.ExternalResource;
import org.robolectric.Robolectric;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.activity.managers.ProjectFile;
import de.markusfisch.android.shadereditor.project.Projects;

// The screens of a test, ended with it. All tests of an Android version run
// in one process: a screen left alive stays in memory until the last of them,
// as Android keeps every list it shows.
public final class Screens extends ExternalResource {
	private final List<ActivityController<?>> built = new ArrayList<>();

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
		until("the first file is open", () -> ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "open")
				instanceof ProjectFile);
	}

	/**
	 * Run what is posted to the main thread until done. The end is only for
	 * a fault, which would otherwise hang the run: nothing takes so long.
	 */
	public static void until(String what, BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			long left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime());
			if (left <= 0) {
				throw new AssertionError("not after two minutes: " + what);
			}
			main.poll(left);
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
			long left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime());
			if (left <= 0) {
				throw new AssertionError("not after two minutes: " + what);
			}
			main.poll(left);
			main.runOneTask();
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
		forgetProjects();
		// It keeps the folders of the first test that shared a file.
		ReflectionHelpers.<Map<?, ?>>getStaticField(FileProvider.class,
				"sCache").clear();
		forgetAndroid6Frame();
	}

	@Override
	protected void after() {
		for (ActivityController<?> screen : built) {
			screen.close();
		}
		storageIsDone();
		forgetProjects();
		forgetAndroid6Frame();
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
	}

	// What Projects keeps for the process: the storage of the test that
	// opened the first, the screens still waiting for a project, and which
	// one is the library, which makes its root the drawer's top.
	public static void forgetProjects() {
		for (String field : new String[]{"live", "shelf", "examplesId",
				"examplesName", "libraryId"}) {
			ReflectionHelpers.setStaticField(Projects.class, field, null);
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
