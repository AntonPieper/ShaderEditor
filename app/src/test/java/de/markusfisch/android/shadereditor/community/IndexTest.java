package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.net.URI;
import java.util.List;
import java.util.Map;

public class IndexTest {
	private static final URI SITE = URI.create(
			"https://antonpieper.github.io/shadereditor-community/");
	private static final String SHA = "a".repeat(64);

	/** An entry with the fields a test changes put in place of the usual. */
	private static String entry(String id, String... fields) {
		StringBuilder sb = new StringBuilder("{\"id\":\"anna/" + id +
				"\",\"name\":\"" + id + "\",\"line\":\"A line\"," +
				"\"author\":\"anna\",\"licence\":\"MIT\"," +
				"\"picture\":\"pictures/a.webp\",\"square\":\"pictures/a-sq.webp\"," +
				"\"zip\":{\"url\":\"zips/a.zip\",\"bytes\":10,\"sha256\":\"" +
				SHA + "\"},\"likes\":2,\"comments\":1,\"groups\":[\"touch\"]");
		for (String field : fields) {
			sb.append(',').append(field);
		}
		return sb.append('}').toString();
	}

	/** The entry with one top-level field replaced (it comes last, and wins). */
	private static Index.Shader only(String... fields) throws Exception {
		List<Index.Shader> shaders = Index.page("{\"shaders\":[" +
				entry("Ink", fields) + "]}", SITE).shaders();
		assertEquals(1, shaders.size());
		return shaders.get(0);
	}

	private static List<Index.Shader> page(String... entries) throws Exception {
		return Index.page("{\"list\":\"new\",\"shaders\":[" +
				String.join(",", entries) + "]}", SITE).shaders();
	}

	@Test
	public void theLiveIndexIsRead() throws Exception {
		Index.Home home = Index.home(Resources.text("index.json"), SITE);
		assertEquals(24, home.shaders());
		assertEquals(1, home.authors());
		assertEquals(50, home.page());
		assertEquals(9, (int) home.groups().get("touch"));
		assertNull(home.moved());
		assertEquals("For the home screen", home.picks().get(0).heading());
		assertEquals(2, home.picks().get(0).shaders().size());
		Index.Shader horizon = home.picks().get(0).shaders().get(0);
		assertEquals("anton/Horizon", horizon.id());
		assertEquals("Horizon", horizon.name());
		assertEquals("Swipe home screen pages; near hills move most",
				horizon.line());
		assertEquals("anton", horizon.author());
		assertEquals("MIT", horizon.licence());
		assertEquals(List.of("clock", "phone", "wallpaper"), horizon.groups());
		assertEquals(SITE + "pictures/anton-horizon-2c044533-sq.webp",
				horizon.square());
		assertEquals(SITE + "licences/f97454014f68.txt",
				horizon.licenceText());
		assertEquals(SITE + "zips/anton-horizon-2c044533.zip",
				horizon.zip().url());
		assertEquals(2854, horizon.zip().bytes());
		assertEquals("2c044533494f00836975cfe570c32ba94ec5aa57f0570ddd00abc82ace45f2b6",
				horizon.zip().sha256());
		assertEquals("https://github.com/AntonPieper/shadereditor-community-talk/issues/14",
				horizon.talk());
		assertEquals("2026-12-20", horizon.changed());
	}

	@Test
	public void theLiveListIsReadWithoutAVersion() throws Exception {
		Index.Page page = Index.page(Resources.text("touch-1.json"), SITE);
		assertEquals("touch", page.list());
		assertEquals(1, page.page());
		assertEquals(1, page.pages());
		assertEquals(9, page.total());
		assertEquals(3, page.shaders().size());
		assertEquals("anton/Electric Fade", page.shaders().get(2).id());
	}

	@Test
	public void theLiveSearchIsReadByItsFields() throws Exception {
		List<Index.Found> found = Index.search(
				Resources.text("search.json"), SITE);
		assertEquals(5, found.size());
		assertEquals(new Index.Found("anton/Back camera", "Back camera",
				"Turn the phone; the view stays upright (camera)", "anton",
				SITE + "pictures/anton-back-camera-74b5adf4-sq.webp"),
				found.get(0));
	}

	@Test
	public void searchFollowsTheOrderOfFieldsNotAFixedPlace() throws Exception {
		List<Index.Found> found = Index.search("{\"version\":1,\"fields\":" +
				"[\"square\",\"extra\",\"name\",\"id\"],\"shaders\":" +
				"[[\"pictures/s.webp\",5,\"Ink\",\"a/Ink\"]," +
				"[\"pictures/t.webp\",5,\"Short\"]," +
				"\"junk\",[\"x\",1,2,3]]}", SITE);
		assertEquals(List.of(new Index.Found("a/Ink", "Ink", "", "",
				SITE + "pictures/s.webp")), found);
		assertThrows(Index.Unreadable.class, () -> Index.search(
				"{\"version\":1,\"fields\":[\"id\"],\"shaders\":[]}", SITE));
	}

