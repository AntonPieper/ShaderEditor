package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
	// What happens while the files are copied.
	private Runnable meanwhile = () -> {
	};
	private AddingLibrary adding;

	@Before
	public void open() throws IOException {
		open(Long.MAX_VALUE);
	}

	// The documents besides the shown one may take budget bytes.
	private void open(long budget) throws IOException {
		File at = folder.newFolder();
		disk = new ProjectOnDisk(at, budget, "main.frag", SHADER,
				"shader-project.json", "{}", "other.glsl", "float o;\n");
		root = new File(at, "project");
		libraries = folder.newFolder();
		new File(libraries, "noise").mkdir();
		Files.write(new File(libraries, "noise/noise.glsl").toPath(),
				"float n;\n".getBytes(StandardCharsets.UTF_8));
		// Shown at once, or the budget would drop it.
		disk.project.load(main, ProjectStore.UNKNOWN,
				problem -> disk.project.show(main));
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
					meanwhile.run();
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
						: message == R.string.library_was_there
								? "was there " + args[0]
						: message == R.string.library_not_undone
								? "not undone " + args[0] + " " + args[1]
						: message == R.string.library_line_stays
								? "line stays " + args[0] + " " + args[1]
						: "cannot add " + args[0]);
				undo = action != null ? action : undo;
			}
		});
	}

	private void add() {
		adding.add("key", disk.project, main, LibraryAdding.Source.bundled(
				new DirectoryProjectFiles(libraries), "noise"),
				List.of("noise.glsl"));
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
			assertEquals("not undone noise " + edited, told.get(told.size() - 1));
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
		assertEquals(List.of("cannot add noise"), told);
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

	private Document loaded(ProjectPath path) {
		disk.project.load(path, ProjectStore.UNKNOWN, problem -> {
		});
		disk.settle();
		return document(path);
	}

	@Test
	public void textTypedInTheManifestDuringTheCopyStays() {
		Document document = loaded(manifest);
		meanwhile = () -> document.replace(1, 1,
				Text.of("\"entry\": \"main.frag\""));
		add();
		run();
		String text = document.text().toString();
		assertTrue(text, text.contains("\"entry\": \"main.frag\"") &&
				text.contains("\"noise\""));
	}

	@Test
	public void aManifestBrokenDuringTheCopyStaysAndNothingIsAdded() {
		Document document = loaded(manifest);
		meanwhile = () -> {
			document.replace(0, 2, Text.of("{\"libraries\": []}"));
			meanwhile = () -> {
			};
		};
		add();
		run();
		assertEquals(List.of("cannot add noise"), told);
		assertEquals("{\"libraries\": []}", document.text().toString());
		assertFalse(copied());
	}

	@Test
	public void undoAfterTheProjectClosedKeepsAll() {
		add();
		run();
		disk.project.close();
		disk.settle();
		undo.run();
		run();
		assertTrue(told.toString(),
				told.get(told.size() - 1).startsWith("not undone "));
		assertTrue(copied());
	}

	@Test
	public void undoAfterTheManifestLeftMemoryKeepsAll() throws IOException {
		open(1);
		add();
		run();
		assertEquals(List.of("caret 1:26", "added"), told);
		disk.project.save(true, outcomes -> {
		});
		disk.settle();
		loaded(ProjectPath.of("other.glsl"));
		assertNull("left memory", document(manifest));
		undo.run();
		run();
		assertEquals("not undone noise shader-project.json",
				told.get(told.size() - 1));
		assertTrue(copied());
		assertTrue(document(main).text().toString().contains("noise"));
	}

	@Test
	public void aSecondUndoSaysNothing() {
		add();
		run();
		undo.run();
		undo.run();
		run();
		undo.run();
		run();
		assertEquals(List.of("caret 1:26", "added"), told);
		assertFalse(copied());
	}

	@Test
	public void aCommentedIncludeIsNoInclude() {
		String line = "#include <a/a.glsl>";
		assertEquals(-1, AddingLibrary.find(Text.of("/*\n" + line + "\n*/"),
				line));
	}

	// The text of the file after adding with the caret where "|" stands,
	// at the end where none does.
	private String after(String text) {
		Document document = document(main);
		int caret = text.indexOf('|');
		document.replace(0, document.text().length(),
				Text.of(text.replace("|", "")));
		caret = caret < 0 ? document.text().length() : caret;
		document.select(caret, caret);
		add();
		run();
		return document.text().toString();
	}

	@Test
	public void theLibraryGoesWhereItsIncludeIsBeingTyped() {
		assertEquals("// a\n#include <noise/noise.glsl>\n" + SHADER,
				after("// a\n#include <no|\n" + SHADER));
		undo.run();
		run();
		assertEquals("// a\n#include <no\n" + SHADER,
				document(main).text().toString());
	}

	@Test
	public void aCommentBehindTheTypedIncludeStays() {
		assertEquals("#include <noise/noise.glsl> // why\n" + SHADER,
				after("#include <| // why\n" + SHADER));
	}

	@Test
	public void aCommentThatGoesOnBelowStaysOne() {
		assertEquals("#include <noise/noise.glsl> /* one\ntwo */\n" + SHADER,
				after("#include <| /* one\ntwo */\n" + SHADER));
	}

	@Test
	public void anOpenIncludeAwayFromTheCaretIsLeft() {
		String text = after("#include <mine/lights.glsl\n" + SHADER);
		assertTrue(text, text.contains("#include <mine/lights.glsl\n") &&
				text.contains("#include <noise/noise.glsl>\n"));
	}

	@Test
	public void theTypedIncludeGoesWhereTheLibraryIsIncludedAlready() {
		assertEquals("#include <noise/noise.glsl>\n\n" + SHADER,
				after("#include <noise/noise.glsl>\n#include <|\n" + SHADER));
	}

	@Test
	public void aCopyThatIsThereIsSaidToHaveStayed() {
		add();
		run();
		told.clear();
		add();
		run();
		assertEquals(List.of("caret 1:26", "was there lib/noise"), told);
	}

	@Test
	public void anIncludeThereIsFoundByItsLine() {
		String line = "#include <a/a.glsl>";
		assertEquals(-1, AddingLibrary.find(Text.of("// " + line), line));
		assertEquals(5, AddingLibrary.find(Text.of("x;\n  " + line), line));
		assertEquals(-1, AddingLibrary.find(Text.EMPTY, line));
	}
}
