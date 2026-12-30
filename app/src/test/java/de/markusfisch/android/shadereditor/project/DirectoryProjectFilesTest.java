package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.project.ProjectFiles.Content;
import de.markusfisch.android.shadereditor.project.ProjectFiles.Failed;
import de.markusfisch.android.shadereditor.project.ProjectStore.Change;
import de.markusfisch.android.shadereditor.project.ProjectStore.Done;
import de.markusfisch.android.shadereditor.project.ProjectStore.Entries;
import de.markusfisch.android.shadereditor.project.ProjectStore.Entry;
import de.markusfisch.android.shadereditor.project.ProjectStore.Offers;
import de.markusfisch.android.shadereditor.project.ProjectStore.Refusal;
import de.markusfisch.android.shadereditor.project.ProjectStore.Refused;
import de.markusfisch.android.shadereditor.project.ProjectStore.Unlisted;

public class DirectoryProjectFilesTest {
	// "é" composed and decomposed.
	private static final String COMPOSED = "café.glsl";
	private static final String DECOMPOSED = "café.glsl";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private File root;
	private File outside;
	private DirectoryProjectFiles files;

	@Before
	public void setUp() throws IOException {
		root = temp.newFolder("root");
		outside = temp.newFolder("outside");
		files = new DirectoryProjectFiles(root);
	}

	@Test
	public void aWriteRemovesTheTemporaryFilesOfWritesCutShort()
			throws IOException {
		// Left by a kill mid-write and by a crash before the rename: new
		// files, as age tells nothing. Android 6 numbers them with an int.
		File half = put(".shadereditor-123.tmp", "half a save");
		File whole = put(".shadereditor--456.tmp", "a whole save");
		// Names that are not ours.
		File other = put(".shadereditor-import", "not a write's");
		File mine = put(".shadereditor-notes.tmp", "the user's");
		assertTrue(files.write(path("main.frag"), bytes("void main() {}"),
				null) instanceof Done);
		assertFalse(half.exists());
		assertFalse(whole.exists());
		assertTrue(other.exists());
		assertTrue(mine.exists());
	}

	@Test
	public void aWriteKeepsTheTemporaryFileOfAWriteGoingOn()
			throws IOException {
		String[] going = new String[1];
		// The other write starts, and its cleanup runs, while this one
		// writes.
		Change change = files.write(path("a.frag"), out -> {
			out.write(bytes("a"));
			out.flush();
			going[0] = temporaryNames().iterator().next();
			assertTrue(files.write(path("b.frag"), bytes("b"),
					null) instanceof Done);
			assertEquals(Set.of(going[0]), temporaryNames());
		}, null);
		assertTrue(change instanceof Done);
		assertEquals("a", read("a.frag"));
		assertEquals("b", read("b.frag"));
		assertEquals(Set.of(), temporaryNames());
		// A name is no write's once its write is over.
		File left = put(going[0], "as from a kill");
		assertTrue(files.write(path("b.frag"), bytes("c"),
				revision("b.frag")) instanceof Done);
		assertFalse(left.exists());
	}

	@Test
	public void writesOfOneFileInARowLeaveNoTemporaryFile()
			throws IOException {
		assertTrue(files.write(path("main.frag"), bytes("1"),
				null) instanceof Done);
		assertTrue(files.write(path("main.frag"), bytes("2"),
				revision("main.frag")) instanceof Done);
		assertEquals("2", read("main.frag"));
		assertEquals(Set.of(), temporaryNames());
	}

	@Test
	public void aWriteRefusedAfterItsTemporaryFileLeavesNone()
			throws IOException {
		put("main.frag", "1");
		String base = revision("main.frag");
		// Changed between writing the temporary file and the rename.
		Change change = files.write(path("main.frag"), out -> {
			out.write(bytes("2"));
			put("main.frag", "theirs");
		}, base);
		assertRefused(Refusal.CONFLICT, change);
		assertEquals("theirs", read("main.frag"));
		assertEquals(Set.of(), temporaryNames());
	}

