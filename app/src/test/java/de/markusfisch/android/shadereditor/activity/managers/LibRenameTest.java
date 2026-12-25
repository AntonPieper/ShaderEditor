package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

// Renames, moves and deletions where files name a library, UX 6.
public class LibRenameTest {
	private static final String END = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";
	private static final String MAIN = "#include <noise/x.glsl>\n" +
			"#include \"near.glsl\"\n" + END;
	private static final String X = "#include <noise/y.glsl>\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private ProjectOnDisk disk;
	private OpenProject project;
	private RenameReferences.Rename rename;

	@Test
	public void renamingALibrarysFileChangesItsLinesAndUndoTakesThemBack()
			throws IOException {
		open();
		rename("lib/noise/x.glsl", "lib/noise/z.glsl");
		assertEquals(MAIN.replace("x.glsl", "z.glsl"), text("main.frag"));
		RenameReferences.takeBack(rename, moved -> {
		});
		disk.settle();
		assertEquals(MAIN, text("main.frag"));
	}

	// Also the lines of its own files, which would not stay true.
	@Test
	public void renamingALibraryChangesEveryLine() throws IOException {
		open();
		rename("lib/noise", "lib/snoise");
		assertEquals(MAIN.replace("<noise/", "<snoise/"), text("main.frag"));
		assertEquals(X.replace("<noise/", "<snoise/"),
				text("lib/snoise/x.glsl"));
	}

	@Test
	public void aFileMovedOutOfLibIsNamedWithQuotes() throws IOException {
		open();
		rename("lib/noise/x.glsl", "x.glsl");
		assertEquals(MAIN.replace("<noise/x.glsl>", "\"x.glsl\""),
				text("main.frag"));
		// The moved file's own line names the library still.
		assertEquals(X, disk.stored("x.glsl"));
	}

	private static final String MANIFEST = "{\"libraries\": " +
			"{\"noise\": \"anna/noise@3\", \"glow\": \"../glow\"}}\n";

	@Test
	public void theManifestsKeyFollowsItsFolder() throws IOException {
		open("shader-project.json", MANIFEST);
		rename("lib/noise", "lib/snoise");
		assertEquals(MANIFEST.replace("\"noise\":", "\"snoise\":"),
				text("shader-project.json"));
		RenameReferences.takeBack(rename, moved -> {
		});
		disk.settle();
		assertEquals(MANIFEST, text("shader-project.json"));
		assertEquals(MAIN, text("main.frag"));
	}

	@Test
	public void theKeyFollowsAlsoWhereNoLineNamesTheLibrary()
			throws IOException {
		disk = new ProjectOnDisk(temp.newFolder(), "Rain/main.frag", END,
				"Rain/shader-project.json", MANIFEST,
				"Rain/lib/glow/g.glsl", "float g;\n");
		project = disk.project;
		rename("Rain/lib/glow", "Rain/lib/shine");
		assertEquals(MANIFEST.replace("\"glow\":", "\"shine\":"),
				text("Rain/shader-project.json"));
	}

	@Test
	public void onlyALibrarysFolderChangesTheManifest() throws IOException {
		open("shader-project.json", MANIFEST);
		rename("lib/noise/x.glsl", "lib/noise/z.glsl");
		rename("lib/noise", "noise");
		assertEquals(MANIFEST, disk.stored("shader-project.json"));
		// None is made for it.
		open();
		rename("lib/noise", "lib/snoise");
		assertFalse(disk.has("shader-project.json"));
	}

