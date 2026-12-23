package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// What the drawer and Explore say is said in every language the app has:
// nothing is missing or left in English.
public class DrawerWordsTest {
	// Signs, names of formats and lines of numbers, the same everywhere.
	private static final Set<String> SAME = Set.of("nav_unsaved_mark",
			"nav_kind_json", "nav_kind_markdown", "nav_image_info",
			"nav_image_size", "nav_size_bytes", "nav_size_kilobytes",
			"nav_size_megabytes", "nav_size_gigabytes");
	// Those of the drawer that are named for something else.
	private static final Set<String> ALSO = Set.of("unsaved_changes",
			"delete_shader_title", "a11y_find_none", "a11y_find_matches");

	@Test
	public void nothingOfTheDrawerStaysEnglish() throws Exception {
		Map<String, String> english = words("values");
		List<String> left = new ArrayList<>();
		for (String language : List.of("ru", "uk", "zh", "zh-rTW")) {
			Map<String, String> said = words("values-" + language);
			english.forEach((name, word) -> {
				String there = said.get(name);
				if (!SAME.contains(name) &&
						(there == null || there.equals(word))) {
					left.add(language + " " + name);
				}
			});
		}
		assertEquals(List.of(), left);
	}

	// Strings by name, and of plurals their form for many.
	private static Map<String, String> words(String values) throws Exception {
		var document = javax.xml.parsers.DocumentBuilderFactory.newInstance()
				.newDocumentBuilder()
				.parse(new File("src/main/res/" + values + "/strings.xml"));
		Map<String, String> words = new LinkedHashMap<>();
		for (String tag : new String[]{"string", "plurals"}) {
			NodeList nodes = document.getElementsByTagName(tag);
			for (int i = 0; i < nodes.getLength(); ++i) {
				var element = (Element) nodes.item(i);
				String name = element.getAttribute("name");
				if (!name.startsWith("nav_") && !ALSO.contains(name)) {
					continue;
				}
				NodeList items = element.getElementsByTagName("item");
				words.put(name, (items.getLength() > 0
						? items.item(items.getLength() - 1)
						: element).getTextContent());
			}
		}
		return words;
	}
}
