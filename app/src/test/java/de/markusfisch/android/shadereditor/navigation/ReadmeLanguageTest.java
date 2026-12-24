package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// A README.ru.md beside a README.md: which one a reader gets, and what of
// the other still counts.
public class ReadmeLanguageTest {
	private static final Set<String> NAMES = Set.of("Ink", "Sand", "Rain");

	private static List<String> read(String reader, String... files) {
		return Readme.of(List.of(files), Locale.forLanguageTag(reader));
	}

	private static Readme.Page page(String reader, Map<String, String> texts) {
		return Readme.page(Readme.of(texts.keySet(),
				Locale.forLanguageTag(reader)), NAMES, name -> {
					String text = texts.get(name);
					return text == null
							? null
							: text.getBytes(StandardCharsets.UTF_8);
				});
	}

	@Test
	public void theReadersLanguageComesBeforeThePlainOne() {
		assertEquals(List.of("README.ru.md", "README.md"),
				read("ru-RU", "README.md", "README.de.md", "README.ru.md"));
		assertEquals(List.of("readme.RU.MD", "Readme.md"),
				read("ru", "Readme.md", "readme.RU.MD"));
	}

	@Test
	public void aLanguageWithoutAFileReadsThePlainOne() {
		assertEquals(List.of("README.md"),
				read("fr-FR", "README.md", "README.ru.md"));
		assertEquals(List.of("README.md"),
				read("en-US", "README.md", "README.ru.md"));
		assertEquals(List.of(), read("de", "main.frag"));
	}

	// Without a README.md nobody is given a language that is not theirs.
	@Test
	public void aTranslationAloneIsReadByItsOwnReaders() {
		assertEquals(List.of("README.ru.md"), read("ru", "README.ru.md"));
		assertEquals(List.of(), read("de", "README.ru.md"));
	}

	@Test
	public void theRegionCountsAndThenTheLanguage() {
		String[] files = {"README.md", "README.pt.md", "README.pt-BR.md",
				"README.pt-PT.md"};
		assertEquals("README.pt-BR.md", read("pt-BR", files).get(0));
		assertEquals("README.pt-PT.md", read("pt-PT", files).get(0));
		assertEquals("README.pt.md", read("pt-AO", files).get(0));
		assertEquals("README.de-DE.md",
				read("de-AT", "README.md", "README.de-DE.md").get(0));
	}

	@Test
	public void norwegianIsFoundByEitherCode() {
		for (String[] ask : new String[][]{{"nb-NO", "README.no.md"},
				{"no-NO", "README.nb.md"}}) {
			assertEquals(ask[1], read(ask[0], "README.md", ask[1]).get(0));
		}
	}

	@Test
	public void ofTwoThatFitAlikeItIsAlwaysTheSame() {
		assertEquals("README.de-AT.md", read("de-CH", "README.de-DE.md",
				"README.de-AT.md").get(0));
		assertEquals("README.de-AT.md", read("de-CH", "README.de-AT.md",
				"README.de-DE.md").get(0));
	}

	// As Android has it: a script that somebody does not read is none of
	// theirs, whatever the region.
	@Test
	public void traditionalAndSimplifiedChineseAreTwo() {
		String[] files = {"README.md", "README.zh.md", "README.zh-TW.md"};
		for (String reader : new String[]{"zh-CN", "zh", "zh-SG",
				"zh-Hans-CN", "zh-Hans-HK"}) {
			assertEquals(reader, "README.zh.md", read(reader, files).get(0));
		}
		for (String reader : new String[]{"zh-TW", "zh-HK", "zh-Hant",
				"zh-Hant-TW", "zh-MO"}) {
			assertEquals(reader, "README.zh-TW.md",
					read(reader, files).get(0));
		}
		assertEquals("README.md",
				read("zh-TW", "README.md", "README.zh-CN.md").get(0));
		assertEquals("README.md",
				read("zh-CN", "README.md", "README.zh_Hant.md").get(0));
		assertEquals("README.zh_TW.md",
				read("zh-Hant-TW", "README.md", "README.zh_TW.md").get(0));
	}

	// Java has two codes for some.
	@Test
	public void hebrewAndIndonesianAreFoundByEitherCode() {
		assertEquals("README.he.md",
				read("he-IL", "README.md", "README.he.md").get(0));
		assertEquals("README.id.md",
				read("in", "README.md", "README.id.md").get(0));
	}

	@Test
	public void whatIsNoLanguageIsNoReadme() {
		assertTrue(Readme.is("README.md"));
		assertTrue(Readme.is("readme.zh-TW.md"));
		assertTrue(Readme.is("README.ar.md"));
		for (String name : new String[]{"README.old.md", "README.qx.md",
				"README.ru.txt", "README.ru", "README..md", "NOTES.ru.md",
				"README.ru.draft.md", "README.ru-.md", null}) {
			assertFalse(name, Readme.is(name));
		}
	}

	@Test
	public void theTranslationNamesFoldersAndSaysTheirLines() {
		Readme.Page page = page("ru", Map.of(
				"README.md", """
						# Mine

						All of them.

						## Water
						- [Ink](Ink/) Ink drifts
						- [Rain](Rain/) Rain falls
						## Earth
						- [Sand](Sand/) Sand runs
						""",
				"README.ru.md", """
						# Моё

						Все они.

						## Вода
						- [Чернила](Ink/) Чернила плывут
						- [Дождь](Rain/) Идёт дождь
						## Земля
						- [Песок](Sand/) Песок течёт
						"""));
		assertEquals("README.ru.md", page.name());
		assertEquals("Все они.", page.intro());
		assertEquals(List.of(
				new Readme.Section("Вода", List.of(
						new Readme.Linked("Ink", "Чернила плывут"),
						new Readme.Linked("Rain", "Идёт дождь"))),
				new Readme.Section("Земля", List.of(
						new Readme.Linked("Sand", "Песок течёт")))),
				page.sections());
	}

