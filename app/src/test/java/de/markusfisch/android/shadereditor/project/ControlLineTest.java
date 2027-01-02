package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.project.Control.Kind;

/** SPEC 3.3: the line that makes a constant a control, read and checked. */
public class ControlLineTest {
	private static final String MAIN = "void main() {}\n";

	@Test
	public void listsControlsInTheOrderOfTheTextWithWhatTheyHold() {
		List<Control> controls = controls(
				"#pragma se control min=0 max=1",
				"const float DROPS = 0.5; // how much rain there is",
				"#pragma se control choices=\"Street, Neon, Harbour\"",
				"const int LIGHTS = 2;",
				"#pragma se control \"Mist colour\"",
				"const highp vec3 MIST = vec3(0.48, 0.60, 0.80);",
				"#pragma se control min=0 max=2",
				"uniform float time;",
				"#pragma se control min=-3 max=3",
				"const int LEVEL = -1;",
				MAIN);
		assertEquals(List.of("DROPS", "LIGHTS", "MIST", "time", "LEVEL"),
				controls.stream().map(Control::constant)
						.collect(Collectors.toList()));
		assertEquals(List.of("Drops", "Lights", "Mist colour", "Speed",
						"Level"),
				controls.stream().map(Control::name)
						.collect(Collectors.toList()));
		assertEquals(List.of(Kind.FLOAT, Kind.CHOICE, Kind.COLOUR,
						Kind.SPEED, Kind.INT),
				controls.stream().map(Control::kind)
						.collect(Collectors.toList()));
		Control drops = controls.get(0);
		assertEquals(path("main.frag"), drops.file());
		assertEquals(2, drops.line());
		assertEquals(0, drops.min(), 0);
		assertEquals(1, drops.max(), 0);
		assertEquals(Control.Value.of(0.5), drops.author());
		assertEquals(List.of("Street", "Neon", "Harbour"),
				controls.get(1).choices());
		assertEquals(0, controls.get(1).min(), 0);
		assertEquals(2, controls.get(1).max(), 0);
		assertEquals(Control.Value.of(2.0), controls.get(1).author());
		assertEquals(Control.Value.of(0.48, 0.60, 0.80), controls.get(2).author());
		assertEquals(Control.Value.of(1.0), controls.get(3).author());
		assertEquals(Control.Value.of(-1.0), controls.get(4).author());
	}

	@Test
	public void saysWhereTheDeclarationAndItsValueStandInTheLine() {
		String line = "const mediump float GLOW_SIZE = .5f; // note";
		Control control = controls("#pragma se control min=0 max=1", line,
				MAIN).get(0);
		assertEquals("Glow size", control.name());
		assertEquals("const mediump float GLOW_SIZE = .5f;", line.substring(
				control.statement().start(), control.statement().end()));
		assertEquals(".5f", line.substring(control.value().start(),
				control.value().end()));
	}

	@Test
	public void readsTheNumbersAsGlslWritesThem() {
		assertEquals(1.0, floatValue("1."), 0);
		assertEquals(0.5, floatValue(".5"), 0);
		assertEquals(0.001, floatValue("1e-3"), 0);
		assertEquals(0.5, floatValue("0.5f"), 0);
		assertEquals(-2.0, floatValue("-2.0"), 0);
		assertEquals(-2.0, floatValue("- 2.0"), 0);
		assertEquals(3.0, floatValue("3E0"), 0);
		assertEquals(Control.Value.of(0.5, 0.5, 0.5), controls(
				"#pragma se control", "const vec3 C = vec3(0.5);",
				MAIN).get(0).author());
		assertEquals(Control.Value.of(1.0, 0.0, 0.25), controls(
				"#pragma se control", "const vec3 C = vec3(1, 0., .25f);",
				MAIN).get(0).author());
	}

