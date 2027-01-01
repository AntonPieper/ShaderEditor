package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.KeyguardManager;
import android.app.WallpaperManager;
import android.os.Looper;
import android.service.wallpaper.WallpaperService;

import androidx.lifecycle.Observer;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.WallpaperControlsActivityTest;
import de.markusfisch.android.shadereditor.activity.managers.LibraryLooks;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Ran;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The runtime a wallpaper of a file starts at and saves, and what it counts
// of how it ran (Ran): the service on a
// fake GPU and a clock that only the test moves on.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {LockScreenWallpaperTest.Unbound.class,
		LockScreenWallpaperTest.Manager.class})
public class WallpaperRuntimeTest {
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");
	private static final ProjectPath DUNE = ProjectPath.of("Dune/main.frag");
	private static final Control.Key SIZE = new Control.Key(POND, "SIZE");
	private static final String TEXT = """
			uniform float runtime;
			#pragma se control min=0 max=1
			const float SIZE = 0.5;
			void main() { gl_FragColor = vec4(runtime * SIZE); }
			""";

	// An engine of the service, as Android has it in one process.
	private final class Wallpaper {
		final WallpaperService.Engine engine = Robolectric.buildService(
				ShaderWallpaperService.class).create().get().onCreateEngine();

		Wallpaper() {
			all.add(this);
			engine.onCreate(engine.getSurfaceHolder());
			drawOnFake(home());
			loaded();
		}

		ShaderView home() {
			return ReflectionHelpers.getField(engine, "view");
		}

		// Given its copy anew once it can draw.
		ShaderView lock() {
			Object its = ReflectionHelpers.getField(engine, "lock");
			ShaderView lock = ReflectionHelpers.getField(its, "view");
			if (!(ReflectionHelpers.getField(lock.getEngine(), "device")
					instanceof FakeGlDevice)) {
				drawOnFake(lock);
				// The engine on the fake was given nothing yet.
				ReflectionHelpers.callInstanceMethod(ReflectionHelpers
						.getField(its, "loader"), "onDatabaseShader");
				ShaderWallpaperService.lockScreenChanged();
				loaded();
			}
			return lock;
		}

		void show() {
			engine.onVisibilityChanged(true);
		}

		void hide() {
			engine.onVisibilityChanged(false);
			loaded();
		}

		void end() {
			engine.onDestroy();
			loaded();
			all.remove(this);
		}
	}

	@Rule
	public final Screens screens = new Screens();
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final Application app = RuntimeEnvironment.getApplication();
	private final List<Wallpaper> all = new ArrayList<>();
	private Projects projects;
	private long now = 1;
	// Frames a second of what is set.
	private int limit;

	@Before
	public void start() {
		projects = new Projects(app);
		LockScreenWallpaperTest.Unbound.screens =
				WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK;
		LockScreenWallpaperTest.Unbound.preview = false;
		LockScreenWallpaperTest.Manager.shows = WallpaperManager.FLAG_SYSTEM;
		locked(false);
	}

	@After
	public void end() {
		loaded();
		for (Wallpaper one : new ArrayList<>(all)) {
			one.end();
		}
		LockScreenWallpaperTest.Unbound.preview = false;
	}

	@Test
	public void hiddenItIsSavedAndANewProcessGoesOn() throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var first = new Wallpaper();
		first.show();
		assertEquals(0, runs(first.home(), 0), 0);
		assertEquals(40, runs(first.home(), 40), 0);
		first.hide();

