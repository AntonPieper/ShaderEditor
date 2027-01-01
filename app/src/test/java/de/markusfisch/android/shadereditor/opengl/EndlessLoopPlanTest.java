package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.SourceMap;

// A loop that never ends is told at its line and no driver gets its text.
public class EndlessLoopPlanTest {
	private static final String LOOP =
			"for (int i = 0; i < 9; i = i) { gl_FragColor.x += 1.; }";
	private static final String MAIN = "void main() {}";

	// The errors of a preparation, as file:line, none of it planned.
	private static String refused(String... pathsAndTexts) {
		Preparation preparation = prepare(pathsAndTexts);
		assertNull(preparation.plan());
		var places = new ArrayList<String>();
		for (ProjectDiagnostic told : preparation.diagnostics()) {
			assertEquals("This loop never ends, so nothing runs: its " +
					"condition has to become false, or a break has to " +
					"leave it", told.message());
			places.add(told.file() + ":" + told.line());
		}
		return String.join(" ", places);
	}

	@Test
	public void itIsToldWhereItIsWritten() {
		String main = lines("void main() {", LOOP, "}");
		assertEquals("main.frag:2", refused("main.frag", main));
		assertEquals("main.frag:3", refused("main.frag",
				lines("#version 100", "void main() {", LOOP, "}")));
		String reads = lines("#pragma se input \"a.frag\"",
				"uniform sampler2D a;", MAIN);
		assertEquals("a.frag:2", refused("main.frag", reads,
				"a.frag", main));
		assertEquals("Song.frag:2", refused("main.frag",
				lines("#pragma se sound \"Song.frag\"", MAIN),
				"Song.frag", main));
		assertEquals("main.vert:3", refused("main.frag", MAIN + "\n",
				"main.vert", lines("#pragma se draw points vertices=9 blend=add",
						"void main() {",
						"while (true) { gl_Position.x += 1.; }", "}")));
		assertEquals("w.glsl:2", refused("main.frag",
				lines("#include \"w.glsl\"", "void main() { w(); }"),
				"w.glsl", lines("void w() {", LOOP, "}")));
	}

	// Both passes read it, and the line is told once.
	@Test
	public void anIncludeOfTwoPassesIsToldOnce() {
		String uses = lines("#include \"w.glsl\"", "void main() { w(); }");
		assertEquals("w.glsl:2", refused("main.frag",
				lines("#pragma se input \"a.frag\"", "uniform sampler2D a;") + uses,
				"a.frag", uses, "w.glsl", lines("void w() {", LOOP, "}")));
	}

	@Test
	public void noDriverGetsItsText() {
		List<String> handed = new ArrayList<>();
		var engine = new ShaderEngine(UniformSourcesTest.HOST,
				new FakeGlDevice() {
					@NonNull
					@Override
					Started startProgram(@NonNull String vertex,
							@Nullable SourceMap vertexMap,
							@NonNull String fragment,
							@Nullable SourceMap fragmentMap) {
						handed.add(fragment);
						return super.startProgram(vertex, vertexMap, fragment,
								fragmentMap);
					}
				});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		for (String step : new String[]{"i++", "i = i", "++i"}) {
			engine.setPlan(prepare("main.frag", lines("void main() {",
					"for (int i = 0; i < 9; " + step + ") {}", "}")), 1f,
					"main.frag", null);
			engine.drawFrame();
		}
		assertEquals(2, handed.stream().filter(text ->
				text.contains("int i")).count());
		for (String text : handed) {
			assertFalse(text, text.contains("i = i"));
		}
	}
}
