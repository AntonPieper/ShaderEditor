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
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

// A folder of the app's own files that overlaps the library's: picked
// anywhere it opens in the library, and opened as a project before it
// changes no name at or under the library's folder.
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
		library = new File(userFiles, Library.FOLDER);
		put("Shaders/a.frag", "a");
		put("Shaders/Aurora/main.frag", "aurora");
		put("Shaders before redo/old.frag", "old");
		put("notes.txt", "notes");
	}

	// Rule 1: what the picker gives for a folder of the app's own files.
	@Test
	public void aFolderOfTheLibraryOpensInTheLibrary() {
		assertEquals("Aurora", Projects.partOf(
				SafProjects.locateOwn(userFiles, "root/Shaders/Aurora"),
				library));
		assertEquals("", Projects.partOf(
				SafProjects.locateOwn(userFiles, "root/Shaders"), library));
		// The root, and a folder whose name only starts like the library's,
		// are not in it.
		assertNull(Projects.partOf(
				SafProjects.locateOwn(userFiles, "root"), library));
		assertNull(Projects.partOf(SafProjects.locateOwn(userFiles,
				"root/Shaders before redo"), library));
		assertNull(Projects.partOf(new Locator(Kind.TREE,
				"content://com.android.externalstorage.documents/tree/" +
						"primary%3AShaders"), library));
	}

	// One file, one project: the rest of the app's own storage, and a file of
	// it, has one place too; what is elsewhere has none here.
	@Test
	public void whatIsInTheStorageHasOnePlaceThere() {
		assertEquals("", Projects.partOf(
				SafProjects.locateOwn(userFiles, "root"), userFiles));
		assertEquals("Shaders before redo", Projects.partOf(
				SafProjects.locateOwn(userFiles, "root/Shaders before redo"),
				userFiles));
		assertEquals("notes.txt", Projects.partOf(
				SafProjects.locateOwn(userFiles, "root/notes.txt"),
				userFiles));
		assertEquals("Aurora/main.frag", Projects.partOf(
				SafProjects.locateOwn(userFiles,
						"root/Shaders/Aurora/main.frag"), library));
		assertNull(Projects.partOf(new Locator(Kind.DOCUMENT,
				"content://com.android.externalstorage.documents/document/" +
						"primary%3Anotes.txt"), userFiles));
		assertNull(Projects.partOf(null, userFiles));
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

	// A rename or a search in the root's files never reads, and so never
	// changes, a file of the library, and does not count it as unread.
	@Test
	public void theTextsOfTheRootAreItsOwn() throws IOException {
		put("scratch.frag", "void main() {}");

		OpenProject.FolderTexts read = await(open(userFiles)::folderTexts);

		assertEquals(Set.of(path("scratch.frag"), path("notes.txt"),
				path("Shaders before redo/old.frag")), read.texts().keySet());
		assertEquals(0, read.unread());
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

	// Projects over the app's own storage from before: one without unsaved
	// text is listed no more, one with it stays; nothing of either goes.
	@Test
	public void anOldProjectIsAPlaceOnlyWhileItHasUnsavedText()
			throws IOException {
		Locator storage = Projects.directory(userFiles);
		Locator own = Projects.directory(library);
		String document = "content://" + UserFilesProvider.AUTHORITY +
				"/document/root%2Fnotes.txt";
		String away = "content://com.android.externalstorage.documents/tree/a";
		ProjectSessions sessions = sessions();
		String clean = remembered(sessions, Projects.directory(
				new File(library, "Aurora")));
		String kept = remembered(sessions, Projects.directory(
				new File(userFiles, "Shaders before redo")));
		String folder = remembered(sessions, new Locator(Kind.TREE, away));
		String file = remembered(sessions, new Locator(Kind.DOCUMENT,
				away + ".frag"));
		remembered(sessions, storage);
		remembered(sessions, own);
		remembered(sessions, new Locator(Kind.DOCUMENT, document));
		remembered(sessions, new Locator(Kind.EXAMPLES, "examples"));
		remembered(sessions, new Locator(Kind.DATABASE, "database"));
		keep(sessions, kept, "old.frag", "mine");

		assertEquals(Set.of(kept, folder, file),
				places(sessions, storage, own));

		// With unsaved text the clean one is back, and saved it is gone again;
		// what it keeps besides is not touched.
		keep(sessions, clean, "main.frag", "mine");
		assertTrue(sessions.histories(clean).write(path("main.frag"), "h",
				history()));
		assertTrue(places(sessions, storage, own).contains(clean));
		Journal journal = sessions.journal(clean).own();
		assertTrue(journal.remove(path("main.frag")));
		journal.release();
		assertFalse(places(sessions, storage, own).contains(clean));
		assertTrue(sessions.histories(clean).has(path("main.frag")));
		assertEquals(Set.of(path("old.frag")), sessions.unsaved(kept));
	}

	// A journal that cannot be read may hold text: it counts as some.
	@Test
	public void anOldProjectWhoseJournalCannotBeReadStays()
			throws IOException {
		ProjectSessions sessions = sessions();
		String old = remembered(sessions, Projects.directory(
				new File(library, "Aurora")));
		assertEquals(Set.of(), places(sessions, Projects.directory(userFiles),
				Projects.directory(library)));
		File drafts = new File(sessions.folder(old), "drafts");
		assertTrue(drafts.delete() || !drafts.exists());
		Files.write(drafts.toPath(), bytes("not a folder"));

		assertEquals(Set.of(old), places(sessions,
				Projects.directory(userFiles), Projects.directory(library)));
	}

	// The start shows no file through an old project but one with text.
	@Test
	public void theStartShowsNothingThroughAnOldProject() throws IOException {
		Locator storage = Projects.directory(userFiles);
		Locator own = Projects.directory(library);
		ProjectSessions sessions = sessions();
		String old = remembered(sessions, Projects.directory(
				new File(library, "Aurora")));
		String root = remembered(sessions, storage);

		assertNull(Projects.last(sessions, storage, own));
		sessions.setLast(old);
		assertNull(Projects.last(sessions, storage, own));
		keep(sessions, old, "main.frag", "mine");
		assertEquals(old, Projects.last(sessions, storage, own));
		sessions.setLast(root);
		assertEquals(root, Projects.last(sessions, storage, own));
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

	private static String remembered(ProjectSessions sessions,
			Locator locator) {
		String id = sessions.open(locator);
		assertTrue(sessions.remember(id, "name", "place", 1));
		return id;
	}

	private static void keep(ProjectSessions sessions, String id, String path,
			String text) {
		Journal journal = sessions.journal(id).own();
		assertTrue(journal.snapshot(new Journal.Header(path(path), "r0",
				false, null), 0, Text.of(text)));
		journal.release();
	}

	private static Document.History history() {
		Document document = new Document(Text.of("a"));
		document.replace(0, 1, Text.of("b"));
		return document.history();
	}

	private static Set<String> places(ProjectSessions sessions,
			Locator storage, Locator library) {
		return Projects.places(sessions.recent(), storage, library).stream()
				.map(ProjectSessions.Recent::id)
				.collect(Collectors.toSet());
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
