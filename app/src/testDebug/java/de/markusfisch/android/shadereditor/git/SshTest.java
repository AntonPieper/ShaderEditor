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
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.UnrecoverableKeyException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
	public void theKeyAddedOnceOpensEveryRepositoryOfTheHost()
			throws Exception {
		known("sky.git", "sky");
		Repo.delete(new File(served, "sea.git"));
		Git.init().setBare(true).setDirectory(new File(served, "sea.git"))
				.call().close();
		cloned(server.url("sea.git"), "sea");
		// Another host has to learn it first, and it is the same.
		try (SshGitServer other = new SshGitServer(served, "EC", 0)) {
			String url = other.url("sky.git");
			refused(Repo.Problem.HOST_UNKNOWN, url).ssh.hosts.trust();
			PhoneKey key = refused(Repo.Problem.KEY_UNKNOWN, url).ssh.key;
			assertEquals(PhoneKey.of().line(), key.line());
			other.allow(key);
			cloned(url, "other");
		}
		assertEquals(Set.of(PhoneKey.ALIAS), FakeKeyStore.KEYS.keySet());
	}

	// From the sources of GitLab, Forgejo and Git, and GitHub's docs.
	@Test
	public void whatTheHostSaysTellsNoRepositoryFromAnObjection()
			throws Exception {
		known("sky.git", "sky");
		String url = server.url("gone.git");
		for (String none : new String[]{
				"ERROR: Repository not found.",
				"remote: \nremote: ====\nremote: ERROR: The project you were " +
						"looking for could not be found or you don't have " +
						"permission to view it.\nremote: ====",
				"Forgejo: Cannot find repository: anna/sky",
				"Forgejo: User: 2:bob with Key: 3:phone is not authorized to " +
						"read anna/sky.",
				"fatal: '/gone.git' does not appear to be a git repository",
				""}) {
			server.none = none;
			refused(Repo.Problem.NO_REPOSITORY, url);
		}
		for (String objection : new String[]{"Your SSH key has expired.",
				"You are not allowed to download code from this project."}) {
			server.none = "remote: \nremote: ERROR: " + objection;
			assertEquals(objection,
					refused(Repo.Problem.OTHER, url).getMessage());
		}
	}

	// Another key would have to be added at every host.
	@Test
	public void aFaultOfTheKeyStoreThatMayPassKeepsTheKey() throws Exception {
		File sky = known("sky.git", "sky");
		KeyPair good = FakeKeyStore.KEYS.get(PhoneKey.ALIAS);
		Key busy = new Key(good.getPrivate());
		FakeKeyStore.fault = new UnrecoverableKeyException();
		fetchWithoutKeyStore(sky);
		FakeKeyStore.fault = null;
		FakeKeyStore.KEYS.put(PhoneKey.ALIAS,
				new KeyPair(good.getPublic(), busy));
		busy.refuses = true;
		fetchWithoutKeyStore(sky);
		// It fails only as the host asks for the signature.
		busy.refuses = false;
		server.atSignIn = () -> busy.refuses = true;
		fetchWithoutKeyStore(sky);
		server.atSignIn = () -> {
		};
		FakeKeyStore.KEYS.put(PhoneKey.ALIAS, new KeyPair(null,
				good.getPrivate()));
		fetchWithoutKeyStore(sky);
		assertEquals(good.getPrivate(),
				FakeKeyStore.KEYS.get(PhoneKey.ALIAS).getPrivate());

		FakeKeyStore.KEYS.put(PhoneKey.ALIAS, good);
		Repo.fetch(sky, QUIET);
	}

	private static void fetchWithoutKeyStore(File folder) {
		try {
			Repo.fetch(folder, QUIET);
			fail("no failure");
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.NO_KEY_STORE, e.problem);
			assertNull(e.ssh);
		}
	}

	// A private key that no Signature takes while it refuses.
	private static final class Key implements PrivateKey {
		volatile boolean refuses;
		private final transient PrivateKey key;

		Key(PrivateKey key) {
			this.key = key;
		}

		@Override
		public String getAlgorithm() {
			return key.getAlgorithm();
		}

		@Override
		public String getFormat() {
			return refuses ? null : key.getFormat();
		}

		@Override
		public byte[] getEncoded() {
			return refuses ? null : key.getEncoded();
		}
	}

	// Android says so only as it is to sign.
	@Test
	public void aKeyAndroidGaveUpForGoodIsReplacedOnce() throws Exception {
		String url = server.url("sky.git");
		String before = refused(Repo.Problem.KEY_NEW, url).ssh.key.line();
		refused(Repo.Problem.HOST_UNKNOWN, url).ssh.hosts.trust();
		KeyPair good = FakeKeyStore.KEYS.get(PhoneKey.ALIAS);
		Key gone = new Key(good.getPrivate());
		gone.refuses = true;
		FakeKeyStore.gone = true;
		FakeKeyStore.KEYS.put(PhoneKey.ALIAS,
				new KeyPair(good.getPublic(), gone));
		PhoneKey made = refused(Repo.Problem.KEY_NEW, url).ssh.key;
		assertNotEquals(before, made.line());
		assertEquals(made.line(), refused(
				Repo.Problem.KEY_UNKNOWN, url).ssh.key.line());
	}

	// Asked for the key, Android 16 names no cause, as for a passing fault.
	@Test
	public void aKeyGivenUpWithoutAWordIsReplacedOnceItIsDeleted()
			throws Exception {
		File sky = known("sky.git", "sky");
		FakeKeyStore.fault = new UnrecoverableKeyException(
				"User changed or deleted their auth credentials");
		fetchWithoutKeyStore(sky);
		fetchWithoutKeyStore(sky);
		PhoneKey.delete();
		refused(Repo.Problem.KEY_NEW, server.url("sky.git"));
	}

	@Test
	public void theKeysOfSingleRepositoriesGoOnceTheOneIsMade()
			throws Exception {
		KeyPair old = server.key;
		FakeKeyStore.KEYS.put("git github.com/anna/sky", old);
		FakeKeyStore.KEYS.put("git git@git.example.org/sea", old);
		FakeKeyStore.KEYS.put(Logins.ALIAS, old);
		FakeKeyStore.KEYS.put("of something else", old);
		assertNull(PhoneKey.kept());
		assertEquals(4, FakeKeyStore.KEYS.size());
		PhoneKey.of();
		assertEquals(Set.of(PhoneKey.ALIAS, Logins.ALIAS,
				"of something else"), FakeKeyStore.KEYS.keySet());
	}

	@Test
	public void anOldKeyThatCannotBeDeletedStopsNoNewOne() throws Exception {
		FakeKeyStore.KEYS.put("git github.com/anna/sky", server.key);
		FakeKeyStore.KEYS.put("git github.com/anna/sea", server.key);
		FakeKeyStore.stuck = "git github.com/anna/sky";
		assertEquals(PhoneKey.of().line(), PhoneKey.of().line());
		assertEquals(Set.of(PhoneKey.ALIAS, FakeKeyStore.stuck),
				FakeKeyStore.KEYS.keySet());
	}

	@Test
	public void twoAtOnceMakeOneKey() throws Exception {
		ExecutorService both = Executors.newFixedThreadPool(2);
		try {
			CyclicBarrier start = new CyclicBarrier(2);
			List<Future<PhoneKey>> made = new ArrayList<>();
			for (int i = 0; i < 2; ++i) {
				made.add(both.submit(() -> {
					start.await();
					return PhoneKey.of();
				}));
			}
			PhoneKey one = made.get(0).get();
			PhoneKey two = made.get(1).get();
			assertEquals(one.line(), two.line());
			assertNotEquals(one.fresh, two.fresh);
		} finally {
			both.shutdownNow();
		}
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
			server.allow(PhoneKey.of());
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
		byte[] other = PhoneKey.of().getPublicKeyBlob();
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
		refused(Repo.Problem.UNREACHABLE, gone);
	}

	@Test
	public void aConnectionLostAsAFetchBeginsIsNoMissingRepository()
			throws Exception {
		File sky = known("sky.git", "sky");
		// The second is lost as the host is asked why.
		for (int times : new int[]{1, 2}) {
			server.hangUps = times;
			try {
				Repo.fetch(sky, QUIET);
				fail("no failure");
			} catch (Repo.Failure e) {
				assertEquals(Repo.Problem.BROKEN, e.problem);
			}
		}
		server.hangUps = 0;
		Repo.fetch(sky, QUIET);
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
		// No key, so that nothing connects to GitHub.
		KeyPair kept = FakeKeyStore.KEYS.remove(PhoneKey.ALIAS);
		// An ended process left it.
		Files.createFile(new File(sky, ".git/config.lock").toPath());
		Repo.Failure failure = null;
		try {
			Repo.push(sky, QUIET, null, null, true);
		} catch (Repo.Failure e) {
			failure = e;
		}
		assertEquals(Repo.Problem.KEY_NEW, failure.problem);
		assertEquals("git@github.com:Anna/Sky", failure.ssh.address.url());
		FakeKeyStore.KEYS.put(PhoneKey.ALIAS, kept);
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
	public void anAccountThatMayOnlyReadIsToldFromAKeyNobodyKnows()
			throws Exception {
		File sky = known("sky.git", "sky");
		change(sky, "b.frag", "star");
		server.refusal = SshGitServer.READ_ONLY;
		assertEquals("Permission to anna/sky.git denied to bob.",
				notPushed(Repo.Problem.OTHER, sky).getMessage());
		server.allowed.clear();
		notPushed(Repo.Problem.KEY_UNKNOWN, sky);
		Repo.delete(new File(served, "sky.git"));
		server.allow(PhoneKey.of());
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
		assertEquals(SshGitServer.READ_ONLY, "ERROR: " + ssh.refusal(
				"git-receive-pack", 30));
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
					problem.name().matches("KEY_.*"));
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
					problem.name().matches("(KEY|HOST)_.*"));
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
