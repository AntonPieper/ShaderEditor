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
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

	// The user's file was empty as the first was begun: no text then.
	@Test
	public void aFileThatBecomesATextSinceHasItsSidesInTheEditor()
			throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\n");
		write("main.frag", MINE);
		write("a.glsl", "");
		Unzip zip = read("main.frag", THEIRS, "a.glsl", "theirs\n");
		begin(zip);
		type(THEIRS);
		write("a.glsl", "mine\n");
		begin(zip);
		HalfUpdate.Shown shown = HalfUpdate.shown(files, ProjectPath.of(
				"One/.shadereditor-update/a.glsl"));
		assertNotNull("the editor shows its conflict", shown);
		assertEquals("a\n", shown.base());
		assertEquals("mine\n", shown.yours());
		assertEquals("theirs\n", shown.theirs());
		assertEquals(THEIRS, new String(only(zip, "main.frag").merged(),
				StandardCharsets.UTF_8));
	}

	// Decided as a text, and emptied since: it is asked as a whole.
	@Test
	public void aDecidedFileThatIsNoTextSinceIsAskedAgain() throws Exception {
		unpack("main.frag", MAIN, "a.glsl", "a\n");
		write("a.glsl", "mine\n");
		Unzip zip = read("main.frag", MAIN, "a.glsl", "theirs\n");
		begin(zip);
		ProjectPath at = ProjectPath.of("One/.shadereditor-update/a.glsl");
		String is = ((ProjectFiles.Content) files.read(at)).revision();
		assertTrue(files.write(at, "both\n".getBytes(StandardCharsets.UTF_8),
				is) instanceof ProjectStore.Done);
		assertEquals(0, only(zip).open());
		write("a.glsl", "");
		assertFalse(only(zip).isText());
		assertEquals(1, only(zip).open());
	}

	@Test
	public void marksOfTheTextItselfStayInIt() throws Exception {
		String marks = "<<<<<<< a\n1\n=======\n2\n>>>>>>> b\n";
		for (String end : new String[]{"\n", ""}) {
			setUp();
			unpack("main.frag", MAIN, "README.md", marks + "x" + end);
			write("README.md", (marks + "mine" + end).replace("\n", "\r\n"));
			Unzip zip = read("main.frag", MAIN, "README.md",
					marks + "theirs" + end);
			begin(zip);
			assertEquals(1, only(zip).open());
			ProjectPath at = ProjectPath.of(
					"One/.shadereditor-update/README.md");
			String is = ((ProjectFiles.Content) files.read(at)).revision();
			assertTrue(files.write(at, (marks + "both" + end).getBytes(
					StandardCharsets.UTF_8), is) instanceof
					ProjectStore.Done);
			assertEquals(0, only(zip).open());
			assertNull(writing(zip).write(files, store));
			assertEquals(marks + "both" + end, text("README.md"));
		}
	}

	// A move takes what is decided along, and the same ZIP finds it there.
	@Test
	public void aRenameTakesTheDecisionAlong() throws Exception {
		unpack("main.frag", MAIN);
		write("main.frag", MINE);
		Unzip zip = read("main.frag", THEIRS);
		begin(zip);
		type(THEIRS);
		Journal.Move move = new Journal.Move(FOLDER, ProjectPath.of("Two"));
		assertTrue(new File(root, "One").renameTo(new File(root, "Two")));
		assertTrue(files.updates().follow(move));
		assertTrue(ZipRecord.follower(store.folder()).follow(move));
		assertEquals(0, only(zip).open());
	}

	// Each waits by its own folder, and neither ends the other.
	@Test
	public void aLibraryHalfDecidedInTheShaderStaysAsItIs() throws Exception {
		String glow = "lib/glow/glow.glsl";
		ProjectPath copy = ProjectPath.of("One/lib/glow");
		ProjectPath at = ProjectPath.of(
				"One/lib/glow/.shadereditor-update/glow.glsl");
		unpack("main.frag", MAIN, glow, "glow\n");
		write("main.frag", MINE);
		write(glow, "mine\n");
		File site = temp.newFolder();
		assertTrue(new File(site, "glow").mkdir());
		Files.writeString(new File(site, "glow/glow.glsl").toPath(),
				"newer\n");
		HalfUpdate library = new HalfUpdate(copy, "mira/glow@1",
				new LibraryAdding.Source(new DirectoryProjectFiles(site),
						ProjectPath.of("glow"), "glow", "mira/glow@2", false,
						Set.of()),
				Map.of("glow.glsl", bytes("glow\n")), null);
		library.write(files, List.of(library.clash(files, "glow.glsl",
				bytes("mine\n"), bytes("newer\n"))));
		assertTrue(files.write(at, bytes("both\n"),
				((ProjectFiles.Content) files.read(at)).revision())
				instanceof ProjectStore.Done);
		Unzip zip = read("main.frag", THEIRS, glow, "glow\n");
		assertFalse("nothing of it goes", reckon(zip).half().replaces());
		begin(zip);
		type(THEIRS);
		assertEquals(0, only(zip).open());
		assertNull(writing(zip).write(files, store));
		assertEquals(THEIRS, text("main.frag"));
		assertEquals("mine\n", text(glow));
		assertFalse(HalfUpdate.isIn(files, FOLDER));
		assertEquals("both\n", new String(((ProjectFiles.Content)
				files.read(at)).bytes(), StandardCharsets.UTF_8));
		assertEquals(0, HalfUpdate.read(files, copy).clash(files,
				"glow.glsl", bytes("mine\n"), bytes("newer\n")).open());
		// The other way round.
		write("main.frag", MINE);
		Unzip next = read("main.frag", MAIN.replace("0.5", "0.1"), glow,
				"glow\n");
		begin(next);
		HalfUpdate.abort(files, copy);
		assertTrue(HalfUpdate.waits(files, FOLDER));
		assertFalse(HalfUpdate.waits(files, copy));
	}

	// Past what is kept as text it is one question, mine or the ZIP's.
	@Test
	public void aTextTooLargeToMergeIsTakenWhole() throws Exception {
		char[] many = new char[ZipRecord.TEXTS];
		Arrays.fill(many, 'x');
		String large = new String(many);
		unpack("main.frag", MAIN, "a.glsl", large + "was");
		write("a.glsl", large + "mine");
		Unzip zip = read("main.frag", MAIN, "a.glsl", large + "theirs");
		assertFalse(only(zip).isText());
		choose(zip, HalfUpdate.Choice.THEIRS);
		assertNull(writing(zip).write(files, store));
		assertEquals(large + "theirs", text("a.glsl"));
	}

	// A text, but with more changed than the merge compares.
	@Test
	public void aTextWithTooMuchChangedIsTakenWhole() throws Exception {
		StringBuilder was = new StringBuilder();
		for (int i = 0; i < 3 * LineMerge.MOST_CHANGES; ++i) {
			was.append("line ").append(i).append('\n');
		}
		String mine = was.toString().replace("line", "mine");
		String theirs = was.toString().replace("line", "theirs");
		unpack("main.frag", MAIN, "a.glsl", was.toString());
		write("a.glsl", mine);
		Unzip zip = read("main.frag", MAIN, "a.glsl", theirs);
		assertFalse(only(zip).isText());
		choose(zip, HalfUpdate.Choice.YOURS);
		choose(zip, HalfUpdate.Choice.THEIRS);
		assertNull(writing(zip).write(files, store));
		assertEquals(theirs, text("a.glsl"));
	}

	// Decided as a text, and grown past that since: asked as a whole.
	@Test
	public void aDecidedTextThatGrewTooLargeIsAskedAgain() throws Exception {
		char[] many = new char[ZipRecord.TEXTS + 1];
		Arrays.fill(many, 'x');
		unpack("main.frag", MAIN);
		write("main.frag", MINE);
		Unzip zip = read("main.frag", THEIRS);
		begin(zip);
		type(THEIRS);
		assertEquals(0, only(zip).open());
		write("main.frag", new String(many));
		assertFalse(only(zip).isText());
		assertEquals(1, only(zip).open());
		choose(zip, HalfUpdate.Choice.YOURS);
		assertNull(writing(zip).write(files, store));
		assertEquals(many.length, text("main.frag").length());
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private HalfUpdate.Clash only(Unzip zip, String file) throws Exception {
		for (HalfUpdate.Clash clash : reckon(zip).merged().clashes()) {
			if (clash.file().equals(file)) {
				return clash;
			}
		}
		throw new AssertionError(file);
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
