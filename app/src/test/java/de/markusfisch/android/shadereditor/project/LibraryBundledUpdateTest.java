package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.project.LibraryUpdate.State.CHANGES;
import static de.markusfisch.android.shadereditor.project.LibraryUpdate.State.GOES;
import static de.markusfisch.android.shadereditor.project.LibraryUpdate.State.KEPT;
import static de.markusfisch.android.shadereditor.project.LibraryUpdate.State.MERGED;
import static de.markusfisch.android.shadereditor.project.LibraryUpdate.State.NEW;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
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

import de.markusfisch.android.shadereditor.opengl.UniformTable;

// drag from version 1 to 2, with what the user did to their copy.
public class LibraryBundledUpdateTest {
	private static final long NOW = 9_000_000_000_000L;
	private static final ProjectPath COPY = ProjectPath.of("Sunset/lib/drag");

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private ProjectOnDisk disk;
	private File root;
	private WaitingUpdates updates;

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
		updates = new WaitingUpdates(new File("/updates"), new MemoryDisk());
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

	private ProjectStore files() {
		return WaitingUpdates.in(new DirectoryProjectFiles(root), updates);
	}

	private OpenProject.FolderTexts texts() {
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		return texts[0];
	}

	private LibraryUpdate.Compared compare() throws Exception {
		return compare(texts(), COPY);
	}

