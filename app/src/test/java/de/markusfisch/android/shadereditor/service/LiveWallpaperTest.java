package de.markusfisch.android.shadereditor.service;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.os.Build;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.service.LiveWallpaper.Lock;
import de.markusfisch.android.shadereditor.service.TwoScreens.On;

// What each Android tells of the lock screen, and what is made of it.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = TwoScreens.class)
public class LiveWallpaperTest {
	private static final ProjectPath AURORA = ProjectPath.of("Aurora.frag");
	private static final ProjectPath CLOCK = ProjectPath.of("Clock.frag");
	private static final Copies TWO = new Copies(AURORA, CLOCK, true);

	private final Application app = RuntimeEnvironment.getApplication();

	@Test
	public void android14TellsOfBothScreens() {
		assertLock(On.OURS, On.SAME, Lock.OURS);
		assertLock(On.OURS, On.OURS, Lock.OURS);
		assertLock(On.OURS, On.OTHER, Lock.OTHER);
		assertLock(On.OTHER, On.OURS, Lock.OURS);
		assertLock(On.OTHER, On.SAME, Lock.OTHER);
		assertLock(On.OTHER, On.OTHER, Lock.OTHER);
	}

	// Its own there is a picture, and Android 7 to 13 say that there is one.
	@Test
	public void android13TellsWhetherThereIsAPicture() {
		int runs = Build.VERSION.SDK_INT;
		ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 33);
		try {
			assertLock(On.OURS, On.SAME, Lock.OURS);
			assertLock(On.OURS, On.OTHER, Lock.OTHER);
			assertLock(On.OTHER, On.SAME, Lock.OTHER);
		} finally {
			ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT",
					runs);
		}
	}

	@Test
	@Config(sdk = 23)
	public void android6DoesNotTell() {
		assertLock(On.OURS, On.SAME, Lock.UNTOLD);
		assertLock(On.OURS, On.OTHER, Lock.UNTOLD);
		assertLock(On.OTHER, On.SAME, Lock.OTHER);
		// The choice counts: nothing says that it is not shown.
		TwoScreens.show(On.OURS, On.OTHER);
		assertEquals(new Shown(AURORA, CLOCK, true),
				LiveWallpaper.shown(app, TWO));
	}

	@Test
	public void onlyWhatAndroidShowsCounts() {
		assertShown(On.OURS, On.SAME, TWO, new Shown(AURORA, CLOCK, true));
		assertShown(On.OURS, On.OTHER, TWO, new Shown(AURORA, null, false));
		assertShown(On.OTHER, On.OURS, TWO, new Shown(null, CLOCK, true));
		assertShown(On.OTHER, On.SAME, TWO, new Shown(null, null, false));
	}

	@Test
	public void twoCopiesOfOneFileAreOne() {
		assertShown(On.OURS, On.SAME, new Copies(AURORA, AURORA, true),
				new Shown(AURORA, AURORA, false));
		assertShown(On.OURS, On.SAME, new Copies(AURORA, AURORA, false),
				new Shown(AURORA, AURORA, false));
		// Both of files that are gone, or of another folder.
		assertShown(On.OURS, On.SAME, new Copies(null, null, true),
				new Shown(null, null, true));
		assertShown(On.OURS, On.SAME, Copies.NONE,
				new Shown(null, null, false));
		// It follows home's copy: nothing was chosen for it.
		assertShown(On.OTHER, On.OURS, new Copies(AURORA, AURORA, false),
				new Shown(null, AURORA, false));
	}

	private void assertLock(On home, On lock, Lock expected) {
		TwoScreens.show(home, lock);
		assertEquals(expected, LiveWallpaper.lock(app));
	}

	private void assertShown(On home, On lock, Copies copies,
			Shown expected) {
		TwoScreens.show(home, lock);
		assertEquals(expected, LiveWallpaper.shown(app, copies));
	}
}
