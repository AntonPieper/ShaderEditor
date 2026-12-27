package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

// An update of a library whose user and new version changed the same places,
// from the first conflict to its Undo, cut off anywhere.
public class HalfUpdateTest {
	private static final ProjectPath COPY = ProjectPath.of("Sunset/lib/glow");
	private static final String HIDDEN = "Sunset/lib/.glow";
	private static final String BOTH = "(?s)<<<<<<< [^\n]*\n(.*?)=======\n" +
			"(.*?)>>>>>>> [^\n]*\n";

	private static final class Killed extends Error {
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private File root;
	private File site;
	// How many changes are left until the app is killed, or no space.
	private int left = Integer.MAX_VALUE;
	private boolean full;
	// Of a folder picked, which is no folder of files.
	private FakeDocuments documents;

	@Before
	public void open() throws IOException {
		root = new File(folder.newFolder(), "project");
		documents = documents != null ? new FakeDocuments() : null;
		site = folder.newFolder();
		for (int version = 1; version <= 3; ++version) {
			String of = version == 1 ? "" : " of" + version;
			write(site, version + "/glow/glow.glsl", "a" + of +
					"\nsame\nsame\nb" + of + "\nend\n");
			write(site, version + "/glow/more.glsl", "more" + of + "\n");
			write(site, version + "/glow/calm.glsl", "calm" + of + "\n");
			write(site, version + "/glow/lib/deep/deep.glsl", "deep\n");
			if (version == 1) {
				write(site, "1/glow/gone.glsl", "gone\n");
			}
		}
		write("Sunset/main.frag", "void main() {}\n");
		manifest(1);
		for (Map.Entry<String, String> file :
				read(new File(site, "1/glow")).entrySet()) {
			if (!file.getKey().startsWith("lib/")) {
				write(COPY + "/" + file.getKey(), file.getValue());
			}
		}
		write(COPY + "/glow.glsl", "a mine\nsame\nsame\nb mine\nend\n");
		write(COPY + "/more.glsl", "more mine\n");
		write(COPY + "/gone.glsl", "gone mine\n");
	}