	private LibraryUpdate.Compared compare(OpenProject.FolderTexts texts,
			ProjectPath copy) throws Exception {
		return LibraryUpdate.comparePublished(files(), texts, copy,
				LibraryUpdate.published(SourceText.decode(
						((ProjectFiles.Content) texts.files().read(
								LibraryUpdate.manifestOf(copy))).bytes()),
						copy.getFileName()),
				LibraryAdding.Source.bundled(new DirectoryProjectFiles(
						new File(assets(), "libraries")), copy.getFileName()),
				null, new DirectoryProjectFiles(new File(assets(), "library-old")),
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
		LibraryUpdate.Compared compared = compare();
		LibraryUpdate.Side take = compared.take();
		assertNull(take.refused());
		assertEquals(Map.of("drag.frag", KEPT, "drag.glsl", CHANGES,
				"dragging.glsl", MERGED, "read.glsl", NEW), take.files());
		assertEquals(Set.of(), take.lost());
		UpdateLog applied = Applying.take(files(), compared, false);
		assertEquals(mine, copy("drag.frag"));
		assertEquals(now("drag.glsl"), copy("drag.glsl"));
		assertEquals(edit(now("dragging.glsl"), "-dt / 0.047", "-dt / 0.1"),
				copy("dragging.glsl"));
		assertEquals(now("read.glsl"), copy("read.glsl"));
		assertNull(Applying.undo(files(), applied, COPY));
		assertEquals(tuned, copy("dragging.glsl"));
		assertNull(copy("read.glsl"));
	}

	@Test
	public void aClashIsLeftToTheUser() throws Exception {
		open();
		put("dragging.glsl", edit(old("dragging.glsl"),
				"#include \"drag.glsl\"", "#include \"mine.glsl\""));
		LibraryUpdate.Compared compared = compare();
		LibraryUpdate.Side take = compared.take();
		assertTrue(take.isOpen());
		assertEquals("dragging.glsl", take.clashes().get(0).file());
		assertEquals(Set.of(), take.lost());
		String mine = copy("dragging.glsl");
		assertThrows(LibraryAdding.Refused.class, () ->
				Applying.take(files(), compared, false));
		assertEquals(mine, copy("dragging.glsl"));
	}

	@Test
	public void addedStaysAndDeletedStaysDeletedUnlessIncluded()
			throws Exception {
		open();
		put("mine.glsl", "float mine;\n");
		delete("LICENSE");
		// Unchanged in version 2, whose drag.glsl names it.
		delete("drag.frag");
		LibraryUpdate.Compared compared = compare();
		LibraryUpdate.Side take = compared.take();
		assertFalse(take.files().containsKey("LICENSE"));
		assertFalse(take.files().containsKey("mine.glsl"));
		assertEquals(NEW, take.files().get("drag.frag"));
		Applying.take(files(), compared, false);
		assertNull(copy("LICENSE"));
		assertEquals("float mine;\n", copy("mine.glsl"));
		assertEquals(now("drag.frag"), copy("drag.frag"));
	}

	@Test
	public void aFileChangedWhileTheSheetIsOpenIsNotLost() throws Exception {
		open();
		tune();
		LibraryUpdate.Compared compared = compare();
		put("drag.frag", "// later\n");
		try {
			Applying.take(files(), compared, false);
			fail();
		} catch (LibraryAdding.Refused e) {
			assertEquals("// later\n", copy("drag.frag"));
			assertEquals(old("drag.glsl"), copy("drag.glsl"));
		}
	}

	// What takes a sampler is used as it was: a call of it is nothing to warn
	// of, neither before nor after what both changed is decided.
	@Test
	public void aCallThatPassesASamplerIsChecked() throws Exception {
		open();
		File main = new File(root, "Sunset/main.frag");
		Files.write(main.toPath(), ("#version 300 es\n" +
				"precision mediump float;\n" +
				"#include <drag/drag.glsl>\n" +
				"#pragma se input \"lib/drag/drag.frag\"\n" +
				"uniform sampler2D drag;\n" +
				"out vec4 color;\n" +
				"void main() {\n" +
				"\tcolor = vec4(dragged(drag), 0.0, 1.0);\n" +
				"}\n").getBytes(StandardCharsets.UTF_8));
		put("drag.glsl", edit(old("drag.glsl"), "// Pixel `i` of the six.",
				"// Mine: pixel `i`."));
		OpenProject.FolderTexts texts = texts();
		LibraryUpdate.Compared compared = compare(texts, COPY);
		assertTrue(compared.take().isOpen());
		assertCalls(compared, texts);
		compared.half().write(files(), compared.take().clashes());
		Applying.save(files(), compared.half().merged("drag.glsl"),
				asset("libraries/drag/drag.glsl") + "// Mine.\n");
		texts = texts();
		compared = compare(texts, COPY);
		assertFalse(compared.take().isOpen());
		assertCalls(compared, texts);
	}

	private void assertCalls(LibraryUpdate.Compared compared,
			OpenProject.FolderTexts texts) {
		for (LibraryCalls.Call call : compared.looked(texts, texts.files(),
				UniformTable.builtins(), () -> true).take().calls().calls()) {
			assertEquals(call.name() + " " + call.lines(),
					LibraryCalls.Fate.FITS, call.fate());
		}
	}

	// Version 2 of sense calls gravity() senseGravity().
	@Test
	public void aFileThatStaysIsLookedAtAsACaller() throws Exception {
		File at = folder.newFolder();
		disk = new ProjectOnDisk(at, Long.MAX_VALUE,
				"Sunset/main.frag", "void main() {}\n",
				"Sunset/shader-project.json",
				"{\"libraries\": {\"sense\": \"shadereditor/sense@1\"}}\n",
				"Sunset/lib/sense/attitude.glsl",
				asset("library-old/sense/1/attitude.glsl"),
				"Sunset/lib/sense/attitude.frag",
				asset("library-old/sense/1/attitude.frag"),
				"Sunset/lib/sense/mine.frag",
				"precision highp float;\n#include \"attitude.glsl\"\n" +
						"void main() {\n" +
						"\tgl_FragColor = vec4(gravity(), 1.0);\n}\n");
		root = new File(at, "project");
		ProjectPath copy = ProjectPath.of("Sunset/lib/sense");
		OpenProject.FolderTexts texts = texts();
		LibraryCalls.Calls calls = compare(texts, copy).looked(texts,
				texts.files(), UniformTable.builtins(), () -> true).take()
				.calls();
		LibraryCalls.Call gone = calls.calls().get(0);
		assertEquals("gravity", gone.name());
		assertEquals(LibraryCalls.Fate.GONE, gone.fate());
		assertEquals(Map.of(ProjectPath.of("Sunset/lib/sense/mine.frag"),
				Set.of(4)), gone.lines());
	}

	// One whose name the library has in other case cannot lie beside it on
	// every storage.
	@Test
	public void aNameInOtherCaseMakesWayAndIsNamed() throws Exception {
		open();
		put("READ.glsl", "float mine;\n");
		assertTrue(new File(root, COPY + "/drag.frag").renameTo(
				new File(root, COPY + "/Drag.frag")));
		Map<String, String> before = copies();
		LibraryUpdate.Compared compared = compare();
		LibraryUpdate.Side take = compared.take();
		assertEquals(GOES, take.files().get("READ.glsl"));
		assertEquals(NEW, take.files().get("read.glsl"));
		assertEquals(Set.of("READ.glsl", "Drag.frag"), take.lost());
		UpdateLog applied = Applying.take(files(), compared, true);
		assertEquals(now("read.glsl"), copies().get("read.glsl"));
		assertEquals(now("drag.frag"), copies().get("drag.frag"));
		assertFalse(copies().containsKey("READ.glsl"));
		assertEquals("float mine;\n", new String(Files.readAllBytes(
				new File(root, take.keep() + "/READ.glsl").toPath()),
				StandardCharsets.UTF_8));
		assertNull(Applying.undo(files(), applied, COPY));
		assertEquals(before, copies());
	}

	// As Add ... of the line that includes it asks, in each version.
	@Test
	public void whatTheShaderNeedsOfAHalfFolderComesBack() throws Exception {
		for (String version : new String[]{"1", "2"}) {
			for (String left : new String[]{"LICENSE", "drag.frag",
					"drag.glsl", "read.glsl"}) {
				open();
				for (String file : new String[]{"LICENSE", "drag.frag",
						"drag.glsl", "dragging.glsl", "read.glsl"}) {
					File at = new File(root, COPY + "/" + file);
					if (!file.equals(left)) {
						at.delete();
					} else if (version.equals("2")) {
						put(file, now(file));
					}
				}
				Files.write(new File(root, "Sunset/shader-project.json")
						.toPath(), ("{\"libraries\": {\"drag\": " +
						"\"shadereditor/drag@" + version + "\"}}\n")
						.getBytes(StandardCharsets.UTF_8));
				LibraryUpdate.Compared compared = compare();
				if (compared.take().changes()) {
					Applying.take(files(), compared, false);
				}
				assertEquals(version + left, now("drag.glsl"),
						copy("drag.glsl"));
				assertEquals(version + left, now("read.glsl"),
						copy("read.glsl"));
			}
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

	@Test
	public void cutOffAnywhereItGoesOnToTheSameEnd() throws Exception {
		open();
		tune();
		Applying.take(files(), compare(), false);
		Map<String, String> end = copies();
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			open();
			tune();
			try {
				Applying.take(dying(n), compare(), false);
				killed = false;
			} catch (Killed e) {
				Applying.goOn(files(), COPY);
			}
			assertEquals("after " + n, end, copies());
		}
	}

	@Test
	public void lineEndsOfGitAreNoChangeOfTheUsers() throws Exception {
		open();
		put("drag.glsl", old("drag.glsl").replace("\n", "\r\n"));
		assertEquals(Set.of(), compare().yours());
	}
}
