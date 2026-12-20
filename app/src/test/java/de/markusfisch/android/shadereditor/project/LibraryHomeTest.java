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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

// The one-time move out of the folder Shaders: whatever dies or is refused
// on the way, the start after it ends where an unbroken one does.
public class LibraryHomeTest {
	// What an installation may look like before the move.
	private enum Before {
		// Names that are beside and inside, text in both sessions.
		FULL,
		NOTHING_BESIDE,
		ONLY_STORAGE_SESSION,
		ONLY_LIBRARY_SESSION,
		NO_SESSIONS,
		EMPTY_SHADERS,
		A_FILE_CALLED_SHADERS,
		NO_SHADERS,
		NEW_INSTALLATION
	}

	private static final Set<Before> MOVED = Set.of(Before.FULL,
			Before.NOTHING_BESIDE, Before.ONLY_STORAGE_SESSION,
			Before.ONLY_LIBRARY_SESSION, Before.NO_SESSIONS,
			Before.EMPTY_SHADERS);

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	// An installation on a disk of its own.
	private static final class Phone {
		private final FaultyDisk disk = new FaultyDisk();
		private final File root;
		private final File files;
		private final File home;

		private Phone(File root) {
			this.root = root;
			files = new File(root, "files");
			home = new File(files, "user-files");
			assertTrue(files.mkdirs());
		}

		private ProjectSessions sessions() {
			ProjectSessions sessions = new ProjectSessions(
					new File(root, "projects"));
			sessions.disk = disk;
			return sessions;
		}

		private File start() {
			return new LibraryHome(home, files, sessions(), disk).settle();
		}

		private void put(String name) throws IOException {
			File file = new File(home, name);
			file.getParentFile().mkdirs();
			Files.write(file.toPath(), name.getBytes(StandardCharsets.UTF_8));
		}

		private String session(File folder, String unsaved) {
			ProjectSessions sessions = sessions();
			String id = sessions.open(Projects.directory(folder));
			assertTrue(sessions.remember(id, "name", "", 1));
			assertTrue(sessions.setShown(id, path(unsaved)));
			assertTrue(sessions.setRunning(id, path("a.frag")));
			assertTrue(sessions.setLast(id));
			Journal journal = sessions.journal(id).own();
			assertTrue(journal.snapshot(new Journal.Header(path(unsaved),
					"r0", false, null), 0, Text.of("mine")));
			journal.release();
			Document document = new Document(Text.of("a"));
			document.replace(0, 1, Text.of("b"));
			assertTrue(sessions.histories(id).write(path("a.frag"), "h",
					document.history()));
			return id;
		}

		// Every file by its path with what it holds, and every session by
		// the folder it is over with what it keeps.
		private Map<String, String> state() throws IOException {
			Map<String, String> state = new TreeMap<>();
			try (Stream<Path> walk = Files.walk(files.toPath())) {
				for (Path path : walk.collect(Collectors.toList())) {
					state.put(files.toPath().relativize(path).toString(),
							Files.isDirectory(path) ? "/" : new String(
									Files.readAllBytes(path),
									StandardCharsets.UTF_8));
				}
			}
			ProjectSessions sessions = sessions();
			String base = files.getCanonicalPath();
			for (String id : sessions.ids(ProjectSessions.Kind.DIRECTORY)) {
				assertNull(state.put("session " + sessions.locator(id).value()
						.substring(base.length()), sessions.unsaved(id) + " " +
						sessions.shown(id) + " " + sessions.running(id) + " " +
						sessions.histories(id).has(path("a.frag")) + " " +
						id.equals(sessions.last())));
			}
			return state;
		}
	}

	private Phone phone(Before before) throws IOException {
		Phone phone = new Phone(temp.newFolder());
		File shaders = new File(phone.home, "Shaders");
		switch (before) {
			case NEW_INSTALLATION:
				return phone;
			case NO_SHADERS:
				phone.put("b.frag");
				phone.session(phone.home, "b.frag");
				return phone;
			case A_FILE_CALLED_SHADERS:
				phone.put("Shaders");
				return phone;
			case EMPTY_SHADERS:
				assertTrue(shaders.mkdirs());
				phone.put("b.frag");
				return phone;
			default:
				break;
		}
		phone.put("Shaders/a.frag");
		phone.put("Shaders/textures/noise.png");
		phone.put("Shaders/Shaders/deep.frag");
		phone.put("Shaders/Beside Shaders/mine.frag");
		if (before != Before.NOTHING_BESIDE) {
			phone.put("a.frag");
			phone.put("textures/noise.png");
			phone.put(".hidden");
		}
		if (before != Before.ONLY_LIBRARY_SESSION &&
				before != Before.NO_SESSIONS) {
			phone.session(phone.home, "a.frag");
		}
		if (before != Before.ONLY_STORAGE_SESSION &&
				before != Before.NO_SESSIONS) {
			phone.session(shaders, "textures/b.frag");
		}
		return phone;
	}

