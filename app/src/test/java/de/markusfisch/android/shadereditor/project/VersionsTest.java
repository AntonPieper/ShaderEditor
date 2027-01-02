package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.Versions.Version;

/** What shaders were, and when that is kept. */
public class VersionsTest {
	private static final ProjectPath MAIN = path("Pond/main.frag");
	private static final ProjectPath PART = path("Pond/part.glsl");
	private static final ProjectPath SKY = path("Pond/sky.png");
	private static final ProjectPath OTHER = path("Walk/main.frag");
	private static final long HOUR = 3_600_000;
	private static final long DAY = 24 * HOUR;
	private static final String PNG = "\u0089PNG\r\n\u001a\n";
	private static final String READS = "#include \"part.glsl\"\n" +
			"#pragma se input \"sky.png\"\nuniform sampler2D sky;\n" +
			"#pragma se control min=0 max=1\nconst float SIZE = 0.5;\n" +
			"void main() { gl_FragColor = vec4(part() * SIZE); }\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final TimeZone zone = TimeZone.getDefault();
	private final Runnable stepped = StateFile.stepped;
	private final Steps.Queue keeping = new Steps.Queue();
	// Noon of a day.
	private long now = 20_000 * DAY + 12 * HOUR;
	private long free = Long.MAX_VALUE;
	private File root;
	private File app;
	private PictureStore store;
	private Versions versions;
	private VersionKeeper keeper;

	private static ProjectPath path(String path) {
		return ProjectPath.of(path);
	}

	@Before
	public void setUp() throws IOException {
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
		root = temp.newFolder();
		app = temp.newFolder();
		start();
		put(MAIN, READS);
		put(PART, "float part() { return 1.0; }\n");
		put(SKY, (PNG + "sky").getBytes(StandardCharsets.ISO_8859_1));
	}

	@After
	public void tearDown() {
		TimeZone.setDefault(zone);
		StateFile.stepped = stepped;
	}

	// As a process that begins has them.
	private void start() {
		store = Previews.store(app);
		versions = new Versions(app, store, (place, bytes) -> free < bytes);
		keeper = new VersionKeeper(store, versions, BuiltinNames.ALL,
				keeping, () -> now);
	}

	private ProjectStore files() {
		return new DirectoryProjectFiles(root);
	}

	private void put(ProjectPath path, String text) throws IOException {
		put(path, text.getBytes(StandardCharsets.UTF_8));
	}

