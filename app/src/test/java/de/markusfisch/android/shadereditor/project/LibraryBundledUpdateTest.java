package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.project.LibraryUpdate.State.CHANGES;
import static de.markusfisch.android.shadereditor.project.LibraryUpdate.State.KEPT;
import static de.markusfisch.android.shadereditor.project.LibraryUpdate.State.MERGED;
import static de.markusfisch.android.shadereditor.project.LibraryUpdate.State.NEW;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

// drag from version 1 to 2, with what the user did to their copy.
public class LibraryBundledUpdateTest {
	private static final long NOW = 9_000_000_000_000L;
	private static final ProjectPath COPY = ProjectPath.of("Sunset/lib/drag");

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private ProjectOnDisk disk;
	private File root;

	private static File assets() {
		return ExamplesTest.folder().getParentFile();
	}

	private static String asset(String path) throws IOException {
		return new String(Files.readAllBytes(new File(assets(), path)
				.toPath()), StandardCharsets.UTF_8);
	}

	private static String old(String file) throws IOException {
		File earlier = new File(assets(), "library-old/drag/1/" + file);
		return asset((earlier.exists() ? "library-old/drag/1/"
				: "libraries/drag/") + file);
	}

	private static String now(String file) throws IOException {
		return asset("libraries/drag/" + file);
	}

	private static String edit(String text, String from, String to) {
		assertTrue(from, text.contains(from));
		return text.replace(from, to);
	}

	// A project with a copy of drag@1.
	private void open() throws IOException {
		File at = folder.newFolder();
		disk = new ProjectOnDisk(at, Long.MAX_VALUE,
				"Sunset/main.frag", "#include <drag/drag.glsl>\n" +
						"void main() {}\n",
				"Sunset/shader-project.json",
				"{\"libraries\": {\"drag\": \"shadereditor/drag@1\"}}\n",
				"Sunset/lib/drag/LICENSE", old("LICENSE"),
				"Sunset/lib/drag/drag.frag", old("drag.frag"),
				"Sunset/lib/drag/drag.glsl", old("drag.glsl"),
				"Sunset/lib/drag/dragging.glsl", old("dragging.glsl"));
		root = new File(at, "project");
	}

