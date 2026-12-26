package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.util.FS;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** See, make and change branches; nothing of a person's is lost. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class BranchesTest {
	private static final Changes.Author ANNA =
			new Changes.Author("anna", "a@example.org");

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private File sky;

	// main and glow, which differ in a changed, a new, a deleted file, a
	// folder that is a file and the other way round.
	@Before
	public void make() throws Exception {
		ChangesTest.home(temporary.newFolder("home"));
		FS.FileStoreAttributes.setBackground(true);
		sky = temporary.newFolder("sky");
		try (Git git = Git.init().setInitialBranch("main").setDirectory(sky)
				.call()) {
			write("same.frag", "same");
			write("changed.frag", "main");
			write("gone.frag", "main only");
			write("turns", "a file on main");
			write("opens/in.frag", "a folder on main");
			commit("first");
			git.branchCreate().setName("glow").call();
			git.checkout().setName("glow").call();
			write("changed.frag", "glow");
			write("new.frag", "glow only");
			write("secret", "glow's");
			delete("gone.frag");
			delete("turns");
			write("turns/in.frag", "a folder on glow");
			delete("opens");
			write("opens", "a file on glow");
			git.add().addFilepattern("secret").call();
			commit("glow");
			git.checkout().setName("main").call();
			// What glow has, one ignores on main.
			write(".git/info/exclude", "secret\n");
		}
	}

	@Test
	public void theBranchesAreListed() throws Exception {
		Branches.All all = Branches.list(sky);
		assertEquals("main", all.open());
		assertEquals(List.of("glow", "main"), all.local().stream()
				.map(Branches.Branch::name).collect(Collectors.toList()));
		assertEquals("anna", all.local().get(0).author());
		assertEquals(List.of(), all.remote());
	}

	@Test
	public void aNameIsMadeOfWhatWasTypedOrRefused() throws Exception {
		Branches.All all = Branches.list(sky);
		assertEquals("blue-waves", Branches.nameOf("  blue  waves "));
		assertNull(Branches.refused("blue-waves", all));
		assertEquals("glow", Branches.refused("glow", all));
		assertEquals("glow", Branches.refused("Glow", all));
		assertEquals("glow", Branches.refused("glow/x", all));
		for (String bad : List.of("", "-x", "HEAD", "a..b", "a.lock", "a/",
				"a~b", "a:b", "a?b")) {
			assertEquals(bad, "", Branches.refused(bad, all));
		}
	}

	@Test
	public void aNewBranchTakesTheChangesAlong() throws Exception {
		write("changed.frag", "mine");

		Branches.create(sky, "new");

		assertEquals("new", branch());
		assertEquals("mine", read("changed.frag"));
		assertEquals(1, Changes.look(sky, Set.of()).files().size());
	}

	@Test
	public void theChangeGivesTheFilesGitGives() throws Exception {
		File twin = temporary.newFolder("twin");
		copy(sky, twin);
		git(twin, "checkout", "-q", "glow");

		assertTrue(Branches.change(sky, "glow", Set.of()).done());

		assertEquals("glow", branch());
		assertEquals(files(twin), files(sky));
		assertEquals("", git(sky, "status", "--porcelain"));
		assertEquals("glow only", read("new.frag"));

		assertTrue(Branches.change(sky, "main", Set.of()).done());
		git(twin, "checkout", "-q", "main");
		assertEquals(files(twin), files(sky));
		assertEquals("", git(sky, "status", "--porcelain"));
	}

	@Test
	public void whatIsNotCommittedComesAlongUnlessItIsInTheWay()
			throws Exception {
		write("same.frag", "mine");
		write("own.frag", "mine");

		assertTrue(Branches.change(sky, "glow", Set.of()).done());
		assertEquals("mine", read("same.frag"));
		assertEquals("mine", read("own.frag"));
		assertTrue(Branches.change(sky, "main", Set.of()).done());

		write("changed.frag", "mine too");
		assertStopped("changed.frag");
		assertEquals("mine too", read("changed.frag"));
		assertEquals("main", branch());
		assertEquals("main only", read("gone.frag"));
	}

	@Test
	public void anIgnoredOrUntrackedFileOfOnesOwnIsNotOverwritten()
			throws Exception {
		write("secret", "mine alone");
		assertStopped("secret");
		assertEquals("mine alone", read("secret"));
		delete("secret");

		write("new.frag", "mine alone");
		assertStopped("new.frag");
		assertEquals("mine alone", read("new.frag"));
		delete("new.frag");

		// In a folder that becomes a file.
		write("opens/mine.frag", "mine");
		assertStopped("opens/mine.frag");
		assertEquals("mine", read("opens/mine.frag"));
	}

	@Test
	public void textThatIsNotSavedStopsItWhereTheOtherDiffers()
			throws Exception {
		Branches.Changed change = Branches.change(sky, "glow",
				Set.of("changed.frag"));
		assertEquals(List.of("changed.frag"), change.unsaved());
		assertEquals("main", branch());

		assertTrue(Branches.change(sky, "glow", Set.of("same.frag")).done());
	}

	@Test
	public void aChangeCutShortAtAnyFileIsFinishedByTheNext()
			throws Exception {
		File twin = temporary.newFolder("twin");
		copy(sky, twin);
		git(twin, "checkout", "-q", "glow");
		Map<String, String> want = files(twin);
		Map<String, String> had = files(sky);
		List<String> differ = new ArrayList<>();
		for (String path : union(had, want)) {
			if (!java.util.Objects.equals(had.get(path), want.get(path))) {
				differ.add(path);
			}
		}
		for (int done = 0; done <= differ.size(); ++done) {
			File cut = temporary.newFolder("cut" + done);
			copy(sky, cut);
			Files.write(new File(cut, ".git/SWITCHING").toPath(),
					"glow".getBytes(StandardCharsets.UTF_8));
			// One's own, which nothing of this is about.
			Files.write(new File(cut, "own.frag").toPath(),
					"mine".getBytes(StandardCharsets.UTF_8));
			layPart(cut, differ.subList(0, done), want);

			Branches.Changed change = Branches.finish(cut);

			assertTrue("after " + done + ": " + change, change.done());
			assertEquals("after " + done, "glow", Repo.branch(cut));
			Map<String, String> got = files(cut);
			assertEquals("mine", got.remove("own.frag"));
			assertEquals("after " + done, want, got);
			assertFalse(Branches.unfinished(cut));
		}
	}

	@Test
	public void whatOnesOwnStandsInTheWayOfStaysCutShort() throws Exception {
		Files.write(new File(sky, ".git/SWITCHING").toPath(),
				"glow".getBytes(StandardCharsets.UTF_8));
		write("changed.frag", "mine");

		assertEquals(List.of("changed.frag"),
				Branches.finish(sky).inTheWay());

		assertTrue(Branches.unfinished(sky));
		assertEquals("mine", read("changed.frag"));
		assertEquals("main", branch());
	}

	@Test
	public void theFilesOnlyTheOtherHadAreNoted() throws Exception {
		Branches.change(sky, "glow", Set.of());
		Branches.change(sky, "main", Set.of());

		String[] left = Branches.left(sky, "new.frag");
		assertArrayEquals(new String[]{"glow", "main"}, left);
		assertNull(Branches.left(sky, "same.frag"));
		assertNull(Branches.left(sky, "changed.frag"));
	}

	@Test
	public void oneOnlyTheHostHasIsMadeHereAndFollowsIt() throws Exception {
		try (Git git = Git.open(sky)) {
			git.getRepository().updateRef("refs/remotes/origin/nacht")
					.link("refs/heads/glow");
			Repo.addRemote(git.getRepository(),
					"https://example.org/a/sky");
		}
		write("changed.frag", "mine");
		assertFalse(Branches.change(sky, "nacht", Set.of()).done());
		try (Git git = Git.open(sky)) {
			assertNull(git.getRepository().exactRef("refs/heads/nacht"));
		}
		write("changed.frag", "main");

		assertTrue(Branches.change(sky, "nacht", Set.of()).done());

		assertEquals("nacht", branch());
		try (Git git = Git.open(sky)) {
			assertEquals("refs/heads/nacht", git.getRepository()
					.getConfig().getString("branch", "nacht", "merge"));
		}
	}

	@Test
	public void commitsOnNoBranchAreNotLeftBehind() throws Exception {
		try (Git git = Git.open(sky)) {
			git.checkout().setName(git.getRepository()
					.resolve(Constants.HEAD).name()).call();
			write("same.frag", "more");
			commit("loose");
		}
		assertTrue(Branches.change(sky, "glow", Set.of()).wouldLose());

		Branches.create(sky, "kept");
		assertTrue(Branches.change(sky, "glow", Set.of()).done());
	}

	@Test
	public void aNewBranchOutOfACutShortChangeIsStayedOn() throws Exception {
		try (Git git = Git.open(sky)) {
			git.checkout().setName(git.getRepository()
					.resolve(Constants.HEAD).name()).call();
			write("same.frag", "more");
			commit("loose");
		}
		Files.writeString(new File(sky, ".git/SWITCHING").toPath(), "glow");

		Branches.create(sky, "kept");
		Branches.finish(sky);

		assertEquals("kept", branch());
		assertNull(Branches.pending(sky));
	}

	@Test
	public void noChangeWhileAMergeIsOpen() throws Exception {
		try (Git git = Git.open(sky)) {
			write("changed.frag", "newer");
			commit("newer");
			git.merge().include(git.getRepository()
					.resolve("refs/heads/glow")).call();
		}
		try {
			Branches.change(sky, "glow", Set.of());
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.MERGE_OPEN, e.problem);
		}
	}

	@Test
	public void aRepositoryWithoutACommitTakesANewBranch() throws Exception {
		File empty = temporary.newFolder("empty");
		Git.init().setInitialBranch("main").setDirectory(empty).call()
				.close();

		Branches.create(empty, "glow");

		Branches.All all = Branches.list(empty);
		assertEquals("glow", all.open());
		assertEquals("glow", all.local().get(0).name());
	}

	// An ended process leaves its locks.
	@Test
	public void theLocksAnEndedProcessLeftDoNotStopAChange()
			throws Exception {
		for (String lock : List.of("index", "HEAD", "config",
				"refs/heads/glow", "refs/heads/main")) {
			write(".git/" + lock + ".lock", "");
		}

		assertTrue(Branches.change(sky, "glow", Set.of()).done());
		assertEquals("glow", branch());
	}

	// Deleting a lock JGit holds makes it delete HEAD.
	@Test
	public void aFetchDoesNotTakeTheLocksOfAChangeThatRuns()
			throws Exception {
		File git = new File(sky, ".git");
		write(".git/HEAD.lock", "");
		Thread beside = new Thread(() -> Repo.unlock(git, false));
		synchronized (Repo.writing(git)) {
			beside.start();
			while (beside.getState() != Thread.State.BLOCKED &&
					beside.getState() != Thread.State.TERMINATED) {
				Thread.yield();
			}
			assertTrue(new File(git, "HEAD.lock").exists());
		}
		beside.join();
		assertFalse(new File(git, "HEAD.lock").exists());
	}

	// On a phone the app's folder is reached through a link.
	@Test
	public void aRepositoryHasOneMonitorByEveryPath() throws Exception {
		File link = new File(temporary.getRoot(), "link");
		Files.createSymbolicLink(link.toPath(), sky.toPath());

		assertSame(Repo.writing(new File(sky, ".git")),
				Repo.writing(new File(link, ".git")));
	}

	@Test
	public void aPullKilledWithItsLockLeftDoesNotStopTheNextLook()
			throws Exception {
		write(".git/HEAD.lock", "");
		write(".git/index.lock", "");

		assertFalse(Repo.finish(sky));
		assertFalse(new File(sky, ".git/HEAD.lock").exists());
	}

	@Test
	public void aNewBranchKeepsCommitsOnNoneBesideAChangeCutShort()
			throws Exception {
		git(sky, "checkout", "-q", "--detach");
		cutShort();
		git(sky, "-c", "user.name=a", "-c", "user.email=a@b", "commit", "-q",
				"--allow-empty", "-m", "on no branch");
		String commit = git(sky, "rev-parse", "HEAD");

		assertTrue(Branches.create(sky, "kept").done());

		assertEquals(commit, git(sky, "rev-parse", "kept"));
	}

	@Test
	public void theFirstBranchOfARepositoryWithoutACommitWritesItsFiles()
			throws Exception {
		File empty = temporary.newFolder("empty");
		try (Git git = Git.init().setInitialBranch("main")
				.setDirectory(empty).call()) {
			git.remoteAdd().setName("origin")
					.setUri(new URIish(sky.toURI().toString())).call();
			git.fetch().call();
		}

		assertTrue(Branches.change(empty, "glow", Set.of()).done());

		assertEquals("glow", Repo.branch(empty));
		assertEquals("glow only", new String(Files.readAllBytes(
				new File(empty, "new.frag").toPath()),
				StandardCharsets.UTF_8));
		assertEquals("", git(empty, "status", "--porcelain"));
	}

	@Test
	public void aChangeCutShortStopsACommitAndSaysWhat() throws Exception {
		cutShort();

		assertFalse(Branches.finish(sky).done());
		assertEquals("glow", Branches.pending(sky));
		try {
			Changes.commit(sky, Changes.look(sky, Set.of()).files(), "no",
					ANNA);
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.CHANGED, e.problem);
		}
	}

	@Test
	public void noCommitIsLeftOnNoBranchByAChangeCutShort()
			throws Exception {
		git(sky, "checkout", "-q", "--detach");
		cutShort();
		git(sky, "-c", "user.name=a", "-c", "user.email=a@b", "commit", "-q",
				"--allow-empty", "-m", "on no branch");
		delete("new.frag");

		assertTrue(Branches.change(sky, "glow", Set.of()).wouldLose());
		assertTrue(Branches.finish(sky).wouldLose());
		assertEquals("", git(sky, "branch", "--show-current"));
	}

	// As a change to glow leaves it, with one's own file in its way.
	private void cutShort() throws Exception {
		write(".git/SWITCHING", "glow");
		write("new.frag", "mine");
	}

	@Test
	public void theBranchJoinedKeepsItsJoinWhenAnotherGoesFirst()
			throws Exception {
		File other = temporary.newFolder("other");
		try (Git git = Git.init().setDirectory(other)
				.setInitialBranch("main").call()) {
			git.commit().setMessage("theirs").setSign(false)
					.setAuthor("a", "a@b").setCommitter("a", "a@b").call();
		}
		Init.join(sky, other.toURI().toString(), "main");
		assertTrue(Changes.look(sky, Set.of()).unpublished());

		Branches.create(sky, "side");

		assertFalse(Changes.look(sky, Set.of()).unpublished());
	}

	@Test
	public void fromNoBranchThereIsNoWayBackOffered() throws Exception {
		git(sky, "checkout", "-q", "--detach");

		assertTrue(Branches.change(sky, "glow", Set.of()).done());

		assertNull(Branches.left(sky, "gone.frag"));
	}

	@Test
	public void whatCommitDoesNotListIsNotSaidToBeCommitted()
			throws Exception {
		write("secret", "mine alone");
		assertFalse(Branches.change(sky, "glow", Set.of()).commit());
		delete("secret");
		write("changed.frag", "mine");
		assertTrue(Branches.change(sky, "glow", Set.of()).commit());
	}

	// glow goes on from first; main gets a commit of its own.
	private void diverge(String path, String text) throws Exception {
		write(path, text);
		try (Git git = Git.open(sky)) {
			git.add().addFilepattern(".").call();
			git.commit().setMessage("main").setSign(false)
					.setAuthor("a", "a@b").setCommitter("a", "a@b").call();
		}
	}

	@Test
	public void aBranchIsMergedAsGitDoesIt() throws Exception {
		Changes.keep(ANNA);
		diverge("same.frag", "main's own");
		File twin = temporary.newFolder("twin");
		copy(sky, twin);
		git(twin, "-c", "user.name=a", "-c", "user.email=a@b", "merge", "-q",
				"--no-edit", "glow");

		Branches.Merged merged = Branches.merge(sky, "glow", "main",
				Set.of());

		assertTrue(merged.changed().done());
		assertFalse(merged.open() || merged.nothing());
		assertEquals(files(twin), files(sky));
		assertEquals("", git(sky, "status", "--porcelain"));
		assertEquals("Merge branch 'glow'",
				git(sky, "log", "-1", "--format=%s"));
		assertTrue(Branches.merge(sky, "glow", "main", Set.of()).nothing());
	}

	@Test
	public void aBranchAheadIsGoneForwardTo() throws Exception {
		assertTrue(Branches.merge(sky, "glow", "main", Set.of()).changed()
				.done());

		assertEquals("main", branch());
		assertEquals("glow only", read("new.frag"));
		assertEquals(git(sky, "rev-parse", "glow"),
				git(sky, "rev-parse", "main"));
	}

	@Test
	public void conflictsLeaveTheMergeOpenUnderTheBranchNames()
			throws Exception {
		Changes.keep(ANNA);
		diverge("changed.frag", "main's own");

		assertTrue(Branches.merge(sky, "glow", "main", Set.of()).open());

		Merge.Look look = Merge.look(sky);
		assertEquals("glow", look.branch());
		assertEquals("main", look.into());
		assertTrue(read("changed.frag").contains("<<<<<<<"));
		Merge.abort(sky);
		assertEquals("main's own", read("changed.frag"));
		assertFalse(new File(sky, ".git/MERGE_BRANCH").exists());
	}

	@Test
	public void ownFilesAndUnsavedTextStopAMerge() throws Exception {
		write("new.frag", "mine");
		Branches.Merged merged = Branches.merge(sky, "glow", "main",
				Set.of());
		assertTrue(merged.changed().inTheWay().contains("new.frag"));
		assertEquals("mine", read("new.frag"));
		assertFalse(new File(sky, ".git/MERGE_BRANCH").exists());
	}

	@Test
	public void deletingSaysWhatGoesWithItAndCanBeUndone() throws Exception {
		assertEquals(1, Branches.only(sky, "glow"));
		git(sky, "remote", "add", "origin", "https://example.invalid/sky.git");
		git(sky, "update-ref", "refs/remotes/origin/glow", "glow");
		try (Git git = Git.open(sky)) {
			git.getRepository().getConfig().setString("branch", "glow",
					"remote", "origin");
			git.getRepository().getConfig().setString("branch", "glow",
					"merge", "refs/heads/glow");
			git.getRepository().getConfig().save();
		}
		String tip = git(sky, "rev-parse", "glow");

		Branches.Deleted deleted = Branches.delete(sky, "glow");

		assertEquals(List.of("main"), Branches.list(sky).local().stream()
				.map(Branches.Branch::name).collect(Collectors.toList()));
		Branches.restore(sky, deleted);
		assertEquals(tip, git(sky, "rev-parse", "glow"));
		assertEquals("origin/glow", git(sky, "rev-parse", "--abbrev-ref",
				"--symbolic-full-name", "glow@{upstream}")
				.replace("refs/remotes/", ""));
	}

	@Test
	public void whatIsAlsoElsewhereIsNotSaidToBeLost() throws Exception {
		git(sky, "tag", "kept", "glow");
		assertEquals(0, Branches.only(sky, "glow"));
		git(sky, "tag", "-d", "kept");
		assertTrue(Branches.merge(sky, "glow", "main", Set.of()).changed()
				.done());
		assertEquals(0, Branches.only(sky, "glow"));
	}

	@Test
	public void theBranchCheckedOutIsNotDeleted() throws Exception {
		try {
			Branches.delete(sky, "main");
			fail();
		} catch (Repo.Failure e) {
			assertEquals("main", branch());
		}
	}

	@Test
	public void undoPutsBackAllTheBranchWasSetTo() throws Exception {
		git(sky, "config", "branch.glow.rebase", "true");
		git(sky, "config", "branch.glow.description", "what glows");
		git(sky, "config", "--add", "branch.glow.merge", "refs/heads/a");
		git(sky, "config", "--add", "branch.glow.merge", "refs/heads/b");
		List<String> before = glowConfig();

		Branches.restore(sky, Branches.delete(sky, "glow"));

		assertEquals(before, glowConfig());
	}

	// In any order of the keys; the values of one keep theirs.
	private List<String> glowConfig() throws Exception {
		return Arrays.stream(git(sky, "config", "--get-regexp",
						"^branch\\.glow").split("\n"))
				.sorted(Comparator.comparing(line -> line.split(" ")[0]))
				.collect(Collectors.toList());
	}

	@Test
	public void aConfigThatCannotBeWrittenStillLeavesUndo() throws Exception {
		File lock = new File(sky, ".git/config.lock");
		assertTrue(new File(lock, "held").mkdirs());

		Branches.Deleted deleted = Branches.delete(sky, "glow");
		Branches.restore(sky, deleted);

		assertEquals(deleted.tip().name(), git(sky, "rev-parse", "glow"));
	}

	@Test
	public void aMergeThatStoppedNamesNoLaterOne() throws Exception {
		Branches.Merged stopped = Branches.merge(sky, "glow", "main",
				Set.of("changed.frag"));

		assertEquals(List.of("changed.frag"), stopped.changed().unsaved());
		assertFalse(new File(sky, ".git/MERGE_BRANCH").exists());
	}

	// The process may end after any of the files, before the branch moves.
	@Test
	public void aMergeCutShortAtAnyFileIsFinishedByTheNext()
			throws Exception {
		Changes.keep(ANNA);
		for (boolean forward : new boolean[]{true, false}) {
			if (!forward) {
				diverge("same.frag", "main's own");
			}
			File done = temporary.newFolder("done" + forward);
			copy(sky, done);
			assertTrue(Branches.merge(done, "glow", "main", Set.of()).changed()
					.done());
			String tip = git(done, "rev-parse", "HEAD");
			Map<String, String> want = files(done);
			Map<String, String> had = files(sky);
			List<String> differ = new ArrayList<>();
			for (String path : union(had, want)) {
				if (!java.util.Objects.equals(had.get(path), want.get(path))) {
					differ.add(path);
				}
			}
			for (int written = 0; written <= differ.size(); ++written) {
				File cut = temporary.newFolder("merge" + forward + written);
				copy(sky, cut);
				copy(new File(done, ".git/objects"),
						new File(cut, ".git/objects"));
				Files.writeString(new File(cut, ".git/PULLING").toPath(), tip);
				Files.writeString(new File(cut, ".git/index.lock").toPath(),
						"");
				Files.writeString(new File(cut, "own.frag").toPath(), "mine");
				layPart(cut, differ.subList(0, written), want);

				Branches.Merged again = Branches.merge(cut, "glow", "main",
						Set.of());

				assertTrue("after " + written, again.nothing());
				assertEquals(tip, git(cut, "rev-parse", "HEAD"));
				Map<String, String> got = files(cut);
				assertEquals("mine", got.remove("own.frag"));
				assertEquals("after " + written, want, got);
			}
		}
	}

	@Test
	public void anOpenMergeCutShortKeepsItsNamesAndCanBeGivenUp()
			throws Exception {
		Changes.keep(ANNA);
		diverge("changed.frag", "main's own");
		write("own.frag", "mine");
		Map<String, String> before = files(sky);
		assertTrue(Branches.merge(sky, "glow", "main", Set.of()).open());
		write(".git/index.lock", "");
		write("changed.frag", "main's own");
		delete("new.frag");

		assertEquals("glow", Merge.look(sky).branch());
		assertEquals("glow only", read("new.frag"));
		try {
			Branches.merge(sky, "glow", "main", Set.of());
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.MERGE_OPEN, e.problem);
		}

		Merge.abort(sky);
		assertEquals(before, files(sky));
	}

	// While the files are written, and while they are put back.
	@Test
	public void anOpenMergeCutShortAtAnyFileCanBeGivenUp() throws Exception {
		Changes.keep(ANNA);
		diverge("changed.frag", "main's own");
		Map<String, String> before = files(sky);
		File open = temporary.newFolder("open");
		copy(sky, open);
		assertTrue(Branches.merge(open, "glow", "main", Set.of()).open());
		Map<String, String> want = files(open);
		List<String> differ = new ArrayList<>();
		for (String path : union(before, want)) {
			if (!java.util.Objects.equals(before.get(path), want.get(path))) {
				differ.add(path);
			}
		}
		for (int written = 0; written <= differ.size(); ++written) {
			File cut = temporary.newFolder("open" + written);
			copy(sky, cut);
			copy(new File(open, ".git/objects"),
					new File(cut, ".git/objects"));
			for (String name : List.of("MERGE_HEAD", "MERGE_MSG",
					"MERGE_BRANCH")) {
				Files.copy(new File(open, ".git/" + name).toPath(),
						new File(cut, ".git/" + name).toPath());
			}
			Files.writeString(new File(cut, ".git/index.lock").toPath(), "");
			layPart(cut, differ.subList(0, written), want);

			assertEquals("glow", Merge.look(cut).branch());
			assertEquals("after " + written, want, files(cut));
			Merge.abort(cut);
			assertEquals("after " + written, before, files(cut));
			assertEquals("", git(cut, "status", "--porcelain"));
		}
	}

	@Test
	public void aFileRenamedThereAndChangedHereIsAskedAbout()
			throws Exception {
		Changes.keep(ANNA);
		git(sky, "checkout", "-q", "glow");
		git(sky, "mv", "same.frag", "renamed.frag");
		git(sky, "-c", "user.name=a", "-c", "user.email=a@b", "commit", "-q",
				"-m", "renamed");
		git(sky, "checkout", "-q", "main");
		diverge("same.frag", "main's own");

		assertTrue(Branches.merge(sky, "glow", "main", Set.of()).open());

		assertEquals(List.of("same.frag"), Merge.look(sky).conflicts()
				.stream().map(Merge.Conflict::path)
				.collect(Collectors.toList()));
		assertEquals("main's own", read("same.frag"));
	}

	@Test
	public void lineEndingsAreMergedAsGitDoesIt() throws Exception {
		Changes.keep(ANNA);
		write(".gitattributes", "*.txt text eol=crlf\n");
		write("lines.txt", "a\r\nb\r\nc\r\nd\r\ne\r\n");
		commit("lines");
		git(sky, "branch", "-f", "glow");
		git(sky, "checkout", "-q", "glow");
		write("lines.txt", "a there\r\nb\r\nc\r\nd\r\ne\r\n");
		commit("there");
		git(sky, "checkout", "-q", "main");
		write("lines.txt", "a\r\nb\r\nc\r\nd\r\ne here\r\n");
		commit("here");
		File twin = temporary.newFolder("twin");
		copy(sky, twin);
		git(twin, "-c", "user.name=a", "-c", "user.email=a@b", "merge", "-q",
				"--no-edit", "glow");

		assertTrue(Branches.merge(sky, "glow", "main", Set.of()).changed()
				.done());

		assertEquals(files(twin), files(sky));
		assertEquals("", git(sky, "status", "--porcelain"));
	}

	@Test
	public void whatIsIgnoredOrChangedInTheWayOfAMergeStays()
			throws Exception {
		Changes.keep(ANNA);
		for (boolean forward : new boolean[]{true, false}) {
			if (!forward) {
				diverge("same.frag", "main's own");
			}
			for (String path : List.of("secret", "changed.frag",
					"opens/mine.frag")) {
				String had = new File(sky, path).exists() ? read(path) : null;
				write(path, "mine");
				Map<String, String> before = files(sky);

				assertEquals(List.of(path), Branches.merge(sky, "glow", "main",
						Set.of()).changed().inTheWay());

				assertEquals(before, files(sky));
				if (had != null) {
					write(path, had);
				} else {
					delete(path);
				}
			}
		}
	}

	@Test
	public void historiesWithNothingInCommonAreNotMerged() throws Exception {
		git(sky, "checkout", "-q", "--orphan", "alone");
		git(sky, "-c", "user.name=a", "-c", "user.email=a@b", "commit", "-q",
				"-m", "alone");
		git(sky, "checkout", "-q", "main");
		Map<String, String> before = files(sky);
		try {
			Branches.merge(sky, "alone", "main", Set.of());
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.UNRELATED, e.problem);
		}
		assertEquals(before, files(sky));
		assertFalse(new File(sky, ".git/MERGE_BRANCH").exists());
	}

	// The menu said main, but a change cut short ends on another first.
	@Test
	public void aMergeGoesIntoNoOtherBranchThanTheOneNamed()
			throws Exception {
		git(sky, "branch", "dusk");
		write(".git/SWITCHING", "dusk");
		String dusk = git(sky, "rev-parse", "dusk");
		try {
			Branches.merge(sky, "glow", "main", Set.of());
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.CHANGED, e.problem);
		}
		assertEquals(dusk, git(sky, "rev-parse", "dusk"));
	}

	@Test
	public void undoDoesNotTakeTheNameOfANewBranch() throws Exception {
		Branches.Deleted deleted = Branches.delete(sky, "glow");
		git(sky, "branch", "glow", "main");
		String tip = git(sky, "rev-parse", "glow");
		try {
			Branches.restore(sky, deleted);
			fail();
		} catch (Repo.Failure e) {
			assertEquals(tip, git(sky, "rev-parse", "glow"));
		}
		git(sky, "branch", "-D", "glow");
		git(sky, "branch", "glow/x", "main");
		try {
			Branches.restore(sky, deleted);
			fail();
		} catch (Repo.Failure e) {
			assertEquals(tip, git(sky, "rev-parse", "glow/x"));
		}
	}

	@Test
	public void theLockOfPackedBranchesAnEndedProcessLeftStopsNoDelete()
			throws Exception {
		git(sky, "pack-refs", "--all");
		write(".git/packed-refs.lock", "");

		Branches.Deleted deleted = Branches.delete(sky, "glow");

		assertEquals("main", git(sky, "branch", "--format=%(refname:short)"));
		Branches.restore(sky, deleted);
	}

	// Files that a change cut short has in its way are no reason to keep
	// another branch, but its own has the files written already.
	@Test
	public void besideAChangeCutShortOnlyItsBranchIsKept() throws Exception {
		git(sky, "branch", "dusk");
		cutShort();

		Branches.delete(sky, "dusk");
		try {
			Branches.delete(sky, "glow");
			fail();
		} catch (Repo.Failure e) {
			assertEquals("glow", Branches.pending(sky));
		}
	}

	@Test
	public void aNewBranchOutOfAChangeCutShortHasOnlyOnesOwnChanges()
			throws Exception {
		File twin = temporary.newFolder("twin");
		copy(sky, twin);
		git(twin, "checkout", "-q", "glow");
		Map<String, String> want = files(twin);
		git(sky, "checkout", "-q", "--detach");
		git(sky, "-c", "user.name=a", "-c", "user.email=a@b", "commit", "-q",
				"--allow-empty", "-m", "on no branch");
		Map<String, String> before = files(sky);
		write(".git/SWITCHING", "glow");
		layPart(sky, List.of("changed.frag", "gone.frag", "opens",
				"opens/in.frag", "secret", "turns", "turns/in.frag"), want);
		write("new.frag", "mine");

		assertTrue(Branches.create(sky, "kept").done());

		before.put("new.frag", "mine");
		assertEquals(before, files(sky));
		assertEquals("?? new.frag", git(sky, "status", "--porcelain"));
		assertNull(Branches.pending(sky));
	}

	// The files at paths as want has them, deletions first, as Git's checkout
	// clears the way.
	private static void layPart(File folder, List<String> paths,
			Map<String, String> want) throws IOException {
		for (String path : paths) {
			File file = new File(folder, path);
			if (!want.containsKey(path) && file.isFile()) {
				Files.delete(file.toPath());
			}
		}
		for (String path : paths) {
			if (want.containsKey(path)) {
				File file = new File(folder, path);
				Repo.delete(file);
				for (File up = file.getParentFile(); !up.equals(folder);
						up = up.getParentFile()) {
					if (up.isFile()) {
						up.delete();
					}
				}
				file.getParentFile().mkdirs();
				Files.writeString(file.toPath(), want.get(path));
			}
		}
	}

	private void assertStopped(String path) throws Exception {
		Branches.Changed change = Branches.change(sky, "glow", Set.of());
		assertTrue(change.inTheWay().toString(),
				change.inTheWay().contains(path));
		assertEquals("main", branch());
	}

	private String branch() {
		return Repo.branch(sky);
	}

	private void commit(String message) throws Exception {
		Changes.commit(sky, Changes.look(sky, Set.of()).files(), message,
				ANNA);
	}

	private void write(String path, String text) throws IOException {
		File file = new File(sky, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private void delete(String path) {
		Repo.delete(new File(sky, path));
	}

	private String read(String path) throws IOException {
		return new String(Files.readAllBytes(new File(sky, path).toPath()),
				StandardCharsets.UTF_8);
	}

	private static List<String> union(Map<String, String> one,
			Map<String, String> other) {
		java.util.TreeSet<String> all = new java.util.TreeSet<>(one.keySet());
		all.addAll(other.keySet());
		return new ArrayList<>(all);
	}

	// Every file but Git's own, with its text.
	private static Map<String, String> files(File folder) throws IOException {
		Map<String, String> files = new TreeMap<>();
		Path root = folder.toPath();
		try (Stream<Path> walk = Files.walk(root)) {
			for (Path path : walk.filter(Files::isRegularFile)
					.collect(Collectors.toList())) {
				String name = root.relativize(path).toString();
				if (!name.startsWith(".git/")) {
					files.put(name, new String(Files.readAllBytes(path),
							StandardCharsets.UTF_8));
				}
			}
		}
		return files;
	}

	private static void copy(File from, File to) throws IOException {
		try (Stream<Path> walk = Files.walk(from.toPath())) {
			for (Path path : walk.collect(Collectors.toList())) {
				Path at = to.toPath().resolve(from.toPath().relativize(path));
				if (Files.isDirectory(path)) {
					Files.createDirectories(at);
				} else {
					Files.copy(path, at, StandardCopyOption.COPY_ATTRIBUTES,
							StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}

	// Git itself, on the same folder.
	private static String git(File folder, String... arguments)
			throws Exception {
		List<String> command = new ArrayList<>(List.of("git", "-C",
				folder.getPath(), "-c", "core.autocrlf=false",
				// Else it goes on behind the test, in the folder it reads.
				"-c", "maintenance.auto=false", "-c", "gc.auto=0"));
		command.addAll(List.of(arguments));
		Process process = new ProcessBuilder(command)
				.redirectErrorStream(true).start();
		String out;
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(
				process.getInputStream(), StandardCharsets.UTF_8))) {
			out = reader.lines().collect(Collectors.joining("\n"));
		}
		assertEquals(out, 0, process.waitFor());
		return out;
	}
}
