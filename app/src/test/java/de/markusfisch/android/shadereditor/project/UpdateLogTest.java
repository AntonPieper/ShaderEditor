package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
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

// An update is begun and not finished, and what is there is something else
// by then, or cannot be seen. UpdateWorldsTest has the plain cases.
public class UpdateLogTest {
	private static final ProjectPath COPY = ProjectPath.of("Sunset/lib/glow");
	private static final String MAIN = COPY + "/glow.glsl";
	private static final String NEW = COPY + "/extra.glsl";
	private static final String OLD = COPY + " old/glow.glsl";
	private static final String MANIFEST = "Sunset/shader-project.json";
	private static final String TYPED = "float typed;\r\n";

	private interface Instead {
		Object of(String method, String path) throws IOException;
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private File root;
	private WaitingUpdates updates;
	private ProjectStore files;

	@Before
	public void open() throws IOException {
		root = folder.newFolder();
		updates = new WaitingUpdates(folder.newFolder(), Disk.REAL);
		files = WaitingUpdates.in(new DirectoryProjectFiles(root), updates);
		write("Sunset/main.frag", "void main() {}\n");
		write(MANIFEST, "{\"libraries\": {\"glow\": \"../glow\"}}\n");
		write(MAIN, "float mine;\n");
		write("glow/glow.glsl", "float its;\n");
		write("glow/extra.glsl", "float more;\n");
	}

	private void write(String path, String text) throws IOException {
		File file = new File(root, path);
		assertTrue(file.getParentFile().isDirectory() ||
				file.getParentFile().mkdirs());
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private String text(String path) throws IOException {
		File file = new File(root, path);
		return file.isFile() ? new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8) : null;
	}

	private void begin() throws Exception {
		LibraryUpdate.Compared compared = LibraryUpdate.compare(files,
				new OpenProject.FolderTexts(Map.of(), Map.of(), List.of(),
						null, files), COPY, null, 123, "%s old");
		UpdateLog.begin(files, compared, compared.take(), false);
	}

	private ProjectStore but(Instead instead) {
		return (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, arguments) -> {
					Object is = arguments == null ? null : instead.of(
							method.getName(), String.valueOf(arguments[0]));
					try {
						return is != null ? is : method.invoke(files, arguments);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
				});
	}

	// It stops, says why, and goes on once that is over.
	private void stops(ProjectStore store, String why) throws Exception {
		LibraryUpdate.Half half = assertThrows(LibraryUpdate.Half.class,
				() -> UpdateLog.finish(store, COPY));
		assertTrue(half.getMessage(), half.getMessage().contains(why));
		assertTrue(UpdateLog.lies(files, COPY));
	}

	// Of a picked folder: extra.glsl goes, its folder too, and another app
	// saves it anew, with the old text under another name, or only saves it.
	@Test
	public void whatAnotherAppSavesMeanwhileOnSafIsKept() throws Exception {
		String goes = COPY + "/sub/extra.glsl";
		for (boolean renames : new boolean[]{false, true}) {
			for (boolean stays : new boolean[]{false, true}) {
				FakeDocuments documents = new FakeDocuments();
				documents.put(MANIFEST, text(MANIFEST));
				documents.put(MAIN, "float mine;\n");
				FakeDocuments.Node old = documents.put(goes, "float old;\n");
				documents.put("glow/glow.glsl", "float its;\n");
				if (stays) {
					documents.put("glow/sub/extra.glsl", "float more;\n");
				}
				files = WaitingUpdates.in(new SafProjectFiles(documents,
						documents.root.id, true), updates);
				begin();
				boolean[] saved = {false};
				UpdateLog log = Applying.goOn(but((method, path) -> {
					if (method.equals("write") && path.equals(MAIN) &&
							!saved[0]) {
						saved[0] = true;
						if (renames) {
							old.name = "extra.glsl~";
							documents.put(goes, TYPED);
						} else {
							old.bytes = TYPED.getBytes(StandardCharsets.UTF_8);
						}
					}
					return null;
				}), COPY);
				assertEquals(List.of(ProjectPath.of(COPY + " old")), log.kept());
				assertEquals(TYPED, new String(LibraryUpdate.bytes(files,
						ProjectPath.of(COPY + " old/sub/extra.glsl")),
						StandardCharsets.UTF_8));
				assertEquals(stays, files.exists(ProjectPath.of(goes)));
				assertEquals("float its;\n", SourceText.decode(
						LibraryUpdate.bytes(files, ProjectPath.of(MAIN))));
			}
		}
	}

