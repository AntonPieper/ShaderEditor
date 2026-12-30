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
		return Chosen.where(List.of(shown), "lib", path, entry -> "Top");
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
	}

	@Test
	public void whatHasNoPlaceIsToldNone() {
		assertNull(Chosen.where(List.of(folder("Pond"), folder("Box/Pond")),
				"lib", "Pond", entry -> null));
	}
}
