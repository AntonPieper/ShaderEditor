package de.markusfisch.android.shadereditor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// What the app says is said in every language it has: nothing is missing
// or left in English. The one place to name a word that is the same.
public class TranslationsTest {
	// By language; under "" what every language says as English does:
	// signs, names, numbers and the values behind choices.
	private static final Map<String, Set<String>> SAME = Map.of(
			"", Set.of(
			"default_font_value", "font_names", "fira_code", "ibm_plex_mono",
			"jetbrains_mono", "roboto_mono", "source_code_pro",
			"run_mode_names", "run_mode_values", "tab_width_values",
			"text_size_names", "text_size_values", "quality_names",
			"quality_values", "update_delay_names", "update_delay_values",
			"picture_behind_code_names", "picture_behind_code_values",
			"mag_names", "mag_values", "min_names", "min_values",
			"wrap_names", "wrap_values", "frame_rate_quality", "file_problem",
			"file_in_folder", "uniform_format", "texture_size_format",
			"texture_name_noise", "texture_name_rgba_noise",
			"states_title_size",
			"docs_kind_versions", "a11y_signature_open", "passes_chip_named",
			"passes_copies", "passes_size", "passes_size_choice",
			"tuning_part", "find_count", "find_many", "a11y_use_meaning",
			"nav_kind_json", "nav_kind_markdown",
			"nav_image_info", "nav_size_bytes",
			"nav_size_kilobytes", "nav_size_megabytes", "nav_size_gigabytes",
			"monospace", "sample_gles_300_name", "shadertoy_untitled",
			"icon_vector", "icon_call", "icon_fold", "passes_time",
			"git_commits_of", "said_in_brackets", "weather_unit_celsius",
			"weather_unit_percent", "weather_unit_none"),
			"de", Set.of(
			"app_name", "code", "share_as_code", "share_as_film", "faq", "details", "shader", "fix_shader", "language_text",
			"sample_electric_fade_name", "sample_game_of_life_name",
			"nav_community", "nav_in_folder", "nav_name", "nav_new_shader",
			"nav_update",
			"docs_qualifier", "docs_name", "docs_uniform", "docs_struct",
			"docs_variable", "definition", "a11y_reference_pass",
			"passes_pause", "photo_original", "microphone_samples",
			"uses_count",
			"uses_in_function", "git_repository_spoken", "git_pull", "git_push",
			"git_commit", "git_commit_more", "git_commits",
			"git_commits_more", "git_name", "git_merge",
			"git_merge_more", "git_token", "git_branches", "git_fetch",
			"git_branch_spoken", "write_link", "write_code",
			"library_version", "weather_server", "weather_name_wind",
			"weather_unit_mm", "weather_unit_speed", "weather_unit_km"),
			"ru", Set.of("docs_uniform", "git_pull", "git_push", "git_fetch"),
			"uk", Set.of("docs_uniform", "git_pull", "git_push", "git_fetch"));

	@Test
	public void nothingStaysEnglish() throws Exception {
		Map<String, List<String>> english = words("");
		List<String> left = new ArrayList<>();
		for (String language : List.of("de", "ru", "uk", "zh", "zh-rTW")) {
			Map<String, List<String>> said = words("-" + language);
			english.forEach((name, words) -> {
				if (SAME.get("").contains(name) || SAME.getOrDefault(language,
						Set.of()).contains(name)) {
					return;
				}
				List<String> there = said.get(name);
				if (there == null ||
						there.stream().anyMatch(words::contains)) {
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
		for (String language : List.of("de", "ru", "uk", "zh", "zh-rTW")) {
			Map<String, List<String>> said = words("-" + language);
			assertNotEquals(language, said.get("nav_create"),
					said.get("nav_new_heading"));
		}
	}

	// The strings, plurals and lists of main and debug by name, each with
	// all its forms.
	private static Map<String, List<String>> words(String language)
			throws Exception {
		var builder = javax.xml.parsers.DocumentBuilderFactory.newInstance()
				.newDocumentBuilder();
		Map<String, List<String>> words = new LinkedHashMap<>();
		for (String source : new String[]{"main", "debug"}) {
			File[] files = new File("src/" + source + "/res/values" + language)
					.listFiles();
			Arrays.sort(files);
			for (File file : files) {
				var root = builder.parse(file).getDocumentElement();
				for (String tag : new String[]{"string", "plurals",
						"string-array"}) {
					NodeList nodes = root.getElementsByTagName(tag);
					for (int i = 0; i < nodes.getLength(); ++i) {
						var element = (Element) nodes.item(i);
						if (element.getAttribute("translatable")
								.equals("false")) {
							continue;
						}
						NodeList items = element.getElementsByTagName("item");
						List<String> forms = new ArrayList<>();
						for (int j = 0; j < items.getLength(); ++j) {
							forms.add(items.item(j).getTextContent());
						}
						if (tag.equals("string")) {
							forms = List.of(element.getTextContent());
						}
						words.put(element.getAttribute("name"), forms);
					}
				}
			}
		}
		return words;
	}
}
