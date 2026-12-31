package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.RandomAccessFile;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.RoomKept;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.OpenProject.Conflict;
import de.markusfisch.android.shadereditor.project.OpenProject.Failed;
import de.markusfisch.android.shadereditor.project.OpenProject.Outcome;
import de.markusfisch.android.shadereditor.project.OpenProject.Saved;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.JsonSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.LexedLine;
import de.markusfisch.android.shadereditor.syntax.LineTokens;
import de.markusfisch.android.shadereditor.syntax.ShaderStage;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.tree.OneText;
import de.markusfisch.android.shadereditor.widget.GoToSheet;

public class OpenProjectTest {
	private static final String SHADER = """
			#version 300 es
			precision mediump float;
			out vec4 color;
			void main() {
				color = vec4(1.0);
			}
			""";
	private static final Object NOTHING = new Object();

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Steps steps = new Steps();
	private final Steps.Queue worker = steps.worker;
	private final Steps.Queue main = steps.main;
	private File root;
	private File sessionsDir;
	private String id;
	private long budget = OpenProject.MAX_BUDGET;

	@Before
	public void setUp() throws IOException {
		root = temp.newFolder("project");
		sessionsDir = new File(temp.getRoot(), "sessions");
		id = new ProjectSessions(sessionsDir).open(
				new Locator(Kind.DIRECTORY, root.getPath()));
	}

	// A library whose update waits with one text, as the user has the file.
	private Document waiting(OpenProject project, String copy, String text)
			throws IOException {
		write(copy + "/noise.glsl", text);
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		WaitingUpdates updates = new ProjectSessions(sessionsDir).updates(id);
		updates.write(path(copy), WaitingUpdates.ZIP, bytes);
		updates.write(path(copy), "noise.glsl",
				new WaitingUpdates.Draft(bytes, bytes));
		return shown(project, copy + "/.shadereditor-update/noise.glsl");
	}

	// The library's file comes into memory for what was typed first; what is
	// typed until it is there goes into it before.
	@Test
	public void aLineTypedOnWhileItIsCarriedHasNoMarks() throws IOException {
		OpenProject project = open();
		Document typed = waiting(project, "lib/noise", "x\n");
		ProjectPath file = path("lib/noise/noise.glsl");
		typed.type(0, 0, Text.of("a"));
		project.forgetUpdate(path("lib/noise"));
		while (project.document(file) == null) {
			assertTrue(steps.worker.step() | steps.main.step());
		}
		assertEquals("x\n", project.document(file).text().toString());
		project.forgetUpdate(path("lib/noise"));
		assertEquals("ax\n", project.document(file).text().toString());
		typed.type(1, 1, Text.of("b"));
		settle();
		assertEquals("abx\n", project.document(file).text().toString());
	}

	// The library's file is not in memory as the editor leaves the text, and
	// the row may be what finds that its update is over, as after a turn.
	@Test
	public void theCaretGoesAlongOnceTheFileIsThere() throws IOException {
		OpenProject project = open();
		for (String key : List.of("", "a")) {
			for (boolean row : new boolean[]{false, true}) {
				String copy = "lib/noise" + key + row;
				ProjectPath waits = path(copy +
						"/.shadereditor-update/noise.glsl");
				Document typed = waiting(project, copy, "one\ntwo\n");
				typed.select(5, 5);
				if (!key.isEmpty()) {
					typed.type(5, 5, Text.of(key));
				}
				if (row) {
					project.carry(waits);
				} else {
					project.forgetUpdate(path(copy));
				}
				project.left(waits);
				settle();
				Document file = document(project, copy + "/noise.glsl");
				assertEquals("one\nt" + key + "wo\n",
						file.text().toString());
				assertEquals(5 + key.length(), file.selection().head());
			}
		}
	}

	// Who types in the file before the caret comes goes on where that is.
	@Test
	public void aCaretThatComesLateDoesNotMoveOneThatTypes()
			throws IOException {
		OpenProject project = open();
		Document text = waiting(project, "lib/noise", "one\n\n\ntwo\n");
		text.select(7, 7);
		text.type(7, 7, Text.of("a"));
		project.forgetUpdate(path("lib/noise"));
		project.left(path("lib/noise/.shadereditor-update/noise.glsl"));
		ProjectPath path = path("lib/noise/noise.glsl");
		while (project.document(path) == null) {
			assertTrue(steps.worker.step() | steps.main.step());
		}
		Document file = project.document(path);
		file.type(0, 0, Text.of("x"));
		file.select(1, 1);
		settle();
		assertEquals("xone\n\n\ntawo\n", file.text().toString());
		assertEquals(1, file.selection().head());
	}

	@Test
	public void aCaretThatComesLateComesAlsoAfterAnotherCarry()
			throws IOException {
		OpenProject project = open();
		Document text = waiting(project, "lib/noise", "one\ntwo\n");
		text.select(5, 5);
		text.type(5, 5, Text.of("a"));
		project.forgetUpdate(path("lib/noise"));
		project.left(path("lib/noise/.shadereditor-update/noise.glsl"));
		ProjectPath path = path("lib/noise/noise.glsl");
		while (project.document(path) == null) {
			assertTrue(steps.worker.step() | steps.main.step());
		}
		project.forgetUpdate(path("lib/noise"));
		settle();
		Document file = project.document(path);
		assertEquals("one\ntawo\n", file.text().toString());
		assertEquals(6, file.selection().head());
	}

	// The screen shows the file before the late carry lands, and a key is
	// typed there.
	@Test
	public void aCaretThatComesLateDoesNotMoveWhatWasTypedOnTheScreen()
			throws IOException {
		OpenProject project = open();
		Document text = waiting(project, "lib/noise", "one\n\n\ntwo\n");
		text.type(7, 7, Text.of("a"));
		project.forgetUpdate(path("lib/noise"));
		project.left(path("lib/noise/.shadereditor-update/noise.glsl"));
		ProjectPath path = path("lib/noise/noise.glsl");
		project.load(path, ProjectStore.UNKNOWN, problem -> {
			Document file = project.document(path);
			file.type(0, 0, Text.of("x"));
			file.select(1, 1);
		});
		settle();
		Document file = project.document(path);
		assertEquals("xone\n\n\ntawo\n", file.text().toString());
		assertEquals(1, file.selection().head());
	}

	// The file's history brings a caret of its own, which the late one is to
	// replace.
	@Test
	public void aCaretThatComesLateReplacesThatOfTheHistory()
			throws IOException {
		OpenProject project = open();
		write("lib/noise/noise.glsl", "one\ntwo\nthree\nfour\n");
		Document before = shown(project, "lib/noise/noise.glsl");
		before.select(12, 12);
		project.leftEditor();
		project.flush(() -> {
		});
		settle();
		project = open();
		Document text = waiting(project, "lib/noise",
				"one\ntwo\nthree\nfour\n");
		text.type(5, 5, Text.of("a"));
		text.select(6, 6);
		project.forgetUpdate(path("lib/noise"));
		project.left(path("lib/noise/.shadereditor-update/noise.glsl"));
		settle();
		assertEquals(6, project.document(path("lib/noise/noise.glsl"))
				.selection().head());
	}

	// Its text is gone from storage and has nothing unsaved: showing another
	// file lets go of it.
	@Test
	public void theCaretGoesAlongFromATextThatIsGone() throws IOException {
		OpenProject project = open();
		Document text = waiting(project, "lib/noise", "one\ntwo\n");
		text.select(5, 6);
		new ProjectSessions(sessionsDir).updates(id).delete(
				path("lib/noise"));
		refresh(project);
		project.forgetUpdate(path("lib/noise"));
		Document file = shown(project, "lib/noise/noise.glsl");
		assertNull(project.document(path(
				"lib/noise/.shadereditor-update/noise.glsl")));
		assertEquals(new Document.Selection(5, 6), file.selection());
	}

	// The warnings that are read after the picture, from the build's trees.
	@Test
	public void anUnsetGlobalIsReadAfterItsBuildAndNotOnceItMovedOn()
			throws IOException {
		String unset = "float open_;\n" +
				"void main() { gl_FragColor = vec4(open_); }\n";
		write("lib/a.glsl", unset);
		write("main.frag", "#include \"lib/a.glsl\"\n");
		OpenProject project = open();
		document(project, "main.frag");
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		assertEquals(List.of(), build.preparation().diagnostics());

		assertEquals("[lib/a.glsl:1: open_ 0.0]", await(
				(Consumer<Callback<List<ProjectDiagnostic>>>) done ->
						project.unsetGlobals(build, "%1$s %2$s", done))
				.toString());

		List<Object> told = new ArrayList<>();
		project.unsetGlobals(build, "%1$s %2$s", told::add);
		edit(project, "main.frag", "#include \"lib/a.glsl\"\n\n");
		settle();
		assertEquals(List.of(), told);
	}

	@Test
	public void runThisFileStandsByTheEndingOrWhereSaidToBeGlsl()
			throws IOException {
		write("main.frag", SHADER);
		write("half.frag", "void mai() {}\n");
		write("noise", "float noise;\n");
		write("notes.txt", SHADER);
		write("data.wgsl", "fn main() {}\n");
		OpenProject project = open();

		assertFalse(project.offersRun(path("main.frag")));
		assertTrue(project.offersRun(path("half.frag")));
		assertTrue(project.offersRun(path("noise")));
		assertFalse(project.offersRun(path("notes.txt")));
		assertFalse(project.offersRun(path("data.wgsl")));
		project.chooseLanguage(path("data.wgsl"), ShaderLanguage.GLSL);
		assertFalse(project.offersRun(path("data.wgsl")));
		project.chooseLanguage(path("noise"), ShaderLanguage.TEXT);
		assertFalse(project.offersRun(path("noise")));
	}

	@Test
	public void whatWasSaidHoldsWhileShownOrRunningAndOverARestart()
			throws IOException {
		write("main.frag", SHADER);
		write("notes.txt", SHADER);
		OpenProject project = open();
		shown(project, "notes.txt");
		project.chooseLanguage(path("notes.txt"), ShaderLanguage.GLSL);
		// Saying it runs nothing.
		assertEquals(path("main.frag"), project.running());
		settle();

		OpenProject again = open();
		assertEquals(ShaderLanguage.GLSL,
				again.language(path("notes.txt")));
		shown(again, "notes.txt");
		again.runThisFile(path("notes.txt"));
		shown(again, "main.frag");
		assertEquals(ShaderLanguage.GLSL,
				again.language(path("notes.txt")));
		settle();
		OpenProject third = open();
		assertEquals(path("notes.txt"), third.running());
		assertEquals(ShaderLanguage.GLSL,
				third.language(path("notes.txt")));
		assertNotNull(prepare(third).plan());

		shown(third, "main.frag");
		third.runThisFile(path("main.frag"));
		assertEquals(ShaderLanguage.TEXT,
				third.language(path("notes.txt")));
		assertFalse(third.offersRun(path("notes.txt")));
	}

	@Test
	public void aRenameKeepsWhatWasSaidUnlessTheEndingSaysAnother()
			throws IOException {
		write("main.frag", SHADER);
		write("a.txt", SHADER);
		OpenProject project = open();
		shown(project, "a.txt");
		project.chooseLanguage(path("a.txt"), ShaderLanguage.GLSL);
		await((Consumer<Callback<OpenProject.Moved>>) done -> project.rename(
				path("a.txt"), path("b.txt"), done));
		assertEquals(ShaderLanguage.GLSL, project.language(path("b.txt")));
		await((Consumer<Callback<OpenProject.Moved>>) done -> project.rename(
				path("b.txt"), path("b.md"), done));
		assertEquals(ShaderLanguage.MARKDOWN,
				project.language(path("b.md")));
		assertNull(project.chosenLanguage(path("b.md")));
	}

