package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.ToLibrary;
import de.markusfisch.android.shadereditor.fragment.UniformMicrophonePageFragment;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.SourceAssembly;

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
	private final List<String> chosen = new ArrayList<>();
	private Runnable undo;
	private String why;
	private int held;
	private boolean shown = true;
	// The manifest goes once the copy is made.
	private boolean deletes;
	// What happens while the files are copied.
	private Runnable meanwhile = () -> {
	};
	private Set<ProjectPath> unsaved = Set.of();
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
							disk.updating(new DirectoryProjectFiles(root),
									false));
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
			public void constantsMoved(String key, ProjectPath from,
					ProjectPath to, List<String> constants) {
				chosen.add(from + " to " + to + " " + constants);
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
				told.add(message == R.string.library_added ? "added"
						: message == R.string.library_was_there
								? "was there " + args[0]
						: message == R.string.library_there_used
								? "used " + args[0] + " in " + args[1]
						: message == R.string.library_added_moved
								? "added and moved " + args[1] + " to " + args[2]
						: message == R.string.library_not_undone
								? "not undone " + args[0] + " " +
							((Said) args[1]).english()
						: message == R.string.to_library_done
								? "moved " + args[0] + " to " + args[1]
						: message == R.string.to_file_done
								? "moved to " + args[0]
						: message == R.string.to_file_kept
								? "file kept " + args[0]
						: message == R.string.to_library_kept
								? "kept " + args[0]
						: "cannot add " + args[0]);
				why = message == R.string.library_cannot_add
						? args[1].toString() : why;
				undo = action != null ? action : undo;
			}
		});
	}

	private void add() {
		adding.add("key", disk.project, main, null,
				LibraryAdding.Source.bundled(
				new DirectoryProjectFiles(libraries), "noise"),
				List.of("noise.glsl"), null);
	}

	private void run() {
		disk.settle();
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

	// The line was deleted and the library is chosen again.
	@Test
	public void aLineThatIsPutBackIsNotCalledUnchanged() {
		add();
		run();
		Document document = document(main);
		document.replace(0, document.text().length(), Text.of(SHADER));
		add();
		run();
		assertTrue(document.text().toString()
				.startsWith("#include <noise/noise.glsl>\n"));
		assertEquals("used lib/noise in main.frag",
				told.get(told.size() - 1));
	}

	// Another app named something else meanwhile: not written over.
	@Test
	public void aManifestChangedMeanwhileIsNotWrittenOver()
			throws IOException {
		meanwhile = () -> {
			meanwhile = () -> {
			};
			disk.write("shader-project.json",
					"{\"libraries\": {\"noise\": \"zoe/noise@9\"}}\n");
		};
		add();
		run();
		assertTrue(told.toString(), told.contains("cannot add noise"));
		assertTrue(disk.stored("shader-project.json").contains("zoe/noise@9"));
		assertFalse(copied());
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

	private void addPass(String... chosen) throws IOException {
		Files.write(new File(libraries, "noise/soft.frag").toPath(),
				"void main() {}\n".getBytes(StandardCharsets.UTF_8));
		adding.add("key", disk.project, main, null,
				LibraryAdding.Source.bundled(
						new DirectoryProjectFiles(libraries), "noise"),
				List.of(chosen), null);
		run();
	}

	// Its paths start at the file it becomes, not where the app keeps it.
	@Test
	public void aPassForATextOfAnUpdateIsReadFromTheLibrarysFolder()
			throws Exception {
		ProjectPath copy = ProjectPath.of("lib/glow");
		ProjectPath waits = ProjectPath.of(HalfUpdate.folder(copy) +
				"/bright.frag");
		assertTrue(new File(root, copy.toString()).mkdirs());
		disk.write(copy + "/bright.frag", "// mine\n" + SHADER);
		disk.write("shader-project.json",
				"{\"libraries\": {\"glow\": \"mira/glow@1\"}}");
		disk.restart();
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		LibraryUpdate.Compared compared = LibraryUpdate.comparePublished(
				disk.project.files(), texts[0], copy, "mira/glow@1",
				glow(2), glow(1), null, 0, "%s old");
		compared.half().write(disk.project.files(),
				compared.take().clashes());
		disk.project.load(waits, ProjectStore.UNKNOWN,
				problem -> disk.project.show(waits));
		disk.settle();
		Files.write(new File(libraries, "noise/soft.frag").toPath(),
				SHADER.getBytes(StandardCharsets.UTF_8));
		adding.add("key", disk.project, waits, null,
				LibraryAdding.Source.bundled(
						new DirectoryProjectFiles(libraries), "noise"),
				List.of("soft.frag"), null);
		run();
		assertTrue(document(waits).text().toString().contains(
				"#pragma se input \"../noise/soft.frag\"\n"));
		assertEquals("// mine\n" + SHADER, disk.stored(
				copy + "/bright.frag"));
	}

	// The folder's button says "Continue update" then, not "Look for an
	// update".
	@Test
	public void aCopyWhoseUpdateWaitsNamesTheButtonThatStandsThere()
			throws Exception {
		ProjectPath copy = ProjectPath.of("lib/glow");
		assertTrue(new File(root, copy.toString()).mkdirs());
		disk.write(copy + "/bright.frag", "// mine\n" + SHADER);
		disk.write("shader-project.json",
				"{\"libraries\": {\"glow\": \"mira/glow@1\"}}");
		disk.restart();
		disk.project.load(main, ProjectStore.UNKNOWN,
				problem -> disk.project.show(main));
		disk.settle();
		add(glow(2), "glow.glsl");
		assertTrue(why, why.contains("Look for an update"));
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		ProjectStore files = disk.updating(new DirectoryProjectFiles(root),
				false);
		LibraryUpdate.Compared compared = LibraryUpdate.comparePublished(
				files, texts[0], copy, "mira/glow@1",
				glow(2), glow(1), null, 0, "%s old");
		compared.half().write(files, compared.take().clashes());
		add(glow(2), "glow.glsl");
		assertTrue(why, why.contains("Continue update"));
		assertFalse(why, why.contains("Look for an update"));
	}

	// An update cut off while it was written has its log only, and the
	// folder's button goes on with it.
	@Test
	public void aCopyWhoseUpdateWasCutOffNamesTheButtonThatStandsThere()
			throws Exception {
		ProjectPath copy = ProjectPath.of("lib/glow");
		assertTrue(new File(root, copy.toString()).mkdirs());
		disk.write(copy + "/bright.frag", "// mine\n" + SHADER);
		disk.write("shader-project.json",
				"{\"libraries\": {\"glow\": \"mira/glow@1\"}}");
		disk.restart();
		disk.project.load(main, ProjectStore.UNKNOWN,
				problem -> disk.project.show(main));
		disk.settle();
		ReflectionHelpers.callInstanceMethod(disk.updating(
				new DirectoryProjectFiles(root), false).updates(), "write",
				ClassParameter.from(ProjectPath.class, copy),
				ClassParameter.from(String.class, "log"),
				ClassParameter.from(byte[].class, new byte[]{1}));
		add(glow(2), "glow.glsl");
		assertTrue(why, why.contains("Continue update"));
	}

	private void add(LibraryAdding.Source source, String chosen) {
		adding.add("key", disk.project, main, null, source, List.of(chosen),
				null);
		run();
	}

	private LibraryAdding.Source glow(int version) throws IOException {
		File site = folder.newFolder();
		assertTrue(new File(site, "glow").mkdir());
		Files.write(new File(site, "glow/glow.glsl").toPath(),
				"float glow;\n".getBytes(StandardCharsets.UTF_8));
		Files.write(new File(site, "glow/bright.frag").toPath(), ("// " +
				version + "\n" + SHADER).getBytes(StandardCharsets.UTF_8));
		return new LibraryAdding.Source(new DirectoryProjectFiles(site),
				ProjectPath.of("glow"), "glow", "mira/glow@" + version, false,
				Set.of());
	}

	private static final String READ = "#pragma se input " +
			"\"lib/noise/soft.frag\"\nuniform sampler2D soft;";

	@Test
	public void aPassChosenIsReadNotIncludedAndUndoTakesItBack()
			throws IOException {
		addPass("noise.glsl", "soft.frag");
		String text = document(main).text().toString();
		assertTrue(text, text.contains("#include <noise/noise.glsl>\n"));
		assertTrue(text, text.contains(READ));
		assertFalse(text, text.contains("#include <noise/soft.frag>"));
		assertTrue(new File(root, "lib/noise/soft.frag").exists());
		// Chosen again, it is there.
		addPass("noise.glsl", "soft.frag");
		assertEquals(text, document(main).text().toString());
		assertEquals("was there lib/noise", told.get(told.size() - 1));
		undo.run();
		run();
		assertEquals(SHADER, document(main).text().toString());
		assertFalse(copied());
	}

	@Test
	public void aPassThatIsReadAgainIsNotCalledUnchanged() throws IOException {
		addPass("soft.frag");
		Document document = document(main);
		document.replace(0, document.text().length(), Text.of(SHADER));
		addPass("soft.frag");
		assertTrue(document.text().toString().contains(READ));
		assertEquals("used lib/noise in main.frag",
				told.get(told.size() - 1));
	}

	@Test
	public void aPassAloneTakesTheIncludeBeingTypedAway() throws IOException {
		Document document = document(main);
		document.replace(0, 0, Text.of("#include <no\n"));
		document.select(12, 12);
		addPass("soft.frag");
		String text = document.text().toString();
		assertTrue(text, text.contains(READ));
		assertFalse(text, text.contains("#include"));
		undo.run();
		run();
		assertEquals("#include <no\n" + SHADER, document.text().toString());
		assertFalse(copied());
	}

	@Test
	public void aChangedCopyWithoutThePassStaysAndNothingIsWritten()
			throws IOException {
		add();
		run();
		Files.write(new File(root, "lib/noise/noise.glsl").toPath(),
				"float mine;\n".getBytes(StandardCharsets.UTF_8));
		String text = document(main).text().toString();
		addPass("soft.frag");
		assertEquals("cannot add noise", told.get(told.size() - 1));
		assertTrue(why, why.contains("lib/noise/soft.frag is not there"));
		assertEquals(text, document(main).text().toString());
	}

	@Test
	public void anEditInEitherDocumentKeepsAll() {
		add();
		run();
		for (ProjectPath edited : new ProjectPath[]{main, manifest}) {
			type(document(edited));
			undo.run();
			run();
			assertEquals("not undone noise " + edited + " was changed since",
					told.get(told.size() - 1));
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

	// The bundled libraries, as the app has them.
	private static File bundled() {
		File at = new File("src/debug/assets/libraries");
		return at.isDirectory() ? at : new File("app/src/debug/assets/libraries");
	}

	private void notes(ProjectPath file, String pass) {
		LibraryAdding.Home home;
		try {
			home = LibraryAdding.home(new DirectoryProjectFiles(root), file,
					"spectrum");
		} catch (LibraryAdding.Refused e) {
			throw new AssertionError(e);
		}
		adding.add("key", disk.project, file, home,
				LibraryAdding.Source.bundled(
						new DirectoryProjectFiles(bundled()), "spectrum"),
				List.of(pass), null);
	}

	// The files as the app builds them: what the editor holds, else the disk.
	private ProjectFiles edited() {
		ProjectFiles there = new DirectoryProjectFiles(root);
		return path -> {
			Document document = document(path);
			if (document == null) {
				return there.read(path);
			}
			byte[] bytes = document.text().toString()
					.getBytes(StandardCharsets.UTF_8);
			return new ProjectFiles.Content(bytes,
					ProjectFiles.revision(bytes));
		};
	}

	// The project with its lines builds, without a word of warning.
	private void builds(ProjectPath entry) {
		Preparation preparation = Preparation.prepare(edited(), entry,
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), preparation.diagnostics());
		assertNotNull(preparation.plan());
	}

	@Test
	public void notesAddsTheLibrariesAndOneUndoTakesAllBack() {
		notes(main, "notes.frag");
		run();
		assertEquals("added", told.get(told.size() - 1));
		String text = document(main).text().toString();
		assertTrue(text, text.contains(
				"#pragma se input \"lib/spectrum/notes.frag\"\n" +
						"uniform sampler2D notes;"));
		assertTrue(new File(root, "lib/spectrum/fft.frag").isFile());
		assertTrue(new File(root, "lib/fft/fft.glsl").isFile());
		assertFalse(new File(root, "lib/spectrum/main.frag").exists());
		assertTrue(document(manifest).text().toString()
				.contains("shadereditor/fft@3"));
		builds(main);
		undo.run();
		run();
		assertEquals(SHADER, document(main).text().toString());
		assertEquals("{}", document(manifest).text().toString());
		assertFalse(new File(root, "lib/spectrum/fft.frag").exists());
	}

	@Test
	public void theNotesOfTheShadersOwnSoundBuild() throws IOException {
		put("Song.frag", "void main() {}\n");
		Document document = document(main);
		document.replace(0, document.text().length(), Text.of(
				"#pragma se sound \"Song.frag\"\nvoid main() {}\n"));
		notes(main, "notes-sound.frag");
		run();
		builds(main);
	}

	@Test
	public void notesAskedAgainAreThere() {
		notes(main, "notes.frag");
		run();
		String text = document(main).text().toString();
		notes(main, "notes.frag");
		run();
		assertEquals(text, document(main).text().toString());
		assertEquals("was there lib/spectrum", told.get(told.size() - 1));
		// The notes of the sound are another pass of the same library.
		notes(main, "notes-sound.frag");
		run();
		assertTrue(document(main).text().toString()
				.contains("lib/spectrum/notes-sound.frag"));
	}

	// Its lines read the folder by its name: an update helps, no renaming.
	@Test
	public void aPassAnOlderCopyLacksComesWithItsUpdate() throws IOException {
		notes(main, "notes.frag");
		run();
		assertTrue(new File(root, "lib/spectrum/notes-playback.frag")
				.delete());
		Document names = document(manifest);
		names.replace(0, names.text().length(), Text.of(names.text().toString()
				.replace("spectrum@6", "spectrum@5")));
		String before = document(main).text().toString();
		notes(main, "notes-playback.frag");
		run();
		assertTrue(why, why.contains("Look for an update"));
		assertTrue(why, why.contains("version 5"));
		assertFalse(why, why.contains("rename"));
		assertEquals(before, document(main).text().toString());
		// To a changed copy of the newest, an update brings nothing.
		Files.write(new File(root, "lib/spectrum/notes.frag").toPath(),
				"float mine;\n".getBytes(StandardCharsets.UTF_8));
		names.replace(0, names.text().length(), Text.of(names.text().toString()
				.replace("spectrum@5", "spectrum@6")));
		notes(main, "notes-playback.frag");
		run();
		assertTrue(why, why.contains("rename"));
	}

	// What the page of each source adds, one after the other.
	@Test
	public void theNotesOfEverySourceStandSideBySide() throws IOException {
		put("Song.frag", "void main() {}\n");
		Document document = document(main);
		document.replace(0, document.text().length(), Text.of(
				"#pragma se sound \"Song.frag\"\nvoid main() {}\n"));
		String[][] sources = {{"microphoneSamples", "notes"},
				{"playbackSamples", "notes-playback"}, {"soundSamples", "notes-sound"}};
		for (String[] source : sources) {
			String pass = source[1] + ".frag";
			assertEquals(LibraryAdding.pass("spectrum", pass),
					UniformMicrophonePageFragment.notes(source[0]));
			notes(main, pass);
			run();
			builds(main);
		}
		for (String[] source : sources) {
			assertTrue(document.text().toString().contains(
					"\"lib/spectrum/" + source[1] + ".frag\""));
		}
	}

	// What Notes wrote before the libraries stays and builds as it did.
	@Test
	public void theNotesOfBeforeStayBesideTheNewOnes() throws IOException {
		put("MicrophoneNotes.frag", "precision highp float;\n" +
				"#pragma se pass size=512x1\n" +
				"#pragma se input microphoneSamples filter=nearest\n" +
				"uniform highp sampler2D samples;\n" +
				"#include \"lib/spectrum.glsl\"\n" +
				"void main() {\ngl_FragColor = old(samples);\n}\n");
		put("lib/spectrum.glsl", "highp vec4 old(highp sampler2D s) {\n" +
				"return texture2D(s, vec2(0.0));\n}\n");
		String before = "#pragma se input \"MicrophoneNotes.frag\"\n" +
				"uniform sampler2D microphoneNotes;\nvoid main() {}\n";
		Document document = document(main);
		document.replace(0, document.text().length(), Text.of(before));
		builds(main);
		notes(main, "notes.frag");
		run();
		assertTrue(document.text().toString().contains("MicrophoneNotes.frag"));
		assertTrue(document.text().toString()
				.contains("lib/spectrum/notes.frag"));
		builds(main);
		assertTrue(new File(root, "lib/spectrum.glsl").isFile());
	}

	@Test
	public void notesOfAShaderInASubfolderReadsTheProjectsLib()
			throws IOException {
		put("deep/er.frag", SHADER);
		ProjectPath deep = ProjectPath.of("deep/er.frag");
		loaded(deep);
		notes(deep, "notes.frag");
		run();
		assertTrue(document(deep).text().toString()
				.contains("\"../lib/spectrum/notes.frag\""));
		builds(deep);
	}

	@Test
	public void notesInA100AndA300ShaderBuild() {
		for (String version : new String[]{"", "#version 300 es\n"}) {
			Document document = document(main);
			document.replace(0, document.text().length(), Text.of(version +
					"precision mediump float;\n" +
					"void main() {}\n"));
			notes(main, "notes.frag");
			run();
			builds(main);
			assertTrue(document.text().toString().startsWith(version));
		}
	}

	// What GLSL ES 1.00 has not, of what a library may say.
	private static final Pattern NEW = Pattern.compile("%|<<|>>|[^&]&[^&]|" +
			"[^|]\\|[^|]|\\d+u\\b|\\b(u?int\\s+\\w+\\[\\]|uint|uvec[234]|" +
			"[iu]sampler\\w+|texture|texelFetch|textureLod|textureSize|" +
			"fwidth|round|trunc|switch|isnan|isinf|(un)?pack[SUH]\\w+|" +
			"floatBitsTo\\w+|u?intBitsToFloat|out vec4 \\w+;)\\b");
	private static final Pattern DECLARED = Pattern.compile(
			"(?m)^\\w+ (\\w+)\\([^(){};]*\\);");

	private static List<String> program(Preparation preparation,
			ProjectPath entry) {
		for (RenderPlan.Program program : preparation.plan().programs()) {
			if (entry.equals(program.file())) {
				return program.lines();
			}
		}
		throw new AssertionError(entry + " is not built");
	}

	// What a program of files hands to the compiler, without what it skips.
	private static String compiled(ProjectFiles files, ProjectPath entry) {
		Preparation preparation = Preparation.prepare(files, entry,
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), preparation.diagnostics());
		// In one file, whose skipped lines are told.
		String whole = String.join("\n", program(preparation, entry));
		Preparation flat = Preparation.prepare(path -> path.equals(entry)
				? new ProjectFiles.Content(
						whole.getBytes(StandardCharsets.UTF_8), "")
				: files.read(path), entry, ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
		assertNotNull(whole, flat.plan());
		List<Integer> off = BuiltTrees.of(flat.plan(), null)
				.off(entry, 300);
		String[] lines = PreprocessorScan.code(whole).split("\n", -1);
		StringBuilder on = new StringBuilder();
		for (int i = 0; i < lines.length; ++i) {
			on.append(off.contains(i) || lines[i].startsWith("#") ? ""
					: lines[i]).append('\n');
		}
		return on.toString();
	}

	// What one gets who only taps Add, in the shader New makes: it builds,
	// also in a driver, as march's did not without a map().
	@Test
	public void theTickedFilesOfEveryBundledLibraryBuildInANewShader()
			throws IOException {
		String fresh = new String(Files.readAllBytes(new File(bundled(),
				"../../../main/res/raw/new_shader.glsl").toPath()),
				StandardCharsets.UTF_8);
		String fresh3 = "#version 300 es\nprecision highp float;\n" +
				"uniform vec2 resolution;\nout vec4 color;\n\n" +
				"void main() {\n\tcolor = vec4(1.0);\n}\n";
		for (String name : bundled().list((folder, file) ->
				new File(folder, file).isDirectory())) {
			for (String text : List.of(fresh, fresh3)) {
				open();
				Document document = document(main);
				document.replace(0, document.text().length(), Text.of(text));
				LibraryAdding.Source source = LibraryAdding.Source.bundled(
						new DirectoryProjectFiles(bundled()), name);
				List<String> ticked = new ArrayList<>();
				try {
					LibraryAdding.Look look = LibraryAdding.look(
							new DirectoryProjectFiles(root), main,
							path -> null, source);
					ticked.add(look.entry());
					for (LibraryAdding.Include one : look.files()) {
						// The sheet names what it has.
						assertTrue(name + "/" + one.file(),
								LibraryAdding.isPass(one.file()) ||
										!one.functions().isEmpty());
					}
				} catch (LibraryAdding.Refused e) {
					throw new AssertionError(name, e);
				}
				Runnable add = () -> {
					adding.add("key", disk.project, main, null, source, ticked,
							null);
					run();
				};
				add.run();
				builds(main);
				String code = compiled(edited(), main);
				assertTrue(code, code.contains("resolution"));
				Matcher declared = DECLARED.matcher(code);
				while (declared.find()) {
					assertTrue(name + " leaves " + declared.group(),
							Pattern.compile("\\b" + declared.group(1) +
									"\\([^(){};]*\\)\\s*\\{").matcher(code)
									.find());
				}
				Matcher unknown = NEW.matcher(code);
				assertFalse(name + " needs #version 300 es", text == fresh &&
						unknown.find());
				// Added again, nothing comes twice.
				String added = document.text().toString();
				add.run();
				assertEquals(added, document.text().toString());
				undo.run();
				run();
				assertEquals(text, document.text().toString());
			}
		}
	}

	private void leaves(String text) throws IOException {
		Files.write(new File(libraries, "noise/noise.glsl").toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	public void whatALibraryLeavesToWriteComesWithItsComment()
			throws IOException {
		leaves("float n;\n\n/// How far `p` is.\n// In metres.\n" +
				"highp float map(vec3 p,\n\tfloat t);\nvoid done();\n" +
				"float here(float x);\n// float no();\n" +
				"float here(float x) {\n\treturn map(vec3(x), x);\n}\n");
		add();
		run();
		assertEquals("#include <noise/noise.glsl>\n\nvoid done() {\n}\n\n" +
				"/// How far `p` is.\n// In metres.\n" +
				"highp float map(vec3 p,\n\tfloat t) {\n\treturn float(0);\n" +
				"}\n" + SHADER, document(main).text().toString());
	}

	@Test
	public void whatTheShaderHasIsNotWrittenAgain() throws IOException {
		leaves("float map(vec3 p);\n");
		Document document = document(main);
		String has = "float map(vec3 p) {\n\treturn p.x;\n}\n" + SHADER;
		document.replace(0, document.text().length(), Text.of(has));
		add();
		run();
		assertEquals("#include <noise/noise.glsl>\n" + has,
				document.text().toString());
	}

	private void put(String path, String text) throws IOException {
		File file = new File(root, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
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
		assertEquals("not undone noise shader-project.json was changed since",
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

	private static final String GLOW = "// Light.\n" +
			"float glow(vec2 p) {\n\treturn 1.0 / length(p);\n}";
	private static final String USES = "precision highp float;\n\n" + GLOW +
			"\n\nvoid main() {\n\tgl_FragColor = vec4(glow(gl_FragCoord.xy));\n}\n";

	// The function of USES, typed and not saved, goes to the library name.
	private void move(String name) {
		move(name, main, USES);
	}

	// Of the last "length" of text in the file at path.
	private void move(String name, ProjectPath path, String text) {
		Document document = document(path);
		document.replace(0, document.text().length(), Text.of(text));
		int at = text.lastIndexOf("length");
		ToLibrary cut = ToLibrary.of(text, at, at + 1);
		assertEquals(ToLibrary.Problem.NONE, cut.problem());
		LibraryAdding.Own own = new LibraryAdding.Own(new LibraryAdding.Source(
				new DirectoryProjectFiles(libraries), ProjectPath.of(name),
				name, null, false, Set.of()), cut.file(name), cut.main(name));
		adding.add("key", disk.project, path, null, own.source(),
				List.of(own.file()), new AddingLibrary.Made("mine", own, cut,
						document));
	}

	// Or the code would be nowhere once the process ends.
	@Test
	public void undoOfATextThatCannotBeKeptLeavesTheLibrary() {
		move("glow");
		run();
		disk.project.save(true, outcomes -> {
		});
		disk.settle();
		File sessions = new File(root.getParentFile(), "sessions");
		writable(sessions, false);
		try {
			undo.run();
			run();
			assertNotNull(disk.project.unprotected());
		} finally {
			writable(sessions, true);
		}
		assertEquals("kept glow", told.get(told.size() - 1));
		assertTrue(mine().exists());
		// What is saved still includes it.
		assertTrue(new File(root, "lib/glow/glow.glsl").exists());
	}

	private static void writable(File file, boolean on) {
		if (on) {
			file.setWritable(true);
		}
		File[] in = file.listFiles();
		for (File one : in != null ? in : new File[0]) {
			writable(one, on);
		}
		if (!on) {
			file.setWritable(false);
		}
	}

	// The same function stands in a comment above, and a line is typed at
	// the top while the files are written.
	@Test
	public void theLineGoesWhereTheCodeWentMeanwhile() {
		String text = "/* was:\n" + GLOW + "\n*/\n" + USES;
		meanwhile = () -> {
			meanwhile = () -> {
			};
			document(main).replace(0, 0, Text.of("// x\n"));
		};
		move("glow", main, text);
		run();
		assertEquals("// x\n/* was:\n" + GLOW + "\n*/\n" + USES.replace(GLOW,
				"#include <glow/glow.glsl>"), document(main).text().toString());
		assertEquals("moved glow() to glow", told.get(told.size() - 1));
	}

	// Its <...> line would look in the lib/ of the other one.
	@Test
	public void aFileAnotherProjectReadsStays() throws IOException {
		File other = new File(root, "B/main.frag");
		assertTrue(other.getParentFile().mkdir());
		Files.write(other.toPath(), ("#include \"../other.glsl\"\n" + SHADER)
				.getBytes(StandardCharsets.UTF_8));
		disk.project.refresh(reread -> {
		});
		disk.load(ProjectPath.of("other.glsl"));
		disk.settle();
		move("glow", ProjectPath.of("other.glsl"), GLOW + "\n");
		run();
		assertEquals(List.of("cannot add glow"), told);
		assertEquals("B/main.frag is in another project and uses other.glsl",
				why);
		assertEquals(GLOW + "\n", document(ProjectPath.of("other.glsl"))
				.text().toString());
		assertFalse(mine().exists());
	}

	// A pass reads the lib/ of its own project, whoever draws it.
	@Test
	public void aPassOfAnotherProjectGoes() throws IOException {
		File other = new File(root, "B/main.frag");
		assertTrue(other.getParentFile().mkdir());
		Files.write(other.toPath(), ("#pragma se input \"../main.frag\"\n" +
				"uniform sampler2D se_pass;\n" + SHADER)
				.getBytes(StandardCharsets.UTF_8));
		Files.write(new File(root, "B/shader-project.json").toPath(),
				"{}".getBytes(StandardCharsets.UTF_8));
		disk.project.refresh(reread -> {
		});
		disk.settle();
		assertTrue(disk.readers(main).users().contains(
				ProjectPath.of("B/main.frag")));
		List<String> before = disk.messages(ProjectPath.of("B/main.frag"));
		move("glow");
		run();
		assertEquals("moved glow() to glow", told.get(told.size() - 1));
		assertEquals(before, disk.messages(ProjectPath.of("B/main.frag")));
	}

	// One of its own project may read it.
	@Test
	public void aFileThisProjectReadsGoes() throws IOException {
		Files.write(new File(root, "main.frag").toPath(), ("#include " +
				"\"other.glsl\"\n" + SHADER).getBytes(StandardCharsets.UTF_8));
		disk.project.refresh(reread -> {
		});
		disk.load(ProjectPath.of("other.glsl"));
		disk.settle();
		move("glow", ProjectPath.of("other.glsl"), GLOW + "\n");
		run();
		assertEquals("moved glow() to glow", told.get(told.size() - 1));
		// No shader, so no picture.
		assertFalse(new File(libraries, "glow/main.frag").exists());
	}

	// The shader itself, reading the function from the library.
	@Test
	public void theLibraryOfAShaderOfOneFileShowsIt() throws IOException {
		move("glow");
		run();
		File shows = new File(libraries, "glow/main.frag");
		assertEquals(USES.replace(GLOW, "#include \"glow.glsl\""),
				new String(Files.readAllBytes(shows.toPath()),
						StandardCharsets.UTF_8));
		SourceAssembly read = SourceAssembly.assemble(
				new DirectoryProjectFiles(libraries),
				ProjectPath.of("glow/main.frag"), ProjectLimits.DEFAULT);
		assertEquals(List.of(), read.diagnostics());
		// The copy of the shader has the functions alone.
		assertFalse(new File(root, "lib/glow/main.frag").exists());

		Files.write(shows.toPath(), SHADER.getBytes(StandardCharsets.UTF_8));
		undo.run();
		run();
		assertEquals("kept glow", told.get(told.size() - 1));
	}

	private File mine() {
		return new File(libraries, "glow/glow.glsl");
	}

	@Test
	public void functionsGoToALibraryAndOneUndoBringsBothSidesBack()
			throws IOException {
		move("glow");
		run();
		assertEquals(List.of("caret 3:24", "moved glow() to glow"), told);
		assertEquals(USES.replace(GLOW, "#include <glow/glow.glsl>"),
				document(main).text().toString());
		byte[] library = Files.readAllBytes(mine().toPath());
		assertArrayEquals(library, Files.readAllBytes(
				new File(root, "lib/glow/glow.glsl").toPath()));
		assertTrue(new String(library, StandardCharsets.UTF_8)
				.contains(GLOW));

		undo.run();
		run();
		assertEquals(USES, document(main).text().toString());
		assertFalse(new File(root, "lib/glow").exists());
		assertFalse(mine().getParentFile().exists());
		assertEquals(2, told.size());
	}

	// Typed at any moment of the Undo, the functions are in the text that is
	// kept, or nothing was deleted and Undo says that it did not happen.
	@Test
	public void typingWhileUndoRunsLosesNoFunction() throws IOException {
		Set<Boolean> undone = new HashSet<>();
		for (boolean saved : new boolean[]{false, true}) {
			int[] steps = {0};
			for (int at = 0; at <= steps[0]; ++at) {
				open(Long.MAX_VALUE);
				told.clear();
				move("glow");
				run();
				if (saved) {
					disk.project.save(true, outcomes -> {
					});
					disk.settle();
				}
				int type = at;
				steps[0] = 0;
				Runnable step = () -> {
					if (steps[0]++ == type) {
						type(document(main));
					}
				};
				meanwhile = step;
				disk.onStep(step);
				undo.run();
				run();
				meanwhile = () -> {
				};
				disk.onStep(null);

				String where = "saved " + saved + ", typed at " + at +
						" of " + steps[0] + ": " + told;
				boolean back = isKept(where);
				undone.add(back);
				assertEquals(where, !back,
						told.contains(
						"not undone glow main.frag was changed since"));
				disk.restart();
				disk.load(main);
				assertEquals(where, back, isKept(where));
			}
			assertTrue("steps " + steps[0], steps[0] > 5);
		}
		assertEquals(Set.of(true, false), undone);
	}

	// Whether the functions are in the shader; or else all is still there.
	private boolean isKept(String where) {
		String text = document(main).text().toString();
		boolean back = text.contains(GLOW);
		assertEquals(where, !back, text.contains("#include <glow/glow.glsl>"));
		assertTrue(where, back || mine().exists() &&
				new File(root, "lib/glow/glow.glsl").exists());
		return back;
	}

	@Test
	public void aLibraryChangedSinceStaysAndSaysSo() throws IOException {
		move("glow");
		run();
		Files.write(mine().toPath(), "float other;\n".getBytes(
				StandardCharsets.UTF_8));
		undo.run();
		run();
		assertEquals("kept glow", told.get(told.size() - 1));
		assertEquals(USES, document(main).text().toString());
		assertTrue(mine().exists());
	}

	@Test
	public void aLibraryWithUnsavedTextStaysAndSaysSo() {
		move("glow");
		run();
		unsaved = Set.of(ProjectPath.of("glow/glow.glsl"));
		undo.run();
		run();
		assertEquals("kept glow", told.get(told.size() - 1));
		assertTrue(mine().exists());
	}

	@Test
	public void aLibraryThatIsThereIsNotTouched() {
		move("noise");
		run();
		assertEquals(List.of("cannot add noise"), told);
		assertEquals(USES, document(main).text().toString());
		assertEquals(List.of("noise.glsl"), List.of(
				new File(libraries, "noise").list()));
		assertFalse(copied());
	}

	@Test
	public void whatFailsHalfwayLeavesNothing() throws IOException {
		File taken = new File(root, "lib/glow/x.glsl");
		assertTrue(taken.getParentFile().mkdirs());
		Files.write(taken.toPath(), new byte[]{'x'});
		move("glow");
		run();
		assertEquals(List.of("cannot add glow"), told);
		assertEquals(USES, document(main).text().toString());
		assertFalse(mine().getParentFile().exists());

		assertTrue(taken.delete() && taken.getParentFile().delete());
		// The function is typed in while the files are written.
		meanwhile = () -> {
			meanwhile = () -> {
			};
			int at = document(main).text().toString().indexOf("1.0 /");
			document(main).replace(at, at + 1, Text.of("2"));
		};
		move("glow");
		run();
		assertEquals("cannot add glow", told.get(1));
		assertEquals(USES.replace("1.0 /", "2.0 /"),
				document(main).text().toString());
		assertFalse(mine().getParentFile().exists());
		assertFalse(new File(root, "lib/glow").exists());
		assertEquals("{}", document(manifest) == null ? "{}"
				: document(manifest).text().toString());
	}

	// What the compiler reads is what it read, but for the guard.
	@Test
	public void theShaderDrawsTheSame() {
		move("glow");
		List<String> typed = new ArrayList<>(List.of(USES.split("\n")));
		typed.removeIf(String::isBlank);
		run();
		disk.project.save(true, outcomes -> {
		});
		disk.settle();
		assertEquals(typed, assembled());
	}

	private List<String> assembled() {
		SourceAssembly read = SourceAssembly.assemble(
				new DirectoryProjectFiles(root), main, ProjectLimits.DEFAULT);
		assertEquals(List.of(), read.diagnostics());
		List<String> lines = new ArrayList<>();
		for (String line : read.lines()) {
			if (!line.isBlank() && !line.contains("LIB_GLOW_GLSL") &&
					!line.startsWith("#endif") && !line.startsWith("#line")) {
				lines.add(line);
			}
		}
		return lines;
	}

	private static final ProjectPath BOATS = ProjectPath.of("boats.glsl");
	private static final String TAKEN = USES.replace(GLOW,
			"#include \"boats.glsl\"");

	private void takeOut() {
		takeOut(USES);
	}

	private void takeOut(String text) {
		Document document = document(main);
		document.replace(0, document.text().length(), Text.of(text));
		int at = text.lastIndexOf("length");
		ToLibrary cut = ToLibrary.file(text, at, at + 1, false);
		assertEquals(ToLibrary.Problem.NONE, cut.problem());
		adding.takeOut("key", disk.project, main, BOATS, cut, document);
	}

	private void save() {
		disk.project.save(true, outcomes -> {
		});
		disk.settle();
	}

	private boolean isThere() {
		return new File(root, "boats.glsl").exists();
	}

	@Test
	public void codeGoesToAFileAndOneUndoBringsItBack() throws IOException {
		takeOut();
		run();
		assertEquals("moved to boats.glsl", told.get(told.size() - 1));
		assertEquals(TAKEN, document(main).text().toString());
		assertEquals(GLOW + "\n", disk.stored("boats.glsl"));
		assertFalse(new File(root, "lib").exists());
		save();
		List<String> typed = new ArrayList<>(List.of(USES.split("\n")));
		typed.removeIf(String::isBlank);
		assertEquals(typed, assembled());

		undo.run();
		run();
		assertEquals(USES, document(main).text().toString());
		assertFalse(isThere());
		// The shader still has its own.
		assertEquals(List.of("main.frag to boats.glsl [glow()]"), chosen);
	}

	// An error is told where the code stands now.
	@Test
	public void aLineOfTheCodeIsOneOfTheFile() {
		takeOut(USES.replace("\treturn 1.0", "#include \"gone.glsl\"\n" +
				"\treturn 1.0").replace("void main() {\n", "void main() {\n" +
				"#include \"away.glsl\"\n"));
		run();
		save();
		SourceAssembly read = SourceAssembly.assemble(
				new DirectoryProjectFiles(root), main, ProjectLimits.DEFAULT);
		List<String> at = new ArrayList<>();
		for (ProjectDiagnostic problem : read.diagnostics()) {
			at.add(problem.file() + ":" + problem.line());
		}
		assertEquals(List.of("boats.glsl:3", "main.frag:6"), at);
	}

	@Test
	public void theFileEndsItsLinesAsTheShaderDoes() throws IOException {
		disk.write("main.frag", USES.replace("\n", "\r\n"));
		disk.restart();
		disk.project.load(main, ProjectStore.UNKNOWN,
				problem -> disk.project.show(main));
		disk.settle();
		takeOut();
		run();
		assertEquals((GLOW + "\n").replace("\n", "\r\n"),
				disk.stored("boats.glsl"));
		save();
		assertEquals(TAKEN.replace("\n", "\r\n"), disk.stored("main.frag"));
		undo.run();
		run();
		assertFalse(isThere());
	}

	@Test
	public void aFileThatCameMeanwhileIsNotTouched() throws IOException {
		disk.write("boats.glsl", "mine\n");
		takeOut();
		run();
		assertEquals(List.of("cannot add boats.glsl"), told);
		assertEquals("mine\n", disk.stored("boats.glsl"));
		assertEquals(USES, document(main).text().toString());
	}

	@Test
	public void codeTypedInMeanwhileStaysAndNoFileIsLeft() {
		meanwhile = () -> {
			meanwhile = () -> {
			};
			int at = document(main).text().toString().indexOf("1.0 /");
			document(main).replace(at, at + 1, Text.of("2"));
		};
		takeOut();
		run();
		assertEquals("cannot add boats.glsl", told.get(0));
		assertEquals(USES.replace("1.0 /", "2.0 /"),
				document(main).text().toString());
		assertFalse(isThere());
	}

	// The process ends at any moment of the move or its Undo: the code is in
	// the shader or in the file it includes.
	@Test
	public void theEndOfTheProcessLosesNothing() throws IOException {
		for (boolean back : new boolean[]{false, true}) {
			int[] steps = {0};
			for (int at = 0; at <= steps[0]; ++at) {
				open(Long.MAX_VALUE);
				disk.write("main.frag", USES);
				disk.restart();
				disk.project.load(main, ProjectStore.UNKNOWN,
						problem -> disk.project.show(main));
				disk.settle();
				if (back) {
					takeOut();
					run();
				}
				int ends = at;
				steps[0] = 0;
				String[] then = {null, null};
				Runnable step = () -> {
					if (steps[0]++ == ends) {
						try {
							then[0] = disk.stored("main.frag");
							then[1] = isThere() ? disk.stored("boats.glsl")
									: null;
						} catch (IOException e) {
							throw new AssertionError(e);
						}
					}
				};
				meanwhile = step;
				disk.onStep(step);
				if (back) {
					undo.run();
				} else {
					takeOut();
				}
				run();
				meanwhile = () -> {
				};
				disk.onStep(null);
				if (then[0] != null) {
					assertTrue(back + " at " + at, then[0].contains(GLOW) ||
							(GLOW + "\n").equals(then[1]));
				}
			}
			assertTrue("steps " + steps[0], steps[0] > 3);
		}
	}

	@Test
	public void aFileChangedOrReadByAnotherStaysAfterUndo()
			throws IOException {
		takeOut();
		run();
		disk.write("boats.glsl", "float other;\n");
		undo.run();
		run();
		assertEquals("file kept boats.glsl", told.get(told.size() - 1));
		assertEquals(USES, document(main).text().toString());
		assertEquals("float other;\n", disk.stored("boats.glsl"));

		open(Long.MAX_VALUE);
		takeOut();
		run();
		disk.load(BOATS);
		type(document(BOATS));
		undo.run();
		run();
		assertEquals("file kept boats.glsl", told.get(told.size() - 1));
		assertTrue(isThere());

		open(Long.MAX_VALUE);
		takeOut();
		run();
		disk.write("other.glsl", "#include \"boats.glsl\"\n");
		disk.project.refresh(reread -> {
		});
		disk.settle();
		undo.run();
		run();
		assertEquals("file kept boats.glsl", told.get(told.size() - 1));
		assertTrue(isThere());
	}

	@Test
	public void afterSomethingTypedUndoOfTheFileDoesNothing() {
		takeOut();
		run();
		type(document(main));
		undo.run();
		run();
		assertEquals("not undone boats.glsl main.frag was changed since",
				told.get(told.size() - 1));
		assertEquals(TAKEN + "x", document(main).text().toString());
		assertTrue(isThere());
	}

	@Test
	public void undoOfATextThatCannotBeKeptLeavesTheFile() {
		takeOut();
		run();
		save();
		File sessions = new File(root.getParentFile(), "sessions");
		writable(sessions, false);
		try {
			undo.run();
			run();
		} finally {
			writable(sessions, true);
		}
		assertEquals("file kept boats.glsl", told.get(told.size() - 1));
		assertTrue(isThere());
	}

	@Test
	public void aFileThatCannotBeReadKeepsNoUnchangedOne()
			throws IOException {
		Files.write(new File(root, "old.glsl").toPath(),
				new byte[]{'/', '/', (byte) 0xe4, '\n'});
		takeOut();
		run();
		undo.run();
		run();
		assertFalse(told.toString(), isThere());
	}
}