	private static void write(File in, String path, String text)
			throws IOException {
		File file = new File(in, path);
		assertTrue(file.getParentFile().isDirectory() ||
				file.getParentFile().mkdirs());
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private void write(String path, String text) throws IOException {
		if (documents == null) {
			write(root, path, text);
			return;
		}
		String in = path.substring(0, path.lastIndexOf('/'));
		for (FakeDocuments.Node node :
				documents.children(documents.folder(in))) {
			if (path.equals(in + "/" + node.name)) {
				documents.nodes.remove(node.id);
			}
		}
		documents.put(path, text);
	}

	private static Map<String, String> read(File folder) throws IOException {
		Map<String, String> all = new TreeMap<>();
		if (folder.isDirectory()) {
			for (File file : folder.listFiles()) {
				if (file.isDirectory()) {
					for (Map.Entry<String, String> one :
							read(file).entrySet()) {
						all.put(file.getName() + "/" + one.getKey(),
								one.getValue());
					}
				} else {
					all.put(file.getName(), new String(Files.readAllBytes(
							file.toPath()), StandardCharsets.UTF_8));
				}
			}
		}
		return all;
	}

	private Map<String, String> read(String path) throws IOException {
		return documents == null ? read(new File(root, path))
				: read(documents.folder(path));
	}

	private Map<String, String> read(FakeDocuments.Node folder) {
		Map<String, String> all = new TreeMap<>();
		for (FakeDocuments.Node node : documents.children(folder)) {
			if (node.folder) {
				for (Map.Entry<String, String> one : read(node).entrySet()) {
					all.put(node.name + "/" + one.getKey(), one.getValue());
				}
			} else {
				all.put(node.name, documents.text(node));
			}
		}
		return all;
	}

	private Map<String, String> copy() throws IOException {
		Map<String, String> all = read(COPY.toString());
		all.remove(".updating");
		return all;
	}

	private Map<String, String> hidden() throws IOException {
		return read(HIDDEN);
	}

	private void manifest(int version) throws IOException {
		write("Sunset/shader-project.json", "{\"libraries\": {\"glow\": " +
				"\"mira/glow@" + version + "\"}}\n");
	}

	// The folder, with the kill or the full disk that is to come.
	private ProjectStore files() {
		ProjectStore files = documents == null
				? new DirectoryProjectFiles(root)
				: new SafProjectFiles(documents, documents.root.id, true);
		return (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, arguments) -> {
					boolean writes = method.getName().equals("write");
					if ((writes || method.getName().equals("delete")) &&
							left-- <= 0) {
						if (!full) {
							throw new Killed();
						} else if (writes) {
							return new ProjectStore.Refused(
									ProjectStore.Refusal.FAILED, "full");
						}
					}
					try {
						return method.invoke(files, arguments);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
				});
	}

	private LibraryAdding.Source site(int version) {
		return new LibraryAdding.Source(new DirectoryProjectFiles(
				new File(site, "" + version)), ProjectPath.of("glow"), "glow",
				"mira/glow@" + version, false, Set.of());
	}

	private OpenProject.FolderTexts texts() throws IOException {
		if (documents != null) {
			root = new File(folder.newFolder(), "project");
			for (Map.Entry<String, String> file :
					read(documents.root).entrySet()) {
				write(root, file.getKey(), file.getValue());
			}
		}
		ProjectOnDisk disk = new ProjectOnDisk(root.getParentFile());
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		return texts[0];
	}

	private LibraryUpdate.Published published() throws Exception {
		try {
			LibraryUpdate.compare(files(), texts(), COPY, null, 0, "%s old");
			throw new AssertionError("not published");
		} catch (LibraryUpdate.Published e) {
			return e;
		}
	}

	// As the app does it: one that waits needs no site.
	private LibraryUpdate.Compared compare(int newest) throws Exception {
		LibraryUpdate.Published published = published();
		assertFalse(published.stale);
		LibraryUpdate.Compared compared = LibraryUpdate.comparePublished(
				files(), texts(), COPY, published.value,
				published.half != null ? published.half.source
						: site(published.to > 0 ? published.to : newest),
				published.half != null ? null : site(published.base), null,
				9_000_000_000_000L, "%s old");
		assertNull(compared.take().refused());
		return compared;
	}

	private static Set<String> open(LibraryUpdate.Compared compared) {
		Set<String> open = new TreeSet<>();
		for (HalfUpdate.Clash clash : compared.take().clashes()) {
			if (clash.open() > 0) {
				open.add(clash.file());
			}
		}
		return open;
	}

	private void save(ProjectPath path, String text) throws Exception {
		LibraryUpdate.write(files(), path, text.getBytes(
				StandardCharsets.UTF_8), ProjectPath.of("Sunset"), Set.of());
	}

	// Decide all that is open, both sides of each conflict, and each once.
	private void decide(int newest, Set<String> decided) throws Exception {
		while (true) {
			LibraryUpdate.Compared compared = compare(newest);
			Set<String> open = open(compared);
			for (String file : decided) {
				assertFalse(file + " is asked for again",
						open.contains(file));
			}
			if (open.isEmpty()) {
				return;
			}
			compared.half().write(files(), compared.take().clashes());
			for (HalfUpdate.Clash clash : compared.take().clashes()) {
				if (clash.open() > 0) {
					if (clash.isText()) {
						save(compared.half().merged(clash.file()),
								hidden().get("glow/" + clash.file())
										.replaceAll(BOTH, "$1$2"));
					} else {
						HalfUpdate.choose(files(), COPY, clash.file(),
								clash.yours(), HalfUpdate.Choice.YOURS);
					}
					decided.add(clash.file());
					break;
				}
			}
		}
	}

	private LibraryUpdate.Applied finish(int newest) throws Exception {
		LibraryUpdate.Compared compared = compare(newest);
		LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
				compared.take(), false);
		String version = compared.published();
		if (left-- <= 0) {
			throw new Killed();
		}
		manifest(LibraryAdding.version(version));
		LibraryUpdate.named(files(), COPY, version, applied);
		return applied;
	}

