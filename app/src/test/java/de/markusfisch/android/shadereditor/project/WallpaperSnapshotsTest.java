package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.LibraryTexture;

public class WallpaperSnapshotsTest {
	private static final String MAIN = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	// The trace that must not break: a wallpaper is set, then the
	// shaders move.
	@Test
	public void aWallpaperSetBeforeTheMoveStillShowsItsDatabaseShader()
			throws IOException {
		MoveDatabase database = database();
		List<MoveDatabase.Row> before = new ArrayList<>(database.rows);
		long wallpaper = 1;
		Library library = library();
		library.move(database, "Untitled", new LibraryMove.Chosen(0, 0), null, null);

		// The service reads what it read: no snapshot is installed,
		// and the row it shows is as it was.
		WallpaperSnapshots snapshots = snapshots();
		assertNull(snapshots.current());
		assertEquals(before, database.rows);
		// A list can mark the file that shader became.
		assertEquals(path("Plasma.frag"), library.wallpaperFile(
				snapshots.current(), wallpaper));
		assertNull(library.wallpaperFile(snapshots.current(), 99));

		// Editing the file does not reach the wallpaper.
		write(new File(library.folder(), "Plasma.frag"), "// edited\n");
		assertNull(snapshots().current());
		assertEquals(before, database.rows);
	}

	@Test
	public void aDeletedDatabaseShaderStaysMovedAndLeavesNoMark()
			throws IOException {
		MoveDatabase database = database();
		Library library = library();
		LibraryMove.Chosen none = new LibraryMove.Chosen(0, 0);
		library.move(database, "Untitled", none, null, null);
		File file = new File(library.folder(), "Plasma.frag");
		assertTrue(file.delete());
		assertTrue(library.kept().follow(move("Plasma.frag", null)));

		// The next run does not bring it back.
		library.move(database, "Untitled", none, null, null);
		assertFalse(file.exists());
		write(file, MAIN);
		assertNull(library.wallpaperFile(snapshots().current(), 1));
	}

	// What it reads as texts goes with it, as the pictures do.
	@Test
	public void aWallpaperHoldsItsTexts() throws IOException {
		File folder = temp.newFolder();
		write(new File(folder, "main.frag"), "#version 300 es\n" +
				"#pragma se input \"menu.txt\"\n" +
				"uniform highp usampler2D menu;\n" +
				"#pragma se input self as=text\n" +
				"uniform highp usampler2D source;\n" + MAIN);
		write(new File(folder, "menu.txt"), "Save\n");
		WallpaperSnapshots snapshots = snapshots();

		assertNull(snapshots.install(Preparation.prepare(
				new DirectoryProjectFiles(folder), path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL), path("main.frag"),
				1f, 0, path("main.frag"), null, OwnNumbers.NONE));
		write(new File(folder, "menu.txt"), "Edited\n");

		WallpaperSnapshots.Snapshot snapshot = snapshots.current();
		assertEquals("Save\n", new String(Files.readAllBytes(
				new File(snapshot.folder(), "menu.txt").toPath()),
				StandardCharsets.UTF_8));
		assertNotNull(prepare(snapshot).plan());
	}

