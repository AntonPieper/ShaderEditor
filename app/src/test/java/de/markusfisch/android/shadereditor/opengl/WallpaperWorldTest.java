package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.TestStores;

// A wallpaper goes on with the world of its copy (Keep.Storage.isCopy()), on
// a storage of files. A frame is a quarter of a second.
@RunWith(RobolectricTestRunner.class)
public class WallpaperWorldTest extends StateFixture {
	// Enough in sight to be written.
	private static final int LONG = 42;

	private record Run(@NonNull Keep keep) implements Keep.Holder {
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private final long[] free = {Long.MAX_VALUE};
	private File root;
	private Run run;

	@Before
	public void setUp() throws Exception {
		root = folder.newFolder();
	}

	@Test
	public void aNewProcessGoesOnWithTheWorldAndItsRuntime()
			throws Exception {
		start(true);
		frames(LONG);
		paint(7);
		leave();
		float ran = value("runtime");
		assertTrue("" + ran, ran > 10);

		start(true);
		frame();
		assertShows(7);
		assertEquals(ran, value("runtime"), 0f);
		assertEquals("SPEC 5", 0f, value("time"), 0f);
		frame();
		assertEquals(ran + .25f, value("runtime"), 1e-4f);
	}

	@Test
	@Config(sdk = 23)
	public void soItDoesOnAndroid6() throws Exception {
		aNewProcessGoesOnWithTheWorldAndItsRuntime();
	}

	// Out of sight a hundred times a day, for seconds.
	@Test
	public void aShortLookIsNotWrittenButAddsUp() throws Exception {
		start(true);
		for (int i = 1; i <= 4; ++i) {
			frames(12);
			paint(i);
			leave();
			// 2.75 s, 5.5, 8.25 and 11 of runtime.
			assertEquals(i == 4, stored().length > 0);
			back();
		}
		start(true);
		frame();
		assertShows(4);
	}

	@Test
	public void nothingIsReadOrWrittenWhileItRuns() throws Exception {
		start(true);
		frames(4);
		int reads = device.reads;
		frames(600);
		settle();
		assertEquals(reads, device.reads);
		assertEquals(0, stored().length);
	}

	// As Zen garden, which only a touch changes: raked once and looked at, or
	// looked at shortly and often. No frame is drawn while it rests.
	@Test
	public void whatRestsIsWrittenByItsTimeInSight() throws Exception {
		var rests = prepare("main.frag", lines(
				"#pragma se input \"sim.frag\"", "uniform sampler2D sim;",
				"void main() { gl_FragColor = texture2D(sim, vec2(0.0)); }"),
				"sim.frag", lines("#pragma se pass size=4x2",
						"#pragma se output keep=yes",
						"#pragma se input self frame=previous",
						"uniform sampler2D self;", "uniform vec2 touch;",
						"void main() { gl_FragColor = texture2D(self, " +
								"vec2(0.0)) + touch.xyxy; }"));
		for (int looks : new int[]{1, 5}) {
			root = folder.newFolder();
			start(true, rests);
			frame();
			paint(7);
			for (int i = 1; i <= looks; ++i) {
				now += 15 * SECOND / looks;
				leave();
				assertEquals(looks + " " + i, i * 15 / looks >= 10,
						stored().length > 0);
				back();
				frame();
				paint(7);
			}
			start(true, rests);
			frame();
			assertShows(7);
		}
	}

	// What the pause read for a lost context is what is written.
	@Test
	public void theGlThreadReadsNothingMoreForIt() throws Exception {
		int[] reads = new int[2];
		for (int i = 0; i < 2; ++i) {
			start(true);
			frames(i == 0 ? 4 : LONG);
			int before = device.reads;
			leave();
			reads[i] = device.reads - before;
			assertEquals(i == 1, stored().length > 0);
		}
		assertNotEquals(0, reads[0]);
		assertEquals(reads[0], reads[1]);
	}

	// Drawn, but as it was: only the runtime and the list are new.
	@Test
	public void aWorldThatIsTheSameIsNotWrittenAgain() throws Exception {
		start(true);
		frames(LONG);
		paint(7);
		leave();
		long old = 1_000_000_000_000L;
		for (File file : stored()) {
			assertTrue(file.setLastModified(old));
		}
		back();
		frames(LONG);
		paint(7);
		leave();
		int same = 0;
		for (File file : stored()) {
			same += file.lastModified() == old ? 1 : 0;
		}
		assertEquals("the picture", 1, same);
		start(true);
		frame();
		assertShows(7);
		assertTrue("" + value("runtime"), value("runtime") > 20);
	}

	// A wallpaper that stands to save power.
	@Test
	public void withoutAFrameNothingIsWritten() throws Exception {
		start(true);
		frames(LONG);
		paint(7);
		leave();
		var before = names();
		back();
		now += 3600 * SECOND;
		leave();
		assertEquals(before, names());
	}

	// As Android's preview, the screensaver and the controls.
	@Test
	public void whoOnlyReadsStartsThereAndWritesNothing() throws Exception {
		start(true);
		frames(LONG);
		paint(7);
		leave();
		var before = names();
		start(false);
		frame();
		assertShows(7);
		frames(LONG);
		paint(9);
		leave();
		assertEquals(before, names());
	}

