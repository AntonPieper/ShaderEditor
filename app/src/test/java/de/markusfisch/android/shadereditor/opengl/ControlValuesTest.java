package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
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

import de.markusfisch.android.shadereditor.editor.RoomKept;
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
				key(controls, "DROPS"), Control.Value.of(0.85),
				key(controls, "LIGHTS"), Control.Value.of(2),
				key(controls, "MIST"), Control.Value.of(1, 0, 0.25)), Map.of());
		assertTrue(build.tunings().isEmpty());
		var lines = program(prepare(build), "main.frag");
		var author = program(prepare(ControlValues.build(new Project(),
				controls, Map.of(), Map.of())), "main.frag");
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
				key(controls, "DROPS"), Control.Value.of(0.5),
				key(controls, "time"), Control.Value.of(2)), Map.of());
		assertTrue(build.replacements().isEmpty());
		assertTrue(build.tunings().isEmpty());
	}

	@Test
	public void writesNumbersAsBothVersionsOfGlslTakeThem() {
		var drops = new Control(path("main.frag"), 1, 2, "X", "X",
				Control.Kind.FLOAT, -1e30, 1e30, List.of(), Control.Value.of(0.0),
				null, null);
		Locale.setDefault(Locale.GERMANY);
		String[][] cases = {{"1", "1.0"}, {"0.85", "0.85"}, {"-2", "-2.0"},
				{"1e-7", "0.00000010"}, {"0.3", "0.3"}, {"1e30",
				"1000000000000000000000000000000.0"}, {"0.1", "0.1"},
				{"123456.789", "123456.789"}};
		for (String[] c : cases) {
			String text = drops.literal(Control.Value.of(
					Double.parseDouble(c[0])));
			assertEquals(c[0], c[1], text);
			assertTrue(text, text.matches("-?[0-9]+\\.[0-9]*"));
			assertEquals((float) Double.parseDouble(c[0]),
					Float.parseFloat(text), 0);
		}
		var colour = new Control(path("main.frag"), 1, 2, "C", "C",
				Control.Kind.COLOUR, 0, 1, List.of(), Control.Value.of(0.0, 0.0, 0.0),
				null, null);
		assertEquals("vec3(0.5, 1.0, 0.00000010)", colour.literal(Control.Value.of(0.5, 1, 1e-7)));
		var whole = new Control(path("main.frag"), 1, 2, "N", "N",
				Control.Kind.INT, -5, 1e6, List.of(), Control.Value.of(0.0), null,
				null);
		assertEquals("-3", whole.literal(Control.Value.of(-3)));
		assertEquals("1000000", whole.literal(Control.Value.of(1e6)));
	}

	@Test
	public void whatIsHandedInIsNeverTrusted() {
		texts.put("main.frag", SHADER);
		var controls = controls();
		var drops = control(controls, "DROPS");
		var lights = control(controls, "LIGHTS");
		var mist = control(controls, "MIST");
		assertEquals(Control.Value.of(0.5), drops.safe(null));
		assertEquals(Control.Value.of(0.5), drops.safe(Control.Value.of(Double.NaN)));
		assertEquals(Control.Value.of(0.5), drops.safe(Control.Value.of(1, 2)));
		assertEquals(Control.Value.of(1), drops.safe(Control.Value.of(7)));
		assertEquals(Control.Value.of(0), drops.safe(Control.Value.of(Double.NEGATIVE_INFINITY)));
		assertEquals(Control.Value.of(1), drops.safe(Control.Value.of(Double.POSITIVE_INFINITY)));
		assertEquals(Control.Value.of(2), lights.safe(Control.Value.of(1.6)));
		assertEquals(Control.Value.of(2), lights.safe(Control.Value.of(99)));
		assertEquals(Control.Value.of(0), lights.safe(Control.Value.of(-3)));
		assertEquals(Control.Value.of(0.48, 0.6, 0.8), mist.safe(Control.Value.of(0.1, 0.2)));
		assertEquals(Control.Value.of(0.48, 0.6, 0.8), mist.safe(Control.Value.of(0.1, Double.NaN, 0.2)));
		assertEquals(Control.Value.of(0, 1, 0.5), mist.safe(Control.Value.of(-1, 4, 0.5)));
		// A build with such values is a build of the shader.
		var build = ControlValues.build(new Project(), controls, Map.of(
				drops.key(), Control.Value.of(Double.NaN),
				lights.key(), Control.Value.of(99),
				new Control.Key(path("gone.glsl"), "X"), Control.Value.of(1)),
				Map.of());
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
				key(controls, "DROPS"), Control.Value.of(0.9)), Map.of());
		assertTrue(build.replacements().isEmpty());
		texts.clear();
		assertTrue(ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), Control.Value.of(0.9)), Map.of()).replacements().isEmpty());
		texts.put("main.frag", "x");
		assertTrue(ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), Control.Value.of(0.9)), Map.of()).replacements().isEmpty());
	}

	@Test
	public void theNameOfAnAdjustedControlStandsForItsUniform() {
		texts.put("main.frag", SHADER);
		var controls = controls();
		var keys = ControlValues.uniforms(prepare(null).plan());
		var build = ControlValues.build(new Project(), controls, Map.of(
				key(controls, "DROPS"), Control.Value.of(0.85),
				key(controls, "MIST"), Control.Value.of(1, 0, 0)), keys);
		assertEquals(3, build.tunings().size());
		var prepared = prepare(build);
		assertNotNull(prepared.diagnostics().toString(), prepared.plan());
		RenderPlan plan = prepared.plan();
		var errors = new ArrayList<ProjectDiagnostic>();
		var source = PlanSource.of(plan.programs().get(0), 100,
				build.tunings(), errors);
		assertEquals(List.of(), errors);
		var code = List.of(source.fragment().split("\n"));
		assertTrue(code.contains("uniform highp float se_control0;"));
		assertTrue(code.contains("#define DROPS se_control0 // how much rain"));
		assertTrue(code.contains("uniform highp vec3 se_control2;"));
		assertFalse(source.fragment().contains("const float DROPS"));
		assertFalse(source.fragment().contains("const vec3 MIST"));
		assertEquals(program(prepare(ControlValues.build(new Project(),
				controls, Map.of(), Map.of())), "main.frag")
				.size(), program(prepared, "main.frag").size());
		// Written without a build: a value is made safe.
		assertTrue(build.set(key(controls, "DROPS"), Control.Value.of(7)));
		assertFalse(build.set(key(controls, "time"), Control.Value.of(1)));
	}

	// A number tuned at a control's place wins, any other tuned number
	// goes with what is chosen; no file of the values has to be open.
	@Test
	public void aTuningBuildTakesWhatIsChosen() {
		texts.put("main.frag", lines("#include \"lib/rain.glsl\"",
				"#pragma se control min=0 max=1",
				"const float WIND = 0.5;",
				"void main() { gl_FragColor = vec4(DROPS * WIND * 2.0); }"));
		texts.put("lib/rain.glsl", lines("#pragma se control min=0 max=1",
				"const float DROPS = 0.5;"));
		var author = controls();
		var values = Map.of(key(author, "DROPS"), Control.Value.of(0.85),
				key(author, "WIND"), Control.Value.of(0.125));
		var beside = program(ControlValues.prepareTuned(tuned("2.0", "3.0"),
				path("main.frag"), author, values, BuiltinNames.ALL),
				"main.frag");
		assertTrue(beside.contains("const float DROPS = 0.85;"));
		assertTrue(beside.contains("const float WIND = 0.125;"));
		assertTrue(beside.contains(
				"void main() { gl_FragColor = vec4(DROPS * WIND * 3.0); }"));
		var at = program(ControlValues.prepareTuned(tuned("0.5", "0.75"),
				path("main.frag"), author, values, BuiltinNames.ALL),
				"main.frag");
		assertTrue(at.contains("const float DROPS = 0.85;"));
		assertTrue(at.contains("const float WIND = 0.75;"));
	}

	// main.frag with the first from tuned to be to.
	private Preparation tuned(String from, String to) {
		int at = texts.get("main.frag").indexOf(from);
		var done = new Preparation[1];
		new Project().prepare(List.of(new TunedPreparation.Replacement(
				path("main.frag"), at, at + from.length(), to)),
				prepared -> done[0] = prepared);
		return done[0];
	}

	@Test
	public void twoPassesMayControlConstantsOfOneName() {
		texts.put("main.frag", lines("#pragma se input \"sim.frag\"",
				"uniform sampler2D sim;",
				"#pragma se control min=0 max=1",
				"const float K = 0.5;",
				"void main() { gl_FragColor = texture2D(sim, vec2(K)); }"));
		texts.put("sim.frag", lines("#pragma se control min=0 max=1",
				"const float K = 0.25;",
				"void main() { gl_FragColor = vec4(K); }"));
		var made = adjusted(Map.of());
		assertEquals(2, made.preparation().plan().programs().size());
		for (RenderPlan.Program program :
				made.preparation().plan().programs()) {
			String code = source(program, made.build());
			assertFalse(code, code.contains("const float K"));
			assertEquals(code, 1, code.split("uniform highp float ", -1)
					.length - 1);
		}
		assertEquals(2, made.build().tunings().size());
	}

	@Test
	public void aControlNamedAsAValueOfTheEngineIsNotThatValue() {
		texts.put("main.frag", lines("#pragma se control min=0 max=1",
				"const float micAmplitude = 0.5;",
				"#pragma se control min=0 max=1",
				"const float light = 0.5;",
				"void main() { gl_FragColor = vec4(micAmplitude * light); }"));
		var made = adjusted(Map.of());
		assertEquals(2, made.build().tunings().size());
		String code = source(made.preparation().plan().programs().get(0),
				made.build());
		assertFalse(code, code.matches(
				"(?s).*uniform[^;]*\\b(micAmplitude|light)\\b.*"));
	}

	// The name that stands for the uniform knows no scope, no field and no
	// directive: where a K is another one the value stays in the text.
	@Test
	public void aConstantWhoseNameMeansMoreStaysInTheText() {
		String control = "#pragma se control min=0 max=1\n" +
				"const float K = 0.5;\n";
		for (String text : List.of(
				control + "#ifdef K\nfloat a = 1.0;\n#else\nfloat a = K;\n" +
						"#endif\nvoid main() { gl_FragColor = vec4(a); }",
				control + "#undef K\n" +
						"void main() { gl_FragColor = vec4(K); }",
				control + "#define K 2.0\n" +
						"void main() { gl_FragColor = vec4(K); }",
				control + "float f(float K) { return K; }\n" +
						"void main() { gl_FragColor = vec4(f(K)); }",
				control + "struct S { float K; };\n" +
						"void main() { gl_FragColor = vec4(S(K).K); }",
				"const float J = 1.0;\n" + control +
						"#define LOCAL float K = J;\n" +
						"void main() { float a = K; LOCAL " +
						"gl_FragColor = vec4(K * a); }",
				"const float K = 1.0;\nvoid main() {\n{\n" + control +
						"gl_FragColor = vec4(K);\n}\n" +
						"gl_FragColor *= K;\n}")) {
			texts.put("main.frag", text);
			var made = adjusted(Map.of(new Control.Key(path("main.frag"),
					"K"), Control.Value.of(0.25)));
			assertTrue(text, made.build().tunings().isEmpty());
			assertTrue(text, program(made.preparation(), "main.frag")
					.contains("const float K = 0.25;"));
		}
		texts.put("main.frag", control.replace("K", "r") +
				"void main() { gl_FragColor = vec4(vec4(r).r); }");
		assertTrue(adjusted(Map.of()).build().tunings().isEmpty());
	}

	@Test
	public void aNameThatIsNotCompiledOrOfAnotherPassIsInNoWay() {
		texts.put("main.frag", lines("#pragma se input \"sim.frag\"",
				"uniform sampler2D sim;",
				"#pragma se control \"K\" min=0 max=1",
				"const float K = 0.5; // K",
				"#define TWICE (K * 2.0)",
				"#if 0", "float K;", "#endif",
				"void main() {",
				"gl_FragColor = texture2D(sim, vec2(TWICE + K)); }"));
		texts.put("sim.frag", lines("float f(float K) { return K; }",
				"void main() { float K = 1.0; gl_FragColor = vec4(f(K)); }"));
		assertEquals(1, adjusted(Map.of()).build().tunings().size());
	}

	@Test
	public void aUniformHasANameNoProgramHas() {
		texts.put("main.frag", lines("#pragma se input \"sim.frag\"",
				"uniform sampler2D sim;",
				"#pragma se control min=0 max=1",
				"const float K = 0.5;",
				"float se_control0 = 2.0;",
				"void main() {",
				"gl_FragColor = texture2D(sim, vec2(K * se_control0)); }"));
		texts.put("sim.frag", lines("float se_con\\\ntrol1 = 2.0;",
				"void main() { gl_FragColor = vec4(se_control1); }"));
		var names = adjusted(Map.of()).build().tunings();
		assertEquals(1, names.size());
		assertFalse(names.get(0).name(), Set.of("se_control0", "se_control1")
				.contains(names.get(0).name()));
	}

	// Kept values are doubles: one at the end of its range stays in it.
	@Test
	public void aValueAtTheEndOfItsRangeIsInIt() {
		texts.put("main.frag", lines(
				"#pragma se control min=1 max=1.00000008",
				"const float K = 1.0;",
				"void main() { gl_FragColor = vec4(K); }"));
		var prepared = ControlValues.prepare(prepare(null), path("main.frag"),
				Map.of(new Control.Key(path("main.frag"), "K"),
						Control.Value.of(1.00000008)), BuiltinNames.ALL);
		assertTrue(program(prepared, "main.frag").contains(
				"const float K = 1.00000008;"));
	}

	// The text may have changed since it ran: a choice is its word.
	@Test
	public void aTuningBuildTakesAChoiceByItsWord() {
		texts.put("main.frag", SHADER);
		var author = controls();
		var values = Map.of(key(author, "LIGHTS"), Control.Value.of(1));
		texts.put("main.frag", SHADER.replace("Neon, Harbour",
				"Harbour, Neon"));
		assertTrue(program(ControlValues.prepareTuned(tuned("1.0);", "0.5);"),
				path("main.frag"), author, values, BuiltinNames.ALL),
				"main.frag").contains("const int LIGHTS = 2;"));
		texts.put("main.frag", SHADER.replace("Neon", "Moon"));
		assertTrue(program(ControlValues.prepareTuned(tuned("1.0);", "0.5);"),
				path("main.frag"), author, values, BuiltinNames.ALL),
				"main.frag").contains("const int LIGHTS = 0;"));
	}

	// A control of a vertex shader, or of a file both shaders of a pass
	// include, is in the panel once and reaches what reads it; a constant
	// a stage needs for itself concerns only the file it is in.
	@Test
	public void theControlsOfAPassWithAVertexShader() {
		texts.put("main.frag", lines("#version 300 es",
				"precision highp float;",
				"#include \"both.glsl\"",
				"#pragma se control min=1 max=8",
				"const int N = 4;",
				"out vec4 color;",
				"void main() { color = vec4(BOTH, float(N), 0.0, 1.0); }"));
		texts.put("main.vert", lines("#version 300 es",
				"#pragma se draw points vertices=10 blend=add",
				"#include \"both.glsl\"",
				"#pragma se control min=1 max=9",
				"const float SIZE = 4.0;",
				"const int N = 2;",
				"void main() {",
				"	float a[N];",
				"	a[0] = SIZE * BOTH;",
				"	gl_PointSize = a[0];",
				"	gl_Position = vec4(0.0);",
				"}"));
		texts.put("both.glsl", lines("#pragma se control min=0 max=1",
				"const float BOTH = 0.5;"));
		var made = adjusted(Map.of());
		assertEquals(3, controls().size());
		assertEquals(3, made.build().tunings().size());
		var engine = new FakeEngine(new FakeGlDevice(), made.preparation(),
				TargetFormats.of(3, ""), made.build().tunings());
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(4, 4);
		var both = new Control.Key(path("both.glsl"), "BOTH");
		var size = new Control.Key(path("main.vert"), "SIZE");
		assertTrue(made.build().set(both, Control.Value.of(0.75)));
		assertTrue(made.build().set(size, Control.Value.of(6)));
		engine.runtime.applyTuning();
		engine.draw(0);
		var draw = engine.draws("main.frag").get(0);
		var names = made.build().uniforms();
		assertEquals(0.75f, draw.uniforms().get(
				names.get(both).tuning().name())[0], 0f);
		assertEquals(6f, draw.uniforms().get(
				names.get(size).tuning().name())[0], 0f);
		// Both stages of the include declare the one name.
		var program = made.preparation().plan().programs().get(0);
		var source = PlanSource.of(program, 300, made.build().tunings(),
				new ArrayList<>());
		String declared = "uniform highp float " +
				names.get(both).tuning().name() + ";";
		assertTrue(source.fragment().contains(declared));
		assertTrue(source.vertex().contains(declared));
		// Chosen values are in the text of both files of a built shader.
		var built = ControlValues.prepare(prepare(null), path("main.frag"),
				Map.of(both, Control.Value.of(0.25), size, Control.Value.of(2)),
				BuiltinNames.ALL);
		assertTrue(new String(built.files().get(path("main.vert")).bytes(),
				StandardCharsets.UTF_8).contains("const float SIZE = 2.0;"));
		assertTrue(built.plan().programs().get(0).vertex().lines()
				.contains("const float BOTH = 0.25;"));
	}

	// Asked for off the main thread, where an error would end the app.
	@Test
	public void theAuthorsBuildStandsAndSaysSoWhereThereIsNoRoomForAnother() {
		texts.put("main.frag", lines(
				"#pragma se control min=0 max=1",
				"const float K = 1.0;",
				"void main() { gl_FragColor = vec4(K); }"));
		var author = prepare(null);
		RoomKept.none(() -> {
			var made = ControlValues.prepare(author, path("main.frag"),
					Map.of(new Control.Key(path("main.frag"), "K"),
							Control.Value.of(0.5)), BuiltinNames.ALL);

			assertSame(author.plan(), made.plan());
			assertTrue(made.diagnostics().get(0).message(),
					made.diagnostics().get(0).message().contains(
							"too large for this device"));
		});
	}

	// The sound is part of what the build makes: its controls are uniforms
	// too, but one it needs as a constant.
	@Test
	public void theControlsOfASound() {
		texts.put("main.frag", lines("#pragma se sound \"song.frag\"",
				"void main() { gl_FragColor = vec4(1.0); }"));
		texts.put("song.frag", lines(
				"#pragma se control min=1 max=8",
				"const int N = 4;",
				"#pragma se control min=0 max=1",
				"const float LOUD = 0.5;",
				"float a[N];",
				"void main() { gl_FragColor = vec4(LOUD * a[0]); }"));
		var made = adjusted(Map.of(new Control.Key(path("song.frag"), "N"),
				Control.Value.of(6)));
		assertEquals(List.of(new Control.Key(path("song.frag"), "LOUD")),
				List.copyOf(made.build().uniforms().keySet()));
		var song = made.preparation().plan().sound().plan().programs().get(0);
		assertTrue(song.lines().contains("const int N = 6;"));
		assertTrue(source(song, made.build())
				.contains("uniform highp float se_control0;"));
	}

	private ControlValues.Made adjusted(Map<Control.Key, Control.Value> values) {
		return ControlValues.prepare(prepare(null), path("main.frag"), values,
				true, BuiltinNames.ALL);
	}

	private static String source(RenderPlan.Program program,
			ControlValues.Build build) {
		var errors = new ArrayList<ProjectDiagnostic>();
		var source = PlanSource.of(program, 100, build.tunings(), errors);
		assertEquals(List.of(), errors);
		return source.fragment();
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
				Map.of(drops, Control.Value.of(0.85)), BuiltinNames.ALL);
		var lines = program(chosen, "main.frag");
		assertTrue(lines.contains("const float DROPS = 0.85; // a"));
		assertEquals(program(author, "main.frag").size(), lines.size());
		assertEquals(author.uses(), chosen.uses());
		assertEquals(author.diagnostics(), chosen.diagnostics());
		assertTrue(chosen.temporary());
		// The author's build itself where nothing differs, and for the speed.
		var same = Map.of(drops, Control.Value.of(0.5),
				key(author.plan().controls(), "time"), Control.Value.of(2));
		assertTrue(author == ControlValues.prepare(author, path("main.frag"),
				same, BuiltinNames.ALL));
		assertTrue(author == ControlValues.prepare(author, path("main.frag"),
				Map.of(), BuiltinNames.ALL));
	}

	// The open panel's build: every control a uniform, also one at the
	// author's value, but one GLSL needs as a constant; closed, the text.
	@Test
	public void theOpenPanelsBuildHasUniformsButForConstants() {
		texts.put("main.frag", lines(
				"#pragma se control min=1 max=8",
				"const int N = 4;",
				"#pragma se control min=0 max=1",
				"const float K = 0.5;",
				"#pragma se control min=0 max=2",
				"uniform float time;",
				"float a[N];",
				"void main() { gl_FragColor = vec4(K + a[0]); }"));
		var author = prepare(null);
		var n = key(author.plan().controls(), "N");
		var k = key(author.plan().controls(), "K");
		var values = Map.of(n, Control.Value.of(6));
		var open = ControlValues.prepare(author, path("main.frag"), values,
				true, BuiltinNames.ALL);
		assertEquals(List.of(k), List.copyOf(open.build().uniforms()
				.keySet()));
		var lines = program(open.preparation(), "main.frag");
		assertTrue(lines.contains("const int N = 6;"));
		assertFalse(lines.contains("const float K = 0.5;"));
		// A value set without a build is taken.
		assertTrue(open.build().set(k, Control.Value.of(0.25)));
		assertEquals(0.25, open.build().tunings().get(0).value(), 0);
		var closed = ControlValues.prepare(author, path("main.frag"), values,
				false, BuiltinNames.ALL);
		assertTrue(closed.build().tunings().isEmpty());
		assertTrue(program(closed.preparation(), "main.frag")
				.contains("const float K = 0.5;"));
	}

	// Too large for a tree, nothing is known of its names; and what the
	// tree says of an offset holds for a control too.
	@Test
	public void whereNothingIsKnownOrAnOffsetStandsTheTextHasIt() {
		String control = "#pragma se control min=1 max=8\n" +
				"const int N = 4;\n";
		for (String text : List.of(
				control + "float a[N];\nvoid main() {" +
						";".repeat(100_000) + "}",
				"#version 300 es\nprecision highp float;\n" + control +
						"uniform sampler2D s;\nout vec4 c;\nvoid main() " +
						"{ c = textureOffset(s, vec2(0.5), ivec2(N)); }")) {
			texts.put("main.frag", text);
			var made = adjusted(Map.of(new Control.Key(path("main.frag"),
					"N"), Control.Value.of(6)));
			assertTrue(made.build().tunings().isEmpty());
			assertTrue(program(made.preparation(), "main.frag")
					.contains("const int N = 6;"));
		}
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
