package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;

import com.jcraft.jsch.HostKeyRepository;

import org.apache.sshd.common.config.keys.KeyUtils;
import org.eclipse.jgit.api.Git;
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
import java.net.ServerSocket;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;
import java.util.Random;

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
		FS.DETECTED.setUserHome(home);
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
		assertEquals(1, Repo.merge(sky).files());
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
