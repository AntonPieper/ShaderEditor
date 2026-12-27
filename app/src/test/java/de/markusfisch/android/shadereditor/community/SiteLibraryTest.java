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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import de.markusfisch.android.shadereditor.project.Json;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// What a library of the site asks the site for, and what it brings.
public class SiteLibraryTest {
	private static final String CLOUDS = "#include <noise/noise.glsl>\n" +
			"float clouds(vec2 p) { return noise(p); }\n";
	private static final String NOISE =
			"float noise(vec2 p) { return fract(p.x * p.y); }\n";

	private record Answer(PublishedLibrary library, Site.Failure failure) {
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final AtomicLong clock = new AtomicLong(1_000_000);
	private TestServer server;
	private ExecutorService pool;
	private Site site;

	@Before
	public void setUp() throws IOException {
		server = new TestServer();
		pool = Executors.newCachedThreadPool();
		site = new Site(URI.create("https://a.test/"), new Shelf(
				new File(folder.getRoot(), "cache"),
				new File(folder.getRoot(), "kept"), 20 << 20, clock::get),
				pool, server.opener());
	}

	@After
	public void tearDown() {
		pool.shutdownNow();
		server.close();
	}

	private SiteLibrary publish(SiteLibrary library) {
		for (Map.Entry<String, byte[]> file : library.files.entrySet()) {
			server.on("/a.test/" + file.getKey(), e ->
					TestServer.reply(e, 200, file.getValue()));
		}
		return library;
	}

	private SiteLibrary clouds(int version, String code) throws IOException {
		return publish(new SiteLibrary("mira/clouds", version,
				Map.of("noise", "tim/noise@1"), "clouds.glsl", code,
				"LICENSE", "MIT\n", "main.frag", "void main() {}\n"));
	}

	private SiteLibrary noise(int version) throws IOException {
		return publish(new SiteLibrary("tim/noise", version, Map.of(),
				"noise.glsl", NOISE, "LICENSE", "MIT, tim\n"));
	}

	private Answer ask(String id, int above) throws InterruptedException {
		LinkedBlockingQueue<Answer> answers = new LinkedBlockingQueue<>();
		site.library(id, above, (library, failure) ->
				answers.add(new Answer(library, failure)));
		Answer answer = answers.poll(30, TimeUnit.SECONDS);
		assertNotNull("no answer", answer);
		return answer;
	}

	private Site.Failure fails(String id) throws InterruptedException {
		Answer answer = ask(id, 0);
		assertNull(answer.library());
		return answer.failure();
	}

	private List<String> asked() {
		List<String> paths = new ArrayList<>();
		for (TestServer.Seen seen : server.seen()) {
			paths.add(seen.path().substring("/a.test/".length()));
		}
		return paths;
	}

	@Test
	public void itAsksForItsOwnFilesAndNoList() throws Exception {
		SiteLibrary clouds = clouds(3, CLOUDS);
		SiteLibrary noise = noise(4);
		Answer answer = ask("mira/clouds", 0);
		assertNull(answer.failure());
		assertEquals(3, answer.library().library().version());
		assertEquals("MIT", answer.library().library().licence());
		assertEquals(List.of(clouds.file, clouds.zip, noise.file, noise.zip),
				asked());
		// A turn asks again: what is new enough comes from the phone.
		ask("mira/clouds", 0);
		assertEquals(4, asked().size());
	}

	@Test
	public void itIsAddedAsOneOfOnesOwnIsWithWhatItNeeds() throws Exception {
		clouds(3, CLOUDS);
		noise(4);
		LibraryAdding.Source source = ask("mira/clouds", 0).library().source();
		File root = folder.newFolder();
		File shader = new File(root, "Sun/main.frag");
		assertTrue(shader.getParentFile().mkdirs());
		Files.write(shader.toPath(), "void main() {}\n".getBytes(
				StandardCharsets.UTF_8));
		LibraryAdding.add(new DirectoryProjectFiles(root),
				ProjectPath.of("Sun/main.frag"), path -> null, source,
				List.of("clouds.glsl"));
		File lib = new File(root, "Sun/lib");
		assertEquals(CLOUDS, read(lib, "clouds/clouds.glsl"));
		assertEquals("MIT\n", read(lib, "clouds/LICENSE"));
		assertEquals(NOISE, read(lib, "noise/noise.glsl"));
		assertEquals("MIT, tim\n", read(lib, "noise/LICENSE"));
		assertTrue(!new File(lib, "clouds/main.frag").exists());
		String manifest = read(root, "Sun/shader-project.json");
		assertTrue(manifest, manifest.contains("\"mira/clouds@3\""));
		// The version that came, not the one the library was made with.
		assertTrue(manifest, manifest.contains("\"tim/noise@4\""));
	}

