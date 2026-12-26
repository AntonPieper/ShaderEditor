package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;

public class DiscardTest {
	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private File library;
	private File folder;
	private File store;
	private Git git;

	@Before
	public void oneRepository() throws Exception {
		ChangesTest.home(temporary.newFolder("home"));
		FS.FileStoreAttributes.setBackground(true);
		library = temporary.newFolder("library");
		folder = new File(library, "sky");
		store = new File(temporary.getRoot(), "store");
		git = Git.init().setDirectory(folder).call();
		write("Sun.frag", "one\ntwo\n");
		write("deep/Rain.frag", "rain");
		write("Grüße.frag", "hallo");
		write("Other.frag", "other");
		commit("Warmer sky");
	}

	@After
	public void close() {
		git.close();
	}

	@Test
	public void aChangedFileGoesBackAndReturns() throws Exception {
		write("Sun.frag", "one\nTWO\n");
		write("Other.frag", "untouched change");
		Discard.Shown shown = read("Sun.frag");
		assertTrue(shown.may());
		assertEquals("Warmer sky", shown.title());
		Discard.Kept kept = discard(shown);
		assertEquals("one\ntwo\n", text("Sun.frag"));
		assertEquals("untouched change", text("Other.frag"));
		// Also a process started later has it.
		assertEquals(kept, Discard.kept(store));
		Discard.undo(library, kept, store);
		assertEquals("one\nTWO\n", text("Sun.frag"));
		assertEquals("untouched change", text("Other.frag"));
		assertNull(Discard.kept(store));
	}

	@Test
	public void aNewFileGoesAndReturns() throws Exception {
		write("Waves.frag", "waves");
		Discard.Kept kept = discard(read("Waves.frag"));
		assertFalse(file("Waves.frag").exists());
		Discard.undo(library, kept, store);
		assertEquals("waves", text("Waves.frag"));
	}

	@Test
	public void aDeletedFileComesAndGoes() throws Exception {
		Files.delete(file("deep/Rain.frag").toPath());
		file("deep").delete();
		Discard.Shown shown = read("deep/Rain.frag");
		assertNull(shown.after());
		Discard.Kept kept = discard(shown);
		assertEquals("rain", text("deep/Rain.frag"));
		Discard.undo(library, kept, store);
		assertFalse(file("deep/Rain.frag").exists());
	}

	@Test
	public void aRenamedFileGetsItsNameBackAndLosesItAgain()
			throws Exception {
		Files.move(file("Sun.frag").toPath(), file("Moon.frag").toPath());
		Discard.Kept kept = discard(read("Moon.frag"));
		assertEquals("one\ntwo\n", text("Sun.frag"));
		assertFalse(file("Moon.frag").exists());
		Discard.undo(library, kept, store);
		assertEquals("one\ntwo\n", text("Moon.frag"));
		assertFalse(file("Sun.frag").exists());
	}

	@Test
	public void umlautsInNames() throws Exception {
		write("Grüße.frag", "tschüss");
		discard(read("Grüße.frag"));
		assertEquals("hallo", text("Grüße.frag"));
	}

	// Git add on a PC: the app goes by the files and leaves the index.
	@Test
	public void whatIsStagedStays() throws Exception {
		write("Sun.frag", "staged");
		git.add().addFilepattern("Sun.frag").call();
		write("Sun.frag", "later");
		Discard.Kept kept = discard(read("Sun.frag"));
		assertEquals("one\ntwo\n", text("Sun.frag"));
		assertTrue(git.status().call().getChanged().contains("Sun.frag"));
		Discard.undo(library, kept, store);
		assertEquals("later", text("Sun.frag"));
	}

