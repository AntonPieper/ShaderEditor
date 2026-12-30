package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;

public class ProjectSessionsTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private File root;
	private File project;
	private ProjectSessions sessions;

	@Before
	public void setUp() throws IOException {
		root = new File(temp.getRoot(), "sessions");
		project = temp.newFolder("project");
		sessions = new ProjectSessions(root);
	}

	@Test
	public void keepsLocatorsUnderShortIds() {
		List<Locator> locators = List.of(
				new Locator(Kind.DIRECTORY, project.getPath()),
				new Locator(Kind.TREE, "content://provider/tree/" +
						"primary%3AShaders%2Fcafé"),
				new Locator(Kind.DOCUMENT,
						"content://provider/document/42"),
				new Locator(Kind.DATABASE, "17"));
		for (Locator locator : locators) {
			String id = sessions.open(locator);
			assertNotNull(id);
			assertTrue(id, id.matches("[0-9a-z]{8}"));
			assertEquals(id, sessions.open(locator));

			ProjectSessions restarted = new ProjectSessions(root);
			assertEquals(id, restarted.find(locator));
			assertEquals(locator, restarted.locator(id));
		}
		assertEquals(4, Set.of(root.list()).size());
		assertNotEquals(sessions.open(new Locator(Kind.DATABASE, "17")),
				sessions.open(new Locator(Kind.DOCUMENT, "17")));
	}

	// A folder of the app's storage is listed by its name now, not by the
	// name it was remembered under.
	@Test
	public void aFolderIsListedByItsNameNow() throws IOException {
		Locator from = new Locator(Kind.DIRECTORY, project.getPath());
		String id = sessions.open(from);
		assertTrue(sessions.remember(id, "Shaders", "ShaderEditor", 10));
		assertEquals("project", sessions.recent(id).shownName());
		ProjectSessions.Recent recent = new ProjectSessions(root).recent(id);
		assertEquals("project", recent.shownName());
		assertEquals("ShaderEditor", recent.location());
		// A granted folder keeps the name it was given.
		String tree = sessions.open(new Locator(Kind.TREE,
				"content://provider/tree/primary%3ASketches"));
		assertTrue(sessions.remember(tree, "Sketches", "Phone", 20));
		assertEquals("Sketches", sessions.recent(tree).shownName());
	}

	@Test
	public void knowsNothingOfUnknownIds() throws IOException {
		assertNull(sessions.find(new Locator(Kind.DATABASE, "1")));
		assertNull(sessions.locator("00000000"));
		assertNull(sessions.locator("../project"));
		assertNull(sessions.locator(null));
		assertNull(sessions.journal("00000000"));
		assertNull(sessions.journal("../sessions"));
		assertTrue(sessions.remove("../project"));
		assertTrue(project.isDirectory());
		assertTrue(sessions.remove("00000000"));

		assertTrue(new File(root, "abcdefgh").mkdirs());
		Files.write(new File(root, "abcdefgh/locator").toPath(),
				new byte[]{1, 2, 3});
		assertNull(sessions.locator("abcdefgh"));
		assertNull(sessions.find(new Locator(Kind.DATABASE, "1")));
	}

	@Test
	public void removingSessionKeepsProjectFiles() throws IOException {
		write(new File(project, "main.frag"), "stored");
		write(new File(project, "lib.glsl"), "library");
		Locator locator = new Locator(Kind.DIRECTORY, project.getPath());
		String id = sessions.open(locator);
		DirectoryProjectFiles store = new DirectoryProjectFiles(
				new File(sessions.locator(id).value()));
		assertTrue(store.write(path("main.frag"),
				"saved".getBytes(StandardCharsets.UTF_8),
				revision(store, "main.frag")) instanceof ProjectStore.Done);
		keep(sessions.journal(id), "lib.glsl", "unsaved",
				revision(store, "lib.glsl"));
		assertFalse(sessions.unsaved(id).isEmpty());

		// Not with unsaved text: nothing of the session goes.
		assertFalse(sessions.discard(id));
		assertEquals(locator, sessions.locator(id));
		assertFalse(sessions.unsaved(id).isEmpty());
		Journal journal = sessions.journal(id).own();
		assertTrue(journal.remove(path("lib.glsl")));
		journal.release();

		assertTrue(sessions.discard(id));

		assertNull(sessions.locator(id));
		assertNull(sessions.find(locator));
		assertFalse(new File(root, id).exists());
		assertEquals("saved", read(new File(project, "main.frag")));
		assertEquals("library", read(new File(project, "lib.glsl")));
		String again = sessions.open(locator);
		assertTrue(sessions.unsaved(again).isEmpty());
	}

	@Test
	public void removingSessionDoesNotFollowLinks() throws IOException {
		write(new File(project, "main.frag"), "stored");
		String id = sessions.open(new Locator(Kind.DIRECTORY,
				project.getPath()));
		File previews = new File(root, id + "/previews");
		assertTrue(previews.mkdirs());
		Files.createSymbolicLink(new File(previews, "link").toPath(),
				project.toPath());

		assertTrue(sessions.discard(id));

		assertFalse(new File(root, id).exists());
		assertEquals("stored", read(new File(project, "main.frag")));
	}

	// The app's folder is reached through a link on Android: /data/user/0
	// is /data/data. A session removed with unsaved text loses its
	// pictures all the same, and a link inside is still not followed.
	@Test
	public void removingThroughALinkedRootDeletesPicturesKeepsDrafts()
			throws IOException {
		write(new File(project, "main.frag"), "stored");
		File real = temp.newFolder("real");
		Path linked = new File(temp.getRoot(), "linked").toPath();
		try {
			Files.createSymbolicLink(linked, real.toPath());
		} catch (IOException | UnsupportedOperationException e) {
			assumeTrue("links cannot be made here", false);
		}
		sessions = new ProjectSessions(new File(linked.toFile(), "sessions"));
		String id = sessions.open(new Locator(Kind.DIRECTORY,
				project.getPath()));
		assertTrue(sessions.remember(id, "project", "Shaders", 10));
		// Where the session's picture store keeps its pictures.
		File previews = new File(real, "sessions/" + id + "/previews");
		assertTrue(previews.mkdirs());
		write(new File(previews, "picture"), "png");
		Files.createSymbolicLink(new File(previews, "link").toPath(),
				project.toPath());
		keep(sessions.journal(id), "main.frag", "unsaved", "r0");

		assertTrue(sessions.remove(id));

		assertFalse(previews.exists());
		assertEquals("stored", read(new File(project, "main.frag")));
		assertEquals(Set.of(path("main.frag")), sessions.unsaved(id));
		assertEquals("unsaved", sessions.journal(id).read(path("main.frag"))
				.text().toString());
	}

	@Test
	public void aSessionWhoseJournalFolderCannotBeListedIsNotForgotten()
			throws IOException {
		write(new File(project, "lib.glsl"), "library");
		Locator locator = new Locator(Kind.DIRECTORY, project.getPath());
		FaultyDisk disk = new FaultyDisk();
		sessions.disk = disk;
		String id = sessions.open(locator);
		assertTrue(sessions.remember(id, "Project", "Files", 1));
		keep(sessions.journal(id), "lib.glsl", "unsaved", null);
		File drafts = new File(root, id + "/drafts");
		String[] kept = drafts.list();
		assertEquals(1, kept.length);

		// It leaves Recent while its folder cannot be listed: that is
		// not an empty folder, and it is told as one that may hold
		// unsaved text, though no file can be named.
		disk.unlisted = true;
		assertTrue(sessions.unread(id));
		assertTrue(sessions.unsaved(id).isEmpty());
		assertTrue(sessions.recent(id).unsaved());
		assertTrue(sessions.remove(id));
		// Nor is one deleted because nothing was asked first.
		assertFalse(sessions.discard(id));
		disk.unlisted = false;

		assertEquals(List.of(kept), List.of(drafts.list()));
		assertFalse(sessions.unread(id));
		assertEquals(locator, sessions.locator(id));
		assertEquals(Set.of(path("lib.glsl")), sessions.unsaved(id));
		assertEquals(id, sessions.open(locator));
	}

	@Test
	public void removingARecentProjectKeepsAnUpdateThatWaits()
			throws IOException {
		Locator locator = new Locator(Kind.DIRECTORY, project.getPath());
		String id = sessions.open(locator);
		assertTrue(sessions.remember(id, "project", "Shaders", 10));
		sessions.updates(id).write(path("Sun/lib/glow"), WaitingUpdates.ZIP,
				new byte[]{1});
		assertTrue(sessions.remove(id));
		assertEquals(List.of(), sessions.recent());
		assertEquals(id, sessions.open(locator));
		assertTrue(sessions.updates(id).waits(path("Sun/lib/glow")));
		assertTrue(sessions.forget(id));
		assertNull(sessions.locator(id));
	}

	@Test
	public void removingARecentProjectKeepsItsDrafts() {
		Locator locator = new Locator(Kind.DIRECTORY, project.getPath());
		String id = sessions.open(locator);
		assertTrue(sessions.remember(id, "project", "Shaders", 10));
		assertTrue(sessions.setLast(id));
		keep(sessions.journal(id), "main.frag", "unsaved", "r0");

		assertTrue(sessions.remove(id));

		assertNull(sessions.recent(id));
		assertEquals(List.of(), sessions.recent());
		assertNull(sessions.last());
		assertEquals(id, sessions.find(locator));
		assertEquals(Set.of(path("main.frag")), sessions.unsaved(id));
		assertEquals("unsaved", sessions.journal(id).read(path("main.frag"))
				.text().toString());
		assertTrue(sessions.remember(id, "project", "Shaders", 20));
		assertEquals(List.of(id), ids(sessions.recent()));
	}

	@Test
	public void listsRecentProjectsAcrossRestartsUntilRemoved()
			throws IOException {
		write(new File(project, "main.frag"), "stored");
		File other = temp.newFolder("other");
		String first = sessions.open(new Locator(Kind.DIRECTORY,
				project.getPath()));
		String second = sessions.open(new Locator(Kind.TREE,
				"content://provider/tree/other"));
		String unlisted = sessions.open(new Locator(Kind.DIRECTORY,
				other.getPath()));
		assertTrue(sessions.remember(first, "project",
				"ShaderEditor / Shaders", 10));
		assertTrue(sessions.remember(second, "other", "Downloads", 20));
		assertFalse(sessions.touch(unlisted, 30));

		ProjectSessions restarted = new ProjectSessions(root);

		assertEquals(List.of(second, first), ids(restarted.recent()));
		assertEquals(new ProjectSessions.Recent(first,
						new Locator(Kind.DIRECTORY, project.getPath()), "project",
						"ShaderEditor / Shaders", 10, false),
				restarted.recent(first));
		keep(restarted.journal(second), "main.frag", "edited", null);
		assertTrue(restarted.recent(second).unsaved());
		assertNull(restarted.recent(unlisted));

		assertTrue(restarted.touch(first, 40));

		assertEquals(List.of(first, second), ids(restarted.recent()));
		assertEquals("ShaderEditor / Shaders",
				restarted.recent(first).location());

		assertTrue(restarted.remove(first));

		assertEquals(List.of(second), ids(new ProjectSessions(root).recent()));
		assertEquals("stored", read(new File(project, "main.frag")));
		String again = restarted.open(new Locator(Kind.DIRECTORY,
				project.getPath()));
		assertNull(restarted.recent(again));
	}

	@Test
	public void leftoversOfAJournalAreNotUnsaved() throws IOException {
		String id = sessions.open(new Locator(Kind.DIRECTORY,
				project.getPath()));
		assertTrue(sessions.remember(id, "project", "Shaders", 10));
		File drafts = new File(root, id + "/drafts");
		assertTrue(drafts.mkdirs());
		write(new File(drafts, ".journal-123.tmp"), "half");
		write(new File(drafts, "old.draft"), "a draft of before");

		assertFalse(sessions.recent(id).unsaved());
		assertFalse(sessions.recent().get(0).unsaved());

		// A journal is written whole or not at all: one without a
		// header is unsaved text that was damaged, not a leftover.
		write(new File(drafts, "broken.journal"), "no header");
		assertTrue(sessions.recent(id).unsaved());
		assertTrue(sessions.unsaved(id).isEmpty());
	}

	@Test
	public void tellsAboutAProjectWithoutOpeningIt() {
		String id = sessions.open(new Locator(Kind.DIRECTORY,
				project.getPath()));
		assertNull(sessions.shown(id));
		assertEquals(Set.of(), sessions.unsaved(id));

		assertTrue(sessions.setShown(id, path("lib/common.glsl")));
		keep(sessions.journal(id), "main.frag", "edited", "r0");
		keep(sessions.journal(id), "lib/common.glsl", "edited", null);
		ProjectSessions restarted = new ProjectSessions(root);

		assertEquals(path("lib/common.glsl"), restarted.shown(id));
		assertEquals(Set.of(path("main.frag"), path("lib/common.glsl")),
				restarted.unsaved(id));
		assertTrue(restarted.setShown(id, null));
		assertNull(restarted.shown(id));
		assertEquals(Set.of(), restarted.unsaved("unknown1"));
	}

	// Asked at a tap, on the main thread.
	@Test
	public void theNameOfAListedSessionIsToldWithoutReading() {
		String id = sessions.open(new ProjectSessions.Locator(
				ProjectSessions.Kind.DOCUMENT, "content://a"));
		assertTrue(sessions.remember(id, "project", "Shaders", 10));
		assertEquals("project", sessions.recent(id).shownName());
		// What it reads is gone: it is not asked again.
		assertTrue(new File(new File(sessions.folder(id), "recent")
				.getAbsolutePath()).delete());
		assertEquals("project", sessions.shownName(id));
	}

	@Test
	public void remembersTheSessionOpenLast() {
		String id = sessions.open(new Locator(Kind.DIRECTORY,
				project.getPath()));
		assertNull(sessions.last());
		assertFalse(sessions.setLast("unknown1"));

		assertTrue(sessions.setLast(id));

		assertEquals(id, new ProjectSessions(root).last());
		assertTrue(sessions.setLast(null));
		assertNull(sessions.last());
		assertTrue(sessions.setLast(id));
		assertTrue(sessions.remove(id));
		assertNull(sessions.last());
		assertEquals(List.of(), sessions.recent());
	}

	@Test
	public void readsNoFileLargerThanItWrites() throws IOException {
		String id = sessions.open(new Locator(Kind.DIRECTORY,
				project.getPath()));
		assertTrue(sessions.setShown(id, path("main.frag")));
		assertEquals(path("main.frag"), sessions.shown(id));

		try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(
				new File(root, id + "/shown"), "rw")) {
			file.setLength(1024 * 1024 * 1024);
		}

		assertNull(sessions.shown(id));
	}

	private static List<String> ids(List<ProjectSessions.Recent> recent) {
		List<String> ids = new ArrayList<>();
		for (ProjectSessions.Recent session : recent) {
			ids.add(session.id());
		}
		return ids;
	}

	private static void keep(Journal journal, String path, String text,
			String base) {
		assertTrue(journal.own().snapshot(new Journal.Header(path(path),
				base, false, null), 0, Text.of(text)));
		journal.release();
	}

	private static String revision(ProjectFiles store, String path) {
		return ((ProjectFiles.Content) store.read(path(path))).revision();
	}

	private static void write(File file, String text) throws IOException {
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private static String read(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