	@Test
	public void readsContentAbsentAndFailed() throws IOException {
		put("main.frag", "void main() {}");
		assertTrue(new File(root, "folder").mkdir());
		Content content = (Content) files.read(path("main.frag"));
		assertEquals("void main() {}", text(content.bytes()));
		assertTrue(content.revision().startsWith("sha256:"));
		assertNull(files.read(path("missing.glsl")));
		assertNull(files.read(path("missing/main.frag")));
		assertNull(files.read(path("main.frag/main.frag")));
		assertFailed("it is a folder", files.read(path("folder")));
	}

	@Test
	public void unreadableFileFails() throws IOException {
		File file = put("main.frag", "void main() {}");
		assertTrue(file.setReadable(false));
		try {
			assertTrue(files.read(path("main.frag")) instanceof Failed);
		} finally {
			assertTrue(file.setReadable(true));
		}
	}

	@Test
	public void missingRootFails() {
		files = new DirectoryProjectFiles(new File(root, "gone"));
		assertFailed("the project folder is missing",
				files.read(path("main.frag")));
		assertEquals(new Unlisted(Said.of(Said.Kind.NO_PROJECT_FOLDER)),
				files.list(null));
		assertRefused(Refusal.FAILED, files.write(path("main.frag"),
				bytes("x"), null));
	}

	@Test
	public void boundedReadStopsAtTheLimit() throws IOException {
		put("main.frag", "x".repeat(100_000));

		assertEquals(new Failed(ProjectFiles.TOO_LARGE),
				files.read(path("main.frag"), 1000));
		assertEquals(100_000, ((Content) files.read(path("main.frag"),
				100_000)).bytes().length);
	}

	@Test
	public void revisionChangesWithTheBytes() throws IOException {
		put("a.glsl", "same");
		put("b.glsl", "same");
		put("c.glsl", "other");
		String a = revision("a.glsl");
		assertEquals(a, revision("b.glsl"));
		assertNotEquals(a, revision("c.glsl"));
		put("a.glsl", "changed");
		assertNotEquals(a, revision("a.glsl"));
	}

	@Test
	public void listsEntriesWithVersionControlFolders() throws IOException {
		put("main.frag", "");
		put("assets/noise.png", "");
		put(".git/config", "");
		assertEquals(Set.of("main.frag", "assets/", ".git/"), names(null));
		assertEquals(Set.of("noise.png"), names("assets"));
		assertNull(files.list(path("missing")));
		assertEquals(new Unlisted(Said.of(Said.Kind.NOT_A_FOLDER)),
				files.list(path("main.frag")));
		assertFalse(ProjectPath.parse(".git/config").isSuccess());
	}

	@Test
	public void listsSizeAndTimeOfLastChange() throws IOException {
		assertTrue(put("main.frag", "void main() {}").setLastModified(
				1_700_000_000_000L));
		put("lib/common.glsl", "");

		Entries entries = (Entries) files.list(null);

		assertEquals(Set.of(new Entry("main.frag", false, 14,
						1_700_000_000_000L),
				new Entry("lib", true, ProjectStore.UNKNOWN,
						new File(root, "lib").lastModified())),
				Set.copyOf(entries.entries()));
	}

	@Test
	public void offersWhatTheFileSystemAllows() throws IOException {
		put("main.frag", "");
		File locked = put("locked/a.glsl", "").getParentFile();
		assertTrue(locked.setWritable(false));
		try {
			assertEquals(new Offers(true, false, true, true, true),
					files.offers(path("main.frag")));
			assertEquals(new Offers(false, true, false, false, false),
					files.offers(null));
			assertEquals(new Offers(true, false, false, false, false),
					files.offers(path("locked/a.glsl")));
			assertEquals(new Offers(false, false, true, true, true),
					files.offers(path("locked")));
			assertEquals(Offers.NONE, files.offers(path("missing.glsl")));
		} finally {
			assertTrue(locked.setWritable(true));
		}
	}

