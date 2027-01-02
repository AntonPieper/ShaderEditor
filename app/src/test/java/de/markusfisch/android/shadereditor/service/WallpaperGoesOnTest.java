package de.markusfisch.android.shadereditor.service;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.app.Application;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// What the wallpaper that runs is given once another copy is installed.
@RunWith(RobolectricTestRunner.class)
public class WallpaperGoesOnTest {
	private static final ProjectPath MAIN = ProjectPath.of("Pond/main.frag");
	private static final Control.Key SIZE = new Control.Key(MAIN, "SIZE");
	private static final Control.Key SPEED = new Control.Key(MAIN,
			Control.TIME);
	private static final String KEPT = "Pond/main.frag\nc 4x2 RGBA8";
	private static final String PLAIN = """
			#pragma se control min=0 max=2
			uniform float time;
			#pragma se control min=0 max=1
			const float SIZE = 0.5;
			void main() {
				gl_FragColor = vec4(SIZE * time);
			}
			""";
	private static final String KEEPS = """
			#pragma se pass size=4x2
			#pragma se output keep=yes
			precision mediump float;
			#pragma se input self frame=previous
			uniform sampler2D self;
			#pragma se control min=0 max=1
			const float SIZE = 0.5;
			void main() {
				gl_FragColor = texture2D(self, vec2(SIZE));
			}
			""";

	// One plan the view was given: whether it goes on, and of what picture.
	private record Given(boolean goesOn, Object picture, String text) {
	}

	private static final class View extends ShaderView {
		final List<Given> given = new ArrayList<>();

		View(Context context) {
			super(context);
		}

		@Override
		public void setPlan(@NonNull Preparation preparation, float quality,
				@NonNull Object picture, long runtimeNanos) {
			given.add(new Given(false, picture, text(preparation)));
			super.setPlan(preparation, quality, picture, runtimeNanos);
		}

		@Override
		public void continuePlan(@NonNull Preparation preparation,
				float quality, @NonNull Object picture,
				@NonNull List<Tuning> tunings,
				@Nullable Tuning.Listener heard) {
			given.add(new Given(true, picture, text(preparation)));
			super.continuePlan(preparation, quality, picture, tunings, heard);
		}

		private static String text(Preparation preparation) {
			return new String(preparation.files().get(MAIN).bytes(),
					StandardCharsets.UTF_8);
		}
	}

	// An engine of the service: the home screen's, or the lock screen's.
	private final class Engine implements WallpaperSnapshotLoader.Host {
		final View view = new View(app);
		final WallpaperSnapshotLoader loader =
				new WallpaperSnapshotLoader(app, this);

		@Override
		public ShaderView view() {
			return view;
		}

		@Override
		public DataRecords.Shader getWallpaperShader() {
			return null;
		}

		@Override
		public void setDatabaseShader(@Nullable DataRecords.Shader shader) {
			loader.onDatabaseShader();
		}

		@Override
		public void saveRuntime() {
		}

		@Override
		public void onShaderSet(@NonNull String shader) {
		}

		Given load() {
			int before = view.given.size();
			assertTrue(loader.load());
			Screens.until("loaded", () -> view.given.size() > before);
			return view.given.get(before);
		}
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final Application app = RuntimeEnvironment.getApplication();
	private Projects projects;
	private File files;

	@Before
	public void start() throws IOException {
		projects = new Projects(app);
		files = folder.newFolder();
	}

	@Test
	public void aTurnedValueGoesOnFromWhatRuns() throws IOException {
		set(PLAIN);
		var home = new Engine();
		var first = home.load();
		assertFalse(first.goesOn());

		home.view.setReached(15);
		turn(Map.of(SIZE, Control.Value.of(.25), SPEED, Control.Value.of(1.5)));
		var turned = home.load();
		assertTrue(turned.goesOn());
		// How quick it is with that is not known yet.
		assertEquals(0f, ReflectionHelpers.<Float>getField(home.view,
				"full"), 0f);
		assertSame(first.picture(), turned.picture());
		assertEquals(PLAIN.replace("0.5;", "0.25;"), turned.text());
		assertEquals(1.5f, ReflectionHelpers.<Float>getField(
				home.view.getEngine(), "speed"), 0f);

		// Back to what was set.
		turn(Map.of(SIZE, Control.Value.of(.5)));
		var back = home.load();
		assertTrue(back.goesOn());
		assertEquals(PLAIN, back.text());
	}

