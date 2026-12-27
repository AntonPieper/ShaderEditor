package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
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
	// How the lines of the library end, and a file the editor has open.
	private String end = "\n";
	private String open;

	private static final class Killed extends RuntimeException {
	}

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
		write("Sunset/main.frag", "void main() {}\n");
		manifest(1);
		for (Map.Entry<String, String> file : version(1).entrySet()) {
			write(COPY + "/" + file.getKey(), file.getValue());
		}
		write(COPY + "/glow.glsl", ONE.replace("1.0", "1.5")
				.replace("\n", end));
		write(COPY + "/mine.glsl", "float mine;\n");
	}

	private DirectoryProjectFiles files() {
		return new DirectoryProjectFiles(root);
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

	// As the app does it: the manifest and the mark say which version is the
	// base and, after a cut, which one the update goes to.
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
		int to = published.to > 0 ? published.to : newest;
		return LibraryUpdate.comparePublished(files(), texts,
				ProjectPath.of(COPY), published.value, site(to), gone ? null
						: site(published.base), null, 9_000_000_000_000L,
				"%s old");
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

	// The update to version to, and the manifest that says it.
	private void update(int to) throws Exception {
		LibraryUpdate.Compared compared = compare(to, false);
		assertNull(compared.take().refused());
		LibraryUpdate.apply(files(), compared.take(), false);
		manifest(LibraryAdding.version(compared.published()));
		LibraryUpdate.named(files(), ProjectPath.of(COPY));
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
		LibraryUpdate.apply(files(), compared.take(), false);
		assertEquals(version(2), all());
	}

	// Cut off at each change of files; the site has version 3 by then.
	@Test
	public void whatWasCutOffGoesToTheSameEndWhenANewerVersionCame()
			throws Exception {
		open();
		update(2);
		Map<String, String> two = all();
		update(3);
		Map<String, String> three = all();
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			open();
			try {
				LibraryUpdate.apply(dying(n), compare(2, false).take(), false);
				killed = false;
			} catch (Killed e) {
				LibraryUpdate.Compared compared = compare(3, false);
				if (compared.cut()) {
					assertEquals("after " + n, "mira/glow@2",
							compared.published());
				}
			}
			if (killed) {
				update(3);
				if (!all().equals(three)) {
					update(3);
				}
			} else {
				manifest(2);
				LibraryUpdate.named(files(), ProjectPath.of(COPY));
				assertEquals(two, all());
				update(3);
			}
			assertEquals("after " + n, three, all());
		}
	}

	// The version the cut update went to is gone: nothing is merged twice.
	@Test
	public void withoutTheVersionItWentToNothingIsMerged() throws Exception {
		open();
		try {
			LibraryUpdate.apply(dying(2), compare(2, false).take(), false);
			throw new AssertionError("not killed");
		} catch (Killed e) {
			OpenProject.FolderTexts texts = texts();
			LibraryUpdate.Compared compared = LibraryUpdate.comparePublished(
					files(), texts, ProjectPath.of(COPY), "mira/glow@1",
					site(3), site(1), null, 0, "%s old");
			assertTrue(compared.unknown());
			assertNull(compared.take().lost());
		}
	}

	// What is missing in it is not what the user deleted.
	@Test
	public void anEmptyCopyThatWasCutOffStillTakesAll() throws Exception {
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			open();
			for (File file : new File(root, COPY).listFiles()) {
				assertTrue(file.delete());
			}
			try {
				LibraryUpdate.apply(dying(n), compare(3, false).take(), false);
				killed = false;
			} catch (Killed e) {
				LibraryUpdate.apply(files(), compare(3, false).take(), false);
			}
			assertEquals("after " + n, version(3), all());
		}
	}

	// Files of several versions are never merged, though the site has the
	// version the manifest names.
	@Test
	public void aReplacementThatWasCutOffIsNotMergedLater() throws Exception {
		boolean killed = true;
		for (int n = 0; killed; ++n) {
			open();
			try {
				LibraryUpdate.apply(dying(n), compare(2, true).take(), false);
				killed = false;
			} catch (Killed e) {
				// The next look finds the version again.
			}
			LibraryUpdate.Compared compared = compare(3, false);
			assertEquals("after " + n, n > 0, compared.unknown());
			if (n > 0) {
				assertNull(compared.take().lost());
				LibraryUpdate.apply(files(), compared.take(), false);
				assertEquals("after " + n, version(3), all());
				manifest(3);
				// Killed before the mark went: all was done.
				assertEquals(false, compare(3, false).unknown());
			}
		}
	}

	// As an app of before there was a merge left it.
	@Test
	public void theMarkOfAnOlderAppIsOneOfAReplacement() throws Exception {
		open();
		write(COPY + "/.updating", "mira/glow@2");
		assertTrue(compare(3, false).unknown());
	}

	// Killed once the manifest was stored, before the mark went.
	@Test
	public void theMarkOfADoneUpdateHidesNothingOfTheNext() throws Exception {
		open();
		LibraryUpdate.apply(files(), compare(2, false).take(), false);
		manifest(2);
		LibraryUpdate.Compared compared = compare(3, false);
		assertEquals(Set.of("glow.glsl", "mine.glsl"), compared.yours());
		assertEquals(LibraryUpdate.State.MERGED,
				compared.take().files().get("glow.glsl"));
	}

	// What was typed into an empty copy that was cut off is the user's.
	@Test
	public void whatIsWrittenAfterTheCutCountsAsTheUsers() throws Exception {
		open();
		for (File file : new File(root, COPY).listFiles()) {
			assertTrue(file.delete());
		}
		try {
			LibraryUpdate.apply(dying(3), compare(2, false).take(), false);
			throw new AssertionError("not killed");
		} catch (Killed e) {
			write(COPY + "/glow.glsl", "float mine;\n");
			assertEquals(Set.of("glow.glsl"), compare(2, false).yours());
		}
	}

	// It needs a library whose folder has the name the old files would get.
	@Test
	public void whatComesAlongIsNotWrittenOverTheKeptFiles() throws Exception {
		open();
		String need = "glow old";
		SiteLibrary glow = new SiteLibrary("mira/glow", 2, Map.of(),
				"glow.glsl", ONE.replace("1.0", "7.0"));
		SiteLibrary helper = new SiteLibrary("tim/helper", 1, Map.of(),
				"glow.glsl", "float helper;\n");
		LibraryUpdate.Side take = LibraryUpdate.comparePublished(files(),
				texts(), ProjectPath.of(COPY), "mira/glow@1",
				new LibraryAdding.Source(ZipProjectFiles.library("glow",
						Map.of(need, "tim/helper@1"), Map.of(
								"glow", ZipProjectFiles.of(
										glow.files.get(glow.zip)),
								need, ZipProjectFiles.of(
										helper.files.get(helper.zip)))),
						ProjectPath.of("glow"), "glow", "mira/glow@2", false,
						Set.of()), site(1), null, 0, "%s old").take();
		assertEquals(Set.of("glow.glsl"), take.lost());
		LibraryUpdate.apply(files(), take, true);
		assertEquals(ONE.replace("1.0", "1.5"), new String(
				Files.readAllBytes(new File(root, take.keep() + "/glow.glsl")
						.toPath()), StandardCharsets.UTF_8));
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
			// The same again, with the file open after a kill.
			open();
			LibraryUpdate.apply(files(), compare(2, false).take(), false);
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
		LibraryUpdate.Side take = LibraryUpdate.comparePublished(files(),
				write(old.replace("float c", "float mine")),
				ProjectPath.of(COPY), "mira/glow@1",
				glow(2, "\ufeff" + old.replace("float b", "float d")),
				glow(1, "\ufeff" + old), null, 0, "%s old").take();
		assertEquals(LibraryUpdate.State.MERGED,
				take.files().get("glow.glsl"));
		LibraryUpdate.apply(files(), take, false);
		assertEquals("float a;\nfloat d;\n\n\nfloat mine;\n",
				all().get("glow.glsl"));
	}

	@Test
	public void aLibraryMayChangeAllItsLineEnds() throws Exception {
		open();
		LibraryUpdate.Side take = LibraryUpdate.comparePublished(files(),
				texts(), ProjectPath.of(COPY), "mira/glow@1",
				glow(2, TWO.replace("\n", "\r\n")), glow(1, ONE), null, 0,
				"%s old").take();
		assertEquals(Set.of(), take.lost());
		LibraryUpdate.apply(files(), take, false);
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
