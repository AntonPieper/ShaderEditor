package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.RoomKept;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.FileTexts.Opened;
import de.markusfisch.android.shadereditor.project.FileTexts.Opening;
import de.markusfisch.android.shadereditor.project.FileTexts.Save;
import de.markusfisch.android.shadereditor.project.FileTexts.Unopened;
import de.markusfisch.android.shadereditor.project.OpenProject.Conflict;
import de.markusfisch.android.shadereditor.project.OpenProject.Failed;
import de.markusfisch.android.shadereditor.project.OpenProject.Saved;

public class FileTextsTest {
	private static final ProjectPath MAIN = ProjectManifest.MAIN;

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Queue worker = new Queue();
	private final Queue main = new Queue();
	private final List<Save> saves = new ArrayList<>();
	private File drafts;
	private Document document;
	// The revision the document's text came from.
	private String base;
	private MemoryProjectFiles store;
	private FileTexts texts;

	@Before
	public void setUp() {
		drafts = new File(temp.getRoot(), "drafts");
		store = new MemoryProjectFiles();
		store.writable = true;
	}

	@Test
	public void opensEveryLineEndAndSavesLineFeeds() {
		store.put("main.frag", "﻿a\r\nb\rc\nd");
		document = new Document(opened(MAIN, ProjectStore.UNKNOWN));
		assertEquals("a\nb\nc\nd", document.text().toString());
		assertEquals(4, document.text().lineCount());

		document.replace(0, 1, Text.of("A"));
		save(document);
		assertTrue(saves.get(0).outcome() instanceof Saved);
		assertEquals("A\nb\nc\nd", store.text("main.frag"));
	}

	// Git would show every line of it as changed.
	@Test
	public void aFileOfWindowsKeepsItsLineEnds() {
		store.put("main.frag", "a\r\nb\r\nc");
		document = new Document(opened(MAIN, ProjectStore.UNKNOWN));
		document.replace(0, 1, Text.of("A\nB"));
		save(document);
		assertEquals("A\r\nB\r\nb\r\nc", store.text("main.frag"));
	}

	// Whatever ends Git's marks and the other side have.
	@Test
	public void aConflictIsSavedWithTheEndsOfThisSide() {
		String marks = "<<<<<<< HEAD\nhere\r\n=======\nthere\n%s" +
				">>>>>>> 1a2b\n";
		store.put("main.frag", "one\r\n" + marks.formatted("x\n".repeat(9)));
		document = new Document(opened(MAIN, ProjectStore.UNKNOWN));
		document.replace(0, document.text().length(), Text.of("one\nhere\n"));
		save(document);
		assertEquals("one\r\nhere\r\n", store.text("main.frag"));

		store.put("main.frag", "one\n" + marks.replace("\r", "").formatted(
				"x\r\n".repeat(9)));
		document = new Document(opened(MAIN, ProjectStore.UNKNOWN));
		document.replace(0, document.text().length(), Text.of("one\nx\n"));
		save(document);
		assertEquals("one\nx\n", store.text("main.frag"));
	}

	// As a text that only shows one, or half of one, has no other side.
	@Test
	public void behindAMarkWithoutItsEndLinesCountAgain() throws IOException {
		LineEnds ends = new LineEnds();
		ends.write("<<<<<<< a\n=======\nb\r\nc\r\n".getBytes());
		assertTrue(ends.withCr());
	}

	@Test
	public void whatCannotBeReadIsNotSavedWithOtherEnds() {
		store = new MemoryProjectFiles() {
			@Override
			public boolean endsWithCr(ProjectPath path) throws IOException {
				throw new IOException("no room");
			}
		};
		store.writable = true;
		store.put("main.frag", "a\r\nb");
		document = new Document(opened(MAIN, ProjectStore.UNKNOWN));
		document.replace(0, 1, Text.of("A"));
		save(document);
		assertEquals("no room", ((OpenProject.Failed) saves.get(0).outcome())
				.reason());
		assertEquals("a\r\nb", store.text("main.frag"));
	}

	@Test
	public void refusesFileOverLimitWithoutReadingIt() {
		store.put("main.frag", new byte[(int) Document.MAX_BYTES + 1]);
		Opening opening = open(MAIN, Document.MAX_BYTES + 1);
		assertEquals("main.frag is larger than 16 MiB",
				((Unopened) opening).reason().english());
		assertEquals(0, store.reads);

		opening = open(MAIN, ProjectStore.UNKNOWN);
		assertTrue(opening instanceof Unopened);
		assertEquals(1, store.reads);
	}