	@Test
	public void movedIdsAreRead() throws Exception {
		assertEquals(Map.of(), Index.movedIds(Resources.text("moved-ids.json")));
		assertEquals(Map.of("anna/Rain", "anna/Drizzle"), Index.movedIds(
				"{\"version\":1,\"moved\":{\"anna/Rain\":\"anna/Drizzle\"," +
				"\"a\":5,\"\":\"b\"}}"));
	}

	@Test
	public void otherVersionsAreRefusedAndTheNewerOnesSaySo() {
		for (String text : new String[]{"{\"version\":2,\"shaders\":0}",
				"{\"version\":1.5}", "{\"version\":\"1\"}", "{}",
				"{\"version\":null}", "{\"version\":0}"}) {
			Index.Unreadable e = assertThrows(text, Index.Unreadable.class,
					() -> Index.home(text, SITE));
			assertEquals(text, text.contains("\"version\":2") ||
					text.contains("1.5"), e.needsNewerApp());
		}
		assertThrows(Index.Unreadable.class, () -> Index.page(
				"{\"version\":2,\"shaders\":[]}", SITE));
		assertThrows(Index.Unreadable.class, () -> Index.movedIds(
				"{\"version\":2,\"moved\":{}}"));
	}

	@Test
	public void whatIsNotAnObjectIsRefused() {
		for (String text : new String[]{"", "[", "[]", "\"x\"", "7",
				"{\"version\":1", "<html>"}) {
			Index.Unreadable e = assertThrows(text, Index.Unreadable.class,
					() -> Index.home(text, SITE));
			assertFalse(e.needsNewerApp());
		}
	}

	@Test
	public void unknownFieldsAreIgnoredAndMissingOnesAreNot() throws Exception {
		Index.Shader shader = only("\"new\":{\"deep\":[1,2]}", "\"opens\":\"x\"");
		assertEquals("anna/Ink", shader.id());
		assertEquals(2, shader.likes());
		Index.Shader bare = Index.page("{\"shaders\":[{\"id\":\"a/B\"," +
				"\"name\":\"B\",\"author\":\"a\",\"zip\":{\"url\":\"z.zip\"," +
				"\"bytes\":3,\"sha256\":\"" + SHA + "\"}}]}", SITE)
				.shaders().get(0);
		assertEquals("", bare.line());
		assertNull(bare.picture());
		assertNull(bare.talk());
		assertEquals(0, bare.likes());
		assertEquals(List.of(), bare.groups());
	}

	@Test
	public void aBrokenEntryIsLeftOutAndTheRestKept() throws Exception {
		List<Index.Shader> shaders = page(entry("One"),
				"7", "null", "[]", "{}",
				entry("NoName", "\"name\":\"\""),
				entry("NoZip", "\"zip\":null"),
				entry("ZeroBytes", "\"zip\":{\"url\":\"z.zip\",\"bytes\":0," +
						"\"sha256\":\"" + SHA + "\"}"),
				entry("FractionBytes", "\"zip\":{\"url\":\"z.zip\"," +
						"\"bytes\":1.5,\"sha256\":\"" + SHA + "\"}"),
				entry("ShortSum", "\"zip\":{\"url\":\"z.zip\",\"bytes\":3," +
						"\"sha256\":\"abc\"}"),
				entry("UpperSum", "\"zip\":{\"url\":\"z.zip\",\"bytes\":3," +
						"\"sha256\":\"" + SHA.toUpperCase() + "\"}"),
				entry("NoAuthor", "\"author\":null"),
				entry("Two"));
		assertEquals(List.of("anna/One", "anna/Two"),
				shaders.stream().map(Index.Shader::id).toList());
	}

	@Test
	public void wrongTypesDoNotBreakAnEntry() throws Exception {
		Index.Shader shader = only("\"likes\":\"many\"", "\"comments\":-4",
				"\"groups\":\"touch\"", "\"talk\":5", "\"line\":[1]");
		assertEquals(0, shader.likes());
		assertEquals(0, shader.comments());
		assertEquals(List.of(), shader.groups());
		assertNull(shader.talk());
		assertEquals("", shader.line());
	}

