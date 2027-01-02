package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

// A file as the sound of a shader, for a build and for what leaves.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class SongFileTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final ProjectPath SONG = ProjectPath.of("Night drive.mp3");

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final byte[] song = new byte[200000];
	private final MemoryProjectFiles files = new MemoryProjectFiles();

	public SongFileTest() {
		Arrays.fill(song, (byte) 0xfb);
		files.put("main.frag", "#pragma se sound \"Night drive.mp3\"\n" +
				"uniform sampler2D soundSamples;\nvoid main() {}\n")
				.put("Night drive.mp3", song);
	}

	private Preparation prepare() {
		return Preparation.prepare(files, MAIN, ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
	}

	@Test
	public void aBuildReadsOnlyItsHead() {
		Preparation prepared = prepare();
		assertEquals(List.of(), prepared.diagnostics());
		assertFalse(files.readPaths.contains(SONG));
		assertEquals(SONG, prepared.plan().sound().song());
		assertNull(prepared.plan().sound().plan());
		assertEquals(1, prepared.plan().sound().line());
		assertEquals(FileRole.Kind.SONG,
				prepared.roles().get(SONG).kind());
		ProjectFiles.Content read = prepared.files().get(SONG);
		assertEquals(FileKind.SOUND_HEAD, read.bytes().length);
		assertArrayEquals(song,
				((ProjectFiles.Content) read.all()).bytes());
		// Also where it is built once more of what it read.
		Preparation again = Preparation.prepare(prepared.reading(
				prepared.files()), MAIN, ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
		assertArrayEquals(song, ((ProjectFiles.Content) again.files()
				.get(SONG).all()).bytes());
	}

	@Test
	public void aFileThatIsNotThereIsSaidAtTheLine() {
		files.put("main.frag", "\n#pragma se sound \"Day.mp3\"\n" +
				"void main() {}\n");
		ProjectDiagnostic problem = prepare().diagnostics().get(0);
		assertEquals(Said.Kind.FILE_NOT_FOUND, problem.said().kind());
		assertEquals(2, problem.line());
	}

	@Test
	public void aPictureIsNoSoundAndALongTextIsAShader() {
		// By its name it was meant as a sound, and else as a shader.
		files.put("Night drive.mp3", Pictures.png());
		assertEquals(Said.of(Said.Kind.SONG_NO_SOUND, "Night drive.mp3"),
				prepare().diagnostics().get(0).said());
		files.put("Night drive.mp3", "Not found\n");
		assertEquals(Said.of(Said.Kind.SONG_NO_SOUND, "Night drive.mp3"),
				prepare().diagnostics().get(0).said());
		files.put("main.frag", "#pragma se sound \"a.dat\"\nvoid main() {}\n")
				.put("a.dat", Pictures.png());
		assertEquals(Said.Kind.NOT_SOUND_SHADER,
				prepare().diagnostics().get(0).said().kind());
		files.put("main.frag", "#pragma se sound \"Night drive.mp3\"\n" +
				"void main() {}\n");
		// Cut within a character, wherever that is.
		for (int i = 0; i < 4; ++i) {
			files.put("Night drive.mp3", "//" + "x".repeat(i) +
					"\ud83d\ude00".repeat(20000) + "\nvoid main() {}\n");
			assertEquals(List.of(), prepare().diagnostics());
			assertNull(prepare().plan().sound().song());
		}
	}

	@Test
	public void itIsSharedWhole() throws Exception {
		Sharing sharing = Sharing.of(files, MAIN, MAIN, BuiltinNames.ALL);
		assertEquals(List.of(), sharing.missing());
		assertArrayEquals(song, sharing.files().get(SONG.toString()));
	}

	@Test
	public void aWallpaperHoldsItWhole() throws Exception {
		WallpaperSnapshots snapshots = WallpaperSnapshots.of(
				temp.newFolder());
		assertNull(snapshots.install(prepare(), MAIN, 1f, 0, MAIN, null,
				OwnNumbers.NONE));
		WallpaperSnapshots.Snapshot snapshot = snapshots.current();
		assertArrayEquals(song, Files.readAllBytes(snapshot.folder().toPath()
				.resolve(SONG.toString())));
		assertEquals(SONG, Preparation.prepare(snapshot.files(),
				snapshot.entry(), ProjectLimits.DEFAULT, BuiltinNames.ALL)
				.plan().sound().song());
	}

	@Test
	public void oneTooLargeIsNeverReadWhole() throws Exception {
		byte[] large = new byte[FileKind.SOUND_MOST + 1];
		Arrays.fill(large, (byte) 0xfb);
		java.io.File folder = temp.newFolder();
		Files.write(folder.toPath().resolve(SONG.toString()), large);
		Files.write(folder.toPath().resolve("main.frag"),
				files.read(MAIN).bytes());
		ProjectStore disk = new DirectoryProjectFiles(folder);
		Preparation prepared = Preparation.prepare(disk, MAIN,
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), prepared.diagnostics());
		ProjectFiles.Read all = prepared.files().get(SONG).all();
		assertEquals(ProjectFiles.TOO_LARGE,
				((ProjectFiles.Failed) all).said());

		Sharing sharing = Sharing.of(disk, MAIN, MAIN, BuiltinNames.ALL);
		assertEquals(List.of(SONG.toString()), sharing.missing());
		assertFalse(sharing.files().containsKey(SONG.toString()));

		WallpaperSnapshots snapshots = WallpaperSnapshots.of(
				temp.newFolder());
		assertEquals(Said.Kind.SONG_LARGE, snapshots.install(prepared, MAIN,
				1f, 0, MAIN, null, OwnNumbers.NONE).kind());
		assertNull(snapshots.current());
	}

	// The song is none of the libraries, which have a limit of their own.
	@Test
	public void theLargestIsSharedBesideALibrary() throws Exception {
		byte[] large = new byte[FileKind.SOUND_MOST];
		Arrays.fill(large, (byte) 0xfb);
		java.io.File folder = temp.newFolder();
		ProjectStore disk = new DirectoryProjectFiles(folder);
		java.io.File library = new java.io.File(folder, "lib/a");
		assertTrue(library.mkdirs());
		Files.write(folder.toPath().resolve(SONG.toString()), large);
		Files.write(folder.toPath().resolve("main.frag"),
				("#pragma se sound \"Night drive.mp3\"\n" +
						"#include \"lib/a/a.glsl\"\nvoid main() {}\n")
						.getBytes(StandardCharsets.UTF_8));
		Files.write(library.toPath().resolve("a.glsl"),
				"float a;\n".getBytes(StandardCharsets.UTF_8));
		Files.write(library.toPath().resolve("LICENSE"),
				new byte[2 << 20]);
		Sharing sharing = Sharing.of(disk, MAIN, MAIN, BuiltinNames.ALL);
		assertEquals(List.of(), sharing.missing());
		assertEquals(large.length,
				sharing.files().get(SONG.toString()).length);
		assertEquals(2 << 20, sharing.files().get("lib/a/LICENSE").length);
		// Those are not read past it either.
		Files.write(library.toPath().resolve("LICENSE"),
				new byte[(16 << 20) + 1]);
		assertEquals(Said.Kind.LIBRARIES_TOO_LARGE,
				((StoreProblem) org.junit.Assert.assertThrows(
						java.io.IOException.class, () -> Sharing.of(disk, MAIN,
								MAIN, BuiltinNames.ALL))).said().kind());
	}

	// Turned over the wallpaper itself: what is set is only the numbers.
	@Test
	public void aTurnedWallpaperKeepsItWholeOrLeavesNothing()
			throws Exception {
		files.put("main.frag", "#pragma se sound \"Night drive.mp3\"\n" +
				"#pragma se control min=0 max=2\nconst float Load = 1.0;\n" +
				"void main() {}\n");
		WallpaperSnapshots snapshots = WallpaperSnapshots.of(
				temp.newFolder());
		assertNull(snapshots.install(prepare(), MAIN, 1f, 0, MAIN, null,
				OwnNumbers.NONE));
		Control.Key load = Preparation.prepare(snapshots.current().files(),
				MAIN, ProjectLimits.DEFAULT, BuiltinNames.ALL).plan()
				.controls().get(0).key();
		for (double value : new double[]{.5, 1.5}) {
			assertNull(snapshots.turn(snapshots.current(),
					Map.of(load, Control.Value.of(value)), BuiltinNames.ALL));
			File folder = snapshots.current().folder();
			assertArrayEquals(song, Files.readAllBytes(
					folder.toPath().resolve(SONG.toString())));
			File set = new File(folder.getPath() + ".set");
			assertTrue(new File(set, "main.frag").isFile());
			assertFalse(new File(set, SONG.toString()).exists());
		}

		File folder = snapshots.current().folder();
		byte[] large = new byte[FileKind.SOUND_MOST + 1];
		Arrays.fill(large, (byte) 0xfb);
		Files.write(folder.toPath().resolve(SONG.toString()), large);
		Set<String> before = Set.of(folder.getParentFile().list());
		assertEquals(Said.Kind.SONG_LARGE, snapshots.turn(
				snapshots.current(), Map.of(load, Control.Value.of(1)),
				BuiltinNames.ALL).kind());
		assertEquals(before, Set.of(folder.getParentFile().list()));
	}

	@Test
	public void theHeadOfEveryStoreThatStandsOverAnotherIsTheFiles() {
		ProjectFiles over = new FilesOver(java.util.Set.of(MAIN),
				java.util.Set.of(), path -> new ProjectFiles.Content(
				"text".getBytes(StandardCharsets.UTF_8), "r"), files);
		assertEquals(8, over.head(SONG, 8).length);
		assertTrue(files.readPaths.isEmpty());
		assertEquals(4, over.head(MAIN, 8).length);
		files.unreadable = "asked with the limit";
		assertTrue(over.read(SONG, 8) instanceof ProjectFiles.Failed);
	}
}