	private static Preparation prepare(WallpaperSnapshots.Snapshot snapshot) {
		return Preparation.prepare(snapshot.files(), snapshot.entry(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
	}

	// An example the wallpaper was set to lies in a copy of its own: the
	// examples may be laid out otherwise by the next update, and it runs.
	@Test
	public void aWallpaperSetToAnExampleNeedsNoExamples() {
		DirectoryProjectFiles examples = new DirectoryProjectFiles(
				ExamplesTest.folder());
		for (ProjectPath example : ExamplesTest.shaders()) {
			WallpaperSnapshots snapshots = snapshots();
			assertNull(example.toString(), snapshots.install(
					Preparation.prepare(examples, example,
							ProjectLimits.DEFAULT, BuiltinNames.ALL),
					example, 1f, 0, null, "Examples", OwnNumbers.NONE));
			WallpaperSnapshots.Snapshot snapshot = snapshots.current();
			assertNull(snapshot.origin());
			Preparation again = Preparation.prepare(snapshot.files(),
					snapshot.entry(), ProjectLimits.DEFAULT,
					BuiltinNames.ALL);
			assertEquals(example.toString(), List.of(), again.diagnostics());
			assertNotNull(example.toString(), again.plan());
		}
	}

	@Test
	public void theScreensaversFileIsFollowedToItsNewName()
			throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0), null, null);
		WallpaperSnapshots screensaver = WallpaperSnapshots.screensaver(
				new File(temp.getRoot(), "files"));
		assertNull(screensaver.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), 1f, 0, path("Plasma.frag"), null,
				OwnNumbers.NONE));

		assertTrue(new File(library.folder(), "Plasma.frag").renameTo(
				new File(library.folder(), "Sun.frag")));
		assertTrue(library.kept().follow(move("Plasma.frag", "Sun.frag")));

		assertEquals(path("Sun.frag"), screensaver.current().origin());
	}

	@Test
	public void theLockScreensFileIsFollowedToItsNewName()
			throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0), null, null);
		WallpaperSnapshots lockScreen = WallpaperSnapshots.lockScreen(
				new File(temp.getRoot(), "files"));
		assertNull(lockScreen.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), 1f, 0, path("Plasma.frag"), null,
				OwnNumbers.NONE));

		assertTrue(new File(library.folder(), "Plasma.frag").renameTo(
				new File(library.folder(), "Sun.frag")));
		assertTrue(library.kept().follow(move("Plasma.frag", "Sun.frag")));

		assertEquals(path("Sun.frag"), lockScreen.current().origin());
	}

	@Test
	public void aWallpaperSetFromAFileShowsItsOwnCopy() throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0), null, null);
		WallpaperSnapshots snapshots = snapshots();
		assertNull(snapshots.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), .5f, 0, path("Plasma.frag"), null,
				OwnNumbers.NONE));

		WallpaperSnapshots.Snapshot snapshot = snapshots().current();
		assertEquals(path("Plasma.frag"), snapshot.entry());
		assertEquals(.5f, snapshot.quality(), 0f);
		assertEquals(path("Plasma.frag"), library.wallpaperFile(snapshot,
				2));
		// Only what the shader is made of was copied.
		assertTrue(new File(snapshot.folder(), "textures/noise.png")
				.isFile());
		assertFalse(new File(snapshot.folder(), "Clouds.frag").exists());
		// It draws without the library: its files are gone or changed.
		assertTrue(new File(library.folder(), "textures/noise.png")
				.delete());
		write(new File(library.folder(), "Plasma.frag"), "broken");
		Preparation shown = Preparation.prepare(snapshot.files(),
				snapshot.entry(), ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNotNull(shown.diagnostics().toString(), shown.plan());
	}

	// The most frames a second go with the snapshot, as its quality.
	@Test
	public void theFrameRateLimitIsInstalledWithTheShader() throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0), null, null);
		WallpaperSnapshots snapshots = snapshots();
		assertNull(snapshots.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), .5f, 15, path("Plasma.frag"), null,
				OwnNumbers.NONE));
		WallpaperSnapshots.Snapshot snapshot = snapshots().current();
		assertEquals(15, snapshot.frameRateLimit());
		assertEquals(.5f, snapshot.quality(), 0f);
		// Installed without one, it has none.
		assertNull(snapshots.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), 1f, 0, path("Plasma.frag"), null,
				OwnNumbers.NONE));
		assertEquals(0, snapshots().current().frameRateLimit());
	}

	// What runs while a number is tuned is not what the files say.
	@Test
	public void aTemporaryBuildIsNeverInstalled() throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0), null, null);
		WallpaperSnapshots snapshots = snapshots();

		assertNotNull(snapshots.install(prepare(library, "Plasma.frag")
						.asTemporary(), path("Plasma.frag"), 1f, 0,
				path("Plasma.frag"), null, OwnNumbers.NONE));
		assertNull(snapshots.current());
	}

	@Test
	public void theSnapshotBeforeStaysUntilTheNewOneIsWhole()
			throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0), null, null);
		WallpaperSnapshots snapshots = snapshots();
		snapshots.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), 1f, 0, path("Plasma.frag"), null,
				OwnNumbers.NONE);
		File first = snapshots.current().folder();

		// A shader with errors is not installed, and nothing changes.
		write(new File(library.folder(), "Broken.frag"),
				"#include \"missing.glsl\"\n" + MAIN);
		assertEquals(Said.of(Said.Kind.SNAPSHOT_HAS_ERRORS),
				snapshots.install(prepare(library, "Broken.frag"),
						path("Broken.frag"), 1f, 0, path("Broken.frag"), null,
				OwnNumbers.NONE));
		assertEquals(first, snapshots().current().folder());
		// A snapshot that was written and never published is not shown.
		write(new File(temp.getRoot(), "files/wallpaper/7/Clouds.frag"),
				MAIN);
		assertEquals(path("Plasma.frag"), snapshots().current().entry());

		// The next one takes its place. What was never installed
		// goes; the one that was shown until now stays for its reader.
		assertNull(snapshots.install(prepare(library, "Clouds.frag"),
				path("Clouds.frag"), 1f, 0, null, null, OwnNumbers.NONE));
		WallpaperSnapshots.Snapshot second = snapshots().current();
		assertEquals(path("Clouds.frag"), second.entry());
		assertNull(second.origin());
		assertNull(library.wallpaperFile(second, 1));
		assertTrue(first.exists());
		assertFalse(new File(temp.getRoot(), "files/wallpaper/7").exists());
		assertTrue(new File(second.folder(), "Clouds.frag").isFile());
		// The install after that removes it.
		assertNull(snapshots.install(prepare(library, "Clouds.frag"),
				path("Clouds.frag"), 1f, 0, null, null, OwnNumbers.NONE));
		assertFalse(first.exists());
		assertTrue(second.folder().exists());
	}

	// The service reads current, then the files, on its own thread,
	// while the queue installs the next snapshot.
	@Test
	public void aSnapshotItsReaderWasToldOfSurvivesTheNextInstall()
			throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0),
				null, null);
		WallpaperSnapshots snapshots = snapshots();
		Preparation build = prepare(library, "Plasma.frag");
		assertNull(snapshots.install(build, path("Plasma.frag"), 1f, 0,
				path("Plasma.frag"), null, OwnNumbers.NONE));
		WallpaperSnapshots.Snapshot told = snapshots.current();
		assertNull(snapshots.install(build, path("Plasma.frag"), 1f, 0,
				path("Plasma.frag"), null, OwnNumbers.NONE));
		assertNotNull(Preparation.prepare(told.files(), told.entry(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan());
		// A reader two installs behind finds nothing, reads current
		// again, and finds that one whole.
		assertNull(snapshots.install(build, path("Plasma.frag"), 1f, 0,
				path("Plasma.frag"), null, OwnNumbers.NONE));
		assertNull(Preparation.prepare(told.files(), told.entry(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan());
		WallpaperSnapshots.Snapshot again = snapshots.current();
		assertNotNull(Preparation.prepare(again.files(), again.entry(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan());
	}

	// Only the GPU's compiler knows a build fails; the service tells, and
	// the home screen goes back to the picture that worked.
	@Test
	public void aSnapshotTheServiceCannotDrawGivesWayToTheOneBefore()
			throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		WallpaperSnapshots.Snapshot dawn = snapshots.current();
		// With nothing before it, nothing is taken back.
		assertFalse(snapshots.reject(dawn));
		assertEquals(path("Dawn.frag"), snapshots().current().entry());

		install(library, snapshots, "Dusk.frag");
		WallpaperSnapshots.Snapshot dusk = snapshots.current();
		// What was installed since is not what failed.
		assertFalse(snapshots.reject(dawn));
		assertEquals(path("Dusk.frag"), snapshots().current().entry());

		assertTrue(snapshots.reject(dusk));
		WallpaperSnapshots.Snapshot back = snapshots().current();
		assertEquals(path("Dawn.frag"), back.entry());
		assertEquals(path("Dawn.frag"), library.wallpaperFile(back, 1));
		assertNotNull(Preparation.prepare(back.files(), back.entry(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan());
		// And once: the one before that, if it fails too, is not taken
		// back again, so that it cannot go on for ever.
		assertFalse(snapshots.reject(back));
		assertEquals(path("Dawn.frag"), snapshots().current().entry());

		// The next install is of the one that works.
		install(library, snapshots, "Noon.frag");
		assertTrue(snapshots.reject(snapshots.current()));
		assertEquals(path("Dawn.frag"), snapshots().current().entry());
	}

	@Test
	public void noSnapshotIsTakenBackToFilesThatAreGone() throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		File dawn = snapshots.current().folder();
		install(library, snapshots, "Dusk.frag");
		WallpaperSnapshots.Snapshot dusk = snapshots.current();
		for (File file : dawn.listFiles()) {
			assertTrue(file.delete());
		}
		assertTrue(dawn.delete());

		assertFalse(snapshots.reject(dusk));
		assertEquals(path("Dusk.frag"), snapshots().current().entry());
	}

	// Saving the file the wallpaper was made of, or one it reads, leaves the
	// home screen as it was; saving any other does not. The home screen can
	// be updated from what runs, so only when that is the wallpaper's file.
	@Test
	public void theWallpaperReadsTheFileItWasSetFromAndTheFilesItReads()
			throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0),
				null, null);
		WallpaperSnapshots snapshots = snapshots();
		assertEquals(new WallpaperSnapshots.Touched(false, false),
				snapshots.touched(List.of(path("Plasma.frag")),
						path("Plasma.frag")));

		assertNull(snapshots.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), 1f, 0, path("Plasma.frag"), null,
				OwnNumbers.NONE));
		assertEquals(new WallpaperSnapshots.Touched(true, true),
				snapshots.touched(List.of(path("Plasma.frag")),
						path("Plasma.frag")));
		// Another file runs: the wallpaper's file was saved, not what runs.
		assertEquals(new WallpaperSnapshots.Touched(true, false),
				snapshots.touched(List.of(path("Plasma.frag")),
						path("Clouds.frag")));
		assertEquals(new WallpaperSnapshots.Touched(true, false),
				snapshots.touched(List.of(path("Clouds.frag"),
						path("textures/noise.png")), path("Clouds.frag")));
		assertEquals(new WallpaperSnapshots.Touched(false, false),
				snapshots.touched(List.of(path("Clouds.frag")),
						path("Plasma.frag")));
		assertEquals(new WallpaperSnapshots.Touched(true, false),
				snapshots.touched(List.of(path("Plasma.frag")), null));

		// A shader of another folder is no file of the library.
		assertNull(snapshots.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), 1f, 0, null, "Elsewhere",
				OwnNumbers.NONE));
		assertEquals(new WallpaperSnapshots.Touched(false, false),
				snapshots.touched(List.of(path("Plasma.frag")),
						path("Plasma.frag")));
	}

	// A shader of the database is set after a file was: the database
	// shader shows, and a reader keeps the files it was told of.
	@Test
	public void anUninstalledSnapshotGivesWayToTheDatabaseShader()
			throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0),
				null, null);
		WallpaperSnapshots snapshots = snapshots();
		assertNull(snapshots.uninstall());
		assertNull(snapshots.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), 1f, 0, path("Plasma.frag"), null,
				OwnNumbers.NONE));
		WallpaperSnapshots.Snapshot told = snapshots.current();

		assertNull(snapshots.uninstall());
		assertNull(snapshots.current());
		assertEquals(path("Clouds.frag"), library.wallpaperFile(
				snapshots.current(), 2));
		assertNotNull(Preparation.prepare(told.files(), told.entry(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan());

		// And a file again after that.
		assertNull(snapshots.install(prepare(library, "Clouds.frag"),
				path("Clouds.frag"), 1f, 0, path("Clouds.frag"), null,
				OwnNumbers.NONE));
		assertEquals(path("Clouds.frag"), snapshots.current().entry());
	}

	// A file of another folder is no file of the library: where it is
	// from is kept to name it.
	@Test
	public void aSnapshotOfAnotherFolderKnowsWhereItIsFrom()
			throws IOException {
		Library library = library();
		library.move(database(), "Untitled", new LibraryMove.Chosen(0, 0),
				null, null);
		WallpaperSnapshots snapshots = snapshots();
		assertNull(snapshots.install(prepare(library, "Plasma.frag"),
				path("Plasma.frag"), 1f, 0, null, "Proj",
				OwnNumbers.NONE));
		WallpaperSnapshots.Snapshot snapshot = snapshots.current();
		assertNull(snapshot.origin());
		assertEquals("Proj", snapshot.source());
	}

	@Test
	public void aReferenceNothingWroteIsNoSnapshot() throws IOException {
		write(new File(temp.getRoot(), "files/wallpaper/current"),
				"1\nfast\nmain.frag\n\n\n0\n1\n1\n");
		assertNull(snapshots().current());
		write(new File(temp.getRoot(), "files/wallpaper/current"),
				"1\n1.0\nmain.frag\n\n\n0\n1\n1\n");
		// Its folder is not there.
		assertNull(snapshots().current());
		write(new File(temp.getRoot(), "files/wallpaper/current"), "1\n");
		assertNull(snapshots().current());
	}

	// The mark of the wallpaper is the file's path now, and the manifest is
	// the only thing that changes: the wallpaper is not loaded again.
	@Test
	public void theOriginFollowsARenameAndAFolderRename() throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "a/Dawn.frag");
		File current = new File(temp.getRoot(), "files/wallpaper/current");
		WallpaperSnapshots.Snapshot before = snapshots.current();

		assertTrue(library.kept().follow(move("a/Dawn.frag", "a/Dusk.frag")));
		WallpaperSnapshots.Snapshot after = snapshots.current();
		assertEquals(path("a/Dusk.frag"), after.origin());
		assertEquals(path("a/Dusk.frag"), library.wallpaperFile(after, 0));
		assertEquals(before.folder(), after.folder());
		assertEquals(before.entry(), after.entry());
		assertEquals(before.quality(), after.quality(), 0f);
		assertEquals(before.source(), after.source());

		assertTrue(library.kept().follow(move("a", "b/c")));
		assertEquals(path("b/c/Dusk.frag"), snapshots.current().origin());
		assertTrue(current.isFile());
	}

	@Test
	public void theMarkIsRightWhileTheAppEndedBeforeFollowing()
			throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		// Noted, and the app ended before anything followed.
		assertTrue(new Following(new File(temp.getRoot(),
				"files/library/following")).add(move("Dawn.frag", "Dusk.frag")));
		assertEquals(path("Dawn.frag"), snapshots.current().origin());
		assertEquals(path("Dusk.frag"), library().wallpaperFile(
				snapshots.current(), 0));

		assertTrue(library().follow());
		assertEquals(path("Dusk.frag"), snapshots.current().origin());
		assertEquals(path("Dusk.frag"), library().wallpaperFile(
				snapshots.current(), 0));
	}

	// The wallpaper goes on showing its copy; a file made under the old name
	// is not the wallpaper.
	@Test
	public void aDeletedFileLeavesNoMarkForANewOneOfItsName()
			throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		assertTrue(new Following(new File(temp.getRoot(),
				"files/library/following")).add(move("Dawn.frag", null)));
		write(new File(library.folder(), "Dawn.frag"), MAIN);
		assertNull(library.wallpaperFile(snapshots.current(), 0));

		assertTrue(library().follow());
		WallpaperSnapshots.Snapshot after = snapshots.current();
		assertNotNull(after);
		assertNull(after.origin());
		assertNull(library().wallpaperFile(after, 0));
		assertEquals(path("Dawn.frag"), after.entry());
	}

	@Test
	public void anotherFileTakingTheOldNameIsNotMarked() throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		assertTrue(library.kept().follow(move("Dawn.frag", "Dusk.frag")));
		write(new File(library.folder(), "Dawn.frag"), MAIN);
		assertEquals(path("Dusk.frag"), library.wallpaperFile(
				snapshots.current(), 0));
		// Another move of the new file does not drag the origin along.
		assertTrue(library.kept().follow(move("Dawn.frag", "Other.frag")));
		assertEquals(path("Dusk.frag"), snapshots.current().origin());
	}

	@Test
	public void theOriginComesBackWithTheUndoOfADeletion()
			throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		Journal.Move aside = Asides.of(path("Dawn.frag"));
		assertTrue(library.kept().follow(aside));
		assertNull(library.wallpaperFile(snapshots.current(), 0));
		assertTrue(library.kept().follow(
				new Journal.Move(aside.to(), aside.from())));
		assertEquals(path("Dawn.frag"), snapshots.current().origin());
		assertEquals(path("Dawn.frag"), library.wallpaperFile(
				snapshots.current(), 0));
	}

	// A wallpaper set in between wins.
	@Test
	public void theUndoOfADeletionDoesNotTakeAnotherWallpaper()
			throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		Journal.Move aside = Asides.of(path("Dawn.frag"));
		assertTrue(library.kept().follow(aside));
		// Another one is installed, taken of no file of the library.
		assertNull(snapshots.install(prepare(library, "Dawn.frag"),
				path("Dawn.frag"), 1f, 0, null, null, OwnNumbers.NONE));
		assertTrue(library.kept().follow(
				new Journal.Move(aside.to(), aside.from())));
		assertNull(snapshots.current().origin());
		// And the same wallpaper set again from another file.
		write(new File(library.folder(), "Dusk.frag"), MAIN);
		assertNull(snapshots.install(prepare(library, "Dusk.frag"),
				path("Dusk.frag"), 1f, 0, path("Dusk.frag"), null,
				OwnNumbers.NONE));
		assertTrue(library.kept().follow(
				new Journal.Move(aside.to(), aside.from())));
		assertEquals(path("Dusk.frag"), snapshots.current().origin());
	}

	@Test
	public void theRuntimeFollowsRenamesAndGoesWithTheFile()
			throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "a/Dawn.frag");
		WallpaperSnapshots.Snapshot running = snapshots.current();
		assertEquals(0, snapshots.runtimeNanos(running));
		snapshots.saveRuntime(running, 5, null);

		assertTrue(library.kept().follow(move("a/Dawn.frag", "a/Dusk.frag")));
		assertEquals(5, snapshots.runtimeNanos(snapshots.current()));
		// The engine that runs knows the old name only.
		snapshots.saveRuntime(running, 6, null);
		assertEquals(6, snapshots.runtimeNanos(snapshots.current()));
		assertTrue(library.kept().follow(move("a", "b/c")));
		assertEquals(6, snapshots.runtimeNanos(snapshots.current()));
		install(library, snapshots, "b/c/Dusk.frag");
		assertEquals(6, snapshots.runtimeNanos(snapshots.current()));
		// A new file of the old name has none.
		install(library, snapshots, "a/Dawn.frag");
		assertEquals(0, snapshots.runtimeNanos(snapshots.current()));
		// Also not where its copy is the one before.
		assertTrue(library.kept().follow(move("b/c/Dusk.frag", "Noon.frag")));
		install(library, snapshots, "Noon.frag");
		assertEquals(6, snapshots.runtimeNanos(snapshots.current()));

		// With Undo it comes back, and for good it goes.
		Journal.Move aside = Asides.of(path("Noon.frag"));
		assertTrue(library.kept().follow(aside));
		assertTrue(library.kept().follow(
				new Journal.Move(aside.to(), aside.from())));
		assertEquals(6, snapshots.runtimeNanos(snapshots.current()));
		running = snapshots.current();
		assertTrue(library.kept().follow(move("Noon.frag", null)));
		// Its copy still runs, and a new file of its name has none of it.
		snapshots.saveRuntime(running, 7, null);
		assertEquals(7, snapshots.runtimeNanos(snapshots.current()));
		install(library, snapshots, "Noon.frag");
		assertEquals(0, snapshots.runtimeNanos(snapshots.current()));
	}

	@Test
	public void ofTwoEnginesTheOneThatRanLongerCounts() throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		WallpaperSnapshots.Snapshot dawn = snapshots.current();
		snapshots.saveRuntime(dawn, 9, null);
		snapshots.saveRuntime(dawn, 3, null);
		assertEquals(9, snapshots.runtimeNanos(dawn));
		// Saved as it is changed, and by nobody who is two copies behind.
		install(library, snapshots, "Dusk.frag");
		snapshots.saveRuntime(dawn, 10, null);
		assertEquals(10, snapshots.runtimeNanos(dawn));
		install(library, snapshots, "Noon.frag");
		snapshots.saveRuntime(dawn, 11, null);
		assertEquals(10, snapshots.runtimeNanos(dawn));
	}

	// As of an example, or of a folder somewhere else.
	@Test
	public void aCopyOfNoFileKeepsItsOwnRuntime() throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		write(new File(library.folder(), "Dawn.frag"), MAIN);
		for (int i = 0; i < 2; ++i) {
			assertNull(snapshots.install(prepare(library, "Dawn.frag"),
					path("Dawn.frag"), 1f, 0, null, null, OwnNumbers.NONE));
			assertEquals(0, snapshots.runtimeNanos(snapshots.current()));
			snapshots.saveRuntime(snapshots.current(), 4, null);
			assertEquals(4, snapshots().runtimeNanos(snapshots.current()));
		}
		// The screensaver's has the same number, and is another.
		WallpaperSnapshots screensaver = WallpaperSnapshots.screensaver(
				new File(temp.getRoot(), "files"));
		for (int i = 0; i < 2; ++i) {
			assertNull(screensaver.install(prepare(library, "Dawn.frag"),
					path("Dawn.frag"), 1f, 0, null, null, OwnNumbers.NONE));
		}
		assertEquals(snapshots.current().setAs(),
				screensaver.current().setAs());
		assertEquals(0, snapshots.runtimeNanos(screensaver.current()));
	}

	@Test
	public void aDamagedRuntimeIsNone() throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		WallpaperSnapshots.Snapshot dawn = snapshots.current();
		snapshots.saveRuntime(dawn, 8, null);
		File[] places = new File(temp.getRoot(), "files/wallpaper/runtimes")
				.listFiles();
		assertEquals(1, places.length);
		File file = new File(places[0], "runtime");
		for (String damaged : new String[]{"", "8", "\n", "-8\n", "8.5\n",
				"99999999999999999999\n", "\0\0\0\n", "8\n8\n"}) {
			write(file, damaged);
			assertEquals(damaged, 0, snapshots.runtimeNanos(dawn));
			snapshots.saveRuntime(dawn, 8, null);
			assertEquals(damaged, 8, snapshots.runtimeNanos(dawn));
		}
		assertTrue(file.delete() && file.mkdirs());
		assertEquals(0, snapshots.runtimeNanos(dawn));
		snapshots.saveRuntime(dawn, 9, null);
	}

	private static long[] counts(long seen, long pictures) {
		long[] counts = new long[Ran.COUNTS];
		counts[Ran.SEEN] = seen;
		counts[Ran.PICTURES] = pictures;
		return counts;
	}

	// The record of a file's place, when it was written last.
	private File ranOf(String path) {
		return new File(new ShaderPlaces(new File(temp.getRoot(),
				"files/wallpaper/runtimes"), null).place(path(path)),
				Ran.FILE);
	}

	@Test
	public void theLastEightThatRanTheNewestFirst() throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		assertEquals(List.of(), snapshots.ran());
		for (int i = 0; i < 10; ++i) {
			install(library, snapshots, "S" + i + ".frag");
			snapshots.saveRuntime(snapshots.current(), 1, counts(i, 1));
			assertTrue(ranOf("S" + i + ".frag").setLastModified(
					1_000_000L + i * 10_000L));
		}
		// An old one again is the newest, and what was not drawn is none.
		install(library, snapshots, "S0.frag");
		snapshots.saveRuntime(snapshots.current(), 2, counts(50, 2));
		install(library, snapshots, "S1.frag");
		snapshots.saveRuntime(snapshots.current(), 2, counts(0, 0));
		List<String> names = new ArrayList<>();
		for (Ran ran : snapshots.ran()) {
			names.add(ran.origin().toString());
		}
		assertEquals(List.of("S0.frag", "S9.frag", "S8.frag", "S7.frag",
				"S6.frag", "S5.frag", "S4.frag", "S3.frag"), names);
		// Of the copy set last alone.
		assertEquals(50, snapshots.ran().get(0).counts()[Ran.SEEN]);
	}

	@Test
	public void aFileSetAnewHasNoRecordUntilThatCopyRan()
			throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		snapshots.saveRuntime(snapshots.current(), 1, counts(3, 1));
		install(library, snapshots, "Dawn.frag");
		assertEquals(List.of(), snapshots.ran());
		snapshots.saveRuntime(snapshots.current(), 2, counts(4, 1));
		assertEquals(4, snapshots.ran().get(0).counts()[Ran.SEEN]);
	}

	@Test
	public void howItRanFollowsARenameAndGoesWithTheFile()
			throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		WallpaperSnapshots.Snapshot dawn = snapshots.current();
		snapshots.saveRuntime(dawn, 1, counts(3, 1));
		assertTrue(library.kept().follow(move("Dawn.frag", "Dusk.frag")));
		snapshots.saveRuntime(dawn, 2, counts(4, 1));
		assertEquals(1, snapshots.ran().size());
		assertEquals(path("Dusk.frag"), snapshots.ran().get(0).origin());
		assertEquals(7, snapshots.ran().get(0).counts()[Ran.SEEN]);
		assertTrue(library.kept().follow(move("Dusk.frag", null)));
		assertEquals(List.of(), snapshots.ran());
		// Its copy still runs.
		snapshots.saveRuntime(dawn, 3, counts(5, 1));
		assertNull(snapshots.ran().get(0).origin());
		assertEquals("Dawn.frag", snapshots.ran().get(0).name());
	}

	@Test
	public void aRecordCutShortOrOfAnotherVersionIsLeftOut()
			throws IOException {
		Library library = library();
		WallpaperSnapshots snapshots = snapshots();
		install(library, snapshots, "Dawn.frag");
		WallpaperSnapshots.Snapshot dawn = snapshots.current();
		snapshots.saveRuntime(dawn, 1, counts(1234, 56));
		File file = ranOf("Dawn.frag");
		String whole = new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
		for (int length = 0; length < whole.length(); ++length) {
			write(file, whole.substring(0, length));
			assertEquals(List.of(), snapshots.ran());
		}
		for (String other : new String[]{"2" + whole.substring(1),
				whole.replace("1234", "12x4"), whole + "more\n"}) {
			write(file, other);
			assertEquals(List.of(), snapshots.ran());
		}
		// It starts anew.
		snapshots.saveRuntime(dawn, 2, counts(5, 1));
		assertEquals(5, snapshots.ran().get(0).counts()[Ran.SEEN]);
		// More or fewer counts are of an app that counts more or less.
		for (String other : new String[]{" 7 8 9\n", "\n"}) {
			String[] lines = whole.split("\n");
			write(file, lines[0] + "\n" + lines[1] + "\n" + lines[2] +
					"\n1234 56 0 0 0" + other);
			assertEquals(1234, snapshots.ran().get(0).counts()[Ran.SEEN]);
			assertEquals(56, snapshots.ran().get(0).counts()[Ran.PICTURES]);
		}
	}

	// No manifest is nothing to follow; one that cannot be read is not
	// followed, so the move stays noted.
	@Test
	public void aManifestThatCannotBeReadIsNotFollowed() throws IOException {
		Library library = library();
		assertTrue(library.kept().follow(move("A.frag", "B.frag")));
		assertTrue(library.follow());
		assertTrue(new File(temp.getRoot(), "files/wallpaper/current")
				.mkdirs());
		// Noted, and not followed: it is tried again.
		library.kept().follow(move("Dawn.frag", "Dusk.frag"));
		assertFalse(library.follow());
	}

	private void install(Library library, WallpaperSnapshots snapshots,
			String name) throws IOException {
		write(new File(library.folder(), name), MAIN);
		assertNull(snapshots.install(prepare(library, name), path(name), 1f, 0,
				path(name), null, OwnNumbers.NONE));
	}

	private static Journal.Move move(String from, String to) {
		return new Journal.Move(path(from), to != null ? path(to) : null);
	}

	private Library library() {
		File userFiles = new File(temp.getRoot(), "user-files");
		File files = new File(temp.getRoot(), "files");
		userFiles.mkdirs();
		files.mkdirs();
		return new Library(userFiles, files);
	}

	private WallpaperSnapshots snapshots() {
		return WallpaperSnapshots.of(new File(temp.getRoot(), "files"));
	}

	private static Preparation prepare(Library library, String entry) {
		return Preparation.prepare(library.files(), path(entry),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
	}

	private static MoveDatabase database() {
		MoveDatabase database = new MoveDatabase();
		database.textures.put("noise", new LibraryTexture(false, 8, 8));
		database.images.put("noise", Pictures.png(1));
		database.add(1, "Plasma", "uniform sampler2D noise;\n" + MAIN);
		database.add(2, "Clouds", MAIN);
		return database;
	}

	private static void write(File file, String text) throws IOException {
		file.getParentFile().mkdirs();
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(text.getBytes(StandardCharsets.UTF_8));
		}
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
