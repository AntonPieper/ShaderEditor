package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.LibraryUpdateSheet;

public class UpdatingLibraryTest {
	private static final String OLD = "float glow(float x) { return x; }\n";
	private static final String NEW = "float glow(float x) { return 2.0; }\n";
	private static final String MANIFEST =
			"{\"libraries\": {\"glow\": \"../glow\"}}\n";

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final ProjectPath copy = ProjectPath.of("Sunset/lib/glow");
	private final ProjectPath file = ProjectPath.of("Sunset/lib/glow/glow.glsl");
	private final ProjectPath manifest = ProjectPath.of(
			"Sunset/shader-project.json");
	// What the main thread and the queue do, in turn.
	private final LinkedBlockingQueue<Runnable> queue =
			new LinkedBlockingQueue<>();
	private int working;
	private Runnable cancel;
	private final List<String> told = new ArrayList<>();
	private ProjectOnDisk disk;
	private File root;
	private Runnable undo;
	private boolean full;
	private int held;
	private LibraryUpdate.Compared compared;
	private LibraryUpdateSheet.Chosen chosen;
	private UpdatingLibrary updating;

	private final UpdatingLibrary.Asker asker = new UpdatingLibrary.Asker() {
		@Override
		public void compares(ProjectPath of, ProjectPath library,
				Runnable end) {
			cancel = end;
		}

		@Override
		public void ended() {
		}

		@Override
		public void show(LibraryUpdate.Compared found, String project,
				LibraryUpdateSheet.Chosen then) {
			told.add("show " + project);
			compared = found;
			chosen = then;
		}

		@Override
		public void whereIs(ProjectPath of, String path) {
			told.add("where " + of + " " + path);
		}
	};

	@Before
	public void open() throws IOException {
		File at = folder.newFolder();
		disk = new ProjectOnDisk(at, Long.MAX_VALUE,
				"Sunset/main.frag", "#include <glow/glow.glsl>\n" +
						"void main() { glow(1.0); }\n",
				"Sunset/shader-project.json", MANIFEST,
				"Sunset/lib/glow/glow.glsl", OLD,
				"glow/glow.glsl", NEW);
		root = new File(at, "project");
		updating = new UpdatingLibrary(new AddingLibrary.Host() {
			@Override
			public void change(String key, Projects.Change change,
					FileTexts.Callback<ProjectStore.Change> done) {
				queue.add(() -> done.done(change.make(store())));
			}

			@Override
			public void hold(OpenProject project) {
				++held;
			}

			@Override
			public void release(OpenProject project) {
				--held;
			}

			@Override
			public boolean shows(OpenProject project, ProjectPath path) {
				return true;
			}

			@Override
			public void caret(int line, int column) {
			}

			@Override
			public void unsaved(String key,
					FileTexts.Callback<Set<ProjectPath>> done) {
				done.done(Set.of());
			}

			@Override
			public void changed(String key) {
			}

			@Override
			public void tell(int message, Runnable action, Object... args) {
				told.add((message == R.string.library_updated ? "updated "
						: message == R.string.library_same ? "same "
						: message == R.string.library_not_put_back
								? "not undone "
						: message == R.string.library_half ? "half "
						: message == R.string.library_not_updated
								? "not updated " : "cannot compare ") + args[0]);
				undo = action != null ? action : undo;
			}
		}, (key, looked) -> {
			++held;
			looked.opened(disk.project, null);
		}, new UpdatingLibrary.Threads() {
			@Override
			public void work(Runnable task) {
				++working;
				new Thread(() -> {
					task.run();
					queue.add(() -> --working);
				}).start();
			}

			@Override
			public void main(Runnable task) {
				queue.add(task);
			}
		});
	}