	// What the person just deleted, and may take back, is in no list.
	@Test
	public void aFolderWithWhatIsSetAsideStaysOnSaf() throws Exception {
		FakeDocuments documents = new FakeDocuments();
		documents.put(MANIFEST, text(MANIFEST));
		documents.put(MAIN, "float mine;\n");
		documents.put(COPY + "/sub/extra.glsl", "float old;\n");
		FakeDocuments.Node aside = documents.put(COPY +
				"/sub/.shadereditor-deleted-1", TYPED);
		documents.put("glow/glow.glsl", "float its;\n");
		files = WaitingUpdates.in(new SafProjectFiles(documents,
				documents.root.id, true), updates);
		begin();
		Applying.goOn(files, COPY);
		assertFalse(files.exists(ProjectPath.of(COPY + "/sub/extra.glsl")));
		assertTrue(documents.nodes.containsValue(aside));
	}

	@Test
	public void aFolderWithWhatIsSetAsideStaysInFiles() throws Exception {
		String aside = COPY + "/sub/.shadereditor-deleted-1";
		write(COPY + "/sub/extra.glsl", "float old;\n");
		write(aside, TYPED);
		begin();
		Applying.goOn(files, COPY);
		assertNull(text(COPY + "/sub/extra.glsl"));
		assertEquals(TYPED, text(aside));
	}

	@Test
	public void onlyAnEmptyFolderGoesWithoutARevision() throws Exception {
		assertTrue(new File(root, "empty").mkdir());
		for (String path : new String[]{"none", "glow", MAIN}) {
			assertEquals(path, ProjectStore.Refusal.CONFLICT,
					((ProjectStore.Refused) files.delete(
							ProjectPath.of(path), null)).refusal());
		}
		assertTrue(files.delete(ProjectPath.of("empty"), null)
				instanceof ProjectStore.Done);
		assertFalse(new File(root, "empty").exists());
	}

	// As a header pasted into both, each is found at its own place.
	@Test
	public void theSameTextInTwoFilesIsKeptForBoth() throws Exception {
		String below = COPY + "/a/glow.glsl";
		write(below, "float mine;\n");
		write("glow/a/glow.glsl", "float its;\n");
		begin();
		write(MAIN, TYPED);
		write(below, TYPED);
		assertEquals(1, Applying.goOn(files, COPY).kept().size());
		assertEquals(TYPED, text(OLD));
		assertEquals(TYPED, text(COPY + " old/a/glow.glsl"));
	}

	// An app of before left it there, and it is another by then.
	@Test(timeout = 60_000)
	public void theMarkInMyLibraryIsNotKept() throws Exception {
		for (String by : new String[]{"", "Sunset/lib/glow"}) {
			write(MAIN, "float mine;\n");
			write("glow/.updating", "mira/glow@2\n");
			begin();
			write("glow/.updating", by);
			assertEquals(List.of(), Applying.goOn(files, COPY).kept());
			assertFalse(new File(root, "glow/.updating").exists());
			assertEquals("float its;\n", text(MAIN));
		}
	}

	@Test
	public void aFolderWhereAFileIsDueStops() throws Exception {
		begin();
		write(NEW + "/work.glsl", TYPED);
		stops(files, NEW);
		assertEquals(TYPED, text(NEW + "/work.glsl"));
		assertTrue(new File(root, NEW).renameTo(new File(root, "work")));
		Applying.goOn(files, COPY);
		assertEquals("float more;\n", text(NEW));
	}

	@Test
	public void withoutAListingThereIsNoNewName() throws Exception {
		write(OLD, TYPED);
		begin();
		write(MAIN, "float later;\n");
		stops(but((method, path) -> method.equals("list") &&
				path.equals(COPY.getFolder()) ? new ProjectStore.Unlisted(
				"offline") : null), "offline");
		Applying.goOn(files, COPY);
		assertEquals(TYPED, text(OLD));
		assertEquals("float later;\n", text(COPY + " old 2/glow.glsl"));
	}

