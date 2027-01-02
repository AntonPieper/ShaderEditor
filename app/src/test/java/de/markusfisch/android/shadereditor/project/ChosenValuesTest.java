package de.markusfisch.android.shadereditor.project;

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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;

/**
 * What somebody chose for a shader's controls is kept beside it: every
 * row of the table of FILES 5.1e, and that it follows its files (5.1a).
 */
public class ChosenValuesTest {
	private static final String RAIN = "rain/controls.glsl";
	private static final String CONTROLS = """
			#pragma se control min=0 max=1
			const float DROPS = 0.5;
			#pragma se control choices="Street, Neon, Harbour"
			const int LIGHTS = 0;
			#pragma se control
			const vec3 MIST = vec3(0.5, 0.6, 0.8);
			""";
	private static final String SHADER = """
			#include "rain/controls.glsl"
			#pragma se control min=0 max=2
			uniform float time;
			void main() {}
			""";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Map<String, String> texts = new LinkedHashMap<>();
	private PictureStore store;

	@Before
	public void setUp() throws IOException {
		texts.put("a.frag", SHADER);
		texts.put("b.frag", SHADER);
		texts.put(RAIN, CONTROLS);
		store = Previews.store(temp.newFolder("store"));
	}

	@Test
	public void twoShadersOfOneIncludeHaveEachTheirOwn() {
		choose("a.frag", "DROPS", 0.85);
		choose("b.frag", "DROPS", 0.25);
		assertValue("a.frag", "DROPS", 0.85);
		assertValue("b.frag", "DROPS", 0.25);
		choose("a.frag", "MIST", 1, 0, 0.125);
		choose("a.frag", "LIGHTS", 2);
		choose("a.frag", "time", 0.5);
		assertValue("a.frag", "DROPS", 0.85);
		assertValue("a.frag", "MIST", 1, 0, 0.125);
		assertValue("a.frag", "LIGHTS", 2);
		assertValue("a.frag", "time", 0.5);
		assertEquals(1, mine("b.frag").size());
	}

	// The library, a folder from elsewhere and the examples.
	@Test
	public void everyPlaceKeepsThemInTheSameWay() throws IOException {
		File app = temp.newFolder("app");
		ProjectSessions sessions = new ProjectSessions(temp.newFolder(
				"sessions"));
		String tree = sessions.open(new Locator(Kind.TREE, "content://x"));
		String examples = sessions.open(new Locator(Kind.EXAMPLES,
				"examples"));
		for (PictureStore place : List.of(
				new Library(temp.newFolder("library"), app).store(),
				Previews.store(sessions.folder(tree)),
				Previews.store(sessions.folder(examples)))) {
			store = place;
			choose("a.frag", "DROPS", 0.85);
			assertTrue(kept().isFile());
			assertTrue(store.kept().follow(move("a.frag", "c.frag")));
			texts.put("c.frag", SHADER);
			assertValue("c.frag", "DROPS", 0.85);
			assertTrue(mine("a.frag").isEmpty());
		}
		// They go with the session.
		assertTrue(sessions.remove(examples));
		assertFalse(kept().exists());
	}

	// "Renamed or moved in the app".
	@Test
	public void theyFollowAShaderAFolderAndTheFileThatDeclares() {
		choose("a.frag", "DROPS", 0.85);
		choose("b.frag", "DROPS", 0.25);
		choose("b.frag", "time", 2);

		// The include alone, for every shader.
		texts.replaceAll((path, text) -> text.replace(RAIN,
				"lib/rain.glsl"));
		store.kept().follow(move(RAIN, "lib/rain.glsl"));
		texts.put("lib/rain.glsl", texts.remove(RAIN));
		assertValue("a.frag", "DROPS", 0.85);
		assertValue("b.frag", "DROPS", 0.25);

		// Its folder, then a shader into a folder.
		store.kept().follow(move("lib", "Wet"));
		texts.replaceAll((path, text) -> text.replace("lib/", "Wet/"));
		texts.put("Wet/rain.glsl", texts.remove("lib/rain.glsl"));
		store.kept().follow(move("b.frag", "Mine/b.frag"));
		texts.put("Mine/b.frag", texts.remove("b.frag").replace("Wet/",
				"../Wet/"));
		assertValue("a.frag", "DROPS", 0.85);
		assertValue("Mine/b.frag", "DROPS", 0.25);
		assertValue("Mine/b.frag", "time", 2);

		// A new file of the old name has none.
		texts.put("b.frag", SHADER.replace(RAIN, "Wet/rain.glsl"));
		assertTrue(mine("b.frag").isEmpty());
	}

