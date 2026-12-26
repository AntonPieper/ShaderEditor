package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Filter;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
import de.markusfisch.android.shadereditor.project.HostDirective.Wrap;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;

// The output of a pass that an input reads with a mipmap filter gets its
// mipmaps made again after every draw, before what reads it draws, and
// only then. Where OpenGL ES 2.0 cannot make them, the input reads with
// its base filter and is warned why, never black.
public class PassMipmapsTest {
	private static final String MAIN = lines(
			"#ifdef GL_FRAGMENT_PRECISION_HIGH",
			"precision highp float;",
			"#else",
			"precision mediump float;",
			"#endif",
			// Drawn in every frame.
			"uniform float time;",
			"void main(void) {",
			"	gl_FragColor = vec4(time);",
			"}");
	private static final Sampling BASE = new Sampling(Filter.LINEAR,
			Filter.LINEAR, Mipmap.NONE, Wrap.CLAMP, Wrap.CLAMP);

	@Test
	public void aPassReadWithMipmapsHasThemBeforeItIsRead() {
		var engine = new FakeEngine(reads("filter=linear mipmap=linear"), 3);
		engine.resize(8, 4);
		engine.draw(0);
		var frame = frame(engine, 1);
		int a = last(engine, "a.frag");
		int main = last(engine, "main.frag");
		assertEquals(List.of("draw " + a, "mipmap " + a, "draw " + main,
				"draw 0"), frame);
	}

	// Nobody reads it with mipmaps: no cost.
	@Test
	public void withoutAMipmapFilterNothingIsMade() {
		var engine = new FakeEngine(reads("filter=linear"), 3);
		engine.resize(8, 4);
		engine.draw(0);
		assertEquals(0, mipmaps(engine.device.calls));
		var frame = frame(engine, 1);
		assertEquals(List.of("draw " + last(engine, "a.frag"),
				"draw " + last(engine, "main.frag"), "draw 0"), frame);
	}

	// A converted database shader's backbuffer: the pass reads its own
	// last frame. The cleared history at the first frame has them too.
	@Test
	public void theBackbufferHasThemAfterEveryFrame() {
		var engine = new FakeEngine(prepare("main.frag", lines(
				"#pragma se input filter=linear mipmap=linear",
				"uniform sampler2D backbuffer;",
				MAIN)), 3);
		engine.resize(8, 4);
		var first = frame(engine, 0);
		int drawn = last(engine, "main.frag");
		assertEquals(2, mipmaps(first));
		assertEquals("mipmap " + drawn, first.get(first.indexOf(
				"draw " + drawn) + 1));
		var next = frame(engine, 1);
		int again = last(engine, "main.frag");
		assertEquals(List.of("draw " + again, "mipmap " + again, "draw 0"),
				next);
	}

	// Each run reads the one before, so each needs its own.
	@Test
	public void everyRunOfStepsMakesThem() {
		var engine = new FakeEngine(prepare("main.frag", lines(
				"#pragma se pass steps=3",
				"#pragma se input filter=linear mipmap=linear",
				"uniform sampler2D backbuffer;",
				MAIN)), 3);
		engine.resize(8, 4);
		engine.draw(0);
		var frame = frame(engine, 1);
		var runs = engine.draws("main.frag");
		var expected = new java.util.ArrayList<String>();
		for (var run : runs.subList(3, 6)) {
			expected.add("draw " + run.target());
			expected.add("mipmap " + run.target());
		}
		expected.add("draw 0");
		assertEquals(expected, frame);
	}

	// first.frag is drawn on Restart and reads the past of a.frag, which
	// starts as black.frag: not the levels of the picture before.
	@Test
	public void whatIsDrawnOnRestartReadsThemOfTheNewPast() {
		var engine = new FakeEngine(prepare(
				"main.frag", lines("#pragma se input \"a.frag\"",
						"uniform sampler2D a;", "#pragma se input \"b.frag\"",
						"uniform sampler2D b;", MAIN),
				"a.frag", lines("#pragma se output initial=\"black.frag\"",
						"#pragma se input self frame=previous",
						"uniform sampler2D s;", MAIN),
				"b.frag", lines("#pragma se output initial=\"first.frag\"",
						"#pragma se input self frame=previous",
						"uniform sampler2D s;", MAIN),
				"black.frag", MAIN,
				"first.frag", lines("#pragma se input \"a.frag\" " +
						"frame=previous filter=linear mipmap=linear",
						"uniform sampler2D a;", MAIN)), 3);
		engine.resize(8, 4);
		engine.draw(0);
		engine.draw(1);
		engine.runtime.restart();
		engine.device.calls.clear();
		engine.draw(2);
		var drawn = engine.draws("first.frag");
		var first = drawn.get(drawn.size() - 1);
		int past = first.units().get(engine.unit("first.frag", "a"));
		var before = engine.device.calls.subList(0,
				engine.device.calls.indexOf("draw " + first.target()));
		// Of what it starts as, drawn into it last.
		assertTrue(before.toString(), before.lastIndexOf("mipmap " + past) >
				before.lastIndexOf("draw " + past));
		assertTrue(before.contains("draw " + past));
	}

