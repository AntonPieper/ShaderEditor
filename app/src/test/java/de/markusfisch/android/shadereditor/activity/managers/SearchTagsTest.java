package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The search finds what a shader's tags say, in a German app.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "de-w411dp-h891dp-xhdpi")
public class SearchTagsTest extends DrawerOnScreen {
	private static final String CODE = "void main() {}\n";

	private void search(String text) {
		((TextView) screen.findViewById(R.id.navigation_search_field))
				.setText(text);
	}

	// The names found, with what is said of each.
	private List<String> found() {
		List<String> found = new ArrayList<>();
		for (Row row : rows()) {
			found.add(row.name() + "|" + row.detail());
		}
		return found;
	}

	private void until(String... wanted) {
		Screens.until("found " + List.of(wanted), () -> {
			work();
			return found().containsAll(List.of(wanted));
		});
	}

	@Test
	public void myShadersAreFoundByTheirTagsAndTheCode() throws IOException {
		start();
		file("Teich/main.frag", "/// #water\n" + CODE, 1);
		file("Teich/sim.frag", "/// #calm\n" + CODE, 1);
		file("finger.frag", "uniform vec2 touch;\n" + CODE, 1);
		openDrawer();
		screen.findViewById(R.id.navigation_search).performClick();

		search("wasser");
		until("Teich|#Wasser");
		search("#tippen");
		until("finger.frag|#Tippen");
		search("wasser ruhig");
		until("Teich|#Wasser #Ruhig");

		// Closed while files may still be read: nothing breaks.
		screen.findViewById(R.id.navigation_search_close).performClick();
		work();
		assertTrue(!browser.isSearching());
	}

	@Test
	public void aFileIsReadAgainOnlyWhenItChanged() throws IOException {
		start();
		file("Teich/main.frag", "/// #water\n" + CODE, 5);
		openDrawer();
		screen.findViewById(R.id.navigation_search).performClick();
		search("#wasser");
		until("Teich|#Wasser");

		// Listed as it was, it is not read: what it said stands.
		screen.findViewById(R.id.navigation_search_close).performClick();
		file("Teich/main.frag", "/// #night\n" + CODE, 5);
		screen.findViewById(R.id.navigation_search).performClick();
		search("#wasser");
		until("Teich|#Wasser");

		// Saved here since it was listed, it is longer than it says.
		file("Teich/main.frag", CODE + CODE + "/// #calm\n", 4);
		browser.folder().saved(Set.of(ProjectPath.of("Teich/main.frag")));
		screen.findViewById(R.id.navigation_search_close).performClick();
		screen.findViewById(R.id.navigation_search).performClick();
		search("#ruhig");
		until("Teich|#Ruhig");
		screen.findViewById(R.id.navigation_search_close).performClick();

		// Changed by another app, it is listed anew.
		file("Teich/main.frag", "/// #night\n" + CODE, 3);
		enter("Teich");
		screen.findViewById(R.id.navigation_search).performClick();
		search("#nacht");
		until("Teich|#Nacht");
	}

	@Test
	public void theExamplesAreFoundInTheReadersLanguage() throws IOException {
		start();
		openDrawer();
		screen.findViewById(R.id.navigation_search).performClick();

		search("#wasser");
		Screens.until("the examples", () -> {
			work();
			return names().containsAll(List.of("Ink", "Night city",
					"Planet", "Rain", "Shoal"));
		});
		// Nothing else is tagged water.
		assertEquals(6, names().size());
		assertTrue(rows().stream().anyMatch(row ->
				row.detail() != null && row.detail().startsWith("#Wasser · ")));
	}

	@Test
	public void anExampleIsFoundByEitherSentence() throws IOException {
		start();
		openDrawer();
		screen.findViewById(R.id.navigation_search).performClick();
		String rain = "Rain|Wisch die Scheibe frei; Regen läuft an " +
				"Lichtern vorbei";

		search("Regen");
		until(rain);
		// Its tag says glass.
		search("rain glass");
		until("Rain|#Glas · " + rain.substring(5));
		// Only the English sentence says these.
		search("misted window");
		until(rain);
	}

	@Test
	public void ofAFolderOfAndroidsDialogOnlyTheShadersShownAreRead() {
		Set<String> shaders = Set.of("Box/Sea");
		assertTrue(shown("Box/a.frag", "Box", shaders));
		assertTrue(shown("Box/Sea/sim.frag", "Box", shaders));
		assertTrue(shown("a.frag", "", shaders));
		assertFalse(shown("Box/Deep/a.frag", "Box", shaders));
		assertFalse(shown("Box/Sea/x/a.frag", "Box", shaders));
		assertFalse(shown("Other/a.frag", "Box", shaders));
	}

	private static boolean shown(String path, String here,
			Set<String> shaders) {
		return GoToFile.isShown(ProjectPath.of(path), here, shaders);
	}
}
