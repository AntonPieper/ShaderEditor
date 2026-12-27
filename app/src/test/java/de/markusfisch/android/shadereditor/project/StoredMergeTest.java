package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Conflicts.Side;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject.Choice;

public class StoredMergeTest {
	private static final ProjectPath A = ProjectPath.of("a.glsl");
	private static final String BASE = "1\n2\n3\n4\n5\n";
	private static final String MINE = "1\nmine\n3\n4\n5\n";
	private static final String THEIRS = "1\n2\n3\ntheirs\n5\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private Steps steps = new Steps();
	private File root;
	private File sessions;
	private String id;
	private String gitMerge;
	private OpenProject project;

	@Before
	public void setUp() throws IOException {
		root = temp.newFolder("project");
		sessions = new File(temp.getRoot(), "sessions");
		id = new ProjectSessions(sessions).open(new ProjectSessions.Locator(
				ProjectSessions.Kind.DIRECTORY, root.getPath()));
	}

	@Test
	public void whatIsAlikeStaysAndEachDifferenceIsDecided()
			throws IOException {
		conflict();
		merge();

		String name = StoredMerge.open(document().text());
		assertEquals("1\n<<<<<<< yours\nmine\n=======\n2\n>>>>>>> " + name +
				"\n3\n<<<<<<< yours\n4\n=======\ntheirs\n>>>>>>> " + name +
				"\n5\n", text());
		// Nothing was written, and the bar has nothing to ask.
		assertEquals(THEIRS, read());
		assertNull(project.conflict(A));
		decide(0, Side.OURS);
		decide(0, Side.THEIRS);
		save(false);
		assertEquals("1\nmine\n3\ntheirs\n5\n", read());
		assertTrue(project.unsaved().isEmpty());
		assertTrue(project.stuck().isEmpty());
	}

	@Test
	public void noSaveWritesOpenMarks() throws IOException {
		conflict();
		merge();
		for (boolean explicit : new boolean[]{false, true}) {
			OpenProject.Outcome outcome = save(explicit).get(A);
			assertEquals(Said.Kind.CONFLICTS_OPEN,
					((OpenProject.Conflict) outcome).said().kind());
			assertEquals(THEIRS, read());
			assertEquals(Set.of(A), project.stuck());
		}
		// Of a file not in memory either.
		kill(false);
		save(false);
		assertEquals(THEIRS, read());
		// One conflict that is left is enough, and one mark.
		load();
		decide(0, Side.OURS);
		save(false);
		assertEquals(THEIRS, read());
		int end = text().indexOf(">>>>>>>");
		int start = text().indexOf("<<<<<<<");
		document().replace(start, start + 1, Text.EMPTY);
		save(false);
		assertEquals(THEIRS, read());
		assertTrue(end > start);
	}

	@Test
	public void undoLeadsToTheTextAsTypedWhichIsAskedAboutAgain()
			throws IOException {
		conflict();
		merge();
		String merged = text();
		document().undo();
		steps.settle();

		assertEquals(MINE, text());
		assertNotNull(project.conflict(A));
		save(false);
		save(true);
		assertEquals(THEIRS, read());
		// Redo goes on with the merge.
		document().redo();
		steps.settle();
		assertEquals(merged, text());
		assertNull(project.conflict(A));
		// From every decision too, and typed on it is still a conflict.
		decide(0, Side.THEIRS);
		document().undo();
		document().undo();
		steps.settle();
		assertEquals(MINE, text());
		document().replace(0, 0, Text.of("0"));
		save(false);
		assertNotNull(project.conflict(A));
		assertEquals(THEIRS, read());
		// Kept, it is written like any.
		choose(Choice.KEEP);
		save(false);
		assertEquals("0" + MINE, read());
		assertNull(project.conflict(A));
	}

	@Test
	public void undoneOnceSavedOrWhileItIsTheTextIsNotWritten()
			throws IOException {
		for (boolean saved : new boolean[]{true, false}) {
			conflict();
			merge();
			decide(0, Side.THEIRS);
			decide(0, Side.THEIRS);
			project.save(false, done -> {
			});
			if (saved) {
				steps.settle();
			} else {
				// The worker writes, and nobody has heard of it.
				steps.worker.run();
			}
			document().undo();
			document().undo();
			document().undo();
			steps.settle();
			assertEquals(MINE, text());
			assertEquals(THEIRS, read());
			assertNotNull(project.conflict(A));
			save(false);
			assertEquals(THEIRS, read());
			document().redo();
			document().redo();
			document().redo();
			steps.settle();
			assertEquals(THEIRS, text());
			assertNull(project.conflict(A));
			document().replace(0, 0, Text.of("0"));
			save(false);
			assertEquals("0" + THEIRS, read());
		}
	}

