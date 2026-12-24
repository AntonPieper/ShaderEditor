package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.Projects;

// An app that never showed a file. The engine draws nothing here, so its
// first frame is told by hand.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class FirstStartTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		work();
	}

	@Test
	public void theVeryFirstStartShowsThePictureWithTheWayOut() {
		assertTrue(editor().isCodeVisible());
		assertFalse(fullScreen().isActive());
		library().onFrame();
		assertTrue(fullScreen().isActive());
		assertTrue(isBarShown());
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		assertFalse(fullScreen().isActive());
		assertTrue(editor().isCodeVisible());
		// Once: neither the next picture nor the next start.
		library().onFrame();
		assertFalse(fullScreen().isActive());
		work();
		screen.pause().stop().destroy();
		work();
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		work();
		library().onFrame();
		assertFalse(fullScreen().isActive());
	}

	@Test
	public void aFirstShaderThatDoesNotDrawOpensWithItsCode() {
		library().onFailed();
		library().onFrame();
		assertFalse(fullScreen().isActive());
		assertTrue(editor().isCodeVisible());
	}

	@Test
	public void whoTouchesBeforeTheFirstPictureKeepsTheCode() {
		var touch = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 9, 9,
				0);
		screen.get().dispatchTouchEvent(touch);
		touch.recycle();
		library().onFrame();
		assertFalse(fullScreen().isActive());
	}

	private boolean isBarShown() {
		return screen.get().findViewById(R.id.full_screen_bar)
				.getVisibility() == View.VISIBLE;
	}

	private FullScreen fullScreen() {
		return ReflectionHelpers.<UIManager>getField(screen.get(),
				"uiManager").fullScreen();
	}

	private EditorFragment editor() {
		return ReflectionHelpers.getField(screen.get(), "editorFragment");
	}

	private LibraryScreen library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private static void work() {
		for (int i = 0; i < 100; ++i) {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			try {
				ReflectionHelpers.<ExecutorService>getStaticField(
						Projects.class, "QUEUE").submit(() -> {
				}).get();
			} catch (InterruptedException | ExecutionException e) {
				throw new AssertionError(e);
			}
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		}
	}
}
