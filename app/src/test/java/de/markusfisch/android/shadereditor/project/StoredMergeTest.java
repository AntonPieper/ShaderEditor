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

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Conflicts.Side;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject.Choice;

public class StoredMergeTest {
	private static final ProjectPath A = ProjectPath.of("a.glsl");
	private static final String BASE = "1\nb\n3\nd\n5\n";
	private static final String MINE = "1\nmine\n3\n4\n5\n";
	private static final String THEIRS = "1\n2\n3\ntheirs\n5\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private Steps steps = new Steps();
	private File root;
	private File sessions;
	private String id;
	private boolean gitMerges;
	private boolean noMemory;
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

		String name = project.openMerge(A);
		assertEquals("1\n<<<<<<< yours\nmine\n=======\n2\n>>>>>>> " + name +
				"\n3\n<<<<<<< yours\n4\n=======\ntheirs\n>>>>>>> " + name +
				"\n5\n", plain());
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

	// The marks and the file's lines are blank to a build, also of a text
	// that is not in memory, until all is decided.
	@Test
	public void yourSideRunsWhileConflictsAreOpen() throws IOException {
		conflict("void main() {\n}\n// 3\n", "void main() {\n}\n// mine\n",
				"void main() {\n}\n// theirs\n");
		project.runThisFile(A);
		steps.settle();
		merge();
		String runs = "void main() {\n}\n\n// mine\n\n\n\n";
		assertEquals(runs, built());
		kill(false);
		project.runThisFile(A);
		steps.settle();
		assertNull(project.document(A));
		assertEquals(runs, built());
		load();
		assertEquals(runs, built());
		decide(0, Side.THEIRS);
		assertEquals("void main() {\n}\n// theirs\n", built());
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
	public void undoLeadsOverTheMergeToTheTypedTextThatAsks()
			throws IOException {
		conflict();
		document().replace(0, 0, Text.EMPTY);
		String seen = project.seen(A);
		merge();
		String merged = text();
		for (int i = 0; i < 2; ++i) {
			document().undo();
			steps.settle();
			assertEquals(MINE, text());
			// Not further, and nothing writes it unasked.
			assertFalse(document().canUndo());
			assertNull(project.openMerge(A));
			assertEquals(seen, project.seen(A));
			save(false);
			save(true);
			assertEquals(THEIRS, read());
			document().redo();
			steps.settle();
			assertEquals(merged, text());
			assertNull(project.conflict(A));
		}

		// From every decision it leads to the marks, which nothing writes.
		decide(0, Side.THEIRS);
		document().replace(0, 0, Text.of("0"));
		document().undo();
		document().undo();
		steps.settle();
		assertEquals(merged, text());
		assertNull(project.conflict(A));
		save(false);
		save(true);
		assertEquals(THEIRS, read());
		// The rest for one side is that side's text.
		conflicts().decide(document(), 0, 2, Side.THEIRS, false);
		assertEquals(THEIRS, text());
		document().undo();
		conflicts().decide(document(), 0, 2, Side.OURS, false);
		assertEquals(MINE, text());
		save(false);
		assertEquals(MINE, read());
	}


	// Typed after the history was kept for the saved text, and killed.
	@Test
	public void typedOnTheSavedMergeUndoStillAsksBehindIt()
			throws IOException {
		conflict();
		merge();
		decideAll(Side.THEIRS);
		save(false);
		flush();
		File history = new File(new File(sessions, id), "history")
				.listFiles((dir, name) -> name.endsWith(".history"))[0];
		byte[] kept = Files.readAllBytes(history.toPath());
		document().replace(0, 0, Text.of("0"));
		flush();
		Files.write(history.toPath(), kept);
		kill(false);
		load();
		assertEquals("0" + THEIRS, text());
		while (document().canUndo()) {
			document().undo();
		}
		steps.settle();
		assertEquals(MINE, text());
		assertNotNull(project.conflict(A));
		save(false);
		assertEquals(THEIRS, read());
	}

	@Test
	public void undoneToTheStoredTextAfterTheEndTheMergeStillKnowsIt()
			throws IOException {
		conflict();
		kill(false);
		write(BASE);
		load();
		document().replace(0, 0, Text.of("0"));
		flush();
		document().undo();
		document().undo();
		assertEquals(BASE, text());
		flush();
		document().replace(0, 1, Text.of("typed"));
		flush();
		write(BASE + "file\n");
		refresh();
		assertNull(choose(Choice.MERGE));
		assertNull(project.openMerge(A));
		assertEquals(BASE.replace("1", "typed") + "file\n", text());
	}

	// The same text in other bytes was consented to while not in memory.
	@Test
	public void undoneToAVersionThatWasKeptTheMergeKnowsIt()
			throws IOException {
		conflict();
		write(BASE.replace("\n", "\r\n"));
		refresh();
		document().replace(0, 0, Text.of("0"));
		flush();
		kill(false);
		refresh();
		choose(Choice.KEEP);
		load();
		document().replace(0, 0, Text.of("1"));
		flush();
		while (document().canUndo()) {
			document().undo();
		}
		steps.settle();
		assertEquals(BASE, text());
		assertFalse(document().isModified());
		flush();
		document().replace(0, 1, Text.of("typed"));
		flush();
		write(BASE + "file\n");
		refresh();
		assertNull(choose(Choice.MERGE));
		assertNull(project.openMerge(A));
	}

	// That of the merge before fits the same text, but leads over that one.
	@Test
	public void aHistoryFromBeforeTheSecondMergeIsNotTakenBehindIt()
			throws IOException {
		conflict();
		merge();
		flush();
		File history = new File(new File(sessions, id), "history")
				.listFiles((dir, name) -> name.endsWith(".history"))[0];
		byte[] first = Files.readAllBytes(history.toPath());
		String merged = text();
		write(THEIRS.replace("theirs", "newer"));
		refresh();
		merge();
		document().undo();
		assertEquals(merged, text());
		flush();
		Files.write(history.toPath(), first);
		kill(false);
		load();
		assertEquals(merged, text());
		while (document().canUndo()) {
			document().undo();
		}
		steps.settle();
		// Else the text as typed would be written over what it never saw.
		choose(Choice.KEEP);
		save(false);
		assertTrue(read(), !read().equals(MINE));
	}

	// Its history then is of the texts put aside alone.
	@Test
	public void behindTheMergeItStaysSoAlsoAfterAReload()
			throws IOException {
		conflict();
		merge();
		document().undo();
		document().replace(0, 0, Text.of("x"));
		steps.settle();
		choose(Choice.RELOAD);
		flush();
		File aside = new ProjectSessions(sessions).journal(id).file(A)
				.getParentFile().listFiles((dir, name) ->
						name.endsWith(".replaced"))[0];
		byte[] bytes = Files.readAllBytes(aside.toPath());
		document().undo();
		document().undo();
		document().replace(0, 0, Text.of("0"));
		flush();
		assertTrue(document().isBehind());
		// Nothing leads to it anymore; the end came before it was deleted.
		Files.write(aside.toPath(), bytes);
		kill(false);
		load();
		assertEquals("0" + MINE, text());
		assertTrue(document().isBehind());
		kill(true);
		load();
		assertTrue(document().isBehind());
	}

	@Test
	public void undoneOnceSavedOrWhileItIsTheMarksAreNotWritten()
			throws IOException {
		for (boolean saved : new boolean[]{true, false}) {
			conflict();
			merge();
			String merged = text();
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
			steps.settle();
			assertEquals(merged, text());
			save(false);
			assertEquals(THEIRS, read());
			document().redo();
			document().redo();
			document().replace(0, 0, Text.of("0"));
			save(false);
			assertEquals("0" + THEIRS, read());
		}
	}


	@Test
	public void theEndedAppGoesOnAndUndoEndsAtTheMerge()
			throws IOException {
		for (boolean lost : new boolean[]{true, false}) {
			conflict();
			merge();
			String merged = text();
			decide(0, Side.OURS);
			String text = text();
			flush();
			kill(lost);
			assertEquals(Set.of(A), project.unsaved());
			assertTrue(project.conflicts().isEmpty());
			load();
			assertEquals(text, text());
			undoAll();
			assertEquals(lost ? text : merged, text());
			save(false);
			assertEquals(THEIRS, read());
		}
	}


	// Wherever the process ends: the typed text and its question, or the
	// marks.
	@Test
	public void endedAtAnyStepOfTheMergeNothingIsLost() throws IOException {
		String merged = null;
		boolean over = false;
		boolean kept = false;
		for (int at = -1; !over; ++at) {
			// What an earlier Reload put aside goes.
			conflict(BASE, "earlier", "another");
			choose(Choice.RELOAD);
			document().replace(0, document().text().length(),
					Text.of(MINE));
			write(THEIRS);
			refresh();
			if (at < 0) {
				merge();
				merged = text();
				continue;
			}
			project.resolve(A, Choice.MERGE, project.seen(A), said -> {
			});
			for (int i = 0; i < at && !over; ++i) {
				over = !steps.worker.step() && !steps.main.step();
			}
			kill(false);
			load();
			assertEquals(THEIRS, read());
			if (text().equals(MINE)) {
				assertFalse("ended after " + at, kept);
				assertNotNull(project.conflict(A));
			} else {
				kept = true;
				undoAll();
				assertEquals("ended after " + at, merged, text());
				save(false);
				assertEquals(THEIRS, read());
				document().undo();
				// Where the history was written too.
				if (document().isBehind()) {
					steps.settle();
					assertEquals(MINE, text());
					assertNotNull(project.conflict(A));
					save(false);
					assertEquals(THEIRS, read());
					document().redo();
				}
				decideAll(Side.OURS);
				assertEquals(MINE, text());
			}
		}
		assertTrue(kept);
		assertEquals(0, asides());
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

		merge();
		String name = project.openMerge(A);
		// Only what is open is asked again, and what is new is taken.
		assertEquals("1\nmine\n3\n<<<<<<< yours\n4\n=======\n" +
				"theirs again\n>>>>>>> " + name + "\n5\n6\n", plain());
		assertEquals(1, project.takenByMerge(A));
		document().undo();
		assertEquals(before, text());
		assertNotNull(project.conflict(A));
		document().redo();
		steps.settle();
		// Keep consents to that version, and still writes no marks.
		write("1\n2\n3\nthe third\n5\n6\n");
		refresh();
		choose(Choice.KEEP);
		save(true);
		assertEquals("1\n2\n3\nthe third\n5\n6\n", read());
		decideAll(Side.OURS);
		save(false);
		assertEquals(MINE + "6\n", read());
	}

	@Test
	public void undoEndsAtTheSecondMerge() throws IOException {
		for (boolean ended : new boolean[]{false, true}) {
			conflict("b", "mine", "file");
			merge();
			decide(0, Side.BOTH);
			save(false);
			document().replace(0, 0, Text.of("!"));
			write("new");
			refresh();
			merge();
			String second = text();
			if (ended) {
				flush();
				kill(false);
				load();
			}
			undoAll();
			assertEquals(second, text());
			save(false);
			assertEquals("new", read());
			decide(0, Side.THEIRS);
			save(false);
			assertEquals("new", read());
		}
	}



	// The history is lost with the process.
	@Test
	public void withoutAHistoryNothingIsUndone() throws IOException {
		conflict();
		merge();
		decide(0, Side.THEIRS);
		decide(0, Side.OURS);
		document().replace(0, 0, Text.of("0"));
		String text = text();
		flush();
		kill(true);
		load();
		assertFalse(document().canUndo());
		save(false);
		assertEquals(text, read());
	}

	// The journal has the merge, and the history is of the text before.
	@Test
	public void aHistoryOfNoMergeOrAnotherIsNotTaken() throws IOException {
		conflict("b", "mine", "file");
		String hash = Histories.hash(Text.of("mine"));
		File kept = new File(new File(sessions, id), "history");
		Histories.Kept before = new Histories(kept).find(A, hash);
		assertNotNull(before);
		for (String merged : new String[]{null, "another"}) {
			conflict("b", "mine", "file");
			kept = new File(new File(sessions, id), "history");
			merge();
			decide(0, Side.OURS);
			flush();
			assertTrue(new Histories(kept).write(A, hash,
					new Histories.Kept(before.history(), merged)));
			kill(false);
			load();
			assertEquals("mine", text());
			assertFalse(document().canUndo());
		}
	}



	// The newer file is as our side: the merge only takes marks away.
	@Test
	public void aMergeWithoutMarksIsAnEndOfUndoToo() throws IOException {
		conflict();
		merge();
		write(MINE);
		refresh();
		assertNull(choose(Choice.MERGE));
		assertEquals(MINE, text());
		flush();
		kill(false);
		load();
		undoAll();
		assertEquals(MINE, text());
		save(false);
		assertEquals(MINE, read());
	}


	@Test
	public void undoneWhileADeletedFileIsMadeAgainNoMarksAreWritten()
			throws IOException {
		conflict();
		merge();
		String merged = text();
		decide(0, Side.THEIRS);
		decide(0, Side.THEIRS);
		assertTrue(file().delete());
		refresh();
		choose(Choice.KEEP);
		project.save(false, done -> {
		});
		steps.worker.run();
		assertEquals(THEIRS, read());
		undoAll();
		assertEquals(merged, text());
		save(false);
		assertEquals(THEIRS, read());
	}


	// A keyboard may ask for all before the editor tells of any.
	@Test
	public void undoneInOneBatchTheMarksAreNotWritten() throws IOException {
		conflict("b", "mine", "file");
		merge();
		String merged = text();
		decide(0, Side.THEIRS);
		for (int i = 0; i < 2; ++i) {
			document().beginBatch();
			document().undo();
			document().undo();
			document().endBatch();
			assertEquals("mine", text());
			save(false);
			assertEquals("file", read());
			assertNotNull(project.conflict(A));
			document().beginBatch();
			document().redo();
			document().redo();
			document().endBatch();
			assertNull(project.conflict(A));
		}
		document().beginBatch();
		document().undo();
		document().undo();
		document().redo();
		document().endBatch();
		assertEquals(merged, text());
		save(false);
		document().beginBatch();
		document().undo();
		document().replace(0, 0, Text.of("0"));
		document().endBatch();
		save(false);
		assertEquals("file", read());
		assertEquals("0mine", text());
		assertNotNull(project.conflict(A));
	}

	// The save was of the merged text: what it wrote is no base of the typed.
	@Test
	public void undoneOverTheMergeWhileItIsSavedItAsks() throws IOException {
		for (boolean ended : new boolean[]{false, true}) {
			conflict();
			merge();
			decideAll(Side.THEIRS);
			document().replace(0, 0, Text.of("0"));
			project.save(false, done -> {
			});
			steps.worker.run();
			while (!document().isBehind()) {
				document().undo();
			}
			if (ended) {
				// What storage has is heard of after the end.
				flush();
				kill(false);
				load();
			}
			steps.settle();
			assertEquals(MINE, text());
			assertNotNull(project.conflict(A));
			save(false);
			assertEquals("0" + THEIRS, read());
			while (document().canRedo()) {
				document().redo();
			}
			refresh();
			assertEquals("0" + THEIRS, text());
			assertNull(project.conflict(A));
			assertTrue(project.unsaved().isEmpty());
			document().replace(0, 0, Text.of("1"));
			save(false);
			assertEquals("10" + THEIRS, read());
		}
	}

	@Test
	public void whereOnlyOneSideChangedNothingIsAsked() throws IOException {
		String base = "1\n2\n3\n4\n5\n6\n7\n";
		String mine = "1\n2\nmine\n4\n5\n6\n7\n";
		String theirs = "0\n2\n3\n4\nfive\n7\n8\n";
		String both = "0\n2\nmine\n4\nfive\n7\n8\n";
		for (int way = 0; way < 4; ++way) {
			conflict(base, mine, theirs);
			if (way > 0) {
				// The text that was read is kept over the end of the app.
				flush();
				kill(way == 2);
				load();
			}
			boolean known = way != 2;
			assertNull(choose(Choice.MERGE));
			if (!known) {
				// Without it every difference asks.
				assertEquals(4, conflicts().count());
				assertEquals(0, project.takenByMerge(A));
				continue;
			}
			assertEquals(both, text());
			assertNull(project.openMerge(A));
			assertNull(project.conflict(A));
			assertEquals(3, project.takenByMerge(A));
			assertEquals(Set.of(A), project.unsaved());
			assertEquals(theirs, read());
			if (way == 3) {
				flush();
				kill(false);
				load();
				assertEquals(3, project.takenByMerge(A));
			}
			document().undo();
			steps.settle();
			assertEquals(mine, text());
			save(false);
			assertEquals(theirs, read());
			// It knows what it was made of here too.
			assertNull(choose(Choice.MERGE));
			assertEquals(both, text());
			save(false);
			assertEquals(both, read());
		}
	}

	@Test
	public void aBaseThatIsAnothersOrDamagedIsNone() throws IOException {
		for (boolean damaged : new boolean[]{false, true}) {
			conflict("1\n2\n3", "mine\n2\n3", "1\n2\nfile");
			flush();
			File[] reads = reads();
			assertEquals(1, reads.length);
			byte[] bytes = Files.readAllBytes(reads[0].toPath());
			if (damaged) {
				bytes[bytes.length - 6] ^= 1;
			} else {
				conflict("0\n2\n3", "mine\n2\n3", "1\n2\nfile");
				flush();
				reads = reads();
			}
			Files.write(reads[0].toPath(), bytes);
			kill(false);
			load();
			merge();
			assertEquals(2, conflicts().count());
		}
	}

	// Larger than the history keeps, it is not written for each save; what
	// is in memory still tells.
	@Test
	public void aLargeTextIsNotKeptOverTheEnd() throws IOException {
		String large = "123456789\n".repeat(Histories.MAX_CHARS / 10 + 1);
		for (boolean ended : new boolean[]{false, true}) {
			conflict(large, "mine\n" + large, large + "file");
			assertEquals(0, reads().length);
			if (ended) {
				flush();
				kill(false);
				load();
			}
			assertNull(choose(Choice.MERGE));
			assertEquals(ended, project.openMerge(A) != null);
		}
	}

	@Test
	public void theTextsReadGoWithTheirNeed() throws IOException {
		conflict();
		assertEquals(1, reads().length);
		merge();
		assertEquals(2, reads().length);
		decideAll(Side.OURS);
		save(false);
		// That of before the merge, as Undo leads there.
		assertEquals(1, reads().length);
		ProjectPath to = ProjectPath.of("b.glsl");
		document().replace(0, 0, Text.of("0"));
		flush();
		project.rename(A, to, moved -> {
		});
		steps.settle();
		assertEquals(2, reads().length);
		Histories histories = new Histories(reads()[0].getParentFile());
		assertEquals(MINE, histories.base(to, ProjectFiles.revision(
				MINE.getBytes(StandardCharsets.UTF_8))).toString());
		save(false);
		project.delete(to, Map.of(), done -> project.letGo(
				((OpenProject.Deleted) done).undo()));
		steps.settle();
		assertEquals(0, reads().length);
	}

	// Each fits into a file, and what both changed does not.
	@Test
	public void whatDoesNotFitIsNotMergedByHalf() throws IOException {
		String base = "a\n" + "x".repeat((int) Document.MAX_BYTES - 5) +
				"\nb";
		conflict(base, "m" + base, base + "z");
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		assertEquals(0, project.takenByMerge(A));
		assertNotNull(project.conflict(A));
		assertTrue(text().equals("m" + base));
		save(false);
		assertTrue(read().equals(base + "z"));
	}

	// Yours, saved, is the text behind the merge as well, which another
	// base belongs to.
	@Test
	public void theSavedTextBehindTheMergeIsNotTheOneSaved()
			throws IOException {
		conflict("a\n2\nb", "mine\n2\nb", "theirs\n2\nb");
		merge();
		decideAll(Side.OURS);
		save(false);
		document().replace(0, 0, Text.of("!"));
		flush();
		kill(false);
		load();
		while (document().canUndo()) {
			document().undo();
		}
		assertTrue(document().isBehind());
		assertTrue(document().isModified());
		flush();
		document().replace(text().length(), text().length(), Text.of("!"));
		write("new\n2\nb");
		refresh();
		merge();
		assertEquals("<<<<<<< yours\nmine\n=======\nnew\n>>>>>>> " +
				project.openMerge(A) + "\n2\nb!", plain());
	}

	// A save that comes back after Undo changes what Redo leads to, though
	// nothing else moved; and ended before, nobody knows of it.
	@Test
	public void redoneAfterASaveOfTheOtherSideItAsks() throws IOException {
		String file = "a\n2\nfile";
		for (boolean ended : new boolean[]{false, true}) {
			conflict("a\n2\nb", "mine\n2\nb", file);
			assertNull(choose(Choice.MERGE));
			String merged = text();
			project.save(false, done -> {
			});
			steps.worker.run();
			assertEquals(merged, read());
			document().undo();
			project.persist();
			if (ended) {
				while (steps.worker.size() > 0) {
					steps.worker.run();
				}
			} else {
				steps.settle();
				flush();
			}
			// Another app puts back what was there.
			write(file);
			kill(false);
			load();
			assertTrue(document().isBehind());
			document().redo();
			steps.settle();
			assertEquals(merged, text());
			save(false);
			assertEquals(file, read());
			assertNotNull(project.conflict(A));
			// Where storage has it after all, nothing is asked.
			write(merged);
			refresh();
			assertNull(project.conflict(A));
			assertFalse(document().isModified());
		}
	}

	// Nothing says where in the file what it deleted was.
	@Test
	public void anOpenConflictWithADeletionStaysOpen() {
		String file = "1\n\t\n}\n\n{\n\t\n";
		String mine = "1\n\t\n}\nu\nm\n\n<<<<<<< yours 4,0\nn\n\n" +
				"=======\n>>>>>>> " + StoredMerge.name("1") + "\n{\n";
		Document merged = new Document(Text.of(mine));
		for (Document.Change change : StoredMerge.merge(merged.text(), "1",
				true, Text.of(file), Text.of(file), "2").changes()) {
			merged.replace(change.start(), change.start() +
					change.removed().length(), change.inserted());
		}
		assertNotNull(StoredMerge.open(merged.text(),
				StoredMerge.name("2")));
	}

	// Where a side holds a line that also stands behind the conflict, a
	// blank one or "}", comparing the texts alone pairs the two.
	@Test
	public void noLineCrossesTheEndOfAnOpenConflict() {
		// The blank line that ends the file's side is the one that stored
		// has behind what it added.
		assertAllYours("b1\n", "", "b1\n", "\nt2\n", "\n\t\nt2\nz3");
		// Yours begins with the blank line that stands behind the conflict.
		assertAllYours("\nm\n}\n\nz", "\nz", "\nm\n}\n", "x\n", "\nx\nz");
		// The file has its blank line before its side or behind it, at the
		// same cost: what may belong to the conflict is asked about.
		assertAllYours("m\n\nz", "\nz", "m\n", "x\n", "\na\nx\nz");
	}

	// The file has the two lines of its side behind the "}" and the blank
	// line that follow it: what may belong to the conflict is asked about.
	@Test
	public void twoLinesBehindAPairOfLinesAreAsked() {
		assertAllYours("a\nown\n}\n\nb\n}\n", "}\n\nb\n}\n", "a\nown\n",
				"x\ny\n", "a\n}\n\nx\ny\nb\n}\n");
		assertAllYours("a\nown\n\n\nb", "\n\nb", "a\nown\n", "x\ny\n",
				"a\n\n\nx\ny\nb");
	}

	// Two functions change places in the file: front and back each keep
	// another one, and a conflict that takes both asks about half the file.
	@Test
	public void functionsThatChangePlacesDoNotWidenAConflict() {
		String head = function("h", 5);
		String a = function("a", 20);
		String b = function("b", 20);
		String tail = function("t", 5);
		for (String line : new String[]{"\ta7;\n", "\tb7;\n"}) {
			String read = head + a + b + tail;
			int at = read.substring(0, read.indexOf(line)).split("\n").length;
			Document merged = new Document(Text.of(read.replace(line,
					"<<<<<<< yours " + at + ",1\nown;\n=======\n" + line +
							">>>>>>> " + StoredMerge.name("1") + "\n")));
			for (Document.Change change : StoredMerge.merge(merged.text(), "1",
					true, Text.of(read), Text.of(head + b + a + tail), "2")
					.changes()) {
				merged.replace(change.start(), change.start() +
						change.removed().length(), change.inserted());
			}
			Conflicts open = Conflicts.of(merged.text(),
					StoredMerge.name("2"));
			assertEquals(1, open.count());
			// Not more than one function, as comparing from one end asks.
			int asked = open.get(0).end() - open.get(0).start() - 2;
			assertTrue(line + asked, asked <= 20);
		}
	}

	private static String function(String name, int lines) {
		StringBuilder text = new StringBuilder("float " + name + "() {\n");
		for (int i = 0; i < lines - 2; ++i) {
			text.append("\t").append(name).append(i).append(";\n");
		}
		return text.append("}\n").toString();
	}

	// Merge again over one conflict, open since the file had file in place
	// of nothing before read, and take yours.
	private static void assertAllYours(String expected, String read,
			String yours, String file, String stored) {
		int lines = file.split("\n", -1).length - 1;
		Document merged = new Document(Text.of("<<<<<<< yours 0," + lines +
				"\n" + yours + "=======\n" + file + ">>>>>>> " +
				StoredMerge.name("1") + "\n" + read));
		for (Document.Change change : StoredMerge.merge(merged.text(), "1",
				true, Text.of(file + read), Text.of(stored), "2").changes()) {
			merged.replace(change.start(), change.start() +
					change.removed().length(), change.inserted());
		}
		Conflicts open = Conflicts.of(merged.text(), StoredMerge.name("2"));
		open.decide(merged, 0, open.count(), Side.OURS, false);
		assertEquals(expected, merged.text().toString());
	}

	// Though the one below, a deletion, has no place that is known.
	@Test
	public void askedAgainAboveADeletionYoursIsYoursAlone()
			throws IOException {
		conflict("a\n2\n3\n4\nz\n6\n", "mine\n2\n3\n4\nours\n6\n",
				"file\n2\n3\n4\n6\n");
		merge();
		assertEquals(2, conflicts().count());
		write("file\n2\n3\n4\n6\nnew\n");
		refresh();
		merge();
		assertTrue(plain(), plain().startsWith("<<<<<<< yours\nmine\n" +
				"=======\nfile\n>>>>>>> "));
		conflicts().decide(document(), 0, 2, Side.OURS, false);
		assertTrue(text(), text().startsWith("mine\n2\n3\n4\nours\n6\n"));
	}

	// The save came back, so the file is what Redo leads to.
	@Test
	public void redoneAfterASaveThatCameBackItGoesOn() throws IOException {
		conflict("a\n2\nb", "mine\n2\nb", "a\n2\nfile");
		assertNull(choose(Choice.MERGE));
		project.save(false, done -> {
		});
		steps.worker.run();
		document().undo();
		project.persist();
		steps.settle();
		kill(false);
		load();
		document().redo();
		document().replace(0, 0, Text.of("0"));
		assertNull(project.conflict(A));
		save(false);
		assertEquals("0mine\n2\nfile", read());
	}

	// Typed behind the merge, Redo leads there no more.
	@Test
	public void whatNothingLeadsToIsLetGo() throws IOException {
		conflict();
		merge();
		assertEquals(2, reads().length);
		document().undo();
		flush();
		assertEquals(2, reads().length);
		document().replace(0, 0, Text.of("0"));
		flush();
		assertEquals(1, reads().length);
		assertNotNull(project.conflict(A));
		merge();

		// Not while a save of it is on its way.
		conflict("a\n2\nb", "mine\n2\nb", "a\n2\nfile");
		assertNull(choose(Choice.MERGE));
		project.save(false, done -> {
		});
		steps.worker.run();
		document().undo();
		document().replace(0, 0, Text.of("0"));
		project.persist();
		steps.settle();
		refresh();
		assertNotNull(project.conflict(A));
		save(false);
		assertEquals("mine\n2\nfile", read());
		assertEquals(1, reads().length);
	}

	private File[] reads() {
		File[] reads = new File(new File(sessions, id), "history").listFiles(
				(dir, name) -> name.endsWith(".read"));
		return reads != null ? reads : new File[0];
	}

	// What the third button combines, also over the end of the app.
	@Test
	public void theWordsOfAConflictAreThoseOfTheTextBefore()
			throws IOException {
		for (boolean ended : new boolean[]{false, true}) {
			conflict("1\nfloat a = 1.0;\n3\n4\n5\n",
					"1\nfloat b = 1.0;\n3\n4\n5\n",
					"1\nfloat a = 2.0;\n3\n4\nfive\n");
			merge();
			if (ended) {
				flush();
				kill(false);
				load();
			}
			assertEquals(1, project.takenByMerge(A));
			assertEquals("float b = 2.0;\n", project.mergeWords(A).read()
					.reckon(new ConflictWords.Sides(List.of("float b = 1.0;"),
							List.of("float a = 2.0;"))).combined());
			// Asked again nobody can tell what was before.
			write("1\nfloat a = 3.0;\n3\n4\nfive\n");
			refresh();
			merge();
			assertNull(project.mergeWords(A).read()
					.reckon(new ConflictWords.Sides(List.of("float b = 1.0;"),
							List.of("float a = 3.0;"))).combined());
		}
	}

	// Though Undo no longer leads over the merge.
	@Test
	public void theWordsStayWhileAConflictIsOpen() throws IOException {
		conflict("float a = 1.0;\n2\n3\n", "float b = 1.0;\n2\n3\n",
				"float a = 2.0;\n2\n3\n");
		merge();
		document().replace(text().length(), text().length(), Text.of("0"));
		flush();
		shorten(1);
		kill(false);
		load();
		flush();
		assertFalse(document().isCrossable());
		assertEquals("float b = 2.0;\n", project.mergeWords(A).read()
				.reckon(new ConflictWords.Sides(List.of("float b = 1.0;"),
						List.of("float a = 2.0;"))).combined());
	}

	// The step the keyboard has begun would lead back over the merge.
	@Test
	public void inAKeyboardsBatchNothingIsMerged() throws IOException {
		conflict("b", "mine", "file");
		document().beginBatch();
		assertNull(choose(Choice.MERGE));
		assertEquals("mine", text());
		document().replace(0, 0, Text.of("typed\n"));
		document().endBatch();
		document().undo();
		steps.settle();
		assertNotNull(project.conflict(A));
		save(false);
		assertEquals("file", read());
		merge();
		document().undo();
		assertEquals("mine", text());
		assertFalse(document().canUndo());
	}



	@Test
	public void aDamagedMarkIsNoDecision() throws IOException {
		for (boolean begin : new boolean[]{false, true}) {
			conflict("b", "mine", "file");
			merge();
			int at = begin ? 0 : text().length() - 1;
			document().replace(at, at + 1, Text.EMPTY);
			save(false);
			assertEquals("file", read());
			assertNotNull(project.openMerge(A));
			// Nor does another Merge take it for one.
			write("new");
			refresh();
			assertEquals(Said.Kind.CANNOT_MERGE,
					choose(Choice.MERGE).kind());
			document().undo();
			decideAll(Side.OURS);
			choose(Choice.KEEP);
			save(false);
			assertEquals("mine", read());
		}
	}

	// Though only our side has it, and the file changed elsewhere.
	@Test
	public void aMarkLeftOfTheMergeBeforeIsNotTakenForText()
			throws IOException {
		conflict("b\n2\n3\n", "mine\n2\n3\n", "file\n2\n3\n");
		merge();
		document().replace(0, 1, Text.EMPTY);
		String left = text();
		write("file\n2\nnew\n");
		refresh();
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		assertEquals(left, text());
		save(false);
		assertEquals("file\n2\nnew\n", read());
	}

	@Test
	public void whatIsTypedOnTheSideOfTheFileStays() throws IOException {
		for (boolean again : new boolean[]{false, true}) {
			conflict();
			merge();
			if (again) {
				flush();
				kill(false);
				load();
			}
			int at = text().indexOf("theirs");
			document().replace(at, at, Text.of("typed!"));
			write("1\n2\n3\nnew\n5\n");
			refresh();
			merge();
			String name = project.openMerge(A);
			assertEquals("1\n<<<<<<< yours\nmine\n=======\n2\n>>>>>>> " +
					name + "\n3\n<<<<<<< yours\n4\ntyped!theirs\n" +
					"=======\nnew\n>>>>>>> " + name + "\n5\n", plain());
		}
	}

	// Decided in part, or typed in, a mark may be there without the others.
	@Test
	public void anyOfItsMarksSaysThatItIsOpen() {
		for (String line : new String[]{"<<<<<<< yours",
				"<<<<<<< yours 12,3", ">>>>>>> storage 0123456789ab"}) {
			assertTrue(line, StoredMerge.isOpen(new ProjectFiles.Content(
					new byte[0], "1", Text.of("a\n" + line + "\nb\n"))));
		}
		for (String line : new String[]{"<<<<<<< yourself",
				"<<<<<<< yours and theirs", "======="}) {
			assertFalse(line, StoredMerge.isOpen(new ProjectFiles.Content(
					new byte[0], "1", Text.of(line + "\n"))));
		}
	}

	@Test
	public void aLineAsAMarkIsTextWithoutAMerge() throws IOException {
		String line = ">>>>>>> storage 0123456789ab\n<<<<<<< yours\n";
		write(BASE);
		project = open(id);
		load();
		document().replace(0, 0, Text.of(line));
		save(false);
		assertEquals(line + BASE, read());
		assertNull(project.openMerge(A));
	}

	@Test
	public void redoneAfterTheEndOfTheAppItGoesOn() throws IOException {
		conflict();
		merge();
		decide(0, Side.OURS);
		String decided = text();
		document().undo();
		flush();
		kill(false);
		load();
		document().redo();
		steps.settle();
		assertEquals(decided, text());
		decide(0, Side.THEIRS);
		save(false);
		assertEquals("1\nmine\n3\ntheirs\n5\n", read());
	}


	@Test
	public void gitsMergeIsKnownAtOnce() throws IOException {
		gitMerges = true;
		conflict();
		flush();
		kill(false);
		steps.settle();
		assertTrue(project.isMerging(A));
		load();
		assertTrue(project.isMerging(A));
		choose(Choice.KEEP);
		refresh();
		assertTrue(project.isMerging(A));
	}


	@Test
	public void aCharacterAsAByteOrderMarkStays() throws IOException {
		conflict("first\nb", "first\n\uFEFFmine", "first\n\uFEFFfile");
		merge();
		decide(0, Side.OURS);
		assertEquals("first\n\uFEFFmine", text());
		document().undo();
		decide(0, Side.THEIRS);
		assertEquals("first\n\uFEFFfile", text());
	}

	@Test
	public void marksThatArePastedAreNoMerge() throws IOException {
		conflict();
		merge();
		String merged = text();
		document().replace(0, 0, Text.of(merged));
		document().undo();
		steps.settle();
		assertEquals(merged, text());
		assertNull(project.conflict(A));
	}

	@Test
	public void gitsMergeIsSeenAlsoWhereTheFileIsTheSame()
			throws IOException {
		conflict();
		merge();
		gitMerges = true;
		refresh();
		assertTrue(project.isMerging(A));
		gitMerges = false;
		refresh();
		assertFalse(project.isMerging(A));
	}

	@Test
	public void withoutMemoryToMergeTheBarStays() throws IOException {
		conflict();
		noMemory = true;
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		noMemory = false;
		assertEquals(MINE, text());
		assertNull(choose(Choice.RELOAD));
		assertEquals(THEIRS, text());
	}

	// It is not read whole after each key, and never told wrong.
	@Test
	public void marksAreFoundWhateverIsTyped() throws IOException {
		conflict();
		merge();
		String name = project.openMerge(A);
		String mark = ">>>>>>> " + name;
		Random random = new Random(7);
		int open = 0;
		int steps = 0;
		for (int i = 0; i < 3000; ++i) {
			Document document = document();
			int state = document.state();
			int length = document.text().length();
			int from = random.nextInt(length + 1);
			int to = Math.min(length, from + random.nextInt(4));
			int cut = random.nextInt(mark.length());
			int what = random.nextInt(9);
			switch (what) {
				case 0 -> {
					// Never past the merge.
					if (steps > 0) {
						document.undo();
						--steps;
					}
				}
				case 1 -> {
					steps += document.canRedo() ? 1 : 0;
					document.redo();
				}
				case 2 -> document.replace(from, to, Text.of("\n"));
				case 3 -> document.replace(from, from, Text.of("\n" +
						(random.nextBoolean() ? mark : StoredMerge.BEGIN) +
						"\n"));
				case 4 -> {
					document.beginBatch();
					document.replace(from, from,
							Text.of("\n" + mark.substring(0, cut)));
					document.replace(from + 1 + cut, from + 1 + cut,
							Text.of(mark.substring(cut) + "\n"));
					document.endBatch();
				}
				case 5, 6 -> document.replace(0, length, Text.of(MINE));
				default -> document.replace(from, to, Text.EMPTY);
			}
			steps += what > 1 && document.state() != state ? 1 : 0;
			String found = StoredMerge.open(document.text(), name);
			assertEquals(found, project.openMerge(A));
			open += found != null ? 1 : 0;
		}
		assertTrue("" + open, open > 100 && open < 2900);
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

	// Keep my edits writes only the header of a journal then.
	@Test
	public void keptWhileNotInMemoryTheMarksAreNotWritten()
			throws IOException {
		conflict();
		merge();
		kill(false);
		String again = "1\n2\n3\nagain\n5\n";
		write(again);
		refresh();
		assertNull(document());
		assertNull(choose(Choice.KEEP));
		assertNull(project.conflict(A));
		save(false);
		assertEquals(again, read());

		kill(false);
		load();
		assertNotNull(project.openMerge(A));
		save(false);
		assertEquals(again, read());
		decideAll(Side.OURS);
		save(false);
		assertEquals(MINE, read());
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
		assertNull(choose(Choice.MERGE));
		assertEquals("second\n" + MINE, text());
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
		conflict("1\n2\n3\n4\n5\n", MINE + marks, THEIRS);
		assertNull(choose(Choice.MERGE));
		assertEquals("1\nmine\n3\ntheirs\n5\n" + marks, text());
		conflict("b", marks, THEIRS);
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		assertEquals(marks, text());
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
		gitMerges = true;
		conflict();
		assertTrue(project.isMerging(A));
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		assertEquals(MINE, text());
		gitMerges = false;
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
		List<Document.Change> changes = StoredMerge.merge(Text.of(mine), null,
				false, null, Text.of(theirs), "r").changes();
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
					StoredMerge.name("r"));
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
		conflict("b\n" + large + "b\n", "mine\n" + large,
				large + "theirs\n");
		merge();
		assertEquals(2, conflicts().count());
		decide(0, Side.OURS);
		decide(0, Side.THEIRS);
		undoAll();
		assertEquals(2, conflicts().count());
		document().redo();
		document().redo();
		save(false);
		assertEquals("mine\n" + large + "theirs\n", read());

		conflict(BASE, large.toString(), large.toString().replace(";", ","));
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		assertEquals(large.toString(), text());
		assertNotNull(project.conflict(A));
	}

	@Test
	public void theTypedTextChosenIsNoWayBackOverTheMerge()
			throws IOException {
		for (boolean saved : new boolean[]{false, true}) {
			conflict("b", "mine", "file");
			merge();
			String merged = text();
			decide(0, Side.OURS);
			if (saved) {
				save(false);
			}
			flush();
			kill(false);
			load();
			assertEquals("mine", text());
			undoAll();
			assertEquals(merged, text());
			save(false);
			assertEquals(saved ? "mine" : "file", read());
		}
	}

	@Test
	public void sidesThatAreAlikeAreToldByTheirConflict()
			throws IOException {
		conflict("b\nsame\nb", "m1\nsame\nm2", "f1\nsame\nf2");
		merge();
		int at = text().indexOf("f1");
		document().replace(at, at + 2, Text.of("f2"));
		write("new");
		refresh();
		merge();
		assertTrue(text(), text().startsWith(
				"<<<<<<< yours 0,1\nm1\nf2\nsame\nm2\n=======\nnew\n"));
	}

	// Its name is known as long as Undo may bring a mark back.
	@Test
	public void aShortenedHistoryStillKnowsTheMarks() throws IOException {
		for (boolean saved : new boolean[]{true, false}) {
			StringBuilder mine = new StringBuilder();
			StringBuilder theirs = new StringBuilder();
			StringBuilder base = new StringBuilder();
			for (int i = 0; i < 1000; ++i) {
				mine.append("m\ns").append(i).append('\n');
				theirs.append("f\ns").append(i).append('\n');
				base.append("b\ns").append(i).append('\n');
			}
			conflict(base.toString(), mine.toString(), theirs.toString());
			merge();
			assertEquals(1000, conflicts().count());
			for (int i = 0; i < 1000; ++i) {
				decide(0, Side.THEIRS);
			}
			// The first decision goes.
			document().replace(0, 0, Text.of("0"));
			if (saved) {
				save(false);
			}
			String disk = read();
			flush();
			kill(false);
			load();
			undoAll();
			assertTrue(text().contains("<<<<<<<"));
			save(false);
			assertEquals(disk, read());
		}
	}

	@Test
	public void anEmptyFileIsMerged() throws IOException {
		conflict("b", "mine", "");
		merge();
		decide(0, Side.THEIRS);
		assertEquals("", text());
		undoAll();
		save(false);
		assertEquals("", read());
	}

	@Test
	public void aJournalOfBeforeIsRead() throws IOException {
		// One of before merges, and one of before the text last read was kept.
		journalWithout(78);
		journalWithout(75);
	}

	private void journalWithout(int older) throws IOException {
		conflict("b", "mine", "file");
		File journal = new ProjectSessions(sessions).journal(id).file(A);
		byte[] all = Files.readAllBytes(journal.toPath());
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(all));
				DataOutputStream out = new DataOutputStream(
						new FileOutputStream(journal))) {
			out.writeInt(in.readInt());
			byte[] header = Journal.readBlock(in, all.length);
			Journal.writeBlock(out, Arrays.copyOf(header,
					header.length - older));
			byte[] rest = new byte[in.available()];
			in.readFully(rest);
			out.write(rest);
		}
		kill(false);
		load();
		assertEquals("mine", text());
		assertNotNull(project.conflict(A));
		merge();
	}

	@Test
	public void aDamagedJournalOfAMergeIsTold() throws IOException {
		conflict("b", "mine", "file");
		merge();
		flush();
		File journal = new ProjectSessions(sessions).journal(id).file(A);
		byte[] all = Files.readAllBytes(journal.toPath());
		all[10] ^= 1;
		Files.write(journal.toPath(), all);
		kill(false);
		load();
		assertTrue(project.damaged(A));
		undoAll();
		save(false);
		assertEquals("file", read());
	}

	@Test
	public void aStepOfAnActionIsNoWayBackEither() throws IOException {
		conflict("b", "mine", "file");
		Document.Link link = new Document.Link() {
		};
		linked(link, "linked");
		merge();
		String merged = text();
		document().undoLinked(link);
		assertEquals(merged, text());
		linked(link, "later");
		flush();
		document().undoLinked(link);
		assertEquals(merged, text());
		flush();
		kill(false);
		load();
		undoAll();
		assertEquals(merged, text());
		save(false);
		assertEquals("file", read());
	}

	private void linked(Document.Link link, String text) {
		document().beginBatch();
		document().replace(0, 0, Text.of(text));
		document().link(link);
		document().endBatch();
	}

	@Test
	public void undoOfAReloadLeadsToTheMarksAndNoFurther()
			throws IOException {
		for (boolean lost : new boolean[]{false, true}) {
			conflict("b", "mine", "file");
			merge();
			String merged = text();
			write("new");
			refresh();
			choose(Choice.RELOAD);
			assertEquals(1, asides());
			flush();
			kill(lost);
			load();
			assertEquals("new", text());
			undoAll();
			assertEquals(merged, text());
			assertNotNull(project.openMerge(A));
			save(false);
			assertEquals("new", read());
		}
	}

	// One put aside before the merge, as if it could not be deleted.
	@Test
	public void whatWasPutAsideBeforeIsNoWayBack() throws IOException {
		conflict("b", "mine", "file");
		choose(Choice.RELOAD);
		File folder = new ProjectSessions(sessions).journal(id).file(A)
				.getParentFile();
		File aside = folder.listFiles((dir, name) ->
				name.endsWith(".replaced"))[0];
		byte[] bytes = Files.readAllBytes(aside.toPath());
		document().replace(0, 4, Text.of("typed"));
		flush();
		write("new");
		refresh();
		merge();
		String merged = text();
		flush();
		assertEquals(0, asides());
		Files.write(aside.toPath(), bytes);
		kill(true);
		load();
		undoAll();
		assertEquals(merged, text());
	}

	@Test
	public void renamedAndEndedItGoesOn() throws IOException {
		conflict("b", "mine", "file");
		merge();
		String merged = text();
		decide(0, Side.OURS);
		ProjectPath to = ProjectPath.of("b.glsl");
		project.rename(A, to, moved -> {
		});
		steps.settle();
		flush();
		kill(false);
		project.load(to, ProjectStore.UNKNOWN, said -> assertNull(said));
		steps.settle();
		project.show(to);
		Document document = project.document(to);
		assertEquals("mine", document.text().toString());
		undoAll(document);
		assertEquals(merged, document.text().toString());
		assertNotNull(project.openMerge(to));
		save(false);
		assertEquals("file", new String(Files.readAllBytes(
				new File(root, "b.glsl").toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void tooManyLinesAreNotMergedAlsoWhereNoneStandsForThem()
			throws IOException {
		conflict("b", "a", "a" + "\nx".repeat(5000));
		assertEquals(Said.Kind.CANNOT_MERGE, choose(Choice.MERGE).kind());
		conflict("b", "a", "a" + "\nx".repeat(3000));
		merge();
	}

	@Test
	public void endedBeforeTheHistoryIsKeptTheDecisionStays()
			throws IOException {
		conflict("b", "mine", "file");
		merge();
		decide(0, Side.BOTH);
		project.flush(() -> {
		});
		steps.worker.step();
		kill(false);
		load();
		assertEquals("mine\nfile", text());
		assertFalse(document().canUndo());
	}

	@Test
	public void endedAtAnyStepOfASaveNoMarksAreWritten()
			throws IOException {
		boolean over = false;
		for (int at = 0; !over; ++at) {
			conflict("b", "mine", "file");
			merge();
			String merged = text();
			decide(0, Side.BOTH);
			project.save(false, done -> {
			});
			for (int i = 0; i < at && !over; ++i) {
				over = !steps.worker.step() && !steps.main.step();
			}
			kill(false);
			load();
			String disk = read();
			undoAll();
			if (text().contains("<<<<<<<")) {
				assertEquals(merged, text());
				save(false);
				assertEquals("ended after " + at, disk, read());
			}
		}
	}

	@Test
	public void aTypedByteOrderMarkStaysInTheFirstConflict()
			throws IOException {
		conflict("b", "mine", "file");
		merge();
		int start = text().indexOf("file");
		document().replace(start, start, Text.of("\uFEFF"));
		decide(0, Side.BOTH);
		save(false);
		assertEquals("mine\n\uFEFFfile", read());
	}

	@Test
	public void deletedKeptAndThereAgainItIsNotWrittenOver()
			throws IOException {
		conflict("b", "mine", "file");
		merge();
		assertTrue(file().delete());
		refresh();
		choose(Choice.KEEP);
		write("new");
		decide(0, Side.OURS);
		save(false);
		assertEquals("new", read());
	}

	/**
	 * Whatever is done in whatever order, also while the worker is at it
	 * and over the end of the process: a save writes only over a version
	 * its text was merged with, or that the user gave up by Reload or Keep;
	 * and in the end the text can be saved.
	 */
	@Test
	public void noOrderWritesOverWhatWasNotSeen() throws IOException {
		for (int seed = 0; seed < 200; ++seed) {
			new Sequence(seed).run();
		}
	}

	private final class Sequence {
		private final Random random;
		private final StringBuilder told = new StringBuilder();
		// The other app's versions in each text, and those given up.
		private final Map<String, Set<String>> known = new HashMap<>();
		private final Set<String> given = new HashSet<>();
		private String disk;
		private int written;

		Sequence(int seed) {
			random = new Random(seed);
			told.append(seed).append(':');
		}

		void run() throws IOException {
			conflict();
			disk = read();
			known.put(null, Set.of());
			known.put(BASE, Set.of());
			known.put(MINE, Set.of());
			known.put(disk, Set.of(disk));
			for (int i = 0; i < 25; ++i) {
				act();
				if (random.nextInt(3) > 0) {
					settle();
				} else {
					for (int n = random.nextInt(4); n-- > 0; ) {
						step();
					}
				}
			}
			settle();
			look();
			if (project.conflict(A) != null) {
				giveUp();
				choose(Choice.KEEP);
			}
			while (project.openMerge(A) != null) {
				int before = text().length();
				change(() -> StoredMergeTest.this.decide(0, Side.OURS));
				assertTrue(told.toString(), text().length() < before);
			}
			project.save(false, done -> {
			});
			settle();
			if (disk != null || !project.unsaved().isEmpty()) {
				assertEquals(told.toString(), text(), read());
			}
		}

		private void act() throws IOException {
			shown();
			String text = text();
			int what = random.nextInt(15);
			told.append(' ').append(what);
			switch (what) {
				case 0 -> {
					String[] lines = (disk != null ? disk : BASE).split("\n", -1);
					lines[random.nextInt(lines.length)] =
							"theirs " + ++written;
					disk = String.join("\n", lines);
					write(disk);
					known.put(disk, Set.of(disk));
				}
				case 1 -> change(() -> document().replace(0, 0,
						Text.of("typed " + ++written + "\n")));
				case 2, 3 -> document().undo();
				case 4 -> document().redo();
				case 5, 6 -> {
					if (project.openMerge(A) != null &&
							conflicts().count() > 0) {
						change(() -> conflicts().decide(document(), 0, 1,
								random.nextBoolean() ? Side.OURS
										: Side.THEIRS, false));
					}
				}
				case 7 -> {
					settle();
					look();
					text = text();
					String over = disk;
					if (disk != null && project.conflict(A) != null &&
							choose(Choice.MERGE) == null) {
						Set<String> both = new HashSet<>(known.get(text));
						both.addAll(known.get(over));
						known.merge(text(), both, Sequence::both);
					}
				}
				case 8 -> {
					settle();
					look();
					if (project.conflict(A) != null) {
						giveUp();
						choose(random.nextBoolean() ? Choice.KEEP
								: Choice.RELOAD);
					}
				}
				case 9 -> project.save(random.nextBoolean(), done -> {
				});
				case 12 -> {
					// It comes while the keyboard has a batch open.
					settle();
					look();
					document().beginBatch();
					if (project.conflict(A) != null) {
						choose(Choice.MERGE);
					}
					change(() -> document().replace(0, 0,
							Text.of("typed " + ++written + "\n")));
					document().endBatch();
				}
				case 11 -> {
					document().beginBatch();
					for (int n = random.nextInt(4); n-- > 0; ) {
						document().undo();
					}
					for (int n = random.nextInt(3); n-- > 0; ) {
						document().redo();
					}
					document().endBatch();
				}
				case 10 -> {
					Files.deleteIfExists(file().toPath());
					disk = null;
				}
				default -> {
					settle();
					if (disk == null) {
						// Without unsaved text there is nothing to open.
						return;
					}
					flush();
					if (random.nextInt(3) == 0) {
						shorten(random.nextInt(3));
					}
					kill(random.nextBoolean());
					look();
					load();
				}
			}
		}

		private void change(Runnable edit) {
			Set<String> before = known.get(text());
			assertNotNull(told + " / " + text(), before);
			edit.run();
			known.merge(text(), before, Sequence::both);
		}

		private static Set<String> both(Set<String> one, Set<String> two) {
			Set<String> both = new HashSet<>(one);
			both.addAll(two);
			return both;
		}

		private void giveUp() {
			given.addAll(known.get(disk));
		}

		private void look() throws IOException {
			project.refresh(done -> {
			});
			settle();
		}

		private void settle() throws IOException {
			while (step()) {
			}
		}

		private boolean step() throws IOException {
			boolean more = steps.worker.step() || steps.main.step();
			String now = file().exists() ? read() : null;
			if (!Objects.equals(now, disk)) {
				Set<String> lost = new HashSet<>(known.get(disk));
				lost.removeAll(given);
				assertNotNull(told + " / " + now, known.get(now));
				lost.removeAll(known.get(now));
				assertTrue(told + "\nwrote\n" + now + "\nover\n" + disk,
						lost.isEmpty());
				disk = now;
			}
			shown();
			return more;
		}

		// Without unsaved text it takes the stored one, as by Reload.
		private void shown() {
			if (document() != null && !document().isModified() &&
					text().equals(disk)) {
				giveUp();
			}
		}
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
						method.getName().equals("isMerging")
								? isMerging()
								: method.invoke(files, args));
		return OpenProject.open(id, merging, null, null, new ProjectSessions(sessions), steps.worker,
				steps.main, steps.timers, OpenProject.MAX_BUDGET, null);
	}

	private boolean isMerging() {
		if (noMemory) {
			throw new OutOfMemoryError();
		}
		return gitMerges;
	}

	// As where the oldest steps were dropped.
	private void shorten(int count) {
		Histories histories = new Histories(new File(new File(sessions, id),
				"history"));
		String hash = Histories.hash(document().text());
		Histories.Kept kept = histories.find(A, hash);
		if (kept != null) {
			Document.History all = kept.history();
			int steps = all.undo().size();
			histories.write(A, hash, new Histories.Kept(new Document.History(
					all.undo().subList(Math.max(0, steps - count), steps),
					all.redo(), all.revision(), all.state(), all.selection(),
					all.behind()), kept.merged(), kept.now(), kept.other()));
		}
	}

	// What reloads replaced, in the session's folder.
	private int asides() {
		File[] asides = new ProjectSessions(sessions).journal(id).file(A)
				.getParentFile().listFiles((dir, name) ->
						name.endsWith(".replaced"));
		return asides != null ? asides.length : 0;
	}

	// To what the merge gave: behind it is the text as typed.
	private void undoAll() {
		undoAll(document());
		steps.settle();
	}

	private static void undoAll(Document document) {
		while (document.canUndo()) {
			document.undo();
			if (document.isBehind()) {
				document.redo();
				return;
			}
		}
	}

	// Without where the file's lines are.
	private String plain() {
		return text().replaceAll("(?m)^<<<<<<< yours \\d+,\\d+$",
				"<<<<<<< yours");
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
		project.load(A, ProjectStore.UNKNOWN, said -> {
			problem[0] = said;
			// Later a large one would have left memory again.
			project.show(A);
		});
		steps.settle();
		assertNull(problem[0]);
	}

	private void merge() {
		assertNull(choose(Choice.MERGE));
		assertNotNull(project.openMerge(A));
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
				project.openMerge(A));
	}

	private void decideAll(Side side) {
		while (project.openMerge(A) != null) {
			decide(0, side);
		}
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

	private String built() {
		OpenProject.Build[] build = {null};
		project.prepare(BuiltinNames.ALL, done -> build[0] = done);
		steps.settle();
		return new String(build[0].preparation().files().get(A).bytes(),
				StandardCharsets.UTF_8);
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
