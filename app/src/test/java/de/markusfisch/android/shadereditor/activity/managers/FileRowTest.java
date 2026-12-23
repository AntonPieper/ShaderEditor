package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectPath;

public class FileRowTest {
	@Test
	public void namesOfTheSameFileNameTellTheirFolders() {
		assertEquals(List.of("main.frag", "noise/hash.glsl",
						"cells/hash.glsl", "value.glsl"),
				names("main.frag", "lib/noise/hash.glsl",
						"lib/cells/hash.glsl", "lib/noise/value.glsl"));
		// One at the root has nothing to add, the next its folder, and the
		// one below that the folder above too.
		assertEquals(List.of("a.frag", "x/a.frag", "y/x/a.frag"),
				names("a.frag", "x/a.frag", "y/x/a.frag"));
	}

	private static List<String> names(String... paths) {
		List<ProjectPath> list = new ArrayList<>();
		for (String path : paths) {
			list.add(ProjectPath.parse(path).value());
		}
		return FileRow.names(list);
	}
}