	// Each step leaves a shader that runs, or says why and in which file.
	@Test
	public void theWayAUserGoes() throws IOException {
		String manifest = "{\"libraries\": {\"noise\": \"anna/noise@3\"}}\n";
		disk = new ProjectOnDisk(temp.newFolder(), "main.frag",
				"#include <noise/x.glsl>\n" + END, "lib/noise/x.glsl",
				"float x;\n", "shader-project.json", manifest);
		project = disk.project;
		runs("main.frag");
		rename("main.frag", "a.frag");
		RenameReferences.Rename first = rename;
		assertEquals(path("a.frag"), first.named);
		runs("a.frag");
		rename("a.frag", "b.frag");
		assertEquals(path("b.frag"), rename.named);
		runs("b.frag");
		undo(rename);
		runs("a.frag");
		undo(first);
		runs("main.frag");
		assertEquals(manifest, text("shader-project.json"));
		rename("lib/noise", "lib/snoise");
		assertNull(rename.named);
		runs("main.frag");
		disk.delete(path("shader-project.json"));
		runs("main.frag");
		// The main.frag that goes along marks the project by itself.
		assertEquals(List.of("lib/snoise/x.glsl", "main.frag"),
				disk.shared(path("main.frag")));
		// Without a main.frag the manifest was all that marked the folder.
		rename("main.frag", "b.frag");
		runs("b.frag");
		disk.delete(path("shader-project.json"));
		List<String> messages = disk.messages(path("b.frag"));
		assertTrue(messages.toString(), messages.size() == 1 &&
				messages.get(0).startsWith("b.frag: ") &&
				messages.get(0).contains("no folder of its own"));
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

	// The manifest is in memory, as after a look at it.
	@Test
	public void anOpenManifestSeesWhatTheRenameAndUndoWrite()
			throws IOException {
		open();
		rename("main.frag", "a.frag");
		project.load(path("shader-project.json"), ProjectStore.UNKNOWN,
				problem -> {
				});
		disk.settle();
		rename("a.frag", "b.frag");
		assertEquals(List.of(), disk.messages(path("b.frag")));
		RenameReferences.takeBack(rename, moved -> {
		});
		disk.settle();
		assertEquals(List.of(), disk.messages(path("a.frag")));
	}

	@Test
	public void usesFindTheShaderThatIncludesIt() throws IOException {
		open();
		OpenProject.Readers[] told = {null};
		project.readers(path("lib/noise/y.glsl"), () -> true,
				read -> told[0] = read);
		disk.settle();
		assertEquals(List.of(path("main.frag"), path("passes/blur.frag")),
				told[0].users());
	}

	@Test
	public void deletingTheMarkerSaysWhoNeedsIt() throws IOException {
		open();
		assertEquals(List.of(path("passes/blur.frag")),
				needs("main.frag"));
		assertEquals(List.of(path("main.frag")), needs("near.glsl"));
		// A manifest marks the folder too.
		open("shader-project.json", "{}");
		assertEquals(List.of(), needs("main.frag"));
	}

	@Test
	public void renamingTheMarkerWritesAManifestAndBackTakesItAway()
			throws IOException {
		open();
		rename("main.frag", "rain.frag");
		assertEquals("{\"entry\": \"rain.frag\"}\n",
				disk.stored("shader-project.json"));
		RenameReferences.takeBack(rename, moved -> {
		});
		disk.settle();
		assertFalse(disk.has("shader-project.json"));
		assertTrue(disk.has("main.frag"));
	}

	@Test
	public void theRenameSaysWhatTheManifestNamesNow() throws IOException {
		open();
		rename("main.frag", "a.frag");
		assertEquals(path("a.frag"), named());
		// The manifest is there now, and follows as a file that names it.
		rename("a.frag", "b.frag");
		assertEquals(path("b.frag"), rename.named);
		// Back to main.frag, the manifest it made is gone.
		rename("b.frag", "main.frag");
		assertNull(named());
		rename("near.glsl", "far.glsl");
		assertNull(named());
	}

	private ProjectPath named() {
		ProjectPath[] told = {null};
		project.manifestNamed(file -> told[0] = file);
		disk.settle();
		return told[0];
	}

	@Test
	public void renamingAMarkerOfAFolderWithoutLibrariesWritesNone()
			throws IOException {
		disk = new ProjectOnDisk(temp.newFolder(), "main.frag", END);
		project = disk.project;
		rename("main.frag", "rain.frag");
		assertFalse(disk.has("shader-project.json"));
	}

	@Test
	public void aFileMovedToAnotherProjectIsTold() throws IOException {
		open("Other/main.frag", END, "plain.glsl", "float f;\n");
		assertTrue(otherLibraries("passes/blur.frag", "Other/blur.frag"));
		assertFalse(otherLibraries("passes/blur.frag", "blur.frag"));
		assertFalse(otherLibraries("plain.glsl", "Other/plain.glsl"));
	}

	private boolean otherLibraries(String from, String to) {
		rename(from, to);
		Boolean[] told = {null};
		project.otherLibraries(path(from), path(to), other -> told[0] = other);
		disk.settle();
		rename(to, from);
		return told[0];
	}

	private List<ProjectPath> needs(String path) {
		OpenProject.Readers[] told = {null};
		project.readers(path(path), () -> true, read -> told[0] = read);
		disk.settle();
		return told[0].users();
	}

	private void open(String... more) throws IOException {
		List<String> files = new java.util.ArrayList<>(List.of("main.frag",
				MAIN, "near.glsl", "float a;\n", "lib/noise/x.glsl", X,
				"lib/noise/y.glsl", "float y;\n", "passes/blur.frag",
				"#include <noise/y.glsl>\n" + END));
		files.addAll(List.of(more));
		disk = new ProjectOnDisk(temp.newFolder(),
				files.toArray(new String[0]));
		project = disk.project;
		disk.build(path("main.frag"));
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