	@Test
	public void whatFollowedAFileIsAllThatIsKeptForItsNewPath() {
		choose("b.frag", "time", 2);
		choose("a.frag", "DROPS", 0.85);
		// b.frag went without the app knowing.
		store.kept().follow(move("a.frag", "b.frag"));
		assertValue("b.frag", "DROPS", 0.85);
		assertEquals(1, mine("b.frag").size());
		// Followed once more, as after a process that died in it.
		new ChosenValues(store.folder()).follow(move("a.frag", "b.frag"));
		assertValue("b.frag", "DROPS", 0.85);
	}

	@Test
	public void aDeletionTakesThemAndItsUndoBringsThemBack() {
		choose("a.frag", "DROPS", 0.85);
		choose("b.frag", "DROPS", 0.25);
		FileTexts.Kept kept = store.kept();
		Journal.Move aside = Asides.of(path("a.frag"));
		kept.follow(aside);
		assertTrue(mine("a.frag").isEmpty());
		assertValue("b.frag", "DROPS", 0.25);
		kept.follow(new Journal.Move(aside.to(), aside.from()));
		assertValue("a.frag", "DROPS", 0.85);

		// The file that declares them, for every shader.
		aside = Asides.of(path(RAIN));
		kept.follow(aside);
		assertTrue(mine("a.frag").isEmpty());
		kept.follow(new Journal.Move(aside.to(), aside.from()));
		assertValue("a.frag", "DROPS", 0.85);
		assertValue("b.frag", "DROPS", 0.25);
	}

	@Test
	public void aFollowThatFailsIsAnsweredFromWhereTheyAre()
			throws IOException {
		choose("a.frag", "DROPS", 0.85);
		FileTexts.Kept kept = store.kept();
		// The note can be written, the file not replaced.
		File blocker = new File(store.folder(), "controls.tmp");
		File inside = new File(blocker, "x");
		assertTrue(inside.mkdirs());
		kept.follow(move("a.frag", "c.frag"));
		texts.put("c.frag", SHADER);
		assertValue("c.frag", "DROPS", 0.85);
		assertTrue(mine("a.frag").isEmpty());
		assertNotNull(keep("a.frag", Map.of()));
		assertTrue(inside.delete() && blocker.delete());
		assertValue("c.frag", "DROPS", 0.85);
		assertTrue(store.follow());
		assertTrue(mine("a.frag").isEmpty());
	}

	// "a constant renamed with Rename", and its Undo.
	@Test
	public void aConstantRenamedWithRenameKeepsThemInEveryShader() {
		choose("a.frag", "DROPS", 0.85);
		choose("b.frag", "DROPS", 0.25);
		texts.put(RAIN, CONTROLS.replace("DROPS", "WET"));
		assertTrue(ChosenValues.declares(texts.get(RAIN), "WET"));
		assertFalse(ChosenValues.declares(texts.get(RAIN), "DROPS"));
		assertNull(ChosenValues.renamed(store, List.of(path(RAIN)), "DROPS",
				"WET"));
		assertValue("a.frag", "WET", 0.85);
		assertValue("b.frag", "WET", 0.25);
		assertNull(ChosenValues.renamed(store, List.of(path(RAIN)), "WET",
				"DROPS"));
		texts.put(RAIN, CONTROLS);
		assertValue("a.frag", "DROPS", 0.85);
	}

	// Taken out of the shader into a file, and put back by Undo.
	@Test
	public void aConstantThatMovesToAnotherFileKeepsThemInEveryShader() {
		choose("a.frag", "DROPS", 0.85);
		choose("b.frag", "DROPS", 0.25);
		choose("a.frag", "LIGHTS", 1);
		ProjectPath wet = path("lib/wet.glsl");
		assertNull(ChosenValues.copied(store, path(RAIN), wet,
				List.of("DROPS", "glow()")));
		for (String shader : new String[]{"a.frag", "b.frag"}) {
			assertArrayEquals(new double[]{shader.startsWith("a") ? 0.85
					: 0.25}, at(shader, wet).get(new Control.Key(wet,
					"DROPS")), 0);
			assertEquals(1, at(shader, wet).size());
		}
		assertNull(ChosenValues.copied(store, wet, path(RAIN),
				List.of("DROPS")));
		assertValue("a.frag", "DROPS", 0.85);
		assertValue("a.frag", "LIGHTS", 1);
	}

