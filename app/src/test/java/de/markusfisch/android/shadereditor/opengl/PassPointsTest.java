package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Blend;
import de.markusfisch.android.shadereditor.project.HostDirective.Mode;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// A pass with a vertex shader of its own, drawn on the JVM's fake device:
// the Sparks of proposals/simulations-and-shapes.md, its two files as they
// stand there.
public class PassPointsTest {
	private static final String SPARKS_VERT = lines(
			"#version 300 es",
			"#pragma se draw points vertices=3000 blend=add",
			"uniform float time;",
			"uniform vec2 resolution;",
			"out vec3 colour;",
			"float random(float n) { return fract(sin(n) * 43758.5); }",
			"void main() {",
			"	float n = float(gl_VertexID);",
			"	float age = fract(time * 0.4 + random(n));",
			"	float angle = 6.2832 * random(n + 0.3);",
			"	vec2 speed = vec2(cos(angle), sin(angle) + 1.0) * " +
					"random(n + 0.6);",
			"	vec2 at = speed * age - vec2(0.0, 1.2) * age * age;",
			"	gl_Position = vec4(at.x * resolution.y / resolution.x, " +
					"at.y, 0.0, 1.0);",
			"	gl_PointSize = resolution.y * 0.01 * (1.0 - age);",
			"	colour = vec3(1.0, 0.5, 0.15) * (1.0 - age);",
			"}");
	private static final String SPARKS_FRAG = lines(
			"#version 300 es",
			"precision highp float;",
			"in vec3 colour;",
			"out vec4 fragColor;",
			"void main() {",
			"	fragColor = vec4(colour * smoothstep(0.5, 0.0, " +
					"distance(gl_PointCoord, vec2(0.5))), 1.0);",
			"}");

