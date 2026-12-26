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
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.ToLibrary;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.MicrophoneNotes;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// A shader in no project moves into a folder of its own to take a library.
public class MoveAndAddTest {
	private static final String SHADER = "void main() {}\n";
	private static final String ADDED = "#include <noise/noise.glsl>\n";

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
	private final List<String> told = new ArrayList<>();
	private ProjectOnDisk disk;
	private File root;
	private File libraries;
	private Runnable undo;
	private int held;
	private boolean shown = true;
	private Set<ProjectPath> unsaved = Set.of();
	private AddingLibrary adding;

	@Before
	public void libraries() throws IOException {
		libraries = folder.newFolder();
		new File(libraries, "noise").mkdir();
		write(new File(libraries, "noise/noise.glsl"), "float n;\n");
	}

	// files: paths and texts in turn; the first is shown.
	private ProjectPath open(String... files) throws IOException {
		File at = folder.newFolder();
		disk = new ProjectOnDisk(at, files);
		root = new File(at, "project");
		ProjectPath first = ProjectPath.of(files[0]);
		disk.project.load(first, ProjectStore.UNKNOWN,
				problem -> disk.project.show(first));
		disk.settle();
		adding = adding();
		return first;
	}

	private AddingLibrary adding() {
		return new AddingLibrary(new AddingLibrary.Host() {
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
			public boolean shows(OpenProject project, ProjectPath file) {
				return shown;
			}

			@Override
			public void caret(int line, int column) {
			}

			@Override
			public void unsaved(String key,
					FileTexts.Callback<Set<ProjectPath>> done) {
				done.done(unsaved);
			}

			@Override
			public void changed(String key) {
			}

			@Override
			public void tell(int message, Runnable action, Object... args) {
				told.add((message == R.string.library_added_moved ? "moved"
						: message == R.string.library_not_undone ? "not undone"
						: message == R.string.library_cannot_add ? "cannot add"
						: "other") + " " + Arrays.asList(args));
				undo = action != null ? action : undo;
			}
		});
	}

	private ProjectStore store() {
		return new DirectoryProjectFiles(root);
	}

	private LibraryAdding.Source noise() {
		return LibraryAdding.Source.bundled(
				new DirectoryProjectFiles(libraries), "noise");
	}

	// As the sheet's button does: looked at, then moved and added.
	private void tap(ProjectPath file) throws LibraryAdding.Refused {
		LibraryAdding.Look look = LibraryAdding.look(store(), file,
				manifest -> null, noise());
		adding.add("key", disk.project, file, look.home(), noise(),
				List.of(look.entry()), null);
	}

	private void run() {
		disk.settle();
		while (!queue.isEmpty()) {
			queue.remove().run();
			disk.settle();
		}
	}

	private void undo() {
		undo.run();
		run();
	}

