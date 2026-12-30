package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Text;

// An update of a library whose user and new version changed the same places,
// from the first conflict to its Undo, cut off anywhere.
public class HalfUpdateTest {
	private static final ProjectPath COPY = ProjectPath.of("Sunset/lib/glow");
	private static final String[] FILES = {"glow.glsl", "more.glsl",
			"calm.glsl", "gone.glsl", "new.glsl", "pic.png"};
	private static final String BOTH = "(?s)<<<<<<< [^\n]*\n(.*?)=======\n" +
			"(.*?)>>>>>>> [^\n]*\n";

	private static final class Killed extends Error {
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private File root;
	private File site;
	private File updates;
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
		updates = folder.newFolder();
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

	// The texts that wait.
	private Map<String, String> waiting() {
		return waiting(COPY);
	}

	private Map<String, String> waiting(ProjectPath copy) {
		Map<String, String> all = new TreeMap<>();
		for (String file : FILES) {
			if (new WaitingUpdates(updates, Disk.REAL).waits(copy) &&
					files().read(ProjectPath.of(HalfUpdate.folder(copy) + "/" +
							file)) instanceof ProjectFiles.Content content) {
				all.put(file, new String(content.bytes(),
						StandardCharsets.UTF_8));
			}
		}
		return all;
	}

	private boolean waits() {
		return HalfUpdate.waits(files(), COPY);
	}

	private void draft(String file, String text) throws Exception {
		save(ProjectPath.of(HalfUpdate.folder(COPY) + "/" + file), text);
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
		return WaitingUpdates.in((ProjectStore) Proxy.newProxyInstance(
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
				}), new WaitingUpdates(updates, disk()));
	}