	// What is chosen for the controls of RAIN, were they in file.
	private Map<Control.Key, double[]> at(String shader, ProjectPath file) {
		List<Control> moved = new ArrayList<>();
		for (Control c : controls(shader)) {
			moved.add(new Control(file, c.pragma(), c.line(), c.constant(),
					c.name(), c.kind(), c.min(), c.max(), c.choices(),
					c.author(), c.statement(), c.value()));
		}
		return ChosenValues.take(store, path(shader), moved, true, Set.of());
	}

	// A line left over, as of a constant deleted, is not the one's that
	// Rename gives its name, nor after the rename's Undo.
	@Test
	public void aConstantRenamedTakesNoLineLeftUnderItsNewName() {
		choose("a.frag", "DROPS", 0.85);
		assertNull(ChosenValues.renamed(store, List.of(path(RAIN)), "WET",
				"DROPS"));
		assertFalse(mine("a.frag").containsKey(key("DROPS")));
		assertNull(ChosenValues.renamed(store, List.of(path(RAIN)), "DROPS",
				"WET"));
		assertFalse(kept().exists());
	}

	@Test
	public void aCommentNeitherHidesADeclarationNorMakesOne() {
		assertTrue(ChosenValues.declares(
				"const float DROPS = 0.5; // rain", "DROPS"));
		assertTrue(ChosenValues.declares(
				"/* a */ const float DROPS = 0.5; /* b\nc */", "DROPS"));
		assertFalse(ChosenValues.declares(
				"/*\nconst float DROPS = 0.5;\n*/", "DROPS"));
	}

	// "I change the number in the code".
	@Test
	public void aNumberTypedWhereFilesCanBeChangedTakesMineAway() {
		choose("a.frag", "DROPS", 0.85);
		choose("a.frag", "LIGHTS", 2);
		// The same number in other words is no other number.
		declare("DROPS = 0.5;", "DROPS = .50;");
		assertValue("a.frag", "DROPS", 0.85);
		declare("DROPS = .50;", "DROPS = 0.7;");
		assertFalse(mine("a.frag").containsKey(key("DROPS")));
		assertValue("a.frag", "LIGHTS", 2);
		// Gone for good, also when the old number is typed again.
		declare("DROPS = 0.7;", "DROPS = 0.5;");
		assertFalse(mine("a.frag").containsKey(key("DROPS")));
		declare("LIGHTS = 0;", "LIGHTS = 1;");
		assertTrue(mine("a.frag").isEmpty());
		assertFalse(kept().exists());
	}

	// "The author updates it", where nothing can be changed.
	@Test
	public void anUpdateOfTheAuthorLeavesMineInTheNewRange() {
		choose("a.frag", "DROPS", 0.85);
		choose("a.frag", "LIGHTS", 2);
		choose("a.frag", "MIST", 1, 0, 0);
		choose("a.frag", "time", 2);
		texts.put(RAIN, """
				#pragma se control min=0 max=0.75
				const float DROPS = 0.25;
				#pragma se control choices="Harbour, Meadow, Neon"
				const int LIGHTS = 1;
				#pragma se control
				const vec3 FOG = vec3(0.5, 0.6, 0.8);
				""");
		Map<Control.Key, double[]> read = explored("a.frag", Set.of());
		// The nearest in the range, the word and not its number, and the
		// author's of a constant with another name.
		assertArrayEquals(new double[]{0.75}, read.get(key("DROPS")), 0);
		assertArrayEquals(new double[]{0}, read.get(key("LIGHTS")), 0);
		assertNull(read.get(key("FOG")));
		assertEquals(3, read.size());

		// A word that is gone, and another kind.
		texts.put(RAIN, """
				#pragma se control min=0 max=3
				const int DROPS = 1;
				#pragma se control choices="Street, Neon"
				const int LIGHTS = 0;
				""");
		assertEquals(1, explored("a.frag", Set.of()).size());
		// Not lost by that.
		texts.put(RAIN, CONTROLS);
		read = explored("a.frag", Set.of());
		assertArrayEquals(new double[]{0.85}, read.get(key("DROPS")), 0);
		assertArrayEquals(new double[]{2}, read.get(key("LIGHTS")), 0);
	}

