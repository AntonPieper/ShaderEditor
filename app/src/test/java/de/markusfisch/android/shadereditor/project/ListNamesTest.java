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

	// A released shader may have them; GL says whether it reads them
	// (UnmetNamesTest).
	@Test
	public void anotherTypeIsNoError() {
		for (String type : new String[]{"float ", "int ", "vec4 ", "vec3 ",
				"sampler2D "}) {
			for (String name : ListWords.LISTS) {
				var own = prepare("main.frag", shader("uniform " + type +
						name + ";"));
				assertEquals(List.of(), said(own));
				assertEquals(List.of(), asked(own));
			}
		}
		for (String declared : new String[]{"float N", "vec4 N[4]",
				"samplerCube N", "sampler2D N[2]"}) {
			for (String name : ListWords.SAMPLES) {
				var own = prepare("main.frag", shader("uniform " +
						declared.replace("N", name) + ";"));
				assertEquals(List.of(), said(own));
				assertEquals(List.of(), read(own));
			}
		}
	}

	@Test
	public void onlyAUniformAsks() {
		var own = prepare("main.frag", shader("// uniform vec4 rawLight[2];",
				"struct S { vec4 rawLight[2]; };",
				"uniform S s;", "vec4 rawTouches[2];",
				"float f(vec4 rawGyroscope[2]) { return 1.0; }",
				"uniform vec4 myrawLight[2], rawLights[2];"));
		assertEquals(List.of(), said(own));
		assertEquals(List.of(), asked(own));
	}

	@Test
	public void everyWayToDeclareAsks() {
		var many = prepare("main.frag", shader("#define N 8",
				"uniform highp vec4 a, rawTouches[1], rawLight [ N ],",
				"	rawPressure[33];",
				"uniform vec4[5] rawMagnetic;",
				"uniform highp sampler2D b, rawMicrophone;"));
		assertEquals(List.of("rawTouches[1]", "rawLight[-1]",
				"rawPressure[33]", "rawMagnetic[5]"), asked(many));
		assertEquals(List.of("rawMicrophone rawMicrophone"), read(many));
		assertEquals(3, many.plan().programs().get(0).asks().get(2).line());
	}

	@Test
	public void twoSizesOfOneListAreSaidAtTheSecond() {
		for (String first : new String[]{"uniform vec4 rawTouches[32];\n",
				"uniform vec4\nrawTouches[32];\n"}) {
			var two = prepare("main.frag", shader("#include \"a.glsl\"",
					"uniform vec4 rawTouches[16];"), "a.glsl", first);
			int line = first.split("\n").length;
			assertEquals(List.of("main.frag:2 rawTouches[16] here and " +
					"rawTouches[32] at a.glsl:" + line + ": one shader has " +
					"one rawTouches, remove one of them"), said(two));
		}
		// A macro may be the same number: the driver knows.
		assertEquals(List.of(), said(prepare("main.frag", shader(
				"#define N 16", "uniform vec4 rawTouches[16];",
				"uniform vec4 rawTouches[N];"))));
	}

	@Test
	public void aFileWithoutItsQuotesIsNoSensor() {
		var said = said(prepare("main.frag", shader(
				"#pragma se input noise.png", "uniform sampler2D noise;")));
		assertEquals(1, said.size());
		assertTrue(said.get(0), !said.get(0).contains("sensor"));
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
