package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

// The speed of the clock (SPEC 3.3, ENGINE 2.7): the frames' times are
// handed in, so nothing here waits.
public class SpeedClockTest {
	private static final float EPSILON = 1e-5f;
	private static final long SECOND = 1000000000L;
	private static final long FRAME = SECOND / 10;

	@Test
	public void timeAndItsDeltaGoBySpeedAndTheRestStays() {
		var inputs = started();
		inputs.setSpeed(2f);
		long now = 0;
		// The frame that is told is the last of the speed before.
		assertEquals(.1f, inputs.capture(now += FRAME, 3f).time, EPSILON);
		var in = inputs.capture(now += FRAME, 3f);
		assertEquals(.1f + .2f, in.time, EPSILON);
		in = inputs.capture(now += FRAME, 3f);
		assertEquals(.5f, in.time, EPSILON);
		assertEquals(.2f, in.timeDelta * in.speed, EPSILON);
		assertEquals(2, in.frame);
		assertEquals(.2f, in.runtime, EPSILON);
	}

	// An hour in, a new speed goes on from the time it was: no jump.
	@Test
	public void aNewSpeedGoesOnFromWhereTimeWas() {
		var inputs = started();
		long now = 0;
		float last = 0;
		for (int i = 0; i < 36000; ++i) {
			last = inputs.capture(now += FRAME, 3f).time;
		}
		assertEquals(3600f, last, .01f);
		inputs.setSpeed(.9f);
		var in = inputs.capture(now += FRAME, 3f);
		// This frame is the last of the speed before.
		assertEquals(last + .1f, in.time, .01f);
		last = in.time;
		in = inputs.capture(now += FRAME, 3f);
		assertEquals(last + .09f, in.time, .001f);
		assertEquals(.09f, in.timeDelta * in.speed, 1e-4f);
		// And back, at once.
		inputs.setSpeed(1f);
		last = inputs.capture(now += FRAME, 3f).time;
		assertEquals(last + .1f, inputs.capture(now += FRAME, 3f).time,
				.001f);
	}

	@Test
	public void zeroStandsWhileTheRestGoesOn() {
		var inputs = started();
		long now = 0;
		inputs.capture(now += SECOND, 3f);
		inputs.setSpeed(0f);
		float time = inputs.capture(now += SECOND, 3f).time;
		assertEquals(2f, time, EPSILON);
		FrameInputs in = null;
		for (int i = 0; i < 5; ++i) {
			in = inputs.capture(now += 7 * SECOND, 3f);
			assertEquals(time, in.time, 0f);
			assertEquals(0f, in.timeDelta * in.speed, 0f);
			assertEquals(i + 2, in.frame);
		}
		// What is not the clock's goes on.
		assertEquals(36f, in.runtime, EPSILON);
		// It goes on from where it stood, whatever time went by.
		inputs.setSpeed(1f);
		inputs.capture(now += 100 * SECOND, 3f);
		in = inputs.capture(now += SECOND, 3f);
		assertEquals(time + 1f, in.time, EPSILON);
		assertEquals(.5f, in.timeDelta * in.speed, EPSILON);
	}

	@Test
	public void aRestartAtZeroSpeedStandsAtZero() {
		var inputs = started();
		inputs.setSpeed(0f);
		inputs.capture(SECOND, 3f);
		inputs.restart(5 * SECOND);
		assertEquals(0f, inputs.capture(9 * SECOND, 3f).time, 0f);
		// The speed is the engine's, not a build's: a restart keeps it.
		inputs.setSpeed(3f);
		inputs.capture(10 * SECOND, 3f);
		inputs.restart(20 * SECOND);
		inputs.capture(21 * SECOND, 3f);
		assertEquals(6f, inputs.capture(22 * SECOND, 3f).time, EPSILON);
	}

	// Paused, a Step moves the picture by a frame of the speed it has
	// then, and play goes on from there at it.
	@Test
	public void aStepAndPlayAfterAPauseUseTheSpeedAtTheTime() {
		var inputs = started();
		long now = 0;
		inputs.capture(now += FRAME, 3f);
		assertEquals(.2f, inputs.capture(now += FRAME, 3f).time, EPSILON);
		inputs.setPaused(true, now);
		inputs.setSpeed(3f);
		var in = inputs.capture(Playback.Draw.STEP, now, 3f);
		assertEquals(.5f, in.time, EPSILON);
		assertEquals(.3f, in.timeDelta * in.speed, EPSILON);
		inputs.setSpeed(0f);
		in = inputs.capture(Playback.Draw.STEP, now, 3f);
		assertEquals(.5f, in.time, 0f);
		assertEquals(0f, in.timeDelta * in.speed, 0f);
		inputs.setSpeed(2f);
		inputs.setPaused(false, now += SECOND);
		in = inputs.capture(now += FRAME, 3f);
		// The frame of the pause at the speed, then the time that passed.
		assertEquals(.5f + .2f + .2f, in.time, EPSILON);
		assertEquals(.4f, in.timeDelta * in.speed, EPSILON);
	}

	// ftime is of time: it wraps where time reaches the period, so a
	// faster clock wraps sooner and a stopped one does not.
	@Test
	public void ftimeWrapsWithTheTimeOfTheSpeed() {
		var engine = new FakeEngine(prepare("main.frag", lines(
				"#define FTIME_PERIOD 2.0",
				"uniform float ftime;",
				"void main() { gl_FragColor = vec4(ftime); }")), 3);
		engine.resize(8, 4);
		var inputs = started();
		inputs.setSpeed(4f);
		long now = 0;
		inputs.capture(now += FRAME, 3f);
		float before = ftime(engine, inputs.capture(now += FRAME, 3f).time);
		// Time is .5 here, in a period of 2.
		assertEquals(.5f - 1, before, EPSILON);
		for (int i = 0; i < 3; ++i) {
			inputs.capture(now += FRAME, 3f);
		}
		// 2.1: wrapped once, in half a second of the wall.
		float wrapped = ftime(engine, inputs.capture(now += FRAME, 3f).time);
		assertEquals(.1f - 1, wrapped, EPSILON);
		assertTrue(wrapped < before);
		inputs.setSpeed(0f);
		float stopped = ftime(engine, inputs.capture(now += FRAME, 3f).time);
		assertEquals(stopped, ftime(engine, inputs.capture(now += 50 * SECOND,
				3f).time), 0f);
	}

	// fps= is a pace of the wall: a pass of 2 a second is drawn twice a
	// second at any speed, and told the time it went by at the speed.
	@Test
	public void aPassWithFpsKeepsThePaceOfTheWall() {
		for (float speed : new float[]{0f, .5f, 4f}) {
			var clock = new PassClock(2, 1);
			var in = new FrameInputs();
			in.speed = speed;
			in.timeDelta = .25f;
			int draws = 0;
			for (int i = 0; i < 8; ++i) {
				boolean due = clock.isDue(in);
				clock.advance(in, due);
				draws += due ? 1 : 0;
			}
			assertEquals(4, draws);
			var out = new FrameInputs();
			out.scale(in, 8, 8);
			clock.write(out, 0);
			assertEquals(speed, out.speed, 0f);
			assertEquals(.5f * speed, out.timeDelta * out.speed, EPSILON);
		}
	}

	private static float ftime(FakeEngine engine, float time) {
		engine.draw(time);
		return engine.draws("main.frag").get(
				engine.draws("main.frag").size() - 1)
				.uniforms().get("ftime")[0];
	}

	private static EngineInputs started() {
		var inputs = new EngineInputs();
		inputs.resize(100, 100);
		inputs.restart(0L);
		return inputs;
	}
}
