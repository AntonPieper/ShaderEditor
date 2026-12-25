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
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** A file moved to another folder, with the lines that name it and its own. */
public class MoveFileTest {
	private static final String END = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";
	private static final String MAIN = "#pragma se input \"blur.frag\" // b\n" +
			"uniform sampler2D blur;\n" + END;
	private static final String BLUR = "#include \"lib/noise.glsl\"\n" +
			"#include \"gone.glsl\"\n" +
			"#pragma se input \"blur.frag\" frame=previous\n" +
			"uniform sampler2D last;\n" + END;
	private static final String NOISE = "#include \"hash.glsl\"\n" +
			"float noise;\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private ProjectOnDisk disk;
	private OpenProject project;
	private RenameReferences.Rename rename;
	private int done;

	@Test
	public void theLinesThatNameItAndItsOwnChange() throws IOException {
		open();
		move("blur.frag", "fx/blur.frag");

		assertEquals(MAIN.replace("\"blur.frag", "\"fx/blur.frag"),
				text("main.frag"));
		assertEquals(BLUR.replace("lib/", "../lib/").replace("gone",
				"../gone"), text("fx/blur.frag"));
		assertEquals(Set.of(path("main.frag"), path("fx/blur.frag")),
				project.unsaved());
		assertEquals(1, done);
		// It was not read for this.
		assertNull(project.document(path("lib/noise.glsl")));
	}

	// Nothing that runs reads it: its own lines are known all the same.
	@Test
	public void aFileOutsideWhatRunsKeepsWhatItReads() throws IOException {
		open();
		move("lib/spare.glsl", "spare.glsl");
		assertEquals(NOISE.replace("hash", "lib/hash"), text("spare.glsl"));
		assertEquals(Set.of(path("spare.glsl")), project.unsaved());
	}

	@Test
	public void undoTakesBackThePlaceAndEveryLine() throws IOException {
		open();
		move("blur.frag", "fx/blur.frag");

		assertNull(RenameReferences.changedSince(List.of(rename)));
		takeBack();

		assertTrue(disk.has("blur.frag"));
		assertFalse(disk.has("fx/blur.frag"));
		assertEquals(MAIN, text("main.frag"));
		assertEquals(BLUR, text("blur.frag"));
		assertEquals(Set.of(), project.unsaved());
	}

	@Test
	public void undoIsRefusedOnceALineOfItWasTypedIn() throws IOException {
		open();
		move("blur.frag", "fx/blur.frag");
		Document blur = project.document(path("fx/blur.frag"));
		blur.replace(0, 0, Text.of("// mine\n"));
		assertEquals(path("fx/blur.frag"),
				RenameReferences.changedSince(List.of(rename)));
		blur.undo();
		assertNull(RenameReferences.changedSince(List.of(rename)));
	}

	// Neither a picture nor a text without such lines is changed; its move
	// is taken back all the same.
	@Test
	public void aFileThatNamesNothingOnlyMoves() throws IOException {
		open();
		for (String name : List.of("tile.png", "notes.md")) {
			move("lib/" + name, name);
			assertTrue(disk.has(name));
			assertEquals(Set.of(), project.unsaved());
			takeBack();
			assertTrue(disk.has("lib/" + name));
		}
		assertNull(project.document(path("lib/tile.png")));
		assertEquals(2, done);
	}

	private void open() throws IOException {
		disk = new ProjectOnDisk(temp.getRoot(), "main.frag", MAIN,
				"blur.frag", BLUR, "lib/noise.glsl", NOISE,
				"lib/hash.glsl", "float hash;\n", "lib/spare.glsl", NOISE,
				"lib/notes.md", "# Notes\n", "lib/tile.png", "text");
		project = disk.project;
		disk.build(path("main.frag"));
	}

	// A build asked as soon as the project tells of the move, as the editor's
	// is, never finds the old lines, also of a file not read before.
	@Test
	public void noBuildSeesTheFileMovedAndItsLinesNot() throws IOException {
		open();
		assertNull(project.document(path("blur.frag")));
		List<OpenProject.Build> builds = disk.buildOnChange();
		move("blur.frag", "fx/blur.frag");

		assertFalse(builds.isEmpty());
		for (OpenProject.Build build : builds) {
			assertEquals(text("main.frag"),
					build.texts().get(path("main.frag")).toString());
			assertEquals(text("fx/blur.frag"),
					build.texts().get(path("fx/blur.frag")).toString());
		}
	}

	// What runs, and was typed in.
	@Test
	public void theFileTypedInMovesWithItsText() throws IOException {
		open();
		project.load(path("main.frag"), -1, problem -> {
		});
		disk.settle();
		project.document(path("main.frag")).replace(0, 0,
				Text.of("// mine\n"));
		move("main.frag", "fx/main.frag");
		assertEquals(1, done);
		assertEquals("// mine\n" + MAIN.replace("blur.frag",
				"../blur.frag"), text("fx/main.frag"));
		assertEquals(path("fx/main.frag"), project.running());
	}

	// As the drawer does.
	private void move(String at, String target) {
		ProjectPath from = path(at);
		ProjectPath to = path(target);
		List<HostDirectives.Reference> named = disk.lines(from);
		rename = new RenameReferences.Rename("key", project, from, to);
		RenameReferences.load(project, named, rename, () ->
				project.rename(from, to, moved ->
						RenameReferences.change(project, named, from, to,
								rename, () -> ++done)));
		disk.settle();
	}

	private void takeBack() {
		RenameReferences.takeBack(rename, moved -> {
		});
		disk.settle();
	}

	private String text(String path) {
		return project.document(path(path)).text().toString();
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