	@Test
	public void writesFilesAndMissingFolders() throws IOException {
		Change change = files.write(path("passes/blur.glsl"), bytes("x"),
				null);
		assertEquals(new Done(revision("passes/blur.glsl")), change);
		assertEquals("x", text(Files.readAllBytes(
				new File(root, "passes/blur.glsl").toPath())));

		change = files.write(path("passes/blur.glsl"), bytes("y"),
				((Done) change).revision());
		assertEquals(new Done(revision("passes/blur.glsl")), change);
		assertEquals("y", read("passes/blur.glsl"));
		assertEquals(Set.of("blur.glsl"), onDisk("passes"));
	}

	@Test
	public void streamsWhatASourceWrites() throws IOException {
		put("main.frag", "old");
		Change change = files.write(path("main.frag"), out -> {
			for (int i = 0; i < 3; ++i) {
				out.write(bytes("line " + i + "\n"));
			}
		}, revision("main.frag"));
		assertEquals(new Done(revision("main.frag")), change);
		assertEquals("line 0\nline 1\nline 2\n", read("main.frag"));

		assertRefused(Refusal.FAILED, files.write(path("main.frag"), out -> {
			out.write(bytes("half"));
			throw new IOException("the text is gone");
		}, revision("main.frag")));
		assertEquals("line 0\nline 1\nline 2\n", read("main.frag"));
		assertEquals(Set.of("main.frag"), onDisk(""));
	}

	@Test
	public void staleRevisionIsAConflictThatChangesNothing()
			throws IOException {
		put("main.frag", "old");
		String seen = revision("main.frag");
		put("main.frag", "external");
		assertRefused(Refusal.CONFLICT, files.write(path("main.frag"),
				bytes("mine"), seen));
		assertRefused(Refusal.CONFLICT, files.write(path("main.frag"),
				bytes("mine"), null));
		assertEquals("external", read("main.frag"));

		assertTrue(new File(root, "main.frag").delete());
		assertRefused(Refusal.CONFLICT, files.write(path("main.frag"),
				bytes("mine"), seen));
		assertRefused(Refusal.CONFLICT, files.write(path("new/a.glsl"),
				bytes("mine"), seen));
		assertEquals(Set.of(), onDisk(""));
	}

	@Test
	public void changeMadeWhileWritingIsAConflictThatChangesNothing()
			throws IOException {
		put("main.frag", "old");
		String seen = revision("main.frag");

		assertRefused(Refusal.CONFLICT, files.write(path("main.frag"),
				out -> {
					put("main.frag", "external");
					out.write(bytes("mine"));
				}, seen));

		assertEquals("external", read("main.frag"));
		assertEquals(Set.of("main.frag"), onDisk(""));
		assertRefused(Refusal.CONFLICT, files.write(path("new.glsl"),
				out -> {
					put("new.glsl", "external");
					out.write(bytes("mine"));
				}, null));
		assertEquals("external", read("new.glsl"));
	}

	@Test
	public void refusesWritesOverAndBelowNonFolders() throws IOException {
		put("folder/a.glsl", "");
		put("file.glsl", "keep");
		assertRefused(Refusal.FAILED, files.write(path("folder"),
				bytes("x"), null));
		assertRefused(Refusal.FAILED, files.write(path("file.glsl/a.glsl"),
				bytes("x"), null));
		assertRefused(Refusal.FAILED, files.createFolder(
				path("file.glsl/sub")));
		assertEquals("keep", read("file.glsl"));
		assertEquals(Set.of("folder", "file.glsl"), onDisk(""));
	}

	@Test
	public void createsFolders() {
		assertEquals(new Done(null), files.createFolder(path("a/b")));
		assertTrue(new File(root, "a/b").isDirectory());
		assertRefused(Refusal.EXISTS, files.createFolder(path("a/b")));
		assertRefused(Refusal.EXISTS, files.createFolder(path("a")));
	}

