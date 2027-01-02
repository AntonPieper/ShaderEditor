package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.WordLine;

// The line of words over the examples, in a German app.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "de-w411dp-h891dp-xhdpi")
public class ExploreWordsTest extends DrawerOnScreen {
	private void examples() {
		// Without it there are no places in Explore.
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.INTERNET);
		start();
		openDrawer();
		drawer.showExamples();
		Screens.until("Explore", () -> {
			work();
			return browser.level().key() != null &&
					browser.level().path() == null;
		});
		browser.go(Level.folder(browser.level().key(), Explore.EXAMPLES));
		Screens.until("the words", () -> {
			work();
			return !rows().isEmpty() && WordLine.isLine(rows().get(0));
		});
	}

	// The words of the line, as it lists them.
	private List<String> words() {
		List<String> words = new ArrayList<>();
		for (Row row : rows().get(0).picture().inside().shown()) {
			words.add(row.name());
		}
		return words;
	}

	private RecyclerView list() {
		return ReflectionHelpers.getField(browser, "list");
	}

	private static <T extends View> T find(View in, Class<T> type) {
		if (type.isInstance(in)) {
			return type.cast(in);
		}
		if (in instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				T found = find(group.getChildAt(i), type);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private Chip chip(String word) {
		ChipGroup group = find(list(), ChipGroup.class);
		List<View> chips = new ArrayList<>();
		if (group != null) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				chips.add(group.getChildAt(i));
			}
		} else {
			RecyclerView line = line(list());
			assertNotNull(line);
			line.scrollToPosition(words().indexOf(word));
			Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
			for (int i = 0; i < line.getChildCount(); ++i) {
				chips.add(line.getChildAt(i));
			}
		}
		for (View chip : chips) {
			if (((TextView) chip).getText().toString().equals(word)) {
				return (Chip) chip;
			}
		}
		throw new AssertionError(word + " is not shown");
	}

	// The line inside the list, which is one too.
	private RecyclerView line(RecyclerView list) {
		for (int i = 0; i < list.getChildCount(); ++i) {
			RecyclerView line = find(list.getChildAt(i), RecyclerView.class);
			if (line != null) {
				return line;
			}
		}
		return null;
	}

	@Test
	public void theExamplesHaveWordsAndNoFolders() {
		examples();
		assertEquals(Arrays.asList("Einstieg", "Anpassen", "Wasser", "3D"),
				words().subList(0, 4));
		assertTrue(words().size() <= 20);
		assertFalse(words().contains("noise"));
		assertFalse(names().contains("Wallpapers"));
		assertNull(screen.findViewById(R.id.navigation_read_readme));
		assertTrue(names().containsAll(Arrays.asList("Rain", "Clock")));
	}

	@Test
	public void aWordIsALevelAndBackTakesItAway() {
		examples();
		int all = rows().size();
		chip("Wasser").performClick();
		work();
		assertEquals(Explore.EXAMPLES + "/#water", browser.level().path());
		assertTrue(names().containsAll(Arrays.asList("Ink", "Rain", "Shoal")));
		assertTrue(rows().size() < all);
		assertFalse(names().contains("Clock"));

		controller.recreate();
		on(controller);
		Screens.until("the level again", () -> {
			work();
			return names().contains("Rain") && !names().contains("Clock");
		});
		assertEquals(Explore.EXAMPLES + "/#water", browser.level().path());

		assertTrue(browser.goUp());
		work();
		assertEquals(Explore.EXAMPLES, browser.level().path());
		assertEquals(all, rows().size());
	}

	@Test
	public void whereToBeginIsTheFormerFirstSteps() {
		examples();
		chip("Einstieg").performClick();
		work();
		List<String> names = names();
		Collections.sort(names);
		assertEquals(Arrays.asList("GLES 3", "Loop", "Menu", "Plot", "Shapes",
				"Texture", "Touch"), names);
	}

	@Test
	public void aWordIsSaidAsAButtonWithoutAState() {
		examples();
		var node = chip("Wasser").createAccessibilityNodeInfo();
		assertFalse(node.isCheckable());
		assertTrue(node.isEnabled());
	}

	// The word that stands first in view.
	private int first() {
		return ((LinearLayoutManager) line(list()).getLayoutManager())
				.findFirstVisibleItemPosition();
	}

	@Test
	public void theLineKeepsItsPlaceAfterBack() {
		examples();
		line(list()).scrollBy(600, 0);
		work();
		int first = first();
		assertTrue(first > 0);

		browser.go(browser.level().enter("#water"));
		work();
		assertTrue(browser.goUp());
		work();

		assertEquals(first, first());
	}

	// As a place put back can, whose shaders say other words by now.
	@Test
	public void wordsThatNothingHasLeaveNothing() {
		examples();
		browser.go(browser.level().enter("#water").enter("#nowhere"));
		work();
		assertTrue(rows().isEmpty());
		assertTrue(browser.goUp());
		work();
		assertTrue(names().contains("Rain"));
	}

	@Test
	public void theFolderOfAnOlderPlaceStillListsItsShaders() {
		examples();
		browser.go(Level.folder(browser.level().key(),
				Explore.EXAMPLES + "/Wallpapers"));
		Screens.until("the folder", () -> {
			work();
			return names().contains("Rain") && !names().contains("Clock");
		});
	}

	@Test
	public void theEmptySearchListsWordsAndATapTypesOne() {
		start();
		openDrawer();
		screen.findViewById(R.id.navigation_search).performClick();
		Screens.until("the words", () -> {
			work();
			return !rows().isEmpty() && WordLine.isLine(rows().get(0));
		});
		chip("Wasser").performClick();
		TextView field = screen.findViewById(R.id.navigation_search_field);
		assertEquals("#Wasser ", field.getText().toString());
		Screens.until("found", () -> {
			work();
			return names().contains("Rain");
		});
	}
}
