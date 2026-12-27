package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.opengl.UniformTable;

// Copies of libraries the app brings that their user changed: an update, or
// its Undo, that is cut off anywhere, and what counts as changed.
public class LibraryUpdateCutTest {
	private static final class Killed extends Error {
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private String name;
	private File root;

	private static File assets() {
		return ExamplesTest.folder().getParentFile();
	}

	private static String read(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}

	private void write(String path, String text) throws IOException {
		File file = new File(root, path);
		assertTrue(file.getParentFile().isDirectory() ||
				file.getParentFile().mkdirs());
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private void manifest(int version) throws IOException {
		write("Sunset/shader-project.json", "{\"libraries\": {\"" + name +
				"\": \"shadereditor/" + name + "@" + version + "\"}}\n");
	}

	// A project with a copy of version of the library name.
	private void open(String name, int version) throws Exception {
		this.name = name;
		root = new File(folder.newFolder(), "project");
		write("Sunset/main.frag", "void main() {}\n");
		manifest(version);
		Map<String, byte[]> now = LibraryAdding.files(source(), source()
				.folder(), true, new long[]{1 << 24});
		for (Map.Entry<String, byte[]> file : BundledVersions.base(name,
				version, now, earlier()).entrySet()) {
			File at = new File(root, copy() + "/" + file.getKey());
			assertTrue(at.getParentFile().isDirectory() ||
					at.getParentFile().mkdirs());
			Files.write(at.toPath(), file.getValue());
		}
	}

	private ProjectPath copy() {
		return ProjectPath.of("Sunset/lib/" + name);
	}

	private LibraryAdding.Source source() {
		return LibraryAdding.Source.bundled(new DirectoryProjectFiles(
				new File(assets(), "libraries")), name);
	}

	private static ProjectStore earlier() {
		return new DirectoryProjectFiles(new File(assets(), "library-old"));
	}

	private void edit(String file, String from, String to)
			throws IOException {
		String text = read(new File(root, copy() + "/" + file));
		assertTrue(from, text.contains(from));
		write(copy() + "/" + file, text.replace(from, to));
	}

	private DirectoryProjectFiles files() {
		return new DirectoryProjectFiles(root);
	}

	private OpenProject.FolderTexts texts() throws IOException {
		ProjectOnDisk disk = new ProjectOnDisk(root.getParentFile());
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		return texts[0];
	}

	private LibraryUpdate.Compared compare(OpenProject.FolderTexts texts)
			throws Exception {
		return LibraryUpdate.comparePublished(files(), texts, copy(),
				LibraryUpdate.published(SourceText.decode(
						((ProjectFiles.Content) texts.files().read(
								LibraryUpdate.manifestOf(copy()))).bytes()),
						copy().getFileName()),
				source(), null, earlier(), 9_000_000_000_000L, "%s old");
	}

	private LibraryUpdate.Side take() throws Exception {
		LibraryUpdate.Side take = compare(texts()).take();
		assertNull(take.refused());
		return take;
	}

	private Map<String, String> all() throws IOException {
		Map<String, String> all = new TreeMap<>();
		for (File library : new File(root, "Sunset/lib").listFiles()) {
			for (File file : library.listFiles()) {
				if (!file.getName().startsWith(".")) {
					all.put(library.getName() + "/" + file.getName(),
							read(file));
				}
			}
		}
		return all;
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

	private interface Change {
		void make() throws Exception;
	}

	// Cut off at each change, an update, and one that goes on after its Undo
	// was cut off, comes to the end of one that is not; also where that is
	// cut off at each change, too.
	private void cutAnywhere(String name, int version, Change change)
			throws Exception {
		open(name, version);
		change.make();
		LibraryUpdate.apply(files(), take(), false);
		Map<String, String> end = all();
		assertEquals("only the manifest is missing", Map.of(),
				take().written());
		for (boolean undo : new boolean[]{false, true}) {
			boolean killed = true;
			for (int n = 0; killed; ++n) {
				boolean again = true;
				for (int m = 0; again && killed; ++m) {
					open(name, version);
					change.make();
					killed = cut(undo, n);
					String at = name + " undo " + undo + " after " + n + ", " +
							m;
					try {
						LibraryUpdate.apply(dying(m), take(), false);
						again = false;
					} catch (Killed e) {
						// Once more.
					}
					LibraryUpdate.Compared compared = compare(texts());
					LibraryUpdate.Side take = compared.take();
					assertEquals(at, Set.of(), take.lost() != null
							? take.lost() : compared.yours());
					LibraryUpdate.apply(files(), take, false);
					assertEquals(at, end, all());
				}
			}
		}
	}

	// Whether the update, or its Undo, was killed after n changes.
	private boolean cut(boolean undo, int n) throws Exception {
		try {
			LibraryUpdate.Applied applied = LibraryUpdate.apply(
					undo ? files() : dying(n), take(), false);
			if (undo) {
				manifest(BundledVersions.version(name));
				LibraryUpdate.named(files(), copy(), null,
				null);
				assertNull(applied.takeBack(dying(n)));
			}
			return false;
		} catch (Killed e) {
			return true;
		}
	}

	// Without its empty line, the lines that repeat lie otherwise.
	@Test
	public void whatWasMergedIsNotMergedTwice() throws Exception {
		cutAnywhere("text", 1, () -> edit("read.glsl", "}\n\n#endif\n",
				"}\n#endif\n"));
	}

	@Test
	public void aNewFileComesAndADeletedOneStaysAway() throws Exception {
		cutAnywhere("drag", 1, () -> {
			edit("drag.frag", "0.8)", "2.5)");
			assertTrue(new File(root, copy() + "/LICENSE").delete());
		});
	}

	@Test
	public void whatComesAlongIsFinishedToo() throws Exception {
		cutAnywhere("spectrum", 3, () -> write(copy() + "/mine.glsl",
				"float mine;\n"));
		// Its line in the manifest, too.
		assertEquals(Map.of("fft", "shadereditor/fft@2"), take().names());
		// Part of a file, as a storage that writes in place leaves it.
		manifest(3);
		LibraryUpdate.named(files(), copy(), null,
				null);
		write("Sunset/lib/fft/fft.glsl", "");
		LibraryUpdate.apply(files(), take(), false);
		assertTrue(all().get("fft/fft.glsl").contains("fftSteps"));
	}

	// Nothing was cut off: the user deleted it, and it stays so.
	@Test
	public void aFileDeletedFromANeededLibraryStaysDeleted()
			throws Exception {
		open("spectrum", 4);
		LibraryUpdate.apply(files(), take(), false);
		LibraryUpdate.named(files(), copy(), null,
				null);
		write("Sunset/shader-project.json", "{\"libraries\": {" +
				"\"spectrum\": \"shadereditor/spectrum@4\", " +
				"\"fft\": \"shadereditor/fft@2\"}}\n");
		assertTrue(compare(texts()).same());
		assertTrue(new File(root, "Sunset/lib/fft/LICENSE").delete());
		assertTrue(compare(texts()).same());
	}

	private void cutIn(String path, String whole) throws IOException {
		write(path, whole.substring(0, whole.length() / 2));
	}

	@Test
	public void aFileThatIsThereInPartIsNotTheUsers() throws Exception {
		open("drag", 1);
		edit("dragging.glsl", "-dt / 0.047", "-dt / 0.1");
		Map<String, String> mine = all();
		LibraryUpdate.apply(files(), take(), false);
		Map<String, String> end = all();
		// Not yet written, it is merged; written in part, the rest is gone.
		cutIn(copy() + "/drag.glsl", end.get("drag/drag.glsl"));
		write(copy() + "/dragging.glsl", mine.get("drag/dragging.glsl"));
		LibraryUpdate.Side take = take();
		assertEquals(Set.of(), take.lost());
		LibraryUpdate.apply(files(), take, false);
		assertEquals(end, all());
		cutIn(copy() + "/dragging.glsl", end.get("drag/dragging.glsl"));
		take = take();
		assertEquals(Set.of("dragging.glsl"), take.lost());
		// The next one is cut off before it comes to that file.
		try {
			LibraryUpdate.apply(dying(1), take, false);
			fail("not killed");
		} catch (Killed e) {
			LibraryUpdate.apply(files(), take(), false);
			assertEquals(now("drag/dragging.glsl"),
					all().get("drag/dragging.glsl"));
		}
	}

	private static String now(String file) throws IOException {
		return read(new File(assets(), "libraries/" + file));
	}

	@Test
	public void aMarkThatIsThereInPartIsNone() throws Exception {
		open("drag", 1);
		edit("drag.frag", "0.8)", "2.5)");
		LibraryUpdate.apply(files(), take(), false);
		Map<String, String> end = all();
		String mark = copy() + "/.updating";
		String text = read(new File(root, mark));
		for (int n = 0; n < text.length(); ++n) {
			write(mark, text.substring(0, n));
			LibraryUpdate.apply(files(), take(), false);
			assertEquals("of " + n, end, all());
		}
	}

	@Test
	public void anEmptyCopyThatWasCutOffStillTakesAll() throws Exception {
		for (int version = 1; version <= 2; ++version) {
			int is = version;
			cutAnywhere("drag", version, () -> {
				for (String file : all().keySet()) {
					assertTrue(new File(root, "Sunset/lib/" + file).delete());
				}
				manifest(is);
			});
			assertEquals(5, all().size());
		}
	}

	@Test
	public void anEmptyFileHasNothingOfTheUsers() throws Exception {
		open("drag", 2);
		Map<String, String> end = all();
		write(copy() + "/drag.glsl", "");
		LibraryUpdate.apply(files(), take(), false);
		assertEquals(end, all());
	}

	// The next version of the library may come before the mark went.
	@Test
	public void aMarkOfADoneUpdateSaysNothingLater() throws Exception {
		open("spectrum", 3);
		write(copy() + "/.updating", "shadereditor/spectrum@3\n" +
				"shadereditor/spectrum@2 shadereditor/spectrum@3\nend");
		assertNull(take().mark());
	}

	// It counts as changed by what the manifest says it is, name for name.
	@Test
	public void anotherTextOfTheLibraryIsTheUsersToo() throws Exception {
		open("noise", 1);
		String old = all().get("noise/noise.glsl");
		open("noise", 2);
		write(copy() + "/noise.glsl", old);
		LibraryUpdate.Compared compared = compare(texts());
		assertEquals(Set.of("noise.glsl"), compared.yours());
		assertTrue(compared.same());
		open("drag", 1);
		write(copy() + "/read.glsl", all().get("drag/drag.glsl"));
		compared = compare(texts());
		assertEquals("read.glsl", compared.take().clashes().get(0).file());
		assertEquals(Set.of("read.glsl"), compared.yours());
	}

	@Test
	public void aFolderWithTheNameOfTheMarkStays() throws Exception {
		open("drag", 2);
		write(copy() + "/.updating/mine.glsl", "float mine;\n");
		assertTrue(compare(texts()).same());
		assertEquals("float mine;\n", read(new File(root, copy() +
				"/.updating/mine.glsl")));
	}

	// Version 2 of sense calls gravity() senseGravity().
	@Test
	public void whatTheUsersLinesInAMergedFileMissIsTold() throws Exception {
		open("sense", 1);
		String text = read(new File(root, copy() + "/attitude.glsl"));
		int end = text.lastIndexOf("#endif");
		write(copy() + "/attitude.glsl", text.substring(0, end) +
				"highp vec3 down() { return -gravity(); }\n" +
				text.substring(end));
		write("Sunset/main.frag", "precision highp float;\n" +
				"#include <sense/attitude.glsl>\nvoid main() {\n" +
				"\tgl_FragColor = vec4(down(), 1.0);\n}\n");
		OpenProject.FolderTexts texts = texts();
		LibraryUpdate.Side take = compare(texts).looked(texts, texts.files(),
				UniformTable.builtins(), () -> true).take();
		assertEquals(LibraryUpdate.State.MERGED,
				take.files().get("attitude.glsl"));
		LibraryCalls.Call gone = take.calls().calls().get(0);
		assertEquals("gravity", gone.name());
		assertEquals(LibraryCalls.Fate.GONE, gone.fate());
		assertEquals(Set.of(ProjectPath.of(copy() + "/attitude.glsl")),
				gone.lines().keySet());
	}

	@Test
	public void undoKeepsAFolderThatWasThereEmpty() throws Exception {
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			open("spectrum", 3);
			File fft = new File(root, "Sunset/lib/fft");
			assertTrue(fft.mkdirs());
			LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
					take(), false);
			try {
				assertNull(applied.takeBack(dying(n)));
				killed = false;
			} catch (Killed e) {
				// Where it was is what matters.
			}
			assertTrue("after " + n, fft.isDirectory());
		}
		assertEquals(0, new File(root, "Sunset/lib/fft").list().length);
	}