	@Test
	public void aRunningPassRenamedToTextRunsOnAsGlsl() throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		shown(project, "main.frag");
		project.runThisFile(path("main.frag"));
		await((Consumer<Callback<OpenProject.Moved>>) done -> project.rename(
				path("main.frag"), path("main.txt"), done));
		assertEquals(path("main.txt"), project.running());
		assertEquals(ShaderLanguage.GLSL,
				project.language(path("main.txt")));
	}

	@Test
	public void aDeletionDropsWhatWasSaidAndAChangeOutsideKeepsIt()
			throws IOException {
		write("main.frag", SHADER);
		write("a.txt", SHADER);
		OpenProject project = open();
		shown(project, "a.txt");
		project.chooseLanguage(path("a.txt"), ShaderLanguage.GLSL);
		write("a.txt", "words\n");
		refresh(project);
		assertEquals(ShaderLanguage.GLSL, project.language(path("a.txt")));
		await((Consumer<Callback<OpenProject.Moved>>) done -> project.delete(
				path("a.txt"), Map.of(), done));
		assertNull(project.chosenLanguage(path("a.txt")));
	}

	@Test
	public void aManifestEntryNamedAsMarkdownRunsAsGlsl() throws IOException {
		write("shader-project.json", "{\"entry\": \"x.md\"}");
		write("x.md", SHADER);
		OpenProject project = open();

		assertEquals(path("x.md"), project.running());
		assertEquals(ShaderLanguage.GLSL, project.language(path("x.md")));
		assertNotNull(prepare(project).plan());
	}

	@Test
	public void aTextAnInputReadsAsGlslIsColouredSo() throws IOException {
		write("main.frag", "#version 300 es\n" +
				"precision mediump float;\n" +
				"#pragma se input \"a.txt\" as=glsl\n" +
				"uniform sampler2D a;\nout vec4 color;\n" +
				"void main() { color = texture(a, vec2(0.0)); }\n");
		write("a.txt", SHADER);
		OpenProject project = open();
		shown(project, "main.frag");
		assertEquals(ShaderLanguage.TEXT, project.language(path("a.txt")));

		build(project);
		settle();

		assertEquals(ShaderLanguage.GLSL, project.language(path("a.txt")));
		assertTrue(project.offersRun(path("a.txt")));
	}

	@Test
	public void aFileTheShaderReadsAsTextIsPlainAndStillChangesThePicture()
			throws IOException {
		write("main.frag", "#version 300 es\n" +
				"precision mediump float;\n" +
				"precision highp usampler2D;\n" +
				"#pragma se input \"a.frag\" as=text\n" +
				"uniform highp usampler2D a;\nout vec4 color;\n" +
				"void main() { " +
				"color = vec4(texelFetch(a, ivec2(0), 0)); }\n");
		write("a.frag", SHADER);
		OpenProject project = open();
		shown(project, "main.frag");
		build(project);
		settle();

		assertEquals(ShaderLanguage.TEXT, project.language(path("a.frag")));
		assertTrue(project.changesPicture(path("a.frag")));
		assertTrue(project.offersRun(path("a.frag")));
	}

	@Test
	public void sayingItWritesNothingIntoTheFolder() throws IOException {
		write("main.frag", SHADER);
		write("a.txt", SHADER);
		String[] before = root.list();
		OpenProject project = open();
		shown(project, "a.txt");
		project.chooseLanguage(path("a.txt"), ShaderLanguage.GLSL);
		settle();

		assertArrayEquals(before, root.list());
	}

	@Test
	public void aReadmeOpenedByItselfIsNoShader() throws IOException {
		write("README.md", SHADER);
		OpenProject project = OpenProject.open(id,
				new DirectoryProjectFiles(root), path("README.md"), null,
				new ProjectSessions(sessionsDir), worker, main, steps.timers,
				budget, null);
		build(project);
		settle();

		assertEquals(ShaderLanguage.MARKDOWN,
				project.language(path("README.md")));
		project.chooseLanguage(path("README.md"), ShaderLanguage.GLSL);
		project.leftEditor();
		assertNull(project.chosenLanguage(path("README.md")));
	}

	@Test
	public void aFileNamedAsAShaderNowDropsWhatWasSaid() throws IOException {
		write("noise", SHADER);
		OpenProject project = open();
		shown(project, "noise");
		project.chooseLanguage(path("noise"), ShaderLanguage.TEXT);
		await((Consumer<Callback<OpenProject.Moved>>) done -> project.rename(
				path("noise"), path("noise.frag"), done));

		assertEquals(ShaderLanguage.GLSL,
				project.language(path("noise.frag")));
	}

	@Test
	public void addToShaderTakesAMarkdownFileSaidToBeGlsl()
			throws IOException {
		write("notes.md", SHADER);
		OpenProject project = open();
		shown(project, "notes.md");
		project.chooseLanguage(path("notes.md"), ShaderLanguage.GLSL);
		canRun(project, "notes.md");

		assertTrue(InsertTexture.Target.of(project, path("notes.md"), SHADER)
				.isShader());
	}

	@Test
	public void whatWasSaidIsDroppedOnLeavingUnlessItRuns()
			throws IOException {
		write("main.frag", SHADER);
		write("a.txt", SHADER);
		OpenProject project = open();
		shown(project, "a.txt");
		project.chooseLanguage(path("a.txt"), ShaderLanguage.GLSL);
		project.leftEditor();

		assertNull(project.chosenLanguage(path("a.txt")));
	}

	@Test
	public void runsNothingWithoutChoiceManifestOrMainU10() throws IOException {
		assertNull(open().running());
		write("a.glsl", SHADER);
		write("b.glsl", SHADER);

		OpenProject project = open();

		assertNull(project.running());
		assertNull(prepare(project));
	}

	@Test
	public void readsTheFolderTextsAsTheEditorHasThem() throws IOException {
		write("main.frag", SHADER);
		write("pass.frag", "#include \"lib/sdf.glsl\" // the field\n" +
				"#pragma se input \"main.frag\" uniform=last\n" +
				"// #include \"no.glsl\"\n");
		write("lib/sdf.glsl", "float sdf;\r\n");
		// A save cut short leaves its temporary file: hidden, never read.
		write("lib/.shadereditor-123.tmp", SHADER);
		write("shader-project.json", "{}");
		File photo = new File(root, "noise.frag");
		Files.write(photo.toPath(), new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47,
				0x0d, 0x0a, 0x1a, 0x0a, 0});
		Files.write(new File(root, "lib/bytes.glsl").toPath(),
				new byte[]{(byte) 0xff, (byte) 0xfe, 0});
		OpenProject project = open();
		Document main = document(project, "main.frag");
		main.replace(0, 0, Text.of("// edited\n"));

		OpenProject.FolderTexts read = await(done -> project.folderTexts(
				() -> true, done));

		assertEquals(Set.of(path("main.frag"), path("pass.frag"),
				path("lib/sdf.glsl")), read.texts().keySet());
		assertEquals(List.of(path("lib/sdf.glsl"), path("main.frag")),
				read.names().get(path("pass.frag")));
		assertEquals(List.of(), read.names().get(path("main.frag")));
		// The one in memory, not a second one.
		assertSame(main.text(), read.texts().get(path("main.frag")));
		// Not in memory: as stored, its lines as a document has them.
		assertEquals("float sdf;\n",
				read.texts().get(path("lib/sdf.glsl")).toString());
		assertNull(project.document(path("lib/sdf.glsl")));
		assertEquals(1, read.unread().size());
	}

	// The shaders that read a picture, the running one first, through the
	// lines of their includes; the text of the editor counts, a comment
	// does not. Every line that names it is told, the running shader's first.
	@Test
	public void readersOfAFileAreTheShadersThatReadItThroughIncludes()
			throws IOException {
		String texture = "#pragma se input \"textures/noise.png\"\n";
		write("textures/noise.png", "png");
		write("main.frag", SHADER + texture);
		write("swirl.frag", SHADER + "// " + texture);
		write("photo.frag", SHADER + "#include \"lib/tex.glsl\"\n");
		write("other.frag", SHADER);
		write("lib/tex.glsl", "\n#pragma se input \"../textures/noise.png\"\n");
		write("lib/lonely.glsl", "// x\n#pragma se input \"../textures/noise.png\"\n");
		OpenProject project = open();
		document(project, "other.frag").replace(0, 0, Text.of(texture));

		OpenProject.Readers read = await(done -> project.readers(
				path("textures/noise.png"), () -> true, done));

		// The include no shader includes is a reader, not a shader that runs.
		assertEquals(List.of(path("main.frag"), path("other.frag"),
				path("photo.frag")), read.users());
		assertEquals(List.of(
				new HostDirectives.Reference(path("textures/noise.png"),
						path("main.frag"), SHADER.split("\n").length + 1),
				new HostDirectives.Reference(path("textures/noise.png"),
						path("lib/lonely.glsl"), 2),
				new HostDirectives.Reference(path("textures/noise.png"),
						path("lib/tex.glsl"), 2),
				new HostDirectives.Reference(path("textures/noise.png"),
						path("other.frag"), 1)),
				read.lines());
		assertFalse(read.givenUp());
	}

	// A folder is read by what outside it names something in it; nobody
	// reading it tells nothing; a file that is no text names nothing.
	@Test
	public void readersOfAFolderAreOutsideIt()
			throws IOException {
		write("main.frag", SHADER);
		write("textures/a.png", "png");
		write("textures/inner.frag", SHADER +
				"#pragma se input \"a.png\"\n");
		write("lib/bytes.glsl", "x");
		Files.write(new File(root, "lib/bytes.glsl").toPath(),
				new byte[]{(byte) 0xff, (byte) 0xfe, 0});
		OpenProject project = open();

		OpenProject.Readers none = await(done -> project.readers(
				path("textures"), () -> true, done));

		assertEquals(List.of(), none.lines());
		assertEquals(List.of(), none.users());
		assertFalse(none.givenUp());

		// A shader of the folder goes with it: only what it includes stays.
		write("lib/tex.glsl", "#pragma se input \"../textures/a.png\"\n");
		write("textures/inner.frag", SHADER + "#include \"../lib/tex.glsl\"\n");
		write("sky.frag", SHADER + "#pragma se input \"textures/a.png\"\n");
		OpenProject.Readers sky = await(done -> project.readers(
				path("textures"), () -> true, done));

		assertEquals(List.of(path("sky.frag")), sky.users());
		assertEquals(List.of(path("lib/tex.glsl"), path("sky.frag")),
				List.of(sky.lines().get(0).file(), sky.lines().get(1).file()));
	}

	// A reading that is no longer wanted tells nothing, however far it got.
	@Test
	public void aReadingNoLongerWantedTellsNothing() throws IOException {
		write("main.frag", SHADER);
		write("a.png", "png");
		OpenProject project = open();
		boolean[] wanted = {true};
		Object[] told = {null};

		project.readers(path("a.png"), () -> wanted[0], read -> told[0] = read);
		wanted[0] = false;
		settle();

		assertNull(told[0]);
	}

	// What a name means is read from the texts the documents have now,
	// in whatever file it is declared; an answer that a change of a
	// text overtakes is not given.
	@Test
	public void aNameMeansWhatTheTextsNowSay() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" +
				"void main() { gl_FragColor = vec4(shade()); }\n");
		write("lib.glsl", "float shade() { return 1.0; }\n");
		OpenProject project = open();
		BuiltTrees.Definition definition = await(done -> project.definition(
				BuiltinNames.ALL, path("main.frag"), 1, 34, done));
		assertEquals(List.of(new BuiltTrees.Place(path("lib.glsl"), 0, 6, 11,
				"float shade() { return 1.0; }")), definition.places());

		Document lib = document(project, "lib.glsl");
		lib.replace(0, 0, Text.of("// unsaved\n"));
		definition = await(done -> project.definition(BuiltinNames.ALL,
				path("main.frag"), 1, 34, done));
		assertEquals(1, definition.places().get(0).line());

		Object[] late = {null};
		project.definition(BuiltinNames.ALL, path("main.frag"), 1, 34,
				found -> late[0] = found);
		lib.replace(0, 0, Text.of("// more\n"));
		settle();
		assertNull(late[0]);

		// What cannot be put together is read as far as it can be.
		lib.replace(0, 0, Text.of("#include \"gone.glsl\"\n"));
		definition = await(done -> project.definition(BuiltinNames.ALL,
				path("main.frag"), 1, 34, done));
		assertEquals(List.of(new BuiltTrees.Place(path("lib.glsl"), 3, 6, 11,
				"float shade() { return 1.0; }")), definition.places());
	}

	// A file opened shows its text before it is known to run: a name asked
	// for in between is answered all the same.
	@Test
	public void aNameIsAnsweredThoughAnotherFileRunsByThen()
			throws IOException {
		write("main.frag", SHADER);
		write("other.frag", "float shade() { return 1.0; }\n" +
				"void main() { gl_FragColor = vec4(shade()); }\n");
		OpenProject project = open();
		Object[] told = {null};

		project.definition(BuiltinNames.ALL, path("other.frag"), 1, 34,
				found -> told[0] = found);
		project.runThisFile(path("other.frag"));
		settle();

		assertEquals(List.of(new BuiltTrees.Place(path("other.frag"), 0, 6,
				11, "float shade() { return 1.0; }")),
				((BuiltTrees.Definition) told[0]).places());
	}

	// While the files do not fit together, a name means what the trees of
	// what can be put together say: one declared is gone to; one that is
	// not may be declared in the file that cannot be read, or behind an
	// #include line that names none, and is never declared nowhere. A
	// reading of the same texts changes no answer.
	@Test
	public void aNameMeansWhatCanBePutTogether() throws IOException {
		String use = "void main() { gl_FragColor = vec4(near + far); }\n";
		write("main.frag", "#include \"gone.glsl\"\nfloat near;\n" + use);
		OpenProject project = open();
		Document main = shown(project, "main.frag");
		BuiltTrees.Place near = new BuiltTrees.Place(path("main.frag"), 1, 6,
				10, "float near;");
		assertEquals(List.of(near), definition(project, 2, 34).places());
		BuiltTrees.Definition far = definition(project, 2, 41);
		assertEquals(List.of(), far.places());
		assertEquals(OneText.Why.UNREAD, far.why());
		assertEquals(path("gone.glsl"), far.unread());
		read(scope(project, "main.frag"));
		assertEquals(far, definition(project, 2, 41));
		assertEquals(List.of(near), definition(project, 2, 34).places());

		// A half-typed line above and below.
		edit(project, main, "#include \"gone.glsl\"\nfloat near;\n" +
				"void main() {\n\tfloat a = 0.5 *\n" +
				"\tgl_FragColor = vec4(near + far);\n\tvec3 c = vec3(\n}\n");
		assertEquals(List.of(near), definition(project, 4, 21).places());
		assertEquals(far, definition(project, 4, 28));

		// An #include line that names no file.
		edit(project, main, "#include \"gone.glsl\nfloat near;\n" + use);
		assertEquals(List.of(near), definition(project, 2, 34).places());
		far = definition(project, 2, 41);
		assertEquals(List.of(), far.places());
		assertEquals(OneText.Why.BROKEN, far.why());
		assertNull(far.unread());

		// Once the files fit together, nowhere is nowhere.
		edit(project, main, "float near;\n" + use);
		assertEquals(OneText.Why.NOT_DECLARED, definition(project, 1, 41).why());
	}

	// A file that what runs does not compile is read as Run this file
	// would read it, as completion reads it; a place in an arm that is
	// off in what runs is not compiled there.
	@Test
	public void aNameOfAFileWhatRunsLeavesOutMeansWhatItsOwnProgramSays()
			throws IOException {
		write("main.frag", "#define WIDE 0\n#include \"lib.glsl\"\n" +
				"void main() { gl_FragColor = vec4(0.0); }\n");
		write("lib.glsl", "#if WIDE\nfloat wide;\nfloat w = wide;\n#endif\n");
		write("other.frag", "float near;\n" +
				"void main() { gl_FragColor = vec4(near); }\n");
		OpenProject project = open();
		assertEquals(path("main.frag"), project.running());
		assertEquals(List.of(new BuiltTrees.Place(path("other.frag"), 0, 6,
						10, "float near;")),
				definition(project, "other.frag", 1, 34).places());
		assertEquals(OneText.Why.NOT_COMPILED,
				definition(project, "lib.glsl", 2, 10).why());
	}

	// A search nobody waits for any more reads no further file, lists no
	// further folder and puts no further shader together.
	@Test
	public void aSearchNotWantedReadsNoFurtherFile() throws IOException {
		for (String name : List.of("a", "b", "c")) {
			write(name + ".frag", SHADER);
			write(name + "/in.frag", SHADER);
		}
		write("main.frag", SHADER);
		FailingFiles files = new FailingFiles(new DirectoryProjectFiles(root));
		OpenProject project = open(files);
		OpenProject.FolderTexts folder = await(done -> project.folderTexts(
				() -> true, done));
		settle();
		files.read.clear();
		project.folderTexts(() -> files.read.size() < 2,
				texts -> fail("told"));
		settle();
		assertEquals(2, files.read.size());
		files.listed.clear();
		project.folderTexts(() -> files.listed.size() < 2,
				texts -> fail("told"));
		settle();
		assertEquals(2, files.listed.size());
		int[] asked = {0};
		List<BuiltTrees.Place> places = new ArrayList<>();
		for (ProjectPath path : folder.texts().keySet()) {
			places.add(new BuiltTrees.Place(path, 4, 1, 6, "\tcolor = vec4(1.0);"));
		}
		project.uses(() -> ++asked[0] < 3, BuiltinNames.ALL, folder,
				folder.texts(), places, 0, uses -> fail("told"));
		settle();
		assertEquals(3, asked[0]);
	}

	// What the name at column of a 0-based line of main.frag means.
	private BuiltTrees.Definition definition(OpenProject project,
			int line, int column) {
		return definition(project, "main.frag", line, column);
	}

	private BuiltTrees.Definition definition(OpenProject project,
			String file, int line, int column) {
		return await(done -> project.definition(BuiltinNames.ALL,
				path(file), line, column, done));
	}

	// Uses asks what the names at many places mean at once, in their
	// order, of the texts it found them in: an edit meanwhile does not
	// change what they are told.
	@Test
	public void namesAtPlacesMeanWhatTheTextsTheyWereFoundInSay()
			throws IOException {
		String main = "void main() { gl_FragColor = vec4(shade()); }";
		write("main.frag", "#include \"lib.glsl\"\n" + main + "\n");
		write("lib.glsl", "float shade() { return 1.0; }\n");
		OpenProject project = open();
		Document opened = document(project, "lib.glsl");
		OpenProject.FolderTexts folder = await(done -> project.folderTexts(
				() -> true, done));
		BuiltTrees.Place lib = new BuiltTrees.Place(path("lib.glsl"), 0, 6,
				11, "float shade() { return 1.0; }");
		List<BuiltTrees.Place> places = List.of(new BuiltTrees.Place(
				path("main.frag"), 1, 34, 39, main), lib);
		opened.replace(0, 0, Text.of("// more\n"));
		BuiltTrees.Uses uses = await(done -> project.uses(() -> true, BuiltinNames.ALL,
				folder, folder.texts(), places, 1, done));
		assertEquals(List.of(lib), uses.meanings().get(0).places());
		assertEquals(List.of(lib), uses.meanings().get(1).places());
		assertEquals(Set.of(0, 1), uses.renamed());
	}

	// A rename of what a file other shaders include as well reads them
	// too: here one where the name means another field. One that
	// cannot be put together refuses it.
	@Test
	public void aRenameReadsEveryShaderThatCompilesItsFiles()
			throws IOException {
		String shade = "#include \"lib.glsl\"\n" +
				"void main() { gl_FragColor = vec4(shade()); }\n";
		String lib = "struct A { float tone; };\nstruct B { float tone; };\n" +
				"float shade() { T s = T(0.75); return s.tone; }\n";
		write("main.frag", "#define T A\n" + shade);
		write("other.frag", "#define T B\n" + shade);
		write("lib.glsl", lib);
		OpenProject project = open();
		assertEquals(Set.of(0, 1, 2), renamed(project, lib, "tone").renamed());
		write("other.frag", "#include \"gone.glsl\"\n#define T B\n" + shade);
		assertEquals(new BuiltTrees.Refusal(OneText.Refused.UNREAD,
				path("other.frag"), -1), renamed(project, lib, "tone").refused());
	}

	// What Uses tells of the places of word in lib.glsl, of text, asked
	// at the first.
	private BuiltTrees.Uses renamed(OpenProject project, String text,
			String word) {
		OpenProject.FolderTexts folder = await(done -> project.folderTexts(
				() -> true, done));
		List<BuiltTrees.Place> places = new ArrayList<>();
		for (WordPlaces.Place place : WordPlaces.in("lib.glsl",
				Text.of(text), word)) {
			places.add(new BuiltTrees.Place(path("lib.glsl"), place.line(),
					place.column(), place.column() + word.length(),
					place.code()));
		}
		return await(done -> project.uses(() -> true, BuiltinNames.ALL, folder,
				folder.texts(), places, 0, done));
	}

	// A file another app changed shows what storage has once it is
	// opened, though no generation counts that: what a name means is
	// read from it then too.
	@Test
	public void aNameMeansWhatAFileOpenedSays() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" +
				"void main() { gl_FragColor = vec4(shade()); }\n");
		write("lib.glsl", "float shade() { return 1.0; }\n");
		OpenProject project = open();
		BuiltTrees.Definition definition = await(done -> project.definition(
				BuiltinNames.ALL, path("main.frag"), 1, 34, done));
		assertEquals(0, definition.places().get(0).line());

		write("lib.glsl", "// changed\nfloat shade() { return 1.0; }\n");
		document(project, "lib.glsl");
		definition = await(done -> project.definition(BuiltinNames.ALL,
				path("main.frag"), 1, 34, done));
		assertEquals(1, definition.places().get(0).line());
	}

	// A hidden file the build includes is read, as the build reads it; a
	// file an include names that is not there is no file left unread,
	// one that is too large to read is.
	@Test
	public void aFolderReadTakesTheHiddenFilesABuildIncludes()
			throws IOException {
		write("main.frag", "#include \".defs.glsl\"\n#include \"gone.glsl\"\n");
		write(".defs.glsl", "#include \".more.glsl\"\nfloat g;\n");
		write(".more.glsl", "float h;\n");
		write(".unnamed.glsl", "float u;\n");
		OpenProject project = open();
		OpenProject.FolderTexts read = await(done -> project.folderTexts(
				() -> true, done));
		assertEquals(Set.of(path("main.frag"), path(".defs.glsl"),
				path(".more.glsl")), read.texts().keySet());
		assertEquals(List.of(), read.unread());
		write(".more.glsl", "// " + "x".repeat(
				(int) de.markusfisch.android.shadereditor.editor.Document.MAX_BYTES)
				+ "\n");
		read = await(done -> open().folderTexts(() -> true, done));
		assertEquals(1, read.unread().size());
	}

	// Each folder once, the nearest first; one that cannot be read is told
	// with its problem, and the walk goes on. Hidden names are left out.
	@Test
	public void aWalkTellsTheFolderThatCannotBeRead() {
		List<String> told = new ArrayList<>();
		open(new Folders(new ArrayList<>())).walk(null, folder -> {
			told.add(folder.problem() != null
					? folder.problem()
					: folder.items().stream().map(item -> item.path()
							.toString()).collect(Collectors.joining(" ")));
			return true;
		});
		assertEquals(List.of("a b main.frag", "a/deep", "no grant",
				"a/deep/x.glsl"), told);
	}

	@Test
	public void aWalkNotWantedAnyMoreReadsNoOtherFolder() {
		List<String> read = new ArrayList<>();
		OpenProject project = open(new Folders(read));
		read.clear();
		project.walk(null, folder -> read.size() < 2);
		assertEquals(List.of("", "a"), read);
	}

	// What lies beside and below the file, then beside and below its parent
	// folder, up to the root; each folder is read once, and one that cannot
	// be read between is told, the walk going on.
	@Test
	public void aWalkOutwardGoesRingByRingAndReadsNoFolderTwice() {
		List<String> read = new ArrayList<>();
		OpenProject project = open(new Rings(read));
		read.clear();
		List<String> told = new ArrayList<>();
		project.walkOutward(path("a/b"), folder -> {
			told.add(folder.problem() != null
					? folder.problem()
					: folder.items().stream().map(item -> item.path()
							.toString()).collect(Collectors.joining(" ")));
			return true;
		});
		assertEquals(List.of("a/b/c a/b/x.frag", "a/b/c/y.frag", "no grant",
				"a r.frag"), told);
		assertEquals(List.of("a/b", "a/b/c", "a", ""), read);
	}

	@Test
	public void aWalkOutwardFromTheRootIsTheWalkOfTheRoot() {
		List<String> read = new ArrayList<>();
		OpenProject project = open(new Rings(read));
		read.clear();
		project.walkOutward(null, folder -> true);
		assertEquals(List.of("", "a"), read);
	}

	// A root with a, which cannot be read, and a/b below it.
	private record Rings(List<String> read) implements ProjectStore {
		@Override
		public Read read(ProjectPath path) {
			return null;
		}

		@Override
		public Listing list(ProjectPath folder) {
			String path = folder != null ? folder.toString() : "";
			read.add(path);
			return switch (path) {
				case "" -> new Entries(List.of(new Entry("a", true),
						new Entry("r.frag", false)));
				case "a/b" -> new Entries(List.of(new Entry("c", true),
						new Entry("x.frag", false)));
				case "a/b/c" -> new Entries(List.of(
						new Entry("y.frag", false)));
				default -> new Unlisted("no grant");
			};
		}
	}

	// A few folders, b of which cannot be read; read takes each that is
	// listed.
	private record Folders(List<String> read) implements ProjectStore {
		@Override
		public Read read(ProjectPath path) {
			return null;
		}

		@Override
		public Listing list(ProjectPath folder) {
			String path = folder != null ? folder.toString() : "";
			read.add(path);
			return switch (path) {
				case "" -> new Entries(List.of(new Entry("a", true),
						new Entry("b", true), new Entry(".cache", true),
						new Entry("main.frag", false)));
				case "a" -> new Entries(List.of(new Entry("deep", true)));
				case "a/deep" -> new Entries(List.of(
						new Entry("x.glsl", false)));
				default -> new Unlisted("no grant");
			};
		}
	}

	@Test
	public void runsMainWithoutManifestU10() throws IOException {
		write("main.frag", SHADER);
		write("other.glsl", SHADER);

		assertEquals(path("main.frag"), open().running());
	}

	// The drawer offers it above a folder's rows until it was built.
	@Test
	public void aFileChosenToRunIsNoDefaultShader() throws IOException {
		write("main.frag", SHADER);
		write("other.frag", SHADER);
		OpenProject project = open();
		assertEquals(path("main.frag"), project.defaultShader());

		project.runThisFile(path("other.frag"));

		assertEquals(path("other.frag"), project.running());
		assertNull(project.defaultShader());
	}

	@Test
	public void runsTheManifestEntryOverMainU10() throws IOException {
		write("main.frag", SHADER);
		write("passes/b.glsl", SHADER);
		write("shader-project.json", "{\"entry\": \"passes/b.glsl\"}");

		assertEquals(path("passes/b.glsl"), open().running());
	}

	@Test
	public void runsMainBesideAnInvalidManifestU10() throws IOException {
		write("main.frag", SHADER);
		write("shader-project.json", "{\"projectVersion\": 2}");

		OpenProject project = open();

		assertEquals(path("main.frag"), project.running());
		Preparation preparation = prepare(project);
		assertNull(preparation.plan());
		assertEquals(ProjectManifest.FILE,
				preparation.diagnostics().get(0).file());
	}

	@Test
	public void remembersRunThisFileOverManifestU10() throws IOException {
		write("main.frag", SHADER);
		write("b.glsl", SHADER);
		write("c.glsl", SHADER);
		String manifest = "{\"entry\": \"b.glsl\"}";
		write("shader-project.json", manifest);
		OpenProject project = open();

		project.runThisFile(path("c.glsl"));
		settle();

		assertEquals(path("c.glsl"), project.running());
		assertEquals(path("c.glsl"), open().running());
		assertEquals(manifest, read("shader-project.json"));
		write("shader-project.json", "{\"entry\": \"main.frag\"}");
		assertEquals(path("c.glsl"), open().running());
	}

	@Test
	public void forgetsAChosenFileThatIsGoneU10() throws IOException {
		write("main.frag", SHADER);
		write("c.glsl", SHADER);
		open().runThisFile(path("c.glsl"));
		settle();

		assertTrue(new File(root, "c.glsl").delete());

		assertEquals(path("main.frag"), open().running());
	}

	@Test
	public void findsWhatRunsWithoutReadingAFileWhole() {
		List<Long> limits = new ArrayList<>();
		ProjectStore huge = new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				throw new AssertionError("read all of " + path);
			}

			@Override
			public Read read(ProjectPath path, long limit) {
				limits.add(limit);
				return new Failed(ProjectFiles.TOO_LARGE);
			}
		};

		assertNull(open(huge).running());

		assertEquals(List.of(Document.MAX_BYTES, Document.MAX_BYTES),
				limits);
	}

	@Test
	public void buildAndCopyReportAFileOverTheLimitWithoutReadingIt()
			throws IOException {
		write("main.frag", "#include \"big.glsl\"\n" + SHADER);
		ProjectPath big = path("big.glsl");
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		OpenProject project = open(new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				assertNotEquals(big, path);
				return files.read(path);
			}

			@Override
			public Read read(ProjectPath path, long limit) {
				return big.equals(path)
						? new Failed(ProjectFiles.TOO_LARGE)
						: files.read(path, limit);
			}
		});
		MemoryProjectFiles destination = new MemoryProjectFiles();
		destination.writable = true;

		Preparation preparation = prepare(project);
		Map<ProjectPath, Said> problems = await(done -> project.copyTo(
				destination, List.of(big, path("main.frag")), done));

		assertNull(preparation.plan());
		assertTrue(preparation.diagnostics().get(0).message(),
				preparation.diagnostics().get(0).message().contains(
						"big.glsl: it is too large"));
		assertEquals("Could not read big.glsl: it is too large",
				problems.get(big).english());
		assertNull(problems.get(path("main.frag")));
		assertNull(destination.text("big.glsl"));
	}

	// Everything in the folder, also what nothing reads, with unsaved text
	// as it was when asked, also of a file storage no longer has. The
	// storage is opened on the queue: a provider's may be slow.
	@Test
	public void aFolderIsCopiedBesideItself() throws IOException {
		write("swirl/main.frag", SHADER);
		write("swirl/lib/a.glsl", "float a;\n");
		write("swirl/lib/gone.glsl", "float g;\n");
		write("swirl/notes.txt", "kept\n");
		write("swirl/.git/HEAD", "ref\n");
		OpenProject project = open();
		document(project, "swirl/lib/a.glsl");
		edit(project, "swirl/lib/a.glsl", "float unsaved;\n");
		document(project, "swirl/lib/gone.glsl");
		edit(project, "swirl/lib/gone.glsl", "float only;\n");
		assertTrue(new File(root, "swirl/lib/gone.glsl").delete());

		boolean[] opened = {false};
		Object[] told = {"nothing"};
		project.moment().copyBeside(() -> {
			opened[0] = true;
			return new DirectoryProjectFiles(root);
		}, path("swirl"), path("swirl copy"), true, noNumbers(), note(),
				problem -> told[0] = problem);
		assertFalse(opened[0]);
		settle();

		assertNull(told[0]);
		assertEquals(SHADER, stored("swirl copy/main.frag"));
		assertEquals("float unsaved;\n", stored("swirl copy/lib/a.glsl"));
		assertEquals("float only;\n", stored("swirl copy/lib/gone.glsl"));
		assertEquals("kept\n", stored("swirl copy/notes.txt"));
		assertEquals("float a;\n", stored("swirl/lib/a.glsl"));
		assertFalse(new File(root, "swirl copy/.git").exists());
		assertEquals(Set.of("swirl", "swirl copy"), listed());
		assertEquals(List.of(), Unzip.Unfinished.notes(note));
	}

	@Test
	public void aFolderCopyThatFailsLeavesNothingAndTakesNoFolder()
			throws IOException {
		write("swirl/main.frag", SHADER);
		write("taken/mine.txt", "mine\n");

		assertNotNull(copyFolder(new DirectoryProjectFiles(root), "taken"));
		assertEquals("mine\n", stored("taken/mine.txt"));
		assertFalse(new File(root, "taken/main.frag").exists());

		// A file too large to read: it is named.
		try (RandomAccessFile large = new RandomAccessFile(
				new File(root, "swirl/clip.mp4"), "rw")) {
			large.setLength(Document.MAX_BYTES + 1);
		}
		String large = copyFolder(new DirectoryProjectFiles(root),
				"swirl copy");
		assertTrue(large, large.contains("clip.mp4"));
		assertEquals(Set.of("swirl", "taken"), listed());
	}

	// Nothing is left out without a word: the copy is not made at all.
	@Test
	public void aFolderWithANameThatCannotBeCopiedIsNotCopied()
			throws IOException {
		write("swirl/main.frag", SHADER);
		write("swirl/the \"best\".png", "png");

		String told = copyFolder(new DirectoryProjectFiles(root),
				"swirl copy");

		assertTrue(told, told.contains("best"));
		assertEquals(Set.of("swirl"), listed());
	}

	// The process ends after the first file.
	@Test
	public void aKillLeavesNoHalfFolderThatLooksWhole() throws IOException {
		write("swirl/a.glsl", "float a;\n");
		write("swirl/main.frag", SHADER);
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		ProjectStore.NewFolder[] made = {null};
		byte[][] noted = {null};
		ProjectStore dies = new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return files.read(path);
			}

			@Override
			public NewFolder newFolder(ProjectPath folder) {
				NewFolder real = files.newFolder(folder);
				made[0] = real;
				return new NewFolder() {
					private int written;

					@Override
					public Change begin() {
						return real.begin();
					}

					@Override
					public ProjectPath at() {
						return real.at();
					}

					@Override
					public Change write(ProjectPath inside, Source source,
							long modified) {
						if (++written > 1) {
							throw new ThreadDeath();
						}
						return real.write(inside, source, modified);
					}

					@Override
					public Change createFolder(ProjectPath inside) {
						return real.createFolder(inside);
					}

					@Override
					public Change end() {
						return real.end();
					}

					// No code of the process runs after its end.
					@Override
					public Change undo() {
						try {
							noted[0] = Files.readAllBytes(
									Unzip.Unfinished.notes(note).get(0)
											.toPath());
						} catch (IOException e) {
							noted[0] = null;
						}
						return new Done(null);
					}
				};
			}
		};

		assertThrows(ThreadDeath.class, () -> copyFolder(dies,
				"swirl copy"));
		assertFalse(new File(root, "swirl copy").exists());

		// And the next start removes what it left, by the note as it was.
		if (noted[0] != null) {
			assertTrue(note.isDirectory() || note.mkdirs());
			Files.write(new File(note, "left").toPath(), noted[0]);
		}
		for (File each : Unzip.Unfinished.notes(note)) {
			Unzip.Unfinished.sweep(each, key -> files);
		}
		assertEquals(Set.of("swirl"),
				new HashSet<>(Arrays.asList(root.list())));
	}

	// Memory runs out while a folder is copied, and what was
	// made cannot be taken back either.
	@Test
	public void aCopyThatFailedTwiceIsNotToldAsMade()
			throws IOException {
		write("swirl/main.frag", SHADER);
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		ProjectStore full = new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return files.read(path);
			}

			@Override
			public NewFolder newFolder(ProjectPath folder) {
				NewFolder real = files.newFolder(folder);
				return new NewFolder() {
					@Override
					public Change begin() {
						return real.begin();
					}

					@Override
					public ProjectPath at() {
						return real.at();
					}

					@Override
					public Change write(ProjectPath inside, Source source,
							long modified) {
						throw new OutOfMemoryError();
					}

					@Override
					public Change createFolder(ProjectPath inside) {
						return real.createFolder(inside);
					}

					@Override
					public Change end() {
						return real.end();
					}

					@Override
					public Change undo() {
						return new Refused(Refusal.FAILED, "stays");
					}
				};
			}
		};
		String told = copyFolder(full, "swirl copy");
		assertFalse(new File(root, "swirl copy").exists());
		assertNotNull("told as copied", told);
		assertTrue(told, told.contains("memory"));
		assertTrue(told, told.endsWith("could not be removed: stays"));
	}

	private File note;

	private Unzip.Unfinished note() {
		note = new File(temp.getRoot(), "copying");
		return new Unzip.Unfinished(note, id);
	}

	private static OwnNumbers.Source noNumbers() {
		return (files, entry) -> OwnNumbers.NONE;
	}

	private String copyFolder(ProjectStore destination, String to) {
		OpenProject project = open();
		return english(await(done -> project.moment().copyBeside(
				() -> destination, path("swirl"), path(to), true,
				noNumbers(), note(), done)));
	}

	// What a list of the root shows.
	private Set<String> listed() {
		Set<String> names = new HashSet<>();
		for (String name : root.list()) {
			if (!name.startsWith(".")) {
				names.add(name);
			}
		}
		return names;
	}

	private String stored(String name) throws IOException {
		return new String(Files.readAllBytes(new File(root, name).toPath()),
				StandardCharsets.UTF_8);
	}

	// The unsaved text of an include, also one only the journal has, and
	// of a file gone from storage; what is typed after the tap is not in it.
	@Test
	public void sharesTheTextsAsTheyAreWhenAsked() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float a;\n");
		OpenProject project = open();
		document(project, "lib.glsl");
		edit(project, "lib.glsl", "float b;\n");
		project.persist();
		settle();
		project.close();
		settle();

		OpenProject again = open();
		settle();
		Document main = shown(again, "main.frag");
		String text = main.text().toString();
		assertTrue(new File(root, "main.frag").delete());
		Sharing[] shared = {null};
		again.share(BuiltinNames.ALL, path("main.frag"),
				(files, entry) -> OwnNumbers.NONE,
				(sharing, problem) -> shared[0] = sharing);
		edit(again, "main.frag", "typed later");
		again.close();
		settle();

		assertEquals(List.of(), shared[0].missing());
		assertEquals("float b;\n", new String(shared[0].files().get(
				"lib.glsl"), StandardCharsets.UTF_8));
		assertEquals(text, new String(shared[0].files().get("main.frag"),
				StandardCharsets.UTF_8));
	}

	// A line typed since the last build counts for a copy, which would
	// not build without what it reads; what that build read stays.
	@Test
	public void aCopyTakesWhatTheTextsReadNow() throws IOException {
		write("main.frag", "#include \"lib/a.glsl\"\n" + SHADER);
		write("lib/a.glsl", "float a;\n");
		write("lib/b.glsl", "#include \"c.glsl\"\n");
		write("lib/c.glsl", "float c;\n");
		write("lib/other.glsl", "float d;\n");
		OpenProject project = open();
		prepare(project);
		assertEquals(Set.of(path("main.frag"), path("lib/a.glsl"),
				path("lib/other.glsl")), reads(project.moment(),
				"lib/other.glsl"));

		document(project, "main.frag").replace(0, 0,
				Text.of("#include \"lib/b.glsl\"\n"));
		assertEquals(Set.of(path("main.frag"), path("lib/a.glsl"),
				path("lib/b.glsl"), path("lib/c.glsl")),
				reads(project.moment(), "main.frag"));
	}

	// The last build may be of what ran before: a slow one, or none until
	// Run is tapped.
	@Test
	public void aCopyTakesNothingOfAnotherShadersBuild() throws IOException {
		write("main.frag", "#include \"lib/a.glsl\"\n" + SHADER);
		write("lib/a.glsl", "float a;\n");
		write("other.frag", SHADER);
		OpenProject project = open();
		prepare(project);
		project.runThisFile(path("other.frag"));

		assertEquals(List.of(path("other.frag")), this.<List<ProjectPath>>await(
				done -> project.moment().reads(BuiltinNames.ALL,
						path("other.frag"), path("other.frag"), done)));
	}

	// What is typed while a copy is made is not in it, nor is what that
	// reads, and it stays in the editor; the rest leaves it.
	@Test
	public void aCopyIsOfOneMoment() throws IOException {
		write("main.frag", "#include \"lib/a.glsl\"\n" + SHADER);
		write("lib/a.glsl", "float a;\n");
		write("lib/b.glsl", "float b;\n");
		OpenProject project = open();
		document(project, "main.frag");
		document(project, "lib/a.glsl");
		edit(project, "lib/a.glsl", "float edited;\n");
		edit(project, "main.frag", "#include \"lib/a.glsl\"\n// 1\n");

		OpenProject.Moment moment = project.moment();
		edit(project, "main.frag", "#include \"lib/b.glsl\"\n// 2\n");
		Set<ProjectPath> paths = reads(moment, "main.frag");
		MemoryProjectFiles copy = new MemoryProjectFiles();
		copy.writable = true;
		this.<Map<ProjectPath, Said>>await(done ->
				moment.copyTo(copy, paths, done));
		// It closes, as when the copy is shown, once all are read.
		Boolean[] left = {null};
		moment.reread(paths, () -> {
			left[0] = true;
			project.close();
		});
		settle();

		assertEquals(Set.of(path("main.frag"), path("lib/a.glsl")), paths);
		assertEquals("#include \"lib/a.glsl\"\n// 1\n",
				copy.text("main.frag"));
		assertEquals("float edited;\n", copy.text("lib/a.glsl"));
		assertEquals(true, left[0]);
		OpenProject again = open();
		assertEquals(Set.of(path("main.frag")), again.unsaved());
		assertEquals("#include \"lib/b.glsl\"\n// 2\n",
				document(again, "main.frag").text().toString());
		assertEquals("float a;\n",
				document(again, "lib/a.glsl").text().toString());
	}

	private Set<ProjectPath> reads(OpenProject.Moment moment, String shown) {
		return new HashSet<>(this.<List<ProjectPath>>await(done ->
				moment.reads(BuiltinNames.ALL, path("main.frag"),
						path(shown), done)));
	}

	// What a file sees of the others is read from the texts as they
	// are, after each analysis of the file shown: no build is asked for.
	@Test
	public void aFileSeesTheNamesOfTheFilesItIncludes() throws IOException {
		write("main.frag", "#include \"lib/common.glsl\"\n" + SHADER);
		write("lib/common.glsl", "// Half of x.\nfloat half(float x) " +
				"{ return x * 0.5; }\n");
		OpenProject project = open();
		shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		// Nothing is read yet.
		assertEquals(List.of(), scope.names());

		read(scope);
		assertEquals(List.of("half"), scope.names());
		Knowledge.Symbol half = scope.find("half").get(0);
		assertEquals("lib/common.glsl", half.file());
		assertEquals("float half(float x)", half.detail());
		assertEquals("Half of x.", half.documentation());
		assertEquals(1, scope.line(half));
		assertEquals(List.of(half), scope.declarations());
		assertEquals(List.of(half), project.declared(path("lib/common.glsl")));
		Knowledge.Scope lib = scope(project, "lib/common.glsl");
		read(lib);
		assertEquals(List.of(), lib.names());

		// The text of an edit, unsaved and not built, is what the next
		// reading reads.
		edit(project, document(project, "lib/common.glsl"),
				"float third(float x) { return x / 3.0; }\n");
		read(scope);
		assertEquals(List.of("third"), scope.names());
		assertEquals(List.of(), project.used());
	}

	// Completion offers the words of the stage a file is written for, as
	// its role in the last build says, before one by its name: a .vert an
	// input reads is a pass, an include may be read by either stage.
	@Test
	public void aFileIsWrittenForTheStageItsRoleSays() throws IOException {
		write("main.frag", "#version 300 es\nprecision highp float;\n" +
				"#pragma se input \"trail.vert\"\nuniform sampler2D trail;\n" +
				"in vec3 colour;\nout vec4 color;\n" +
				"void main() { color = vec4(colour, 1.0); }\n");
		write("main.vert", "#version 300 es\n" +
				"#pragma se draw points vertices=3 blend=add\n#include \"lib.glsl\"\n" +
				"out vec3 colour;\n" +
				"void main() { gl_Position = vec4(f); colour = vec3(1.0); }\n");
		write("lib.glsl", "float f = 0.5;\n");
		write("trail.vert", SHADER);
		OpenProject project = open();
		assertEquals(ShaderStage.VERTEX, scope(project, "trail.vert").stage());
		assertEquals(ShaderStage.BOTH, scope(project, "lib.glsl").stage());
		assertEquals(List.of(), build(project).preparation().diagnostics());
		assertEquals(ShaderStage.VERTEX, scope(project, "main.vert").stage());
		assertEquals(ShaderStage.FRAGMENT, scope(project, "main.frag").stage());
		assertEquals(ShaderStage.BOTH, scope(project, "lib.glsl").stage());
		assertEquals(ShaderStage.FRAGMENT,
				scope(project, "trail.vert").stage());
	}

	// With no X.frag beside it and its own main(), X.vert can be run; it
	// stays written as a vertex shader.
	@Test
	public void aVertexShaderWithoutAPassStaysOne() throws IOException {
		write("lone.vert", "void main() { gl_Position = vec4(0.0); }\n");
		OpenProject project = open();
		project.runThisFile(path("lone.vert"));
		build(project);
		assertEquals(ShaderStage.VERTEX, scope(project, "lone.vert").stage());
	}

	// The macros of the file that includes, as its document has them
	// unsaved, decide what the included file declares at once.
	@Test
	public void anUnsavedDefineDecidesWhatAnIncludeDeclares()
			throws IOException {
		String lib = "#if QUALITY > 1\nfloat hq(float x) { return x; }\n" +
				"#else\nfloat lq(float x) { return x; }\n#endif\n";
		write("main.frag", "#define QUALITY 2\n#include \"lib.glsl\"\n" +
				SHADER);
		write("lib.glsl", lib);
		OpenProject project = open();
		Document main = shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		read(scope);
		assertEquals(List.of("hq"), scope.names());
		assertEquals(List.of(), scope.find("lq"));

		main.replace(0, "#define QUALITY 2".length(),
				Text.of("#define QUALITY 0"));
		read(scope);
		assertEquals(List.of("lq"), scope.names());
		assertEquals(List.of(), scope.find("hq"));
		// The included file, shown, finds what its includer declares.
		Knowledge.Scope included = scope(project, "lib.glsl");
		read(included);
		assertEquals("main.frag", included.find("main").get(0).file());
	}

	// What runs is read while it cannot run, as a line names a file
	// that is not there yet.
	@Test
	public void whatCannotRunIsReadAllTheSame() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float noise(float x) { return x; }\n");
		OpenProject project = open();
		Document main = shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		main.replace(0, 0, Text.of("#include \"li\n"));
		read(scope);
		assertNull(prepare(project).plan());
		assertEquals(List.of("noise"), scope.names());
	}

	// A file saved elsewhere is read when the project looks for changes;
	// a file that runs, chosen, is read without being asked.
	@Test
	public void readsAgainWhatChangedElsewhereAndWhatRuns()
			throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("other.frag", "#define OTHER\n#include \"lib.glsl\"\n" +
				SHADER);
		write("lib.glsl", "float noise;\n#ifdef OTHER\nfloat other;\n" +
				"#endif\n");
		OpenProject project = open();
		shown(project, "lib.glsl");
		Knowledge.Scope scope = scope(project, "lib.glsl");
		int[] heard = {0};
		scope.read(() -> ++heard[0]);
		settle();
		assertEquals(1, heard[0]);
		assertEquals(List.of("noise"), names(project.declared(
				path("lib.glsl"))));

		write("lib.glsl", "float noise;\nfloat saved;\n");
		refresh(project);
		assertEquals(2, heard[0]);
		assertEquals(List.of("noise", "saved"), names(project.declared(
				path("lib.glsl"))));

		write("lib.glsl", "float noise;\n#ifdef OTHER\nfloat other;\n" +
				"#endif\n");
		refresh(project);
		project.runThisFile(path("other.frag"));
		settle();
		assertEquals(List.of("noise", "other"), names(project.declared(
				path("lib.glsl"))));
	}

	// The project outlives the screen that asked: nothing it does after,
	// nor a reading on its way, may reach that screen.
	@Test
	public void aClosedScopeIsNotHeldByTheProject() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("other.frag", SHADER);
		write("lib.glsl", "float noise;\n");
		OpenProject project = open();
		shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		scope.read(() -> fail("heard"));
		scope.close();
		settle();

		write("lib.glsl", "float saved;\n");
		refresh(project);
		edit(project, document(project, "lib.glsl"), "float edited;\n");
		project.runThisFile(path("other.frag"));
		settle();
		assertEquals(List.of(), scope.names());
	}

	// The next screen may ask before the one it replaces is gone.
	@Test
	public void closingAScopeLeavesTheReadingOfAnother()
			throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float noise;\n");
		OpenProject project = open();
		shown(project, "main.frag");
		Knowledge.Scope before = scope(project, "main.frag");
		read(before);
		Knowledge.Scope next = scope(project, "main.frag");
		int[] heard = {0};
		next.read(() -> ++heard[0]);
		before.close();
		settle();
		assertEquals(1, heard[0]);
		edit(project, document(project, "lib.glsl"), "float edited;\n");
		settle();
		assertEquals(2, heard[0]);
		assertEquals(List.of("edited"), next.names());
	}

	// Go to lists every declaration of a big include on its line, more
	// than completion offers.
	@Test
	public void goToListsEveryDeclarationOfAnInclude() throws IOException {
		StringBuilder lib = new StringBuilder();
		for (int i = 0; i <= 2000; ++i) {
			lib.append(String.format(Locale.ROOT, "float d%04d;\n", i));
		}
		String main = "#include \"lib/big.glsl\"\n" + SHADER;
		write("main.frag", main);
		write("lib/big.glsl", lib.toString());
		OpenProject project = open();
		shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		read(scope);
		List<GoToSheet.Row> rows = GoToSheet.outline(GlslKnowledge.of(main),
				Text.of(main), scope, "");
		int at = rows.indexOf(new GoToSheet.Row(GoToSheet.Row.Kind.HEADING,
				"lib/big.glsl", "lib/big.glsl", "", -1));
		assertEquals(2001, rows.size() - at - 1);
		for (int i = 0; i <= 2000; ++i) {
			GoToSheet.Row row = rows.get(at + 1 + i);
			assertEquals(String.format(Locale.ROOT, "d%04d", i), row.name());
			assertEquals(i, row.line());
		}
	}

	// Go to lists the arm of an #if that is compiled with what an
	// include defines, as the dims show it, from the file's own
	// programs and from those of what runs, each name on its line.
	@Test
	public void goToListsTheArmsThatAreCompiled() throws IOException {
		String main = """
				precision mediump float;
				#include "lib.glsl"
				#if 0
				float zero;
				#endif
				#if LIBV > 1
				float big;
				#else
				float small;
				#endif
				void main() {
					gl_FragColor = vec4(libShade(gl_FragCoord.xy));
				}
				""";
		write("main.frag", main);
		write("lib.glsl", "#define LIBV 2\n" +
				"float libShade(vec2 p) { return p.y; }\n");
		OpenProject project = open();
		shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		read(scope);
		List<String> rows = List.of("big 6", "main() 10", "lib.glsl -1",
				"LIBV 0", "libShade(p) 1");
		assertEquals(rows, rows(GoToSheet.outline(GlslKnowledge.of(main),
				Text.of(main), scope, "")));
		assertEquals(List.of(3, 8), off(project, "main.frag", 2));

		project.runThisFile(path("main.frag"));
		read(scope);
		assertEquals(rows, rows(GoToSheet.outline(GlslKnowledge.of(main),
				Text.of(main), scope, "")));
	}

	private static List<String> rows(List<GoToSheet.Row> rows) {
		List<String> shown = new ArrayList<>();
		for (GoToSheet.Row row : rows) {
			shown.add(row.name() + row.parameters() + " " + row.line());
		}
		return shown;
	}

	// The editor asks once for what the file it shows sees, and keeps
	// showing that file when it is renamed.
	@Test
	public void aRenamedFileStillSeesWhatItIncludes() throws IOException {
		write("main.frag", "#include \"lib/common.glsl\"\n" + SHADER);
		write("lib/common.glsl", "float half(float x) { return x * 0.5; }\n");
		OpenProject project = open();
		shown(project, "main.frag");
		project.runThisFile(path("main.frag"));
		Knowledge.Scope scope = scope(project, "main.frag");
		read(scope);
		assertEquals(List.of("half"), scope.names());

		OpenProject.Moved moved = await(done -> project.rename(
				path("main.frag"), path("image.frag"), done));
		assertTrue(moved instanceof OpenProject.Renamed);
		assertEquals(List.of("half"), scope.names());
		assertEquals("lib/common.glsl", scope.find("half").get(0).file());
		// What is asked for the old path sees nothing, as before.
		assertEquals(List.of(), scope(project, "main.frag").names());
	}

	// The drawer asks for the pictures under a renamed folder again when
	// the rename is done: by then they are kept under the new paths.
	@Test
	public void aFolderRenameIsDoneOnceItsPicturesFollowed()
			throws IOException {
		write("smoke/tex.frag", SHADER);
		ProjectSessions sessions = new ProjectSessions(sessionsDir);
		PictureStore store = Previews.store(sessions.folder(id));
		assertNull(Previews.put(store, path("smoke/tex.frag"), "r1",
				new byte[]{1}));
		OpenProject project = OpenProject.open(id,
				new DirectoryProjectFiles(root), null, null, sessions, worker,
				main, steps.timers, budget, store.kept());
		Previews.Picture[] atDone = {null};

		project.rename(path("smoke"), path("smokeR"), moved -> atDone[0] =
				Previews.of(store).get(path("smokeR/tex.frag")));
		settle();

		assertNotNull(atDone[0]);
	}

	// A build, also one for tuning, reads nothing for what files see of
	// each other: it stays as the last reading left it.
	@Test
	public void aBuildLeavesWhatFilesKnowOfEachOther()
			throws IOException {
		write("main.frag", "#include \"lib/common.glsl\"\n" + SHADER);
		write("lib/common.glsl", "float half(float x) { return x * 0.5; }\n");
		OpenProject project = open();
		shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		read(scope);
		List<String> names = scope.names();
		assertEquals(List.of("half"), names);

		prepare(project);
		int at = ("#include \"lib/common.glsl\"\n" + SHADER).indexOf("1.0");
		OpenProject.Build tuned = await(done -> project.prepare(
				BuiltinNames.ALL, inPlace("main.frag",
						"#include \"lib/common.glsl\"\n" + SHADER, at,
						at + 3, "se_tune0"), false, done));
		assertTrue(tuned.preparation().temporary());
		assertSame(names, scope.names());
	}

	// Go to definition and a reading of the same texts read the same
	// programs, also of what cannot be put together: the reading does
	// not change its answer.
	@Test
	public void goToDefinitionIsTheSameAfterAReading() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n#include \"gone.glsl\"\n" +
				"void main() { gl_FragColor = vec4(shade()); }\n");
		write("lib.glsl", "float shade() { return 1.0; }\n");
		OpenProject project = open();
		shown(project, "main.frag");
		BuiltTrees.Definition first = await(done -> project.definition(
				BuiltinNames.ALL, path("main.frag"), 2, 34, done));
		assertEquals(List.of(new BuiltTrees.Place(path("lib.glsl"), 0, 6, 11,
				"float shade() { return 1.0; }")), first.places());
		read(scope(project, "main.frag"));
		BuiltTrees.Definition second = await(done -> project.definition(
				BuiltinNames.ALL, path("main.frag"), 2, 34, done));
		assertEquals(first, second);
	}

	// A reading of a file that what runs does not compile leaves Go to
	// definition of what runs as it was.
	@Test
	public void aReadingOfAnotherShaderLeavesGoToDefinition()
			throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" +
				"void main() { gl_FragColor = vec4(shade()); }\n");
		write("lib.glsl", "float shade() { return 1.0; }\n");
		write("other.frag", "float shade() { return 2.0; }\n" +
				"void main() { gl_FragColor = vec4(shade()); }\n");
		OpenProject project = open();
		project.runThisFile(path("main.frag"));
		settle();
		shown(project, "other.frag");
		assertNotNull(prepare(project).plan());
		read(scope(project, "other.frag"));
		BuiltTrees.Definition definition = await(done -> project.definition(
				BuiltinNames.ALL, path("main.frag"), 1, 34, done));
		assertEquals(List.of(new BuiltTrees.Place(path("lib.glsl"), 0, 6, 11,
				"float shade() { return 1.0; }")), definition.places());
	}

	// A shader that does not run, shown, is read on its own.
	@Test
	public void aFileWhatRunsDoesNotCompileIsReadOnItsOwn()
			throws IOException {
		write("main.frag", SHADER);
		write("other.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float noise;\n");
		OpenProject project = open();
		shown(project, "other.frag");
		assertEquals(path("main.frag"), project.running());
		Knowledge.Scope scope = scope(project, "other.frag");
		read(scope);
		assertEquals(List.of("noise"), scope.names());
	}

	// A README being edited names nothing of other files: the scope
	// asks the worker for no reading, which would prepare what runs again
	// and the README as a shader.
	@Test
	public void editingAReadmeAsksNoReading() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float noise;\n");
		OpenProject project = open();
		Document readme = shown(project, "README.md", "# Noise\n");
		Knowledge.Scope scope = scope(project, "README.md");
		edit(project, readme, "# Noise\n\nfloat noise;\n");
		settle();
		scope.read(() -> fail("heard"));
		assertEquals(0, worker.size());
		assertEquals(List.of(), scope.names());
	}

	// The unsaved text of a file not in memory is its journal's.
	@Test
	public void aReadingTakesTheJournalOfAFileNotInMemory()
			throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float stored;\n");
		OpenProject before = open();
		edit(before, document(before, "lib.glsl"), "float unsaved;\n");
		flush(before);
		OpenProject project = open();
		assertNull(project.document(path("lib.glsl")));
		shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		read(scope);
		assertEquals(List.of("unsaved"), scope.names());
	}

	// An include renamed, and the line naming it changed in the file
	// shown before the worker read what the rename asked: what it
	// declares is still seen, under its new name.
	@Test
	public void aRenamedIncludeStillDeclaresItsNames() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float half(float x) { return x * 0.5; }\n");
		OpenProject project = open();
		Document main = shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		read(scope);
		project.rename(path("lib.glsl"), path("noise.glsl"), moved -> {
			main.replace(0, "#include \"lib.glsl\"".length(),
					Text.of("#include \"noise.glsl\""));
			scope.read(() -> {
			});
		});
		settle();
		assertEquals(List.of("half"), scope.names());
		assertEquals("noise.glsl", scope.find("half").get(0).file());
	}

	// An edit of another file's document, as a rename of the include
	// alone makes, is read without a key in the file shown.
	@Test
	public void anEditOfAnotherDocumentIsRead() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float half(float x) { return x * 0.5; }\n");
		OpenProject project = open();
		shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		read(scope);
		edit(project, document(project, "lib.glsl"),
				"float halve(float x) { return x * 0.5; }\n");
		settle();
		assertEquals(List.of("halve"), scope.names());
	}

	@Test
	public void editingAnotherFileKeepsWhatRunsU10() throws IOException {
		write("main.frag", "#include \"lib/common.glsl\"\n" + SHADER);
		write("lib/common.glsl", "// common\n");
		OpenProject project = open();
		document(project, "lib/common.glsl");
		project.show(path("lib/common.glsl"));

		edit(project, "lib/common.glsl", "// edited\n");

		assertEquals(path("main.frag"), project.running());
		Preparation preparation = prepare(project);
		assertEquals("// edited\n", built(preparation, "lib/common.glsl"));
		assertEquals("// common\n", read("lib/common.glsl"));
	}

	@Test
	public void anInvalidManifestShowsWhenNothingRuns() throws IOException {
		write("shader-project.json", "{\"entri\": \"a.frag\"}");
		OpenProject project = open();
		OpenProject.Build build = build(project);

		assertNull(build.preparation());
		assertEquals(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "Unknown key \"entri\"",
				path("shader-project.json"), 1)), build.nothingRuns());
	}

	// Of a folder below it is told only while it is open: no other is read.
	@Test
	public void anOpenManifestBelowTheTopShowsWhenNothingRuns()
			throws IOException {
		write("a/shader-project.json", "{\n\"entri\": \"a.frag\"}");
		write("b/shader-project.json", "{");
		OpenProject project = open();
		assertEquals(List.of(), build(project).nothingRuns());
		load(project, "a/shader-project.json");
		OpenProject.Build build = build(project);

		assertNull(build.preparation());
		assertEquals(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.WARNING, "Unknown key \"entri\"",
				path("a/shader-project.json"), 2)), build.nothingRuns());
	}

	@Test
	public void theManifestOfTheRootIsEditedAsTheManifest()
			throws IOException {
		write("shader-project.json", "{}");
		write("main.frag", SHADER);
		write("b.glsl", SHADER);
		write("notes.md", "# notes");
		write("noise.png", "x");
		write("lib/shader-project.json", "{}");
		OpenProject project = open();

		Syntax manifest = project.syntax(path("shader-project.json"));
		settle();
		List<List<String>> offered = new ArrayList<>();
		String line = "{\"entry\": \"";
		manifest.complete(LexedLine.of(manifest, line, false,
						Syntax.TEXT_START, new LineTokens()), line.length(), 0,
				Knowledge.NONE, true, List.of(),
				(words, position) -> offered.add(words));
		assertEquals(List.of(List.of("b.glsl", "main.frag")), offered);
		assertSame(JsonSyntax.INSTANCE,
				project.syntax(path("lib/shader-project.json")));
		assertSame(GlslSyntax.INSTANCE, project.syntax(path("main.frag")));
	}

	@Test
	public void doesNotDeliverABuildOfAnOlderText() throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		document(project, "main.frag");
		edit(project, "main.frag", SHADER + "// one\n");
		List<OpenProject.Build> builds = new ArrayList<>();

		project.prepare(BuiltinNames.ALL, builds::add);
		edit(project, "main.frag", SHADER + "// two\n");
		settle();

		assertTrue(builds.isEmpty());
		assertEquals(SHADER + "// two\n",
				built(prepare(project), "main.frag"));
	}

	// What the programs say of the lines comes with a build, with the
	// texts of the documents it read, and never with a build for tuning.
	@Test
	public void aBuildTellsWhichLinesItDoesNotCompile() throws IOException {
		String text = SHADER.replace("precision", "#define AA 1\n" +
				"#if AA > 1\nfloat off;\n#endif\nprecision");
		write("main.frag", text);
		OpenProject project = open();
		Document main = document(project, "main.frag");
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		assertSame(main.text(), build.texts().get(path("main.frag")));
		assertEquals(List.of(3), build.lines().off(path("main.frag"), 300));
		int at = text.indexOf("1.0");
		OpenProject.Build tuned = await(done -> project.prepare(
				BuiltinNames.ALL, inPlace("main.frag", text, at, at + 3,
						"se_tune0"), false, done));
		assertNull(tuned.lines());
	}

	// A half typed #include reads as nothing: the build and the lines
	// asked for after a key still tell the lines not compiled of what can
	// be read.
	@Test
	public void aBrokenIncludeLeavesTheLinesNotCompiled() throws IOException {
		String text = SHADER.replace("void main", "#include \"lib.glsl\n" +
				"#if 0\nfloat off;\n#endif\nvoid main");
		write("main.frag", text);
		OpenProject project = open();
		Document main = document(project, "main.frag");
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		ProjectPath at = path("main.frag");
		assertNull(build.preparation().plan());
		assertEquals(List.of(5), build.lines().off(at, 300));
		edit(project, main, text.replace("#if 0", "// x\n#if 0"));
		assertEquals(List.of(6), off(project, "main.frag", 3));
		edit(project, main, text.replace("#if 0", "#if 1"));
		assertEquals(List.of(), off(project, "main.frag", 3));
		// Not where another line fails.
		edit(project, main, text.replace("#endif", ""));
		assertEquals(List.of(), off(project, "main.frag", 3));
	}

	// The lines asked for after a key are of the texts as they are: an
	// include edited after the build counts, also a second edit of it
	// unsaved already, which the project's listener does not tell.
	@Test
	public void anIncludeEditedAfterTheBuildCounts() throws IOException {
		write("lib.glsl", "#define QUALITY 2\n");
		write("main.frag", SHADER.replace("void main",
				"#include \"lib.glsl\"\n#ifdef QUALITY\nfloat on;\n" +
						"#else\nfloat off;\n#endif\nvoid main"));
		OpenProject project = open();
		document(project, "main.frag");
		Document lib = document(project, "lib.glsl");
		lib.replace(0, 0, Text.of("// one\n"));
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		assertEquals(List.of(7), build.lines().off(path("main.frag"), 300));
		edit(project, lib, "// none\n");
		assertFalse(build.holds(project, path("main.frag")));
		assertEquals(List.of(5), off(project, "main.frag", 3));
		edit(project, lib, "#define QUALITY 1\n");
		assertEquals(List.of(7), off(project, "main.frag", 3));
	}

	// A picture of what draws is kept for the text stored while the build is
	// of the texts as they are: a refresh, which a new file makes, bumps the
	// project's generation twice but changes no text; a key or an include
	// edited does.
	@Test
	public void aBuildIsOfTheTextsAfterARefreshButNotAfterAnEdit()
			throws IOException {
		write("lib.glsl", "float lib = 1.0;\n");
		write("main.frag", SHADER.replace("void main",
				"#include \"lib.glsl\"\nvoid main"));
		OpenProject project = open();
		Document main = document(project, "main.frag");
		Document lib = document(project, "lib.glsl");
		ProjectPath at = path("main.frag");
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		assertTrue(build.isCurrent(project, at));
		int generation = project.generation();

		write("new.frag", SHADER);
		refresh(project);

		assertTrue(project.generation() > generation);
		assertTrue(build.isCurrent(project, at));
		edit(project, lib, "float lib = 2.0;\n");
		assertFalse(build.isCurrent(project, at));
		edit(project, lib, "float lib = 1.0;\n");
		edit(project, main, main.text().toString() + " ");
		assertFalse(build.isCurrent(project, at));
	}

	// A rename across files edits the include and the file shown: the
	// last build no longer holds, and the lines asked for then are those
	// it did not compile, also after the rename is undone.
	@Test
	public void theLinesAfterARenameAcrossFilesAreAnswered()
			throws IOException {
		String lib = "#define LIBV 2\nfloat libShade(float p) { return p; }\n";
		String text = SHADER.replace("void main", "#include \"lib.glsl\"\n" +
				"#if LIBV > 1\nfloat big;\n#else\nfloat small;\n#endif\n" +
				"void main").replace("vec4(1.0)", "vec4(libShade(1.0))");
		write("lib.glsl", lib);
		write("main.frag", text);
		OpenProject project = open();
		Document main = document(project, "main.frag");
		Document included = document(project, "lib.glsl");
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		ProjectPath at = path("main.frag");
		assertEquals(List.of(7), build.lines().off(at, 300));
		edit(project, included, lib.replace("libShade", "libTone"));
		edit(project, main, text.replace("libShade", "libTone"));
		assertFalse(build.holds(project, at));
		assertEquals(List.of(7), off(project, "main.frag", 3));
		edit(project, included, lib);
		edit(project, main, text);
		assertEquals(List.of(7), off(project, "main.frag", 3));
	}

	// Without a build, as in manual run mode before a Run, a key on a
	// directive line is answered from the texts, for the OpenGL ES
	// version asked: ES 2.0 compiles no program of ES 3.00.
	@Test
	public void aDirectiveLineEditedWithoutABuildIsAnswered()
			throws IOException {
		String text = SHADER.replace("void main", "#define AA 1\n" +
				"#if AA > 1\nfloat off;\n#endif\nvoid main");
		write("main.frag", text);
		OpenProject project = open();
		Document main = shown(project, "main.frag");
		edit(project, main, text.replace("AA 1", "AA 2"));
		assertEquals(List.of(), off(project, "main.frag", 3));
		edit(project, main, text);
		assertEquals(List.of(5), off(project, "main.frag", 3));
		assertEquals(List.of(), off(project, "main.frag", 2));
	}

	// A key on a directive line, then the scope reading after the
	// analysis, both asked before the worker runs: the reading takes the
	// trees the ask read, so the texts are prepared and read once.
	@Test
	public void aKeyOnADirectiveAndTheReadingAfterItReadOnce()
			throws IOException {
		write("lib.glsl", "#define QUALITY 2\nfloat noise;\n");
		String text = SHADER.replace("void main", "#include \"lib.glsl\"\n" +
				"#define AA 1\n#if AA > QUALITY\nfloat off;\n#endif\n" +
				"void main");
		write("main.frag", text);
		FailingFiles files = new FailingFiles(new DirectoryProjectFiles(root));
		OpenProject project = open(files);
		Document main = shown(project, "main.frag");
		Knowledge.Scope scope = scope(project, "main.frag");
		read(scope);
		files.read.clear();
		edit(project, main, text.replace("AA 1", "AA 3"));
		List<List<Integer>> told = new ArrayList<>();
		assertTrue(scope.off(300, told::add));
		scope.read(() -> {
		});
		settle();
		assertEquals(List.of(List.of()), told);
		assertEquals(List.of("QUALITY", "noise"), scope.names());
		assertEquals(1, Collections.frequency(files.read, path("lib.glsl")));
		// One ask replaces the one before it.
		edit(project, main, text);
		assertTrue(scope.off(300, told::add));
		assertTrue(scope.off(300, told::add));
		settle();
		assertEquals(List.of(List.of(), List.of(6)), told);
	}

	// What a build tells of a file holds while every other document has
	// the text the build read; and its lines are told again for another
	// text of it.
	@Test
	public void aBuildHoldsWhileTheOtherDocumentsHaveItsTexts()
			throws IOException {
		String text = SHADER.replace("void main",
				"#if 0\nfloat off;\n#endif\nvoid main");
		write("pass.frag", text);
		write("main.frag", "#pragma se input \"pass.frag\"\n" +
				"uniform sampler2D pass;\n" + SHADER);
		OpenProject project = open();
		Document main = document(project, "main.frag");
		Document pass = document(project, "pass.frag");
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		ProjectPath at = path("pass.frag");
		assertTrue(build.holds(project, at));
		assertSame(pass.text(), build.texts().get(at));
		assertEquals(List.of(4), build.lines().off(at, 300));
		edit(project, pass, text.replace("#if 0", "#if 1"));
		assertEquals(List.of(), off(project, "pass.frag", 3));
		// Its own text the editor checks; any other drops it.
		pass.replace(0, 0, Text.of("// x\n"));
		assertTrue(build.holds(project, at));
		assertFalse(build.holds(project, path("main.frag")));
		main.replace(0, 0, Text.of("// x\n"));
		assertFalse(build.holds(project, at));
	}

	// Of the main.frag that marks the folder only that it is there counts,
	// also while it is open and edited.
	@Test
	public void aMarkerThatIsNotReadHoldsTheBuild() throws IOException {
		write("main.frag", SHADER);
		write("pass.frag", "#include <n/x.glsl>\n" + SHADER);
		write("lib/n/x.glsl", "float x;\n");
		OpenProject project = open();
		Document main = document(project, "main.frag");
		Document pass = document(project, "pass.frag");
		project.runThisFile(path("pass.frag"));
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		assertNotNull(build.preparation().plan());
		assertTrue(build.holds(project, path("pass.frag")));
		main.replace(0, 0, Text.of("// x\n"));
		assertTrue(build.holds(project, path("pass.frag")));
		assertSame(pass.text(), build.texts().get(path("pass.frag")));
	}

	// The listener builds again only for what usesWithin names.
	@Test
	public void aMarkerThatIsNotReadBreaksTheBuildWhenDeleted()
			throws IOException {
		write("main.frag", SHADER);
		write("pass.frag", "#include <n/x.glsl>\n" + SHADER);
		write("lib/n/x.glsl", "float x;\n");
		OpenProject project = open();
		project.runThisFile(path("pass.frag"));
		assertNotNull(prepare(project).plan());
		assertTrue(project.usesWithin(path("main.frag")));
		assertFalse(project.used().stream().anyMatch(
				used -> used.path().equals(path("main.frag"))));
	}

	// What a build tells of a file holds while the files it read are as
	// it read them: an include opened after the build holds until it is
	// edited, and does not once saved and closed.
	@Test
	public void aBuildDoesNotHoldOnceAnIncludeOpenedAfterItIsEdited()
			throws IOException {
		budget = 0;
		write("defs.glsl", "#define FLAG 1\n");
		write("main.frag", SHADER.replace("void main",
				"#include \"defs.glsl\"\n#if FLAG\nfloat one;\n" +
						"#else\nfloat two;\n#endif\nvoid main"));
		OpenProject project = open();
		shown(project, "main.frag");
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		ProjectPath main = path("main.frag");
		shown(project, "defs.glsl");
		assertTrue(build.holds(project, main));
		shown(project, "main.frag");
		assertNull(project.document(path("defs.glsl")));
		assertTrue(build.holds(project, main));
		edit(project, shown(project, "defs.glsl"), "#define FLAG 0\n");
		assertFalse(build.holds(project, main));
		save(project, true);
		assertFalse(build.holds(project, main));
		shown(project, "main.frag");
		assertNull(project.document(path("defs.glsl")));
		assertFalse(build.holds(project, main));
	}

	// A file the build did not read changes nothing it tells.
	@Test
	public void aBuildHoldsWhenAFileItDidNotReadIsEdited()
			throws IOException {
		write("other.glsl", "float u;\n");
		write("main.frag", SHADER);
		OpenProject project = open();
		document(project, "main.frag");
		Document other = document(project, "other.glsl");
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		edit(project, other, "float v;\n");
		assertTrue(build.holds(project, path("main.frag")));
	}

	// A build with a document's text in place: the build has it, the
	// document, the journal and the file do not, and the next build is of
	// the text as it is.
	@Test
	public void aTextInPlaceIsInOneBuildOnly() throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		Document main = document(project, "main.frag");
		int at = SHADER.indexOf("1.0");
		OpenProject.Build replaced = await(done -> project.prepare(
				BuiltinNames.ALL, inPlace("main.frag", SHADER, at, at + 3,
						"se_tune0"), false, done));

		assertEquals(SHADER.replace("1.0", "se_tune0"),
				built(replaced.preparation(), "main.frag"));
		assertTrue(replaced.preparation().temporary());
		assertEquals(SHADER, main.text().toString());
		assertFalse(main.isModified());
		assertEquals(SHADER, read("main.frag"));
		Preparation next = prepare(project);
		assertEquals(SHADER, built(next, "main.frag"));
		assertFalse(next.temporary());
	}

	// While a number is tuned, the draft written at a pause, Save a copy
	// and a save take the documents' text, never a build's.
	@Test
	public void aTextInPlaceNeverReachesTheJournalOrASave()
			throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		document(project, "main.frag");
		String edited = SHADER + "// edited\n";
		edit(project, "main.frag", edited);
		int at = edited.indexOf("1.0");
		OpenProject.Build replaced = await(done -> project.prepare(
				BuiltinNames.ALL, inPlace("main.frag", edited, at, at + 3,
						"se_tune0"), false, done));
		assertTrue(built(replaced.preparation(), "main.frag")
				.contains("se_tune0"));

		flush(project);
		assertEquals(edited, journaled("main.frag"));
		MemoryProjectFiles copy = new MemoryProjectFiles();
		copy.writable = true;
		Map<ProjectPath, Said> copied = await(done -> project.copyTo(copy,
				List.of(path("main.frag")), done));
		assertNull(copied.get(path("main.frag")));
		assertEquals(edited, new String(copy.read(path("main.frag")).bytes(),
				StandardCharsets.UTF_8));
		save(project, true);
		assertEquals(edited, read("main.frag"));
	}

	// A file renamed while a number of it is tuned: the build asked for
	// before is of the text as it was, the moved document and file hold
	// the user's text, and the old path has no document to replace in.
	@Test
	public void aTextInPlaceOfAFileRenamedMeanwhileStaysInTheBuild()
			throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		document(project, "main.frag");
		int at = SHADER.indexOf("1.0");
		Map<ProjectPath, Text> texts = inPlace("main.frag", SHADER, at,
				at + 3, "se_tune0");
		List<OpenProject.Build> builds = new ArrayList<>();
		project.prepare(BuiltinNames.ALL, texts, false, builds::add);
		OpenProject.Moved moved = await(done -> project.rename(
				path("main.frag"), path("b.frag"), done));

		assertEquals(new OpenProject.Renamed(path("main.frag"),
				path("b.frag")), moved);
		for (OpenProject.Build build : builds) {
			assertTrue(build.preparation().temporary());
		}
		assertEquals(SHADER, project.document(path("b.frag")).text()
				.toString());
		assertEquals(SHADER, read("b.frag"));
		OpenProject.Build after = await(done -> project.prepare(
				BuiltinNames.ALL, texts, false, done));
		assertNull(after.preparation());
	}

	// The build at the end of tuning comes even when an edit followed
	// it, as a build of the text as it was; another build does not.
	@Test
	public void alwaysComesAfterALaterEdit() throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		Document main = document(project, "main.frag");
		List<OpenProject.Build> dropped = new ArrayList<>();
		List<OpenProject.Build> kept = new ArrayList<>();
		project.prepare(BuiltinNames.ALL, dropped::add);
		project.prepare(BuiltinNames.ALL, Map.of(), true, kept::add);
		edit(project, main, SHADER + "// later\n");
		settle();
		assertEquals(List.of(), dropped);
		assertEquals(1, kept.size());
		assertEquals(SHADER, built(kept.get(0).preparation(), "main.frag"));
	}

	// Review 3, M2: what reads the texts for use elsewhere, a run, a
	// copy, a save, ends what still changes them first, as a number
	// being tuned; a build of the session itself does not.
	@Test
	public void readingForElsewhereEndsTuningFirst() throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		Document main = document(project, "main.frag");
		String tried = SHADER + "// tried\n";
		int[] reads = {0};
		project.setBeforeReading(() -> {
			++reads[0];
			edit(project, main, tried);
		});
		OpenProject.Build tuned = await(done -> project.prepare(
				BuiltinNames.ALL, inPlace("main.frag", SHADER, 0, 0, ""),
				false, done));
		assertNotNull(tuned);
		assertEquals(0, reads[0]);
		OpenProject.Build run = await(done -> project.prepare(
				BuiltinNames.ALL, done));
		assertEquals(tried, built(run.preparation(), "main.frag"));
		MemoryProjectFiles copy = new MemoryProjectFiles();
		copy.writable = true;
		Map<ProjectPath, Said> copied = await(done -> project.copyTo(copy,
				List.of(path("main.frag")), done));
		assertNull(copied.get(path("main.frag")));
		save(project, true);
		assertEquals(3, reads[0]);
		assertEquals(tried, read("main.frag"));
	}

	@Test
	public void aTextInPlaceOfAFileWithoutDocumentRunsNothing()
			throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		OpenProject.Build build = await(done -> project.prepare(
				BuiltinNames.ALL, inPlace("main.frag", SHADER, 0, 1, "x"),
				false, done));

		assertNull(build.preparation());
		assertEquals(path("main.frag"), build.nothingRuns().get(0).file());
	}

	@Test
	public void refreshFindsAChangedManifestU10() throws IOException {
		write("main.frag", SHADER);
		write("b.glsl", SHADER);
		OpenProject project = open();
		assertEquals(path("main.frag"), project.running());

		write("shader-project.json", "{\"entry\": \"b.glsl\"}");
		refresh(project);

		assertEquals(path("b.glsl"), project.running());
	}

	@Test
	public void switchingFilesKeepsUnsavedTextAndSeparateHistories()
			throws IOException {
		write("a.glsl", "a");
		write("b.glsl", "b");
		OpenProject project = open();
		Document a = document(project, "a.glsl");
		Document b = document(project, "b.glsl");
		a.type(1, 1, Text.of("!"));
		b.type(1, 1, Text.of("?"));
		List<Runnable> posted = new ArrayList<>();
		project.setListener(posted::add, () -> {
		});

		assertSame(a, project.show(path("a.glsl")));
		assertSame(b, project.show(path("b.glsl")));
		assertSame(a, project.show(path("a.glsl")));

		assertEquals(0, drain(posted));
		assertEquals(1, a.revision());
		assertEquals("a!", a.text().toString());
		assertEquals("b?", b.text().toString());
		assertEquals(Set.of(path("a.glsl"), path("b.glsl")),
				project.unsaved());
		a.undo();
		assertEquals("a", a.text().toString());
		assertEquals("b?", b.text().toString());
		assertEquals(Set.of(path("b.glsl")), project.unsaved());
		assertEquals(1, drain(posted));
		b.undo();
		assertFalse(b.canUndo());
		assertTrue(a.canRedo());
	}

	@Test
	public void restoresDraftsIntoDocumentsAfterTheProcessDied()
			throws IOException {
		write("a.glsl", "a");
		write("b.glsl", "b");
		OpenProject project = open();
		edit(project, document(project, "a.glsl"), "a!");
		edit(project, document(project, "b.glsl"), "b!");

		project.persist();
		settle();
		OpenProject restarted = open();

		assertEquals(Set.of(path("a.glsl"), path("b.glsl")),
				restarted.unsaved());
		assertNull(restarted.document(path("b.glsl")));
		Document b = document(restarted, "b.glsl");
		assertEquals("b!", b.text().toString());
		assertTrue(b.isModified());
		b.undo();
		assertEquals("b", b.text().toString());
		assertFalse(b.isModified());
		assertEquals("a", read("a.glsl"));

		assertTrue(save(restarted, false).get(path("a.glsl")) instanceof
				Saved);
		assertEquals("a!", read("a.glsl"));
		assertNull(restarted.document(path("a.glsl")));
		assertNull(journaled("a.glsl"));
		assertTrue(kept().isEmpty());
	}

	@Test
	public void reopensTheTextOfTheLastCompleteRecordWhereverItWasCut()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		File file = new ProjectSessions(sessionsDir).journal(id)
				.file(path("a.glsl"));
		List<Long> ends = new ArrayList<>();
		List<String> texts = new ArrayList<>();
		for (String text : List.of("one", "one two", "three two",
				"three two\nfour")) {
			edit(project, a, text);
			flush(project);
			ends.add(file.length());
			texts.add(text);
		}
		byte[] full = Files.readAllBytes(file.toPath());
		assertTrue("appended, not rewritten", ends.get(1) > ends.get(0));

		for (long cut = ends.get(0); cut <= full.length; ++cut) {
			Files.write(file.toPath(), Arrays.copyOf(full, (int) cut));
			int complete = 0;
			while (complete + 1 < ends.size() &&
					ends.get(complete + 1) <= cut) {
				++complete;
			}
			OpenProject reopened = open();
			assertEquals("cut at " + cut, Set.of(path("a.glsl")),
					reopened.unsaved());
			assertEquals("cut at " + cut, texts.get(complete),
					text(reopened, "a.glsl"));
		}
	}

	@Test
	public void damagedJournalKeepsWhatIsGoodElseOpensTheStoredFile()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		edit(project, a, "mine");
		flush(project);
		File file = new ProjectSessions(sessionsDir).journal(id)
				.file(path("a.glsl"));
		int snapshot = (int) file.length();
		a.type(4, 4, Text.of("!"));
		flush(project);
		byte[] bytes = Files.readAllBytes(file.toPath());
		assertTrue(bytes.length > snapshot);

		// The checksum of the record appended, then of the snapshot.
		bytes[bytes.length - 1] ^= 1;
		Files.write(file.toPath(), bytes);
		assertEquals("mine", text(open(), "a.glsl"));
		bytes[snapshot - 1] ^= 1;
		Files.write(file.toPath(), bytes);
		OpenProject reopened = open();
		Document stored = document(reopened, "a.glsl");
		flush(reopened);

		assertEquals("stored", stored.text().toString());
		assertFalse(stored.isModified());
		assertArrayEquals(bytes, Files.readAllBytes(file.toPath()));
	}

	@Test
	public void unreadableJournalIsToldUntilDismissed() throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		File file = new ProjectSessions(sessionsDir).journal(id)
				.file(path("a.glsl"));
		byte[] bytes = Files.readAllBytes(file.toPath());
		bytes[bytes.length - 1] ^= 1;
		Files.write(file.toPath(), bytes);

		OpenProject restarted = open();
		assertNull(load(restarted, "a.glsl"));
		Said reason = restarted.unreadable(path("a.glsl"));

		assertNotNull(reason);
		assertTrue(reason.english(), reason.english().contains("a.glsl"));
		assertEquals(Set.of(path("a.glsl")), restarted.unsaved());
		// Neither the stored text shown in its place nor nothing at all
		// is what a save of it writes.
		assertEquals(new OpenProject.Unreadable(reason, true),
				save(restarted, true).get(path("a.glsl")));
		assertEquals("stored", read("a.glsl"));
		OpenProject again = open();
		assertEquals(Set.of(path("a.glsl")), again.unsaved());
		assertEquals(new OpenProject.Unreadable(reason, true),
				save(again, true).get(path("a.glsl")));
		assertEquals(reason, again.unreadable(path("a.glsl")));
		assertNull(load(again, "a.glsl"));
		again.dismiss(path("a.glsl"));
		settle();
		assertNull(again.unreadable(path("a.glsl")));
		assertTrue(again.unsaved().isEmpty());
		assertFalse(file.exists());
		assertTrue(kept().isEmpty());
	}

	@Test
	public void dismissLeavesTheJournalWrittenSince() throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		File file = new ProjectSessions(sessionsDir).journal(id)
				.file(path("a.glsl"));
		byte[] bytes = Files.readAllBytes(file.toPath());
		bytes[bytes.length - 1] ^= 1;
		Files.write(file.toPath(), bytes);
		OpenProject restarted = open();
		edit(restarted, document(restarted, "a.glsl"), "new work");

		// The snapshot is on its way when the old notice is dismissed.
		restarted.persist();
		restarted.dismiss(path("a.glsl"));
		settle();

		assertEquals("new work", journaled("a.glsl"));
		assertEquals(Set.of(path("a.glsl")), restarted.unsaved());
		assertNull(restarted.unreadable(path("a.glsl")));
		assertNull(restarted.unprotected());
	}

	@Test
	public void closedProjectLeavesTheJournalOfTheNextOne()
			throws IOException {
		OpenProject first = open();
		Document old = document(first, "a.glsl", "stored");
		edit(first, old, "first");
		first.close();
		settle();
		OpenProject second = open();
		edit(second, document(second, "a.glsl"), "second");
		second.persist();
		settle();

		// Whoever kept the document of the closed project undoes in it.
		old.undo();
		first.persist();
		first.save(true, outcomes -> {
		});
		settle();
		steps.later.run();
		settle();

		assertEquals("second", journaled("a.glsl"));
		assertEquals("stored", read("a.glsl"));
		assertNull(first.document(path("a.glsl")));
	}

	@Test
	public void projectReplacedWithoutClosingWritesNoJournal()
			throws IOException {
		OpenProject first = open();
		Document old = document(first, "a.glsl", "stored");
		edit(first, old, "first");
		flush(first);
		OpenProject second = open();
		edit(second, document(second, "a.glsl"), "second");
		flush(second);

		old.undo();
		first.persist();
		settle();

		assertEquals("second", journaled("a.glsl"));
		assertNotNull(first.unprotected());
	}

	@Test
	public void projectReplacedThroughAnotherSpellingOfItsFolderWritesNoJournal()
			throws IOException {
		OpenProject first = open();
		Document old = document(first, "a.glsl", "stored");
		OpenProject second = OpenProject.open(id,
				new DirectoryProjectFiles(root), null, null,
				new ProjectSessions(new File(sessionsDir, ".")), worker,
				main, steps.timers, budget, null);
		edit(second, document(second, "a.glsl"), "second");
		flush(second);

		edit(first, old, "stale");
		first.persist();
		settle();

		assertEquals("second", journaled("a.glsl"));
		assertNotNull(first.unprotected());
	}

	@Test
	public void removingTheRecentOfAnOpenProjectKeepsItsSession()
			throws IOException {
		ProjectSessions sessions = new ProjectSessions(sessionsDir);
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");

		// Nothing is in the journal yet when the recent is removed.
		project.persist();
		assertTrue(sessions.remove(id));
		settle();

		assertNotNull(sessions.locator(id));
		assertEquals(Set.of(path("a.glsl")), sessions.unsaved(id));
		project.close();
		settle();
		assertTrue(sessions.remove(id));
		assertNotNull(sessions.locator(id));
		assertEquals("mine", text(open(), "a.glsl"));
	}

	@Test
	public void journalWithADamagedHeaderIsToldAndKept() throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		File file = damage(0);

		OpenProject restarted = open();

		// No file is known for it yet, but it is not gone.
		assertTrue(restarted.unsaved().isEmpty());
		assertTrue(new ProjectSessions(sessionsDir).remember(id, "n", "l",
				1));
		assertTrue(new ProjectSessions(sessionsDir).recent(id).unsaved());
		assertNull(load(restarted, "a.glsl"));
		assertNotNull(restarted.unreadable(a));
		assertEquals(Set.of(a), restarted.unsaved());
		assertEquals("stored", restarted.document(a).text().toString());
		assertTrue(file.exists());
		restarted.dismiss(a);
		settle();
		assertFalse(file.exists());
		assertFalse(new ProjectSessions(sessionsDir).recent(id).unsaved());
		assertTrue(restarted.unsaved().isEmpty());
	}

	@Test
	public void unreadableJournalIsToldAlsoWhenTheFileCannotBeOpened()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		File file = damage(-1);
		assertTrue(new File(root, "a.glsl").delete());

		OpenProject restarted = open();
		assertNotNull(load(restarted, "a.glsl"));

		assertNotNull(restarted.unreadable(a));
		assertEquals(Set.of(a), restarted.unsaved());
		assertTrue(file.exists());
		restarted.dismiss(a);
		settle();
		assertFalse(file.exists());
		assertTrue(restarted.unsaved().isEmpty());
	}

	@Test
	public void copyAndBuildTellUnsavedTextThatCannotBeRead()
			throws IOException {
		write("main.frag", "#include \"a.glsl\"\n" + SHADER);
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		damage(-1);
		OpenProject restarted = open();
		MemoryProjectFiles destination = new MemoryProjectFiles();
		destination.writable = true;

		Map<ProjectPath, Said> problems = await(done -> restarted.copyTo(
				destination, List.of(a), done));
		Preparation preparation = prepare(restarted);

		// Not the stored text in place of the unsaved one.
		assertTrue(problems.get(a).english(), problems.get(a).english().contains(
				"cannot be recovered"));
		assertNull(destination.text("a.glsl"));
		assertNull(preparation.plan());
		assertTrue(preparation.diagnostics().get(0).message(),
				preparation.diagnostics().get(0).message().contains(
						"cannot be recovered"));
	}

	@Test
	public void deletesDraftsOfTheFormatBeforeAndUnfinishedSnapshots()
			throws IOException {
		File drafts = new File(new File(sessionsDir, id), "drafts");
		assertTrue(drafts.mkdirs());
		File old = new File(drafts, "0123.draft");
		File half = new File(drafts, ".journal-1.tmp");
		Files.write(old.toPath(), new byte[]{1});
		Files.write(half.toPath(), new byte[]{2});

		OpenProject project = open();
		settle();

		assertFalse(old.exists());
		assertFalse(half.exists());
		assertTrue(project.unsaved().isEmpty());
	}

	@Test
	public void appendTheJournalDoesNotContinueIsSentAsASnapshot()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		edit(project, a, "one");
		flush(project);
		File file = new ProjectSessions(sessionsDir).journal(id)
				.file(path("a.glsl"));
		assertTrue(file.delete());

		a.type(3, 3, Text.of(" two"));
		flush(project);

		assertEquals("one two", journaled("a.glsl"));
		assertNull(project.unprotected());
	}

	@Test
	public void savesEachFileInPlaceAndKeepsFailuresForRetry()
			throws IOException {
		write("a.glsl", "a");
		write("b.glsl", "b");
		FailingFiles store = new FailingFiles(new DirectoryProjectFiles(root));
		store.failing = path("b.glsl");
		OpenProject project = open(store);
		Document a = document(project, "a.glsl");
		Document b = document(project, "b.glsl");
		edit(project, a, "a!");
		edit(project, b, "b!");

		Map<ProjectPath, Outcome> outcomes = save(project, true);

		assertTrue(outcomes.get(path("a.glsl")) instanceof Saved);
		assertEquals(new Failed("the card was removed"),
				outcomes.get(path("b.glsl")));
		assertEquals("a!", read("a.glsl"));
		assertEquals("b", read("b.glsl"));
		assertFalse(a.isModified());
		assertTrue(b.isModified());
		assertEquals(Set.of(path("b.glsl")), project.unsaved());
		assertEquals(Set.of(path("b.glsl")), kept());

		store.failing = null;
		outcomes = save(project, true);

		assertEquals(Set.of(path("b.glsl")), outcomes.keySet());
		assertEquals("b!", read("b.glsl"));
		assertTrue(project.unsaved().isEmpty());
		assertTrue(kept().isEmpty());
		edit(project, a, "a!!");
		assertEquals(Set.of(path("a.glsl")), project.unsaved());
		a.undo();
		assertTrue(project.unsaved().isEmpty());
	}

	@Test
	public void savesTheTextADocumentHadWhenSaveWasAsked()
			throws IOException {
		write("a.glsl", "a");
		OpenProject project = open();
		Document a = document(project, "a.glsl");
		edit(project, a, "one");
		Map<?, ?>[] outcomes = new Map<?, ?>[1];

		project.save(false, saved -> outcomes[0] = saved);
		edit(project, a, "two");
		settle();

		assertTrue(outcomes[0].get(path("a.glsl")) instanceof Saved);
		assertEquals("one", read("a.glsl"));
		assertTrue(a.isModified());
		assertEquals(Set.of(path("a.glsl")), project.unsaved());
		a.undo();
		assertFalse(a.isModified());
	}

	@Test
	public void tellsWhatStorageHoldsOfAFileOnlyWhileItsTextIsSaved()
			throws IOException {
		write("a.glsl", "a");
		OpenProject project = open();
		Document a = document(project, "a.glsl");
		String opened = project.stored(path("a.glsl"));
		assertEquals(ProjectFiles.revision("a".getBytes(
				StandardCharsets.UTF_8)), opened);
		edit(project, a, "one");
		assertNull(project.stored(path("a.glsl")));

		project.save(false, saved -> {
		});
		settle();

		assertEquals(ProjectFiles.revision("one".getBytes(
				StandardCharsets.UTF_8)), project.stored(path("a.glsl")));
		assertNull(project.stored(path("b.glsl")));
	}

	@Test
	public void reloadsFromFileOnRequestAsOneUndoableChange()
			throws IOException {
		OpenProject project = editedElsewhere();
		Document a = project.document(path("a.glsl"));

		assertNull(this.<Said>await(done ->
				project.reload(path("a.glsl"), done)));

		assertSame(a, project.document(path("a.glsl")));
		assertEquals("theirs", a.text().toString());
		assertTrue(project.unsaved().isEmpty());
		assertTrue(project.conflicts().isEmpty());
		a.undo();
		assertEquals("mine", a.text().toString());
		assertEquals(Set.of(path("a.glsl")), project.unsaved());
	}

	@Test
	public void openingADocumentInMemoryLooksAtStorage() throws IOException {
		OpenProject project = open();
		document(project, "a.glsl", "stored");
		document(project, "b.glsl", "kept");
		shown(project, "c.glsl", "shown");
		edit(project, "b.glsl", "mine");
		assertTrue(new File(root, "a.glsl").delete());
		assertTrue(new File(root, "b.glsl").delete());

		// Gone without unsaved text: opened as a file that is gone, not
		// with the text it had.
		assertNotNull(load(project, "a.glsl"));
		assertNull(project.document(path("a.glsl")));
		// Gone with unsaved text: the text stays, in conflict.
		assertNull(load(project, "b.glsl"));
		assertEquals("mine", project.document(path("b.glsl")).text()
				.toString());
		assertEquals(Set.of(path("b.glsl")), project.conflicts().keySet());

		write("c.glsl", "theirs");
		Document c = document(project, "c.glsl");
		assertEquals("theirs", c.text().toString());
		c.undo();
		assertEquals("shown", c.text().toString());
	}

	@Test
	public void openAgainJoinsTheFirstSoAChangeElsewhereConflicts()
			throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open();
		List<Said> problems = new ArrayList<>();
		project.load(path("a.glsl"), ProjectStore.UNKNOWN, problems::add);
		worker.run();
		write("a.glsl", "theirs");
		project.load(path("a.glsl"), ProjectStore.UNKNOWN, problems::add);
		worker.run();
		main.run();
		assertEquals(Arrays.asList(null, null), problems);
		Document a = project.document(path("a.glsl"));
		assertEquals("stored", a.text().toString());

		edit(project, a, "mine");

		assertTrue(save(project, false).get(path("a.glsl")) instanceof
				Conflict);
		assertEquals("theirs", read("a.glsl"));
		assertEquals("mine", a.text().toString());
	}

	@Test
	public void reloadKeepsTypingThatCameBeforeItsResult()
			throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open();
		Document a = document(project, "a.glsl");
		edit(project, a, "mine");
		project.persist();
		settle();
		write("a.glsl", "theirs");
		project.reload(path("a.glsl"), problem -> {
		});
		worker.run();

		edit(project, a, "later");
		settle();

		assertEquals("later", a.text().toString());
		assertTrue(a.isModified());
		assertEquals(Set.of(path("a.glsl")), project.unsaved());
		assertTrue(save(project, false).get(path("a.glsl")) instanceof
				Conflict);
		assertEquals("theirs", read("a.glsl"));
	}

	@Test
	public void listenerThatEditsWhileTheStoredTextIsTakenSaves()
			throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open();
		Document a = document(project, "a.glsl");
		write("a.glsl", "theirs");
		a.addListener(new Document.Listener() {
			@Override
			public void onUpdate() {
				if (a.text().toString().equals("theirs")) {
					edit(project, a, "mine");
					project.persist();
				}
			}
		});

		assertEquals(Set.of(path("a.glsl")), refresh(project));

		assertEquals("mine", a.text().toString());
		assertTrue(save(project, false).get(path("a.glsl")) instanceof
				Saved);
		assertEquals("mine", read("a.glsl"));
	}

	@Test
	public void reloadOfAFileGoneKeepsTheDraftAndTheText()
			throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open();
		Document a = document(project, "a.glsl");
		edit(project, a, "mine");
		project.persist();
		assertTrue(new File(root, "a.glsl").delete());

		assertNotNull(this.<Said>await(done ->
				project.reload(path("a.glsl"), done)));

		assertEquals("mine", a.text().toString());
		assertTrue(a.isModified());
		assertEquals("mine", text(open(), "a.glsl"));
	}

	@Test
	public void copyKeepsTextTypedBeforeItsResult() throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open();
		Document a = document(project, "a.glsl");
		edit(project, a, "mine");
		MemoryProjectFiles destination = new MemoryProjectFiles();
		destination.writable = true;
		project.copyTo(destination, List.of(path("a.glsl")), problems -> {
		});
		worker.run();

		edit(project, a, "later");
		settle();
		project.persist();
		settle();

		assertEquals("mine", destination.text("a.glsl"));
		assertEquals("later", a.text().toString());
		assertTrue(a.isModified());
		OpenProject reopened = open();
		assertEquals("later", text(reopened, "a.glsl"));
		assertEquals(Set.of(path("a.glsl")), reopened.unsaved());
	}

	// The screen that asked may be gone before the copy is: the copy is
	// made all the same, and what waits for it hears so.
	@Test
	public void copyAskedBeforeTheFolderClosesIsMadeAndAnswered()
			throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open();
		edit(project, document(project, "a.glsl"), "mine");
		MemoryProjectFiles destination = new MemoryProjectFiles();
		destination.writable = true;

		Map<ProjectPath, Said> problems = await(done -> {
			project.copyTo(destination, List.of(path("a.glsl")), done);
			project.close();
		});

		assertTrue(problems.containsKey(path("a.glsl")));
		assertNull(problems.get(path("a.glsl")));
		assertEquals("mine", destination.text("a.glsl"));
	}

	@Test
	public void copyAskedOfAClosedFolderIsAnsweredWithWhyNot()
			throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open();
		project.close();
		settle();
		MemoryProjectFiles destination = new MemoryProjectFiles();
		destination.writable = true;

		Map<ProjectPath, Said> problems = await(done -> project.copyTo(
				destination, List.of(path("a.glsl")), done));

		assertNotNull(problems.get(path("a.glsl")));
		assertNull(destination.text("a.glsl"));
	}

	@Test
	public void typingWithinTheDelayWritesTheJournalOnce()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		// The first text typed also keeps the text of the file, once.
		edit(project, a, "first");
		steps.later.run();
		settle();
		edit(project, a, "0");
		steps.later.run();
		int once = worker.size();
		settle();

		for (int i = 1; i <= 10; ++i) {
			edit(project, a, "" + i);
		}
		steps.later.run();

		assertEquals(once, worker.size());
		settle();
		assertEquals("10", journaled("a.glsl"));
	}

	@Test
	public void flushCompletesOnlyAfterTheJournalTookTheText()
			throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		List<String> flushed = new ArrayList<>();

		project.flush(() -> flushed.add(journaled("a.glsl")));
		main.run();

		assertTrue(flushed.isEmpty());
		settle();
		assertEquals(List.of("mine"), flushed);
	}

	@Test
	public void closeKeepsAnEditTheJournalRewritesItsRecordsFor()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		edit(project, a, "mine");
		project.persist();
		settle();
		String more = "x".repeat(20000);
		edit(project, a, more);

		project.close();
		settle();

		assertEquals(more, journaled("a.glsl"));
	}

	@Test
	public void flushCompletesOnlyOnceTheJournalHoldsTheLastEdit()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		edit(project, a, "mine");
		project.persist();
		settle();
		String more = "x".repeat(20000);
		edit(project, a, more);
		List<String> done = new ArrayList<>();

		project.flush(() -> done.add(journaled("a.glsl") + " " +
				project.unprotected()));
		settle();

		assertEquals(List.of(more + " null"), done);
	}

	@Test
	public void closeWritesWhatAFailedWriteDidNotWhoseAnswerNeverCame()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		// A file where the folder of the journal would be.
		File drafts = new File(new File(sessionsDir, id), "drafts");
		Files.write(drafts.toPath(), new byte[]{1});
		edit(project, a, "mine");
		project.persist();
		// The write failed; main has not heard yet.
		worker.run();
		assertTrue(drafts.delete());

		project.close();
		settle();

		assertEquals("mine", journaled("a.glsl"));
	}

	@Test
	public void flushAnswersForAWriteThatFailedUnheard() throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		File drafts = new File(new File(sessionsDir, id), "drafts");
		Files.write(drafts.toPath(), new byte[]{1});
		edit(project, a, "mine");
		project.persist();
		worker.run();
		assertTrue(drafts.delete());
		List<String> done = new ArrayList<>();

		project.flush(() -> done.add(journaled("a.glsl") + " " +
				project.unprotected()));
		settle();

		assertEquals(List.of("mine null"), done);
	}

	@Test
	public void closeRemovesTheJournalARemovalFailedToUnheard()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		edit(project, a, "mine");
		project.persist();
		settle();
		a.undo();
		// Nothing can be deleted from the folder now.
		File drafts = new File(new File(sessionsDir, id), "drafts");
		assertTrue(drafts.setWritable(false));
		project.persist();
		worker.run();
		assertTrue(drafts.setWritable(true));
		assertEquals(Set.of(path("a.glsl")), kept());

		project.close();
		settle();

		assertTrue(kept().isEmpty());
	}

	@Test
	public void closeKeepsTheSelectionMadeWhileAnotherWasOnItsWay()
			throws IOException {
		write("a.glsl", "a");
		write("b.glsl", "b");
		OpenProject project = open();
		project.show(path("a.glsl"));
		project.show(path("b.glsl"));
		project.runThisFile(path("b.glsl"));

		project.close();
		settle();

		ProjectSessions sessions = new ProjectSessions(sessionsDir);
		assertEquals(path("b.glsl"), sessions.shown(id));
		assertEquals(path("b.glsl"), sessions.running(id));
	}

	@Test
	public void tellsAndRetriesWhenTheProjectCannotBeKeptAsTheLastOpen()
			throws IOException {
		ProjectSessions sessions = new ProjectSessions(sessionsDir);
		assertTrue(sessions.remember(id, "name", "location", 1));
		OpenProject project = open();
		// A file cannot be renamed onto a folder.
		File last = new File(sessionsDir, "last");
		assertTrue(last.mkdir());

		project.remember();
		settle();
		assertNotNull(project.unkept());
		assertNull(sessions.last());

		assertTrue(last.delete());
		project.persist();
		settle();

		assertNull(project.unkept());
		assertEquals(id, sessions.last());
		assertTrue(sessions.recent(id).opened() > 1);
	}

	@Test
	public void switchingFilesAndRunningKeepTheTextAtOnce()
			throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		project.show(path("a.glsl"));
		settle();

		edit(project, a, "shown");
		project.show(path("main.frag"));
		settle();
		assertEquals("shown", journaled("a.glsl"));

		edit(project, a, "chosen");
		project.runThisFile(path("main.frag"));
		settle();
		assertEquals("chosen", journaled("a.glsl"));

		edit(project, a, "built");
		prepare(project);
		assertEquals("built", journaled("a.glsl"));
	}

	@Test
	public void selectionTheSessionCouldNotKeepIsSentAgain()
			throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		ProjectSessions sessions = new ProjectSessions(sessionsDir);
		// A file cannot be renamed onto a folder.
		File shown = new File(new File(sessionsDir, id), "shown");
		File running = new File(new File(sessionsDir, id), "running");
		assertTrue(shown.mkdir() && running.mkdir());

		project.show(path("main.frag"));
		project.runThisFile(path("main.frag"));
		settle();
		assertNotNull(project.unkept());

		assertTrue(shown.delete() && running.delete());
		project.persist();
		settle();

		assertNull(project.unkept());
		assertEquals(path("main.frag"), sessions.shown(id));
		assertEquals(path("main.frag"), sessions.running(id));
	}

	// The session ends with what is shown now, also when the file shown
	// goes back to what it keeps while a write of another is on its way.
	@Test
	public void aFenceKeepsTheFileShownNowOverTheWriteOnItsWay()
			throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		ProjectSessions sessions = new ProjectSessions(sessionsDir);
		project.show(path("main.frag"));
		settle();

		project.show(path("a.glsl"));
		project.show(path("main.frag"));
		flush(project);

		assertEquals(path("main.frag"), sessions.shown(id));
		assertNull(project.unkept());
	}

	@Test
	public void failedJournalWriteIsReportedAndRetriedOnTheNextFlush()
			throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		File drafts = new File(new File(sessionsDir, id), "drafts");
		assertTrue(!drafts.exists() || drafts.delete());
		Files.write(drafts.toPath(), new byte[]{1});

		flush(project);

		assertNotNull(project.unprotected());
		assertTrue(drafts.delete());
		flush(project);
		assertNull(project.unprotected());
		assertEquals("mine", journaled("a.glsl"));
	}

	@Test
	public void keepingEditsOverOneRevisionConflictsWithTheNext()
			throws IOException {
		OpenProject project = editedElsewhere();
		String seen = project.seen(path("a.glsl"));
		assertNotNull(seen);

		project.resolve(path("a.glsl"), OpenProject.Choice.KEEP, seen);
		settle();
		write("a.glsl", "again");

		assertTrue(save(project, true).get(path("a.glsl")) instanceof
				Conflict);
		assertEquals("again", read("a.glsl"));
		assertEquals(Set.of(path("a.glsl")), project.conflicts().keySet());
		project.resolve(path("a.glsl"), OpenProject.Choice.KEEP, seen);
		assertEquals(Set.of(path("a.glsl")), project.conflicts().keySet());
	}

	@Test
	public void cleanFileDeletedElsewhereKeepsItsTextAndIsNotBuilt()
			throws IOException {
		write(ProjectManifest.MAIN.toString(), SHADER);
		OpenProject project = open();
		Document main = shown(project, ProjectManifest.MAIN.toString());
		assertTrue(new File(root, ProjectManifest.MAIN.toString()).delete());

		refresh(project);

		assertEquals(FileTexts.Found.MISSING, project.found(ProjectManifest.MAIN));
		assertSame(main, project.document(ProjectManifest.MAIN));
		assertEquals(SHADER, main.text().toString());
		Preparation preparation = prepare(project);
		assertTrue(preparation == null || preparation.plan() == null);
	}

	@Test
	public void opensASessionOnceUntilItIsClosed() {
		LiveProjects live = live();
		OpenProject project = open(live, this::folder);

		assertSame(project, open(live, this::folder));
		assertEquals(OpenProject.Access.AVAILABLE,
				project.storage().access());
		project.close();
		assertNotSame(project, open(live, this::folder));
	}

	@Test
	public void reopeningAfterCloseReadsWhatTheProjectWroteLast()
			throws IOException {
		LiveProjects live = live();
		OpenProject project = open(live, this::folder);
		edit(project, document(project, "a.glsl", "stored"), "mine");
		project.close();
		OpenProject[] reopened = {null};

		live.open(id, this::folder, opened -> reopened[0] = opened);
		settle();

		assertEquals(Set.of(path("a.glsl")), reopened[0].unsaved());
		assertEquals("mine", text(reopened[0], "a.glsl"));
	}

	@Test
	public void openingIsAnsweredOnMainAfterWhatWasWrittenBefore()
			throws IOException {
		LiveProjects live = live();
		OpenProject project = open(live, this::folder);
		edit(project, document(project, "a.glsl", "stored"), "mine");
		// Its last writes wait on the worker.
		project.close();
		List<String> order = new ArrayList<>();
		List<OpenProject> reopened = new ArrayList<>();
		LiveProjects.Opener opener = locator -> {
			order.add("opened with " + journaled("a.glsl"));
			return folder(locator);
		};

		live.open(id, opener, opened -> {
			reopened.add(opened);
			order.add("answered");
		});
		live.open(id, opener, reopened::add);

		// Nothing ran yet: the caller was not held.
		assertTrue(order.isEmpty());
		worker.run();
		assertEquals(List.of("opened with mine"), order);
		assertTrue(reopened.isEmpty());
		main.run();
		assertEquals(List.of("opened with mine", "answered"), order);
		assertEquals(2, reopened.size());
		assertSame(reopened.get(0), reopened.get(1));
		assertNotSame(project, reopened.get(0));
	}

	@Test
	public void closingNeedsNothingOfTheWorkerWhileAnotherSessionOpens()
			throws IOException {
		LiveProjects live = live();
		OpenProject project = open(live, this::folder);
		String other = new ProjectSessions(sessionsDir).open(new Locator(
				Kind.DIRECTORY, temp.newFolder("other").getPath()));
		List<OpenProject> opened = new ArrayList<>();
		// On the worker and not run, as if held by slow storage.
		live.open(other, this::folder, opened::add);

		project.close();
		live.open(id, this::folder, opened::add);
		settle();

		assertEquals(2, opened.size());
		assertEquals(other, opened.get(0).id());
		assertNotSame(project, opened.get(1));
		// No method holds a lock a slow opener could keep from main.
		for (java.lang.reflect.Method method :
				LiveProjects.class.getDeclaredMethods()) {
			assertFalse(method.getName(), java.lang.reflect.Modifier
					.isSynchronized(method.getModifiers()));
		}
	}

	@Test
	public void noOneIsHandedAProjectAnotherCallerClosed() throws IOException {
		write("a.glsl", "stored");
		LiveProjects live = live();
		List<OpenProject> opened = new ArrayList<>();
		List<String> loaded = new ArrayList<>();

		// Both ask before it is open; the first closes what it gets.
		live.open(id, this::folder, project -> {
			opened.add(project);
			project.close();
		});
		live.open(id, this::folder, project -> {
			opened.add(project);
			project.load(path("a.glsl"), ProjectStore.UNKNOWN,
					problem -> loaded.add(project.document(path("a.glsl"))
							.text().toString()));
		});
		settle();

		assertEquals(2, opened.size());
		assertNotSame(opened.get(0), opened.get(1));
		assertEquals(List.of("stored"), loaded);
	}

	@Test
	public void sessionWhoseFilesAreGoneOpensWithItsDrafts()
			throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);

		OpenProject gone = open(live(), locator ->
				new SafProjects.Opened(null, null,
						Said.of(Said.Kind.FOLDER_GONE)));

		assertEquals(new OpenProject.Storage(OpenProject.Access.UNAVAILABLE,
				Said.of(Said.Kind.FOLDER_GONE)), gone.storage());
		assertEquals(Set.of(path("a.glsl")), gone.unsaved());
		assertEquals("mine", text(gone, "a.glsl"));
	}

	@Test
	public void loneDocumentRunsAsItsOwnEntry() {
		MemoryProjectFiles store = new MemoryProjectFiles();
		store.put("standalone.frag", SHADER);

		OpenProject project = OpenProject.open(id, store,
				path("standalone.frag"), null,
				new ProjectSessions(sessionsDir), worker, main, steps.timers,
				budget, null);

		assertEquals(path("standalone.frag"), project.running());
		assertNotNull(prepare(project).plan());
	}

	// A .frag opened alone reaches nothing beside it: it has no vertex
	// shader there and runs as any fragment shader.
	@Test
	public void aLoneFragmentShaderHasNoVertexShaderBesideIt() {
		FakeDocuments documents = new FakeDocuments();
		FakeDocuments.Node wave = documents.put("dir/wave.frag", SHADER);
		DocumentProjectFiles store = new DocumentProjectFiles(documents,
				wave.id, wave.name, true);
		OpenProject project = OpenProject.open(id, store, store.getPath(),
				null, new ProjectSessions(sessionsDir), worker, main,
				steps.timers, budget, null);
		Preparation preparation = prepare(project);
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		assertEquals(List.of(), preparation.diagnostics());
	}

	@Test
	public void refreshFindsWhatRunsFromTheManifestItTook()
			throws IOException {
		write(ProjectManifest.FILE.toString(), "{\"entry\":\"a.glsl\"}");
		write("a.glsl", SHADER);
		write("b.glsl", SHADER);
		OpenProject project = open();
		document(project, ProjectManifest.FILE.toString());
		assertEquals(path("a.glsl"), project.running());
		write(ProjectManifest.FILE.toString(), "{\"entry\":\"b.glsl\"}");

		refresh(project);

		assertEquals(path("b.glsl"), project.running());
	}

	@Test
	public void refreshDoesNotUndoAChoiceMadeMeanwhile()
			throws IOException {
		write("main.frag", SHADER);
		write("b.glsl", SHADER);
		OpenProject project = open();
		project.refresh(reread -> {
		});
		// Up to the entry found waiting on main.
		worker.run();
		main.run();
		worker.run();
		assertEquals(1, main.size());

		project.runThisFile(path("b.glsl"));
		settle();

		assertEquals(path("b.glsl"), project.running());
		assertEquals(path("b.glsl"),
				new ProjectSessions(sessionsDir).running(id));
	}

	// The session writes one thing at a time: it still names the shader
	// before when the end of the rename looks for what runs.
	@Test
	public void aShaderChosenWhileItIsRenamedStillRuns()
			throws IOException {
		write("a.frag", SHADER);
		write("b.frag", SHADER);
		OpenProject project = open();
		project.runThisFile(path("a.frag"));
		settle();

		project.rename(path("b.frag"), path("c.frag"), done -> {
		});
		project.remember();
		project.runThisFile(path("b.frag"));
		settle();

		assertEquals(path("c.frag"), project.running());
		assertEquals(path("c.frag"),
				new ProjectSessions(sessionsDir).running(id));
	}

	@Test
	public void buildAskedBeforeAnotherEntryIsNotDelivered()
			throws IOException {
		write("main.frag", SHADER);
		write("b.glsl", SHADER);
		OpenProject project = open();
		List<OpenProject.Build> builds = new ArrayList<>();
		project.prepare(BuiltinNames.ALL, builds::add);
		worker.run();

		project.runThisFile(path("b.glsl"));
		settle();

		assertTrue(builds.isEmpty());
		assertTrue(project.used().isEmpty());
		OpenProject.Build build = build(project);
		assertEquals(List.of(runs("b.glsl")),
				project.used());
		project.setDiagnostics(build, List.of(ProjectDiagnostic.error("e")));
		assertEquals(1, project.errors());
	}

	// A file that ran and failed is said so only of the text it has now,
	// and not once it draws.
	@Test
	public void aFileThatFailedIsSaidSoWhileItsTextIsTheSame()
			throws IOException {
		write("main.frag", SHADER);
		OpenProject project = open();
		Document main = document(project, "main.frag");
		ProjectPath at = path("main.frag");
		OpenProject.Build build = build(project);
		assertTrue(project.failed().isEmpty());

		project.setDiagnostics(build, List.of(ProjectDiagnostic.error("e")));
		assertEquals(Set.of(at), project.failed());

		write("new.frag", SHADER);
		refresh(project);
		assertEquals(Set.of(at), project.failed());

		project.setDiagnostics(build(project), List.of());
		assertTrue(project.failed().isEmpty());

		project.setDiagnostics(build(project),
				List.of(ProjectDiagnostic.error("e")));
		assertEquals(Set.of(at), project.failed());
		edit(project, main, main.text().toString() + " ");
		assertTrue(project.failed().isEmpty());
	}

	@Test
	public void refreshMakesABuildPreparedBeforeStale() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float one() { return 1.0; }\n");
		OpenProject project = open();
		document(project, "main.frag");
		OpenProject.Build build = build(project);

		assertTrue(new File(root, "lib.glsl").delete());
		refresh(project);
		project.setDiagnostics(build, List.of(ProjectDiagnostic.error("e")));

		assertEquals(0, project.errors());
	}

	@Test
	public void conflictFollowsWhatStorageHoldsNow() throws IOException {
		OpenProject project = editedElsewhere();
		ProjectPath a = path("a.glsl");
		String theirs = project.seen(a);
		List<String> heard = new ArrayList<>();
		project.setListener(Runnable::run, () -> heard.add(project.seen(a)));

		write("a.glsl", "newer");
		refresh(project);
		String newer = project.seen(a);

		assertNotEquals(theirs, newer);
		assertEquals(List.of(newer), heard);
		// A bar drawn for the revision before does nothing, and says why.
		for (OpenProject.Choice choice : OpenProject.Choice.values()) {
			Said[] why = {null};
			project.resolve(a, choice, theirs, said -> why[0] = said);
			settle();
			assertEquals(Said.Kind.CHANGED_AGAIN, why[0].kind());
		}
		assertEquals("mine", project.document(a).text().toString());

		// A reload that finds yet another revision shows that one.
		write("a.glsl", "newest");
		project.resolve(a, OpenProject.Choice.RELOAD, newer);
		settle();
		String newest = project.seen(a);
		assertEquals("mine", project.document(a).text().toString());
		assertNotEquals(newer, newest);
		project.resolve(a, OpenProject.Choice.RELOAD, newest);
		settle();
		assertEquals("newest", project.document(a).text().toString());
		assertTrue(project.conflicts().isEmpty());
	}

	@Test
	public void refreshSeesWhatStorageHoldsOfUnsavedFilesNotInMemory()
			throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		write("a.glsl", "theirs");
		OpenProject restarted = open();
		ProjectPath a = path("a.glsl");
		String theirs = restarted.seen(a);
		assertEquals(Set.of(a), restarted.conflicts().keySet());

		write("a.glsl", "newer");
		refresh(restarted);

		assertNotEquals(theirs, restarted.seen(a));
		assertNull(restarted.document(a));
		write("a.glsl", "stored");
		refresh(restarted);
		assertTrue(restarted.conflicts().isEmpty());
		assertEquals(Set.of(a), restarted.unsaved());
	}

	@Test
	public void unsavedTextStorageHoldsExactlyIsSaved() throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		edit(project, a, "mine");
		flush(project);

		write("a.glsl", "mine");
		refresh(project);

		assertFalse(a.isModified());
		assertTrue(project.conflicts().isEmpty());
		assertTrue(project.unsaved().isEmpty());
		assertTrue(kept().isEmpty());
		write("a.glsl", "theirs");
		refresh(project);
		assertEquals("theirs", a.text().toString());

		// The same after the process died between the save and its
		// adoption, also for a file not opened again.
		edit(project, a, "mine again");
		flush(project);
		write("a.glsl", "mine again");
		OpenProject restarted = open();
		assertTrue(restarted.unsaved().isEmpty());
		assertTrue(restarted.conflicts().isEmpty());
		assertTrue(kept().isEmpty());
		Document reopened = document(restarted, "a.glsl");
		assertEquals("mine again", reopened.text().toString());
		assertFalse(reopened.isModified());
	}

	@Test
	public void savedFileNotInMemoryLosesItsJournalOnMainsWord()
			throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		OpenProject restarted = open();

		Map<ProjectPath, Outcome> outcomes = save(restarted, true);

		assertTrue(outcomes.get(path("a.glsl")) instanceof Saved);
		assertEquals("mine", read("a.glsl"));
		assertTrue(restarted.unsaved().isEmpty());
		assertTrue(kept().isEmpty());
		assertNull(restarted.unprotected());
	}

	@Test
	public void typingBeforeAReadArrivesIsInConflictWithWhatItRead()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		write("a.glsl", "theirs");
		String theirs = ((ProjectFiles.Content) new DirectoryProjectFiles(
				root).read(a)).revision();

		project.refresh(reread -> {
		});
		worker.run();
		edit(project, document, "mine");
		settle();

		assertEquals("mine", document.text().toString());
		assertEquals(Set.of(a), project.conflicts().keySet());
		assertEquals(theirs, project.seen(a));

		// The same for a reload the user typed into.
		write("a.glsl", "newer");
		String newer = ((ProjectFiles.Content) new DirectoryProjectFiles(
				root).read(a)).revision();
		project.reload(a, problem -> {
		});
		worker.run();
		edit(project, document, "mine too");
		settle();
		assertEquals("mine too", document.text().toString());
		assertEquals(newer, project.seen(a));
	}

	@Test
	public void reloadThatWaitsKeepsTypingThatCameAfterItWasAsked()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "mine");
		project.persist();
		project.save(true, outcomes -> {
		});

		// The reload waits for the save; the user types meanwhile.
		project.reload(a, problem -> {
		});
		edit(project, document, "later");
		settle();

		assertEquals("later", document.text().toString());
		assertTrue(document.isModified());
		assertEquals("mine", read("a.glsl"));
		project.persist();
		settle();
		assertEquals("later", journaled("a.glsl"));
	}

	@Test
	public void reloadOfUnsavedTextNotInMemoryCanBeUndone()
			throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		OpenProject restarted = open();
		ProjectPath a = path("a.glsl");
		assertNull(restarted.document(a));

		Said problem = await(done -> restarted.reload(a, done));
		assertNull(problem);

		Document document = restarted.document(a);
		assertEquals("stored", document.text().toString());
		assertFalse(document.isModified());
		assertTrue(kept().isEmpty());
		document.undo();
		assertEquals("mine", document.text().toString());
		assertTrue(document.isModified());
	}

	@Test
	public void reloadKeepsWhatItReplacedWhateverBecomesOfTheHistory()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "mine");
		flush(project);
		noHistories();

		Said problem = await(done -> project.reload(a, done));

		assertNull(problem);
		assertEquals("stored", document.text().toString());
		assertFalse(document.isModified());
		// The file has no unsaved text and no journal, as the user asked.
		assertTrue(project.unsaved().isEmpty());
		assertNull(project.unprotected());
		assertTrue(project.settled(a));
		assertTrue(kept().isEmpty());
		// The process dies; undo of the file as stored leads back.
		Document restarted = document(open(), "a.glsl");
		assertEquals("stored", restarted.text().toString());
		assertFalse(restarted.isModified());
		restarted.undo();
		assertEquals("mine", restarted.text().toString());
		assertTrue(restarted.isModified());
	}

	@Test
	public void everythingTypedAfterAReloadIsKeptAndUndoLeadsBack()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "mine");
		flush(project);
		noHistories();
		assertNull(reload(project, a));

		// Three writes of the journal, each by its timer.
		for (String typed : List.of("typed 1", "typed 2", "typed 3")) {
			edit(project, document, typed);
			steps.later.run();
			settle();
			assertEquals(typed, journaled("a.glsl"));
			assertNull(project.unprotected());
			assertTrue(project.settled(a));
		}

		// The process dies in the foreground.
		Document restarted = document(open(), "a.glsl");
		assertEquals("typed 3", restarted.text().toString());
		assertTrue(restarted.isModified());
		restarted.undo();
		assertEquals("mine", restarted.text().toString());
		restarted.redo();
		assertEquals("typed 3", restarted.text().toString());
	}

	@Test
	public void textTypedAfterUndoingPastAReloadIsKeptAndSavedLikeAny()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "typed 0");
		edit(project, document, "mine");
		flush(project);
		noHistories();
		assertNull(reload(project, a));
		document.undo();
		document.undo();
		assertEquals("typed 0", document.text().toString());

		edit(project, document, "my new work");
		flush(project);

		assertEquals("my new work", journaled("a.glsl"));
		assertNull(project.unprotected());
		assertEquals("my new work", text(open(), "a.glsl"));
		// Saved, nothing of it is left: no journal, no warning, and a
		// restart shows the file as saved.
		OpenProject saving = open();
		document(saving, "a.glsl");
		assertTrue(save(saving, true).get(a) instanceof Saved);
		assertTrue(kept().isEmpty());
		assertNull(saving.unprotected());
		assertTrue(saving.unsaved().isEmpty());
		OpenProject restarted = open();
		assertTrue(restarted.unsaved().isEmpty());
		Document saved = document(restarted, "a.glsl");
		assertEquals("my new work", saved.text().toString());
		assertFalse(saved.isModified());
	}

	@Test
	public void reloadOfALargeFileLeavesTypingKept() throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		String line = "u".repeat(99) + "\n";
		String stored = line.replace('u', 's').repeat(21_000);
		Document document = shown(project, "a.glsl", stored);
		edit(project, document, line.repeat(21_000));
		flush(project);

		Said problem = await(done -> project.reload(a, done));

		// No history may keep both texts; the reload is made all the
		// same, and the text it replaced is kept beside the journal.
		assertNull(problem);
		assertTrue(document.historyChars() > Histories.MAX_CHARS);
		assertEquals(stored, document.text().toString());
		assertTrue(kept().isEmpty());
		assertEquals(line.repeat(21_000), new ProjectSessions(sessionsDir)
				.journal(id).replaced(a).get(0).text().toString());

		document.replace(0, 0, Text.of("my work of an hour "));
		steps.later.run();
		settle();
		assertNull(project.unprotected());
		flush(project);

		String reopened = text(open(), "a.glsl");
		assertTrue(reopened.startsWith("my work of an hour sss"));
	}

	@Test
	public void aSecondReloadKeepsWhatTheFirstReplacedToo()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		noHistories();
		edit(project, document, "first");
		assertNull(reload(project, a));
		edit(project, document, "second");
		assertNull(reload(project, a));
		assertEquals("stored", document.text().toString());

		Document restarted = document(open(), "a.glsl");

		assertEquals("stored", restarted.text().toString());
		restarted.undo();
		assertEquals("second", restarted.text().toString());
		restarted.undo();
		assertEquals("first", restarted.text().toString());
	}

	@Test
	public void typingAfterReloadWasAskedStaysAndNothingIsPutAside()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "mine");
		flush(project);
		project.reload(a, problem -> {
		});
		edit(project, document, "mine, and more");
		settle();

		assertEquals("mine, and more", document.text().toString());
		// The journal holds the newest text again, and the older one
		// was not replaced, so it is not kept as if it were.
		assertEquals("mine, and more", journaled("a.glsl"));
		assertTrue(new ProjectSessions(sessionsDir).journal(id)
				.replaced(a).isEmpty());
		Document restarted = document(open(), "a.glsl");
		assertEquals("mine, and more", restarted.text().toString());
		restarted.undo();
		assertEquals("mine", restarted.text().toString());
		restarted.undo();
		assertEquals("stored", restarted.text().toString());
		assertFalse(restarted.canUndo());
	}

	@Test
	public void aProcessDyingInAReloadGivesTheFileAsStoredAndUndo()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		project.reload(a, problem -> {
		});
		// The worker put the journal aside; main never heard.
		worker.run();
		steps.main.clear();

		OpenProject restarted = open();

		assertTrue(restarted.unsaved().isEmpty());
		Document document = document(restarted, "a.glsl");
		assertEquals("stored", document.text().toString());
		assertFalse(document.isModified());
		document.undo();
		assertEquals("mine", document.text().toString());
	}

	@Test
	public void aJournalOfBeforeThatHeldReplacedTextBecomesUndo()
			throws IOException {
		ProjectPath a = path("a.glsl");
		write("a.glsl", "stored");
		Journal before = new ProjectSessions(sessionsDir).journal(id).own();
		assertTrue(before.snapshot(new Journal.Header(a, "sha256:0", false,
				null, true), 3, Text.of("mine")));

		OpenProject project = open();

		// The file is as stored, which the reload asked for, and the
		// text is one undo away.
		assertTrue(project.unsaved().isEmpty());
		Document document = document(project, "a.glsl");
		assertEquals("stored", document.text().toString());
		document.undo();
		assertEquals("mine", document.text().toString());
		assertTrue(document.isModified());
		document.redo();

		// Without a stored file to show, it stays unsaved text.
		project.close();
		settle();
		ProjectPath b = path("b.glsl");
		before = new ProjectSessions(sessionsDir).journal(id).own();
		assertTrue(before.snapshot(new Journal.Header(b, "sha256:0", false,
				null, true), 3, Text.of("theirs gone")));
		OpenProject next = open();
		assertEquals(Set.of(b), next.unsaved());
		assertEquals("theirs gone", text(next, "b.glsl"));
	}

	@Test
	public void whatAReloadReplacedOfAFileThatIsGoneComesBackAsItsUnsavedText()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		assertNull(reload(project, a));
		assertTrue(project.unsaved().isEmpty());
		// The process dies, and another app deletes the file.
		assertTrue(new File(root, "a.glsl").delete());

		OpenProject restarted = open();

		// No stored text is left for undo to lead back from: the text
		// is listed as unsaved text of a file that is not there.
		assertEquals(Set.of(a), restarted.unsaved());
		assertEquals(Said.of(Said.Kind.FILE_DELETED),
				restarted.conflicts().get(a));
		Document document = document(restarted, "a.glsl");
		assertEquals("mine", document.text().toString());
		assertTrue(document.isModified());
		// Kept, it is saved like any.
		restarted.resolve(a, OpenProject.Choice.KEEP, restarted.seen(a));
		assertTrue(save(restarted, true).get(a) instanceof Saved);
		assertEquals("mine", read("a.glsl"));
	}

	@Test
	public void typingWhereAJournalCouldNotBeReadKeepsWhatItHolds()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, shown(project, "a.glsl", "stored"), "hidden work");
		flush(project);
		// The process dies; the journal cannot be read when the file is
		// opened again, so the stored text is shown.
		disk.denied = true;
		OpenProject unread = open();
		Document fallback = shown(unread, "a.glsl");
		assertEquals("stored", fallback.text().toString());
		assertNotNull(unread.unreadable(a));
		assertFalse(unread.damaged(a));
		disk.denied = false;

		// Typed into, without Discard and without Try again.
		edit(unread, fallback, "typed in its place");
		flush(unread);
		assertEquals("typed in its place", journaled("a.glsl"));

		// What the journal held was never shown, saved or given up: it
		// is kept, and undo leads to it once it can be read.
		Document reopened = document(open(), "a.glsl");
		assertEquals("typed in its place", reopened.text().toString());
		reopened.undo();
		assertEquals("hidden work", reopened.text().toString());
	}

	@Test
	public void aRenameThatCouldNotBeFollowedNeverCostsEitherText()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		ProjectPath b = path("b.glsl");
		edit(project, shown(project, "a.glsl", "stored"), "before rename");
		flush(project);
		// Storage renamed the file and the process died before the
		// journal followed; when it opens again nothing can be written.
		Journal journal = new ProjectSessions(sessionsDir).journal(id).own();
		assertTrue(journal.setNote(journal.noted(new Journal.Move(a, b))));
		assertTrue(new File(root, "a.glsl").renameTo(
				new File(root, "b.glsl")));
		disk.full = true;
		OpenProject failed = open();
		disk.full = false;
		// The text is still that of a.glsl, which is gone, and is
		// edited on; b.glsl is opened and edited by itself.
		edit(failed, document(failed, "a.glsl"), "after failed recovery");
		edit(failed, document(failed, "b.glsl"), "new b");
		flush(failed);

		OpenProject next = open();

		// Two texts, neither a successor of the other: both are there.
		assertEquals(Set.of(a, b), next.unsaved());
		assertEquals("after failed recovery", text(next, "a.glsl"));
		assertEquals("new b", text(next, "b.glsl"));
	}

	@Test
	public void aDeletionReplayedNeverTakesTextTypedAfterIt()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		edit(project, document, "delete this");
		flush(project);
		// The stored file goes, its journal cannot be removed.
		disk.undeleted = true;
		List<OpenProject.Moved> outcomes = new ArrayList<>();
		project.delete(a, Map.of(a, document.revision()), outcomes::add);
		edit(project, document, "typed after the deletion");
		settle();
		assertTrue(outcomes.get(0) instanceof OpenProject.Deleted);
		flush(project);
		assertEquals("typed after the deletion", journaled("a.glsl"));
		disk.undeleted = false;

		OpenProject next = open();

		// The deletion was for the text it was asked for, not this one.
		assertEquals(Set.of(a), next.unsaved());
		assertEquals("typed after the deletion", text(next, "a.glsl"));
	}

	// Delete a.glsl with its unsaved text while nothing of the session
	// can be deleted, so that its journal stays, noted to go.
	private OpenProject deletedButForItsJournal() throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		edit(project, document, "doomed");
		flush(project);
		disk.undeleted = true;
		List<OpenProject.Moved> outcomes = new ArrayList<>();
		project.delete(a, Map.of(a, document.revision()), outcomes::add);
		settle();
		assertTrue(outcomes.get(0) instanceof OpenProject.Deleted);
		assertFalse(new File(root, "a.glsl").exists());
		assertEquals("doomed", journaled("a.glsl"));
		return project;
	}

	@Test
	public void textTypedIntoWhatADeletionLeftBehindIsAnotherText()
			throws IOException {
		deletedButForItsJournal();
		ProjectPath a = path("a.glsl");
		// The process dies, and the opening after it cannot delete
		// either: the text is listed again, as of a file that is gone.
		OpenProject opened = open();
		disk.undeleted = false;
		assertEquals(Set.of(a), opened.unsaved());
		Document document = document(opened, "a.glsl");
		assertEquals("doomed", document.text().toString());

		// The user goes on with it.
		edit(opened, document, "doomed, and rescued");
		flush(opened);
		assertNull(opened.unprotected());
		assertTrue(opened.settled(a));
		assertEquals("doomed, and rescued", journaled("a.glsl"));

		// The deletion, finished at the next opening, takes what it
		// was asked for and not this.
		OpenProject next = open();
		assertEquals(Set.of(a), next.unsaved());
		assertEquals("doomed, and rescued", text(next, "a.glsl"));
		assertNull(new ProjectSessions(sessionsDir).journal(id).note());
	}

	@Test
	public void textKeptOfWhatADeletionLeftBehindIsAnotherText()
			throws IOException {
		deletedButForItsJournal();
		ProjectPath a = path("a.glsl");
		OpenProject opened = open();
		disk.undeleted = false;
		// Kept from its row, without opening it.
		assertNotNull(opened.conflict(a));
		opened.resolve(a, OpenProject.Choice.KEEP, opened.seen(a));
		settle();
		assertNull(opened.unprotected());

		OpenProject next = open();
		assertEquals(Set.of(a), next.unsaved());
		assertEquals("doomed", text(next, "a.glsl"));
	}

	@Test
	public void aNewFileOfADeletedNameKeepsWhatIsTypedIntoIt()
			throws IOException {
		OpenProject project = deletedButForItsJournal();
		ProjectPath a = path("a.glsl");
		// A new file of the name, opened while the journal of the old
		// one still cannot go.
		Document document = shown(project, "a.glsl", "new file");
		edit(project, document, "work in the new a");
		flush(project);
		assertTrue(project.settled(a));
		assertEquals("work in the new a", journaled("a.glsl"));

		// Deleting works again. Whatever the worker does next, the
		// deletion is over: the name has another file.
		disk.undeleted = false;
		refresh(project);
		assertTrue(project.settled(a));
		assertEquals("work in the new a", journaled("a.glsl"));

		OpenProject next = open();
		assertEquals(Set.of(a), next.unsaved());
		assertEquals("work in the new a", text(next, "a.glsl"));
	}

	@Test
	public void aNewFileOfARenamedFilesOldNameKeepsBothTexts()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		ProjectPath b = path("b.glsl");
		Document renamed = shown(project, "a.glsl", "stored");
		edit(project, renamed, "renamed text");
		flush(project);
		List<OpenProject.Moved> outcomes = new ArrayList<>();
		project.rename(a, b, outcomes::add);
		// Storage renames; then nothing of the session can be renamed,
		// so the journal cannot follow.
		while (!new File(root, "b.glsl").exists()) {
			assertTrue(worker.step() || main.step());
		}
		disk.unrenamed = true;
		settle();
		assertTrue(outcomes.get(0) instanceof OpenProject.Renamed);
		edit(project, renamed, "renamed text, more at b");
		flush(project);
		assertNotNull("told: not where it would be written",
				project.unprotected());

		// A new file of the old name, typed into.
		Document document = shown(project, "a.glsl", "new file");
		edit(project, document, "work in the new a");
		flush(project);

		// Renaming works again: the journal follows to b.glsl, and
		// what was typed into the new file is not part of it.
		disk.unrenamed = false;
		refresh(project);
		flush(project);
		assertNull(project.unprotected());
		assertEquals("work in the new a", journaled("a.glsl"));
		assertEquals("renamed text, more at b", journaled("b.glsl"));

		OpenProject next = open();
		assertEquals(Set.of(a, b), next.unsaved());
		assertEquals("work in the new a", text(next, "a.glsl"));
		assertEquals("renamed text, more at b", text(next, "b.glsl"));
	}

	@Test
	public void unsavedTextMissedWhileItsFolderCouldNotBeListedIsFoundLater()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, shown(project, "a.glsl", "stored"), "hidden");
		flush(project);
		assertTrue(new File(root, "a.glsl").delete());
		disk.unlisted = true;

		OpenProject unlisted = open();

		// Not known, and said so: it is not told that all is held.
		assertTrue(unlisted.unsaved().isEmpty());
		assertNotNull(unlisted.unprotected());
		disk.unlisted = false;
		refresh(unlisted);
		assertEquals(Set.of(a), unlisted.unsaved());
		assertNull(unlisted.unprotected());
		assertEquals("hidden", text(unlisted, "a.glsl"));
	}

	@Test
	public void reloadOfTextNotInMemoryKeepsWhatAnEarlierCallerTypes()
			throws IOException {
		budget = 0;
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, shown(project, "a.glsl", "stored"), "mine");
		flush(project);
		shown(project, "b.glsl", "b");
		assertNull(project.document(a));

		// Someone asked for the file before, and types once it is there.
		project.load(a, ProjectStore.UNKNOWN, problem -> {
			project.show(a);
			edit(project, a.toString(), "later");
		});
		project.reload(a, problem -> {
		});
		settle();

		assertEquals("later", project.document(a).text().toString());
		assertTrue(project.document(a).isModified());
		flush(project);
		assertEquals("later", journaled("a.glsl"));
	}

	@Test
	public void reloadThatCannotReadSeesWhatIsThereInstead()
			throws IOException {
		OpenProject project = editedElsewhere();
		ProjectPath a = path("a.glsl");
		String theirs = project.seen(a);
		List<Said> heard = new ArrayList<>();
		project.setListener(Runnable::run, () -> heard.add(
				project.conflicts().get(a)));
		assertTrue(new File(root, "a.glsl").delete());

		project.resolve(a, OpenProject.Choice.RELOAD, theirs);
		settle();

		assertEquals(FileTexts.Found.MISSING, project.found(a));
		assertNull(project.seen(a));
		assertEquals(List.of(Said.of(Said.Kind.FILE_DELETED)), heard);
		assertEquals("mine", project.document(a).text().toString());
		Said problem = await(done -> project.reload(a, done));
		assertNotNull(problem);
	}

	@Test
	public void explicitSaveCreatesTheFileShownAgainAndSaysSo()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		// Deleted while the app is in front: no check saw it yet.
		assertTrue(new File(root, "a.glsl").delete());

		assertTrue(save(project, false).isEmpty());
		assertFalse(new File(root, "a.glsl").exists());
		assertTrue(save(project, true).get(a) instanceof
				OpenProject.Created);

		assertEquals("stored", read("a.glsl"));
		assertEquals(FileTexts.Found.SAME, project.found(a));
		assertFalse(document.isModified());
		// As it is in storage, nothing is told and nothing written.
		assertTrue(save(project, true).isEmpty());

		// A file that is there again is taken, not written over.
		assertTrue(new File(root, "a.glsl").delete());
		refresh(project);
		write("a.glsl", "theirs");
		assertTrue(save(project, true).get(a) instanceof
				OpenProject.Reread);
		assertEquals("theirs", read("a.glsl"));
		assertEquals("theirs", document.text().toString());
		document.undo();
		assertEquals("stored", document.text().toString());
	}

	@Test
	public void saveNeverBringsBackAFileWithoutUnsavedTextThatIsNotShown()
			throws IOException {
		OpenProject project = open();
		ProjectPath b = path("b.glsl");
		write("deleted.glsl", "gone");
		document(project, "deleted.glsl");
		document(project, "b.glsl", "bee");
		Document a = shown(project, "a.glsl", "stored");
		// Renamed and deleted by another app while the app is in front.
		assertTrue(new File(root, "b.glsl").renameTo(
				new File(root, "c.glsl")));
		assertTrue(new File(root, "deleted.glsl").delete());
		edit(project, a, "typed");

		Map<ProjectPath, Outcome> outcomes = save(project, true);

		assertEquals(Set.of(path("a.glsl")), outcomes.keySet());
		assertTrue(outcomes.get(path("a.glsl")) instanceof Saved);
		assertFalse(new File(root, "b.glsl").exists());
		assertFalse(new File(root, "deleted.glsl").exists());
		assertEquals("bee", read("c.glsl"));

		// Seen to be gone, they are no files of the folder anymore, and
		// a save still writes nothing.
		refresh(project);
		assertNull(project.document(b));
		assertNull(project.document(path("deleted.glsl")));
		edit(project, a, "typed more");
		assertEquals(Set.of(path("a.glsl")),
				save(project, true).keySet());
		assertFalse(new File(root, "b.glsl").exists());
		assertFalse(new File(root, "deleted.glsl").exists());
	}

	@Test
	public void saveMakesNoFolderThatWasDeletedOrRenamedElsewhere()
			throws IOException {
		OpenProject project = open();
		File notes = new File(root, "notes");
		File lib = new File(root, "lib");
		assertTrue(notes.mkdirs() && lib.mkdirs());
		document(project, "notes/x.glsl", "ex");
		document(project, "lib/y.glsl", "why");
		Document a = shown(project, "a.glsl", "stored");
		assertTrue(delete(notes));
		assertTrue(lib.renameTo(new File(root, "lib2")));
		edit(project, a, "typed");

		Map<ProjectPath, Outcome> outcomes = save(project, true);

		assertEquals(Set.of(path("a.glsl")), outcomes.keySet());
		assertFalse(notes.exists());
		assertFalse(lib.exists());
		assertEquals("why", read("lib2/y.glsl"));
	}

	@Test
	public void keepIsNotTakenForAFileThatIsNoTextAnymore()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		edit(project, document, "mine");
		// Another app puts a picture in its place.
		byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0,
				0, 0, 0};
		Files.write(new File(root, "a.glsl").toPath(), png);
		refresh(project);

		assertEquals(FileTexts.Found.NOT_TEXT, project.found(a));
		assertNotNull(project.conflict(a));
		project.resolve(a, OpenProject.Choice.KEEP, project.seen(a));
		project.resolve(a, OpenProject.Choice.RELOAD, project.seen(a));
		settle();

		// Nothing was decided: the text stays, and no save writes over
		// what is there.
		assertEquals("mine", document.text().toString());
		assertNotNull(project.conflict(a));
		assertTrue(save(project, true).get(a) instanceof Conflict);
		assertArrayEquals(png, Files.readAllBytes(
				new File(root, "a.glsl").toPath()));
	}

	@Test
	public void keepIsForTheRevisionSeenAlsoAfterARestartAndAnAutoSave()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, shown(project, "a.glsl", "stored"), "mine");
		flush(project);
		write("a.glsl", "theirs 1");
		refresh(project);
		project.resolve(a, OpenProject.Choice.KEEP, project.seen(a));
		flush(project);

		// The process dies; another app writes again before any save.
		OpenProject restarted = open();
		write("a.glsl", "theirs 2");
		shown(restarted, "a.glsl");

		// Any save finds a revision nobody consented to.
		assertTrue(save(restarted, false).get(a) instanceof Conflict);
		assertEquals("theirs 2", read("a.glsl"));
		assertTrue(save(restarted, true).get(a) instanceof Conflict);
		assertEquals("theirs 2", read("a.glsl"));
		assertNotNull(restarted.conflict(a));
		// Asked again, for what is there now.
		restarted.resolve(a, OpenProject.Choice.KEEP, restarted.seen(a));
		assertTrue(save(restarted, false).get(a) instanceof Saved);
		assertEquals("mine", read("a.glsl"));
	}

	@Test
	public void aSaveIsDecidedWhenItRunsNotWhenItWasAskedFor()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		edit(project, document, "mine");
		flush(project);
		// A look at storage is under way; the save nobody asked for
		// waits behind it. Meanwhile the text is undone and another app
		// deletes the file.
		project.refresh(reread -> {
		});
		List<Map<ProjectPath, Outcome>> saved = new ArrayList<>();
		project.save(false, saved::add);
		document.undo();
		assertFalse(document.isModified());
		assertTrue(new File(root, "a.glsl").delete());
		settle();

		// Without unsaved text when it runs, it writes nothing.
		assertEquals(List.of(Map.of()), saved);
		assertFalse(new File(root, "a.glsl").exists());
		assertEquals(FileTexts.Found.MISSING, project.found(a));
	}

	@Test
	public void unsavedTextOfAFileDeletedElsewhereIsWrittenOnlyOnceKept()
			throws IOException {
		OpenProject project = open();
		ProjectPath b = path("b.glsl");
		Document document = document(project, "b.glsl", "bee");
		shown(project, "a.glsl", "stored");
		edit(project, document, "typed");
		assertTrue(new File(root, "b.glsl").delete());

		assertTrue(save(project, true).get(b) instanceof Conflict);
		assertFalse(new File(root, "b.glsl").exists());

		project.resolve(b, OpenProject.Choice.KEEP, project.seen(b));
		assertTrue(save(project, true).get(b) instanceof Saved);
		assertEquals("typed", read("b.glsl"));
	}

	@Test
	public void closeKeepsTheTextAndIgnoresWhatArrivesLater()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored");
		edit(project, a, "mine");
		List<Said> loaded = new ArrayList<>();
		project.load(path("b.glsl"), ProjectStore.UNKNOWN, loaded::add);

		project.close();
		settle();
		steps.later.run();

		assertTrue(loaded.isEmpty());
		assertEquals(0, worker.size());
		assertEquals("mine", journaled("a.glsl"));
	}

	@Test
	public void reloadOfARevisionNoLongerStoredKeepsTheText()
			throws IOException {
		OpenProject project = editedElsewhere();
		String seen = project.seen(path("a.glsl"));
		write("a.glsl", "again");

		project.resolve(path("a.glsl"), OpenProject.Choice.RELOAD, seen);
		settle();

		assertEquals("mine", project.document(path("a.glsl")).text()
				.toString());
		assertEquals(Set.of(path("a.glsl")), project.unsaved());
	}

	@Test
	public void copyWritesTheCurrentTextsAndLeavesTheProjectAsItIs()
			throws IOException {
		write("b.glsl", "stored b");
		write("c.glsl", "stored c");
		OpenProject project = open();
		Document a = document(project, "a.glsl", "stored a");
		edit(project, a, "mine");
		flush(project);
		MemoryProjectFiles destination = new MemoryProjectFiles();
		destination.writable = true;
		destination.put("c.glsl", "taken");

		Map<ProjectPath, Said> problems = await(done -> project.copyTo(
				destination, List.of(path("a.glsl"), path("b.glsl"),
						path("c.glsl"), path("gone.glsl")), done));

		assertEquals("mine", destination.text("a.glsl"));
		assertEquals("stored b", destination.text("b.glsl"));
		assertEquals("taken", destination.text("c.glsl"));
		assertNull(problems.get(path("a.glsl")));
		assertNull(problems.get(path("b.glsl")));
		assertNotNull(problems.get(path("c.glsl")));
		assertNotNull(problems.get(path("gone.glsl")));
		assertTrue(a.isModified());
		assertEquals("mine", journaled("a.glsl"));
		assertEquals(Set.of(path("a.glsl")), project.unsaved());
		assertEquals("stored a", read("a.glsl"));
	}

	@Test
	public void copiesTheUnsavedTextOfASessionWhoseFilesAreGone()
			throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		OpenProject gone = open(live(), locator ->
				new SafProjects.Opened(null, null,
						Said.of(Said.Kind.FOLDER_GONE)));
		MemoryProjectFiles destination = new MemoryProjectFiles();
		destination.writable = true;

		Map<ProjectPath, Said> problems = await(done -> gone.copyTo(
				destination, List.of(path("a.glsl")), done));

		assertNull(problems.get(path("a.glsl")));
		assertEquals("mine", destination.text("a.glsl"));
	}

	@Test
	public void keptEditsAreWrittenByAnySave() throws IOException {
		OpenProject project = editedElsewhere();

		project.resolve(path("a.glsl"), OpenProject.Choice.KEEP,
				project.seen(path("a.glsl")));

		assertTrue(project.conflicts().isEmpty());
		assertTrue(save(project, false).get(path("a.glsl")) instanceof Saved);
		assertEquals("mine", read("a.glsl"));
		assertTrue(project.unsaved().isEmpty());
	}

	@Test
	public void onlyTextNoSaveTakesByItselfIsStuck() throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		document.replace(0, 0, Text.of("typed "));
		assertEquals(Set.of(a), project.unsaved());
		assertEquals(Set.of(), project.stuck());

		// No file can hold it.
		document.replace(0, 0, Text.of("\ud800"));
		assertTrue(save(project, false).get(a) instanceof Failed);
		assertEquals(Set.of(a), project.stuck());
		document.replace(0, 1, Text.of(""));
		assertTrue(save(project, false).get(a) instanceof Saved);
		assertEquals(Set.of(), project.stuck());

		document.replace(0, 0, Text.of("mine "));
		write("a.glsl", "theirs");
		refresh(project);
		assertEquals(Set.of(a), project.stuck());
		project.resolve(a, OpenProject.Choice.KEEP, project.seen(a));
		assertEquals(Set.of(), project.stuck());
	}

	@Test
	public void aPauseInTypingIsToldOnce() throws IOException {
		OpenProject project = open();
		Document document = shown(project, "a.glsl", "stored");
		int[] paused = {0};
		project.setPaused(() -> ++paused[0]);
		document.replace(0, 0, Text.of("x"));
		document.replace(0, 0, Text.of("y"));
		assertEquals(0, paused[0]);
		while (steps.later.size() > 0) {
			steps.later.run();
			settle();
		}
		assertEquals(1, paused[0]);
		project.setPaused(null);
		document.replace(0, 0, Text.of("z"));
		while (steps.later.size() > 0) {
			steps.later.run();
			settle();
		}
		assertEquals(1, paused[0]);
	}

	@Test
	public void savesNothingOfAFileInConflict() throws IOException {
		OpenProject project = editedElsewhere();

		assertTrue(save(project, true).get(path("a.glsl")) instanceof
				Conflict);

		assertEquals("theirs", read("a.glsl"));
		assertEquals(Set.of(path("a.glsl")), project.unsaved());
	}

	@Test
	public void keptEditsStayKeptAfterARestart() throws IOException {
		OpenProject project = editedElsewhere();
		project.resolve(path("a.glsl"), OpenProject.Choice.KEEP,
				project.seen(path("a.glsl")));
		flush(project);

		OpenProject restarted = open();

		assertTrue(restarted.conflicts().isEmpty());
		assertTrue(save(restarted, false).get(path("a.glsl")) instanceof
				Saved);
		assertEquals("mine", read("a.glsl"));
		assertTrue(kept().isEmpty());
	}

	@Test
	public void keepingEditsOfAFileDeletedElsewhereCreatesItAgain()
			throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open();
		edit(project, document(project, "a.glsl"), "mine");
		assertTrue(new File(root, "a.glsl").delete());
		refresh(project);
		assertEquals(Said.of(Said.Kind.FILE_DELETED),
				project.conflicts().get(path("a.glsl")));
		assertNull(project.seen(path("a.glsl")));

		project.resolve(path("a.glsl"), OpenProject.Choice.KEEP, null);

		assertTrue(save(project, true).get(path("a.glsl")) instanceof Saved);
		assertEquals("mine", read("a.glsl"));
	}

	@Test
	public void fileChangedWhileTheProcessWasDeadIsInConflict()
			throws IOException {
		OpenProject project = open();
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		write("a.glsl", "theirs");

		OpenProject restarted = open();

		assertEquals(Set.of(path("a.glsl")), restarted.conflicts().keySet());
		assertNotNull(restarted.seen(path("a.glsl")));
		assertEquals("mine", text(restarted, "a.glsl"));
		assertTrue(save(restarted, true).get(path("a.glsl")) instanceof
				Conflict);
		assertEquals("theirs", read("a.glsl"));
	}

	@Test
	public void buildsAFileNotInMemoryFromItsJournal() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "// lib\n");
		OpenProject project = open();
		edit(project, document(project, "lib.glsl"), "// edited\n");
		flush(project);

		OpenProject restarted = open();

		assertNull(restarted.document(path("lib.glsl")));
		assertEquals("// edited\n", built(prepare(restarted), "lib.glsl"));
		assertEquals("// lib\n", read("lib.glsl"));
	}

	@Test
	public void refreshGivesCleanDocumentsTheChangedFile()
			throws IOException {
		write("a.glsl", "a");
		write("b.glsl", "b");
		OpenProject project = open();
		Document a = document(project, "a.glsl");
		Document b = document(project, "b.glsl");
		edit(project, b, "b!");
		write("a.glsl", "a2");

		assertEquals(Set.of(path("a.glsl")), refresh(project));

		assertSame(a, project.document(path("a.glsl")));
		assertEquals("a2", a.text().toString());
		assertFalse(a.isModified());
		assertEquals("b!", b.text().toString());
		assertTrue(project.conflicts().isEmpty());
		assertTrue(refresh(project).isEmpty());
		edit(project, a, "a3");
		assertTrue(save(project, false).get(path("a.glsl")) instanceof Saved);
		assertEquals("a3", read("a.glsl"));
		a.undo();
		a.undo();
		assertEquals("a", a.text().toString());
		assertTrue(a.isModified());
	}

	@Test
	public void refreshForgetsWhatListingsTold() {
		FailingFiles store = new FailingFiles(new DirectoryProjectFiles(root));
		OpenProject project = open(store);

		refresh(project);

		assertEquals(1, store.forgotten);
	}

	@Test
	public void budgetHoldsAfterUndoToClean() throws IOException {
		budget = 3 * OpenProject.cost(new Document(Text.of("0")));
		OpenProject project = open();
		List<Document> edited = new ArrayList<>();
		for (int i = 0; i < 5; ++i) {
			ProjectPath file = path(i + ".glsl");
			write(file.toString(), "" + i);
			// Edited as soon as it is there.
			project.load(file, ProjectStore.UNKNOWN, problem -> {
				Document document = project.document(file);
				edit(project, document, "edited " + file);
				edited.add(document);
			});
			settle();
		}
		project.show(path("4.glsl"));
		// Kept while the journal does not hold them.
		assertTrue(used(project) > budget);

		for (Document document : edited) {
			document.undo();
		}
		flush(project);

		assertTrue(used(project) <= budget);
		assertTrue(project.unsaved().isEmpty());
		assertNull(project.document(path("0.glsl")));
	}

	@Test
	public void modifiedFileDroppedFromMemoryReopensAsItWas()
			throws IOException {
		budget = OpenProject.cost(new Document(Text.of("0")));
		OpenProject project = open();
		Document a = shown(project, "a.glsl", "stored");
		edit(project, a, "mine");
		write("a.glsl", "theirs");
		refresh(project);
		flush(project);
		shown(project, "b.glsl", "b");

		assertNull(project.document(path("a.glsl")));
		assertEquals(Set.of(path("a.glsl")), project.unsaved());
		assertEquals(Set.of(path("a.glsl")), project.conflicts().keySet());
		Document reopened = shown(project, "a.glsl");
		assertNotSame(a, reopened);
		assertEquals("mine", reopened.text().toString());
		assertTrue(reopened.isModified());
		assertTrue(save(project, true).get(path("a.glsl")) instanceof
				Conflict);
		assertEquals("theirs", read("a.glsl"));
	}

	@Test
	public void undoAfterReopeningEqualsUndoBeforeTheDrop()
			throws IOException {
		budget = OpenProject.cost(new Document(Text.of("0")));
		OpenProject project = open();
		Document a = shown(project, "a.glsl", "one");
		edit(project, a, "two");
		edit(project, a, "three");
		a.select(1, 2);
		flush(project);
		shown(project, "b.glsl", "b");
		assertNull(project.document(path("a.glsl")));

		Document reopened = shown(project, "a.glsl");

		assertEquals("three", reopened.text().toString());
		assertEquals(new Document.Selection(1, 2), reopened.selection());
		assertTrue(reopened.isModified());
		reopened.undo();
		assertEquals("two", reopened.text().toString());
		reopened.undo();
		assertEquals("one", reopened.text().toString());
		assertFalse(reopened.canUndo());
		// The history does not tell which text is the stored one; a look
		// at storage when the file opened does.
		assertFalse(reopened.isModified());
		assertTrue(project.unsaved().isEmpty());
		reopened.redo();
		assertTrue(reopened.isModified());
	}

	@Test
	public void reopenedUnsavedTextIsSavedWhereUndoFindsTheSavedText()
			throws IOException {
		budget = OpenProject.cost(new Document(Text.of("0")));
		OpenProject project = open();
		Document a = shown(project, "a.glsl", "one");
		edit(project, a, "two");
		assertTrue(save(project, true).get(path("a.glsl")) instanceof Saved);
		edit(project, a, "three");
		flush(project);
		shown(project, "b.glsl", "b");
		assertNull(project.document(path("a.glsl")));

		Document reopened = shown(project, "a.glsl");

		assertTrue(reopened.isModified());
		reopened.undo();
		assertEquals("two", reopened.text().toString());
		assertFalse(reopened.isModified());
		// Past the save, and back with the same text typed again: a new
		// place in the history, unsaved like any edit.
		reopened.undo();
		assertTrue(reopened.isModified());
		reopened.redo();
		assertFalse(reopened.isModified());
		edit(project, reopened, "three");
		edit(project, reopened, "two");
		assertTrue(reopened.isModified());
	}

	@Test
	public void reopenedUnsavedTextStaysUnsavedWhenStorageChanged()
			throws IOException {
		budget = OpenProject.cost(new Document(Text.of("0")));
		OpenProject project = open();
		Document a = shown(project, "a.glsl", "one");
		edit(project, a, "two");
		flush(project);
		shown(project, "b.glsl", "b");
		write("a.glsl", "theirs");

		Document reopened = shown(project, "a.glsl");

		// Storage does not hold the base anymore: the user decides
		// about that, as before the drop.
		reopened.undo();
		assertEquals("one", reopened.text().toString());
		assertTrue(reopened.isModified());
	}

	// Killed from the background, after the flush when the app went
	// there, and opened again without close.
	@Test
	public void undoSurvivesAKillAfterTheFlush() throws IOException {
		OpenProject project = open();
		typed(project);
		flush(project);

		undoesTyping(shown(open(), "a.glsl"));
	}

	// Killed in front, after the journal took the text by its timer and
	// before any flush or close.
	@Test
	public void undoSurvivesAKillAfterTheTimedJournalWrite()
			throws IOException {
		OpenProject project = open();
		typed(project);
		steps.later.run();
		settle();
		assertEquals("three", journaled("a.glsl"));

		undoesTyping(shown(open(), "a.glsl"));
	}

	private Document typed(OpenProject project) throws IOException {
		Document a = shown(project, "a.glsl", "one");
		edit(project, a, "two");
		edit(project, a, "three");
		a.select(1, 2);
		return a;
	}

	private static void undoesTyping(Document reopened) {
		assertEquals("three", reopened.text().toString());
		assertEquals(new Document.Selection(1, 2), reopened.selection());
		assertTrue(reopened.isModified());
		reopened.undo();
		assertEquals("two", reopened.text().toString());
		reopened.undo();
		assertEquals("one", reopened.text().toString());
		assertFalse(reopened.canUndo());
		assertFalse(reopened.isModified());
	}

	@Test
	public void historySurvivesARestartForTheSameTextOnly()
			throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "one");
		edit(project, a, "two");
		assertTrue(save(project, true).get(path("a.glsl")) instanceof Saved);
		flush(project);

		Document restarted = document(open(), "a.glsl");
		assertFalse(restarted.isModified());
		restarted.undo();
		assertEquals("one", restarted.text().toString());
		assertTrue(restarted.isModified());

		write("a.glsl", "theirs");
		Document changed = document(open(), "a.glsl");
		assertEquals("theirs", changed.text().toString());
		assertFalse(changed.canUndo());
		File history = new File(new File(sessionsDir, id), "history");
		assertEquals(0, history.list().length);
	}

	// Text a reload replaced long ago, then a pull, the file not open.
	@Test
	public void forgottenAlsoWhatAReloadReplaced() throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "one");
		edit(project, a, "typed");
		assertNull(reload(project, path("a.glsl")));
		assertEquals("one", a.text().toString());
		flush(project);
		// The pull writes it while nobody has it open.
		write("a.glsl", "pulled");
		OpenProject again = open();
		again.forgetHistory(List.of(path("a.glsl")));
		settle();
		Document later = document(open(), "a.glsl");
		assertEquals("pulled", later.text().toString());
		boolean can = later.canUndo();
		later.undo();
		assertFalse("Undo leads to: " + later.text(), can);
	}

	// A step undone, so that Redo is there.
	@Test
	public void redoIsForgottenToo() throws IOException {
		OpenProject project = open();
		Document a = document(project, "a.glsl", "one");
		edit(project, a, "two");
		a.undo();
		assertTrue(a.canRedo());
		project.forgetHistory(List.of(path("a.glsl")));
		assertFalse(a.canRedo());
		flush(project);
		assertFalse(document(open(), "a.glsl").canRedo());
	}

	@Test
	public void aForgottenHistoryStaysSoAfterARestart() throws IOException {
		for (boolean inMemory : new boolean[]{true, false}) {
			OpenProject project = open();
			Document a = document(project, "a.glsl", "one");
			edit(project, a, "two " + inMemory);
			assertTrue(save(project, true).get(path("a.glsl"))
					instanceof Saved);
			flush(project);
			if (inMemory) {
				project.forgetHistory(List.of(path("a.glsl")));
				assertFalse(a.canUndo());
				assertFalse(a.isModified());
			} else {
				open().forgetHistory(List.of(path("a.glsl")));
			}
			settle();
			Document restarted = document(open(), "a.glsl");
			assertEquals("two " + inMemory, restarted.text().toString());
			assertFalse(restarted.canUndo());
		}
	}

	@Test
	public void historyOfAnotherTextTheFileCannotTellApartIsNotTaken()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "?");
		edit(project, document, "\uD800");
		// The history is kept for the one lone surrogate; the text the
		// file had when it was read is beside it.
		flush(project);
		File[] histories = new File(new File(sessionsDir, id), "history")
				.listFiles((dir, name) -> !name.endsWith(".read"));
		assertEquals(1, histories.length);
		byte[] kept = Files.readAllBytes(histories[0].toPath());

		// Only the journal learns of the other, as when the process dies
		// between the two writes.
		edit(project, document, "\uDC00");
		project.persist();
		settle();
		Files.write(histories[0].toPath(), kept);
		OpenProject restarted = open();
		Document recovered = document(restarted, "a.glsl");

		assertEquals("\uDC00", recovered.text().toString());
		assertTrue(recovered.isModified());
		assertFalse(recovered.canUndo());
		assertEquals(Set.of(a), restarted.unsaved());
		restarted.persist();
		settle();
		assertEquals("\uDC00", journaled("a.glsl"));
	}

	@Test
	public void textAFileCannotHoldIsNeverSaved() throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "?");
		edit(project, document, "\uD800");
		project.persist();
		settle();

		// Written, the lone surrogate would be the '?' storage holds.
		refresh(project);

		assertTrue(document.isModified());
		assertEquals(Set.of(a), project.unsaved());
		assertEquals("\uD800", journaled("a.glsl"));
		Outcome outcome = save(project, true).get(a);
		assertTrue(outcome instanceof Failed);
		assertTrue(((Failed) outcome).reason(),
				((Failed) outcome).reason().contains("line 1"));
		assertEquals("?", read("a.glsl"));
		assertTrue(document.isModified());
		MemoryProjectFiles copy = new MemoryProjectFiles();
		copy.writable = true;
		Map<ProjectPath, Said> problems = await(done -> project.copyTo(
				copy, List.of(a), done));
		assertNotNull(problems.get(a));
		assertNull(copy.text("a.glsl"));
		assertEquals("\uD800", text(open(), "a.glsl"));

		// With its pair, it is text a file holds.
		OpenProject next = open();
		edit(next, document(next, "a.glsl"), "\uD83D\uDE00");
		assertTrue(save(next, true).get(a) instanceof Saved);
		assertFalse(next.document(a).isModified());
		assertEquals("\uD83D\uDE00", text(open(), "a.glsl"));
	}

	@Test
	public void unsavedTextNotInMemoryThatStorageHoldsIsSaved()
			throws IOException {
		budget = 0;
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		// Typed back, not undone.
		edit(project, document, "other");
		edit(project, document, "stored");
		flush(project);
		shown(project, "b.glsl", "b");
		assertNull(project.document(a));
		assertEquals(Set.of(a), project.unsaved());

		refresh(project);

		assertTrue(project.unsaved().isEmpty());
		assertTrue(kept().isEmpty());

		// The same when the project opens.
		Document again = shown(project, "a.glsl");
		edit(project, again, "other");
		edit(project, again, "stored");
		flush(project);
		assertEquals(Set.of(a), kept());
		assertTrue(open().unsaved().isEmpty());
		assertTrue(kept().isEmpty());
	}

	@Test
	public void unsavedTextStaysUnsavedWhateverItsHistoryTold()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "saved");
		assertTrue(save(project, true).get(a) instanceof Saved);
		// The history is kept while the text is the saved one.
		flush(project);
		edit(project, document, "other");
		edit(project, document, "saved");
		project.persist();
		settle();
		// Storage does not hold that text anymore.
		write("a.glsl", "theirs");

		OpenProject restarted = open();
		Document recovered = document(restarted, "a.glsl");

		assertEquals("saved", recovered.text().toString());
		assertTrue(recovered.isModified());
		assertEquals(Set.of(a), restarted.conflicts().keySet());
		assertEquals("saved", journaled("a.glsl"));
		// Storage tells when it is the saved text, not the history.
		write("a.glsl", "saved");
		refresh(restarted);
		assertFalse(recovered.isModified());
		assertTrue(kept().isEmpty());
	}

	@Test
	public void selectionSurvivesARestartWithoutAChangeOfText()
			throws IOException {
		OpenProject project = open();
		Document document = document(project, "a.glsl", "stored text");
		document.select(2, 4);
		flush(project);
		assertEquals(new Document.Selection(2, 4),
				document(open(), "a.glsl").selection());

		OpenProject next = open();
		Document edited = document(next, "a.glsl");
		edit(next, edited, "edited text");
		flush(next);
		edited.select(1, 1);
		flush(next);

		assertEquals(new Document.Selection(1, 1),
				document(open(), "a.glsl").selection());
	}

	@Test
	public void reloadKeepsTheTextItReplacedForUndoAfterARestart()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);

		Said problem = await(done -> project.reload(a, done));

		assertNull(problem);
		assertTrue(kept().isEmpty());
		// The process dies in the foreground: nothing more is flushed.
		Document restarted = document(open(), "a.glsl");
		assertEquals("stored", restarted.text().toString());
		assertFalse(restarted.isModified());
		restarted.undo();
		assertEquals("mine", restarted.text().toString());
		assertTrue(restarted.isModified());
	}

	@Test
	public void typingAfterAReloadIsAStepOfItsOwnAfterARestart()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "mine");
		flush(project);
		write("a.glsl", "theirs");
		assertNull(reload(project, a));
		edit(project, document, "theirs typed");
		// The journal's timer writes it.
		steps.later.run();
		settle();
		assertEquals("theirs typed", journaled("a.glsl"));

		// The process dies in the foreground.
		Document restarted = document(open(), "a.glsl");
		assertEquals("theirs typed", restarted.text().toString());
		assertTrue(restarted.isModified());
		restarted.undo();
		assertEquals("theirs", restarted.text().toString());
		restarted.undo();
		assertEquals("mine", restarted.text().toString());
		restarted.undo();
		assertEquals("stored", restarted.text().toString());
	}

	@Test
	public void dropsTheDocumentsUsedLeastRecentlyFirst() throws IOException {
		budget = 3 * OpenProject.cost(new Document(Text.of("0")));
		OpenProject project = open();
		Document shown = shown(project, "shown.glsl", "s");
		List<Document> opened = new ArrayList<>();
		for (int i = 0; i <= 3; ++i) {
			opened.add(document(project, i + ".glsl", "" + i));
		}

		assertNull(project.document(path("0.glsl")));
		for (int i = 1; i <= 3; ++i) {
			assertSame(opened.get(i), project.document(path(i + ".glsl")));
		}
		assertSame(shown, project.document(path("shown.glsl")));
		// One is used again before another comes.
		assertSame(opened.get(1), document(project, "1.glsl"));
		document(project, "4.glsl", "4");
		assertNull(project.document(path("2.glsl")));
		assertSame(opened.get(1), project.document(path("1.glsl")));
		assertSame(opened.get(3), project.document(path("3.glsl")));
	}

	@Test
	public void documentOpenedAndNotShownCountsAgainstTheBudget()
			throws IOException {
		budget = OpenProject.cost(new Document(Text.of("0")));
		OpenProject project = open();
		Document small = shown(project, "a.glsl", "a");
		write("b.glsl", "larger than the budget");
		ProjectPath b = path("b.glsl");
		List<Document> told = new ArrayList<>();

		// A caller that does not show it has it only for the call.
		project.load(b, ProjectStore.UNKNOWN,
				problem -> told.add(project.document(b)));
		settle();
		assertNotNull(told.get(0));
		assertNull(project.document(b));
		assertSame(small, project.document(path("a.glsl")));

		// One that shows it keeps it.
		Document shown = shown(project, "b.glsl");
		assertSame(shown, project.document(b));
		assertNotSame(told.get(0), shown);
		assertTrue(used(project) <= budget);
	}

	@Test
	public void documentStaysUntilEveryoneWhoAskedForItWasTold()
			throws IOException {
		budget = 0;
		OpenProject project = open();
		shown(project, "b.glsl", "b");
		write("a.glsl", "larger than the budget");
		ProjectPath a = path("a.glsl");
		List<Document> told = new ArrayList<>();

		// The first to be told shows another file before using it.
		project.load(a, ProjectStore.UNKNOWN, problem -> {
			project.show(path("b.glsl"));
			told.add(project.document(a));
		});
		project.load(a, ProjectStore.UNKNOWN,
				problem -> told.add(project.document(a)));
		settle();

		assertEquals(2, told.size());
		assertNotNull(told.get(0));
		assertSame(told.get(0), told.get(1));
		assertNull(project.document(a));
	}

	@Test
	public void keepsACleanDocumentUntilItsJournalIsRemoved()
			throws IOException {
		Document sample = new Document(Text.of("a"));
		sample.replace(0, 1, Text.of("a!"));
		budget = OpenProject.cost(sample);
		OpenProject project = open();
		Document a = document(project, "a.glsl", "a");
		edit(project, a, "a!");
		project.persist();
		settle();
		a.undo();
		// Another one, edited as soon as it is there, takes the budget.
		write("b.glsl", "b");
		ProjectPath b = path("b.glsl");
		project.load(b, ProjectStore.UNKNOWN, problem -> edit(project,
				project.document(b), "b!"));
		settle();

		assertSame(a, project.document(path("a.glsl")));
		assertTrue(used(project) > budget);
		project.persist();
		settle();
		assertNull(project.document(path("a.glsl")));
		assertNotNull(project.document(b));
		assertEquals(Set.of(b), kept());
	}

	@Test
	public void renameKeepsTheDocumentWithItsUnsavedTextAndUndo()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		ProjectPath b = path("b.glsl");
		Document document = shown(project, "a.glsl", "stored");
		edit(project, document, "mine");
		document.select(1, 2);
		project.runThisFile(a);
		List<Integer> heard = new ArrayList<>();
		project.setListener(Runnable::run,
				() -> heard.add(project.events(0).size()));

		OpenProject.Moved moved = await(done -> project.rename(a, b, done));

		assertEquals(new OpenProject.Renamed(a, b), moved);
		assertEquals(List.of(new OpenProject.Event(1, moved)),
				project.events(0));
		assertTrue(heard.contains(1));
		assertSame(document, project.document(b));
		assertNull(project.document(a));
		assertEquals(Set.of(b), project.unsaved());
		assertEquals(b, project.shown());
		assertEquals(b, project.running());
		assertEquals("stored", read("b.glsl"));
		assertFalse(new File(root, "a.glsl").exists());
		assertEquals("mine", journaled("b.glsl"));
		assertNull(journaled("a.glsl"));
		flush(project);

		// After a restart: the text, the selection, undo and what the
		// session showed and ran are under the new path.
		OpenProject restarted = open();
		assertEquals(Set.of(b), restarted.unsaved());
		assertEquals(b, restarted.shown());
		assertEquals(b, restarted.running());
		Document reopened = document(restarted, "b.glsl");
		assertEquals("mine", reopened.text().toString());
		assertEquals(new Document.Selection(1, 2), reopened.selection());
		reopened.undo();
		assertEquals("stored", reopened.text().toString());
	}

	@Test
	public void renameOfAFolderTakesEveryFileHeldUnderIt()
			throws IOException {
		write("lib/unsaved.glsl", "u");
		write("lib/deep/clean.glsl", "c");
		write("lib/other.glsl", "o");
		write("libs.glsl", "not under lib");
		OpenProject first = open();
		edit(first, document(first, "lib/other.glsl"), "other, unsaved");
		flush(first);
		// Held without being in memory, in memory with unsaved text,
		// and in memory without.
		OpenProject project = open();
		Document unsaved = document(project, "lib/unsaved.glsl");
		edit(project, unsaved, "mine");
		Document clean = shown(project, "lib/deep/clean.glsl");
		Document beside = document(project, "libs.glsl");

		OpenProject.Moved moved = await(done -> project.rename(
				path("lib"), path("shaders/common"), done));

		assertEquals(new OpenProject.Renamed(path("lib"),
				path("shaders/common")), moved);
		assertSame(unsaved, project.document(
				path("shaders/common/unsaved.glsl")));
		assertSame(clean, project.document(
				path("shaders/common/deep/clean.glsl")));
		assertSame(beside, project.document(path("libs.glsl")));
		assertEquals(path("shaders/common/deep/clean.glsl"),
				project.shown());
		assertEquals(Set.of(path("shaders/common/unsaved.glsl"),
				path("shaders/common/other.glsl")), project.unsaved());
		assertEquals(project.unsaved(), kept());
		assertEquals("other, unsaved", text(project,
				"shaders/common/other.glsl"));
		assertTrue(save(project, true).values().stream().allMatch(
				outcome -> outcome instanceof Saved));
		assertEquals("mine", read("shaders/common/unsaved.glsl"));
		assertEquals("other, unsaved", read("shaders/common/other.glsl"));
		assertFalse(new File(root, "lib").exists());
	}

	@Test
	public void renameIsRefusedAsAValueAndChangesNothing()
			throws IOException {
		write("taken.glsl", "t");
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "mine");

		// The target exists; the project holds a file at the target.
		OpenProject.Moved exists = await(done -> project.rename(a,
				path("taken.glsl"), done));
		assertEquals(ProjectStore.Refusal.EXISTS,
				((OpenProject.Refused) exists).refusal());
		document(project, "taken.glsl");
		OpenProject.Moved held = await(done -> project.rename(
				path("other.glsl"), path("taken.glsl"), done));
		assertEquals(ProjectStore.Refusal.EXISTS,
				((OpenProject.Refused) held).refusal());
		OpenProject.Moved itself = await(done -> project.rename(
				path("lib"), path("lib/inner"), done));
		assertEquals(ProjectStore.Refusal.FAILED,
				((OpenProject.Refused) itself).refusal());
		assertSame(document, project.document(a));
		assertTrue(project.events(0).isEmpty());

		// The file vanished elsewhere: that is what is seen of it.
		assertTrue(new File(root, "a.glsl").delete());
		OpenProject.Moved absent = await(done -> project.rename(a,
				path("b.glsl"), done));
		assertEquals(ProjectStore.Refusal.ABSENT,
				((OpenProject.Refused) absent).refusal());
		assertSame(document, project.document(a));
		assertEquals(FileTexts.Found.MISSING, project.found(a));
		assertEquals(Said.of(Said.Kind.FILE_DELETED), project.conflicts().get(a));
		flush(project);
		assertEquals("mine", journaled("a.glsl"));
	}

	@Test
	public void renameComesAfterASaveUnderWayAndSeesWhatChangedElsewhere()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		ProjectPath b = path("b.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "mine");
		List<Object> order = new ArrayList<>();

		project.save(true, order::add);
		project.rename(a, b, order::add);
		settle();

		assertEquals(2, order.size());
		assertEquals(new OpenProject.Renamed(a, b), order.get(1));
		assertEquals("mine", read("b.glsl"));
		assertFalse(document.isModified());
		assertTrue(kept().isEmpty());

		// Renamed as it is, whatever it holds; looked at afterwards.
		write("b.glsl", "theirs");
		OpenProject.Moved back = await(done -> project.rename(b, a, done));
		assertEquals(new OpenProject.Renamed(b, a), back);
		assertEquals("theirs", document.text().toString());
		edit(project, document, "mine again");
		write("a.glsl", "theirs again");
		OpenProject.Moved again = await(done -> project.rename(a, b, done));
		assertEquals(new OpenProject.Renamed(a, b), again);
		assertEquals(Set.of(b), project.conflicts().keySet());
		assertEquals("mine again", document.text().toString());
	}

	@Test
	public void unsavedTextIsUnderOneOfTheTwoPathsWhereverARenameDies()
			throws IOException {
		ProjectPath a = path("a.glsl");
		ProjectPath b = path("b.glsl");
		// How far it gets: nothing done; storage renamed and main not
		// told; main told and the journal not moved; all of it.
		for (int reached = 0; reached <= 3; ++reached) {
			delete(new File(root, "b.glsl"));
			write("a.glsl", "stored");
			OpenProject project = open();
			refresh(project);
			Document document = document(project, "a.glsl");
			edit(project, document, "mine " + reached);
			flush(project);

			project.rename(a, b, moved -> {
			});
			if (reached >= 1) {
				worker.step();
			}
			if (reached >= 2) {
				main.run();
			}
			if (reached >= 3) {
				settle();
			}
			worker.clear();
			main.clear();

			OpenProject restarted = open();
			ProjectPath at = reached == 0 ? a : b;
			String name = "reached " + reached;
			assertEquals(name, Set.of(at), restarted.unsaved());
			assertEquals(name, Set.of(at), kept());
			assertTrue(name, restarted.conflicts().isEmpty());
			assertEquals(name, "mine " + reached, text(restarted,
					at.toString()));
			assertEquals(name, "stored", read(at.toString()));
			assertNull(name, new ProjectSessions(sessionsDir).journal(id)
					.note());
			assertTrue(save(restarted, true).get(at) instanceof Saved);
		}
	}

	@Test
	public void typingWhileARenameIsUnderWayIsKeptUnderTheNewPath()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		ProjectPath b = path("b.glsl");
		Document document = document(project, "a.glsl", "stored");
		edit(project, document, "mine");
		project.rename(a, b, moved -> {
		});
		// Storage renamed; main does not know yet, and the user types.
		worker.step();
		edit(project, document, "later");
		project.persist();
		settle();

		assertSame(document, project.document(b));
		assertEquals("later", journaled("b.glsl"));
		assertNull(journaled("a.glsl"));
		assertEquals(Set.of(b), kept());

		// The same when the project is closed at that moment.
		project.rename(b, a, moved -> {
		});
		worker.step();
		edit(project, document, "latest");
		project.close();
		settle();
		OpenProject restarted = open();
		assertEquals(Set.of(a), restarted.unsaved());
		assertEquals("latest", text(restarted, "a.glsl"));
		assertEquals(Set.of(a), kept());
	}

	@Test
	public void deleteAsksBeforeUnsavedTextGoesAndThenNothingBringsItBack()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		edit(project, document, "mine");
		flush(project);
		File histories = new File(new File(sessionsDir, id), "history");
		// The history and the text the file had when it was read.
		assertEquals(2, histories.list().length);

		// Not without being asked, and not for a text shown before.
		OpenProject.Moved first = await(done -> project.delete(a, Map.of(),
				done));
		Map<ProjectPath, Integer> texts =
				((OpenProject.Unsaved) first).texts();
		assertEquals(Set.of(a), texts.keySet());
		assertSame(document, project.document(a));
		assertEquals("stored", read("a.glsl"));
		edit(project, document, "mine, and more");
		OpenProject.Moved stale = await(done -> project.delete(a, texts,
				done));
		assertTrue(stale instanceof OpenProject.Unsaved);
		assertNotEquals(texts, ((OpenProject.Unsaved) stale).texts());
		assertEquals("stored", read("a.glsl"));
		flush(project);
		assertEquals("mine, and more", journaled("a.glsl"));

		OpenProject.Moved deleted = await(done -> project.delete(a,
				((OpenProject.Unsaved) stale).texts(), done));

		assertEquals(a, ((OpenProject.Deleted) deleted).path());
		assertEquals(List.of(new OpenProject.Event(1,
				new OpenProject.Deleted(a, null))), project.events(0));
		assertFalse(new File(root, "a.glsl").exists());
		assertNull(project.document(a));
		assertNull(project.shown());
		assertTrue(project.unsaved().isEmpty());
		project.letGo(((OpenProject.Deleted) deleted).undo());
		settle();
		assertTrue(kept().isEmpty());
		assertEquals(0, histories.list().length);
		// Neither a document someone kept, nor a timer, a fence or the
		// closing of the project.
		edit(project, document, "typed into what was closed");
		steps.later.run();
		project.persist();
		flush(project);
		project.close();
		settle();
		assertTrue(kept().isEmpty());
		OpenProject restarted = open();
		assertTrue(restarted.unsaved().isEmpty());
		assertNull(restarted.shown());
		assertNotNull(load(restarted, "a.glsl"));
	}

	@Test
	public void deleteClosesWhatHasNoUnsavedTextAndKeepsWhatIsTypedSince()
			throws IOException {
		write("lib/clean.glsl", "c");
		write("lib/unsaved.glsl", "u");
		write("lib/other.glsl", "o");
		OpenProject first = open();
		edit(first, document(first, "lib/other.glsl"), "other, unsaved");
		flush(first);
		OpenProject project = open();
		ProjectPath clean = path("lib/clean.glsl");
		ProjectPath unsaved = path("lib/unsaved.glsl");
		ProjectPath other = path("lib/other.glsl");
		Document cleanDocument = shown(project, "lib/clean.glsl");
		Document unsavedDocument = document(project, "lib/unsaved.glsl");
		edit(project, unsavedDocument, "mine");
		List<Integer> heard = new ArrayList<>();
		project.setListener(Runnable::run,
				() -> heard.add(project.events(0).size()));

		// A file without unsaved text needs no asking.
		OpenProject.Moved one = await(done -> project.delete(clean,
				Map.of(), done));
		assertEquals(clean, ((OpenProject.Deleted) one).path());
		assertNull(project.document(clean));
		assertTrue(heard.contains(1));
		assertFalse(new File(root, "lib/clean.glsl").exists());

		// A folder asks for every file with unsaved text under it, in
		// memory or not.
		OpenProject.Moved asked = await(done -> project.delete(path("lib"),
				Map.of(), done));
		Map<ProjectPath, Integer> texts =
				((OpenProject.Unsaved) asked).texts();
		assertEquals(Set.of(unsaved, other), texts.keySet());

		// Storage deleted it; before main knows, the user types.
		project.delete(path("lib"), texts, moved -> {
		});
		worker.step();
		edit(project, unsavedDocument, "later");
		settle();

		assertFalse(new File(root, "lib").exists());
		assertSame(unsavedDocument, project.document(unsaved));
		assertEquals(Set.of(unsaved), project.unsaved());
		assertEquals(FileTexts.Found.MISSING, project.found(unsaved));
		flush(project);
		assertEquals(Set.of(unsaved), kept());
		assertEquals("later", journaled("lib/unsaved.glsl"));
		assertNotSame(cleanDocument, project.document(clean));
	}

	@Test
	public void deleteOfAFileGoneAlreadyTakesTheProjectsPartOfIt()
			throws IOException {
		OpenProject project = editedElsewhere();
		ProjectPath a = path("a.glsl");
		flush(project);
		assertTrue(new File(root, "a.glsl").delete());
		refresh(project);
		assertEquals(Said.of(Said.Kind.FILE_DELETED), project.conflicts().get(a));

		OpenProject.Moved asked = await(done -> project.delete(a, Map.of(),
				done));
		OpenProject.Moved deleted = await(done -> project.delete(a,
				((OpenProject.Unsaved) asked).texts(), done));

		assertEquals(new OpenProject.Deleted(a, null), deleted);
		assertTrue(project.unsaved().isEmpty());
		assertTrue(project.conflicts().isEmpty());
		assertTrue(kept().isEmpty());
	}

	@Test
	public void deleteThatStorageRefusesLeavesEverythingAsItWas()
			throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open(new FailingFiles(
				new DirectoryProjectFiles(root)));
		ProjectPath a = path("a.glsl");
		Document document = document(project, "a.glsl");
		edit(project, document, "mine");
		OpenProject.Moved asked = await(done -> project.delete(a, Map.of(),
				done));

		OpenProject.Moved refused = await(done -> project.deleteForGood(a,
				((OpenProject.Unsaved) asked).texts(), done));

		assertEquals(ProjectStore.Refusal.UNSUPPORTED,
				((OpenProject.Refused) refused).refusal());
		assertSame(document, project.document(a));
		assertTrue(project.events(0).isEmpty());
		assertEquals("stored", read("a.glsl"));
		edit(project, document, "mine still");
		flush(project);
		assertEquals("mine still", journaled("a.glsl"));
		assertNull(new ProjectSessions(sessionsDir).journal(id).note());
	}

	@Test
	public void aFolderDeletedHalfWayIsLookedAtAndKeepsTheTextThatIsLeft()
			throws IOException {
		write("lib/a.glsl", "a");
		write("lib/b.glsl", "b");
		ProjectStore real = new DirectoryProjectFiles(root);
		OpenProject project = open((ProjectStore) Proxy.newProxyInstance(
				ProjectStore.class.getClassLoader(),
				new Class<?>[]{ProjectStore.class},
				(proxy, method, args) -> {
					if (method.getName().equals("offers")) {
						return new ProjectStore.Offers(true, true, false,
								false, true);
					} else if (!method.getName().equals("delete")) {
						return method.invoke(real, args);
					}
					real.delete(path("lib/a.glsl"));
					return new ProjectStore.Refused(
							ProjectStore.Refusal.PARTIAL, "half");
				}));
		shown(project, "lib/a.glsl");
		edit(project, document(project, "lib/b.glsl"), "mine");
		flush(project);
		OpenProject.Moved asked = await(done -> project.delete(path("lib"),
				Map.of(), done));

		OpenProject.Moved half = await(done -> project.deleteForGood(
				path("lib"), ((OpenProject.Unsaved) asked).texts(), done));

		assertEquals(new OpenProject.Refused(ProjectStore.Refusal.PARTIAL,
				Said.reason("half")), half);
		assertEquals(FileTexts.Found.MISSING,
				project.found(path("lib/a.glsl")));
		assertEquals(Set.of(path("lib/b.glsl")), project.unsaved());

		assertNull(new ProjectSessions(sessionsDir).journal(id).note());

		// The rest goes elsewhere, and the process ends.
		real.delete(path("lib"));
		assertEquals(Set.of(path("lib/b.glsl")), open().unsaved());
		assertEquals("mine", journaled("lib/b.glsl"));
	}

	// With its bytes, not its text; with its steps and its caret; and
	// nothing else that is open is touched.
	@Test
	public void aDeletedFileComesBackAsItWas() throws IOException {
		byte[] bytes = "\ufefffloat a;\r\nfloat b;\n\n".getBytes(
				StandardCharsets.UTF_8);
		Files.write(new File(root, "a.glsl").toPath(), bytes);
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document other = document(project, "b.glsl", "b");
		edit(project, other, "b, unsaved");
		Document document = shown(project, "a.glsl");
		Document.Selection caret = new Document.Selection(3, 5);
		document.select(3, 5);

		OpenProject.Undo undo = deleted(project, a);
		assertFalse(new File(root, "a.glsl").exists());
		assertEquals(a, undo.shown());
		assertEquals(new OpenProject.Restored(a),
				restored(project, undo));

		assertArrayEquals(bytes, Files.readAllBytes(
				new File(root, "a.glsl").toPath()));
		assertEquals(new OpenProject.Event(2, new OpenProject.Restored(a)),
				project.events(1).get(0));
		assertEquals(caret, shown(project, "a.glsl").selection());
		assertEquals("b, unsaved", other.text().toString());
		assertEquals(Set.of(path("b.glsl")), project.unsaved());
		assertEquals("b", read("b.glsl"));

		// Typed, saved, deleted and put back: the typing can be undone.
		edit(project, "a.glsl", "typed");
		assertTrue(save(project, true).get(a) instanceof Saved);
		OpenProject.Undo again = deleted(project, a);
		restored(project, again);
		Document reopened = shown(project, "a.glsl");
		assertFalse(reopened.isModified());
		reopened.undo();
		assertEquals("float a;\nfloat b;\n\n", reopened.text().toString());
	}

	@Test
	public void aNameTakenMeanwhileIsNotWrittenOver() throws IOException {
		write("a.glsl", "stored");
		write("main.frag", SHADER);
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		project.runThisFile(a);
		OpenProject.Undo undo = deleted(project, a);
		write("a.glsl", "another");

		OpenProject.Moved refused = restored(project, undo);

		assertTrue(refused instanceof OpenProject.Refused);
		assertEquals("another", read("a.glsl"));
		assertEquals(path("main.frag"), project.running());
		assertEquals(1, project.events(0).size());
		// Once the name is free, the same Undo puts it back.
		assertTrue(new File(root, "a.glsl").delete());
		restored(project, undo);
		assertEquals("stored", read("a.glsl"));
		assertEquals(a, project.running());
	}

	@Test
	public void textTypedSinceTheDeletionStaysBesideTheFilePutBack()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		OpenProject.Moved[] moved = {null};
		project.delete(a, Map.of(), done -> moved[0] = done);
		edit(project, document, "typed");
		settle();

		restored(project, ((OpenProject.Deleted) moved[0]).undo());

		assertEquals("typed", document.text().toString());
		assertTrue(save(project, true).get(a) instanceof Conflict);
		assertEquals("stored", read("a.glsl"));
		assertEquals("typed", text(project, "a.glsl"));
	}

	@Test
	public void textTypedWhileItsFileIsDeletedMakesNoFileUntilItIsKept()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		OpenProject.Moved[] moved = {null};
		project.delete(a, Map.of(), done -> moved[0] = done);
		edit(project, document, "typed");
		settle();

		save(project, false);
		// Also not by a save asked for another file.
		save(project, true);
		assertFalse(new File(root, "a.glsl").exists());
		assertEquals(Set.of(a), project.stuck());
		flush(project);
		assertEquals("typed", journaled("a.glsl"));

		// Nor after a restart.
		OpenProject next = open();
		save(next, false);
		assertFalse(new File(root, "a.glsl").exists());
		assertEquals(Set.of(a), next.stuck());

		restored(next, ((OpenProject.Deleted) moved[0]).undo());
		assertEquals("stored", read("a.glsl"));
		assertEquals("typed", text(next, "a.glsl"));

		assertTrue(new File(root, "a.glsl").delete());
		refresh(next);
		next.resolve(a, OpenProject.Choice.KEEP, next.seen(a));
		assertTrue(save(next, false).get(a) instanceof Saved);
		assertEquals("typed", read("a.glsl"));
	}

	@Test
	public void keepOverAFileChangedAgainWritesNothing() throws IOException {
		OpenProject project = editedElsewhere();
		ProjectPath a = path("a.glsl");
		String seen = project.seen(a);
		write("a.glsl", "theirs 2");
		project.resolve(a, OpenProject.Choice.KEEP, seen);
		assertTrue(save(project, true).get(a) instanceof Conflict);
		assertEquals("theirs 2", read("a.glsl"));
		assertEquals(Set.of(a), project.stuck());
	}

	@Test
	public void aFailureGoesWithItsTextAndIsToldOnce() throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "stored");
		document.replace(0, 0, Text.of("\ud800"));
		assertTrue(save(project, false).get(a) instanceof Failed);
		assertEquals(Map.of(), save(project, false));
		assertTrue(save(project, true).get(a) instanceof Failed);
		assertEquals(Map.of(), save(project, false));
		assertEquals(Set.of(a), project.stuck());

		document.undo();
		assertEquals(Set.of(), project.stuck());
		document.replace(0, 0, Text.of("fine "));
		assertEquals(Set.of(), project.stuck());
		document.replace(0, 0, Text.of("\ud800"));
		assertTrue(save(project, false).get(a) instanceof Failed);
	}

	@Test
	public void whatReadADeletedFileIsBuiltAgainOnceItIsBack()
			throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float lib;\n");
		write("other.frag", SHADER);
		OpenProject project = open();
		shown(project, "lib.glsl");
		assertNotNull(prepare(project).plan());
		List<Integer> heard = new ArrayList<>();
		project.setListener(Runnable::run,
				() -> heard.add(project.events(0).size()));

		OpenProject.Undo undo = deleted(project, path("lib.glsl"));
		assertNull(prepare(project).plan());
		// What the screen shows in its place runs.
		project.runThisFile(path("other.frag"));
		settle();
		restored(project, undo);

		assertTrue(heard.contains(2));
		assertEquals(path("main.frag"), project.running());
		assertNotNull(prepare(project).plan());
	}

	// What the listener asks, to build again only then.
	@Test
	public void onlyWhatTheLastBuildReadBreaksItWhenDeleted()
			throws IOException {
		write("main.frag", "#include \"lib/in/a.glsl\"\n" + SHADER);
		write("lib/in/a.glsl", "float a;\n");
		write("lib/b.glsl", "float b;\n");
		write("library.glsl", "float c;\n");
		write("li/d.glsl", "float d;\n");
		OpenProject project = open();
		assertNotNull(prepare(project).plan());
		List<Boolean> broke = new ArrayList<>();
		int[] heard = {0};
		project.setListener(Runnable::run, () -> {
			for (OpenProject.Event event : project.events(heard[0])) {
				heard[0] = event.number();
				if (event.change() instanceof OpenProject.Deleted gone) {
					broke.add(project.usesWithin(gone.path()));
				}
			}
		});

		deleted(project, path("lib/b.glsl"));
		deleted(project, path("library.glsl"));
		deleted(project, path("li"));
		assertEquals(List.of(false, false, false), broke);
		deleted(project, path("lib/in/a.glsl"));
		assertEquals(List.of(false, false, false, true), broke);
		// The build that failed on it did not read it.
		assertNull(prepare(project).plan());
		write("lib/in/a.glsl", "float a;\n");
		deleted(project, path("lib/in/a.glsl"));
		write("lib/in/a.glsl", "float a;\n");
		project.runThisFile(path("main.frag"));
		assertNotNull(prepare(project).plan());
		deleted(project, path("lib"));
		assertEquals(List.of(false, false, false, true, false, true),
				broke);
	}

	// The file shown and the file chosen to run change while the write of
	// the first is on its way; the app then dies without a stop.
	@Test
	public void whatRanBeforeTheAppDiedRunsAgain() throws IOException {
		write("a.frag", SHADER);
		write("b.frag", SHADER);
		ProjectPath b = path("b.frag");
		OpenProject project = open();
		shown(project, "a.frag");
		project.runThisFile(path("a.frag"));
		settle();
		project.load(b, ProjectStore.UNKNOWN, problem -> assertNull(problem));
		settle();

		project.show(b);
		project.runThisFile(b);
		settle();

		OpenProject restarted = open();
		assertEquals(b, restarted.shown());
		assertEquals(b, restarted.running());
	}

	// One the deletion did not concern leaves what the user chose to run.
	@Test
	public void whatRanRunsAgainOnceItsFileIsBack() throws IOException {
		write("main.frag", SHADER);
		write("a.frag", SHADER);
		write("b.frag", SHADER);
		OpenProject project = open();
		project.runThisFile(path("a.frag"));
		OpenProject.Undo undo = deleted(project, path("a.frag"));
		assertEquals(path("main.frag"), project.running());
		restored(project, undo);
		assertEquals(path("a.frag"), project.running());
		project.close();
		settle();
		OpenProject restarted = open();
		assertEquals(path("a.frag"), restarted.running());

		OpenProject.Undo unrelated = deleted(restarted, path("b.frag"));
		restarted.runThisFile(path("main.frag"));
		restored(restarted, unrelated);
		assertEquals(path("main.frag"), restarted.running());
	}

	// It comes back with Undo, also in the project opened since; once Undo
	// is let go, nothing of it is anywhere on disk.
	@Test
	public void unsavedTextComesBackAndNothingIsLeftOnceUndoIsLetGo()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		Document document = shown(project, "a.glsl", "SECRET stored");
		edit(project, document, "SECRET discarded");
		flush(project);
		OpenProject.Moved asked = await(done -> project.delete(a, Map.of(),
				done));
		OpenProject.Moved deleted = await(done -> project.delete(a,
				((OpenProject.Unsaved) asked).texts(), done));
		OpenProject.Undo undo = ((OpenProject.Deleted) deleted).undo();

		// The editor let the project go with the file.
		project.close();
		settle();
		OpenProject restarted = open();
		assertTrue(restarted.unsaved().isEmpty());
		restored(restarted, undo);

		assertEquals("SECRET stored", read("a.glsl"));
		assertEquals("SECRET discarded", text(restarted, "a.glsl"));
		assertEquals(Set.of(a), restarted.unsaved());

		OpenProject.Moved again = await(done -> restarted.delete(a, Map.of(),
				done));
		OpenProject.Moved gone = await(done -> restarted.delete(a,
				((OpenProject.Unsaved) again).texts(), done));
		restarted.letGo(((OpenProject.Deleted) gone).undo());
		settle();
		assertEquals(List.of(), holding("SECRET"));
	}

	private List<String> holding(String text) throws IOException {
		try (var files = Files.walk(temp.getRoot().toPath())) {
			List<String> holding = new ArrayList<>();
			for (var file : files.filter(Files::isRegularFile)
					.collect(Collectors.toList())) {
				if (new String(Files.readAllBytes(file),
						StandardCharsets.ISO_8859_1).contains(text)) {
					holding.add(file.getFileName().toString());
				}
			}
			return holding;
		}
	}

	// Wherever the process ends in a deletion and its Undo, the file is
	// there whole or not at all, and has no unsaved text.
	@Test
	public void theProcessMayEndAtEveryStepOfADeletionAndItsUndo()
			throws IOException {
		ProjectPath a = path("a.glsl");
		int back = 0;
		for (int at = 1; ; ++at) {
			OpenProject project = open();
			Document document = shown(project, "a.glsl", "stored" + at);
			edit(project, document, "saved" + at);
			save(project, true);
			flush(project);
			disk.arm(FaultyDisk.Fault.DIE, at);
			try {
				OpenProject.Undo undo = deleted(project, a);
				restored(project, undo);
			} catch (FaultyDisk.Death e) {
				// The next start finds what it left.
			}
			boolean died = disk.happened();
			disk.reset();
			worker.clear();
			main.clear();
			Asides.forgetAll();

			OpenProject restarted = open();
			settle();
			assertTrue("at " + at, restarted.unsaved().isEmpty());
			if (new File(root, "a.glsl").exists()) {
				++back;
				assertEquals("at " + at, "saved" + at, read("a.glsl"));
				assertEquals("saved" + at, text(restarted, "a.glsl"));
				assertTrue(restarted.conflicts().isEmpty());
			} else {
				assertEquals("at " + at, List.of(), holding("saved" + at));
				assertNotNull(load(restarted, "a.glsl"));
			}
			restarted.close();
			settle();
			if (!died) {
				assertTrue("at " + at, at > 5 && back > 1 && back < at);
				return;
			}
		}
	}

	private OpenProject.Undo deleted(OpenProject project, ProjectPath path) {
		OpenProject.Moved deleted = await(done -> project.delete(path,
				Map.of(), done));
		return ((OpenProject.Deleted) deleted).undo();
	}

	private OpenProject.Moved restored(OpenProject project,
			OpenProject.Undo undo) {
		return await(done -> project.restore(undo, done));
	}

	@Test
	public void renameTheProcessDiedInIsFinishedWhenTheProjectOpens()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		ProjectPath b = path("b.glsl");
		Document document = shown(project, "a.glsl", "stored");
		edit(project, document, "mine");
		document.select(1, 2);
		project.runThisFile(a);
		flush(project);
		// The rename was noted and storage made it; then the process
		// died.
		Journal journal = new ProjectSessions(sessionsDir).journal(id).own();
		assertTrue(journal.setNote(journal.noted(new Journal.Move(a, b))));
		assertTrue(new File(root, "a.glsl").renameTo(
				new File(root, "b.glsl")));

		OpenProject restarted = open();

		assertEquals(Set.of(b), restarted.unsaved());
		assertEquals(Set.of(b), kept());
		assertTrue(restarted.conflicts().isEmpty());
		assertEquals(b, restarted.shown());
		assertEquals(b, restarted.running());
		Document reopened = document(restarted, "b.glsl");
		assertEquals("mine", reopened.text().toString());
		assertEquals(new Document.Selection(1, 2), reopened.selection());
		reopened.undo();
		assertEquals("stored", reopened.text().toString());
		assertNull(new ProjectSessions(sessionsDir).journal(id).note());
	}

	@Test
	public void renameThatStorageDidNotMakeIsDroppedWhenTheProjectOpens()
			throws IOException {
		OpenProject project = open();
		ProjectPath a = path("a.glsl");
		edit(project, document(project, "a.glsl", "stored"), "mine");
		flush(project);
		// The process died after noting the rename, before storage.
		Journal journal = new ProjectSessions(sessionsDir).journal(id).own();
		assertTrue(journal.setNote(journal.noted(new Journal.Move(a, path("b.glsl")))));

		OpenProject restarted = open();

		assertEquals(Set.of(a), restarted.unsaved());
		assertEquals("mine", text(restarted, "a.glsl"));
		assertNull(new ProjectSessions(sessionsDir).journal(id).note());

		// A deletion that storage made takes the journal with it.
		journal = new ProjectSessions(sessionsDir).journal(id).own();
		assertTrue(journal.setNote(journal.noted(new Journal.Move(a, null))));
		assertTrue(new File(root, "a.glsl").delete());
		OpenProject after = open();
		assertTrue(after.unsaved().isEmpty());
		assertTrue(kept().isEmpty());
		assertNull(new ProjectSessions(sessionsDir).journal(id).note());
	}

	@Test
	public void budgetIsAnEighthOfTheHeapWithinItsBounds() {
		long mib = 1024 * 1024;

		assertEquals(8 * mib, OpenProject.budget(32 * mib));
		assertEquals(16 * mib, OpenProject.budget(128 * mib));
		assertEquals(32 * mib, OpenProject.budget(512 * mib));
	}

	@Test
	public void listsOneFolderAtATimeFoldersFirst() throws IOException {
		write("zeta.glsl", "z");
		write("Alpha.png", "p");
		write("beta/deep/x.glsl", "x");
		write("lib/common.glsl", "c");
		write(".git/HEAD", "ref");
		FailingFiles store = new FailingFiles(new DirectoryProjectFiles(root));
		OpenProject project = open(store);

		OpenProject.Folder top = project.list(null);

		assertNull(top.problem());
		assertEquals(List.of("beta", "lib", "Alpha.png", "zeta.glsl"),
				names(top));
		assertTrue(top.items().get(0).folder());
		assertEquals(Collections.singletonList((ProjectPath) null),
				store.listed);
		assertEquals(List.of("deep"), names(project.list(path("beta"))));
		assertEquals(path("beta/deep/x.glsl"),
				project.list(path("beta/deep")).items().get(0).path());
		assertNotNull(project.list(path("gone")).problem());
	}

	@Test
	public void listsSizeAndTimeOfLastChange() throws IOException {
		write("main.frag", SHADER);
		assertTrue(new File(root, "main.frag").setLastModified(
				1_700_000_000_000L));

		OpenProject.Item item = open().list(null).items().get(0);

		assertEquals(SHADER.length(), item.size());
		assertEquals(1_700_000_000_000L, item.modified());
	}

	@Test
	public void keepsWhatTheLastBuildRead() throws IOException {
		write("main.frag", "#include \"lib/common.glsl\"\n" +
				"#pragma se input \"noise.png\"\n" +
				"uniform sampler2D noise;\n" + SHADER);
		write("lib/common.glsl", "// common\n");
		Files.write(new File(root, "noise.png").toPath(), Pictures.png(1));
		write("shader-project.json", "{}");
		write("other.glsl", SHADER);
		OpenProject project = open();
		assertEquals(List.of(), project.used());

		prepare(project);

		assertEquals(List.of(new OpenProject.Used(path("main.frag"), false,
								new FileRole(FileRole.Kind.RUNS, List.of())),
						new OpenProject.Used(path("lib/common.glsl"), false,
								new FileRole(FileRole.Kind.INCLUDE,
										List.of(path("main.frag")))),
						new OpenProject.Used(path("noise.png"), true,
								new FileRole(FileRole.Kind.TEXTURE,
										List.of(path("main.frag"))))),
				project.used());
		assertTrue(project.uses(path("lib/common.glsl")));
		assertFalse(project.uses(path("other.glsl")));
		assertFalse(project.uses(ProjectManifest.FILE));
	}

	// Each file of a shader of passes says what it is to it, as the
	// Running section shows it: Ink's three passes, its includes and
	// its texture.
	@Test
	public void knowsWhatEachFileIsToTheRunningShader() throws IOException {
		String lib = "float hash(vec2 p) { return p.x; }\n";
		write("lib/noise.glsl", lib);
		write("lib/color.glsl", "vec3 tint(float v) { return vec3(v); }\n");
		new File(root, "textures").mkdirs();
		Files.write(new File(root, "textures/noise.png").toPath(),
				Pictures.png(1));
		write("Ink/main.frag", "#pragma se input \"ink.frag\"\n" +
				"uniform sampler2D ink;\n" +
				"#pragma se input \"../textures/noise.png\"\n" +
				"uniform sampler2D paper;\n" + SHADER);
		write("Ink/ink.frag", "#pragma se output initial=\"seed.frag\"\n" +
				"#pragma se input self frame=previous\n" +
				"uniform sampler2D ink;\n" +
				"#include \"../lib/noise.glsl\"\n" +
				"#include \"../lib/color.glsl\"\n" + SHADER);
		write("Ink/seed.frag", "#include \"../lib/noise.glsl\"\n" + SHADER);
		OpenProject project = open();
		project.runThisFile(path("Ink/main.frag"));

		prepare(project);

		java.util.Map<ProjectPath, FileRole> roles =
				new java.util.LinkedHashMap<>();
		for (OpenProject.Used used : project.used()) {
			roles.put(used.path(), used.role());
		}
		assertEquals(new FileRole(FileRole.Kind.RUNS, List.of()),
				roles.get(path("Ink/main.frag")));
		assertEquals(FileRole.Kind.PASS, roles.get(path("Ink/ink.frag"))
				.kind());
		assertEquals(new FileRole(FileRole.Kind.FIRST_FRAME,
				List.of(path("Ink/ink.frag"))), roles.get(path("Ink/seed.frag")));
		assertEquals(new FileRole(FileRole.Kind.INCLUDE,
						List.of(path("Ink/ink.frag"), path("Ink/seed.frag"))),
				roles.get(path("lib/noise.glsl")));
		assertEquals(new FileRole(FileRole.Kind.INCLUDE,
				List.of(path("Ink/ink.frag"))), roles.get(path("lib/color.glsl")));
		assertEquals(new FileRole(FileRole.Kind.TEXTURE,
						List.of(path("Ink/main.frag"))),
				roles.get(path("textures/noise.png")));
	}

	// A report of the build of what ran before may come after what
	// runs changed: that build is not read by what runs now.
	@Test
	public void readsOnlyOfTheBuildOfWhatRunsNow() throws IOException {
		write("a.frag", "#include \"lib/common.glsl\"\n" + SHADER);
		write("b.frag", SHADER);
		write("lib/common.glsl", "// common\n");
		OpenProject project = open();
		project.runThisFile(path("a.frag"));
		prepare(project);
		assertTrue(project.reads(path("lib/common.glsl")));
		assertTrue(project.reads(path("a.frag")));

		project.runThisFile(path("b.frag"));

		assertTrue(project.uses(path("a.frag")));
		assertFalse(project.reads(path("a.frag")));
		assertFalse(project.reads(path("lib/common.glsl")));

		prepare(project);

		assertTrue(project.reads(path("b.frag")));
		assertFalse(project.reads(path("a.frag")));
	}

	@Test
	public void theEntryOnlyCheckedToExistIsNotUsed() throws IOException {
		write("a.glsl", SHADER);
		write("b.glsl", SHADER);
		write("shader-project.json", "{\"entry\": \"a.glsl\"}");
		OpenProject project = open();
		project.runThisFile(path("b.glsl"));
		settle();

		Preparation preparation = prepare(project);

		assertTrue(preparation.files().containsKey(path("a.glsl")));
		assertEquals(List.of(runs("b.glsl")),
				project.used());
		assertFalse(project.uses(path("a.glsl")));
	}

	@Test
	public void leavesOutFilesTheBuildCouldNotRead() throws IOException {
		write("main.frag", "#include \"missing.glsl\"\n" + SHADER);
		OpenProject project = open();

		prepare(project);

		assertEquals(List.of(runs("main.frag")),
				project.used());
	}

	@Test
	public void runsATextFileOfAnyNameWhoseOwnTextDefinesMain()
			throws IOException {
		write("main.frag", SHADER);
		write("tight.glsl", "void main(){}");
		write("lib/common.glsl", "float f() { return 1.0; }\n");
		write("declared.glsl", "void main();\n");
		write("disabled.glsl", "#if 0\nvoid main() {}\n#endif\n");
		write("commented.glsl", "// void main() {}\n");
		write("toy.glsl", "void mainImage(out vec4 c, in vec2 p) {}\n");
		write("toy-declared.glsl",
				"void mainImage(out vec4 c, in vec2 p);\n");
		write("notes.txt", SHADER);
		write("other.wgsl", SHADER);
		OpenProject project = open();

		assertTrue(canRun(project, "main.frag"));
		assertTrue(canRun(project, "tight.glsl"));
		assertFalse(canRun(project, "lib/common.glsl"));
		assertFalse(canRun(project, "declared.glsl"));
		assertFalse(canRun(project, "disabled.glsl"));
		assertFalse(canRun(project, "commented.glsl"));
		// Shadertoy's form: its error row offers to convert it.
		assertTrue(canRun(project, "toy.glsl"));
		assertFalse(canRun(project, "toy-declared.glsl"));
		// The name plays no part.
		assertTrue(canRun(project, "notes.txt"));
		// Unless it is another shading language's.
		assertFalse(canRun(project, "other.wgsl"));
		assertEquals(OpenProject.Runs.NO, project.runs(path("other.glsl")));
		edit(project, document(project, "lib/common.glsl"), "void main() {}");
		assertTrue(canRun(project, "lib/common.glsl"));
	}

	@Test
	public void findsWhetherALargeFileRunsOnTheWorkerOncePerText()
			throws IOException {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 500_000; ++i) {
			text.append("float x;\n");
		}
		write("big.glsl", text.append("void main() {}\n").toString());
		OpenProject project = open();
		Document big = document(project, "big.glsl");
		List<Runnable> posted = new ArrayList<>();
		project.setListener(posted::add, () -> {
		});

		assertEquals(OpenProject.Runs.UNKNOWN, project.runs(path("big.glsl")));
		assertEquals(OpenProject.Runs.UNKNOWN, project.runs(path("big.glsl")));
		assertEquals(1, worker.size());
		settle();
		assertEquals(1, drain(posted));
		assertEquals(OpenProject.Runs.YES, project.runs(path("big.glsl")));

		edit(project, big, "void f() {}");
		drain(posted);
		// The answer before stays until the new one is known and told.
		assertEquals(OpenProject.Runs.YES, project.runs(path("big.glsl")));
		assertEquals(1, worker.size());
		settle();
		assertEquals(1, drain(posted));
		assertEquals(OpenProject.Runs.NO, project.runs(path("big.glsl")));
	}

	// Typed faster than it is read: only the newest text asked is read.
	@Test
	public void findsWhetherAFileRunsForTheNewestTextAskedOnly()
			throws IOException {
		OpenProject project = open();
		Document a = shown(project, "a.glsl", "void f() {}");
		ProjectPath path = path("a.glsl");
		List<Runnable> posted = new ArrayList<>();
		project.setListener(posted::add, () -> {
		});
		project.runs(path);
		settle(posted);
		assertEquals(OpenProject.Runs.NO, project.runs(path));

		for (String text : List.of("void main() {}", "void g() {}",
				"void main() {}")) {
			edit(project, a, text);
			assertEquals(OpenProject.Runs.NO, project.runs(path));
		}
		assertEquals(3, worker.size());
		worker.run();
		assertEquals(1, main.size());
		settle(posted);
		assertEquals(OpenProject.Runs.YES, project.runs(path));
	}

	// The bar of the editor: a key costs no work in proportion to the
	// text or the folder. The journal needs only its timers, a delay
	// after the last key and a limit after the first, which post one
	// write to the worker when they ring.
	@Test
	public void keysAreNotToldAndQueueNoWorkButTheJournalsTimers()
			throws IOException {
		OpenProject project = open();
		Document a = shown(project, "a.glsl", SHADER);
		ProjectPath path = path("a.glsl");
		List<Runnable> posted = new ArrayList<>();
		int[] heard = {0};
		// As the screen: what it is told lists the drawer, whose row of
		// the file asks whether it runs.
		project.setListener(posted::add, () -> {
			++heard[0];
			project.runs(path);
		});
		project.runs(path);
		// The file turns unsaved: that is told once.
		a.replace(0, 0, Text.of(" "));
		settle(posted);
		steps.later.run();
		settle(posted);
		heard[0] = 0;
		int queued = 0;

		for (int i = 0; i < 50; ++i) {
			a.replace(0, 0, Text.of("x"));
			do {
				queued += worker.size();
				settle();
			} while (drain(posted) > 0);
		}

		assertEquals(0, heard[0]);
		assertEquals(0, queued);
		assertEquals(2, steps.later.size());
		steps.later.run();
		// The journal's write, then the history's: the text waits for
		// nothing.
		assertEquals(2, worker.size());
		worker.step();
		assertEquals(a.text().toString(), journaled("a.glsl"));
		settle(posted);
		// Asked, it answers what it knew and reads the text once; the
		// same answer is not told.
		assertEquals(OpenProject.Runs.YES, project.runs(path));
		assertEquals(1, worker.size());
		settle(posted);
		assertEquals(0, heard[0]);
	}

	@Test
	public void tellsWhatTheStorageOffers() throws IOException {
		write("main.frag", SHADER);

		assertTrue(open().offers(path("main.frag")).write());
		assertEquals(ProjectStore.Offers.NONE, open(new MemoryProjectFiles()
				.put("main.frag", SHADER)).offers(path("main.frag")));
	}

	@Test
	public void tellsTheListenerOnceThroughItsExecutor() throws IOException {
		write("a.glsl", "a");
		OpenProject project = open();
		document(project, "a.glsl");
		List<Runnable> posted = new ArrayList<>();
		int[] heard = {0};
		project.setListener(posted::add, () -> ++heard[0]);

		edit(project, "a.glsl", "a!");
		edit(project, "a.glsl", "a!!");
		OpenProject.Build build = build(project);
		project.setDiagnostics(build, List.of(ProjectDiagnostic.error("e")));

		assertEquals(0, heard[0]);
		assertEquals(1, posted.size());
		posted.remove(0).run();
		assertEquals(1, heard[0]);
		edit(project, "a.glsl", "a!!!");
		project.setDiagnostics(build, List.of());
		assertTrue(posted.isEmpty());
		assertEquals(1, project.errors());
	}

	@Test
	public void tellsTheListenerWhatTheScreensMark() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "// lib\n");
		write("b.glsl", SHADER);
		OpenProject project = open();
		document(project, "lib.glsl");
		List<Runnable> posted = new ArrayList<>();
		project.setListener(posted::add, () -> {
		});

		edit(project, "lib.glsl", "// edited\n");
		assertEquals(1, drain(posted));
		save(project, true);
		assertEquals(1, drain(posted));
		OpenProject.Build build = build(project);
		assertEquals(1, drain(posted));
		project.setDiagnostics(build, List.of(ProjectDiagnostic.error("e")));
		assertEquals(1, drain(posted));
		project.runThisFile(path("b.glsl"));
		assertEquals(1, drain(posted));
		edit(project, "lib.glsl", "// mine\n");
		drain(posted);
		write("lib.glsl", "// theirs\n");
		refresh(project);
		assertEquals(Set.of(path("lib.glsl")), project.conflicts().keySet());
		assertEquals(1, drain(posted));
		refresh(project);
		assertEquals(0, drain(posted));

		project.setListener(null, null);
		project.resolve(path("lib.glsl"), OpenProject.Choice.KEEP,
				project.seen(path("lib.glsl")));
		assertEquals(0, drain(posted));
	}

	@Test
	public void knowsItsNameAndWhereItIs() {
		assertNull(open().name());
		new ProjectSessions(sessionsDir).remember(id, "aurora",
				"ShaderEditor / Shaders", 1);

		OpenProject project = open();

		assertEquals("aurora", project.name());
		assertEquals("ShaderEditor / Shaders", project.location());
	}

	@Test
	public void showsTheFileShownLastAfterReopening() throws IOException {
		write("lib/common.glsl", "// common\n");
		OpenProject project = open();
		assertNull(project.show(path("lib/common.glsl")));

		project.persist();
		settle();

		assertEquals(path("lib/common.glsl"), open().shown());
		assertEquals(path("lib/common.glsl"),
				new ProjectSessions(sessionsDir).shown(id));
	}

	@Test
	public void groupsDiagnosticsByFile() throws IOException {
		OpenProject project = open();
		ProjectDiagnostic inMain = new ProjectDiagnostic(Severity.WARNING,
				"unused", path("main.frag"), 3);
		ProjectDiagnostic inLib = new ProjectDiagnostic(Severity.ERROR,
				"syntax error", path("lib/common.glsl"), 7);
		ProjectDiagnostic nowhere = ProjectDiagnostic.error("driver crashed");

		project.setDiagnostics(build(project),
				List.of(inMain, inLib, nowhere));

		assertEquals(List.of(inLib), project.diagnostics(
				path("lib/common.glsl")));
		assertEquals(List.of(inMain), project.diagnostics(path("main.frag")));
		assertEquals(List.of(), project.diagnostics(path("other.glsl")));
		assertEquals(List.of(), project.diagnostics(null));
		assertEquals(List.of(inMain, inLib, nowhere), project.diagnostics());
		assertEquals(2, project.errors());
	}

	@Test
	public void opensOnlyTextOfAtMost16MiBInTheEditor() throws IOException {
		// A picture named like a shader, a shader named like a picture.
		Files.write(new File(root, "image.frag").toPath(), Pictures.png(1));
		write("shader.png", "void main() {}");
		Files.write(new File(root, "data.bin").toPath(), new byte[]{0, 1, 2});
		write("notes.txt", "notes");
		write("big.glsl", "// " + "x".repeat(2 * 1024 * 1024));
		byte[] large = java.util.Arrays.copyOf(Pictures.png(),
				(int) Document.MAX_BYTES + 1);
		Files.write(new File(root, "large").toPath(), large);
		OpenProject project = open();

		assertEquals("image.frag is a picture, not text",
				load(project, "image.frag"));
		assertEquals("void main() {}", text(project, "shader.png"));
		// Told from its first bytes, without reading it.
		assertEquals("large is a picture, not text",
				english(this.<Said>await(done -> project.load(path("large"),
						Document.MAX_BYTES + 1, done))));
		assertNotNull(load(project, "data.bin"));
		assertNotNull(load(project, "missing.glsl"));
		assertEquals("notes", text(project, "notes.txt"));
		assertEquals("big.glsl is larger than 16 MiB",
				english(this.<Said>await(done -> project.load(path("big.glsl"),
						Document.MAX_BYTES + 1, done))));
		assertNull(load(project, "big.glsl"));
	}

	@Test
	public void fileTheDeviceHasNoMemoryForIsRefusedWithoutACrash()
			throws IOException {
		write("a.glsl", "stored");
		write("big.glsl", "big");
		ProjectPath big = path("big.glsl");
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		OpenProject project = open(new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return read(path, Long.MAX_VALUE);
			}

			@Override
			public Read read(ProjectPath path, long limit) {
				if (big.equals(path)) {
					throw new OutOfMemoryError();
				}
				return files.read(path, limit);
			}
		});

		String problem = load(project, "big.glsl");

		assertEquals("big.glsl is too large for this device", problem);
		assertNull(project.document(big));
		assertEquals("stored", text(project, "a.glsl"));
	}

	// What the editor opens runs, is shared and becomes the wallpaper.
	@Test
	public void aFileOfTwoMebibytesRuns() throws IOException {
		write("main.frag", SHADER + "// some words\n".repeat(160_000));
		OpenProject project = open();
		document(project, "main.frag").type(0, 0, Text.of(""));
		Preparation[] made = {null};
		project.prepare(BuiltinNames.ALL,
				build -> made[0] = build.preparation());
		steps.settle();

		assertEquals(List.of(), made[0].diagnostics());
		assertNotNull(made[0].plan());
		OpenProject.Shared shared = (sharing, problem) -> {
			assertNull(problem);
			assertEquals(Set.of("main.frag"), sharing.files().keySet());
			assertEquals(List.of(), sharing.missing());
		};
		project.share(BuiltinNames.ALL, path("main.frag"),
				(files, entry) -> OwnNumbers.NONE, shared);
		steps.settle();
		assertNull(new WallpaperSnapshots(new File(root, "wallpaper"))
				.install(made[0], path("main.frag"), 1f, 0, path("main.frag"),
						null, OwnNumbers.NONE));
	}

	// Each answers that there is nothing, and the text stays.
	@Test
	public void aRenameIsNotToldWithoutTheTextsOfTheFolder()
			throws IOException {
		String include = "#include \"lib.glsl\"\n";
		write("main.frag", include + "void main() {}\n");
		write("other.frag", include + "void main() { f(); }\n");
		write("lib.glsl", "void f() {}\n");
		OpenProject project = open();
		project.prepare(BuiltinNames.ALL, build -> {
		});
		settle();
		OpenProject.FolderTexts whole = await(done -> project.folderTexts(
				() -> true, done));
		ProjectPath lib = path("lib.glsl");
		BuiltTrees.Place declared = new BuiltTrees.Place(lib, 0, 5, 6,
				"void f() {}");
		BuiltTrees.Place called = new BuiltTrees.Place(path("other.frag"),
				1, 14, 15, "void main() { f(); }");

		BuiltTrees.Uses uses = await(done -> project.uses(() -> true,
				BuiltinNames.ALL, whole, whole.texts(),
				List.of(declared, called), 0, done));
		assertEquals(Set.of(0, 1), uses.renamed());
		// Another file may call it too.
		uses = await(done -> project.uses(() -> true, BuiltinNames.ALL,
				new OpenProject.FolderTexts(whole.texts(), whole.names(),
						List.of("big.frag"), path("big.frag"), whole.files()),
				whole.texts(), List.of(declared, called), 0, done));
		assertEquals(2, uses.meanings().size());
		assertEquals(Set.of(), uses.renamed());
		assertEquals(path("big.frag"), uses.refused().file());
		BuiltTrees.Uses without = await(done -> project.uses(() -> true,
				BuiltinNames.ALL, new OpenProject.FolderTexts(Map.of(),
						Map.of(), List.of("/"), null, whole.files()),
				Map.of(lib, whole.texts().get(lib)), List.of(declared), 0,
				done));
		assertNull(without);
	}

	@Test
	public void workTheDeviceHasNoMemoryForIsGivenUp() throws IOException {
		write("main.frag", "#include \"big.glsl\"\n" + SHADER);
		write("big.glsl", "float big;\n");
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		boolean[] full = {false};
		OpenProject project = open(new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return read(path, Long.MAX_VALUE);
			}

			@Override
			public Read read(ProjectPath path, long limit) {
				if (full[0] && path.equals(path("big.glsl"))) {
					throw new OutOfMemoryError();
				}
				return files.read(path, limit);
			}

			@Override
			public Listing list(ProjectPath folder) {
				return files.list(folder);
			}
		});
		ProjectPath main = path("main.frag");
		Document document = document(project, "main.frag");
		full[0] = true;
		List<Object> told = new ArrayList<>();

		project.prepare(BuiltinNames.ALL, build -> {
			assertNull(build.preparation().plan());
			assertEquals(List.of(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR,
					Preparation.NO_MEMORY, main, 0)),
					build.preparation().diagnostics());
			told.add("build");
		});
		steps.settle();
		project.definition(BuiltinNames.ALL, main, 0, 0, definition -> {
			assertNull(definition);
			told.add("definition");
		});
		steps.settle();
		project.scope(main, BuiltinNames.ALL).read(() -> told.add("scope"));
		steps.settle();
		project.offLines(BuiltinNames.ALL, main, 3, off -> {
			assertEquals(List.of(), off);
			told.add("off");
		});
		steps.settle();
		project.folderTexts(() -> true, folder -> {
			// What fits is told all the same, and what does not by its name.
			assertEquals(Set.of(main), folder.texts().keySet());
			assertEquals(List.of("big.glsl"), folder.unread());
			assertEquals(path("big.glsl"), folder.tooLarge());
			told.add("folder");
		});
		steps.settle();
		// Others may read it than those known to.
		project.readers(path("big.glsl"), () -> true, readers -> {
			assertEquals(List.of(main), readers.users());
			assertTrue(readers.givenUp());
			told.add("readers");
		});
		steps.settle();
		assertEquals(List.of("build", "definition", "scope", "off",
				"folder", "readers"), told);
		assertEquals(document, project.document(main));

		full[0] = false;
		Preparation[] again = {null};
		project.prepare(BuiltinNames.ALL,
				build -> again[0] = build.preparation());
		steps.settle();
		assertNotNull(again[0].plan());
	}

	// Back in the app while there is no room: nothing is in conflict, and
	// what ran runs.
	@Test
	public void unsavedTextIsSavedAfterAReturnWithoutRoom()
			throws IOException {
		write("shader-project.json", "{\"entry\": \"b.frag\"}");
		write("b.frag", SHADER);
		write("a.frag", SHADER);
		OpenProject project = open();
		edit(project, document(project, "a.frag"), "mine");
		ProjectPath ran = project.running();

		RoomKept.none(() -> refresh(project));

		assertEquals(Map.of(), project.conflicts());
		assertEquals(ran, project.running());
		save(project, true);
		assertEquals("mine", read("a.frag"));
	}

	// The chosen file is there, though it cannot be read now.
	@Test
	public void whatRunsStaysWhereItsUnsavedTextHasNoRoom()
			throws IOException {
		write("main.frag", SHADER);
		write("b.frag", SHADER);
		OpenProject project = open();
		edit(project, document(project, "b.frag"), "mine");
		project.runThisFile(path("b.frag"));
		steps.settle();
		project.close();
		steps.settle();

		OpenProject[] again = {null};
		RoomKept.none(() -> {
			again[0] = open();
			refresh(again[0]);
		});

		assertEquals(path("b.frag"), again[0].running());
		assertEquals("mine", document(again[0], "b.frag").text()
				.toString());
	}

	// Never a copy that lacks what its shader reads.
	@Test
	public void aCopyThereIsNoRoomForIsNotMade() throws IOException {
		write("main.frag", "#include \"lib.glsl\"\n" + SHADER);
		write("lib.glsl", "float a;\n");
		OpenProject project = open();
		edit(project, document(project, "lib.glsl"), "float b;\n");
		OpenProject.Moment moment = project.moment();
		List<Object> told = new ArrayList<>();

		RoomKept.none(() -> {
			moment.reads(BuiltinNames.ALL, path("main.frag"),
					path("main.frag"), told::add);
			project.close();
			steps.settle();
		});

		assertEquals(Collections.singletonList(null), told);
	}

	@Test
	public void aCopyNamesTheFileThereIsNoRoomFor() throws IOException {
		write("a.glsl", "stored");
		OpenProject before = open();
		edit(before, document(before, "a.glsl"), "mine");
		before.close();
		steps.settle();
		OpenProject project = open();
		MemoryProjectFiles copy = new MemoryProjectFiles();
		copy.writable = true;
		Map<ProjectPath, Said> problems = new HashMap<>();

		RoomKept.none(() -> {
			project.copyTo(copy, List.of(path("a.glsl")), problems::putAll);
			steps.settle();
		});

		assertTrue("" + problems, problems.get(path("a.glsl")).english().contains(
				"it is too large for this device"));
		assertNull(copy.read(path("a.glsl")));
	}

	// Together small texts take as much as a large one: where they do, the
	// rest is not even read, as each would be refused on its own.
	@Test
	public void smallTextsAreReadWhileAllOfThemFit() throws IOException {
		String text = "// sixteen here\n".repeat(4 << 10);
		for (int i = 0; i < 10; ++i) {
			write(i + ".glsl", text);
		}
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		List<ProjectPath> read = new ArrayList<>();
		OpenProject project = open(new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return read(path, Long.MAX_VALUE);
			}

			@Override
			public Read read(ProjectPath path, long limit) {
				read.add(path);
				return files.read(path, limit);
			}

			@Override
			public byte[] head(ProjectPath path, int count) {
				return files.head(path, count);
			}

			@Override
			public Listing list(ProjectPath folder) {
				return files.list(folder);
			}
		});
		read.clear();
		OpenProject.FolderTexts[] folder = {null};

		RoomKept.small(() -> {
			project.folderTexts(() -> true, told -> folder[0] = told);
			steps.settle();
		});

		// Four of 64 KiB, at four bytes a character, are the first MiB.
		assertEquals(4, read.size());
		assertEquals(3, folder[0].texts().size());
		assertEquals(7, folder[0].unread().size());
		assertEquals(read.get(3), folder[0].tooLarge());
	}

	// Two large ones may not fit beside each other.
	@Test
	public void whatWasReadOfAShaderIsLetGoBeforeTheNextIsRead()
			throws IOException {
		write("a.frag", SHADER);
		write("b.frag", "#include \"b.glsl\"\n" + SHADER);
		write("b.glsl", "float b;\n");
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		OpenProject[] project = {null};
		List<Object> kept = new ArrayList<>();
		project[0] = open(new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				if (path.equals(path("b.glsl"))) {
					kept.add(project[0].trees);
				}
				return files.read(path);
			}

			@Override
			public Listing list(ProjectPath folder) {
				return files.list(folder);
			}
		});
		shown(project[0], "a.frag");
		project[0].runThisFile(path("a.frag"));
		prepare(project[0]);
		assertNotNull(project[0].trees);

		shown(project[0], "b.frag");
		project[0].runThisFile(path("b.frag"));
		assertNotNull(prepare(project[0]).plan());

		assertNull(kept.get(0));
	}

	@Test
	public void aManifestThereIsNoRoomForIsNotNone() throws IOException {
		write("shader-project.json", "{\"entry\": \"b.frag\"}");
		OpenProject project = open();

		RoomKept.none(() -> assertNotNull(
				project.manifest("").problem()));
	}

	// The list words it in the reader's language, also where a clone or a
	// ZIP brought the manifest.
	@Test
	public void whatIsWrongInAManifestKeepsItsKind() throws IOException {
		write("shader-project.json", "[]");
		write("in/shader-project.json", "{\"entri\": \"a.frag\"}");
		OpenProject project = open();
		assertEquals(Said.of(Said.Kind.MANIFEST_NOT_OBJECT),
				project.manifest("").problem());
		assertEquals(Said.of(Said.Kind.MANIFEST_KEY, "entri"),
				project.manifest("in").problem());
	}

	@Test
	public void keepsTheProjectFilesWhenOpening() throws IOException {
		write("main.frag", SHADER);
		byte[] before = Files.readAllBytes(new File(root, "main.frag")
				.toPath());

		OpenProject project = open();
		document(project, "main.frag");
		project.persist();
		refresh(project);

		assertArrayEquals(before, Files.readAllBytes(
				new File(root, "main.frag").toPath()));
		assertEquals(Set.of("main.frag"), Set.of(root.list()));
	}

	private OpenProject editedElsewhere() throws IOException {
		write("a.glsl", "stored");
		OpenProject project = open();
		edit(project, document(project, "a.glsl"), "mine");
		write("a.glsl", "theirs");
		refresh(project);
		assertEquals(Set.of(path("a.glsl")), project.conflicts().keySet());
		assertEquals("mine", project.document(path("a.glsl")).text()
				.toString());
		return project;
	}

	private OpenProject open() {
		return open(new DirectoryProjectFiles(root));
	}

	private OpenProject open(ProjectStore store) {
		ProjectSessions sessions = new ProjectSessions(sessionsDir);
		sessions.disk = disk;
		return OpenProject.open(id, store, null, null, sessions, worker,
				main, steps.timers, budget, null);
	}

	// The files of the journals, which a test makes fail.
	private final FaultyDisk disk = new FaultyDisk();

	private LiveProjects live() {
		return new LiveProjects(new ProjectSessions(sessionsDir), worker,
				main, steps.timers, budget);
	}

	// Return what the documents in memory besides the one shown take.
	private static long used(OpenProject project) {
		long used = 0;
		for (String name : List.of("0", "1", "2", "3", "4", "a", "b")) {
			ProjectPath path = path(name + ".glsl");
			Document document = project.document(path);
			if (document != null && !path.equals(project.shown())) {
				used += OpenProject.cost(document);
			}
		}
		return used;
	}

	private OpenProject open(LiveProjects live, LiveProjects.Opener opener) {
		OpenProject[] opened = {null};
		live.open(id, opener, project -> opened[0] = project);
		settle();
		assertNotNull(opened[0]);
		return opened[0];
	}

	private SafProjects.Opened folder(Locator locator) {
		return new SafProjects.Opened(new DirectoryProjectFiles(
				new File(locator.value())), null, null);
	}

	private void settle() {
		steps.settle();
	}

	@SuppressWarnings("unchecked")
	private <T> T await(Consumer<Callback<T>> call) {
		Object[] result = {NOTHING};
		call.accept(value -> result[0] = value);
		settle();
		assertNotSame(NOTHING, result[0]);
		return (T) result[0];
	}

	private String load(OpenProject project, String path) {
		return english(await(done -> project.load(path(path),
				ProjectStore.UNKNOWN, done)));
	}

	@Test
	public void aCopyOpensWhereTheFileWasInTheEditor() throws IOException {
		OpenProject opened = open();
		write("other.glsl", "void main() {}\n");
		write("copy.glsl", "#ifdef A\nvoid main() {}\n#endif\n");
		int[] scrolled = {0, 120, 1};

		opened.takeCopy(path("copy.glsl"), path("copy.glsl"),
				new Document.Selection(12, 12), scrolled, () -> {
				});
		settle();

		Document copy = opened.document(path("copy.glsl"));
		assertEquals(new Document.Selection(12, 12), copy.selection());
		assertArrayEquals(scrolled, opened.scroll(path("copy.glsl")));
	}

	@Test
	public void theCopyOfWhatRanRunsWhateverFileWasInTheEditor()
			throws IOException {
		OpenProject opened = open();
		write("other.glsl", "void main() {}\n");
		write("main.glsl", "void main() {}\n");
		write("blur.glsl", "float blur() { return 1.0; }\n");
		opened.runThisFile(path("other.glsl"));

		// The file in the editor is an include of the one that ran.
		opened.takeCopy(path("main.glsl"), path("blur.glsl"),
				new Document.Selection(3, 3), null, () -> {
				});
		settle();
		assertEquals(path("main.glsl"), opened.running());
		assertEquals(new Document.Selection(3, 3),
				opened.document(path("blur.glsl")).selection());

		// The file in the editor is the one that ran.
		opened.runThisFile(path("other.glsl"));
		opened.takeCopy(path("main.glsl"), path("main.glsl"),
				new Document.Selection(0, 0), null, () -> {
				});
		settle();
		assertEquals(path("main.glsl"), opened.running());
	}

	@Test
	public void aFileComesBackWhereItWasLeft() throws IOException {
		budget = 0;
		OpenProject project = open();
		write("lib/a.glsl", "float a;\nfloat b;\n");
		write("main.glsl", "void main() {}\n");
		Document a = shown(project, "lib/a.glsl");
		a.select(4, 11);
		project.keepPlace(path("lib/a.glsl"), new int[]{3, 40, 1});

		shown(project, "main.glsl");
		settle();
		// Its document left memory; the place did not.
		assertNull(project.document(path("lib/a.glsl")));
		assertEquals(new Document.Selection(4, 11),
				shown(project, "lib/a.glsl").selection());
		assertArrayEquals(new int[]{3, 40, 1},
				project.scroll(path("lib/a.glsl")));
	}

	@Test
	public void aPlaceFollowsRenamesAndGoesWithItsFile() throws IOException {
		budget = 0;
		OpenProject project = open();
		write("lib/noise/a.glsl", "float a;\n");
		write("main.glsl", "void main() {}\n");
		ProjectPath a = path("lib/noise/a.glsl");
		shown(project, a.toString()).select(2, 2);
		project.keepPlace(a, new int[]{0, 7, 1});
		shown(project, "main.glsl");

		assertTrue(this.<OpenProject.Moved>await(done -> project.rename(
				path("lib"), path("include"), done)) instanceof
				OpenProject.Renamed);
		ProjectPath moved = path("include/noise/a.glsl");
		assertArrayEquals(new int[]{0, 7, 1}, project.scroll(moved));
		assertNull(project.scroll(a));
		assertEquals(new Document.Selection(2, 2),
				shown(project, moved.toString()).selection());

		assertTrue(this.<OpenProject.Moved>await(done -> project.delete(
				path("include"), Map.of(), done)) instanceof
				OpenProject.Deleted);
		assertNull(project.scroll(moved));
		// A file of the same name is another one.
		write(moved.toString(), "float a;\n");
		assertEquals(new Document.Selection(0, 0),
				shown(project, moved.toString()).selection());
	}

	@Test
	public void theRowOfWhatRunsFollowsItsFiles() throws IOException {
		OpenProject project = open();
		write("main.glsl", "void main() {}\n");
		write("lib/a.glsl", "float a;\n");
		write("lib/b.glsl", "float b;\n");
		shown(project, "main.glsl");
		assertEquals(List.of(), project.row());
		project.runThisFile(path("main.glsl"));
		settle();
		assertTrue(project.look(path("main.glsl")));
		assertTrue(project.look(path("lib/a.glsl")));
		assertTrue(project.look(path("lib/b.glsl")));
		assertFalse(project.look(path("lib/b.glsl")));

		assertTrue(this.<OpenProject.Moved>await(done -> project.rename(
				path("lib"), path("include"), done)) instanceof
				OpenProject.Renamed);
		assertEquals(List.of(path("main.glsl"), path("include/a.glsl"),
				path("include/b.glsl")), project.row());
		assertEquals(path("include/a.glsl"),
				project.before(path("include/b.glsl")));

		// Deleted while it is the one shown.
		shown(project, "include/b.glsl");
		assertTrue(this.<OpenProject.Moved>await(done -> project.delete(
				path("include/b.glsl"), Map.of(), done)) instanceof
				OpenProject.Deleted);
		project.keepPlace(path("include/b.glsl"), new int[]{0, 1, 1});
		assertNull(project.scroll(path("include/b.glsl")));
		assertEquals(List.of(path("main.glsl"), path("include/a.glsl")),
				project.row());
	}

	// As ProjectFileManager.open: load, keep the place of the file left,
	// then show and look.
	private void goTo(OpenProject project, String from, int[] scroll,
			String to) {
		project.load(path(to), ProjectStore.UNKNOWN, problem -> {
			assertNull(problem);
			if (from != null) {
				project.keepPlace(path(from), scroll);
			}
			project.show(path(to));
			project.look(path(to));
		});
		settle();
	}

	@Test
	public void aLargeFileLeftKeepsItsScroll() throws IOException {
		budget = 0;
		OpenProject project = open();
		write("a.glsl", "float a;\nfloat b;\n");
		write("main.glsl", "void main() {}\n");
		goTo(project, null, null, "a.glsl");
		goTo(project, "a.glsl", new int[]{3, 40, 1}, "main.glsl");
		assertArrayEquals(new int[]{3, 40, 1},
				project.scroll(path("a.glsl")));
		// Gone, nothing is kept of it.
		project.keepPlace(path("gone.glsl"), new int[]{1, 1, 1});
		assertNull(project.scroll(path("gone.glsl")));
	}

	@Test
	public void aScrollKeptBeforeDoesNotMoveTheCaretBack()
			throws IOException {
		budget = 0;
		OpenProject project = open();
		write("a.glsl", "float a;\nfloat b;\n");
		write("main.glsl", "void main() {}\n");
		goTo(project, null, null, "a.glsl");
		project.document(path("a.glsl")).select(2, 2);
		// The app went to the background once.
		project.keepPlace(path("a.glsl"), new int[]{0, 5, 1});
		project.document(path("a.glsl")).select(12, 12);
		goTo(project, "a.glsl", new int[]{0, 40, 1}, "main.glsl");
		goTo(project, "main.glsl", new int[]{0, 0, 1}, "a.glsl");
		assertEquals(new Document.Selection(12, 12),
				project.document(path("a.glsl")).selection());
	}

	@Test
	public void aKilledProcessKeepsTheNewerCaret() throws IOException {
		OpenProject project = open();
		write("a.glsl", "float a;\nfloat b;\n");
		goTo(project, null, null, "a.glsl");
		Document a = project.document(path("a.glsl"));
		a.select(2, 2);
		project.keepPlace(path("a.glsl"), new int[]{0, 5, 1});
		settle();
		// Typed and journaled in front, then killed.
		a.select(9, 9);
		a.replace(9, 9, Text.of("xy"));
		a.select(11, 11);
		project.persist();
		settle();
		assertEquals(new Document.Selection(11, 11),
				shown(open(), "a.glsl").selection());
	}

	@Test
	public void undoOfADeleteBringsTheScrollBack() throws IOException {
		OpenProject project = open();
		write("main.glsl", "void main() {}\n");
		write("a.glsl", "float a;\nfloat b;\n");
		goTo(project, null, null, "a.glsl");
		goTo(project, "a.glsl", new int[]{0, 40, 1}, "main.glsl");
		restored(project, deleted(project, path("a.glsl")));
		assertArrayEquals(new int[]{0, 40, 1},
				project.scroll(path("a.glsl")));
	}

	@Test
	public void undoOfADeleteBringsCaretAndRowBack()
			throws IOException {
		OpenProject project = open();
		write("main.glsl", "void main() {}\n");
		write("a.glsl", "float a;\nfloat b;\n");
		write("b.glsl", "float b;\n");
		project.runThisFile(path("main.glsl"));
		goTo(project, null, null, "main.glsl");
		goTo(project, "main.glsl", new int[]{0, 0, 1}, "a.glsl");
		project.document(path("a.glsl")).select(4, 4);
		goTo(project, "a.glsl", new int[]{0, 40, 1}, "b.glsl");
		OpenProject.Undo undo = deleted(project, path("a.glsl"));
		restored(project, undo);
		assertEquals("caret", new Document.Selection(4, 4),
				document(project, "a.glsl").selection());
		assertEquals("row", List.of(path("main.glsl"), path("a.glsl"),
				path("b.glsl")), project.row());
	}

	@Test
	public void whereNothingRunsThereIsAFileBefore()
			throws IOException {
		OpenProject project = open();
		write("a.glsl", "float a;\n");
		write("b.glsl", "float b;\n");
		goTo(project, null, null, "a.glsl");
		goTo(project, "a.glsl", new int[]{0, 0, 1}, "b.glsl");
		assertNull(project.running());
		assertEquals(path("a.glsl"), project.before(path("b.glsl")));
	}

	@Test
	public void anotherShaderAndBackHasItsRow() throws IOException {
		OpenProject project = open();
		for (String name : List.of("m.glsl", "n.glsl", "a.glsl", "b.glsl")) {
			write(name, "void main() {}\n");
		}
		project.runThisFile(path("m.glsl"));
		goTo(project, null, null, "m.glsl");
		goTo(project, "m.glsl", new int[]{0, 1, 1}, "a.glsl");
		project.runThisFile(path("n.glsl"));
		goTo(project, "a.glsl", new int[]{0, 2, 1}, "n.glsl");
		goTo(project, "n.glsl", new int[]{0, 3, 1}, "b.glsl");
		assertEquals(List.of(path("n.glsl"), path("b.glsl")), project.row());
		project.runThisFile(path("m.glsl"));
		goTo(project, "b.glsl", new int[]{0, 4, 1}, "m.glsl");
		assertEquals(List.of(path("m.glsl"), path("a.glsl")), project.row());
		assertArrayEquals(new int[]{0, 1, 1}, project.scroll(path("m.glsl")));
	}

	@Test
	public void theRowAndThePlacesAreThereAfterTheProcessEnded()
			throws IOException {
		OpenProject project = open();
		write("main.glsl", "void main() {}\n");
		write("lib/a.glsl", "float a;\nfloat b;\n");
		shown(project, "main.glsl");
		project.runThisFile(path("main.glsl"));
		settle();
		project.look(path("main.glsl"));
		shown(project, "lib/a.glsl").select(3, 9);
		project.keepPlace(path("lib/a.glsl"), new int[]{5, 50, 1});
		project.look(path("lib/a.glsl"));
		// Gone while a file is on its way: the one shown stays the one
		// before, and the row is as it was.
		write("late.glsl", "float l;\n");
		project.load(path("late.glsl"), ProjectStore.UNKNOWN, problem -> {
		});
		await(done -> {
			project.flush(() -> done.done(true));
		});

		OpenProject next = open();
		assertEquals(path("lib/a.glsl"), next.shown());
		assertEquals(List.of(path("main.glsl"), path("lib/a.glsl")),
				next.row());
		assertEquals(path("main.glsl"), next.before(path("lib/a.glsl")));
		assertArrayEquals(new int[]{5, 50, 1},
				next.scroll(path("lib/a.glsl")));
		assertEquals(new Document.Selection(3, 9),
				shown(next, "lib/a.glsl").selection());
	}

	@Test
	public void placesThatCannotBeReadAreNone() throws IOException {
		OpenedFiles files = new OpenedFiles();
		files.look(path("main.glsl"), path("a.glsl"));
		byte[] whole = files.encode();
		byte[] cut = Arrays.copyOf(whole, whole.length - 3);
		files = OpenedFiles.read(cut);
		assertEquals(List.of(path("main.glsl")),
				files.row(path("main.glsl")));
		files = OpenedFiles.read(new byte[]{1, 2});
		files = OpenedFiles.read(null);
		files = OpenedFiles.read(whole);
		assertEquals(List.of(path("main.glsl"), path("a.glsl")),
				files.row(path("main.glsl")));
	}

	// Written before a place said whether the caret was in sight.
	@Test
	public void placesOfAnEarlierVersionAreKept() throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeInt(0x53454f31);
		out.writeInt(2);
		out.writeUTF("main.glsl");
		out.writeInt(0);
		out.writeInt(-1);
		out.writeUTF("a.glsl");
		out.writeInt(3);
		out.writeInt(40);
		out.writeUTF("main.glsl");
		out.writeInt(1);
		out.writeUTF("a.glsl");

		OpenedFiles files = OpenedFiles.read(OpenedFiles.read(
				bytes.toByteArray()).encode());

		assertNull(files.scroll(path("main.glsl")));
		assertArrayEquals(new int[]{3, 40, 0}, files.scroll(path("a.glsl")));
		assertEquals(List.of(path("main.glsl"), path("a.glsl")),
				files.row(path("main.glsl")));
	}

	private File openedFile() {
		return new File(new File(sessionsDir, id), "opened");
	}

	@Test
	public void aDamagedPathInTheSessionStillOpens()
			throws IOException {
		write("a.glsl", "float a;\n");
		OpenedFiles files = new OpenedFiles();
		files.keep(path("a.glsl"), new int[]{0, 0, 1});
		byte[] bytes = files.encode();
		// "a.glsl" becomes "/.glsl".
		bytes[10] = '/';
		Files.write(openedFile().toPath(), bytes);
		open();
	}

	@Test
	public void aDamagedScrollInTheSessionStillOpensTheFile()
			throws IOException {
		write("a.glsl", "float a;\n");
		OpenedFiles files = new OpenedFiles();
		files.keep(path("a.glsl"), new int[]{0, 0, 1});
		byte[] bytes = files.encode();
		bytes[16] = (byte) 0x80;
		Files.write(openedFile().toPath(), bytes);
		assertNotNull(shown(open(), "a.glsl"));
	}

	@Test
	public void thePlacesOfALargeLibraryAreReadAgain()
			throws IOException {
		OpenProject project = open();
		write("main.glsl", "void main() {}\n");
		OpenedFiles files = new OpenedFiles();
		int count = 0;
		for (; count < 5000; count += 100) {
			for (int i = 0; i < 100; ++i) {
				ProjectPath p = path("Shaders/My shader " +
						(count + i) + ".frag");
				files.look(p, p);
				files.keep(p, new int[]{0, 9, 1});
			}
		}
		ProjectSessions sessions = new ProjectSessions(sessionsDir);
		assertTrue(sessions.setOpened(id, files.encode()));
		assertNotNull(sessions.opened(id));
	}

	// As ProjectFileManager.switchTo for a file in memory, up to where the
	// text is read again behind it.
	private void tap(OpenProject project, String from, String to) {
		project.keepPlace(path(from), new int[]{0, 7, 1});
		assertNotNull(project.show(path(to)));
		project.look(path(to));
		project.load(path(to), ProjectStore.UNKNOWN, problem -> {
		});
	}

	private OpenProject two(ProjectStore store) throws IOException {
		write("main.glsl", "void main() {}\n");
		write("a.glsl", "float a;\nfloat b;\n");
		OpenProject project = open(store);
		project.runThisFile(path("main.glsl"));
		goTo(project, null, null, "main.glsl");
		goTo(project, "main.glsl", new int[]{0, 0, 1}, "a.glsl");
		project.document(path("a.glsl")).select(12, 12);
		goTo(project, "a.glsl", new int[]{0, 5, 1}, "main.glsl");
		return project;
	}

	@Test
	public void textTypedDuringTheCheckStays() throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		write("a.glsl", "float elsewhere;\n");
		tap(project, "main.glsl", "a.glsl");
		project.document(path("a.glsl")).replace(0, 0, Text.of("mine "));
		settle();
		assertEquals("mine float a;\nfloat b;\n",
				project.document(path("a.glsl")).text().toString());
		assertEquals(Set.of(path("a.glsl")), project.conflicts().keySet());
	}

	@Test
	public void aTextChangedOutsideIsShownWithItsCaret()
			throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		write("a.glsl", "float x;\nfloat yy;\nfloat z;\n");
		tap(project, "main.glsl", "a.glsl");
		Document a = project.document(path("a.glsl"));
		settle();
		assertSame(a, project.document(path("a.glsl")));
		assertEquals("float x;\nfloat yy;\nfloat z;\n", a.text().toString());
		assertEquals(new Document.Selection(12, 12), a.selection());
		assertTrue(project.conflicts().isEmpty());
	}

	@Test
	public void aFileGoneStaysShownAndSaysSo() throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		assertTrue(new File(root, "a.glsl").delete());
		tap(project, "main.glsl", "a.glsl");
		settle();
		assertNotNull(project.document(path("a.glsl")));
		assertEquals(FileTexts.Found.MISSING, project.found(path("a.glsl")));
	}

	@Test
	public void anUnreadableFileStaysShownAndSaysSo()
			throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		Files.write(new File(root, "a.glsl").toPath(),
				new byte[]{(byte) 0xff, (byte) 0xfe, 0});
		tap(project, "main.glsl", "a.glsl");
		settle();
		assertEquals("float a;\nfloat b;\n",
				project.document(path("a.glsl")).text().toString());
		assertNotEquals(FileTexts.Found.SAME, project.found(path("a.glsl")));
	}

	@Test
	public void twoQuickTapsShowTheSecond() throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		assertTrue(new File(root, "a.glsl").delete());
		tap(project, "main.glsl", "a.glsl");
		tap(project, "a.glsl", "main.glsl");
		settle();
		assertEquals(path("main.glsl"), project.shown());
		assertNotNull(project.document(path("main.glsl")));
		assertNull(project.document(path("a.glsl")));
	}

	@Test
	public void theShaderThatCannotBeOpenedKeepsItsRow()
			throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		write("b.glsl", "float b;\n");
		goTo(project, "main.glsl", new int[]{0, 0, 1}, "b.glsl");
		// A tap on main.glsl, which cannot be read this time.
		project.forget(path("main.glsl"));
		project.look(path("b.glsl"));
		assertEquals(List.of(path("main.glsl"), path("a.glsl"),
				path("b.glsl")), project.row());
	}

	@Test
	public void undoOfADeleteKeepsTheFileBefore() throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		write("b.glsl", "float b;\n");
		write("c.glsl", "float c;\n");
		goTo(project, "main.glsl", new int[]{0, 0, 1}, "b.glsl");
		goTo(project, "b.glsl", new int[]{0, 0, 1}, "c.glsl");
		assertEquals(path("b.glsl"), project.before(path("c.glsl")));
		restored(project, deleted(project, path("a.glsl")));
		project.look(path("c.glsl"));
		assertEquals(path("b.glsl"), project.before(path("c.glsl")));
	}

	@Test
	public void undoOfADeleteTwice() throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		write("b.glsl", "float b;\n");
		goTo(project, "main.glsl", new int[]{0, 0, 1}, "b.glsl");
		List<ProjectPath> row = project.row();
		for (int i = 0; i < 2; ++i) {
			OpenProject.Undo undo = deleted(project, path("a.glsl"));
			assertEquals(List.of(path("main.glsl"), path("b.glsl")),
					project.row());
			restored(project, undo);
			assertEquals(row, project.row());
			assertArrayEquals(new int[]{0, 5, 1},
					project.scroll(path("a.glsl")));
			// The same one again is refused and changes nothing.
			assertTrue(restored(project, undo) instanceof OpenProject.Refused);
			assertEquals(row, project.row());
		}
		assertEquals(new Document.Selection(12, 12),
				document(project, "a.glsl").selection());
		// The shader itself, with its row.
		restored(project, deleted(project, path("main.glsl")));
		assertEquals(path("main.glsl"), project.running());
		assertEquals(row, project.row());
	}

	@Test
	public void aFolderDeletedLeavesTheRowAndComesBackToIt()
			throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		write("lib/x.glsl", "float x;\n");
		goTo(project, "main.glsl", new int[]{0, 0, 1}, "lib/x.glsl");
		goTo(project, "lib/x.glsl", new int[]{0, 3, 1}, "main.glsl");
		List<ProjectPath> row = project.row();
		OpenProject.Undo undo = deleted(project, path("lib"));
		assertEquals(List.of(path("main.glsl"), path("a.glsl")),
				project.row());
		assertNull(project.scroll(path("lib/x.glsl")));
		restored(project, undo);
		assertEquals(row, project.row());
		assertArrayEquals(new int[]{0, 3, 1},
				project.scroll(path("lib/x.glsl")));
	}

	@Test
	public void undoAfterTheProjectWasOpenedAgain()
			throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		OpenProject.Undo undo = deleted(project, path("a.glsl"));
		project.close();
		settle();
		OpenProject again = open();
		restored(again, undo);
		assertEquals(List.of(path("main.glsl"), path("a.glsl")), again.row());
		assertArrayEquals(new int[]{0, 5, 1}, again.scroll(path("a.glsl")));
		assertEquals(new Document.Selection(12, 12),
				document(again, "a.glsl").selection());
	}

	@Test
	public void aFileThatCouldNotBeOpenedStaysOutOfTheRowNextTime()
			throws IOException {
		OpenProject project = two(new DirectoryProjectFiles(root));
		project.forget(path("a.glsl"));
		settle();
		assertEquals(List.of(path("main.glsl")), open().row());
	}

	private Document document(OpenProject project, String path) {
		assertNull(load(project, path));
		return project.document(path(path));
	}

	private Document document(OpenProject project, String path, String text)
			throws IOException {
		write(path, text);
		return document(project, path);
	}

	private boolean canRun(OpenProject project, String path) {
		document(project, path);
		project.runs(path(path));
		settle();
		return project.runs(path(path)) == OpenProject.Runs.YES;
	}

	private String text(OpenProject project, String path) {
		return document(project, path).text().toString();
	}

	private static void edit(OpenProject project, String path, String text) {
		edit(project, project.document(path(path)), text);
	}

	private static void edit(OpenProject project, Document document,
			String text) {
		document.replace(0, document.text().length(), Text.of(text));
	}

	private Map<ProjectPath, Outcome> save(OpenProject project,
			boolean explicit) {
		return await(done -> project.save(explicit, done));
	}

	private void flush(OpenProject project) {
		boolean[] flushed = {false};
		project.flush(() -> flushed[0] = true);
		settle();
		assertTrue(flushed[0]);
	}

	// Load path and show it when it is there, as a screen does, so it
	// stays whatever the budget.
	private Document shown(OpenProject project, String path) {
		ProjectPath file = path(path);
		project.load(file, ProjectStore.UNKNOWN, problem -> {
			assertNull(problem);
			project.show(file);
		});
		settle();
		return project.document(file);
	}

	private Document shown(OpenProject project, String path, String text)
			throws IOException {
		write(path, text);
		return shown(project, path);
	}

	private String reload(OpenProject project, ProjectPath path) {
		return english(await(done -> project.reload(path, done)));
	}

	private static String english(Said said) {
		return said != null ? said.english() : null;
	}

	// Put a file where the folder of the histories would be, so that
	// none can be written.
	private void noHistories() throws IOException {
		File history = new File(new File(sessionsDir, id), "history");
		assertTrue(delete(history));
		Files.write(history.toPath(), new byte[]{1});
	}

	private static boolean delete(File file) {
		File[] children = file.listFiles();
		if (children != null) {
			for (File child : children) {
				delete(child);
			}
		}
		return !file.exists() || file.delete();
	}

	// Return the files the journal keeps unsaved text of.
	private Set<ProjectPath> kept() {
		return new ProjectSessions(sessionsDir).unsaved(id);
	}

	// Flip a bit of the journal of a.glsl, at offset from its start, or
	// from its end when negative, and return its file.
	private File damage(int offset) throws IOException {
		File file = new ProjectSessions(sessionsDir).journal(id)
				.file(path("a.glsl"));
		byte[] bytes = Files.readAllBytes(file.toPath());
		bytes[offset < 0 ? bytes.length + offset : offset] ^= 1;
		Files.write(file.toPath(), bytes);
		return file;
	}

	// Return the text the journal keeps for path, or null.
	private String journaled(String path) {
		Journal.Recovered recovered = new ProjectSessions(sessionsDir)
				.journal(id).read(path(path));
		return recovered != null ? recovered.text().toString() : null;
	}

	private Set<ProjectPath> refresh(OpenProject project) {
		return await(project::refresh);
	}

	private List<Integer> off(OpenProject project, String path, int gles) {
		return await(done -> project.offLines(BuiltinNames.ALL, path(path),
				CompiledSource.language(gles, 0), done));
	}

	private static Knowledge.Scope scope(OpenProject project, String path) {
		return project.scope(path(path), BuiltinNames.ALL);
	}

	// Read what scope sees, as the editor asks after an analysis.
	private void read(Knowledge.Scope scope) {
		boolean[] heard = {false};
		scope.read(() -> heard[0] = true);
		settle();
		assertTrue(heard[0]);
	}

	private static List<String> names(List<Knowledge.Symbol> symbols) {
		List<String> names = new ArrayList<>();
		for (Knowledge.Symbol symbol : symbols) {
			names.add(symbol.name());
		}
		return names;
	}

	private Preparation prepare(OpenProject project) {
		return build(project).preparation();
	}

	private OpenProject.Build build(OpenProject project) {
		return await(done -> project.prepare(BuiltinNames.ALL, done));
	}

	private static String built(Preparation preparation, String path) {
		return new String(preparation.files().get(path(path)).bytes(),
				StandardCharsets.UTF_8);
	}

	// The file that runs, as the last build used it.
	private static OpenProject.Used runs(String file) {
		return new OpenProject.Used(path(file), false,
				new FileRole(FileRole.Kind.RUNS, List.of()));
	}

	private void write(String name, String text) throws IOException {
		File file = new File(root, name);
		File parent = file.getParentFile();
		assertTrue(parent.isDirectory() || parent.mkdirs());
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private String read(String name) throws IOException {
		return new String(Files.readAllBytes(new File(root, name).toPath()),
				StandardCharsets.UTF_8);
	}

	// Run the worker, main and what the listener was told until all
	// are idle.
	private void settle(List<Runnable> posted) {
		do {
			settle();
		} while (drain(posted) > 0);
	}

	private static int drain(List<Runnable> posted) {
		int count = posted.size();
		for (Runnable runnable : posted) {
			runnable.run();
		}
		posted.clear();
		return count;
	}

	private static List<String> names(OpenProject.Folder folder) {
		List<String> names = new ArrayList<>();
		for (OpenProject.Item item : folder.items()) {
			names.add(item.path().getFileName());
		}
		return names;
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	// For a build: text of name with from start to end replaced by with.
	private static Map<ProjectPath, Text> inPlace(String name, String text,
			int start, int end, String with) {
		return Map.of(path(name), Text.of(text.substring(0, start) + with +
				text.substring(end)));
	}

	private static final class FailingFiles implements ProjectStore {
		private final ProjectStore files;
		private final List<ProjectPath> listed = new ArrayList<>();
		private final List<ProjectPath> read = new ArrayList<>();
		private ProjectPath failing;
		private int forgotten;

		private FailingFiles(ProjectStore files) {
			this.files = files;
		}

		@Override
		public Read read(ProjectPath path) {
			read.add(path);
			return files.read(path);
		}

		@Override
		public Listing list(ProjectPath folder) {
			listed.add(folder);
			return files.list(folder);
		}

		@Override
		public void forgetListings() {
			++forgotten;
		}

		@Override
		public Change write(ProjectPath path, byte[] bytes,
				String expectedRevision) {
			return path.equals(failing)
					? new Refused(Refusal.FAILED, "the card was removed")
					: files.write(path, bytes, expectedRevision);
		}
	}
}
