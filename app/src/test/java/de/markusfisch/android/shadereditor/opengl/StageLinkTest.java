package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// A pass whose two shaders compiled and did not link: what the driver
// says, in its words, at the declarations of what it names.
public class StageLinkTest {
	private static final String FRAGMENT = lines(
			"#version 300 es",
			"precision mediump float;",
			"uniform float time;",
			"in vec2 colour;",
			"in float size;",
			"out vec4 fragColor;",
			"void main() { fragColor = vec4(colour, size, time); }");
	private static final String VERTEX = lines(
			"#version 300 es",
			"#pragma se draw points vertices=3 blend=add",
			"uniform float time;",
			"out vec3 colour; // three here",
			"void main() { colour = vec3(time); gl_Position = vec4(0.0); }");

	@Test
	public void theDriversWordsGoToTheDeclarationsInBothFiles() {
		assertEquals(List.of(
						"ERROR main.frag:4 Type mismatch of varying colour",
						"ERROR main.vert:4 Type mismatch of varying colour"),
				linked(FRAGMENT, "Type mismatch of varying colour"));
		assertEquals(List.of(
						"ERROR main.frag:3 Precision of uniform time differs",
						"ERROR main.vert:3 Precision of uniform time differs"),
				linked(FRAGMENT, "Precision of uniform time differs"));
	}

	// Only what compiles declares, never the text of a macro; a
	// declaration is where its name is written.
	@Test
	public void aMacroOrAnOffBranchDeclaresNothing() {
		assertEquals(List.of(
						"ERROR main.frag:10 colour does not match",
						"ERROR main.vert:4 colour does not match"),
				linked(FRAGMENT.replace("in vec2 colour;",
						"#define OLD in vec4 colour;\n#define OLDER \\\n" +
								"in vec4 colour;\n#if 0\nin vec3 colour;\n" +
								"#endif\nin vec2 colour;"),
						"colour does not match"));
		assertEquals(List.of(
						"ERROR main.frag:4 time differs",
						"ERROR main.vert:3 time differs"),
				linked(FRAGMENT.replace("uniform float time;\n", "")
								.replace("in float size;", "uniform\n" +
										"float time;\nin float size;"),
						"time differs"));
	}

	// Link2 of the walk on Android 6, its two files as written there
	// under their pass's names: the out of the vertex shader over three
	// lines is marked where it starts.
	@Test
	public void aDeclarationOverLinesIsMarkedWhereItStarts() {
		var device = new FakeGlDevice();
		device.fail("link", 1);
		device.linkLog = "Error: varying colour specified with different " +
				"type in different shaders.";
		var engine = new FakeEngine(device, prepare(
				"main.frag", lines(
						"#version 300 es",
						"precision highp float;",
						"in vec2 colour;",
						"out vec4 fragColor;",
						"void main() {",
						"\tfragColor = vec4(vec3(colour, 0.0) * smoothstep(" +
								"0.5, 0.0, distance(gl_PointCoord, " +
								"vec2(0.5))), 1.0);",
						"}"),
				"main.vert", lines(
						"#version 300 es",
						"#pragma se draw points vertices=3000 blend=add",
						"uniform float time;",
						"uniform vec2 resolution;",
						"out",
						"\tvec3",
						"\tcolour;",
						"float random(float n) { return fract(sin(n) * " +
								"43758.5); }",
						"void main() {",
						"\tfloat n = float(gl_VertexID);",
						"\tfloat age = fract(time * 0.4 + random(n));",
						"\tfloat angle = 6.2832 * random(n + 0.3);",
						"\tvec2 speed = vec2(cos(angle), sin(angle) + 1.0) " +
								"* random(n + 0.6);",
						"\tvec2 at = speed * age - vec2(0.0, 1.2) * age * " +
								"age;",
						"\tgl_Position = vec4(at.x * resolution.y / " +
								"resolution.x, at.y, 0.0, 1.0);",
						"\tgl_PointSize = resolution.y * 0.01 * (1.0 - " +
								"age);",
						"\tcolour = vec3(1.0, 0.5, 0.15) * (1.0 - age);",
						"}")), TargetFormats.of(3, ""));
		var places = new ArrayList<String>();
		for (var d : engine.diagnostics) {
			places.add(d.file() + ":" + d.line());
		}
		assertEquals(List.of("main.frag:3", "main.vert:5"), places);
	}

