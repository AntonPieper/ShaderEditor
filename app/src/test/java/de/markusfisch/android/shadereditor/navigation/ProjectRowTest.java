package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import de.markusfisch.android.shadereditor.project.ProjectPath;

public class ProjectRowTest {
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
		assertEquals(List.of(), names());
		// The one of an update that waits is called as the library's.
		assertEquals(List.of("lib/glow/a.frag", "glow/a.frag", "b.frag"),
				names("S/lib/glow/a.frag",
						"S/lib/glow/.shadereditor-update/a.frag",
						"S/lib/glow/.shadereditor-update/b.frag"));
		assertEquals(List.of("S/a.frag", "glow/a.frag"), names("S/a.frag",
				"S/lib/glow/.shadereditor-update/a.frag"));
	}

	@Test
	public void theMainShaderIsFirstThenShadersCodeTheRestAndPictures() {
		List<ProjectPath> files = paths("P/leaf.png", "P/README.md",
				"P/shader-project.json", "P/lib/glow/glow.glsl", "P/a.frag",
				"P/pass10.frag", "P/pass2.frag", "P/wide.frag",
				"P/world.dat");
		assertEquals(paths("P/wide.frag", "P/a.frag", "P/pass2.frag",
				"P/pass10.frag", "P/lib/glow/glow.glsl", "P/README.md",
				"P/shader-project.json", "P/world.dat", "P/leaf.png"),
				ProjectRow.order(files, ProjectPath.of("P/wide.frag")));
		// Without a main shader none stands before its turn.
		assertEquals("P/a.frag", ProjectRow.order(files, null).get(0)
				.toString());
	}

	// All of one name, each in a folder of its own: every one told apart.
	@Test
	public void fiveThousandOfOneNameAreToldApart() {
		List<ProjectPath> files = new ArrayList<>();
		for (int i = 0; i < 5000; ++i) {
			files.add(ProjectPath.of("P/f" + i + "/blur.frag"));
		}
		List<String> names = ProjectRow.names(files);
		assertEquals("f0/blur.frag", names.get(0));
		assertEquals("f4999/blur.frag", names.get(4999));
	}

	// A number by its value, letters whatever their case.
	@Test
	public void namesGoFromAToZ() {
		assertSorted(Locale.US, "7.frag", "10.frag", "Aurora.frag",
				"aurora 2.frag", "Aurora 10.frag", "Zen", "zen 2.frag");
		assertSorted(new Locale("ru"), "10.frag", "\u0401\u043b\u043a\u0430.frag",
				"\u0436\u0443\u043a 2", "\u0436\u0443\u043a 11.frag",
				"\u042f\u0431\u043b\u043e\u043a\u043e");
	}

	private static void assertSorted(Locale locale, String... names) {
		Locale before = Locale.getDefault();
		Locale.setDefault(locale);
		try {
			List<String> mixed = new ArrayList<>(List.of(names));
			Collections.shuffle(mixed, new Random(1));
			assertEquals(List.of(names), NameOrder.sort(mixed, name -> name));
		} finally {
			Locale.setDefault(before);
		}
	}

	private static List<String> names(String... paths) {
		return ProjectRow.names(paths(paths));
	}

	private static List<ProjectPath> paths(String... paths) {
		List<ProjectPath> list = new ArrayList<>();
		for (String path : paths) {
			list.add(ProjectPath.of(path));
		}
		return list;
	}

	// Of those of one rank by what the row says, not by their folders.
	@Test
	public void theFilesGoFromAToZAsTheyAreShown() {
		assertEquals(paths("P/main.frag", "P/b/a.glsl", "P/m.glsl",
				"P/x/n.glsl", "P/y/n.glsl", "P/a/z.glsl"),
				ProjectRow.order(paths("P/a/z.glsl", "P/b/a.glsl",
						"P/m.glsl", "P/main.frag", "P/y/n.glsl",
						"P/x/n.glsl"), ProjectPath.of("P/main.frag")));
	}
}
