package de.markusfisch.android.shadereditor;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Handler;
import android.os.Looper;

import org.junit.FixMethodOrder;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.LibraryAdd;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/** What a test leaves does not reach the next: the two run in this order. */
@RunWith(RobolectricTestRunner.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class ScreensTest {
	@Rule
	public final Screens screens = new Screens();

	// Its file is written, and the main thread never hears of it.
	@Test
	public void aTestEndsWhileAShaderIsMade() {
		ActivityController<MainActivity> screen =
				screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		LibraryAdd add = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen.get(), "screen"), "libraryAdd");
		screen.close();
		add.addShared("ebb.frag", "void main() {}\n");
		assertTrue(add.awaits());
	}

	// What moves on the clock alone, one step after the other, as a slide:
	// no message comes from elsewhere that would move the clock.
	@Test
	public void theClockGoesOnWhileNothingElseHappens() {
		Handler main = new Handler(Looper.getMainLooper());
		int[] steps = {0};
		main.postDelayed(new Runnable() {
			@Override
			public void run() {
				if (++steps[0] < 3) {
					main.postDelayed(this, 100);
				}
			}
		}, 100);
		Screens.untilOnClock("three steps", () -> steps[0] == 3);
	}

	// A thread that posts nothing counts: the wait ends with it, where it
	// would sleep to the end of its time and fail.
	@Test
	public void whatAnotherThreadCountsDownWakes() {
		CountDownLatch counted = new CountDownLatch(1);
		new Thread(counted::countDown).start();
		Screens.until("counted down", counted);
	}

	@Test
	public void theNextOpensItsFirstFile() {
		Screens.awaitFirstFile(screens.build(MainActivity.class).setup());
		assertFalse(new File(UserFilesProvider.getUserFilesDir(
				RuntimeEnvironment.getApplication()), "ebb.frag").exists());
	}
}
