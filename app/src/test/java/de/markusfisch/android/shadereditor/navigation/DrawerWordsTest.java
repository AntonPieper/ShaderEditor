package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// What the drawer and Explore say is said in every language the app has:
// nothing is missing or left in English.
public class DrawerWordsTest {
	// Signs, names of formats and lines of numbers, the same everywhere.
	private static final Set<String> SAME = Set.of("nav_unsaved_mark",
			"nav_kind_json", "nav_kind_markdown", "nav_image_info",
			"nav_image_size", "nav_size_bytes", "nav_size_kilobytes",
			"nav_size_megabytes", "nav_size_gigabytes");

	// German says these as English does.
	private static final Set<String> SAME_GERMAN = Set.of("nav_community",
			"nav_name", "nav_new_shader", "nav_kind_shader",
			"nav_holds_shaders", "nav_in_folder", "nav_update");

	// What the drawer is made of: whatever these name, it shows, beside
	// the strings named for it.
	private static final String[] CLASSES = {"activity/managers/AboutMenu",
			"activity/managers/ContentsReader", "activity/managers/Deleting",
			"activity/managers/FolderActions",
			"activity/managers/FolderBrowser",
			"activity/managers/FolderChooser",
			"activity/managers/FolderLink", "activity/managers/FolderSource",
			"activity/managers/GoToFile", "activity/managers/ImageFaces",
			"activity/managers/ImageSheets", "activity/managers/LibraryRoot",
			"activity/managers/NavigationDrawer", "activity/managers/NewFile",
			"activity/managers/OtherShaders",
			"activity/managers/StorageRoot", "adapter/NavigationAdapter",
			"widget/Breadcrumbs", "widget/ImageSheet", "widget/NewSheet",
			"widget/ReadmeSheet"};
	private static final String[] LAYOUTS = {"navigation_drawer",
			"navigation_lists", "navigation_path", "row_navigation",
			"row_navigation_empty", "row_navigation_heading",
			"row_navigation_intro", "row_navigation_notice",
			"row_navigation_place", "row_navigation_section",
			"row_navigation_tile", "sheet_folder_chooser", "sheet_image",
			"sheet_new", "sheet_readme"};

	@Test
	public void nothingOfTheDrawerStaysEnglish() throws Exception {
		Set<String> shown = shown();
		Map<String, String> english = words("values", shown);
		List<String> left = new ArrayList<>();
		for (String language : List.of("de", "ru", "uk", "zh", "zh-rTW")) {
			Map<String, String> said = words("values-" + language, shown);
			english.forEach((name, word) -> {
				String there = said.get(name);
				if (!SAME.contains(name) && !(language.equals("de") &&
						SAME_GERMAN.contains(name)) &&
						(there == null || there.equals(word))) {
					left.add(language + " " + name);
				}
			});
		}
		assertEquals(List.of(), left);
	}

	// "New" is a button and a heading; a language can need two words.
	@Test
	public void theHeadingOfTheNewestIsNotTheWordForCreating()
			throws Exception {
		Set<String> two = Set.of("nav_new_heading", "nav_create");
		for (String language : List.of("de", "ru", "uk", "zh", "zh-rTW")) {
			Map<String, String> said = words("values-" + language, two);
			assertNotEquals(language, said.get("nav_create"),
					said.get("nav_new_heading"));
		}
	}

	private static Set<String> shown() throws IOException {
		Set<String> shown = new HashSet<>();
		List<String> files = new ArrayList<>();
		for (String name : CLASSES) {
			files.add("java/de/markusfisch/android/shadereditor/" + name +
					".java");
		}
		for (String name : LAYOUTS) {
			files.add("res/layout/" + name + ".xml");
		}
		Pattern named = Pattern.compile(
				"(?:R\\.(?:string|plurals)\\.|@string/)(\\w+)");
		for (String file : files) {
			Matcher matcher = named.matcher(new String(Files.readAllBytes(
					new File("src/main/" + file).toPath()),
					StandardCharsets.UTF_8));
			while (matcher.find()) {
				shown.add(matcher.group(1));
			}
		}
		return shown;
	}

	// Strings by name, and of plurals their form for many.
	private static Map<String, String> words(String values, Set<String> shown)
			throws Exception {
		var document = javax.xml.parsers.DocumentBuilderFactory.newInstance()
				.newDocumentBuilder()
				.parse(new File("src/main/res/" + values + "/strings.xml"));
		Map<String, String> words = new LinkedHashMap<>();
		for (String tag : new String[]{"string", "plurals"}) {
			NodeList nodes = document.getElementsByTagName(tag);
			for (int i = 0; i < nodes.getLength(); ++i) {
				var element = (Element) nodes.item(i);
				String name = element.getAttribute("name");
				if (!name.startsWith("nav_") && !shown.contains(name)) {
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
