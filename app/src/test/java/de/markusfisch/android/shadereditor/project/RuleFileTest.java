package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;

// A rule file, X.vert without X.frag that writes a struct: what the plan
// holds of it and its readers, and what is wrong with either.
public class RuleFileTest {
	private static final String HERO = "struct Hero { vec2 at; int jumps; };\n";
	private static final String RULE = lines("#version 300 es",
			"#include \"hero.glsl\"",
			"#pragma se input self frame=previous",
			"uniform Before { Hero was; };",
			"out Hero hero;",
			"void main() { hero = was; hero.jumps++; }");
	private static final String READER = reader("#pragma se input \"hero.vert\"",
			"uniform Now { Hero hero; };");

	@Test
	public void aRuleIsAPassThatRunsBeforeItsReaders() {
		Preparation preparation = prepare(RULE, READER);
		assertEquals(List.of(), messages(preparation));
		RenderPlan plan = preparation.plan();
		RenderPlan.Program rule = plan.programs().get(0);
		assertTrue(rule.isRule());
		assertFalse(plan.programs().get(1).isRule());
		assertEquals(path("hero.vert"), rule.vertex().file());
		RenderPlan.Pass pass = plan.passes().get(0);
		assertTrue(pass.history());
		assertEquals(HostDirective.Format.RGBA32UI, plan.format(0, 0));
		RenderPlan.Input was = pass.inputs().get(0);
		assertEquals("was", was.uniform());
		assertEquals(TextureKind.VALUES, was.texture());
		assertEquals(Frame.PREVIOUS, was.frame());
		RenderPlan.Input now = plan.passes().get(1).inputs().get(0);
		assertEquals(0, now.source().pass());
		assertEquals(Frame.CURRENT, now.frame());
	}

	@Test
	public void aBlockMayStandOnSeveralLines() {
		assertEquals(List.of(), messages(prepare(RULE, reader(
				"#pragma se input \"hero.vert\" // the hero",
				"uniform Now // of this frame", "{", "\tHero hero;", "};"))));
	}

	@Test
	public void aRuleHasItsPaceAndNoSize() {
		RenderPlan plan = prepare(RULE.replace("es\n",
				"es\n#pragma se pass fps=30\n"), READER).plan();
		assertEquals(30, plan.passes().get(0).target().fps());
		assertEquals(List.of("hero.vert:2 A rule file draws nothing, only " +
				"fps= and steps= apply to it; remove the rest"),
				messages(prepare(RULE.replace("es\n",
						"es\n#pragma se pass size=20x1\n"), READER)));
	}

	@Test
	public void whatIsWrongWithAReaderIsSaidAtItsLine() {
		assertEquals(List.of("main.frag:4 hero.vert is a rule file, read " +
				"what it writes as uniform Now { Hero hero; };"),
				messages(prepare(RULE, reader("#pragma se input \"hero.vert\"",
						"uniform sampler2D hero;"))));
		assertEquals(List.of("main.frag:4 Say which rule file writes hero: " +
				"#pragma se input \"hero.vert\""), messages(prepare(RULE,
				reader("#pragma se input filter=linear", "uniform Now { Hero hero; };"))));
		assertEquals(List.of("main.frag:4 What a rule file writes is read " +
				"as it is, only frame=previous applies to it; remove the rest"),
				messages(prepare(RULE, reader(
						"#pragma se input \"hero.vert\" filter=linear",
						"uniform Now { Hero hero; };"))));
		assertEquals(List.of("main.frag:4 A block that is an input holds " +
				"what one rule file writes and nothing else, write it as: " +
				"uniform Now { Hero hero; };"), messages(prepare(RULE, reader(
				"#pragma se input \"hero.vert\"",
				"uniform Now { Hero hero; float more; };"))));
		assertEquals(List.of("main.frag:4 self is what the run just before " +
				"drew in this frame, and this pass runs once: write self " +
				"frame=previous"), messages(prepare(RULE, reader(
				"#pragma se input self", "uniform Now { Hero hero; };"))));
	}

	@Test
	public void whatIsWrongWithARuleIsSaidAtItsLine() {
		assertEquals(List.of("hero.vert:6 A rule file runs once, not for " +
				"each vertex; remove gl_VertexID"), messages(prepare(
				RULE.replace("hero.jumps++", "hero.jumps += gl_VertexID"),
				READER)));
		assertEquals(List.of("hero.vert:6 A rule file writes one struct: " +
				"declare it once, outside #if, as in out Hero hero;"),
				messages(prepare(RULE.replace("out Hero hero;",
						"#if 1\nout Hero hero;\n#endif"), READER)));
		String none = " hero.vert writes no struct, declare one there as " +
				"in out Hero hero;";
		assertEquals(List.of("hero.vert:3" + none, "main.frag:4" + none),
				messages(prepare(
				RULE.replace("out Hero hero;", "out vec4 hero;"), READER)));
	}

	@Test
	public void aRuleIsNotRunAndNothingStartsAsIt() {
		MemoryProjectFiles files = files(RULE, READER);
		assertEquals(List.of("hero.vert:0 is a rule file and draws nothing; " +
				"run the shader that reads it"), messages(Preparation.prepare(
				files, path("hero.vert"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL)));
		assertEquals(List.of("main.frag:4 hero.vert is a rule file and draws " +
				"nothing to start as"), messages(prepare(RULE, reader(
				"#pragma se output initial=\"hero.vert\""))));
	}

	// With the fragment shader beside it, it is what draws that pass.
	@Test
	public void aVertexShaderOfAPassIsNoRule() {
		MemoryProjectFiles files = files(RULE, READER)
				.put("hero.frag", READER);
		assertTrue(messages(Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL)).toString(),
				messages(Preparation.prepare(files, path("main.frag"),
						ProjectLimits.DEFAULT, BuiltinNames.ALL)).toString()
						.contains("does not say what it draws"));
	}

	private static String reader(String... input) {
		return lines("#version 300 es", "precision highp float;",
				"#include \"hero.glsl\"") + lines(input) +
				lines("out vec4 c;", "void main() { c = vec4(1.0); }");
	}

	private static MemoryProjectFiles files(String rule, String reader) {
		return new MemoryProjectFiles().put("hero.glsl", HERO)
				.put("hero.vert", rule).put("main.frag", reader);
	}

	private static Preparation prepare(String rule, String reader) {
		return Preparation.prepare(files(rule, reader), path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
	}

	private static List<String> messages(Preparation preparation) {
		List<String> messages = new ArrayList<>();
		for (ProjectDiagnostic d : preparation.diagnostics()) {
			messages.add(d.file() + ":" + d.line() + " " + d.message());
		}
		return messages;
	}

	private static String lines(String... lines) {
		return String.join("\n", lines) + "\n";
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
