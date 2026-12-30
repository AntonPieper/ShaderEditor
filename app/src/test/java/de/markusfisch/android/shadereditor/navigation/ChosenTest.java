package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.List;

public class ChosenTest {
	private static Chosen.Entry folder(String path) {
		return new Chosen.Entry("lib", path,
				path.substring(path.lastIndexOf('/') + 1), true,
				path + "/main.frag", false);
	}

	private static String where(String path, Chosen.Entry... shown) {
		return Chosen.where(List.of(shown), "lib", path,
				path.substring(path.lastIndexOf('/') + 1),
				entry -> List.of("Top"));
	}

	@Test
	public void oneOfItsNameNeedsNoPlace() {
		assertNull(where("Box/Reef", folder("Box/Reef"), folder("Box/Reef"),
				folder("Box/Pond")));
	}

	@Test
	public void foldersGoUpUntilTheyDiffer() {
		assertEquals("A/Box", where("A/Box/Reef", folder("A/Box/Reef"),
				folder("B/Box/Reef")));
		assertEquals("Top/Box", where("Box/Reef", folder("Box/Reef"),
				folder("A/Box/Reef")));
		assertEquals("Top", where("Reef", folder("Reef"),
				folder("A/Reef")));
	}

	@Test
	public void theFileAFolderRunsIsAskedAboutWithItsFolder() {
		assertEquals("Top/Pond", where("Pond/main.frag", folder("Pond"),
				folder("Box/Pond")));
		assertEquals("Box/Pond", where("Box/Pond/main.frag", folder("Pond"),
				folder("Box/Pond")));
	}

	@Test
	public void foldersFromElsewhereCalledAlikeSayTheirLocation() {
		List<Chosen.Entry> shown = List.of(
				new Chosen.Entry("card", "Reef", "Reef", true, null, false),
				new Chosen.Entry("phone", "Reef", "Reef", true, null, false));
		assertEquals("SD card/Sketches", Chosen.where(shown, "card", "Reef",
				"Reef", entry -> List.of(entry.key().equals("card")
						? "SD card" : "Downloads", "Sketches")));
	}

	// Called as a folder the file's name begins with, it keeps its place.
	@Test
	public void aPickedFolderCalledMainKeepsItsName() {
		List<Chosen.Entry> shown = List.of(folder("main"),
				new Chosen.Entry("card", "", "main", true, "main.frag",
						false));
		assertEquals("Downloads/main", Chosen.where(shown, "card",
				"main.frag", "main.frag", entry -> entry.key().equals("card")
						? List.of("Downloads", "main") : List.of("Top")));
	}

	// The question says main.frag, and another tile is called so.
	@Test
	public void theNameTheQuestionSaysCountsAmongTheNames() {
		List<Chosen.Entry> shown = List.of(
				new Chosen.Entry("lib", "main.frag", "main.frag", false,
						"main.frag", false),
				new Chosen.Entry("card", "", "Reef", true, "main.frag",
						false));
		assertEquals("Reef", Chosen.where(shown, "card", "main.frag",
				"main.frag", entry -> entry.key().equals("card")
						? List.of("Downloads", "Reef") : List.of("Top")));
	}

	@Test
	public void whatHasNoPlaceIsToldNone() {
		assertNull(Chosen.where(List.of(folder("Pond"), folder("Box/Pond")),
				"lib", "Pond", "Pond", entry -> List.of()));
	}

	// The brackets of a file's own name are no file behind the folder's.
	@Test
	public void aNumberedFileIsNotCalledAsItsFolder() {
		List<Chosen.Entry> shown = List.of(
				new Chosen.Entry("lib", "Pond (2).frag", "Pond (2).frag",
						false, "Pond (2).frag", false),
				new Chosen.Entry("card", "", "Pond", true, "Pond (2).frag",
						false));
		assertEquals("Pond", Chosen.where(shown, "card", "Pond (2).frag",
				"Pond (2).frag", entry -> entry.key().equals("card")
						? List.of("Downloads", "Pond") : List.of("Top")));
	}
}