	@Test
	public void renamesFilesAndFolders() throws IOException {
		put("a.glsl", "a");
		put("b.glsl", "b");
		put("lib/x.glsl", "x");
		assertEquals(new Done(null), files.rename(path("a.glsl"),
				path("moved/c.glsl")));
		assertEquals("a", read("moved/c.glsl"));
		assertNull(files.read(path("a.glsl")));

		assertEquals(new Done(null), files.rename(path("lib"),
				path("include")));
		assertEquals("x", read("include/x.glsl"));

		assertRefused(Refusal.EXISTS, files.rename(path("b.glsl"),
				path("moved/c.glsl")));
		assertRefused(Refusal.ABSENT, files.rename(path("a.glsl"),
				path("d.glsl")));
		assertRefused(Refusal.FAILED, files.rename(path("include"),
				path("include/inner")));
		assertEquals("b", read("b.glsl"));
		assertEquals("a", read("moved/c.glsl"));
		assertEquals(Set.of("x.glsl"), onDisk("include"));
	}

	@Test
	public void renamesToADifferentCase() throws IOException {
		put("main.frag", "m");
		assertEquals(new Done(null), files.rename(path("main.frag"),
				path("Main.frag")));
		assertEquals(Set.of("Main.frag"), onDisk(""));
		assertEquals("m", read("Main.frag"));
	}

	@Test
	public void deletesFilesAndFolders() throws IOException {
		put("a.glsl", "");
		put("lib/sub/x.glsl", "");
		File kept = put(outside, "kept.glsl", "kept");
		Files.createSymbolicLink(new File(root, "lib/sub/link").toPath(),
				outside.toPath());
		assertEquals(new Done(null), files.delete(path("a.glsl")));
		assertEquals(new Done(null), files.delete(path("lib")));
		assertEquals(Set.of(), onDisk(""));
		assertEquals("kept", text(Files.readAllBytes(kept.toPath())));
		assertRefused(Refusal.ABSENT, files.delete(path("a.glsl")));
	}

	@Test
	public void aRefusedRenameLeavesNoFolderMadeForIt() throws IOException {
		put("locked/a.glsl", "a");
		assertTrue(new File(root, "there").mkdir());
		File locked = new File(root, "locked");
		assertTrue(locked.setWritable(false));
		try {
			assertRefused(Refusal.FAILED, files.rename(path("locked/a.glsl"),
					path("there/new/deep/a.glsl")));
		} finally {
			assertTrue(locked.setWritable(true));
		}
		assertEquals("a", read("locked/a.glsl"));
		assertEquals(Set.of("locked", "there"), onDisk(""));
		assertEquals(Set.of(), onDisk("there"));
	}

	@Test
	public void aFolderDeletedHalfWaySaysSo() throws IOException {
		put("lib/deep/a.glsl", "a");
		File lib = new File(root, "lib");
		assertTrue(lib.setWritable(false));
		try {
			assertEquals(new Refused(Refusal.PARTIAL,
							Said.of(Said.Kind.PART_IS_GONE,
									Said.of(Said.Kind.NAME_READ_ONLY_FOLDER,
									"lib"))),
					files.delete(path("lib")));
			assertEquals(new Refused(Refusal.FAILED,
							Said.of(Said.Kind.NAME_READ_ONLY_FOLDER,
									"lib")),
					files.delete(path("lib")));
		} finally {
			assertTrue(lib.setWritable(true));
		}
		assertEquals(Set.of("deep"), onDisk("lib"));
	}

	@Test
	public void namesDifferingInCaseAreDifferentPaths() throws IOException {
		put("Main.frag", "upper");
		assertNull(files.read(path("main.frag")));
		assertEquals(Set.of("Main.frag"), names(null));
		Change change = files.write(path("main.frag"), bytes("lower"), null);
		if (foldsCase()) {
			assertRefused(Refusal.EXISTS, change);
			assertEquals(Set.of("Main.frag"), onDisk(""));
			assertRefused(Refusal.EXISTS, files.createFolder(path("MAIN.frag")));
		} else {
			assertTrue(change instanceof Done);
			assertEquals("lower", read("main.frag"));
			assertEquals(Set.of("Main.frag", "main.frag"), onDisk(""));
		}
		assertEquals("upper", read("Main.frag"));
	}