	@Test
	public void aLibraryThatIsNotListedIsNotGone() throws Exception {
		LibraryUpdate.Compared compared = LibraryUpdate.compare(files,
				new OpenProject.FolderTexts(Map.of(), Map.of(), List.of(),
						null, files), COPY, null, 123, "%s old");
		UpdateLog.begin(files, compared, compared.put(), false);
		stops(but((method, path) -> method.equals("list") &&
				path.equals("glow") ? new ProjectStore.Unlisted("offline")
				: null), "offline");
		Applying.goOn(files, COPY);
		assertEquals("float mine;\n", text("glow/glow.glsl"));
	}

	@Test
	public void whatIsNoSourceIsAnEntryToo() throws Exception {
		write("glow/shader-project.json",
				"{\"libraries\": {\"noise\": \"a/noise@2\"}}\n");
		write("glow/lib/noise/noise.glsl", "float noise;\n");
		begin();
		String theirs = "{\"libraries\": {\"glow\": \"../glow\", " +
				"\"Noise\": {\"author\": \"me\"}}}\n";
		write(MANIFEST, theirs);
		UpdateLog log = Applying.goOn(files, COPY);
		assertEquals(theirs, text(MANIFEST));
		assertTrue(log.saysElse(LibraryAdding.entries(theirs,
				ProjectPath.of(MANIFEST))));
	}

	@Test
	public void aFolderOfOldFilesIsNeverWrittenOver() throws Exception {
		begin();
		write(MAIN, TYPED);
		UpdateLog.finish(files, COPY);
		assertEquals(TYPED, text(OLD));
		// The only one there is by then of a file that this wrote.
		write(NEW, "float another;\n");
		write(OLD, "float more;\n");
		UpdateLog log = Applying.goOn(files, COPY);
		assertEquals("float more;\n", text(OLD));
		assertEquals("float another;\n", text(NEW));
		boolean kept = false;
		for (ProjectPath one : log.kept()) {
			kept |= TYPED.equals(text(one + "/glow.glsl"));
		}
		assertTrue(log.kept().toString(), kept);
	}

	@Test
	public void whatIsPutBackSaysAlsoWhatIsKept() throws Exception {
		begin();
		write(MAIN, TYPED);
		LibraryAdding.Refused refused = assertThrows(
				LibraryAdding.Refused.class, () -> UpdateLog.finish(
						but((method, path) -> method.equals("write") &&
								path.equals(NEW) ? new ProjectStore.Refused(
								ProjectStore.Refusal.FAILED, "no room")
								: null), COPY));
		assertTrue(refused.getMessage(), refused.getMessage().contains(
				"no room") && refused.getMessage().contains("glow old"));
		assertFalse(UpdateLog.lies(files, COPY));
		// What somebody else wrote stays where it is, too.
		assertEquals(TYPED, text(MAIN));
		assertEquals(TYPED, text(OLD));
		assertNull(text(NEW));
	}

	// Between the look at all and the log: that is not what was compared.
	@Test
	public void whatIsSavedWhileItBeginsIsKept() throws Exception {
		for (boolean keep : new boolean[]{true, false}) {
			open();
			LibraryUpdate.Compared compared = sheet();
			boolean[] looked = {false};
			ProjectStore saves = but((method, path) -> {
				if (method.equals("read") && path.equals(MAIN)) {
					if (looked[0]) {
						write(MAIN, TYPED);
					}
					looked[0] = true;
				} else if (method.equals("offers") || method.equals("list")) {
					if (looked[0]) {
						write(MAIN, TYPED);
					}
				}
				return null;
			});
			UpdateLog.begin(saves, compared, compared.take(), keep);
			UpdateLog log = Applying.goOn(files, COPY);
			assertEquals(1, log.kept().size());
			assertEquals(TYPED, text(log.kept().get(0) + "/glow.glsl"));
		}
	}

	private LibraryUpdate.Compared sheet() throws Exception {
		return LibraryUpdate.compare(files, new OpenProject.FolderTexts(
				Map.of(), Map.of(), List.of(), null, files), COPY, null, 123,
				"%s old");
	}

	private static String hash(String text) {
		return LibraryThreeWay.hash("glow.glsl",
				text.getBytes(StandardCharsets.UTF_8));
	}

