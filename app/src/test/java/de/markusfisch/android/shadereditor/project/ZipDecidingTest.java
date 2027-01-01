package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.LibraryUpdate.State;

/** What the user and a ZIP changed in the same place, until it is written. */
public class ZipDecidingTest {
	private static final String MAIN = """
			const float GLOW = 0.5;
			uniform vec2 resolution;
			void main() {
				gl_FragColor = vec4(GLOW * gl_FragCoord.xy / resolution, 0, 1);
			}
			""";
	private static final String MINE = MAIN.replace("0.5", "0.75");
	private static final String THEIRS = MAIN.replace("0.5", "0.25");
	private static final ProjectPath FOLDER = ProjectPath.of("One");
	private static final ProjectPath TEXT = ProjectPath.of(
			"One/.shadereditor-update/main.frag");

	/** The process ends here. */
	private static final class Killed extends Error {
	}

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Runnable stepped = StateFile.stepped;
	private File root;
	private File dir;
	private ProjectStore files;
	private PictureStore store;

	@Before
	public void setUp() throws IOException {
		root = temp.newFolder();
		dir = new File(temp.newFolder(), "updating");
		files = WaitingUpdates.in(new DirectoryProjectFiles(root),
				new WaitingUpdates(temp.newFolder(), Disk.REAL));
		store = new Library(root, temp.newFolder()).store();
	}

	@After
	public void goOn() {
		StateFile.stepped = stepped;
	}

