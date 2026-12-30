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
				// It throws nothing, whatever is said of it.
				damaged += LibraryUpdate.canAbort(files, COPY) ? 1 : 0;
			}
		}
		assertTrue("" + damaged, damaged > 0);
		updates.write(COPY, WaitingUpdates.LOG, new byte[]{0, 0, 'c'});
		LibraryUpdate.abort(files, COPY);
		assertFalse(UpdateLog.lies(files, COPY));
		assertEquals("float mine;\n", text(MAIN));
	}
}