	// What an app of before said of glow.glsl, which is of versions.
	private LibraryUpdate.Published marked(String says, String versions,
			String was, String now) throws Exception {
		write(MANIFEST, "{\"libraries\": {\"glow\": \"" + says + "\"}}\n");
		write(COPY + "/.updating", versions.split(" ")[1] + "\n" + versions +
				"\n" + hash(now) + " 9 " + hash(was) + " glow.glsl\nend");
		return assertThrows(LibraryUpdate.Published.class, this::sheet);
	}

	@Test
	public void aMarkIsBelievedOnlyOfThisLibrary() throws Exception {
		String is = text(MAIN);
		assertFalse(marked("a/glow@1", "a/glow@1 a/glow@2", "x", is).cut);
		for (String[] one : new String[][]{
				{"a/glow@2", "a/glow@x a/glow@2", is, "x"},
				{"a/glow@2", "b/other@1 a/glow@2", is, "x"},
				{"a/glow@1", "a/glow@1 a/glow@x", "x", is},
				{"a/glow@1", "a/glow@1 b/glow@99", "x", is},
				{"a/glow@1", "a/glow@1 a/glow@", "x", is}}) {
			LibraryUpdate.Published published =
					marked(one[0], one[1], one[2], one[3]);
			assertTrue(one[1], published.cut);
			assertEquals(one[0], published.value);
		}
	}

	@Test
	public void theMarkOfAnotherUpdateIsNotBelieved() throws Exception {
		marked("a/glow@2", "a/glow@1 a/glow@2", text(MAIN), "x");
		updates.write(COPY, WaitingUpdates.MARK, Files.readAllBytes(
				new File(root, COPY + "/.updating").toPath()));
		write(COPY + "/.updating", "a/glow@3\na/glow@2 a/glow@3\n");
		assertTrue(assertThrows(LibraryUpdate.Published.class,
				this::sheet).cut);
	}

	@Test
	public void aNameTheManifestHasTwiceIsNotChanged() throws Exception {
		write("glow/shader-project.json",
				"{\"libraries\": {\"noise\": \"a/noise@2\"}}\n");
		write("glow/lib/noise/noise.glsl", "float noise;\n");
		begin();
		UpdateLog log = Applying.goOn(files, COPY);
		String twice = "{\"libraries\": {\"glow\": \"../glow\", \"noise\": " +
				"\"a/noise@2\", \"Noise\": {\"author\": \"me\"}}}\n";
		write(MANIFEST, twice);
		assertEquals(Said.Kind.NAMED_TWICE,
				Applying.undo(files, log, COPY).kind());
		assertEquals(twice, text(MANIFEST));
		// It waits for that.
		assertTrue(UpdateLog.lies(files, COPY));
		write(MANIFEST, twice.replaceAll(", \"Noise\".*\\}\\}\\}", "}}"));
		Applying.goOn(files, COPY);
		assertFalse(text(MANIFEST).contains("noise"));
		// Two forms of one letter are one name, too.
		String forms = "{\"libraries\": {\"e\u0301\": 1, \"\u00e9\": 2}}";
		assertThrows(LibraryAdding.Refused.class, () -> LibraryAdding.named(
				forms, ProjectPath.of(MANIFEST), Map.of("\u00e9", "a/b@1")));
	}

	// The one that nobody understands is first.
	@Test
	public void theSecondOfTwoNamesIsSeenToo() throws Exception {
		write("glow/shader-project.json",
				"{\"libraries\": {\"noise\": \"a/noise@2\"}}\n");
		write("glow/lib/noise/noise.glsl", "float noise;\n");
		begin();
		UpdateLog log = Applying.goOn(files, COPY);
		String twice = "{\"libraries\": {\"glow\": \"../glow\", \"Noise\": " +
				"{\"author\": \"me\"}, \"noise\": \"a/noise@2\"}}\n";
		write(MANIFEST, twice);
		assertEquals(Said.Kind.NAMED_TWICE,
				Applying.undo(files, log, COPY).kind());
		assertEquals(twice, text(MANIFEST));
		assertTrue(UpdateLog.lies(files, COPY));
	}

