package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipFile;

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
			names.add(line.name() + " " + line.files().size() + " " +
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
				null, null, 1f, "1", 1794751402000L);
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
		try (ZipFile zip = new ZipFile(zip(list, List.of("Ink/README.md",
				"Ink/.git/HEAD", "Ink/Saved/one.state")))) {
			Set<String> names = new TreeSet<>();
			zip.stream().forEach(entry -> names.add(entry.getName()));
			assertEquals(new TreeSet<>(Set.of(LibraryArchive.FACTS,
					"Ink/main.frag", "Ink/lib/a/a.glsl", "Ink/lib/b.glsl",
					"shared.glsl", "Ink/README.md", "Ink/.git/HEAD",
					"Ink/Saved/one.state")), names);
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
		assertEquals("Ink/README.md cannot be read", assertThrows(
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
				list.lacks(List.of("Ink/old.frag"), BuiltinNames.ALL));
		assertEquals(List.of("Ink/no.glsl"), list.lacks(List.of(
				"Ink/old.frag", "Ink/lib/unused.glsl"), BuiltinNames.ALL));
	}

	@Test
	public void theManifestSaysTheShader() throws IOException {
		write("Ink/shader-project.json", "{\"entry\": \"a.frag\"}");
		write("Ink/main.frag", MAIN);
		assertEquals(List.of("a.frag 0 0"), names(list("Ink", null).needs()));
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
		assertEquals("Unsupported projectVersion 7, this app reads version 1",
				list.others().get(0).problem());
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
}
