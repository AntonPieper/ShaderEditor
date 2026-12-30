package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

// Which pictures rest until something they read changes, and which of
// their passes are drawn when it did.
public class RestingPictureTest {
	private static final String DAYTIME = lines(
			"uniform vec3 daytime;",
			"void main() { gl_FragColor = daytime.xyzz; }");
	private static final String TIME = lines(
			"uniform float time;",
			"void main() { gl_FragColor = vec4(time); }");
	private static final String SIZE = lines(
			"uniform vec2 resolution;",
			"void main() { gl_FragColor = resolution.xyxy; }");

	@Test
	public void aPictureChangesWhenAPassThatRunsDoes() {
		assertEquals(EnumSet.of(Change.BUILD, Change.CLOCK_SECOND),
				engine("main.frag", DAYTIME).runtime.changes());
		assertEquals(EnumSet.of(Change.BUILD, Change.CLOCK,
				Change.CLOCK_SECOND), engine("main.frag", reads(DAYTIME, ""),
				"back.frag", TIME).runtime.changes());
		// What nothing runs does not count.
		assertEquals(EnumSet.of(Change.BUILD, Change.CLOCK_SECOND),
				engine("main.frag", DAYTIME, "back.frag", TIME).runtime
						.changes());
	}

	// OpenGL ES 2.0 cannot say whether it stands; from 3.0 on the engine
	// asks (RestTest).
	@Test
	public void aPreviousPictureIsAnotherInEveryFrameOnES2() {
		String backbuffer = lines(
				"uniform sampler2D backbuffer;",
				"void main() {",
				"	gl_FragColor = texture2D(backbuffer, vec2(0.0));",
				"}");
		assertTrue(new FakeEngine(prepare("main.frag", backbuffer), 2)
				.runtime.changes().contains(Change.ALWAYS));
		assertEquals(EnumSet.of(Change.BUILD), engine("main.frag",
				backbuffer).runtime.changes());
		assertEquals(EnumSet.of(Change.BUILD, Change.CLOCK_SECOND),
				engine("main.frag", reads(DAYTIME, " frame=previous"),
						"back.frag", SIZE).runtime.changes());
	}

	// A shader that draws only what a pass starts as runs once.
	@Test
	public void aFirstFrameDoesNotCount() {
		assertEquals(EnumSet.of(Change.BUILD, Change.CLOCK_SECOND),
				engine("main.frag", reads(DAYTIME, ""), "back.frag",
						lines("#pragma se output initial=\"seed.frag\"", SIZE),
						"seed.frag", TIME).runtime.changes());
	}

	// What reads only its size is drawn once, until it has new targets,
	// Restart asks for it, or the paused frame is drawn again.
	@Test
	public void aPassThatStandsIsDrawnOnce() {
		var engine = engine("main.frag", reads(TIME, ""), "back.frag", SIZE);
		engine.resize(8, 4);
		for (int i = 0; i < 4; ++i) {
			engine.draw(i);
		}
		assertEquals(1, engine.draws("back.frag").size());
		assertEquals(4, engine.draws("main.frag").size());
		// It is still what the others read.
		int unit = engine.unit("main.frag", "back");
		int target = engine.draws("back.frag").get(0).target();
		for (var draw : engine.draws("main.frag")) {
			assertEquals(target, (int) draw.units().get(unit));
		}
		engine.runtime.restart();
		engine.draw(0);
		assertEquals(2, engine.draws("back.frag").size());
		engine.resize(4, 2);
		engine.draw(1);
		engine.draw(2);
		assertEquals(3, engine.draws("back.frag").size());
		engine.runtime.draw(engine.pipeline, engine.builtins(), engine.frame,
				engine.runtime.shown(null), Playback.Draw.AGAIN,
				false);
		assertEquals(4, engine.draws("back.frag").size());
	}