	// The one that nobody understands is last, and the same but in form.
	@Test
	public void theSecondOfTwoFormsIsSeenToo() throws Exception {
		write("glow/shader-project.json",
				"{\"libraries\": {\"\u00e9\": \"a/e@2\"}}\n");
		write("glow/lib/\u00e9/e.glsl", "float e;\n");
		begin();
		UpdateLog log = Applying.goOn(files, COPY);
		String twice = "{\"libraries\": {\"glow\": \"../glow\", \"\u00e9\": " +
				"\"a/e@2\", \"e\u0301\": {\"author\": \"me\"}}}\n";
		write(MANIFEST, twice);
		assertEquals(Said.Kind.NAMED_TWICE,
				Applying.undo(files, log, COPY).kind());
		assertEquals(twice, text(MANIFEST));
		assertTrue(UpdateLog.lies(files, COPY));
	}

	// As the manifest's reader has it, and as storages do.
	@Test
	public void aDotMakesAnotherName() throws Exception {
		for (String[] two : new String[][]{{"irmak", "\u0131rmak"},
				{"iris", "\u0130ris"}}) {
			String one = two[0];
			ProjectPath at = ProjectPath.of(MANIFEST);
			String both = "{\"libraries\": {\"" + two[1] +
					"\": \"b/other@1\", \"" + one + "\": \"a/it@1\"}}";
			assertNull(ProjectManifest.parse(both).value().problem());
			assertEquals(both.replace("a/it@1", "a/it@2"),
					LibraryAdding.named(both, at, Map.of(one, "a/it@2")));
			assertEquals("a/it@1", LibraryAdding.entry(
					LibraryAdding.libraries(both, at), one));
			String other = ProjectManifest.without(both, one);
			assertTrue(other, other.contains("b/other@1"));
			assertFalse(other, other.contains("a/it@1"));
		}
	}

	// Another app puts a folder there after the look, if there are two.
	@Test
	public void aFileThatBecomesAFolderStays() throws Exception {
		int[] looks = {0};
		File in = new File(root.toString()) {
			@Override
			public File getCanonicalFile() throws IOException {
				if (++looks[0] == 2) {
					assertTrue(new File(root, MAIN).delete());
					write(MAIN + "/diary.txt", TYPED);
				}
				return super.getCanonicalFile();
			}
		};
		new DirectoryProjectFiles(in).delete(ProjectPath.of(MAIN),
				ProjectFiles.revision(Files.readAllBytes(
						new File(root, MAIN).toPath())));
		assertTrue(looks[0] < 2 || TYPED.equals(text(MAIN + "/diary.txt")));
		assertFalse(new File(root, MAIN).isFile());
	}

	@Test
	public void aFolderWithALinkStays() throws Exception {
		write(COPY + "/sub/extra.glsl", "float old;\n");
		File link = new File(root, COPY + "/sub/link.glsl");
		Files.createSymbolicLink(link.toPath(), new File(root, MAIN).toPath());
		begin();
		Applying.goOn(files, COPY);
		assertTrue(Files.isSymbolicLink(link.toPath()));
	}

	// Right as the provider is told to delete the folder it was in.
	@Test
	public void whatComesIntoAFolderOnSafStays() throws Exception {
		String sub = COPY + "/sub";
		FakeDocuments documents = new FakeDocuments() {
			@Override
			public void delete(String id) throws IOException {
				if (nodes.get(id).folder) {
					put(sub + "/diary.txt", TYPED);
				}
				super.delete(id);
			}
		};
		documents.put(MANIFEST, text(MANIFEST));
		documents.put(MAIN, "float mine;\n");
		documents.put(sub + "/extra.glsl", "float old;\n");
		documents.put("glow/glow.glsl", "float its;\n");
		files = WaitingUpdates.in(new SafProjectFiles(documents,
				documents.root.id, true), updates);
		begin();
		Applying.goOn(files, COPY);
		assertFalse(files.exists(ProjectPath.of(sub + "/extra.glsl")));
		// Nobody deleted the folder, so nothing came in.
		assertTrue(files.exists(ProjectPath.of(sub)));
	}

	// Decided, begun, and decided anew before it goes on, as an app of before
	// let the editor do.
	private byte[] decided(String late) throws Exception {
		LibraryUpdate.Compared merge = sheet().merge();
		merge.half().write(files, merge.take().clashes());
		ProjectPath draft = merge.half().merged("glow.glsl");
		Applying.save(files, draft, "float both;\n");
		merge = sheet();
		UpdateLog.begin(files, merge, merge.take(), false);
		updates.write(COPY, "glow.glsl", new WaitingUpdates.Draft(
				updates.draft(COPY, "glow.glsl").yours(),
				late.getBytes(StandardCharsets.UTF_8)));
		return updates.read(COPY, WaitingUpdates.ZIP);
	}

