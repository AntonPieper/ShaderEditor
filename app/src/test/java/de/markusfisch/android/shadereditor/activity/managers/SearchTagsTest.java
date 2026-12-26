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
