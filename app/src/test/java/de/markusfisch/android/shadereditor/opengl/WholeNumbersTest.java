package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// A pass of whole numbers, format=r32ui, rg32ui or rgba32ui: what is made,
// cleared, copied and shown for it, and what is refused at its line because
// GL leaves it undefined and says nothing.
public class WholeNumbersTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;";
	private static final String READ = "#pragma se input \"cells.frag\"";
	private static final String CELLS = cells("#pragma se target " +
			"format=rgba32ui");

	@Test
	public void itIsClearedByItsOwnCallAndReadsItself() {
		var engine = drawn(main(READ, "uniform highp usampler2D cells;"),
				CELLS);
		var device = engine.device;
		int target = engine.draws("cells.frag").get(1).target();
		assertEquals(GLES20.GL_UNSIGNED_INT, (int) device.types.get(target));
		assertTrue(device.calls.contains("clearWhole " + target + " 0"));
		assertFalse(device.calls.contains("clear " + target));
		assertEquals(engine.draws("cells.frag").get(0).target(),
				(int) engine.draws("cells.frag").get(1).units()
						.get(engine.unit("cells.frag", "backbuffer")));
		assertEquals(target, (int) engine.draws("main.frag").get(1).units()
				.get(engine.unit("main.frag", "cells")));
	}

	// Two textures, each cleared by itself.
	@Test
	public void eachOfSeveralOutputsIsCleared() {
		var engine = drawn(main(READ + " output=a",
						"uniform highp usampler2D a;", READ + " output=b",
						"uniform highp usampler2D b;"),
				lines(HEAD, "#pragma se target format=rg32ui",
						"layout(location = 0) out uvec4 a;",
						"layout(location = 1) out uvec4 b;",
						"void main() { a = b = uvec4(1u); }"));
		int target = engine.draws("cells.frag").get(0).target();
		assertTrue(engine.device.calls.containsAll(List.of(
				"clearWhole " + target + " 0",
				"clearWhole " + target + " 1")));
	}

	// The running pass, on the screen and in the sheet.
	@Test
	public void itIsShownByTheProgramForWholeNumbers() {
		var engine = drawn(CELLS, "");
		var device = engine.device;
		assertEquals(GLES30.GL_UNSIGNED_INT_SAMPLER_2D,
				shownBy(device, engine.presented().get(0)));
		int before = device.draws.size();
		assertEquals(1, PassPicturesTest.pictures(new PassInspector(device),
				engine).size());
		assertEquals(GLES30.GL_UNSIGNED_INT_SAMPLER_2D,
				shownBy(device, device.draws.get(before)));
	}

	private static int shownBy(@NonNull FakeGlDevice device,
			@NonNull FakeGlDevice.Draw draw) {
		return device.programs.get(draw.program()).getUniforms().get("frame")
				.type();
	}

	@Test
	public void initialIsCopiedAndNotDrawn() {
		var engine = drawn(cells("#pragma se target format=r32ui " +
				"initial=\"cells.frag\""), CELLS);
		assertEquals(List.of(), engine.stretched());
		assertTrue(engine.device.calls.stream()
				.anyMatch(call -> call.startsWith("stretchWhole ")));
		// Both hold the same kind or it is an error.
		assertEquals(List.of("main.frag:3: initial= of a target of whole " +
						"numbers names a pass that draws whole numbers too"),
				problems(cells("#pragma se target format=r32ui " +
						"initial=\"cells.frag\""), cells("", "vec4")));
		assertEquals(List.of("main.frag:3: initial stretches cells.frag, a " +
						"target in format=rgba32ui, over one that holds no " +
						"whole numbers; start from a pass in format=rgba8"),
				problems(cells("#pragma se target initial=\"cells.frag\"",
						"vec4"), CELLS));
	}

	@Test
	public void theSamplerIsOfTheKindOfTheNumbers() {
		assertEquals(List.of("main.frag:3: cells.frag draws whole numbers, " +
						"which are read as uniform highp usampler2D cells, " +
						"not sampler2D"),
				problems(main(READ, "uniform sampler2D cells;"), CELLS));
		assertEquals(List.of("main.frag:3: A pass is read as uniform " +
						"sampler2D cells, not usampler2D"),
				problems(main(READ, "uniform highp usampler2D cells;"),
						cells("", "vec4")));
		assertEquals(List.of("main.frag:3: a.png is a picture and holds no " +
						"whole numbers, read it as uniform sampler2D a"),
				problems(main("#pragma se input \"a.png\"",
						"uniform highp usampler2D a;"), ""));
		assertEquals(List.of("main.frag:4: This pass draws whole numbers, " +
						"write: uniform highp usampler2D backbuffer;"),
				problems(CELLS.replace("highp usampler2D", "sampler2D"), ""));
		assertEquals(List.of("main.frag:4: This pass draws no whole " +
						"numbers, write: uniform sampler2D backbuffer;"),
				problems(cells("", "vec4").replace("sampler2D",
						"highp usampler2D"), ""));
	}

	@Test
	public void theOutVariableIsOfTheKindOfTheNumbers() {
		assertEquals(List.of("main.frag:5: color is a vec4, but " +
						"format=rgba32ui holds whole numbers without a sign, " +
						"write out uvec4 color;"),
				problems(CELLS.replace("out uvec4", "out vec4"), ""));
		assertEquals(List.of("main.frag:5: color is an ivec4, but " +
						"format=rgba32ui holds whole numbers without a sign, " +
						"write out uvec4 color;"),
				problems(CELLS.replace("out uvec4", "out ivec4"), ""));
		assertEquals(List.of("main.frag:5: color is a uvec4: the target " +
						"holds no whole numbers, write out vec4 color; or " +
						"format=rgba32ui with out uvec4 color;"),
				problems(cells("", "uvec4"), ""));
		assertEquals(List.of("main.frag:1: format=r32ui holds whole " +
						"numbers, which only an out variable writes: begin " +
						"with #version 300 es and write out uvec4 color;"),
				problems(lines("#pragma se target format=r32ui",
						"void main() { gl_FragColor = vec4(1.0); }"), ""));
		// Fewer numbers than the target holds are GLSL's own business.
		assertEquals(List.of(), problems(lines(HEAD,
				"#pragma se target format=r32ui", "out uint color;",
				"void main() { color = 1u; }"), ""));
	}

	@Test
	public void itIsNeitherFilteredNorBlended() {
		assertEquals(List.of("main.frag:3: cells reads cells.frag, a " +
						"target in format=rgba32ui, with a linear filter, " +
						"which whole numbers do not allow, read it with " +
						"filter=nearest"),
				problems(main(READ + " filter=linear",
						"uniform highp usampler2D cells;"), CELLS));
		assertEquals(List.of("main.frag:3: present=linear scales main.frag, " +
						"a target in format=r32ui, which whole numbers do " +
						"not allow, use present=nearest"),
				problems(cells("#pragma se target format=r32ui " +
						"present=linear"), ""));
	}

	@Test
	public void openGlEs2RefusesItAndNamesNoOther() {
		assertEquals("format=r32ui needs OpenGL ES 3.0, which this device " +
				"does not have", TargetFormats.of(2, "").refusal(
				Format.R32UI));
	}

	@NonNull
	private static String main(String... inputs) {
		return lines(HEAD, String.join("\n", inputs), "out vec4 color;",
				"void main() { color = vec4(0.0); }");
	}

	@NonNull
	private static String cells(@NonNull String target) {
		return cells(target, "uvec4");
	}

	@NonNull
	private static String cells(@NonNull String target, @NonNull String type) {
		return lines(HEAD, target, "uniform " + (type.equals("uvec4")
						? "highp usampler2D" : "sampler2D") + " backbuffer;",
				"out " + type + " color;",
				"void main() { color = texelFetch(backbuffer, ivec2(0), 0); }");
	}

	@NonNull
	private static FakeEngine drawn(@NonNull String main,
			@NonNull String cells) {
		var engine = new FakeEngine(prepare("main.frag", main, "cells.frag",
				cells), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		engine.draw(0);
		engine.draw(1);
		assertEquals(List.of(), engine.diagnostics);
		return engine;
	}

	// What a build says, on a device that draws everything.
	@NonNull
	private static List<String> problems(@NonNull String main,
			@NonNull String cells) {
		var preparation = prepare("main.frag", main, "cells.frag", cells,
				"a.png", "");
		var all = new ArrayList<ProjectDiagnostic>(preparation.diagnostics());
		if (preparation.plan() != null) {
			var engine = new FakeEngine(preparation, 3);
			all.addAll(engine.diagnostics);
			assertEquals(engine.diagnostics.isEmpty(),
					engine.runtime != null);
		}
		return all.stream().map(d -> d.file() + ":" + d.line() + ": " +
				d.message()).toList();
	}
}