	@Test
	public void crlfIsWrittenAsACheckoutWritesIt() throws Exception {
		StoredConfig config = git.getRepository().getConfig();
		config.setString("core", null, "autocrlf", "true");
		config.save();
		write("Sun.frag", "one\r\nTWO\r\n");
		Discard.Shown shown = read("Sun.frag");
		assertEquals("one\nTWO\n",
				new String(shown.after(), StandardCharsets.UTF_8));
		discard(shown);
		assertEquals("one\r\ntwo\r\n", text("Sun.frag"));
	}

	@Test
	public void changedMeanwhileNothingIsDone() throws Exception {
		write("Sun.frag", "mine");
		Discard.Shown shown = read("Sun.frag");
		write("Sun.frag", "from outside");
		refused(() -> discard(shown), Repo.Problem.CHANGED);
		assertEquals("from outside", text("Sun.frag"));
		Discard.Shown again = read("Sun.frag");
		write("Other.frag", "x");
		git.add().addFilepattern("Other.frag").call();
		git.commit().setMessage("elsewhere").setSign(false).call();
		refused(() -> discard(again), Repo.Problem.CHANGED);
		assertEquals("from outside", text("Sun.frag"));
		assertNull(Discard.kept(store));
	}

	@Test
	public void aChangeAfterTheDiscardIsNotWrittenOver() throws Exception {
		write("Sun.frag", "mine");
		Discard.Kept kept = discard(read("Sun.frag"));
		write("Sun.frag", "from outside");
		refused(() -> Discard.undo(library, kept, store),
				Repo.Problem.CHANGED);
		assertEquals("from outside", text("Sun.frag"));
		// Still there once it is as committed again.
		write("Sun.frag", "one\ntwo\n");
		Discard.undo(library, kept, store);
		assertEquals("mine", text("Sun.frag"));
	}

	@Test
	public void backAlreadyIsKnown() throws Exception {
		write("Sun.frag", "mine");
		Discard.Kept kept = discard(read("Sun.frag"));
		assertFalse(Discard.isBack(library, kept, store));
		write("Sun.frag", "mine");
		assertTrue(Discard.isBack(library, kept, store));
	}

	@Test
	public void aMergeUnderWayOffersNothing() throws Exception {
		git.branchCreate().setName("side").call();
		write("Sun.frag", "here");
		commit("here");
		git.checkout().setName("side").call();
		write("Sun.frag", "there");
		commit("there");
		git.checkout().setName("master").call();
		git.merge().include(git.getRepository().resolve("side"))
				.setFastForward(MergeCommand.FastForwardMode.NO_FF).call();
		write("Other.frag", "x");
		refused(() -> Discard.read(folder, change("Other.frag")),
				Repo.Problem.MERGE_OPEN);
	}

	// Without MERGE_HEAD, as a stash applied on a PC may leave it.
	@Test
	public void anUnmergedFileOffersNothing() throws Exception {
		git.branchCreate().setName("side").call();
		write("Sun.frag", "here");
		commit("here");
		git.checkout().setName("side").call();
		write("Sun.frag", "there");
		commit("there");
		git.checkout().setName("master").call();
		git.merge().include(git.getRepository().resolve("side")).call();
		new File(folder, ".git/MERGE_HEAD").delete();
		assertFalse(read("Sun.frag").may());
	}

	@Test
	public void aFolderInTheWayOffersNothing() throws Exception {
		Files.delete(file("Sun.frag").toPath());
		write("Sun.frag/inside", "x");
		assertFalse(Discard.read(folder, new Changes.Change("Sun.frag",
				null, Changes.Kind.DELETED, null, null)).may());
	}

	@Test
	public void aLinkShowsNoLinesAndStays() throws Exception {
		Files.delete(file("Sun.frag").toPath());
		Files.createSymbolicLink(file("Sun.frag").toPath(),
				file("Other.frag").toPath());
		Discard.Shown shown = read("Sun.frag");
		assertTrue(shown.link());
		assertFalse(shown.may());
	}