	@Test
	public void decomposedNamesMatchComposedPaths() throws IOException {
		put(DECOMPOSED, "text");
		Set<String> stored = onDisk("");
		assertEquals(1, stored.size());
		assertEquals("text", read(COMPOSED));
		assertEquals(Set.of(COMPOSED), names(null));
		assertTrue(files.write(path(COMPOSED), bytes("new"),
				revision(COMPOSED)) instanceof Done);
		assertEquals(stored, onDisk(""));
		assertEquals("new", read(COMPOSED));
	}

	@Test
	public void namesThatNormalizeAlikeFailToRead() throws IOException {
		put(DECOMPOSED, "decomposed");
		put(COMPOSED, "composed");
		if (onDisk("").size() == 2) {
			// The file system keeps both spellings apart.
			assertFailed("two entries are named " + COMPOSED,
					files.read(path(COMPOSED)));
			assertRefused(Refusal.FAILED, files.write(path(COMPOSED),
					bytes("x"), null));
			assertRefused(Refusal.FAILED, files.delete(path(COMPOSED)));
			assertEquals(2, ((Entries) files.list(null)).entries().size());
		} else {
			// The file system takes both for one name.
			assertEquals("composed", read(COMPOSED));
		}
	}

	@Test
	public void refusesLinksInsideTheRoot() throws IOException {
		put("main.frag", "main");
		put("lib/a.glsl", "a");
		link("alias.glsl", new File(root, "main.frag"));
		link("folder", new File(root, "lib"));
		assertFailed("alias.glsl is a link", files.read(path("alias.glsl")));
		assertFailed("folder is a link", files.read(path("folder/a.glsl")));
		assertEquals(Set.of("main.frag", "lib/"), names(null));
		assertRefused(Refusal.FAILED, files.write(path("alias.glsl"),
				bytes("x"), revision("main.frag")));
		assertRefused(Refusal.FAILED, files.write(path("folder/new.glsl"),
				bytes("x"), null));
		assertEquals("main", read("main.frag"));
		assertEquals(Set.of("a.glsl"), onDisk("lib"));
	}

	@Test
	public void refusesLinksLeavingTheRoot() throws IOException {
		put("main.frag", "main");
		put(outside, "secret.glsl", "secret");
		link("secret.glsl", new File(outside, "secret.glsl"));
		link("out", outside);
		link("dangling.glsl", new File(outside, "missing.glsl"));
		assertFailed("secret.glsl is a link", files.read(path("secret.glsl")));
		assertFailed("out is a link", files.read(path("out/secret.glsl")));
		assertTrue(files.list(path("out")) instanceof ProjectStore.Unlisted);
		assertFailed("dangling.glsl is a link",
				files.read(path("dangling.glsl")));
		assertRefused(Refusal.FAILED, files.write(path("out/new.glsl"),
				bytes("x"), null));
		assertRefused(Refusal.FAILED, files.write(path("dangling.glsl"),
				bytes("x"), null));
		assertRefused(Refusal.FAILED, files.createFolder(path("out/new")));
		assertRefused(Refusal.FAILED, files.rename(path("out/secret.glsl"),
				path("stolen.glsl")));
		assertRefused(Refusal.FAILED, files.rename(path("main.frag"),
				path("out/main.frag")));
		assertRefused(Refusal.FAILED, files.delete(path("out")));
		assertEquals(Set.of("secret.glsl"), onDisk(outside));
		assertEquals("secret", text(Files.readAllBytes(
				new File(outside, "secret.glsl").toPath())));
	}

	@Test
	public void rootReachedThroughALinkWorks() throws IOException {
		put("main.frag", "main");
		File alias = new File(temp.getRoot(), "alias");
		Files.createSymbolicLink(alias.toPath(), root.toPath());
		files = new DirectoryProjectFiles(alias);
		assertEquals("main", read("main.frag"));
		assertTrue(files.write(path("a.glsl"), bytes("a"), null)
				instanceof Done);
		assertEquals(Set.of("main.frag", "a.glsl"), onDisk(""));
	}