	// OpenGL ES 2.0 makes no mipmaps of 6x4 without OES_texture_npot:
	// the input reads with its base filter, and says why.
	@Test
	public void es2WithoutAPowerOfTwoReadsWithTheBaseFilter() {
		var engine = new FakeEngine(reads("filter=linear mipmap=linear"), 2);
		engine.resize(6, 4);
		engine.draw(0);
		engine.draw(1);
		assertEquals(0, mipmaps(engine.device.calls));
		int a = last(engine, "a.frag");
		assertTrue(engine.device.calls.contains("sample " + a + " " + BASE));
		assertEquals(List.of("WARNING main.frag:1 a reads a.frag with " +
				"min=linear instead of mipmaps: OpenGL ES 2.0 makes " +
				"mipmaps only of a size that is a power of two, and the " +
				"target is 6x4"), warnings(engine));
	}

	@Test
	public void es2MakesThemOfAPowerOfTwo() {
		var engine = new FakeEngine(reads("filter=linear mipmap=linear"), 2);
		engine.resize(8, 4);
		engine.draw(0);
		var frame = frame(engine, 1);
		int a = last(engine, "a.frag");
		assertTrue(frame.contains("mipmap " + a));
		assertEquals(List.of(), warnings(engine));
	}

	@Test
	public void es2WithOesTextureNpotMakesThemOfAnySize() {
		var engine = new FakeEngine(new FakeGlDevice(),
				reads("filter=linear mipmap=linear"),
				TargetFormats.of(2, "GL_OES_texture_npot"));
		engine.resize(6, 4);
		engine.draw(0);
		var frame = frame(engine, 1);
		assertTrue(frame.contains("mipmap " + last(engine, "a.frag")));
		assertEquals(List.of(), warnings(engine));
	}

	// A device that fails to make them: the base filter, and said.
	@Test
	public void whereTheyCannotBeMadeTheBaseFilterIsRead() {
		var device = new FakeGlDevice();
		var engine = new FakeEngine(device,
				reads("filter=linear mipmap=linear"),
				TargetFormats.of(3, ""));
		device.fail("generateMipmap", 1);
		engine.resize(8, 4);
		engine.draw(0);
		var frame = frame(engine, 1);
		int a = last(engine, "a.frag");
		assertEquals(0, mipmaps(frame));
		assertTrue(engine.device.calls.contains("sample " + a + " " + BASE));
		assertEquals(1, warnings(engine).size());
		assertTrue(warnings(engine).get(0), warnings(engine).get(0)
				.startsWith("WARNING a.frag:0 Cannot make mipmaps of a " +
						"target of 8x4 in format=rgba8, glGenerateMipmap " +
						"failed"));
	}

	@Test
	public void theRuleOfTheFormats() {
		assertNull(TargetFormats.of(3, "").noMipmaps(Format.RGBA16F, 6, 4));
		assertNull(TargetFormats.of(2, "").noMipmaps(Format.RGBA8, 8, 4));
		assertTrue(TargetFormats.of(2, "").noMipmaps(Format.RGBA8, 6, 4)
				.english()
				.contains("power of two"));
		assertTrue(TargetFormats.of(2, "GL_OES_texture_half_float " +
				"GL_EXT_color_buffer_half_float").noMipmaps(Format.RGBA16F,
				8, 4).english().contains("OES_texture_half_float_linear"));
		assertEquals("format=rgba32f is read with filter=nearest only",
				TargetFormats.of(3, "GL_EXT_color_buffer_float")
						.noMipmaps(Format.RGBA32F, 8, 4).english());
		assertNull(TargetFormats.of(2, "GL_OES_texture_half_float " +
				"GL_OES_texture_half_float_linear").noMipmaps(
				Format.RGBA16F, 8, 4));
	}

	// main.frag reads a.frag with these options.
	@NonNull
	private static Preparation reads(@NonNull String options) {
		return prepare(
				"main.frag", lines(
						"#pragma se input \"a.frag\" " + options,
						"uniform sampler2D a;",
						MAIN),
				"a.frag", MAIN);
	}

	// The draws and mipmaps of one frame.
	@NonNull
	private static List<String> frame(@NonNull FakeEngine engine,
			float time) {
		var calls = engine.device.calls;
		int from = calls.size();
		engine.draw(time);
		var frame = new ArrayList<String>();
		for (var call : calls.subList(from, calls.size())) {
			if (call.startsWith("draw ") || call.startsWith("mipmap ")) {
				frame.add(call);
			}
		}
		return frame;
	}

	private static int mipmaps(@NonNull List<String> calls) {
		int count = 0;
		for (var call : calls) {
			if (call.startsWith("mipmap ")) {
				++count;
			}
		}
		return count;
	}

	private static int last(@NonNull FakeEngine engine, @NonNull String file) {
		var draws = engine.draws(file);
		return draws.get(draws.size() - 1).target();
	}

	@NonNull
	private static List<String> warnings(@NonNull FakeEngine engine) {
		var warnings = new ArrayList<String>();
		for (var d : engine.diagnostics) {
			if (d.severity() == ProjectDiagnostic.Severity.WARNING) {
				warnings.add("WARNING " + d.file() + ":" + d.line() + " " +
						d.message());
			}
		}
		return warnings;
	}
}