	@Test
	public void saysWhatToWriteForANumberItDoesNotTake() {
		assertFloatValueError("1", "with a point");
		assertFloatValueError("0.5 * 2.0", "with a point");
		assertFloatValueError("1e", "with a point");
		assertFloatValueError("1f", "with a point");
		assertFloatValueError("+0.5", "with a point");
		assertFloatValueError("0x1", "with a point");
		assertFloatValueError("1e99", "is too large");
		assertFloatValueError("1e999", "with a point");
		assertError(lines("#pragma se control min=0 max=9",
						"const int N = 0x2;", MAIN),
				2, "whole number in decimal");
		assertError(lines("#pragma se control min=0 max=9",
						"const int N = 010;", MAIN),
				2, "whole number in decimal");
		assertError(lines("#pragma se control min=0 max=9",
						"const int N = 2.0;", MAIN),
				2, "whole number in decimal");
		assertError(lines("#pragma se control min=0 max=9",
						"const int N = 3u;", MAIN),
				2, "whole number in decimal");
		assertError(lines("#pragma se control min=0 max=9",
						"const int N = 99999999999;", MAIN),
				2, "does not fit an int");
		assertError(lines("#pragma se control",
						"const vec3 C = vec3(0.1, 0.2);", MAIN),
				2, "vec3(r, g, b)");
		assertError(lines("#pragma se control",
						"const vec3 C = vec3(0.1, x, 0.3);", MAIN),
				2, "'x' is no number");
		assertError(lines("#pragma se control min=1x max=2",
						"const float C = 1.0;", MAIN),
				1, "Invalid min=1x");
		assertError(lines("#pragma se control min=0f max=2",
						"const float C = 1.0;", MAIN),
				1, "Invalid min=0f");
	}

	@Test
	public void checksTheRangeAndTheAuthorsValueInIt() {
		assertError(lines("#pragma se control min=1 max=0",
				"const float C = 0.5;", MAIN), 1, "must be below max=0");
		assertError(lines("#pragma se control min=1 max=1",
				"const float C = 1.0;", MAIN), 1, "must be below max=1");
		assertError(lines("#pragma se control min=0 max=1",
				"const float C = 1.5;", MAIN), 2, "outside the range");
		assertError(lines("#pragma se control min=0 max=1",
				"const float C = -0.1;", MAIN), 2, "outside the range");
		assertError(lines("#pragma se control min=0 max=4",
				"const int C = 5;", MAIN), 2, "outside the range");
		assertError(lines("#pragma se control min=0.5 max=4",
				"const int C = 1;", MAIN), 1, "whole numbers");
		assertError(lines("#pragma se control choices=\"A, B\"",
				"const int C = 2;", MAIN), 2, "is no choice");
		assertError(lines("#pragma se control choices=\"A, B\"",
				"const int C = -1;", MAIN), 2, "is no choice");
		assertError(lines("#pragma se control",
				"const vec3 C = vec3(0.5, 1.2, 0.5);", MAIN),
				2, "0 to 1, not 1.2");
		assertError(lines("#pragma se control",
				"const vec3 C = vec3(-0.1);", MAIN), 2, "0 to 1, not -0.1");
		assertError(lines("#pragma se control min=0 max=1e39",
				"const float C = 1.0;", MAIN), 1, "must fit a float");
		// The ends of the range are inside it.
		assertEquals(Control.Value.of(1.0), controls("#pragma se control min=0 max=1",
				"const float C = 1.0;", MAIN).get(0).author());
		assertEquals(Control.Value.of(0.0), controls("#pragma se control min=0 max=1",
				"const float C = 0.;", MAIN).get(0).author());
	}