	@Test
	public void nothingAboveTheRootIsReachable() throws IOException {
		put(temp.getRoot(), "above.glsl", "above");
		assertFalse(ProjectPath.parse("../above.glsl").isSuccess());
		assertFalse(ProjectPath.parse("a/../../above.glsl").isSuccess());
		assertNull(files.read(path("above.glsl")));
		assertNull(files.read(path("a/../above.glsl")));
		assertTrue(files.write(path("a/../above.glsl"), bytes("x"), null)
				instanceof Done);
		assertEquals("above", text(Files.readAllBytes(
				new File(temp.getRoot(), "above.glsl").toPath())));
		assertEquals(Set.of("above.glsl"), onDisk(""));
	}

	@Test
	public void aWalkFindsWhatTheStoreFinds() throws IOException {
		put("main.frag", "main");
		put(DECOMPOSED, "text");
		put("lib/a.glsl", "a");
		link("alias.glsl", new File(root, "main.frag"));
		link("folder", new File(root, "lib"));
		ProjectStore walk = files.walk();
		// A read after the first in a folder looks in what the first listed.
		assertEquals("main", read(walk, "main.frag"));
		assertEquals("text", read(walk, COMPOSED));
		assertFailed("alias.glsl is a link", walk.read(path("alias.glsl")));
		assertEquals("a", read(walk, "lib/a.glsl"));
		assertFailed("folder is a link", walk.read(path("folder/a.glsl")));
		assertNull(walk.read(path("missing.glsl")));
	}

	@Test
	public void aWalkRefusesNamesThatNormalizeAlike() throws IOException {
		put("main.frag", "main");
		put(DECOMPOSED, "decomposed");
		put(COMPOSED, "composed");
		ProjectStore walk = files.walk();
		assertEquals("main", read(walk, "main.frag"));
		if (onDisk("").size() == 3) {
			// The file system keeps both spellings apart.
			assertFailed("two entries are named " + COMPOSED,
					walk.read(path(COMPOSED)));
		} else {
			assertEquals("composed", read(walk, COMPOSED));
		}
	}

	@Test
	public void theNextWalkSeesAFileAddedAndAWalkChangesNothing()
			throws IOException {
		put("main.frag", "main");
		ProjectStore walk = files.walk();
		assertNull(walk.read(path("a.glsl")));
		put("a.glsl", "a");
		assertEquals("a", read(files.walk(), "a.glsl"));
		assertRefused(Refusal.UNSUPPORTED, walk.write(path("b.glsl"),
				bytes("b"), null));
		assertRefused(Refusal.UNSUPPORTED, walk.createFolder(path("lib")));
		assertRefused(Refusal.UNSUPPORTED, walk.rename(path("a.glsl"),
				path("b.glsl")));
		assertRefused(Refusal.UNSUPPORTED, walk.delete(path("a.glsl")));
		assertEquals(Set.of("main.frag", "a.glsl"), onDisk(""));
	}

	// Sharing 2000 shaders took 7 s when each build listed the folder anew.
	@Test
	public void aWalkOfAWalkListsNothingAgain() throws IOException {
		put("a.glsl", "a");
		put("b.glsl", "b");
		int[] listings = {0};
		File counted = new File(root.getCanonicalPath()) {
			@Override
			public File getCanonicalFile() {
				return this;
			}

			@Override
			public String[] list() {
				++listings[0];
				return super.list();
			}
		};
		ProjectStore walk = new DirectoryProjectFiles(counted).walk();
		assertEquals("a", read(walk, "a.glsl"));
		assertEquals("b", read(walk.walk(), "b.glsl"));
		ProjectFiles over = new FilesOver(Set.of(path("own.glsl"),
				path("a.glsl")), Set.of(path("a.glsl")),
				path -> new Content(bytes("own"), "own"), walk).walk();
		assertEquals("own", text(((Content) over.read(path("own.glsl")))
				.bytes()));
		assertNull(over.read(path("a.glsl")));
		assertEquals("b", text(((Content) over.read(path("b.glsl")))
				.bytes()));
		assertEquals(1, listings[0]);
		ProjectFiles anew = new FilesOver(Set.of(), Set.of(), path -> null,
				new DirectoryProjectFiles(counted)).walk();
		anew.read(path("a.glsl"));
		anew.read(path("b.glsl"));
		assertEquals(2, listings[0]);
	}

