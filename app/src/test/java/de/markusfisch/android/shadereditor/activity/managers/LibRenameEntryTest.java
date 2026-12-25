package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

// The entry of a manifest through renames and their Undo.
public class LibRenameEntryTest {
	private static final String END = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";
	private static final String USES = "#include <n/x.glsl>\n" + END;
	private static final String FILE = "shader-project.json";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private ProjectOnDisk disk;
	private OpenProject project;
	private RenameReferences.Rename rename;

	private void open(String... files) throws IOException {
		disk = new ProjectOnDisk(temp.newFolder(), files);
		project = disk.project;
	}

	private void runs(String entry) {
		assertEquals(List.of(), disk.messages(path(entry)));
	}

	private void undo(RenameReferences.Rename done) {
		assertNull(RenameReferences.changedSince(List.of(done)));
		RenameReferences.takeBack(done, moved -> {
		});
		disk.settle();
	}

	private void load(String file) {
		project.load(path(file), ProjectStore.UNKNOWN, problem -> {
		});
		disk.settle();
	}

	// As above, and Undo is offered: a line names the file.
	@Test
	public void undoFromTheLineThatNamesIt() throws IOException {
		open("main.frag", USES, "lib/n/x.glsl", "float x;\n",
				"old.glsl", "#include \"main.frag\"\n");
		rename("main.frag", "a.frag");
		assertTrue(rename.changed.containsKey(
				project.document(path("old.glsl"))));
		undo(rename);
		runs("main.frag");
	}

	@Test
	public void awayAndBackByTwoNames() throws IOException {
		open("main.frag", USES, "lib/n/x.glsl", "float x;\n");
		rename("main.frag", "a.frag");
		rename("a.frag", "b.frag");
		rename("b.frag", "main.frag");
		runs("main.frag");
	}

	@Test
	public void undoOfTheFirstRename() throws IOException {
		open("main.frag", USES, "lib/n/x.glsl", "float x;\n");
		rename("main.frag", "a.frag");
		RenameReferences.Rename first = rename;
		runs("a.frag");
		undo(first);
		runs("main.frag");
		assertFalse(disk.has(FILE));
	}

	@Test
	public void undoOfTheSecondRename() throws IOException {
		open("main.frag", USES, "lib/n/x.glsl", "float x;\n");
		rename("main.frag", "a.frag");
		RenameReferences.Rename first = rename;
		rename("a.frag", "b.frag");
		runs("b.frag");
		undo(rename);
		runs("a.frag");
		undo(first);
		runs("main.frag");
		assertFalse(disk.has(FILE));
	}

	@Test
	public void undoWithTheManifestOpen() throws IOException {
		open("main.frag", USES, "lib/n/x.glsl", "float x;\n");
		rename("main.frag", "a.frag");
		load(FILE);
		undo(rename);
		runs("main.frag");
	}

	@Test
	public void undoWithAManifestOfShare() throws IOException {
		open("blur.frag", USES, "lib/n/x.glsl", "float x;\n",
				FILE, "{\"entry\": \"blur.frag\"}\n");
		load(FILE);
		rename("blur.frag", "c.frag");
		runs("c.frag");
		undo(rename);
		runs("blur.frag");
	}

	@Test
	public void unsavedTextInAManifestOfShare() throws IOException {
		open("blur.frag", USES, "lib/n/x.glsl", "float x;\n",
				FILE, "{\"entry\": \"blur.frag\"}\n");
		load(FILE);
		project.document(path(FILE)).replace(0, 1,
				Text.of("{\"projectVersion\": 1, "));
		disk.settle();
		rename("blur.frag", "c.frag");
		assertEquals("{\"projectVersion\": 1, \"entry\": \"c.frag\"}\n",
				text(FILE));
		runs("c.frag");
	}

	@Test
	public void aManifestWrittenByHandWithoutLibraries() throws IOException {
		open("blur.frag", USES, "lib/n/x.glsl", "float x;\n",
				FILE, "{\"entry\":\"blur.frag\"}");
		rename("blur.frag", "c.frag");
		runs("c.frag");
	}

	@Test
	public void anEmptyManifestBesideMain() throws IOException {
		open("main.frag", USES, "lib/n/x.glsl", "float x;\n",
				FILE, "{}\n");
		rename("main.frag", "c.frag");
		runs("c.frag");
	}

	@Test
	public void aFileBecomesTheManifest() throws IOException {
		open("main.frag", USES, "lib/n/x.glsl", "float x;\n",
				"old.json", "{\"libraries\": {\"n\": \"a/n@1\"}}\n");
		rename("old.json", FILE);
		assertTrue(disk.has(FILE));
		runs("main.frag");
		rename(FILE, "old.json");
		assertTrue(disk.has("old.json"));
		runs("main.frag");
	}

	// The project folder is null for a file of none.
	@Test
	public void aFolderCalledNull() throws IOException {
		open("null/a.frag", "#include \"b.glsl\"\n" + END,
				"null/b.glsl", "float b;\n");
		rename("null", "zero");
		runs("zero/a.frag");
	}

