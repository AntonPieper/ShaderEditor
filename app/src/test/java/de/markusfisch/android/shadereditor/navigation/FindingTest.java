package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// What Go to file finds in the files and folders collected below one.
public class FindingTest {
	private static final String KEY = "abcd1234";

	@Test
	public void aNameOrAPathIsFoundWhateverItsCase() {
		Finding finding = finding("lib/", "lib/Noise.glsl", "main.frag");

		assertEquals(List.of("lib/Noise.glsl"), paths(finding, "noise"));
		assertEquals(List.of("lib/Noise.glsl"), paths(finding, "LIB/no"));
		assertEquals(List.of(), paths(finding, "lib/main"));
	}

	// Files before folders; of each those first that are named so, then the
	// nearest, then by path.
	@Test
	public void whatIsNamedSoComesFirstThenTheNearest() {
		Finding finding = finding("noise/", "old/", "old/noise/",
				"noise/a.frag", "old/deep/noise.glsl", "old/b_noise.glsl",
				"old/A_noise.glsl", "Noise.frag");

		assertEquals(List.of("Noise.frag", "old/A_noise.glsl",
				"old/b_noise.glsl", "old/deep/noise.glsl", "noise/a.frag",
				"noise", "old/noise"), paths(finding, "noise"));
	}

	// Of several places the one in the name, which is why it is listed first.
	@Test
	public void theLastPlaceInThePathIsMarked() {
		assertEquals(6, Finding.at("noise/Noise.glsl", "noise"));
		assertEquals(7, Finding.at("Aurora/lib/noise.glsl", "lib/no"));
		assertEquals(-1, Finding.at("a", "noise"));
	}

	// What Enter goes to: only what is there by exactly that path.
	@Test
	public void onlyAWholePathIsExact() {
		Finding finding = finding("lib/", "lib/noise.glsl",
				"old/lib/noise.glsl");

		assertEquals("lib/noise.glsl",
				finding.find("lib/noise.glsl", 10).exact().key());
		assertEquals(Level.folder(KEY, "lib"),
				finding.find("lib/", 10).exact().enters());
		assertNull(finding.find("noise.glsl", 10).exact());
		assertNull(finding.find("lib/Noise.glsl", 10).exact());
	}

	// A file found is named by its path from the folder searched, with no
	// second line; a folder keeps its path as its line.
	@Test
	public void aFileFoundIsNamedByItsPath() {
		Finding finding = finding("Ink/", "Ink/main.frag", "Horizon.frag");

		List<Listing.Section> sections = finding.find("ink", 10).sections();
		Row file = sections.get(0).rows().get(0);
		assertEquals("Ink/main.frag", file.name());
		assertNull(file.detail());
		Row folder = sections.get(1).rows().get(0);
		assertEquals("Ink", folder.name());
		assertEquals("Ink", folder.detail());
		assertEquals("Horizon.frag", finding.find("horizon", 10).sections()
				.get(0).rows().get(0).name());
	}

	private static List<String> paths(Finding finding, String query) {
		List<String> paths = new ArrayList<>();
		for (Listing.Section section : finding.find(query, 10).sections()) {
			for (Row row : section.rows()) {
				paths.add(row.detail() != null ? row.detail() : row.name());
			}
		}
		return paths;
	}

	// Of these paths, a folder's with a slash at its end.
	private static Finding finding(String... paths) {
		List<OpenProject.Item> items = new ArrayList<>();
		for (String path : paths) {
			items.add(new OpenProject.Item(ProjectPath.parse(path).value(),
					path.endsWith("/"), 0, 0));
		}
		Finding finding = new Finding(new Finding.Words("In a and its folders",
				"Folders", "Show more", "%1$d of %2$d"), List.of());
		finding.add(new Finding.Root(KEY, null, "", "", Set.of(), Set.of(),
				Set.of(), null, item -> null), items);
		return finding;
	}
}