	private static String read(File folder, String file) throws IOException {
		return new String(Files.readAllBytes(new File(folder, file).toPath()),
				StandardCharsets.UTF_8);
	}

	@Test
	public void withNothingNewerOnlyItsSmallFileIsAskedFor()
			throws Exception {
		SiteLibrary clouds = clouds(3, CLOUDS);
		noise(1);
		for (int version : new int[]{3, 7}) {
			Answer answer = ask("mira/clouds", version);
			assertNull(answer.failure());
			assertNull(answer.library().source());
		}
		assertEquals(List.of(clouds.file), asked());
		assertNotNull(ask("mira/clouds", 2).library().source());
	}

	@Test
	public void ofADamagedOneNothingComes() throws Exception {
		clouds(3, CLOUDS);
		SiteLibrary noise = noise(1);
		byte[] bytes = noise.files.get(noise.zip).clone();
		bytes[bytes.length / 2] ^= 1;
		server.on("/a.test/" + noise.zip, e ->
				TestServer.reply(e, 200, bytes));
		assertEquals(Site.Failure.Why.DAMAGED, fails("mira/clouds").why());
		// It is not kept: the right one is taken once it is there.
		noise(1);
		assertNull(ask("mira/clouds", 0).failure());
	}

	private Answer update(int base, int to) throws InterruptedException {
		LinkedBlockingQueue<Answer> answers = new LinkedBlockingQueue<>();
		site.library("tim/noise", 0, base, to, (library, failure) ->
				answers.add(new Answer(library, failure)));
		Answer answer = answers.poll(30, TimeUnit.SECONDS);
		assertNotNull("no answer", answer);
		return answer;
	}

	private static String read(LibraryAdding.Source source, String file) {
		return new String(((ProjectFiles.Content) source.files().read(
				ProjectPath.of("noise/" + file))).bytes(),
				StandardCharsets.UTF_8);
	}

	private SiteLibrary old(String folderName, int version, String text)
			throws IOException {
		return new SiteLibrary(folderName, "tim/noise", version, Map.of(),
				"noise.glsl", text);
	}

	private SiteLibrary kept(SiteLibrary... older) throws IOException {
		return publish(new SiteLibrary("tim/noise", 3, Map.of(),
				"noise.glsl", "3").keeping(older));
	}

	@Test
	public void anUpdateBringsTheVersionTheCopyIsOf() throws Exception {
		// Before it was renamed, the library had another folder.
		SiteLibrary one = old("hiss", 1, "1");
		SiteLibrary two = old("noise", 2, "2");
		SiteLibrary now = publish(new SiteLibrary("tim/noise", 3, Map.of(),
				"noise.glsl", "3").keeping(one, two).renamedFrom("tim/hiss"));
		Answer answer = update(1, 0);
		assertEquals("1", read(answer.library().base(), "noise.glsl"));
		assertEquals("tim/noise@1", answer.library().base().value());
		assertEquals("3", read(answer.library().source(), "noise.glsl"));
		assertEquals(List.of(now.file, now.zip, one.zip), asked());
		// The same version again is its own base: nothing more is loaded.
		assertEquals("3", read(update(3, 0).library().base(), "noise.glsl"));
		assertEquals(3, asked().size());
		// Where the update that was cut off was going.
		answer = update(1, 2);
		assertEquals("tim/noise@2", answer.library().source().value());
		assertEquals("2", read(answer.library().source(), "noise.glsl"));
		// One of the old folder is a base only.
		assertEquals("tim/noise@3", update(2, 1).library().source().value());
	}

	@Test
	public void aVersionTheSiteHasNoMoreIsNoBase() throws Exception {
		kept(old("noise", 2, "2"));
		assertNull(update(1, 0).library().base());
		assertNotNull(update(1, 1).library().source());
		SiteLibrary gone = old("noise", 1, "1");
		kept(gone);
		server.on("/a.test/" + gone.zip, e ->
				TestServer.reply(e, 404, new byte[0]));
		assertNull(update(1, 0).library().base());
	}

