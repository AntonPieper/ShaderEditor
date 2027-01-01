package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** An update by a ZIP: whole or not at all, and taken back. */
public class ZipWritingTest {
	private static final String MAIN = """
			#pragma se control min=0 max=1
			const float GLOW = 0.5;
			uniform vec2 resolution;
			void main() {
				gl_FragColor = vec4(GLOW * gl_FragCoord.xy / resolution, 0, 1);
			}
			""";
	private static final String NEWER = MAIN.replace("0.5", "0.25") +
			"// newer\n";
	// Changed, in a new folder, gone with its folder, in another case, kept.
	private static final String[] ONE = {"main.frag", MAIN, "sky.png", "\0p",
			"old/gone.glsl", "g\n", "case.glsl", "c\n", "mine.glsl", "m\n",
			"deleted.glsl", "d\n"};
	private static final String[] TWO = {"main.frag", NEWER, "sky.png",
			"\0longer", "new/one.glsl", "n\n", "Case.glsl", "c\n",
			"mine.glsl", "m\n", "deleted.glsl", "d\n"};
	private static final ProjectPath MAIN_FILE = path("One/main.frag");
	// In the copies, which have the value chosen in their text.
	private static final String HAD = MAIN.replace("0.5", "0.9");
	private static final String HAS_NEW = NEWER.replace("0.25", "0.9");
	private static final long ROOM = 1L << 40;

	/** The process ends here. */
	private static final class Killed extends Error {
	}

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Runnable stepped = StateFile.stepped;
	private File root;
	private File dir;
	private ProjectStore files;
	private PictureStore store;
	private File app;
	private ZipWriting.Wallpapers wallpapers;
	private final List<Copies.On> told = new ArrayList<>();
	private Said stays;
	// Steps until the process ends, none for a negative.
	private int left = -1;
	// What the storage refuses to change, or null.
	private String refuses;

	@Before
	public void setUp() throws IOException {
		open(temp.newFolder());
	}

	private void open(File in) {
		root = new File(in, "root");
		dir = new File(in, "updating");
		assertTrue(root.isDirectory() || root.mkdirs());
		files = changing(new DirectoryProjectFiles(root));
		app = new File(in, "app");
		store = new Library(root, app).store();
		wallpapers = new ZipWriting.Wallpapers() {
			@Override
			public WallpaperSnapshots of(Copies.On on) {
				return on == Copies.On.HOME ? WallpaperSnapshots.of(app)
						: WallpaperSnapshots.lockScreen(app);
			}

			@Override
			public Said install(Copies.On on, ProjectPath file) {
				return set(on, file);
			}

			@Override
			public void changed(Copies.On on) {
				told.add(on);
			}

			@Override
			public void stays(Said why) {
				stays = why;
			}
		};
		StateFile.stepped = this::step;
	}

	@After
	public void goOn() {
		StateFile.stepped = stepped;
	}

	private void step() {
		if (left == 0) {
			throw new Killed();
		}
		--left;
	}

	// A step is before and after each change.
	private ProjectStore changing(ProjectStore stored) {
		return (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, args) -> {
					boolean changes = method.getName().matches("write|delete");
					if (changes && args[0].toString().equals(refuses)) {
						return new ProjectStore.Refused(
								ProjectStore.Refusal.FAILED, "no");
					}
					try {
						if (changes) {
							step();
						}
						Object done = method.invoke(stored, args);
						if (changes) {
							step();
						}
						return done;
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
				});
	}

	@Test
	public void itWritesWhatTheZipBringsAndTakesItBack() throws Exception {
		begin();
		Map<String, String> before = all();
		ZipWriting writing = ready(TWO);
		assertEquals("only its own folder changed", before, all());
		assertNull(writing.write(files, store));
		assertFalse(writing.isHalf());
		assertUpdated();
		assertFalse(new File(root, "One/old").exists());

		assertNull(writing.undo(files, store));
		assertEquals(before, all());
		assertFalse(new File(root, "One/new").exists());
		writing.discard();
		assertFalse(dir.exists());
	}

