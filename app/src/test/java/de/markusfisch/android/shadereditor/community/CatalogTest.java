package de.markusfisch.android.shadereditor.community;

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

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;

public class CatalogTest {
	private static final URI ROOT = URI.create("https://a.test/");

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final AtomicLong clock = new AtomicLong(1_000_000_000);
	// The test's thread is the main thread: it runs what is posted.
	private final BlockingQueue<Runnable> posted = new LinkedBlockingQueue<>();
	private TestServer server;
	private ExecutorService pool;
	private ExecutorService disk;
	private Shelf shelf;
	private Catalog catalog;

	@Before
	public void setUp() throws IOException {
		server = new TestServer();
		pool = Executors.newCachedThreadPool();
		disk = Executors.newSingleThreadExecutor();
		shelf = new Shelf(new File(folder.getRoot(), "cache"),
				new File(folder.getRoot(), "kept"), 20 << 20, clock::get);
		catalog = catalog();
		server.on("/a.test/index.json", "{\"version\":1,\"shaders\":4," +
				"\"groups\":{\"touch\":2,\"tilt\":0}}");
		list("new", 1, 2, "anna/A", "ben/B");
		list("new", 2, 2, "ben/B", "carl/C");
	}

	@After
	public void tearDown() {
		pool.shutdownNow();
		disk.shutdownNow();
		server.close();
	}

	// As the app makes it after its process died.
	private Catalog catalog() {
		return new Catalog(() -> new Catalog.Opened(
				new Site(ROOT, shelf, pool, server.opener()), shelf,
				BuiltIn.of(BuiltIn.HOME, new DirectoryProjectFiles(
						ExamplesTest.folder()))), disk, posted::add);
	}

	private void list(String key, int page, int pages, String... ids) {
		server.on("/a.test/lists/" + key + "-" + page + ".json",
				page(key, page, pages, 0, ids));
	}

	private static String page(String key, int page, int pages, int likes,
			String... ids) {
		List<String> shaders = new ArrayList<>();
		for (String id : ids) {
			shaders.add("{\"id\":\"" + id + "\",\"name\":\"" +
					id.substring(id.indexOf('/') + 1) + "\",\"author\":\"" +
					id.substring(0, id.indexOf('/')) + "\",\"likes\":" +
					likes + ",\"zip\":{\"url\":\"zips/x.zip\",\"bytes\":9," +
					"\"sha256\":\"" + "0".repeat(64) + "\"}}");
		}
		return "{\"list\":\"" + key + "\",\"page\":" + page +
				",\"pages\":" + pages + ",\"total\":4,\"shaders\":[" +
				String.join(",", shaders) + "]}";
	}

	private void until(BooleanSupplier is) throws InterruptedException {
		while (!is.getAsBoolean()) {
			Runnable next = posted.poll(30, TimeUnit.SECONDS);
			assertNotNull("nothing more happens", next);
			next.run();
		}
	}

	private void settle() throws InterruptedException {
		until(() -> !catalog.isReading() && !catalog.isAsking() &&
				!catalog.isAskingMore());
	}

	private void enter(String key) throws InterruptedException {
		catalog.enter(key);
		settle();
	}

	private void outdate() {
		clock.addAndGet(Shelf.FRESH_MS + 1);
	}

	private List<String> ids() {
		List<String> ids = new ArrayList<>();
		for (Catalog.Entry entry : catalog.shaders().entries()) {
			ids.add(entry.shader().id());
		}
		return ids;
	}

	@Test
	public void aRestoredListIsWhatIsStoredAndNothingIsSent()
			throws InterruptedException {
		catalog.restore(Catalog.NEW, 1);
		settle();
		assertNull(catalog.shaders());
		assertNull(catalog.failure());
		assertEquals(List.of(), server.opened());

		enter(Catalog.NEW);
		catalog.more();
		settle();
		int sent = server.opened().size();
		outdate();
		catalog = catalog();
		catalog.restore(Catalog.NEW, 2);
		settle();
		assertEquals(List.of("anna/A", "ben/B", "carl/C"), ids());
		assertEquals(2, catalog.pages());
		assertFalse(catalog.asks());
		assertEquals(sent, server.opened().size());
	}

	@Test
	public void whatWasTouchedStaysUntilTheNextVisit()
			throws InterruptedException {
		enter(Catalog.NEW);
		outdate();
		list("new", 1, 2, "dora/D", "anna/A");
		catalog.enter(Catalog.NEW);
		until(() -> !catalog.isReading());
		// What is stored is there before the site answered.
		assertEquals(List.of("anna/A", "ben/B"), ids());
		catalog.touched();
		settle();
		assertEquals(List.of("anna/A", "ben/B"), ids());

		enter(Catalog.NEW);
		assertEquals(List.of("dora/D", "anna/A"), ids());
	}

