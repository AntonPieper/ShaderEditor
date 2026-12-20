package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.After;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.tuning.ControlValues;
import de.markusfisch.android.shadereditor.tuning.TunedPreparation;

// What somebody chose for the controls of a shader, as a build takes it
// (ENGINE 2.6): in the text, on the author's line, or as uniforms.
public class ControlValuesTest {
	private static final String SHADER = lines(
			"precision mediump float;",
			"#pragma se control min=0 max=1",
			"const float DROPS = 0.5; // how much rain",
			"#pragma se control choices=\"Street, Neon, Harbour\"",
			"const int LIGHTS = 0;",
			"#pragma se control",
			"const vec3 MIST = vec3(0.48, 0.60, 0.80);",
			"#pragma se control min=0 max=2",
			"uniform float time;",
			"void main() {",
			"	gl_FragColor = vec4(MIST * DROPS * float(LIGHTS), 1.0);",
			"}");
	private final Map<String, String> texts = new LinkedHashMap<>();
	private final Locale locale = Locale.getDefault();

	@After
	public void restoreTheLocale() {
		Locale.setDefault(locale);
	}

	@Test
	public void aValueStandsWhereTheAuthorsWasOnTheSameLine() {
		texts.put("main.frag", SHADER);
		var controls = controls();
		var build = ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), new double[]{0.85},
				key(controls, "LIGHTS"), new double[]{2},
				key(controls, "MIST"), new double[]{1, 0, 0.25}), Set.of(),
				List.of());
		assertTrue(build.tunings().isEmpty());
		var lines = program(prepare(build), "main.frag");
		var author = program(prepare(ControlValues.build(new Project(),
				controls, Map.of(), Set.of(), List.of())), "main.frag");
		assertEquals(author.size(), lines.size());
		for (int i = 0; i < lines.size(); ++i) {
			if (!author.get(i).equals(lines.get(i))) {
				assertTrue(lines.get(i), List.of(
						"const float DROPS = 0.85; // how much rain",
						"const int LIGHTS = 2;",
						"const vec3 MIST = vec3(1.0, 0.0, 0.25);")
						.contains(lines.get(i)));
			}
		}
		assertTrue(lines.contains("const float DROPS = 0.85; // how much rain"));
		assertTrue(lines.contains("const int LIGHTS = 2;"));
		assertTrue(lines.contains("const vec3 MIST = vec3(1.0, 0.0, 0.25);"));
	}

	@Test
	public void theAuthorsValuesAndTheSpeedChangeNothing() {
		texts.put("main.frag", SHADER);
		var controls = controls();
		var build = ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), new double[]{0.5},
				key(controls, "time"), new double[]{2}), Set.of(), List.of());
		assertTrue(build.replacements().isEmpty());
		assertTrue(build.tunings().isEmpty());
	}

	@Test
	public void writesNumbersAsBothVersionsOfGlslTakeThem() {
		var drops = new Control(path("main.frag"), 1, 2, "X", "X",
				Control.Kind.FLOAT, -1e30, 1e30, List.of(), List.of(0.0),
				null, null);
		Locale.setDefault(Locale.GERMANY);
		String[][] cases = {{"1", "1.0"}, {"0.85", "0.85"}, {"-2", "-2.0"},
				{"1e-7", "0.00000010"}, {"0.3", "0.3"}, {"1e30",
				"1000000000000000000000000000000.0"}, {"0.1", "0.1"},
				{"123456.789", "123456.79"}};
		for (String[] c : cases) {
			String text = ControlValues.literal(drops, new double[]{
					Double.parseDouble(c[0])});
			assertEquals(c[0], c[1], text);
			assertTrue(text, text.matches("-?[0-9]+\\.[0-9]*"));
			assertEquals((float) Double.parseDouble(c[0]),
					Float.parseFloat(text), 0);
		}
		var colour = new Control(path("main.frag"), 1, 2, "C", "C",
				Control.Kind.COLOUR, 0, 1, List.of(), List.of(0.0, 0.0, 0.0),
				null, null);
		assertEquals("vec3(0.5, 1.0, 0.00000010)", ControlValues.literal(
				colour, new double[]{0.5, 1, 1e-7}));
		var whole = new Control(path("main.frag"), 1, 2, "N", "N",
				Control.Kind.INT, -5, 1e6, List.of(), List.of(0.0), null,
				null);
		assertEquals("-3", ControlValues.literal(whole, new double[]{-3}));
		assertEquals("1000000", ControlValues.literal(whole,
				new double[]{1e6}));
	}

	@Test
	public void whatIsHandedInIsNeverTrusted() {
		texts.put("main.frag", SHADER);
		var controls = controls();
		var drops = control(controls, "DROPS");
		var lights = control(controls, "LIGHTS");
		var mist = control(controls, "MIST");
		assertArrayEquals(new double[]{0.5}, ControlValues.safe(drops, null),
				0);
		assertArrayEquals(new double[]{0.5}, ControlValues.safe(drops,
				new double[]{Double.NaN}), 0);
		assertArrayEquals(new double[]{0.5}, ControlValues.safe(drops,
				new double[]{1, 2}), 0);
		assertArrayEquals(new double[]{1}, ControlValues.safe(drops,
				new double[]{7}), 0);
		assertArrayEquals(new double[]{0}, ControlValues.safe(drops,
				new double[]{Double.NEGATIVE_INFINITY}), 0);
		assertArrayEquals(new double[]{1}, ControlValues.safe(drops,
				new double[]{Double.POSITIVE_INFINITY}), 0);
		assertArrayEquals(new double[]{2}, ControlValues.safe(lights,
				new double[]{1.6}), 0);
		assertArrayEquals(new double[]{2}, ControlValues.safe(lights,
				new double[]{99}), 0);
		assertArrayEquals(new double[]{0}, ControlValues.safe(lights,
				new double[]{-3}), 0);
		assertArrayEquals(new double[]{0.48, 0.6, 0.8}, ControlValues.safe(
				mist, new double[]{0.1, 0.2}), 0);
		assertArrayEquals(new double[]{0.48, 0.6, 0.8}, ControlValues.safe(
				mist, new double[]{0.1, Double.NaN, 0.2}), 0);
		assertArrayEquals(new double[]{0, 1, 0.5}, ControlValues.safe(mist,
				new double[]{-1, 4, 0.5}), 0);
		// A build with such values is a build of the shader.
		var build = ControlValues.build(new Project(), controls, Map.of(
				drops.key(), new double[]{Double.NaN},
				lights.key(), new double[]{99},
				new Control.Key(path("gone.glsl"), "X"), new double[]{1}),
				Set.of(), List.of());
		assertEquals(1, build.replacements().size());
		assertEquals("2", build.replacements().get(0).text());
	}

	@Test
	public void aValueForATextThatChangedIsNotWritten() {
		texts.put("main.frag", SHADER);
		var controls = controls();
		// The plan is of the text before the edit.
		texts.put("main.frag", SHADER.replace("const float DROPS = 0.5;",
				"float x = 0.5;"));
		var build = ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), new double[]{0.9}), Set.of(),
				List.of());
		assertTrue(build.replacements().isEmpty());
		texts.clear();
		assertTrue(ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), new double[]{0.9}), Set.of(),
				List.of()).replacements().isEmpty());
		texts.put("main.frag", "x");
		assertTrue(ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), new double[]{0.9}), Set.of(),
				List.of()).replacements().isEmpty());
	}

	@Test
	public void anAdjustedControlIsAUniformOfTheConstantsName() {
		texts.put("main.frag", SHADER);
		var controls = controls();
		var keys = Set.of(key(controls, "DROPS"), key(controls, "MIST"),
				key(controls, "LIGHTS"));
		var build = ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), new double[]{0.85},
				key(controls, "MIST"), new double[]{1, 0, 0}), keys,
				List.of());
		assertEquals(2, build.tunings().size());
		var prepared = prepare(build);
		assertNotNull(prepared.diagnostics().toString(), prepared.plan());
		RenderPlan plan = prepared.plan();
		var errors = new ArrayList<ProjectDiagnostic>();
		var source = PlanSource.of(plan.programs().get(0), 2,
				build.tunings(), errors);
		assertEquals(List.of(), errors);
		var code = List.of(source.fragment().split("\n"));
		assertTrue(code.contains("uniform highp float DROPS;"));
		assertTrue(code.contains("uniform highp vec3 MIST;"));
		assertFalse(source.fragment().contains("const float DROPS"));
		assertFalse(source.fragment().contains("const vec3 MIST"));
		assertEquals(program(prepare(ControlValues.build(new Project(),
				controls, Map.of(), Set.of(), List.of())), "main.frag")
				.size(), program(prepared, "main.frag").size());
		// Written without a build: a value is made safe.
		assertTrue(build.set(key(controls, "DROPS"), new double[]{7}));
		assertFalse(build.set(key(controls, "LIGHTS"), new double[]{1}));
	}

	@Test
	public void whereGlslNeedsAConstantTheValueStaysInTheText() {
		texts.put("main.frag", lines(
				"#pragma se control min=1 max=8",
				"const int N = 4;",
				"#pragma se control min=0 max=1",
				"const float K = 0.5;",
				"float a[N];",
				"void main() { gl_FragColor = vec4(K + a[0]); }"));
		var controls = controls();
		var all = Set.of(key(controls, "N"), key(controls, "K"));
		var build = ControlValues.build(new Project(), controls, Map.of(
				key(controls, "N"), new double[]{6},
				key(controls, "K"), new double[]{0.25}), all, List.of());
		assertEquals(List.of(key(controls, "N")),
				ControlValues.constants(prepare(build), build));
		var again = ControlValues.build(new Project(), controls, Map.of(
				key(controls, "N"), new double[]{6},
				key(controls, "K"), new double[]{0.25}),
				Set.of(key(controls, "K")), List.of());
		var lines = program(prepare(again), "main.frag");
		assertTrue(lines.contains("const int N = 6;"));
		assertTrue(ControlValues.constants(prepare(again), again).isEmpty());
	}

	@Test
	public void aTunedNumberAtTheSamePlaceKeepsItAndTheValueIsDropped() {
		texts.put("main.frag", SHADER);
		var controls = controls();
		int at = SHADER.indexOf("0.5; // how");
		var tuned = new TunedPreparation.Replacement(path("main.frag"), at,
				at + 3, "(se_tune0)");
		var build = ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), new double[]{0.85},
				key(controls, "LIGHTS"), new double[]{1}),
				Set.of(key(controls, "DROPS")), List.of(tuned));
		assertEquals(List.of(key(controls, "DROPS")), build.dropped());
		assertEquals(List.of("(se_tune0)", "1"), build.replacements().stream()
				.map(TunedPreparation.Replacement::text)
				.collect(java.util.stream.Collectors.toList()));
		assertTrue(build.tunings().isEmpty());
		// Tuned beside it, nothing is dropped.
		int other = SHADER.indexOf("1.0);");
		var beside = ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), new double[]{0.85}), Set.of(),
				List.of(new TunedPreparation.Replacement(path("main.frag"),
						other, other + 3, "(se_tune0)")));
		assertTrue(beside.dropped().isEmpty());
		assertEquals(2, beside.replacements().size());
	}

	@Test
	public void theSameConstantOfTwoFilesIsOneUniformAndOneText() {
		texts.put("main.frag", lines("#include \"a.glsl\"",
				"#include \"b.glsl\"", "void main() {}"));
		texts.put("a.glsl", lines("#pragma se control min=0 max=1",
				"const float K = 0.5;"));
		texts.put("b.glsl", lines("#pragma se control min=0 max=1",
				"const float K = 0.25;"));
		var controls = controls();
		var both = Set.of(controls.get(0).key(), controls.get(1).key());
		var build = ControlValues.build(new Project(), controls, Map.of(
				controls.get(0).key(), new double[]{0.75},
				controls.get(1).key(), new double[]{0.125}), both,
				List.of());
		assertEquals(1, build.tunings().size());
		assertEquals(List.of(controls.get(0).key()),
				List.copyOf(build.uniforms().keySet()));
		assertEquals(List.of("\n", "0.125"), build.replacements().stream()
				.map(TunedPreparation.Replacement::text)
				.collect(java.util.stream.Collectors.toList()));
	}

	// The build that starts, of files no editor has open: the include that
	// declares the control too.
	@Test
	public void aBuildTakesWhatIsKeptFromTheBytesItRead() {
		texts.put("main.frag", lines("#include \"lib/rain.glsl\"",
				"#pragma se control min=0 max=2", "uniform float time;",
				"void main() { gl_FragColor = vec4(DROPS); }"));
		texts.put("lib/rain.glsl", lines("#pragma se control min=0 max=1",
				"const float DROPS = 0.5; // a"));
		var author = prepare(null);
		var drops = key(author.plan().controls(), "DROPS");
		var chosen = ControlValues.prepare(author, path("main.frag"),
				Map.of(drops, new double[]{0.85}), BuiltinNames.ALL);
		var lines = program(chosen, "main.frag");
		assertTrue(lines.contains("const float DROPS = 0.85; // a"));
		assertEquals(program(author, "main.frag").size(), lines.size());
		assertEquals(author.uses(), chosen.uses());
		assertEquals(author.diagnostics(), chosen.diagnostics());
		assertTrue(chosen.temporary());
		// The author's build itself where nothing differs, and for the speed.
		var same = Map.of(drops, new double[]{0.5},
				key(author.plan().controls(), "time"), new double[]{2});
		assertTrue(author == ControlValues.prepare(author, path("main.frag"),
				same, BuiltinNames.ALL));
		assertTrue(author == ControlValues.prepare(author, path("main.frag"),
				Map.of(), BuiltinNames.ALL));
	}

	private List<Control> controls() {
		var prepared = prepare(null);
		assertNotNull(prepared.diagnostics().toString(), prepared.plan());
		return prepared.plan().controls();
	}

	private static Control.Key key(List<Control> controls, String constant) {
		return control(controls, constant).key();
	}

	private static Control control(List<Control> controls, String constant) {
		for (Control control : controls) {
			if (control.constant().equals(constant)) {
				return control;
			}
		}
		throw new AssertionError(constant);
	}

	private Preparation prepare(ControlValues.Build build) {
		var done = new Preparation[1];
		new Project().prepare(build != null ? build.replacements()
				: List.of(), prepared -> done[0] = prepared);
		return done[0];
	}

	private static List<String> program(Preparation prepared, String file) {
		assertNotNull(prepared.diagnostics().toString(), prepared.plan());
		for (RenderPlan.Program program : prepared.plan().programs()) {
			if (program.file().equals(path(file))) {
				return program.lines();
			}
		}
		throw new AssertionError(file);
	}

	private final class Project implements TunedPreparation.Project {
		@Override
		public Text text(@NonNull ProjectPath path) {
			String text = texts.get(path.toString());
			return text != null ? Text.of(text) : null;
		}

		@Override
		public void prepare(
				@NonNull List<TunedPreparation.Replacement> replacements,
				@NonNull FileTexts.Callback<Preparation> done) {
			var backwards = new ArrayList<>(replacements);
			backwards.sort((a, b) -> b.start() - a.start());
			var files = new HashMap<ProjectPath, ProjectFiles.Content>();
			for (var entry : texts.entrySet()) {
				String text = entry.getValue();
				for (var replacement : backwards) {
					if (replacement.path().toString().equals(entry.getKey())) {
						text = text.substring(0, replacement.start()) +
								replacement.text() +
								text.substring(replacement.end());
					}
				}
				files.put(path(entry.getKey()), new ProjectFiles.Content(
						text.getBytes(StandardCharsets.UTF_8), "r"));
			}
			done.done(Preparation.prepare(files::get, path("main.frag"),
					ProjectLimits.DEFAULT, BuiltinNames.ALL).asTemporary());
		}
	}
}