	// The manifest still names the version from before the folder went.
	@Test
	public void aNeededLibraryWithAnOldLineIsFinished() throws Exception {
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			open("spectrum", 3);
			write("Sunset/shader-project.json", "{\"libraries\": {" +
					"\"spectrum\": \"shadereditor/spectrum@3\", " +
					"\"fft\": \"shadereditor/fft@1\"}}\n");
			killed = cut(false, n);
			LibraryUpdate.Side take = take();
			LibraryUpdate.apply(files(), take, false);
			assertEquals("after " + n, now("fft/fft.glsl"),
					all().get("fft/fft.glsl"));
			assertEquals("after " + n, "shadereditor/fft@2",
					take.names().get("fft"));
		}
	}

	private void withOldFft() throws Exception {
		open("spectrum", 3);
		lines(3, 1);
	}

	// So it is where the Undo was cut off.
	@Test
	public void aNeededLibraryIsFinishedAfterACutUndo() throws Exception {
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			withOldFft();
			LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
					take(), false);
			try {
				assertNull(applied.takeBack(dying(n)));
				killed = false;
			} catch (Killed e) {
				// Once more, below.
			}
			LibraryUpdate.Side take = take();
			LibraryUpdate.apply(files(), take, false);
			assertEquals("after " + n, now("fft/fft.glsl"),
					all().get("fft/fft.glsl"));
			assertEquals("after " + n, "shadereditor/fft@2",
					take.names().get("fft"));
			assertEquals(List.of(), List.of(new File(root, "Sunset/lib/fft")
					.list((at, name) -> name.startsWith("."))));
		}
	}

	// An Undo that the storage refused is asked for again.
	@Test
	public void anUndoThatFailedGoesOn() throws Exception {
		for (int n = 0; n < 6; ++n) {
			withOldFft();
			Map<String, String> before = all();
			LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
					take(), false);
			applied.takeBack(refusing(n));
			assertNull("after " + n, applied.takeBack(files()));
			applied.named(files());
			assertEquals("after " + n, before, all());
			assertTrue(!new File(root, "Sunset/lib/fft").exists());
		}
	}

	// A store that refuses the change after left more, and all that follow.
	private ProjectStore refusing(int left) {
		int[] changes = {left};
		ProjectStore files = files();
		return (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, arguments) ->
						(method.getName().equals("write") ||
								method.getName().equals("delete")) &&
								changes[0]-- <= 0
								? new ProjectStore.Refused(
								ProjectStore.Refusal.FAILED, "full")
								: method.invoke(files, arguments));
	}

	private void lines(int spectrum, int fft) throws IOException {
		write("Sunset/shader-project.json", "{\"libraries\": {" +
				"\"spectrum\": \"shadereditor/spectrum@" + spectrum +
				"\", \"fft\": \"shadereditor/fft@" + fft + "\"}}\n");
	}

	private boolean hasMark(String library) {
		return new File(root, "Sunset/lib/" + library + "/.updating").exists();
	}

	// The manifest says the new versions until the Undo is done.
	@Test
	public void noMarkIsLeftAfterACutUndo() throws Exception {
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			withOldFft();
			LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
					take(), false);
			lines(4, 2);
			LibraryUpdate.named(files(), copy(), null, null);
			try {
				assertNull(applied.takeBack(dying(n)));
				killed = false;
			} catch (Killed e) {
				LibraryUpdate.apply(files(), take(), false);
				LibraryUpdate.named(files(), copy(), null, null);
				take();
				assertEquals(now("fft/fft.glsl"), all().get("fft/fft.glsl"));
				assertTrue("after " + n, !hasMark("fft") &&
						!hasMark("spectrum"));
			}
		}
	}

	// Refused halfway, and one file cannot be taken back.
	@Test
	public void whatCouldNotBePutBackIsFinished() throws Exception {
		int halves = 0;
		for (int n = 0; n < 9; ++n) {
			withOldFft();
			int[] writes = {n};
			ProjectStore files = files();
			ProjectStore refusing = (ProjectStore) Proxy.newProxyInstance(
					getClass().getClassLoader(),
					new Class<?>[]{ProjectStore.class},
					(proxy, method, arguments) ->
							method.getName().equals("write") &&
									writes[0]-- <= 0 ||
									method.getName().equals("delete") &&
											arguments[0].toString().endsWith(
													"LICENSE")
									? new ProjectStore.Refused(
									ProjectStore.Refusal.FAILED, "no")
									: method.invoke(files, arguments));
			try {
				LibraryUpdate.apply(refusing, take(), false);
			} catch (LibraryUpdate.Half e) {
				++halves;
				LibraryUpdate.apply(files(), take(), false);
				assertEquals("after " + n, now("fft/fft.glsl"),
						all().get("fft/fft.glsl"));
			} catch (LibraryAdding.Refused e) {
				// All was put back.
			}
		}
		assertTrue(halves > 0);
	}

	// At the retry the site has a newer one of what comes along.
	@Test
	public void aMarkOfAnotherVersionIsNotInTheWay() throws Exception {
		withOldFft();
		write("Sunset/lib/fft/.updating", "shadereditor/fft@9\nneeded");
		cut(false, 1);
		LibraryUpdate.apply(files(), take(), false);
		assertEquals(now("fft/fft.glsl"), all().get("fft/fft.glsl"));
		assertTrue(!hasMark("fft"));
	}

	// What tells of an update of its own that was cut off is still wanted.
	@Test
	public void aNeededLibraryKeepsTheMarkOfItsOwnUpdate() throws Exception {
		for (String mark : List.of("shadereditor/fft@2\n", "", "\n" +
				"shadereditor/fft@1 shadereditor/fft@2\nend")) {
			for (boolean cut : new boolean[]{false, true}) {
				withOldFft();
				LibraryUpdate.apply(files(), take(), false);
				lines(3, 2);
				write("Sunset/lib/fft/.updating", mark);
				if (cut) {
					cut(false, 1);
				}
				LibraryUpdate.apply(files(), take(), false);
				take();
				assertEquals(mark, read(new File(root,
						"Sunset/lib/fft/.updating")));
			}
		}
	}

	// An older version that begins as the new one does is no half of it.
	@Test
	public void anOlderOneThatWasThereStaysAfterACut() throws Exception {
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			withOldFft();
			String old = now("fft/fft.glsl").substring(0, 40);
			write("Sunset/lib/fft/fft.glsl", old);
			assertEquals(1, take().older().size());
			killed = cut(false, n);
			LibraryUpdate.Side take = take();
			assertEquals("after " + n, List.of(), take.needed());
			assertEquals("after " + n, 1, take.older().size());
			LibraryUpdate.apply(files(), take, false);
			assertEquals("after " + n, old, all().get("fft/fft.glsl"));
		}
	}

	// Cut off, it holds what goes beside what came: one more than is read.
	@Test
	public void aFullLibraryThatWasCutOffIsFinished() throws Exception {
		name = "glow";
		root = new File(folder.newFolder(), "project");
		write("Sunset/main.frag", "void main() {}\n");
		write("Sunset/shader-project.json",
				"{\"libraries\": {\"glow\": \"mira/glow@1\"}}\n");
		for (String at : List.of("base/glow", "new/glow", copy().toString())) {
			write(at + "/glow.glsl", "float glow;\n");
			write(at + (at.startsWith("new") ? "/next.glsl" : "/prev.glsl"),
					"float a;\n");
		}
		int most = ZipProjectFiles.LIMITS.entries();
		for (int i = 2; i < most; ++i) {
			write(copy() + "/mine" + i + ".glsl", "float mine" + i + ";\n");
		}
		try {
			LibraryUpdate.apply(dying(2), community(), false);
			fail("not cut off");
		} catch (Killed e) {
			assertEquals(most + 1, all().size());
		}
		LibraryUpdate.apply(files(), community(), false);
		assertEquals(most, new File(root, copy().toString()).list(
				(at, name) -> !name.startsWith(".")).length);
	}

	private LibraryUpdate.Side community() throws Exception {
		LibraryUpdate.Side take = LibraryUpdate.comparePublished(files(),
				new OpenProject.FolderTexts(Map.of(), Map.of(), List.of(),
						null, files()), copy(), "mira/glow@1", glow("new", 2),
				glow("base", 1), null, 9_000_000_000_000L, "%s old").take();
		assertNull(take.refused());
		return take;
	}

	private LibraryAdding.Source glow(String at, int version) {
		return new LibraryAdding.Source(files(), ProjectPath.of(at + "/glow"),
				"glow", "mira/glow@" + version, false, Set.of());
	}

	@Test
	public void aMergeThatHoldsMoreThanIsReadIsRefused() throws Exception {
		open("drag", 1);
		int most = ZipProjectFiles.LIMITS.entries();
		for (int i = all().size(); i < most; ++i) {
			write(copy() + "/mine" + i + ".glsl", "float mine" + i + ";\n");
		}
		Map<String, String> before = all();
		try {
			compare(texts());
			fail("not refused");
		} catch (LibraryAdding.Refused e) {
			assertEquals(Said.Kind.TOO_MANY_FILES, e.said().kind());
		}
		assertEquals(before, all());
	}

	private LibraryCalls.Calls merged(String was, String is)
			throws Exception {
		root = new File(folder.newFolder(), "project");
		write("Sunset/lib/a/a.glsl", was);
		write("Sunset/main.frag", "#include <a/a.glsl>\nvoid main() {}\n");
		OpenProject.FolderTexts texts = texts();
		ProjectPath at = ProjectPath.of("Sunset/lib/a/a.glsl");
		return LibraryCalls.of(texts, texts.files(), ProjectPath.of(
				"Sunset/lib/a"), Set.of(at), Set.of(at), Map.of(at,
				is.getBytes(StandardCharsets.UTF_8)), UniformTable.builtins(),
				() -> true);
	}

	// What the merge made of a file of the user's: two of one function, or
	// a call that the new one does not take.
	@Test
	public void aMergedFileIsLookedInto() throws Exception {
		String f = "float f(float x) {\n\treturn x;\n}\n";
		LibraryCalls.Calls two = merged(f, f + "float g() {\n\treturn 1.0;" +
				"\n}\nfloat f(float y) {\n\treturn y;\n}\n");
		assertEquals(LibraryCalls.Fate.TWICE, two.calls().get(0).fate());
		assertEquals("f", two.calls().get(0).name());
		assertTrue(two.calls().get(0).lines().values().iterator().next()
				.contains(1));
		String caller = "float g() {\n\treturn f(1.0);\n}\n";
		LibraryCalls.Calls changed = merged(f + caller,
				"float f(vec2 x) {\n\treturn x.x;\n}\n" + caller);
		assertEquals(LibraryCalls.Fate.CHANGED,
				changed.calls().get(0).fate());
		assertEquals(Set.of(5), changed.calls().get(0).lines().values()
				.iterator().next());
		// One that was changed with it, and other forms beside, are fine.
		assertEquals(List.of(), merged(f + caller, "float f(vec2 x) {\n" +
				"\treturn x.x;\n}\nfloat g() {\n\treturn f(vec2(1.0));\n}\n")
				.calls());
		assertEquals(List.of(), merged(f + caller, f + "float f(vec2 x) {" +
				"\n\treturn x.x;\n}\n" + caller).calls());
		// One in each branch of a condition.
		assertEquals(List.of(), merged(f, "#ifdef GL_ES\n" + f + "#else\n" + f +
				"#endif\n").calls());
		// A prototype and its body.
		assertEquals(List.of(), merged(f, "float f(float x);\n" + f).calls());
	}

}
