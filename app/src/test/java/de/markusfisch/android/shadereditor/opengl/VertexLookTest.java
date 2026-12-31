package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES20;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Blend;
import de.markusfisch.android.shadereditor.project.HostDirective.Draw;
import de.markusfisch.android.shadereditor.project.HostDirective.Mode;
import de.markusfisch.android.shadereditor.project.VertexOutputs;

// The look at a vertex shader on the JVM's fake device: the pass draws as
// before, a capture runs before it, and the facts are of the buffer. What
// GL itself writes and draws is not seen here.
public class VertexLookTest {
	private static final String VERT = lines(
			"#version 300 es",
			"#pragma se draw triangle_strip vertices=4 copies=3 blend=mix",
			"uniform float time;",
			"out vec3 colour;",
			"flat out int id;",
			"void main() {",
			"	id = gl_InstanceID;",
			"	colour = vec3(time);",
			"	gl_Position = vec4(0.0, 0.0, 0.0, 1.0);",
			"}");
	private static final String FRAG = lines(
			"#version 300 es",
			"precision highp float;",
			"in vec3 colour;",
			"flat in int id;",
			"out vec4 color;",
			"void main() {",
			"	color = vec4(colour, float(id));",
			"}");

	@Test
	public void theOutputsAreThoseTheTextCompiles() {
		var listed = VertexOutputs.of(lines(
				"#version 300 es",
				"struct Fish { float a; };",
				"#define OUT out",
				"out vec2 pair;",
				"out vec2 list[3];",
				"out float[2] other;",
				"smooth out mediump mat3x2 matrix;",
				"flat out uint bits, more;",
				"out Fish fish;",
				"#ifdef NOT_DEFINED",
				"out vec4 gone;",
				"#endif",
				"void f(out float x) {}",
				"void main() {",
				"	gl_PointSize = 1.0;",
				"}"));
		assertEquals(List.of("gl_Position", "gl_PointSize", "pair", "matrix",
				"bits", "more"), listed.outs().stream()
				.map(VertexOutputs.Out::name)
				.collect(java.util.stream.Collectors.toList()));
		assertEquals(2, listed.outs().get(2).size());
		assertEquals(6, listed.outs().get(3).size());
		assertEquals(List.of("list", "other", "fish"), listed.hidden());
	}

	@Test
	public void eachVertexCountsInTheFirstThatHolds() {
		var outs = List.of(
				new VertexOutputs.Out("gl_Position", "vec4", 4),
				new VertexOutputs.Out("id", "int", 1));
		int minusOne = -1;
		float[] data = {
				0, 0, 0, 1, Float.intBitsToFloat(7),
				Float.NaN, 0, 0, -1, 0,
				0, 0, 0, 0, 0,
				0, 0, 2, 1, 0,
				2, 0, 0, 1, Float.intBitsToFloat(minusOne)};
		var bytes = ByteBuffer.allocate(data.length * 4)
				.order(ByteOrder.nativeOrder());
		bytes.asFloatBuffer().put(data);
		var facts = VertexLook.facts(bytes, path("a.vert"),
				new Draw(path("a.vert"), 0, Mode.POINTS, 5, 1, Blend.MIX), 5,
				5, outs, List.of(), 4);
		assertEquals(1, facts.nan());
		assertEquals(1, facts.behind());
		assertEquals(1, facts.depth());
		assertEquals(1, facts.outside());
		assertArrayEquals(new int[]{1, 2, 3, 4}, facts.first());
		assertEquals(false, facts.onePlace());
		assertArrayEquals(new double[]{2, 0, 0, 1},
				facts.chosen().values().get(0).values(), 0);
		assertArrayEquals(new double[]{-1},
				facts.chosen().values().get(1).values(), 0);
	}

	@Test
	public void theNetsLinesAreCutBetweenCopies() {
		var strip = VertexNet.strips(3, 6);
		assertEquals(8, strip.limit());
		assertEquals(-1, strip.get(3));
		var edges = VertexNet.edges(new Draw(path("a.vert"), 0,
				Mode.TRIANGLE_STRIP, 4, 2, Blend.MIX), 8);
		// 5 edges a copy of two triangles.
		assertEquals(20, edges.limit());
		assertNull(VertexNet.edges(new Draw(path("a.vert"), 0,
				Mode.LINE_STRIP, 4, 2, Blend.MIX), 8));
	}

