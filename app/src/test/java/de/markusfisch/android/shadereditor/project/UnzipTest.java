package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A ZIP opened like a folder: into a new one, whole or not at all, in
 * the app's own storage and in a provider's.
 */
public class UnzipTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final FakeDocuments documents = new FakeDocuments();
	private File staging;
	private File root;
	private File note;
	private ProjectStore own;
	private ProjectStore granted;

	@Before
	public void setUp() throws IOException {
		staging = new File(temp.getRoot(), "staging");
		note = new File(temp.getRoot(), "note");
		root = temp.newFolder("root");
		own = new DirectoryProjectFiles(root);
		granted = new SafProjectFiles(documents, documents.root.id, true);
	}

	private static byte[] tide() {
		return new Zips().add("Low tide/", "")
				.add("Low tide/main.frag", "main")
				.add("Low tide/lib/a.glsl", "a")
				.add("Low tide/ideas/", "")
				.add("__MACOSX/Low tide/._main.frag", "mac").end();
	}

	private Unzip unzip(byte[] zip, String file) {
		Unzip unzip = new Unzip(staging);
		assertNull(unzip.read(new ByteArrayInputStream(zip), file,
				"Untitled"));
		return unzip;
	}

	private String refusal(byte[] zip) {
		String problem = new Unzip(staging).read(
				new ByteArrayInputStream(zip), "a.zip", "Untitled");
		assertFalse(staging.exists());
		return problem;
	}

	private Unzip.Writing into(Unzip unzip, ProjectStore store, String in) {
		return unzip.into(store, in != null ? ProjectPath.of(in) : null,
				List.of(), () -> null, null,
				new Unzip.Unfinished(note, "key"));
	}

	private static Unzip.Result run(Unzip.Writing writing) {
		for (Unzip.Result result; ; ) {
			if ((result = writing.step()) != null) {
				return result;
			}
		}
	}

	// What store holds, by path; a folder with null.
	private static Map<String, String> all(ProjectStore store) {
		Map<String, String> all = new TreeMap<>();
		all(store, null, all);
		return all;
	}

	private static void all(ProjectStore store, ProjectPath folder,
			Map<String, String> all) {
		for (ProjectStore.Entry entry : ((ProjectStore.Entries)
				store.list(folder)).entries()) {
			ProjectPath path = ProjectPath.of(folder != null
					? folder + "/" + entry.name()
					: entry.name());
			if (entry.folder()) {
				all.put(path.toString(), null);
				all(store, path, all);
			} else {
				all.put(path.toString(), new String(((ProjectFiles.Content)
						store.read(path)).bytes(), StandardCharsets.UTF_8));
			}
		}
	}

	private static Map<String, String> with(Map<String, String> before,
			String... more) {
		Map<String, String> all = new TreeMap<>(before);
		for (int i = 0; i < more.length; i += 2) {
			all.put(more[i], more[i + 1]);
		}
		return all;
	}

	@Test
	public void theOneFolderAroundEverythingIsTheNewFolder() {
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			store.createFolder(ProjectPath.of("sea"));
			Unzip.Result result = run(into(unzip(tide(), "x.zip"), store,
					"sea"));
			assertEquals(new Unzip.Result(ProjectPath.of("sea/Low tide"),
					null, false), result);
			assertEquals(with(Map.of(), "sea", null, "sea/Low tide", null,
					"sea/Low tide/main.frag", "main",
					"sea/Low tide/lib", null, "sea/Low tide/lib/a.glsl", "a",
					"sea/Low tide/ideas", null), all(store));
			assertFalse(note.exists());
		}
	}

	@Test
	public void withoutOneItIsNamedAsTheZip() {
		byte[] zip = new Zips().add("a.frag", "a").add("b/c.png", "c").end();
		for (String[] name : new String[][]{{"Sea.ZIP", "Sea"},
				{"a:b.zip", "a_b"}, {"../x.zip", "_x"}, {".zip", "Untitled"},
				{null, "Untitled"}}) {
			assertEquals(name[1], run(into(unzip(zip, name[0]), own, null))
					.folder().toString());
			assertEquals("a", all(own).get(name[1] + "/a.frag"));
			own.delete(ProjectPath.of(name[1]));
		}
	}

	@Test
	public void nothingThatIsThereIsWrittenOver() {
		documents.foldsCase = true;
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			store.write(ProjectPath.of("low TIDE/main.frag"),
					"mine".getBytes(StandardCharsets.UTF_8), null);
			Map<String, String> before = all(store);
			Unzip unzip = unzip(tide(), "x.zip");
			assertEquals("Low tide 2", run(into(unzip, store, null))
					.folder().toString());
			Map<String, String> after = all(store);
			assertEquals("main", after.get("Low tide 2/main.frag"));
			after.keySet().removeIf(path -> path.startsWith("Low tide 2"));
			assertEquals(before, after);
		}
	}

	@Test
	public void aReservedNameIsNotTaken() {
		byte[] zip = new Zips().add("textures/a.frag", "a").end();
		assertEquals("textures 2", run(unzip(zip, "x.zip").into(own, null,
				List.of("textures"), () -> null, null,
				new Unzip.Unfinished(note, "key"))).folder().toString());
	}

	@Test
	public void theQualitiesGoToWhereTheFilesAre() {
		byte[] zip = new Zips().add(LibraryArchive.FACTS,
						"format\t1\nquality\t0.5\tInk/main.frag\n")
				.add("Ink/main.frag", "ink").add("Ink/b.frag", "b").end();
		Unzip.Result result = run(unzip(zip, "x.zip").into(own, null,
				List.of(), () -> null, kept -> {
					assertEquals(Map.of(ProjectPath.of("Ink/main.frag"), .5f,
							ProjectPath.of("Ink/b.frag"), 1f), kept);
					return false;
				}, new Unzip.Unfinished(note, "key")));
		assertTrue(result.unkept());
	}

	@Test
	public void whatIsNoProjectIsRefused() {
		assertEquals("there is no shader in it", refusal(new Zips()
				.add("holiday.jpg", "sea").end()));
		assertEquals("there is no shader in it", refusal(new Zips()
				.add("a/", "").end()));
		// A manifest alone is one, whatever it says.
		assertNull(new Unzip(staging).read(new ByteArrayInputStream(
				new Zips().add("shader-project.json", "?").end()), "a", "b"));
	}

	@Test
	public void whatAnImportRefusesIsRefused() {
		Zips zips = new Zips().add("a.frag", "a");
		assertTrue(refusal(zips.cut()).contains("cut off or damaged"));
		byte[] name = "b.frag".getBytes(StandardCharsets.UTF_8);
		assertTrue(refusal(new Zips().add(name, name, 0x801, 0, -1).end())
				.contains("cannot be read as a zip file"));
		assertTrue(refusal(new Zips().add("a.frag", "a")
				.add("../b.frag", "b").end()).contains("not a name inside"));
		assertTrue(refusal(new Zips().add("a.frag", "a")
				.add("A.frag", "b").end()).contains("differ only by case"));
	}

	@Test
	public void aFailureHalfwayLeavesNothingAndAnotherFolderCanBeChosen()
			throws IOException {
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			store.write(ProjectPath.of("mine.frag"), new byte[0], null);
			Map<String, String> before = all(store);
			Unzip unzip = unzip(tide(), "x.zip");
			// The last file cannot be copied.
			File last = new File(staging, "1");
			byte[] bytes = Files.readAllBytes(last.toPath());
			assertTrue(last.delete());
			Unzip.Result result = run(into(unzip, store, null));
			assertNull(result.folder());
			assertTrue(result.problem(), result.problem().startsWith(
					"Low tide/lib/a.glsl cannot be written: "));
			assertEquals(before, all(store));
			assertFalse(note.exists());

			Files.write(last.toPath(), bytes);
			assertEquals("Low tide", run(into(unzip, store, null)).folder()
					.toString());
			unzip.discard();
		}
	}

	@Test
	public void cancelledAtAnyStepItLeavesNothing() {
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			for (int steps = 0; steps < 4; ++steps) {
				Unzip unzip = unzip(tide(), "x.zip");
				Unzip.Writing writing = into(unzip, store, null);
				for (int i = 0; i < steps; ++i) {
					assertNull(writing.step());
				}
				unzip.cancel();
				assertEquals(new Unzip.Result(null, null, false),
						writing.step());
				assertEquals(Map.of(), all(store));
				assertFalse(note.exists());
				unzip.discard();
			}
		}
	}

	@Test
	public void cancelledWhileItIsReadItLeavesNothing() {
		Unzip unzip = new Unzip(staging);
		unzip.cancel();
		assertTrue(unzip.read(new ByteArrayInputStream(tide()), "x.zip", "u")
				.contains("cancelled"));
		assertFalse(staging.exists());
	}

	// The next process removes it, and only it, and only once.
	@Test
	public void whatAProcessThatEndedLeftIsRemoved() {
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			store.write(ProjectPath.of("Low tide/main.frag"),
					"mine".getBytes(StandardCharsets.UTF_8), null);
			Map<String, String> before = all(store);
			Unzip.Writing writing = into(unzip(tide(), "x.zip"), store, null);
			assertNull(writing.step());
			assertNull(writing.step());
			assertFalse(before.equals(all(store)));

			Unzip.Unfinished.sweep(note, key -> {
				assertEquals("key", key);
				return store;
			});
			assertEquals(before, all(store));
			assertFalse(note.exists());
			Unzip.Unfinished.sweep(note, key -> {
				throw new AssertionError();
			});
		}
	}

	// In one folder: nothing may look through it again for each file.
	@Test
	public void fiveThousandFilesTakeAFewCallsEach() throws IOException {
		int count = 5000;
		Zips zips = new Zips();
		for (int i = 0; i < count; ++i) {
			zips.add("big/" + i + ".frag", "" + i);
		}
		Unzip unzip = unzip(zips.end(), "x.zip");
		assertEquals(count, unzip.files());
		assertEquals("big", run(into(unzip, own, null)).folder().toString());
		assertEquals(count, new File(root, "big").list().length);
		assertArrayEquals("4999".getBytes(StandardCharsets.UTF_8),
				Files.readAllBytes(new File(root, "big/4999.frag").toPath()));

		assertEquals("big", run(into(unzip, granted, null)).folder()
				.toString());
		assertTrue("" + documents.calls.size(),
				documents.calls.size() < 3 * count + 20);
	}
}