	// Neither its own fps= nor another pass's draws it again, and it holds
	// nothing back.
	@Test
	public void aPassThatStandsIsDrawnOnceWhateverTheOthersAsk() {
		for (String fps : new String[]{"", "#pragma se pass fps=1\n"}) {
			var engine = engine("main.frag", lines(
					"#pragma se input \"fall.frag\"",
					"uniform sampler2D fall;", reads(SIZE, "")),
					"back.frag", fps + SIZE,
					"fall.frag", "#pragma se pass fps=20\n" + TIME);
			engine.resize(8, 4);
			for (int i = 0; i < 120; ++i) {
				engine.frame.timeDelta = 1f / 60;
				engine.draw(i / 60f);
				assertEquals(i % 3 != 0, engine.runtime.holds());
			}
			assertEquals(1, engine.draws("back.frag").size());
			assertEquals(40, engine.draws("fall.frag").size());
			assertEquals(120, engine.draws("main.frag").size());
		}
	}

	@Test
	public void whatReadsAPassThatChangesIsDrawnWithIt() {
		var engine = engine("main.frag", reads(SIZE, ""), "back.frag", TIME);
		engine.resize(8, 4);
		for (int i = 0; i < 3; ++i) {
			engine.draw(i);
		}
		assertEquals(3, engine.draws("back.frag").size());
		assertEquals(3, engine.draws("main.frag").size());
	}

	// A build that goes on into the same targets has another text.
	@Test
	public void theNextBuildDrawsWhatStandsItself() {
		var engine = engine("main.frag", SIZE);
		engine.resize(8, 4);
		engine.draw(0);
		var next = new FakeEngine(engine.device, prepare("main.frag", SIZE),
				TargetFormats.of(3, ""));
		next.frame.width = next.frame.surfaceWidth = 8;
		next.frame.height = next.frame.surfaceHeight = 4;
		next.runtime.createTargets(8, 4, engine.runtime, new ArrayList<>());
		next.draw(1);
		next.draw(2);
		assertEquals(1, next.draws("main.frag").size());
	}

	// The frame came for a change the pass has not seen: one more. Where
	// nothing it reads changed, none.
	@Test
	public void aPassThatWasNotDueAsksForAnotherFrame() {
		for (boolean touched : new boolean[]{true, false}) {
			var engine = engine("main.frag", reads(DAYTIME, ""), "back.frag",
					lines("#pragma se pass fps=2", "uniform vec2 touch;",
							"void main() { gl_FragColor = touch.xyxy; }"));
			engine.resize(8, 4);
			var held = new ArrayList<Boolean>();
			for (float delta : new float[]{.016f, 1f, .1f, .1f, .4f}) {
				engine.frame.timeDelta = delta;
				engine.frame.touchX += touched ? 1 : 0;
				engine.draw(0);
				held.add(engine.runtime.holds());
			}
			assertEquals(List.of(false, false, touched, touched, false), held);
		}
	}

	// A pass with fps= counts all of the time between two frames that
	// came for a change, and a Step after it is no longer than any.
	@Test
	public void restingTheTimeBetweenFramesIsCountedWhole() {
		long second = 1000000000L;
		var inputs = new EngineInputs();
		inputs.resize(8, 4);
		inputs.restart(1f, 0);
		inputs.setRests(true);
		inputs.capture(0, 3f);
		assertEquals(3f, inputs.capture(3 * second, 3f).timeDelta, 0f);
		inputs.setPaused(true, 3 * second);
		assertEquals(EngineInputs.LONGEST_TIME_DELTA, inputs.capture(
				Playback.Draw.STEP, 4 * second, 3f).timeDelta, 0f);
		inputs.setPaused(false, 5 * second);
		// The rate is of frames that follow each other.
		inputs.setRests(false);
		assertEquals(EngineInputs.FIRST_FRAME_RATE, inputs.capture(
				9 * second, 3f).frameRate, 0f);
	}

	@Test
	public void itTellsOnceThatItIsDrawnOnChange() {
		var rate = new FrameRateReport();
		rate.start();
		assertEquals(FrameRateReport.ON_CHANGE, rate.rests());
		assertEquals(FrameRateReport.NOTHING, rate.rests());
		rate.start();
		assertEquals(FrameRateReport.ON_CHANGE, rate.rests());
		assertEquals(0, rate.none());
	}

	@NonNull
	private static FakeEngine engine(@NonNull String... files) {
		return new FakeEngine(prepare(files), 3);
	}

	@NonNull
	private static String reads(@NonNull String text, @NonNull String how) {
		return lines("#pragma se input \"back.frag\"" + how,
				"uniform sampler2D back;", text);
	}
}