	// A folder's name is plain text, however the link is written.
	@Test
	public void aFolderIsCalledByTheTextOfItsLink() {
		assertEquals(Map.of("Ink", "Tinte und _x", "Sand", "Sand"),
				Readme.called("""
						- [**Tinte** und `_x`](Ink/) treibt
						- [ _Sand_ ](Sand/)
						- [ ](Rain/) fällt
						""".getBytes(StandardCharsets.UTF_8), NAMES));
	}

	// Nothing goes missing where a translation is behind.
	@Test
	public void whatATranslationLacksIsSaidAsTheReadmeSaysIt() {
		String plain = """
				All of them.

				## Water
				- [Ink](Ink/) Ink drifts
				- [Rain](Rain/) Rain falls
				## Earth
				- [Sand](Sand/) Sand runs
				""";
		Readme.Page page = page("ru", Map.of("README.md", plain,
				"README.ru.md", """
						## Вода
						- [Rain](Rain/) Идёт дождь
						- [Ink](Ink/)
						"""));
		assertEquals("All of them.", page.intro());
		assertEquals(List.of(
				new Readme.Section("Вода", List.of(
						new Readme.Linked("Rain", "Идёт дождь"),
						new Readme.Linked("Ink", "Ink drifts"))),
				new Readme.Section("Earth", List.of(
						new Readme.Linked("Sand", "Sand runs")))),
				page.sections());
		// An empty one leaves all as it was.
		Readme.Page empty = page("ru", Map.of("README.md", plain,
				"README.ru.md", ""));
		assertEquals(Readme.sections(plain, NAMES), empty.sections());
	}

	private static List<Readme.Section> german(String plain, String german) {
		return page("de", Map.of("README.md", plain, "README.de.md", german))
				.sections();
	}

	private static Readme.Section section(String heading, String... names) {
		List<Readme.Linked> entries = new ArrayList<>();
		for (String name : names) {
			entries.add(new Readme.Linked(name, null));
		}
		return new Readme.Section(heading, entries);
	}

	// Whatever headings the README.md has, those of the translation stand
	// over what it put under them.
	@Test
	public void theSectionsAreThoseOfTheTranslation() {
		assertEquals(List.of(section("Wasser", "Ink"),
				section("Erde", "Sand")),
				german("- [Ink](Ink)\n- [Sand](Sand)\n", "## Wasser\n" +
						"- [Tinte](Ink)\n## Erde\n- [Sand](Sand)\n"));
		assertEquals(List.of(section("Alles", "Ink", "Sand")),
				german("## A\n- [Ink](Ink)\n## B\n- [Sand](Sand)\n",
						"## Alles\n- [Tinte](Ink)\n- [Sand](Sand)\n"));
		assertEquals(List.of(section("Wasser", "Rain"),
				section("Erde", "Sand", "Ink")),
				german("## Water\n- [Ink](Ink)\n- [Rain](Rain)\n" +
						"## Earth\n- [Sand](Sand)\n", "## Wasser\n" +
						"- [Regen](Rain)\n## Erde\n- [Sand](Sand)\n" +
						"- [Tinte](Ink)\n"));
		// Under one heading where both call it the same.
		assertEquals(List.of(section("3D", "Ink", "Rain")),
				german("## 3D\n- [Rain](Rain)\n- [Ink](Ink)\n",
						"## 3D\n- [Tinte](Ink)\n"));
	}

	// One shader before the first heading and under one, with a line at each.
	@Test
	public void anEntryThatStandsTwiceHasTheLineOfEachPlace() {
		var ink = new Readme.Linked("Ink", null);
		var first = new Readme.Section(null, List.of(
				new Readme.Linked("Ink", "Start here")));
		var second = new Readme.Section("Water", List.of(
				new Readme.Linked("Ink", "Ink drifts")));
		assertEquals(List.of(first, new Readme.Section("Wasser",
				second.entries())), Readme.translated(List.of(
						new Readme.Section(null, List.of(ink)),
						new Readme.Section("Wasser", List.of(ink))),
				List.of(first, second)));
		// The only line there is stands at both.
		assertEquals(List.of(new Readme.Section(null, second.entries())),
				Readme.translated(List.of(new Readme.Section(null,
						List.of(ink))), List.of(second)));
	}

	@Test
	public void whatOnlyTheTranslationLinksIsThereToo() {
		assertEquals(List.of(
				new Readme.Section("A", List.of(
						new Readme.Linked("Ink", "eins"))),
				new Readme.Section("B", List.of(
						new Readme.Linked("Sand", "zwei")))),
				page("de", Map.of("README.md", "## X\n- [Ink](Ink)\n",
						"README.de.md", "## A\n- [Ink](Ink) eins\n" +
								"## B\n- [Sand](Sand) zwei\n")).sections());
	}

	// Listed, then deleted before it was read.
	@Test
	public void aFileThatIsGoneIsPassedOver() {
		assertEquals("README.md", Readme.page(List.of("README.ru.md",
				"README.md"), NAMES, name -> name.equals("README.md")
				? "- [Ink](Ink) Ink".getBytes(StandardCharsets.UTF_8)
				: null).name());
		assertNull(Readme.page(List.of("README.ru.md", "README.md"), NAMES,
				name -> null));
		assertNull(Readme.page(List.of(), NAMES, name -> null));
	}
}
