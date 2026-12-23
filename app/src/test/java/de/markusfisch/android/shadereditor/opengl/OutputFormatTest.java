package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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

// #pragma se output format= above an out variable: its texture has that
// format, the others the target's.
public class OutputFormatTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;";
	private static final String IDS = lines(HEAD,
			"#pragma se output format=rgba16f",
			"layout(location = 0) out vec4 flow;",
			"layout(location = 1) out uint id;",
			"void main() { flow = vec4(1.0); id = 7u; }");
	private static final String MAIN = main(
			"#pragma se input \"a.frag\" output=flow",
			"uniform sampler2D flow;",
			"#pragma se input \"a.frag\" output=id",
			"uniform highp usampler2D id;");

	@Test
	public void eachTextureHasItsOwnFormat() {
		var engine = engine(MAIN, IDS);
		engine.draw(0);
		assertEquals(List.of(), engine.diagnostics);
		var device = engine.device;
		var draw = engine.draws("main.frag").get(0);
		int flow = draw.units().get(engine.unit("main.frag", "flow"));
		int id = draw.units().get(engine.unit("main.frag", "id"));
		assertEquals(GLES30.GL_HALF_FLOAT, (int) device.types.get(flow));
		assertEquals(GLES20.GL_UNSIGNED_INT, (int) device.types.get(id));
		assertEquals(GLES30.GL_RED_INTEGER, (int) device.layouts.get(id));
		// Beside whole numbers each is cleared by its own call.
		assertTrue(device.calls.containsAll(List.of(
				"clearColor " + flow + " 0 1.0", "clearWhole " + flow + " 1")));
		assertFalse(device.calls.contains("clear " + flow));
	}

	@Test
	public void theSheetNamesTheFormatOfEach() {
		var engine = engine(IDS, "");
		engine.draw(0);
		var sources = new PassInspector.Sources();
		engine.runtime.lastFrames(sources);
		assertEquals(2, sources.size());
		assertEquals(Format.RGBA16F, sources.get(0).format);
		assertEquals(Format.R32UI, sources.get(1).format);
	}

	// Without whole numbers one clear is enough.
	@Test
	public void coloursOfTwoFormatsAreClearedTogether() {
		var engine = engine(main("#pragma se input \"a.frag\" output=b",
				"uniform sampler2D b;", "#pragma se input \"a.frag\" output=a",
				"uniform sampler2D a;"), lines(HEAD,
				"layout(location = 0) out vec4 a;",
				"// Any comment may stand between.",
				"#pragma se output format=r8", "",
				"layout(location = 1) out vec4 b;",
				"void main() { a = b = vec4(1.0); }"));
		engine.draw(0);
		assertEquals(List.of(), engine.diagnostics);
		int target = engine.draws("a.frag").get(0).target();
		assertTrue(engine.device.calls.contains("clear " + target));
		assertTrue(engine.device.layouts.containsValue(GLES30.GL_RED));
	}

	// It can mean nothing else, so it may stand anywhere.
	@Test
	public void ofOneOutputItStandsAnywhere() {
		String line = "#pragma se output format=rgba16f";
		String end = "void main() { }";
		for (String text : new String[]{
				lines(line, "void main() { gl_FragColor = vec4(1.0); }"),
				// An out added to it later.
				lines("#version 300 es", line, "precision highp float;",
						"out vec4 color;", end),
				lines(HEAD, line, "uniform float time;", "out vec4 color;",
						end),
				lines(HEAD, line, "#ifdef A", "out vec4 color;", "#else",
						"out mediump vec4 color;", "#endif", end),
				lines(HEAD, "out vec4 color;", end, line)}) {
			var plan = prepare("main.frag", text).plan();
			assertNotNull(text, plan);
			assertEquals(text, Format.RGBA16F, plan.format(0, 0));
		}
	}

	@Test
	public void ofSeveralItIsOfTheOneBelowIt() {
		String a = "layout(location = 0) out vec4 a;";
		String b = "layout(location = 1) out vec4 b;";
		String end = "void main() { a = b = vec4(1.0); }";
		String line = "#pragma se output format=r16f";
		var plan = prepare("main.frag", lines(HEAD, a, line, "",
				"// How far it is.", b, end)).plan();
		assertNotNull(plan);
		assertEquals(Format.RGBA8, plan.format(0, 0));
		assertEquals(Format.R16F, plan.format(0, 1));
		// Above none of them it names them.
		assertEquals(List.of("main.frag:3: This pass has the outputs a, b: " +
						"write #pragma se output right above the one it is " +
						"of"),
				problems(lines(HEAD, line, "uniform float time;", a, b, end),
						""));
	}

	// What one branch says of a location holds for it, as its variable is
	// the pass's in every branch.
	@Test
	public void inAConditionItStandsRightAboveItsVariable() {
		String line = "#pragma se output format=r16f";
		String a = "layout(location = 0) out vec4 a;";
		String b = "layout(location = 1) out vec4 b;";
		String end = "void main() { }";
		var plan = prepare("main.frag", lines(HEAD, a, "#ifdef A", line, b,
				"#else", line, "// The same.", b, "#endif", end)).plan();
		assertNotNull(plan);
		assertEquals(Format.RGBA8, plan.format(0, 0));
		assertEquals(Format.R16F, plan.format(0, 1));
		assertEquals(List.of("main.frag:8: Only one #pragma se output for " +
						"each output, merge it into the one on line 5"),
				problems(lines(HEAD, a, "#ifdef A", line, b, "#else",
						"#pragma se output format=r8", b, "#endif", end), ""));
		assertEquals(List.of("main.frag:4: This pass has the outputs a: " +
						"write #pragma se output right above the one it is " +
						"of"),
				problems(lines(HEAD, "#ifdef A", line, "float x;", "#endif",
						a, end), ""));
		// Above nothing it is what any host directive is there.
		assertEquals(1, problems(lines(HEAD, "#ifdef A", line, "#endif", a,
				end), "").size());
	}

	// Whose outputs are declared there says it there.
	@Test
	public void anIncludedFileSpeaksOfItsOwnOutputs() {
		String outs = lines("layout(location = 0) out vec4 a;",
				"#pragma se output format=r16f",
				"layout(location = 1) out vec4 b;");
		String main = lines(HEAD, "#include \"outs.glsl\"",
				"void main() { a = b = vec4(1.0); }");
		var plan = prepare("main.frag", main, "outs.glsl", outs).plan();
		assertNotNull(plan);
		assertEquals(Format.R16F, plan.format(0, 1));
		assertEquals(1, prepare("main.frag", lines(HEAD,
						"#include \"outs.glsl\"", "out vec4 a;",
						"void main() { a = vec4(1.0); }"),
				"outs.glsl", "#pragma se output format=r16f\n")
				.diagnostics().size());
	}

	// Each its own: a picture, and a pass drawn once for both.
	@Test
	public void everyOutputStartsAsItsLineSays() {
		var engine = engine(main("#pragma se input \"a.frag\" output=ink",
				"uniform sampler2D ink;"), lines(HEAD,
				"#pragma se output initial=\"seed.frag\"",
				"layout(location = 0) out vec4 flow;",
				"#pragma se output initial=\"seed.frag\"",
				"layout(location = 1) out vec4 ink;",
				"#pragma se input self frame=previous output=flow",
				"uniform sampler2D before;",
				"void main() { flow = ink = texture(before, vec2(0.0)); }"),
				"seed.frag", lines(HEAD,
						"layout(location = 1) out vec4 flow;",
						"layout(location = 0) out vec4 ink;",
						"void main() { flow = ink = vec4(1.0); }"));
		engine.draw(0);
		assertEquals(List.of(), engine.diagnostics);
		assertEquals(1, engine.draws("seed.frag").size());
		var stretched = engine.stretched();
		assertEquals(2, stretched.size());
		// Of several the one of the same name: flow is at 1 there.
		var seed = engine.device.attachments.get(engine.draws("seed.frag")
				.get(0).framebuffer());
		assertEquals(List.of(seed.get(1), seed.get(0)), stretched.stream()
				.map(draw -> draw.units().get(0)).toList());
		assertNotEquals(stretched.get(0).target(), stretched.get(1).target());
	}

	@Test
	public void aStartThatLacksTheOutputNamesTheOnesItHas() {
		assertEquals(List.of("main.frag:3: a.frag has the outputs a, b: the " +
						"one this starts as is the one of the same name, " +
						"color, which it lacks"),
				problems(lines(HEAD, "#pragma se output initial=\"a.frag\"",
						"out vec4 color;", "uniform sampler2D backbuffer;",
						"void main() { color = texture(backbuffer, " +
								"vec2(0.0)); }"), lines(HEAD,
						"layout(location = 0) out vec4 a;",
						"layout(location = 1) out vec4 b;",
						"void main() { a = b = vec4(1.0); }")));
	}

	@Test
	public void readersAreHeldToTheFormatOfWhatTheyRead() {
		assertEquals(List.of("main.frag:3: a.frag draws whole numbers, which " +
						"are read as uniform highp usampler2D id, not sampler2D"),
				problems(main("#pragma se input \"a.frag\" output=id",
						"uniform sampler2D id;"), IDS));
		assertEquals(List.of("main.frag:3: b reads a.frag, a target in " +
						"format=r32f, with a linear filter, which a 32-bit " +
						"float target does not allow, read it with " +
						"filter=nearest"),
				problems(main("#pragma se input \"a.frag\" output=b " +
								"filter=linear", "uniform sampler2D b;",
						"#pragma se input \"a.frag\" output=a filter=linear",
						"uniform sampler2D a;"), lines(HEAD,
						"layout(location = 0) out vec4 a;",
						"#pragma se output format=r32f",
						"layout(location = 1) out vec4 b;",
						"void main() { a = b = vec4(1.0); }")));
	}

	@Test
	public void itsLineIsCheckedLikeTheOthers() {
		String out = "out vec4 a;";
		String end = "void main() { }";
		assertEquals(List.of("main.frag:3: #pragma se output needs a format " +
						"or what it starts as, for example #pragma se " +
						"output format=rgba16f"),
				problems(lines(HEAD, "#pragma se output", out, end), ""));
		assertEquals(List.of("main.frag:4: Only one #pragma se output for " +
						"each output, merge it into the one on line 3"),
				problems(lines(HEAD, "#pragma se output format=r8",
						"#pragma se output format=r8", out, end), ""));
		assertEquals(List.of("main.frag:3: The type of a whole number is " +
						"its format, remove format="),
				problems(lines(HEAD, "#pragma se output format=r8",
						"out uint a;", end), ""));
	}

	// The words of the lines before this one, each at its line.
	@Test
	public void aTargetHasNoFormatAndStartsAsNothing() {
		assertEquals(List.of("main.frag:1: #pragma se target is gone, " +
						"write #pragma se pass scale=0.5 and #pragma se " +
						"output format=r8 above the output"),
				problems(lines("#pragma se target scale=0.5 format=r8",
						"void main() { }"), ""));
		assertEquals(List.of("main.frag:1: #pragma se target is gone, " +
						"write #pragma se output initial=\"a.frag\" above " +
						"the output"),
				problems(lines("#pragma se target initial=\"a.frag\"",
						"void main() { }"), "void main() { }"));
	}

	@Test
	public void aPassHasNoFormatEither() {
		assertEquals(List.of("main.frag:1: format= belongs to an output: " +
						"write #pragma se output format=r8 above it"),
				problems(lines("#pragma se pass scale=0.5 format=r8",
						"void main() { }"), ""));
	}

	@Test
	public void aFormatTheDeviceLacksIsRefusedAtTheVariable() {
		var engine = new FakeEngine(new FakeGlDevice(), prepare("main.frag",
				lines(HEAD, "#pragma se output format=r32f",
						"out vec4 a;", "void main() { a = vec4(1.0); }")),
				TargetFormats.of(3, ""));
		assertEquals(1, engine.diagnostics.size());
		assertEquals(4, engine.diagnostics.get(0).line());
		assertTrue(engine.diagnostics.get(0).message().startsWith(
				"format=r32f needs a device"));
	}

	@Test
	public void oneOutputThatCannotBlendRefusesTheDraw() {
		var preparation = prepare("main.frag", lines(HEAD,
						"layout(location = 0) out vec4 a;",
						"#pragma se output format=r32f",
						"layout(location = 1) out vec4 b;",
						"void main() { a = b = vec4(1.0); }"),
				"main.vert", lines(HEAD,
						"#pragma se draw points vertices=9 blend=add",
						"void main() { gl_Position = vec4(0.0); }"));
		assertEquals(List.of("main.vert:3: blend=add into a 32-bit float " +
						"target is not possible; write format=r16f in " +
						"main.frag"),
				texts(preparation.diagnostics()));
	}

	@NonNull
	private static String main(String... inputs) {
		return lines(HEAD, String.join("\n", inputs), "out vec4 color;",
				"void main() { color = vec4(0.0); }");
	}

	@NonNull
	private static FakeEngine engine(@NonNull String main, @NonNull String a,
			String... more) {
		var files = new ArrayList<>(List.of("main.frag", main, "a.frag", a));
		files.addAll(List.of(more));
		var engine = new FakeEngine(prepare(files.toArray(new String[0])), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		return engine;
	}

	@NonNull
	private static List<String> problems(@NonNull String main,
			@NonNull String a) {
		var preparation = prepare("main.frag", main, "a.frag", a);
		var all = new ArrayList<ProjectDiagnostic>(preparation.diagnostics());
		if (preparation.plan() != null) {
			all.addAll(new FakeEngine(preparation, 3).diagnostics);
		}
		return texts(all);
	}

	@NonNull
	private static List<String> texts(@NonNull List<ProjectDiagnostic> all) {
		return all.stream().map(d -> d.file() + ":" + d.line() + ": " +
				d.message()).toList();
	}
}