	private static void write(File file, String text) throws IOException {
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private String text(String path) {
		return disk.project.document(ProjectPath.of(path)).text().toString();
	}

	private boolean there(String path) {
		return new File(root, path).exists();
	}

	private String[] names(String path) {
		String[] names = new File(root, path).list();
		Arrays.sort(names);
		return names;
	}

	private void type(String path, String typed) {
		Document document = disk.project.document(ProjectPath.of(path));
		document.replace(0, 0, Text.of(typed));
	}

	@Test
	public void theShaderMovesTakesTheLibraryAndOneUndoBringsItBack()
			throws Exception {
		tap(open("One.frag", SHADER));
		run();
		assertEquals(List.of("moved [noise, One.frag, One]"), told);
		assertEquals(ADDED + SHADER, text("One/main.frag"));
		assertFalse(there("One.frag"));
		assertTrue(there("One/lib/noise/noise.glsl"));
		assertTrue(there("One/shader-project.json"));
		assertEquals(0, held);

		undo();
		assertEquals(SHADER, text("One.frag"));
		assertEquals(SHADER, disk.stored("One.frag"));
		assertFalse(there("One"));
	}

	// Beside it in the same storage: the manifest says where it is.
	@Test
	public void functionsGoToALibraryBesideTheShader() throws Exception {
		String glow = "float glow(vec2 p) { return p.x; }";
		String shader = "#include \"a.glsl\"\n" + glow + "\n" + SHADER;
		ProjectPath one = open("One.frag", shader, "a.glsl", "float a;\n");
		ToLibrary cut = ToLibrary.of(shader, shader.indexOf('{'),
				shader.indexOf('}'));
		LibraryAdding.Own own = new LibraryAdding.Own(new LibraryAdding.Source(
				store(), ProjectPath.of("glow"), "glow", null, true, Set.of()),
				cut.file("glow"), cut.main("glow"));
		// It names another file: no shader of one file, no picture.
		assertNull(cut.main("glow"));
		adding.add("key", disk.project, one, LibraryAdding.home(store(), one,
				"glow"), own.source(), List.of(own.file()),
				new AddingLibrary.Made("key", own, cut,
						disk.project.document(one)));
		run();
		assertEquals("#include \"../a.glsl\"\n#include <glow/glow.glsl>\n" +
				SHADER, text("One/main.frag"));
		assertTrue(there("glow/glow.glsl"));
		assertTrue(there("One/lib/glow/glow.glsl"));
		assertTrue(disk.stored("One/shader-project.json"),
				disk.stored("One/shader-project.json")
						.contains("\"glow\": \"../glow\""));

		undo();
		assertEquals(shader, text("One.frag"));
		assertEquals(List.of("One.frag", "a.glsl"),
				Arrays.asList(names("")));
	}

	// Notes on a shader in no project: it moves, and its line reads the
	// pass from there.
	@Test
	public void notesTakeALoneShaderIntoItsFolder() throws Exception {
		ProjectPath one = open("One.frag", SHADER, "two.frag", SHADER);
		File bundled = new File("src/debug/assets/libraries");
		LibraryAdding.Source source = LibraryAdding.Source.bundled(
				new DirectoryProjectFiles(bundled.isDirectory() ? bundled
						: new File("app", bundled.getPath())), "spectrum");
		LibraryAdding.Look look = LibraryAdding.look(store(), one,
				manifest -> null, source);
		String statement = MicrophoneNotes.notes("microphone");
		adding.addInput("key", disk.project, one, look.home(), source,
				MicrophoneNotes.asked(statement), statement);
		run();
		assertEquals("moved", told.get(told.size() - 1).split(" ")[0]);
		assertTrue(text("One/main.frag").contains(
				"#pragma se input \"lib/spectrum/notes.frag\""));
		assertTrue(there("One/lib/fft/fft.glsl"));
		undo();
		assertEquals(SHADER, text("One.frag"));
		assertFalse(there("One"));
	}

	@Test
	public void alreadyAloneInItsFolderNothingMoves() throws Exception {
		tap(open("Sunset/Sunset.frag", SHADER, "Sunset/Sunset.vert",
				"void main() {}\n"));
		run();
		assertEquals(ADDED + SHADER, text("Sunset/Sunset.frag"));
		assertEquals(List.of("Sunset.frag", "Sunset.vert", "lib",
				"shader-project.json"), Arrays.asList(names("Sunset")));
		assertTrue(disk.stored("Sunset/shader-project.json")
				.contains("\"entry\": \"Sunset.frag\""));
		undo();
		assertEquals(SHADER, text("Sunset/Sunset.frag"));
		assertEquals(List.of("Sunset.frag", "Sunset.vert"),
				Arrays.asList(names("Sunset")));
	}

	@Test
	public void aTakenNameGetsTheNextOneInAnyCase() throws Exception {
		tap(open("one.frag", SHADER, "One/other.txt", "x", "one 2", "x"));
		run();
		assertTrue(there("one 3/main.frag"));
		assertEquals("x", disk.stored("One/other.txt"));
		undo();
		assertTrue(there("one.frag"));
		assertFalse(there("one 3"));
	}

	@Test
	public void namesWithDotsSpacesAndEmojiKeepThem() throws Exception {
		for (String name : new String[]{"a.b", "my shader", "\uD83C\uDF05",
				"lib"}) {
			tap(open(name + ".frag", SHADER));
			run();
			String at = name.equals("lib") ? "lib 2" : name;
			assertEquals(name, ADDED + SHADER, text(at + "/main.frag"));
			undo();
			assertEquals(name, SHADER, text(name + ".frag"));
		}
	}

	@Test
	public void inASubfolderTheOthersStay() throws Exception {
		tap(open("Water/One.frag", SHADER, "Water/Two.frag", SHADER));
		run();
		assertEquals(ADDED + SHADER, text("Water/One/main.frag"));
		assertEquals(List.of("One", "Two.frag"), Arrays.asList(
				names("Water")));
		undo();
		assertEquals(List.of("One.frag", "Two.frag"), Arrays.asList(
				names("Water")));
	}

	@Test
	public void linesAreWrittenAsMoveWritesThem() throws Exception {
		String shader = "#include \"common.glsl\"\n" + SHADER;
		tap(open("One.frag", shader, "common.glsl", "float c;\n"));
		run();
		assertTrue(text("One/main.frag"),
				text("One/main.frag").contains("\"../common.glsl\""));
		undo();
		assertEquals(shader, text("One.frag"));
	}

	@Test
	public void theVertexShaderGoesAlong() throws Exception {
		tap(open("One.frag", SHADER, "One.vert", SHADER));
		run();
		assertTrue(there("One/main.frag"));
		assertTrue(there("One/main.vert"));
		assertFalse(there("One.vert"));
		undo();
		assertEquals(List.of("One.frag", "One.vert"),
				Arrays.asList(names("")));
	}

	@Test
	public void aShaderThatIncludesItStopsTheMoveAndIsNamed()
			throws Exception {
		tap(open("One.frag", SHADER, "Two.frag",
				"#include \"One.frag\"\n"));
		run();
		assertEquals(List.of(
				"cannot add [noise, Two.frag includes One.frag]"), told);
		assertEquals(List.of("One.frag", "Two.frag"),
				Arrays.asList(names("")));
		assertEquals(0, held);
	}

	@Test
	public void aFailureAfterTheMoveMovesBack() throws Exception {
		ProjectPath one = open("One.frag", SHADER, "One.vert", SHADER);
		tap(one);
		assertTrue(new File(libraries, "noise/noise.glsl").delete());
		assertTrue(new File(libraries, "noise").delete());
		run();
		assertTrue(told.toString(), told.get(0).startsWith("cannot add"));
		assertEquals(List.of("One.frag", "One.vert"),
				Arrays.asList(names("")));
		assertEquals(SHADER, text("One.frag"));
		assertEquals(0, held);
	}

	@Test
	public void closedMeanwhileNothingStays() throws Exception {
		tap(open("One.frag", SHADER));
		shown = false;
		run();
		assertEquals(List.of("One.frag"), Arrays.asList(names("")));
		assertEquals(0, held);
	}

	@Test
	public void aSecondTapDoesNothing() throws Exception {
		ProjectPath one = open("One.frag", SHADER);
		LibraryAdding.Look look = LibraryAdding.look(store(), one,
				manifest -> null, noise());
		for (int i = 0; i < 2; ++i) {
			adding.add("key", disk.project, one, look.home(), noise(),
					List.of(look.entry()), null);
		}
		run();
		assertEquals(List.of("moved [noise, One.frag, One]"), told);
		assertEquals(ADDED + SHADER, text("One/main.frag"));
		assertEquals(0, held);
	}

	@Test
	public void theAppEndingBetweenMoveAndAddLeavesAShaderInItsFolder()
			throws Exception {
		tap(open("One.frag", SHADER));
		disk.settle();
		// The add waits on the queue, and the process goes.
		queue.clear();
		disk.restart();
		assertEquals(SHADER, disk.stored("One/main.frag"));
		assertEquals(List.of("One"), Arrays.asList(names("")));
		// The next tap finds a project.
		assertNull(LibraryAdding.look(store(),
				ProjectPath.of("One/main.frag"), manifest -> null, noise())
				.home());
	}

	@Test
	public void unsavedTextGoesAlongAndBack() throws Exception {
		ProjectPath one = open("One.frag", SHADER);
		type("One.frag", "// unsaved\n");
		tap(one);
		run();
		assertEquals(ADDED + "// unsaved\n" + SHADER,
				text("One/main.frag"));
		assertEquals(SHADER, disk.stored("One/main.frag"));
		undo();
		assertEquals("// unsaved\n" + SHADER, text("One.frag"));
		assertEquals(SHADER, disk.stored("One.frag"));
	}

	@Test
	public void aShaderOf16MiBMoves() throws Exception {
		char[] line = new char[1023];
		Arrays.fill(line, '/');
		StringBuilder big = new StringBuilder(SHADER);
		while (big.length() + 1024 <= Document.MAX_BYTES) {
			big.append(line).append('\n');
		}
		tap(open("One.frag", big.toString()));
		run();
		assertEquals(ADDED.length() + big.length(), disk.project.document(
				ProjectPath.of("One/main.frag")).text().length());
		undo();
		assertEquals(big.toString(), disk.stored("One.frag"));
	}

	@Test
	public void changedSinceUndoKeepsAllAndSaysWhat() throws Exception {
		tap(open("One.frag", SHADER));
		run();
		type("One/main.frag", " ");
		undo();
		assertEquals("not undone [noise, One/main.frag]",
				told.get(told.size() - 1));
		assertTrue(there("One/lib/noise/noise.glsl"));
	}

	// Undo could not reach the move's own change below what was typed.
	@Test
	public void typedBetweenMoveAndAddUndoKeepsAll() throws Exception {
		tap(open("One.frag", "#include \"common.glsl\"\n" + SHADER,
				"common.glsl", "float c;\n"));
		disk.settle();
		type("One/main.frag", " ");
		run();
		undo();
		assertEquals("not undone [noise, One/main.frag]",
				told.get(told.size() - 1));
		assertTrue(there("One/lib/noise/noise.glsl"));
	}

	@Test
	public void anOldNameTakenSinceUndoKeepsAll() throws Exception {
		tap(open("One.frag", SHADER));
		run();
		write(new File(root, "One.frag"), "new\n");
		undo();
		assertEquals("not undone [noise, One.frag]",
				told.get(told.size() - 1));
		assertTrue(there("One/lib/noise/noise.glsl"));
		assertEquals("new\n", disk.stored("One.frag"));
	}
}
