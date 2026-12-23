package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Random;


public class RepoTest {
	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private File library;
	private File served;
	private File work;
	private Git author;
	private GitServer server;

	private static final Repo.Progress QUIET = new Repo.Progress() {
		@Override
		public void step(Repo.Step step, int done, int total) {
		}

		@Override
		public boolean cancelled() {
			return false;
		}
	};

	@Before
	public void serve() throws Exception {
		// Nothing of this Mac's configuration, and JGit measures the disk
		// beside the test instead of holding it up.
		FS.DETECTED.setUserHome(temporary.newFolder("home"));
		FS.FileStoreAttributes.setBackground(true);
		library = temporary.newFolder("library");
		served = temporary.newFolder("served");
		work = temporary.newFolder("work");
		Git.init().setBare(true).setDirectory(new File(served, "sky.git"))
				.call().close();
		author = Git.init().setDirectory(work).call();
		author.remoteAdd().setName("origin").setUri(new URIish(
				new File(served, "sky.git").getPath())).call();
		server = new GitServer(served);
	}

	@After
	public void stop() throws IOException {
		author.close();
		server.close();
	}

	@Test
	public void cloneMakesAWholeFolder() throws Exception {
		write("Sunset drive.frag", "sun");
		write("Небо/雨 rain.frag", "rain");
		publish();
		File folder = cloned("sky");
		assertEquals("sun", read(folder, "Sunset drive.frag"));
		assertEquals("rain", read(folder, "Небо/雨 rain.frag"));
		assertTrue(new File(folder, ".git").isDirectory());
		assertFalse(new File(library, Repo.STAGING).exists());
	}

	@Test
	public void cancelWhileReceivingKeepsNothing() throws Exception {
		byte[] noise = new byte[200_000];
		new Random(1).nextBytes(noise);
		for (int i = 0; i < 5; ++i) {
			noise[0] = (byte) i;
			Files.write(new File(work, i + ".bin").toPath(), noise);
		}
		publish();
		boolean[] cancelled = {false};
		File into = Repo.stage(library);
		assertProblem(Repo.Problem.CANCELLED, () -> Repo.clone(
				server.url("sky.git"), into, new Repo.Progress() {
					@Override
					public void step(Repo.Step step, int done, int total) {
						cancelled[0] |= step == Repo.Step.RECEIVING;
					}

					@Override
					public boolean cancelled() {
						return cancelled[0];
					}
				}));
		Repo.discard(into);
		assertTrue(cancelled[0]);
		assertArrayEquals(new String[0], library.list());
	}

	@Test
	public void aTakenNameIsLeftAsItIs() throws Exception {
		write("a.frag", "new");
		publish();
		Files.createDirectory(new File(library, "sky").toPath());
		File into = Repo.stage(library);
		Repo.clone(server.url("sky.git"), into, QUIET);
		assertFalse(Repo.place(into, new File(library, "sky")));
		Repo.discard(into);
		assertArrayEquals(new String[0], new File(library, "sky").list());
		assertArrayEquals(new String[]{"sky"}, library.list());
	}

	@Test
	public void noRepositoryNoServerAndABrokenConnection() throws Exception {
		assertProblem(Repo.Problem.NO_REPOSITORY, () -> Repo.clone(
				server.url("secret.git"), Repo.stage(library), QUIET));
		int free;
		try (ServerSocket socket = new ServerSocket(0)) {
			free = socket.getLocalPort();
		}
		assertProblem(Repo.Problem.UNREACHABLE, () -> Repo.clone(
				"http://127.0.0.1:" + free + "/a.git", Repo.stage(library),
				QUIET));
		byte[] noise = new byte[200_000];
		new Random(2).nextBytes(noise);
		Files.write(new File(work, "noise.bin").toPath(), noise);
		publish();
		server.breakAfter = 50_000;
		File into = Repo.stage(library);
		assertProblem(Repo.Problem.BROKEN,
				() -> Repo.clone(server.url("sky.git"), into, QUIET));
		Repo.discard(into);
		assertFalse(into.exists());
	}

	@Test
	public void whatIsNotTheConnectionSaysItsOwnReason() throws Exception {
		write("a.frag", "a");
		publish();
		File into = Repo.stage(library);
		assertProblem(Repo.Problem.OTHER, () -> Repo.clone(
				server.url("sky.git"), into, new Repo.Progress() {
					@Override
					public void step(Repo.Step step, int done, int total) {
						if (step == Repo.Step.RECEIVING) {
							throw new OutOfMemoryError("a huge object");
						}
					}

					@Override
					public boolean cancelled() {
						return false;
					}
				}));
		Repo.discard(into);
	}

	@Test
	public void theNextCloneClearsWhatAnEndedProcessLeft() throws Exception {
		File left = new File(library, Repo.STAGING + "/c123/.git");
		assertTrue(left.mkdirs());
		File into = Repo.stage(library);
		assertFalse(left.getParentFile().exists());
		// A second clone leaves the first one, which still runs, alone.
		File second = Repo.stage(library);
		assertTrue(into.exists());
		Repo.discard(into);
		Repo.discard(second);
		assertArrayEquals(new String[0], library.list());
	}

	@Test
	public void anEmptyRepositoryIsAFolder() throws Exception {
		assertArrayEquals(new String[]{".git"}, cloned("sky").list());
	}

	private File cloned(String name) throws Exception {
		File into = Repo.stage(library);
		Repo.clone(server.url("sky.git"), into, QUIET);
		File folder = new File(library, name);
		assertTrue(Repo.place(into, folder));
		return folder;
	}

	private void write(String path, String text) throws IOException {
		put(work, path, text);
	}

	private static void put(File folder, String path, String text)
			throws IOException {
		File file = new File(folder, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private static String read(File folder, String path) throws IOException {
		return new String(Files.readAllBytes(new File(folder, path).toPath()),
				StandardCharsets.UTF_8);
	}

	// Commit all of the working folder and push it, as from a PC.
	private void publish() throws GitAPIException, URISyntaxException {
		author.add().addFilepattern(".").call();
		author.add().setUpdate(true).addFilepattern(".").call();
		author.commit().setMessage("change").setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
		author.push().call();
	}

	private interface Network {
		void run() throws Repo.Failure;
	}

	private static void assertProblem(Repo.Problem problem, Network network) {
		try {
			network.run();
			fail("no failure");
		} catch (Repo.Failure e) {
			assertEquals(e.getMessage(), problem, e.problem);
		}
	}
}
