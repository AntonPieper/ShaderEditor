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
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CatalogTest {
	private static final URI ROOT = URI.create("https://a.test/");
	private static final String INDEX = "/a.test/index.json";
	private static final String ALL = "/a.test/all.json";
	private static final Pattern ROW = Pattern.compile(
			"(.+?) (\\d+)(?: (\\D.*))?");

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final AtomicLong clock = new AtomicLong(1_000_000_000_000L);
	// The test's thread is the main thread: it runs what is posted.
	private final BlockingQueue<Runnable> posted = new LinkedBlockingQueue<>();
	private TestServer server;
	private ExecutorService pool;
	// What the catalog writes is there for the next process.
	private ExecutorService own;
	private Shelf shelf;
	private Catalog catalog;

	@Before
	public void setUp() throws IOException {
		server = new TestServer();
		pool = Executors.newCachedThreadPool();
		own = Executors.newSingleThreadExecutor();
		shelf = new Shelf(new File(folder.getRoot(), "cache"),
				new File(folder.getRoot(), "kept"), 20 << 20, clock::get);
		catalog = catalog();
		server.on(INDEX, "{\"version\":1,\"shaders\":2}");
		list("anna/A 1", "ben/B 5");
	}

	@After
	public void tearDown() {
		pool.shutdownNow();
		own.shutdownNow();
		server.close();
	}

	// As the app makes it after its process died.
	private Catalog catalog() {
		return new Catalog(() -> new Catalog.Opened(new Site(ROOT, shelf,
				pool, server.opener()), shelf), own, posted::add);
	}

	private void list(String... shaders) {
		server.on(ALL, all(shaders));
	}

	// Each "id likes" or "id likes name".
	private static String all(String... shaders) {
		List<String> rows = new ArrayList<>();
		for (String shader : shaders) {
			Matcher row = ROW.matcher(shader);
			assertTrue(shader, row.matches());
			String id = row.group(1);
			int slash = id.indexOf('/');
			String name = row.group(3);
			rows.add("[\"" + id + "\",\"" + id.substring(slash + 1) +
					"\",\"" + id.substring(0, slash) + "\",\"" +
					(id.hashCode() % 2 == 0 ? "patterns" : "3d") +
					"\",\"zips/x.zip\",9,\"" + sum(id) + "\"," +
					row.group(2) + ",\"" + (name != null
							? name
							: id.substring(slash + 1)) + "\"]");
		}
		return "{\"version\":1,\"fields\":[\"id\",\"folder\"," +
				"\"author\",\"subject\",\"zip\",\"bytes\",\"sha256\"," +
				"\"likes\",\"name\",\"entry\"],\"shaders\":[" +
				String.join(",", rows) +
				"]}";
	}

	private static String sum(String id) {
		return String.format("%064x", id.hashCode() & 0xffffffffL);
	}

	private void settle() throws InterruptedException {
		while (catalog.isReading() || catalog.isAsking()) {
			Runnable next = posted.poll(30, TimeUnit.SECONDS);
			assertNotNull("nothing more happens", next);
			next.run();
		}
	}

	private void look(boolean entered) throws InterruptedException {
		catalog.look(entered);
		settle();
	}

	private int sent() {
		return server.opened().size();
	}

	private void nextDay() {
		clock.addAndGet(Catalog.DAY_MS);
	}

	private static List<String> ids(List<Index.Shader> shaders) {
		List<String> ids = new ArrayList<>();
		for (Index.Shader shader : shaders) {
			ids.add(shader.id());
		}
		return ids;
	}

	private List<String> standing() {
		return ids(catalog.standing(Catalog.Order.LIKES, null));
	}

	private List<String> later() {
		return ids(catalog.later(Catalog.Order.LIKES, null));
	}

	@Test
	public void nobodyIsAskedBeforeSomebodyGoesIn()
			throws InterruptedException {
		for (int i = 0; i < 3; ++i) {
			look(false);
			nextDay();
			catalog = catalog();
		}
		assertNull(catalog.failure());
		assertEquals(List.of(), server.opened());

		look(true);
		assertEquals(List.of("https://a.test/index.json",
				"https://a.test/all.json"), server.opened());
	}

	// Somebody may go in while what is stored is still being read.
	// A link names a shader the list of this morning may not have; the
	// site's own freshness (ten minutes) still holds.
	@Test
	public void askingNowAsksWhateverTheAgeOfTheListButWhileItIsAsked()
			throws InterruptedException {
		look(true);
		int before = sent();
		catalog.askNow();
		settle();
		assertEquals("a list of a minute ago is current", before, sent());

		clock.addAndGet(Shelf.FRESH_MS);
		catalog.askNow();
		catalog.askNow();
		settle();
		assertEquals(before + 2, sent());
	}

	@Test
	public void askingNowBeforeTheStoreWasReadAsksNothing()
			throws InterruptedException {
		catalog.askNow();
		assertEquals(0, sent());
		look(false);
	}

	@Test
	public void goingInWhileTheStoreIsReadAsks()
			throws InterruptedException {
		catalog.look(false);
		look(true);
		assertEquals(2, sent());
	}

	@Test
	public void afterTheFirstVisitItIsAskedForOnceADay()
			throws InterruptedException {
		look(true);
		clock.addAndGet(60 * 60 * 1000);
		look(true);
		catalog = catalog();
		look(true);
		assertEquals(List.of("ben/B", "anna/A"), standing());
		assertEquals(2, sent());

		nextDay();
		look(false);
		look(true);
		assertEquals(4, sent());
	}

	// By itself it does not try again the same day, also not in another
	// process; somebody who goes in does.
	@Test
	public void aDayWithoutAnAnswerIsADay() throws InterruptedException {
		look(true);
		nextDay();
		server.on(INDEX, e -> TestServer.reply(e, 500, new byte[0]));
		look(false);
		assertEquals(3, sent());
		look(false);
		catalog = catalog();
		look(false);
		assertEquals(3, sent());
		look(true);
		assertEquals(4, sent());
		nextDay();
		look(false);
		assertEquals(5, sent());
	}

	@Test
	public void aClockSetBackKeepsNoListForGood()
			throws InterruptedException {
		look(true);
		clock.addAndGet(-400 * Catalog.DAY_MS);
		look(false);
		assertEquals(4, sent());
	}

	@Test
	public void whatIsStillCurrentIsNotSentAgain()
			throws InterruptedException {
		server.on(INDEX, "{\"version\":1}".getBytes(), "\"i\"");
		server.on(ALL, all("anna/A 1").getBytes(), "\"a\"");
		look(true);
		nextDay();
		look(true);
		assertNull(catalog.failure());
		assertEquals(List.of("anna/A"), standing());
		// And it counts as of today, in the next process too.
		catalog = catalog();
		look(true);
		assertEquals(4, sent());
	}

	// At the first visit the examples stand and the first list comes
	// under them, in every order: it takes its places at the next look,
	// as every later one does.
	@Test
	public void theFirstListComesBelowUntilTheNextLook()
			throws InterruptedException {
		look(true);
		assertEquals(List.of(), standing());
		assertEquals(List.of("ben/B", "anna/A"), later());
		assertEquals(List.of("anna/A", "ben/B"), ids(catalog.later(
				Catalog.Order.NEWEST, null)));
		catalog.look(false);
		assertEquals(List.of("ben/B", "anna/A"), standing());
		assertEquals(List.of(), later());
	}

	@Test
	public void whatComesInIsApartUntilSomebodyLooksAnew()
			throws InterruptedException {
		look(true);
		catalog.look(false);
		nextDay();
		list("dora/D 9", "anna/A 7", "ben/B 5");
		look(true);
		// The likes of what stands are those it stands by.
		assertEquals(List.of("ben/B", "anna/A"), standing());
		assertEquals(List.of("dora/D"), later());
		assertEquals("dora/D", catalog.find("dora/D").id());

		catalog.look(false);
		assertEquals(List.of("dora/D", "anna/A", "ben/B"), standing());
		assertEquals(List.of(), later());
	}

	@Test
	public void eachOrderIsOneOfTheSameList() throws InterruptedException {
		list("a/zebra 1", "b/Ant 3", "c/bee 1", "d/Cat 3");
		look(true);
		catalog.look(false);
		assertEquals(List.of("b/Ant", "d/Cat", "a/zebra", "c/bee"),
				standing());
		assertEquals(List.of("a/zebra", "b/Ant", "c/bee", "d/Cat"), ids(
				catalog.standing(Catalog.Order.NEWEST, null)));
		assertEquals(List.of("b/Ant", "c/bee", "d/Cat", "a/zebra"), ids(
				catalog.standing(Catalog.Order.NAME, null)));
	}

	// What one reads is the name, not the folder the site keeps it in.
	@Test
	public void byNameIsByTheNameShown() throws InterruptedException {
		list("a/zebra 1 Aurora", "b/Ant 3 water", "c/bee 1 Lava");
		look(true);
		catalog.look(false);
		assertEquals(List.of("a/zebra", "c/bee", "b/Ant"), ids(
				catalog.standing(Catalog.Order.NAME, null)));
	}

	private List<String> news() {
		return ids(catalog.news());
	}

	@Test
	public void theFirstVisitFindsNothingNew() throws InterruptedException {
		look(true);
		look(false);
		assertEquals(List.of("ben/B", "anna/A"), standing());
		assertEquals(List.of(), news());
		// Nor does the next process.
		catalog = catalog();
		look(false);
		assertEquals(List.of(), news());
	}

	@Test
	public void whatCameSinceTheLastVisitIsNewUntilItWasShown()
			throws InterruptedException {
		look(true);
		nextDay();
		list("dora/D 0", "ben/B 9", "anna/A 1", "carl/C 5");
		// The drawer is opened: the list comes, and stands the next time.
		look(false);
		assertEquals(List.of(), news());
		look(false);
		assertEquals(List.of("dora/D", "carl/C"), news());
		// A start of the app and a look at a subject alone show nothing.
		catalog = catalog();
		look(false);
		look(true);
		assertEquals(List.of("dora/D", "carl/C"), news());

		// Shown, they stay until the drawer is opened again.
		catalog.see();
		look(true);
		assertEquals(List.of("dora/D", "carl/C"), news());
		look(false);
		assertEquals(List.of(), news());
		catalog = catalog();
		look(false);
		assertEquals(List.of(), news());
	}

	// The list was lost and who saw what was not: the first that comes
	// is below until the next look, which says what is new in it.
	@Test
	public void theFirstListSaysWhatIsNewInItAtTheNextLook()
			throws InterruptedException, IOException {
		shelf.write(Shelf.SEEN, "anna/A".getBytes(), null);
		look(true);
		assertEquals(List.of(), news());
		look(false);
		assertEquals(List.of("ben/B"), news());
	}

	// What comes in while somebody looks was below all else: it is still
	// new the next time.
	@Test
	public void whatComesInDuringAVisitIsNewInTheNext()
			throws InterruptedException {
		look(true);
		nextDay();
		list("dora/D 0", "ben/B 9", "anna/A 1");
		look(true);
		catalog.see();
		look(false);
		assertEquals(List.of("dora/D"), news());
	}

	// One list, whatever its size: the subjects share it out.
	@Test
	public void threeThousandAreOneFile() throws InterruptedException {
		String[] shaders = new String[3000];
		for (int i = 0; i < shaders.length; ++i) {
			shaders[i] = "p" + i % 90 + "/Shader number " + i + " " + i % 50;
		}
		list(shaders);
		look(true);
		catalog.look(false);
		assertEquals(3000, standing().size());
		assertEquals(3000, catalog.standing(Catalog.Order.NAME, "patterns")
				.size() + catalog.standing(Catalog.Order.NAME, "3d").size());
		assertEquals(2, sent());
	}

	@Test
	public void nonsenseCostsNothingThatStandsNorWhatIsStored()
			throws InterruptedException {
		look(true);
		for (String nonsense : new String[]{"<html>Sign in</html>", "[]", "",
				"{\"list\":", "{\"error\":\"busy\"}",
				"{\"a\":\"" + "x".repeat(8 << 20) + "\"}"}) {
			for (String file : List.of(INDEX, ALL)) {
				nextDay();
				server.on(INDEX, "{\"version\":1}");
				list("anna/A 1");
				server.on(file, nonsense);
				look(true);
				assertNotNull(catalog.failure());
				assertEquals(List.of("ben/B", "anna/A"), standing());
				catalog = catalog();
				look(false);
				assertEquals(List.of("ben/B", "anna/A"), standing());
			}
		}
	}

	@Test
	public void withoutAConnectionWhatIsStoredStands()
			throws InterruptedException {
		look(true);
		nextDay();
		server.close();
		look(true);
		assertTrue(catalog.isOffline());
		assertEquals(List.of("ben/B", "anna/A"), standing());
	}

	// A tap that found no connection greys the list: who goes in again
	// asks whether there is one, whatever the age of the list, and a
	// drawer opened anew claims nothing.
	@Test
	public void itIsNotOfflineForGood() throws InterruptedException {
		look(true);
		Site.Failure none = new Site.Failure(Site.Failure.Why.OFFLINE, "",
				null);
		clock.addAndGet(Shelf.FRESH_MS);
		catalog.setFailure(none);
		look(true);
		assertFalse(catalog.isOffline());
		assertEquals(4, sent());

		catalog.setFailure(none);
		look(false);
		assertFalse(catalog.isOffline());
		assertEquals(4, sent());
	}

	@Test
	public void likesAreAnOrderOnceSomebodyLikedOne()
			throws InterruptedException {
		list("anna/A 0", "ben/B 0");
		look(true);
		assertFalse(catalog.isLiked());
		catalog.look(false);
		assertFalse(catalog.isLiked());
		nextDay();
		list("anna/A 0", "ben/B 1");
		look(true);
		assertFalse(catalog.isLiked());
		catalog.look(false);
		assertTrue(catalog.isLiked());
	}

	@Test
	public void whatOnlyANewerAppReadsSaysSo() throws InterruptedException {
		server.on(INDEX, "{\"version\":2}");
		look(true);
		assertTrue(catalog.failure().needsNewerApp());
		assertEquals(List.of(), later());
	}

	@Test
	public void itKnowsWhatIsOnThePhoneAndWhoIsHidden() throws Exception {
		shelf.putShader(sum("ben/B"), new byte[]{1});
		shelf.hide("carl");
		list("anna/A 1", "ben/B 5", "carl/C 9");
		look(true);
		assertEquals(List.of("ben/B", "anna/A"), later());
		assertNull(catalog.find("carl/C"));
		assertTrue(catalog.isKept(catalog.find("ben/B")));
		assertFalse(catalog.isKept(catalog.find("anna/A")));
		catalog.keep(catalog.find("anna/A"));
		assertTrue(catalog.isKept(catalog.find("anna/A")));
	}

	// An id is the shader it leads to by was, in either list.
	@Test
	public void anOldIdIsTheShaderItLeadsTo() throws Exception {
		list("anna/Rain 1", "ben/B 5");
		look(true);
		look(true);
		nextDay();
		server.on(ALL, "{\"version\":1,\"fields\":[\"id\",\"name\"," +
				"\"author\",\"zip\",\"bytes\",\"sha256\",\"likes\"," +
				"\"was\",\"entry\"],\"shaders\":[[\"anna/Drizzle\",\"Drizzle\"," +
				"\"anna\",\"zips/x.zip\",9,\"" + sum("anna/Drizzle") +
				"\",1,[\"anna/Rain\"]],[\"ben/B\",\"B\",\"ben\"," +
				"\"zips/y.zip\",9,\"" + sum("ben/B") + "\",5,[]]]}");
		look(true);
		assertEquals(List.of("ben/B", "anna/Rain"), standing());
		assertEquals(List.of("anna/Drizzle"), later());
		// Also while its old row stands; any other is as it stands.
		assertEquals("anna/Drizzle", catalog.find("anna/Rain").id());
		assertEquals("ben/B", catalog.find("ben/B").id());
		catalog.look(false);
		assertEquals("anna/Drizzle", catalog.find("anna/Rain").id());
	}

	// A list stored before the site said which file runs is no list to
	// use: the next process asks the site for one that says.
	@Test
	public void aListThatSaysNoFileThatRunsIsAskedForAgain()
			throws InterruptedException {
		server.on(ALL, all("ben/B 1").replace(",\"entry\"]", "]"));
		look(true);
		list("anna/A 1");
		catalog = catalog();
		look(true);
		assertEquals(List.of(), standing());
		assertEquals(List.of("anna/A"), later());
	}

	@Test
	public void whatWaitsForWhatIsStoredRunsOnceItIsRead()
			throws InterruptedException {
		boolean[] read = new boolean[1];
		catalog.read(() -> read[0] = true);
		assertFalse(read[0]);
		settle();
		assertTrue(read[0]);
		read[0] = false;
		catalog.read(() -> read[0] = true);
		assertTrue("read before", read[0]);
	}

	@Test
	public void aSiteThatMovedIsReadWhereItMovedTo()
			throws InterruptedException {
		server.on(INDEX, "{\"version\":1,\"moved\":\"https://b.test/\"}");
		server.on("/b.test/index.json", "{\"version\":1}");
		server.on("/b.test/all.json", all("ben/B 1"));
		look(true);
		assertEquals(List.of("ben/B"), later());
		catalog = catalog();
		look(false);
		assertEquals(List.of("ben/B"), standing());
		assertEquals("b.test", catalog.site().root().getHost());
	}
}
