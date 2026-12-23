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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import androidx.core.util.Consumer;

import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

public class LinkTest {
	private static final URI ROOT = URI.create("https://a.test/");
	private static final String INDEX = "/a.test/index.json";
	private static final String ALL = "/a.test/all.json";

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final AtomicLong clock = new AtomicLong(1_000_000_000_000L);
	// The test's thread is the main thread: it runs what is posted.
	private final BlockingQueue<Runnable> posted = new LinkedBlockingQueue<>();
	private final List<String> missing = new ArrayList<>();
	private final List<Site.Failure> why = new ArrayList<>();
	private TestServer server;
	private ExecutorService pool;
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

	// What each Link was asked to fetch, with the answers still to give.
	private final List<String> fetched = new ArrayList<>();
	private final List<Consumer<Projects.Shown>> fetchOpened = new ArrayList<>();
	private final List<Runnable> fetchFailed = new ArrayList<>();
	private final List<Projects.Shown> shown = new ArrayList<>();
	// Whatever outlives a screen.
	private final Link.Held held = new Link.Held();
	private Link link;

	// As the app makes it when its process starts.
	private void process() {
		catalog = new Catalog(() -> new Catalog.Opened(new Site(ROOT, shelf,
				pool, server.opener()), shelf, Collections::emptyMap),
				() -> true, own,
				posted::add);
		screen();
	}

	// A screen of the process: the first, or one made again after a turn.
	private void screen() {
		Link mine = new Link(catalog, held, (id, opened, failed) -> {
			fetched.add(id);
			fetchOpened.add(opened);
			fetchFailed.add(failed);
		}, new Link.Out() {
			@Override
			public void opened(Projects.Shown now) {
				shown.add(now);
			}

			@Override
			public void failed(String id, Site.Failure failure,
					boolean told) {
				missing.add(id + (told ? " told" : ""));
				why.add(failure);
			}
		});
		link = mine;
		catalog.setListener(mine::changed);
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


	private int sent() {
		return server.opened().size();
	}

	private void arrive(String id) throws InterruptedException {
		link.start(id);
		settle();
	}

	private static Projects.Shown file(String id) {
		return new Projects.Shown(id,
				ProjectPath.parse("main.frag").value(), false);
	}

	@Test
	public void aLinkAtAColdStartIsFetchedAndNothingAskedToLetGoStopsIt()
			throws InterruptedException {
		link.start("ben/B");
		// The library is found, a level is shown: the drawer lets go of what
		// it was asked for; the link is not that.
		assertFalse(link.mayStop());
		settle();
		assertEquals(List.of("ben/B"), fetched);
		assertFalse("a fetch that is on its way is the link's too",
				link.mayStop());
		fetchOpened.get(0).accept(file("ben/B"));
		assertEquals(1, shown.size());
		assertTrue(link.mayStop());
		assertFalse(link.isPending());
	}

	@Test
	public void aTapOrAnotherLinkIsTheLastWord() throws InterruptedException {
		link.start("anna/A");
		link.replace();
		assertTrue(link.mayStop());
		settle();
		assertTrue(fetched.isEmpty());

		// Before the list is read, the last one is the one that counts.
		process();
		link.start("anna/A");
		link.start("ben/B");
		settle();
		assertEquals(List.of("ben/B"), fetched);
	}

	@Test
	public void aShaderThatCannotBeFetchedLeavesTheScreenToTheStart()
			throws InterruptedException {
		arrive("ben/B");
		fetchFailed.get(0).run();
		assertEquals(List.of("ben/B told"), missing);
		assertTrue(shown.isEmpty());
		assertFalse(link.isPending());
		assertTrue(link.mayStop());
	}

	@Test
	public void aShaderTheSiteLacksIsToldAndLeavesTheScreenToTheStart()
			throws InterruptedException {
		arrive("nobody/Nothing");
		assertEquals(List.of("nobody/Nothing"), missing);
		assertNull(why.get(0));
		assertFalse(link.isPending());
	}

	@Test
	public void noConnectionAndNoListLeavesTheScreenToTheStart()
			throws InterruptedException {
		server.close();
		arrive("ben/B");
		assertEquals(List.of("ben/B"), missing);
		assertEquals(Site.Failure.Why.OFFLINE, why.get(0).why());
		assertFalse(link.isPending());
	}

	@Test
	public void aTurnWhileTheListIsWaitedForGoesOn()
			throws InterruptedException {
		link.start("ben/B");
		link.leave();
		// The screen is made again before the list came.
		screen();
		assertTrue(link.isPending());
		link.resume();
		settle();
		assertEquals(List.of("ben/B"), fetched);
		fetchOpened.get(0).accept(file("ben/B"));
		assertEquals(1, shown.size());
	}

	@Test
	public void aTurnWhileTheShaderIsFetchedFetchesItAgain()
			throws InterruptedException {
		arrive("ben/B");
		assertEquals(1, fetched.size());
		// The old screen's fetch is cancelled with it, and answers nothing.
		link.leave();
		screen();
		link.resume();
		settle();
		assertEquals(List.of("ben/B", "ben/B"), fetched);
		fetchOpened.get(1).accept(file("ben/B"));
		assertEquals(1, shown.size());
		assertFalse(link.isPending());
	}

	@Test
	public void goingOnWithALinkThatIsOnItsWayStartsNothingNew()
			throws InterruptedException {
		arrive("ben/B");
		link.resume();
		link.resume();
		settle();
		assertEquals(List.of("ben/B"), fetched);
		link.start("anna/A");
		link.resume();
		settle();
		assertEquals(List.of("ben/B", "anna/A"), fetched);
	}

	@Test
	public void withNothingToGoOnWithNothingHappens()
			throws InterruptedException {
		link.resume();
		settle();
		assertTrue(fetched.isEmpty());
		assertFalse(link.isPending());
		assertTrue(link.mayStop());
	}
}
