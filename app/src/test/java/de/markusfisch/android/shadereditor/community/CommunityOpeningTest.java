package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import androidx.core.util.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import de.markusfisch.android.shadereditor.project.AppOnDisk;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects.Shown;
import de.markusfisch.android.shadereditor.project.RenderPlan.Source;
import de.markusfisch.android.shadereditor.project.Zips;

/** From an entry of the site to a project that runs. */
public class CommunityOpeningTest {
	private static final URI ROOT = URI.create("https://a.test/");
	private static final String INK = "/a.test/zips/anton-ink-3f090e7a.zip";
	private static final String MAIN = "void main() {}\n";

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private TestServer server;
	private long now = 1_000_000;

	@Before
	public void setUp() throws IOException {
		server = new TestServer();
		server.on(INK, Resources.bytes("ink.zip"), "\"ink\"");
	}

	@After
	public void tearDown() {
		server.close();
	}

	/** A process of the app over the files in a folder, and its one screen. */
	private final class App implements CommunityOpening.Done {
		final File kept;
		final Shelf shelf;
		final AppOnDisk projects;
		final Site site;
		final CommunityOpening opening;
		final List<Shown> opened = new ArrayList<>();
		final List<Site.Failure> failed = new ArrayList<>();
		// What was on its way each time somebody was told.
		final List<String> loading = new ArrayList<>();
		Index.Shader shader;
		// What was said after one opened.
		final List<String> said = new ArrayList<>();

		App(File root) {
			kept = new File(root, "kept");
			shelf = new Shelf(new File(root, "cache"), kept, 20 << 20,
					() -> now += 1000);
			CommunityShaders[] community = {null};
			projects = new AppOnDisk(new File(root, "projects"),
					locator -> community[0].files(locator));
			community[0] = new CommunityShaders(projects.sessions, shelf);
			site = new Site(ROOT, shelf, projects.network, server.opener());
			// As Projects.community does.
			opening = new CommunityOpening((fetched, done) -> {
				Set<String> open = projects.open();
				projects.worker.execute(() -> {
					try {
						Shown shown = community[0].open(fetched, open, true);
						projects.main.execute(() -> done.done(shown, null));
					} catch (Site.Failure e) {
						projects.main.execute(() -> done.done(null, e));
					}
				});
			}, new CommunityOpening.Phone() {
				@Override
				public void versions(Index.Shader shader,
						Consumer<CommunityShaders.Versions> done) {
					projects.worker.execute(() -> {
						CommunityShaders.Versions found =
								community[0].versions(shader);
						projects.main.execute(() -> done.accept(found));
					});
				}

				@Override
				public void reopen(String session, Consumer<Shown> done) {
					projects.worker.execute(() -> {
						Shown shown = community[0].reopen(session);
						projects.main.execute(() -> done.accept(shown));
					});
				}
			}, projects.main, this::changed);
		}

		private void changed() {
			Index.Shader shader = opening.loading();
			loading.add(shader != null ? shader.name() : null);
		}

		@Override
		public void opened(Shown shown, Index.Shader shader,
				CommunityShaders.Versions versions, Site.Failure instead) {
			opened.add(shown);
			this.shader = shader;
			// As the screen: without a connection nothing is said.
			if (instead != null) {
				if (instead.why() != Site.Failure.Why.OFFLINE) {
					failed.add(instead);
				}
			} else if (versions != null && versions.waits()) {
				said.add(shader == null ? "waits" : versions.older());
			}
		}

		@Override
		public void failed(Site.Failure failure) {
			failed.add(failure);
		}

		void tap(Index.Shader shader) {
			opening.open(site, shader, this);
		}

		// Tap shader and wait for its file.
		Shown take(Index.Shader shader) {
			int before = opened.size();
			tap(shader);
			projects.settle();
			assertEquals(List.of(), failed);
			assertEquals(before + 1, opened.size());
			return opened.get(before);
		}

		Shown update(Index.Shader shader) {
			int before = opened.size();
			opening.openEntry(site, shader, this);
			projects.settle();
			assertEquals(before + 1, opened.size());
			return opened.get(before);
		}

		OpenProject show(Index.Shader shader) {
			return projects.open(take(shader).id());
		}

		// Tap shader and wait for why it does not open.
		Site.Failure refuse(Index.Shader shader) {
			int before = failed.size();
			tap(shader);
			projects.settle();
			assertEquals(List.of(), opened);
			assertEquals(before + 1, failed.size());
			return failed.get(before);
		}

		void assertLoading(String... names) {
			assertEquals(Arrays.asList(names), loading);
			loading.clear();
		}

		void assertNothingKept() {
			assertEquals(0, kept.listFiles().length);
			assertEquals(List.of(), projects.sessions.recent());
		}
	}

	private App app() {
		return new App(folder.getRoot());
	}

	private static Index.Shader ink() throws Exception {
		for (Index.Pick pick : Index.home(Resources.text("index.json"), ROOT)
				.picks()) {
			for (Index.Shader shader : pick.shaders()) {
				if (shader.name().equals("Ink")) {
					return shader;
				}
			}
		}
		throw new AssertionError("no Ink in the index");
	}

	// Served by the site, as an entry of its index.
	private Index.Shader served(String id, byte[] zip) throws Exception {
		String name = "zips/" + sha256(zip).substring(0, 8) + ".zip";
		server.on("/a.test/" + name, zip, "\"" + name + "\"");
		return entry(id, name, zip);
	}

	// Its file that runs is the id's path with .frag at the top.
	private static Index.Shader entry(String id, String name, byte[] zip)
			throws Exception {
		return entry(id, name, zip, id.substring(id.indexOf('/') + 1) +
				".frag", List.of());
	}

