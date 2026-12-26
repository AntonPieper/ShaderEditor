package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.CredentialItem;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.transport.http.HttpConnection;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.net.ssl.HttpsURLConnection;

/** Signing in over https, against a server on this machine. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class HttpsTest {
	private static final String GOOD = "tok_GOOD_7f3a91";
	private static final String READ = "tok_READ_55c1d2";
	private static final String WRONG = "tok_WRONG_0b77e4";
	private static final String NONE = "tok_OTHERREPO_c4";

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

	private GitServer server;
	private File served;
	private File file;
	private Logins logins;

	@Before
	public void serve() throws Exception {
		FS.DETECTED.setUserHome(temporary.getRoot());
		served = temporary.newFolder("served");
		File source = temporary.newFolder("source");
		try (Git git = Git.init().setDirectory(source).call()) {
			commit(source, "a.frag");
		}
		Git.cloneRepository().setBare(true).setURI(source.toURI().toString())
				.setDirectory(new File(served, "sky.git")).call().close();
		server = new GitServer(served, true);
		server.tokens.put(GOOD, "rw");
		server.tokens.put(READ, "r");
		server.tokens.put(NONE, "none");
		file = new File(temporary.newFolder("no_backup"), "git-logins");
		logins = new Logins(file);
	}

	@After
	public void close() throws Exception {
		server.close();
	}

	@Test
	public void askedForASignInAndKeptOnlyOnceTaken() throws Exception {
		assertEquals(Repo.Problem.SIGN_IN, cloneFails(null).problem);
		assertEquals(Repo.Problem.REFUSED,
				cloneFails(typed(WRONG)).problem);
		assertNull(logins.of(origin()));

		File sky = clone(typed(GOOD));
		assertEquals(GOOD, logins.of(origin()).secret);
		// What is kept is not to be read in the file.
		assertFalse(holds(file, GOOD));
		assertFalse(holds(sky, GOOD));
		// Then nothing is asked.
		Repo.fetch(sky, QUIET, logins, null, false);
		commit(sky, "b.frag");
		assertEquals(1, Repo.push(sky, QUIET, logins, null, false).commits());
		assertFalse(holds(sky, GOOD));
	}

	@Test
	public void aKeptTokenTheHostNoLongerTakesHasExpired() throws Exception {
		File sky = clone(typed(GOOD));
		server.tokens.remove(GOOD);
		Repo.Failure failure = fetchFails(sky, null);
		assertEquals(Repo.Problem.EXPIRED, failure.problem);
		assertNothingTold(failure, GOOD);
		// Kept still, for the settings to show.
		assertEquals(GOOD, logins.of(origin()).secret);
	}

	@Test
	public void whatATokenMayNotIsToldAndTheTokenKept() throws Exception {
		File sky = clone(typed(GOOD));
		logins = new Logins(new File(temporary.getRoot(), "second"));
		commit(sky, "b.frag");
		Repo.Failure failure = pushFails(sky, typed(READ));
		assertEquals(Repo.Problem.MAY_NOT_WRITE, failure.problem);
		assertEquals(READ, logins.of(origin()).secret);
		assertNothingTold(failure, READ);
		assertEquals(Repo.Problem.NOT_FOR_REPOSITORY,
				cloneFails(typed(NONE)).problem);
		assertEquals(NONE, logins.of(origin()).secret);
	}

	@Test
	public void theTokenGoesToNoOtherHost() throws Exception {
		try (GitServer other = new GitServer(served, true)) {
			other.tokens.put(GOOD, "rw");
			// Another port is another host.
			server.sendOn = other.url("").replaceAll("/$", "");
			Repo.Failure failure = cloneFails(typed(GOOD));
			// Sent on before anything was asked: as without a sign-in.
			assertEquals(Repo.Problem.NO_REPOSITORY, failure.problem);
			assertEquals(List.of(), other.came);
			assertNull(logins.of(origin()));

			// Also once it went to the host it is for.
			for (boolean posts : new boolean[]{false, true}) {
				server.sendOnSignedIn = true;
				server.sendOnPosts = posts;
				try {
					clone(typed(GOOD));
				} catch (Repo.Failure e) {
					assertNothingTold(e, GOOD);
				}
				assertEquals(List.of(), other.came);
			}
		}
	}

	// A JVM has Kerberos and Android has none, where JGit's choosing
	// Negotiate ends the app: so what it chooses is asked here. It takes the
	// last of Basic, Digest, Negotiate that a host offers.
	@Test
	public void kerberosIsNeverChosen() throws Exception {
		server.offers = new String[]{"Negotiate", "Basic realm=\"x\""};
		assertEquals("BASIC", chosen());
		assertTrue(new File(clone(typed(GOOD)), "a.frag").isFile());

		server.offers = new String[]{"negotiate dG9rZW4="};
		assertEquals("NONE", chosen());
		Repo.Failure failure = cloneFails(typed(GOOD));
		assertEquals(Repo.Problem.OTHER_SIGN_IN, failure.problem);
		assertEquals("127.0.0.1", failure.getMessage());
	}

	// Where no sign-in of ours is, as over http, JGit still asks the host.
	@Test
	public void nobodyElseIsOfferedKerberosEither() throws Exception {
		File sky = clone(typed(GOOD));
		try (GitServer plain = new GitServer(served)) {
			plain.tokens.put(GOOD, "rw");
			plain.offers = new String[]{"Negotiate"};
			config(sky, "url",
					plain.url("sky.git").replace("//", "//x@"));
			Repo.Failure failure = fetchFails(sky, null);
			assertEquals(Repo.Problem.OTHER_SIGN_IN, failure.problem);
			assertEquals(plain.url("sky.git"), failure.getMessage());
		}
	}

	// What JGit makes of the host's answer to a request without a sign-in.
	private String chosen() throws Exception {
		HttpConnection connection = Https.of(server.url("sky.git"), logins,
				null).create(new URL(server.url("sky.git") +
				"/info/refs?service=git-upload-pack"));
		assertEquals(401, connection.getResponseCode());
		Method scan = Class.forName("org.eclipse.jgit.transport.HttpAuthMethod")
				.getDeclaredMethod("scanResponse", HttpConnection.class,
						Collection.class);
		scan.setAccessible(true);
		Object method = scan.invoke(null, connection, null);
		Method type = method.getClass().getMethod("getType");
		type.setAccessible(true);
		return type.invoke(method).toString();
	}

	// Host means scheme, name and port.
	@Test
	public void theProviderAnswersItsOwnHostOnly() throws Exception {
		Https https = Https.of("https://host.org/a/b", logins,
				new Login("https://host.org", "x", GOOD));
		for (String other : new String[]{"http://host.org/a/b",
				"https://host.org:8443/a/b", "https://host.org.evil.org/a/b",
				"https://sub.host.org/a/b", "ssh://git@host.org/a/b",
				"https://host.org@evil.org/a/b"}) {
			CredentialItem.Password password = new CredentialItem.Password();
			assertFalse(other, https.get(new URIish(other),
					new CredentialItem.Username(), password));
			assertNull(other, password.getValue());
		}
		for (String own : new String[]{"https://host.org/c",
				"https://HOST.ORG:443/a/b"}) {
			CredentialItem.Password password = new CredentialItem.Password();
			assertTrue(own, https.get(new URIish(own),
					new CredentialItem.Username(), password));
			assertEquals(GOOD, new String(password.getValue()));
		}
		// Never whether to go on where the certificate is wrong.
		assertFalse(https.supports(new CredentialItem.YesNoType("go on?")));
	}

	// A host that moved, and asks nobody.
	@Test
	public void sentOnWithoutASignInItIsFollowed() throws Exception {
		try (GitServer other = new GitServer(served, true)) {
			server.tokens.clear();
			server.sendOn = other.url("").replaceAll("/$", "");
			assertTrue(new File(clone(null), "a.frag").isFile());
		}
	}

	@Test
	public void theTokenGoesNotOverHttpOfTheSameHost() throws Exception {
		try (GitServer plain = new GitServer(served)) {
			plain.tokens.put(GOOD, "rw");
			server.sendOnSignedIn = true;
			server.sendOn = plain.url("").replaceAll("/$", "");
			try {
				clone(typed(GOOD));
			} catch (Repo.Failure e) {
				assertNothingTold(e, GOOD);
			}
			assertEquals(List.of(), plain.came);
		}
	}

	@Test
	public void whatWasTypedForAnotherHostStaysHere() throws Exception {
		Login elsewhere = new Login("https://git.example.org", "a", GOOD);
		assertEquals(Repo.Problem.SIGN_IN, cloneFails(elsewhere).problem);
		assertEquals(List.of(), server.came);
	}

	@Test
	public void aTokenInTheConfigIsTakenOutAndSignsIn() throws Exception {
		File sky = clone(typed(GOOD));
		logins = new Logins(new File(temporary.getRoot(), "second"));
		String url = server.url("sky.git");
		try (Git git = Git.open(sky)) {
			git.getRepository().getConfig().setString("remote", "origin",
					"url", url.replace("//", "//x:" + GOOD + "@"));
			git.getRepository().getConfig().save();
		}
		Repo.fetch(sky, QUIET, logins, null, false);
		assertEquals(url, Repo.remote(sky));
		assertFalse(holds(sky, GOOD));
		assertEquals(GOOD, logins.of(origin()).secret);
	}

	// An older build or a PC wrote them, maybe the only copy.
	@Test
	public void aTokenInTheConfigOutlivesAFailureAndYieldsToTheKeptOne()
			throws Exception {
		File sky = clone(typed(GOOD));
		logins = new Logins(new File(temporary.getRoot(), "second"));
		String url = server.url("sky.git");
		String with = url.replace("//", "//x:" + READ + "@");
		config(sky, "url", with, url.replace("//", "//x:" + GOOD + "@"));
		config(sky, "pushurl", with);
		server.close();
		fetchFails(sky, null);
		// Taken out, and kept though no host was asked.
		assertFalse(holds(sky, GOOD));
		assertFalse(holds(sky, READ));
		assertEquals(READ, logins.of(origin()).secret);
		try (Git git = Git.open(sky)) {
			assertEquals(2, git.getRepository().getConfig()
					.getStringList("remote", "origin", "url").length);
		}
		logins.keep(typed(GOOD));
		config(sky, "url", with);
		fetchFails(sky, null);
		assertEquals(GOOD, logins.of(origin()).secret);
	}

	// Whatever a config says, the header stays with the host, and a
	// certificate is checked.
	@Test
	public void aConfigSendsNoSignInElsewhere() throws Exception {
		File sky = clone(typed(GOOD));
		try (GitServer other = new GitServer(served, true)) {
			other.tokens.put("tok_OTHER_HOST", "rw");
			server.sendOn = other.url("").replaceAll("/$", "");
			config(sky, "url", server.url("sky.git"));
			try (Git git = Git.open(sky)) {
				git.getRepository().getConfig().setString("http", null,
						"extraHeader", "Authorization: Basic eDpzZWNyZXQ=");
				git.getRepository().getConfig().save();
			}
			try {
				Repo.fetch(sky, QUIET, logins, null, false);
			} catch (Repo.Failure e) {
				assertNothingTold(e, GOOD);
			}
			assertEquals(List.of(), other.came);
		}
	}

	@Test
	public void noConfigEndsTheCheckOfCertificates() throws Exception {
		File sky = clone(typed(GOOD));
		try (Git git = Git.open(sky)) {
			git.getRepository().getConfig().setBoolean("http", null,
					"sslVerify", false);
			git.getRepository().getConfig().save();
		}
		int before = server.came.size();
		javax.net.ssl.SSLSocketFactory trusting =
				HttpsURLConnection.getDefaultSSLSocketFactory();
		// As a phone that does not know the certificate.
		HttpsURLConnection.setDefaultSSLSocketFactory((
				javax.net.ssl.SSLSocketFactory)
				javax.net.ssl.SSLSocketFactory.getDefault());
		try {
			assertEquals(Repo.Problem.UNREACHABLE,
					fetchFails(sky, null).problem);
		} finally {
			HttpsURLConnection.setDefaultSSLSocketFactory(trusting);
		}
		assertEquals(before, server.came.size());
	}

	// The app asks for no host without a dot: JGit signs in from the config.
	@Test
	public void aTokenForAHostTheAppAsksForNoneStaysInTheConfig()
			throws Exception {
		File folder = temporary.newFolder("nas");
		try (Git git = Git.init().setDirectory(folder).call()) {
			git.getRepository().getConfig().setString("remote", "origin",
					"url", "https://x:kept@nas/sky.git");
			git.getRepository().getConfig().save();
		}
		try {
			Repo.fetch(folder, QUIET, logins, null, false);
		} catch (Repo.Failure e) {
			// No such host.
		}
		assertTrue(new String(Files.readAllBytes(new File(folder,
				".git/config").toPath())).contains("kept@nas"));
	}

	@Test
	public void aKeyStoreThatLostTheKeyIsAskedAgain() throws Exception {
		clone(typed(GOOD));
		FakeKeyStore.SECRETS.clear();
		assertNull(logins.of(origin()));
		assertFalse(file.exists());
		assertEquals(Repo.Problem.SIGN_IN, cloneFails(null).problem);
		clone(typed(GOOD));
		assertEquals(GOOD, logins.of(origin()).secret);

		// A file somebody damaged.
		Files.write(file.toPath(), new byte[]{12, 1, 2});
		assertNull(logins.of(origin()));
	}

	@Test
	public void theKeyOfAHostIsTakenOutOfAnAddress() {
		for (String[] one : new String[][]{
				{"https://x:t0k@host.org/a/b", "https://host.org/a/b", "x",
						"t0k"},
				{"  HTTPS://x:p@ss@host.org/a/b", "  HTTPS://host.org/a/b",
						"x", "p@ss"},
				{"https://ghp_abc@github.com/a/b", "https://github.com/a/b",
						"git", "ghp_abc"},
				{"https://0123456789abcdef0123456789@codeberg.org/a/b",
						"https://codeberg.org/a/b", "git",
						"0123456789abcdef0123456789"},
				{"https://anna@host.org/a/b", "https://host.org/a/b", "anna",
						null},
				{"x:t0k@host.org/a/b", "host.org/a/b", "x", "t0k"},
				{"github_pat_1@github.com/a/b", "github.com/a/b", "git",
						"github_pat_1"},
				{"git clone https://x:a%3Ab@host.org/a/b",
						"git clone https://host.org/a/b", "x", "a:b"},
				{"http://x:t0k@host.org/a", "http://host.org/a", "x", "t0k"},
				{"https://ghp_abc:x-oauth-basic@host.org/a/b",
						"https://host.org/a/b", "git", "ghp_abc"},
				{"ghp_abc@github.com:a/b", "git@github.com:a/b", "git",
						"ghp_abc"},
				{"ssh://ghp_abc@github.com/a/b", "ssh://git@github.com/a/b",
						"git", "ghp_abc"},
				{"git://x:t0k@host.org/a", "git://host.org/a", "x", "t0k"},
				{"https:/x:t0k@host.org/a", "https:/host.org/a", "x", "t0k"},
				{"https://host.org/a?private_token=t0k",
						"https://host.org/a", "git", "t0k"},
		}) {
			Address.Taken taken = Address.takeOut(one[0]);
			assertEquals(one[0], one[1], taken.text());
			assertEquals(one[0], one[2], taken.login().user);
			assertEquals(one[0], one[3], taken.login().secret);
		}
		for (String left : new String[]{"git@github.com:a/b",
				"ssh://git@host.org/a/b", "https://host.org/a@b",
				"github.com/a/b", "git@", "https://", ""}) {
			assertEquals(left, Address.takeOut(left).text());
			assertNull(left, Address.takeOut(left).login());
		}
		assertEquals("ssh://git@host.org/a",
				Address.takeOut("ssh://git:t0k@host.org/a").text());
		// For the host that stood there, address or not.
		assertEquals("https://gitlab",
				Address.takeOut("https://x:t0k@gitlab/a").login().origin);
		assertEquals("https://github.com",
				Address.takeOut("x:t0k@www.github.com").login().origin);
		assertNull(Address.takeOut("https://x:t0k@").login().origin);
		// Absurd, and as fast as any.
		assertNull(Address.takeOut(":".repeat(200_000)).login());
	}

	private static void config(File folder, String key, String... urls)
			throws Exception {
		try (Git git = Git.open(folder)) {
			git.getRepository().getConfig().setStringList("remote", "origin",
					key, java.util.Arrays.asList(urls));
			git.getRepository().getConfig().save();
		}
	}

	private Login typed(String secret) {
		return new Login(origin(), "x", secret);
	}

	private String origin() {
		return Login.originOf(server.url("sky.git"));
	}

	private File clone(Login typed) throws Exception {
		File into = temporary.newFolder();
		Repo.clone(server.url("sky.git"), into, QUIET, logins, typed);
		return into;
	}

	private Repo.Failure cloneFails(Login typed) throws Exception {
		try {
			clone(typed);
		} catch (Repo.Failure failure) {
			assertNothingTold(failure, typed != null ? typed.secret : GOOD);
			return failure;
		}
		fail("cloned");
		return null;
	}

	private Repo.Failure fetchFails(File folder, Login typed) {
		try {
			Repo.fetch(folder, QUIET, logins, typed, false);
		} catch (Repo.Failure failure) {
			return failure;
		}
		fail("fetched");
		return null;
	}

	private Repo.Failure pushFails(File folder, Login typed) {
		try {
			Repo.push(folder, QUIET, logins, typed, false);
		} catch (Repo.Failure failure) {
			return failure;
		}
		fail("pushed");
		return null;
	}

	private static void assertNothingTold(Throwable failure, String secret) {
		StringWriter trace = new StringWriter();
		failure.printStackTrace(new PrintWriter(trace));
		assertFalse(trace.toString(), trace.toString().contains(secret));
	}

	private static boolean holds(File file, String secret) throws Exception {
		try (Stream<Path> files = Files.walk(file.toPath())) {
			for (Path each : files.filter(Files::isRegularFile)
					.collect(Collectors.toList())) {
				if (new String(Files.readAllBytes(each),
						StandardCharsets.ISO_8859_1).contains(secret)) {
					return true;
				}
			}
		}
		return false;
	}

	private static void commit(File folder, String name) throws Exception {
		Files.writeString(new File(folder, name).toPath(), name);
		Changes.commit(folder, Changes.look(folder, Set.of()).files(), name,
				new Changes.Author("anna", "anna@example.org"));
	}
}