	@Test
	public void sparksDrawsItsPointsAddedUpOnTransparentBlack() {
		var engine = new FakeEngine(prepare("main.frag", SPARKS_FRAG,
				"main.vert", SPARKS_VERT), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		engine.frame.timeDelta = 1f / 60f;
		engine.draw(0.5f);
		var sparks = engine.draws("main.frag");
		assertEquals(1, sparks.size());
		var draw = sparks.get(0);
		assertEquals(Mode.POINTS, draw.drawn().mode());
		assertEquals(3000, draw.drawn().vertices());
		assertEquals(1, draw.drawn().copies());
		assertEquals(Blend.ADD, draw.drawn().blend());
		// Its uniforms are the vertex shader's.
		assertEquals(0.5f, draw.uniforms().get("time")[0], 0f);
		assertEquals(4f, draw.uniforms().get("resolution")[1], 0f);
		// Where nothing was drawn its alpha is 0.
		assertEquals(0f, engine.device.clearedAlpha.get(draw.target()), 0f);
		// The picture moves by itself.
		assertTrue(engine.runtime.changes().contains(Change.CLOCK));
		// The passes sheet says it, with the widest point of the device.
		var row = engine.runtime.running().output();
		assertEquals(draw.drawn(), row.draw());
		assertEquals(64, row.pointSize());
		// Shown as any running pass: one more draw, onto the surface.
		var surface = engine.device.draws.get(
				engine.device.draws.size() - 1);
		assertEquals(0, surface.target());
		assertNull(surface.drawn());
	}

	// A background reads the swarm, a pass of its own, mixed by alpha; the
	// others still cover their targets, cleared opaque.
	@Test
	public void aPassOfPointsIsReadAsAnyPass() {
		var engine = new FakeEngine(prepare(
				"main.frag", lines(
						"#version 300 es",
						"precision highp float;",
						"#pragma se input \"swarm/fish.frag\"",
						"uniform sampler2D fish;",
						"out vec4 colour;",
						"void main() { vec4 f = texelFetch(fish, " +
								"ivec2(gl_FragCoord.xy), 0);",
						"	colour = vec4(0.0, 0.2, 0.4, 1.0) * " +
								"(1.0 - f.a) + f; }"),
				"swarm/fish.frag", SPARKS_FRAG,
				"swarm/fish.vert", SPARKS_VERT.replace("vertices=3000 " +
						"blend=add", "vertices=7 blend=mix")), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		engine.draw(0f);
		var fish = engine.draws("swarm/fish.frag").get(0);
		assertEquals(7, fish.drawn().vertices());
		assertEquals(Blend.MIX, fish.drawn().blend());
		var main = engine.draws("main.frag").get(0);
		assertNull(main.drawn());
		assertEquals(fish.target(), (int) main.units().get(
				engine.unit("main.frag", "fish")));
		assertEquals(1f, engine.device.clearedAlpha.get(main.target()), 0f);
		assertEquals(0f, engine.device.clearedAlpha.get(fish.target()), 0f);
	}

	// copies draws all vertices that many times in one draw, each copy
	// numbered by gl_InstanceID; the sheet counts what GL makes of them.
	@Test
	public void copiesAreOneInstancedDraw() {
		var engine = new FakeEngine(prepare("main.frag", SPARKS_FRAG,
				"main.vert", lines(
						"#version 300 es",
						"#pragma se draw triangle_strip vertices=4 " +
								"copies=64 blend=mix",
						"out vec3 colour;",
						"void main() {",
						"	vec2 corner = vec2(gl_VertexID & 1, " +
								"gl_VertexID >> 1);",
						"	float row = float(gl_InstanceID) / 64.0;",
						"	gl_Position = vec4(corner * 0.1 + " +
								"vec2(row * 2.0 - 1.0, 0.0), 0.0, 1.0);",
						"	colour = vec3(row);",
						"}")), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		engine.draw(0f);
		var draws = engine.draws("main.frag");
		assertEquals(1, draws.size());
		assertEquals(Mode.TRIANGLE_STRIP, draws.get(0).drawn().mode());
		assertEquals(4, draws.get(0).drawn().vertices());
		assertEquals(64, draws.get(0).drawn().copies());
		var row = engine.runtime.running().output();
		assertEquals(2, row.draw().mode().primitives(row.draw().vertices()));
		assertEquals(64, row.draw().copies());
	}

	@Test
	public void openGlEs2RefusesItAsAnyVersion300() {
		var engine = new FakeEngine(prepare("main.frag", SPARKS_FRAG,
				"main.vert", SPARKS_VERT), 2);
		assertNull(engine.runtime);
		assertEquals(List.of("ERROR main.frag:1 #version 300 es needs " +
				"OpenGL ES 3.0, but this device only has OpenGL ES 2.0"),
				messages(engine.diagnostics));
		// A fragment shader of version 100 with a vertex shader: never as
		// something less.
		engine = new FakeEngine(prepare("main.frag", lines(
				"void main() { gl_FragColor = vec4(1.0); }"),
				"main.vert", SPARKS_VERT), 3);
		assertNull(engine.runtime);
		assertEquals(List.of("ERROR main.frag:0 #version 300 es is needed " +
				"here, as in both files of a pass with a vertex shader"),
				messages(engine.diagnostics));
	}

	// The driver refuses what a stage cannot read; its words go to the
	// declarations of what they name, else to the stage they name.
	@Test
	public void theDriversRefusalGoesWhereItsWordsPoint() {
		var device = new FakeGlDevice();
		device.maxVertexTextureUnits = 0;
		var engine = new FakeEngine(device, prepare(
				"main.frag", SPARKS_FRAG,
				"main.vert", SPARKS_VERT.replace("uniform float time;",
						"uniform float vertex;\n" +
								"#pragma se input \"places.frag\"\n" +
								"uniform sampler2D places;\n" +
								"uniform float time;"),
				"places.frag", "void main() { gl_FragColor = vec4(0.0); }"),
				TargetFormats.of(3, ""));
		assertNull(engine.runtime);
		// vertex is a uniform here, and not what the words name.
		assertEquals(List.of("ERROR main.vert:5 L0010 too many samplers in " +
				"the vertex shader: places"), messages(engine.diagnostics));
		device = new FakeGlDevice();
		device.fail("link", 1);
		device.linkLog = "Vertex shader writes too many varyings";
		engine = new FakeEngine(device, prepare("main.frag", SPARKS_FRAG,
				"main.vert", SPARKS_VERT), TargetFormats.of(3, ""));
		assertEquals(List.of("ERROR main.vert:0 Vertex shader writes too " +
				"many varyings"), messages(engine.diagnostics));
	}

	// Both stages together may use more units than a fragment shader
	// alone.
	@Test
	public void bothStagesReadAsManyTexturesAsTheCombinedUnits() {
		var device = new FakeGlDevice();
		device.maxTextureUnits = 2;
		device.maxVertexTextureUnits = 1;
		device.maxCombinedTextureUnits = 3;
		String other = "void main() { gl_FragColor = vec4(0.0); }";
		var engine = new FakeEngine(device, prepare(
				"main.frag", SPARKS_FRAG.replace("in vec3 colour;",
						"#pragma se input \"a.frag\"\n" +
								"uniform sampler2D a;\n" +
								"#pragma se input \"b.frag\"\n" +
								"uniform sampler2D b;\nin vec3 colour;"),
				"main.vert", SPARKS_VERT.replace("uniform float time;",
						"#pragma se input \"c.frag\"\n" +
								"uniform sampler2D c;\nuniform float time;"),
				"a.frag", other, "b.frag", other, "c.frag", other),
				TargetFormats.of(3, ""));
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
	}

	// A pass of points read only by an initial shader starts as it
	// always does, transparent, and not as no texture.
	@Test
	public void aPassOfPointsReadOnResetStartsTransparent() {
		var engine = new FakeEngine(prepare(
				"main.frag", lines(
						"#version 300 es",
						"precision highp float;",
						"#pragma se input \"main.frag\" frame=previous",
						"uniform sampler2D self;",
						"#pragma se target initial=\"seed.frag\"",
						"out vec4 colour;",
						"void main() { colour = texelFetch(self, " +
								"ivec2(gl_FragCoord.xy), 0); }"),
				"seed.frag", lines(
						"#version 300 es",
						"precision highp float;",
						"#pragma se input \"dots.frag\"",
						"uniform sampler2D dots;",
						"out vec4 colour;",
						"void main() { colour = texelFetch(dots, " +
								"ivec2(gl_FragCoord.xy), 0); }"),
				"dots.frag", SPARKS_FRAG,
				"dots.vert", SPARKS_VERT), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		engine.draw(0f);
		var seed = engine.draws("seed.frag").get(0);
		int dots = seed.units().get(engine.unit("seed.frag", "dots"));
		assertTrue(dots != FakeGlDevice.EMPTY);
		assertEquals(0f, engine.device.clearedAlpha.get(dots), 0f);
	}

	// What the driver says of a vertex shader that does not compile goes
	// to its file.
	@Test
	public void aVertexShaderThatDoesNotCompileSaysSoInItsFile() {
		var device = new FakeGlDevice();
		device.fail("compileVertex", 1);
		var engine = new FakeEngine(device, prepare("main.frag",
				SPARKS_FRAG, "main.vert", SPARKS_VERT),
				TargetFormats.of(3, ""));
		assertNull(engine.runtime);
		assertEquals(List.of("ERROR main.vert:0 syntax error"),
				messages(engine.diagnostics));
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