	@Test
	public void differentPlacesComeTogetherUnasked() throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "1\n2\n3\n4\n5\n");
		write("a.glsl", "mine\r\n2\r\n3\r\n4\r\n5\r\n");
		Unzip zip = read("main.frag", MAIN, "a.glsl", "1\n2\n3\n4\ntheirs\n");
		assertTrue(reckon(zip).merged().clashes().isEmpty());
		assertNull(writing(zip).write(files, store));
		assertEquals("mine\n2\n3\n4\ntheirs\n", text("a.glsl"));
	}

	@Test
	public void aValueBothChangedIsAskedAndWrittenAsDecided()
			throws Exception {
		unpack("main.frag", MAIN);
		write("main.frag", MINE.replace("\n", "\r\n"));
		Unzip zip = read("main.frag", THEIRS);
		begin(zip);
		assertEquals("nothing is written", MINE.replace("\n", "\r\n"),
				text("main.frag"));
		assertTrue(draft().contains("<<<<<<<"));
		assertEquals(Said.Kind.CHANGED_SINCE, assertThrows(
				LibraryAdding.Refused.class, () -> writing(zip)).said()
				.kind());
		type(THEIRS.replace("0.25", "0.3"));
		// What is decided is read from storage each time, as by the next
		// process with the ZIP opened anew.
		Unzip again = read("main.frag", THEIRS);
		assertEquals(0, only(again).open());
		assertNull(writing(again).write(files, store));
		assertEquals(THEIRS.replace("0.25", "0.3"), text("main.frag"));
		assertFalse(HalfUpdate.isIn(files, FOLDER));
		assertNull(draft());
	}

	@Test
	public void ofAPictureOneSideIsTakenWhole() throws Exception {
		unpack("main.frag", MAIN, "a.png", "\0a");
		write("a.png", "\0mine");
		Unzip zip = read("main.frag", MAIN + "// new\n", "a.png", "\0theirs");
		assertFalse(only(zip).isText());
		choose(zip, HalfUpdate.Choice.THEIRS);
		assertEquals(Map.of("main.frag", State.CHANGES, "a.png",
				State.MERGED), reckon(zip).files());
		choose(zip, HalfUpdate.Choice.YOURS);
		assertEquals(State.KEPT, reckon(zip).files().get("a.png"));
		ZipWriting writing = writing(zip);
		assertNull(writing.write(files, store));
		assertEquals("\0mine", text("a.png"));
		assertEquals(MAIN + "// new\n", text("main.frag"));
		assertNull(writing.undo(files, store));
		choose(zip, HalfUpdate.Choice.THEIRS);
		assertNull(writing(zip).write(files, store));
		assertEquals("\0theirs", text("a.png"));
	}

	@Test
	public void aFileTheZipNoLongerHasIsKeptOrDeletedAsChosen()
			throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\n");
		write("a.glsl", "mine\n");
		Unzip zip = read("main.frag", MAIN);
		assertNull(only(zip).theirs());
		choose(zip, HalfUpdate.Choice.YOURS);
		ZipWriting writing = writing(zip);
		assertNull(writing.write(files, store));
		assertEquals("mine\n", text("a.glsl"));
		assertNull(writing.undo(files, store));
		choose(zip, HalfUpdate.Choice.THEIRS);
		assertNull(writing(zip).write(files, store));
		assertFalse(new File(root, "One/a.glsl").exists());
	}

	// Two changes of one place: the decision stays, what came since too.
	@Test
	public void whatTheUserChangesSinceGoesAlongWithWhatIsDecided()
			throws Exception {
		unpack("main.frag", MAIN);
		write("main.frag", MINE);
		Unzip zip = read("main.frag", THEIRS);
		begin(zip);
		type(THEIRS);
		write("main.frag", MINE.replace(", 0, 1)", ", 1, 1)"));
		assertEquals(0, only(zip).open());
		assertNull(writing(zip).write(files, store));
		assertEquals(THEIRS.replace(", 0, 1)", ", 1, 1)"),
				text("main.frag"));
	}

	@Test
	public void anotherZipIsAskedAboutAnew() throws Exception {
		unpack("main.frag", MAIN);
		write("main.frag", MINE);
		Unzip zip = read("main.frag", THEIRS);
		begin(zip);
		type(THEIRS);
		Unzip next = read("main.frag", MAIN.replace("0.5", "0.1"));
		assertEquals(1, only(next).open());
		assertFalse(reckon(next).half().begun());
		// Only looked at, it takes nothing away.
		assertEquals(0, only(zip).open());
		begin(next);
		assertTrue(draft().contains("0.1"));
		assertEquals(1, only(zip).open());
	}

	// The marks that wait cannot be read: the ZIP is there still.
	@Test
	public void whatCannotBeReadIsBegunAnew() throws Exception {
		unpack("main.frag", MAIN);
		write("main.frag", MINE);
		Unzip zip = read("main.frag", THEIRS);
		begin(zip);
		files.updates().write(FOLDER, WaitingUpdates.ZIP, new byte[]{1});
		assertEquals(1, only(zip).open());
		begin(zip);
		assertEquals(1, only(zip).open());
	}

	// After every step: the old files with the decision, or the new ones.
	@Test
	public void aKilledUpdateLosesNoDecision() throws Exception {
		int old = 0;
		int done = 0;
		for (int steps = 0; ; ++steps) {
			setUp();
			unpack("main.frag", MAIN);
			write("main.frag", MINE);
			Unzip zip = read("main.frag", THEIRS);
			begin(zip);
			type(THEIRS);
			ZipWriting writing = writing(zip);
			int[] left = {steps};
			StateFile.stepped = () -> {
				if (left[0]-- == 0) {
					throw new Killed();
				}
			};
			boolean ended = true;
			try {
				assertNull(writing.write(files, store));
			} catch (Killed e) {
				ended = false;
			} finally {
				StateFile.stepped = stepped;
			}
			boolean half = writing.isHalf();
			if (half) {
				assertNull(ZipWriting.resume(dir, stores(), null));
			}
			if (THEIRS.equals(text("main.frag"))) {
				++done;
				assertFalse(HalfUpdate.isIn(files, FOLDER));
			} else {
				++old;
				assertEquals(MINE, text("main.frag"));
				assertEquals(0, only(zip).open());
			}
			if (ended) {
				break;
			}
		}
		assertTrue(old + ", " + done, old > 0 && done > 3);
	}

	private ZipWriting.Stores stores() {
		return new ZipWriting.Stores() {
			@Override
			public ProjectStore files(String key) {
				return files;
			}

			@Override
			public PictureStore store(String key) {
				return store;
			}
		};
	}

	private Unzip read(String... contents) throws IOException {
		Unzip unzip = new Unzip(temp.newFolder());
		assertNull(unzip.read(new ByteArrayInputStream(ZipRecordTest.zip(0,
				contents)), "One.zip", "Untitled"));
		return unzip;
	}

	private void unpack(String... contents) throws IOException {
		Unzip unzip = read(contents);
		unzip.recordIn(store);
		Unzip.Writing writing = unzip.into(files, null, List.of(),
				() -> null, null, new Unzip.Unfinished(new File(
						temp.newFolder(), "notes"), "key"));
		Unzip.Result result = null;
		while (result == null && !writing.isFailed()) {
			result = writing.step();
		}
		assertNotNull(result);
		assertEquals(FOLDER, result.folder());
	}

	private ZipUpdate reckon(Unzip zip) throws Exception {
		return ZipUpdate.of(store, files, zip.record().find(store, files),
				zip.record(), BuiltinNames.ALL);
	}

	private ZipWriting writing(Unzip zip) throws Exception {
		return ZipWriting.of(dir, "key", store, files, reckon(zip),
				zip.record().find(store, files), zip, 1L << 40);
	}

	private HalfUpdate.Clash only(Unzip zip) throws Exception {
		List<HalfUpdate.Clash> clashes = reckon(zip).merged().clashes();
		assertEquals(1, clashes.size());
		return clashes.get(0);
	}

	private void begin(Unzip zip) throws Exception {
		ZipUpdate update = reckon(zip);
		update.half().write(files, update.merged().clashes());
	}

	private void choose(Unzip zip, HalfUpdate.Choice choice)
			throws Exception {
		begin(zip);
		HalfUpdate.Clash clash = only(zip);
		HalfUpdate.choose(files, FOLDER, clash.file(), clash.yours(), choice);
		assertEquals(choice, only(zip).choice());
	}

	// As the editor reads and saves it.
	private String draft() {
		return files.read(TEXT) instanceof ProjectFiles.Content content
				? new String(content.bytes(), StandardCharsets.UTF_8) : null;
	}

	private void type(String text) {
		assertTrue(files.write(TEXT, text.getBytes(StandardCharsets.UTF_8),
				ProjectFiles.revision(draft().getBytes(
						StandardCharsets.UTF_8)))
				instanceof ProjectStore.Done);
	}

	private String text(String file) throws IOException {
		return Files.readString(new File(root, "One/" + file).toPath());
	}

	private void write(String file, String text) throws IOException {
		Files.write(new File(root, "One/" + file).toPath(), text.getBytes(
				StandardCharsets.UTF_8));
	}
}
