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

	private static final class Killed extends RuntimeException {
	}

	private static Map<String, String> version(int number) {
		Map<String, String> files = new TreeMap<>();
		files.put("glow.glsl", number == 1 ? ONE : number == 2 ? TWO : THREE);
		files.put("LICENSE", "MIT\n");
		if (number > 1) {
			files.put("more.glsl", "float more" + number + ";\n");
		}
		return files;
	}

	private static LibraryAdding.Source site(int number) throws Exception {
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
		write(COPY + "/glow.glsl", ONE.replace("1.0", "1.5"));
		write(COPY + "/mine.glsl", "float mine;\n");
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
				ProjectPath.of(COPY), site(to), gone ? null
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
					files(), texts, ProjectPath.of(COPY), site(3), site(1),
					null, 0, "%s old");
			assertTrue(compared.unknown());
			assertNull(compared.take().lost());
		}
	}
}