		// Killed: nobody tells the first that it ends.
		var second = new Wallpaper();
		second.show();
		assertEquals(40, runs(second.home(), 0), 0);
		assertEquals(42, runs(second.home(), 2), 0);
		second.end();
		assertEquals(42, runs(new Wallpaper().home(), 0), 0);
	}

	@Test
	@Config(sdk = 23)
	public void soItDoesOnAndroid6() throws IOException {
		hiddenItIsSavedAndANewProcessGoesOn();
	}

	@Test
	public void killedWhileShownItLosesWhatCameAfterTheLastSave()
			throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var first = new Wallpaper();
		first.show();
		runs(first.home(), 0);
		runs(first.home(), 30);
		first.hide();
		first.show();
		runs(first.home(), 0);
		assertEquals(37, runs(first.home(), 7), 0);
		assertEquals(30, runs(new Wallpaper().home(), 0), 0);
	}

	@Test
	public void setAgainItGoesOnAndAnotherFileHasItsOwn()
			throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var wallpaper = new Wallpaper();
		wallpaper.show();
		runs(wallpaper.home(), 0);
		runs(wallpaper.home(), 50);

		// Update wallpaper, in sight.
		set(Copies.On.BOTH, POND, TEXT + "// edited\n");
		assertEquals(50, runs(wallpaper.home(), 0), 0);
		assertEquals(55, runs(wallpaper.home(), 5), 0);

		set(Copies.On.BOTH, DUNE, TEXT);
		assertEquals(0, runs(wallpaper.home(), 0), 0);
		assertEquals(3, runs(wallpaper.home(), 3), 0);

		set(Copies.On.BOTH, POND, TEXT);
		assertEquals(55, runs(wallpaper.home(), 0), 0);
		set(Copies.On.BOTH, DUNE, TEXT);
		assertEquals(3, runs(wallpaper.home(), 0), 0);
	}

	@Test
	public void aTurnedValueGoesOnAndIsWhatIsSaved() throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var wallpaper = new Wallpaper();
		wallpaper.show();
		runs(wallpaper.home(), 0);
		runs(wallpaper.home(), 10);
		turn(.25);
		assertEquals(12, runs(wallpaper.home(), 2), 0);
		wallpaper.hide();
		assertEquals(12, runs(new Wallpaper().home(), 0), 0);
	}

	@Test
	public void turnedBeforeItDrewItStartsWhereItWasSaved()
			throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var first = new Wallpaper();
		first.show();
		runs(first.home(), 0);
		runs(first.home(), 10);
		first.end();

		var second = new Wallpaper();
		turn(.25);
		second.show();
		assertEquals(10, runs(second.home(), 0), 0);
		runs(second.home(), 1);
		second.hide();
		assertEquals(11, runs(new Wallpaper().home(), 0), 0);
	}

	@Test
	public void homeAndTheLockScreensOwnCopyOfAFileAreTwo()
			throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		set(Copies.On.LOCK, POND, TEXT);
		var first = new Wallpaper();
		first.show();
		runs(first.home(), 0);
		runs(first.home(), 20);
		first.hide();
		locked(true);
		first.show();
		runs(first.lock(), 0);
		runs(first.lock(), 6);
		first.hide();

		var second = new Wallpaper();
		second.show();
		assertEquals(6, runs(second.lock(), 0), 0);
		assertEquals(20, runs(second.home(), 0), 0);
	}

	@Test
	public void androidsPreviewStartsAnewAndSavesNothing()
			throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var behind = new Wallpaper();
		behind.show();
		runs(behind.home(), 0);
		runs(behind.home(), 8);
		behind.hide();

		LockScreenWallpaperTest.Unbound.preview = true;
		var preview = new Wallpaper();
		preview.show();
		assertEquals(0, runs(preview.home(), 0), 0);
		runs(preview.home(), 100);
		preview.hide();
		preview.end();
		LockScreenWallpaperTest.Unbound.preview = false;
		assertEquals(8, runs(new Wallpaper().home(), 0), 0);
	}

	// The copy before is installed again, of the same file.
	@Test
	public void whatTheGpuRefusesLosesNothing() throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var wallpaper = new Wallpaper();
		wallpaper.show();
		runs(wallpaper.home(), 0);
		runs(wallpaper.home(), 9);

		set(Copies.On.BOTH, POND, TEXT + "// not_compiled\n");
		var home = wallpaper.home();
		ReflectionHelpers.<ShaderEngine.Listener>getField(home.getEngine(),
				"listener").onSettled(home.getEngine().requested(), false);
		shadowOf(Looper.getMainLooper()).idle();
		loaded();
		loaded();
		assertEquals(9, runs(home, 0), 0);
		runs(home, 1);
		wallpaper.hide();
		assertEquals(10, runs(new Wallpaper().home(), 0), 0);
	}

	@Test
	public void aLostContextLosesNothing() throws IOException {
		lost(0, true);
	}

	@Test
	public void norDoesItAfterATurnedValue() throws IOException {
		lost(1, true);
	}

	@Test
	public void norAfterTwoInARow() throws IOException {
		lost(2, true);
	}

	// Turned out of sight, and built only in the new context.
	@Test
	public void norAfterTwoThatNeverDrew() throws IOException {
		lost(2, false);
	}

	private void lost(int turns, boolean drawn) throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var wallpaper = new Wallpaper();
		var home = wallpaper.home();
		wallpaper.show();
		runs(home, 0);
		int ran = (int) runs(home, 10);
		for (int i = 1; i <= turns; ++i) {
			turn(i * .25);
			if (drawn) {
				ran += 2;
				assertEquals(ran, runs(home, 2), 0);
			}
		}
		wallpaper.hide();
		home.getEngine().onContextCreated(3);
		home.getEngine().onSurfaceChanged(8, 4);
		wallpaper.show();
		assertEquals(ran, runs(home, 0), 0);
		assertEquals(ran + 30, runs(home, 30), 0);
		// The next one goes on too.
		turn(.75);
		assertEquals(ran + 31, runs(home, 1), 0);
		wallpaper.hide();
		assertEquals(ran + 31, runs(new Wallpaper().home(), 0), 0);
	}

	private static final long SECOND = 1_000_000_000L;
	private static final String STILL =
			"uniform vec2 resolution;\nvoid main() { gl_FragColor = " +
					"vec4(resolution, 0., 1.); }\n";

	// So many pictures of view, a second of them fps, the first at once.
	private void draw(ShaderView view, int pictures, int fps) {
		for (int i = 0; i < pictures; ++i) {
			now += i > 0 ? SECOND / fps : 0;
			view.getEngine().drawFrame();
		}
	}

	private static void assertRan(Ran ran, double seconds, int pictures,
			float perSecond) {
		assertEquals(ran.toString(), seconds, ran.counts()[Ran.SEEN] / 1e9,
				1e-3);
		assertEquals(ran.toString(), pictures, ran.counts()[Ran.PICTURES]);
		assertEquals(ran.toString(), perSecond, ran.perSecond(), .01f);
	}

	private Ran ran() {
		assertEquals(1, projects.wallpaper().ran().size());
		return projects.wallpaper().ran().get(0);
	}

	// The app is back before the wallpaper is out of sight, and reads again.
	@Test
	public void tellsOnceItIsKept() throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var wallpaper = new Wallpaper();
		wallpaper.show();
		draw(wallpaper.home(), 61, 60);
		List<Integer> kept = new ArrayList<>();
		Observer<Object> told = of ->
				kept.add(projects.wallpaper().ran().size());
		LiveWallpaper.RAN.observeForever(told);
		kept.clear();
		wallpaper.hide();
		loaded();
		shadowOf(Looper.getMainLooper()).idle();
		LiveWallpaper.RAN.removeObserver(told);
		assertEquals(List.of(1), kept);
	}

	@Test
	public void countsWhatItDrawsInSight() throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var first = new Wallpaper();
		first.show();
		draw(first.home(), 601, 60);
		first.hide();
		assertRan(ran(), 10, 601, 60);
		assertEquals(POND, ran().origin());

		// An hour out of sight, and a new process.
		now += 3600 * SECOND;
		var second = new Wallpaper();
		second.show();
		draw(second.home(), 301, 60);
		// It is in sight to the end, also once it drew.
		now += SECOND / 2;
		second.hide();
		assertRan(ran(), 15.5, 902, 60);

		// Ended in sight, that stretch is lost.
		second.show();
		draw(second.home(), 100, 60);
		new Wallpaper();
		assertRan(ran(), 15.5, 902, 60);
	}

	@Test
	@Config(sdk = 23)
	public void soItCountsOnAndroid6() throws IOException {
		countsWhatItDrawsInSight();
	}

	@Test
	public void twoEnginesOfACopyAddUp() throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var first = new Wallpaper();
		var second = new Wallpaper();
		for (var one : List.of(first, second)) {
			one.show();
			draw(one.home(), 121, 60);
			one.hide();
		}
		assertRan(ran(), 4, 242, 60);
	}

	@Test
	public void anotherCopyIsCountedAnewAndATurnedValueGoesOn()
			throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var wallpaper = new Wallpaper();
		wallpaper.show();
		draw(wallpaper.home(), 61, 60);
		turn(.25);
		draw(wallpaper.home(), 61, 60);
		wallpaper.hide();
		assertRan(ran(), 2, 122, 60);

		wallpaper.show();
		draw(wallpaper.home(), 61, 60);
		set(Copies.On.BOTH, POND, TEXT + "// edited\n");
		draw(wallpaper.home(), 91, 30);
		wallpaper.hide();
		assertRan(ran(), 3, 91, 30);
		set(Copies.On.BOTH, DUNE, TEXT);
		wallpaper.show();
		draw(wallpaper.home(), 2, 1);
		wallpaper.hide();
		assertEquals(2, projects.wallpaper().ran().size());
	}

	@Test
	public void theLockScreensCopyHasItsOwnRecord() throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		set(Copies.On.LOCK, POND, TEXT);
		var wallpaper = new Wallpaper();
		wallpaper.show();
		draw(wallpaper.home(), 121, 60);
		wallpaper.hide();
		locked(true);
		wallpaper.show();
		draw(wallpaper.lock(), 91, 30);
		wallpaper.hide();
		assertRan(ran(), 2, 121, 60);
		assertEquals(1, projects.lockScreen().ran().size());
		assertRan(projects.lockScreen().ran().get(0), 3, 91, 30);
	}

	@Test
	public void androidsPreviewCountsNothing() throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		LockScreenWallpaperTest.Unbound.preview = true;
		var preview = new Wallpaper();
		preview.show();
		draw(preview.home(), 100, 60);
		assertNull(preview.home().getEngine().takeCounts());
		preview.hide();
		preview.end();
		assertEquals(List.of(), projects.wallpaper().ran());
	}

	// It would be counted and timed for a record that nobody writes.
	@Test
	@Config(shadows = WallpaperControlsActivityTest.Gate.class)
	public void theReleaseCountsNothing() {
		WallpaperControlsActivityTest.Gate.open = false;
		try {
			var wallpaper = new Wallpaper();
			wallpaper.show();
			draw(wallpaper.home(), 10, 60);
			assertNull(wallpaper.home().getEngine().takeCounts());
		} finally {
			WallpaperControlsActivityTest.Gate.open = true;
		}
	}

	@Test
	public void theLimitIsTheLastOneAndNoSum() throws IOException {
		limit = 30;
		set(Copies.On.BOTH, POND, TEXT);
		var wallpaper = new Wallpaper();
		for (int i = 0; i < 3; ++i) {
			wallpaper.show();
			draw(wallpaper.home(), 31, 30);
			wallpaper.hide();
		}
		assertRan(ran(), 3, 93, 30);
		assertEquals(30, ran().counts()[Ran.LIMIT]);
	}

	// What it still drew while the new one was made is of neither.
	@Test
	public void thePicturesOfTheShaderBeforeAreDropped()
			throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		var wallpaper = new Wallpaper();
		wallpaper.show();
		draw(wallpaper.home(), 121, 60);
		wallpaper.home().setPlan(prepare(POND), 1f);
		draw(wallpaper.home(), 91, 30);
		long[] counts = wallpaper.home().getEngine().takeCounts();
		assertRan(new Ran(POND, "", 0, counts), 3, 91, 30);
	}

	// 1 picture a second is what it asks for: no rate, so not a slow one.
	@Test
	public void whatIsDrawnOnDemandHasNoRate() throws IOException {
		set(Copies.On.BOTH, POND, STILL);
		var wallpaper = new Wallpaper();
		wallpaper.show();
		// Until it is known to rest.
		draw(wallpaper.home(), 4, 60);
		draw(wallpaper.home(), 1, 1);
		for (int i = 0; i < 20; ++i) {
			now += SECOND;
			wallpaper.home().getEngine().drawFrame();
		}
		wallpaper.hide();
		assertRan(ran(), 20 + 3 / 60., 25, -1);
	}

	@Test
	public void whatSaveBatterySlowsDownCountsNeitherWay()
			throws IOException {
		for (String text : new String[]{TEXT, STILL}) {
			boolean moves = text.equals(TEXT);
			set(Copies.On.BOTH, moves ? POND : DUNE, text);
			var wallpaper = new Wallpaper();
			wallpaper.show();
			draw(wallpaper.home(), 121, 60);
			saves(true);
			draw(wallpaper.home(), moves ? 200 : 2, 20);
			now += 3600 * SECOND;
			saves(false);
			draw(wallpaper.home(), 121, 60);
			wallpaper.hide();
			wallpaper.end();
			for (var ran : projects.wallpaper().ran()) {
				if (ran.origin().equals(moves ? POND : DUNE)) {
					// What rests is drawn as ever, so its hour counts.
					assertEquals(ran.toString(), moves ? 4 : 3604,
							ran.counts()[Ran.SEEN] / 1e9, .1);
					// One picture more, in the moment it begins to save.
					assertEquals(ran.toString(), moves ? 60 : -1,
							ran.perSecond(), .3);
				}
			}
		}
	}

	// Each of its own copy, also in a new process; another copy is unknown
	// and counts as quick as the screen.
	@Test
	public void toSavePowerItDrawsAThirdOfWhatItRan() throws IOException {
		set(Copies.On.BOTH, POND, TEXT);
		set(Copies.On.LOCK, POND, TEXT);
		var first = new Wallpaper();
		first.show();
		draw(first.home(), 181, 45);
		first.hide();
		locked(true);
		first.show();
		draw(first.lock(), 121, 30);
		first.hide();
		first.end();
		saves(true);
		var second = new Wallpaper();
		assertEquals(15, limit(second.home()));
		assertEquals(10, limit(second.lock()));
		saves(false);
		assertEquals(0, limit(second.home()));
		saves(true);
		// A turned value goes on in the same copy.
		turn(.25);
		assertEquals(15, limit(second.home()));
		set(Copies.On.BOTH, POND, TEXT + "// edited\n");
		assertEquals(20, limit(second.home()));
	}

	private static int limit(ShaderView view) {
		return ReflectionHelpers.callInstanceMethod(ShaderView.class, view,
				"limit");
	}

	private static void saves(boolean saves) {
		ShaderEditorApp.preferences.setBatterySaver(saves);
		BatteryLevelReceiver.updateFrameRate();
	}

	private static final String KEEPS = """
			#pragma se pass size=1x1
			#pragma se output keep=yes
			precision mediump float;
			#pragma se input self frame=previous
			uniform sampler2D self;
			uniform float runtime;
			#pragma se control min=0 max=1
			const float SIZE = 0.5;
			void main() {
				gl_FragColor = texture2D(self, vec2(SIZE)) + runtime;
			}
			""";

	// What the service shows has a world of its own: a new process goes on
	// with it, also after a turned value, and setting it starts it anew.
	@Test
	public void aWorldGoesOnUntilItIsSetAnew() throws Exception {
		set(Copies.On.BOTH, POND, KEEPS);
		assertEquals(-1, world(projects.wallpaper()));
		var first = new Wallpaper();
		first.show();
		worldIs(first.home(), 1);
		leave(first);
		assertEquals("too short", -1, world(projects.wallpaper()));
		first.show();
		worldIs(first.home(), 2);
		runs(first.home(), 20);
		leave(first);
		assertEquals(2, world(projects.wallpaper()));
		turn(.25);
		assertEquals("its copy", 2, world(projects.wallpaper()));

		var second = new Wallpaper();
		second.show();
		worldIs(second.home(), 3);
		assertEquals(20, runs(second.home(), 0), 0);
		runs(second.home(), 20);
		leave(second);
		assertEquals(3, world(projects.wallpaper()));

		// Update wallpaper: the world is the library's, which has none here.
		set(Copies.On.BOTH, POND, KEEPS);
		assertEquals(-1, world(projects.wallpaper()));
		var third = new Wallpaper();
		third.show();
		worldIs(third.home(), 4);
		assertEquals("the runtime goes on, as ever", 40,
				runs(third.home(), 0), 0);
	}

	// A new process knows both: the world, and the rate a third is of.
	@Test
	public void toSavePowerItsWorldGoesOnToo() throws Exception {
		set(Copies.On.BOTH, POND, KEEPS);
		var first = new Wallpaper();
		first.show();
		worldIs(first.home(), 1);
		draw(first.home(), 901, 45);
		leave(first);
		assertEquals(1, world(projects.wallpaper()));
		saves(true);
		for (int pixel = 2; pixel < 4; ++pixel) {
			var next = new Wallpaper();
			assertEquals(15, limit(next.home()));
			next.show();
			worldIs(next.home(), pixel);
			draw(next.home(), 301, 15);
			leave(next);
			assertEquals(pixel, world(projects.wallpaper()));
		}
	}

	@Test
	public void androidsPreviewLeavesTheWorld() throws Exception {
		set(Copies.On.BOTH, POND, KEEPS);
		LockScreenWallpaperTest.Unbound.preview = true;
		var preview = new Wallpaper();
		preview.show();
		worldIs(preview.home(), 1);
		runs(preview.home(), 20);
		leave(preview);
		assertEquals(-1, world(projects.wallpaper()));
	}

	// Android 14 has two engines show the one copy: the home screen's writes
	// it, and the lock screen's where it is alone.
	@Test
	public void theLockScreensEngineLeavesTheWorldOfHome() throws Exception {
		set(Copies.On.BOTH, POND, KEEPS);
		LockScreenWallpaperTest.Unbound.screens = WallpaperManager.FLAG_SYSTEM;
		var home = new Wallpaper();
		var lock = new Wallpaper();
		LockScreenWallpaperTest.Unbound.lockOnly = lock.engine;
		try {
			int pixel = 0;
			for (var one : List.of(home, lock, lock)) {
				if (pixel == 2) {
					home.end();
				}
				one.show();
				worldIs(one.home(), ++pixel);
				runs(one.home(), 20);
				leave(one);
				assertEquals(pixel == 2 ? 1 : pixel,
						world(projects.wallpaper()));
			}
		} finally {
			LockScreenWallpaperTest.Unbound.lockOnly = null;
		}
	}

	@Test
	public void theLockScreensCopyHasAWorldOfItsOwn() throws Exception {
		set(Copies.On.BOTH, POND, KEEPS);
		set(Copies.On.LOCK, POND, KEEPS);
		var wallpaper = new Wallpaper();
		wallpaper.show();
		worldIs(wallpaper.home(), 1);
		runs(wallpaper.home(), 20);
		leave(wallpaper);
		locked(true);
		wallpaper.show();
		worldIs(wallpaper.lock(), 2);
		runs(wallpaper.lock(), 20);
		leave(wallpaper);
		assertEquals(1, world(projects.wallpaper()));
		assertEquals(2, world(projects.lockScreen()));
	}

	// What the GL thread, which is none here, does before the view pauses.
	private static void leave(Wallpaper wallpaper) {
		ReflectionHelpers.<ShaderView>getField(wallpaper.engine, "front")
				.getEngine().keepState();
		wallpaper.hide();
	}

	// From now on the GPU has this in both pictures of the pass.
	private static void worldIs(ShaderView view, int pixel)
			throws Exception {
		var gpu = ReflectionHelpers.<FakeGlDevice>getField(view.getEngine(),
				"device");
		if (gpu.draws.isEmpty()) {
			StateFixture.awaitKept(view.getEngine());
		}
		view.getEngine().drawFrame();
		view.getEngine().drawFrame();
		for (var draw : gpu.draws) {
			gpu.texels.put(draw.target(), new float[]{pixel / 255f, 0, 0, 1});
		}
	}

	// What is kept beside the copy installed, or -1.
	private static int world(WallpaperSnapshots copies) throws Exception {
		var done = new CountDownLatch(1);
		Keep.later(done::countDown);
		assertTrue(done.await(30, TimeUnit.SECONDS));
		var copy = copies.current();
		var kept = copy.kept();
		var shader = kept.open(copy.entry());
		for (var one : kept.read(shader).values().entrySet()) {
			if (one.getKey().contains("RGBA8")) {
				return kept.bytes(shader, one.getValue())[0];
			}
		}
		return -1;
	}

	// One more frame of view, seconds after the one before; its runtime.
	private float runs(ShaderView view, int seconds) {
		now += TimeUnit.SECONDS.toNanos(seconds);
		var gpu = ReflectionHelpers.<FakeGlDevice>getField(view.getEngine(),
				"device");
		int before = gpu.draws.size();
		view.getEngine().drawFrame();
		// What is replaced may be drawn once more before.
		float[] runtime = null;
		for (var draw : gpu.draws.subList(before, gpu.draws.size())) {
			runtime = draw.uniforms().getOrDefault("runtime", runtime);
		}
		assertNotNull("nothing was drawn", runtime);
		return runtime[0];
	}

	private void drawOnFake(ShaderView view) {
		EngineHost host = ReflectionHelpers.getField(view, "host");
		var stands = (EngineHost) Proxy.newProxyInstance(
				EngineHost.class.getClassLoader(),
				new Class<?>[]{EngineHost.class}, (proxy, method, args) -> {
			if (method.getName().equals("nanoTime")) {
				return now;
			}
			try {
				method.setAccessible(true);
				return method.invoke(host, args);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
		});
		var engine = new ShaderEngine(stands, new FakeGlDevice());
		if (view.getEngine().takeCounts() != null) {
			engine.startCounts();
		}
		// As its view told the one before.
		engine.setSaves(ShaderEditorApp.preferences.isLowPowerMode());
		engine.setListener(ReflectionHelpers.getField(view.getEngine(),
				"listener"));
		ReflectionHelpers.setField(view, "engine", engine);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	private void set(Copies.On on, ProjectPath path, String text)
			throws IOException {
		File file = new File(folder.getRoot(), path.toString());
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
		var preparation = prepare(path);
		changed(done -> projects.setWallpaper(on, preparation, path, 1f,
				limit, path, null, (read, entry) -> OwnNumbers.NONE, null,
				done));
	}

	private Preparation prepare(ProjectPath path) {
		return Preparation.prepare(
				new DirectoryProjectFiles(folder.getRoot()), path,
				ProjectLimits.DEFAULT, UniformTable.builtins());
	}

	private void turn(double size) {
		changed(done -> projects.turnWallpaper(projects.wallpaper(),
				projects.wallpaper().current(),
				Map.of(SIZE, new double[]{size}), UniformTable.builtins(),
				done));
	}

	// The engines are told, as the app does.
	private static void changed(Consumer<FileTexts.Callback<Said>> change) {
		boolean[] done = {false};
		change.accept(problem -> {
			assertNull(problem);
			done[0] = true;
		});
		until("changed", () -> done[0]);
		LibraryLooks.showsInstalled(Copies.On.BOTH);
		loaded();
	}

	private void locked(boolean locked) {
		shadowOf(app.getSystemService(KeyguardManager.class))
				.setKeyguardLocked(locked);
	}

	// What was asked for before was read, handed over and written.
	private static void loaded() {
		shadowOf(Looper.getMainLooper()).idle();
		try {
			ExecutorService loader = ReflectionHelpers.getStaticField(
					Class.forName("de.markusfisch.android.shadereditor." +
							"service.WallpaperSnapshotLoader"), "LOADER");
			loader.submit(() -> {
			}).get(1, TimeUnit.MINUTES);
			shadowOf(Looper.getMainLooper()).idle();
			// What was saved as it was handed over.
			loader.submit(() -> {
			}).get(1, TimeUnit.MINUTES);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}
}