	@Test
	public void controlAndDirectionCharactersAreRemovedFromWhatIsShown()
			throws Exception {
		Index.Shader shader = only("\"name\":\"In\\u202Ek\\u0000\\n\\u2067\"",
				"\"line\":\"Tilt\\u200F the\\u2028 phone\\u0007\\u061C\"",
				"\"author\":\"\\u202Eanna\\u202C\"",
				"\"licence\":\"M\\u0001IT\"");
		assertEquals("Ink", shader.name());
		assertEquals("Tilt the phone", shader.line());
		assertEquals("anna", shader.author());
		assertEquals("MIT", shader.licence());
		assertEquals("Ink", Index.search("{\"version\":1,\"fields\":" +
				"[\"id\",\"name\"],\"shaders\":[[\"a/Ink\",\"\\u202EIn" +
				"\\u202D\\u2066\\u0085k\"]]}", SITE).get(0).name());
		assertEquals("a/B", Index.movedIds("{\"version\":1,\"moved\":" +
				"{\"\\u202Ea/A\":\"a/\\u200EB\"}}").get("a/A"));
	}

	@Test
	public void textIsCutToTheFormatsLengthByCharacters() throws Exception {
		String emoji = "\uD83D\uDE00";
		Index.Shader shader = only("\"name\":\"" + emoji.repeat(60) + "\"",
				"\"line\":\"" + "x".repeat(500) + "\"");
		assertEquals(48, shader.name().codePointCount(0, shader.name().length()));
		assertEquals(140, shader.line().length());
	}

	@Test
	public void anAddressInsideTheSiteStaysInside() throws Exception {
		assertEquals(SITE + "pictures/a%20b.webp",
				only("\"picture\":\"pictures/a%20b.webp\"").picture());
		for (String bad : new String[]{"../x.webp", "pictures/../../x.webp",
				"/x.webp", "//evil.example/x.webp", "https://evil.example/x.webp",
				"https://antonpieper.github.io/shadereditor-community/x.webp",
				"http://antonpieper.github.io/x.webp", "pictures\\..\\x.webp",
				"pictures/%2e%2e/%2e%2e/x.webp", "x.webp?y=1", "x.webp#f",
				"javascript:alert(1)", "file:///etc/passwd", "", " ",
				"pictures/a b.webp"}) {
			assertNull(bad, only("\"picture\":\"" + bad.replace("\\", "\\\\") +
					"\"").picture());
		}
		assertEquals(SITE + "x.webp",
				only("\"picture\":\"pictures/../x.webp\"").picture());
	}

	@Test
	public void aShaderWhoseZipLeadsOutsideIsLeftOut() throws Exception {
		for (String bad : new String[]{"https://evil.example/a.zip",
				"../a.zip", "//evil.example/a.zip", "/a.zip", "http://x/a.zip"}) {
			assertEquals(bad, 0, page(entry("Out", "\"zip\":{\"url\":\"" + bad +
					"\",\"bytes\":3,\"sha256\":\"" + SHA + "\"}")).size());
		}
	}

	@Test
	public void anAddressOutsideTheSiteMustBeHttps() throws Exception {
		assertEquals("https://example.org/t/1",
				only("\"talk\":\"https://example.org/t/1\"").talk());
		for (String bad : new String[]{"http://example.org/t", "ftp://x/y",
				"javascript:alert(1)", "//example.org/t", "example.org/t",
				"https:///t", "https://user:pw@example.org/t", "https://a b/",
				"intent://x#Intent;scheme=https;end"}) {
			assertNull(bad, only("\"talk\":\"" + bad + "\"").talk());
		}
	}

	@Test
	public void movedIsKeptOnlyAsAnHttpsAddress() throws Exception {
		assertEquals("https://other.example/c/", Index.home(
				"{\"version\":1,\"moved\":\"https://other.example/c/\"}",
				SITE).moved());
		for (String bad : new String[]{"\"http://other.example/c/\"",
				"\"/c/\"", "5", "\"\"", "\"file:///x\"", "null", "{}"}) {
			assertNull(bad, Index.home("{\"version\":1,\"moved\":" + bad + "}",
					SITE).moved());
		}
	}

	@Test
	public void theAddressOfASiteIsNormalised() {
		assertEquals(URI.create("https://a.example/c/"),
				Address.root(" https://A.example/c "));
		assertEquals(URI.create("https://a.example/"),
				Address.root("https://a.example"));
		for (String bad : new String[]{"http://a.example/", "a.example", "",
				null, "https://a.example/?x=1", "https://u@a.example/",
				"ftp://a.example/", "https://"}) {
			assertNull(bad, Address.root(bad));
		}
	}

