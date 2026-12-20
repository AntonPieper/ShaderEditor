package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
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
				"#pragma se input \"flow.frag\"",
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
	public void withoutOutputTheOneAtLocation0IsRead() {
		var only1 = lines(HEAD, "layout(location = 1) out vec4 ink;",
				"void main() { ink = vec4(1.0); }");
		assertEquals(List.of("main.frag:3: flow.frag writes nothing at " +
						"location 0, which a read without output= takes; " +
						"name one with output=: ink"),
				errors(null, only1));
		// One out variable with no layout is at 0, as it always was.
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
		assertEquals(List.of("flow.frag:4: ink is a int: an output is " +
						"drawn into a texture of four numbers, write out " +
						"vec4 ink;"),
				problems(lines(HEAD, "layout(location = 0) out vec4 flow;",
						"layout(location = 1) out int ink;", BODY)));
		assertEquals(List.of("flow.frag:5: ink is declared inside #if: the " +
						"outputs of a pass must not depend on a condition"),
				problems(lines(HEAD, "layout(location = 0) out vec4 flow;",
						"#ifdef TWO", "layout(location = 1) out vec4 ink;",
						"#endif", BODY)));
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
		assertEquals(List.of(Map.of(1, textureOf(device, "flow.frag", 1))),
				written);
		// Main reads that texture.
		var main = engine.draws("main.frag").get(0);
		assertEquals(textureOf(device, "flow.frag", 1),
				(int) main.units().get(engine.unit("main.frag", "ink")));
	}

	@Test
	public void bothAreDrawnIntoOneFramebufferAndKeepTheirHistoryTogether() {
		var engine = engine(main(
				"#pragma se input \"flow.frag\" output=ink",
				"uniform sampler2D ink;",
				"#pragma se input \"flow.frag\"",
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
	public void aSelfReadingInputReadsTheOthersToo() {
		var swarm = lines(HEAD, "layout(location = 0) out vec4 place;",
				"layout(location = 1) out vec4 speed;",
				"#pragma se input \"move.frag\" output=place frame=previous",
				"uniform sampler2D lastPlace;",
				"#pragma se input \"move.frag\" output=speed frame=previous",
				"uniform sampler2D lastSpeed;",
				"void main() { place = texture(lastPlace, vec2(0.0));",
				"speed = texture(lastSpeed, vec2(0.0)); }");
		var engine = engine(main("#pragma se input \"move.frag\"",
				"uniform sampler2D place;"), swarm, "move.frag");
		engine.draw(0);
		engine.draw(1);
		var move = engine.draws("move.frag");
		int place = engine.unit("move.frag", "lastPlace");
		int speed = engine.unit("move.frag", "lastSpeed");
		// What each read is what the same variable drew the frame before.
		assertEquals(move.get(0).target() == 0, false);
		assertNotEquals(move.get(1).units().get(place),
				move.get(1).units().get(speed));
		assertNotEquals(move.get(1).target(),
				(int) move.get(1).units().get(place));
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
						.Size(8, 4), 2, 3, false,
				TargetFormats.of(3, ""), errors);
		var size8 = new de.markusfisch.android.shadereditor.project
				.RenderPlan.Size(8, 4);
		assertNotNull(made);
		assertTrue(made.fits(target, size8, 2, 3, false));
		// Reading only one of the two, or one more, is another target.
		assertFalse(made.fits(target, size8, 2, 2, false));
		assertFalse(made.fits(target, size8, 2, 1, false));
		assertTrue(made.has(1));
		assertEquals(0, made.orFirst(0));
	}

	private static int textureOf(FakeGlDevice device, String file, int at) {
		for (var attached : device.attachments.values()) {
			if (attached.containsKey(at)) {
				return attached.get(at);
			}
		}
		throw new AssertionError(file);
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

	private static List<String> problems(String flow) {
		return errorsOf(prepare("main.frag", main(
				"#pragma se input \"flow.frag\"", "uniform sampler2D ink;"),
				"flow.frag", flow));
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
