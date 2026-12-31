package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.community.SiteLibrary;

// An update of a published library, with what the site keeps of the version
// the copy is of as the base.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LibraryUpdateCommunityTest {
	private static final String COPY = "Sunset/lib/glow";
	private static final String ONE = "float a() { return 1.0; }\n\n\n\n" +
			"float b() { return 2.0; }\n";
	// Version 2 changes b, version 3 both b again and adds a file.
	private static final String TWO = ONE.replace("2.0", "20.0");
	private static final String THREE = TWO.replace("20.0", "30.0");

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private File root;
	private WaitingUpdates updates;
	// How the lines of the library end, and a file the editor has open.
	private String end = "\n";
	private String open;

	private Map<String, String> version(int number) {
		Map<String, String> files = new TreeMap<>();
		files.put("glow.glsl", number == 1 ? ONE : number == 2 ? TWO : THREE);
		files.put("LICENSE", "MIT\n");
		files.put("same.glsl", "float same;\n");
		if (number > 1) {
			files.put("more.glsl", "float more" + number + ";\n");
		}
		for (Map.Entry<String, String> file : files.entrySet()) {
			file.setValue(file.getValue().replace("\n", end));
		}
		return files;
	}

	private LibraryAdding.Source site(int number) throws Exception {
		Map<String, String> files = version(number);
		String[] pairs = new String[2 * files.size()];
		int i = 0;
		for (Map.Entry<String, String> file : files.entrySet()) {
			pairs[i++] = file.getKey();
			pairs[i++] = file.getValue();
		}
		SiteLibrary made = new SiteLibrary("mira/glow", number, Map.of(),
				pairs);
		return new LibraryAdding.Source(ZipProjectFiles.library("glow",
				Map.of(), Map.of("glow", ZipProjectFiles.of(
						made.files.get(made.zip)))), ProjectPath.of("glow"),
				"glow", "mira/glow@" + number, false, Set.of());
	}

	private void write(String path, String text) throws IOException {
		File file = new File(root, path);
		assertTrue(file.getParentFile().isDirectory() ||
				file.getParentFile().mkdirs());
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private void manifest(int version) throws IOException {
		write("Sunset/shader-project.json",
				"{\"libraries\": {\"glow\": \"mira/glow@" + version + "\"}}\n");
	}

	// A copy of version 1 with a line of the user's and a file of theirs.
	private void open() throws IOException {
		root = new File(folder.newFolder(), "project");
		updates = new WaitingUpdates(new File("/updates"), new MemoryDisk());
		write("Sunset/main.frag", "void main() {}\n");
		manifest(1);
		for (Map.Entry<String, String> file : version(1).entrySet()) {
			write(COPY + "/" + file.getKey(), file.getValue());
		}
		write(COPY + "/glow.glsl", ONE.replace("1.0", "1.5")
				.replace("\n", end));
		write(COPY + "/mine.glsl", "float mine;\n");
	}

	private ProjectStore files() {
		return WaitingUpdates.in(new DirectoryProjectFiles(root), updates);
	}

	private OpenProject.FolderTexts texts() throws IOException {
		ProjectOnDisk disk = new ProjectOnDisk(root.getParentFile());
		if (open != null) {
			disk.project.load(ProjectPath.of(COPY + "/" + open),
					ProjectStore.UNKNOWN, problem -> assertNull(problem));
			disk.settle();
		}
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		return texts[0];
	}

	// As the app does it: the manifest says which version is the base.
	private LibraryUpdate.Compared compare(int newest, boolean gone)
			throws Exception {
		OpenProject.FolderTexts texts = texts();
		LibraryUpdate.Published published;
		try {
			LibraryUpdate.compare(files(), texts, ProjectPath.of(COPY), null,
					0, "%s old");
			throw new AssertionError("not published");
		} catch (LibraryUpdate.Published e) {
			published = e;
		}
		return LibraryUpdate.comparePublished(files(), texts,
				ProjectPath.of(COPY), published.value, site(newest),
				gone || published.base == 0 ? null : site(published.base),
				null, 9_000_000_000_000L, "%s old");
	}

	private Map<String, String> all() throws IOException {
		Map<String, String> all = new TreeMap<>();
		for (File file : new File(root, COPY).listFiles()) {
			if (!file.getName().startsWith(".")) {
				all.put(file.getName(), new String(Files.readAllBytes(
						file.toPath()), StandardCharsets.UTF_8));
			}
		}
		return all;
	}

	private void update(int to) throws Exception {
		LibraryUpdate.Compared compared = compare(to, false);
		assertNull(compared.take().refused());
		assertEquals(to, Applying.take(files(), compared, false).version());
	}

	@Test
	public void theUsersChangesStayAndAnUntouchedFileIsReplaced()
			throws Exception {
		open();
		LibraryUpdate.Compared compared = compare(2, false);
		assertEquals(Set.of("glow.glsl", "mine.glsl"), compared.yours());
		assertEquals(Set.of(), compared.take().lost());
		assertEquals(LibraryUpdate.State.MERGED,
				compared.take().files().get("glow.glsl"));
		update(2);
		assertEquals(TWO.replace("1.0", "1.5"), all().get("glow.glsl"));
		assertEquals("float mine;\n", all().get("mine.glsl"));
	}

	@Test
	public void withoutTheBaseItIsAsBeforeAndSaysSo() throws Exception {
		open();
		LibraryUpdate.Compared compared = compare(2, true);
		assertTrue(compared.unknown());
		assertNull(compared.take().lost());
		Applying.take(files(), compared, false);
		assertEquals(version(2), all());
	}

	// Files of two versions, and nothing says which file is of which.
	@Test
	public void whatAnotherDeviceLeftCutOffIsReplacedAsAWhole() throws Exception {
		open();
		write(COPY + "/.updating", "mira/glow@2");
		LibraryUpdate.Compared compared = compare(3, false);
		assertTrue(compared.unknown() && compared.cut());
		assertNull(compared.take().lost());
		assertNull(compared.later());
		Applying.take(files(), compared, false);
		assertEquals(version(3), all());
		assertFalse(compare(3, false).cut());
	}

	// It needs a library whose folder has the name the old files would get.
	@Test
	public void whatComesAlongIsNotWrittenOverTheKeptFiles() throws Exception {
		open();
		String need = "glow old";
		SiteLibrary glow = new SiteLibrary("mira/glow", 2, Map.of(),
				"glow.glsl", ONE.replace("2.0", "7.0"));
		SiteLibrary helper = new SiteLibrary("tim/helper", 1, Map.of(),
				"glow.glsl", "float helper;\n");
		LibraryUpdate.Compared compared = LibraryUpdate.comparePublished(files(),
				texts(), ProjectPath.of(COPY), "mira/glow@1",
				new LibraryAdding.Source(ZipProjectFiles.library("glow",
						Map.of(need, "tim/helper@1"), Map.of(
								"glow", ZipProjectFiles.of(
										glow.files.get(glow.zip)),
								need, ZipProjectFiles.of(
										helper.files.get(helper.zip)))),
						ProjectPath.of("glow"), "glow", "mira/glow@2", false,
						Set.of()), site(1), null, 0, "%s old");
		Applying.take(files(), compared, true);
		assertEquals(ONE.replace("1.0", "1.5"), new String(
				Files.readAllBytes(new File(root, compared.take().keep() +
						"/glow.glsl").toPath()), StandardCharsets.UTF_8));
	}

	// The editor's text has no such line ends, the library's files do.
	@Test
	public void lineEndsAreNoChangeOfTheUsers() throws Exception {
		end = "\r\n";
		for (String file : new String[]{null, "glow.glsl", "same.glsl"}) {
			open();
			open = file;
			LibraryUpdate.Compared compared = compare(2, false);
			assertEquals(file, Set.of("glow.glsl", "mine.glsl"),
					compared.yours());
			assertEquals(file, Map.of("glow.glsl", LibraryUpdate.State.MERGED,
					"more.glsl", LibraryUpdate.State.NEW),
					compared.take().files());
			update(2);
			assertEquals(file, TWO.replace("1.0", "1.5").replace("\n", end),
					all().get("glow.glsl"));
			assertTrue(file, compare(2, false).same());
		}
	}

	// As Git on Windows may leave them, though the library has others.
	@Test
	public void aCopyWithOtherLineEndsIsMerged() throws Exception {
		open();
		write(COPY + "/glow.glsl", ONE.replace("1.0", "1.5")
				.replace("\n", "\r\n"));
		write(COPY + "/same.glsl", "float same;\r\n");
		assertEquals(Set.of("glow.glsl", "mine.glsl"),
				compare(2, false).yours());
		update(2);
		assertEquals(TWO.replace("1.0", "1.5"), all().get("glow.glsl"));
		assertEquals("float same;\r\n", all().get("same.glsl"));
	}

	// Beside the first line, which a mark is on, the library changes one.
	@Test
	public void aByteOrderMarkIsNoChangeEither() throws Exception {
		open();
		String old = "float a;\nfloat b;\n\n\nfloat c;\n";
		LibraryUpdate.Compared compared = LibraryUpdate.comparePublished(files(),
				write(old.replace("float c", "float mine")),
				ProjectPath.of(COPY), "mira/glow@1",
				glow(2, "\ufeff" + old.replace("float b", "float d")),
				glow(1, "\ufeff" + old), null, 0, "%s old");
		assertEquals(LibraryUpdate.State.MERGED,
				compared.take().files().get("glow.glsl"));
		Applying.take(files(), compared, false);
		assertEquals("float a;\nfloat d;\n\n\nfloat mine;\n",
				all().get("glow.glsl"));
	}

	@Test
	public void aLibraryMayChangeAllItsLineEnds() throws Exception {
		open();
		LibraryUpdate.Compared compared = LibraryUpdate.comparePublished(files(),
				texts(), ProjectPath.of(COPY), "mira/glow@1",
				glow(2, TWO.replace("\n", "\r\n")), glow(1, ONE), null, 0,
				"%s old");
		assertEquals(Set.of(), compared.take().lost());
		Applying.take(files(), compared, false);
		assertEquals(TWO.replace("1.0", "1.5").replace("\n", "\r\n"),
				all().get("glow.glsl"));
	}

	private OpenProject.FolderTexts write(String glow) throws IOException {
		write(COPY + "/glow.glsl", glow);
		return texts();
	}

	private static LibraryAdding.Source glow(int version, String text)
			throws Exception {
		SiteLibrary made = new SiteLibrary("mira/glow", version, Map.of(),
				"glow.glsl", text);
		return new LibraryAdding.Source(ZipProjectFiles.library("glow",
				Map.of(), Map.of("glow", ZipProjectFiles.of(
						made.files.get(made.zip)))), ProjectPath.of("glow"),
				"glow", "mira/glow@" + version, false, Set.of());
	}
}