	@Test
	public void withoutACommitThereIsNothingToGoBackTo() throws Exception {
		File empty = new File(library, "empty");
		Git.init().setDirectory(empty).call().close();
		Files.write(new File(empty, "a.frag").toPath(), new byte[]{'a'});
		Changes.Change change = Changes.look(empty, Set.of()).files().get(0);
		Discard.Shown shown = Discard.read(empty, change);
		assertNull(shown.title());
		assertFalse(shown.may());
	}

	@Test
	public void aLongFileShowsNoLinesButGoesBack() throws Exception {
		byte[] long_ = new byte[FileDiff.LIMIT + 1];
		Files.write(file("Sun.frag").toPath(), long_);
		Discard.Shown shown = read("Sun.frag");
		assertTrue(shown.tooLarge());
		Discard.Kept kept = discard(shown);
		assertEquals("one\ntwo\n", text("Sun.frag"));
		Discard.undo(library, kept, store);
		assertEquals(long_.length, file("Sun.frag").length());
	}

	@Test
	public void aFileCommittedSinceItWasListedStays() throws Exception {
		write("Waves.frag", "waves");
		Changes.Change listed = change("Waves.frag");
		commit("Waves");
		refused(() -> Discard.read(folder, listed), Repo.Problem.CHANGED);
		assertEquals("waves", text("Waves.frag"));
		Files.delete(file("Sun.frag").toPath());
		Changes.Change gone = change("Sun.frag");
		write("Sun.frag", "written again");
		Discard.Shown shown = Discard.read(folder, gone);
		assertEquals(Changes.Kind.CHANGED, shown.change().kind());
		assertEquals("written again",
				new String(shown.after(), StandardCharsets.UTF_8));
	}

	@Test
	public void anUndoWithNothingKeptTouchesNothing() throws Exception {
		write("Sun.frag", "mine");
		Discard.Kept kept = discard(read("Sun.frag"));
		Discard.forget(store);
		refused(() -> Discard.undo(library, kept, store),
				Repo.Problem.CHANGED);
		assertEquals("one\ntwo\n", text("Sun.frag"));
	}

	@Test
	public void aLineBreakInAName() throws Exception {
		write("a\nb.frag", "new");
		Discard.Kept kept = discard(read("a\nb.frag"));
		assertEquals(kept, Discard.kept(store));
		Discard.undo(library, kept, store);
		assertEquals("new", text("a\nb.frag"));
	}

	// Committed with CRLF under "text": listed as changed even as checked
	// out.
	@Test
	public void undoOfAFileThatStaysListed() throws Exception {
		write("Sun.frag", "one\r\ntwo\r\n");
		commit("crlf");
		write(".gitattributes", "*.frag text\n");
		commit("attributes");
		write("Sun.frag", "mine\r\n");
		Discard.Kept kept = discard(read("Sun.frag"));
		Discard.undo(library, kept, store);
		assertEquals("mine\r\n", text("Sun.frag"));
	}

	@Test
	public void aDiscardThatFailsKeepsTheOneBefore() throws Exception {
		write("Sun.frag", "mine");
		Discard.Kept first = discard(read("Sun.frag"));
		write("Other.frag", "changed");
		Discard.Shown shown = read("Other.frag");
		String blob = git.getRepository().resolve("HEAD:Other.frag").name();
		assertTrue(new File(folder, ".git/objects/" + blob.substring(0, 2) +
				"/" + blob.substring(2)).delete());
		try {
			discard(shown);
			fail("done");
		} catch (Repo.Failure e) {
			// The object is gone.
		}
		assertEquals("changed", text("Other.frag"));
		assertEquals(first, Discard.kept(store));
		Discard.undo(library, first, store);
		assertEquals("mine", text("Sun.frag"));
	}

