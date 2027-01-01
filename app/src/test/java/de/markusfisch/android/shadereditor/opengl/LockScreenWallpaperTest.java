package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.Screens.until;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.KeyguardManager;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.SurfaceTexture;
import android.opengl.GLSurfaceView;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Looper;
import android.os.PowerManager;
import android.service.wallpaper.WallpaperService;
import android.view.Surface;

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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowWallpaperManager;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// One shader at home and another on the lock screen, on a wallpaper whose
// two pictures are drawn on a fake GPU each.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {LockScreenWallpaperTest.Unbound.class,
		LockScreenWallpaperTest.Manager.class})
public class LockScreenWallpaperTest {
	private static final int HOME = WallpaperManager.FLAG_SYSTEM;
	private static final int LOCK = WallpaperManager.FLAG_LOCK;
	private static final String GOING_AWAY =
			"android.wallpaper.keyguardgoingaway";
	private static final String APPEARING =
			"android.wallpaper.keyguardappearing";
	private static final String WAKING_UP = "android.wallpaper.wakingup";

	// An engine Android has not bound.
	@Implements(WallpaperService.Engine.class)
	public static class Unbound {
		static int screens;
		static boolean preview;
		// The one engine that is for the lock screen alone, or null.
		static Object lockOnly;
		@RealObject
		private WallpaperService.Engine engine;

		@Implementation
		protected boolean isPreview() {
			return preview;
		}

		@Implementation(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
		protected int getWallpaperFlags() {
			return engine == lockOnly ? LOCK : screens;
		}

		@Implementation(minSdk = Build.VERSION_CODES.O_MR1)
		protected void notifyColorsChanged() {
		}
	}

	// Which screens show the wallpaper that is set.
	@Implements(WallpaperManager.class)
	public static class Manager extends ShadowWallpaperManager {
		static int shows;

		@Implementation
		@Override
		protected WallpaperInfo getWallpaperInfo() {
			return (shows & HOME) != 0 ? super.getWallpaperInfo() : null;
		}

		@Implementation(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
		protected WallpaperInfo getWallpaperInfo(int which) {
			return (shows & which) != 0 ? super.getWallpaperInfo() : null;
		}
	}

	private static final ProjectPath MAIN = ProjectPath.of("Pond/main.frag");
	private static final String AT_HOME = lines("uniform float time;",
			"void main() { gl_FragColor = vec4(time); }");
	private static final String LOCKED = lines("uniform float time;",
			"void main() { gl_FragColor = vec4(1.0 - time); }");
	private static final String BY_LOCK = lines("uniform float time;",
			"uniform int screenLocked;", "uniform vec3 gravity;",
			"void main() { gl_FragColor = vec4(gravity, time) *",
			"float(screenLocked); }");

	@Rule
	public final Screens screens = new Screens();
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final Application app = RuntimeEnvironment.getApplication();
	private final FakeGlDevice homeGpu = new FakeGlDevice();
	private final FakeGlDevice lockGpu = new FakeGlDevice();
	private Projects projects;
	private WallpaperService.Engine wallpaper;

	@Before
	public void start() {
		projects = new Projects(app);
		Unbound.screens = HOME | LOCK;
		Unbound.preview = false;
		Manager.shows = HOME;
		keyguard(false);
	}

	@After
	public void end() {
		if (wallpaper != null) {
			loaded();
			wallpaper.onDestroy();
		}
		ShaderEditorApp.preferences.setBatterySaver(false);
	}

	@Test
	public void withoutACopyThereIsOnePictureForBoth() throws IOException {
		install(projects.wallpaper(), AT_HOME, 0);
		keyguard(true);
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		assertNull(lock());
		assertSame(home(), front());
		assertTrue(runs(home()));
		tell(Intent.ACTION_USER_PRESENT);
		assertSame(home(), front());
	}

	@Test
	public void theOneInFrontDrawsAndNothingIsBuiltAtAnUnlock()
			throws IOException {
		both();
		wallpaper();
		var home = drawing(home(), homeGpu);
		var lock = drawing(lock(), lockGpu);
		wallpaper.onVisibilityChanged(true);
		assertSame(home(), front());
		home.drawFrame();
		screenOffAndOn();
		assertRuns(lock(), home());
		lock.drawFrame();
		int homePrograms = homeGpu.programs.size();
		int lockPrograms = lockGpu.programs.size();
		assertTrue(homePrograms > 0 && lockPrograms > 0);

		for (int i = 0; i < 3; ++i) {
			keyguard(false);
			tell(Intent.ACTION_USER_PRESENT);
			assertRuns(home(), lock());
			int before = homeGpu.draws.size();
			home.drawFrame();
			// Its picture at once, not an empty frame.
			assertTrue(homeGpu.draws.size() > before);
			screenOffAndOn();
			assertRuns(lock(), home());
			before = lockGpu.draws.size();
			lock.drawFrame();
			assertTrue(lockGpu.draws.size() > before);
		}
		assertEquals(homePrograms, homeGpu.programs.size());
		assertEquals(lockPrograms, lockGpu.programs.size());
	}

	@Test
	public void eachHasItsOwnLimitAndBothSavePower() throws IOException {
		install(projects.wallpaper(), AT_HOME, 24);
		install(projects.lockScreen(), LOCKED, 12);
		wallpaper();
		assertEquals(24, limit(home()));
		assertEquals(12, limit(lock()));
		ShaderEditorApp.preferences.setBatterySaver(true);
		BatteryLevelReceiver.updateFrameRate();
		assertEquals(8, limit(home()));
		assertEquals(5, limit(lock()));
	}

