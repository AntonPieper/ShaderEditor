package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.KeyguardManager;
import android.app.WallpaperManager;
import android.os.Looper;
import android.service.wallpaper.WallpaperService;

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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import de.markusfisch.android.shadereditor.Screens;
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
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The runtime a wallpaper of a file starts at and saves: the service on a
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
		var preparation = Preparation.prepare(
				new DirectoryProjectFiles(folder.getRoot()), path,
				ProjectLimits.DEFAULT, UniformTable.builtins());
		changed(done -> projects.setWallpaper(on, preparation, path, 1f, 0,
				path, null, (read, entry) -> OwnNumbers.NONE, null, done));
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
