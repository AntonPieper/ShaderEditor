package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.project.LibraryAdding;

// What the list of libraries says of each the app brings.
@RunWith(RobolectricTestRunner.class)
public class BundledLibraryLinesTest {
	@Test
	public void eachHasADescription() throws IOException {
		var context = RuntimeEnvironment.getApplication();
		List<String> without = new ArrayList<>();
		// Robolectric lists the files below as well.
		Set<String> names = new TreeSet<>();
		for (String file : context.getAssets().list(LibraryAdding.BUNDLED)) {
			names.add(file.split("/")[0]);
		}
		assertTrue(names.contains("sense"));
		for (String name : names) {
			if (UniformLibraryPageFragment.comment(context, name) == null) {
				without.add(name);
			}
		}
		assertEquals(List.of(), without);
	}
}