	@Test
	public void aLibraryCalledLib() throws IOException {
		open("main.frag", "#include <lib/x.glsl>\n" + END,
				"lib/lib/x.glsl", "float x;\n", "lib/lib/y/z.glsl", "float z;\n",
				FILE, "{\"libraries\": {\"lib\": \"a/lib@1\", \"y\": \"a/y@1\"}}\n");
		rename("lib/lib/y", "lib/lib/w");
		assertTrue(disk.stored(FILE).contains("\"y\""));
		rename("lib/lib", "lib/main.frag");
		runs("main.frag");
		assertTrue(text(FILE).contains("\"main.frag\": \"a/lib@1\""));
		rename("lib/main.frag", "lib/lib");
		runs("main.frag");
		assertTrue(text(FILE).contains("\"lib\": \"a/lib@1\""));
	}

	@Test
	public void aBrokenManifestStaysAsItIs() throws IOException {
		for (String broken : new String[]{"", "{", "[]", "{\"libraries\": 3}",
				"{\"libraries\": {\"n\": }", "{\"libraries\": {}, \"x\": 1}",
				"\uFEFF", "{\"libraries\""}) {
			open("main.frag", USES, "lib/n/x.glsl", "float x;\n",
					FILE, broken);
			rename("main.frag", "a.frag");
			rename("lib/n", "lib/m");
			undo(rename);
			assertEquals(broken, disk.stored(FILE));
		}
	}

	private final List<String> failed = new ArrayList<>();

	// Twice away and back by Undo, however the manifest is there, saved or
	// not, open or not; and by the drawer where the app died in between.
	@Test
	public void everyWayThereAndBackRuns() throws IOException {
		String[] manifests = {null, "{\"libraries\": {\"n\": \"a/n@1\"}}\n",
				"{\"entry\": \"main.frag\"}\n", "{}\n"};
		for (String manifest : manifests) {
			for (String memory : new String[]{"closed", "open", "unsaved"}) {
				for (boolean saved : new boolean[]{false, true}) {
					byUndo(manifest, memory, saved);
					afterDeath(manifest, memory, saved);
				}
			}
		}
		assertEquals("", String.join("\n", failed));
	}

	private String start(String manifest, String memory) throws IOException {
		List<String> files = new ArrayList<>(List.of("main.frag", USES,
				"lib/n/x.glsl", "float x;\n",
				"old.glsl", "#include \"main.frag\"\n"));
		if (manifest != null) {
			files.add(FILE);
			files.add(manifest);
		}
		open(files.toArray(new String[0]));
		if (manifest != null) {
			look(memory);
		}
		return manifest + " " + memory;
	}

	private void look(String memory) {
		if (memory.equals("closed") || !disk.has(FILE)) {
			return;
		}
		load(FILE);
		if (memory.equals("unsaved")) {
			project.document(path(FILE)).replace(0, 0, Text.of("\n"));
			disk.settle();
		}
	}

	private void check(String entry, String step, boolean saved) {
		if (saved) {
			disk.later();
		}
		List<String> messages = disk.messages(path(entry));
		if (!messages.isEmpty()) {
			failed.add(step + " saved=" + saved + ": " + messages);
		}
	}

	private void byUndo(String manifest, String memory, boolean saved)
			throws IOException {
		String at = start(manifest, memory);
		for (int round = 1; round <= 2; ++round) {
			rename("main.frag", "a.frag");
			RenameReferences.Rename first = rename;
			check("a.frag", at + " round " + round + " one", saved);
			look(memory.equals("unsaved") ? "open" : memory);
			rename("a.frag", "b.frag");
			RenameReferences.Rename second = rename;
			check("b.frag", at + " round " + round + " two", saved);
			for (RenameReferences.Rename back : new RenameReferences.Rename[]{
					second, first}) {
				if (RenameReferences.changedSince(List.of(back)) != null) {
					failed.add(at + " saved=" + saved + " undo refused");
					return;
				}
				RenameReferences.takeBack(back, moved -> {
				});
				disk.settle();
				check(back == second ? "a.frag" : "main.frag", at + " round " +
						round + " undo " + back.to, saved);
			}
		}
	}

	private void afterDeath(String manifest, String memory, boolean saved)
			throws IOException {
		String at = start(manifest, memory) + " killed";
		for (int round = 1; round <= 2; ++round) {
			rename("main.frag", "a.frag");
			project = disk.restart();
			check("a.frag", at + " round " + round + " one", saved);
			look(memory);
			rename("a.frag", "b.frag");
			project = disk.restart();
			check("b.frag", at + " round " + round + " two", saved);
			rename("b.frag", "main.frag");
			project = disk.restart();
			check("main.frag", at + " round " + round + " back", saved);
		}
	}

	// As the drawer does.
	private void rename(String at, String target) {
		ProjectPath from = path(at);
		ProjectPath to = path(target);
		List<HostDirectives.Reference> named = disk.lines(from);
		rename = new RenameReferences.Rename("key", project, from, to);
		RenameReferences.load(project, named, rename, () ->
				project.rename(from, to, moved ->
						RenameReferences.change(project, named, from, to,
								rename, () -> {
								})));
		disk.settle();
	}

	private String text(String path) {
		return project.document(path(path)) != null
				? project.document(path(path)).text().toString()
				: "";
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