	// As the site's own build made it of the shaders of December 2026.
	@Test
	public void theWholeListIsReadFromOneFile() throws Exception {
		List<Index.Shader> all = Index.all(Resources.text("all.json"), SITE)
				.shaders();
		assertEquals(44, all.size());
		Index.Shader meter = all.get(2);
		assertEquals("AntonPieper/Colour meter", meter.id());
		assertEquals("Colour meter", meter.name());
		assertEquals("Colour meter", meter.folder());
		assertEquals("AntonPieper", meter.author());
		assertEquals("touch-and-tilt", meter.subject());
		assertEquals("2026-12-20", meter.since());
		assertEquals("MIT", meter.licence());
		assertEquals(SITE + "pictures/antonpieper-colour-meter-a33703ba.webp",
				meter.picture());
		assertEquals(SITE + "zips/antonpieper-colour-meter-a33703ba.zip",
				meter.zip().url());
		assertEquals(7927, meter.zip().bytes());
		assertEquals("a33703bacf42d87bbdeae6f08dccde1f52ae1624a1f10048ad9fb09" +
				"d8576d07c", meter.zip().sha256());
	}

	@Test
	public void aRowThatCannotBeUsedIsLeftOut() throws Exception {
		String head = "{\"version\":1,\"fields\":[\"id\",\"name\"," +
				"\"author\",\"zip\",\"bytes\",\"sha256\",\"new\",\"entry\"],";
		List<Index.Shader> all = Index.all(head + "\"shaders\":[[],7," +
				"[\"a/A\",\"A\",\"a\"],[\"a/A\",\"A\",\"a\"," +
				"\"https://elsewhere.test/a.zip\",9,\"" + SHA + "\"]," +
				"[\"a/A\",\"A\",\"a\",\"zips/a.zip\",9,\"" + SHA +
				"\",1,2,3]]}", SITE).shaders();
		assertEquals(1, all.size());
		assertEquals("", all.get(0).subject());
		assertThrows(Index.Unreadable.class, () -> Index.all(
				"{\"version\":1,\"shaders\":[]}", SITE));
		assertThrows(Index.Unreadable.class, () -> Index.all(
				"{\"version\":2,\"fields\":[\"id\"]}", SITE));
	}

	@Test
	public void tenThousandEntriesAreReadInOnePass() throws Exception {
		StringBuilder list = new StringBuilder("{\"shaders\":[");
		StringBuilder search = new StringBuilder(
				"{\"version\":1,\"fields\":[\"id\",\"name\"],\"shaders\":[");
		for (int i = 0; i < 10_000; ++i) {
			list.append(i > 0 ? "," : "").append(entry("S" + i));
			search.append(i > 0 ? "," : "")
					.append("[\"a/S").append(i).append("\",\"S").append(i)
					.append("\"]");
		}
		assertEquals(10_000, Index.page(list.append("]}").toString(), SITE)
				.shaders().size());
		assertEquals(10_000, Index.search(search.append("]}").toString(), SITE)
				.size());
	}

	@Test
	public void tagsAreReadAndAListWithoutThemIsReadAsBefore()
			throws Exception {
		assertEquals(List.of(), only().tags());
		assertEquals(List.of("water", "3D"),
				only("\"tags\":[\"water\",\"3D\",\"water\"]").tags());
		assertEquals(List.of(), only("\"tags\":\"water\"").tags());
		assertEquals(List.of("ok"), only("\"tags\":[7,null,{},\"\",\"#\"," +
				"\"\\ud800\",\"\\u0001ok\"]").tags());
		String head = "{\"version\":1,\"fields\":[\"id\",\"name\"," +
				"\"author\",\"zip\",\"bytes\",\"sha256\",\"tags\"]," +
				"\"shaders\":[[\"a/A\",\"A\",\"a\",\"zips/a.zip\",9,\"" + SHA;
		assertEquals(List.of("sea"), Index.all(head +
				"\",[\"sea\"]]]}", SITE).shaders().get(0).tags());
		StringBuilder million = new StringBuilder(head).append("\",[");
		for (int i = 0; i < 1_000_000; ++i) {
			million.append(i > 0 ? "," : "").append("\"w").append(i)
					.append('"');
		}
		List<String> tags = Index.all(million.append("]]]}").toString(), SITE)
				.shaders().get(0).tags();
		assertEquals(32, tags.size());
		assertEquals(40, only("\"tags\":[\"" + "x".repeat(10_000) + "\"]")
				.tags().get(0).length());
	}

	@Test
	public void aHostileFileCostsWhatItsSizeCosts() throws Exception {
		// Deeper than the reader goes, and strings that are all control.
		assertThrows(Index.Unreadable.class, () -> Index.home(
				"{\"version\":1,\"picks\":" + "[".repeat(100) + "]".repeat(100) +
						"}", SITE));
		String noise = "\\u0001".repeat(100_000);
		assertEquals("", only("\"line\":\"" + noise + "\"").line());
		assertTrue(Index.home("{\"version\":1,\"groups\":{\"" + noise +
				"\":3,\"touch\":4}}", SITE).groups().containsKey("touch"));
	}
}