	@Test
	public void theShadersAreTheLibraryAndTheRestIsOneFolderOfIt()
			throws IOException {
		Phone phone = phone(Before.FULL);
		String storage = phone.sessions().find(
				Projects.directory(phone.home));
		String library = phone.sessions().find(Projects.directory(
				new File(phone.home, "Shaders")));

		assertEquals(phone.home, phone.start());

		Map<String, String> state = phone.state();
		assertEquals("Shaders/a.frag", state.get("user-files/a.frag"));
		assertEquals("Shaders/Shaders/deep.frag",
				state.get("user-files/Shaders/deep.frag"));
		assertEquals("Shaders/Beside Shaders/mine.frag",
				state.get("user-files/Beside Shaders/mine.frag"));
		assertEquals("a.frag", state.get("user-files/Beside Shaders 2/a.frag"));
		assertEquals("textures/noise.png", state.get(
				"user-files/Beside Shaders 2/textures/noise.png"));
		assertEquals(".hidden",
				state.get("user-files/Beside Shaders 2/.hidden"));
		assertFalse(state.containsKey("user-files.moving"));
		ProjectSessions sessions = phone.sessions();
		assertEquals(library, sessions.find(Projects.directory(phone.home)));
		assertEquals(Set.of(path("textures/b.frag")),
				sessions.unsaved(library));
		assertEquals(path("a.frag"), sessions.running(library));
		assertEquals(library, sessions.last());
		assertEquals(storage, sessions.find(Projects.directory(
				new File(phone.home, "Beside Shaders 2"))));
		assertEquals(Set.of(path("a.frag")), sessions.unsaved(storage));
	}

	@Test
	public void withNothingBesideThereIsNoFolderForIt() throws IOException {
		Phone phone = phone(Before.NOTHING_BESIDE);
		phone.start();
		assertEquals(Set.of("a.frag", "textures", "Shaders",
				"Beside Shaders"), Set.of(phone.home.list()));
	}

	// Text typed beside Shaders never becomes the text of a shader of the
	// same name.
	@Test
	public void theTextOfTheStorageAloneIsNotTheLibrarys()
			throws IOException {
		Phone phone = phone(Before.ONLY_STORAGE_SESSION);
		phone.start();
		phone.start();
		ProjectSessions sessions = phone.sessions();
		String library = sessions.find(Projects.directory(phone.home));
		assertNotNull(library);
		assertEquals(Set.of(), sessions.unsaved(library));
	}

	@Test
	public void withoutTheFolderOnlyTheMarkIsMade() throws IOException {
		for (Before before : Before.values()) {
			if (!MOVED.contains(before)) {
				Phone phone = phone(before);
				Map<String, String> state = phone.state();
				assertEquals(phone.home, phone.start());
				state.put("library-home", "");
				assertEquals(state, phone.state());
			}
		}
	}

	@Test
	public void aSecondStartAndAFolderNamedShadersLaterChangeNothing()
			throws IOException {
		for (Before before : Before.values()) {
			Phone phone = phone(before);
			phone.start();
			if (before != Before.A_FILE_CALLED_SHADERS) {
				phone.put("Shaders/later.frag");
			}
			Map<String, String> state = phone.state();
			assertEquals(phone.home, phone.start());
			assertEquals(state, phone.state());
		}
	}

	@Test
	public void whereverItBreaksTheNextStartEndsTheSame()
			throws IOException {
		for (Before before : Before.values()) {
			Phone unbroken = phone(before);
			unbroken.disk.arm(FaultyDisk.Fault.NONE, 0);
			unbroken.start();
			int steps = unbroken.disk.disarm();
			assertTrue(steps >= (MOVED.contains(before) ? 6 : 2));
			Map<String, String> expected = unbroken.state();
			for (FaultyDisk.Fault fault : List.of(FaultyDisk.Fault.DIE,
					FaultyDisk.Fault.FAIL, FaultyDisk.Fault.FAIL_THEN_DIE,
					FaultyDisk.Fault.STUCK)) {
				for (int at = 1; at <= steps; ++at) {
					String where = before + " " + fault + " " + at;
					Phone phone = phone(before);
					phone.disk.arm(fault, at);
					try {
						File library = phone.start();
						phone.disk.disarm();
						usable(where, phone, before, library,
								fault == FaultyDisk.Fault.FAIL);
					} catch (FaultyDisk.Death e) {
						phone.disk.disarm();
					}
					assertTrue(where, phone.disk.happened());
					assertEquals(where, phone.home, phone.start());
					assertEquals(where, expected, phone.state());
				}
			}
		}
	}

	// The app goes on after a refusal: it has its shaders, and where one
	// step was refused, their unsaved text too.
	private static void usable(String where, Phone phone, Before before,
			File library, boolean once) {
		if (!MOVED.contains(before) || before == Before.EMPTY_SHADERS) {
			return;
		}
		assertTrue(where, new File(library, "textures/noise.png").isFile());
		assertTrue(where, new File(library, "Shaders/deep.frag").isFile());
		if (once && before == Before.FULL) {
			ProjectSessions sessions = phone.sessions();
			assertEquals(where, Set.of(path("textures/b.frag")),
					sessions.unsaved(sessions.find(
							Projects.directory(library))));
		}
	}

	// As many steps for 300 shaders as for three, and the files are the
	// same ones: renamed with their folder, not copied.
	@Test
	public void itsWorkDoesNotGrowWithTheLibrary() throws IOException {
		List<List<FaultyDisk.Kind>> work = new ArrayList<>();
		for (int shaders : new int[]{3, 300}) {
			Phone phone = new Phone(temp.newFolder());
			for (int i = 0; i < shaders; ++i) {
				phone.put("Shaders/" + i + ".frag");
				phone.put("Shaders/textures/" + i + ".png");
			}
			phone.put("notes.txt");
			Object file = key(new File(phone.home, "Shaders/2.frag"));
			phone.disk.arm(FaultyDisk.Fault.NONE, 0);
			phone.start();
			work.add(phone.disk.kinds());
			phone.disk.disarm();
			assertEquals(file, key(new File(phone.home, "2.frag")));
		}
		assertEquals(work.get(0), work.get(1));
		assertFalse(work.get(0).contains(FaultyDisk.Kind.READ));
		assertFalse(work.get(0).contains(FaultyDisk.Kind.LIST));
	}

	private static Object key(File file) throws IOException {
		return Files.readAttributes(file.toPath(),
				BasicFileAttributes.class).fileKey();
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
