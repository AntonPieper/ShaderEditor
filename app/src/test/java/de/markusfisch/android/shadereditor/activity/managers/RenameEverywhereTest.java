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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** A texture renamed changes the lines of every shader of the folder. */
public class RenameEverywhereTest {
	private static final String END = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";
	private static final String READ = "#pragma se input \"textures/noise.png\"\n" +
			"uniform sampler2D noise;\n" + END;

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private ProjectOnDisk disk;
	private OpenProject project;
	private RenameReferences.Rename rename;

	// Circles runs; Photo reads the texture too and does not run; Swirl
	// reads nothing.
	@Test
	public void everyShaderThatNamesItChangesTheRunningOneFirst()
			throws IOException {
		open();
		List<HostDirectives.Reference> named = disk.lines(
				path("textures/noise.png"));

		RenameReferences.Shown shown = RenameReferences.shown(named, 3);
		assertEquals(List.of(path("circles.frag"), path("photo.frag")),
				new ArrayList<>(shown.files().keySet()));
		assertEquals(0, shown.more());

		rename("textures/noise.png", "textures/grain.png");

		assertEquals(READ.replace("noise.png", "grain.png"),
				text("circles.frag"));
		assertEquals("// mine\n" + READ.replace("noise.png", "grain.png"),
				text("photo.frag"));
		assertNull(project.document(path("swirl.frag")));
		assertEquals(Set.of(path("circles.frag"), path("photo.frag")),
				project.unsaved());
	}

	@Test
	public void oneUndoTakesBackTheNameAndEveryLine() throws IOException {
		open();
		rename("textures/noise.png", "textures/grain.png");
		assertNull(RenameReferences.changedSince(List.of(rename)));
		assertTrue(text("photo.frag").contains("grain.png"));

		takeBack();

		assertTrue(disk.has("textures/noise.png"));
		assertFalse(disk.has("textures/grain.png"));
		assertEquals(READ, text("circles.frag"));
		assertEquals("// mine\n" + READ, text("photo.frag"));
		assertEquals(Set.of(path("photo.frag")), project.unsaved());
	}

	@Test
	public void aFolderChangesTheLinesOfFilesOutsideIt() throws IOException {
		open();
		rename("textures", "pictures");

		assertEquals(READ.replace("textures/", "pictures/"),
				text("circles.frag"));
		assertEquals("// mine\n" + READ.replace("textures/", "pictures/"),
				text("photo.frag"));
		assertEquals("noise", disk.stored("pictures/noise.png"));
	}

	// A shader that reads its own last frame by its name follows itself, and
	// is none of the files that would miss it.
	@Test
	public void aShaderThatNamesItselfFollowsItsNewName()
			throws IOException {
		String own = "#pragma se input \"trail.frag\" frame=previous\n" + END;
		disk = new ProjectOnDisk(temp.getRoot(), "trail.frag", own);
		project = disk.project;
		disk.build(path("trail.frag"));

		List<ProjectPath> users = new ArrayList<>();
		project.readers(path("trail.frag"), () -> true,
				read -> users.addAll(read.users()));
		disk.settle();
		assertEquals(List.of(), users);
		rename("trail.frag", "comet.frag");

		assertEquals(own.replace("trail.frag", "comet.frag"),
				text("comet.frag"));
	}

	// Swirl read it when the folder was listed, and changed on disk since:
	// the line listed names something else now, and is left alone.
	@Test
	public void aFileChangedAfterTheListingKeepsWhatItNowSays()
			throws IOException {
		open();
		Files.write(new File(temp.getRoot(), "project/swirl.frag").toPath(),
				READ.getBytes(StandardCharsets.UTF_8));
		List<HostDirectives.Reference> named = disk.lines(
				path("textures/noise.png"));
		assertEquals(3, named.size());
		String now = "// no texture\n" + END;
		Files.write(new File(temp.getRoot(), "project/swirl.frag").toPath(),
				now.getBytes(StandardCharsets.UTF_8));

		rename("textures/noise.png", "textures/grain.png", named);

		assertEquals(now, text("swirl.frag"));
		assertEquals(READ.replace("noise.png", "grain.png"),
				text("circles.frag"));
	}

	// Thirty shaders read it; with a budget of a few of them, all are
	// saved, or journaled when the app dies before.
	@Test
	public void thirtyShadersAreAllSavedOrJournaled() throws IOException {
		List<String> files = new ArrayList<>(List.of("textures/noise.png",
				"noise"));
		for (int i = 0; i < 30; ++i) {
			files.add("s" + i + ".frag");
			files.add(READ);
		}
		disk = new ProjectOnDisk(temp.getRoot(), 1500, files.toArray(
				new String[0]));
		project = disk.project;
		disk.build(path("s0.frag"));

		rename("textures/noise.png", "textures/grain.png");

		assertEquals(30, project.unsaved().size());
		// Until their journals hold them, none may go.
		disk.later();
		int inMemory = 0;
		for (int i = 0; i < 30; ++i) {
			inMemory += project.document(path("s" + i + ".frag")) != null
					? 1 : 0;
		}
		// What the budget holds besides the shown one.
		assertTrue("in memory: " + inMemory, inMemory <= 12);

		OpenProject restarted = disk.restart();
		assertEquals(30, restarted.unsaved().size());
		List<Map<ProjectPath, OpenProject.Outcome>> saved = new ArrayList<>();
		restarted.save(false, saved::add);
		disk.settle();
		for (int i = 0; i < 30; ++i) {
			assertEquals(READ.replace("noise.png", "grain.png"),
					disk.stored("s" + i + ".frag"));
		}
		assertEquals(30, saved.get(0).size());
		assertTrue(restarted.unsaved().isEmpty());
	}

	private void open() throws IOException {
		disk = new ProjectOnDisk(temp.getRoot(), "circles.frag", READ,
				"photo.frag", READ, "swirl.frag", END,
				"textures/noise.png", "noise");
		project = disk.project;
		disk.build(path("circles.frag"));
		// Typed into Photo, which does not run.
		project.load(path("photo.frag"), -1, problem -> {
		});
		disk.settle();
		project.document(path("photo.frag")).replace(0, 0,
				Text.of("// mine\n"));
	}

	// As the drawer does, with the lines the reading of the folder gave.
	private void rename(String at, String target) {
		rename(at, target, disk.lines(path(at)));
	}

	private void rename(String at, String target,
			List<HostDirectives.Reference> named) {
		ProjectPath from = path(at);
		ProjectPath to = path(target);
		rename = new RenameReferences.Rename("key", project, from, to);
		RenameReferences.load(project, named, rename, () ->
				project.rename(from, to, moved ->
						RenameReferences.change(project, named, from, to,
								rename, () -> {
								})));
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
