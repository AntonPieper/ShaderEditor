package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.plan;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES20;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// Rule files in the engine, on the JVM's fake device.
public class RulesTest {
	private static final String HERO = "struct Hero { vec2 at; int n; };\n";
	private static final String RULE = lines("#version 300 es",
			"#include \"hero.glsl\"",
			"uniform vec2 resolution;",
			"#pragma se input self frame=previous",
			"uniform Before { Hero was; };",
			"out Hero hero;",
			"void main() { hero = was; hero.n++; }");
	private static final String READER = lines("#version 300 es",
			"precision highp float;",
			"#include \"hero.glsl\"",
			"#pragma se input \"hero.vert\"",
			"uniform Now { // this frame",
			"	Hero hero;",
			"};",
			"out vec4 c;",
			"void main() { c = vec4(hero.at, 0.0, 1.0); }");

	private final FakeGlDevice device = new FakeGlDevice();

	@Test
	public void aRuleRunsOncePerFrameAndGoesOnFromItself() {
		var engine = engine(RULE, READER, 1);
		engine.resize(8, 4);
		engine.draw(0f);
		engine.draw(1f);
		engine.draw(2f);
		assertEquals(3, device.runs.size());
		var first = device.runs.get(0);
		var second = device.runs.get(1);
		assertEquals(1, first.points());
		// It starts from zeros, written into the buffer it reads.
		int before = first.blocks().get(0);
		assertNotEquals(before, first.into());
		assertTrue(device.put.containsKey(before));
		assertNull(device.put.get(before));
		assertEquals(first.into(), (int) second.blocks().get(0));
		assertEquals(second.into(),
				(int) device.runs.get(2).blocks().get(0));
		// It knows the size of the picture and not one of its own.
		assertEquals(8f, first.uniforms().get("resolution")[0], 0f);
		// A picture of it is made only when somebody looks.
		assertFalse(device.calls.toString().contains("showValues"));
	}

	// A rule is compiled once more to learn its struct, but not again for
	// an edit of another file, and neither is the rule itself.
	@Test
	public void anEditElsewhereCompilesNoRule() {
		var engine = engine(RULE, READER, 1);
		int made = device.sources.size();
		var next = PlanRuntime.link(device, new PlanShader(prepare(
				"main.frag", READER.replace("0.0, 1.0", "1.0, 1.0"),
				"hero.vert", RULE, "hero.glsl", HERO), 1f, ""),
				engine.runtime, TargetFormats.of(3,
				"GL_EXT_color_buffer_float"), () -> false,
				new ArrayList<>());
		assertNotNull(next);
		assertEquals(made + 1, device.sources.size());
	}

	@Test
	public void restartAndATurn() {
		var engine = engine(RULE, READER, 1);
		engine.resize(8, 4);
		engine.draw(0f);
		int written = device.runs.get(0).into();
		device.put.clear();
		// It has no size, so it goes on over any turn.
		engine.runtime.resizeTargets(4, 8, engine.pipeline,
				engine.diagnostics);
		engine.draw(1f);
		assertEquals(written, (int) device.runs.get(1).blocks().get(0));
		assertTrue(device.put.isEmpty());
		engine.runtime.restart();
		engine.draw(2f);
		assertTrue(device.put.containsKey(
				device.runs.get(2).blocks().get(0)));
	}

	@Test
	public void aHeldRuleKeepsWhatItWrote() {
		var engine = engine(RULE.replace("es\n",
				"es\n#pragma se pass fps=1\n"), READER, 1);
		engine.resize(8, 4);
		engine.frame.timeDelta = .1f;
		engine.draw(0f);
		engine.draw(.1f);
		assertEquals(1, device.runs.size());
		assertEquals(2, engine.draws("main.frag").size());
	}