	// As the app does, with the values chosen.
	private Said set(Copies.On on, ProjectPath file) {
		Preparation preparation = Preparation.prepare(
				new DirectoryProjectFiles(root), file, ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
		return wallpapers.of(on).install(preparation, file, 1f, 0, file, null,
				preparation.plan() == null ? OwnNumbers.NONE
						: OwnNumbers.of(store, preparation.reading(
								preparation.files()), file, true, Set.of(),
								BuiltinNames.ALL));
	}

	private String shown(Copies.On on) {
		WallpaperSnapshots.Snapshot is = wallpapers.of(on).current();
		return is == null ? null : new String(((ProjectFiles.Content) is
				.files().read(is.entry())).bytes(), StandardCharsets.UTF_8);
	}

	private ZipWriting withWallpaper(Copies.On... on) throws Exception {
		for (Copies.On one : on) {
			assertNull(set(one, MAIN_FILE));
		}
		List<Copies.On> all = List.of(on);
		ZipWriting writing = ready(TWO);
		writing.renew(wallpapers, new Copies(
				all.contains(Copies.On.HOME) ? MAIN_FILE : null,
				all.contains(Copies.On.LOCK) ? MAIN_FILE : null,
				all.contains(Copies.On.LOCK)));
		return writing;
	}

	@Test
	public void theWallpaperComesAlongAndGoesBack() throws Exception {
		begin();
		ZipWriting writing = withWallpaper(Copies.On.HOME, Copies.On.LOCK);
		assertNull(writing.write(files, store));
		assertNull(writing.notRenewed);
		for (Copies.On on : List.of(Copies.On.HOME, Copies.On.LOCK)) {
			assertEquals("with the value", HAS_NEW, shown(on));
		}
		assertNull(writing.undo(files, store));
		assertEquals(HAD, shown(Copies.On.HOME));
		assertEquals(HAD, shown(Copies.On.LOCK));
		assertEquals(List.of(Copies.On.HOME, Copies.On.LOCK, Copies.On.HOME,
				Copies.On.LOCK), told);
	}

	@Test
	public void onlyTheCopyOfThisShaderComesAlong() throws Exception {
		begin();
		assertTrue(files.write(path("Other.frag"), MAIN.getBytes(
				StandardCharsets.UTF_8), null) instanceof ProjectStore.Done);
		assertNull(set(Copies.On.HOME, path("Other.frag")));
		assertNull(withWallpaper(Copies.On.LOCK).write(files, store));
		assertEquals(MAIN, shown(Copies.On.HOME));
		assertEquals(HAS_NEW, shown(Copies.On.LOCK));
		assertEquals(List.of(Copies.On.LOCK), told);
	}

	@Test
	public void aWallpaperSetSinceIsLeftAloneByUndo() throws Exception {
		begin();
		assertTrue(files.write(path("Other.frag"), MAIN.getBytes(
				StandardCharsets.UTF_8), null) instanceof ProjectStore.Done);
		ZipWriting writing = withWallpaper(Copies.On.HOME, Copies.On.LOCK);
		assertNull(writing.write(files, store));
		assertNull(set(Copies.On.HOME, path("Other.frag")));
		assertNull(writing.undo(files, store));
		assertEquals(MAIN, read(files, "main.frag"));
		assertEquals(path("Other.frag"),
				wallpapers.of(Copies.On.HOME).current().origin());
		assertEquals(HAD, shown(Copies.On.LOCK));
	}

	// The files are the user's wish, and the old copy still draws.
	@Test
	public void aWallpaperThatCannotBeMadeStaysAndTheFilesAreWritten()
			throws Exception {
		begin();
		assertNull(set(Copies.On.HOME, MAIN_FILE));
		ZipWriting writing = ready("main.frag", "#include \"gone.glsl\"\n" +
				NEWER, "sky.png", "\0p", "mine.glsl", "m\n", "deleted.glsl",
				"d\n");
		writing.renew(wallpapers, new Copies(MAIN_FILE, MAIN_FILE, false));
		assertNull(writing.write(files, store));
		assertEquals(Said.Kind.SNAPSHOT_HAS_ERRORS,
				writing.notRenewed.kind());
		assertEquals(HAD, shown(Copies.On.HOME));
		assertTrue(read(files, "main.frag").endsWith(NEWER));
		assertNull(writing.undo(files, store));
		assertEquals(HAD, shown(Copies.On.HOME));
		assertEquals(List.of(), told);
	}

	// After every step of the update, and of its Undo: a copy that is
	// installed is the old or the new one, and both end with the files.
	@Test
	public void aProcessThatEndsAnywhereTakesTheWallpaperWithTheFiles()
			throws Exception {
		for (boolean back : new boolean[]{false, true}) {
			int kills = 0;
			for (int steps = 0; ; ++steps) {
				open(temp.newFolder());
				begin();
				ZipWriting writing = withWallpaper(Copies.On.HOME,
						Copies.On.LOCK);
				if (back) {
					assertNull(writing.write(files, store));
				}
				left = steps;
				try {
					assertNull(back ? writing.undo(files, store)
							: writing.write(files, store));
					left = -1;
					break;
				} catch (Killed e) {
					++kills;
					assertOneOfBoth();
					left = steps % 7;
					resumeKilled();
					left = -1;
					assertOneOfBoth();
					assertNull(ZipWriting.resume(dir, stores(), wallpapers));
				}
				boolean isNew = read(files, "main.frag").equals(NEWER);
				for (Copies.On on : List.of(Copies.On.HOME, Copies.On.LOCK)) {
					assertEquals(back + " " + steps, isNew ? HAS_NEW : HAD,
							shown(on));
				}
			}
			assertTrue(String.valueOf(kills), kills > 20);
		}
	}

	private void assertOneOfBoth() {
		for (Copies.On on : List.of(Copies.On.HOME, Copies.On.LOCK)) {
			assertTrue(shown(on), Set.of(HAD, HAS_NEW).contains(shown(on)));
		}
	}

	// What the service does with a lock screen's copy the GPU refuses.
	@Test
	public void aLockCopyTheGpuRefusedComesBackWithUndo() throws Exception {
		begin();
		ZipWriting writing = withWallpaper(Copies.On.LOCK);
		assertNull(writing.write(files, store));
		WallpaperSnapshots lock = wallpapers.of(Copies.On.LOCK);
		assertTrue(lock.uninstall(lock.current()));
		assertNull(writing.undo(files, store));
		assertEquals(MAIN, read(files, "main.frag"));
		assertEquals(HAD, shown(Copies.On.LOCK));
		assertEquals(List.of(Copies.On.LOCK, Copies.On.LOCK), told);
	}

	@Test
	public void aLockCopyTheUserTookOffStaysOff() throws Exception {
		begin();
		ZipWriting writing = withWallpaper(Copies.On.LOCK);
		assertNull(writing.write(files, store));
		assertNull(wallpapers.of(Copies.On.LOCK).uninstall());
		assertNull(writing.undo(files, store));
		assertNull(wallpapers.of(Copies.On.LOCK).current());
	}

	@Test
	public void undoSaysThatTheWallpaperCouldNotGoBack() throws Exception {
		begin();
		ZipWriting writing = withWallpaper(Copies.On.HOME);
		assertNull(writing.write(files, store));
		File copies = new File(app, "wallpaper");
		assertTrue(copies.setWritable(false));
		try {
			assertNull(writing.undo(files, store));
			assertEquals(MAIN, read(files, "main.frag"));
			assertEquals(HAS_NEW, shown(Copies.On.HOME));
			assertNotNull("nothing is said", writing.notRenewed);
		} finally {
			assertTrue(copies.setWritable(true));
		}
	}

	// Undo was cut off before the wallpaper, then the folder is renamed.
	@Test
	public void theCopyThatComesBackKnowsWhereItsFileIsNow()
			throws Exception {
		begin();
		ZipWriting writing = withWallpaper(Copies.On.HOME);
		assertNull(writing.write(files, store));
		for (int steps = 0; ; ++steps) {
			left = steps;
			try {
				writing.undo(files, store);
				throw new AssertionError("it was not cut off");
			} catch (Killed e) {
				if (read(files, "main.frag").equals(MAIN)) {
					break;
				}
				left = -1;
				assertNull(ZipWriting.resume(dir, stores(), wallpapers));
				open(temp.newFolder());
				begin();
				writing = withWallpaper(Copies.On.HOME);
				assertNull(writing.write(files, store));
			}
		}
		left = -1;
		assertEquals(HAS_NEW, shown(Copies.On.HOME));
		assertTrue(store.follow(new Journal.Move(path("One"), path("Two"))));
		assertTrue(files.rename(path("One"), path("Two"))
				instanceof ProjectStore.Done);
		assertNull(ZipWriting.resume(dir, stores(), wallpapers));
		assertEquals(HAD, shown(Copies.On.HOME));
		assertEquals(path("Two/main.frag"),
				wallpapers.of(Copies.On.HOME).current().origin());
	}

	// The process ended within the writing, and the next one has no room.
	@Test
	public void theNextStartSaysThatTheWallpaperStayed() throws Exception {
		cutWithWallpaper();
		File copies = new File(app, "wallpaper");
		assertTrue(copies.setWritable(false));
		try {
			assertNull(ZipWriting.resume(dir, stores(), wallpapers));
		} finally {
			assertTrue(copies.setWritable(true));
		}
		assertUpdated();
		assertEquals(HAD, shown(Copies.On.HOME));
		assertNotNull("nothing is said", stays);
	}

	// The process ended within the writing, and the next one set another.
	@Test
	public void aWallpaperSetWhileThePlanWaitsStays() throws Exception {
		cutWithWallpaper();
		assertNull(set(Copies.On.HOME, MAIN_FILE));
		String set = wallpapers.of(Copies.On.HOME).current().setAs();
		assertNull(ZipWriting.resume(dir, stores(), wallpapers));
		assertUpdated();
		assertEquals(set, wallpapers.of(Copies.On.HOME).current().setAs());
		assertNull(stays);
	}

	private void cutWithWallpaper() throws Exception {
		begin();
		ZipWriting writing = withWallpaper(Copies.On.HOME);
		for (left = 0; ; ) {
			int steps = left;
			try {
				writing.write(files, store);
				throw new AssertionError("it was not cut off");
			} catch (Killed e) {
				if (writing.isHalf()) {
					break;
				}
				left = steps + 1;
			}
		}
		left = -1;
	}

	@Test
	public void theNextZipGoesFromTheOneWritten() throws Exception {
		begin();
		assertNull(ready(TWO).write(files, store));
		Unzip same = read(TWO);
		ZipRecord now = same.record().find(store, files);
		assertEquals(ZipRecord.Age.SAME, same.record().age(now));
		assertEquals(Set.of("mine.glsl", "deleted.glsl", "only.glsl"),
				ZipUpdate.of(store, files, now, same.record(),
						BuiltinNames.ALL).files().keySet());
	}

	// After every single step, and what goes on may be cut off as well.
	@Test
	public void aProcessThatEndsAnywhereLeavesAllOrNothing()
			throws Exception {
		int whole = 0;
		int nothing = 0;
		for (int steps = 0; ; ++steps) {
			open(temp.newFolder());
			begin();
			Map<String, String> before = all();
			left = steps;
			try {
				ready(TWO).write(files, store);
				left = -1;
				break;
			} catch (Killed e) {
				left = steps % 7;
				resumeKilled();
				left = -1;
				assertNull(ZipWriting.resume(dir, stores(), wallpapers));
			}
			assertFalse(dir.exists());
			if (all().equals(before)) {
				++nothing;
				assertEquals("nothing comes after all", 0, whole);
			} else {
				++whole;
				assertUpdated();
			}
		}
		assertTrue(nothing + ", " + whole, nothing > 10 && whole > 20);
	}

	@Test
	public void anUndoThatIsCutOffAnywhereGoesOn() throws Exception {
		for (int steps = 0; ; ++steps) {
			open(temp.newFolder());
			begin();
			Map<String, String> before = all();
			ZipWriting writing = ready(TWO);
			assertNull(writing.write(files, store));
			Map<String, String> after = all();
			left = steps;
			try {
				writing.undo(files, store);
				left = -1;
				assertEquals(before, all());
				break;
			} catch (Killed e) {
				left = -1;
				assertNull(ZipWriting.resume(dir, stores(), wallpapers));
			}
			Map<String, String> is = all();
			assertTrue("step " + steps, is.equals(before) ||
					is.equals(after));
		}
	}

	private void resumeKilled() {
		try {
			ZipWriting.resume(dir, stores(), wallpapers);
		} catch (Killed e) {
			// Another one goes on.
		}
	}

	@Test
	public void aFileTheStorageRefusesPutsAllBack() throws Exception {
		for (String file : new String[]{"main.frag", "sky.png",
				"old/gone.glsl", "new/one.glsl", "case.glsl", "Case.glsl"}) {
			open(temp.newFolder());
			begin();
			Map<String, String> before = all();
			ZipWriting writing = ready(TWO);
			refuses = "One/" + file;
			Said why = writing.write(files, store);
			refuses = null;
			assertEquals(Said.Kind.NOT_WRITTEN, why.kind());
			assertFalse(writing.isHalf());
			assertEquals(file, before, all());
		}
	}

	// As where the disk is full in both directions.
	@Test
	public void whatCannotBePutBackIsAtTheNextStart() throws Exception {
		begin();
		Map<String, String> before = all();
		ZipWriting writing = ready(TWO);
		ProjectStore full = changing(files);
		int[] changes = {0};
		ProjectStore fails = (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, args) -> method.getName().matches(
						"write|delete") && ++changes[0] > 3
						? new ProjectStore.Refused(
								ProjectStore.Refusal.FAILED, "full")
						: method.invoke(full, args));
		assertEquals(Said.Kind.ALSO, writing.write(fails, store).kind());
		assertTrue(writing.isHalf());
		assertNotEquals(before, all());
		assertNull(ZipWriting.resume(dir, stores(), wallpapers));
		assertEquals(before, all());
	}

