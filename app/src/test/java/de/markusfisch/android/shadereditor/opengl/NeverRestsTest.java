package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

// Files that a query finds unchanged and that go on all the same. Every
// query here says that nothing was drawn.
public class NeverRestsTest {
	private static final int FRAMES = 200;
	private static final String BODY = lines("out highp vec4 color;",
			"void main() {", "	color = vec4(0.0);", "}");
	private static final String OWN = lines(
			"#pragma se input self frame=previous",
			"uniform highp sampler2D own;");
	private static final String MASK = lines("#version 300 es",
			"#pragma se pass size=2x2", BODY);

	private final FakeGlDevice device = new FakeGlDevice();
	private FakeEngine engine;

	private void show(@NonNull String... files) {
		device.samples = 0;
		engine = new FakeEngine(device, prepare(files), TargetFormats.of(3,
				"GL_EXT_color_buffer_float"));
		assertTrue(engine.diagnostics.toString(), engine.runtime != null);
		engine.resize(8, 4);
		engine.frame.timeDelta = 1f / 60;
	}

	private int drawn(@NonNull String file, int frames, boolean watched) {
		device.draws.clear();
		for (int i = 0; i < frames; ++i) {
			engine.runtime.draw(engine.pipeline, engine.builtins(),
					engine.frame, engine.runtime.shown(null),
					Playback.Draw.FRAME, watched);
			++engine.frame.frame;
		}
		return engine.draws(file).size();
	}

	private static String main(@NonNull String file, @NonNull String how) {
		return lines("#version 300 es", "#pragma se input \"" + file + "\"" +
				how, "uniform highp sampler2D read;", BODY);
	}

	private static String tiled(@NonNull String more, @NonNull String body) {
		return lines("#version 300 es",
				"#pragma se pass where=\"mask.frag\"", more,
				"uniform highp int frame;", body);
	}

	@Test
	public void tilesThatDiscardOrTakeTurnsAreDrawn() {
		show("main.frag", main("tiles.frag", ""), "mask.frag", MASK,
				"tiles.frag", tiled("", BODY));
		drawn("tiles.frag", FRAMES, false);
		assertEquals("no tile is busy", 0, drawn("tiles.frag", 10, false));

		show("main.frag", main("tiles.frag", ""), "mask.frag", MASK,
				"tiles.frag", tiled("", BODY.replace("color =",
						"if (frame > 9) discard; color =")));
		drawn("tiles.frag", FRAMES, false);
		assertEquals(10, drawn("tiles.frag", 10, false));

		show("main.frag", main("tiles.frag", ""), "mask.frag", MASK
						.replace(BODY, OWN + BODY),
				"tiles.frag", tiled("#pragma se loop 2 \"mask.frag\"", BODY));
		drawn("tiles.frag", FRAMES, false);
		assertEquals(20, drawn("tiles.frag", 10, false));
	}

	// A list or a count tells what came since the last draw, tile or no
	// tile. That a uniform is one its name alone may say.
	@Test
	public void tilesThatReadAListOrACountAreDrawn() {
		for (var word : List.of("vec4 touchEvents[4]", "int touchEventCount",
				"int cameraBackFrameCount")) {
			show("main.frag", main("tiles.frag", ""), "mask.frag", MASK,
					"tiles.frag", tiled("uniform highp " + word + ";", BODY));
			drawn("tiles.frag", FRAMES, false);
			assertEquals(word, 10, drawn("tiles.frag", 10, false));
		}
	}

	// As the sheet of the way back does it.
	@Test
	public void anEarlierPictureThatIsPutInIsGoneOnFrom() {
		show("main.frag", main("past.frag", ""),
				"past.frag", lines("#version 300 es", OWN, BODY));
		drawn("past.frag", FRAMES, false);
		assertEquals(0, drawn("past.frag", 10, false));
		engine.runtime.showKept(Map.of());
		assertEquals(1, drawn("past.frag", 1, false));
	}

	// Its picture before becomes another when it is drawn, however equal.
	@Test
	public void whoReadsThePictureBeforeOfASeldomDrawnOneIsDrawn() {
		var reader = main("slow.frag", " frame=previous").replace(BODY,
				OWN + BODY);
		var slow = lines("#version 300 es", "#pragma se pass fps=2", OWN,
				BODY);
		show("main.frag", main("reader.frag", ""), "reader.frag", reader,
				"slow.frag", slow);
		drawn("reader.frag", FRAMES, false);
		assertEquals(10, drawn("reader.frag", 10, false));

		show("main.frag", main("reader.frag", ""), "reader.frag",
				reader.replace(" frame=previous\nuniform highp sampler2D read",
						"\nuniform highp sampler2D read"), "slow.frag", slow);
		drawn("reader.frag", FRAMES, false);
		assertEquals("reads its newest", 0, drawn("reader.frag", 10, false));
	}

	// The draw that is told late of a touch is not what the next one draws.
	@Test
	public void aTouchThatASeldomDrawnOneSeesLateIsNoRest() {
		show("main.frag", main("slow.frag", ""), "slow.frag", lines(
				"#version 300 es", "#pragma se pass fps=1", OWN,
				"uniform highp vec4 mouse;", BODY.replace("vec4(0.0)", "mouse")));
		drawn("slow.frag", 90, false);
		engine.frame.touchBegan = true;
		drawn("slow.frag", 1, false);
		engine.frame.touchBegan = false;
		assertEquals("late, and once more without it", 2,
				drawn("slow.frag", 110, false));
		drawn("slow.frag", FRAMES, false);
		assertEquals(0, drawn("slow.frag", FRAMES, false));
	}

	// It gets a texture of its own for that, with nothing in it.
	@Test
	public void aFileThatSharesTexturesIsDrawnWhenItIsLookedAt() {
		show("main.frag", main("second.frag", ""),
				"second.frag", main("first.frag", ""),
				"first.frag", main("past.frag", ""),
				"past.frag", lines("#version 300 es", OWN, BODY));
		drawn("first.frag", FRAMES, false);
		assertEquals(1, drawn("first.frag", 10, true));
	}

	@Test
	public void aSoundIsDrawnInEveryBlock() {
		show("main.frag", lines("#version 300 es", OWN,
				"#pragma se output format=rgba32f", BODY));
		var pixels = ByteBuffer.allocateDirect(1 << 16).asFloatBuffer();
		for (int i = 0; i < 10; ++i) {
			engine.runtime.drawBlock(engine.builtins(), engine.frame, false,
					pixels);
		}
		assertEquals(10, engine.draws("main.frag").size());
		for (var draw : device.draws) {
			assertTrue("the pixels are read from what is bound",
					!device.compares(draw));
		}
	}

	// Nobody waits for a driver that never says, and nothing piles up.
	@Test
	public void withoutAnAnswerAllIsDrawnAndNoMoreIsAsked() {
		show("main.frag", lines("#version 300 es", OWN, BODY));
		device.samples = -1;
		assertEquals(FRAMES, drawn("main.frag", FRAMES, false));
		assertEquals(1, device.draws.stream().filter(device::compares)
				.count());
	}
}
