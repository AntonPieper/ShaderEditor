package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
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

// A pass of whole numbers, out uint, uvec2 or uvec4: what is made,
// cleared, copied and shown for it, and what is refused at its line because
// GL leaves it undefined and says nothing.
public class WholeNumbersTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;";
	private static final String READ = "#pragma se input \"cells.frag\"";
	private static final String CELLS = cells("");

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
				lines(HEAD, "layout(location = 0) out uvec4 a;",
						"layout(location = 1) out uint b;",
						"void main() { a = uvec4(b = 1u); }"));
		int target = engine.draws("cells.frag").get(0).target();
		assertTrue(engine.device.calls.containsAll(List.of(
				"clearWhole " + target + " 0",
				"clearWhole " + target + " 1")));
	}

	// Nothing else says how many numbers a pixel has.
	@Test
	public void theTypeOfTheOutVariableIsTheFormat() {
		var plan = prepare("main.frag", lines(HEAD,
				"layout(location = 0) out uint a;",
				"layout(location = 1) out uvec2 b;",
				"layout(location = 2) out highp uvec4 c;",
				"layout(location = 3) out vec4 d;",
				"void main() { }")).plan();
		assertNotNull(plan);
		assertArrayEquals(new Format[]{Format.R32UI, Format.RG32UI,
				Format.RGBA32UI, Format.RGBA8}, plan.formats(0, 15));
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
		var engine = drawn(cells("#pragma se output " +
				"initial=\"cells.frag\""), CELLS);
		assertEquals(List.of(), engine.stretched());
		assertTrue(engine.device.calls.stream()
				.anyMatch(call -> call.startsWith("stretchWhole ")));
		// Both hold the same kind or it is an error.
		assertEquals(List.of("main.frag:3: An output of whole numbers " +
						"starts as one of whole numbers too: initial= " +
						"names a pass that draws them, or an OpenEXR " +
								"file that holds them"),
				problems(cells("#pragma se output " +
						"initial=\"cells.frag\""), cells("", "vec4")));
		assertEquals(List.of("main.frag:3: initial= stretches cells.frag, " +
						"which draws whole numbers, linearly, which whole " +
						"numbers do not allow, start from a pass that " +
						"writes a vec4"),
				problems(cells("#pragma se output initial=\"cells.frag\"",
						"vec4"), CELLS));
	}

	@Test
	public void theSamplerIsOfTheKindOfTheNumbers() {
		assertEquals(List.of("main.frag:3: cells.frag draws whole numbers, " +
						"which are read as uniform highp usampler2D cells, " +
						"not sampler2D"),
				problems(main(READ, "uniform sampler2D cells;"), CELLS));
		assertEquals(List.of("main.frag:3: cells.frag draws colours: declare " +
						"uniform sampler2D cells, or write as=text to read " +
						"its text"),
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
	public void whatNoTargetHoldsIsAnErrorThatSaysWhatToWrite() {
		assertEquals(List.of("main.frag:3: color is an ivec4: whole numbers " +
						"are held without a sign, write out uvec4 color;"),
				problems(lines(HEAD, "out ivec4 color;",
						"void main() { color = ivec4(1); }"), ""));
		assertEquals(List.of("main.frag:3: color is a uvec3: whole numbers " +
						"are held as one, two or four, write out uvec4 " +
						"color;"),
				problems(lines(HEAD, "out uvec3 color;",
						"void main() { color = uvec3(1u); }"), ""));
		// Which branch runs is not known here, and a target is of one kind.
		assertEquals(List.of("main.frag:6: color is vec4 here and color is " +
						"uvec4 at the same location: write the same type " +
						"in every branch"),
				problems(lines(HEAD, "#ifdef A", "out uvec4 color;",
						"#else", "out vec4 color;", "#endif",
						"void main() { }"), ""));
		assertEquals(List.of("main.frag:3: format=r32ui: the type of the " +
						"out variable says that alone, uint, uvec2 or " +
						"uvec4; remove it"),
				problems(lines(HEAD, "#pragma se output format=r32ui",
						"out uint color;", "void main() { color = 1u; }"),
						""));
	}

	@Test
	public void aSoundIsNotMadeOfWholeNumbers() {
		assertEquals(List.of("main.frag:1: cells.frag draws whole numbers " +
						"and makes no sound, write out vec4 there"),
				problems(lines("#pragma se sound \"cells.frag\"",
						"void main() { gl_FragColor = vec4(1.0); }"),
						lines(HEAD, "out uint color;",
								"void main() { color = 1u; }")));
	}

	@Test
	public void itIsNeitherFilteredNorBlended() {
		assertEquals(List.of("main.frag:3: cells reads cells.frag, " +
						"which draws whole numbers, with a linear filter, " +
						"which whole numbers do not allow, read it with " +
						"filter=nearest"),
				problems(main(READ + " filter=linear",
						"uniform highp usampler2D cells;"), CELLS));
		assertEquals(List.of("main.frag:3: present=linear scales main.frag, " +
						"which draws whole numbers, which whole numbers do " +
						"not allow, use present=nearest"),
				problems(cells("#pragma se pass present=linear"), ""));
	}

	@Test
	public void openGlEs2RefusesItAndNamesNoOther() {
		assertEquals("An out variable of whole numbers needs OpenGL ES 3.0, " +
				"which this device does not have", TargetFormats.of(2, "").refusal(
				Format.R32UI).english());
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