	@Test
	public void whatIsTypedAfterTheUpdateIsNotLostByUndo() throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		assertNull(writing.write(files, store));
		for (String file : new String[]{"main.frag", "new/one.glsl"}) {
			String was = Files.readString(file(file).toPath());
			write(file, was + "// typed\n");
			Map<String, String> typed = all();
			assertEquals("One/" + file + " was changed since",
					writing.undo(files, store).english());
			assertEquals(typed, all());
			write(file, was);
		}
		// A file of one's own is none of the update's.
		write("new/own.glsl", "own\n");
		assertNull(writing.undo(files, store));
		assertEquals("own\n", Files.readString(file("new/own.glsl").toPath()));
		assertEquals(MAIN, Files.readString(file("main.frag").toPath()));
	}

	@Test
	public void aValueChosenAfterTheUpdateStaysWithUndo() throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		assertNull(writing.write(files, store));
		choose(NEWER, 0.7);
		assertNull(writing.undo(files, store));
		assertTrue(ChosenValues.held(store, path("One")).contains("\t0.7\t"));
	}

	@Test
	public void withoutRoomNothingIsBegun() throws Exception {
		begin();
		Map<String, String> before = all();
		Unzip zip = read(TWO);
		ZipRecord came = zip.record().find(store, files);
		ZipUpdate update = ZipUpdate.of(store, files, came, zip.record(),
				BuiltinNames.ALL);
		assertEquals(Said.Kind.NEEDS_ROOM, assertThrows(
				LibraryAdding.Refused.class, () -> ZipWriting.of(dir, "key",
						store, files, update, came, zip, 100)).said().kind());
		assertFalse(dir.exists());
		assertEquals(before, all());
	}

	@Test
	public void whatBothChangedIsNotWritten() throws Exception {
		begin();
		write("sky.png", "\0mine");
		Map<String, String> before = all();
		assertEquals(Said.Kind.CHANGED_SINCE, assertThrows(
				LibraryAdding.Refused.class, () -> ready(TWO)).said().kind());
		assertEquals(before, all());
	}

	// Another app wrote, after the sheet was made and before the tap.
	@Test
	public void aFileChangedMeanwhileStaysAndAllIsPutBack()
			throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		write("main.frag", "other\n");
		Map<String, String> before = all();
		assertEquals(Said.Kind.CHANGED_SINCE,
				writing.write(files, store).kind());
		assertEquals(before, all());
	}

	@Test
	public void aFolderDeletedMeanwhileDoesNotComeBack() throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		Library.remove(new File(root, "One"));
		assertNotNull(writing.write(files, store));
		assertFalse(new File(root, "One").exists());

		// Also where the process ended within.
		open(temp.newFolder());
		begin();
		ZipWriting cut = ready(TWO);
		left = 8;
		assertThrows(Killed.class, () -> cut.write(files, store));
		left = -1;
		Library.remove(new File(root, "One"));
		assertNull(ZipWriting.resume(dir, stores(), wallpapers));
		assertFalse(new File(root, "One").exists());
		assertFalse(dir.exists());
	}

	// Of the folders the update empties and of those its Undo does: what is in
	// no list as well, and a folder with nothing in it.
	@Test
	public void aFolderWithAnythingOfTheUsersInItStays() throws Exception {
		for (String own : new String[]{".hidden", "photo.raw", "empty/"}) {
			open(temp.newFolder());
			begin();
			make("old/" + own);
			ZipWriting writing = ready(TWO);
			assertNull(writing.write(files, store));
			assertFalse(file("old/gone.glsl").exists());
			assertTrue(own, file("old/" + own).exists());

			make("new/" + own);
			assertNull(writing.undo(files, store));
			assertTrue(file("old/gone.glsl").exists());
			assertFalse(file("new/one.glsl").exists());
			assertTrue(own, file("old/" + own).exists());
			assertTrue(own, file("new/" + own).exists());
		}
	}

	private void make(String own) throws IOException {
		assertTrue(own.endsWith("/") ? file(own).mkdir()
				: file(own).createNewFile());
	}

	// It deletes a folder with all in it and cannot tell whether it is empty:
	// so the folder stays, also where it is.
	@Test
	public void aProviderIsNeverAskedToDeleteAFolder() throws Exception {
		FakeDocuments documents = new FakeDocuments();
		files = new SafProjectFiles(documents, documents.root.id, true);
		begin();
		assertNull(ready(TWO).write(files, store));
		assertFalse(files.exists(path("One/old/gone.glsl")));
		assertNotNull(files.list(path("One/old")));
		assertEquals(ProjectStore.Refusal.UNSUPPORTED, ((ProjectStore.Refused)
				files.delete(path("One/old"), null)).refusal());
	}

	// A provider writes in place: the process may end within a file.
	@Test
	public void aFileOfAProviderCutInTheMiddleIsWrittenWhole()
			throws Exception {
		boolean[] cuts = {false};
		FakeDocuments documents = new FakeDocuments() {
			@Override
			public void write(String id, byte[] bytes) throws IOException {
				if (cuts[0] && bytes.length == 7) {
					super.write(id, java.util.Arrays.copyOf(bytes, 3));
					throw new Killed();
				}
				super.write(id, bytes);
			}
		};
		files = new SafProjectFiles(documents, documents.root.id, true);
		begin();
		ZipWriting writing = ready(TWO);
		cuts[0] = true;
		assertThrows(Killed.class, () -> writing.write(files, store));
		assertEquals("\0lo", read(files, "sky.png"));
		cuts[0] = false;
		assertNull(ZipWriting.resume(dir, stores(), wallpapers));
		assertEquals("\0longer", read(files, "sky.png"));
		assertEquals(NEWER, read(files, "main.frag"));
	}

	private void unpackPlain(String... one) throws IOException {
		unpack(read(one));
	}

	private static final String[] B1 = {"main.frag", MAIN, "a/b.glsl", "b\n"};
	private static final String[] B2 = {"main.frag", NEWER, "a", "file\n"};

	// A folder becomes a file, and something of the user's is in it.
	@Test
	public void folderBecomesFileIsPutBack() throws Exception {
		unpackPlain(B1);
		write("a/own.glsl", "own\n");
		Map<String, String> before = all();
		ZipWriting writing = ready(B2);
		Said why = writing.write(files, store);
		assertNotNull(why);
		assertFalse(why.english(), writing.isHalf());
		assertEquals(before, all());
	}

	// The same where the storage never deletes a folder.
	@Test
	public void folderBecomesFileIsPutBackAtAProvider() throws Exception {
		FakeDocuments documents = new FakeDocuments();
		files = new SafProjectFiles(documents, documents.root.id, true);
		unpackPlain(B1);
		ZipWriting writing = ready(B2);
		Said why = writing.write(files, store);
		if (why != null) {
			assertFalse(why.english(), writing.isHalf());
			assertEquals("b\n", read(files, "a/b.glsl"));
			assertEquals(MAIN, read(files, "main.frag"));
		} else {
			assertEquals("file\n", read(files, "a"));
		}
	}

	// A file became a folder, and the user added to that before Undo.
	@Test
	public void fileBecameFolderAndUndo() throws Exception {
		unpackPlain(B2);
		ZipWriting writing = ready(B1);
		assertNull(writing.write(files, store));
		write("a/own.glsl", "own\n");
		Map<String, String> after = all();
		assertNotNull(writing.undo(files, store));
		assertFalse(writing.isHalf());
		assertEquals(after, all());
	}

	// Cut off, then the folder is renamed in the app.
	@Test
	public void renamedWhileThePlanWaits() throws Exception {
		begin();
		ZipWriting cut = ready(TWO);
		// After the first files went.
		left = 14;
		assertThrows(Killed.class, () -> cut.write(files, store));
		left = -1;
		assertFalse(file("old/gone.glsl").exists());
		Journal.Move move = new Journal.Move(path("One"), path("Two"));
		assertTrue(store.follow(move));
		assertTrue(files.rename(path("One"), path("Two"))
				instanceof ProjectStore.Done);
		assertNull(ZipWriting.resume(dir, stores(), wallpapers));
		assertEquals(NEWER, Files.readString(
				new File(root, "Two/main.frag").toPath()));
		assertTrue(new File(root, "Two/new/one.glsl").exists());
		assertEquals("\0longer", Files.readString(
				new File(root, "Two/sky.png").toPath()));
		assertEquals("changed\n", Files.readString(
				new File(root, "Two/mine.glsl").toPath()));
		assertTrue(ChosenValues.held(store, path("Two")).contains("0.9"));
		ZipRecord now = read(TWO).record().find(store, files);
		assertEquals(path("Two"), now.folder());
		assertEquals(ZipRecord.Age.SAME, read(TWO).record().age(now));
		assertFalse(new File(root, "One").exists());
		assertFalse(dir.exists());
	}

	// Another shader has the name by then.
	@Test
	public void anotherFolderOfThatNameStaysAsItIs() throws Exception {
		begin();
		ZipWriting cut = ready(TWO);
		left = 14;
		assertThrows(Killed.class, () -> cut.write(files, store));
		left = -1;
		Journal.Move gone = new Journal.Move(path("One"), null);
		assertTrue(store.follow(gone));
		Library.remove(new File(root, "One"));
		put("main.frag", "another\n");
		Map<String, String> before = all();
		ZipWriting.resume(dir, stores(), wallpapers);
		assertEquals(before, all());
	}

	// After every step, and the one that goes on is cut off as well.
	@Test
	public void renamedAfterAnyStepIsAllOrNothing() throws Exception {
		int whole = 0;
		for (int steps = 0; ; ++steps) {
			open(temp.newFolder());
			begin();
			left = steps;
			try {
				ready(TWO).write(files, store);
				break;
			} catch (Killed e) {
				left = -1;
			}
			store.follow(new Journal.Move(path("One"), path("Two")));
			assertTrue(files.rename(path("One"), path("Two"))
					instanceof ProjectStore.Done);
			left = steps % 7;
			try {
				ZipWriting.resume(dir, stores(), wallpapers);
			} catch (Killed e) {
				// Another one goes on.
			}
			left = -1;
			assertNull(ZipWriting.resume(dir, stores(), wallpapers));
			assertFalse(dir.exists());
			boolean now = Files.readString(new File(root,
					"Two/main.frag").toPath()).equals(NEWER);
			whole += now ? 1 : 0;
			String at = "step " + steps;
			assertEquals(at, now ? "\0longer" : "\0p", Files.readString(
					new File(root, "Two/sky.png").toPath()));
			assertEquals(at, now, new File(root, "Two/new").exists());
			assertEquals(at, !now, new File(root,
					"Two/old/gone.glsl").exists());
			assertEquals(at, now ? ZipRecord.Age.SAME : ZipRecord.Age.NEWER,
					read(TWO).record().age(read(TWO).record().find(store,
							files)));
			assertFalse(at, new File(root, "One").exists());
		}
		assertTrue("" + whole, whole > 20);
	}

	// Undo of a file that became a folder, in both storages.
	@Test
	public void fileBecameFolderIsTakenBack() throws Exception {
		unpackPlain(B2);
		Map<String, String> before = all();
		ZipWriting writing = ready(B1);
		assertNull(writing.write(files, store));
		assertNull(writing.undo(files, store));
		assertEquals(before, all());
	}

	@Test
	public void fileBecameFolderIsTakenBackOrStaysAtAProvider()
			throws Exception {
		FakeDocuments documents = new FakeDocuments();
		files = new SafProjectFiles(documents, documents.root.id, true);
		unpackPlain(B2);
		ZipWriting writing = ready(B1);
		assertNull(writing.write(files, store));
		assertNotNull(writing.undo(files, store));
		assertFalse(writing.isHalf());
		assertEquals("b\n", read(files, "a/b.glsl"));
		assertEquals(MAIN, read(files, "main.frag"));
	}

	// A value chosen between the sheet and the tap.
	@Test
	public void aValueChosenBetweenTheSheetAndTheTapStays()
			throws Exception {
		begin();
		Unzip zip = read(TWO);
		ZipRecord came = zip.record().find(store, files);
		ZipUpdate update = ZipUpdate.of(store, files, came, zip.record(),
				BuiltinNames.ALL);
		choose(MAIN, 0.7);
		try {
			ZipWriting.of(dir, "key", store, files, update, came, zip, ROOM)
					.write(files, store);
		} catch (LibraryAdding.Refused e) {
			assertEquals(Said.Kind.CHANGED_SINCE, e.said().kind());
		}
		assertTrue(ChosenValues.held(store, path("One")).contains("\t0.7\t"));
	}

	// A second ZIP into the folder of one that is half.
	@Test
	public void aSecondZipLeavesTheCopiesOfOneThatIsHalf() throws Exception {
		begin();
		ZipWriting cut = ready(TWO);
		left = 14;
		assertThrows(Killed.class, () -> cut.write(files, store));
		left = -1;
		assertThrows(LibraryAdding.Refused.class, () -> ready(TWO));
		assertNull(ZipWriting.resume(dir, stores(), wallpapers));
		assertUpdated();
	}

	// Typed after the sheet was reckoned, before all was made ready.
	@Test
	public void typedBetweenTheSheetAndTheTap() throws Exception {
		begin();
		Unzip zip = read(TWO);
		ZipRecord came = zip.record().find(store, files);
		ZipUpdate update = ZipUpdate.of(store, files, came, zip.record(),
				BuiltinNames.ALL);
		write("main.frag", MAIN + "// typed\n");
		write("case.glsl", "typed\n");
		Map<String, String> before = all();
		try {
			ZipWriting.of(dir, "key", store, files, update, came, zip, ROOM)
					.write(files, store);
		} catch (LibraryAdding.Refused e) {
			assertEquals(Said.Kind.CHANGED_SINCE, e.said().kind());
		}
		assertEquals(before, all());
	}

	// Emptied by the user while the plan waited, storage that replaces.
	@Test
	public void aFileEmptiedWhileThePlanWaitsStaysEmpty() throws Exception {
		begin();
		ZipWriting cut = ready(TWO);
		left = 14;
		assertThrows(Killed.class, () -> cut.write(files, store));
		left = -1;
		assertEquals(MAIN, Files.readString(file("main.frag").toPath()));
		write("main.frag", "");
		ZipWriting.resume(dir, stores(), wallpapers);
		assertEquals("", Files.readString(file("main.frag").toPath()));
	}

	// A file somebody else made where a new one was to come.
	@Test
	public void aFileMadeMeanwhileIsNotDeletedByPuttingBack()
			throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		assertTrue(file("new").mkdir());
		write("new/one.glsl", "n");
		assertNotNull(writing.write(files, store));
		assertTrue(file("new/one.glsl").exists());
	}

	// A value chosen again after the update, then Undo, then a build.
	@Test
	public void aValueChosenAfterTheUpdateIsShownAfterUndo()
			throws Exception {
		begin();
		ZipWriting writing = ready(TWO);
		assertNull(writing.write(files, store));
		choose(NEWER, 0.7);
		assertNull(writing.undo(files, store));
		Map<Control.Key, double[]> is = ChosenValues.take(store,
				path("One/main.frag"), () -> controls(MAIN), true, Set.of(),
				true);
		assertEquals(1, is.size());
		assertArrayEquals(new double[]{0.7}, is.values().iterator().next(),
				0);
	}

	// The message goes, and with it discard, after a half put back.
	@Test
	public void discardKeepsWhatIsHalf() throws Exception {
		begin();
		Map<String, String> before = all();
		ZipWriting writing = ready(TWO);
		int[] changes = {0};
		ProjectStore stored = files;
		ProjectStore fails = (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, args) -> method.getName().matches(
						"write|delete") && ++changes[0] > 3
						? new ProjectStore.Refused(
								ProjectStore.Refusal.FAILED, "full")
						: method.invoke(stored, args));
		assertNotNull(writing.write(fails, store));
		assertTrue(writing.isHalf());
		writing.discard();
		ZipWriting.resume(dir, stores(), wallpapers);
		assertEquals(before, all());
	}

	// The provider answers again at a later start.
	@Test
	public void aProviderThatIsAwayKeepsThePlan() throws Exception {
		FakeDocuments documents = new FakeDocuments();
		files = changing(new SafProjectFiles(documents, documents.root.id,
				true));
		begin();
		ZipWriting cut = ready(TWO);
		left = 14;
		assertThrows(Killed.class, () -> cut.write(files, store));
		left = -1;
		for (Exception away : new Exception[]{new IOException("away"),
				new SecurityException("no grant"),
				new java.io.FileNotFoundException("ejected")}) {
			documents.failure = away;
			files = new SafProjectFiles(documents, documents.root.id, true);
			assertNotNull(ZipWriting.resume(dir, stores(), wallpapers));
			assertTrue(dir.exists());
		}
		documents.failure = null;
		files.forgetListings();
		assertNull(ZipWriting.resume(dir, stores(), wallpapers));
		assertEquals(NEWER, read(files, "main.frag"));
		assertEquals("\0longer", read(files, "sky.png"));
	}

	// A provider is cut off after every step and within each write.
	@Test
	public void aProviderCutAnywhereLeavesAllOrNothing() throws Exception {
		for (int undo = 0; undo < 2; ++undo) {
			for (int steps = 0; ; ++steps) {
				open(temp.newFolder());
				int[] cut = {-1};
				FakeDocuments documents = new FakeDocuments() {
					private void step() {
						if (cut[0] == 0) {
							throw new Killed();
						}
						--cut[0];
					}

					@Override
					public void write(String id, byte[] bytes)
							throws IOException {
						for (int n : new int[]{0, bytes.length / 2}) {
							super.write(id, java.util.Arrays.copyOf(bytes, n));
							step();
						}
						super.write(id, bytes);
						step();
					}

					@Override
					public String create(String in, String name,
							boolean folder) throws IOException {
						String id = super.create(in, name, folder);
						step();
						return id;
					}

					@Override
					public void delete(String id) throws IOException {
						super.delete(id);
						step();
					}
				};
				files = new SafProjectFiles(documents, documents.root.id,
						true);
				begin();
				ZipWriting writing = ready(TWO);
				if (undo == 1) {
					assertNull(writing.write(files, store));
				}
				cut[0] = steps;
				try {
					assertNull(undo == 1 ? writing.undo(files, store)
							: writing.write(files, store));
					break;
				} catch (Killed e) {
					cut[0] = -1;
					assertNull(ZipWriting.resume(dir, stores(), wallpapers));
				}
				String at = undo + " " + steps;
				assertEquals(at, undo == 1 ? MAIN : NEWER,
						read(files, "main.frag"));
				assertEquals(at, undo == 1 ? "\0p" : "\0longer",
						read(files, "sky.png"));
				assertEquals(at, undo == 1, files.exists(
						path("One/old/gone.glsl")));
				assertEquals(at, undo == 0, files.exists(
						path("One/new/one.glsl")));
				assertEquals(at, "changed\n", read(files, "mine.glsl"));
			}
		}
	}

	// The grant is lost as the files are copied.
	@Test
	public void aLostGrantIsSaidAndNotThrown() throws Exception {
		FakeDocuments documents = new FakeDocuments();
		files = new SafProjectFiles(documents, documents.root.id, true);
		begin();
		Unzip zip = read(TWO);
		ZipRecord came = zip.record().find(store, files);
		ZipUpdate update = ZipUpdate.of(store, files, came, zip.record(),
				BuiltinNames.ALL);
		documents.failure = new SecurityException("no grant");
		Said why = assertThrows(LibraryAdding.Refused.class,
				() -> ZipWriting.of(dir, "key", store, files, update, came,
						zip, ROOM)).said();
		assertNotEquals(Said.Kind.APP_STORAGE_NOT_WRITTEN, why.kind());
	}

	// A file over 16 MiB at a provider, and one that is at no revision.
	@Test
	public void aLargeFileOfAProviderIsReplacedAtItsRevision() {
		FakeDocuments documents = new FakeDocuments();
		FakeDocuments.Node node = documents.put("big.bin", "");
		node.bytes = new byte[17 << 20];
		ProjectStore saf = new SafProjectFiles(documents, documents.root.id,
				true);
		ProjectPath big = path("big.bin");
		assertTrue(saf.write(big, new byte[1], null)
				instanceof ProjectStore.Refused);
		assertTrue(saf.write(big, new byte[1], "sha256:0")
				instanceof ProjectStore.Refused);
		assertEquals(17 << 20, node.bytes.length);
		ProjectStore.Change half = saf.write(big, (ProjectStore.Source) out -> {
			out.write(1);
			throw new IOException("torn");
		}, saf.digest(big));
		assertTrue(half instanceof ProjectStore.Refused);
		assertTrue(saf.write(big, new byte[1], saf.digest(big))
				instanceof ProjectStore.Done);
	}

	// From the ZIP to the update and back, in a process that has no more.
	@Test
	public void sixtyFourMegabytesPassWith32Free() throws Exception {
		for (int version = 1; version < 3; ++version) {
			try (ZipOutputStream zip = new ZipOutputStream(
					new FileOutputStream(new File(temp.getRoot(),
							version + ".zip")))) {
				zip.setLevel(1);
				zip.putNextEntry(new ZipEntry("main.frag"));
				zip.write(MAIN.getBytes(StandardCharsets.UTF_8));
				zip.putNextEntry(new ZipEntry("sky.png"));
				byte[] part = new byte[1 << 20];
				part[0] = (byte) version;
				for (int j = 0; j < 64; ++j) {
					zip.write(part);
				}
			}
		}
		ProcessBuilder java = new ProcessBuilder(new File(System.getProperty(
				"java.home"), "bin/java").getPath(), "-Xmx40m",
				"-XX:+UseSerialGC", Large.class.getName(),
				temp.getRoot().getPath());
		java.environment().put("CLASSPATH",
				System.getProperty("java.class.path"));
		Process process = java.redirectErrorStream(true).start();
		String said = new String(process.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8);
		assertEquals(said, 0, process.waitFor());
		assertEquals("free 32, 2, 1\n", said);
	}

	/** In a process of its own. */
	static final class Large {
		public static void main(String[] args) throws Exception {
			ZipWritingTest test = new ZipWritingTest();
			File folder = new File(args[0]);
			test.open(folder);
			System.gc();
			Runtime runtime = Runtime.getRuntime();
			byte[] taken = new byte[(int) (runtime.maxMemory() -
					runtime.totalMemory() + runtime.freeMemory() -
					(32 << 20))];
			long free = runtime.maxMemory() - runtime.totalMemory() +
					runtime.freeMemory();
			test.unpack(test.read(folder, 1));
			ZipWriting writing = test.ready(test.read(folder, 2));
			String said = "free " + Math.round(free / 1048576.0);
			said += writing.write(test.files, test.store) != null ? "!"
					: ", " + test.first();
			said += writing.undo(test.files, test.store) != null ? "!"
					: ", " + test.first();
			System.out.println(said + (taken.length < 0 ? "!" : ""));
		}
	}

	private int first() throws IOException {
		try (InputStream in = new FileInputStream(file("sky.png"))) {
			return in.read();
		}
	}

	private Unzip read(File folder, int version) throws IOException {
		try (InputStream in = new FileInputStream(new File(folder,
				version + ".zip"))) {
			return read(new File(folder, "staging" + version), in);
		}
	}

	private static Unzip read(File staging, InputStream zip) {
		Unzip unzip = new Unzip(staging);
		assertNull(unzip.read(zip, "One.zip", "Untitled"));
		return unzip;
	}

	private Unzip read(String... contents) throws IOException {
		return read(temp.newFolder(), new ByteArrayInputStream(
				ZipRecordTest.zip(0, contents)));
	}

	// Unpacked, then a file changed, one added, one deleted, one value chosen.
	private void begin() throws IOException {
		unpack(read(ONE));
		put("mine.glsl", "changed\n");
		put("only.glsl", "only\n");
		assertTrue(files.delete(path("One/deleted.glsl"), files.digest(
				path("One/deleted.glsl"))) instanceof ProjectStore.Done);
		choose(MAIN, 0.9);
	}

	private void put(String file, String text) {
		ProjectPath path = path("One/" + file);
		assertTrue(files.write(path, text.getBytes(StandardCharsets.UTF_8),
				files.digest(path)) instanceof ProjectStore.Done);
	}

	private void unpack(Unzip unzip) {
		unzip.recordIn(store);
		Unzip.Writing writing = unzip.into(files, null, List.of(),
				() -> null, null, new Unzip.Unfinished(new File(
						root.getParentFile(), "notes"), "key"));
		Unzip.Result result = null;
		while (result == null && !writing.isFailed()) {
			result = writing.step();
		}
		assertNotNull(result);
		assertEquals(path("One"), result.folder());
	}

	private ZipWriting ready(String... contents) throws Exception {
		return ready(read(contents));
	}

	private ZipWriting ready(Unzip unzip) throws Exception {
		ZipRecord came = unzip.record().find(store, files);
		assertNotNull(came);
		return ZipWriting.of(dir, "key", store, files, ZipUpdate.of(store,
				files, came, unzip.record(), BuiltinNames.ALL), came, unzip,
				ROOM);
	}

	private ZipWriting.Stores stores() {
		return new ZipWriting.Stores() {
			@Override
			public ProjectStore files(String key) {
				return key.equals("key") ? files : null;
			}

			@Override
			public PictureStore store(String key) {
				return key.equals("key") ? store : null;
			}
		};
	}

	private void assertUpdated() throws IOException {
		Map<String, String> is = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(new File(root, "One").toPath())) {
			for (Path path : paths.filter(Files::isRegularFile)
					.collect(Collectors.toList())) {
				is.put(new File(root, "One").toPath().relativize(path)
						.toString(), Files.readString(path));
			}
		}
		assertEquals(new TreeMap<>(Map.of("main.frag", NEWER, "sky.png",
				"\0longer", "new/one.glsl", "n\n", "Case.glsl", "c\n",
				"mine.glsl", "changed\n", "only.glsl", "only\n")), is);
		assertArrayEquals(new double[]{0.9}, ChosenValues.take(store,
				path("One/main.frag"), controls(NEWER), true, Set.of())
				.values().iterator().next(), 0);
		assertEquals(ZipRecord.Age.SAME, read(TWO).record().age(
				read(TWO).record().find(store, files)));
	}

	private void choose(String text, double value) {
		Control control = controls(text).get(0);
		assertNull(ChosenValues.keep(store, path("One/main.frag"),
				List.of(control), Map.of(control.key(),
						new double[]{value})));
	}

	private static List<Control> controls(String text) {
		return Preparation.prepare(path -> path.equals(path("One/main.frag"))
				? new ProjectFiles.Content(text.getBytes(
						StandardCharsets.UTF_8), "r") : null,
				path("One/main.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).plan().controls();
	}

	private static String read(ProjectStore files, String file) {
		return new String(((ProjectFiles.Content) files.read(
				path("One/" + file))).bytes(), StandardCharsets.UTF_8);
	}

	private File file(String name) {
		return new File(root, "One/" + name);
	}

	private void write(String name, String text) throws IOException {
		Files.writeString(file(name).toPath(), text);
	}

	// Every file of the folder and of what is kept beside it.
	private Map<String, String> all() throws IOException {
		Map<String, String> all = new TreeMap<>();
		for (File folder : new File[]{root, store.folder()}) {
			try (Stream<Path> paths = Files.walk(folder.toPath())) {
				for (Path path : paths.filter(Files::isRegularFile)
						.filter(path -> !path.toString().endsWith(".tmp"))
						.collect(Collectors.toList())) {
					all.put(path.toString(), new String(Files.readAllBytes(
							path), StandardCharsets.ISO_8859_1));
				}
			}
		}
		return all;
	}

	private static ProjectPath path(String path) {
		return ProjectPath.of(path);
	}
}
