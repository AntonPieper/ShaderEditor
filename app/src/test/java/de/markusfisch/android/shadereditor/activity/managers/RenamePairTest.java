package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

/** X.frag and its vertex shader X.vert are renamed and moved together. */
public class RenamePairTest {
	private static final String END = "void main() {\n}\n";
	private static final String MAIN = "#pragma se input \"dots.frag\"\n" +
			"#include \"dots.vert\"\n" + END;
	// Each names a file from its folder.
	private static final String DOTS = "#include \"size.glsl\"\n" + END;
	private static final String VERT = "#include \"size.glsl\"\n" +
			"#pragma se input \"dots.frag\" frame=previous\n" + END;

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private ProjectOnDisk disk;
	private OpenProject project;
	private RenameReferences.Rename rename;
	private OpenProject.Moved moved;

	@Test
	public void eitherOfThemTakesTheOtherAlongWithEveryLine()
			throws IOException {
		for (String chosen : new String[]{"frag", "vert"}) {
			open(temp.newFolder(chosen));
			rename("dots." + chosen, "stars." + chosen);

			assertTrue(disk.has("stars.frag"));
			assertTrue(disk.has("stars.vert"));
			assertFalse(disk.has("dots.frag"));
			assertFalse(disk.has("dots.vert"));
			assertEquals(MAIN.replace("dots", "stars"), text("main.frag"));
			assertEquals(VERT.replace("dots", "stars"), text("stars.vert"));
		}
	}

	@Test
	public void bothMoveAndKeepWhatTheyRead() throws IOException {
		open(temp.getRoot());
		rename("dots.vert", "fx/dots.vert");

		assertTrue(disk.has("fx/dots.frag"));
		assertEquals(MAIN.replace("\"dots", "\"fx/dots"), text("main.frag"));
		assertEquals(DOTS.replace("size", "../size"), text("fx/dots.frag"));
		assertEquals(VERT.replace("size", "../size"), text("fx/dots.vert"));
	}

	@Test
	public void oneUndoTakesBackBothAndEveryLine() throws IOException {
		open(temp.getRoot());
		rename("dots.frag", "fx/dots.frag");

		assertNull(RenameReferences.changedSince(rename));
		RenameReferences.takeBack(rename, done -> {
		});
		disk.settle();

		assertTrue(disk.has("dots.frag"));
		assertTrue(disk.has("dots.vert"));
		assertFalse(disk.has("fx/dots.vert"));
		assertEquals(MAIN, text("main.frag"));
		assertEquals(DOTS, text("dots.frag"));
		assertEquals(VERT, text("dots.vert"));
	}

	@Test
	public void aTakenNameOfEitherStopsBoth() throws IOException {
		for (String taken : new String[]{"stars.frag", "stars.vert"}) {
			open(temp.newFolder(taken), taken, END);
			rename("dots.frag", "stars.frag");

			assertEquals(ProjectStore.Refusal.EXISTS,
					((OpenProject.Refused) moved).refusal());
			assertEquals(path(taken), ((OpenProject.Refused) moved).taken());
			assertTrue(disk.has("dots.frag"));
			assertTrue(disk.has("dots.vert"));
			assertEquals(END, disk.stored(taken));
		}
	}

	@Test
	public void aVertexShaderWithoutItsPassIsRenamedAlone()
			throws IOException {
		disk = new ProjectOnDisk(temp.getRoot(), "main.frag",
				"#include \"shared.vert\"\n" + END, "shared.vert", "");
		project = disk.project;
		disk.build(path("main.frag"));

		rename("shared.vert", "common.vert");

		assertTrue(disk.has("common.vert"));
		assertEquals("#include \"common.vert\"\n" + END, text("main.frag"));
	}

	private void open(java.io.File folder, String... more)
			throws IOException {
		String[] files = {"main.frag", MAIN, "dots.frag", DOTS,
				"dots.vert", VERT, "size.glsl", ""};
		String[] all = java.util.Arrays.copyOf(files,
				files.length + more.length);
		System.arraycopy(more, 0, all, files.length, more.length);
		disk = new ProjectOnDisk(folder, all);
		project = disk.project;
		disk.build(path("main.frag"));
	}

	// As the drawer does.
	private void rename(String at, String target) {
		ProjectPath from = path(at);
		OpenProject.Readers told = disk.readers(from);
		rename = new RenameReferences.Rename("key", project, from,
				path(target), told.beside());
		RenameReferences.load(project, told.lines(), rename, () ->
				rename.run(done -> {
					moved = done;
					if (done instanceof OpenProject.Renamed) {
						RenameReferences.change(project, told.lines(),
								rename.from, rename.to, rename, () -> {
								});
					}
				}));
		disk.settle();
	}

	private String text(String path) {
		disk.load(path(path));
		return project.document(path(path)).text().toString();
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