	@Test
	public void asksForWhatTheKindNeeds() {
		assertError(lines("#pragma se control", "const float C = 0.5;", MAIN),
				1, "needs min= and max=");
		assertError(lines("#pragma se control min=0",
				"const float C = 0.5;", MAIN), 1, "needs min= and max=");
		assertError(lines("#pragma se control", "const int C = 1;", MAIN),
				1, "min= and max= or choices=");
		assertError(lines("#pragma se control min=0 max=1",
				"const vec3 C = vec3(0.5);", MAIN), 1, "takes no min=");
		assertError(lines("#pragma se control choices=\"A, B\"",
				"const vec3 C = vec3(0.5);", MAIN), 1, "takes no min=");
		assertError(lines("#pragma se control choices=\"A, B\"",
				"const float C = 0.5;", MAIN), 1, "applies to an int");
		assertError(lines("#pragma se control choices=\"A, B\" min=0 max=1",
				"const int C = 1;", MAIN), 1, "either choices=");
		assertError(lines("#pragma se control choices=\"A, A\"",
				"const int C = 1;", MAIN), 1, "there twice");
		assertError(lines("#pragma se control choices=\"A, , B\"",
				"const int C = 1;", MAIN), 1, "Each choice");
		assertError(lines("#pragma se control choices=\"A\"",
				"const int C = 0;", MAIN), 1, "at least two");
		assertError(lines("#pragma se control choices=A,B",
				"const int C = 0;", MAIN), 1, "double quotes");
		assertError(lines("#pragma se control max=1 min=0 min=0",
				"const float C = 0.5;", MAIN), 1, "Repeated key min");
		assertError(lines("#pragma se control step=1",
				"const float C = 0.5;", MAIN), 1, "Unknown key 'step'");
		assertError(lines("#pragma se control min=0 \"Name\" max=1",
				"const float C = 0.5;", MAIN), 1, "name must come right");
	}

	@Test
	public void namesAreOneToFortyCharacters() {
		String forty = "x".repeat(40);
		assertEquals(forty, controls("#pragma se control \"" + forty + "\"",
				"const vec3 C = vec3(0.5);", MAIN).get(0).name());
		assertEquals("Größe ✓", controls("#pragma se control \"Größe ✓\"",
				"const vec3 C = vec3(0.5);", MAIN).get(0).name());
		assertError(lines("#pragma se control \"" + forty + "x\"",
				"const vec3 C = vec3(0.5);", MAIN), 1, "1 to 40 characters");
		assertError(lines("#pragma se control \"\"",
				"const vec3 C = vec3(0.5);", MAIN), 1, "1 to 40 characters");
		assertError(lines("#pragma se control \"  \"",
				"const vec3 C = vec3(0.5);", MAIN), 1, "1 to 40 characters");
		assertError(lines("#pragma se control \"Gl\"ow",
				"const vec3 C = vec3(0.5);", MAIN), 1, "Invalid name");
		assertError(lines("#pragma se control \"Glow",
				"const vec3 C = vec3(0.5);", MAIN), 1, "no closing quote");
	}

	@Test
	public void makesAnyUnderscoredConstantNameReadable() {
		assertEquals("Glow size", Control.nameOf("GLOW_SIZE"));
		assertEquals("Drops", Control.nameOf("DROPS"));
		assertEquals("X", Control.nameOf("_X_"));
		assertEquals("A b", Control.nameOf("a__b"));
		assertEquals("_", Control.nameOf("_"));
	}