	@Test
	public void thePassDrawsTheSameWhileItIsLookedAt() {
		var plain = engine();
		plain.draw(0.5f);
		var looked = engine();
		assertTrue(looked.runtime.lookAt(path("main.vert")));
		looked.draw(0.5f);
		var before = plain.draws("main.frag").get(0);
		var after = looked.draws("main.frag").get(0);
		assertEquals(before.uniforms().keySet(), after.uniforms().keySet());
		assertArrayEquals(before.uniforms().get("time"),
				after.uniforms().get("time"), 0);
		assertEquals(before.drawn(), after.drawn());
		assertEquals(List.of("4x3"), looked.device.captures);
		assertArrayEquals(new String[]{"gl_Position", "colour", "id"},
				looked.device.capturedNames);
		// Captured before the pass draws.
		var calls = looked.device.calls;
		assertTrue(calls.indexOf("capture " + before.target()) <
				calls.indexOf("drawVertices " + before.target()));
		looked.runtime.showLook(8, 4, new float[]{1, 0, 0});
		assertTrue(looked.device.netDraws.contains(
				GLES20.GL_LINES + " " + 30));
	}

	@Test
	public void factsAreReadAtMostOnceASecond() {
		var engine = engine();
		engine.runtime.lookAt(path("main.vert"));
		assertNull(engine.runtime.vertexFacts(0, -1, null, false, true));
		engine.draw(0f);
		var facts = engine.runtime.vertexFacts(10, -1, null, false, false);
		assertNotNull(facts);
		assertEquals(12, facts.captured());
		assertTrue(facts.onePlace());
		engine.draw(1f);
		assertNull(engine.runtime.vertexFacts(20, -1, null, false, false));
		// A vertex chosen is told at once, and so is what no frame follows.
		assertNotNull(engine.runtime.vertexFacts(30, 2, null, false, false)
				.chosen());
		engine.draw(2f);
		assertNull(engine.runtime.vertexFacts(40, 2, null, false, false));
		assertNotNull(engine.runtime.vertexFacts(50, 2, null, true, false));
		engine.draw(3f);
		assertNotNull(engine.runtime.vertexFacts(1000000050L, 2, null, false, false));
	}

	// A value handed on only to be seen: the fragment shader reads none, so
	// the driver drops from the pass what it is made of.
	@Test
	public void whatOnlyTheLookReadsIsWritten() {
		var device = new FakeGlDevice();
		device.droppedUniform = "time";
		var engine = engine(device);
		engine.runtime.lookAt(path("main.vert"));
		engine.draw(0.5f);
		assertNull(engine.draws("main.frag").get(0).uniforms().get("time"));
		assertArrayEquals(new float[]{0.5f},
				device.captureUniforms.get("time"), 0);
	}

	// As under an #if that only the compiler decides.
	@Test
	public void anOutTheDriverDoesNotKnowLeavesTheNet() {
		var engine = engine();
		engine.device.unknownOut = "id";
		engine.runtime.lookAt(path("main.vert"));
		engine.draw(0f);
		assertArrayEquals(new String[]{"gl_Position"},
				engine.device.capturedNames);
		var facts = engine.runtime.vertexFacts(0, 1, null, false, false);
		assertEquals(List.of("colour", "id"), facts.hidden());
		assertEquals(1, facts.chosen().values().size());
	}

	@Test
	public void aRefusedCaptureIsSaidAndKeepsNothing() {
		var engine = engine();
		int live = engine.device.live.size();
		engine.runtime.lookAt(path("main.vert"));
		engine.device.failAt = "glDrawArraysInstanced";
		engine.draw(0f);
		assertEquals(live, engine.device.live.size());
		assertTrue(engine.runtime.vertexFacts(0, -1, null, false, false).refused());
		assertNull(engine.runtime.vertexFacts(1, -1, null, false, false));
		engine.draw(1f);
		assertEquals(1, engine.device.captures.size());
	}