	private SiteLibrary needing(int version, String id) throws IOException {
		Map<String, String> needs = Map.of("clouds", id + "@1");
		return new SiteLibrary("tim/noise", version, needs,
				"noise.glsl", "#include <clouds/clouds.glsl>\n",
				"shader-project.json", "{\"libraries\": {\"clouds\": \"" +
				id + "@1\"}}");
	}

	// The site's file says what the newest needs, the ZIP what this one does.
	@Test
	public void anUpdateThatGoesOnBringsWhatThatVersionNeeds()
			throws Exception {
		publish(new SiteLibrary("mira/clouds", 1, Map.of(), "clouds.glsl",
				"mira"));
		publish(new SiteLibrary("zoe/clouds", 1, Map.of(), "clouds.glsl",
				"zoe"));
		publish(needing(3, "zoe/clouds").keeping(old("noise", 1, "1"),
				needing(2, "mira/clouds")));
		LibraryAdding.Source source = update(1, 2).library().source();
		assertEquals("tim/noise@2", source.value());
		assertEquals("mira", read(source, "lib/clouds/clouds.glsl"));
		kept(old("noise", 1, "1"), needing(2, "mira/clouds"));
		clock.addAndGet(Shelf.FRESH_MS);
		source = update(1, 2).library().source();
		assertEquals("mira", read(source, "lib/clouds/clouds.glsl"));
	}

	@Test
	public void oneThatNeedsWhatIsGoneIsPassedOver() throws Exception {
		kept(old("noise", 1, "1"), needing(2, "mira/clouds"));
		Answer answer = update(1, 2);
		assertEquals("tim/noise@3", answer.library().source().value());
		assertEquals("tim/noise@1", answer.library().base().value());
	}

	@Test
	public void oneThatNeedsTooMuchByNowIsPassedOver() throws Exception {
		Map<String, String> needs = new TreeMap<>();
		for (int i = 0; i < 50; ++i) {
			needs.put("n" + i, "mira/n" + i + "@1");
		}
		publish(new SiteLibrary("mira/clouds", 2, needs, "clouds.glsl", "2"));
		kept(old("noise", 1, "1"), needing(2, "mira/clouds"));
		assertEquals("tim/noise@3", update(1, 2).library().source().value());
	}

	@Test
	public void anotherLibraryIsNeitherTheOneNorItsBase() throws Exception {
		kept(new SiteLibrary("eve/light", 1, Map.of(), "noise.glsl", "1"));
		assertNull(update(1, 0).library().base());
		SiteLibrary other = publish(new SiteLibrary("zoe/noise", 3, Map.of(),
				"noise.glsl", "3"));
		server.on("/a.test/library/tim/noise.json", e ->
				TestServer.reply(e, 200, other.files.get(other.file)));
		clock.addAndGet(Shelf.FRESH_MS);
		assertEquals(Site.Failure.Why.UNREADABLE,
				update(1, 0).failure().why());
	}

	@Test
	public void aBaseThatNoAppCanReadIsNone() throws Exception {
		kept(new SiteLibrary("noise", "tim/noise", 1, Map.of(),
				"noise.glsl", "1", "../other.glsl", "1"));
		Answer answer = update(1, 0);
		assertNull(answer.failure());
		assertNull(answer.library().base());
		assertNotNull(answer.library().source());
	}

	@Test
	public void ofADamagedOrCutOffBaseNothingComes() throws Exception {
		SiteLibrary one = old("noise", 1, "1");
		kept(one);
		byte[] bytes = one.files.get(one.zip).clone();
		bytes[bytes.length / 2] ^= 1;
		server.on("/a.test/" + one.zip, e ->
				TestServer.reply(e, 200, bytes));
		assertEquals(Site.Failure.Why.DAMAGED,
				update(1, 0).failure().why());
		server.on("/a.test/" + one.zip, e -> e.close());
		assertNull(update(1, 0).library());
	}

	@Test
	public void aZipOfAnotherFolderIsRefused() throws Exception {
		publish(new SiteLibrary("other", "mira/clouds", 1, Map.of(),
				"clouds.glsl", NOISE));
		assertEquals(Site.Failure.Why.UNUSABLE, fails("mira/clouds").why());
	}

	@Test
	public void takenDownAndRenamedAreToldApart() throws Exception {
		assertEquals(Site.Failure.Why.GONE, fails("mira/clouds").why());
		publish(new SiteLibrary("mira/sky", 5, Map.of(), "sky.glsl", NOISE));
		publish(new SiteLibrary("mia/clouds", 5, Map.of(), "clouds.glsl",
				NOISE));
		moved("mira/clouds", "mira/sky");
		// Under another name it does not take the place of the copy.
		Answer answer = ask("mira/clouds", 3);
		assertEquals("sky", answer.library().library().name());
		assertNull(answer.library().source());
		moved("mira/clouds", "mia/clouds");
		assertEquals("mia/clouds@5", ask("mira/clouds", 3).library().source()
				.value());
	}