	@Test
	public void theSpeedIsTheUniformTimeWithARangeThatHoldsOne() {
		assertError(lines("#pragma se control", "uniform float time;", MAIN),
				1, "time needs min= and max=");
		assertError(lines("#pragma se control min=-1 max=2",
				"uniform float time;", MAIN), 1, "at least 0");
		assertError(lines("#pragma se control min=1.5 max=2",
				"uniform float time;", MAIN), 1, "must include 1");
		assertError(lines("#pragma se control min=0 max=0.5",
				"uniform float time;", MAIN), 1, "must include 1");
		assertError(lines("#pragma se control choices=\"A, B\" min=0 max=2",
				"uniform float time;", MAIN), 1, "does not apply to time");
		assertError(lines("#pragma se control min=0 max=2",
				"uniform float resolution;", MAIN), 2,
				"Only uniform float time");
		Control speed = controls("#pragma se control \"Pace\" min=0 max=1",
				"uniform highp float time;", MAIN).get(0);
		assertEquals("Pace", speed.name());
		assertNull(speed.statement());
		assertEquals(1, speed.max(), 0);
		// Once in a shader, with every pass and include counted.
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"b.frag\"", "uniform sampler2D b;",
						"#pragma se control min=0 max=2",
						"uniform float time;", MAIN))
				.put("b.frag", lines("#pragma se control min=0 max=3",
						"uniform float time;", MAIN));
		Preparation prepared = prepare(files);
		assertNull(prepared.plan());
		assertEquals("b.frag:2: time is a control already, in main.frag:4" +
						"; the speed is set once in a shader",
				onlyError(prepared));
	}

	@Test
	public void aDeclarationIsOneLineAloneAndFollowsItsPragma() {
		assertError(lines("#pragma se control min=0 max=1",
				"float C = 0.5;", MAIN), 2, "const float");
		assertError(lines("#pragma se control min=0 max=1",
				"const float C = 0.5, D = 1.0;", MAIN), 2,
				"not '0.5, D = 1.0'");
		assertError(lines("#pragma se control min=0 max=1",
				"const float C = 0.5; const float D = 1.0;", MAIN),
				2, "one line");
		assertError(lines("#pragma se control min=0 max=1",
				"const float C =", "0.5;", MAIN), 2, "one line");
		assertError(lines("#pragma se control min=0 max=1",
				"const float C[2] = float[2](0.5, 1.0);", MAIN),
				2, "one line");
		assertError(lines("#pragma se control min=0 max=1",
				"const vec2 C = vec2(0.5);", MAIN), 2, "one line");
		assertError(lines("#pragma se control min=0 max=1",
				"const float C = 0.5 * 2.0;", MAIN), 2, "with a point");
		assertError(lines("#pragma se control min=0 max=1", "", MAIN), 3,
				"must be followed by a declaration");
		assertError(lines(MAIN, "#pragma se control min=0 max=1"), 3,
				"needs a declaration");
		assertError(lines("#pragma se control min=0 max=1",
				"#define X 1", "const float C = 0.5;", MAIN), 1,
				"Only comments may separate");
		assertError(lines("#pragma se control min=0 max=1",
				"#pragma se control min=0 max=1", "const float C = 0.5;",
				MAIN), 1, "Only one #pragma se control may annotate");
		// Comments and blank lines may stand between.
		assertEquals("C", controls("#pragma se control min=0 max=1",
				"", "/* a", "b */", "// c", "const float C = 0.5;",
				MAIN).get(0).constant());
		assertEquals(6, controls("#pragma se control min=0 max=1",
				"", "/* a", "b */", "// c", "const float C = 0.5;",
				MAIN).get(0).line());
	}

	@Test
	public void neverInAnIfExceptTheGuardOfAnInclude() {
		for (String open : new String[]{"#if 1", "#ifdef A", "#ifndef A"}) {
			assertError(lines(open, "#pragma se control min=0 max=1",
					"const float C = 0.5;", "#endif", MAIN),
					2, "inside #if");
		}
		assertError(lines("#ifndef GUARD", "#define GUARD",
				"#pragma se control min=0 max=1", "const float C = 0.5;",
				"#endif", MAIN), 3, "inside #if");
		String guarded = lines("#ifndef LIB_GLSL", "#define LIB_GLSL",
				"#pragma se control min=0 max=1",
				"const float C = 0.5;", "#endif");
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#include \"lib.glsl\"", MAIN))
				.put("lib.glsl", guarded);
		assertEquals(List.of("C"), constants(prepare(files)));
		// A second #if inside the guard, an #else of it, a block next to
		// it, or another name than the one defined, is not the guard.
		for (String text : new String[]{
				lines("#ifndef L", "#define L", "#if 1",
						"#pragma se control min=0 max=1",
						"const float C = 0.5;", "#endif", "#endif"),
				lines("#ifndef L", "#define L", "#else", "#endif",
						"#ifndef M", "#define M",
						"#pragma se control min=0 max=1",
						"const float C = 0.5;", "#endif"),
				lines("#ifndef L", "#define M",
						"#pragma se control min=0 max=1",
						"const float C = 0.5;", "#endif")}) {
			Preparation prepared = prepare(new MemoryProjectFiles()
					.put("main.frag", lines("#include \"lib.glsl\"", MAIN))
					.put("lib.glsl", text));
			assertNull(prepared.plan());
			assertTrue(onlyError(prepared), onlyError(prepared)
					.contains("inside #if"));
		}
		// A guard of the running shader is no include guard.
		assertError(guarded + MAIN, 3, "inside #if");
	}

	@Test
	public void theSameIncludeInTwoPassesIsOneControl() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#include \"controls.glsl\"",
						"#pragma se input \"b.frag\"", "uniform sampler2D b;",
						MAIN))
				.put("b.frag", lines("#include \"controls.glsl\"", MAIN))
				.put("controls.glsl", lines("#ifndef CONTROLS",
						"#define CONTROLS",
						"#pragma se control min=0 max=1",
						"const float DROPS = 0.5;", "#endif"));
		Preparation prepared = prepare(files);
		assertNotNull(prepared.plan());
		assertEquals(List.of("DROPS"), constants(prepared));
		assertEquals(path("controls.glsl"),
				prepared.plan().controls().get(0).file());
		assertEquals(4, prepared.plan().controls().get(0).line());
	}

	@Test
	public void anIncludeWithoutAGuardIncludedTwiceIsOneControlToo() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#include \"c.glsl\"",
						"#include \"c.glsl\"", MAIN))
				.put("c.glsl", lines("#pragma se control min=0 max=1",
						"const float DROPS = 0.5;"));
		assertEquals(List.of("DROPS"), constants(prepare(files)));
	}

	@Test
	public void theSameConstantInTwoFilesIsTwoControls() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#include \"a.glsl\"",
						"#pragma se input \"b.frag\"", "uniform sampler2D b;",
						"#pragma se control min=0 max=1",
						"const float DROPS = 0.5;", MAIN))
				.put("a.glsl", lines("#pragma se control min=0 max=9",
						"const float DROPS = 5.0;"))
				.put("b.frag", lines("#pragma se control min=0 max=1",
						"const float DROPS = 0.25;", MAIN));
		Preparation prepared = prepare(files);
		assertNotNull(prepared.plan());
		List<Control> controls = prepared.plan().controls();
		assertEquals(List.of("a.glsl", "main.frag", "b.frag"),
				controls.stream().map(c -> c.file().toString())
						.collect(Collectors.toList()));
		assertEquals(List.of(5.0, 0.5, 0.25), controls.stream()
				.map(c -> c.author().number()).collect(Collectors.toList()));
	}

	@Test
	public void listsTheRunningFileFirstThenItsInputsInTheirOrder() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"b.frag\"", "uniform sampler2D b;",
						"#pragma se input \"c.frag\"", "uniform sampler2D c;",
						"#pragma se control", "const vec3 M = vec3(0.5);",
						MAIN))
				.put("b.frag", lines("#pragma se input \"d.frag\"",
						"uniform sampler2D d;", "#pragma se control",
						"const vec3 B = vec3(0.5);", MAIN))
				.put("c.frag", lines("#pragma se control",
						"const vec3 C = vec3(0.5);", MAIN))
				.put("d.frag", lines("#pragma se control",
						"const vec3 D = vec3(0.5);", MAIN));
		assertEquals(List.of("M", "B", "D", "C"), constants(prepare(files)));
	}

	@Test
	public void aControlInAFileNobodyReadsIsNone() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(MAIN))
				.put("other.frag", lines("#pragma se control min=0 max=1",
						"const float C = 9.0;", MAIN))
				.put("lib.glsl", lines("#pragma se control min=0 max=1",
						"const float C = 9.0;"));
		Preparation prepared = prepare(files);
		assertTrue(prepared.diagnostics().isEmpty());
		assertTrue(prepared.plan().controls().isEmpty());
	}

	@Test
	public void theSameConstantTwiceInOneFileIsAnError() {
		assertError(lines("#pragma se control min=0 max=1",
				"const float C = 0.5;", "#pragma se control min=0 max=1",
				"const float C = 0.25;", MAIN), 4, "line 2 of the same file");
	}

	@Test
	public void aShaderWithControlsDrawsExactlyWhatItDrew() {
		String with = lines("precision mediump float;",
				"#pragma se control min=0 max=1",
				"const float DROPS = 0.5; // rain",
				"#pragma se control", "const vec3 MIST = vec3(0.5);",
				"#pragma se control min=0 max=2", "uniform float time;",
				"void main() { gl_FragColor = vec4(MIST * DROPS * time, 1.); }");
		String without = lines("precision mediump float;", "",
				"const float DROPS = 0.5; // rain", "",
				"const vec3 MIST = vec3(0.5);", "", "uniform float time;",
				"void main() { gl_FragColor = vec4(MIST * DROPS * time, 1.); }");
		Preparation a = prepare(new MemoryProjectFiles()
				.put("main.frag", with));
		Preparation b = prepare(new MemoryProjectFiles()
				.put("main.frag", without));
		assertTrue(a.diagnostics().isEmpty());
		assertEquals(b.plan().programs(), a.plan().programs());
		assertEquals(b.plan().passes(), a.plan().passes());
		assertEquals(without, a.plan().programs().get(0).text());
		assertEquals(3, a.plan().controls().size());
		assertTrue(b.plan().controls().isEmpty());
	}

	@Test
	public void standsOverAnInputOfAPictureOrAPass() {
		for (String file : new String[]{"city.frag", "city.png"}) {
			String line = "\t#pragma se input \"" + file +
					"\" filter=linear mipmap=linear // the street";
			HostDirectives read = directives("#pragma se control \"Outside\"",
					"", "// what one sees", line, "/* a",
					"b */ uniform sampler2D city;",
					"#pragma se control min=0 max=1",
					"const float DROPS = 0.5;");
			assertEquals(List.of(), read.diagnostics());
			assertEquals(2, read.controls().size());
			Control city = read.controls().get(0);
			assertEquals(Kind.PICTURE, city.kind());
			assertEquals("Outside", city.name());
			assertEquals("city", city.constant());
			assertEquals(1, city.pragma());
			assertEquals(4, city.line());
			assertEquals("\"" + file + "\"", line.substring(
					city.value().start(), city.value().end()));
			assertEquals(1, read.inputs().size());
		}
		assertEquals("City lights", directives("#pragma se control",
				"#pragma se input \"a.png\"", "uniform sampler2D CITY_LIGHTS;")
				.controls().get(0).name());
	}

	@Test
	public void saysAtItsLineWhereNoPhotoCanStand() {
		String from = "from a file";
		assertPicture("self frame=previous", "sampler2D", from);
		assertPicture("microphoneSamples filter=linear", "sampler2D", from);
		assertPicture("touchEvents axes=x,y", "vec4", from);
		assertPicture("\"a.txt\"", "usampler2D", from);
		assertPicture("\"a.glsl\" as=text", "usampler2D", from);
		assertPicture("\"a.png\"", "samplerCube", from);
		assertPicture("\"a.frag\"", "usampler2D", from);
		assertPicture("\"a.frag\" frame=previous", "sampler2D",
				"takes no frame=");
		assertPicture("\"a.frag\" output=ink", "sampler2D",
				"takes no frame=");
		assertPicture("\"a.glsl\" as=glsl", "sampler2D",
				"takes no frame=");
		for (String option : new String[]{"min=0", "max=1",
				"choices=\"A, B\""}) {
			assertDirectiveError("only a name",
					"#pragma se control " + option,
					"#pragma se input \"a.png\"", "uniform sampler2D a;");
		}
		// What is wrong with the input is said once, by its own line.
		HostDirectives broken = directives("#pragma se control",
				"#pragma se input \"a.png\" wrap=x", "uniform sampler2D a;");
		assertEquals(1, broken.diagnostics().size());
		assertEquals(2, broken.diagnostics().get(0).line());
		// The input stands right above its declaration, under the control.
		List<ProjectDiagnostic> between = directives(
				"#pragma se input \"a.png\"", "#pragma se control",
				"uniform sampler2D a;").diagnostics();
		assertEquals(1, between.get(0).line());
		assertTrue(between.toString(), between.get(0).message().contains(
				"Only comments may separate"));
	}

	@Test
	public void aPictureToTurnChangesNothingAndIsListedOnce() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#include \"c.glsl\"",
						"#include \"c.glsl\"", MAIN))
				.put("city.frag", MAIN)
				.put("c.glsl", lines("#ifndef C", "#define C",
						"#pragma se control",
						"#pragma se input \"city.frag\"",
						"uniform sampler2D city;", "#endif"));
		Preparation prepared = prepare(files);
		assertEquals(List.of("city"), constants(prepared));
		assertEquals(2, prepared.plan().passes().size());
	}

	private static void assertPicture(String input, String type,
			String message) {
		assertDirectiveError(message, "#pragma se control",
				"#pragma se input " + input, "uniform " + type + " a" +
						(type.equals("vec4") ? "[8];" : ";"));
	}

	private static void assertDirectiveError(String message,
			String... lines) {
		List<ProjectDiagnostic> told = directives(lines).diagnostics();
		assertEquals(told.toString(), 1, told.size());
		assertEquals(told.toString(), 1, told.get(0).line());
		assertTrue(told.toString(), told.get(0).message().contains(message));
	}

	private static HostDirectives directives(String... lines) {
		return HostDirectives.parse(SourceAssembly.assemble(
				new MemoryProjectFiles().put("main.frag", lines(lines)),
				path("main.frag"), ProjectLimits.DEFAULT), BuiltinNames.ALL);
	}

	@Test
	public void targetStillStaysOutOfIncludes() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#include \"lib.glsl\"", MAIN))
				.put("lib.glsl", "#pragma se pass scale=0.5\n");
		assertTrue(onlyError(prepare(files)).contains("se control are " +
				"allowed in included files"));
	}

	@Test
	public void spellsTheCommandRight() {
		assertError(lines("#pragma se.control min=0 max=1",
				"const float C = 0.5;", MAIN), 1,
				"Unsupported spelling se.control, write #pragma se control");
		assertError(lines("#pragma se controls", "const float C = 0.5;",
				MAIN), 1, "only #pragma se input, pass, output, loop, " +
				"control, draw and sound exist");
	}

	private static double floatValue(String literal) {
		List<Control> controls = controls("#pragma se control min=-9 max=9",
				"const float C = " + literal + ";", MAIN);
		return controls.get(0).author().number();
	}

	private static void assertFloatValueError(String literal,
			String message) {
		assertError(lines("#pragma se control min=-9 max=9",
				"const float C = " + literal + ";", MAIN), 2, message);
	}

	// The controls of main.frag made of lines.
	private static List<Control> controls(String... lines) {
		Preparation prepared = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(lines)));
		assertTrue(prepared.diagnostics().toString(),
				prepared.diagnostics().isEmpty());
		return prepared.plan().controls();
	}

	private static List<String> constants(Preparation prepared) {
		assertTrue(prepared.diagnostics().toString(),
				prepared.diagnostics().isEmpty());
		return prepared.plan().controls().stream().map(Control::constant)
				.collect(Collectors.toList());
	}

	private static void assertError(String main, int line, String message) {
		Preparation prepared = prepare(new MemoryProjectFiles()
				.put("main.frag", main));
		assertNull(prepared.plan());
		assertEquals(prepared.diagnostics().toString(), 1,
				prepared.diagnostics().size());
		ProjectDiagnostic error = prepared.diagnostics().get(0);
		assertEquals(error.toString(), line, error.line());
		assertTrue(error.message(), error.message().contains(message));
	}

	private static String onlyError(Preparation prepared) {
		assertEquals(prepared.diagnostics().toString(), 1,
				prepared.diagnostics().size());
		ProjectDiagnostic error = prepared.diagnostics().get(0);
		return error.location() + ": " + error.message();
	}

	private static Preparation prepare(ProjectFiles files) {
		return Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
	}

	private static String lines(String... lines) {
		return String.join("\n", lines) + "\n";
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