	@Test
	public void theEndedAppGoesOnAndUndoStillLeadsBack() throws IOException {
		for (boolean history : new boolean[]{true, false}) {
			conflict();
			merge();
			decide(0, Side.OURS);
			String text = text();
			flush();
			kill(!history);
			assertEquals(Set.of(A), project.unsaved());
			assertTrue(project.conflicts().isEmpty());
			load();
			assertEquals(text, text());
			save(false);
			assertEquals(THEIRS, read());
			while (!text().equals(MINE)) {
				assertTrue(document().canUndo());
				document().undo();
			}
			steps.settle();
			assertNotNull(project.conflict(A));
			save(false);
			assertEquals(THEIRS, read());
			// Ended there, it is asked about as well.
			flush();
			kill(false);
			load();
			assertEquals(MINE, text());
			assertNotNull(project.conflict(A));
		}
	}

	// Wherever the process ends, the typed text is there or one Undo away.
	@Test
	public void endedAtAnyStepOfTheMergeNothingIsLost() throws IOException {
		boolean over = false;
		for (int at = 0; !over; ++at) {
			conflict();
			project.resolve(A, Choice.MERGE, project.seen(A), said -> {
			});
			for (int i = 0; i < at && !over; ++i) {
				over = !steps.worker.step() && !steps.main.step();
			}
			kill(false);
			load();
			if (!text().equals(MINE)) {
				document().undo();
			}
			assertEquals("ended after " + at, MINE, text());
			assertEquals(THEIRS, read());
		}
	}

	@Test
	public void changedOnceMoreWhatIsDecidedStays() throws IOException {
		conflict();
		merge();
		decide(0, Side.OURS);
		String before = text();
		write("1\n2\n3\ntheirs again\n5\n6\n");
		save(false);
		refresh();
		assertNotNull(project.conflict(A));
		assertEquals(before, text());

		// Keep consents to that version, and still writes no marks.
		merge();
		String name = StoredMerge.open(document().text());
		assertEquals("1\n<<<<<<< yours\nmine\n=======\n2\n>>>>>>> " + name +
				"\n3\n<<<<<<< yours\n4\n=======\ntheirs again\n>>>>>>> " +
				name + "\n5\n<<<<<<< yours\n=======\n6\n>>>>>>> " + name +
				"\n", text());
		document().undo();
		steps.settle();
		assertEquals(before, text());
		assertNotNull(project.conflict(A));
		choose(Choice.KEEP);
		save(true);
		assertEquals("1\n2\n3\ntheirs again\n5\n6\n", read());
		decide(0, Side.OURS);
		save(false);
		assertEquals(MINE, read());
	}

	@Test
	public void changedBetweenTheBarAndTheTapNothingHappens()
			throws IOException {
		conflict();
		write("newer\n");
		assertEquals(Said.Kind.CHANGED_AGAIN, choose(Choice.MERGE).kind());
		assertEquals(MINE, text());
		assertNotNull(project.conflict(A));
		merge();
		assertTrue(text().contains("newer"));
	}

	@Test
	public void whatIsTypedMeanwhileStays() throws IOException {
		conflict();
		project.resolve(A, Choice.MERGE, project.seen(A), said -> {
		});
		document().replace(0, 0, Text.of("typed\n"));
		steps.settle();
		assertEquals("typed\n" + MINE, text());
		assertNotNull(project.conflict(A));
		save(false);
		assertEquals(THEIRS, read());
	}

	@Test
	public void deletedOrNoTextAnymoreTheMergeIsKept() throws IOException {
		conflict();
		merge();
		String merged = text();
		assertTrue(file().delete());
		refresh();
		assertEquals(Said.Kind.FILE_DELETED, project.conflict(A).kind());
		assertEquals(merged, text());
		save(false);
		assertFalse(file().exists());

		byte[] picture = {(byte) 0x89, 'P', 'N', 'G', 0, 1};
		Files.write(file().toPath(), picture);
		refresh();
		choose(Choice.MERGE);
		decide(0, Side.OURS);
		decide(0, Side.OURS);
		save(true);
		assertArrayEquals(picture, Files.readAllBytes(file().toPath()));
		assertEquals(MINE, text());
	}