	private void moved(String from, String to) {
		server.on("/a.test/moved-ids.json", "{\"version\":1,\"moved\":{\"" +
				from + "\":\"" + to + "\"}}");
	}

	@Test
	public void oneThatNeedsANewerAppSaysSo() throws Exception {
		server.on("/a.test/library/mira/clouds.json", "{\"version\":2}");
		assertTrue(fails("mira/clouds").needsNewerApp());
	}

	@Test
	public void withoutAConnectionWhatIsStoredIsNoAnswer() throws Exception {
		clouds(3, CLOUDS);
		noise(1);
		assertNull(ask("mira/clouds", 0).failure());
		clock.addAndGet(Shelf.FRESH_MS);
		server.on("/a.test/library/mira/clouds.json", e -> {
			throw new IOException("hung up");
		});
		assertEquals(Site.Failure.Why.OFFLINE, fails("mira/clouds").why());
	}

	// The site has only the newest ZIP: the stored file names one that went.
	@Test
	public void aVersionThatCameMeanwhileIsTaken() throws Exception {
		SiteLibrary old = clouds(3, CLOUDS);
		noise(1);
		ask("mira/clouds", 3);
		server.on("/a.test/" + old.zip, e ->
				TestServer.reply(e, 404, new byte[0]));
		clouds(4, CLOUDS + "// more\n");
		assertEquals("mira/clouds@4", ask("mira/clouds", 0).library().source()
				.value());
	}

	@Test
	public void twoThatNeedOneAnotherComeOnce() throws Exception {
		clouds(3, CLOUDS);
		SiteLibrary noise = publish(new SiteLibrary("tim/noise", 1,
				Map.of("clouds", "mira/clouds@1"), "noise.glsl", NOISE));
		assertNull(ask("mira/clouds", 0).failure());
		assertEquals(4, asked().size());
		assertTrue(asked().contains(noise.zip));
	}

	@Test
	public void twoOfOneNameAreRefusedAndBothAreNamed() throws Exception {
		publish(new SiteLibrary("mira/clouds", 1, Map.of(
				"noise", "tim/noise@1", "fog", "mira/fog@1"),
				"clouds.glsl", CLOUDS));
		publish(new SiteLibrary("mira/fog", 1, Map.of("Noise", "ada/noise@1"),
				"fog.glsl", NOISE));
		publish(new SiteLibrary("ada/noise", 1, Map.of(), "noise.glsl",
				NOISE));
		noise(1);
		Site.Failure failure = fails("mira/clouds");
		assertEquals(Site.Failure.Why.UNUSABLE, failure.why());
		assertTrue(failure.getMessage(), failure.getMessage()
				.contains("tim/noise") && failure.getMessage()
				.contains("ada/noise"));
	}

	@Test
	public void moreThanFiftyAreRefused() throws Exception {
		for (int i = 0; i < 60; ++i) {
			publish(new SiteLibrary("mira/n" + i, 1, i == 59 ? Map.of()
					: Map.of("n" + (i + 1), "mira/n" + (i + 1) + "@1"),
					"n.glsl", NOISE));
		}
		assertEquals(Site.Failure.Why.TOO_LARGE, fails("mira/n0").why());
		assertEquals("a file and a ZIP of each", 100, asked().size());
		assertNull(ask("mira/n10", 0).failure());
	}

	@Test
	public void ofOneThatNamesTooManyNothingElseIsAskedFor()
			throws Exception {
		Map<String, String> needs = new HashMap<>();
		for (int i = 0; i < 1000; ++i) {
			needs.put("n" + i, "mira/n" + i + "@1");
		}
		SiteLibrary all = publish(new SiteLibrary("mira/all", 1, needs,
				"all.glsl", NOISE));
		assertEquals(Site.Failure.Why.TOO_LARGE, fails("mira/all").why());
		assertEquals(List.of(all.file), asked());
	}