	// Without room, nothing can be written.
	private ProjectStore store() {
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		return !full ? files : (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, arguments) -> method.getName().equals("write")
						? new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
								"full") : method.invoke(files, arguments));
	}

	private void run() {
		disk.settle();
		while (!queue.isEmpty() || working > 0) {
			try {
				queue.take().run();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			disk.settle();
		}
		assertEquals("holds left", 0, held);
		assertFalse(updating.isBusy());
	}

	private void compare() {
		updating.compare("key", copy, asker);
		run();
	}

	private Document load(ProjectPath path) {
		disk.project.load(path, ProjectStore.UNKNOWN, problem -> {
		});
		disk.settle();
		return disk.project.document(path);
	}

	@Test
	public void theOpenFileShowsTheNewTextAndUndoTheOld() throws Exception {
		Document document = load(file);
		compare();
		chosen.apply(compared.take(), true);
		run();
		assertEquals(List.of("show Sunset", "updated glow"), told);
		assertEquals(NEW, document.text().toString());
		assertEquals(OLD, disk.stored("Sunset/lib/glow 2/glow.glsl"));
		undo.run();
		run();
		assertEquals(OLD, disk.stored(file.toString()));
		assertEquals(OLD, document.text().toString());
		assertFalse(new File(root, "Sunset/lib/glow 2").exists());
		// A second tap does nothing.
		undo.run();
		run();
		assertEquals(2, told.size());
	}

	@Test
	public void anUndoThatFailedIsOfferedAgain() throws Exception {
		compare();
		chosen.apply(compared.take(), false);
		run();
		full = true;
		undo.run();
		run();
		assertTrue(told.toString(), told.get(2).startsWith("not undone "));
		assertEquals(NEW, disk.stored(file.toString()));
		full = false;
		undo.run();
		run();
		assertEquals(OLD, disk.stored(file.toString()));
		assertEquals(3, told.size());
	}

	@Test
	public void unsavedTextIsReplacedAndComesBack() throws Exception {
		Document document = load(file);
		document.replace(0, 0, Text.of("// mine\n"));
		compare();
		chosen.apply(compared.take(), false);
		run();
		assertEquals(NEW, document.text().toString());
		assertFalse(disk.project.unsaved().contains(file));
		// In reach of the editor's own Undo too.
		assertTrue(document.canUndo());
		undo.run();
		run();
		assertEquals("// mine\n" + OLD, document.text().toString());
		assertTrue(disk.project.unsaved().contains(file));
		assertEquals(OLD, disk.stored(file.toString()));
	}

	@Test
	public void whatIsTypedAfterwardsStays() throws Exception {
		Document document = load(file);
		compare();
		chosen.apply(compared.take(), false);
		run();
		document.replace(0, 0, Text.of("// more\n"));
		undo.run();
		run();
		assertEquals("not undone " + file, told.get(told.size() - 1));
		assertEquals("// more\n" + NEW, document.text().toString());
		assertEquals(NEW, disk.stored(file.toString()));
	}

	@Test
	public void theLibraryTakesUnsavedTextAndTheCopyKeepsIt()
			throws Exception {
		Document document = load(file);
		document.replace(0, 0, Text.of("// mine\n"));
		compare();
		chosen.apply(compared.put(), true);
		run();
		assertEquals("// mine\n" + OLD, disk.stored("glow/glow.glsl"));
		assertEquals("// mine\n" + OLD, document.text().toString());
		assertEquals(NEW, disk.stored("glow 2/glow.glsl"));
		compare();
		assertEquals("same glow", told.get(told.size() - 1));
	}

	@Test
	public void aMovedLibraryIsAskedForOnce() {
		assertTrue(new File(root, "glow").renameTo(new File(root, "light")));
		compare();
		updating.compare("key", copy, "other", "light", asker);
		updating.compare("key", copy, "key", "light", asker);
		run();
		assertEquals(List.of("where Sunset/lib/glow glow",
				"cannot compare glow", "show Sunset"), told);
		// Not while nothing is chosen: the folder may be a wrong one.
		assertEquals(MANIFEST, load(manifest).text().toString());
		chosen.apply(compared.put(), false);
		run();
		assertEquals(MANIFEST.replace("../glow", "../light"),
				load(manifest).text().toString());
		undo.run();
		run();
		assertEquals(MANIFEST, load(manifest).text().toString());
		chosen.apply(compared.take(), false);
		run();
		// From its text, saved or not.
		compare();
		assertEquals("same glow", told.get(told.size() - 1));
	}

	@Test
	public void aMovedLibraryThatIsTheSameIsNamedAtOnce() throws Exception {
		disk.write("glow/glow.glsl", OLD);
		assertTrue(new File(root, "glow").renameTo(new File(root, "light")));
		updating.compare("key", copy, "key", "light", asker);
		run();
		assertEquals(List.of("same glow"), told);
		assertEquals(MANIFEST.replace("../glow", "../light"),
				load(manifest).text().toString());
	}

	// What others ask of the queue is done while calls are looked at, and
	// Cancel ends that without a word.
	@Test
	public void cancelEndsItAndTheQueueIsFree() {
		updating.compare("key", copy, asker);
		assertTrue(updating.isBusy());
		cancel.run();
		// Another starts at once, and the first one does not end it.
		updating.compare("key", copy, asker);
		assertTrue(updating.isBusy());
		cancel.run();
		assertFalse(updating.isBusy());
		run();
		assertEquals(List.of(), told);
		updating.compare("key", copy, asker);
		cancel.run();
		compare();
		assertEquals(List.of("show Sunset"), told);
	}

	@Test
	public void theManifestsLineForWhatComesAlongGoesWithUndo()
			throws Exception {
		disk.write("glow/glow.glsl", "#include <hash/hash.glsl>\n" + NEW);
		disk.write("glow/shader-project.json",
				"{\"libraries\": {\"hash\": \"anna/hash@2\"}}\n");
		assertTrue(new File(root, "glow/lib/hash").mkdirs());
		disk.write("glow/lib/hash/hash.glsl", "float hash;\n");
		compare();
		chosen.apply(compared.take(), false);
		run();
		Document names = disk.project.document(manifest);
		assertTrue(names.text().toString().contains("anna/hash@2"));
		undo.run();
		run();
		assertEquals(MANIFEST, names.text().toString());
		assertFalse(new File(root, "Sunset/lib/hash").exists());
	}
}