	private static Index.Shader entry(String id, String name, byte[] zip,
			String runs, List<String> was) throws Exception {
		return new Index.Shader(id, id.substring(id.indexOf('/') + 1), "",
				id.substring(0, id.indexOf('/')), "MIT", null, List.of(), null,
				null, new Index.Zip(ROOT.resolve(name).toString(), zip.length,
				sha256(zip)), 0, 0, null, "", "", "", "", was, runs, List.of());
	}

	private Index.Shader served(String id, byte[] zip, String runs,
			List<String> was) throws Exception {
		String name = "zips/" + sha256(zip).substring(0, 8) + ".zip";
		server.on("/a.test/" + name, zip, "\"" + name + "\"");
		return entry(id, name, zip, runs, was);
	}

	private static String json(Index.Shader shader) {
		return "{\"id\":\"" + shader.id() + "\",\"name\":\"" + shader.name() +
				"\",\"author\":\"" + shader.author() + "\",\"zip\":{\"url\":\"" +
				shader.zip().url().substring(ROOT.toString().length()) +
				"\",\"bytes\":" + shader.zip().bytes() + ",\"sha256\":\"" +
				shader.zip().sha256() + "\"},\"entry\":\"" + shader.entry() +
				"\"}";
	}

	private static String list(int page, int pages, Index.Shader shader) {
		return "{\"page\":" + page + ",\"pages\":" + pages + ",\"shaders\":[" +
				json(shader) + "]}";
	}

	private static byte[] one(String name, String text) {
		return new Zips().add(name, text).end();
	}

	private static String sha256(byte[] bytes) throws Exception {
		StringBuilder hex = new StringBuilder();
		for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
			hex.append(String.format("%02x", b));
		}
		return hex.toString();
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private void offline() {
		server.close();
	}

