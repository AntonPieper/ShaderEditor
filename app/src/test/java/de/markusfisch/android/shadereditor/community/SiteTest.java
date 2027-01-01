package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class SiteTest {
	private static final URI ROOT = URI.create("https://a.test/");

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final AtomicLong clock = new AtomicLong(1_000_000);
	private TestServer server;
	private ExecutorService pool;
	private Shelf shelf;
	private Site site;

	@Before
	public void setUp() throws IOException {
		server = new TestServer();
		pool = Executors.newCachedThreadPool();
		shelf = new Shelf(new File(folder.getRoot(), "cache"),
				new File(folder.getRoot(), "kept"), 20 << 20, clock::get);
		site = new Site(ROOT, shelf, pool, server.opener());
	}

	@After
	public void tearDown() {
		pool.shutdownNow();
		server.close();
	}

	/** Collects the one answer of a request. */
	private static final class Result implements Site.Done, Site.FrontDone,
			Site.ShaderDone {
		final CountDownLatch latch = new CountDownLatch(1);
		final AtomicInteger calls = new AtomicInteger();
		volatile Site.Got got;
		volatile Site.Front front;
		volatile Site.Fetched fetched;
		volatile Site.Failure failure;

		@Override
		public void done(Site.Got got, Site.Failure failure) {
			this.got = got;
			this.failure = failure;
			calls.incrementAndGet();
			latch.countDown();
		}

		@Override
		public void done(Site.Fetched fetched, Site.Failure failure) {
			this.fetched = fetched;
			this.failure = failure;
			calls.incrementAndGet();
			latch.countDown();
		}

		@Override
		public void done(Site.Front front, Site.Failure failure) {
			this.front = front;
			this.failure = failure;
			calls.incrementAndGet();
			latch.countDown();
		}

		Result await() throws InterruptedException {
			assertTrue("no answer", latch.await(30, TimeUnit.SECONDS));
			return this;
		}
	}

	private Result get(String path, Site.Kind kind) throws InterruptedException {
		Result r = new Result();
		site.get(ROOT.resolve(path), kind, r);
		return r.await();
	}

	private static String text(Site.Got got) {
		return new String(got.bytes(), StandardCharsets.UTF_8);
	}

	private static String sha256(byte[] bytes) throws Exception {
		StringBuilder hex = new StringBuilder();
		for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
			hex.append(String.format("%02x", b));
		}
		return hex.toString();
	}

	private static String index(String moved) {
		return "{\"version\":1,\"moved\":" + moved + ",\"shaders\":3}";
	}

	@Test
	public void nothingIsSentUntilSomebodyAsks() {
		assertEquals(0, server.opened().size());
		assertEquals(0, server.seen().size());
	}

	@Test
	public void aFileIsFetchedWithOurOwnNameAndNothingElse() throws Exception {
		server.on("/a.test/x.json", "{}");
		Result r = get("x.json", Site.Kind.DATA);
		assertEquals("{}", text(r.got));
		assertNull(r.got.offline());
		assertEquals(1, server.seen().size());
		TestServer.Seen seen = server.seen().get(0);
		assertEquals("/a.test/x.json", seen.path());
		assertEquals(List.of("ShaderEditor"), seen.headers().get("User-Agent"));
		// What the JDK sends of itself, and nothing that names a person
		// or a phone.
		for (String name : seen.headers().keySet()) {
			assertTrue(name, Set.of("host", "user-agent", "accept",
					"connection", "accept-encoding")
					.contains(name.toLowerCase(java.util.Locale.ROOT)));
		}
		HttpURLConnection c = server.connections().get(0);
		assertEquals(10_000, c.getConnectTimeout());
		assertEquals(10_000, c.getReadTimeout());
		assertFalse(c.getInstanceFollowRedirects());
	}

	@Test
	public void aCurrentFileIsNotAskedForAndAnOldOneIsAskedByItsEtag()
			throws Exception {
		server.on("/a.test/x.json", "{\"a\":1}".getBytes(StandardCharsets.UTF_8),
				"\"v1\"");
		assertEquals("{\"a\":1}", text(get("x.json", Site.Kind.DATA).got));
		clock.addAndGet(Shelf.FRESH_MS - 1);
		Result fresh = get("x.json", Site.Kind.DATA);
		assertEquals("{\"a\":1}", text(fresh.got));
		assertNull(fresh.got.offline());
		assertEquals(1, server.seen().size());
		clock.addAndGet(1);
		Result old = get("x.json", Site.Kind.DATA);
		assertEquals("{\"a\":1}", text(old.got));
		assertNull(old.got.offline());
		assertEquals(clock.get(), old.got.at());
		assertEquals(2, server.seen().size());
		assertEquals(List.of("\"v1\""),
				server.seen().get(1).headers().get("If-None-Match"));
		// The 304 made it current again.
		get("x.json", Site.Kind.DATA);
		assertEquals(2, server.seen().size());
	}

	@Test
	public void aChangedFileReplacesTheStoredOne() throws Exception {
		server.on("/a.test/x.json", "{\"a\":1}".getBytes(StandardCharsets.UTF_8),
				"\"v1\"");
		get("x.json", Site.Kind.DATA);
		server.on("/a.test/x.json", "{\"a\":2}".getBytes(StandardCharsets.UTF_8),
				"\"v2\"");
		clock.addAndGet(Shelf.FRESH_MS);
		assertEquals("{\"a\":2}", text(get("x.json", Site.Kind.DATA).got));
		clock.addAndGet(Shelf.FRESH_MS);
		get("x.json", Site.Kind.DATA);
		assertEquals(List.of("\"v2\""),
				server.seen().get(2).headers().get("If-None-Match"));
	}

	@Test
	public void aPictureIsNotAskedForAgain() throws Exception {
		server.on("/a.test/p.webp", new byte[]{1, 2}, "\"p\"");
		get("p.webp", Site.Kind.PICTURE);
		clock.addAndGet(100 * Shelf.FRESH_MS);
		assertArrayEquals(new byte[]{1, 2},
				get("p.webp", Site.Kind.PICTURE).got.bytes());
		assertEquals(1, server.seen().size());
	}

	@Test
	public void aMissingFileIsAFailureAndAStoredOneStillAnswers()
			throws Exception {
		Result none = get("gone.json", Site.Kind.DATA);
		assertNull(none.got);
		assertEquals(Site.Failure.Why.STATUS, none.failure.why());
		assertEquals(404, none.failure.status());
		server.on("/a.test/x.json", "{\"a\":1}");
		get("x.json", Site.Kind.DATA);
		server.on("/a.test/x.json", e -> TestServer.reply(e, 503, new byte[0]));
		clock.addAndGet(Shelf.FRESH_MS);
		Result stale = get("x.json", Site.Kind.DATA);
		assertEquals("{\"a\":1}", text(stale.got));
		assertEquals(Site.Failure.Why.STATUS, stale.got.offline().why());
		assertEquals(503, stale.got.offline().status());
		assertEquals(1_000_000, stale.got.at());
	}

	@Test
	public void noConnectionIsOfflineWithOrWithoutAStoredFile() throws Exception {
		Site down = new Site(ROOT, shelf, pool, url -> {
			throw new java.net.UnknownHostException("a.test");
		});
		Result r = new Result();
		down.get(ROOT.resolve("x.json"), Site.Kind.DATA, r);
		r.await();
		assertEquals(Site.Failure.Why.OFFLINE, r.failure.why());
		shelf.write(ROOT.resolve("x.json").toString(), new byte[]{7}, null);
		clock.addAndGet(Shelf.FRESH_MS);
		Result stored = new Result();
		down.get(ROOT.resolve("x.json"), Site.Kind.DATA, stored);
		stored.await();
		assertArrayEquals(new byte[]{7}, stored.got.bytes());
		assertEquals(Site.Failure.Why.OFFLINE, stored.got.offline().why());
	}

	// The limit for the whole of a picture, which goes off at the test's word
	// once the server has the request.
	private void endsAtTheLimit(TestServer.Answer slow) throws Exception {
		CountDownLatch arrived = new CountDownLatch(1);
		server.on("/b.test/a.png", e -> {
			arrived.countDown();
			slow.answer(e);
		});
		Runnable[] whole = {null};
		Site anywhere = new Site(null, null, null, server.opener(),
				(ms, run) -> {
					if (ms == Site.WHOLE_MS) {
						whole[0] = run;
					}
					return () -> {
					};
				});
		var picture = pool.submit(() -> anywhere.fromAnywhere(
				URI.create("https://b.test/a.png"), 8 << 20));
		assertTrue(arrived.await(30, TimeUnit.SECONDS));
		whole[0].run();
		try {
			picture.get(30, TimeUnit.SECONDS);
			throw new AssertionError("it came");
		} catch (java.util.concurrent.ExecutionException e) {
			assertTrue(e.getCause().getCause()
					instanceof java.net.SocketTimeoutException);
			// Not by the limit of one read.
			assertEquals("not whole in time", e.getCause().getMessage());
		}
		assertEquals(Site.SLOW_MS,
				server.connections().get(0).getReadTimeout());
	}

	@Test
	public void aPictureThatOnlyDripsEnds() throws Exception {
		endsAtTheLimit(e -> {
			e.sendResponseHeaders(200, 8 << 20);
			while (true) {
				e.getResponseBody().write(1);
				Thread.yield();
			}
		});
	}

	@Test
	public void aPictureWhoseServerNeverAnswersEnds() throws Exception {
		CountDownLatch never = new CountDownLatch(1);
		endsAtTheLimit(TestServer.after(never, new CountDownLatch(1), e -> {
		}));
		never.countDown();
	}

	// Where the limit can find a picture on its way, and what the connection
	// makes of it there. The JDK's goes on, gives an error, or, cut off while
	// it takes in the answer, now and then breaks with a
	// NullPointerException.
	private enum Moment {
		OPEN, CONNECT, STATUS, STREAM, READ, END
	}

	private enum Then {
		GOES_ON, ERROR, BREAKS
	}

	private static byte[] limitAt(Moment moment, Then then) throws Exception {
		Runnable[] whole = {null};
		class Cut extends HttpURLConnection {
			int reads;

			Cut(URL url) {
				super(url);
			}

			void at(Moment here) throws IOException {
				if (here != moment) {
					return;
				}
				whole[0].run();
				if (then == Then.ERROR) {
					throw new java.net.SocketException("Socket closed");
				} else if (then == Then.BREAKS) {
					throw new NullPointerException("this.http");
				}
			}

			@Override
			public void connect() throws IOException {
				at(Moment.CONNECT);
			}

			@Override
			public int getResponseCode() throws IOException {
				at(Moment.STATUS);
				return 200;
			}

			@Override
			public java.io.InputStream getInputStream() throws IOException {
				at(Moment.STREAM);
				return new java.io.InputStream() {
					@Override
					public int read() {
						throw new AssertionError("byte by byte");
					}

					@Override
					public int read(byte[] b) throws IOException {
						at(reads == 0 ? Moment.READ : Moment.END);
						return ++reads == 1 ? 3 : -1;
					}
				};
			}

			@Override
			public void disconnect() {
			}

			@Override
			public boolean usingProxy() {
				return false;
			}
		}
		return new Site(null, null, null, url -> {
			Cut c = new Cut(url);
			c.at(Moment.OPEN);
			return c;
		}, (ms, run) -> {
			if (ms == Site.WHOLE_MS) {
				whole[0] = run;
			}
			return () -> {
			};
		}).fromAnywhere(URI.create("https://b.test/a.png"), 8);
	}

	@Test
	public void wheneverTheLimitComesThePictureWasNotWholeInTime()
			throws Exception {
		for (Moment moment : Moment.values()) {
			for (Then then : Then.values()) {
				String when = moment + " " + then;
				try {
					byte[] came = limitAt(moment, then);
					// Only where nothing was left to come.
					assertEquals(when, Moment.END + " " + Then.GOES_ON, when);
					assertEquals(3, came.length);
				} catch (Site.Failure e) {
					assertEquals(when, "not whole in time", e.getMessage());
					assertTrue(when, e.getCause()
							instanceof java.net.SocketTimeoutException);
				} catch (RuntimeException e) {
					throw new AssertionError(when, e);
				}
			}
		}
	}

	@Test
	public void anAnswerBelowTheRootKeepsItsLimits() throws Exception {
		server.on("/a.test/x", "1");
		new Site(URI.create("https://a.test/"), null, null, server.opener(),
				(ms, run) -> {
					assertEquals(Site.TIMEOUT_MS, ms);
					return () -> {
					};
				}).answer(URI.create("https://a.test/x"), 9);
		assertEquals(Site.TIMEOUT_MS,
				server.connections().get(0).getReadTimeout());
	}

	/** An alarm that goes off when the test says so. */
	private static final class Alarm implements Site.Alarm {
		final LinkedBlockingQueue<Runnable> set = new LinkedBlockingQueue<>();
		final AtomicInteger cancelled = new AtomicInteger();
		volatile long ms;

		@Override
		public Runnable set(long ms, Runnable run) {
			this.ms = ms;
			set.add(run);
			return cancelled::incrementAndGet;
		}
	}

	/** A network that drops everything: connect() ends only when cut off. */
	private static class Hanging extends HttpURLConnection {
		final CountDownLatch cut = new CountDownLatch(1);

		Hanging(URL url) {
			super(url);
		}

		@Override
		public void connect() throws IOException {
			try {
				if (!cut.await(30, TimeUnit.SECONDS)) {
					throw new AssertionError("never cut off");
				}
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			throw new IOException("Socket closed");
		}

		@Override
		public int getResponseCode() {
			throw new AssertionError("asked for an answer");
		}

		@Override
		public void disconnect() {
			cut.countDown();
		}

		@Override
		public boolean usingProxy() {
			return false;
		}
	}

	@Test
	public void aConnectionThatHangsIsGivenUpAtTheLimit() throws Exception {
		Alarm alarm = new Alarm();
		Site hanging = new Site(ROOT, shelf, pool, Hanging::new, alarm);
		Result r = new Result();
		hanging.get(ROOT.resolve("x.json"), Site.Kind.DATA, r);
		Runnable limit = alarm.set.poll(30, TimeUnit.SECONDS);
		assertEquals(Site.TIMEOUT_MS, alarm.ms);

		limit.run();
		r.await();
		assertEquals(Site.Failure.Why.OFFLINE, r.failure.why());
		assertEquals(1, alarm.cancelled.get());
	}

	// The limit and a connection that just succeeded: the limit was first.
	@Test
	public void aConnectionMadeAsTheLimitComesIsNone() throws Exception {
		Alarm alarm = new Alarm();
		Site late = new Site(ROOT, shelf, pool, url -> new Hanging(url) {
			@Override
			public void connect() {
				alarm.set.remove().run();
			}
		}, alarm);
		Result r = new Result();
		late.get(ROOT.resolve("x.json"), Site.Kind.DATA, r);
		r.await();
		assertEquals(Site.Failure.Why.OFFLINE, r.failure.why());
	}

	@Test
	public void aConnectionInTimeIsNotCutLater() throws Exception {
		AtomicInteger cuts = new AtomicInteger();
		Alarm alarm = new Alarm();
		Site quick = new Site(ROOT, shelf, pool, url -> new Hanging(url) {
			@Override
			public void connect() {
			}

			@Override
			public int getResponseCode() {
				return 404;
			}

			@Override
			public void disconnect() {
				cuts.incrementAndGet();
			}
		}, alarm);
		Result r = new Result();
		quick.get(ROOT.resolve("x.json"), Site.Kind.DATA, r);
		r.await();
		assertEquals(404, r.failure.status());
		assertEquals(1, alarm.cancelled.get());
		// The one close after the answer; the alarm, late, adds none.
		alarm.set.remove().run();
		assertEquals(1, cuts.get());
	}

	@Test
	public void aSiteThatCannotBeVerifiedIsNotOffline() throws Exception {
		Site untrusted = new Site(ROOT, shelf, pool, url -> {
			throw new javax.net.ssl.SSLHandshakeException(
					"Trust anchor for certification path not found.");
		});
		Result r = new Result();
		untrusted.get(ROOT.resolve("x.json"), Site.Kind.DATA, r);
		r.await();
		assertEquals(Site.Failure.Why.UNTRUSTED, r.failure.why());
	}

	@Test
	public void anAnswerThatEndsEarlyIsCutOffAndNotStored() throws Exception {
		server.on("/a.test/x.json", e -> {
			e.sendResponseHeaders(200, 100);
			e.getResponseBody().write(new byte[10]);
			e.getResponseBody().flush();
			e.close();
		});
		Result r = get("x.json", Site.Kind.DATA);
		assertNull(r.got);
		assertEquals(Site.Failure.Why.CUT_OFF, r.failure.why());
		assertNull(shelf.read(ROOT.resolve("x.json").toString()));
	}

	@Test
	public void aFileLargerThanItsKindIsRefusedWhateverItAnnounces()
			throws Exception {
		int limit = 512 << 10;
		// It says so in advance, and the server never has to send it.
		server.on("/a.test/big.webp", e -> {
			e.sendResponseHeaders(200, limit + 1);
			e.close();
		});
		assertEquals(Site.Failure.Why.TOO_LARGE,
				get("big.webp", Site.Kind.PICTURE).failure.why());
		// It does not say, and goes on.
		server.on("/a.test/long.webp", e -> {
			e.sendResponseHeaders(200, 0);
			try (OutputStream out = e.getResponseBody()) {
				out.write(new byte[limit + 1]);
			} catch (IOException ex) {
				// The client stopped reading: as it should.
			}
		});
		assertEquals(Site.Failure.Why.TOO_LARGE,
				get("long.webp", Site.Kind.PICTURE).failure.why());
		// Exactly the limit is fine.
		server.on("/a.test/ok.webp", new byte[limit], "\"o\"");
		assertEquals(limit, get("ok.webp", Site.Kind.PICTURE).got.bytes().length);
		assertNull(shelf.read(ROOT.resolve("big.webp").toString()));
	}

	@Test
	public void aRedirectInsideTheSiteIsFollowed() throws Exception {
		server.on("/a.test/old", e -> {
			e.getResponseHeaders().add("Location", "/new/");
			TestServer.reply(e, 301, new byte[0]);
		});
		server.on("/a.test/new/", e -> {
			e.getResponseHeaders().add("Location", "https://a.test/final.json");
			TestServer.reply(e, 302, new byte[0]);
		});
		server.on("/a.test/final.json", "{\"done\":1}");
		assertEquals("{\"done\":1}", text(get("old", Site.Kind.DATA).got));
	}

	@Test
	public void aRedirectToHttpOrAnotherHostOrOutOfTheFolderIsRefused()
			throws Exception {
		Site folderSite = new Site(URI.create("https://a.test/sub/"), shelf,
				pool, server.opener());
		for (String target : new String[]{"http://a.test/x.json",
				"https://other.test/x.json", "https://a.test:8443/x.json",
				"https://a.test/other/x.json", "//other.test/x.json",
				"https://a.test/sub/../x.json", "ftp://a.test/x.json"}) {
			server.on("/a.test/sub/r.json", e -> {
				e.getResponseHeaders().add("Location", target);
				TestServer.reply(e, 302, new byte[0]);
			});
			int before = server.opened().size();
			Result r = new Result();
			folderSite.get(URI.create("https://a.test/sub/r.json"),
					Site.Kind.DATA, r);
			r.await();
			assertEquals(target, Site.Failure.Why.REFUSED, r.failure.why());
			assertEquals(target + ": nothing was opened for it", before + 1,
					server.opened().size());
		}
	}

	@Test
	public void aRedirectInACircleEndsAfterFiveSteps() throws Exception {
		server.on("/a.test/r1", e -> {
			e.getResponseHeaders().add("Location", "/r2");
			TestServer.reply(e, 302, new byte[0]);
		});
		server.on("/a.test/r2", e -> {
			e.getResponseHeaders().add("Location", "/r1");
			TestServer.reply(e, 302, new byte[0]);
		});
		Result r = get("r1", Site.Kind.DATA);
		assertEquals(Site.Failure.Why.REFUSED, r.failure.why());
		assertEquals(6, server.opened().size());
	}

	@Test
	public void anAddressOutsideTheSiteOrNotHttpsIsNeverOpened() throws Exception {
		for (String bad : new String[]{"http://a.test/x.json",
				"https://evil.test/x.json", "https://a.test:99/x.json",
				"file:///etc/passwd", "https://a.test/../x.json"}) {
			Result r = new Result();
			site.get(URI.create(bad), Site.Kind.DATA, r);
			r.await();
			assertEquals(bad, Site.Failure.Why.REFUSED, r.failure.why());
		}
		assertEquals(0, server.opened().size());
		assertNull(site.file("../x"));
		assertNull(site.file("https://evil.test/x"));
		assertEquals(ROOT.resolve("x/y.json"), site.file("x/y.json"));
	}

	@Test
	public void twoRequestsForOneFileMakeOneConnection() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch arrived = new CountDownLatch(1);
		server.on("/a.test/x.json", TestServer.after(release, arrived,
				e -> TestServer.reply(e, 200, "{}".getBytes(StandardCharsets.UTF_8))));
		Result one = new Result();
		Result two = new Result();
		site.get(ROOT.resolve("x.json"), Site.Kind.DATA, one);
		site.get(ROOT.resolve("x.json"), Site.Kind.DATA, two);
		assertTrue(arrived.await(30, TimeUnit.SECONDS));
		release.countDown();
		assertEquals("{}", text(one.await().got));
		assertEquals("{}", text(two.await().got));
		assertEquals(1, server.seen().size());
		assertEquals(1, server.opened().size());
	}

	@Test
	public void aCancelledRequestIsNotToldAndStoresNothing() throws Exception {
		// One thread: when the second answer is in, the first job is over.
		ExecutorService one = Executors.newSingleThreadExecutor();
		try {
			Site single = new Site(ROOT, shelf, one, server.opener());
			CountDownLatch release = new CountDownLatch(1);
			CountDownLatch arrived = new CountDownLatch(1);
			server.on("/a.test/slow.json", TestServer.after(release, arrived,
					e -> TestServer.reply(e, 200, new byte[]{1})));
			server.on("/a.test/ping.json", "{}");
			Result slow = new Result();
			Site.Request request = single.get(ROOT.resolve("slow.json"),
					Site.Kind.DATA, slow);
			assertTrue(arrived.await(30, TimeUnit.SECONDS));
			request.cancel();
			request.cancel();
			Result ping = new Result();
			single.get(ROOT.resolve("ping.json"), Site.Kind.DATA, ping);
			// The connection is not closed from here: the job ends when
			// the server answers, sees the flag and gives up.
			release.countDown();
			ping.await();
			assertEquals(0, slow.calls.get());
			assertNull(shelf.read(ROOT.resolve("slow.json").toString()));
			// A new request for the file starts its own work.
			Result again = new Result();
			single.get(ROOT.resolve("slow.json"), Site.Kind.DATA, again);
			assertEquals(1, again.await().got.bytes().length);
		} finally {
			one.shutdownNow();
		}
	}

	@Test
	public void aFileStaysOnTheWayWhileAnyoneStillWaitsForIt() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch arrived = new CountDownLatch(1);
		server.on("/a.test/x.json", TestServer.after(release, arrived,
				e -> TestServer.reply(e, 200, "{}".getBytes(StandardCharsets.UTF_8))));
		Result gone = new Result();
		Result stays = new Result();
		Site.Request first = site.get(ROOT.resolve("x.json"), Site.Kind.DATA, gone);
		site.get(ROOT.resolve("x.json"), Site.Kind.DATA, stays);
		assertTrue(arrived.await(30, TimeUnit.SECONDS));
		first.cancel();
		release.countDown();
		assertEquals("{}", text(stays.await().got));
		assertEquals(0, gone.calls.get());
		assertEquals(1, server.seen().size());
	}

	@Test
	public void aFileThatCannotBeStoredIsStillTheAnswer() throws Exception {
		File cache = new File(folder.getRoot(), "cache");
		server.on("/a.test/x.json", "{\"a\":1}");
		assertTrue(cache.setWritable(false));
		try {
			Result r = get("x.json", Site.Kind.DATA);
			assertEquals("{\"a\":1}", text(r.got));
			assertNull(r.got.offline());
		} finally {
			cache.setWritable(true);
		}
		assertEquals(0, cache.listFiles().length);
	}

	private static byte[] archive(String text) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("Ink.frag"));
			zip.write(text.getBytes(StandardCharsets.UTF_8));
		}
		return out.toByteArray();
	}

	private Index.Zip zip(String path, byte[] bytes) throws Exception {
		return new Index.Zip(ROOT.resolve(path).toString(), bytes.length,
				sha256(bytes));
	}

	private Result shader(Index.Zip zip) throws InterruptedException {
		Result r = new Result();
		site.shader(new Index.Shader("anna/Ink", "Ink", "", "anna", "", null,
				List.of(), null, null, zip, 0, 0, null, "", "", "",
				"", List.of(), "Ink.frag", List.of()), r);
		return r.await();
	}

	@Test
	public void aShaderIsFetchedCheckedAndKept() throws Exception {
		byte[] bytes = archive("void main() {}");
		server.on("/a.test/zips/ink.zip", bytes, "\"z\"");
		Index.Zip zip = zip("zips/ink.zip", bytes);
		assertArrayEquals(bytes, shader(zip).fetched.zip());
		assertArrayEquals(bytes, shelf.shader(zip.sha256()));
		// Opened again, even much later and with no network at all.
		clock.addAndGet(100 * Shelf.FRESH_MS);
		assertArrayEquals(bytes, shader(zip).fetched.zip());
		assertEquals(1, server.seen().size());
	}

	@Test
	public void aShaderThatDiffersFromTheIndexIsDamagedAndNothingIsKept()
			throws Exception {
		byte[] bytes = "the real one".getBytes(StandardCharsets.UTF_8);
		Index.Zip real = zip("zips/ink.zip", bytes);
		for (byte[] served : new byte[][]{"the real onE".getBytes(StandardCharsets.UTF_8),
				"short".getBytes(StandardCharsets.UTF_8),
				"the real one, and more".getBytes(StandardCharsets.UTF_8)}) {
			server.on("/a.test/zips/ink.zip", served, "\"z\"");
			Result r = shader(real);
			assertNull(r.fetched);
			assertEquals(new String(served), Site.Failure.Why.DAMAGED,
					r.failure.why());
			assertNull(shelf.shader(real.sha256()));
		}
		assertEquals(0, new File(folder.getRoot(), "kept").listFiles().length);
	}

	@Test
	public void aShaderTheIndexSaysIsHugeIsNotAsked() throws Exception {
		Result r = shader(new Index.Zip(ROOT.resolve("zips/x.zip").toString(),
				17L << 20, "a".repeat(64)));
		assertEquals(Site.Failure.Why.TOO_LARGE, r.failure.why());
		assertEquals(0, server.opened().size());
	}

	@Test
	public void aShaderThatCannotBeStoredSaysTheStorageIsFull() throws Exception {
		File kept = new File(folder.getRoot(), "kept");
		byte[] bytes = archive("void main() {}");
		server.on("/a.test/zips/ink.zip", bytes, "\"z\"");
		assertTrue(kept.setWritable(false));
		try {
			Result r = shader(zip("zips/ink.zip", bytes));
			assertNull(r.fetched);
			assertEquals(Site.Failure.Why.STORAGE, r.failure.why());
		} finally {
			kept.setWritable(true);
		}
	}

	@Test
	public void theFrontIsTheIndexAndMovedIsFollowedOnce() throws Exception {
		server.on("/a.test/index.json", index("\"https://b.test/c/\""));
		server.on("/b.test/c/index.json", index("null").replace(":3", ":7"));
		Result r = new Result();
		site.front(r);
		r.await();
		assertEquals(URI.create("https://b.test/c/"), r.front.site().root());
		assertEquals(7, r.front.home().shaders());
		assertEquals(2, server.seen().size());
		// The site that took over is the one that answers for the rest.
		server.on("/b.test/c/lists/new-1.json", "{\"list\":\"new\"}");
		Result list = new Result();
		r.front.site().get(r.front.site().file("lists/new-1.json"),
				Site.Kind.DATA, list);
		assertEquals("{\"list\":\"new\"}", text(list.await().got));
	}

	@Test
	public void movedInACircleStopsAtTheSecondSite() throws Exception {
		server.on("/a.test/index.json", index("\"https://b.test/\""));
		server.on("/b.test/index.json", index("\"https://a.test/\""));
		Result r = new Result();
		site.front(r);
		r.await();
		assertEquals(URI.create("https://b.test/"), r.front.site().root());
		assertEquals(2, server.seen().size());
	}

	@Test
	public void movedToHttpOrToItselfIsNotFollowed() throws Exception {
		for (String moved : new String[]{"\"http://b.test/\"", "\"https://a.test\"",
				"\"https://A.test/\"", "\"/b\"", "5"}) {
			server.on("/a.test/index.json", index(moved));
			clock.addAndGet(Shelf.FRESH_MS);
			Result r = new Result();
			site.front(r);
			r.await();
			assertEquals(moved, ROOT, r.front.site().root());
		}
		assertEquals(0, server.seen().stream()
				.filter(s -> s.path().startsWith("/b.test")).count());
	}

	@Test
	public void aSiteThatMovedToADeadAddressIsAFailureNotTheOldIndex()
			throws Exception {
		server.on("/a.test/index.json", index("\"https://b.test/\""));
		Result r = new Result();
		site.front(r);
		r.await();
		assertNull(r.front);
		assertEquals(Site.Failure.Why.STATUS, r.failure.why());
	}

	@Test
	public void aFrontOfAnotherVersionOrNoIndexIsSaid() throws Exception {
		server.on("/a.test/index.json", "{\"version\":2}");
		Result newer = new Result();
		site.front(newer);
		newer.await();
		assertEquals(Site.Failure.Why.UNREADABLE, newer.failure.why());
		assertTrue(newer.failure.needsNewerApp());
		// Where one is stored, that one counts (CatalogTest).
		server.on("/b.test/index.json", "<html>");
		Result broken = new Result();
		new Site(URI.create("https://b.test/"), shelf, pool,
				server.opener()).front(broken);
		broken.await();
		assertEquals(Site.Failure.Why.UNREADABLE, broken.failure.why());
		assertFalse(broken.failure.needsNewerApp());
	}

	@Test
	public void twoAskersForTheFrontMakeOneFetch() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch arrived = new CountDownLatch(1);
		server.on("/a.test/index.json", TestServer.after(release, arrived,
				e -> TestServer.reply(e, 200,
						index("null").getBytes(StandardCharsets.UTF_8))));
		Result one = new Result();
		Result two = new Result();
		site.front(one);
		site.front(two);
		assertTrue(arrived.await(30, TimeUnit.SECONDS));
		release.countDown();
		assertEquals(3, one.await().front.home().shaders());
		assertEquals(3, two.await().front.home().shaders());
		assertEquals(1, server.seen().size());
	}

	@Test
	public void theFrontOfAnOfflineSiteIsWhatIsStoredAndSaysSo() throws Exception {
		server.on("/a.test/index.json", index("null"));
		Result first = new Result();
		site.front(first);
		first.await();
		assertNull(first.front.got().offline());
		clock.addAndGet(Shelf.FRESH_MS);
		server.on("/a.test/index.json", e -> TestServer.reply(e, 500, new byte[0]));
		Result again = new Result();
		site.front(again);
		again.await();
		assertEquals(3, again.front.home().shaders());
		assertEquals(500, again.front.got().offline().status());
		assertNotNull(again.front.got().offline());
	}
}
