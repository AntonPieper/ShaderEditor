package de.markusfisch.android.shadereditor.project;

import android.app.Application;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.runner.RunWith;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipFile;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ShareListTest {
	private static final String MAIN = "void main() {}\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private void write(String path, String text) throws IOException {
		write(path, text.getBytes(StandardCharsets.UTF_8));
	}

	private void write(String path, byte[] bytes) throws IOException {
		File file = new File(temp.getRoot(), "root/" + path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), bytes);
	}

	private ShareList list(String folder, String running)
			throws IOException {
		return ShareList.of(new DirectoryProjectFiles(
				new File(temp.getRoot(), "root")), folder != null
				? ProjectPath.of(folder) : null, null, running != null
				? ProjectPath.of(running) : null, Set.of(),
				(files, entry) -> OwnNumbers.NONE, BuiltinNames.ALL);
	}

	private static List<String> names(List<ShareList.Line> lines) {
		List<String> names = new ArrayList<>();
		for (ShareList.Line line : lines) {
			names.add(line.name() + " " + line.count() + " " +
					line.bytes());
		}
		return names;
	}

	private static List<String> files(ShareList list) {
		List<String> files = new ArrayList<>();
		for (ShareList.Line line : list.others()) {
			files.addAll(line.files());
		}
		return files;
	}

	private File zip(ShareList list, List<String> more) throws IOException {
		return list.write(more, new File(temp.getRoot(), "shared"), "Ink",
				null, null, 1f, "1", 1794751402000L, () -> true,
				BuiltinNames.ALL);
	}

	private static Set<String> entries(File file) throws IOException {
		try (ZipFile zip = new ZipFile(file)) {
			Set<String> names = new TreeSet<>();
			zip.stream().forEach(entry -> names.add(entry.getName()));
			return names;
		}
	}

	private void ink() throws IOException {
		write("Ink/main.frag", "#include \"lib/a/a.glsl\"\n" +
				"#include \"lib/b.glsl\"\n#include \"gone.glsl\"\n" +
				"#include \"../shared.glsl\"\n" + MAIN);
		write("Ink/lib/a/a.glsl", "");
		write("Ink/lib/b.glsl", "\n");
		write("Ink/lib/unused.glsl", "12");
		write("Ink/README.md", "12345");
		write("Ink/Saved/one.state", new byte[1000]);
		write("Ink/Saved/deep/two.state", new byte[500]);
		write("Ink/.git/HEAD", "ref");
		write("Ink/.hidden", "h");
		write("shared.glsl", "");
		write("elsewhere.frag", MAIN);
	}

	// Only the app knows its mark of old files it laid aside.
	@Test
	public void theMarkOfAnOldCopyIsNotOffered() throws IOException {
		write("Ink/main.frag", MAIN);
		write("Ink/lib/glow old/.aside", "");
		write("Ink/lib/glow old/glow.glsl", "1");
		assertEquals(List.of("lib 1 1"), names(list("Ink", null).others()));
		assertEquals(List.of("glow.glsl 1 1"),
				names(list("Ink/lib/glow old", null).others()));
	}

	@Test
	public void whatIsNeededIsApartFromEveryOtherFile() throws IOException {
		ink();
		ShareList list = list("Ink", null);
		assertEquals("Ink/main.frag", list.needed().entry().toString());
		long main = new File(temp.getRoot(), "root/Ink/main.frag").length();
		assertEquals(List.of("main.frag 1 " + main, "lib 2 1",
				"../shared.glsl 1 0", "gone.glsl 0 0"), names(list.needs()));
		assertEquals(List.of(".git 1 3", ".hidden 1 1", "lib 1 2",
				"README.md 1 5", "Saved 2 1500"),
				names(list.others()));
	}

	@Test
	public void whatIsChosenGoesAlongHiddenOnesToo() throws IOException {
		ink();
		ShareList list = list("Ink", null);
		File file = zip(list, List.of("Ink/README.md", "Ink/.git/HEAD",
				"Ink/Saved/one.state"));
		assertEquals(new TreeSet<>(Set.of(LibraryArchive.FACTS,
				"Ink/main.frag", "Ink/lib/a/a.glsl", "Ink/lib/b.glsl",
				"shared.glsl", "Ink/README.md", "Ink/.git/HEAD",
				"Ink/Saved/one.state")), entries(file));
		try (ZipFile zip = new ZipFile(file)) {
			assertArrayEquals("12345".getBytes(StandardCharsets.UTF_8),
					zip.getInputStream(zip.getEntry("Ink/README.md"))
							.readAllBytes());
		}
	}

	@Test
	public void twoNamesThatDifferByCaseAreRefusedByName()
			throws IOException {
		// The Mac's own disk holds only one of them.
		ProjectStore both = new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return path.toString().startsWith("Ink/r") ||
						path.toString().startsWith("Ink/R")
						? new Content(new byte[1], "") : null;
			}

			@Override
			public Listing list(ProjectPath folder) {
				return new Entries(List.of(
						new Entry("readme.MD", false, 1, UNKNOWN),
						new Entry("README.md", false, 1, UNKNOWN)));
			}
		};
		ShareList list = ShareList.of(both, ProjectPath.of("Ink"), null, null,
				Set.of(), (files, entry) -> OwnNumbers.NONE,
				BuiltinNames.ALL);
		assertEquals(List.of("Ink/README.md", "Ink/readme.MD"), files(list));
		String why = assertThrows(IOException.class, () -> zip(list,
				List.of("Ink/README.md", "Ink/readme.MD"))).getMessage();
		assertTrue(why, why.contains("README.md") &&
				why.contains("differ only by case"));
	}

	@Test
	public void aFileGoneSinceIsNamed() throws IOException {
		ink();
		ShareList list = list("Ink", null);
		assertTrue(new File(temp.getRoot(), "root/Ink/README.md").delete());
		assertEquals("File not found: Ink/README.md", assertThrows(
				IOException.class, () -> zip(list, List.of("Ink/README.md")))
				.getMessage());
	}

	// The one chosen reads a picture that is there, unticked, and one that
	// is not; what goes along anyway is not named.
	@Test
	public void aChosenShaderNamesWhatItWouldLack() throws IOException {
		ink();
		write("Ink/old.frag", "#include \"lib/b.glsl\"\n" +
				"#include \"lib/unused.glsl\"\n#include \"no.glsl\"\n" + MAIN);
		ShareList list = list("Ink", null);
		assertEquals(List.of("Ink/lib/unused.glsl", "Ink/no.glsl"),
				list.lacks(List.of("Ink/old.frag"), BuiltinNames.ALL,
						() -> true));
		assertEquals(List.of("Ink/no.glsl"), list.lacks(List.of(
				"Ink/old.frag", "Ink/lib/unused.glsl"), BuiltinNames.ALL,
				() -> true));
	}

	// A main.frag makes its folder one shader in the archive too; another
	// name does so only with the manifest, which goes once, without the path
	// to a library of one's own.
	@Test
	public void anArchiveOfAMainShaderNamesIt() throws IOException {
		String manifest = "{\"entry\": \"wide.frag\", \"libraries\": " +
				"{\"mine\": \"../mine\"}}";
		write("Ink/shader-project.json", manifest);
		write("Ink/wide.frag", MAIN);
		write("Ink/README.md", "12345");
		ShareList list = list("Ink", null);
		assertEquals(MAIN, list.needed().text());
		String wide = "Ink/wide.frag";
		String names = "Ink/shader-project.json";
		File zip = zip(list, List.of("Ink/README.md"));
		assertTrue(entries(zip).containsAll(Set.of(wide, names)));
		try (ZipFile read = new ZipFile(zip)) {
			assertFalse(new String(read.getInputStream(read.getEntry(names))
					.readAllBytes(), StandardCharsets.UTF_8)
					.contains("../mine"));
		}
		assertTrue(entries(zip(list, List.of("Ink/README.md", names)))
				.containsAll(Set.of(wide, names)));
		// Alone in one, as a text too long to be handed over is.
		assertTrue(entries(list.needed().write(new File(temp.getRoot(),
				"shared"), "Ink", null, null, 1f, "1", 1794751402000L))
				.contains(names));
	}

	// The outer folder is the shader, though the inner one is one too.
	@Test
	public void anEntryInAFolderThatIsAShaderBringsItsOwn()
			throws IOException {
		write("Ink/shader-project.json", "{\"entry\": \"in/main.frag\"}");
		write("Ink/in/main.frag", "#include \"a.glsl\"\n" + MAIN);
		write("Ink/in/a.glsl", "");
		assertTrue(list("Ink", null).needed().files().containsKey(
				"Ink/shader-project.json"));
	}

	// Of a name that is a folder's, and none by case.
	@Test
	public void anEntryIsAFile() throws IOException {
		write("Ink/main.frag", MAIN);
		write("Ink/src/a.frag", MAIN);
		for (String entry : new String[]{"src", "Main.frag", "../a.frag",
				"/main.frag"}) {
			write("Ink/shader-project.json", "{\"entry\": \"" + entry +
					"\"}");
			assertEquals(entry, "Ink/main.frag", list("Ink", null).needed()
					.entry().toString());
		}
	}

	@Test
	public void theManifestSaysTheShader() throws IOException {
		write("Ink/shader-project.json", "{\"entry\": \"a.frag\"}");
		assertEquals(List.of("a.frag 0 0"), names(list("Ink", null).needs()));
		write("Ink/main.frag", MAIN);
		assertEquals("Ink/main.frag",
				list("Ink", null).needed().entry().toString());
		write("Ink/a.frag", MAIN);
		assertEquals("Ink/a.frag",
				list("Ink", null).needed().entry().toString());
	}

	@Test
	public void aBrokenManifestIsSaid() throws IOException {
		write("Ink/shader-project.json", "{\"projectVersion\": 7}");
		write("Ink/main.frag", MAIN);
		ShareList list = list("Ink", null);
		assertEquals("Ink/main.frag", list.needed().entry().toString());
		assertEquals("Unsupported projectVersion 7, this app reads version 1; update the app; if no newer app wrote this, write 1",
				list.others().get(0).problem().english());
		write("Ink/shader-project.json", "{}");
		assertNull(list("Ink", null).others().get(0).problem());
	}

	// What runs, where it is in the folder.
	@Test
	public void aFolderThatIsNoProjectNeedsNothing() throws IOException {
		write("Studies/a.frag", MAIN);
		write("Studies/b.frag", MAIN);
		ShareList list = list("Studies", "Other/c.frag");
		assertNull(list.needed().entry());
		assertEquals(List.of(), list.needs());
		assertEquals(List.of("Studies/a.frag", "Studies/b.frag"),
				files(list));
		assertEquals("Studies/b.frag", list("Studies", "Studies/b.frag")
				.needed().entry().toString());
		assertTrue(zip(list, List.of("Studies/a.frag")).length() > 0);
	}

	@Test
	public void aLargeFolderIsListedAndTheLimitHolds() throws IOException {
		write("Ink/main.frag", MAIN);
		for (int i = 0; i < 2000; ++i) {
			write("Ink/many/" + i + ".txt", "12");
		}
		try (var large = new java.io.RandomAccessFile(new File(
				temp.getRoot(), "root/Ink/large.bin"), "rw")) {
			large.setLength(200_000_000);
		}
		ShareList list = list("Ink", null);
		assertEquals(List.of("large.bin 1 200000000", "many 2000 4000"),
				names(list.others()));
		assertThrows(IOException.class, () -> zip(list,
				List.of("Ink/large.bin")));
		try (ZipFile zip = new ZipFile(zip(list,
				list.others().get(1).files()))) {
			assertEquals(2002, zip.size());
		}
	}

	// A manifest that goes along names no folder of one's own, as one that
	// is needed.
	@Test
	public void aChosenManifestLeavesWithoutOwnPaths() throws IOException {
		write("Ink/main.frag", MAIN);
		write("Ink/shader-project.json",
				"{\"libraries\": {\"a\": \"../mine/a\"}}");
		try (ZipFile zip = new ZipFile(zip(list("Ink", null),
				List.of("Ink/shader-project.json")))) {
			assertFalse(new String(zip.getInputStream(zip.getEntry(
					"Ink/shader-project.json")).readAllBytes(),
					StandardCharsets.UTF_8).contains("mine"));
		}
	}

	// From the shader alone, as the button in Android's sheet asks: that of
	// a pass is its project's folder, that of a loose one the one it is in.
	@Test
	public void theFolderOfAShaderIsFound() throws IOException {
		ink();
		write("Ink/passes/blur.frag", MAIN);
		write("Studies/a.frag", MAIN);
		for (String[] each : new String[][]{{"Ink/main.frag", "Ink"},
				{"Ink/passes/blur.frag", "Ink"}, {"Studies/a.frag", "Studies"}}) {
			ShareList list = ShareList.of(new DirectoryProjectFiles(new File(
					temp.getRoot(), "root")), null, ProjectPath.of(each[0]),
					null, Set.of(), (files, entry) -> OwnNumbers.NONE,
					BuiltinNames.ALL);
			assertEquals(each[1], list.folder());
			assertEquals(each[0], list.needed().entry().toString());
		}
	}

	@Test
	public void theRootOfAFolderIsListed() throws IOException {
		write("main.frag", MAIN);
		write("notes.txt", "1");
		assertEquals(List.of("notes.txt 1 1"),
				names(list(null, null).others()));
	}

	// A repository may hold an address with a password in it.
	@Test
	public void whatIsHiddenFurtherDownHasItsOwnLine() throws IOException {
		write("Ink/main.frag", MAIN);
		write("Ink/glow/main.frag", MAIN);
		write("Ink/glow/.git/config", "secret");
		write("Ink/glow/.git/.more/x", "1");
		write("Ink/glow/deep/.env", "12");
		write("Ink/only/.env", "1");
		ShareList list = list("Ink", null);
		assertEquals(List.of("glow 1 " + MAIN.length(), "glow/.git 2 7",
				"glow/deep/.env 1 2", "only/.env 1 1"),
				names(list.others()));
		assertEquals(Set.of(LibraryArchive.FACTS, "Ink/main.frag",
				"Ink/glow/main.frag"),
				entries(zip(list, list.others().get(0).files())));
	}

	@Test
	public void aProjectWithItsManifestOpensAgainAsThatProject()
			throws Exception {
		write("shader-project.json",
				"{\"projectVersion\": 1, \"entry\": \"a.frag\"}");
		write("a.frag", MAIN);
		File file = list(null, null).write(List.of("shader-project.json"),
				new File(temp.getRoot(), "shared"), "a", "Glow", null, 1f,
				"1", 1794751402000L, () -> true, BuiltinNames.ALL);
		File library = temp.newFolder();
		try (InputStream in = new FileInputStream(file)) {
			assertNull(LibraryMerge.place(new DirectoryProjectFiles(library),
					LibraryImport.read(in, temp.newFolder(),
							LibraryArchive.Limits.DEFAULT),
					new LibrarySettings(new File(temp.getRoot(), "settings")),
					(path, time) -> {
					}).problem());
		}
		ShareList again = ShareList.of(new DirectoryProjectFiles(library),
				ProjectPath.of("Glow"), null, null, Set.of(),
				(files, entry) -> OwnNumbers.NONE, BuiltinNames.ALL);
		assertEquals("Glow/a.frag", again.needed().entry().toString());
		assertEquals(List.of("Glow/shader-project.json"), files(again));
	}

	@Test
	public void emptyFoldersGoAlongAndAreNoFiles() throws IOException {
		write("Ink/main.frag", MAIN);
		write("Ink/.git/HEAD", "ref");
		assertTrue(new File(temp.getRoot(), "root/Ink/.git/refs/heads")
				.mkdirs());
		ShareList list = list("Ink", null);
		assertEquals(List.of(".git 1 3"), names(list.others()));
		assertEquals(Set.of(LibraryArchive.FACTS, "Ink/main.frag",
				"Ink/.git/HEAD", "Ink/.git/refs/heads/"),
				entries(zip(list, files(list))));
	}

	@Test
	public void theAppsOwnFolderIsNotListed() throws IOException {
		write("a.frag", MAIN);
		write(".shadereditor/library.txt", "format\t1\n");
		ShareList list = list(null, null);
		assertEquals(List.of("a.frag"), files(list));
		assertEquals(Set.of(LibraryArchive.FACTS, "a.frag"),
				entries(zip(list, files(list))));
	}

	@Test
	public void aFileGrownPastTheLimitIsSaidToBeTooLarge()
			throws IOException {
		write("Ink/main.frag", MAIN);
		write("Ink/big.bin", "1");
		ShareList list = list("Ink", null);
		try (var large = new java.io.RandomAccessFile(new File(
				temp.getRoot(), "root/Ink/big.bin"), "rw")) {
			large.setLength(ShareList.MOST_BYTES + 1);
		}
		String why = assertThrows(IOException.class, () -> zip(list,
				List.of("Ink/big.bin"))).getMessage();
		assertTrue(why, why.startsWith("Could not read Ink/big.bin: "));
	}

	// Asked before every file and every piece of one.
	@Test
	public void packingStopsOnceItIsNotWanted() throws IOException {
		write("Ink/main.frag", MAIN);
		write("Ink/a.txt", "1");
		write("Ink/b.txt", "1");
		ShareList list = list("Ink", null);
		for (int most = 0; most < 6; ++most) {
			int[] asked = {most};
			File shared = temp.newFolder();
			assertThrows(IOException.class, () -> list.write(files(list),
					shared, "Ink", null, null, 1f, "1", 1794751402000L,
					() -> --asked[0] >= 0, BuiltinNames.ALL));
			assertEquals(0, shared.list().length);
			assertEquals(-1, asked[0], 1);
		}
	}
}