	private static void copy(File from, File to) {
		try (Stream<Path> paths = Files.walk(from.toPath())) {
			for (Path path : (Iterable<Path>) paths::iterator) {
				Files.copy(path, to.toPath().resolve(
						from.toPath().relativize(path)),
						java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	// The list as it is stored, read by a catalog over what app has.
	private Catalog listed(App app, Index.Shader... shaders) throws Exception {
		List<String> rows = new ArrayList<>();
		for (Index.Shader shader : shaders) {
			rows.add("[\"" + shader.id() + "\",\"" + shader.name() + "\",\"" +
					shader.author() + "\",\"" + shader.zip().url().substring(
					ROOT.toString().length()) + "\"," + shader.zip().bytes() +
					",\"" + shader.zip().sha256() + "\",0,\"" + shader.entry() +
					"\",[" + (shader.was().isEmpty() ? "" : "\"" +
					String.join("\",\"", shader.was()) + "\"") + "]]");
		}
		app.shelf.write(ROOT.resolve("index.json").toString(),
				"{\"version\":1}".getBytes(), null);
		app.shelf.write(ROOT.resolve("all.json").toString(), ("{\"version\":1," +
				"\"fields\":[\"id\",\"name\",\"author\",\"zip\",\"bytes\"," +
				"\"sha256\",\"likes\",\"entry\",\"was\"],\"shaders\":[" +
				String.join(",", rows) + "]}").getBytes(), null);
		BlockingQueue<Runnable> posted = new LinkedBlockingQueue<>();
		Catalog catalog = new Catalog(() -> new Catalog.Opened(new Site(ROOT,
				app.shelf, Runnable::run, server.opener()), app.shelf,
				() -> CommunityShaders.names(app.projects.sessions, app.shelf)),
				() -> true, Runnable::run, posted::add);
		boolean[] read = {false};
		catalog.read(() -> read[0] = true);
		while (!read[0]) {
			Runnable next = posted.poll(30, TimeUnit.SECONDS);
			assertNotNull("nothing more happens", next);
			next.run();
		}
		return catalog;
	}

	@Test
	public void aShaderStaysOnThePhoneWhenItsAuthorUpdatesIt()
			throws Exception {
		App app = app();
		app.take(served("anna/A", one("A.frag", MAIN)));
		Index.Shader now = served("anna/A", one("A.frag", MAIN + "// 2"));
		assertTrue(listed(app, now).isKept(now));
	}

	@Test
	public void textTypedIntoTheOldVersionHasARowThatLeadsToIt()
			throws Exception {
		App app = app();
		OpenProject old = app.show(served("anna/A", one("A.frag", MAIN)));
		app.projects.type(old, "A.frag", "// mine");
		app.show(served("ben/B", one("B.frag", MAIN)));
		assertEquals(old.id(), app.take(served("anna/A",
				one("A.frag", MAIN + "// 2"))).id());
	}

	private Index.Shader version(int number) throws Exception {
		return served("anna/A", one("A.frag", "// " + number + "\n" + MAIN));
	}

	@Test
	public void anUpdateIsSaidWithTheVersionBeforeItOnce() throws Exception {
		App app = app();
		Shown first = app.take(version(1));
		app.take(version(1));
		assertEquals(List.of(), app.said);
		app.take(version(2));
		app.take(version(2));
		assertEquals(List.of(first.id()), app.said);
		// Gone back to, it is offered again with the next tap.
		app.projects.worker.execute(() -> new CommunityShaders(
				app.projects.sessions, app.shelf).reopen(first.id()));
		app.projects.settle();
		app.take(version(2));
		assertEquals(List.of(first.id(), first.id()), app.said);
	}

	@Test
	public void theVersionWithYourTextRunsUntilYouTakeTheUpdate()
			throws Exception {
		App app = app();
		OpenProject first = app.show(version(1));
		app.projects.type(first, "A.frag", "// mine");
		assertEquals(first.id(), app.take(version(2)).id());
		assertEquals(List.of("waits"), app.said);
		Shown second = app.update(version(2));
		assertNotEquals(first.id(), second.id());
		assertEquals(second, app.take(version(2)));
		// Another update: the one taken holds nothing, the text is still
		// the version to go back to.
		Shown third = app.take(version(3));
		assertNotEquals(second.id(), third.id());
		assertEquals(first.id(), new CommunityShaders(app.projects.sessions,
				app.shelf).versions(version(3)).older());
	}

	@Test
	public void aTapOpensTheNewestWhereNothingIsOnesOwn() throws Exception {
		App app = app();
		Shown first = app.take(version(1));
		assertNotEquals(first.id(), app.take(version(2)).id());
		assertEquals(version(2).zip().sha256(), app.shader.zip().sha256());
	}

	@Test
	public void chosenValuesKeepTheirVersionInReach() throws Exception {
		App app = app();
		Shown first = app.take(version(1));
		Files.write(chosen(first).toPath(),
				"A.frag\tA.frag\tX\tFLOAT\t0.75\t0.5\n".getBytes(
						StandardCharsets.UTF_8));
		assertEquals(first, app.take(version(2)));
		assertNull(app.shader);
	}

	@Test
	public void withoutAnAnswerTheVersionOnThePhoneOpens() throws Exception {
		App app = app();
		app.take(version(1));
		Shown second = app.take(version(2));
		Index.Shader third = version(3);
		offline();
		// Two updates on: the one opened last.
		assertEquals(second, app.take(third));
		assertEquals(List.of(second.id()).size(), app.said.size());
		assertTrue(listed(app, third).isKept(third));
		assertFalse(listed(app, third).isHere(third));
	}

	@Test
	public void textStaysInReachThroughTwoUpdatesAndARename()
			throws Exception {
		App app = app();
		OpenProject first = app.show(version(1));
		app.projects.type(first, "A.frag", "// mine");
		app.take(version(2));
		assertEquals(first.id(), app.take(version(3)).id());
		byte[] zip = one("Rain.frag", MAIN);
		Index.Shader renamed = served("bo/Rain", zip, "Rain.frag",
				List.of("anna/A"));
		assertEquals(first.id(), app.take(renamed).id());
		assertTrue(listed(app, renamed).isKept(renamed));
	}

	@Test
	public void theSameZipOfSomebodyElseIsNotOnThePhoneForIt()
			throws Exception {
		App app = app();
		byte[] zip = one("A.frag", MAIN);
		OpenProject anna = app.show(served("anna/A", zip));
		app.projects.type(anna, "A.frag", "// anna's");
		app.take(served("ben/A", zip));
		Index.Shader annas = served("anna/A", one("A.frag", "// 2" + MAIN));
		Index.Shader bens = served("ben/A", one("A.frag", "// 3" + MAIN));
		assertEquals(anna.id(), app.take(annas).id());
		assertNotEquals(anna.id(), app.take(bens).id());
		assertEquals("ben/A", app.shader.id());
	}

	private List<CommunityShaders.Versions> held(App app, Index.Shader shader) {
		return new CommunityShaders(app.projects.sessions, app.shelf)
				.held(List.of(shader));
	}

	private void remove(App app, Index.Shader shader) {
		remove(app, held(app, shader));
	}

	// The message of a Remove that saw this goes.
	private void remove(App app, List<CommunityShaders.Versions> seen) {
		Set<String> open = app.projects.open();
		app.projects.worker.execute(() -> new CommunityShaders(
				app.projects.sessions, app.shelf).remove(seen, open));
		app.projects.settle();
	}

	// Opened again while the message stands, a shader is wanted after all,
	// whether it is still open when the message goes or not.
	@Test
	public void whatIsOpenedWhileTheMessageStandsStays() throws Exception {
		App app = app();
		Shown first = app.take(version(1));
		app.take(version(2));
		CommunityShaders shaders = new CommunityShaders(app.projects.sessions,
				app.shelf);

		List<CommunityShaders.Versions> seen = held(app, version(2));
		shaders.reopen(first.id());
		remove(app, seen);
		assertNotNull(app.projects.sessions.locator(first.id()));

		// As Back does, which asks Community nothing.
		seen = held(app, version(2));
		OpenProject open = app.projects.open(first.id());
		app.projects.type(open, "A.frag", "// an hour of work");
		remove(app, seen);
		assertTrue(app.projects.sessions.holdsText(first.id()));
		assertTrue(app.shelf.hasShader(version(2).zip().sha256()));
	}

	// The phone's clock is set while the message stands, or was wrong when
	// the shader was opened: what counts is that it was opened.
	@Test
	public void removeGoesByNoClock() throws Exception {
		App app = app();
		Shown first = app.take(version(1));
		app.take(version(2));
		CommunityShaders shaders = new CommunityShaders(app.projects.sessions,
				app.shelf);
		List<CommunityShaders.Versions> seen = held(app, version(2));

		// Set back: opened now, with an earlier time than all before.
		now = 0;
		shaders.reopen(first.id());
		remove(app, seen);
		assertNotNull(app.projects.sessions.locator(first.id()));

		// Opened while it was ahead, and not since: it goes.
		now = 1L << 50;
		shaders.reopen(first.id());
		now = 1_000_000;
		remove(app, version(2));
		assertNull(app.projects.sessions.locator(first.id()));
	}

	// Rain became Drizzle and its author made another Rain.
	@Test
	public void removingLeavesTheShaderThatTookOverAnId() throws Exception {
		App app = app();
		Index.Shader rain = served("anna/Rain", one("Rain.frag", MAIN));
		Index.Shader drizzle = served("anna/Drizzle",
				one("Drizzle.frag", "// d\n" + MAIN), "Drizzle.frag",
				List.of("anna/Rain"));
		Catalog catalog = listed(app, drizzle, rain);
		app.take(catalog.latest("anna/Drizzle"));
		OpenProject open = app.show(rain);
		app.projects.type(open, "Rain.frag", "// mine, in the new Rain");
		assertNotEquals(open.id(),
				app.take(catalog.latest("anna/Drizzle")).id());
		open.close();
		app.projects.settle();

		remove(app, catalog.latest("anna/Drizzle"));

		assertTrue(app.projects.sessions.holdsText(open.id()));
	}

	@Test
	public void removingTakesEveryVersionWithWhatWasTyped() throws Exception {
		App app = app();
		OpenProject first = app.show(version(1));
		app.projects.type(first, "A.frag", "// mine");
		first.close();
		app.projects.settle();
		app.update(version(2));
		Index.Shader other = served("ben/B", one("B.frag", MAIN));
		app.take(other);
		assertTrue(held(app, version(2)).get(0).changed());
		assertEquals(version(1).zip().bytes() + version(2).zip().bytes(),
				held(app, version(2)).get(0).bytes());
		remove(app, version(2));
		assertEquals(List.of(), held(app, version(2)));
		assertNull(app.projects.sessions.locator(first.id()));
		assertFalse(listed(app, version(2)).isKept(version(2)));
		assertEquals(1, app.kept.listFiles(file -> file.getName().length() ==
				64).length);
		assertEquals(1, held(app, other).size());
	}

	@Test
	public void aZipAnotherShaderHasStays() throws Exception {
		App app = app();
		byte[] zip = one("A.frag", MAIN);
		app.take(served("anna/A", zip));
		OpenProject ben = app.show(served("ben/A", zip));
		ben.close();
		app.projects.settle();
		remove(app, served("anna/A", zip));
		assertTrue(app.shelf.hasShader(sha256(zip)));
		assertNotNull(app.projects.sessions.locator(ben.id()));
	}

	@Test
	public void oneAboutToBeRemovedIsStillThereInTheNextProcess()
			throws Exception {
		App app = app();
		app.take(version(1));
		Catalog catalog = listed(app, version(1));
		CommunityShaders.Versions there = held(app, version(1)).get(0);
		assertTrue(catalog.isRemovable(there));
		catalog.leave(version(1));
		assertFalse(catalog.isKept(version(1)));
		// Else a second Remove of it would leave nothing to undo.
		assertFalse(catalog.isRemovable(there));
		assertTrue(listed(app, version(1)).isKept(version(1)));
		catalog.stay(version(1));
		assertTrue(catalog.isKept(version(1)));
	}

	// The tap is let go when the shader is removed, also after its ZIP came.
	@Test
	public void removingWhileItLoadsLeavesNothing() throws Exception {
		App app = app();
		Index.Shader shader = version(1);
		app.tap(shader);
		app.projects.request();
		app.opening.cancel();
		app.projects.settle();
		remove(app, shader);
		assertEquals(List.of(), app.opened);
		assertFalse(app.shelf.hasShader(shader.zip().sha256()));
		assertEquals(List.of(), app.projects.sessions.recent());
	}

	@Test
	public void aShaderOfTheSiteRunsWithWhatItReads() throws Exception {
		App app = app();
		Shown shown = app.take(ink());
		assertEquals(path("Ink/main.frag"), shown.path());
		assertFalse(shown.single());

		OpenProject project = app.projects.open(shown.id());
		assertNull(project.storage().reason());
		assertEquals(shown.path(), project.running());
		assertEquals(shown.path(), project.shown());
		Preparation built = app.projects.build(project);
		assertEquals(List.of(), built.diagnostics());
		assertEquals(3, built.plan().passes().size());
		// What it includes, its other passes and its picture, under their
		// paths.
		assertTrue(built.files().keySet().containsAll(Set.of(
				path("lib/noise.glsl"), path("lib/color.glsl"),
				path("Ink/ink.frag"), path("Ink/seed.frag"),
				path("textures/noise.png"))));
		assertTrue(built.plan().passes().stream()
				.flatMap(pass -> pass.inputs().stream())
				.anyMatch(input -> input.source().equals(
						Source.image(path("textures/noise.png")))));
	}

	@Test
	public void itCannotBeChangedAndListsItsFolders() throws Exception {
		App app = app();
		ProjectStore files = app.show(ink()).files();
		assertEquals(ProjectStore.Offers.NONE, files.offers(null));
		assertEquals(ProjectStore.Offers.NONE,
				files.offers(path("Ink/main.frag")));
		assertTrue(files.write(path("Ink/main.frag"), new byte[0], null)
				instanceof ProjectStore.Refused);
		assertEquals(Set.of("Ink/", "lib/", "textures/", "LICENSE"),
				names(files, null));
		assertEquals(Set.of("main.frag", "ink.frag", "seed.frag"),
				names(files, path("Ink")));
		assertNull(files.list(path("nowhere")));
		assertNull(files.list(path("LICENSE")));
	}

	private static Set<String> names(ProjectStore files, ProjectPath folder) {
		Set<String> names = new java.util.HashSet<>();
		for (ProjectStore.Entry entry : ((ProjectStore.Entries)
				files.list(folder)).entries()) {
			assertTrue(names.add(entry.name() + (entry.folder() ? "/" : "")));
		}
		return names;
	}

	@Test
	public void theSecondTimeItOpensFromWhatIsKept() throws Exception {
		Shown first = app().take(ink());
		assertEquals(1, server.opened().size());
		offline();
		App later = app();
		assertEquals(first, later.take(ink()));
		assertEquals(1, server.opened().size());
		assertEquals(List.of(), later.projects.build(
				later.projects.open(first.id())).diagnostics());
	}

	@Test
	public void withoutANetworkOneThatIsNotKeptSaysSo() throws Exception {
		offline();
		App app = app();
		assertEquals(Site.Failure.Why.OFFLINE, app.refuse(ink()).why());
		app.assertNothingKept();
	}

	@Test
	public void itIsNotAPlaceAndARestartComesBackToIt() throws Exception {
		App app = app();
		OpenProject project = app.show(ink());
		app.projects.type(project, "Ink/main.frag", "// mine\n" + MAIN);
		assertEquals(List.of(), List.copyOf(app.projects.places()));
		offline();

		App restarted = app();
		Shown shown = restarted.projects.lastShown();
		assertEquals(new Shown(project.id(), path("Ink/main.frag"), false),
				shown);
		OpenProject again = restarted.projects.open(shown.id());
		assertNull(again.storage().reason());
		assertEquals("// mine\n" + MAIN,
				restarted.projects.text(again, "Ink/main.frag"));
		assertEquals(Set.of(path("Ink/main.frag")), again.unsaved());
		assertEquals(1, server.opened().size());
	}

	@Test
	public void aWrongChecksumIsDamaged() throws Exception {
		byte[] zip = Resources.bytes("ink.zip");
		zip[zip.length / 2] ^= 1;
		server.on(INK, zip, "\"ink\"");
		App app = app();
		assertEquals(Site.Failure.Why.DAMAGED, app.refuse(ink()).why());
		app.assertNothingKept();
		// Tapped again it is the right one.
		server.on(INK, Resources.bytes("ink.zip"), "\"ink\"");
		app.failed.clear();
		app.take(ink());
	}

	@Test
	public void aNameThatLeavesItsFolderRefusesAllOfIt() throws Exception {
		App app = app();
		for (String name : new String[]{"../A.frag", "lib/../../A.frag",
				"/A.frag", "lib/..", "a\\..\\A.frag"}) {
			byte[] zip = new Zips().add("A.frag", MAIN).add(name, MAIN).end();
			assertEquals(name, Site.Failure.Why.UNUSABLE,
					app.refuse(served("anna/A", zip)).why());
			app.assertNothingKept();
		}
		assertFalse(new File(folder.getRoot().getParentFile(), "A.frag")
				.exists());
	}

	@Test
	public void whatIsNoZipOrHasNoFileToRunIsUnusable() throws Exception {
		App app = app();
		assertEquals(Site.Failure.Why.UNUSABLE, app.refuse(served("anna/A",
				"<html>".getBytes(StandardCharsets.UTF_8))).why());
		app.assertNothingKept();
		assertEquals(Site.Failure.Why.UNUSABLE, app.refuse(served("anna/A",
				one("B.frag", MAIN))).why());
		assertEquals(List.of(), app.projects.sessions.recent());
	}

	// Builds before kept a session under the ZIP's checksum and the file
	// that runs: it is taken over, with what was typed in it.
	@Test
	public void aSessionOfAnOlderBuildIsTakenOver() throws Exception {
		byte[] zip = one("A.frag", MAIN);
		App app = app();
		String old = app.projects.sessions.open(new ProjectSessions.Locator(
				ProjectSessions.Kind.COMMUNITY, sha256(zip) + "/A.frag"));
		app.shelf.putShader(sha256(zip), zip);
		assertTrue(app.projects.sessions.remember(old, "A", "anna/A", 1));
		app.projects.type(app.projects.open(old), "A.frag", "// anna's");

		// The same ZIP of somebody else, opened first, takes nothing.
		OpenProject ben = app.show(served("ben/A", zip));
		assertNotEquals(old, ben.id());
		assertEquals(MAIN, app.projects.text(ben, "A.frag"));

		// Its author was renamed since.
		OpenProject anna = app.show(served("bo/A", zip, "A.frag",
				List.of("anna/A")));
		assertEquals(old, anna.id());
		assertEquals("// anna's", app.projects.text(anna, "A.frag"));
		assertEquals("bo/A", app.projects.sessions.recent(old).location());
	}

	// A shader in a folder of its author's README has no folder in its
	// id, and its ZIP may hold another file of that name: the site says
	// which file runs, and nothing is guessed.
	@Test
	public void theFileThatRunsIsTheOneTheSiteNames() throws Exception {
		byte[] zip = new Zips().add("Wallpapers/Tide/main.frag", MAIN)
				.add("lib/x.glsl", "").add("Tide.frag", MAIN)
				.add("LICENSE", "MIT").end();
		App app = app();
		for (String runs : new String[]{"", "Tide/main.frag", "../Tide.frag"}) {
			assertEquals(runs, Site.Failure.Why.UNUSABLE, app.refuse(served(
					"mira/Tide", zip, runs, List.of())).why());
			app.failed.clear();
		}
		assertEquals(path("Wallpapers/Tide/main.frag"), app.take(served(
				"mira/Tide", zip, "Wallpapers/Tide/main.frag", List.of()))
				.path());
	}

	@Test
	public void moreThanAShaderNeedsIsTooLarge() throws Exception {
		ByteArrayOutputStream large = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(large)) {
			zip.putNextEntry(new ZipEntry("A.frag"));
			zip.write(new byte[(16 << 20) + 1]);
		}
		Zips many = new Zips().add("A.frag", MAIN);
		for (int i = 0; i < Zips.mostFiles(); ++i) {
			many.add("lib/" + i + ".glsl", "");
		}
		App app = app();
		for (byte[] zip : new byte[][]{large.toByteArray(), many.end()}) {
			assertEquals(Site.Failure.Why.TOO_LARGE,
					app.refuse(served("anna/A", zip)).why());
			app.assertNothingKept();
		}
	}

	@Test
	public void aShaderTheSiteHasNoMoreIsGone() throws Exception {
		byte[] zip = one("A.frag", MAIN);
		Index.Shader gone = entry("anna/A", "zips/gone.zip", zip);
		App app = app();
		// Neither the author nor the list of moves is there.
		assertEquals(Site.Failure.Why.GONE, app.refuse(gone).why());
		// The author is, with another shader; or the entry is the same still.
		server.on("/a.test/lists/by-anna-1.json",
				list(1, 1, served("anna/B", one("B.frag", MAIN))));
		assertEquals(Site.Failure.Why.GONE, app.refuse(gone).why());
		server.on("/a.test/lists/by-anna-1.json", list(1, 1, gone));
		assertEquals(Site.Failure.Why.GONE, app.refuse(gone).why());
		app.assertNothingKept();
	}

	@Test
	public void whetherItIsGoneIsNotSaidWhenTheSiteCannotTell()
			throws Exception {
		server.on("/a.test/lists/by-anna-1.json",
				e -> TestServer.reply(e, 503, new byte[0]));
		Site.Failure failure = app().refuse(entry("anna/A", "zips/gone.zip",
				one("A.frag", MAIN)));
		assertEquals(Site.Failure.Why.STATUS, failure.why());
		assertEquals(503, failure.status());
	}

	@Test
	public void anOldEntryLeadsToTheShaderUnderItsNewName() throws Exception {
		Index.Shader now = served("bo/lib/Rain", one("lib/Rain.frag", MAIN));
		server.on("/a.test/moved-ids.json",
				"{\"version\":1,\"moved\":{\"anna/A\":\"bo/lib/Rain\"}}");
		server.on("/a.test/lists/by-bo-1.json",
				list(1, 2, entry("bo/Other", "zips/o.zip", new byte[]{1})));
		server.on("/a.test/lists/by-bo-2.json", list(2, 2, now));
		App app = app();
		Shown shown = app.take(entry("anna/A", "zips/gone.zip",
				one("A.frag", "old")));
		assertEquals(path("lib/Rain.frag"), shown.path());
		assertEquals("bo/lib/Rain", app.shader.id());
		assertEquals(List.of("anna/A"), app.shader.was());
	}

	// The list's was is filtered where it is read; an entry asked from the
	// site for a ZIP that is gone brings no id the list left out.
	@Test
	public void anEntryOfTheSiteBringsNoIdUsedAgain() throws Exception {
		Index.Shader now = served("anna/Drizzle",
				one("Drizzle.frag", MAIN), "Drizzle.frag",
				List.of("anna/Rain"));
		server.on("/a.test/lists/by-anna-1.json", list(1, 1, now)
				.replace("\"entry\":", "\"was\":[\"anna/Rain\"],\"entry\":"));
		App app = app();
		app.take(entry("anna/Drizzle", "zips/gone.zip",
				one("Drizzle.frag", "old")));
		assertEquals(List.of(), app.shader.was());
	}

	@Test
	public void fullStorageIsSaidAndNothingIsLeft() throws Exception {
		App app = app();
		assertTrue(app.kept.setWritable(false));
		try {
			assertEquals(Site.Failure.Why.STORAGE, app.refuse(ink()).why());
		} finally {
			assertTrue(app.kept.setWritable(true));
		}
		app.assertNothingKept();
	}

	@Test
	public void theShaderTappedLastWins() throws Exception {
		App app = app();
		Index.Shader other = served("anna/A", one("A.frag", MAIN));
		// Before it is asked for, after it was fetched, and after it was kept.
		app.tap(ink());
		app.tap(other);
		app.projects.settle();
		app.tap(ink());
		app.projects.request();
		app.tap(other);
		app.projects.settle();
		assertEquals(List.of(path("A.frag"), path("A.frag")),
				List.of(app.opened.get(0).path(), app.opened.get(1).path()));
		assertEquals(2, app.opened.size());
		assertEquals(List.of(), app.failed);
	}

	// Whoever says that one is on its way hears of every end: it opened;
	// the site has it no more, answers something else or breaks off; there
	// is no connection; what came is damaged or no shader; the storage is
	// full; another was tapped; or something else, such as a README, was.
	@Test
	public void howeverItEndsItIsNotOnItsWayAnymore() throws Exception {
		byte[] zip = one("A.frag", MAIN);
		Index.Shader broken = entry("anna/A", "zips/broken.zip", zip);
		server.on("/a.test/zips/broken.zip", e -> {
			e.sendResponseHeaders(200, zip.length);
			e.getResponseBody().write(zip, 0, zip.length / 2);
			e.close();
		});
		Index.Shader refused = entry("anna/A", "zips/refused.zip", zip);
		server.on("/a.test/zips/refused.zip",
				e -> TestServer.reply(e, 500, new byte[0]));
		Index.Shader damaged = entry("anna/A", "zips/damaged.zip", zip);
		server.on("/a.test/zips/damaged.zip", new byte[zip.length], "\"d\"");
		App app = app();
		for (Index.Shader shader : List.of(broken, refused, damaged,
				entry("anna/A", "zips/gone.zip", zip),
				served("anna/A", one("B.frag", MAIN)))) {
			app.refuse(shader);
			app.assertLoading("A", null);
		}
		assertTrue(app.kept.setWritable(false));
		try {
			app.refuse(ink());
		} finally {
			assertTrue(app.kept.setWritable(true));
		}
		app.assertLoading("Ink", null);

		app.tap(ink());
		app.tap(refused);
		app.opening.cancel();
		app.opening.cancel();
		app.projects.settle();
		app.assertLoading("Ink", "A", null);

		app.failed.clear();
		app.take(ink());
		app.assertLoading("Ink", null);
		offline();
		app.opened.clear();
		app.refuse(refused);
		app.assertLoading("A", null);
	}

	@Test
	public void aScreenThatIsLeftHearsNothing() throws Exception {
		App app = app();
		app.tap(ink());
		app.opening.cancel();
		app.projects.settle();
		app.assertNothingKept();
		assertEquals(0, server.opened().size());

		app.tap(ink());
		app.projects.request();
		app.opening.cancel();
		app.projects.settle();
		assertEquals(List.of(), app.opened);
		assertEquals(List.of(), app.failed);
		assertNull(app.projects.lastShown());
	}

	@Test
	public void aProcessThatDiesWhileFetchingLeavesNothingBehind()
			throws Exception {
		File dead = folder.newFolder("dead");
		File live = folder.newFolder("live");
		App app = new App(live);
		Shown before = app.take(served("anna/A", one("A.frag", MAIN)));
		app.projects.open(before.id());
		byte[] zip = Resources.bytes("ink.zip");
		server.on(INK, e -> {
			e.sendResponseHeaders(200, zip.length);
			e.getResponseBody().write(zip, 0, zip.length / 2);
			// The phone's files as they are in the middle of it.
			copy(live, dead);
			e.getResponseBody().write(zip, zip.length / 2,
					zip.length - zip.length / 2);
			e.close();
		});
		app.take(ink());
		// Or it died while the file was written.
		Files.write(new File(dead, "kept/write1.tmp").toPath(),
				new byte[]{1, 2});

		App restarted = new App(dead);
		assertEquals(1, restarted.kept.listFiles().length);
		assertEquals(before, restarted.projects.lastShown());
		server.on(INK, zip, "\"ink\"");
		restarted.take(ink());
	}

	private Index.Shader numbered(int i) throws Exception {
		return served("anna/S" + i, one("S" + i + ".frag",
				"// " + i + "\n" + MAIN));
	}

	@Test
	public void theThirtyFirstLetsTheOldestWithoutTextGo() throws Exception {
		App app = app();
		List<Index.Shader> shaders = new ArrayList<>();
		List<String> ids = new ArrayList<>();
		for (int i = 0; i < Shelf.SHADERS + 1; ++i) {
			shaders.add(numbered(i));
		}
		for (int i = 0; i < Shelf.SHADERS; ++i) {
			ids.add(app.take(shaders.get(i)).id());
		}
		// The oldest has unsaved text, the next is the one shown.
		OpenProject oldest = app.projects.open(ids.get(0));
		app.projects.type(oldest, "S0.frag", "// mine");
		oldest.close();
		app.projects.settle();
		app.projects.open(ids.get(1)).close();
		app.projects.settle();
		// Opening them counted; they are the oldest all the same.
		for (int i = 0; i < Shelf.SHADERS; ++i) {
			assertTrue(new File(app.kept, shaders.get(i).zip().sha256())
					.setLastModified(1000L * (i + 1)));
		}
		assertEquals(Set.of(), app.projects.open());

		app.take(shaders.get(Shelf.SHADERS));

		assertEquals(Shelf.SHADERS, app.kept.listFiles().length);
		assertFalse(app.shelf.hasShader(shaders.get(2).zip().sha256()));
		assertNull(app.projects.sessions.locator(ids.get(2)));
		assertNotNull(app.projects.sessions.locator(ids.get(3)));
		offline();
		App restarted = app();
		assertEquals(ids.get(1), restarted.projects.lastShown().id());
		assertNull(restarted.projects.open(ids.get(1)).storage().reason());
		OpenProject again = restarted.show(shaders.get(0));
		assertEquals(ids.get(0), again.id());
		assertEquals("// mine", restarted.projects.text(again, "S0.frag"));
	}

	// A ZIP without the file the site names was kept when it was fetched.
	@Test
	public void oneThatIsRefusedLetsTheOldestGoToo() throws Exception {
		App app = app();
		for (int i = 0; i < Shelf.SHADERS; ++i) {
			app.take(numbered(i));
		}
		app.tap(served("anna/A", one("A.frag", MAIN), "B.frag", List.of()));
		app.projects.settle();
		assertEquals(Site.Failure.Why.UNUSABLE, app.failed.get(0).why());
		assertEquals(Shelf.SHADERS, app.kept.listFiles().length);
	}

	@Test
	public void chosenValuesAreNotLetGo() throws Exception {
		App app = app();
		Shown first = app.take(numbered(0));
		Files.write(chosen(first).toPath(), "x".getBytes(
				StandardCharsets.UTF_8));
		for (int i = 1; i <= Shelf.SHADERS + 1; ++i) {
			app.take(numbered(i));
		}
		assertTrue(app.shelf.hasShader(numbered(0).zip().sha256()));
		assertFalse(app.shelf.hasShader(numbered(1).zip().sha256()));
		assertTrue(chosen(first).exists());
	}

	@Test
	public void undoneTextIsNotKept() throws Exception {
		App app = app();
		OpenProject project = app.show(ink());
		app.projects.type(project, "Ink/main.frag", "// mine");
		assertTrue(app.projects.sessions.holdsText(project.id()));
		app.projects.undo(project, "Ink/main.frag");
		assertEquals(Set.of(), project.unsaved());
		assertFalse(app.projects.sessions.holdsText(project.id()));
	}

	@Test
	public void whenAllHaveTextTheNewOneStaysToo() throws Exception {
		App app = app();
		for (int i = 0; i < Shelf.SHADERS; ++i) {
			OpenProject project = app.show(numbered(i));
			app.projects.type(project, "S" + i + ".frag", "// mine");
			project.close();
			app.projects.settle();
		}
		app.take(numbered(Shelf.SHADERS));
		assertEquals(Shelf.SHADERS + 1, app.kept.listFiles().length);
	}

	@Test
	public void aNewerVersionDoesNotTakeTheTextOfTheOld() throws Exception {
		App app = app();
		Index.Shader old = served("anna/A", one("A.frag", "// old\n" + MAIN));
		OpenProject first = app.show(old);
		app.projects.type(first, "A.frag", "// mine");

		Index.Shader newer = served("anna/A", one("A.frag",
				"// new\n" + MAIN));
		OpenProject second = app.projects.open(app.update(newer).id());
		assertNotEquals(first.id(), second.id());
		assertEquals("// new\n" + MAIN, app.projects.text(second, "A.frag"));
		assertEquals(Set.of(), second.unsaved());
		assertEquals("// mine", app.projects.text(app.show(old), "A.frag"));
	}

	// FILES 5.1e: the last opened of the same id, once, and nothing by
	// another id.
	@Test
	public void aNewerVersionStartsWithWhatWasChosenForTheOld()
			throws Exception {
		App app = app();
		app.take(served("anna/A", one("A.frag", "// 1\n" + MAIN)));
		Shown second = app.take(served("anna/A", one("A.frag",
				"// 2\n" + MAIN)));
		String line = "A.frag\tA.frag\tX\tFLOAT\t0.75\t0.5\n";
		Files.write(chosen(second).toPath(), line.getBytes(
				StandardCharsets.UTF_8));

		Index.Shader newer = served("anna/A", one("A.frag",
				"// 3\n" + MAIN));
		Shown third = app.update(newer);
		assertEquals(line, new String(Files.readAllBytes(chosen(third)
				.toPath()), StandardCharsets.UTF_8));
		assertFalse(chosen(app.take(served("bo/A", one("A.frag",
				"// 4\n" + MAIN)))).exists());

		// So does one the site lists under another author's name now.
		assertEquals(line, new String(Files.readAllBytes(chosen(app.update(
				served("anne/A", one("A.frag", "// 5\n" + MAIN), "A.frag",
						List.of("anna/A")))).toPath()),
				StandardCharsets.UTF_8));

		// Reset there stays, however often it is opened.
		assertTrue(chosen(third).delete());
		assertEquals(third.id(), app.take(newer).id());
		assertFalse(chosen(third).exists());
	}

	// The site found another file for the same id: what was chosen for its
	// own file and for an include goes with it, for another shader stays.
	@Test
	public void aNewerVersionWithAnotherFileKeepsWhatWasChosen()
			throws Exception {
		App app = app();
		Shown first = app.take(served("anna/Ink", one("Ink.frag", MAIN)));
		Files.write(chosen(first).toPath(), ("""
				Ink.frag\tInk.frag\tX\tFLOAT\t0.75\t0.5
				Ink.frag\tlib/a.glsl\tY\tFLOAT\t0.75\t0.5
				B.frag\tlib/a.glsl\tY\tFLOAT\t0.25\t0.5
				""").getBytes(StandardCharsets.UTF_8));
		Shown second = app.update(served("anna/Ink",
				one("Ink/main.frag", MAIN),
				"Ink/main.frag", List.of()));
		assertEquals(Set.of(
				"Ink/main.frag\tInk/main.frag\tX\tFLOAT\t0.75\t0.5",
				"Ink/main.frag\tlib/a.glsl\tY\tFLOAT\t0.75\t0.5",
				"B.frag\tlib/a.glsl\tY\tFLOAT\t0.25\t0.5"),
				Set.copyOf(Files.readAllLines(chosen(second).toPath())));
	}

	private File chosen(Shown shown) {
		return new File(folder.getRoot(), "projects/" + shown.id() +
				"/controls");
	}

	// The site gave its author another name, and its was says so; the
	// ZIP is the same. The same ZIP of somebody else is another shader.
	@Test
	public void aRenamedAuthorKeepsTheText() throws Exception {
		byte[] zip = one("A.frag", MAIN);
		App app = app();
		OpenProject project = app.show(served("anna/A", zip));
		app.projects.type(project, "A.frag", "// mine");
		Shown other = app.take(served("cy/A", zip));
		assertNotEquals(project.id(), other.id());
		assertEquals("anna/A", app.projects.sessions.recent(project.id())
				.location());
		assertEquals(project.id(), app.take(served("bo/A", zip, "A.frag",
				List.of("anna/A"))).id());
		assertEquals("bo/A", app.projects.sessions.recent(project.id())
				.location());
	}

	@Test
	public void aKeptZipTheStorageSpoiledIsFetchedAgain() throws Exception {
		App app = app();
		app.take(ink());
		File kept = new File(app.kept, ink().zip().sha256());
		Files.write(kept.toPath(), new byte[]{1, 2, 3});
		app.take(ink());
		assertArrayEquals(Resources.bytes("ink.zip"),
				Files.readAllBytes(kept.toPath()));
	}

	// Taken off the site, a shader is opened as the phone has it.
	@Test
	public void whatNoListHasOpensAsThePhoneKeepsIt() throws Exception {
		App app = app();
		app.take(version(1));
		Shown second = app.take(version(2));
		CommunityShaders shaders = new CommunityShaders(app.projects.sessions,
				app.shelf);

		assertEquals(Map.of("anna/A", "A"),
				CommunityShaders.names(app.projects.sessions, app.shelf));
		assertEquals(second.id(), shaders.versions(
				Index.Shader.unlisted("anna/A", "A")).older());
		assertNull(shaders.versions(
				Index.Shader.unlisted("anna/B", "B")).older());
	}

	// The site answers, but what it sends for the new version is none.
	@Test
	public void theOldOneOpensWhereTheNewOneIsNoShader() throws Exception {
		App app = app();
		Shown first = app.take(version(1));
		Index.Shader second = served("anna/A", one("A.frag", "// 2\n" + MAIN));
		server.on(second.zip().url().substring("https:/".length()),
				"a login page".getBytes(), "\"x\"");

		app.tap(second);
		app.projects.settle();

		assertEquals(2, app.opened.size());
		assertEquals(first.id(), app.opened.get(1).id());
		assertEquals(1, app.failed.size());
		assertEquals(Site.Failure.Why.DAMAGED, app.failed.get(0).why());
	}

	@Test
	public void theVersionOfferedIsNotLetGoByItsUpdate() throws Exception {
		App app = app();
		app.take(version(1));
		for (int i = 1; i < Shelf.SHADERS; ++i) {
			app.take(served("ben/B" + i, one("B" + i + ".frag",
					"// " + i + "\n" + MAIN)));
		}
		app.take(version(2));

		assertNotNull(new CommunityShaders(app.projects.sessions, app.shelf)
				.reopen(app.said.get(0)));
	}
}