	private static final Map<String, String> END = Map.of(
			"glow.glsl", "a mine\na of2\nsame\nsame\nb mine\nb of2\nend\n",
			"more.glsl", "more mine\nmore of2\n",
			"calm.glsl", "calm of2\n",
			"gone.glsl", "gone mine\n");

	@Test
	public void whatBothChangedIsDecidedAndThenAllIsWrittenAtOnce()
			throws Exception {
		Map<String, String> before = copy();
		LibraryUpdate.Compared compared = compare(2);
		assertEquals(Set.of("glow.glsl", "more.glsl", "gone.glsl"),
				open(compared));
		assertEquals(Set.of(), compared.take().lost());
		assertEquals("nothing is begun by looking", Map.of(), hidden());
		try {
			LibraryUpdate.apply(files(), compared.take(), false);
			fail("applied while open");
		} catch (LibraryAdding.Refused e) {
			assertEquals(before, copy());
		}
		decide(2, new TreeSet<>());
		assertEquals("nothing changes until the end", before, copy());
		assertEquals("*\n", hidden().get(".gitignore"));
		finish(2);
		assertEquals(END, copy());
		assertEquals(Map.of(), hidden());
		assertFalse(new File(root, HIDDEN).exists());
	}

	@Test
	public void theMarksSayWhereInTheBaseTheirLinesWere() throws Exception {
		LibraryUpdate.Compared compared = compare(2);
		compared.half().write(files(), compared.take().clashes());
		assertEquals("<<<<<<< 0,1\na mine\n=======\na of2\n" +
				">>>>>>> mira/glow@2\nsame\nsame\n<<<<<<< 3,1\nb mine\n" +
				"=======\nb of2\n>>>>>>> mira/glow@2\nend\n",
				hidden().get("glow/glow.glsl"));
		HalfUpdate.Shown shown = HalfUpdate.shown(files(),
				ProjectPath.of(HIDDEN + "/glow/glow.glsl"));
		assertEquals(hidden().get("glow/glow.glsl"), shown.marked());
		assertEquals(ProjectPath.of(HIDDEN + "/glow/more.glsl"),
				shown.next());
		assertEquals(2, shown.version());
	}

	// Killed after each change, and the next time after some more of them.
	@Test
	public void aKillLosesNoDecisionAndLeavesNoHalfLibrary()
			throws Exception {
		killAnywhere();
	}

	@Test
	public void aKillLosesNothingInAFolderPicked() throws Exception {
		documents = new FakeDocuments();
		open();
		killAnywhere();
	}

	private void killAnywhere() throws Exception {
		Map<String, String> before = copy();
		for (int first : new int[]{0, 2}) {
			boolean killed = true;
			for (int n = first; killed; ++n) {
				open();
				Set<String> decided = new TreeSet<>();
				killed = false;
				for (int more = n; ; more += 1 + first) {
					left = more;
					try {
						decide(2, decided);
						finish(2);
						break;
					} catch (Killed e) {
						killed = true;
						left = Integer.MAX_VALUE;
						// A version that came since changes nothing.
						assertTrue("after " + n, copy().equals(before) ||
								read(COPY.toString())
										.containsKey(".updating") || copy().equals(END));
					}
				}
				left = Integer.MAX_VALUE;
				LibraryUpdate.Published now = published();
				assertEquals("mira/glow@2", now.value);
				assertNull(now.half);
				assertEquals("after " + n, END, copy());
				assertEquals("after " + n, Map.of(), hidden());
			}
		}
	}

	@Test
	public void itsUndoBringsTheDecisionsBackWhereverItIsCutOff()
			throws Exception {
		Map<String, String> before = copy();
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			open();
			Set<String> decided = new TreeSet<>();
			decide(2, decided);
			Map<String, String> waits = hidden();
			LibraryUpdate.Applied applied = finish(2);
			left = n;
			try {
				assertNull(applied.takeBack(files()));
				killed = false;
			} catch (Killed e) {
				killed = true;
			}
			left = Integer.MAX_VALUE;
			if (!killed) {
				manifest(1);
				applied.named(files());
				assertEquals(before, copy());
				assertEquals(waits, hidden());
			}
			decide(2, decided);
			LibraryUpdate.Compared compared = compare(2);
			if (!compared.same() || !compared.published().equals(
					compared.was())) {
				finish(2);
			}
			assertEquals("after " + n, END, copy());
		}
	}

