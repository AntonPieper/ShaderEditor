package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;

// What the names of ListWords say without a line, and what lines say of them
// now (SPEC 3.2).
public class ListNamesTest {
	private static Preparation prepare(String... pathsAndTexts) {
		var files = new HashMap<ProjectPath, ProjectFiles.Content>();
		for (int i = 0; i < pathsAndTexts.length; i += 2) {
			files.put(ProjectPath.parse(pathsAndTexts[i]).value(),
					new ProjectFiles.Content(pathsAndTexts[i + 1]
							.getBytes(StandardCharsets.UTF_8), "r" + i));
		}
		return Preparation.prepare(files::get,
				ProjectPath.parse("main.frag").value(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
	}

	private static String shader(String... declarations) {
		return String.join("\n", declarations) +
				"\nvoid main() { gl_FragColor = vec4(0.0); }\n";
	}

	private static List<String> said(Preparation preparation) {
		return preparation.diagnostics().stream()
				.map(d -> d.file() + ":" + d.line() + " " + d.message())
				.toList();
	}

	private static List<String> asked(Preparation preparation) {
		return preparation.plan().programs().get(0).asks().stream()
				.map(a -> a.what() + "[" + a.rows() + "]").toList();
	}

	private static List<String> read(Preparation preparation) {
		return preparation.plan().passes().get(0).inputs().stream()
				.map(i -> i.uniform() + " " + i.source().word()).toList();
	}

	@Test
	public void everyNameAsksWithoutALine() {
		for (String name : ListWords.LISTS) {
			var one = prepare("main.frag", shader("uniform vec4 " + name +
					"[8];", "uniform int " + name + "Count;"));
			assertEquals(List.of(), said(one));
			assertEquals(List.of(name + "[8]"), asked(one));
		}
		for (String name : ListWords.SAMPLES) {
			var one = prepare("main.frag", "#pragma se sound \"s.frag\"\n" +
					shader("uniform highp sampler2D " + name + ";"),
					"s.frag", shader());
			assertEquals(List.of(name + " " + name), read(one));
		}
	}

	@Test
	public void theOldAndPlainNamesAreTheShadersOwn() {
		var own = prepare("main.frag", shader(
				"uniform sampler2D microphone;",
				"uniform sampler2D playback;", "uniform sampler2D sound;",
				"uniform vec4 touches[4];", "uniform vec4 gyroscope[4];",
				"uniform vec3 gravity;", "uniform vec4 rawSomething[2];"));
		assertEquals(List.of(), said(own));
		assertEquals(List.of(), asked(own));
		assertEquals(List.of(), read(own));
	}

	@Test
	public void anotherTypeIsSaidAtItsLine() {
		assertEquals(List.of("main.frag:2 rawLight is the engine's: write " +
				"it as uniform vec4 rawLight[32]"), said(prepare("main.frag",
				shader("precision mediump float;",
						"uniform float rawLight;"))));
		assertEquals(List.of("main.frag:1 rawMicrophone is the engine's: " +
				"write it as uniform highp sampler2D rawMicrophone"),
				said(prepare("main.frag", shader(
						"uniform samplerCube rawMicrophone;"))));
		// What a condition keeps out is not judged.
		assertEquals(List.of(), said(prepare("main.frag", shader("#ifdef X",
				"uniform float rawLight;", "#endif"))));
	}

	@Test
	public void twoSizesOfOneListAreSaidAtTheSecond() {
		var two = prepare("main.frag", shader("#include \"a.glsl\"",
				"uniform vec4 rawTouches[16];"),
				"a.glsl", "uniform vec4 rawTouches[32];\n");
		assertEquals(List.of("main.frag:2 rawTouches[16] here and " +
				"rawTouches[32] at a.glsl:1: one shader has one rawTouches, " +
				"remove one of them"), said(two));
	}

	@Test
	public void anOldLineGetsOneErrorWithTheNewForm() {
		for (String[] old : new String[][]{
				{"touches", "vec4 v[8]", "touches is rawTouches now: write " +
						"uniform vec4 rawTouches[32]; a line is only for an " +
						"option, #pragma se input rawTouches"},
				{"microphone", "sampler2D s", "microphone is rawMicrophone " +
						"now: write uniform highp sampler2D rawMicrophone; a " +
						"line is only for an option, #pragma se input " +
						"rawMicrophone"},
				{"rawTouches", "vec4 v[8]", "The touches need no line"},
				{"rawSound", "sampler2D s", "rawSound needs no line"},
				{"android.sensor.gyroscope", "vec4 v[8]",
						"a sensor needs no line"},
				{"rawLight", "vec4 v[8]", "a sensor needs no line"}}) {
			var one = prepare("main.frag", shader("#pragma se input " + old[0],
					"uniform " + old[1] + ";"));
			assertEquals(said(one).toString(), 1, said(one).size());
			assertTrue(said(one).get(0), said(one).get(0).contains(old[2]));
		}
	}

	@Test
	public void aLineWithAnOptionStaysUnderAnyName() {
		var pen = prepare("main.frag", shader(
				"#pragma se input rawTouches axes=pressure,tilt",
				"uniform vec4 pen[8];", "uniform vec4 rawTouches[8];"));
		assertEquals(List.of(), said(pen));
		assertEquals(List.of("rawTouches[8]", "rawTouches[8]"), asked(pen));
		var smooth = prepare("main.frag", shader(
				"#pragma se input rawMicrophone filter=linear",
				"uniform sampler2D rawMicrophone;"));
		assertEquals(List.of(), said(smooth));
		assertEquals(List.of("rawMicrophone rawMicrophone"), read(smooth));
	}
}