	// What is typed from then on is for the library's file.
	@Test
	public void aTextIsNotWrittenOnceItsUpdateIsBegun() throws Exception {
		decided("float both;\n");
		ProjectPath draft = ProjectPath.of(HalfUpdate.folder(COPY) +
				"/glow.glsl");
		String is = ProjectFiles.revision("float both;\n".getBytes(
				StandardCharsets.UTF_8));
		assertTrue(files.write(draft, TYPED.getBytes(StandardCharsets.UTF_8),
				is) instanceof ProjectStore.Refused refused &&
				refused.said().kind() == Said.Kind.IS_GONE);
		assertEquals(0, Applying.goOn(files, COPY).kept().size());
		assertEquals("float both;\n", text(MAIN));
	}

	@Test
	public void aNameChangedInWhatWaitsStopsAndLosesNothing()
			throws Exception {
		for (String name : new String[]{"shadereditor-update",
				"glow/glow.glsl"}) {
			open();
			byte[] zip = decided(TYPED);
			int at = new String(zip, StandardCharsets.ISO_8859_1).indexOf(name);
			zip[at + name.length() - 6] ^= 1;
			updates.write(COPY, WaitingUpdates.ZIP, zip);
			assertFalse(LibraryUpdate.canAbort(files, COPY));
			UpdateLog log = Applying.goOn(files, COPY);
			assertEquals("float both;\n", text(MAIN));
			assertEquals(1, log.kept().size());
			assertEquals(TYPED, text(log.kept().get(0) + "/glow.glsl"));
			assertFalse(UpdateLog.lies(files, COPY));
		}
	}

	@Test
	public void whatWaitsAloneWithADamagedNameCanBeGivenUp()
			throws Exception {
		LibraryUpdate.Compared merge = sheet().merge();
		merge.half().write(files, merge.take().clashes());
		byte[] zip = updates.read(COPY, WaitingUpdates.ZIP);
		zip[30] ^= 1;
		updates.write(COPY, WaitingUpdates.ZIP, zip);
		assertThrows(LibraryAdding.Refused.class, this::sheet);
		assertTrue(LibraryUpdate.canAbort(files, COPY));
	}

	// A licence, say, that both libraries have.
	@Test
	public void theSameTextInTwoLibrariesIsKeptForBoth() throws Exception {
		write("glow/shader-project.json",
				"{\"libraries\": {\"noise\": \"a/noise@2\"}}\n");
		write("glow/lib/noise/noise.glsl", "float noise;\n");
		write("glow/lib/noise/credits.txt", "theirs\n");
		write("glow/credits.txt", "its\n");
		begin();
		write(COPY + "/credits.txt", TYPED);
		write("Sunset/lib/noise/credits.txt", TYPED);
		assertEquals(2, Applying.goOn(files, COPY).kept().size());
		assertEquals(TYPED, text(COPY + " old/credits.txt"));
		assertEquals(TYPED, text("Sunset/lib/noise old/credits.txt"));
	}

	@Test
	public void aDamagedOneCanBeGivenUp() throws Exception {
		begin();
		byte[] whole = updates.read(COPY, WaitingUpdates.LOG);
		int damaged = 0;
		for (int i = 0; i < whole.length; ++i) {
			for (int to : new int[]{0, 1, 0x7f, 0xff}) {
				byte[] log = whole.clone();
				log[i] = (byte) to;
				updates.write(COPY, WaitingUpdates.LOG, log);
				// Nothing of it is believed.
				assertEquals("" + i, whole[i] != (byte) to,
						LibraryUpdate.canAbort(files, COPY));
				damaged += whole[i] != (byte) to ? 1 : 0;
			}
		}
		assertTrue("" + damaged, damaged > 0);
		updates.write(COPY, WaitingUpdates.LOG, new byte[]{0, 0, 'c'});
		LibraryUpdate.abort(files, COPY);
		assertFalse(UpdateLog.lies(files, COPY));
		assertEquals("float mine;\n", text(MAIN));
	}
}