	@Test
	public void renamedHereTheMergeGoesAlong() throws IOException {
		conflict();
		merge();
		String merged = text();
		ProjectPath to = ProjectPath.of("b.glsl");
		project.rename(A, to, moved -> {
		});
		steps.settle();
		assertEquals(merged, project.document(to).text().toString());
		save(false);
		assertEquals(THEIRS, new String(Files.readAllBytes(
				new File(root, "b.glsl").toPath()), StandardCharsets.UTF_8));
	}

	// Open here and by itself, as from another app's file list.
	@Test
	public void aFileOpenInTwoPlacesIsWrittenOverByNeither()
			throws IOException {
		conflict();
		merge();
		String other = new ProjectSessions(sessions).open(
				new ProjectSessions.Locator(ProjectSessions.Kind.DIRECTORY,
						root.getPath() + "/."));
		OpenProject second = open(other);
		second.load(A, ProjectStore.UNKNOWN, said -> {
		});
		steps.settle();
		second.document(A).replace(0, 0, Text.of("second\n"));
		second.save(true, done -> {
		});
		steps.settle();
		assertEquals("second\n" + THEIRS, read());
		decide(0, Side.OURS);
		decide(0, Side.OURS);
		save(true);
		assertEquals("second\n" + THEIRS, read());
		assertNotNull(project.conflict(A));
		merge();
		assertTrue(text().contains("second"));
	}

	@Test
	public void aTextAboutGitKeepsItsMarks() throws IOException {
		String marks = "<<<<<<< HEAD\na\n=======\nb\n>>>>>>> main\n";
		conflict(BASE + marks, MINE + marks, THEIRS + marks);
		merge();
		decide(0, Side.OURS);
		decide(0, Side.THEIRS);
		save(false);
		assertEquals("1\nmine\n3\ntheirs\n5\n" + marks, read());
		// Where they differ in marks themselves, nobody could tell.
		conflict(BASE, MINE + marks, THEIRS);
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		assertEquals(MINE + marks, text());
		assertEquals(THEIRS, read());
		assertNotNull(project.conflict(A));
		// Between lines that differ inside of them, they can.
		conflict("<<<<<<< x\na\n=======\n", "<<<<<<< x\nb\n=======\n",
				"<<<<<<< x\nc\n=======\n");
		merge();
		decide(0, Side.THEIRS);
		assertEquals("<<<<<<< x\nc\n=======\n", text());
	}

	@Test
	public void aFileGitIsMergingIsLeftToGit() throws IOException {
		gitMerge = "0123456789";
		conflict();
		assertTrue(project.isMerging(A));
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		assertEquals(MINE, text());
		gitMerge = null;
		refresh();
		assertFalse(project.isMerging(A));
		merge();
	}

	@Test
	public void lineEndsAndTheByteOrderMarkAreAsTheFileHasThem()
			throws IOException {
		conflict(BASE, MINE, "\uFEFF" + THEIRS.replace("\n", "\r\n"));
		merge();
		assertFalse(text().contains("\r"));
		assertEquals(2, conflicts().count());
		decide(0, Side.OURS);
		decide(0, Side.THEIRS);
		save(false);
		assertEquals("1\r\nmine\r\n3\r\ntheirs\r\n5\r\n",
				read().replace("\uFEFF", ""));
	}

	// All of one side is that side's text to the last line end, whatever
	// the two are.
	@Test
	public void eachSideAloneIsItsText() {
		String[] few = {"", "\n", "a", "a\n", "\n\n", "b", "a\nb", "b\na\n",
				"c\na", "a\na\n", "a\nc", "a\n\nb"};
		for (String mine : few) {
			for (String theirs : few) {
				sides(mine, theirs);
			}
		}
		Random random = new Random(5);
		for (int i = 0; i < 2000; ++i) {
			sides(lines(random), lines(random));
		}
	}

	private static String lines(Random random) {
		StringBuilder text = new StringBuilder();
		for (int i = random.nextInt(12); i-- > 0; ) {
			text.append((char) ('a' + random.nextInt(4)));
			text.append(i > 0 || random.nextBoolean() ? "\n" : "");
		}
		return text.toString();
	}