	// What is typed into a shader of Explore is unsaved text: there a
	// number was typed by me, also after an update of the author.
	@Test
	public void aNumberTypedInExploreTakesMineAway() {
		choose("a.frag", "DROPS", 0.85);
		declare("DROPS = 0.5;", "DROPS = 0.6;");
		assertEquals(1, explored("a.frag", Set.of()).size());
		// Unsaved text with the author's number, or in another file.
		assertEquals(1, explored("a.frag", Set.of(path(RAIN))).size());
		assertEquals(1, explored("a.frag", Set.of(path("a.frag"))).size());
		declare("DROPS = 0.6;", "DROPS = 0.5;");
		assertTrue(explored("a.frag", Set.of(path(RAIN))).isEmpty());
		assertFalse(kept().exists());
	}

	// Through a project of Explore: typed, then adjusted, then the typed
	// text discarded.
	@Test
	public void whatIsChosenAfterTypingStaysWhenTheTextIsDiscarded()
			throws Exception {
		ZipProjectFiles files = ZipProjectFiles.of(new Zips()
				.add("a.frag", SHADER).add(RAIN, CONTROLS).end());
		AppOnDisk app = new AppOnDisk(temp.newFolder("explore"),
				locator -> new SafProjects.Opened(files, null, null));
		OpenProject project = app.open(app.sessions.open(new Locator(
				Kind.EXAMPLES, "examples")));
		assertEquals(OpenProject.Access.READ_ONLY,
				project.storage().access());
		project.runThisFile(path("a.frag"));
		app.settle();
		store = Previews.store(app.sessions.folder(project.id()));
		assertNull(ChosenValues.keep(store, path("a.frag"),
				app.build(project).plan().controls(),
				Map.of(key("DROPS"), new double[]{0.85})));
		assertEquals(0.85, drops(app, project), 0);

		app.type(project, RAIN, CONTROLS.replace("= 0.5;", "= 0.7;"));
		assertEquals(0.7, drops(app, project), 0);

		assertNull(ChosenValues.keep(store, path("a.frag"),
				app.build(project).plan().controls(),
				Map.of(key("DROPS"), new double[]{0.9})));
		assertEquals(0.9, drops(app, project), 0);

		project.reload(path(RAIN), problem -> assertNull(problem));
		app.settle();
		assertEquals(Set.of(), project.unsaved());
		assertEquals(0.5, app.build(project).plan().controls().get(0)
				.author().get(0), 0);
		assertEquals(0.9, drops(app, project), 0);
	}

	// As Projects.chosen asks.
	private double drops(AppOnDisk app, OpenProject project) {
		List<Control> controls = app.build(project).plan().controls();
		double[] value = ChosenValues.take(store, path("a.frag"), controls,
				project.storage().access() != OpenProject.Access.READ_ONLY,
				project.unsaved()).get(key("DROPS"));
		return value != null ? value[0] : controls.get(0).author().get(0);
	}

	// One more in front of it changes the number of both, not the word.
	@Test
	public void aChoiceIsKeptByItsWord() {
		choose("a.frag", "LIGHTS", 2);
		declare("\"Street, Neon, Harbour\"\nconst int LIGHTS = 0",
				"\"Dark, Street, Neon, Harbour\"\nconst int LIGHTS = 1");
		assertValue("a.frag", "LIGHTS", 3);
	}

	@Test
	public void whatCannotBeReadShowsTheAuthorsAndIsNotWrittenOver()
			throws IOException {
		File inside = new File(kept(), "x");
		assertTrue(inside.mkdirs());
		assertTrue(mine("a.frag").isEmpty());
		assertNotNull(keep("a.frag", Map.of(key("DROPS"),
				new double[]{0.85})));
		assertNotNull(keep("a.frag", Map.of()));
		assertNotNull(ChosenValues.renamed(store, List.of(path(RAIN)),
				"DROPS", "WET"));
		store.kept().follow(move("a.frag", "b.frag"));
		assertTrue(inside.isDirectory());
	}

