package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.AbstractMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** What the sheet costs on the main thread. */
public class ZipFoundTest {
	// Counts how often all files are gone through.
	@Test
	public void theSheetGoesThroughTheFilesAFewTimes() {
		int[] walks = {0};
		Map<String, LibraryUpdate.State> all = new TreeMap<>();
		for (int i = 0; i < 2000; ++i) {
			all.put("own/" + i + ".png", LibraryUpdate.State.KEPT);
		}
		Map<String, LibraryUpdate.State> files = new AbstractMap<>() {
			@Override
			public Set<Entry<String, LibraryUpdate.State>> entrySet() {
				++walks[0];
				return all.entrySet();
			}

			@Override
			public LibraryUpdate.State get(Object key) {
				return all.get(key);
			}

			@Override
			public Set<String> keySet() {
				++walks[0];
				return all.keySet();
			}
		};
		ZipFound found = new ZipFound("k", ProjectPath.of("a"), null, null,
				false, List.of(), null, null, new ZipUpdate(files,
				new LibraryThreeWay.Plan(Map.of(), Map.of(), Set.of(),
						List.of()), Map.of(), Map.of(), Map.of(), "", null,
						Set.of()),
				Copies.NONE);
		found.files(LibraryUpdate.State.KEPT);
		assertTrue(walks[0] + " walks of 2000 files", walks[0] < 10);
	}
}