	@Test
	public void whatIsDeletedDuringAWalkIsNotFound() throws IOException {
		put("main.frag", "main");
		File gone = put("gone.glsl", "gone");
		link("dangling.glsl", new File(outside, "missing.glsl"));
		ProjectStore walk = files.walk();
		assertEquals("main", read(walk, "main.frag"));
		assertTrue(gone.delete());
		assertNull(walk.read(path("gone.glsl")));
		assertFailed("dangling.glsl is a link",
				walk.read(path("dangling.glsl")));
	}

	@Test
	public void aFolderDeletedDuringAWalkIsNotFound() throws IOException {
		File a = put("sub/a.glsl", "a");
		File b = put("sub/b.glsl", "b");
		ProjectStore walk = files.walk();
		assertEquals("a", read(walk, "sub/a.glsl"));
		assertTrue(a.delete());
		assertTrue(b.delete());
		assertTrue(a.getParentFile().delete());
		assertNull(walk.read(path("sub/b.glsl")));
	}

	@Test
	public void aFolderRefusingItsListingDuringAWalkSaysSo()
			throws IOException {
		put("sub/a.glsl", "a");
		File b = put("sub/b.glsl", "b");
		ProjectStore walk = files.walk();
		assertEquals("a", read(walk, "sub/a.glsl"));
		assertTrue(b.delete());
		File sub = b.getParentFile();
		assertTrue(sub.setReadable(false));
		try {
			assertFailed("cannot list sub", walk.read(path("sub/b.glsl")));
		} finally {
			assertTrue(sub.setReadable(true));
		}
	}

	private boolean foldsCase() throws IOException {
		File probe = temp.newFolder("probe");
		assertTrue(new File(probe, "case").createNewFile());
		return new File(probe, "CASE").exists();
	}

	private String read(String path) {
		return text(((Content) files.read(path(path))).bytes());
	}

	private static String read(ProjectStore store, String path) {
		return text(((Content) store.read(path(path))).bytes());
	}

	private String revision(String path) {
		return ((Content) files.read(path(path))).revision();
	}

	private Set<String> names(String folder) {
		Set<String> names = new TreeSet<>();
		for (Entry entry : ((Entries) files.list(folder != null
				? path(folder)
				: null)).entries()) {
			names.add(entry.name() + (entry.folder() ? "/" : ""));
		}
		return names;
	}

	private Set<String> onDisk(String folder) {
		return onDisk(new File(root, folder));
	}

	private static Set<String> onDisk(File folder) {
		return new TreeSet<>(Arrays.asList(folder.list()));
	}

	private Set<String> temporaryNames() {
		Set<String> names = new TreeSet<>();
		for (String name : root.list()) {
			if (name.endsWith(".tmp")) {
				names.add(name);
			}
		}
		return names;
	}

	private File put(String path, String text) throws IOException {
		return put(root, path, text);
	}

	private static File put(File dir, String path, String text)
			throws IOException {
		File file = new File(dir, path);
		File parent = file.getParentFile();
		assertTrue(parent.isDirectory() || parent.mkdirs());
		Files.write(file.toPath(), bytes(text));
		return file;
	}

	private void link(String name, File target) throws IOException {
		Files.createSymbolicLink(new File(root, name).toPath(),
				target.toPath());
	}

	private static void assertFailed(String reason, Object result) {
		assertEquals(reason, ((Failed) result).reason());
	}

	private static void assertRefused(Refusal refusal, Change change) {
		assertTrue(String.valueOf(change), change instanceof Refused);
		assertEquals(String.valueOf(change), refusal,
				((Refused) change).refusal());
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static String text(byte[] bytes) {
		return new String(bytes, StandardCharsets.UTF_8);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
