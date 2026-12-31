package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;

import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;

import org.apache.sshd.common.config.keys.KeyUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryBuilder;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** A private repository: this phone's key and the host's, against sshd. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SshTest {
	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	@Rule
	public final FakeKeyStore keys = new FakeKeyStore();

	private static final Repo.Progress QUIET = new Repo.Progress() {
		@Override
		public void step(Repo.Step step, int done, int total) {
		}

		@Override
		public boolean cancelled() {
			return false;
		}
	};

	private File home;
	private File library;
	private File served;
	private Git author;
	private SshGitServer server;

	@Before
	public void serve() throws Exception {
		home = temporary.newFolder("home");
		ChangesTest.home(home);
		Changes.keep(new Changes.Author("anna", "anna@example.org"));
		FS.FileStoreAttributes.setBackground(true);
		library = temporary.newFolder("library");
		served = temporary.newFolder("served");
		Git.init().setBare(true).setDirectory(new File(served, "sky.git"))
				.call().close();
		author = Git.cloneRepository().setURI(
						new File(served, "sky.git").toURI().toString())
				.setDirectory(temporary.newFolder("work")).call();
		publish("a.frag", "sun".getBytes());
		server = new SshGitServer(served, "EC", 0);
	}

	@After
	public void stop() throws Exception {
		author.close();
		server.close();
	}

	@Test
	public void aPrivateRepositoryIsClonedAndPulledOnceBothKeysAreKnown()
			throws Exception {
		String url = server.url("sky.git");
		Repo.Failure failure = refused(Repo.Problem.KEY_NEW, url);
		server.allow(failure.ssh.key);
		failure = refused(Repo.Problem.HOST_UNKNOWN, url);
		assertEquals(KeyUtils.getFingerPrint(server.key.getPublic()),
				failure.ssh.hosts.fingerprint());
		failure.ssh.hosts.trust();
		File sky = cloned(url, "sky");
		assertEquals("sun", Files.readString(sky.toPath().resolve("a.frag")));

		publish("a.frag", "moon".getBytes());
		Repo.fetch(sky, QUIET);
		assertEquals(1, Repo.merge(sky, Set.of()).files());
		assertEquals("moon", Files.readString(sky.toPath().resolve("a.frag")));

		// A second folder, and other ways to write the address.
		cloned(url + "/", "again");
		cloned(url.replace("git@", ""), "third");
		assertEquals(1, FakeKeyStore.KEYS.size());
	}

	@Test
	public void aKeyTheHostDoesNotKnowIsAskedForAgain() throws Exception {
		String url = server.url("sky.git");
		String first = refused(Repo.Problem.KEY_NEW, url).ssh.key.line();
		refused(Repo.Problem.HOST_UNKNOWN, url).ssh.hosts.trust();
		Repo.Failure failure = refused(Repo.Problem.KEY_UNKNOWN, url);
		assertEquals(first, failure.ssh.key.line());
		server.allow(failure.ssh.key);
		File sky = cloned(url, "sky");

		// As after the app was installed anew over a restored backup.
		FakeKeyStore.KEYS.clear();
		try {
			Repo.fetch(sky, QUIET);
			fail("no failure");
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.KEY_NEW, e.problem);
			assertNotEquals(first, e.ssh.key.line());
		}
	}

	@Test
	public void aHostWithAnotherKeyIsStopped() throws Exception {
		String url = server.url("sky.git");
		int port = server.port();
		server.allow(refused(Repo.Problem.KEY_NEW, url).ssh.key);
		refused(Repo.Problem.HOST_UNKNOWN, url).ssh.hosts.trust();
		File sky = cloned(url, "sky");
		// Another key, of the same kind and of another.
		for (String algorithm : new String[]{"EC", "RSA"}) {
			server.close();
			server = new SshGitServer(served, algorithm, port);
			server.allow(PhoneKey.of(Address.of(url).repository()));
			refused(Repo.Problem.HOST_CHANGED, url);
			try {
				Repo.fetch(sky, QUIET);
				fail("no failure");
			} catch (Repo.Failure e) {
				assertEquals(Repo.Problem.HOST_CHANGED, e.problem);
			}
		}
	}

	// As on Android, where JSch cannot check an Ed25519 key.
	@Test
	public void aHostWithOnlyAnEd25519KeyIsNamed() throws Exception {
		String kinds = JSch.getConfig("server_host_key");
		JSch.setConfig("server_host_key", "ecdsa-sha2-nistp256,rsa-sha2-256");
		try {
			server.close();
			server = new SshGitServer(served, "Ed25519", 0);
			String url = server.url("sky.git");
			server.allow(refused(Repo.Problem.KEY_NEW, url).ssh.key);
			try {
				Repo.clone(url, new File(library, "sky"), QUIET);
				fail("no failure");
			} catch (Repo.Failure e) {
				assertEquals(Repo.Problem.HOST_ED25519, e.problem);
				assertEquals("127.0.0.1", e.getMessage());
			}
		} finally {
			JSch.setConfig("server_host_key", kinds);
		}
	}

	@Test
	public void gitHubIsKnownAndAnotherPortIsAnotherHost() throws Exception {
		HostKeys hosts = new HostKeys(new File(home, "known_hosts"));
		byte[] other = PhoneKey.of("other").getPublicKeyBlob();
		byte[] github = Base64.getDecoder().decode(
				"AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBEmKSENj" +
						"QEezOmxkZMy7opKgwFB9nkt5YRrYMjNuG5N87uRgg6CLrbo5wAdT" +
						"/y6v0mKV0U2w0WZ2YB/++Tpockg=");
		assertEquals(HostKeyRepository.CHANGED,
				hosts.check("github.com", other));
		assertEquals(HostKeyRepository.OK, hosts.check("GitHub.com", github));
		// Its keys are published for this address too, not for www.
		assertEquals(HostKeyRepository.OK,
				hosts.check("[ssh.github.com]:443", github));
		assertEquals(HostKeyRepository.CHANGED,
				hosts.check("[ssh.github.com]:443", other));
		assertEquals(HostKeyRepository.NOT_INCLUDED,
				hosts.check("www.github.com", github));
		assertEquals(HostKeyRepository.NOT_INCLUDED,
				hosts.check("git.example.org", other));
		hosts.trust();
		// Read again from the file, which holds nothing of GitHub.
		hosts = new HostKeys(new File(home, "known_hosts"));
		assertEquals(HostKeyRepository.OK,
				hosts.check("git.example.org", other));
		assertEquals(HostKeyRepository.CHANGED,
				hosts.check("git.example.org", github));
		assertEquals("SHA256:p2QAMXNIC1TJYWeIOttrVc98/R1BUFWu3/LiyKgUfQM",
				hosts.fingerprint());
		assertEquals(HostKeyRepository.NOT_INCLUDED,
				hosts.check("[git.example.org]:2222", github));
		assertEquals(1, Files.readAllLines(
				new File(home, "known_hosts").toPath()).size());
	}

	@Test
	public void noRepositoryNoServerAndABrokenConnection() throws Exception {
		String url = server.url("sky.git");
		server.allow(refused(Repo.Problem.KEY_NEW, url).ssh.key);
		refused(Repo.Problem.HOST_UNKNOWN, url).ssh.hosts.trust();
		String none = server.url("none.git");
		server.allow(refused(Repo.Problem.KEY_NEW, none).ssh.key);
		refused(Repo.Problem.NO_REPOSITORY, none);

		byte[] large = new byte[300_000];
		new Random(1).nextBytes(large);
		publish("large.png", large);
		server.breakAfter = 100_000;
		refused(Repo.Problem.BROKEN, url);

		int closed;
		try (ServerSocket socket = new ServerSocket(0)) {
			closed = socket.getLocalPort();
		}
		String gone = "ssh://git@127.0.0.1:" + closed + "/sky.git";
		refused(Repo.Problem.KEY_NEW, gone);
		refused(Repo.Problem.UNREACHABLE, gone);
	}

	@Test
	public void aConnectionLostWhileSigningInIsNoMatterOfTheKey()
			throws Exception {
		String url = server.url("sky.git");
		server.allow(refused(Repo.Problem.KEY_NEW, url).ssh.key);
		refused(Repo.Problem.HOST_UNKNOWN, url).ssh.hosts.trust();
		server.endAtSignIn = true;
		refused(Repo.Problem.BROKEN, url);
		server.endAtSignIn = false;
		cloned(url, "sky");
	}

	// JGit fetches from the first.
	@Test
	public void ofTwoAddressesTheFirstNamesTheKey() throws Exception {
		String url = server.url("sky.git");
		server.allow(refused(Repo.Problem.KEY_NEW, url).ssh.key);
		refused(Repo.Problem.HOST_UNKNOWN, url).ssh.hosts.trust();
		File sky = cloned(url, "sky");
		try (Git git = Git.open(sky)) {
			git.getRepository().getConfig().setStringList("remote", "origin",
					"url", List.of(url, server.url("other.git")));
			git.getRepository().getConfig().save();
		}
		Repo.fetch(sky, QUIET);
		assertEquals(url, Repo.remote(sky));
	}

	@Test
	public void aCommitIsPushedOnceAndNeverByForce() throws Exception {
		File sky = known("sky.git", "sky");
		File second = cloned(server.url("sky.git"), "second");
		change(sky, "b.frag", "star");
		change(sky, "b.frag", "stars");
		assertEquals(2, waiting(sky));
		assertEquals(new Repo.Pushed(true, 2, branch(sky)),
				Repo.push(sky, QUIET));
		assertEquals(head(sky), there("sky.git"));
		assertEquals(0, waiting(sky));
		assertFalse(Repo.push(sky, QUIET).moved());

		// The other folder of that repository does not have them: a Pull
		// helps until it has commits of its own.
		assertEquals("127.0.0.1",
				notPushed(Repo.Problem.BEHIND, second).getMessage());
		change(second, "c.frag", "rain");
		ObjectId rain = head(second);
		assertEquals("127.0.0.1",
				notPushed(Repo.Problem.PARTED, second).getMessage());
		assertEquals(head(sky), there("sky.git"));
		assertEquals(rain, head(second));
		assertEquals(1, waiting(second));

		// Nor when it knows them, until a merge has both.
		Repo.fetch(second, QUIET);
		notPushed(Repo.Problem.PARTED, second);
		assertEquals(head(sky), there("sky.git"));
		assertEquals(rain, head(second));
		assertTrue(Repo.merge(second, Set.of()).merged());
		assertEquals(2, Repo.push(second, QUIET).commits());
		assertEquals(head(second), there("sky.git"));
	}

	@Test
	public void aCloneOverHttpsGivenTheKeyIsPushedOverSshAndFetchedAsBefore()
			throws Exception {
		File sky = known("sky.git", "sky");
		change(sky, "b.frag", "star");
		String https = "https://github.com/Anna/Sky.git";
		try (Git git = Git.open(sky)) {
			git.getRepository().getConfig().setString("remote", "origin",
					"url", https);
			git.getRepository().getConfig().save();
		}
		// An ended process left it.
		Files.createFile(new File(sky, ".git/config.lock").toPath());
		Repo.Failure failure = null;
		try {
			Repo.push(sky, QUIET, null, null, true);
		} catch (Repo.Failure e) {
			failure = e;
		}
		assertEquals(Repo.Problem.KEY_NEW, failure.problem);
		assertEquals("github.com/anna/sky", failure.ssh.address.repository());
		assertEquals("https://github.com/Anna/Sky/settings/keys/new",
				failure.ssh.address.keyPage());
		assertEquals(https, Repo.remote(sky));

		// Nothing is written for a key no host has taken; and one's own
		// pushurl stays.
		try (Git git = Git.open(sky)) {
			assertNull(git.getRepository().getConfig()
					.getString("remote", "origin", "pushurl"));
			git.getRepository().getConfig().setString("remote", "origin",
					"pushurl", server.url("sky.git"));
			git.getRepository().getConfig().save();
		}
		assertEquals(1, Repo.push(sky, QUIET).commits());
		assertEquals(head(sky), there("sky.git"));
		assertEquals(0, waiting(sky));
		assertEquals(https, Repo.remote(sky));
	}

	// Choosing the key for a pull fetches from the address it makes, which
	// is kept once the host has taken it.
	@Test
	public void aFetchWithTheKeyKeepsItsAddressAndItsBranches()
			throws Exception {
		File sky = known("sky.git", "sky");
		File other = cloned(server.url("sky.git"), "other");
		change(other, "b.frag", "star");
		Repo.push(other, QUIET);
		Repo.fetch(sky, QUIET, null, null, true);
		assertEquals(server.url("sky.git"), Repo.remote(sky));
		try (Git git = Git.open(sky)) {
			assertEquals(head(other), git.getRepository().resolve(
					"refs/remotes/origin/" + git.getRepository().getBranch()));
		}
	}

	@Test
	public void aKeyThatMayOnlyReadIsToldFromOneNobodyKnows()
			throws Exception {
		File sky = known("sky.git", "sky");
		change(sky, "b.frag", "star");
		server.refusal = SshGitServer.READ_ONLY;
		notPushed(Repo.Problem.KEY_READ_ONLY, sky);
		server.allowed.clear();
		notPushed(Repo.Problem.KEY_UNKNOWN, sky);
		Repo.delete(new File(served, "sky.git"));
		server.allow(PhoneKey.of(Address.of(server.url("sky.git"))
				.repository()));
		notPushed(Repo.Problem.NO_REPOSITORY, sky);
	}

	// Where JSch copies the input on a thread, a host that refuses between
	// the making of that thread and its start made it fail.
	@Test
	public void theReasonIsReadWheneverTheHostEndsTheCommand()
			throws Exception {
		known("sky.git", "sky");
		Ssh ssh = Ssh.of(server.url("sky.git"));
		CountDownLatch held = new CountDownLatch(1);
		server.atSignIn = () -> {
			Session session = ReflectionHelpers.getField(ssh, "signedIn");
			AtomicInteger made = new AtomicInteger();
			// The first is the connection's own.
			session.setThreadFactory(work -> made.getAndIncrement() == 0
					? new Thread(work)
					: heldUntilNoChannelIsLeft(work, session, held));
		};
		server.refusal = SshGitServer.READ_ONLY;
		server.atRefusal = in -> {
			try {
				// The input comes at once where no thread copies it.
				while (held.getCount() > 0 && in.available() == 0) {
					Thread.yield();
				}
			} catch (IOException e) {
				throw new AssertionError(e);
			}
		};
		assertEquals(SshGitServer.READ_ONLY, "ERROR: " + ssh.refusal(30));
	}

	// JSch names a thread before it starts it, which takes its monitor.
	private static Thread heldUntilNoChannelIsLeft(Runnable work,
			Session session, CountDownLatch held) {
		Thread thread = new Thread(work);
		new Thread(() -> {
			synchronized (thread) {
				held.countDown();
				List<?> channels = ReflectionHelpers.getField(session,
						"channels");
				while (!channels.isEmpty()) {
					Thread.yield();
				}
			}
		}).start();
		try {
			held.await();
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
		return thread;
	}

	// The key may read there, and more is not known.
	@Test
	public void whatElseRefusesAPushIsNoMatterOfTheKey() throws Exception {
		File sky = known("sky.git", "sky");
		change(sky, "b.frag", "star");
		server.refusal =
				"ERROR: This repository was archived so it is read-only.";
		assertEquals("This repository was archived so it is read-only.",
				notPushed(Repo.Problem.OTHER, sky).getMessage());
		// Others put it amid lines of their own.
		server.refusal = "remote: \nremote: ====\nremote: ERROR: You are not " +
				"allowed to push.\nremote: ====";
		assertEquals("You are not allowed to push.",
				notPushed(Repo.Problem.OTHER, sky).getMessage());
		server.refusal = "";
		notPushed(Repo.Problem.BROKEN, sky);
		server.refusal = null;
		assertEquals(1, Repo.push(sky, QUIET).commits());
	}

	@Test
	public void aDamagedRepositoryIsLeftAsItIs() throws Exception {
		File sky = known("sky.git", "sky");
		change(sky, "b.frag", "star");
		Path head = new File(sky, ".git/HEAD").toPath();
		for (String text : new String[]{null, "", "no branch"}) {
			if (text == null) {
				Files.delete(head);
			} else {
				Files.writeString(head, text);
			}
			Map<String, String> before = bytes(sky);
			notPushed(Repo.Problem.OTHER, sky);
			assertEquals(before, bytes(sky));
			if (text == null) {
				try {
					Repo.fetch(sky, QUIET);
					fail("no failure");
				} catch (Repo.Failure e) {
					assertEquals(before, bytes(sky));
				}
			}
		}
	}

	private static Map<String, String> bytes(File folder) throws Exception {
		Map<String, String> bytes = new TreeMap<>();
		try (Stream<Path> files = Files.walk(folder.toPath())) {
			for (Path file : files.collect(Collectors.toList())) {
				bytes.put(file.toString(), Files.isDirectory(file) ? ""
						: Arrays.toString(Files.readAllBytes(file)));
			}
		}
		return bytes;
	}

	// Another branch there has the commit already.
	@Test
	public void aBranchThatMovedWithoutNewCommitsIsPushed() throws Exception {
		File sky = known("sky.git", "sky");
		change(sky, "b.frag", "star");
		try (Git git = Git.open(sky)) {
			RefUpdate other = git.getRepository().updateRef(
					"refs/remotes/origin/other");
			other.setNewObjectId(head(sky));
			other.update();
		}
		assertEquals(0, waiting(sky));
		assertEquals(new Repo.Pushed(true, 0, branch(sky)),
				Repo.push(sky, QUIET));
		assertEquals(head(sky), there("sky.git"));
	}

	@Test
	public void aPushBrokenOffIsMadeUpForByTheNext() throws Exception {
		File sky = known("sky.git", "sky");
		ObjectId before = there("sky.git");
		byte[] large = new byte[300_000];
		new Random(1).nextBytes(large);
		Files.write(new File(sky, "large.png").toPath(), large);
		change(sky, "b.frag", "star");
		server.breakPushAfter = 100_000;
		notPushed(Repo.Problem.BROKEN, sky);
		assertEquals(before, there("sky.git"));
		assertEquals(1, waiting(sky));

		// All of it arrives, only the answer does not.
		server.breakPushAfter = 0;
		server.endAtReport = true;
		notPushed(Repo.Problem.BROKEN, sky);
		assertEquals(head(sky), there("sky.git"));
		assertEquals(1, waiting(sky));

		// What an ended app left is no bar.
		server.endAtReport = false;
		Files.createFile(new File(sky,
				".git/refs/remotes/origin/" + branch(sky) + ".lock").toPath());
		assertFalse(Repo.push(sky, QUIET).moved());
		assertEquals(0, waiting(sky));

		change(sky, "b.frag", "stars");
		server.close();
		notPushed(Repo.Problem.UNREACHABLE, sky);
		assertEquals(1, waiting(sky));
	}

	@Test
	public void theFirstPushOfAnEmptyRepositoryIsFollowed() throws Exception {
		Git.init().setBare(true).setDirectory(new File(served, "new.git"))
				.call().close();
		File here = known("new.git", "new");
		File late = cloned(server.url("new.git"), "late");
		assertFalse(Repo.push(here, QUIET).moved());
		change(here, "a.frag", "sun");
		assertEquals(1, Repo.push(here, QUIET).commits());
		assertEquals(0, waiting(here));
		Repo.fetch(here, QUIET);
		assertEquals(0, Repo.merge(here, Set.of()).files());

		// Both began one.
		change(late, "a.frag", "moon");
		notPushed(Repo.Problem.PARTED, late);
		Repo.fetch(late, QUIET);
		try {
			Repo.merge(late, Set.of());
			fail("no failure");
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.UNRELATED, e.problem);
		}
	}

	@Test
	public void whatTheServerRefusesIsSaidInItsWords() throws Exception {
		File sky = known("sky.git", "sky");
		change(sky, "b.frag", "star");
		server.atPush = () -> "protected branch";
		assertEquals("protected branch",
				notPushed(Repo.Problem.OTHER, sky).getMessage());
		assertEquals(1, waiting(sky));
	}

	// It is deleted while its commit is on the way.
	@Test
	public void aFolderDeletedMeanwhileDoesNotComeBack() throws Exception {
		File sky = known("sky.git", "sky");
		change(sky, "b.frag", "star");
		server.atPush = () -> {
			Repo.delete(sky);
			return null;
		};
		Repo.push(sky, QUIET);
		// Not all of it: Windows keeps the pack that is open.
		assertFalse(new File(sky, ".git/refs").exists());
	}

	@Test
	public void aFolderDeletedWhileTheKeyIsTriedDoesNotComeBack()
			throws Exception {
		File sky = known("sky.git", "sky");
		change(sky, "b.frag", "star");
		server.atPush = () -> {
			Repo.delete(sky);
			return null;
		};
		try {
			Repo.push(sky, QUIET, null, null, true);
		} catch (Repo.Failure e) {
			// As may be: the folder is gone.
		}
		assertFalse(new File(sky, ".git/config").exists());
	}

	// A clone of what is served by that name, with both keys known.
	private File known(String served, String name) throws Exception {
		String url = server.url(served);
		server.allow(refused(Repo.Problem.KEY_NEW, url).ssh.key);
		refused(Repo.Problem.HOST_UNKNOWN, url).ssh.hosts.trust();
		return cloned(url, name);
	}

	private static Repo.Failure notPushed(Repo.Problem problem, File folder) {
		try {
			Repo.push(folder, QUIET);
		} catch (Repo.Failure e) {
			assertEquals(e.getMessage(), problem, e.problem);
			assertEquals(e.getMessage(), e.ssh != null,
					problem.name().matches("KEY_.*|NO_REPOSITORY"));
			return e;
		}
		throw new AssertionError("no failure");
	}

	private static void change(File folder, String name, String text)
			throws Exception {
		Files.writeString(new File(folder, name).toPath(), text);
		Changes.commit(folder, Changes.look(folder, Set.of()).files(), text,
				new Changes.Author("anna", "anna@example.org"));
	}

	private static int waiting(File folder) throws Exception {
		return Changes.look(folder, Set.of()).waiting();
	}

	private static String branch(File folder) throws Exception {
		try (Git git = Git.open(folder)) {
			return git.getRepository().getBranch();
		}
	}

	private static ObjectId head(File folder) throws Exception {
		try (Git git = Git.open(folder)) {
			return git.getRepository().resolve("HEAD");
		}
	}

	private ObjectId there(String name) throws Exception {
		try (Repository repository = new RepositoryBuilder().setGitDir(
				new File(served, name)).build()) {
			return repository.resolve("HEAD");
		}
	}

	private Repo.Failure refused(Repo.Problem problem, String url)
			throws Exception {
		File into = Repo.stage(library);
		try {
			Repo.clone(url, into, QUIET);
			fail("no failure");
			return null;
		} catch (Repo.Failure e) {
			assertEquals(e.getMessage(), problem, e.problem);
			assertEquals(e.getMessage(), e.ssh != null,
					problem.name().matches("(KEY|HOST)_.*|NO_REPOSITORY"));
			return e;
		} finally {
			Repo.discard(into);
			assertFalse(new File(library, Repo.STAGING).exists());
		}
	}

	private File cloned(String url, String name) throws Exception {
		File into = Repo.stage(library);
		Repo.clone(url, into, QUIET);
		File folder = new File(library, name);
		assertTrue(Repo.place(into, folder));
		return folder;
	}

	private void publish(String name, byte[] bytes) throws Exception {
		Files.write(new File(author.getRepository().getWorkTree(), name)
				.toPath(), bytes);
		author.add().addFilepattern(".").call();
		author.commit().setMessage("change").setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
		author.push().call();
	}
}