	@Test
	public void whatSomebodyWroteIntoTheFileIsNotTrusted()
			throws IOException {
		String at = "a.frag\t" + RAIN + "\t";
		write("no line of ours\n" +
				"../a.frag\t" + RAIN + "\tDROPS\tFLOAT\t0.1\t0.5\n" +
				at + "DROPS\tFLOAT\t99\t0.5\n" +
				at + "LIGHTS\tCHOICE\tMoon\tStreet\n" +
				at + "MIST\tCOLOUR\t1.0 2.0\t0.5 0.6 0.8\n" +
				"a.frag\ta.frag\ttime\tSPEED\tfast\t1.0\n");
		Map<Control.Key, double[]> read = mine("a.frag");
		assertArrayEquals(new double[]{1}, read.get(key("DROPS")), 0);
		// Too few numbers are the author's.
		assertArrayEquals(new double[]{0.5, 0.6, 0.8}, read.get(key("MIST")),
				0);
		assertEquals(2, read.size());
		for (String bad : new String[]{"NaN", "", "0.1 ", "x", "\u0000"}) {
			write(at + "DROPS\tFLOAT\t" + bad + "\t0.5\n");
			double[] value = mine("a.frag").get(key("DROPS"));
			assertTrue(bad, value == null || value[0] == 0.5 ||
					value[0] == 0.1);
		}
		write(at + "LIGHTS\tINT\t1.0\tStreet\n");
		assertTrue(mine("a.frag").isEmpty());
	}

	@Test
	public void aLineHalfTypedLosesNothingWhateverElseIsChosen() {
		choose("a.frag", "DROPS", 0.85);
		choose("a.frag", "LIGHTS", 1);
		declare("#pragma se control min", "// #pragma se control min");
		declare("Neon", "Neo");
		choose("a.frag", "MIST", 1, 0, 0.125);
		assertEquals(1, mine("a.frag").size());
		declare("// #pragma", "#pragma");
		declare("Neo,", "Neon,");
		assertValue("a.frag", "DROPS", 0.85);
		assertValue("a.frag", "LIGHTS", 1);
		assertValue("a.frag", "MIST", 1, 0, 0.125);
	}

	@Test
	public void nothingChosenLeavesNothing() {
		assertTrue(mine("a.frag").isEmpty());
		assertNull(keep("a.frag", Map.of()));
		assertNull(keep("a.frag", Map.of(key("DROPS"), new double[]{0.5})));
		assertEquals(0, store.folder().list().length);

		choose("a.frag", "DROPS", 0.85);
		choose("b.frag", "time", 0);
		assertNull(keep("a.frag", Map.of()));
		assertTrue(mine("a.frag").isEmpty());
		assertValue("b.frag", "time", 0);
		assertNull(keep("b.frag", Map.of()));
		assertEquals(0, store.folder().list().length);
	}

	private File kept() {
		return new File(store.folder(), "controls");
	}

	private void write(String text) throws IOException {
		Files.write(kept().toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private void declare(String was, String now) {
		assertTrue(was, texts.get(RAIN).contains(was));
		texts.put(RAIN, texts.get(RAIN).replace(was, now));
	}

	// One more of them, as a finger that lifts.
	private void choose(String shader, String constant, double... value) {
		for (Control control : controls(shader)) {
			if (control.constant().equals(constant)) {
				assertNull(ChosenValues.keep(store, path(shader),
						List.of(control), Map.of(control.key(), value)));
			}
		}
	}

	private Said keep(String shader, Map<Control.Key, double[]> values) {
		return ChosenValues.keep(store, path(shader), controls(shader),
				values);
	}

	private void assertValue(String shader, String constant,
			double... value) {
		for (Map.Entry<Control.Key, double[]> read : mine(shader)
				.entrySet()) {
			if (read.getKey().constant().equals(constant)) {
				assertArrayEquals(value, read.getValue(), 0);
				return;
			}
		}
		throw new AssertionError(shader + " has no " + constant);
	}

	private Map<Control.Key, double[]> mine(String shader) {
		return ChosenValues.take(store, path(shader), controls(shader), true,
				Set.of());
	}

	private Map<Control.Key, double[]> explored(String shader,
			Set<ProjectPath> unsaved) {
		return ChosenValues.take(store, path(shader), controls(shader),
				false, unsaved);
	}

	private List<Control> controls(String shader) {
		Preparation prepared = Preparation.prepare(path -> {
			String text = texts.get(path.toString());
			return text != null ? new ProjectFiles.Content(text.getBytes(
					StandardCharsets.UTF_8), "r") : null;
		}, path(shader), ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNotNull(prepared.diagnostics().toString(), prepared.plan());
		return prepared.plan().controls();
	}

	private static Control.Key key(String constant) {
		return new Control.Key(path(RAIN), constant);
	}

	private static Journal.Move move(String from, String to) {
		return new Journal.Move(path(from), path(to));
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