	// Also where that is the last one drawn.
	@Test
	public void aPyramidIsCapturedAtItsFinestLevel() {
		for (var order : List.of("down", "up")) {
			var engine = new FakeEngine(prepare("main.frag", lines(
					"#version 300 es",
					"precision highp float;",
					"#pragma se input \"p.frag\"",
					"uniform sampler2D p;",
					"out vec4 color;",
					"void main() {",
					"	color = texelFetch(p, ivec2(0), 0);",
					"}"), "p.frag", FRAG.replace("precision",
					"#pragma se pass levels=3 order=" + order +
							"\nprecision"), "p.vert", VERT.replace("time",
					"resolution").replace("float", "vec2").replace(
					"vec3(resolution)", "vec3(resolution, 0.0)")), 3);
			assertNotNull(engine.diagnostics.toString(), engine.runtime);
			engine.resize(8, 4);
			engine.runtime.lookAt(path("p.vert"));
			engine.draw(0f);
			assertEquals(List.of("4x3"), engine.device.captures);
			assertArrayEquals(order, new float[]{8f, 4f},
					engine.device.captureUniforms.get("resolution"), 0);
		}
	}

	// Its picture was drawn before the look and is not drawn again.
	@Test
	public void aPassDrawnOnlyOnResetIsCapturedWithoutADraw() {
		var engine = new FakeEngine(prepare("main.frag", lines(
				"#version 300 es",
				"precision highp float;",
				"#pragma se input self frame=previous",
				"uniform sampler2D before;",
				"#pragma se output initial=\"start.frag\"",
				"out vec4 color;",
				"void main() {",
				"	color = texelFetch(before, ivec2(0), 0);",
				"}"), "start.frag", FRAG, "start.vert", VERT), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		engine.draw(0f);
		int draws = engine.draws("start.frag").size();
		engine.runtime.lookAt(path("start.vert"));
		engine.draw(1f);
		engine.draw(2f);
		assertEquals(List.of("4x3"), engine.device.captures);
		assertArrayEquals(new float[]{0f},
				engine.device.captureUniforms.get("time"), 0);
		assertEquals(draws, engine.draws("start.frag").size());
	}

	// The buffer, its programs and the net go when nobody looks.
	@Test
	public void nothingStaysWhenNobodyLooks() {
		var engine = engine();
		int live = engine.device.live.size();
		engine.runtime.lookAt(path("main.vert"));
		engine.draw(0f);
		engine.runtime.showLook(8, 4, new float[]{1, 0, 0});
		assertTrue(engine.runtime.lookAt(path("main.frag")) == false);
		assertEquals(live, engine.device.live.size());
		engine.draw(1f);
		assertEquals(1, engine.device.captures.size());
	}

	@Test
	public void aDeviceThatRefusesTheProgramIsSaid() {
		var engine = engine();
		engine.device.unknownOut = "gl_Position";
		engine.runtime.lookAt(path("main.vert"));
		assertTrue(engine.runtime.vertexFacts(0, -1, null, false, true).refused());
		engine.draw(0f);
		assertTrue(engine.device.captures.isEmpty());
	}

	@NonNull
	private static FakeEngine engine() {
		return engine(new FakeGlDevice());
	}

	@NonNull
	private static FakeEngine engine(@NonNull FakeGlDevice device) {
		var engine = new FakeEngine(device, prepare("main.frag", FRAG,
				"main.vert", VERT), TargetFormats.of(3, ""));
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		return engine;
	}

	@Test
	public void theLookHasTheRowsThePassDrewWith() {
		var engine = new FakeEngine(new FakeGlDevice(), prepare("main.frag",
				lines("#version 300 es", "precision highp float;",
						"in vec3 colour;", "out vec4 color;",
						"void main() { color = vec4(colour, 1.0); }"),
				"main.vert", lines("#version 300 es",
						"#pragma se draw points vertices=4 copies=1 blend=mix",
						"#pragma se input touchEvents axes=x,y",
						"uniform vec4 fingers[4];",
						"uniform int fingersCount;", "out vec3 colour;",
						"void main() {", "	colour = fingers[0].xyz;",
						"	gl_Position = vec4(float(fingersCount));", "}")),
				TargetFormats.of(3, ""));
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		engine.runtime.lookAt(path("main.vert"));
		var places = new Readings(Touch.AXES.size(), true);
		var values = new float[Touch.AXES.size()];
		values[0] = .5f;
		places.add(1, Touch.COMES, values, 0);
		engine.frame.places = places;
		places.snapshot(engine.frame.placed);
		engine.draw(0f);
		assertArrayEquals(new float[]{1},
				engine.device.captureUniforms.get("fingersCount"), 0);
		assertEquals(4f, engine.device.captureUniforms.get("fingers[0]")[0],
				0);
	}
}