	@Test
	public void aFileChangedMeanwhileIsMergedAgainAndTheRestStays()
			throws Exception {
		decide(2, new TreeSet<>());
		// Beside what was decided, over it, away, and new.
		write(COPY + "/glow.glsl",
				"a mine\nsame\nsame\nb mine\nend\nnew\n");
		assertEquals(Set.of(), open(compare(3)));
		write(COPY + "/more.glsl", "more other\n");
		assertEquals(Set.of("more.glsl"), open(compare(3)));
		write(COPY + "/gone.glsl", "gone other\n");
		assertEquals(Set.of("more.glsl", "gone.glsl"), open(compare(3)));
		assertTrue(new File(root, COPY + "/gone.glsl").delete());
		assertTrue(new File(root, COPY + "/more.glsl").delete());
		write(COPY + "/mine.glsl", "mine\n");
		assertEquals(Set.of(), open(compare(3)));
		finish(3);
		Map<String, String> end = new TreeMap<>(END);
		end.put("glow.glsl", end.get("glow.glsl") + "new\n");
		end.put("more.glsl", "more of2\n");
		end.put("mine.glsl", "mine\n");
		end.remove("gone.glsl");
		assertEquals(end, copy());
		assertEquals(Map.of(), hidden());
	}

	// Away and brought again, and in a project of another name.
	@Test
	public void theLibraryOrItsProjectGoesWhileAnUpdateWaits()
			throws Exception {
		decide(2, new TreeSet<>());
		Map<String, String> was = copy();
		File lib = new File(root, COPY.toString());
		File away = new File(root, "away");
		assertTrue(lib.renameTo(away));
		Map<String, String> waits = hidden();
		try {
			compare(2);
			fail("compared with nothing");
		} catch (LibraryAdding.Refused e) {
			assertEquals(waits, hidden());
		}
		assertTrue(away.renameTo(lib));
		assertEquals(was, copy());
		assertEquals(Set.of(), open(compare(2)));
		assertTrue(new File(root, "Sunset").renameTo(
				new File(root, "Dawn")));
		assertTrue(HalfUpdate.waits(files(), ProjectPath.of("Dawn/lib/glow")));
		assertNotNull(HalfUpdate.shown(files(),
				ProjectPath.of("Dawn/lib/.glow/glow/glow.glsl")));
		// Added anew in the version it waited for.
		open();
		decide(2, new TreeSet<>());
		assertTrue(new File(root, COPY.toString()).renameTo(
				new File(root, "away")));
		write(COPY + "/glow.glsl", "a of2\n");
		manifest(2);
		assertTrue(published().stale);
		assertEquals(waits, hidden());
	}