	// Row 6 of the walk on Android 16, its two files as written there:
	// time is mediump in the fragment shader and highp in the vertex
	// shader, and both declarations carry the driver's words.
	@Test
	public void aPrecisionTheStagesDisagreeOnIsMarkedInBoth() {
		var device = new FakeGlDevice();
		device.fail("link", 1);
		device.linkLog = "Error: uniform time specified with different " +
				"precision in different shaders.";
		var engine = new FakeEngine(device, prepare(
				"main.frag", lines(
						"#version 300 es",
						"precision mediump float;",
						"uniform float time;",
						"in vec3 colour;",
						"out vec4 fragColor;",
						"void main() {",
						"\tfragColor = vec4(colour * smoothstep(0.5, 0.0, " +
								"distance(gl_PointCoord, vec2(0.5))), 1.0);",
						"}"),
				"main.vert", lines(
						"#version 300 es",
						"#pragma se draw points vertices=3000 blend=add",
						"uniform float time;",
						"uniform vec2 resolution;",
						"out vec3 colour;",
						"float random(float n) { return fract(sin(n) * " +
								"43758.5); }",
						"void main() {",
						"\tfloat n = float(gl_VertexID);",
						"\tfloat age = fract(time * 0.4 + random(n));",
						"\tfloat angle = 6.2832 * random(n + 0.3);",
						"\tvec2 speed = vec2(cos(angle), sin(angle) + 1.0) " +
								"* random(n + 0.6);",
						"\tvec2 at = speed * age - vec2(0.0, 1.2) * age * " +
								"age;",
						"\tgl_Position = vec4(at.x * resolution.y / " +
								"resolution.x, at.y, 0.0, 1.0);",
						"\tgl_PointSize = resolution.y * 0.01 * (1.0 - " +
								"age);",
						"\tcolour = vec3(1.0, 0.5, 0.15) * (1.0 - age);",
						"}")), TargetFormats.of(3, ""));
		var places = new ArrayList<String>();
		for (var d : engine.diagnostics) {
			places.add(d.file() + ":" + d.line() + " " + d.message());
		}
		String said = "Error: uniform time specified with different " +
				"precision in different shaders.";
		assertEquals(List.of("main.frag:3 " + said, "main.vert:3 " + said),
				places);
	}

	// The severity in front of what the driver says is no name, also where
	// a variable is called so; behind it, it is that variable.
	@Test
	public void theSeverityOfAMessageNamesNoVariable() {
		String fragment = FRAGMENT.replace("fragColor", "Error")
				.replace("in float size;", "in float size, warning;");
		for (String front : new String[]{"Error: ", "Error ", "  Error: "}) {
			String said = front + "uniform time specified with different " +
					"precision in different shaders.";
			assertEquals(List.of("ERROR main.frag:3 " + said,
					"ERROR main.vert:3 " + said), linked(fragment, said));
		}
		assertEquals(List.of("ERROR main.frag:5 Error: varying warning is " +
				"not written"), linked(fragment, "Error: varying warning " +
				"is not written"));
	}

	// The numbers of a link log name no file.
	@Test
	public void aLinkLogsLineNumbersAreNoPlace() {
		assertEquals(List.of(
						"ERROR main.frag:4 'colour' : type mismatch",
						"ERROR main.vert:4 'colour' : type mismatch"),
				linked(FRAGMENT, "ERROR: 0:5: 'colour' : type mismatch"));
		// Not even where a log was read as of the fragment shader.
		var plan = TestProjects.plan("main.frag", FRAGMENT, "main.vert",
				VERTEX);
		var source = PlanSource.of(plan.programs().get(0), 300,
				new ArrayList<>());
		assertEquals(List.of(
						"ERROR main.frag:4 'colour' : type mismatch",
						"ERROR main.vert:4 'colour' : type mismatch"),
				messages(StageLink.place(source, TestProjects.path(
						"main.vert"), List.of(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR,
						"'colour' : type mismatch",
						TestProjects.path("main.frag"), 5)))));
	}

	// What names nothing declared stands at the fragment shader.
	@Test
	public void otherwiseTheDriverSaysItAtTheFragmentShader() {
		assertEquals(List.of("ERROR main.frag:0 L0008 link failed"),
				linked(FRAGMENT, "L0008 link failed"));
	}

	@NonNull
	private static List<String> linked(@NonNull String fragment,
			@NonNull String log) {
		var device = new FakeGlDevice();
		device.fail("link", 1);
		device.linkLog = log;
		var engine = new FakeEngine(device, prepare("main.frag", fragment,
				"main.vert", VERTEX), TargetFormats.of(3, ""));
		assertNull(engine.runtime);
		return messages(engine.diagnostics);
	}

	@NonNull
	private static List<String> messages(
			@NonNull List<ProjectDiagnostic> diagnostics) {
		var messages = new ArrayList<String>();
		for (var d : diagnostics) {
			messages.add(d.severity() + " " + d.file() + ":" + d.line() +
					" " + d.message());
		}
		return messages;
	}
}