	// Told by Android while it is in sight; nothing is built for it.
	@Test
	public void onALowBatteryItSlowsDownUntilItCharges()
			throws IOException {
		install(projects.wallpaper(), AT_HOME, 0);
		wallpaper();
		var engine = drawing(home(), homeGpu);
		wallpaper.onVisibilityChanged(true);
		engine.drawFrame();
		int programs = homeGpu.programs.size();
		assertEquals(0, limit(home()));
		battery(true, BatteryManager.BATTERY_STATUS_DISCHARGING);
		assertEquals(20, limit(home()));
		assertTrue(runs(home()));
		battery(true, BatteryManager.BATTERY_STATUS_CHARGING);
		assertEquals(0, limit(home()));
		battery(true, BatteryManager.BATTERY_STATUS_DISCHARGING);
		assertEquals(20, limit(home()));
		battery(false, BatteryManager.BATTERY_STATUS_DISCHARGING);
		assertEquals(0, limit(home()));
		engine.drawFrame();
		assertEquals(programs, homeGpu.programs.size());
	}

	private void battery(boolean low, int status) {
		new BatteryLevelReceiver().onReceive(app,
				new Intent(Intent.ACTION_BATTERY_CHANGED)
						.putExtra(BatteryManager.EXTRA_BATTERY_LOW, low)
						.putExtra(BatteryManager.EXTRA_STATUS, status));
	}

	// Woken by a finger: the keyguard still says locked as the screen
	// comes on, and Android tells only later that the user is present.
	@Test
	public void homeComesAsTheKeyguardBeginsToGo() throws IOException {
		both();
		keyguard(true);
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		assertRuns(lock(), home());
		command(GOING_AWAY);
		assertRuns(home(), lock());
		tell(Intent.ACTION_SCREEN_ON);
		assertRuns(home(), lock());
		command(APPEARING);
		assertRuns(lock(), home());
		command(GOING_AWAY);
		tell(Intent.ACTION_SCREEN_OFF);
		assertRuns(lock(), home());
	}

	@Test
	public void outOfSightNeitherRuns() throws IOException {
		both();
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		wallpaper.onVisibilityChanged(false);
		screenOffAndOn();
		assertSame(lock(), front());
		assertFalse(runs(home()) || runs(lock()));
		// Unlocked meanwhile and told to nobody.
		keyguard(false);
		wallpaper.onVisibilityChanged(true);
		assertRuns(home(), lock());
	}

	// What is on the surface is what Android shows as the screen comes on.
	@Test
	public void lockedOutOfSightItDrawsOneFrameAndRests() throws IOException {
		both();
		wallpaper();
		drawing(lock(), lockGpu).onHidden();
		wallpaper.onVisibilityChanged(true);
		assertFalse(lock().isStill());
		wallpaper.onVisibilityChanged(false);
		lockedOnASurface();
		assertSame(lock(), front());
		assertTrue(lock().isStill() && runs(lock()));
		// Neither camera nor microphone starts for it.
		assertTrue(ReflectionHelpers.<Boolean>getField(lock().getEngine(),
				"paused"));
		drawn(lock());
		assertFalse(runs(home()) || runs(lock()));
		wallpaper.onVisibilityChanged(true);
		assertRuns(lock(), home());
		assertFalse(ReflectionHelpers.<Boolean>getField(lock().getEngine(),
				"paused"));
	}

	// Woken before that frame is there, it runs on.
	@Test
	public void wokenBeforeThatFrameItRuns() throws IOException {
		both();
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		wallpaper.onVisibilityChanged(false);
		lockedOnASurface();
		assertTrue(lock().isStill());
		wallpaper.onVisibilityChanged(true);
		assertFalse(lock().isStill());
		shadowOf(Looper.getMainLooper()).idle();
		assertRuns(lock(), home());
	}

	@Test
	public void anEngineForOneScreenShowsThatOnes() throws IOException {
		both();
		Unbound.screens = LOCK;
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		assertRuns(lock(), home());
		Unbound.screens = HOME;
		wallpaper.onWallpaperFlagsChanged(HOME);
		assertRuns(home(), lock());
		screenOffAndOn();
		assertRuns(home(), lock());
		Unbound.screens = HOME | LOCK;
		wallpaper.onWallpaperFlagsChanged(HOME | LOCK);
		assertRuns(lock(), home());
	}

	// Android 6 has no flags.
	@Test
	@Config(sdk = 23)
	public void beforeAndroid14TheKeyguardSays() throws IOException {
		both();
		keyguard(true);
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		assertRuns(lock(), home());
		keyguard(false);
		tell(Intent.ACTION_USER_PRESENT);
		assertRuns(home(), lock());
	}

	@Test
	public void androidsPreviewIsOfTheHomeScreen() throws IOException {
		both();
		keyguard(true);
		Unbound.preview = true;
		wallpaper();
		assertNull(lock());
		assertSame(home(), front());
		assertEquals("0.0", drawnFirst(home()));
	}

