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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

public class AddingLibraryTest {
	private static final String SHADER = "void main() {}\n";

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final ProjectPath main = ProjectPath.of("main.frag");
	private final ProjectPath manifest = ProjectPath.of("shader-project.json");
	private ProjectOnDisk disk;
	private File root;
	private File libraries;
	// What the queue has to do.
	private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
	private final List<String> told = new ArrayList<>();
	private Runnable undo;
	private int held;
	private boolean shown = true;
	// The manifest goes once the copy is made.
	private boolean deletes;
	private AddingLibrary adding;

	@Before
	public void open() throws IOException {
		File at = folder.newFolder();
		disk = new ProjectOnDisk(at, "main.frag", SHADER,
				"shader-project.json", "{}");
		root = new File(at, "project");
		libraries = folder.newFolder();
		new File(libraries, "noise").mkdir();
		Files.write(new File(libraries, "noise/noise.glsl").toPath(),
				"float n;\n".getBytes(StandardCharsets.UTF_8));
		disk.project.load(main, ProjectStore.UNKNOWN, problem -> {
		});
		disk.settle();
		adding = new AddingLibrary(new AddingLibrary.Host() {
			@Override
			public void change(String key, Projects.Change change,
					FileTexts.Callback<ProjectStore.Change> done) {
				queue.add(() -> {
					ProjectStore.Change made = change.make(
							new DirectoryProjectFiles(root));
					if (deletes) {
						assertTrue(new File(root, "shader-project.json")
								.delete());
						deletes = false;
					}
					done.done(made);
				});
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
			public boolean shows(OpenProject project, ProjectPath file) {
				return shown;
			}

			@Override
			public void caret(int line, int column) {
				told.add("caret " + line + ":" + column);
			}

			@Override
			public void changed(String key) {
			}

			@Override
			public void tell(int message, Runnable action, Object... args) {
				told.add(message == R.string.library_added ? "added"
						: (message == R.string.library_not_undone
								? "not undone " : "cannot add ") + args[0]);
				undo = action != null ? action : undo;
			}
		});
	}

	private void add() {
		adding.add("key", disk.project, main, LibraryAdding.Source.bundled(
				new DirectoryProjectFiles(libraries), "noise"),
				new DirectoryProjectFiles(libraries), List.of());
	}

	private void run() {
		while (!queue.isEmpty()) {
			queue.remove().run();
			disk.settle();
		}
		disk.settle();
		assertEquals("holds left", 0, held);
	}

	private Document document(ProjectPath path) {
		return disk.project.document(path);
	}

	private boolean copied() {
		return new File(root, "lib/noise/noise.glsl").exists();
	}

	private static void type(Document document) {
		int end = document.text().length();
		document.replace(end, end, Text.of("x"));
	}

	@Test
	public void theLineGoesInAndOneUndoTakesAllBack() {
		add();
		run();
		assertEquals(List.of("caret 1:26", "added"), told);
		assertTrue(document(main).text().toString()
				.startsWith("#include <noise/noise.glsl>\n"));
		assertTrue(document(manifest).text().toString().contains("noise"));
		undo.run();
		run();
		assertEquals(SHADER, document(main).text().toString());
		assertEquals("{}", document(manifest).text().toString());
		assertFalse(copied());
	}

	@Test
	public void anEditInEitherDocumentKeepsAll() {
		add();
		run();
		for (ProjectPath edited : new ProjectPath[]{main, manifest}) {
			type(document(edited));
			undo.run();
			run();
			assertEquals("not undone " + edited, told.get(told.size() - 1));
			assertTrue(copied());
			assertTrue(document(main).text().toString().contains("noise"));
			assertTrue(document(manifest).text().toString()
					.contains("noise"));
			document(edited).undo();
		}
	}

	@Test
	public void aFileClosedWhileCopyingLeavesNothing() {
		add();
		shown = false;
		run();
		assertEquals(List.of(), told);
		assertEquals(SHADER, document(main).text().toString());
		assertEquals("{}", document(manifest).text().toString());
		assertFalse(copied());
	}

	@Test
	public void aManifestThatCannotBeLoadedLeavesNothing() {
		deletes = true;
		add();
		run();
		assertEquals(1, told.size());
		assertTrue(told.get(0), told.get(0).startsWith("cannot add noise"));
		assertEquals(SHADER, document(main).text().toString());
		assertFalse(copied());
	}

	@Test
	public void anIncludeThereIsFoundByItsLine() {
		String line = "#include <a/a.glsl>";
		assertEquals(-1, AddingLibrary.find(Text.of("// " + line), line));
		assertEquals(5, AddingLibrary.find(Text.of("x;\n  " + line), line));
		assertEquals(-1, AddingLibrary.find(Text.EMPTY, line));
	}
}
