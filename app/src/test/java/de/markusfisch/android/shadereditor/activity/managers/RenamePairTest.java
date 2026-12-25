package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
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
	private OpenProject.Readers told;
	private File folder;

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

		assertNull(RenameReferences.changedSince(List.of(rename)));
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

	@Test
	public void noBuildSeesOneRenamedAndNotTheOther() throws IOException {
		open(temp.getRoot());
		List<OpenProject.Build> builds = disk.buildOnChange();

		rename("dots.frag", "stars.frag");

		assertEquals(MAIN.replace("dots", "stars"),
				builds.get(0).texts().get(path("main.frag")).toString());
	}

	@Test
	public void aNameTakenMeanwhileBringsTheFirstBack() throws IOException {
		open(temp.getRoot());
		onFirstRename("stars.vert");

		rename("dots.frag", "stars.frag");

		assertEquals(path("stars.vert"),
				((OpenProject.Refused) moved).taken());
		assertTrue(disk.has("dots.frag"));
		assertTrue(disk.has("dots.vert"));
		assertFalse(disk.has("stars.frag"));
		assertEquals(MAIN, text("main.frag"));
	}

	@Test
	public void aWayBackThatIsShutTooIsToldAsPartial() throws IOException {
		open(temp.getRoot());
		onFirstRename("stars.vert", "dots.frag");

		rename("dots.frag", "stars.frag");

		OpenProject.Refused refused = (OpenProject.Refused) moved;
		assertEquals(ProjectStore.Refusal.PARTIAL, refused.refusal());
		assertTrue(refused.reason().contains("stars.frag"));
		assertTrue(refused.reason().contains("dots.vert"));
	}

	@Test
	public void unsavedTextOfBothFollows() throws IOException {
		open(temp.getRoot());
		for (String name : new String[]{"dots.frag", "dots.vert"}) {
			disk.load(path(name));
			project.document(path(name)).replace(0, 0, Text.of("// mine\n"));
		}

		rename("dots.vert", "stars.vert");
		project = disk.restart();
		disk.settle();

		assertTrue(project.unsaved().containsAll(
				Set.of(path("stars.vert"), path("stars.frag"))));
		assertEquals("// mine\n" + DOTS, text("stars.frag"));
	}

	@Test
	public void undoWithTheVertexShaderGoneChangesNothing()
			throws IOException {
		open(temp.getRoot());
		rename("dots.frag", "stars.frag");
		assertTrue(new File(folder, "project/stars.vert").delete());

		RenameReferences.takeBack(rename, done -> {
		});
		disk.settle();

		assertTrue(disk.has("stars.frag"));
		assertEquals(MAIN.replace("dots", "stars"), text("main.frag"));
	}

	@Test
	public void aChangeOfCaseTakesBoth() throws IOException {
		open(temp.getRoot());

		rename("dots.frag", "Dots.frag");

		List<String> names = List.of(new File(folder, "project").list());
		assertTrue(names.contains("Dots.frag"));
		assertTrue(names.contains("Dots.vert"));
	}

	// The dialog then tells only the lines of the pass.
	@Test
	public void anotherEndingTakesNothingAlong() throws IOException {
		open(temp.getRoot());

		rename("dots.frag", "dots.glsl");

		assertFalse(RenameReferences.Rename.follows(path("dots.frag"),
				path("dots.glsl")));
		assertEquals(1, told.besideLines().size());
		assertTrue(disk.has("dots.vert"));
		assertEquals(MAIN.replace("dots.frag", "dots.glsl"),
				text("main.frag"));
	}

	@Test
	public void otherLibrariesOfTheVertexShaderAreTold() throws IOException {
		disk = new ProjectOnDisk(temp.getRoot(), "main.frag", END,
				"lib/n.glsl", "", "Other/main.frag", END,
				"Other/lib/n.glsl", "", "dots.frag", END, "dots.vert",
				"#include <n.glsl>\n" + END);
		project = disk.project;
		disk.build(path("main.frag"));
		rename("dots.frag", "Other/dots.frag");

		boolean[] other = {false};
		rename.otherLibraries(is -> other[0] = is);
		disk.settle();

		assertTrue(other[0]);
	}

	// Once the first file has its new name, these are written from outside.
	private void onFirstRename(String... names) {
		boolean[] did = {false};
		disk.onStep(() -> {
			if (!did[0] && disk.has("stars.frag")) {
				did[0] = true;
				for (String name : names) {
					disk.write(name, "theirs");
				}
			}
		});
	}

	private void open(File folder, String... more)
			throws IOException {
		this.folder = folder;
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
		told = disk.readers(from);
		rename = new RenameReferences.Rename("key", project, from,
				path(target), told.beside());
		RenameReferences.load(project, told.all(), rename, () ->
				rename.run(done -> {
					moved = done;
					if (done instanceof OpenProject.Renamed) {
						RenameReferences.change(project, told.all(),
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