	// Somebody chose another shader there: home's would look like a mistake.
	@Test
	public void thePreviewOpenedForTheLockScreenIsOfItsCopy()
			throws IOException {
		both();
		Unbound.preview = true;
		var activity = screens.build(android.app.Activity.class).setup().get();
		assertTrue(LiveWallpaper.pick(activity, true));
		try {
			wallpaper();
			assertEquals("1.0", drawnFirst(home()));
			assertNull(lock());
			// Nor does it make the other ready.
			settled(home());
			assertNull(lock());
			assertFalse(warms(home()));
			// The wallpaper that runs behind it stays as it was.
			Unbound.preview = false;
			loaded();
			wallpaper.onDestroy();
			wallpaper();
			assertEquals("0.0", drawnFirst(home()));
			assertNotNull(lock());
		} finally {
			LiveWallpaper.picked();
		}
		loaded();
		wallpaper.onDestroy();
		Unbound.preview = true;
		wallpaper();
		assertEquals("0.0", drawnFirst(home()));
		LiveWallpaper.pick(activity, false);
		loaded();
		wallpaper.onDestroy();
		wallpaper();
		assertEquals("0.0", drawnFirst(home()));
	}

	// Its settings button has the copy turned, which the preview shows then.
	@Test
	public void thePreviewOfTheLockScreenFollowsItsCopy() throws IOException {
		both();
		Unbound.preview = true;
		LiveWallpaper.pick(screens.build(android.app.Activity.class).setup()
				.get(), true);
		try {
			wallpaper();
			assertEquals("1.0", drawnFirst(home()));
			install(projects.lockScreen(), AT_HOME, 0);
			ShaderWallpaperService.lockScreenChanged();
			loaded();
			assertEquals("0.0", drawnFirst(home()));
		} finally {
			LiveWallpaper.picked();
		}
	}

	// The GPU refused the lock screen's copy since.
	@Test
	public void thePreviewWithoutALockCopyIsOfTheHomeScreens()
			throws IOException {
		install(projects.wallpaper(), AT_HOME, 0);
		Unbound.preview = true;
		LiveWallpaper.pick(screens.build(android.app.Activity.class).setup()
				.get(), true);
		try {
			wallpaper();
			assertEquals("0.0", drawnFirst(home()));
		} finally {
			LiveWallpaper.picked();
		}
	}

	// Which of AT_HOME and LOCKED view was given, by what it is at the start.
	private static String drawnFirst(ShaderView view) {
		Preparation given = ReflectionHelpers.getField(view, "runtimeOwner");
		return String.join("\n", given.plan().programs().get(0)
				.lines()).contains("1.0 - time")
				? "1.0" : "0.0";
	}

	// The process started again behind the keyguard: the home screen's shader
	// and its sensors stay out of it.
	@Test
	public void startedLockedHomeNeverHasAShaderInFront() throws IOException {
		both();
		keyguard(true);
		created();
		wallpaper.onVisibilityChanged(true);
		read();
		var main = shadowOf(Looper.getMainLooper());
		while (!main.isIdle()) {
			main.runOneTask();
			assertFalse(front() == home() && ReflectionHelpers.getField(
					home(), "runtimeOwner") != null);
		}
		assertRuns(lock(), home());
	}

	// Android tells it only when it changes.
	@Test
	public void theLockCopyKnowsTheOffsetToldBeforeItCame()
			throws IOException {
		both();
		created();
		wallpaper.onOffsetsChanged(.5f, .25f, 0, 0, 0, 0);
		loaded();
		assertEquals("0.5 0.25", offset(home()));
		assertEquals("0.5 0.25", offset(lock()));
	}

	// Set apart there are two engines with a copy each.
	@Test
	public void refusedInOneEngineTheOtherLetsGoToo() throws IOException {
		both();
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		assertTrue(projects.lockScreen().uninstall(
				projects.lockScreen().current()));
		screenOffAndOn();
		assertRuns(lock(), home());
		refusedByGpu(lock());
		until("home", () -> lock() == null);
		assertRuns(home(), null);
	}

	// Lockdown in the power menu, before Android 15 tells of it.
	@Test
	@Config(sdk = 23)
	public void aKeyguardThatComesWithTheScreenOnIsSeen()
			throws IOException {
		both();
		keyguard(true);
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		keyguard(false);
		tell(Intent.ACTION_USER_PRESENT);
		assertRuns(home(), lock());
		wallpaper.onVisibilityChanged(false);
		keyguard(true);
		wallpaper.onVisibilityChanged(true);
		assertRuns(lock(), home());
	}

	// Not the copy before either, and no other try.
	@Test
	public void whatTheGpuRefusesLeavesTheHomeScreensForGood()
			throws IOException {
		both();
		install(projects.lockScreen(), LOCKED + "\n", 0);
		keyguard(true);
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		var refused = lock();
		assertRuns(refused, home());
		refusedByGpu(refused);
		until("home", () -> front() == home());
		assertNull(lock());
		assertTrue(runs(home()));
		assertFalse(runs(refused));
		assertNull(projects.lockScreen().current());
		assertNotNull(projects.wallpaper().current());
		ShaderWallpaperService.lockScreenChanged();
		loaded();
		assertNull(lock());
	}

