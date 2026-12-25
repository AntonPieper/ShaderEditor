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
	private volatile boolean connected = true;
	private volatile Site.Opener opener;
	// The shaders of which the phone holds some version, id and name.
	private volatile Map<String, String> onPhone = Map.of();

	@Before
	public void setUp() throws IOException {
		server = new TestServer();
		opener = server.opener();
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
				pool, url -> opener.open(url)), shelf, () -> onPhone),
				() -> connected, own,
				posted::add);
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

	// The drawer is opened again, once the stored files are old.
	private void later10Minutes() {
		clock.addAndGet(Shelf.FRESH_MS);
		catalog.reopen();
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
			later10Minutes();
			catalog = catalog();
		}
		assertNull(catalog.failure());
		assertEquals(List.of(), server.opened());

		look(true);
		assertEquals(List.of("https://a.test/index.json",
				"https://a.test/all.json"), server.opened());
	}

	// Somebody may go in while what is stored is still being read.
	// A link names a shader the list of this morning may not have: the
	// site is asked, however new the stored files are.
	@Test
	public void askingNowAsksWhateverTheAgeOfTheListButWhileItIsAsked()
			throws InterruptedException {
		look(true);
		int before = sent();
		catalog.askNow();
		settle();
		assertEquals(before + 2, sent());

		clock.addAndGet(Shelf.FRESH_MS);
		catalog.askNow();
		catalog.askNow();
		settle();
		assertEquals(before + 4, sent());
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
	public void itIsAskedOncePerOpeningOfTheDrawer()
			throws InterruptedException {
		look(true);
		clock.addAndGet(60 * 60 * 1000);
		look(true);
		look(false);
		look(true);
		assertEquals(List.of("ben/B", "anna/A"), standing());
		assertEquals(2, sent());

		catalog.reopen();
		look(false);
		assertEquals("the first level asks nothing", 2, sent());
		look(true);
		assertEquals(4, sent());
	}

	@Test
	public void noAnswerIsAskedForAgainInTheSameOpening()
			throws InterruptedException {
		server.on(ALL, "nonsense");
		look(true);
		assertNotNull(catalog.failure());
		clock.addAndGet(Shelf.FRESH_MS);
		list("anna/A 1");
		look(true);
		assertNull(catalog.failure());
		assertEquals(List.of("anna/A"), later());
	}

	private final List<String> came = new ArrayList<>();

	private void reload() throws InterruptedException {
		catalog.reload((fresh, updates) -> came.add((fresh != null
				? String.valueOf(fresh.size())
				: "-") + " " + updates));
		settle();
	}

	@Test
	public void aReloadAsksAtOnceAndWhatItBringsStands() throws Exception {
		look(true);
		catalog.look(false);
		int before = sent();
		reload();
		assertEquals(before + 2, sent());
		assertEquals(List.of("0 0"), came);
		onPhone = Map.of("anna/A", "A");
		server.on(ALL, all("anna/A 1", "ben/B 5", "carl/C 2")
				.replace(sum("anna/A"), sum("anna/new")));
		came.clear();
		reload();
		assertEquals(List.of("1 1"), came);
		assertEquals(List.of("ben/B", "carl/C", "anna/A"), standing());
		assertEquals(List.of(), later());
	}

	@Test
	public void aRenamedOneAtAReloadIsNotNew() throws Exception {
		look(true);
		catalog.look(false);
		server.on(ALL, "{\"version\":1,\"fields\":[\"id\",\"name\"," +
				"\"author\",\"zip\",\"bytes\",\"sha256\",\"likes\"," +
				"\"was\",\"entry\"],\"shaders\":[[\"anna/Drizzle\"," +
				"\"Drizzle\",\"anna\",\"zips/x.zip\",9,\"" + sum("anna/A") +
				"\",1,[\"anna/A\"]],[\"ben/B\",\"B\",\"ben\"," +
				"\"zips/y.zip\",9,\"" + sum("ben/B") + "\",5,[]]]}");

		reload();

		assertEquals(List.of("0 0"), came);
	}

	// Before there was a list, nothing of it is news.
	@Test
	public void theFirstListByAReloadSaysNothing() throws Exception {
		opener = url -> {
			throw new IOException("no answer");
		};
		look(true);
		opener = server.opener();
		reload();
		assertEquals(List.of("- 0"), came);
		assertEquals(List.of("ben/B", "anna/A"), standing());
	}

	@Test
	public void aReloadWithoutAnAnswerSaysAsToday() throws Exception {
		look(true);
		catalog.look(false);
		server.close();
		reload();
		assertEquals(List.of("- 0"), came);
		assertTrue(catalog.isUnreached());
		assertEquals(List.of("ben/B", "anna/A"), standing());
	}

	@Test
	public void aTapTakesWhatCameInSinceTheLook()
			throws InterruptedException {
		look(true);
		catalog.look(false);
		later10Minutes();
		list("ben/B 9", "anna/A 1", "carl/C 2");
		look(true);
		assertEquals(List.of("ben/B", "anna/A"), standing());
		assertEquals(5, catalog.find("ben/B").likes());
		assertEquals(9, catalog.latest("ben/B").likes());
		assertEquals("carl/C", catalog.latest("carl/C").id());
		assertNull(catalog.latest("dora/D"));
	}

	// Only going in asks: looking at the first level sends nothing, however
	// old the list is.
	@Test
	public void lookingAtTheFirstLevelAsksNothing()
			throws InterruptedException {
		look(true);
		later10Minutes();
		look(false);
		catalog = catalog();
		look(false);
		assertEquals(2, sent());
		look(true);
		assertEquals(4, sent());
	}

	@Test
	public void aClockSetBackKeepsNoListForGood()
			throws InterruptedException {
		look(true);
		clock.addAndGet(-400 * 24 * 60 * 60 * 1000L);
		catalog.reopen();
		look(true);
		assertEquals(4, sent());
	}

	@Test
	public void whatIsStillCurrentIsNotSentAgain()
			throws InterruptedException {
		server.on(INDEX, "{\"version\":1}".getBytes(), "\"i\"");
		server.on(ALL, all("anna/A 1").getBytes(), "\"a\"");
		look(true);
		later10Minutes();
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
		later10Minutes();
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
		later10Minutes();
		list("dora/D 0", "ben/B 9", "anna/A 1", "carl/C 5");
		// Somebody goes in: the list comes, and stands the next time.
		look(true);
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
		later10Minutes();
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
				later10Minutes();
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
		later10Minutes();
		server.close();
		look(true);
		assertTrue(catalog.isUnreached());
		assertFalse(catalog.isOffline());
		assertEquals(List.of("ben/B", "anna/A"), standing());
	}

	// A tap that found no answer greys the list and hides nothing: the
	// next look decides anew.
	@Test
	public void aFailedTapHidesNothing() throws InterruptedException {
		look(true);
		catalog.setFailure(new Site.Failure(Site.Failure.Why.OFFLINE, "",
				null));
		assertTrue(catalog.isUnreached());
		assertFalse(catalog.isOffline());
		look(true);
		assertFalse(catalog.isUnreached());
		assertEquals(2, sent());
	}

	// The oldest shaders are let go, and others come without the list
	// being read again.
	@Test
	public void theNextLookSeesWhatIsOnThePhone()
			throws IOException, InterruptedException {
		look(true);
		shelf.putShader(sum("ben/B"), new byte[]{1});
		look(false);
		Runnable told = posted.poll(30, TimeUnit.SECONDS);
		assertNotNull("nothing more happens", told);
		told.run();
		assertTrue(catalog.isKept(catalog.find("ben/B")));

		assertTrue(new File(folder.getRoot(), "kept/" + sum("ben/B"))
				.delete());
		look(false);
		told = posted.poll(30, TimeUnit.SECONDS);
		assertNotNull("nothing more happens", told);
		told.run();
		assertFalse(catalog.isKept(catalog.find("ben/B")));
	}

	@Test
	public void theNewestFewAreFoundAmongThoseWanted()
			throws InterruptedException {
		list("anna/A 1", "ben/B 5", "cy/C 2");
		look(true);
		look(false);
		assertEquals(List.of("anna/A", "cy/C"), ids(catalog.newest(2,
				shader -> !shader.id().startsWith("ben/"))));
	}

	// The list is of this morning, the phone in airplane mode since.
	@Test
	public void aLookFindsThatThereIsNoConnection()
			throws InterruptedException {
		look(true);
		clock.addAndGet(60 * 60 * 1000);
		catalog = catalog();
		connected = false;
		look(true);
		assertTrue(catalog.isOffline());
		assertEquals(List.of("ben/B", "anna/A"), standing());
	}

	// Only a look hides or brings back: not what ends later, and not the
	// system's state on its own.
	@Test
	public void whatIsHiddenIsDecidedAtTheLook()
			throws InterruptedException {
		look(true);
		connected = false;
		assertFalse(catalog.isOffline());
		look(false);
		assertTrue(catalog.isOffline());
		catalog.setFailure(null);
		assertTrue(catalog.isOffline());
		connected = true;
		assertTrue(catalog.isOffline());
		look(true);
		assertFalse(catalog.isOffline());
	}

	// Entered on a bad network, ten seconds of scrolling, then the time
	// out: what stands stays and turns grey.
	@Test
	public void anAskingThatFailsLaterHidesNothing()
			throws InterruptedException {
		look(true);
		later10Minutes();
		server.close();
		catalog.look(true);
		assertFalse(catalog.isOffline());
		settle();
		assertTrue(catalog.isUnreached());
		assertFalse(catalog.isOffline());
	}

	private Site.Opener hanging(CountDownLatch arrived, CountDownLatch end) {
		return url -> {
			arrived.countDown();
			try {
				end.await();
			} catch (InterruptedException e) {
				throw new IOException(e);
			}
			throw new java.net.SocketTimeoutException("timed out");
		};
	}

	// The list hangs, a shader was fetched meanwhile (OtherShaders.fetch
	// says so with null): "No connection. The grey ones need one." is said
	// and all turns grey after the site answered.
	@Test
	public void anOldTimeoutDoesNotGreyAfterAShaderWasFetched()
			throws InterruptedException {
		look(true);
		later10Minutes();
		CountDownLatch arrived = new CountDownLatch(1);
		CountDownLatch end = new CountDownLatch(1);
		opener = hanging(arrived, end);
		catalog.look(true);
		arrived.await();
		catalog.setFailure(null);
		end.countDown();
		settle();
		assertFalse(catalog.isUnreached());
	}

	// Lost while an old question hangs, back again, looked anew.
	@Test
	public void aQuestionOfBeforeTheLookDoesNotGreyAfterIt()
			throws InterruptedException {
		look(true);
		later10Minutes();
		CountDownLatch arrived = new CountDownLatch(1);
		CountDownLatch end = new CountDownLatch(1);
		opener = hanging(arrived, end);
		connected = false;
		catalog.look(true);
		arrived.await();
		opener = server.opener();
		connected = true;
		catalog.look(true);
		end.countDown();
		settle();
		assertFalse(catalog.isUnreached());
	}

	// In airplane mode, a link to a shader no list has, within ten minutes
	// of the list.
	@Test
	public void aLinkOfflineIsNotSaidToBeGone() throws InterruptedException {
		look(true);
		connected = false;
		server.close();
		look(true);
		catalog.askNow();
		settle();
		assertTrue(catalog.isUnreached());
	}

	// The same behind a dead access point or VPN: Android says connected,
	// the site cannot be reached. failure null makes Arrival say that the
	// shader "is not there any more".
	@Test
	public void aLinkOnADeadNetworkIsNotSaidToBeGone()
			throws InterruptedException {
		look(true);
		server.close();
		look(true);
		catalog.askNow();
		settle();
		assertTrue(catalog.failure() != null);
	}

	// The site gave the new list, then the connection went: nothing
	// failed, and the look decided what is hidden.
	@Test
	public void aListThatCameIsNoFailure() throws InterruptedException {
		look(true);
		later10Minutes();
		catalog.look(true);
		Runnable answer = posted.poll(30, TimeUnit.SECONDS);
		connected = false;
		answer.run();
		settle();
		assertFalse(catalog.isUnreached());
	}

	@Test
	public void likesAreAnOrderOnceSomebodyLikedOne()
			throws InterruptedException {
		list("anna/A 0", "ben/B 0");
		look(true);
		assertFalse(catalog.isLiked());
		catalog.look(false);
		assertFalse(catalog.isLiked());
		later10Minutes();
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
		// Listed nowhere, but found: one that runs keeps running.
		assertTrue(catalog.isHidden(catalog.find("carl/C")));
		assertFalse(catalog.isHidden(catalog.find("ben/B")));
		assertTrue(catalog.isKept(catalog.find("ben/B")));
		assertFalse(catalog.isKept(catalog.find("anna/A")));
		catalog.keep(catalog.find("anna/A"));
		assertTrue(catalog.isKept(catalog.find("anna/A")));
	}

	@Test
	public void aLibraryOfSomebodyHiddenIsNotListed() throws Exception {
		String libraries = ",\"libraries\":[" + String.join(",",
				library("anna/noise", ""), library("carl/fog", ""),
				library("dora/sdf", "\"carl/sdf\"")) + "]}";
		String list = all("anna/A 1");
		server.on(ALL, list.substring(0, list.length() - 1) + libraries);
		shelf.hide("carl");
		assertEquals(List.of(), catalog.libraries());
		look(true);
		List<String> ids = new ArrayList<>();
		for (Index.ListedLibrary one : catalog.libraries()) {
			ids.add(one.id());
		}
		assertEquals(List.of("anna/noise"), ids);
	}

	private static String library(String id, String was) {
		return "{\"id\":\"" + id + "\",\"line\":\"\",\"author\":\"x\"," +
				"\"was\":[" + was + "]}";
	}

	// One shader or all of an author are gone from every list at once and
	// come back as they went; the address to report one names it.
	@Test
	public void whatIsHiddenGoesAtOnceAndComesBack() throws Exception {
		server.on(INDEX, "{\"version\":1,\"report\":" +
				"\"https://r.test/new?title=Report%3A%20{id}\"}");
		list("anna/A 1", "anna/Z 2", "ben/B 5");
		look(true);
		catalog.look(false);
		assertEquals(List.of("ben/B", "anna/Z", "anna/A"), standing());
		assertFalse(catalog.hidesAny());
		hide("anna/Z", true);
		assertEquals(List.of("ben/B", "anna/A"), standing());
		hide("ben", true);
		assertEquals(List.of("anna/A"), standing());
		assertTrue(catalog.hidesAny());
		assertEquals(List.of("anna/A"), ids(catalog.standing(
				Catalog.Order.NEWEST, null)));
		hide("ben", false);
		assertEquals(List.of("ben/B", "anna/A"), standing());
		assertEquals("https://r.test/new?title=Report%3A%20anna%2FZ%201",
				catalog.report("anna/Z 1"));
	}

	// A hidden shader its author renamed stays hidden under its new id:
	// the list says the old ids that lead to it. Nothing but the person
	// changes what is hidden.
	@Test
	public void aHiddenShaderStaysHiddenWhenItIsRenamed() throws Exception {
		look(true);
		shelf.hide("anna/A");
		later10Minutes();
		server.on(ALL, "{\"version\":1,\"fields\":[\"id\",\"name\"," +
				"\"author\",\"zip\",\"bytes\",\"sha256\",\"likes\"," +
				"\"was\",\"entry\"],\"shaders\":[[\"anna/Ann\",\"Ann\",\"anna\"," +
				"\"zips/x.zip\",9,\"" + sum("anna/Ann") + "\",1," +
				"[\"anna/Old\",\"anna/A\"]],[\"ben/B\",\"B\",\"ben\"," +
				"\"zips/y.zip\",9,\"" + sum("ben/B") + "\",5,\"anna/A\"]]}");
		look(true);
		catalog.look(false);
		assertEquals(List.of("ben/B"), standing());
		assertTrue(catalog.isHidden(catalog.find("anna/Ann")));
		assertEquals(List.of("anna/A"), shelf.hidden());
		shelf.unhide("anna/A");
		assertFalse(catalog.isHidden(catalog.find("anna/Ann")));
	}

	// An id is the shader it leads to by was, in either list, and who
	// hides it under one of its ids hides it under all of them.
	@Test
	public void anOldIdIsTheShaderItLeadsTo() throws Exception {
		list("anna/Rain 1", "ben/B 5");
		look(true);
		look(true);
		later10Minutes();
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
		// Hidden under its old id it is hidden once, and shown by that.
		hide("anna/Rain", true);
		hide("anna/Drizzle", true);
		assertEquals(List.of("anna/Rain"), shelf.hidden());
		hide("anna/Rain", false);
		assertFalse(catalog.isHidden("anna/Drizzle"));
		hide("anna/Drizzle", true);
		assertEquals(List.of("ben/B"), standing());
		assertTrue(catalog.isHidden("anna/Rain"));
		hide("anna/Drizzle", false);
		assertFalse(catalog.isHidden("anna/Rain"));
		catalog.look(false);
		assertEquals("anna/Drizzle", catalog.find("anna/Rain").id());
		hide("anna/Rain", true);
		assertEquals(List.of("ben/B"), standing());
		assertTrue(catalog.isHidden("anna/Drizzle"));
		assertFalse(catalog.isHidden("ben/B"));
	}

	// Rain became Drizzle and its author made another Rain: what the
	// phone has as Rain is the new one's, and who hid Rain still does not
	// see Drizzle. What no list has is named as the phone knows it.
	@Test
	public void anIdUsedAgainIsNobodysEarlierOne() throws Exception {
		onPhone = Map.of("anna/Rain", "Rain", "carl/Gone", "Gone");
		server.on(ALL, "{\"version\":1,\"fields\":[\"id\",\"name\"," +
				"\"author\",\"zip\",\"bytes\",\"sha256\",\"likes\"," +
				"\"was\",\"entry\"],\"shaders\":[[\"anna/Drizzle\"," +
				"\"Drizzle\",\"anna\",\"zips/x.zip\",9,\"" +
				sum("anna/Drizzle") + "\",1,[\"anna/Rain\"]],[\"anna/Rain\"," +
				"\"Rain\",\"anna\",\"zips/y.zip\",9,\"" + sum("anna/Rain") +
				"\",5,[]]]}");
		look(true);
		assertFalse(catalog.isKept(catalog.latest("anna/Drizzle")));
		assertTrue(catalog.isKept(catalog.latest("anna/Rain")));
		assertEquals(List.of("carl/Gone"), ids(catalog.unlisted()));
		hide("anna/Rain", true);
		assertTrue(catalog.isHidden("anna/Drizzle"));
	}

	// Another shader may have the same ZIP: it is looked for again.
	@Test
	public void afterARemovalTheShelfIsCountedAgain() throws Exception {
		shelf.putShader(sum("ben/B"), new byte[]{1});
		look(true);
		catalog.look(false);
		Index.Shader shader = catalog.find("ben/B");

		catalog.left(List.of(shader));
		Runnable counted = posted.poll(30, TimeUnit.SECONDS);
		assertNotNull("not counted again", counted);
		counted.run();

		assertTrue(catalog.isHere(shader));
	}

	@Test
	public void whatWasCountedBeforeARemovalIsCountedAgain()
			throws Exception {
		onPhone = Map.of("anna/A", "A");
		look(true);
		catalog.look(false);
		onPhone = Map.of("anna/A", "A", "ben/B", "B");
		catalog.look(false);
		Runnable counted = posted.poll(30, TimeUnit.SECONDS);
		Index.Shader shader = catalog.find("ben/B");
		catalog.leave(shader);
		onPhone = Map.of("anna/A", "A");
		catalog.left(List.of(shader));

		counted.run();

		assertFalse(catalog.isKept(shader));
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

	// What waits for what is stored is told once it is read, and a hide
	// says whether the disk took it and whether it changed anything.
	@Test
	public void aHideWaitsForWhatIsStored() throws Exception {
		boolean[] taken = new boolean[2];
		catalog.hide("ben", true, (answer, changed) -> {
			taken[0] = answer;
			taken[1] = changed;
		});
		settle();
		Runnable next = posted.poll(30, TimeUnit.SECONDS);
		assertNotNull("nothing more happens", next);
		next.run();
		assertTrue(taken[0]);
		assertTrue(taken[1]);
		assertTrue(shelf.isHidden("ben"));
		catalog.hide("ben", true, (answer, changed) -> {
			taken[0] = answer;
			taken[1] = changed;
		});
		next = posted.poll(30, TimeUnit.SECONDS);
		assertNotNull("nothing more happens", next);
		next.run();
		assertTrue(taken[0]);
		assertFalse("hidden before", taken[1]);
	}

	private void hide(String what, boolean hide) throws InterruptedException {
		catalog.hide(what, hide, (taken, changed) ->
				assertTrue("not taken", taken));
		Runnable next = posted.poll(30, TimeUnit.SECONDS);
		assertNotNull("nothing more happens", next);
		next.run();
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
