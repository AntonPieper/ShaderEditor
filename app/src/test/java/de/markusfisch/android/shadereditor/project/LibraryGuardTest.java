package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.ProjectStore.Change;
import de.markusfisch.android.shadereditor.project.ProjectStore.Done;
import de.markusfisch.android.shadereditor.project.ProjectStore.Refusal;
import de.markusfisch.android.shadereditor.project.ProjectStore.Refused;

// A folder that overlaps the library's, opened as a project of its own by
// an earlier build, changes no name at or under the library's folder.
public class LibraryGuardTest {
	private static final Object NOTHING = new Object();

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Steps steps = new Steps();
	private File userFiles;
	private File library;

	@Before
	public void setUp() throws IOException {
		userFiles = new File(temp.newFolder("files"), "user-files");
		library = new File(userFiles, "Shaders");
		put("Shaders/a.frag", "a");
		put("Shaders/Aurora/main.frag", "aurora");
		put("Shaders before redo/old.frag", "old");
		put("notes.txt", "notes");
	}

	// The root lists the library's folder, as its name is taken, and nothing
	// in it: no row and no search of it names a file of the library.
	@Test
	public void theRootListsNothingInTheLibrary() {
		ProjectStore root = guarded(userFiles);

		for (ProjectStore files : List.of(root, root.walk())) {
			assertEquals(Set.of("Shaders", "Shaders before redo", "notes.txt"),
					names(files, null));
			assertEquals(Set.of(), names(files, "Shaders"));
			assertEquals(Set.of(), names(files, "Shaders/Aurora"));
			assertEquals(Set.of("old.frag"),
					names(files, "Shaders before redo"));
		}
		// Its own text there is not stuck: an old project in the library
		// lists its files.
		assertEquals(Set.of("main.frag"),
				names(guarded(new File(library, "Aurora")), null));
	}

	// A rename or a search in the root's files reads no file of the library
	// that none of them includes, and does not count it as unread.
	@Test
	public void theTextsOfTheRootAreItsOwn() throws IOException {
		put("scratch.frag", "void main() {}");

		OpenProject root = open(userFiles);

		OpenProject.FolderTexts read = await(done ->
				root.folderTexts(() -> true, done));

		assertEquals(Set.of(path("scratch.frag"), path("notes.txt"),
				path("Shaders before redo/old.frag")), read.texts().keySet());
		assertEquals(0, read.unread());
	}

	// A name of a file of the library that the root includes is not renamed
	// from the root: the library's shaders that use it are not listed here.
	@Test
	public void aRenameFromTheRootChangesNoFileOfTheLibrary()
			throws IOException {
		String use = "void main() { gl_FragColor = vec4(shade()); }";
		String declared = "float shade() { return 1.0; }";
		put("Shaders/common.glsl", declared + "\n");
		put("Shaders/a.frag", "#include \"common.glsl\"\n" + use + "\n");
		put("main.frag", "#include \"Shaders/common.glsl\"\n" + use + "\n");
		OpenProject root = open(userFiles);

		OpenProject.FolderTexts read = await(done ->
				root.folderTexts(() -> true, done));
		BuiltTrees.Uses uses = await(done -> root.uses(() -> true, BuiltinNames.ALL,
				read, read.texts(), List.of(new BuiltTrees.Place(
						path("Shaders/common.glsl"), 0, 6, 11, declared),
						new BuiltTrees.Place(path("main.frag"), 1, 34, 39,
								use)), 1, done));

		assertFalse(read.texts().containsKey(path("Shaders/a.frag")));
		assertEquals(Set.of(path("Shaders/common.glsl"), path("main.frag")),
				uses.files());
		assertEquals(LibraryGuard.REASON,
				root.refusesRename(List.copyOf(uses.files())));
		// One the root's own files alone use is, and the library's in it.
		assertNull(root.refusesRename(List.of(path("main.frag"))));
		assertNull(open(library).refusesRename(List.of(path("common.glsl"))));
	}

	// A rename there that the process of an earlier build died in: its text
	// follows to the new name, as the guard tells of no file that is gone.
	@Test
	public void textFollowsARenameTheProcessDiedIn() throws IOException {
		put("Shaders/new.frag", "stored");
		ProjectSessions sessions = sessions();
		String id = sessions.open(Projects.directory(userFiles));
		keep(sessions, id, "Shaders/old.frag", "mine");
		Journal journal = sessions.journal(id).own();
		assertTrue(journal.setNote(journal.noted(new Journal.Move(
				path("Shaders/old.frag"), path("Shaders/new.frag")))));
		journal.release();

		OpenProject root = open(userFiles);
		steps.settle();

		assertEquals(Set.of(path("Shaders/new.frag")), root.unsaved());
	}

	// An #include from the root into the library still reads.
	@Test
	public void theRootReadsAFileOfTheLibrary() {
		ProjectStore root = guarded(userFiles);
		assertTrue(root.read(path("Shaders/a.frag"))
				instanceof ProjectFiles.Content);
		assertTrue(root.walk().read(path("Shaders/a.frag"))
				instanceof ProjectFiles.Content);
		assertRefused(root.walk().delete(path("Shaders/a.frag")));
	}