	private static void sides(String mine, String theirs) {
		if (mine.equals(theirs)) {
			return;
		}
		List<Document.Change> changes = StoredMerge.changes(Text.of(mine),
				Text.of(theirs), "r");
		for (Side side : new Side[]{Side.OURS, Side.THEIRS}) {
			Document document = new Document(Text.of(mine));
			document.beginBatch();
			for (Document.Change change : changes) {
				// Never in between, where folded lines would make room.
				assertTrue(change.removed().length() > 0 ||
						mine.isEmpty());
				document.replace(change.start(), change.start() +
						change.removed().length(), change.inserted());
			}
			document.endBatch();
			String merged = document.text().toString();
			Conflicts all = Conflicts.of(document.text(),
					StoredMerge.open(document.text()));
			all.decide(document, 0, all.count(), side, false);
			assertEquals(merged, side == Side.OURS ? mine : theirs,
					document.text().toString());
			document.undo();
			document.undo();
			assertEquals(mine, document.text().toString());
		}
	}

	@Test
	public void largeFilesAreMergedUnlessTooMuchDiffers()
			throws IOException {
		StringBuilder large = new StringBuilder();
		for (int i = 0; i < 200_000; ++i) {
			large.append("float value").append(i).append(";\n");
		}
		conflict(large.toString(), "mine\n" + large, large + "theirs\n");
		merge();
		assertEquals(2, conflicts().count());
		decide(0, Side.OURS);
		decide(0, Side.THEIRS);
		document().undo();
		document().undo();
		document().undo();
		assertEquals("mine\n" + large, text());
		document().redo();
		document().redo();
		document().redo();
		save(false);
		assertEquals("mine\n" + large + "theirs\n", read());

		conflict(BASE, large.toString(), large.toString().replace(";", ","));
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		assertEquals(large.toString(), text());
		assertNotNull(project.conflict(A));
	}

	// MINE is typed on BASE, while another app stores THEIRS.
	private void conflict() throws IOException {
		conflict(BASE, MINE, THEIRS);
	}

	private void conflict(String base, String mine, String theirs)
			throws IOException {
		delete(sessions);
		id = new ProjectSessions(sessions).open(new ProjectSessions.Locator(
				ProjectSessions.Kind.DIRECTORY, root.getPath()));
		steps = new Steps();
		write(base);
		project = open(id);
		load();
		document().replace(0, document().text().length(), Text.of(mine));
		flush();
		write(theirs);
		refresh();
		assertNotNull(project.conflict(A));
	}

	private static void delete(File file) {
		File[] children = file.listFiles();
		for (File child : children != null ? children : new File[0]) {
			delete(child);
		}
		assertTrue(!file.exists() || file.delete());
	}

	private OpenProject open(String id) {
		ProjectStore files = new DirectoryProjectFiles(root);
		ProjectStore merging = (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[]{ProjectStore.class}, (proxy, method, args) ->
						method.getName().equals("undecided")
								? gitMerge
								: method.invoke(files, args));
		return OpenProject.open(id, merging, null, null, new ProjectSessions(sessions), steps.worker,
				steps.main, steps.timers, OpenProject.MAX_BUDGET, null);
	}

	// What was not done yet never is.
	private void kill(boolean loseHistory) {
		steps = new Steps();
		if (loseHistory) {
			delete(new File(new File(sessions, id), "history"));
		}
		project = open(id);
	}

	private void load() {
		Said[] problem = {null};
		project.load(A, ProjectStore.UNKNOWN, said -> problem[0] = said);
		steps.settle();
		assertNull(problem[0]);
		project.show(A);
	}

	private void merge() {
		assertNull(choose(Choice.MERGE));
		assertNotNull(StoredMerge.open(document().text()));
	}

	private Said choose(Choice choice) {
		Said[] problem = {null};
		project.resolve(A, choice, project.seen(A),
				said -> problem[0] = said);
		steps.settle();
		return problem[0];
	}

	private Conflicts conflicts() {
		return Conflicts.of(document().text(),
				StoredMerge.open(document().text()));
	}

	private void decide(int at, Side side) {
		conflicts().decide(document(), at, at + 1, side, false);
		steps.settle();
	}

	private Map<ProjectPath, OpenProject.Outcome> save(boolean explicit) {
		Map<ProjectPath, OpenProject.Outcome> all = new HashMap<>();
		project.save(explicit, all::putAll);
		steps.settle();
		return all;
	}

	private void refresh() {
		project.refresh(done -> {
		});
		steps.settle();
	}

	private void flush() {
		project.flush(() -> {
		});
		steps.settle();
	}

	private Document document() {
		return project.document(A);
	}

	private String text() {
		return document().text().toString();
	}

	private File file() {
		return new File(root, "a.glsl");
	}

	private String read() throws IOException {
		return new String(Files.readAllBytes(file().toPath()),
				StandardCharsets.UTF_8);
	}

	private void write(String text) throws IOException {
		Files.write(file().toPath(), text.getBytes(StandardCharsets.UTF_8));
	}
}