	@Test
	public void aNewCopyIsShownAndARemovedOneLeavesNothing()
			throws IOException {
		install(projects.wallpaper(), AT_HOME, 0);
		keyguard(true);
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		int receivers = shadowOf(app).getRegisteredReceivers().size();
		assertRuns(home(), null);

		install(projects.lockScreen(), LOCKED, 0);
		ShaderWallpaperService.lockScreenChanged();
		loaded();
		assertRuns(lock(), home());
		var first = lock();
		assertEquals(receivers,
				shadowOf(app).getRegisteredReceivers().size());

		assertNull(projects.lockScreen().uninstall());
		ShaderWallpaperService.lockScreenChanged();
		loaded();
		assertNull(lock());
		assertRuns(home(), first);
		assertEquals(receivers,
				shadowOf(app).getRegisteredReceivers().size());
	}

	// An unreadable copy: the home screen's, and nobody is told.
	@Test
	public void aBrokenCopyShowsTheHomeScreens() throws IOException {
		both();
		Files.write(new File(projects.lockScreen().current().folder(),
				MAIN.toString()).toPath(), "#include \"none.glsl\"\n"
				.getBytes(StandardCharsets.UTF_8));
		keyguard(true);
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		assertNull(lock());
		assertRuns(home(), null);
	}

	@Test
	public void thePhonesColoursAreAskedOfTheHomeScreensAlone()
			throws IOException {
		both();
		keyguard(true);
		wallpaper();
		assertTrue(asksForPicture(home()));
		assertFalse(asksForPicture(lock()));
	}

	@Test
	public void endedItLeavesNothingBehind() throws IOException {
		int receivers = shadowOf(app).getRegisteredReceivers().size();
		both();
		keyguard(true);
		wallpaper();
		wallpaper.onVisibilityChanged(true);
		var views = new ShaderView[]{home(), lock()};
		wallpaper.onDestroy();
		wallpaper = null;
		assertFalse(runs(views[0]) || runs(views[1]));
		assertEquals(receivers,
				shadowOf(app).getRegisteredReceivers().size());
		ShaderWallpaperService.lockScreenChanged();
		loaded();
	}

	// Android 14 and later: another app's picture at home.
	@Test
	public void oursOnTheLockScreenAloneIsActive() {
		assertFalse(ShaderWallpaperService.isActive(app));
		setOurs();
		Manager.shows = LOCK;
		assertTrue(ShaderWallpaperService.isActive(app));
		// So that the home screen can still be asked for.
		assertFalse(ShaderWallpaperService.isAtHome(app));
		Manager.shows = 0;
		assertFalse(ShaderWallpaperService.isActive(app));
		Manager.shows = HOME;
		assertTrue(ShaderWallpaperService.isAtHome(app));
	}

	private void setOurs() {
		shadowOf(app).grantPermissions(
				"android.permission.SET_WALLPAPER_COMPONENT");
		ReflectionHelpers.callInstanceMethod(
				WallpaperManager.getInstance(app), "setWallpaperComponent",
				ClassParameter.from(ComponentName.class, new ComponentName(
						app, ShaderWallpaperService.class)));
	}

	@Test
	public void theFirstChangeCompilesNothing() throws Exception {
		both();
		for (boolean locked : new boolean[]{true, false}) {
			keyguard(locked);
			wallpaper();
			var front = locked ? lock() : home();
			var other = locked ? home() : lock();
			var gpu = new FakeGlDevice();
			var engine = drawing(other, gpu);
			engine.onHidden();
			settled(front);
			assertTrue(warms(other));
			assertRuns(front, other);
			// Nothing asks for frames without end.
			assertEquals(GLSurfaceView.RENDERMODE_WHEN_DIRTY,
					other.getRenderMode());
			made(other);
			assertFalse(warms(other));
			assertRuns(front, other);
			assertEquals(0, gpu.draws.size());
			int programs = gpu.programs.size();
			assertTrue(programs > 0);

			keyguard(!locked);
			tell(locked ? Intent.ACTION_USER_PRESENT
					: Intent.ACTION_SCREEN_OFF);
			assertRuns(other, front);
			renderer(other).onSurfaceChanged(null, 8, 4);
			renderer(other).onDrawFrame(null);
			assertTrue(gpu.draws.size() > 0);
			assertEquals(programs, gpu.programs.size());
			wallpaper.onDestroy();
			wallpaper = null;
		}
	}

	@Test
	public void anotherCopyForTheOneNotInFrontIsMadeReady()
			throws Exception {
		both();
		wallpaper();
		drawing(lock(), lockGpu).onHidden();
		settled(home());
		made(lock());
		assertFalse(warms(lock()));
		install(projects.lockScreen(), LOCKED + "\n", 0);
		ShaderWallpaperService.lockScreenChanged();
		loaded();
		assertTrue(warms(lock()));
		made(lock());
		assertFalse(warms(lock()));
	}

	@Test
	public void anUnlockInTheMidstOfItShowsHome() throws IOException {
		both();
		keyguard(true);
		wallpaper();
		settled(lock());
		assertTrue(warms(home()));
		keyguard(false);
		tell(Intent.ACTION_USER_PRESENT);
		assertFalse(warms(home()));
		assertRuns(home(), lock());
	}

	@Test
	public void aTurnInTheMidstOfItIsDrawnAtTheNewSize() throws IOException {
		both();
		wallpaper();
		var engine = drawing(lock(), lockGpu);
		engine.onHidden();
		settled(home());
		renderer(lock()).onSurfaceChanged(null, 8, 4);
		renderer(lock()).onDrawFrame(null);
		assertTrue(warms(lock()));
		renderer(lock()).onSurfaceChanged(null, 4, 8);
		renderer(lock()).onDrawFrame(null);
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(warms(lock()));
		int programs = lockGpu.programs.size();
		screenOffAndOn();
		assertRuns(lock(), home());
		renderer(lock()).onSurfaceChanged(null, 4, 8);
		renderer(lock()).onDrawFrame(null);
		assertTrue(lockGpu.draws.size() > 0);
		assertEquals(programs, lockGpu.programs.size());
	}

