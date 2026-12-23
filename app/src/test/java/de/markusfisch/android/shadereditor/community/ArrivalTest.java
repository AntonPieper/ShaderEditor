package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class ArrivalTest {
	private static final URI ROOT = URI.create("https://a.test/");
	private static final String INDEX = "/a.test/index.json";
	private static final String ALL = "/a.test/all.json";

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final AtomicLong clock = new AtomicLong(1_000_000_000_000L);
	// The test's thread is the main thread: it runs what is posted.
	private final BlockingQueue<Runnable> posted = new LinkedBlockingQueue<>();
	private final List<String> opened = new ArrayList<>();
	private final List<String> missing = new ArrayList<>();
	private final List<Site.Failure> why = new ArrayList<>();
	private TestServer server;
	private ExecutorService pool;
	private ExecutorService own;
	private Shelf shelf;
	private Catalog catalog;
	private Arrival arrival;

	@Before
	public void setUp() throws IOException {
		server = new TestServer();
		pool = Executors.newCachedThreadPool();
		own = Executors.newSingleThreadExecutor();
		shelf = new Shelf(new File(folder.getRoot(), "cache"),
				new File(folder.getRoot(), "kept"), 20 << 20, clock::get);
		server.on(INDEX, "{\"version\":1,\"shaders\":2}");
		list("anna/A", "ben/B");
		process();
	}

	@After
	public void tearDown() {
		pool.shutdownNow();
		own.shutdownNow();
		server.close();
	}

	// As the app makes it when its process starts.
	private void process() {
		catalog = new Catalog(() -> new Catalog.Opened(new Site(ROOT, shelf,
				pool, server.opener()), shelf, Collections::emptyMap),
				() -> true, own,
				posted::add);
		arrival = new Arrival(catalog, new Arrival.Then() {
			@Override
			public void open(String id) {
				opened.add(id);
			}

			@Override
			public void missing(String id, Site.Failure failure) {
				missing.add(id);
				why.add(failure);
			}
		});
		catalog.setListener(arrival::changed);
	}

	private void list(String... ids) {
		List<String> rows = new ArrayList<>();
		for (String id : ids) {
			int slash = id.indexOf('/');
			rows.add("[\"" + id + "\",\"" + id.substring(slash + 1) + "\",\""
					+ id.substring(0, slash) + "\",\"3d\",\"zips/x.zip\",9,\""
					+ String.format("%064x", id.hashCode() & 0xffffffffL)
					+ "\",0,\"" + id.substring(slash + 1) + "\"]");
		}
		server.on(ALL, "{\"version\":1,\"fields\":[\"id\",\"folder\","
				+ "\"author\",\"subject\",\"zip\",\"bytes\",\"sha256\","
				+ "\"likes\",\"name\",\"entry\"],\"shaders\":["
				+ String.join(",", rows)
				+ "]}");
	}

	// Runs what the catalog posts until nothing is read or asked.
	private void settle() throws InterruptedException {
		while (catalog.isReading() || catalog.isAsking()) {
			Runnable next = posted.poll(30, TimeUnit.SECONDS);
			assertNotNull("nothing more happens", next);
			next.run();
		}
		Runnable more;
		while ((more = posted.poll()) != null) {
			more.run();
		}
	}

	private void arrive(String id) throws InterruptedException {
		arrival.start(id);
		settle();
	}

	private int sent() {
		return server.opened().size();
	}

	@Test
	public void aColdStartAsksForTheListAndOpensTheShader()
			throws InterruptedException {
		arrive("ben/B");
		assertEquals(List.of("ben/B"), opened);
		assertTrue(missing.isEmpty());
		assertNull(arrival.waiting());
	}

	@Test
	public void aListThatStandsOpensItAtOnceWithoutAskingAgain()
			throws InterruptedException {
		arrive("ben/B");
		int before = sent();
		process();
		opened.clear();
		arrival.start("anna/A");
		// The stored list is read, nothing is asked: it is of today.
		assertTrue(catalog.isReading());
		settle();
		assertEquals(List.of("anna/A"), opened);
		assertEquals(before, sent());
	}

	@Test
	public void aShaderOfThisMorningIsAskedForOnceMoreThanTheListOfToday()
			throws InterruptedException {
		arrive("ben/B");
		process();
		opened.clear();
		list("anna/A", "ben/B", "cleo/C");
		clock.addAndGet(Shelf.FRESH_MS);
		int before = sent();
		arrive("cleo/C");
		assertEquals(List.of("cleo/C"), opened);
		assertTrue(sent() > before);
	}

	// The page the link was on may show a newer version of one listed.
	@Test
	public void aLinkAsksThoughTheSiteAnsweredBefore()
			throws InterruptedException {
		arrive("ben/B");
		clock.addAndGet(Shelf.FRESH_MS);
		long before = lists();
		arrive("ben/B");
		assertEquals(1, lists() - before);
		assertEquals(List.of("ben/B", "ben/B"), opened);
	}

	// How often the list itself was asked for.
	private long lists() {
		return server.opened().stream().filter(a -> a.endsWith("/all.json")).count();
	}

	@Test
	public void aShaderTheSiteHasNotIsGoneAndAskedForOnlyOnce()
			throws InterruptedException {
		arrive("ben/B");
		process();
		clock.addAndGet(Shelf.FRESH_MS);
		long before = lists();
		arrive("nobody/Nothing");
		assertEquals(List.of("nobody/Nothing"), missing);
		assertNull(why.get(0));
		// Today's list stands, so it is asked for once, for this.
		assertEquals(1, lists() - before);
		arrive("anna/A");
		assertEquals(List.of("ben/B", "anna/A"), opened);
	}

	@Test
	public void aListThatWasAskedForOnTheWayIsNotAskedForAgain()
			throws InterruptedException {
		arrive("nobody/Nothing");
		assertEquals(List.of("nobody/Nothing"), missing);
		// Nothing stood, so the visit asked, and its answer was the one.
		assertEquals(1, lists());
	}

	@Test
	public void withoutAConnectionAndNoListItSaysSo()
			throws InterruptedException {
		server.close();
		arrive("ben/B");
		assertTrue(opened.isEmpty());
		assertEquals(List.of("ben/B"), missing);
		assertNotNull(why.get(0));
		assertEquals(Site.Failure.Why.OFFLINE, why.get(0).why());
	}

	@Test
	public void withoutAConnectionWhatStandsOpens()
			throws InterruptedException {
		arrive("ben/B");
		process();
		opened.clear();
		server.close();
		arrive("ben/B");
		assertEquals(List.of("ben/B"), opened);
		assertTrue(missing.isEmpty());
	}

	@Test
	public void aListThatIsNoListIsSaidAndOpensNothing()
			throws InterruptedException {
		server.on(ALL, "this is not a list");
		arrive("ben/B");
		assertTrue(opened.isEmpty());
		assertEquals(List.of("ben/B"), missing);
		assertNotNull(why.get(0));
	}

	@Test
	public void theLastLinkIsTheOneThatCounts() throws InterruptedException {
		arrival.start("anna/A");
		arrival.start("ben/B");
		assertEquals("ben/B", arrival.waiting());
		settle();
		assertEquals(List.of("ben/B"), opened);
	}

	@Test
	public void aShaderGivenUpOpensNothing() throws InterruptedException {
		arrival.start("anna/A");
		arrival.cancel();
		settle();
		assertTrue(opened.isEmpty());
		assertTrue(missing.isEmpty());
	}

	@Test
	public void twoInARowAreTwoOpenings() throws InterruptedException {
		arrive("anna/A");
		arrive("anna/A");
		assertEquals(List.of("anna/A", "anna/A"), opened);
	}
}