	// The same for the app's own storage, where a rename writes.
	private Disk disk() {
		return (Disk) Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{Disk.class}, (proxy, method, arguments) -> {
					boolean writes = method.getName().equals("rename");
					if ((writes || method.getName().equals("delete") &&
							((File) arguments[0]).exists()) && left-- <= 0) {
						if (!full) {
							throw new Killed();
						} else if (writes) {
							return false;
						}
					}
					try {
						return method.invoke(Disk.REAL, arguments);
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
		// What is no text is as it was.
		return documents == null ? texts[0] : new OpenProject.FolderTexts(
				texts[0].texts(), texts[0].names(), texts[0].unread(),
				texts[0].tooLarge(), files());
	}

	private LibraryUpdate.Published published() throws Exception {
		try {
			LibraryUpdate.compare(files(), texts(), COPY, null, 0, "%s old");
			throw new AssertionError("not published");
		} catch (LibraryUpdate.Published e) {
			return e;
		}
	}

	// As the app does it: what was cut off is finished first, and one that
	// waits needs no site.
	private LibraryUpdate.Compared compare(int newest) throws Exception {
		if (UpdateLog.lies(files(), COPY)) {
			Applying.goOn(files(), COPY);
		}
		LibraryUpdate.Published published = published();
		assertFalse(published.stale);
		LibraryUpdate.Compared compared = LibraryUpdate.comparePublished(
				files(), texts(), COPY, published.value,
				published.half != null ? published.half.source
						: site(newest),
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
		Applying.save(files(), path, text);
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
								waiting().get(clash.file())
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

	private UpdateLog finish(int newest) throws Exception {
		return Applying.take(files(), compare(newest), false);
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
		assertEquals("nothing is begun by looking", Map.of(), waiting());
		try {
			Applying.take(files(), compared, false);
			fail("applied while open");
		} catch (LibraryAdding.Refused e) {
			assertEquals(before, copy());
		}
		decide(2, new TreeSet<>());
		assertEquals("nothing changes until the end", before, copy());
		finish(2);
		assertEquals(END, copy());
		assertEquals(Map.of(), waiting());
		assertFalse(waits());
	}

	// What the picture reads of the copy while a text of its is shown.
	private Map<String, String> pictured() throws Exception {
		UpdatePicture picture = UpdatePicture.of(files(), texts(), ProjectPath
				.of(HalfUpdate.folder(COPY) + "/glow.glsl"));
		// As a build reads it: in a walk of the files.
		ProjectFiles over = picture.over(new ProjectFiles() {
			@Override
			public Read read(ProjectPath path) {
				throw new AssertionError(path + " read in no walk");
			}

			@Override
			public ProjectFiles walk() {
				return files().walk();
			}
		}).walk();
		Map<String, String> all = new TreeMap<>();
		for (String file : FILES) {
			if (over.read(ProjectPath.of(COPY + "/" + file))
					instanceof ProjectFiles.Content content) {
				all.put(file, new String(content.bytes(),
						StandardCharsets.UTF_8));
			}
		}
		return all;
	}

	@Test
	public void thePictureHasYoursWhereOpenAndWhatIsDecided()
			throws Exception {
		Map<String, String> before = copy();
		LibraryUpdate.Compared compared = compare(2);
		compared.half().write(files(), compared.take().clashes());
		// Open: the user's side, and what only the update changed.
		Map<String, String> open = pictured();
		assertEquals("\na mine\n\n\n\nsame\nsame\n\nb mine\n\n\n\nend\n",
				open.get("glow.glsl"));
		assertEquals("calm of2\n", open.get("calm.glsl"));
		assertEquals("a file taken whole is the user's until chosen",
				"gone mine\n", open.get("gone.glsl"));
		// What is typed in the text, decided or not.
		draft("glow.glsl", waiting().get("glow.glsl").replace("same\nsame",
				"typed\nsame").replaceFirst(BOTH, "$2"));
		assertEquals("a of2\ntyped\nsame\n\nb mine\n\n\n\nend\n",
				pictured().get("glow.glsl"));
		HalfUpdate.choose(files(), COPY, "gone.glsl",
				copy().get("gone.glsl").getBytes(StandardCharsets.UTF_8),
				HalfUpdate.Choice.THEIRS);
		assertNull(pictured().get("gone.glsl"));
		assertEquals("nothing is written", before, copy());
	}

	@Test
	public void thePictureDecidedIsWhatUpdateWrites() throws Exception {
		decide(2, new TreeSet<>());
		Map<String, String> picture = pictured();
		finish(2);
		assertEquals(copy(), picture);
	}

	@Test
	public void theMarksSayWhereInTheBaseTheirLinesWere() throws Exception {
		LibraryUpdate.Compared compared = compare(2);
		compared.half().write(files(), compared.take().clashes());
		assertEquals("<<<<<<< 0,1\na mine\n=======\na of2\n" +
				">>>>>>> mira/glow@2\nsame\nsame\n<<<<<<< 3,1\nb mine\n" +
				"=======\nb of2\n>>>>>>> mira/glow@2\nend\n",
				waiting().get("glow.glsl"));
		HalfUpdate.Shown shown = HalfUpdate.shown(files(),
				ProjectPath.of(HalfUpdate.folder(COPY) + "/glow.glsl"));
		assertEquals(waiting().get("glow.glsl"), shown.marked());
		assertEquals(ProjectPath.of(HalfUpdate.folder(COPY) + "/more.glsl"),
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
				assertEquals("after " + n, Map.of(), waiting());
			}
		}
	}

	@Test
	public void itsUndoBringsTheDecisionsBack() throws Exception {
		Map<String, String> before = read("Sunset");
		decide(2, new TreeSet<>());
		Map<String, String> waits = waiting();
		assertNull(Applying.undo(files(), finish(2), COPY));
		assertEquals(before, read("Sunset"));
		assertEquals(waits, waiting());
		finish(2);
		assertEquals(END, copy());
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
		assertEquals(Map.of(), waiting());
	}

	// Away and brought again by another app.
	@Test
	public void theLibraryGoesWhileAnUpdateWaits()
			throws Exception {
		decide(2, new TreeSet<>());
		Map<String, String> was = copy();
		File lib = new File(root, COPY.toString());
		File away = new File(root, "away");
		assertTrue(lib.renameTo(away));
		Map<String, String> waits = waiting();
		try {
			compare(2);
			fail("compared with nothing");
		} catch (LibraryAdding.Refused e) {
			assertEquals(waits, waiting());
		}
		assertTrue(away.renameTo(lib));
		assertEquals(was, copy());
		assertEquals(Set.of(), open(compare(2)));
		// Added anew in the version it waited for.
		open();
		decide(2, new TreeSet<>());
		assertTrue(new File(root, COPY.toString()).renameTo(
				new File(root, "away")));
		write(COPY + "/glow.glsl", "a of2\n");
		manifest(2);
		assertTrue(published().stale);
		assertEquals(waits, waiting());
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
						line.files().toString().contains("-update"));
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
		assertFalse(searched, searched.contains("-update"));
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
		assertEquals(Map.of(), waiting());
		assertNull(published().half);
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
				assertEquals("after " + n, Map.of(), waiting());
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
	public void whatAnotherWindowGaveUpSinceTheSheetIsNotWritten()
			throws Exception {
		// Only a whole file is to be decided, and stays as it is.
		write(COPY + "/glow.glsl", "a\nsame\nsame\nb\nend\n");
		write(COPY + "/more.glsl", "more\n");
		LibraryUpdate.Compared compared = compare(2);
		assertEquals(Set.of("gone.glsl"), open(compared));
		compared.half().write(files(), compared.take().clashes());
		decide(2, new TreeSet<>());
		LibraryUpdate.Compared shown = compare(2);
		assertFalse(shown.take().isOpen());
		HalfUpdate.abort(files(), COPY);
		Map<String, String> before = copy();
		LibraryUpdate.Side again = shown.again(shown.take(), compare(2));
		assertTrue(again.isOpen());
		LibraryAdding.Refused refused = assertThrows(
				LibraryAdding.Refused.class, () ->
						UpdateLog.begin(files(), shown, again, false));
		assertEquals(Said.of(Said.Kind.CHANGED_SINCE, COPY.toString()),
				refused.said());
		assertEquals(before, copy());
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
		assertEquals("the text is asked for", Set.of("gone.glsl"),
				compare(2).take().dropped());
		assertTrue(new File(root, COPY + "/more.glsl").delete());
		LibraryUpdate.Compared compared = compare(2);
		assertEquals(Set.of("more.glsl", "gone.glsl"),
				compared.take().dropped());
		String decided = waiting().get("more.glsl");
		compared.half().write(files(), compared.take().clashes());
		assertEquals(decided, waiting().get("more.glsl"));
	}

	// The sheet of a second window still has the text of before.
	@Test
	public void whatAnotherWindowDecidedMeanwhileStays() throws Exception {
		LibraryUpdate.Compared old = compare(2);
		old.half().write(files(), old.take().clashes());
		decide(2, new TreeSet<>());
		Map<String, String> decided = waiting();
		old.half().write(files(), old.take().clashes());
		assertEquals(decided, waiting());
	}

	@Test
	public void anOldUndoDoesNotReplaceALaterUpdateThatWaits()
			throws Exception {
		decide(2, new TreeSet<>());
		UpdateLog applied = finish(2);
		LibraryUpdate.Compared later = compare(3);
		later.half().write(files(), later.take().clashes());
		Map<String, String> waits = waiting();
		assertNotNull(Applying.undo(files(), applied, COPY));
		assertEquals(waits, waiting());
	}

	@Test
	public void aPathTellsWhoseUpdateItIsOf() {
		ProjectPath path = ProjectPath.of(
				"Sunset/lib/glow/.shadereditor-update/a/b.glsl");
		assertEquals(COPY, HalfUpdate.copyOf(path));
		assertEquals(ProjectPath.of("Sunset/lib/glow/a/b.glsl"),
				HalfUpdate.target(path));
		for (String other : new String[]{"Sunset/lib/glow/a.glsl",
				"lib/.shadereditor-update", "a.glsl"}) {
			assertNull(HalfUpdate.copyOf(ProjectPath.of(other)));
		}
	}

	private LibraryUpdate.Compared begin() throws Exception {
		LibraryUpdate.Compared compared = compare(2);
		compared.half().write(files(), compared.take().clashes());
		return compared;
	}

	// Two conflicts are decided and a note is typed, then the user changes
	// the place of the first in the copy.
	@Test
	public void whereTheCopyChangedUnderADecisionOnlyThatIsAsked()
			throws Exception {
		decide(2, new TreeSet<>());
		draft("glow.glsl", "choice\nsame\nsame\nb chosen\nmy note\n");
		write(COPY + "/glow.glsl", "other\nsame\nsame\nb mine\nend\n");
		assertEquals(Set.of("glow.glsl"), open(compare(2)));
		begin();
		assertEquals("<<<<<<< -0,1\nother\n=======\nchoice\n" +
				">>>>>>> mira/glow@2\nsame\nsame\nb chosen\nmy note\n",
				waiting().get("glow.glsl"));
		assertEquals(Set.of(), compare(2).take().dropped());
	}

	// One conflict is decided and one is not.
	@Test
	public void anOpenConflictIsAskedForAgainWithTheNewLines()
			throws Exception {
		begin();
		draft("glow.glsl", waiting().get("glow.glsl")
				.replaceFirst(BOTH, "$1$2"));
		write(COPY + "/glow.glsl", "a mine\nsame\nsame\nb other\nend\n");
		begin();
		assertEquals("a mine\na of2\nsame\nsame\n<<<<<<< -3,1\nb other\n" +
				"=======\nb of2\n>>>>>>> mira/glow@2\nend\n",
				waiting().get("glow.glsl"));
		// Beside it, it stays as it was.
		write(COPY + "/glow.glsl", "a mine\nsame\nsame\nb other\nend\n+\n");
		String marked = waiting().get("glow.glsl");
		begin();
		assertEquals(marked + "+\n", waiting().get("glow.glsl"));
	}

	@Test
	public void aDecisionIsAskedForAlsoWhereNothingIsInConflictNow()
			throws Exception {
		decide(2, new TreeSet<>());
		draft("more.glsl", "my note\nmore chosen\n");
		// Back to the base, and to the new version.
		for (String text : new String[]{"more\n", "more of2\n"}) {
			write(COPY + "/more.glsl", text);
			LibraryUpdate.Compared compared = compare(2);
			assertEquals(Set.of("more.glsl"), open(compared));
			assertFalse(compared.same());
		}
		begin();
		assertTrue(waiting().get("more.glsl").contains(
				"my note\nmore chosen\n"));
	}

	@Test
	public void whatIsTypedInAnOpenConflictIsCarriedAlong()
			throws Exception {
		begin();
		draft("glow.glsl", waiting().get("glow.glsl").replace("b mine\n",
				"b mine\nmy note\n"));
		write(COPY + "/glow.glsl", "a mine\nsame\nsame\nb other\nend\n");
		begin();
		String text = waiting().get("glow.glsl");
		assertTrue(text, text.contains("b other\n=======\nb mine\nmy note\n" +
				"b of2\n>>>>>>>"));
		assertEquals(Set.of("glow.glsl", "more.glsl", "gone.glsl"),
				open(compare(2)));
	}

	@Test
	public void whatWasDecidedOfAnEmptiedCopyIsNamed() throws Exception {
		decide(2, new TreeSet<>());
		for (String file : copy().keySet()) {
			assertTrue(new File(root, COPY + "/" + file).delete());
		}
		LibraryUpdate.Compared compared = compare(2);
		assertEquals(Set.of("glow.glsl", "more.glsl", "gone.glsl"),
				compared.take().dropped());
		assertTrue(compared.canAbort());
		UpdateLog applied = finish(2);
		assertFalse(waits());
		assertNull(Applying.undo(files(), applied, COPY));
		assertTrue(waits());
	}

	@Test
	public void aChoiceOfAFileDeletedSinceIsNamed() throws Exception {
		write(site, "2/glow/pic.png", "\0of2");
		write(COPY + "/pic.png", "\0mine");
		decide(2, new TreeSet<>());
		assertEquals(Set.of(), compare(2).take().dropped());
		assertTrue(new File(root, COPY + "/pic.png").delete());
		assertEquals(Set.of("pic.png"), compare(2).take().dropped());
	}

	// As under a title in a README: no mark, on either side, also where the
	// conflict is made anew.
	@Test
	public void aLineLikeTheMiddleOfAConflictIsText() throws Exception {
		String title = "Title\n=======\nmore mine\n=======\n";
		write(COPY + "/more.glsl", title);
		write(site, "2/glow/more.glsl", "Other\n=======\nmore of2\n");
		begin();
		sides("Title\n=======\nmore mine\n=======",
				"Other\n=======\nmore of2");
		draft("more.glsl", "chosen\n=======\n");
		write(COPY + "/more.glsl", "Later\n=======\n");
		begin();
		sides("Later", "chosen");
	}

	private void sides(String yours, String theirs) throws Exception {
		HalfUpdate.Shown shown = HalfUpdate.shown(files(),
				ProjectPath.of(HalfUpdate.folder(COPY) + "/more.glsl"));
		Text text = Text.of(waiting().get("more.glsl"));
		Conflicts found = Conflicts.of(text, "", shown.own());
		assertEquals(text.toString(), 1, found.count());
		assertEquals(-1, found.left());
		Conflicts.Conflict one = found.get(0);
		assertEquals(yours, String.join("\n", Conflicts.side(text,
				one.start() + 1, one.base())));
		assertEquals(theirs, String.join("\n", Conflicts.side(text,
				one.middle() + 1, one.end())));
	}

	@Test
	public void aPartOfAConflictsMarksIsNoDecision() throws Exception {
		ProjectPath more = begin().half().merged("more.glsl");
		save(more, "more mine\n=======\nmore of2\n");
		assertTrue(open(compare(2)).contains("more.glsl"));
		save(more, "<<<<<<< x\nx\n=======\ny\n>>>>>>> y\n");
		HalfUpdate.settle(files(), more, true);
		assertFalse(open(compare(2)).contains("more.glsl"));
		save(more, "leading\n<<<<<<< 0,1\nmine\n=======\nnew\n" +
				">>>>>> mira/glow@2\n");
		assertTrue(open(compare(2)).contains("more.glsl"));
	}

	@Test
	public void aFileWithMarksOfItsOwnIsOpenWithHalfAConflict()
			throws Exception {
		write(COPY + "/more.glsl", "=======\nmore mine\n");
		ProjectPath more = begin().half().merged("more.glsl");
		save(more, "=======\nmore mine\n");
		assertFalse(open(compare(2)).contains("more.glsl"));
		save(more, "<<<<<<< 0,1\n=======\nmore mine\n");
		assertTrue(open(compare(2)).contains("more.glsl"));
	}

	@Test
	public void aLineLikeTheMarkOfABaseIsTheUsers() throws Exception {
		write(COPY + "/more.glsl", "mine\n||||||| example\nimportant\n");
		begin();
		Text text = Text.of(waiting().get("more.glsl"));
		Conflicts conflicts = Conflicts.of(text);
		assertEquals(1, conflicts.count());
		assertEquals(List.of("mine", "||||||| example", "important"),
				Conflicts.side(text, conflicts.get(0).start() + 1,
						conflicts.get(0).base()));
	}

	// Its mark in the copy, and each file before, after and as it was there.
	private int leftByAnAppOfBefore(int written, boolean part)
			throws Exception {
		Map<ProjectPath, byte[]> files = compare(2).take().written();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeInt(files.size());
		for (Map.Entry<ProjectPath, byte[]> file : files.entrySet()) {
			out.writeUTF(file.getKey().toString().substring(
					COPY.toString().length() + 1));
			byte[] is = LibraryUpdate.bytes(files(), file.getKey());
			for (byte[] one : new byte[][]{is, file.getValue(), is}) {
				out.writeInt(one != null ? one.length : -1);
				out.write(one != null ? one : new byte[0]);
			}
		}
		new WaitingUpdates(updates, Disk.REAL).write(COPY,
				WaitingUpdates.WRITING, bytes.toByteArray());
		write(COPY + "/.updating", "mira/glow@2\nmira/glow@1 mira/glow@2\n");
		int i = 0;
		for (Map.Entry<ProjectPath, byte[]> file : files.entrySet()) {
			String text = file.getValue() == null ? null
					: new String(file.getValue(), StandardCharsets.UTF_8);
			if (i++ < written || part && i == written + 1) {
				if (text == null) {
					assertTrue(new File(root, file.getKey().toString())
							.delete());
				} else {
					write(file.getKey().toString(), i <= written ? text
							: text.substring(0, text.length() / 2));
				}
			}
		}
		return files.size();
	}

	@Test
	public void oneThatAnAppOfBeforeLeftIsPutBackOrDone() throws Exception {
		for (boolean part : new boolean[]{false, true}) {
			int files = 1;
			for (int n = 0; n <= files; ++n) {
				open();
				Map<String, String> before = copy();
				decide(2, new TreeSet<>());
				Map<String, String> waits = waiting();
				files = leftByAnAppOfBefore(n, part);
				if (n < files) {
					assertEquals("after " + n, Set.of(), open(compare(2)));
					assertEquals("after " + n, before, copy());
					assertEquals("after " + n, waits, waiting());
					finish(2);
				} else {
					assertTrue(compare(2).same());
				}
				assertEquals("after " + n, END, copy());
				assertFalse(waits());
				assertEquals("mira/glow@2", published().value);
				assertFalse(published().cut);
			}
		}
	}

	// As the app of before said what it was doing, in the copy and its storage.
	private void mark(String says) throws Exception {
		write(COPY + "/.updating", says);
		new WaitingUpdates(updates, Disk.REAL).write(COPY,
				WaitingUpdates.MARK, says.getBytes(StandardCharsets.UTF_8));
	}

	// The files are from an app of before that was killed.
	@Test
	public void whereItHadNothingToWriteWhatWasDecidedWaitsOn()
			throws Exception {
		for (int version = 1; version <= 2; ++version) {
			open();
			for (String name : List.of("glow", "more", "calm", "gone")) {
				write(COPY + "/" + name + ".glsl", name + "\n");
				write(site, "1/glow/" + name + ".glsl", name + "\n");
				write(site, "2/glow/" + name + ".glsl", name + "\n");
			}
			write(site, "1/glow/pic.png", "\0pic1");
			write(site, "2/glow/pic.png", "\0pic2");
			write(COPY + "/pic.png", "\0pic mine");
			decide(2, new TreeSet<>());
			Map<String, String> before = copy();
			mark("mira/glow@2\n" +
					"mira/glow@1 mira/glow@2\n" +
					"6ae0af2104cf7d24 5 6ae0af2104cf7d24 calm.glsl\n" +
					"1f3cdc834b8edae3 5 1f3cdc834b8edae3 glow.glsl\n" +
					"35ef77c891c8ab82 5 35ef77c891c8ab82 gone.glsl\n" +
					"4e3bdfff42c40143 5 4e3bdfff42c40143 more.glsl\n" +
					"e8132ed1c8ffc91c 9 e8132ed1c8ffc91c pic.png\n" + "end");
			new WaitingUpdates(updates, Disk.REAL).write(COPY,
					WaitingUpdates.WRITING, new byte[4]);
			manifest(version);
			LibraryUpdate.Compared compared = compare(2);
			assertEquals(Set.of(), open(compared));
			assertFalse(compared.cut() || compared.unknown());
			// Its line was the last there was to write.
			assertEquals(version == 1, waits());
			if (version == 1) {
				Applying.take(files(), compared, false);
			}
			assertEquals(before, copy());
			assertFalse(waits());
			assertEquals("mira/glow@2", published().value);
			assertFalse(new File(root, COPY + "/.updating").exists());
		}
	}

	@Test
	public void oneWithoutConflictsIsMergedOnWhereverItWasCutOff()
			throws Exception {
		Map<String, String> after = new TreeMap<>(Map.of(
				"calm.glsl", "calm of2\n",
				"glow.glsl", "a of2\nsame\nsame\nb of2\nend\nsame mine\n",
				"more.glsl", "more of2\n",
				"new.glsl", "new\n",
				"own.glsl", "own\n"));
		for (int n = 0; n <= 7; ++n) {
			open();
			write(site, "2/glow/new.glsl", "new\n");
			write(COPY + "/glow.glsl",
					"a\nsame\nsame\nb\nend\nsame mine\n");
			write(COPY + "/more.glsl", "more\n");
			write(COPY + "/gone.glsl", "gone\n");
			write(COPY + "/own.glsl", "own\n");
			mark("mira/glow@2\n" +
					"mira/glow@1 mira/glow@2\n" +
					"978e509bf0929bba 9 6ae0af2104cf7d24 calm.glsl\n" +
					"ed00e46452bfdd37 36 d4a89521bb8bd968 glow.glsl\n" +
					"40e99703ffb6b75b 9 4e3bdfff42c40143 more.glsl\n" +
					"dbb79d755c0d5783 4 - new.glsl\n" +
					"79ec906cf323b1cd 4 79ec906cf323b1cd own.glsl\n" + "end");
			int i = 0;
			for (Map.Entry<String, String> file : after.entrySet()) {
				if (i++ < n) {
					write(COPY + "/" + file.getKey(), file.getValue());
				}
			}
			if (n > 5) {
				assertTrue(new File(root, COPY + "/gone.glsl").delete());
			}
			if (n > 6) {
				manifest(2);
			}
			LibraryUpdate.Compared compared = compare(2);
			assertEquals("after " + n, Set.of(), open(compared));
			assertFalse("after " + n, compared.cut() || compared.unknown());
			if (n < 6) {
				Applying.take(files(), compared, false);
			}
			assertEquals("after " + n, after, copy());
			assertFalse(new File(root, COPY + "/.updating").exists());
		}
		// A part of a file is of nobody knows what.
		write(COPY + "/calm.glsl", "calm o");
		mark("mira/glow@2\n" +
				"mira/glow@1 mira/glow@2\n" +
				"978e509bf0929bba 9 6ae0af2104cf7d24 calm.glsl\n" +
				"ed00e46452bfdd37 36 d4a89521bb8bd968 glow.glsl\n" +
				"40e99703ffb6b75b 9 4e3bdfff42c40143 more.glsl\n" +
				"dbb79d755c0d5783 4 - new.glsl\n" +
				"79ec906cf323b1cd 4 79ec906cf323b1cd own.glsl\n" + "end");
		assertTrue(compare(2).unknown());
	}

	// Else what the version before brought counts as the user's.
	@Test
	public void whereAllWasWrittenItIsOfTheNewVersion() throws Exception {
		for (boolean goes : new boolean[]{true, false}) {
			open();
			for (Map.Entry<String, String> file : read(
					new File(site, "2/glow")).entrySet()) {
				if (!file.getKey().startsWith("lib/")) {
					write(COPY + "/" + file.getKey(), file.getValue());
				}
			}
			assertTrue(!goes || new File(root, COPY + "/gone.glsl").delete());
			StringBuilder says = new StringBuilder(
					"mira/glow@2\nmira/glow@1 mira/glow@2\n");
			for (String file : List.of("calm.glsl", "glow.glsl",
					"more.glsl")) {
				says.append(hash("2/glow/" + file)).append(" 1 ").append(
						hash("1/glow/" + file)).append(" ").append(file)
						.append("\n");
			}
			mark(says + "end");
			assertEquals(goes ? "mira/glow@2" : "mira/glow@1",
					published().value);
			assertEquals(goes, published().unsaid);
			if (goes) {
				LibraryUpdate.Compared compared = compare(3);
				assertEquals(Set.of(), open(compared));
				assertEquals(Set.of(), compared.yours());
				Applying.take(files(), compared, false);
				assertEquals("calm of3\n", copy().get("calm.glsl"));
				assertEquals("mira/glow@3", published().value);
			}
		}
	}

	// All of version 2 but the manifest, and version 3 is in conflict: what
	// is decided waits, and is of version 2.
	@Test
	public void theNextConflictIsDecidedOnWhatWasWritten() throws Exception {
		String mine = "a of2\nsame\nsame\nb mine\nend\n";
		write(COPY + "/glow.glsl", mine);
		write(COPY + "/more.glsl", "more of2\n");
		write(COPY + "/calm.glsl", "calm of2\n");
		assertTrue(new File(root, COPY + "/gone.glsl").delete());
		StringBuilder says = new StringBuilder(
				"mira/glow@2\nmira/glow@1 mira/glow@2\n");
		for (String file : List.of("calm.glsl", "glow.glsl", "more.glsl")) {
			says.append(file.equals("glow.glsl") ? LibraryThreeWay.hash(file,
					mine.getBytes(StandardCharsets.UTF_8))
					: hash("2/glow/" + file)).append(" 1 ").append(
					hash("1/glow/" + file)).append(" ").append(file)
					.append("\n");
		}
		mark(says + "end");
		LibraryUpdate.Compared compared = compare(3);
		assertEquals(Set.of("glow.glsl"), open(compared));
		compared.half().write(files(), compared.take().clashes());
		Applying.save(files(), compared.half().merged("glow.glsl"), "both\n");
		for (int i = 0; i < 2; ++i) {
			assertFalse(UpdateLog.lies(files(), COPY));
			assertEquals("mira/glow@2", published().value);
			assertFalse(published().stale);
			compared = compare(3);
			assertEquals(Set.of(), open(compared));
		}
		Applying.take(files(), compared, false);
		assertEquals("both\n", copy().get("glow.glsl"));
		assertEquals("mira/glow@3", published().value);
		assertFalse(waits());
	}

	private String hash(String file) throws IOException {
		return LibraryThreeWay.hash(file.substring(file.lastIndexOf('/') + 1),
				Files.readAllBytes(new File(site, file).toPath()));
	}

	@Test
	public void aDamagedUpdateIsNotTakenForNone() throws Exception {
		decide(2, new TreeSet<>());
		WaitingUpdates store = new WaitingUpdates(updates, Disk.REAL);
		byte[] zip = store.read(COPY, WaitingUpdates.ZIP);
		store.write(COPY, WaitingUpdates.ZIP, Arrays.copyOf(zip,
				zip.length - 10));
		try {
			published();
			fail("looked over");
		} catch (LibraryAdding.Refused e) {
			assertEquals(2, waiting().size());
		}
		HalfUpdate.abort(files(), COPY);
		assertFalse(waits());
	}

	@Test
	public void aSecondWindowBeginsNothingOverTheFirst() throws Exception {
		LibraryUpdate.Compared second = compare(2);
		decide(2, new TreeSet<>());
		Map<String, String> decided = waiting();
		try {
			second.half().write(files(), second.take().clashes());
			fail("begun anew");
		} catch (LibraryAdding.Refused e) {
			assertEquals(decided, waiting());
		}
	}

	@Test
	public void whatWaitsFollowsItsFolderAndGoesWithIt() throws Exception {
		begin();
		Map<String, String> waits = waiting();
		WaitingUpdates store = new WaitingUpdates(updates, Disk.REAL);
		ProjectPath aside = ProjectPath.of(".shadereditor-deleted-1");
		for (ProjectPath to : List.of(ProjectPath.of("Dawn"),
				ProjectPath.of("Night/Dawn"), aside)) {
			ProjectPath from = to.equals(aside) ? ProjectPath.of("Night/Dawn")
					: to.toString().equals("Dawn") ? ProjectPath.of("Sunset")
					: ProjectPath.of("Dawn");
			Journal.Move move = new Journal.Move(from, to);
			assertTrue(store.follow(move));
			assertTrue("once more after a kill", store.follow(move));
			assertFalse(store.waitsIn(from));
			assertTrue(store.waitsIn(to));
			assertEquals(waits, waiting(ProjectPath.of(to + "/lib/glow")));
		}
		// A file of the library is none of it.
		assertTrue(store.follow(new Journal.Move(ProjectPath.of(aside +
				"/lib/glow/glow.glsl"), null)));
		assertTrue(store.waitsIn(null));
		assertTrue(store.follow(new Journal.Move(aside, null)));
		assertFalse(store.waitsIn(null));
	}

	private static final String BINARY = "\0binary";

	// The text of more.glsl is decided, then the copy has a picture there.
	private void decidedTextThenNone(HalfUpdate.Choice choice)
			throws Exception {
		decide(2, new TreeSet<>());
		draft("more.glsl", "KEEP MY TEXT\n");
		write(COPY + "/more.glsl", BINARY);
		assertEquals(Set.of("more.glsl"), open(compare(2)));
		HalfUpdate.choose(files(), COPY, "more.glsl",
				BINARY.getBytes(StandardCharsets.UTF_8), choice);
	}

	@Test
	public void aDecidedTextOfAFileNowTakenWholeIsNamed() throws Exception {
		for (HalfUpdate.Choice choice : new HalfUpdate.Choice[]{
				HalfUpdate.Choice.YOURS, HalfUpdate.Choice.THEIRS}) {
			open();
			decidedTextThenNone(choice);
			assertEquals(Set.of("more.glsl"),
					compare(2).take().dropped());
		}
	}

	// It stands elsewhere in the file, which says nothing of this place.
	@Test
	public void aLineTypedInAConflictOpenAgainStaysOnceMore()
			throws Exception {
		begin();
		write(COPY + "/glow.glsl", "a mine\nsame\nsame\nb second\nend\n");
		draft("glow.glsl", waiting().get("glow.glsl")
				.replace("b mine\n", "my note\n"));
		begin();
		draft("glow.glsl", waiting().get("glow.glsl")
				.replace("b second\n", "a mine\n"));
		write(COPY + "/glow.glsl", "a mine\nsame\nsame\nb third\nend\n");
		begin();
		assertEquals("<<<<<<< 0,1\na mine\n=======\na of2\n" +
				">>>>>>> mira/glow@2\nsame\nsame\n<<<<<<< -3,1\nb third\n" +
				"=======\na mine\nmy note\nb of2\n>>>>>>> mira/glow@2\nend\n",
				waiting().get("glow.glsl"));
	}

	@Test
	public void aLineWithASignNoTextHasEndsNoLook() throws Exception {
		begin();
		draft("glow.glsl", waiting().get("glow.glsl") + "\0" + "1\n\0x\n");
		write(COPY + "/glow.glsl", "a other\nsame\nsame\nb mine\nend\n");
		begin();
		assertTrue(waiting().get("glow.glsl").endsWith("end\n\0" +
				"1\n\0x\n"));
	}

	// "a mine" is also the first line of the file.
	@Test
	public void aLineTypedInAnOpenConflictIsLookedForThereAlone()
			throws Exception {
		begin();
		draft("glow.glsl", waiting().get("glow.glsl").replace("b mine\n",
				"a mine\n"));
		write(COPY + "/glow.glsl", "a mine\nsame\nsame\nb newer\nend\n");
		begin();
		String text = waiting().get("glow.glsl");
		assertTrue(text, text.contains("b newer\n=======\na mine\nb of2\n"));
		assertEquals(text, 3, text.split("a mine\n", -1).length);
	}
}