	@Test
	public void outOfSightNothingIsMadeReady() throws IOException {
		both();
		wallpaper();
		settled(home());
		assertTrue(warms(lock()));
		wallpaper.onVisibilityChanged(false);
		assertFalse(warms(lock()) || runs(lock()) || runs(home()));
		settled(home());
		assertTrue(warms(lock()));
	}

	@Test
	public void toSavePowerNothingIsMadeReady() throws IOException {
		both();
		ShaderEditorApp.preferences.setBatterySaver(true);
		wallpaper();
		settled(home());
		assertFalse(warms(lock()));
		ShaderEditorApp.preferences.setBatterySaver(false);
		BatteryLevelReceiver.updateFrameRate();
		assertTrue(warms(lock()));
		ShaderEditorApp.preferences.setBatterySaver(true);
		BatteryLevelReceiver.updateFrameRate();
		assertFalse(warms(lock()));
	}

	@Test
	public void anEngineForOneScreenMakesNothingReady() throws IOException {
		both();
		Unbound.screens = HOME;
		wallpaper();
		settled(home());
		assertFalse(warms(lock()));
	}

	// Once a process ended, Android 16 tells of one of the two it shows, and
	// of none that it does not show.
	@Test
	public void anEngineThatRunsIsShownAlsoWhereAndroidForgotIt()
			throws IOException {
		setOurs();
		int[] both = {HOME, LOCK};
		for (int i = 0; i < 2; ++i) {
			Unbound.screens = both[i];
			Manager.shows = both[1 - i];
			assertEquals(i == 1, ShaderWallpaperService.isAtHome(app));
			wallpaper();
			assertTrue(ShaderWallpaperService.isAtHome(app));
			Manager.shows = 0;
			assertEquals(i == 0, ShaderWallpaperService.isAtHome(app));
			assertTrue(ShaderWallpaperService.isActive(app));
			Unbound.preview = true;
			assertFalse(ShaderWallpaperService.isActive(app));
			Unbound.preview = false;
			wallpaper.onDestroy();
			wallpaper = null;
			assertFalse(ShaderWallpaperService.isActive(app));
		}
	}

	// Each time while the other one is being made ready.
	@Test
	public void aHundredChangesLeaveNothing() throws IOException {
		install(projects.wallpaper(), AT_HOME, 0);
		wallpaper();
		settled(home());
		int receivers = shadowOf(app).getRegisteredReceivers().size();
		Set<Thread> threads = glThreads();
		for (int i = 0; i < 100; ++i) {
			install(projects.lockScreen(), LOCKED, 0);
			ShaderWallpaperService.lockScreenChanged();
			loaded();
			assertTrue(warms(lock()));
			projects.lockScreen().uninstall();
			ShaderWallpaperService.lockScreenChanged();
			loaded();
			assertRuns(home(), null);
		}
		assertEquals(receivers,
				shadowOf(app).getRegisteredReceivers().size());
		Set<Thread> left = glThreads();
		left.removeAll(threads);
		assertEquals(Set.of(), left);
	}

	// Those that draw. One is of its class from its start on, and has its
	// name only once it runs; whoever ends it waits until it says that it
	// has, and it may live on for a moment.
	private static Set<Thread> glThreads() {
		return Thread.getAllStackTraces().keySet().stream()
				.filter(thread -> thread.getClass().getName().equals(
						GLSurfaceView.class.getName() + "$GLThread") &&
						!ReflectionHelpers.<Boolean>getField(thread,
								"mExited"))
				.collect(Collectors.toSet());
	}

	private static boolean warms(ShaderView view) {
		return ReflectionHelpers.getField(view, "warming");
	}

	private static GLSurfaceView.Renderer renderer(ShaderView view) {
		return ReflectionHelpers.getField(view, "mRenderer");
	}

	// In sight, view drew what it was given and says so.
	private void settled(ShaderView view) {
		var engine = view.getEngine();
		ReflectionHelpers.setField(engine, "framed", engine.requested());
		wallpaper.onVisibilityChanged(true);
		ReflectionHelpers.<ShaderEngine.Listener>getField(engine,
				"listener").onSettled(engine.requested(), true);
		shadowOf(Looper.getMainLooper()).idle();
	}

	// The frames of view, which has no surface here, until all is made.
	private static void made(ShaderView view) {
		renderer(view).onSurfaceChanged(null, 8, 4);
		until("made", () -> {
			if (warms(view)) {
				renderer(view).onDrawFrame(null);
			}
			return !warms(view);
		});
	}

	private void both() throws IOException {
		install(projects.wallpaper(), AT_HOME, 0);
		install(projects.lockScreen(), LOCKED, 0);
	}

	private void wallpaper() {
		created();
		loaded();
	}

	private void created() {
		wallpaper = Robolectric.buildService(ShaderWallpaperService.class)
				.create().get().onCreateEngine();
		wallpaper.onCreate(wallpaper.getSurfaceHolder());
	}

	private static String offset(ShaderView view) {
		Object inputs = ReflectionHelpers.getField(view.getEngine(),
				"inputs");
		return ReflectionHelpers.getField(inputs, "offsetX") + " " +
				ReflectionHelpers.getField(inputs, "offsetY");
	}