	// What was opened over the root before is the project of the root, with
	// the text it has and what that undoes.
	@Test
	public void theOldProjectOfTheRootIsTheStorageWithItsText()
			throws IOException {
		ProjectSessions sessions = sessions();
		// As the picker told it.
		String old = sessions.open(SafProjects.locateOwn(userFiles, "root"));
		OpenProject project = open(userFiles);
		edit(document(project, "Shaders/a.frag"), "mine");
		edit(document(project, "notes.txt"), "my notes");
		project.close();
		steps.settle();

		// However the path of the folder is written.
		String storage = sessions().open(Projects.directory(
				new File(library, "..")));

		assertEquals(old, storage);
		assertEquals(Set.of(path("Shaders/a.frag"), path("notes.txt")),
				sessions().unsaved(storage));
		// And it saves, also the one in the library, at the revision read.
		OpenProject again = open(userFiles);
		Map<ProjectPath, OpenProject.Outcome> saved = await(done ->
				again.save(true, done));
		assertTrue(saved.get(path("Shaders/a.frag"))
				instanceof OpenProject.Saved);
		assertEquals("mine", text("Shaders/a.frag"));
		assertEquals("my notes", text("notes.txt"));
	}

	@Test
	public void onlyAFolderThatOverlapsTheLibraryIsGuarded() {
		ProjectStore files = new DirectoryProjectFiles(library);
		assertSame(files, LibraryGuard.of(files, library, library));
		File aside = new File(userFiles, "Shaders before redo");
		assertSame(files, LibraryGuard.of(files, aside, library));
		assertNotSame(files, LibraryGuard.of(files, userFiles, library));
		assertNotSame(files, LibraryGuard.of(files,
				new File(library, "Aurora"), library));
	}

	// Rule 3, for the root of the app's own files.
	@Test
	public void theRootChangesNoNameAtOrUnderTheLibrary() throws IOException {
		ProjectStore root = guarded(userFiles);

		assertRefused(root.createFolder(path("Shaders/new")));
		assertRefused(root.write(path("Shaders/new.frag"), bytes("n"), null));
		assertRefused(root.write(path("Shaders/x/new.frag"),
				out -> out.write(bytes("n")), null));
		assertRefused(root.rename(path("Shaders"), path("Old")));
		assertRefused(root.rename(path("Shaders/a.frag"),
				path("Shaders/b.frag")));
		assertRefused(root.rename(path("Shaders/a.frag"), path("a.frag")));
		assertRefused(root.rename(path("notes.txt"), path("Shaders/notes.txt")));
		assertRefused(root.delete(path("Shaders/Aurora")));
		assertRefused(root.delete(path("Shaders")));
		assertEquals("a", text("Shaders/a.frag"));
		assertEquals("aurora", text("Shaders/Aurora/main.frag"));
		assertEquals("notes", text("notes.txt"));
		assertFalse(new File(library, "new").exists());
		assertFalse(new File(library, "x").exists());

		// Beside it, everything as before.
		assertDone(root.createFolder(path("lib")));
		assertDone(root.rename(path("Shaders before redo"), path("Old")));
		assertDone(root.rename(path("notes.txt"), path("Old/notes.txt")));
		assertDone(root.delete(path("Old")));
	}

	// Rule 3: a file that is there saves, and only at the revision read.
	@Test
	public void aFileOfTheLibrarySavesOnlyAtTheRevisionRead()
			throws IOException {
		ProjectStore root = guarded(userFiles);
		String read = revision(root, "Shaders/a.frag");

		assertDone(root.write(path("Shaders/a.frag"), bytes("mine"), read));
		assertEquals("mine", text("Shaders/a.frag"));
		Change stale = root.write(path("Shaders/a.frag"), bytes("again"), read);
		assertEquals(Refusal.CONFLICT, ((Refused) stale).refusal());
		assertEquals("mine", text("Shaders/a.frag"));
	}

	@Test
	public void theRootOffersNoChangeOfANameInTheLibrary() {
		ProjectStore root = guarded(userFiles);

		ProjectStore.Offers folder = root.offers(path("Shaders"));
		assertFalse(folder.create() || folder.rename() || folder.move() ||
				folder.delete());
		ProjectStore.Offers file = root.offers(path("Shaders/a.frag"));
		assertTrue(file.write());
		assertFalse(file.rename() || file.move() || file.delete());
		assertTrue(root.offers(null).create());
		assertTrue(root.offers(path("notes.txt")).rename());
		assertTrue(root.offers(path("Shaders before redo")).delete());
	}

