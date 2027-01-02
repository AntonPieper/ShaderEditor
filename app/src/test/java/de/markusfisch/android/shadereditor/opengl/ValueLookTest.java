package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tree.ValueBytes;
import de.markusfisch.android.shadereditor.tree.ValueProbe;

public class ValueLookTest extends StateFixture {
	// Records of se_bits and se_kind: two floats each, kind 0 unreached.
	private static ByteBuffer records(float[]... values) {
		var data = ByteBuffer.allocate(values.length * 20)
				.order(ByteOrder.nativeOrder());
		for (var value : values) {
			for (int k = 0; k < 4; ++k) {
				data.putInt(value != null && k < value.length
						? Float.floatToRawIntBits(value[k]) : 0);
			}
			// Reached twice.
			data.putInt(value != null ? 512 + value.length : 0);
		}
		return data;
	}

	private static ValueFacts read(int chosen, float[]... values) {
		return ValueLook.vertices(records(values), values.length,
				new HostDirective.Draw(ProjectPath.of("a.vert"), 1,
						HostDirective.Mode.TRIANGLES, 2, 2,
						HostDirective.Blend.MIX),
				chosen, new ValueAsk(ProjectPath.of("a.vert"), 0, "", "v"), "v");
	}

	@Test
	public void theRangeLeavesOutWhatIsNoNumber() {
		var facts = read(3, new float[]{1f, -2f}, new float[]{Float.NaN, 5f},
				null, new float[]{3f, 0f});
		assertEquals(ValueFacts.Status.VALUE, facts.status());
		assertEquals(ValueProbe.FLOAT, facts.kind());
		assertArrayEquals(new double[]{3, 0}, facts.value(), 0);
		assertArrayEquals(new double[]{1, -2}, facts.low(), 0);
		assertArrayEquals(new double[]{3, 5}, facts.high(), 0);
		assertEquals(1, facts.nan());
		assertEquals(1, facts.first());
		assertEquals(1, facts.second());
		assertEquals(2, facts.times());
		assertEquals(4, facts.seen());
	}

	@Test
	public void aVertexThatNeverGotThereHasNoValue() {
		var facts = read(1, new float[]{1f}, null);
		assertEquals(ValueFacts.Status.NOT_REACHED, facts.status());
		assertArrayEquals(new double[]{1}, facts.low(), 0);
		assertEquals(ValueFacts.Status.NOT_REACHED,
				read(0, null, null).status());
	}

	// The value of a in a vertex shader that reads declared, as the driver
	// drops the uniform dropped from the pass.
	private ValueFacts ask(String dropped, String declared, String value) {
		device.droppedUniform = dropped;
		device.captured = new float[]{2f, 0f, 0f, 0f,
				Float.intBitsToFloat(256 + 1)};
		show(prepare("main.frag", lines("#version 300 es",
						"precision highp float;", "out vec4 color;",
						"void main() { color = vec4(1.0); }"),
				"main.vert", lines("#version 300 es",
						"#pragma se draw points vertices=1 copies=1 blend=mix",
						declared, "void main() {",
						"	float a = " + value + ";",
						"	gl_Position = vec4(0.0);", "}")), 1);
		var told = new ArrayList<ValueFacts>();
		int line = 4 + declared.split("\n").length - 1;
		engine.askValue(new ValueAsk(path("main.vert"), line, "	float ",
				"a"), told::add);
		frame();
		assertEquals(1, told.size());
		return told.get(0);
	}

	@Test
	public void theListsOfThePassAreThoseItWasDrawnWith() {
		String lists = lines("#pragma se input touchEvents axes=x,y",
				"uniform vec4 fingers[8];", "uniform int fingersCount;")
				.trim();
		var facts = ask("", lists, "fingers[0].x + float(fingersCount)");
		assertEquals(ValueFacts.Status.VALUE, facts.status());
		var values = new float[Touch.AXES.size()];
		values[0] = 3f;
		values[1] = 1f;
		engine.pointer(new Touch(Touch.DOWN, new float[]{3f, 1f, 1f}, 1, null,
				List.of(new Touch.Place(0, Touch.COMES, now, values))));
		now += SECOND;
		frame();
		assertEquals(1f, device.captureUniforms.get("fingersCount")[0], 0f);
		assertEquals(3f, device.captureUniforms.get("fingers[0]")[0], 0f);
	}

	@Test
	public void theTimeThatOnlyTheProbeReadsIsThere() {
		assertEquals(ValueFacts.Status.VALUE,
				ask("time", "uniform float time;", "time").status());
	}

	@Test
	public void aSensorThatOnlyTheProbeReadsGivesNoValue() {
		assertEquals(ValueFacts.Status.NONE,
				ask("gravity", "uniform vec3 gravity;", "gravity.x").status());
	}

	@Test
	public void aListThatOnlyTheProbeReadsGivesNoValue() {
		String list = lines("#pragma se input touchEvents axes=x,y",
				"uniform vec4 fingers[8];").trim();
		assertEquals(ValueFacts.Status.NONE,
				ask("fingers", list, "fingers[0].x").status());
	}

	@Test
	public void aCountThatOnlyTheProbeReadsGivesNoValue() {
		assertEquals(ValueFacts.Status.NONE, ask("cameraBackFrameCount",
				"uniform int cameraBackFrameCount;", "float(cameraBackFrameCount)")
				.status());
	}

	// The value of a in a fragment shader of GLSL ES 1.00 whose pixel, at
	// the left of its block, has kind and bits.
	private ValueFacts askOld(int kind, int... bits) {
		device.pixelRow = new int[ValueBytes.WIDTH];
		device.pixelRow[2 * ValueBytes.KIND] = kind;
		for (int i = 0; i < bits.length; ++i) {
			device.pixelRow[2 * i] = bits[i];
		}
		show(prepare("main.frag", lines("precision mediump float;",
				"void main() {", "	vec2 a = gl_FragCoord.xy;",
				"	gl_FragColor = vec4(a, 0.0, 1.0);", "}")), 1);
		var told = new ArrayList<ValueFacts>();
		int objects = device.live.size();
		engine.askValue(new ValueAsk(path("main.frag"), 2, "	vec2 ", "a"),
				told::add);
		frame();
		assertEquals(1, told.size());
		engine.askValue(null, null);
		frame();
		assertEquals(objects, device.live.size());
		return told.get(0);
	}

	@Test
	public void anOldFragmentShaderTellsItsValueInBytes() {
		for (int version = 3; version > 1; --version) {
			glesVersion = version;
			engine = engine();
			var facts = askOld(3 << 8 | 2, Float.floatToRawIntBits(-0.1f),
					Float.floatToRawIntBits(Float.NaN));
			assertEquals(ValueFacts.Status.VALUE, facts.status());
			assertArrayEquals(new double[]{-0.1f, Double.NaN}, facts.value(),
					0);
			assertEquals(3, facts.times());
		}
	}

	@Test
	public void aWholeNumberOfAnOldShaderKeepsAllItsBits() {
		assertArrayEquals(new double[]{-123456789}, askOld(
				1 << 8 | ValueProbe.INT << 4 | 1, -123456789).value(), 0);
	}

	@Test
	public void aDiscardedPixelOfAnOldShaderHasNoValue() {
		assertEquals(ValueFacts.Status.NOT_REACHED,
				askOld(0xff000000).status());
	}
}