	@Test
	public void onAFullStorageTheWorldBeforeStays() throws Exception {
		start(true);
		frames(LONG);
		paint(7);
		leave();
		var before = names();
		back();
		frames(LONG);
		paint(9);
		free[0] = 0;
		File place = stored()[0].getParentFile();
		assertTrue(place.setWritable(false));
		leave();
		assertTrue(place.setWritable(true));
		free[0] = Long.MAX_VALUE;
		assertEquals(before, names());
		var first = engine;
		start(true);
		frame();
		assertShows(7);

		// The one that could not be written is with the next.
		engine = first;
		back();
		frames(LONG);
		paint(11);
		leave();
		start(true);
		frame();
		assertShows(11);
	}

	// The pause was too short to write, and Android took the context.
	@Test
	public void aLostContextGoesOnFromWhatWasSeenLast() throws Exception {
		start(true);
		frames(LONG);
		paint(7);
		leave();
		back();
		frames(4);
		paint(9);
		leave();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		awaitKept(engine);
		frame();
		assertShows(9);
	}

	// As home and lock screen from Android 14 on. Each shows its own, and a
	// new process has all of the one that went last.
	@Test
	public void twoEnginesOfACopyLeaveOneWhole() throws Exception {
		start(true);
		frames(LONG);
		paint(1);
		leave();
		var first = engine;
		start(true);
		var second = engine;
		for (int i = 2; i < 6; ++i) {
			engine = i % 2 == 0 ? first : second;
			back();
			frames(LONG);
			paint(i);
			leave();
		}
		float ran = value("runtime");
		// The other's files are gone: its context too, and it goes on.
		engine = first;
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		frame();
		assertShows(4);

		start(true);
		frame();
		assertShows(5);
		assertEquals(ran, value("runtime"), 0f);
	}

	// One that read before the other wrote reads anew.
	@Test
	public void whoReadLongAgoReadsWhatIsThereNow() throws Exception {
		start(true);
		frames(LONG);
		paint(1);
		leave();
		var reader = keep(false);
		var store = TestStores.kept(root, free);
		var name = new ArrayList<>(store.read(store.open(
				ProjectPath.of("main.frag"))).values().keySet());
		name.removeIf(one -> !one.startsWith("sim.frag"));
		reader.load(name);
		reader.done();
		back();
		frames(LONG);
		paint(2);
		leave();
		reader.load(name);
		var bytes = reader.get(name.get(0));
		assertNotNull(bytes);
		assertEquals(2, bytes[0]);
	}

	// Never one picture of the world without the other.
	@Test
	public void withAPieceGoneItStartsAnewWhole() throws Exception {
		var two = List.of("sim.frag\na 1x1 RGBA8", "sim.frag\nb 1x1 RGBA8");
		var keep = keep(true);
		keep.load(two);
		keep.take(1, 0, Map.of(two.get(0), new byte[]{1, 1, 1, 1},
				two.get(1), new byte[]{2, 2, 2, 2}), false);
		keep.settle();
		var gone = KeptStore.Value.of(new byte[]{2, 2, 2, 2}).content();
		assertTrue(new File(stored()[0].getParentFile(), gone).delete());
		var next = keep(true);
		next.load(two);
		assertArrayEquals(null, next.get(two.get(0)));
		assertArrayEquals(null, next.get(two.get(1)));
	}

	private Keep keep(boolean writes) {
		return new Keep(KeptStorage.ofCopy(new KeptStorage.Shader() {
			@NonNull
			@Override
			public KeptStore store() {
				return TestStores.kept(root, free);
			}

			@NonNull
			@Override
			public ProjectPath path() {
				return ProjectPath.of("main.frag");
			}

			@Override
			public boolean writes() {
				return writes;
			}
		}));
	}

	// A new process: nothing but the storage is left.
	private void start(boolean writes) throws Exception {
		start(writes, shader());
	}

	private void start(boolean writes, Preparation shader) throws Exception {
		run = new Run(keep(writes));
		engine = engine();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		device.texels.clear();
		engine.setPlan(shader, 1f, run, null);
		awaitKept(engine);
	}

	private static Preparation shader() {
		return prepare("main.frag", lines("#pragma se input \"sim.frag\"",
				"uniform sampler2D sim;", "uniform float runtime;",
				"void main() { gl_FragColor = texture2D(sim, vec2(0.0)) * " +
						"runtime; }"),
				"sim.frag", past("#pragma se pass size=4x2\n" +
						"#pragma se output keep=yes"));
	}

	private void leave() throws Exception {
		engine.keepState();
		engine.onHidden();
		settle();
		now += 60 * SECOND;
	}

	// In sight again, on the same context.
	private void back() {
		engine.onSurfaceChanged(8, 4);
	}

	private static void settle() throws Exception {
		for (int i = 0; i < 2; ++i) {
			var done = new CountDownLatch(1);
			Keep.later(done::countDown);
			assertTrue(done.await(30, TimeUnit.SECONDS));
		}
	}

	private void paint(int value) {
		var pixels = new float[4 * 2 * 4];
		Arrays.fill(pixels, value / 255f);
		device.texels.put(completed(), pixels);
	}

	private void assertShows(int value) {
		var pixels = device.texels.get(readBySim());
		assertNotNull(pixels);
		assertEquals(value / 255f, pixels[0], 1e-6f);
		assertEquals(value / 255f, pixels[31], 1e-6f);
	}

	// The pieces that are kept, each called by its content.
	private File[] stored() {
		File[] places = new File(root, "kept").listFiles();
		return places == null ? new File[0] : places[0].listFiles(
				(dir, name) -> name.matches("p-[0-9a-f]{64}"));
	}

	private List<String> names() {
		var names = new ArrayList<String>();
		for (File file : stored()) {
			names.add(file.getName());
		}
		Collections.sort(names);
		return names;
	}
}
