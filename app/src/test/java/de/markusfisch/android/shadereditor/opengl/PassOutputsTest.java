package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.PassOutputs;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// A pass that writes several out variables: what reads them by name,
// what the engine allocates and draws into, and what it refuses.
public class PassOutputsTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;";
	private static final String BODY =
			"void main() { flow = vec4(1.0); ink = vec4(0.5); }";
	private static final String FLOW = lines(HEAD,
			"layout(location = 0) out vec4 flow;",
			"layout(location = 1) out vec4 ink;", BODY);

	private static String main(String... inputs) {
		return lines(HEAD, String.join("\n", inputs),
				"out vec4 fragColor;",
				"void main() { fragColor = vec4(0.0); }");
	}

	@Test
	public void anInputReadsAnOutVariableByItsName() {
		var plan = prepare("main.frag", main(
				"#pragma se input \"flow.frag\" output=ink",
				"uniform sampler2D ink;",
				"#pragma se input \"flow.frag\" output=flow",
				"uniform sampler2D flow;"), "flow.frag", FLOW).plan();
		assertNotNull(plan);
		var inputs = plan.passes().get(plan.output()).inputs();
		assertEquals(1, inputs.get(0).source().output());
		assertEquals(0, inputs.get(1).source().output());
	}

	@Test
	public void aNameThatIsNotThereListsThoseThatAre() {
		assertEquals(List.of("main.frag:3: output=nope: flow.frag has the " +
						"out variables flow, ink"),
				errors("output=nope", FLOW));
		// Before #version 300 es there are none.
		assertEquals(List.of("main.frag:3: output=nope: flow.frag has no " +
						"out variable"),
				errors("output=nope", "void main() {}"));
		assertEquals(List.of("main.frag:3: output= applies only to a " +
						"pass, remove it"),
				errors2("#pragma se input output=ink"));
	}

	@Test
	public void withoutOutputTheOnlyOneIsRead() {
		assertEquals(List.of("main.frag:3: flow.frag has the outputs flow, " +
						"ink: name the one to read with output="),
				errors(null, FLOW));
		var plan = prepare("main.frag", main(
				"#pragma se input \"flow.frag\"", "uniform sampler2D ink;"),
				"flow.frag", lines(HEAD, "layout(location = 1) out vec4 ink;",
						"void main() { ink = vec4(1.0); }")).plan();
		assertEquals(1, plan.passes().get(plan.output()).inputs().get(0)
				.source().output());
		assertEquals(List.of(), errors(null, lines(HEAD, "out vec4 c;",
				"void main() { c = vec4(1.0); }")));
	}

	@Test
	public void whatTheEngineCannotDrawIsSaidAtItsOwnLine() {
		assertEquals(List.of(
						"flow.frag:4: ink is an array: write one out " +
								"variable for each output, each with its " +
								"own layout(location = n)"),
				problems(lines(HEAD, "layout(location = 0) out vec4 flow;",
						"layout(location = 1) out vec4 ink[2];", BODY)));
		assertEquals(List.of("flow.frag:4: ink has no location: with " +
						"several outputs each needs layout(location = n)"),
				problems(lines(HEAD, "layout(location = 0) out vec4 flow;",
						"out vec4 ink;", BODY)));
		assertEquals(List.of("flow.frag:4: ink and flow are both at " +
						"location 0"),
				problems(lines(HEAD, "layout(location = 0) out vec4 flow;",
						"layout(location = 0) out vec4 ink;", BODY)));
		assertEquals(List.of("flow.frag:4: ink is a vec3: an output is " +
						"drawn into a texture of four numbers, write out " +
						"vec4 ink;"),
				problems(lines(HEAD, "layout(location = 0) out vec4 flow;",
						"layout(location = 1) out vec3 ink;", BODY)));
		assertEquals(List.of("flow.frag:4: ink is an int: whole numbers " +
						"are held without a sign, write out uint ink;"),
				problems(lines(HEAD, "layout(location = 0) out vec4 flow;",
						"layout(location = 1) out int ink;", BODY)));
	}

	@Test
	public void aSingleOutVariableIsLeftAsItIs() {
		// Whoever has one is not told anything the driver does not say.
		assertEquals(List.of(), problems(lines(HEAD, "out vec3 c;",
				"void main() { c = vec3(1.0); }")));
		assertEquals(List.of(), problems(lines(HEAD, "#ifdef X",
				"out vec4 c;", "#endif", "void main() { c = vec4(1.0); }")));
	}

	@Test
	public void outVariablesOfAnIncludeAreThePasss() {
		var plan = prepare("main.frag", main(
						"#pragma se input \"flow.frag\" output=ink",
						"uniform sampler2D ink;"),
				"flow.frag", lines(HEAD, "#include \"outs.glsl\"", BODY),
				"outs.glsl", lines("layout(location = 0) out vec4 flow;",
						"layout(location = 1) out vec4 ink;")).plan();
		assertNotNull(plan);
		assertEquals(1, plan.passes().get(plan.output()).inputs().get(0)
				.source().output());
	}

	@Test
	public void aLocationBeyondThePhoneIsRefusedAtItsDeclaration() {
		var preparation = prepare("main.frag", main(
				"#pragma se input \"flow.frag\" output=ink",
				"uniform sampler2D ink;"), "flow.frag", lines(HEAD,
				"layout(location = 0) out vec4 flow;",
				"layout(location = 5) out vec4 ink;", BODY));
		var device = new FakeGlDevice();
		device.maxOutputs = 4;
		var engine = new FakeEngine(device, preparation,
				TargetFormats.of(3, ""));
		assertNull(engine.runtime);
		assertEquals(List.of("flow.frag:4: ink is at location 5, and this " +
						"device writes at most 4 outputs a pass (locations " +
						"0 to 3)"),
				engine.diagnostics.stream().map(PassOutputsTest::text)
						.toList());
	}

	@Test
	public void onlyWhatIsReadGetsATextureAndAllAreDrawnTogether() {
		var engine = engine(main(
				"#pragma se input \"flow.frag\" output=ink",
				"uniform sampler2D ink;"), FLOW);
		engine.draw(0);
		var device = engine.device;
		// Location 1 only: one texture, drawn into by the attachment 1.
		assertEquals(List.of("drawBuffers 2"), device.calls.stream()
				.filter(c -> c.startsWith("drawBuffers")).toList());
		var written = device.attachments.values().stream()
				.filter(a -> a.containsKey(1)).toList();
		assertEquals(List.of(Map.of(1, textureOf(device, 1))),
				written);
		// Main reads that texture.
		var main = engine.draws("main.frag").get(0);
		assertEquals(textureOf(device, 1),
				(int) main.units().get(engine.unit("main.frag", "ink")));
	}

	@Test
	public void bothAreDrawnIntoOneFramebufferAndKeepTheirHistoryTogether() {
		var engine = engine(main(
				"#pragma se input \"flow.frag\" output=ink",
				"uniform sampler2D ink;",
				"#pragma se input \"flow.frag\" output=flow",
				"uniform sampler2D flow;",
				"#pragma se input \"flow.frag\" frame=previous output=ink",
				"uniform sampler2D lastInk;"), FLOW);
		engine.draw(0);
		engine.draw(1);
		var device = engine.device;
		assertEquals(2, device.calls.stream()
				.filter(c -> c.equals("drawBuffers 3")).count());
		// Two framebuffers, each with both, as the history needs two.
		int both = 0;
		for (var attached : device.attachments.values()) {
			both += attached.keySet().equals(java.util.Set.of(0, 1)) ? 1 : 0;
		}
		assertEquals(2, both);
		var draws = engine.draws("main.frag");
		int ink = engine.unit("main.frag", "ink");
		int last = engine.unit("main.frag", "lastInk");
		assertNotEquals((int) draws.get(1).units().get(ink),
				(int) draws.get(1).units().get(last));
		// The frame before is what the frame now read as its own.
		assertEquals(draws.get(0).units().get(ink),
				draws.get(1).units().get(last));
	}

	@Test
	public void aPassWithOneOutVariableCostsNothingMore() {
		var engine = engine(lines(HEAD,
				"#pragma se input \"p.frag\"", "uniform sampler2D p;",
				"out vec4 c;", "void main() { c = texture(p, vec2(0.0)); }"),
				lines(HEAD, "out vec4 c;", "void main() { c = vec4(1.0); }"),
				"p.frag");
		engine.draw(0);
		assertFalse(engine.device.calls.stream()
				.anyMatch(c -> c.startsWith("drawBuffers")));
		for (var attached : engine.device.attachments.values()) {
			assertEquals(java.util.Set.of(0), attached.keySet());
		}
	}

	@Test
	public void aSelfReadingInputReadsTheOutputItNamesFromTheFrameBefore() {
		var swarm = lines(HEAD, "layout(location = 0) out vec4 place;",
				"layout(location = 1) out vec4 speed;",
				"#pragma se input self output=place frame=previous",
				"uniform sampler2D lastPlace;",
				"#pragma se input self output=speed frame=previous",
				"uniform sampler2D lastSpeed;",
				"void main() { place = texture(lastPlace, vec2(0.0));",
				"speed = texture(lastSpeed, vec2(0.0)); }");
		var engine = engine(main("#pragma se input \"move.frag\" output=place",
				"uniform sampler2D place;"), swarm, "move.frag");
		engine.draw(0);
		engine.draw(1);
		var move = engine.draws("move.frag");
		var before = attachedTo(engine, move.get(0).target());
		var now = attachedTo(engine, move.get(1).target());
		int place = engine.unit("move.frag", "lastPlace");
		int speed = engine.unit("move.frag", "lastSpeed");
		// Each reads what the variable of its name drew: not the other
		// one, and not what this frame draws.
		assertEquals(before.get(0), move.get(1).units().get(place));
		assertEquals(before.get(1), move.get(1).units().get(speed));
		assertNotEquals(now.get(0), before.get(0));
		assertNotEquals(now.get(1), before.get(1));
	}

	@Test
	public void aTargetOfOtherOutputsIsNotTheSameRun() {
		var plan = prepare("main.frag", main(
				"#pragma se input \"flow.frag\" output=ink",
				"uniform sampler2D ink;"), "flow.frag", FLOW).plan();
		var target = plan.passes().get(0).target();
		var errors = new java.util.ArrayList<ProjectDiagnostic>();
		var made = PassTarget.create(new FakeGlDevice(), target,
				new de.markusfisch.android.shadereditor.project.RenderPlan
						.Size(8, 4), 2, false, 3, 0, plan.formats(0, 3),
				TargetFormats.of(3, ""), null, errors);
		var size8 = new de.markusfisch.android.shadereditor.project
				.RenderPlan.Size(8, 4);
		assertNotNull(made);
		assertTrue(made.fits(target, size8, 2, false, 3, 0,
				plan.formats(0, 3)));
		// Reading only one of the two, or one more, is another target.
		assertFalse(made.fits(target, size8, 2, false, 2, 0,
				plan.formats(0, 2)));
		assertFalse(made.fits(target, size8, 2, false, 1, 0,
				plan.formats(0, 1)));
		// Nor one of the same outputs in another format.
		assertFalse(made.fits(target, size8, 2, false, 3, 0,
				new de.markusfisch.android.shadereditor.project.HostDirective
						.Format[]{plan.format(0, 0), de.markusfisch.android
						.shadereditor.project.HostDirective.Format.R8}));
		assertTrue(made.has(1));
		assertEquals(0, made.orFirst(0));
	}

	@Test
	public void aLocationIsANumberAsGlslWritesIt() {
		String bad = "ink: the location must be a number, as in " +
				"layout(location = 1)";
		for (String text : new String[]{"INK", "1 + 1", "0xg"}) {
			assertEquals(text, List.of("flow.frag:4: " + bad), problems(
					lines(HEAD, "layout(location = 0) out vec4 flow;",
							"layout(location = " + text + ") out vec4 ink;",
							BODY)));
		}
		// 09 looks like a number, and says why it is none to GLSL.
		for (String text : new String[]{"09", "018", "0789u"}) {
			assertEquals(text, List.of("flow.frag:4: ink: the location " +
					text + " is octal, because of its leading 0, and octal " +
					"has no 8 or 9"), problems(lines(HEAD,
					"layout(location = 0) out vec4 flow;",
					"layout(location = " + text + ") out vec4 ink;", BODY)));
		}
		// A number too large for an int is a number, and is said so.
		String large = "ink: the location is too large, write a small " +
				"number as in layout(location = 1)";
		for (String text : new String[]{"99999999999", "0xFFFFFFFFF",
				"077777777777", "4294967296u"}) {
			assertEquals(text, List.of("flow.frag:4: " + large), problems(
					lines(HEAD, "layout(location = 0) out vec4 flow;",
							"layout(location = " + text + ") out vec4 ink;",
							BODY)));
		}
		// 0x1 and 01 are one, as is 1u.
		for (String text : new String[]{"0x1", "01", "1u"}) {
			var preparation = prepare("main.frag", main(
					"#pragma se input \"flow.frag\" output=ink",
					"uniform sampler2D ink;"), "flow.frag", lines(HEAD,
					"layout(location = 0) out vec4 flow;",
					"layout(location = " + text + ") out vec4 ink;", BODY));
			assertEquals(text, List.of(), errorsOf(preparation));
			var plan = preparation.plan();
			assertEquals(text, 1, plan.passes().get(plan.output()).inputs()
					.get(0).source().output());
		}
	}

	// light is the light sensor: an out variable of that name beside the
	// uniform is said at its line, not left to the driver.
	@Test
	public void anOutVariableNamedLikeABuiltinUniformIsSaidAtItsLine() {
		assertEquals(List.of("flow.frag:4: light is an out variable and the " +
						"builtin uniform light at once: rename the out " +
						"variable"),
				problems(lines(HEAD, "uniform float light;",
						"layout(location = 0) out vec4 light;",
						"layout(location = 1) out vec4 ink;",
						"void main() { }")));
		// Nothing that built before is refused: no uniform of that name.
		assertEquals(List.of(), problems(lines(HEAD,
				"layout(location = 0) out vec4 light;",
				"layout(location = 1) out vec4 ink;", "void main() { }")));
		assertEquals(List.of(), problems(lines(HEAD, "uniform float lit;",
				"layout(location = 0) out vec4 lit;",
				"layout(location = 1) out vec4 ink;", "void main() { }")));
	}

	@Test
	public void anArrayTypeIsAnArrayWhereverTheBracketsAre() {
		assertEquals(List.of("flow.frag:4: ink is an array: write one out " +
						"variable for each output, each with its own " +
						"layout(location = n)"),
				problems(lines(HEAD, "layout(location = 0) out vec4 flow;",
						"layout(location = 1) out vec4[2] ink;", BODY)));
	}

	// Nothing that built before is refused now because of a condition:
	// what the driver says of the branch it compiles stands.
	@Test
	public void aConditionIsNotJudged() {
		assertEquals(List.of(), problems(lines(HEAD, "#ifdef X",
				"out highp vec4 flow;", "#else", "out mediump vec4 flow;",
				"#endif", "void main() { flow = vec4(1.0); }")));
		// Two names, one to a branch: both are the pass's.
		var plan = prepare("main.frag", main(
				"#pragma se input \"flow.frag\" output=b",
				"uniform sampler2D ink;"), "flow.frag", lines(HEAD,
				"#ifdef A", "out vec4 a;", "#else", "out vec4 b;", "#endif",
				"void main() { }"));
		assertEquals(List.of(), errorsOf(plan));
		// Several of a file and one more in a condition, with no layout.
		assertEquals(List.of(), problems(lines(HEAD,
				"layout(location = 0) out vec4 flow;",
				"layout(location = 1) out vec4 ink;", "#ifdef X",
				"out vec3 debug;", "#endif", BODY)));
		// One of its own and a vec3 beside it in a condition.
		assertEquals(List.of(), problems(lines(HEAD, "out vec3 color;",
				"#ifdef X", "out vec4 debug;", "#endif",
				"void main() { color = vec3(1.0); }")));
	}

	@Test
	public void anIncludeGuardAroundTheOutputsIsFine() {
		var plan = prepare("main.frag", main(
						"#pragma se input \"flow.frag\" output=ink",
						"uniform sampler2D ink;"),
				"flow.frag", lines(HEAD, "#include \"outs.glsl\"", BODY),
				"outs.glsl", lines("#ifndef OUTS", "#define OUTS",
						"layout(location = 0) out vec4 flow;",
						"layout(location = 1) out vec4 ink;", "#endif"));
		assertEquals(List.of(), errorsOf(plan));
		var built = plan.plan();
		assertEquals(1, built.passes().get(built.output()).inputs().get(0)
				.source().output());
	}

	// The shader that runs keeps all its outputs, read or not, and its
	// row says them, also when it is the only pass: that is how the
	// second one is seen.
	@Test
	public void theRunningShaderKeepsEachOfItsOutputsAndIsListed() {
		var engine = new FakeEngine(prepare("main.frag", lines(HEAD,
				"layout(location = 0) out vec4 flow;",
				"layout(location = 1) out vec4 ink;",
				"void main() { flow = vec4(1.0); ink = vec4(0.5); }")), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		engine.draw(0);
		var passes = engine.runtime.running();
		assertEquals(1, passes.rows().size());
		assertEquals(List.of("flow", "ink"), passes.rows().get(0).outputs()
				.stream().map(PassOutputs.Output::name).toList());
		// Both locations, as the mask 0b11.
		assertEquals(List.of("drawBuffers 3"), engine.device.calls.stream()
				.filter(c -> c.startsWith("drawBuffers")).distinct()
				.toList());
		int flow = presentedTexture(engine);
		engine.runtime.showOutput(1);
		engine.draw(1);
		assertNotEquals(flow, presentedTexture(engine));
	}

	// Only an output that something reads has a picture, but for the
	// running shader's: here it reads its own ink from the frame before.
	@Test
	public void theRunningShaderShowsAnotherOfItsOutputsWhenAsked() {
		var engine = new FakeEngine(prepare("main.frag", lines(HEAD,
				"layout(location = 0) out vec4 flow;",
				"layout(location = 1) out vec4 ink;",
				"#pragma se input self frame=previous output=ink",
				"uniform sampler2D lastInk;",
				"void main() { flow = vec4(1.0); " +
						"ink = texture(lastInk, vec2(0.0)); }")), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		engine.draw(0);
		int flow = presentedTexture(engine);
		engine.runtime.showOutput(1);
		engine.draw(1);
		int ink = presentedTexture(engine);
		assertNotEquals(flow, ink);
		engine.runtime.showOutput(0);
		engine.draw(2);
		assertNotEquals(ink, presentedTexture(engine));
	}

	// What a draw into the texture at location 0 drew into, by location.
	private static Map<Integer, Integer> attachedTo(FakeEngine engine,
			int first) {
		for (var attached : engine.device.attachments.values()) {
			if (attached.get(0) != null && attached.get(0) == first) {
				return attached;
			}
		}
		throw new AssertionError("nothing attached to " + first);
	}

	private static int presentedTexture(FakeEngine engine) {
		var presented = engine.presented();
		var draw = presented.get(presented.size() - 1);
		return draw.units().get(engine.stretchUnit(draw));
	}

	@Test
	public void theInspectorFindsThePictureOfTheOutputShown() {
		var inspector = new PassInspector(new FakeGlDevice());
		var a = path("a.frag");
		inspector.sources().add(a, 0, new GlTexture2D(1), 8, 8,
				de.markusfisch.android.shadereditor.project.HostDirective
						.Format.RGBA8);
		inspector.sources().add(a, 1, new GlTexture2D(2), 8, 8,
				de.markusfisch.android.shadereditor.project.HostDirective
						.Format.RGBA8);
		inspector.sources().add(path("b.frag"), 0, new GlTexture2D(3), 8, 8,
				de.markusfisch.android.shadereditor.project.HostDirective
						.Format.RGBA8);
		assertEquals(1, inspector.slotOf(a, 1));
		assertEquals(0, inspector.slotOf(a, 0));
		// An output it has no picture of: the first of the file.
		assertEquals(0, inspector.slotOf(a, 5));
		assertEquals(2, inspector.slotOf(path("b.frag"), 1));
		assertEquals(-1, inspector.slotOf(path("c.frag"), 0));
	}

	// A seed is drawn by a shader of one output, which writes attachment 0
	// alone: it is drawn into the output the pass reads of itself, through
	// a framebuffer of that texture, never into another picture.
	@Test
	public void aSeedGoesIntoTheOutputItsLineIsOf() {
		String seed = "#pragma se output initial=\"seed.frag\"";
		for (String read : new String[]{"ink", "flow"}) {
			var engine = new FakeEngine(prepare("main.frag", main(
							"#pragma se input \"flow.frag\" output=flow",
							"uniform sampler2D flow;"),
					"flow.frag", lines(HEAD,
							read.equals("flow") ? seed : "",
							"layout(location = 0) out vec4 flow;",
							read.equals("ink") ? seed : "",
							"layout(location = 1) out vec4 ink;",
							"#pragma se input self " +
									"frame=previous output=" + read,
							"uniform sampler2D last;",
							"void main() { flow = vec4(1.0); " +
									"ink = texture(last, vec2(0.0)); }"),
					"seed.frag", lines(HEAD, "out vec4 c;",
							"void main() { c = vec4(1.0); }")), 3);
			assertNotNull(engine.diagnostics.toString(), engine.runtime);
			engine.resize(8, 4);
			engine.draw(0);
			int at = read.equals("ink") ? 1 : 0;
			var seeded = engine.stretched();
			assertEquals(read, 1, seeded.size());
			// The texture it was drawn into is one the pass holds at that
			// location, and at no other.
			boolean there = false;
			for (var attached : engine.device.attachments.values()) {
				if (attached.size() > 1) {
					assertNotEquals(read, (long) attached.get(1 - at),
							(long) seeded.get(0).target());
					there |= attached.get(at) == seeded.get(0).target();
				}
			}
			// Reading flow alone, nothing holds ink: the pass is as one
			// with a single output and seeds as it always did.
			assertTrue(read, there || read.equals("flow"));
			// No draw buffers set for it: one framebuffer of one texture.
			assertFalse(engine.device.calls.contains("drawBuffers 1"));
		}
	}

	// Only what is read with a mipmap filter costs mipmaps.
	@Test
	public void onlyTheOutputReadWithMipmapsMakesThem() {
		var engine = engine(main(
				"#pragma se input \"flow.frag\" mipmap=linear output=ink",
				"uniform sampler2D ink;",
				"#pragma se input \"flow.frag\" output=flow",
				"uniform sampler2D flow;"), FLOW);
		engine.draw(0);
		var made = engine.device.calls.stream()
				.filter(c -> c.startsWith("mipmap ")).distinct().toList();
		assertEquals(made.toString(), 1, made.size());
		assertEquals("mipmap " + textureOf(engine.device, 1), made.get(0));
	}

	private static int textureOf(FakeGlDevice device, int at) {
		for (var attached : device.attachments.values()) {
			if (attached.containsKey(at)) {
				return attached.get(at);
			}
		}
		throw new AssertionError("nothing drawn at " + at);
	}

	private static FakeEngine engine(String main, String flow) {
		return engine(main, flow, "flow.frag");
	}

	private static FakeEngine engine(String main, String pass, String name) {
		var engine = new FakeEngine(prepare("main.frag", main, name, pass),
				3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		return engine;
	}

	// The errors of main.frag reading flow.frag, or of a project of
	// main.frag alone with the line, as file:line: message.
	private static List<String> errors(String option, String flow) {
		var input = option == null
				? "#pragma se input \"flow.frag\""
				: "#pragma se input \"flow.frag\" " + option;
		return errorsOf(prepare("main.frag", main(input,
				"uniform sampler2D ink;"), "flow.frag", flow));
	}

	private static List<String> errors2(String input) {
		return errorsOf(prepare("main.frag", main(input,
				"uniform sampler2D ink;")));
	}

	// Those flow.frag itself has.
	private static List<String> problems(String flow) {
		return errors(null, flow).stream()
				.filter(error -> error.startsWith("flow.frag:")).toList();
	}

	private static List<String> errorsOf(Preparation preparation) {
		return preparation.diagnostics().stream()
				.filter(d -> d.severity() ==
						ProjectDiagnostic.Severity.ERROR)
				.map(PassOutputsTest::text).toList();
	}

	private static String text(ProjectDiagnostic d) {
		return d.file() + ":" + d.line() + ": " + d.message();
	}
}
