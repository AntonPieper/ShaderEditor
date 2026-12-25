package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/** A deleted folder and its Undo, in the app's storage and a linked one. */
@RunWith(Parameterized.class)
public class AsidesTest {
	@Parameterized.Parameters(name = "linked {0}")
	public static List<Boolean> stores() {
		return List.of(false, true);
	}

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	@Parameterized.Parameter
	public boolean linked;
	private final Steps steps = new Steps();
	private final FakeDocuments documents = new FakeDocuments();
	private final FaultyDisk disk = new FaultyDisk();
	private File root;
	private File state;
	private OpenProject project;

	@Before
	public void setUp() throws IOException {
		root = temp.newFolder("project");
		state = temp.newFolder("state");
		put("main.frag", "void main() {}\n");
		put("lib/noise/a.glsl", "a");
		put("lib/noise/deep/b.glsl", "b");
		put("lib/noise/.git/config", "[core]");
		put("lib/glow/g.glsl", "g");
		open();
	}

	private void put(String path, String text) throws IOException {
		if (linked) {
			documents.put(path, text);
			return;
		}
		File file = new File(root, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private void open() {
		ProjectSessions sessions = new ProjectSessions(state);
		sessions.disk = disk;
		project = OpenProject.open(sessions.open(new ProjectSessions.Locator(
				ProjectSessions.Kind.TREE, "content://it")), linked
						? new SafProjectFiles(documents, documents.root.id, true)
						: new DirectoryProjectFiles(root), null, null, sessions,
				steps.worker, steps.main, steps.timers,
				OpenProject.MAX_BUDGET, null);
		steps.settle();
	}

	private static ProjectPath path(String path) {
		return ProjectPath.of(path);
	}

	private OpenProject.Moved delete(String path,
			Map<ProjectPath, Integer> discard) {
		OpenProject.Moved[] moved = {null};
		project.delete(path(path), discard, done -> moved[0] = done);
		steps.settle();
		return moved[0];
	}

	// Unasked nothing is deleted that would have no Undo.
	private void goesOnlyForGood() throws IOException {
		Map<String, Long> before = there();
		assertEquals(new OpenProject.NoUndo(path("lib/noise")),
				delete("lib/noise", Map.of()));
		assertEquals(before, there());

		assertEquals(new OpenProject.Deleted(path("lib/noise"), null),
				deleteForGood("lib/noise"));
	}

	private OpenProject.Moved deleteForGood(String path) {
		OpenProject.Moved[] moved = {null};
		project.deleteForGood(path(path), Map.of(), done -> moved[0] = done);
		steps.settle();
		return moved[0];
	}

	private OpenProject.Undo deleted(String path) {
		OpenProject.Undo undo = ((OpenProject.Deleted) delete(path,
				Map.of())).undo();
		assertTrue(undo.aside() != null);
		return undo;
	}

	private OpenProject.Moved restore(OpenProject.Undo undo) {
		OpenProject.Moved[] moved = {null};
		project.restore(undo, done -> moved[0] = done);
		steps.settle();
		return moved[0];
	}

	private void letGo(OpenProject.Undo undo) {
		project.letGo(undo);
		steps.settle();
	}

	// All there is in storage, hidden or not, with its length.
	private Map<String, Long> there() throws IOException {
		Map<String, Long> all = new TreeMap<>();
		if (linked) {
			for (FakeDocuments.Node node : documents.nodes.values()) {
				String path = node.name;
				for (var at = node.parent; at != null && at.parent != null;
						at = at.parent) {
					path = at.name + "/" + path;
				}
				if (node.parent != null) {
					all.put(path, (long) node.bytes.length);
				}
			}
			return all;
		}
		try (var files = Files.walk(root.toPath())) {
			for (Path file : files.collect(Collectors.toList())) {
				all.put(root.toPath().relativize(file).toString(),
						Files.isRegularFile(file) ? Files.size(file) : 0L);
			}
		}
		return all;
	}

	private void assertNothingOf(String folder) throws IOException {
		for (String path : there().keySet()) {
			assertTrue(path, !path.contains(folder) &&
					!path.contains("deleted"));
		}
		try (var files = Files.walk(state.toPath())) {
			assertEquals(List.of(), files.map(file ->
					file.getFileName().toString()).filter(name ->
					name.endsWith(".journal") || name.equals("asides"))
					.collect(Collectors.toList()));
		}
	}

	private Document load(String path) {
		Said[] problem = {Said.reason("not answered")};
		project.load(path(path), ProjectStore.UNKNOWN,
				done -> problem[0] = done);
		steps.settle();
		assertNull(problem[0]);
		return project.document(path(path));
	}

	@Test
	public void allOfItComesBackAndIsShownNowhereMeanwhile()
			throws IOException {
		put("lib/noise/big.bin", "x".repeat(17 << 20));
		for (int i = 0; i < 2000; ++i) {
			put("lib/noise/many/f" + i, "x");
		}
		if (!linked) {
			new File(root, "lib/noise/a.glsl").setReadable(false, false);
			Files.createSymbolicLink(new File(root, "lib/noise/link").toPath(),
					temp.newFile().toPath());
		}
		Map<String, Long> before = there();
		Map<String, Long> times = new TreeMap<>();
		if (!linked) {
			assertTrue(new File(root, "lib/noise/deep/b.glsl")
					.setLastModified(1_000_000_000_000L));
			times.putAll(times());
		}

		OpenProject.Undo undo = deleted("lib/noise");

		assertEquals(List.of("glow"), names("lib"));
		if (!linked) {
			var provided = new ProviderDocuments(root);
			assertEquals(1, provided.children(
					ProviderDocuments.ROOT + "/lib").size());
		}
		assertEquals(new OpenProject.Restored(path("lib/noise")),
				restore(undo));
		assertEquals(before, there());
		if (!linked) {
			assertEquals(times, times());
		}
		assertEquals(List.of("glow", "noise"), names("lib"));
	}

	// When each file changed; the folder around a change has its time.
	private Map<String, Long> times() throws IOException {
		Map<String, Long> times = new TreeMap<>();
		for (String path : there().keySet()) {
			File file = new File(root, path);
			if (file.isFile()) {
				times.put(path, file.lastModified());
			}
		}
		return times;
	}

	private List<String> names(String folder) {
		List<String> names = new ArrayList<>();
		for (OpenProject.Item item : project.list(path(folder)).items()) {
			names.add(item.path().getFileName());
		}
		return names;
	}

	@Test
	public void nothingIsLeftOnceTheMessageWent() throws IOException {
		letGo(deleted("lib/noise"));

		assertNothingOf("noise");
	}

	@Test
	public void unsavedTextComesBackWithItsUndo() throws IOException {
		Document document = load("lib/noise/a.glsl");
		document.replace(0, 1, Text.of("typed"));
		var asked = (OpenProject.Unsaved) delete("lib/noise", Map.of());
		var gone = (OpenProject.Deleted) delete("lib/noise", asked.texts());
		assertTrue(project.unsaved().isEmpty());
		assertTrue(new ProjectSessions(state).unsaved(project.id())
				.isEmpty());

		restore(gone.undo());

		assertEquals(Set.of(path("lib/noise/a.glsl")), project.unsaved());
		assertTrue(project.conflicts().isEmpty());
		Document back = load("lib/noise/a.glsl");
		assertEquals("typed", back.text().toString());
		back.undo();
		assertEquals("a", back.text().toString());

		back.redo();
		asked = (OpenProject.Unsaved) delete("lib/noise", Map.of());
		letGo(((OpenProject.Deleted) delete("lib/noise",
				asked.texts())).undo());
		assertNothingOf("noise");
	}

	@Test
	public void textTypedSinceStaysAndNothingElseOfTheFileIsKept()
			throws IOException {
		Document document = load("lib/noise/a.glsl");
		document.replace(0, 1, Text.of("typed"));
		var asked = (OpenProject.Unsaved) delete("lib/noise", Map.of());
		OpenProject.Moved[] gone = {null};
		project.delete(path("lib/noise"), asked.texts(),
				done -> gone[0] = done);
		document.replace(0, 5, Text.of("later"));
		steps.settle();
		project.persist();
		steps.settle();

		restore(((OpenProject.Deleted) gone[0]).undo());

		assertEquals("later", load("lib/noise/a.glsl").text().toString());
		assertEquals(Set.of(path("lib/noise/a.glsl")), project.unsaved());
		assertEquals(1, new Journal(new File(new File(state, project.id()),
				"drafts")).noted(new Journal.Move(path("lib"), null))
				.files().size());
	}

	@Test
	public void aTakenNameIsRefusedAndCanBeAskedAgain() throws IOException {
		OpenProject.Undo undo = deleted("lib/noise");
		put("lib/noise/theirs.glsl", "theirs");

		var refused = (OpenProject.Refused) restore(undo);
		assertEquals("lib/noise exists", refused.reason());

		OpenProject.Undo theirs = deleted("lib/noise");
		assertTrue(restore(undo) instanceof OpenProject.Restored);
		assertEquals("a", load("lib/noise/a.glsl").text().toString());
		letGo(theirs);
		assertTrue(there().containsKey("lib/noise/a.glsl"));
	}

	@Test
	public void twoFoldersComeBackInEitherOrder() throws IOException {
		Map<String, Long> before = there();
		for (boolean first : new boolean[]{true, false}) {
			OpenProject.Undo noise = deleted("lib/noise");
			OpenProject.Undo lib = deleted("lib");
			restore(first ? noise : lib);
			restore(first ? lib : noise);
			assertEquals(before, there());
		}
		deleted("lib/noise");
		letGo(deleted("lib"));
		assertNothingOf("lib");
	}

	@Test
	public void itFollowsTheFolderAroundIt() throws IOException {
		OpenProject.Undo undo = deleted("lib/noise");
		project.rename(path("lib"), path("mine"), done -> {
		});
		steps.settle();

		assertEquals(new OpenProject.Restored(path("mine/noise")),
				restore(undo));
		assertTrue(there().containsKey("mine/noise/a.glsl"));

		undo = deleted("mine/noise");
		project.rename(path("mine"), path("lib"), done -> {
		});
		letGo(undo);
		assertNothingOf("noise");
	}

	@Test
	public void theProjectMayBeClosedAndOpenedMeanwhile()
			throws IOException {
		OpenProject.Undo undo = deleted("lib/noise");
		project.close();
		steps.settle();
		open();

		assertTrue(restore(undo) instanceof OpenProject.Restored);
		assertTrue(there().containsKey("lib/noise/.git/config"));
	}

	// Nor does the next opening, which finds nothing to finish.
	private void assertRefusedWithNothingChanged(Map<String, Long> before)
			throws IOException {
		assertTrue(delete("lib/noise", Map.of())
				instanceof OpenProject.Refused);
		assertEquals(before, there());
		disk.reset();
		Asides.forgetAll();
		open();
		assertEquals(before, there());
		assertEquals("a", load("lib/noise/a.glsl").text().toString());
	}

	// In a folder of the phone it is one rename, which is done or not.
	@Test
	public void aMoveStorageFailsLeavesTheFolderAsItWas()
			throws IOException {
		if (!linked) {
			return;
		}
		Map<String, Long> before = there();
		documents.failRename = 1;
		assertRefusedWithNothingChanged(before);
		// Renamed, and what it is now cannot be asked: taken back.
		documents.failRename = 2;
		assertRefusedWithNothingChanged(before);
	}

	@Test
	public void aFolderHalfSetAsideGoesBackAtTheNextOpening()
			throws IOException {
		if (!linked) {
			return;
		}
		Map<String, Long> before = there();
		documents.failRename = 3;
		assertTrue(delete("lib/noise", Map.of())
				instanceof OpenProject.Refused);
		documents.failure = null;
		Asides.forgetAll();

		open();

		assertEquals(before, there());
		assertEquals("a", load("lib/noise/a.glsl").text().toString());
	}

	// Only the note of it knows the hidden name: the next change may not
	// write over that.
	@Test
	public void aFolderHalfSetAsideOutlivesTheNextChange()
			throws IOException {
		if (!linked) {
			return;
		}
		Map<String, Long> before = there();
		documents.failRename = 3;
		assertTrue(delete("lib/noise", Map.of())
				instanceof OpenProject.Refused);
		// Nothing changes while storage does not answer, asked or not.
		assertEquals(new OpenProject.NoUndo(path("lib/glow")),
				delete("lib/glow", Map.of()));
		assertTrue(deleteForGood("lib/glow") instanceof OpenProject.Refused);
		documents.failure = null;

		restore(deleted("lib/glow"));

		assertEquals(before, there());
		documents.failRename = 3;
		assertTrue(delete("lib/noise", Map.of())
				instanceof OpenProject.Refused);
		documents.failure = null;
		// It went back first, so it has an Undo like any other.
		restore(deleted("lib/noise"));
		assertEquals(before, there());
		deleted("lib/noise");
		Asides.forgetAll();
		open();
		assertNothingOf("noise");
	}

	// Undo was promised at first: it is asked again, without.
	@Test
	public void whereRenamingAlwaysFailsTheSecondTryDeletesForGood()
			throws IOException {
		if (!linked) {
			return;
		}
		documents.neverRenames = true;
		Map<String, Long> before = there();
		assertEquals(true, undoable());
		assertTrue(delete("lib/noise", Map.of())
				instanceof OpenProject.Refused);
		assertEquals(before, there());

		assertEquals(false, undoable());
		goesOnlyForGood();

		assertNothingOf("noise");
	}

	// The app's own disk was full: that says nothing about storage.
	@Test
	public void aFullDiskEndsNoLaterUndo() {
		disk.full = true;
		assertTrue(delete("lib/noise", Map.of())
				instanceof OpenProject.Refused);
		disk.reset();

		assertEquals(true, undoable());
		assertTrue(restore(deleted("lib/noise"))
				instanceof OpenProject.Restored);
	}

	private Boolean undoable() {
		Boolean[] undoable = {null};
		project.undoable(path("lib/noise"), can -> undoable[0] = can);
		steps.settle();
		return undoable[0];
	}

	// The process ended with Undo noted, and storage still refuses: it is
	// tried until it is done, also by the next change.
	@Test
	public void anUndoStorageRefusesAtTheNextOpeningIsNotDropped()
			throws IOException {
		if (!linked) {
			return;
		}
		Map<String, Long> before = there();
		OpenProject.Undo undo = deleted("lib/noise");
		Journal journal = new Journal(new File(new File(state, project.id()),
				"drafts"));
		// Until the note of the way back is there.
		for (int at = 1; journal.note() == null; ++at) {
			disk.arm(FaultyDisk.Fault.DIE, at);
			try {
				restore(undo);
			} catch (FaultyDisk.Death e) {
				// The next start finds what it left.
			}
			assertTrue(disk.happened());
			endProcess();
		}
		documents.neverRenames = true;
		open();
		assertTrue(delete("lib/glow", Map.of())
				instanceof OpenProject.Refused);
		documents.neverRenames = false;

		restore(deleted("lib/glow"));
		endProcess();
		open();

		assertEquals(before, there());
	}

	// Storage renamed it back and then did not answer.
	@Test
	public void anUndoHalfDoneIsFinishedByTheNextTap() {
		if (!linked) {
			return;
		}
		load("lib/noise/a.glsl").replace(0, 1, Text.of("typed"));
		var asked = (OpenProject.Unsaved) delete("lib/noise", Map.of());
		var gone = (OpenProject.Deleted) delete("lib/noise", asked.texts());
		documents.failRename = 3;
		assertTrue(restore(gone.undo()) instanceof OpenProject.Refused);
		documents.failure = null;

		assertTrue(restore(gone.undo()) instanceof OpenProject.Restored);

		assertEquals("typed", load("lib/noise/a.glsl").text().toString());
		assertEquals(Set.of(path("lib/noise/a.glsl")), project.unsaved());
	}

	private void endProcess() {
		disk.reset();
		steps.worker.clear();
		steps.main.clear();
		Asides.forgetAll();
	}

	@Test
	public void aFullDiskLeavesTheFolderAsItWas() throws IOException {
		Map<String, Long> before = there();
		disk.full = true;
		assertRefusedWithNothingChanged(before);
	}

	@Test
	public void whereStorageCannotRenameItIsDeletedForGood()
			throws IOException {
		if (!linked) {
			return;
		}
		documents.nodes.values().forEach(node -> node.flags &=
				~android.provider.DocumentsContract.Document
						.FLAG_SUPPORTS_RENAME);
		assertEquals(false, undoable());
		goesOnlyForGood();

		assertNothingOf("noise");
	}

	// The project of the next opening asks nobody: Undo went with the
	// process.
	@Test
	public void whatAnEndedProcessLeftIsDeletedByTheNextOpening()
			throws IOException {
		deleted("lib/noise");
		Asides.forgetAll();

		open();

		assertNothingOf("noise");
		assertTrue(there().containsKey("lib/glow/g.glsl"));
	}

	@Test
	public void theFileShownAndWhatRanComeBack() throws IOException {
		put("lib/noise/run.frag", "void main() {}\n");
		load("lib/noise/run.frag");
		project.show(path("lib/noise/run.frag"));
		project.runThisFile(path("lib/noise/run.frag"));
		steps.settle();

		OpenProject.Undo undo = deleted("lib/noise");
		assertEquals(path("main.frag"), project.running());
		assertEquals(path("lib/noise/run.frag"), undo.shown());
		restore(undo);

		assertEquals(path("lib/noise/run.frag"), project.running());
	}

	// Wherever the process ends, the folder is whole or gone, and nothing
	// of a gone one is left. Once Undo is noted it is whole.
	@Test
	public void theProcessMayEndAtEveryStep() throws IOException {
		int whole = 0;
		int undone = 0;
		for (int at = 1; ; ++at) {
			Document document = load("lib/noise/a.glsl");
			document.replace(0, document.text().length(), Text.of("typed" + at));
			project.persist();
			steps.settle();
			var asked = (OpenProject.Unsaved) delete("lib/noise", Map.of());
			disk.arm(FaultyDisk.Fault.DIE, at);
			try {
				OpenProject.Undo undo = ((OpenProject.Deleted) delete(
						"lib/noise", asked.texts())).undo();
				restore(undo);
				Asides.letGo(undo.aside());
			} catch (FaultyDisk.Death e) {
				// The next start finds what it left.
			}
			boolean died = disk.happened();
			endProcess();
			Journal.Note note = new Journal(new File(new File(state,
					project.id()), "drafts")).note();
			boolean noted = note != null && note.move().to() != null &&
					Asides.is(note.move().from());
			undone += noted ? 1 : 0;
			open();

			if (there().containsKey("lib/noise/a.glsl")) {
				++whole;
				assertTrue("at " + at, there().containsKey(
						"lib/noise/.git/config"));
				assertEquals("at " + at, "typed" + at,
						load("lib/noise/a.glsl").text().toString());
				if (!died) {
					assertTrue(at > 5 && whole > 1 && whole < at);
					assertTrue("" + undone, undone > 1);
					return;
				}
			} else {
				assertTrue("at " + at, !noted);
				assertNothingOf("noise");
				put("lib/noise/a.glsl", "a");
				put("lib/noise/.git/config", "[core]");
			}
		}
	}
}