	@Test
	public void saveWritesTextCapturedBeforeLaterEdit() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		document.replace(3, 3, Text.of(" two"));
		texts.save(MAIN, document.text(), document.state(), base,
				this::saved);
		document.replace(7, 7, Text.of(" three"));
		worker.run();
		main.run();

		assertEquals("one two", store.text("main.frag"));
		assertTrue(document.isModified());
	}

	@Test
	public void undoBackToSavedTextIsUnmodified() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		document.replace(3, 3, Text.of(" two"));
		texts.save(MAIN, document.text(), document.state(), base,
				this::saved);
		document.replace(7, 7, Text.of(" three"));
		worker.run();
		main.run();

		document.undo();
		assertFalse(document.isModified());
	}

	@Test
	public void failedSaveKeepsDocumentModifiedAndSaysWhy() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		document.replace(3, 3, Text.of(" two"));
		store.failure = "the disk is full";
		save(document);

		assertEquals(new Failed("the disk is full"), saves.get(0).outcome());
		assertTrue(document.isModified());
		assertEquals("one", store.text("main.frag"));
	}

	@Test
	public void changeElsewhereIsAConflictThatKeepsTheText() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		document.replace(3, 3, Text.of(" two"));
		store.put("main.frag", "elsewhere");
		save(document);

		assertTrue(saves.get(0).outcome() instanceof Conflict);
		assertEquals(store.read(MAIN).revision(),
				saves.get(0).found().revision());
		assertTrue(document.isModified());
		assertEquals("elsewhere", store.text("main.frag"));
	}

	@Test
	public void journalIsReopenedAsUnsavedTextAndStaysForMainToRemove() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		document.replace(3, 3, Text.of("\r\ntwo"));
		assertTrue(new Journal(drafts).own().snapshot(new Journal.Header(MAIN,
				base, false, null), 4, document.text()));

		texts = null;
		Opened opened = (Opened) open(MAIN, 3);
		assertTrue(opened.unsaved());
		assertEquals(4, opened.journal());
		assertEquals(base, opened.revision());
		assertEquals("one\ntwo", opened.text().toString());
		assertEquals(2, opened.text().lineCount());

		texts.save(MAIN, null, -1, base, this::saved);
		worker.run();
		main.run();
		assertTrue(saves.get(0).outcome() instanceof Saved);
		assertEquals("one\ntwo", store.text("main.frag"));
		assertEquals("one\ntwo", new Journal(drafts).read(MAIN).text()
				.toString());
	}

	@Test
	public void savingLargeTextWritesBoundedChunks() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 500_000; ++i) {
			sb.append("float v").append(i).append(" = 1.0;\n");
		}
		Text text = Text.of(sb);
		assertEquals(500_001, text.lineCount());
		texts = new FileTexts(store, new Journal(drafts).own(), histories(),
				worker, main);
		texts.save(MAIN, text, 0, null, this::saved);
		worker.run();
		main.run();

		assertTrue(saves.get(0).outcome() instanceof Saved);
		assertTrue("largest chunk " + store.largestChunk,
				store.largestChunk <= 64 * 1024);
		assertEquals(sb.toString(), store.text("main.frag"));
	}

	@Test
	public void rereadGivesAChangedFileThatSavesOverItsRevision() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		assertEquals(FileTexts.Found.SAME, reread(MAIN).found());
		store.put("main.frag", "two");

		FileTexts.Checked changed = reread(MAIN);

		assertEquals(FileTexts.Found.CHANGED, changed.found());
		assertEquals("two", changed.text().toString());
		base = changed.revision();
		assertEquals(FileTexts.Found.SAME, reread(MAIN).found());
		document.replace(0, 3, Text.of("three"));
		save(document);
		assertTrue(saves.get(0).outcome() instanceof Saved);
		assertEquals("three", store.text("main.frag"));
	}

	@Test
	public void opensAndChecksAFileOfUnknownSizeWithinTheLimit() {
		// A file of 64 MiB that a store reads as a stream.
		long size = 64L * 1024 * 1024;
		long[] handed = {0};
		ProjectStore huge = new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				throw new AssertionError("read all " + size + " bytes");
			}

			@Override
			public Read read(ProjectPath path, long limit) {
				// It stops after limit bytes and one buffer.
				handed[0] += Math.min(size, limit + 8192);
				assertTrue(limit < size);
				return new ProjectFiles.Failed(ProjectFiles.TOO_LARGE);
			}
		};
		texts = new FileTexts(huge, new Journal(drafts).own(), histories(),
				worker, main);

		assertTrue(open(MAIN, ProjectStore.UNKNOWN) instanceof Unopened);
		assertEquals(FileTexts.Found.TOO_LARGE, reread(MAIN).found());
		assertTrue("handed out " + handed[0],
				handed[0] <= 2 * (Document.MAX_BYTES + 8192));
	}

	@Test
	public void rereadTellsAFileThatIsNotTextAnymore() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		store.put("main.frag", new byte[]{0});

		assertEquals(FileTexts.Found.NOT_TEXT, reread(MAIN).found());
	}

	// That it cannot be compared now is no conflict.
	@Test
	public void aTextThereIsNoRoomToCompareIsNoConflict() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		document.replace(0, 3, Text.of("mine"));
		store.put("main.frag", "\n".repeat(1 << 16));
		FileTexts.Checked[] checked = {null};

		texts.compare(MAIN, base, document.text(), c -> checked[0] = c);
		RoomKept.none(worker::run);
		main.run();

		assertEquals(FileTexts.Found.UNAVAILABLE, checked[0].found());
	}

	@Test
	public void rereadWithoutTakingItsRevisionKeepsTheConflict() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		store.put("main.frag", "two");
		assertEquals("two", reread(MAIN).text().toString());

		document.replace(0, 3, Text.of("mine"));
		save(document);

		assertTrue(saves.get(0).outcome() instanceof Conflict);
		assertEquals("two", store.text("main.frag"));
	}

	@Test
	public void compareTellsWhenStorageHoldsExactlyTheUnsavedText() {
		store.put("main.frag", "one");
		document = new Document(opened(MAIN, 3));
		document.replace(0, 3, Text.of("mine\n\u00e9"));
		store.put("main.frag", "theirs");
		FileTexts.Checked[] checked = {null};

		texts.compare(MAIN, base, document.text(), c -> checked[0] = c);
		worker.run();
		main.run();
		assertEquals(FileTexts.Found.CHANGED, checked[0].found());
		assertFalse(checked[0].equal());

		store.put("main.frag", "mine\n\u00e9");
		texts.compare(MAIN, base, document.text(), c -> checked[0] = c);
		worker.run();
		main.run();
		assertTrue(checked[0].equal());
		assertEquals(store.read(MAIN).revision(), checked[0].revision());
	}

	@Test
	public void aFileHoldsATextWhenOpeningItGivesThatText() {
		byte[] windows = "\uFEFFa\r\nb\u00a0c".getBytes(
				java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(FileTexts.holds(windows, Text.of("a\nb c")));
		assertFalse(FileTexts.holds(windows, Text.of("a\nb c\n")));
		// Written, each of these is the '?' the file holds; none is it.
		byte[] mark = "?".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(FileTexts.holds(mark, Text.of("?")));
		assertFalse(FileTexts.holds(mark, Text.of("\uD800")));
		assertFalse(FileTexts.holds(mark, Text.of("\uDC00")));
	}

	@Test
	public void aTextIsStorableExactlyWhenWritingAndOpeningGivesItBack()
			throws java.io.IOException {
		for (String text : List.of("", "plain\n", "\uD83D\uDE00 pair",
				"\uD800", "a\uDC00", "\uDC00\uD800", "a\u0000b",
				"\uFEFFstart", "inside\uFEFF", "one\n\ntwo\uD83D")) {
			Text typed = Text.of(text);
			java.io.ByteArrayOutputStream out =
					new java.io.ByteArrayOutputStream();
			TextBytes.write(typed, out);
			assertEquals(text, FileTexts.holds(out.toByteArray(), typed),
					FileTexts.unstorable(typed) == null);
		}
		assertTrue(FileTexts.unstorable(Text.of("ok\nbad \uD800"))
				.english().contains("line 2"));
	}

	@Test
	public void reloadPutsTheJournalAsideOnlyWhenItHoldsTheWriteNamed() {
		store.put("main.frag", "stored");
		document = new Document(opened(MAIN, 6));
		document.replace(0, 6, Text.of("mine"));
		Journal journal = new Journal(drafts).own();
		texts = new FileTexts(store, journal, histories(), worker, main);
		assertTrue(journal.snapshot(new Journal.Header(MAIN, base, false,
				null), 1, document.text()));
		List<Integer> aside = new ArrayList<>();

		// Not the write the journal holds; then a file that changed
		// again; then as asked.
		texts.reload(MAIN, 2, false, null, null, null,
				reloaded -> aside.add(reloaded.aside()));
		texts.reload(MAIN, 1, true, "another", null, null,
				reloaded -> aside.add(reloaded.aside()));
		worker.run();
		main.run();
		assertEquals(List.of(-1, -1), aside);
		assertEquals("mine", journal.read(MAIN).text().toString());
		texts.reload(MAIN, 1, true, base, null, null,
				reloaded -> aside.add(reloaded.aside()));
		worker.run();
		main.run();

		assertEquals(List.of(-1, -1, 1), aside);
		assertNull(journal.read(MAIN));
		// Opened again, undo leads to the text, without any history.
		Opened opened = (Opened) open(MAIN, 6);
		assertEquals("stored", opened.text().toString());
		assertFalse(opened.document().isModified());
		assertEquals(1, opened.replaced().size());
		opened.document().undo();
		assertEquals("mine", opened.text().toString());
		assertEquals(opened.replaced().get(0).state(),
				opened.document().state());
		assertTrue(opened.document().isModified());
	}

	@Test
	public void aHistoryThatLeadsToWhatAReloadReplacedIsTaken() {
		store.put("main.frag", "stored");
		document = new Document(opened(MAIN, 6));
		document.replace(0, 6, Text.of("first"));
		document.replace(0, 5, Text.of("mine"));
		Journal journal = new Journal(drafts).own();
		Histories histories = histories();
		texts = new FileTexts(store, journal, histories, worker, main);
		assertTrue(journal.snapshot(new Journal.Header(MAIN, base, false,
				null), 1, document.text()));
		assertEquals(1, journal.putAside(MAIN, 1));
		int state = document.state();
		document.replace(0, 4, Text.of("stored"));
		assertTrue(histories.write(MAIN, Histories.hash(document.text()),
				new Histories.Kept(document.history(), null)));

		Opened opened = (Opened) open(MAIN, 6);

		// Every step of it, and the state the text is found at.
		assertEquals(List.of(new FileRecord.Replaced(1, state)),
				opened.replaced());
		opened.document().undo();
		assertEquals("mine", opened.text().toString());
		opened.document().undo();
		assertEquals("first", opened.text().toString());

		// One that does not lead there gives way to a step that does.
		document = new Document(Text.of("stored"));
		document.replace(0, 6, Text.of("other"));
		document.replace(0, 5, Text.of("stored"));
		assertTrue(histories.write(MAIN, Histories.hash(document.text()),
				new Histories.Kept(document.history(), null)));
		opened = (Opened) open(MAIN, 6);
		opened.document().undo();
		assertEquals("mine", opened.text().toString());
		assertFalse(opened.document().canUndo());
	}

	private Histories histories() {
		return new Histories(new File(temp.getRoot(), "history"));
	}

	private FileTexts.Checked reread(ProjectPath path) {
		FileTexts.Checked[] changed = {null};
		texts.reread(path, base, result -> changed[0] = result);
		worker.run();
		main.run();
		return changed[0];
	}

	private Text opened(ProjectPath path, long size) {
		Opened opened = (Opened) open(path, size);
		base = opened.revision();
		return opened.text();
	}

	private Opening open(ProjectPath path, long size) {
		if (texts == null) {
			texts = new FileTexts(store, new Journal(drafts).own(), histories(),
				worker, main);
		}
		Opening[] opening = new Opening[1];
		texts.open(path, size, result -> opening[0] = result);
		worker.run();
		assertNull(opening[0]);
		main.run();
		return opening[0];
	}

	private void save(Document document) {
		texts.save(MAIN, document.text(), document.state(), base,
				this::saved);
		worker.run();
		main.run();
	}

	// What the editor does with a finished save, on the main thread.
	private void saved(Save save) {
		saves.add(save);
		if (document != null && save.outcome() instanceof Saved) {
			document.markSaved(save.state());
		}
	}

	private static final class Queue implements Executor {
		private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();

		@Override
		public void execute(Runnable task) {
			tasks.add(task);
		}

		void run() {
			for (Runnable task; (task = tasks.poll()) != null; ) {
				task.run();
			}
		}
	}
}