	// A few KB as ZIPs: what they unpack to counts, all together.
	@Test
	public void theSizeOfAllTogetherIsLimited() throws Exception {
		String big = "//" + " ".repeat((4 << 20) - 100) + "\n";
		SiteLibrary[] all = new SiteLibrary[6];
		for (int i = 0; i < 6; ++i) {
			all[i] = publish(new SiteLibrary("mira/n" + i, 1, i == 5 ? Map.of()
					: Map.of("n" + (i + 1), "mira/n" + (i + 1) + "@1"),
					"n.glsl", big));
		}
		assertNull(ask("mira/n2", 0).failure());
		assertEquals(Site.Failure.Why.TOO_LARGE, fails("mira/n0").why());
		assertTrue(asked().contains(all[4].zip));
	}

	// The site's check reads the same cases and has to say the same: what it
	// lists can be added.
	@Test
	public void theSitesCheckAndTheAppRefuseTheSame() throws Exception {
		Map<?, ?> cases = (Map<?, ?>) Json.parse(
				Resources.text("library-cases.json"));
		Map<String, List<String>> folders = new TreeMap<>();
		Map<String, Map<String, String>> needs = new HashMap<>();
		for (Map.Entry<?, ?> file :
				((Map<?, ?>) cases.get("files")).entrySet()) {
			String[] path = ((String) file.getKey()).split("/", 2);
			// The site leaves the lib/ of a library out of its ZIP.
			if (path.length < 2 || path[1].startsWith("lib/")) {
				continue;
			}
			folders.computeIfAbsent(path[0], name -> new ArrayList<>())
					.addAll(List.of(path[1], (String) file.getValue()));
			if (path[1].equals("shader-project.json")) {
				Map<String, String> named = new HashMap<>();
				((Map<?, ?>) ((Map<?, ?>) Json.parse((String) file.getValue()))
						.get("libraries")).forEach((key, value) ->
						named.put((String) key, (String) value));
				needs.put(path[0], named);
			}
		}
		for (Map.Entry<String, List<String>> one : folders.entrySet()) {
			publish(new SiteLibrary("anna/" + one.getKey(), 1,
					needs.getOrDefault(one.getKey(), Map.of()),
					one.getValue().toArray(new String[0])));
		}
		List<String> refused = new ArrayList<>();
		for (String name : folders.keySet()) {
			if (!isAdded("anna/" + name)) {
				refused.add(name);
			}
		}
		assertEquals(cases.get("refused"), refused);
	}

	private boolean isAdded(String id) throws Exception {
		Answer answer = ask(id, 0);
		if (answer.failure() != null) {
			return false;
		}
		File root = folder.newFolder();
		Files.write(new File(root, "main.frag").toPath(), new byte[0]);
		try {
			// The app shows what comes along, and then adds it.
			DirectoryProjectFiles files = new DirectoryProjectFiles(root);
			ProjectPath main = ProjectPath.of("main.frag");
			LibraryAdding.look(files, main, path -> null,
					answer.library().source());
			return LibraryAdding.add(files, main, path -> null,
					answer.library().source(), List.of()).copied();
		} catch (LibraryAdding.Refused e) {
			return false;
		}
	}

	@Test
	public void oneThatNeedsWhatIsGoneIsRefused() throws Exception {
		clouds(3, CLOUDS);
		Site.Failure failure = fails("mira/clouds");
		assertEquals(Site.Failure.Why.UNUSABLE, failure.why());
		assertTrue(failure.getMessage().contains("tim/noise"));
	}

	@Test
	public void namesThatAreNoFoldersAreNotRead() throws Exception {
		String zip = "\"zip\":{\"url\":\"z.zip\",\"bytes\":1,\"sha256\":\"" +
				"0".repeat(64) + "\"}";
		for (String library : new String[]{
				"\"id\":\"mira/..\",\"version\":1," + zip,
				"\"id\":\"mira/a b\",\"version\":1," + zip,
				"\"id\":\"mira/a/b\",\"version\":1," + zip,
				"\"id\":\"mira/clouds\",\"version\":0," + zip,
				"\"id\":\"mira/clouds\",\"version\":1",
				"\"id\":\"mira/clouds\",\"version\":1," + zip +
						",\"libraries\":{\"noise\":\"../noise\"}",
				"\"id\":\"mira/clouds\",\"version\":1," + zip +
						",\"libraries\":{\"../a\":\"tim/noise@1\"}"}) {
			server.on("/a.test/library/mira/clouds.json",
					"{\"version\":1,\"library\":{" + library + "}}");
			assertEquals(library, Site.Failure.Why.UNREADABLE,
					fails("mira/clouds").why());
			clock.addAndGet(Shelf.FRESH_MS);
		}
	}
}