	private void put(ProjectPath path, byte[] bytes) throws IOException {
		File file = new File(root, path.toString());
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), bytes);
	}

	// A save of what MAIN reads, before anything was kept of it.
	private void begin(ProjectPath path, String text) throws IOException {
		keeper.changes(this::files, path,
				path.toString().startsWith("Pond/") ? MAIN : path);
		put(path, text);
	}

	private void save(ProjectPath path, String text) throws IOException {
		begin(path, text);
		keeping.run();
	}

	private void wallpaper() {
		keeper.installed(this::files, MAIN);
		keeping.run();
	}

	private String text(ProjectPath shader, int version, ProjectPath path) {
		byte[] bytes = versions.bytes(shader, versions.list(shader)
				.get(version).files().get(path));
		return bytes != null ? new String(bytes, StandardCharsets.UTF_8)
				: null;
	}

	private int count() {
		return versions.list(MAIN).size();
	}

	private File[] kept() {
		File[] kept = new File(app, "versions").listFiles();
		return kept != null ? kept : new File[0];
	}

	private void move(String from, String to) {
		store.kept().follow(new Journal.Move(path(from),
				to != null ? path(to) : null));
	}

	@Test
	public void aDayBeginsWithWhatTheLastOneLeft() throws IOException {
		save(MAIN, READS + "// 1\n");
		now += HOUR;
		save(MAIN, READS + "// 2\n");
		long last = now;
		assertEquals(1, count());
		// No day without a save has one.
		now += 3 * DAY;
		save(MAIN, READS + "// 3\n");
		assertEquals(2, count());
		assertEquals(READS + "// 2\n", text(MAIN, 0, MAIN));
		assertEquals(READS, text(MAIN, 1, MAIN));
		assertEquals(last, versions.list(MAIN).get(0).time());
		assertEquals("float part() { return 1.0; }\n", text(MAIN, 0, PART));
		assertNotNull(text(MAIN, 0, SKY));
		now += HOUR;
		start();
		save(MAIN, READS + "// 4\n");
		assertEquals("the same day in another process", 2, count());
	}

	// Both are written before the first look at either.
	@Test
	public void filesSavedTogetherAreKeptAsTheyWere() throws IOException {
		begin(PART, "float part() { return 2.0; }\n");
		begin(MAIN, READS + "// new\n");
		begin(MAIN, READS + "// newer\n");
		keeping.run();
		assertEquals(1, count());
		assertEquals(READS, text(MAIN, 0, MAIN));
		assertEquals("float part() { return 1.0; }\n", text(MAIN, 0, PART));
	}

	// The second file is written while the first look is at work.
	@Test
	public void aFileWrittenWhileItIsReadIsKeptAsItWas() throws IOException {
		boolean[] wrote = {false};
		ProjectStore stored = files();
		ProjectStore slow = new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return during(path) ? stored.read(path) : null;
			}

			private boolean during(ProjectPath path) {
				if (path.equals(PART) && !wrote[0]) {
					wrote[0] = true;
					try {
						begin(PART, "float part() { return 2.0; }\n");
					} catch (IOException e) {
						throw new AssertionError(e);
					}
				}
				return true;
			}
		};
		keeper.changes(() -> slow, MAIN, MAIN);
		put(MAIN, READS + "// new\n");
		keeping.run();
		assertTrue(wrote[0]);
		assertEquals(1, count());
		assertEquals("float part() { return 1.0; }\n", text(MAIN, 0, PART));
	}

	// Update wallpaper saves what was typed first.
	@Test
	public void theWallpaperIsOfWhatWasSavedJustBefore() throws IOException {
		begin(MAIN, READS + "// 1\n");
		keeper.installed(this::files, MAIN);
		begin(MAIN, READS + "// 2\n");
		keeping.run();
		assertEquals(2, count());
		assertEquals(READS + "// 1\n", text(MAIN, 0, MAIN));
		assertEquals(READS, text(MAIN, 1, MAIN));
	}

	@Test
	public void aFileThatIsNewIsNotInTheVersionBefore() throws IOException {
		Files.delete(new File(root, PART.toString()).toPath());
		save(PART, "float part() { return 1.0; }\n");
		assertEquals(READS, text(MAIN, 0, MAIN));
		assertEquals("", versions.list(MAIN).get(0).files().get(PART));
	}

	// Walk reads what is saved while Pond runs.
	@Test
	public void everyShaderKnownToReadAFileIsKept() throws IOException {
		put(OTHER, READS.replace("part.glsl", "../Pond/part.glsl")
				.replace("sky.png", "../Pond/sky.png"));
		save(OTHER, READS.replace("part.glsl", "../Pond/part.glsl"));
		now += DAY;
		save(PART, "float part() { return 2.0; }\n");
		assertEquals(2, versions.list(OTHER).size());
		assertEquals("float part() { return 1.0; }\n", text(OTHER, 0, PART));
		assertEquals(1, count());
	}

	@Test
	public void theSameIsThereOnceAndTellsThatItWasTheWallpaper()
			throws IOException {
		save(MAIN, READS + "// 1\n");
		wallpaper();
		assertEquals(2, count());
		assertTrue(versions.list(MAIN).get(0).wallpaper());
		now += DAY;
		wallpaper();
		assertEquals(2, count());
		assertEquals(now, versions.list(MAIN).get(0).time());
		save(MAIN, READS);
		now += DAY;
		// Back to the first: another version, and no byte more.
		int files = kept()[0].list().length;
		save(MAIN, READS + "// 2\n");
		assertEquals(3, count());
		assertEquals(files, kept()[0].list().length);
	}

	@Test
	public void theClockSetBackAndAnotherZoneLoseNothing()
			throws IOException {
		save(MAIN, READS + "// 1\n");
		now -= 400 * DAY;
		save(MAIN, READS + "// 2\n");
		assertEquals(READS + "// 1\n", text(MAIN, 0, MAIN));
		// 23:00 here is 8:00 of the next day there.
		now += 11 * HOUR;
		save(MAIN, READS + "// 3\n");
		assertEquals(2, count());
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
		now += HOUR / 2;
		save(MAIN, READS + "// 4\n");
		assertEquals(READS + "// 3\n", text(MAIN, 0, MAIN));
	}

	@Test
	public void chosenValuesAreAChangeAndBelongToIt() throws IOException {
		List<Control> controls = Preparation.prepare(files(), MAIN,
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan().controls();
		for (double value : new double[]{0.25, 0.75}) {
			keeper.changes(this::files, null, MAIN);
			assertNull(ChosenValues.keep(store, MAIN, controls,
					Map.of(controls.get(0).key(), new double[]{value})));
			keeping.run();
			now += DAY;
		}
		assertEquals(2, count());
		assertEquals("", versions.list(MAIN).get(1).values());
		assertTrue(versions.list(MAIN).get(0).values().contains("\t0.25\t"));
		move("Pond", "Lake");
		assertTrue(versions.list(path("Lake/main.frag")).get(0).values()
				.startsWith("Lake/main.frag\tLake/main.frag\t"));
	}

	@Test
	public void thirtyAndTheFirst() throws IOException {
		for (int i = 0; i < 40; ++i) {
			save(MAIN, READS + "// " + i + "\n");
			now += DAY;
		}
		assertEquals(Versions.MOST, count());
		assertEquals(READS, text(MAIN, Versions.MOST - 1, MAIN));
		assertEquals(READS + "// 38\n", text(MAIN, 0, MAIN));
		// Nothing of those that went: 30 texts, part, sky, list, path, saved.
		assertEquals(Versions.MOST + 5, kept()[0].list().length);
	}

	@Test
	public void largeOnesGoSooner() throws IOException {
		byte[] large = new byte[5 << 20];
		for (int i = 0; i < 8; ++i) {
			new Random(i).nextBytes(large);
			System.arraycopy(PNG.getBytes(
					StandardCharsets.ISO_8859_1), 0, large, 0, 8);
			put(SKY, large);
			save(MAIN, READS + "// " + i + "\n");
			now += DAY;
		}
		assertEquals(3, count());
		assertEquals(READS, text(MAIN, 2, MAIN));
		// The same picture from now on is there once.
		for (int i = 0; i < 5; ++i) {
			save(MAIN, READS + "// again " + i + "\n");
			now += DAY;
		}
		assertEquals(8, count());
	}

	@Test
	public void itFollowsItsShaderAndGoesAfterItsUndo() throws IOException {
		save(MAIN, READS + "// 1\n");
		move("Pond", "Lake");
		assertEquals(0, count());
		ProjectPath lake = path("Lake/main.frag");
		assertEquals(READS, text(lake, 0, lake));
		assertNotNull(text(lake, 0, path("Lake/part.glsl")));
		// The text of then reads the file by its name of then.
		move("Lake/part.glsl", "Lake/other.glsl");
		assertNotNull(text(lake, 0, path("Lake/part.glsl")));
		Journal.Move aside = Asides.of(path("Lake"));
		store.kept().follow(aside);
		assertEquals(0, versions.list(lake).size());
		store.kept().follow(new Journal.Move(aside.to(), aside.from()));
		assertEquals(READS, text(lake, 0, lake));
		move("Lake", null);
		assertEquals(0, kept().length);
	}

	@Test
	public void aRenameMeanwhileMixesNoNames() throws IOException {
		begin(MAIN, READS + "// 1\n");
		move("Pond", "Lake");
		keeping.run();
		assertEquals(0, kept().length);
	}

	@Test
	public void aKillAtAnyStepLeavesAllOfOneOrNothing() throws IOException {
		save(MAIN, READS + "// 1\n");
		now += DAY;
		List<File> left = new ArrayList<>();
		StateFile.stepped = () -> {
			File at = new File(temp.getRoot(), "killed" + left.size());
			copy(app, at);
			left.add(at);
		};
		save(MAIN, READS + "// 2\n");
		StateFile.stepped = stepped;
		assertTrue(left.size() > 5);
		for (File one : left) {
			app = one;
			start();
			put(MAIN, READS + "// 2\n");
			for (int i = 0; i < count(); ++i) {
				assertNotNull(text(MAIN, i, MAIN));
				assertNotNull(text(MAIN, i, PART));
			}
			assertEquals(READS, text(MAIN, count() - 1, MAIN));
			now += DAY;
			save(MAIN, READS + "// 3\n");
			assertEquals(READS + "// 2\n", text(MAIN, 0, MAIN));
			assertEquals("no folder but the shader's", 1, kept().length);
		}
	}

	private static void copy(File from, File to) {
		try {
			if (from.isDirectory()) {
				to.mkdirs();
				for (File file : from.listFiles()) {
					copy(file, new File(to, file.getName()));
				}
			} else {
				Files.copy(from.toPath(), to.toPath());
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	@Test
	public void aFullDiskKeepsNothingAndOneToBeWrittenWithRoom()
			throws IOException {
		free = Versions.SPARE;
		save(MAIN, READS + "// 1\n");
		assertEquals(0, kept().length);
		free = Long.MAX_VALUE;
		now += DAY;
		save(MAIN, READS + "// 2\n");
		assertEquals(READS + "// 1\n", text(MAIN, 0, MAIN));
	}

	@Test
	public void whatIsNoShaderHasNone() throws IOException {
		put(path("notes.txt"), "a");
		save(path("notes.txt"), "b");
		assertEquals(0, kept().length);
	}

	@Test
	public void whatBreaksIsNoneAndHoldsNothingUp() throws IOException {
		save(MAIN, READS + "// 1\n");
		File[] all = kept()[0].listFiles();
		for (File file : all) {
			if (file.getName().equals("list")) {
				byte[] bytes = Files.readAllBytes(file.toPath());
				Files.write(file.toPath(), Arrays.copyOf(bytes, 40));
			}
		}
		assertEquals(0, count());
		move("Pond", "Lake");
		assertNull(store.enter());
		// Its storage is away: the save goes on.
		keeper.changes(() -> {
			throw new IllegalStateException();
		}, OTHER, OTHER);
		keeping.run();
	}

	// As the editor saves: behind nothing, and told of the shader that runs.
	@Test
	public void aSaveInTheEditorKeepsWhatRunsAndWaitsForNothing()
			throws IOException {
		Steps steps = new Steps();
		ProjectSessions sessions = new ProjectSessions(temp.newFolder());
		String id = sessions.open(new Locator(Kind.DIRECTORY,
				root.getPath()));
		LiveProjects live = new LiveProjects(sessions, steps.worker,
				steps.main, steps.timers, OpenProject.MAX_BUDGET);
		OpenProject[] opened = {null};
		live.open(id, new LiveProjects.Opener() {
			@Override
			public SafProjects.Opened open(Locator locator) {
				return new SafProjects.Opened(files(), null, null);
			}

			@Override
			public VersionKeeper versions(String id) {
				return keeper;
			}
		}, project -> opened[0] = project);
		steps.settle();
		OpenProject project = opened[0];
		project.runThisFile(MAIN);
		project.load(PART, ProjectStore.UNKNOWN, said -> assertNull(said));
		project.prepare(BuiltinNames.ALL, build -> {
		});
		steps.settle();
		project.document(PART).replace(0, 0, Text.of("// x\n"));
		project.save(true, done -> {
		});
		steps.settle();
		assertTrue(new String(Files.readAllBytes(new File(root,
				PART.toString()).toPath()), StandardCharsets.UTF_8)
				.startsWith("// x\n"));
		assertEquals(0, kept().length);
		keeping.run();
		assertEquals("float part() { return 1.0; }\n", text(MAIN, 0, PART));
	}

	@Test
	public void aPictureIsOfTheseFilesOrNone() throws IOException {
		Preparation made = Preparation.prepare(files(), MAIN,
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		String own = made.files().get(MAIN).revision();
		byte[] png = {1, 2, 3};
		Previews.put(store, MAIN, own, png);
		save(MAIN, READS + "// 1\n");
		assertEquals("", versions.list(MAIN).get(0).picture());
		put(MAIN, READS);
		Map<String, String> others = new java.util.HashMap<>();
		for (ProjectPath path : List.of(PART, SKY)) {
			others.put(path.toString(), made.files().get(path).revision());
		}
		Previews.put(store, MAIN, Previews.revision(own, others), png);
		now += DAY;
		save(MAIN, READS + "// 1\n");
		Version first = versions.list(MAIN).get(0);
		assertEquals("the same files, now with their picture", 1, count());
		assertArrayEquals(png, versions.bytes(MAIN, first.picture()));
	}
}
