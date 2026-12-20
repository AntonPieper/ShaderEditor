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

// Which pictures rest until something they read changes.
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
		assertEquals(EnumSet.of(Change.BUILD, Change.ALWAYS,
				Change.CLOCK_SECOND), engine("main.frag", reads(DAYTIME, ""),
				"back.frag", TIME).runtime.changes());
		// What nothing runs does not count.
		assertEquals(EnumSet.of(Change.BUILD, Change.CLOCK_SECOND),
				engine("main.frag", DAYTIME, "back.frag", TIME).runtime
						.changes());
	}

	@Test
	public void aPreviousPictureIsAnotherInEveryFrame() {
		assertTrue(engine("main.frag", reads(DAYTIME, " frame=previous"),
				"back.frag", SIZE).runtime.changes().contains(Change.ALWAYS));
		assertTrue(engine("main.frag", lines(
				"uniform sampler2D backbuffer;",
				"void main() {",
				"	gl_FragColor = texture2D(backbuffer, vec2(0.0));",
				"}")).runtime.changes().contains(Change.ALWAYS));
	}

	// A shader that draws only what a pass starts as runs once.
	@Test
	public void aFirstFrameDoesNotCount() {
		assertEquals(EnumSet.of(Change.BUILD, Change.CLOCK_SECOND),
				engine("main.frag", reads(DAYTIME, ""), "back.frag",
						lines("#pragma se target initial=\"seed.frag\"", SIZE),
						"seed.frag", TIME).runtime.changes());
	}

	// The frame came for a change the pass may not have seen: one more.
	@Test
	public void aPassThatWasNotDueAsksForAnotherFrame() {
		var engine = engine("main.frag", reads(DAYTIME, ""), "back.frag",
				lines("#pragma se target fps=2", DAYTIME));
		engine.resize(8, 4);
		var held = new ArrayList<Boolean>();
		for (float delta : new float[]{.016f, 1f, .1f, .1f, .4f}) {
			engine.frame.timeDelta = delta;
			engine.draw(0);
			held.add(engine.runtime.holds());
		}
		assertEquals(List.of(false, false, true, true, false), held);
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