	// Rules 3 and 5: an old project over a folder in the library changes no
	// name at all, and still saves, so its unsaved text is not stuck.
	@Test
	public void aProjectInTheLibraryOnlySaves() throws IOException {
		ProjectStore aurora = guarded(new File(library, "Aurora"));

		assertRefused(aurora.createFolder(path("lib")));
		assertRefused(aurora.write(path("new.frag"), bytes("n"), null));
		assertRefused(aurora.rename(path("main.frag"), path("b.frag")));
		assertRefused(aurora.delete(path("main.frag")));
		assertFalse(aurora.offers(null).create());
		assertTrue(aurora.offers(null).any());
		assertDone(aurora.write(path("main.frag"), bytes("mine"),
				revision(aurora, "main.frag")));
		assertEquals("mine", text("Shaders/Aurora/main.frag"));
	}

	// Rule 3 through a project as the drawer and the editor use it.
	@Test
	public void theRootProjectRefusesAsAValueAndSavesWithItsCheck()
			throws IOException {
		OpenProject project = open(userFiles);
		Document document = document(project, "Shaders/a.frag");
		edit(document, "mine");

		Map<ProjectPath, OpenProject.Outcome> saved = await(done ->
				project.save(true, done));
		assertTrue(saved.get(path("Shaders/a.frag"))
				instanceof OpenProject.Saved);
		assertEquals("mine", text("Shaders/a.frag"));

		// The library changed it since: no silent overwrite.
		put("Shaders/a.frag", "library");
		edit(document, "mine again");
		Map<ProjectPath, OpenProject.Outcome> stale = await(done ->
				project.save(true, done));
		assertTrue(stale.get(path("Shaders/a.frag"))
				instanceof OpenProject.Conflict);
		assertEquals("library", text("Shaders/a.frag"));

		OpenProject.Moved renamed = await(done -> project.rename(
				path("Shaders"), path("Old"), done));
		assertEquals(Refusal.UNSUPPORTED,
				((OpenProject.Refused) renamed).refusal());
		OpenProject.Moved deleted = await(done -> project.delete(
				path("Shaders/Aurora"), Map.of(), done));
		assertEquals(Refusal.UNSUPPORTED,
				((OpenProject.Refused) deleted).refusal());
		assertTrue(library.isDirectory());
		assertEquals("aurora", text("Shaders/Aurora/main.frag"));
	}

	@Test
	public void aProjectInTheLibraryIsNotReadOnly() throws IOException {
		OpenProject project = open(new File(library, "Aurora"));
		assertEquals(OpenProject.Access.AVAILABLE,
				project.storage().access());
		edit(document(project, "main.frag"), "mine");

		Map<ProjectPath, OpenProject.Outcome> saved = await(done ->
				project.save(true, done));

		assertTrue(saved.get(path("main.frag")) instanceof OpenProject.Saved);
		assertEquals("mine", text("Shaders/Aurora/main.frag"));
	}

	private ProjectStore guarded(File root) {
		return LibraryGuard.of(new DirectoryProjectFiles(root), root, library);
	}

	private OpenProject open(File root) throws IOException {
		ProjectSessions sessions = sessions();
		String id = sessions.open(new Locator(Kind.DIRECTORY,
				root.getCanonicalPath()));
		return OpenProject.open(id, guarded(root), null, null, sessions,
				steps.worker, steps.main, steps.timers, OpenProject.MAX_BUDGET);
	}

	private ProjectSessions sessions() {
		return new ProjectSessions(new File(temp.getRoot(), "sessions"));
	}

	private static void keep(ProjectSessions sessions, String id, String path,
			String text) {
		Journal journal = sessions.journal(id).own();
		assertTrue(journal.snapshot(new Journal.Header(path(path), "r0",
				false, null), 0, Text.of(text)));
		journal.release();
	}

	private static Set<String> names(ProjectStore files, String folder) {
		return ((ProjectStore.Entries) files.list(folder != null
				? path(folder)
				: null)).entries().stream().map(ProjectStore.Entry::name)
				.collect(Collectors.toSet());
	}

	private Document document(OpenProject project, String path) {
		String problem = await(done -> project.load(path(path),
				ProjectStore.UNKNOWN, done));
		assertNull(problem);
		return project.document(path(path));
	}

	private static void edit(Document document, String text) {
		document.replace(0, document.text().length(), Text.of(text));
	}

	@SuppressWarnings("unchecked")
	private <T> T await(Consumer<Callback<T>> call) {
		Object[] result = {NOTHING};
		call.accept(value -> result[0] = value);
		steps.settle();
		assertNotSame(NOTHING, result[0]);
		return (T) result[0];
	}

	private static String revision(ProjectStore files, String path) {
		return ((ProjectFiles.Content) files.read(path(path))).revision();
	}

	private static void assertRefused(Change change) {
		assertEquals(LibraryGuard.REASON, ((Refused) change).reason());
	}

	private static void assertDone(Change change) {
		assertTrue(String.valueOf(change), change instanceof Done);
	}

	private void put(String name, String text) throws IOException {
		File file = new File(userFiles, name);
		File parent = file.getParentFile();
		assertTrue(parent.isDirectory() || parent.mkdirs());
		Files.write(file.toPath(), bytes(text));
	}

	private String text(String name) throws IOException {
		return new String(Files.readAllBytes(new File(userFiles,
				name).toPath()), StandardCharsets.UTF_8);
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