	@Test
	public void whatNobodyTouchedIsReplaced() throws InterruptedException {
		enter(Catalog.NEW);
		outdate();
		list("new", 1, 2, "dora/D", "anna/A");
		enter(Catalog.NEW);
		assertEquals(List.of("dora/D", "anna/A"), ids());
	}

	@Test
	public void aFurtherPageIsAppendedWithoutHiddenAndDoubleShaders()
			throws Exception {
		list("new", 2, 2, "ben/B", "mallory/M", "shadereditor/Ink");
		shelf.hide("mallory");
		enter(Catalog.NEW);
		assertTrue(catalog.shaders().more());
		catalog.more();
		assertTrue(catalog.isAskingMore());
		settle();
		assertEquals(List.of("anna/A", "ben/B", "shadereditor/Ink"), ids());
		assertEquals("Ink/main.frag", catalog.shaders().entries().get(2)
				.builtIn());
		assertFalse(catalog.shaders().more());
	}

	@Test
	public void aFurtherPageThatFailsIsAskedForAgain()
			throws InterruptedException {
		server.on("/a.test/lists/new-2.json", e ->
				TestServer.reply(e, 500, new byte[0]));
		enter(Catalog.NEW);
		catalog.more();
		settle();
		assertEquals(500, catalog.moreFailure().status());
		assertEquals(List.of("anna/A", "ben/B"), ids());
		list("new", 2, 2, "carl/C");
		catalog.more();
		settle();
		assertNull(catalog.moreFailure());
		assertEquals(List.of("anna/A", "ben/B", "carl/C"), ids());
	}

	@Test
	public void withoutTheSiteWhatIsStoredStaysAndSaysFromWhen()
			throws InterruptedException {
		long then = clock.get();
		enter(Catalog.NEW);
		outdate();
		server.close();
		enter(Catalog.NEW);
		assertEquals(Site.Failure.Why.OFFLINE, catalog.failure().why());
		assertEquals(then, catalog.at());
		assertEquals(List.of("anna/A", "ben/B"), ids());

		enter("touch");
		assertEquals(Site.Failure.Why.OFFLINE, catalog.failure().why());
		assertNull(catalog.shaders());
	}

	@Test
	public void tryAgainLoadsWhatCouldNotBeHad() throws InterruptedException {
		enter("touch");
		assertEquals(404, catalog.failure().status());
		list("touch", 1, 1, "anna/A");
		catalog.again();
		assertTrue(catalog.isAsking());
		settle();
		assertNull(catalog.failure());
		assertEquals(List.of("anna/A"), ids());
	}

	@Test
	public void anAnswerForAListThatWasLeftIsDropped()
			throws InterruptedException {
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch arrived = new CountDownLatch(1);
		server.on("/a.test/lists/touch-1.json", TestServer.after(release,
				arrived, e -> TestServer.reply(e, 200, page("touch", 1, 1, 0,
						"late/L").getBytes())));
		catalog.enter("touch");
		// The store, then the index: each answers on the main thread.
		for (int i = 0; i < 2; ++i) {
			posted.take().run();
		}
		assertTrue(arrived.await(30, TimeUnit.SECONDS));
		catalog.enter(Catalog.NEW);
		release.countDown();
		settle();
		assertEquals(List.of("anna/A", "ben/B"), ids());
		catalog.leave();
		assertNull(catalog.shaders());
	}

	@Test
	public void whatOnlyANewerAppReadsIsNotShownAsItWas()
			throws InterruptedException {
		enter(Catalog.NEW);
		outdate();
		server.on("/a.test/index.json", "{\"version\":2}");
		enter(Catalog.NEW);
		assertTrue(catalog.failure().needsNewerApp());
		assertNull(catalog.shaders());
	}

	@Test
	public void theKindsHaveTheirCountsAndPopularOnlyOnceSomethingIsLiked()
			throws InterruptedException {
		list("popular", 1, 1, "anna/A");
		enter(null);
		assertEquals(Map.of("touch", 2, "tilt", 0),
				catalog.kinds().counts());
		assertFalse(catalog.kinds().liked());

		outdate();
		server.on("/a.test/lists/popular-1.json",
				page("popular", 1, 1, 3, "anna/A"));
		enter(null);
		assertTrue(catalog.kinds().liked());
	}

	@Test
	public void aStoredSiteThatMovedIsReadWhereItMovedTo()
			throws InterruptedException {
		server.on("/a.test/index.json",
				"{\"version\":1,\"moved\":\"https://b.test/\"}");
		server.on("/b.test/index.json", "{\"version\":1}");
		server.on("/b.test/lists/new-1.json",
				page("new", 1, 1, 0, "ben/B"));
		enter(Catalog.NEW);
		assertEquals(List.of("ben/B"), ids());
		catalog = catalog();
		catalog.restore(Catalog.NEW, 1);
		settle();
		assertEquals(List.of("ben/B"), ids());
		assertEquals("b.test", catalog.site().root().getHost());
	}
}