	@Test
	public void whatWaitsIsInNoZipAndNoListOfFiles() throws Exception {
		write("Sunset/main.frag", "#include <glow/glow.glsl>\n" +
				"void main() {}\n");
		LibraryUpdate.Compared compared = compare(2);
		compared.half().write(files(), compared.take().clashes());
		ShareList list = ShareList.of(files(), ProjectPath.of("Sunset"),
				null, null, Set.of(), (files, entry) -> OwnNumbers.NONE,
				BuiltinNames.ALL);
		for (List<ShareList.Line> lines :
				List.of(list.needs(), list.others())) {
			for (ShareList.Line line : lines) {
				assertFalse(line.files().toString(),
						line.files().toString().contains(".glow"));
			}
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertEquals("main, the manifest and the library's four", 6,
				LibraryExport.write(new DirectoryProjectFiles(root),
						new LibrarySettings(
						folder.newFile()).read(), "1", 0,
						LibraryArchive.Limits.DEFAULT, out).files());
		// As the upload, and the ZIP of what is needed.
		Map<String, byte[]> whole = new TreeMap<>();
		Sharing.add(files(), ProjectPath.of("Sunset"), whole,
				new ArrayList<>(), Integer.MAX_VALUE, null);
		assertEquals(6, whole.size());
		String searched = texts().texts().keySet().toString();
		assertTrue(searched, searched.contains("lib/glow/glow.glsl"));
		assertFalse(searched, searched.contains(".glow"));
	}

	@Test
	public void aNewerVersionChangesNothingInOneThatWaits() throws Exception {
		LibraryUpdate.Compared compared = compare(2);
		compared.half().write(files(), compared.take().clashes());
		for (File file : new File(site, "1/glow").listFiles()) {
			assertTrue(file.isDirectory() || file.delete());
		}
		assertEquals("mira/glow@2", compare(3).published());
	}

	@Test
	public void oneOfAnotherVersionIsNotGoneOnWith() throws Exception {
		LibraryUpdate.Compared compared = compare(2);
		compared.half().write(files(), compared.take().clashes());
		manifest(3);
		assertTrue(published().stale);
		HalfUpdate.abort(files(), COPY);
		assertEquals(Map.of(), hidden());
		assertNull(published().half);
	}

	@Test
	public void aFolderOfTheUsersStaysAsItIs() throws Exception {
		for (String text : new String[]{"This is mine, and longer than the " +
				"first bytes of any ZIP that the app writes.\n", "mine\n"})
		for (String file : new String[]{"note.txt", ".gitignore",
				".update.zip"}) {
			open();
			write(HIDDEN + "/" + file, text);
			Map<String, String> theirs = hidden();
			LibraryUpdate.Compared compared = compare(2);
			try {
				compared.half().write(files(), compared.take().clashes());
				fail("written beside " + file);
			} catch (LibraryAdding.Refused e) {
				assertEquals(theirs, hidden());
			}
			HalfUpdate.abort(files(), COPY);
			assertEquals(theirs, hidden());
		}
	}

	@Test
	public void withoutSpaceNothingIsBegun() throws Exception {
		Map<String, String> before = copy();
		full = true;
		boolean refused = true;
		for (int n = 0; refused; ++n) {
			left = Integer.MAX_VALUE;
			LibraryUpdate.Compared compared = compare(2);
			left = n;
			try {
				compared.half().write(files(), compared.take().clashes());
				refused = false;
			} catch (LibraryAdding.Refused e) {
				assertEquals("after " + n, Map.of(), hidden());
			}
			assertEquals(before, copy());
		}
		left = Integer.MAX_VALUE;
		assertEquals(3, open(compare(2)).size());
	}

	@Test
	public void aFileWithMarksOfItsOwnIsSettledOnlyByItsUser()
			throws Exception {
		String marks = "<<<<<<< x\n1\n=======\n2\n>>>>>>> y\n";
		write(COPY + "/more.glsl", "more mine\n" + marks);
		LibraryUpdate.Compared compared = compare(2);
		compared.half().write(files(), compared.take().clashes());
		ProjectPath more = compared.half().merged("more.glsl");
		save(more, "more mine\n" + marks);
		assertFalse(open(compare(2)).contains("more.glsl"));
		// Marks somebody typed are open until they are said to be text.
		ProjectPath glow = compared.half().merged("glow.glsl");
		save(glow, marks);
		assertTrue(open(compare(2)).contains("glow.glsl"));
		HalfUpdate.settle(files(), glow, true);
		assertFalse(open(compare(2)).contains("glow.glsl"));
		assertTrue(HalfUpdate.shown(files(), glow).settled());
		HalfUpdate.settle(files(), glow, false);
		assertTrue(open(compare(2)).contains("glow.glsl"));
	}

	@Test
	public void bothAddedAndNoTextAreDecidedToo() throws Exception {
		write(site, "2/glow/new.glsl", "new of2\n");
		write(site, "2/glow/pic.png", "\0of2");
		write(COPY + "/new.glsl", "new mine\n");
		write(COPY + "/pic.png", "\0mine");
		LibraryUpdate.Compared compared = compare(2);
		List<String> whole = new ArrayList<>();
		for (HalfUpdate.Clash clash : compared.take().clashes()) {
			if (!clash.isText()) {
				whole.add(clash.file());
			}
		}
		assertEquals(List.of("gone.glsl", "pic.png"), whole);
		assertTrue(open(compared).contains("new.glsl"));
		compared.half().write(files(), compared.take().clashes());
		for (String file : whole) {
			HalfUpdate.choose(files(), COPY, file, Files.readAllBytes(
					new File(root, COPY + "/" + file).toPath()),
					HalfUpdate.Choice.THEIRS);
		}
		decide(2, new TreeSet<>());
		finish(2);
		assertEquals("\0of2", copy().get("pic.png"));
		assertEquals("new mine\nnew of2\n", copy().get("new.glsl"));
		assertFalse(copy().containsKey("gone.glsl"));
	}

	@Test
	public void aDecisionThatGoesIsNamedAndOneThatStaysIsNot()
			throws Exception {
		decide(2, new TreeSet<>());
		write(COPY + "/glow.glsl",
				"a mine\nsame\nsame\nb mine\nend\nnew\n");
		assertEquals(Set.of(), compare(2).take().dropped());
		write(COPY + "/more.glsl", "more other\n");
		write(COPY + "/gone.glsl", "gone other\n");
		assertEquals(Set.of("more.glsl", "gone.glsl"),
				compare(2).take().dropped());
		// Nothing of it is in conflict any more.
		write(COPY + "/more.glsl", "more\n");
		LibraryUpdate.Compared compared = compare(2);
		assertEquals(Set.of("more.glsl", "gone.glsl"),
				compared.take().dropped());
		String decided = hidden().get("glow/more.glsl");
		compared.half().write(files(), compared.take().clashes());
		assertEquals(decided, hidden().get("glow/more.glsl"));
	}

	// The sheet of a second window still has the text of before.
	@Test
	public void whatAnotherWindowDecidedMeanwhileStays() throws Exception {
		LibraryUpdate.Compared old = compare(2);
		old.half().write(files(), old.take().clashes());
		decide(2, new TreeSet<>());
		Map<String, String> decided = hidden();
		old.half().write(files(), old.take().clashes());
		assertEquals(decided, hidden());
	}

	// Killed before the manifest was stored, the editor has the text still.
	@Test
	public void whatIsTypedAfterACutUpdateIsNotDeleted() throws Exception {
		decide(2, new TreeSet<>());
		LibraryUpdate.Compared compared = compare(2);
		LibraryUpdate.apply(files(), compared.take(), false);
		save(compared.half().merged("glow.glsl"), "typed\n");
		compared = compare(2);
		assertEquals(Set.of("glow.glsl"), compared.take().dropped());
		manifest(2);
		LibraryUpdate.named(files(), COPY, compared.published(), null);
		assertEquals("typed\n", hidden().get("glow/glow.glsl"));
	}

	@Test
	public void anOldUndoDoesNotReplaceALaterUpdateThatWaits()
			throws Exception {
		decide(2, new TreeSet<>());
		LibraryUpdate.Applied applied = finish(2);
		LibraryUpdate.Compared later = compare(3);
		later.half().write(files(), later.take().clashes());
		Map<String, String> waits = hidden();
		assertNotNull(applied.takeBack(files()));
		assertEquals(waits, hidden());
	}

	@Test
	public void aPathTellsWhoseUpdateItIsOf() {
		ProjectPath path = ProjectPath.of("Sunset/lib/.glow/glow/a/b.glsl");
		assertEquals(COPY, HalfUpdate.copyOf(path));
		assertEquals(ProjectPath.of("Sunset/lib/glow/a/b.glsl"),
				HalfUpdate.target(path));
		assertNotNull(HalfUpdate.copyOf(ProjectPath.of("lib/.g/g/a.glsl")));
		for (String other : new String[]{"Sunset/lib/glow/a.glsl",
				"lib/.glow/.yours/a.glsl", "lib/.glow/a.glsl", "a.glsl"}) {
			assertNull(HalfUpdate.copyOf(ProjectPath.of(other)));
		}
	}
}
