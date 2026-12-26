package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

public class HistoryTest {
	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private File folder;
	private Git git;

	@Before
	public void oneRepository() throws Exception {
		ChangesTest.home(temporary.newFolder("home"));
		FS.FileStoreAttributes.setBackground(true);
		folder = temporary.newFolder("sky");
		git = Git.init().setDirectory(folder).call();
	}

	@After
	public void close() {
		git.close();
	}

	@Test
	public void anEmptyRepositoryHasNone() throws Exception {
		History.Page page = History.page(folder, null, 0, 10);
		assertTrue(page.entries().isEmpty());
		assertNull(page.head());
		assertTrue(page.end());
		assertFalse(page.shallow());
		assertEquals("master", page.branch());
	}

	@Test
	public void filesOfACommitAndItsLines() throws Exception {
		write("Sun.frag", "one\n");
		write("Old.frag", "old");
		write("Grüße.frag", "a long enough content to be followed\n");
		commit("First");
		write("Sun.frag", "two\n");
		write("sky.glsl", "new");
		Files.delete(new File(folder, "Old.frag").toPath());
		Files.move(new File(folder, "Grüße.frag").toPath(),
				new File(folder, "Grüße neu.frag").toPath());
		git.add().setUpdate(true).addFilepattern(".").call();
		RevCommit second = commit("Warmer");

		History.Files files = History.files(folder, second);
		assertFalse(files.older());
		assertEquals(List.of("Grüße neu.frag RENAMED", "Old.frag DELETED",
				"Sun.frag CHANGED", "sky.glsl NEW"), files.files().stream()
				.map(f -> f.path() + " " + f.kind()).sorted()
				.collect(java.util.stream.Collectors.toList()));
		for (Changes.Change change : files.files()) {
			Discard.Shown shown = History.read(folder, second, change);
			assertFalse(shown.may());
			assertEquals("Warmer", shown.title());
			if (change.path().equals("Sun.frag")) {
				assertEquals("one\n", new String(shown.before(), UTF()));
				assertEquals("two\n", new String(shown.after(), UTF()));
			}
		}
	}

	@Test
	public void theFirstCommitHasOnlyNewFiles() throws Exception {
		write("Sun.frag", "one");
		RevCommit first = commit("First");
		assertEquals(Changes.Kind.NEW,
				History.files(folder, first).files().get(0).kind());
	}

	@Test
	public void aCommitWithTwoParentsShowsWhatItBrought() throws Exception {
		write("a", "a");
		commit("base");
		git.branchCreate().setName("side").call();
		write("b", "b");
		commit("here");
		git.checkout().setName("side").call();
		write("c", "c");
		commit("there");
		git.checkout().setName("master").call();
		ObjectId merge = git.merge()
				.include(git.getRepository().resolve("side"))
				.setFastForward(MergeCommand.FastForwardMode.NO_FF).call()
				.getNewHead();
		List<Changes.Change> files = History.files(folder, merge).files();
		assertEquals(1, files.size());
		assertEquals("c", files.get(0).path());
		assertEquals(4, History.page(folder, null, 0, 10).entries().size());
	}

	@Test
	public void whatNoRemoteHasIsNotPushed() throws Exception {
		write("a", "a");
		RevCommit first = commit("pushed");
		write("a", "b");
		commit("here only");
		assertTrue(History.page(folder, null, 0, 10).entries().get(0).pushed());
		git.remoteAdd().setName("origin")
				.setUri(new URIish("https://example.org/a")).call();
		RefUpdate ref = git.getRepository().updateRef(
				Constants.R_REMOTES + "origin/master");
		ref.setNewObjectId(first);
		ref.update();
		List<History.Entry> entries =
				History.page(folder, null, 0, 10).entries();
		assertFalse(entries.get(0).pushed());
		assertTrue(entries.get(1).pushed());
		assertEquals("a", entries.get(1).author());
	}

	@Test
	public void aShallowCloneSaysWhereItEnds() throws Exception {
		write("a", "a");
		RevCommit first = commit("first");
		write("a", "b");
		RevCommit second = commit("second");
		write("a", "c");
		commit("third");
		// As git clone --depth 2 leaves it.
		File git_ = git.getRepository().getDirectory();
		Files.write(new File(git_, "shallow").toPath(),
				(second.name() + "\n").getBytes(UTF()));
		String name = first.name();
		assertTrue(new File(git_, "objects/" + name.substring(0, 2) + "/" +
				name.substring(2)).delete());

		History.Page page = History.page(folder, null, 0, 10);
		assertEquals(2, page.entries().size());
		assertTrue(page.end());
		assertTrue(page.shallow());
		assertTrue(History.files(folder, second).older());
	}

	@Test
	public void aTitleIsItsFirstLine() throws Exception {
		write("a", "a");
		RevCommit commit = commit("Warmer sky\n- one\n- two");
		assertEquals("Warmer sky",
				History.page(folder, null, 0, 10).entries().get(0).title());
		assertEquals("Warmer sky", History.read(folder, commit,
				History.files(folder, commit).files().get(0)).title());
	}

	@Test
	public void aCutBranchBesideAnOlderRootSaysSo() throws Exception {
		write("a", "a");
		commit("root");
		git.checkout().setOrphan(true).setName("other").call();
		write("b", "b");
		RevCommit left = commit("left out");
		write("b", "c");
		RevCommit cut = commit("cut");
		git.checkout().setName("master").call();
		git.merge().include(cut)
				.setFastForward(MergeCommand.FastForwardMode.NO_FF).call();
		File folderOfGit = git.getRepository().getDirectory();
		Files.write(new File(folderOfGit, "shallow").toPath(),
				(cut.name() + "\n").getBytes(UTF()));
		History.Page page = History.page(folder, null, 0, 10);
		assertTrue(page.end());
		assertTrue(page.shallow());
	}

	@Test
	public void fiveThousandCommitsAreReadAPieceAtATime() throws Exception {
		Repository repository = git.getRepository();
		ObjectId head = null;
		try (ObjectInserter into = repository.newObjectInserter()) {
			ObjectId tree = into.insert(
					new org.eclipse.jgit.lib.TreeFormatter());
			for (int i = 0; i < 5_000; ++i) {
				CommitBuilder commit = new CommitBuilder();
				commit.setTreeId(tree);
				if (head != null) {
					commit.setParentId(head);
				}
				PersonIdent who = new PersonIdent("a", "a@example.org",
						1_000_000_000_000L + i * 1_000L, 0);
				commit.setAuthor(who);
				commit.setCommitter(who);
				commit.setMessage("commit " + i);
				head = into.insert(commit);
			}
			into.flush();
		}
		RefUpdate update = repository.updateRef(Constants.HEAD);
		update.setNewObjectId(head);
		update.update();

		History.Page first = History.page(folder, null, 0, 100);
		assertEquals(100, first.entries().size());
		assertFalse(first.end());
		assertEquals("commit 4999", first.entries().get(0).title());
		History.Page last = History.page(folder, first.head(), 4_900, 100);
		assertEquals(100, last.entries().size());
		assertTrue(last.end());
		assertEquals("commit 0", last.entries().get(99).title());
	}

	private static java.nio.charset.Charset UTF() {
		return StandardCharsets.UTF_8;
	}

	private RevCommit commit(String message) throws Exception {
		git.add().addFilepattern(".").call();
		return git.commit().setMessage(message).setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
	}

	private void write(String path, String text) throws Exception {
		Files.write(new File(folder, path).toPath(), text.getBytes(UTF()));
	}
}