	// The copy between the two was never shown.
	@Test
	public void twoTurnsBeforeItIsReadGoOn() throws IOException {
		set(PLAIN);
		var home = new Engine();
		home.load();
		turn(Map.of(SIZE, Control.Value.of(.25)));
		turn(Map.of(SIZE, Control.Value.of(.75)));
		var turned = home.load();
		assertTrue(turned.goesOn());
		assertEquals(PLAIN.replace("0.5;", "0.75;"), turned.text());
	}

	@Test
	public void setAgainItStartsAnew() throws IOException {
		set(KEEPS);
		var home = new Engine();
		var first = home.load();
		turn(Map.of(SIZE, Control.Value.of(.25)));
		home.load();

		set(KEEPS);
		var again = home.load();
		assertFalse(again.goesOn());
		assertNotSame(first.picture(), again.picture());

		set(PLAIN);
		assertFalse(home.load().goesOn());
	}

	@Test
	public void afterAShaderOfTheDatabaseItStartsAnew() throws IOException {
		set(PLAIN);
		var home = new Engine();
		home.load();
		home.loader.onDatabaseShader();
		turn(Map.of(SIZE, Control.Value.of(.25)));
		assertFalse(home.load().goesOn());
	}

	// One made after Done, as in a process started anew, has the values.
	@Test
	public void eachEngineGoesOnFromItsOwn() throws IOException {
		set(KEEPS);
		var home = new Engine();
		var first = home.load();
		turn(Map.of(SIZE, Control.Value.of(.25)));
		var lock = new Engine();
		var its = lock.load();
		assertFalse(its.goesOn());
		assertEquals(KEEPS.replace("0.5;", "0.25;"), its.text());
		assertNotSame(first.picture(), its.picture());
		assertTrue(home.load().goesOn());

		turn(Map.of(SIZE, Control.Value.of(.75)));
		assertSame(first.picture(), home.load().picture());
		assertSame(its.picture(), lock.load().picture());
	}

	// What the GPU refuses goes back to the copy before, whose picture still
	// draws.
	@Test
	public void aRefusedTurnGoesBackAndOn() throws IOException {
		set(PLAIN);
		var home = new Engine();
		var first = home.load();
		turn(Map.of(SIZE, Control.Value.of(.25)));
		home.load();

		home.loader.settled(home.view.getEngine().requested(), false);
		Screens.until("the one before", () -> home.view.given.size() == 3);
		var back = home.view.given.get(2);
		assertTrue(back.goesOn());
		assertSame(first.picture(), back.picture());
		assertEquals(PLAIN, back.text());
	}

	// The folder it started from goes with the second install after it, and
	// a context that is lost asks for the kept state again.
	@Test
	public void theKeptStateIsReadBesideTheNewestCopy() throws IOException {
		set(KEEPS);
		File started = projects.wallpaper().current().folder();
		var home = new Engine();
		var first = home.load();
		for (double size : new double[]{.1, .2, .3}) {
			turn(Map.of(SIZE, Control.Value.of(size)));
			home.load();
		}
		assertFalse(new File(started.getPath() + ".kept").exists());
		Keep keep = ((Keep.Holder) first.picture()).keep();
		assertArrayEquals(state(), ReflectionHelpers.<byte[]>callInstanceMethod(
				keep, "get", from(String.class, KEPT)));
	}

	// Set in the app, and beside it the state that ran there.
	private void set(String text) throws IOException {
		File file = new File(files, MAIN.toString());
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
		boolean[] done = {false};
		projects.setWallpaper(Copies.On.BOTH,
				Preparation.prepare(
				new DirectoryProjectFiles(files), MAIN, ProjectLimits.DEFAULT,
				UniformTable.builtins()), MAIN, 1f, 0, null, null,
				(read, entry) -> OwnNumbers.NONE, null, problem -> {
			assertNull(problem);
			done[0] = true;
		});
		Screens.until("installed", () -> done[0]);
		KeptStore store = projects.wallpaper().current().kept();
		var values = new LinkedHashMap<String, KeptStore.Value>();
		values.put(KEPT, KeptStore.Value.of(state()));
		store.write(store.open(MAIN), values, value -> state());
	}

	private void turn(Map<Control.Key, Control.Value> values) {
		WallpaperSnapshots.Snapshot now = projects.wallpaper().current();
		boolean[] done = {false};
		projects.turnWallpaper(projects.wallpaper(), now, values,
				UniformTable.builtins(), problem -> {
			assertNull(problem);
			done[0] = true;
		});
		Screens.until("turned", () -> done[0]);
	}

	private static byte[] state() {
		var bytes = new byte[32];
		Arrays.fill(bytes, (byte) 7);
		return bytes;
	}
}
