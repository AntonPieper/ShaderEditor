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
import android.os.Build;
import android.os.Looper;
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
import org.robolectric.shadows.ShadowWallpaperManager;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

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

	// An engine Android has not bound.
	@Implements(WallpaperService.Engine.class)
	public static class Unbound {
		static int screens;
		static boolean preview;

		@Implementation
		protected boolean isPreview() {
			return preview;
		}

		@Implementation(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
		protected int getWallpaperFlags() {
			return screens;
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
		BatteryLevelReceiver.updateRenderMode();
		for (var view : new ShaderView[]{home(), lock()}) {
			assertEquals(GLSurfaceView.RENDERMODE_WHEN_DIRTY,
					ReflectionHelpers.<Integer>getField(view,
							"requestedRenderMode").intValue());
		}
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
		wallpaper.onVisibilityChanged(true);
		assertFalse(lock().isStill());
		wallpaper.onVisibilityChanged(false);
		lockedOnASurface();
		assertSame(lock(), front());
		assertTrue(lock().isStill() && runs(lock()));
		// Neither camera nor microphone starts for it.
		assertTrue(ReflectionHelpers.<Boolean>getField(lock().getEngine(),
				"paused"));
		until("drawn", () -> !lock().isStill());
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
		assertEquals(receivers + 1,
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
		shadowOf(app).grantPermissions(
				"android.permission.SET_WALLPAPER_COMPONENT");
		ReflectionHelpers.callInstanceMethod(
				WallpaperManager.getInstance(app), "setWallpaperComponent",
				ClassParameter.from(ComponentName.class, new ComponentName(
						app, ShaderWallpaperService.class)));
		Manager.shows = LOCK;
		assertTrue(ShaderWallpaperService.isActive(app));
		// So that the home screen can still be asked for.
		assertFalse(ShaderWallpaperService.isAtHome(app));
		Manager.shows = 0;
		assertFalse(ShaderWallpaperService.isActive(app));
		Manager.shows = HOME;
		assertTrue(ShaderWallpaperService.isAtHome(app));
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

	// Up to where the frame is asked for: the main thread is not told yet
	// that it is there.
	private void lockedOnASurface() {
		ReflectionHelpers.setField(wallpaper.getSurfaceHolder(), "mSurface",
				new Surface(new SurfaceTexture(0)) {
					@Override
					public boolean isValid() {
						return true;
					}
				});
		keyguard(true);
		ReflectionHelpers.callInstanceMethod(ReflectionHelpers.getField(
				ReflectionHelpers.getField(wallpaper, "lock"), "watch"),
				"told", ClassParameter.from(String.class,
						Intent.ACTION_SCREEN_OFF));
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
