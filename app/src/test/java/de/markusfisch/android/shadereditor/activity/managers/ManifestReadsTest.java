package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;

// What a place of 1,000 folders with a manifest asks of storage.
public class ManifestReadsTest {
	private static final int FOLDERS = 1000;

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void aManifestIsReadOnceAndItsEntryIsNotLookedFor()
			throws IOException {
		String[] files = new String[FOLDERS * 4];
		for (int i = 0; i < FOLDERS; ++i) {
			files[4 * i] = "p" + i + "/shader-project.json";
			// A few lie deeper, and a few are gone.
			files[4 * i + 1] = i % 10 == 0 ? "{\"entry\": \"gone.frag\"}"
					: i % 10 == 1 ? "{\"entry\": \"src/wide.frag\"}"
					: "{\"entry\": \"wide.frag\"}";
			files[4 * i + 2] = "p" + i + (i % 10 == 1 ? "/src" : "") +
					"/wide.frag";
			files[4 * i + 3] = "";
		}
		ProjectOnDisk disk = new ProjectOnDisk(temp.getRoot(), files);
		List<OpenProject.Item> items = new ArrayList<>();
		disk.project.walk(null, folder -> {
			items.addAll(folder.items());
			return true;
		});
		Map<String, Kept.Named> read = new HashMap<>();
		disk.asked.clear();
		assertEquals(FOLDERS * 9 / 10,
				ContentsReader.named(disk.project, items, read).size());
		assertEquals(Map.of("read", FOLDERS), disk.asked);
		ContentsReader.named(disk.project, items, read);
		assertEquals(Map.of("read", FOLDERS), disk.asked);
	}
}
