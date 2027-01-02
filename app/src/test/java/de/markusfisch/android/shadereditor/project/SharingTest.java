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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class SharingTest {
	private static final long TIME = 1794751402000L;
	private static final long DAY = 24 * 60 * 60 * 1000L;
	private static final String MAIN = "void main() {}\n";
	private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d,
			0x0a, 0x1a, 0x0a, 0, 1, 2, (byte) 0xff};

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final MemoryProjectFiles files = new MemoryProjectFiles()
			.put("main.frag", "#include \"lib/common.glsl\"\n" +
					input("Größe 1.png", "noise") +
					input("passes/blur.frag", "blur") + MAIN)
			.put("passes/blur.frag", "#include \"../lib/common.glsl\"\n" +
					input("../Größe 1.png", "noise") + MAIN)
			.put("lib/common.glsl", "float half(float x) { return x; }\n")
			.put("Größe 1.png", PNG)
			.put("other.frag", "#include \"lib/common.glsl\"\n" + MAIN)
			.put("alone.frag", "\t" + MAIN)
			.put("shader-project.json", "{}")
			.put(".secret", "no")
			.put("private.txt", "no");

	// From whichever of its files is open, what runs goes out whole: an
	// include and a picture two files name once, and nothing else.
	@Test
	public void whatRunsIsSharedFromEachFileItReads() throws Exception {
		for (String shown : new String[]{"main.frag", "passes/blur.frag",
				"lib/common.glsl"}) {
			Sharing sharing = share("main.frag", shown);
			assertEquals(path("main.frag"), sharing.entry());
			assertEquals(List.of("Größe 1.png", "lib/common.glsl",
					"main.frag", "passes/blur.frag"), names(sharing));
			assertEquals(List.of(), sharing.missing());
			assertNull(sharing.text());
		}
	}

	@Test
	public void aFileThatWhatRunsDoesNotReadIsSharedByItsOwnLines()
			throws Exception {
		Sharing other = share("main.frag", "other.frag");
		assertEquals(path("other.frag"), other.entry());
		assertEquals(List.of("lib/common.glsl", "other.frag"), names(other));

		assertEquals("\t" + MAIN, share("main.frag", "alone.frag").text());
		// Nothing runs, and what is shared need not run.
		assertEquals("float half(float x) { return x; }\n",
				share(null, "lib/common.glsl").text());
		assertEquals("{}", share(null, "shader-project.json").text());
	}

	// The vertex shader of a pass goes with it, as an include does, also
	// when it is what is shown and nothing runs.
	@Test
	public void aVertexShaderGoesWithItsPass() throws Exception {
		files.put("passes/blur.vert", "#version 300 es\n" +
				"#include \"../lib/common.glsl\"\n" + MAIN);
		assertEquals(List.of("Größe 1.png", "lib/common.glsl", "main.frag",
				"passes/blur.frag", "passes/blur.vert"),
				names(share("main.frag", "main.frag")));
		assertEquals(List.of("Größe 1.png", "lib/common.glsl",
				"passes/blur.frag", "passes/blur.vert"),
				names(share(null, "passes/blur.vert")));
	}

	// Who made what this is a copy of, and the licence it came with.
	@Test
	public void aCopyGoesOutWithWhoseItWas() throws Exception {
		DirectoryProjectFiles disk = new DirectoryProjectFiles(
				temp.getRoot());
		for (String[] file : new String[][]{{"Reef/LICENSE", "MIT"},
				{"Reef/THIRD-PARTY.md", "noise"}, {"Reef/notes.txt", "no"},
				{"LICENSE", "my own"},
				{"Reef/Coral/ABOUT 2.txt", "Coral\nby mira\n" +
						"From https://a.test/ as mira/Coral\n"},
				{"Reef/Coral/ABOUT.txt", "what I think of it"},
				{"Reef/Coral/grow.frag", MAIN}, {"Reef/Coral/main.frag",
				input("grow.frag", "grow") + MAIN}}) {
			disk.write(path(file[0]), file[1].getBytes(
					java.nio.charset.StandardCharsets.UTF_8), null);
		}
		assertEquals(List.of("Reef/Coral/ABOUT 2.txt", "Reef/Coral/grow.frag",
				"Reef/Coral/main.frag", "Reef/LICENSE", "Reef/THIRD-PARTY.md"),
				names(Sharing.of(disk, null, path("Reef/Coral/main.frag"),
						BuiltinNames.ALL)));
		// One file goes as its text.
		assertEquals(MAIN, Sharing.of(disk, null,
				path("Reef/Coral/grow.frag"), BuiltinNames.ALL).text());
	}

	// Also where nothing reads its picture.
	@Test
	public void theFileWhoseSizeAPassTakesGoesWithIt() throws Exception {
		files.put("alone.frag", "#pragma se pass size=\"other.frag\"\n" +
				MAIN);
		assertEquals(List.of("alone.frag", "lib/common.glsl", "other.frag"),
				names(share("main.frag", "alone.frag")));
	}

	// Absent, too large, or with a dot name: named once, in the order
	// read, while the rest goes along.
	@Test
	public void whatDoesNotGoAlongIsNamed() throws Exception {
		files.put("a.frag", "#include \"gone.glsl\"\n" +
				"#include \"gone.glsl\"\n#include \".secret\"\n" +
				"#include \"lib/.git.d/x.glsl\"\n" +
				input("big.png", "big") + input("Größe 1.png", "noise") +
				MAIN).put("lib/.git.d/x.glsl", "").put("big.png", PNG);
		ProjectPath big = path("big.png");
		Sharing sharing = Sharing.of(asked -> asked.equals(big)
				? new ProjectFiles.Failed(ProjectFiles.TOO_LARGE)
				: files.read(asked), null, path("a.frag"), BuiltinNames.ALL);

		assertEquals(List.of("Größe 1.png", "a.frag"), names(sharing));
		assertEquals(List.of("gone.glsl", ".secret", "lib/.git.d/x.glsl",
				"big.png"), sharing.missing());
	}

	@Test
	public void noPathLeavesTheFolder() throws Exception {
		files.put("a.frag", "#include \"../../outside.glsl\"\n" +
				"#include \"/etc/hosts\"\n" +
				"#include \"passes/../lib/common.glsl\"\n" + MAIN);
		assertEquals(List.of("a.frag", "lib/common.glsl"),
				names(share(null, "a.frag")));
	}

	@Test
	public void aFileThatCannotBeReadIsNotShared() {
		assertEquals("File not found: gone.frag", assertThrows(
				IOException.class, () -> share("main.frag", "gone.frag"))
				.getMessage());
	}

	// What is written comes in as Import library reads it.
	@Test
	public void theArchiveComesInWithItsBytesAndQuality() throws Exception {
		Sharing sharing = share("main.frag", "main.frag");
		File shared = temp.newFolder("share");
		LibraryImport.Archive other = read(sharing.write(shared, "Ink", null, null,
				.5f, "1", TIME));
		// A project at the top lies in a folder of the archive's name.
		assertEquals(Map.of("Ink/main.frag", .5f),
				other.facts().qualities());
		assertNull(other.facts().template());
		List<String> names = new ArrayList<>();
		for (LibraryImport.Staged file : other.files()) {
			names.add(file.path().toString().substring("Ink/".length()));
			assertArrayEquals(files.read(path(names.get(names.size() - 1)))
							.bytes(),
					java.nio.file.Files.readAllBytes(file.file().toPath()));
		}
		assertEquals(names(sharing), names);
		assertEquals(0, other.hidden());

		// Of the library each file has its own.
		Library own = new Library(temp.newFolder(), temp.newFolder());
		LibrarySettings settings = own.settings();
		assertTrue(settings.setTemplate(path("main.frag")));
		assertTrue(settings.setQuality(path("passes/blur.frag"), .25f));
		assertTrue(settings.setQuality(path("other.frag"), .25f));
		LibraryImport.Archive library = read(sharing.write(shared, "Ink", null,
				own, .5f, "1", TIME + 1));
		assertEquals(Map.of("passes/blur.frag", .25f),
				library.facts().qualities());
		assertNull(library.facts().template());
	}

	// What Import would refuse is told, and leaves nothing.
	@Test
	public void namesThatDifferByCaseAreRefused() throws Exception {
		files.put("a.frag", "#include \"lib/common.glsl\"\n" +
				"#include \"lib/Common.glsl\"\n" + MAIN)
				.put("lib/Common.glsl", "");
		File shared = temp.newFolder("share");
		String told = assertThrows(IOException.class, () -> share(null,
				"a.frag").write(shared, "a", null, null, 1f, "1", TIME))
				.getMessage();
		assertTrue(told, told.contains("differ only by case"));
		assertEquals(0, shared.list().length);
	}

	@Test
	public void archivesOlderThanADayGoWithTheNext() throws Exception {
		Sharing sharing = share("main.frag", "main.frag");
		File shared = new File(temp.getRoot(), "share");
		File old = sharing.write(shared, "a", null, null, 1f, "1", TIME);
		File recent = sharing.write(shared, "b", null, null, 1f, "1", TIME + 1);
		assertTrue(old.getParentFile().setLastModified(TIME - DAY));
		assertTrue(recent.getParentFile().setLastModified(TIME));

		File made = sharing.write(shared, "c", null, null, 1f, "1", TIME + 1000);
		assertFalse(old.getParentFile().exists());
		assertTrue(recent.exists());
		assertEquals("c.zip", made.getName());
	}

	private LibraryImport.Archive read(File zip) throws Exception {
		try (InputStream in = new FileInputStream(zip)) {
			return LibraryImport.read(in, temp.newFolder(),
					LibraryArchive.Limits.DEFAULT);
		}
	}

	private Sharing share(String running, String shown) throws IOException {
		return Sharing.of(files, running != null ? path(running) : null,
				path(shown), BuiltinNames.ALL);
	}

	private static List<String> names(Sharing sharing) {
		return new ArrayList<>(sharing.files().keySet());
	}

	private static String input(String path, String name) {
		return "#pragma se input \"" + path + "\"\nuniform sampler2D " +
				name + ";\n";
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	@Test
	public void whatIsHalfWrittenHasTheNameTheSweepKnows() throws IOException {
		File shared = temp.getRoot();
		File file = Sharing.file(shared, "Low tide.exr", 5);
		Sharing.write(file, out -> {
			String[] there = file.getParentFile().list();
			assertEquals(1, there.length);
			assertTrue(there[0], there[0].endsWith(".part"));
		}, 5);
		assertEquals(1, file.getParentFile().list().length);
		assertTrue(file.isFile());
	}
}