	private ShaderView home() {
		return ReflectionHelpers.getField(wallpaper, "view");
	}

	private ShaderView lock() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				wallpaper, "lock"), "view");
	}

	private ShaderView front() {
		return ReflectionHelpers.getField(wallpaper, "front");
	}

	private static boolean runs(ShaderView view) {
		return ReflectionHelpers.getField(view, "resumed");
	}

	// hidden: its engine lets go of sensors, camera and microphone.
	private void assertRuns(ShaderView one, ShaderView other) {
		assertNotSame(one, other);
		assertSame(one, front());
		assertTrue(runs(one));
		if (other != null) {
			assertFalse(runs(other));
			assertTrue(ReflectionHelpers.<Boolean>getField(
					other.getEngine(), "hidden"));
		}
	}

	private static int limit(ShaderView view) {
		return ReflectionHelpers.callInstanceMethod(ShaderView.class, view,
				"limit");
	}

	// The engine of view, on gpu instead of the one there is not.
	private static ShaderEngine drawing(ShaderView view, FakeGlDevice gpu) {
		var before = view.getEngine();
		var engine = new ShaderEngine(ReflectionHelpers.getField(view,
				"host"), gpu);
		ReflectionHelpers.setField(view, "engine", engine);
		engine.setPlan((Preparation) ReflectionHelpers.getField(view,
				"runtimeOwner"), 1f, ShaderView.ONE_PICTURE, null);
		assertNotSame(before, engine);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		return engine;
	}

	private static boolean asksForPicture(ShaderView view) {
		return !ReflectionHelpers.<java.util.List<?>>getField(
				ReflectionHelpers.getField(view.getEngine(), "thumbnails"),
				"requests").isEmpty();
	}

	private void refusedByGpu(ShaderView view) {
		ReflectionHelpers.<ShaderEngine.Listener>getField(view.getEngine(),
				"listener").onSettled(view.getEngine().requested(), false);
	}

	// The phone's lock waits some seconds after the dark, and tells nobody
	// when it comes.
	@Test
	public void darkBeforeTheLockItDrawsOnePictureAsLocked()
			throws IOException {
		secure(true);
		for (boolean saves : new boolean[]{false, true}) {
			ShaderEditorApp.preferences.setBatterySaver(saves);
			BatteryLevelReceiver.updateFrameRate();
			oneForBoth(BY_LOCK);
			assertEquals(0f, last("screenLocked"), 0);
			float time = last("time");
			int draws = drawn(homeGpu).size();
			dark();
			assertTrue(home().isStill());
			drawn(home());
			assertEquals(draws + 1, drawn(homeGpu).size());
			assertEquals(1f, last("screenLocked"), 0);
			assertTrue(last("time") > time && last("time") < time + .2f);
			keyguard(true);
			command(APPEARING);
			assertFalse(runs(home()));
			light();
			assertTrue(runs(home()));
			home().getEngine().drawFrame();
			assertFalse(sensorsRest(home()));
			wallpaper.onDestroy();
		}
		wallpaper = null;
	}

	@Test
	@Config(sdk = 23)
	public void soItDoesOnAndroid6() throws IOException {
		secure(true);
		oneForBoth(BY_LOCK);
		dark();
		drawn(home());
		assertEquals(1f, last("screenLocked"), 0);
	}

	// What it drew in sight meanwhile may be the middle of a change.
	@Test
	public void toldOfTheDarkInSightItDrawsOnceOutOfIt()
			throws IOException {
		secure(true);
		oneForBoth(BY_LOCK);
		power(false);
		tell(Intent.ACTION_SCREEN_OFF);
		assertFalse(home().isStill());
		wallpaper.onVisibilityChanged(false);
		drawn(home());
		assertEquals(1f, last("screenLocked"), 0);
	}

	@Test
	public void wokenBeforeTheLockItIsUnlockedAtOnce() throws IOException {
		secure(true);
		oneForBoth(BY_LOCK);
		dark();
		drawn(home());
		power(true);
		command(WAKING_UP);
		drawn(home());
		assertEquals(0f, last("screenLocked"), 0);
		tell(Intent.ACTION_SCREEN_ON);
		assertFalse(runs(home()));
		wallpaper.onVisibilityChanged(true);
		home().getEngine().drawFrame();
		assertEquals(0f, last("screenLocked"), 0);
	}

	@Test
	public void withoutAKeyguardItIsNeverLocked() throws IOException {
		oneForBoth(BY_LOCK);
		dark();
		assertFalse(home().isStill());
		light();
		home().getEngine().drawFrame();
		assertEquals(0f, last("screenLocked"), 0);
	}

	// No PIN: that there is a keyguard is known once it was seen.
	@Test
	public void aKeyguardToSwipeAwayIsKnownOnceItWasSeen()
			throws IOException {
		oneForBoth(BY_LOCK);
		screenOffAndOn();
		keyguard(false);
		tell(Intent.ACTION_USER_PRESENT);
		dark();
		drawn(home());
		assertEquals(1f, last("screenLocked"), 0);
		// None chosen since: no longer after the next waking.
		light();
		dark();
		assertFalse(runs(home()));
		light();
		dark();
		home().getEngine().drawFrame();
		assertEquals(0f, last("screenLocked"), 0);
	}

	@Test
	public void whatDoesNotReadTheLockDrawsNothingInTheDark()
			throws IOException {
		secure(true);
		oneForBoth(AT_HOME);
		dark();
		assertFalse(runs(home()));
	}

	// The lock screen's picture is there already.
	@Test
	public void lockedBeforeTheDarkItDrawsNoOther() throws IOException {
		secure(true);
		oneForBoth(BY_LOCK);
		keyguard(true);
		command(APPEARING);
		home().getEngine().drawFrame();
		assertEquals(1f, last("screenLocked"), 0);
		dark();
		assertFalse(runs(home()));
	}

	@Test
	public void darkBeforeTheLockTheLockScreensCopyIsDrawn()
			throws IOException {
		secure(true);
		install(projects.wallpaper(), BY_LOCK, 0);
		install(projects.lockScreen(), BY_LOCK, 0);
		wallpaper();
		drawing(lock(), lockGpu).onHidden();
		surface();
		wallpaper.onVisibilityChanged(true);
		assertRuns(home(), lock());
		dark();
		assertSame(lock(), front());
		assertFalse(runs(home()));
		drawn(lock());
		assertEquals(1f, last(lockGpu, "screenLocked"), 0);
		power(true);
		command(WAKING_UP);
		assertSame(home(), front());
		assertTrue(home().isStill());
		wallpaper.onVisibilityChanged(true);
		assertRuns(home(), lock());
	}

	// Lockdown with the screen on: the command alone tells of the keyguard.
	@Test
	public void keyguardComingInSightIsTheLockForOneShaderToo()
			throws IOException {
		secure(true);
		oneForBoth(BY_LOCK);
		keyguard(true);
		command(APPEARING);
		home().getEngine().drawFrame();
		assertEquals(1f, last("screenLocked"), 0);
	}

	// As above, the dark comes before another frame does.
	@Test
	public void afterThatTheDarkShowsTheLock() throws IOException {
		secure(true);
		oneForBoth(BY_LOCK);
		keyguard(true);
		command(APPEARING);
		home().getEngine().drawFrame();
		dark();
		if (home().isStill()) {
			drawn(home());
		}
		assertEquals(1f, last("screenLocked"), 0);
	}

	// Woken by a finger: the keyguard goes, USER_PRESENT comes later.
	@Test
	public void goingAwayIsUnlockedForOneShaderToo()
			throws IOException {
		secure(true);
		oneForBoth(BY_LOCK);
		dark();
		drawn(home());
		keyguard(true);
		power(true);
		command(WAKING_UP);
		command(GOING_AWAY);
		if (home().isStill()) {
			drawn(home());
		}
		assertEquals(0f, last("screenLocked"), 0);
		wallpaper.onVisibilityChanged(true);
		home().getEngine().drawFrame();
		assertEquals(0f, last("screenLocked"), 0);
	}

	// No PIN, and the shader came after the keyguard was seen.
	@Test
	public void aShaderSetAfterTheKeyguardWasSeenKnowsIt()
			throws IOException {
		install(projects.wallpaper(), BY_LOCK, 0);
		keyguard(true);
		wallpaper();
		keyguard(false);
		tell(Intent.ACTION_USER_PRESENT);
		drawing(home(), homeGpu);
		surface();
		wallpaper.onVisibilityChanged(true);
		home().getEngine().drawFrame();
		dark();
		drawn(home());
		assertEquals(1f, last("screenLocked"), 0);
	}

	// On a phone programs are built beside the GL thread: the frames until
	// then are empty, and none of them is the one.
	@Test
	public void aCopyNotBuiltYetIsWaitedForInTheDark()
			throws IOException {
		secure(true);
		install(projects.wallpaper(), BY_LOCK, 0);
		install(projects.lockScreen(), BY_LOCK, 0);
		wallpaper();
		var builds = builtLater(lock(), lockGpu);
		surface();
		wallpaper.onVisibilityChanged(true);
		dark();
		assertSame(lock(), front());
		var renderer = ReflectionHelpers.<GLSurfaceView.Renderer>getField(
				lock(), "mRenderer");
		renderer.onDrawFrame(null);
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(0, drawn(lockGpu).size());
		assertTrue(lock().isStill());
		builds.get(0).run();
		drawn(lock());
		assertEquals(1f, last(lockGpu, "screenLocked"), 0);
	}

	// The dark frame goes on from what was made ahead, on the real surface.
	@Test
	public void lockedWhileItsCopyIsMadeReadyItIsDrawn()
			throws IOException {
		secure(true);
		install(projects.wallpaper(), BY_LOCK, 0);
		install(projects.lockScreen(), BY_LOCK, 0);
		wallpaper();
		var builds = builtLater(lock(), lockGpu);
		surface();
		settled(home());
		assertTrue(warms(lock()));
		renderer(lock()).onSurfaceChanged(null, 8, 4);
		renderer(lock()).onDrawFrame(null);
		assertEquals(1, builds.size());
		dark();
		assertSame(lock(), front());
		assertFalse(warms(lock()));
		renderer(lock()).onDrawFrame(null);
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(lock().isStill());
		builds.get(0).run();
		drawn(lock());
		assertEquals(1, builds.size());
		assertEquals(1f, last(lockGpu, "screenLocked"), 0);
		keyguard(true);
		light();
		assertRuns(lock(), home());
	}

	// It says that it stands only once, and nothing is made in the dark.
	@Test
	public void drawnInTheDarkItMakesTheOtherReadyAsTheScreenComesOn()
			throws IOException {
		secure(true);
		install(projects.wallpaper(), BY_LOCK, 0);
		install(projects.lockScreen(), BY_LOCK, 0);
		wallpaper();
		drawing(lock(), lockGpu).onHidden();
		surface();
		dark();
		drawn(lock());
		assertFalse(warms(home()));
		keyguard(true);
		light();
		assertRuns(lock(), home());
		assertTrue(warms(home()));
	}

	// The engine of view, out of sight, on gpu: its programs are made when the
	// test runs them.
	private static List<Runnable> builtLater(ShaderView view,
			FakeGlDevice gpu) {
		var builds = new ArrayList<Runnable>();
		var engine = new ShaderEngine(ReflectionHelpers.getField(view,
				"host"), gpu, (link, version, over) -> builds.add(() -> {
			link.run(false);
			over.run();
		}));
		ReflectionHelpers.setField(view, "engine", engine);
		engine.setPlan((Preparation) ReflectionHelpers.getField(view,
				"runtimeOwner"), 1f, ShaderView.ONE_PICTURE, null);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		engine.onHidden();
		return builds;
	}

	// In sight on a surface, with a first frame drawn.
	private void oneForBoth(String text) throws IOException {
		install(projects.wallpaper(), text, 0);
		keyguard(false);
		wallpaper();
		drawing(home(), homeGpu);
		surface();
		wallpaper.onVisibilityChanged(true);
		home().getEngine().drawFrame();
	}

	private float last(String uniform) {
		return last(homeGpu, uniform);
	}

	private static float last(FakeGlDevice gpu, String uniform) {
		var drawn = drawn(gpu);
		return drawn.get(drawn.size() - 1).uniforms().get(uniform)[0];
	}

	// The draws of BY_LOCK, without those that only show its picture.
	private static List<FakeGlDevice.Draw> drawn(FakeGlDevice gpu) {
		var drawn = new ArrayList<FakeGlDevice.Draw>();
		for (var draw : gpu.draws) {
			if (draw.uniforms().containsKey("screenLocked")) {
				drawn.add(draw);
			}
		}
		return drawn;
	}

	// The frame in the dark comes, and view rests again.
	private void drawn(ShaderView view) {
		assertTrue(view.isStill() && runs(view));
		ReflectionHelpers.<GLSurfaceView.Renderer>getField(view, "mRenderer")
				.onDrawFrame(null);
		assertTrue(sensorsRest(view));
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(view.isStill() || runs(view));
	}

	private static boolean sensorsRest(ShaderView view) {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				view.getEngine(), "sources"), "hidden");
	}

	private void dark() {
		power(false);
		wallpaper.onVisibilityChanged(false);
		tell(Intent.ACTION_SCREEN_OFF);
	}

	private void light() {
		power(true);
		tell(Intent.ACTION_SCREEN_ON);
		wallpaper.onVisibilityChanged(true);
	}

	private void power(boolean on) {
		shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(on);
	}

	private void secure(boolean secure) {
		shadowOf(app.getSystemService(KeyguardManager.class))
				.setIsDeviceSecure(secure);
	}

	private void surface() {
		ReflectionHelpers.setField(wallpaper.getSurfaceHolder(), "mSurface",
				new Surface(new SurfaceTexture(0)) {
					@Override
					public boolean isValid() {
						return true;
					}
				});
	}

	// Up to where the frame is asked for: the main thread is not told yet
	// that it is there.
	private void lockedOnASurface() {
		surface();
		keyguard(true);
		// Before the main thread goes on.
		ShaderEditorApp.lockWatch.onReceive(app,
				new Intent(Intent.ACTION_SCREEN_OFF));
	}

	private void keyguard(boolean locked) {
		shadowOf(app.getSystemService(KeyguardManager.class))
				.setKeyguardLocked(locked);
	}

	private void screenOffAndOn() {
		keyguard(true);
		tell(Intent.ACTION_SCREEN_OFF);
		tell(Intent.ACTION_SCREEN_ON);
	}

	private void tell(String action) {
		app.sendBroadcast(new Intent(action));
		shadowOf(Looper.getMainLooper()).idle();
	}

	private void command(String action) {
		wallpaper.onCommand(action, 0, 0, 0, null, false);
	}

	// What was asked for before was read and handed over.
	private static void loaded() {
		read();
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static void read() {
		try {
			ExecutorService loader = ReflectionHelpers.getStaticField(
					Class.forName("de.markusfisch.android.shadereditor." +
							"service.WallpaperSnapshotLoader"), "LOADER");
			loader.submit(() -> {
			}).get(1, TimeUnit.MINUTES);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	private void install(WallpaperSnapshots to, String text, int limit)
			throws IOException {
		File file = new File(folder.getRoot(), MAIN.toString());
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
		var preparation = Preparation.prepare(
				new DirectoryProjectFiles(folder.getRoot()), MAIN,
				ProjectLimits.DEFAULT, UniformTable.builtins());
		done(done -> projects.setCopy(to, preparation, MAIN, 1f, limit,
				(read, entry) -> OwnNumbers.NONE, done));
	}

	private static void done(Consumer<FileTexts.Callback<Said>> change) {
		boolean[] done = {false};
		change.accept(problem -> {
			assertNull(problem);
			done[0] = true;
		});
		until("changed", () -> done[0]);
	}
}