	private void put(String file, String text) throws IOException {
		File at = new File(root, COPY + "/" + file);
		Files.write(at.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private String copy(String file) throws IOException {
		File at = new File(root, COPY + "/" + file);
		return at.exists() ? new String(Files.readAllBytes(at.toPath()),
				StandardCharsets.UTF_8) : null;
	}

	private void delete(String file) {
		assertTrue(new File(root, COPY + "/" + file).delete());
	}

	private DirectoryProjectFiles files() {
		return new DirectoryProjectFiles(root);
	}

	private LibraryUpdate.Compared compare() throws Exception {
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		return LibraryUpdate.comparePublished(files(), texts[0], COPY,
				LibraryAdding.Source.bundled(new DirectoryProjectFiles(
						new File(assets(), "libraries")), "drag"),
				new DirectoryProjectFiles(new File(assets(), "library-old")),
				NOW, "%s old");
	}

	// What Anton did in the concept: one number in each of two files.
	private void tune() throws IOException {
		put("drag.frag", edit(old("drag.frag"), "0.8)", "2.5)"));
		put("dragging.glsl", edit(old("dragging.glsl"), "-dt / 0.047",
				"-dt / 0.1"));
	}

	@Test
	public void changesOfBothStay() throws Exception {
		open();
		tune();
		String mine = copy("drag.frag");
		String tuned = copy("dragging.glsl");
		LibraryUpdate.Side take = compare().take();
		assertNull(take.refused());
		assertEquals(Map.of("drag.frag", KEPT, "drag.glsl", CHANGES,
				"dragging.glsl", MERGED, "read.glsl", NEW), take.files());
		assertEquals(Set.of(), take.lost());
		LibraryUpdate.Applied applied = LibraryUpdate.apply(files(), take,
				false);
		assertEquals(mine, copy("drag.frag"));
		assertEquals(now("drag.glsl"), copy("drag.glsl"));
		assertEquals(edit(now("dragging.glsl"), "-dt / 0.047", "-dt / 0.1"),
				copy("dragging.glsl"));
		assertEquals(now("read.glsl"), copy("read.glsl"));
		assertNull(applied.takeBack(files()));
		assertEquals(tuned, copy("dragging.glsl"));
		assertNull(copy("read.glsl"));
	}

	@Test
	public void aClashGoesToTheNewVersionAndIsSaid() throws Exception {
		open();
		put("dragging.glsl", edit(old("dragging.glsl"),
				"#include \"drag.glsl\"", "#include \"mine.glsl\""));
		LibraryUpdate.Side take = compare().take();
		assertEquals(CHANGES, take.files().get("dragging.glsl"));
		assertEquals(Set.of("dragging.glsl"), take.lost());
		LibraryUpdate.apply(files(), take, false);
		assertEquals(now("dragging.glsl"), copy("dragging.glsl"));
	}

	@Test
	public void addedStaysAndDeletedStaysDeletedUnlessIncluded()
			throws Exception {
		open();
		put("mine.glsl", "float mine;\n");
		delete("LICENSE");
		// Unchanged in version 2, whose drag.glsl names it.
		delete("drag.frag");
		LibraryUpdate.Side take = compare().take();
		assertFalse(take.files().containsKey("LICENSE"));
		assertFalse(take.files().containsKey("mine.glsl"));
		assertEquals(NEW, take.files().get("drag.frag"));
		LibraryUpdate.apply(files(), take, false);
		assertNull(copy("LICENSE"));
		assertEquals("float mine;\n", copy("mine.glsl"));
		assertEquals(now("drag.frag"), copy("drag.frag"));
	}

	@Test
	public void aFileChangedWhileTheSheetIsOpenIsNotLost() throws Exception {
		open();
		tune();
		LibraryUpdate.Side take = compare().take();
		put("drag.frag", "// later\n");
		try {
			LibraryUpdate.apply(files(), take, false);
			fail();
		} catch (LibraryAdding.Refused e) {
			assertEquals("// later\n", copy("drag.frag"));
			assertEquals(old("drag.glsl"), copy("drag.glsl"));
		}
	}

	private static final class Killed extends Error {
	}

	// A store that ends the app at the change after left more of them.
	private ProjectStore dying(int left) {
		int[] changes = {left};
		ProjectStore files = files();
		return (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, arguments) -> {
					if ((method.getName().equals("write") ||
							method.getName().equals("delete")) &&
							changes[0]-- <= 0) {
						throw new Killed();
					}
					try {
						return method.invoke(files, arguments);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
				});
	}

	private Map<String, String> copies() throws IOException {
		Map<String, String> copies = new TreeMap<>();
		for (File file : new File(root, COPY.toString()).listFiles()) {
			if (!file.getName().startsWith(".")) {
				copies.put(file.getName(), copy(file.getName()));
			}
		}
		return copies;
	}

	// The manifest still says version 1, so the same merge runs again from
	// the same base and comes to the same end.
	@Test
	public void cutOffAnywhereItRunsAgainToTheSameEnd() throws Exception {
		open();
		tune();
		LibraryUpdate.apply(files(), compare().take(), false);
		Map<String, String> end = copies();
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			open();
			tune();
			try {
				LibraryUpdate.apply(dying(n), compare().take(), false);
				killed = false;
			} catch (Killed e) {
				LibraryUpdate.Side take = compare().take();
				assertEquals("after " + n, Set.of(), take.lost());
				if (take.changes()) {
					LibraryUpdate.apply(files(), take, false);
				}
			}
			assertEquals("after " + n, end, copies());
		}
	}
}