	@Test
	public void aLargeStructIsCaughtFromSeveralPoints() {
		var engine = engine(RULE, READER, 124);
		engine.resize(8, 4);
		engine.draw(0f);
		assertEquals(3, device.runs.get(0).points());
		var text = device.sources.get(device.runs.get(0).program());
		assertTrue(text.contains("se_out14;"));
		assertFalse(text.contains("se_out15"));
		assertTrue(text.contains("} else if (gl_VertexID == 2) {"));
	}

	@Test
	public void aStructLargerThanABlockIsRefusedAtItsLine() {
		var engine = engine(RULE, READER, 4100);
		assertNull(engine.runtime);
		assertEquals(List.of("hero.vert:6 Hero holds 16400 bytes, and a " +
				"rule file writes at most 16384; draw what is more into a " +
				"picture"), messages(engine.diagnostics));
	}

	// Every line of the author is where it was, and what is made stands
	// in lines of nobody.
	@Test
	public void theLinesOfTheAuthorKeepTheirNumbers() {
		device.shape = shape(1);
		var plan = plan("main.frag", READER, "hero.vert", RULE,
				"hero.glsl", HERO);
		var made = new Rules(device, plan, 300, List.of(), List.of()).make(1,
				new ArrayList<>()).program();
		assertEquals(path("main.frag"), made.file());
		var lines = made.lines();
		for (int i = 0; i < lines.size(); ++i) {
			var at = made.sourceMap().locate(i + 1);
			if (lines.get(i).startsWith("out vec4 c;")) {
				assertEquals(8, at.line());
			} else if (lines.get(i).contains("se_block0")) {
				assertEquals("layout(std140) uniform se_block0 { highp " +
						"uvec4 se_words0[1]; }; Hero hero;", lines.get(i));
				assertEquals(5, at.line());
			} else if (lines.get(i).contains("se_")) {
				assertTrue(lines.get(i), at.isGenerated());
			}
		}
	}

	@Test
	public void onlyWhatTheAuthorWroteIsTold() {
		var reader = plan("main.frag", READER, "hero.vert", RULE,
				"hero.glsl", HERO).programs().get(1);
		var made = new Rules.Made(reader, reader, null, 1);
		var own = error("'x' : undeclared in se_main", "main.frag", 9);
		var follows = error("0:40: no such field", null, 0);
		assertEquals(List.of("main.frag:9 'x' : undeclared in main"),
				messages(Rules.told(made, List.of(follows, own),
						path("main.frag"))));
		assertEquals(List.of("main.frag:0 A struct read here is another " +
				"than the one the rule file writes; declare it once, in a " +
				"file both include"), messages(Rules.told(made,
				List.of(follows), path("main.frag"))));
	}

	@Test
	public void openGlEs2IsToldPlainly() {
		var engine = new FakeEngine(device, prepare("main.frag", READER,
				"hero.vert", RULE, "hero.glsl", HERO),
				TargetFormats.of(2, ""));
		assertNull(engine.runtime);
		assertEquals(List.of("hero.vert:0 A rule file needs OpenGL ES 3.0, " +
				"and this device only has OpenGL ES 2.0"),
				messages(engine.diagnostics));
	}

	private FakeEngine engine(String rule, String reader, int numbers) {
		device.shape = shape(numbers);
		var engine = new FakeEngine(device, prepare("main.frag", reader,
				"hero.vert", rule, "hero.glsl", HERO), TargetFormats.of(3,
				"GL_EXT_color_buffer_float"));
		if (numbers <= 4096) {
			assertNotNull(engine.diagnostics.toString(), engine.runtime);
			assertEquals(List.of(), messages(engine.diagnostics));
		}
		return engine;
	}

	private static List<GlUniform> shape(int numbers) {
		return List.of(new GlUniform("se_value.n[0]", GLES20.GL_INT, numbers,
				-1));
	}

	private static ProjectDiagnostic error(String message, String file,
			int line) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, file != null ? path(file) : null, line);
	}

	private static List<String> messages(List<ProjectDiagnostic> all) {
		var messages = new ArrayList<String>();
		for (var d : all) {
			messages.add(d.file() + ":" + d.line() + " " + d.message());
		}
		return messages;
	}
}