	// The second one writes what is there already, so it takes nothing.
	@Test
	public void discardingAFileThatStaysListedAgainKeepsTheFirst()
			throws Exception {
		write("Sun.frag", "one\r\ntwo\r\n");
		commit("crlf");
		write(".gitattributes", "*.frag text\n");
		git.add().addFilepattern(".gitattributes").call();
		git.commit().setMessage("attributes").setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
		write("Sun.frag", "mine\r\n");
		discard(read("Sun.frag"));
		Discard.Kept again = discard(read("Sun.frag"));
		assertEquals(again, Discard.kept(store));
		Discard.undo(library, again, store);
		assertEquals("mine\r\n", text("Sun.frag"));
	}

	@Test
	public void aProcessEndedWhileKeepingHasTheOneBefore() throws Exception {
		write("Sun.frag", "mine");
		Discard.Kept first = discard(read("Sun.frag"));
		Discard.aside(store);
		// Half of the next one.
		store.mkdirs();
		Files.write(new File(store, "content").toPath(), new byte[]{'x'});
		assertEquals(first, Discard.kept(store));
		Discard.undo(library, first, store);
		assertEquals("mine", text("Sun.frag"));
	}

	// Ended after the next one was kept whole: before the file was changed,
	// or after, with both records still there.
	@Test
	public void ofTwoWholeRecordsTheOneThatTookSomethingStays()
			throws Exception {
		write("Sun.frag", "mine");
		Discard.Kept first = discard(read("Sun.frag"));
		write("Other.frag", "changed");
		Discard.aside(store);
		keptByHand("Other.frag", "changed");
		Discard.settle(library, store);
		assertEquals(first, Discard.kept(store));

		Discard.aside(store);
		write("Other.frag", "other");
		keptByHand("Other.frag", "changed");
		Discard.settle(library, store);
		Discard.forget(store);
		assertNull(Discard.kept(store));
	}

	private void keptByHand(String path, String content) throws IOException {
		store.mkdirs();
		Files.write(new File(store, "content").toPath(),
				content.getBytes(StandardCharsets.UTF_8));
		Files.write(new File(store, "meta").toPath(), ("sky\0" + path +
				"\0\0CHANGED").getBytes(StandardCharsets.UTF_8));
	}

	@Test
	public void aDiscardStandsWhereWhatItLeftCannotBeNoted()
			throws Exception {
		write(".gitattributes", "*.frag filter=x\n");
		commit("attributes");
		StoredConfig config = git.getRepository().getConfig();
		// A folder where the note goes.
		config.setString("filter", "x", "smudge",
				"mkdir -p '" + store + "/left/x'; cat");
		config.save();
		write("Sun.frag", "mine");
		Discard.Kept kept = discard(read("Sun.frag"));
		assertEquals("one\ntwo\n", text("Sun.frag"));
		assertEquals(kept, Discard.kept(store));
	}

	private interface Refused {
		void run() throws Exception;
	}

	private void refused(Refused run, Repo.Problem problem) throws Exception {
		try {
			run.run();
			fail("done");
		} catch (Repo.Failure e) {
			assertEquals(problem, e.problem);
		}
	}

	private Changes.Change change(String path) throws Repo.Failure {
		for (Changes.Change change : Changes.look(folder, Set.of()).files()) {
			if (change.path().equals(path)) {
				return change;
			}
		}
		return new Changes.Change(path, null, Changes.Kind.CHANGED, null,
				null);
	}

	private Discard.Shown read(String path) throws Repo.Failure {
		return Discard.read(folder, change(path));
	}

	private Discard.Kept discard(Discard.Shown shown) throws Repo.Failure {
		return Discard.discard(library, "sky", shown, store);
	}

	private void commit(String message) throws Exception {
		git.add().addFilepattern(".").call();
		git.commit().setMessage(message).setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
	}

	private File file(String path) {
		return new File(folder, path);
	}

	private void write(String path, String text) throws IOException {
		file(path).getParentFile().mkdirs();
		Files.write(file(path).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private String text(String path) throws IOException {
		return new String(Files.readAllBytes(file(path).toPath()),
				StandardCharsets.UTF_8);
	}
}
