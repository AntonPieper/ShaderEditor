package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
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
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.Projects.Shown;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

// What is picked in the app's own storage opens in the library, which is
// all of it, and a project an earlier build opened over a part of it is
// listed and shown only while it has unsaved text.
public class LibraryPlacesTest {
	private static final String AWAY =
			"content://com.android.externalstorage.documents/tree/a";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private File library;
	private ProjectSessions sessions;

	@Before
	public void setUp() throws IOException {
		library = new File(temp.newFolder("files"), "user-files");
		sessions = new ProjectSessions(new File(temp.getRoot(), "sessions"));
		put("a.frag");
		put("Aurora/main.frag");
	}

	@Test
	public void whatIsPickedInTheStorageOpensInTheLibrary() {
		assertEquals("", home("root"));
		assertEquals("a.frag", home("root/a.frag"));
		assertEquals("Aurora", home("root/Aurora"));
		assertEquals("Aurora/main.frag", home("root/Aurora/main.frag"));
		Locator away = new Locator(Kind.TREE, AWAY);
		assertNull(Projects.home(sessions, away, away, library));
		assertNull(Projects.home(sessions, null, null, library));
	}

	// A folder of the library is the library's whichever way it was reached.
	@Test
	public void aFolderIsOfTheLibraryHoweverItWasReached()
			throws IOException {
		assertEquals("Aurora", Projects.below(library,
				new File(library, "Aurora/../Aurora/.")));
		assertEquals("", Projects.below(library, new File(library, "Aurora/..")));
		assertNull(Projects.below(library, library.getParentFile()));
		assertNull(Projects.below(new File(library, "Aurora"), library));
	}

	// Removed from the list with its text, it opens again when it is picked
	// again, as the question before the removal says.
	@Test
	public void anOldProjectWithTextOpensAgainWhenItIsPicked()
			throws IOException {
		Locator folder = SafProjects.locateOwn(library, "root/Aurora");
		Locator file = new Locator(Kind.DOCUMENT, "content://" +
				UserFilesProvider.AUTHORITY + "/document/root%2Fa.frag");
		for (Locator old : List.of(folder, file)) {
			Locator now = old == file
					? SafProjects.locateOwn(library, "root/a.frag")
					: old;
			String id = remembered(old);
			keep(id, "main.frag");
			assertTrue(sessions.remove(id));
			assertNull(Projects.home(sessions, now, old, library));

			drop(id, "main.frag");
			assertEquals(old == file ? "a.frag" : "Aurora",
					Projects.home(sessions, now, old, library));
			unreadable(id);
			assertNull(Projects.home(sessions, now, old, library));
		}
		Locator root = SafProjects.locateOwn(library, "root");
		keep(sessions.open(root), "a.frag");
		assertEquals("", Projects.home(sessions, root, root, library));
	}

	@Test
	public void anOldProjectIsAPlaceOnlyWhileItHasUnsavedText()
			throws IOException {
		String old = remembered(Projects.directory(
				new File(library, "Aurora")));
		String folder = remembered(new Locator(Kind.TREE, AWAY));
		String file = remembered(new Locator(Kind.DOCUMENT, AWAY + ".frag"));
		remembered(own());
		remembered(new Locator(Kind.DOCUMENT, "content://" +
				UserFilesProvider.AUTHORITY + "/document/root%2Fa.frag"));
		remembered(new Locator(Kind.EXAMPLES, "examples"));

		assertEquals(Set.of(folder, file), places());
		keep(old, "main.frag");
		assertEquals(Set.of(old, folder, file), places());
		drop(old, "main.frag");
		assertEquals(Set.of(folder, file), places());
		// It may hold text while it cannot be read.
		unreadable(old);
		assertEquals(Set.of(old, folder, file), places());
	}

	@Test
	public void theStartShowsTheLibraryAndNoOldProjectWithoutText() {
		assertNull(Projects.lastShown(sessions, own()));
		String shaders = remembered(own());
		assertTrue(sessions.setLast(shaders));
		assertTrue(sessions.setShown(shaders, path("a.frag")));
		assertEquals(new Shown(shaders, path("a.frag"), false),
				Projects.lastShown(sessions, own()));

		String old = remembered(Projects.directory(
				new File(library, "Aurora")));
		assertTrue(sessions.setLast(old));
		assertTrue(sessions.setShown(old, path("main.frag")));
		assertNull(Projects.lastShown(sessions, own()));
		keep(old, "main.frag");
		assertEquals(new Shown(old, path("main.frag"), false),
				Projects.lastShown(sessions, own()));

		// A single file opened from elsewhere is told as one.
		String file = remembered(new Locator(Kind.DOCUMENT, AWAY));
		assertTrue(sessions.setLast(file));
		assertTrue(sessions.setShown(file, path("a.frag")));
		assertEquals(new Shown(file, path("a.frag"), true),
				Projects.lastShown(sessions, own()));
	}

	private String home(String id) {
		Locator picked = SafProjects.locateOwn(library, id);
		return Projects.home(sessions, picked, picked, library);
	}

	private Locator own() {
		return Projects.directory(library);
	}

	private Set<String> places() {
		return Projects.places(sessions.recent(), own()).stream()
				.map(ProjectSessions.Recent::id)
				.collect(Collectors.toSet());
	}

	private String remembered(Locator locator) {
		String id = sessions.open(locator);
		assertTrue(sessions.remember(id, "name", "place", 1));
		return id;
	}

	private void keep(String id, String path) {
		Journal journal = sessions.journal(id).own();
		assertTrue(journal.snapshot(new Journal.Header(path(path), "r0",
				false, null), 0, Text.of("mine")));
		journal.release();
	}

	private void drop(String id, String path) {
		Journal journal = sessions.journal(id).own();
		assertTrue(journal.remove(path(path)));
		journal.release();
	}

	private void unreadable(String id) throws IOException {
		File drafts = new File(sessions.folder(id), "drafts");
		assertTrue(drafts.delete() || !drafts.exists());
		Files.write(drafts.toPath(), new byte[]{1});
	}

	private void put(String name) throws IOException {
		File file = new File(library, name);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), name.getBytes(StandardCharsets.UTF_8));
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
