package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** A folder becomes a repository, and its first push. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class InitTest {
	private static final Repo.Progress QUIET = new Repo.Progress() {
		@Override
		public void step(Repo.Step step, int done, int total) {
		}

		@Override
		public boolean cancelled() {
			return false;
		}
	};
	private static final Changes.Author ANNA =
			new Changes.Author("anna", "a@example.org");

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private File library;
	private File sky;
	private File served;
	private GitServer server;

	@Before
	public void makeAFolder() throws Exception {
		ChangesTest.home(temporary.newFolder("home"));
		FS.FileStoreAttributes.setBackground(true);
		Changes.keep(ANNA);
		library = temporary.newFolder("library");
		sky = new File(library, "sky");
		write(sky, "sky.glsl", "sky");
		write(sky, "LICENSE", "mine");
		served = temporary.newFolder("served");
		server = new GitServer(served);
	}

	@After
	public void close() throws Exception {
		server.close();
	}

	@Test
	public void theFolderIsARepositoryAndARepositoryInItStaysItsOwn()
			throws Exception {
		write(sky, "deep/er/Rain.frag", "rain");
		write(sky, "waves/Waves.frag", "waves");
		Git.init().setDirectory(new File(sky, "waves")).call().close();
		write(sky, "deep/er/.git", "gitdir: elsewhere");

		assertEquals(List.of("deep/er", "waves"), Init.init(library, sky));

		try (Git git = Git.open(sky)) {
			assertEquals("main", git.getRepository().getBranch());
			assertNull(git.getRepository().resolve(Constants.HEAD));
		}
		assertFalse(new File(library, Repo.STAGING).exists());
		List<String> listed = new ArrayList<>();
		for (Changes.Change change : Changes.look(sky, Set.of()).files()) {
			listed.add(change.path());
		}
		assertEquals(List.of("LICENSE", "sky.glsl"), listed);
		assertEquals("waves", read(sky, "waves/Waves.frag"));
	}

	@Test
	public void whatIsThereAlreadyIsNotTouched() throws Exception {
		write(sky, ".git", "gitdir: elsewhere");
		try {
			Init.init(library, sky);
			fail();
		} catch (Repo.Failure e) {
			assertEquals("gitdir: elsewhere", read(sky, ".git"));
		}
		assertFalse(new File(library, Repo.STAGING).exists());
		assertFalse(Init.undo(library, sky));
	}

	@Test
	public void undoRemovesGitWhileThereIsNoCommit() throws Exception {
		Init.init(library, sky);
		assertTrue(Init.undo(library, sky));
		assertFalse(new File(sky, ".git").exists());
		assertEquals("sky", read(sky, "sky.glsl"));
		assertFalse(new File(library, Repo.STAGING).exists());

		Init.init(library, sky);
		commit();
		assertFalse(Init.undo(library, sky));
		assertTrue(new File(sky, ".git/HEAD").isFile());
	}

	@Test
	public void theFirstPushToAnEmptyRepositoryKeepsTheAddress()
			throws Exception {
		Init.init(library, sky);
		commit();
		assertTrue(Changes.look(sky, Set.of()).unpublished());
		bare("new.git");
		String url = server.url("new.git");

		assertNull(Repo.look(sky, url, QUIET, null, null, false));
		assertNull("asking keeps nothing", Repo.remote(sky));
		Repo.Pushed pushed = Repo.push(sky, QUIET, null, null, false, url);

		assertTrue(pushed.moved());
		assertEquals(url, Repo.remote(sky));
		assertEquals(0, Changes.look(sky, Set.of()).waiting());
		assertEquals("Already up to date", 0,
				Repo.merge(sky, Set.of()).files());
		write(sky, "sky.glsl", "more");
		commit();
		assertEquals(1, Repo.push(sky, QUIET).commits());
	}

	@Test
	public void anAddressWithNothingBehindItIsNotKept() throws Exception {
		Init.init(library, sky);
		commit();
		try {
			Repo.look(sky, server.url("none.git"), QUIET, null, null, false);
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.NO_REPOSITORY, e.problem);
		}
		assertNull(Repo.remote(sky));
	}

	@Test
	public void aHostThatIsNotEmptyIsAskedAboutAndJoined() throws Exception {
		Init.init(library, sky);
		commit();
		host("new.git", "master", "README.md", "theirs");
		String url = server.url("new.git");

		Repo.Held held = Repo.look(sky, url, QUIET, null, null, false);
		assertNotNull(held);
		assertEquals("master", held.branch());
		assertEquals(List.of("README.md"), held.files());
		assertNull(Repo.remote(sky));
		try (Git git = Git.open(sky)) {
			assertTrue(git.getRepository().getRefDatabase()
					.getRefsByPrefix("refs/look/").isEmpty());
		}
		assertFalse(new File(sky, "README.md").exists());

		pullAndPush(url, held);

		assertEquals("theirs", read(sky, "README.md"));
		assertEquals("mine", read(sky, "LICENSE"));
		assertEquals(0, Changes.look(sky, Set.of()).waiting());
		assertFalse(new File(sky, ".git/" + Repo.JOINING).exists());
		try (Git git = Git.open(new File(served, "new.git"))) {
			assertEquals(git.getRepository().resolve("master"),
					head());
			assertNull(git.getRepository().resolve("main"));
		}
	}

	@Test
	public void aPushThatIsRefusedAfterTheLookSaysWhoHasTheCommits()
			throws Exception {
		Init.init(library, sky);
		commit();
		host("new.git", "main", "README.md", "theirs");
		try {
			Repo.push(sky, QUIET, null, null, false, server.url("new.git"));
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.PARTED, e.problem);
		}
		assertNull("no remote to pull from", Repo.remote(sky));
	}

	@Test
	public void twoLicencesGoToTheMergeAndNeitherIsLost() throws Exception {
		Init.init(library, sky);
		commit();
		host("new.git", "main", "LICENSE", "theirs");
		String url = server.url("new.git");
		Init.join(sky, url, "main");
		Repo.fetch(sky, QUIET);

		assertTrue(Repo.merge(sky, Set.of()).open());
		assertEquals("LICENSE", Merge.look(sky).conflicts().get(0).path());
		assertTrue(read(sky, "LICENSE").contains("mine"));
		assertTrue(read(sky, "LICENSE").contains("theirs"));
		Merge.abort(sky);
		assertEquals("mine", read(sky, "LICENSE"));
	}

	@Test
	public void ownFilesThatAreNotCommittedStopThePull() throws Exception {
		Init.init(library, sky);
		write(sky, ".gitignore", "secret\n");
		commit();
		write(sky, "secret", "mine alone");
		host("new.git", "main", "secret", "theirs");
		Init.join(sky, server.url("new.git"), "main");
		Repo.fetch(sky, QUIET);

		assertEquals(List.of("secret"), Repo.merge(sky, Set.of()).changed());
		assertEquals("mine alone", read(sky, "secret"));
	}

	@Test
	public void aPullThatWasNotAskedForStillRefusesStrangers()
			throws Exception {
		Init.init(library, sky);
		commit();
		host("new.git", "main", "README.md", "theirs");
		Init.join(sky, server.url("new.git"), "main");
		Files.delete(new File(sky, ".git/" + Repo.JOINING).toPath());
		Repo.fetch(sky, QUIET);
		try {
			Repo.merge(sky, Set.of());
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.UNRELATED, e.problem);
		}
	}

	@Test
	public void aBranchSomebodyNamedGoesBesideWhatIsThere() throws Exception {
		Init.init(library, sky);
		commit();
		try (Git git = Git.open(sky)) {
			git.branchRename().setNewName("glow").call();
		}
		host("new.git", "main", "README.md", "theirs");

		assertNull(Repo.look(sky, server.url("new.git"), QUIET, null, null,
				false));
	}

	@Test
	public void aHostThatHasAllOfItAlreadyIsNotAskedAbout() throws Exception {
		Init.init(library, sky);
		commit();
		bare("new.git");
		String url = server.url("new.git");
		Repo.push(sky, QUIET, null, null, false, url);
		write(sky, "sky.glsl", "more");
		commit();
		try (Git git = Git.open(sky)) {
			git.getRepository().getConfig().unsetSection("remote", "origin");
			git.getRepository().getConfig().save();
		}

		assertNull(Repo.look(sky, url, QUIET, null, null, false));
	}

	// A look that breaks off or is cancelled leaves no half a pack behind.
	@Test
	public void aLookCutShortLeavesNoFilesInTheRepository() throws Exception {
		Init.init(library, sky);
		commit();
		byte[] big = new byte[400_000];
		new java.util.Random(1).nextBytes(big);
		host("new.git", "main", "big", new String(big,
				StandardCharsets.ISO_8859_1));
		String url = server.url("new.git");
		List<String> before = files(new File(sky, ".git/objects"));

		server.breakAfter = 50_000;
		try {
			Repo.look(sky, url, QUIET, null, null, false);
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.BROKEN, e.problem);
		}
		assertEquals(before, files(new File(sky, ".git/objects")));

		server.breakAfter = 0;
		boolean[] stop = {false};
		try {
			Repo.look(sky, url, new Repo.Progress() {
				@Override
				public void step(Repo.Step step, int done, int total) {
					stop[0] = step == Repo.Step.RECEIVING;
				}

				@Override
				public boolean cancelled() {
					return stop[0];
				}
			}, null, null, false);
			fail();
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.CANCELLED, e.problem);
		}
		assertEquals(before, files(new File(sky, ".git/objects")));
	}

	private static List<String> files(File folder) throws IOException {
		try (java.util.stream.Stream<java.nio.file.Path> walk =
				Files.walk(folder.toPath())) {
			return walk.filter(Files::isRegularFile)
					.map(folder.toPath()::relativize)
					.map(Object::toString).sorted()
					.collect(java.util.stream.Collectors.toList());
		}
	}

	@Test
	public void theHostsDefaultBranchIsTheOneJoined() throws Exception {
		Init.init(library, sky);
		commit();
		host("new.git", "develop", "README.md", "theirs");
		try (Git git = Git.open(new File(served, "new.git"))) {
			git.branchCreate().setName("a-try").setStartPoint("develop")
					.call();
		}

		Repo.Held held = Repo.look(sky, server.url("new.git"), QUIET, null,
				null, false);

		assertEquals("develop", held.branch());
	}

	@Test
	public void aNameAWrongHostGaveIsNotTakenForOnesOwn() throws Exception {
		Init.init(library, sky);
		commit();
		host("wrong.git", "develop", "README.md", "wrong");
		host("right.git", "main", "README.md", "right");
		Init.join(sky, server.url("wrong.git"), "develop");

		Repo.Held held = Repo.look(sky, server.url("right.git"), QUIET, null,
				null, false);
		assertEquals("main", held.branch());
		Init.join(sky, server.url("right.git"), held.branch());
		try (Git git = Git.open(sky)) {
			assertEquals("main", git.getRepository().getBranch());
		}
	}

	@Test
	public void aNameAWrongHostGaveToABranchThatWasThereIsNotTakenEither()
			throws Exception {
		Init.init(library, sky);
		commit();
		try (Git git = Git.open(sky)) {
			git.branchCreate().setName("develop").call();
		}
		host("wrong.git", "develop", "README.md", "wrong");
		host("right.git", "main", "README.md", "right");
		Init.join(sky, server.url("wrong.git"), "develop");

		Repo.Held held = Repo.look(sky, server.url("right.git"), QUIET, null,
				null, false);

		assertEquals("main", held.branch());
	}

	@Test
	public void anAddressNothingWentToCanBeReplaced() throws Exception {
		Init.init(library, sky);
		commit();
		host("new.git", "main", "README.md", "theirs");
		Init.join(sky, server.url("new.git"), "main");
		Repo.fetch(sky, QUIET);
		Repo.merge(sky, Set.of());
		assertTrue(Changes.look(sky, Set.of()).unpublished());
		bare("other.git");
		String url = server.url("other.git");

		assertNull(Repo.look(sky, url, QUIET, null, null, false));
		assertTrue(Repo.push(sky, QUIET, null, null, false, url).moved());

		assertEquals(url, Repo.remote(sky));
		assertFalse(Changes.look(sky, Set.of()).unpublished());
		try (Git git = Git.open(sky)) {
			assertEquals(1, git.getRepository().getConfig()
					.getStringList("remote", "origin", "url").length);
		}
	}

	private void pullAndPush(String url, Repo.Held held) throws Exception {
		Init.join(sky, url, held.branch());
		Repo.fetch(sky, QUIET);
		Repo.Pulled pulled = Repo.merge(sky, Set.of());
		assertTrue(pulled.merged());
		assertTrue(Repo.push(sky, QUIET).moved());
	}

	private void commit() throws Exception {
		Changes.commit(sky, Changes.look(sky, Set.of()).files(), "go", ANNA);
	}

	private org.eclipse.jgit.lib.ObjectId head() throws IOException {
		try (Git git = Git.open(sky)) {
			return git.getRepository().resolve(Constants.HEAD);
		}
	}

	private void bare(String name) throws Exception {
		Git.init().setBare(true).setDirectory(new File(served, name)).call()
				.close();
	}

	// A repository on the host with one file on branch.
	private void host(String name, String branch, String file, String text)
			throws Exception {
		File source = temporary.newFolder();
		try (Git git = Git.init().setInitialBranch(branch)
				.setDirectory(source).call()) {
			write(source, file, text);
			git.add().addFilepattern(".").call();
			git.commit().setMessage("theirs").setSign(false)
					.setAuthor("b", "b@example.org")
					.setCommitter("b", "b@example.org").call();
		}
		Git.cloneRepository().setBare(true).setURI(source.toURI().toString())
				.setDirectory(new File(served, name)).call().close();
	}

	private static void write(File folder, String path, String text)
			throws IOException {
		File file = new File(folder, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private static String read(File folder, String path) throws IOException {
		return new String(Files.readAllBytes(new File(folder, path).toPath()),
				StandardCharsets.UTF_8);
	}
}
