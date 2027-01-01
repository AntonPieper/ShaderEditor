package de.markusfisch.android.shadereditor.opengl;

import static android.view.MotionEvent.ACTION_MOVE;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.Ran;

// What the passes cost the GPU, by a timer that answers late, not at all
// or nonsense, through the engine as the sheet asks it.
public class PassTimerTest {
	private static final long MS = 1_000_000;
	private static final long FRAME = 1_000_000_000L / 60;

	// The running pass, told by its uniform time.
	private static final String MAIN = lines(
			"#pragma se input \"sim.frag\"",
			"uniform sampler2D sim;",
			"uniform float time;",
			"void main() { gl_FragColor = texture2D(sim, vec2(time)); }");
	private static final String SIM = lines(
			"uniform int frame;",
			"void main() { gl_FragColor = vec4(float(frame)); }");

	// The GPU: a draw of main.frag takes 5 ms, any other 2 ms.
	private static final class Gpu extends FakeGlDevice {
		private record Asked(int from, int to, int frame) {
		}

		final Map<Integer, Asked> queries = new HashMap<>();
		int frame;
		// After how many frames it answers.
		int latency = 3;
		// What it makes of the time a query took.
		double factor = 1;
		boolean disjoint;
		// The whole frame's work is counted in its last pass, as on a GPU
		// that ends all passes at once.
		boolean moved;
		int made;
		int begun;
		private int running;
		private int from;

		Gpu() {
			extensions = "GL_OES_a GL_EXT_disjoint_timer_query GL_OES_b";
		}

		@Override
		int createQuery() {
			++made;
			queries.put(made, new Asked(0, 0, 0));
			return made;
		}

		@Override
		void deleteQuery(int query) {
			assertTrue(queries.containsKey(query));
			queries.remove(query);
		}

		@Override
		void beginTimer(int query) {
			assertEquals("one at a time", 0, running);
			assertTrue(queries.containsKey(query));
			running = query;
			from = draws.size();
			++begun;
		}

		@Override
		void endTimer() {
			queries.put(running, new Asked(from, draws.size(), frame));
			running = 0;
		}

		@Override
		long takeTime(int query) {
			var asked = queries.get(query);
			if (frame - asked.frame < latency) {
				return -1;
			}
			long nanos = 0;
			for (var draw : draws.subList(asked.from, asked.to)) {
				boolean main = draw.uniforms().containsKey("time");
				nanos += (moved ? main ? 7 : 0 : main ? 5 : 2) * MS;
			}
			queries.put(query, new Asked(0, 0, 0));
			return (long) (nanos * factor);
		}

		// Whether nobody waits for an answer: one kept was read.
		boolean isIdle() {
			for (var asked : queries.values()) {
				if (asked.to > 0) {
					return false;
				}
			}
			return true;
		}

		@Override
		boolean wasDisjoint() {
			return disjoint;
		}
	}

	private final Gpu gpu = new Gpu();
	private final ShaderEngine engine = new ShaderEngine(new Host(), gpu);
	private final List<Long> due = new ArrayList<>();
	private final ShaderEngine.PassWatcher watcher =
			new ShaderEngine.PassWatcher() {
				@Override
				public void onPictures(@NonNull List<PassPicture> pictures) {
				}

				@Override
				public void onTimes(@NonNull PassTimes told) {
					times = told;
					++tellings;
				}
			};
	private PassTimes times;
	private int tellings;
	private long now = 5_000_000_000L;
	private long step = FRAME;

	@Before
	public void show() {
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	@Test
	public void eachPassHasItsTimeAndTheyAddUp() {
		watch("main.frag", MAIN, "sim.frag", SIM);
		assertEquals(PassTimes.NONE, times);
		frames(70);
		assertCosts(5, 2);
		// At most once a second.
		assertEquals(2, tellings);
	}

	@Test
	public void theRunsAndTurnsOfAPassAreOneTime() {
		watch("main.frag", MAIN, "sim.frag",
				lines("#pragma se pass steps=4", SIM));
		frames(70);
		assertCosts(5, 8);
	}

	// Half the frames draw it: half its time a frame. One in twenty is
	// timed too, whichever frames those are.
	@Test
	public void aPassHeldPaysForTheFramesThatDrawIt() {
		for (int fps : new int[]{30, 3}) {
			watch("main.frag", MAIN, "sim.frag",
					lines("#pragma se pass fps=" + fps, SIM));
			frames(400);
			assertTrue(times.toString(), times.available());
			assertEquals(2e6 * fps / 60, cost("sim.frag"), 1e4);
			assertEquals(5 * MS, cost("main.frag"));
		}
	}

	// From 60 frames a second to 30, a pass of fps=30 is drawn in every
	// frame, and its time says so soon.
	@Test
	public void aShareIsOfTheLastFrames() {
		watch("main.frag", MAIN, "sim.frag",
				lines("#pragma se pass fps=30", SIM));
		frames(300);
		assertEquals(1e6, cost("sim.frag"), 2e4);
		step = 1_000_000_000L / 30;
		frames(150);
		assertEquals(2e6, cost("sim.frag"), 4e4);
	}

	// From 30 to 120: 5 + 10 / 4 ms of 8.3 are plausible all the time.
	@Test
	public void aHigherLimitDoesNotRefuseTheTimer() {
		step = 1_000_000_000L / 30;
		watch("main.frag", MAIN, "sim.frag",
				lines("#pragma se pass fps=30 steps=5", SIM));
		frames(300);
		assertCosts(5, 10);
		step = 1_000_000_000L / 120;
		for (int i = 0; i < 1500; ++i) {
			frames(1);
			assertTrue("frame " + i, times.available());
		}
	}

	// It is drawn when the sheet opens and never again.
	@Test
	public void aPassThatStandsCostsNothing() {
		watch("main.frag", MAIN, "sim.frag", lines("uniform vec2 resolution;",
				"void main() { gl_FragColor = resolution.xyxy; }"));
		frames(70);
		assertCosts(5, 0);
	}

	@Test
	public void aFrameInAboutTenIsTimed() {
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(199);
		assertEquals(40, gpu.begun);
		// Those answered are asked again.
		assertEquals(2, gpu.made);
	}

	@Test
	public void lateAnswersAreReadWhenTheyCome() {
		gpu.latency = 25;
		watch("main.frag", MAIN, "sim.frag", SIM);
		int finished = finished();
		frames(130);
		assertCosts(5, 2);
		assertEquals("never waited for", finished, finished());
	}

	@Test
	public void aTimerThatNeverAnswersIsNotAvailable() {
		gpu.latency = Integer.MAX_VALUE;
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(120);
		assertEquals(PassTimes.NONE, times);
		frames(80);
		assertRefused();
	}

	@Test
	public void timesThatAreDisjointAreDropped() {
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(70);
		gpu.disjoint = true;
		gpu.factor = 3;
		frames(20);
		gpu.disjoint = false;
		gpu.factor = 1;
		frames(120);
		assertCosts(5, 2);
	}

	@Test
	public void aTimerThatIsAlwaysDisjointIsNotAvailable() {
		// Also where the next frame is timed before this one is answered.
		for (int latency : new int[]{3, 12}) {
			gpu.latency = latency;
			gpu.disjoint = true;
			watch("main.frag", MAIN, "sim.frag", SIM);
			frames(200);
			assertEquals("not yet", PassTimes.NONE, times);
			frames(250);
			assertRefused();
			engine.watchPasses(null);
			frames(1);
		}
	}

	// As while the clocks of the GPU change.
	@Test
	public void aSecondOfDisjointTimesEndsNothing() {
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(300);
		gpu.disjoint = true;
		for (int i = 0; i < 100; ++i) {
			frames(1);
			assertTrue(times.available());
		}
		gpu.disjoint = false;
		frames(150);
		assertCosts(5, 2);
	}

	// Also where no frame came between, and nothing is told as refused
	// that was not asked again.
	@Test
	public void openedAgainItIsAskedAgain() {
		for (boolean frame : new boolean[]{true, false}) {
			gpu.disjoint = true;
			watch("main.frag", MAIN, "sim.frag", SIM);
			frames(450);
			assertRefused();
			gpu.disjoint = false;
			engine.watchPasses(null);
			if (frame) {
				frames(1);
			}
			engine.watchPasses(new ShaderEngine.PassWatcher() {
				@Override
				public void onPictures(@NonNull List<PassPicture> pictures) {
				}

				@Override
				public void onTimes(@NonNull PassTimes told) {
					assertTrue(told.available());
					times = told;
				}
			});
			frames(70);
			assertCosts(5, 2);
			engine.watchPasses(null);
			frames(1);
		}
	}

	@Test
	public void aTimerThatSaysZeroIsNotAvailable() {
		gpu.factor = 0;
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(450);
		assertRefused();
	}

	// It is neither free nor not drawn: nobody knows its time.
	@Test
	public void aDrawnPassToldAsZeroHasNoNumber() {
		gpu.moved = true;
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(130);
		assertEquals(new PassTimes(true, Map.of(path("main.frag"), 7 * MS,
				path("sim.frag"), PassTimes.UNKNOWN), 7 * MS), times);
	}

	// At 144 Hz, and at once after it was opened.
	@Test
	public void aPassDrawnOnceASecondKeepsItsNumber() {
		step = 1_000_000_000L / 144;
		for (int phase = 0; phase < 144; phase += 12) {
			engine.watchPasses(null);
			plan("main.frag", MAIN, "sim.frag",
					lines("#pragma se pass fps=1", SIM));
			frames(phase);
			engine.watchPasses(watcher);
			int known = 0;
			for (int i = 0; i < 1000; ++i) {
				if (i == 700) {
					engine.setPaused(true);
					frames(1);
					engine.setPaused(false);
				}
				frames(1);
				if (!times.costs().isEmpty()) {
					++known;
					assertEquals("frame " + i + " of " + phase, 2e6 / 144,
							cost("sim.frag"), 8e3);
				}
			}
			assertTrue(phase + ": " + known, known > 700);
		}
	}

	// 7 ms a frame are said to be 28 of the 16.7 there were.
	@Test
	public void timesLongerThanTheFramesAreNotAvailable() {
		gpu.factor = 4;
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(500);
		assertRefused();
	}

	// A picture that becomes ten times as heavy keeps its times.
	@Test
	public void aSlowPictureIsPlausible() {
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(130);
		gpu.factor = 10;
		for (int i = 0; i < 200; ++i) {
			now += 70 * MS - FRAME;
			frames(1);
		}
		assertCosts(50, 20);
	}

	@Test
	public void withoutATimerNothingIsAsked() {
		gpu.extensions = "GL_EXT_disjoint_timer_query_webgl2";
		watch("main.frag", MAIN, "sim.frag", SIM);
		assertEquals(PassTimes.UNAVAILABLE, times);
		frames(30);
		assertEquals(0, gpu.made);
	}

	@Test
	public void closedItDoesNothingAndLeavesNothing() {
		plan("main.frag", MAIN, "sim.frag", SIM);
		frames(30);
		assertEquals(0, gpu.made);
		engine.watchPasses(watcher);
		// Closed while the GPU still owes an answer.
		frames(2);
		assertFalse(gpu.queries.isEmpty());
		engine.watchPasses(null);
		frames(1);
		assertTrue(gpu.queries.isEmpty());
		int begun = gpu.begun;
		int before = tellings;
		frames(30);
		assertEquals(begun, gpu.begun);
		assertEquals(before, tellings);
	}

	// The answers owed are the old plan's.
	@Test
	public void anotherPlanStartsWithoutTimes() {
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(71);
		var before = List.copyOf(gpu.queries.keySet());
		plan("main.frag", MAIN, "sim.frag",
				lines("#pragma se pass steps=2", SIM));
		assertEquals(PassTimes.NONE, times);
		assertFalse(before.isEmpty());
		frames(70);
		assertCosts(5, 4);
	}

	@Test
	public void anotherSizeStartsWithoutTimes() {
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(70);
		engine.onSurfaceChanged(4, 8);
		gpu.factor = 2;
		frames(70);
		assertCosts(10, 4);
	}

	@Test
	public void whilePausedTheLastTimesStay() {
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(65);
		engine.setPaused(true);
		frames(1);
		assertTrue(gpu.isIdle());
		int begun = gpu.begun;
		gpu.factor = 2;
		for (int i = 0; i < 40; ++i) {
			engine.step();
			frames(1);
		}
		assertCosts(5, 2);
		assertEquals(begun, gpu.begun);
		now += 60_000 * MS;
		engine.setPaused(false);
		frames(1);
		assertCosts(5, 2);
		frames(130);
		assertCosts(10, 4);
	}

	// Its queries are gone with it; the next is asked anew whether it
	// can be believed.
	@Test
	public void aLostContextLeavesNoQueryBehind() {
		gpu.disjoint = true;
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(450);
		assertRefused();
		gpu.disjoint = false;
		frames(2);
		engine.onHidden();
		gpu.queries.clear();
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		frames(71);
		assertCosts(5, 2);
		engine.onHidden();
		gpu.queries.clear();
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		frames(70);
		assertCosts(5, 2);
	}

	// What a wallpaper counts in this many frames.
	private Ran ran(int frames) {
		frames(1);
		engine.takeCounts();
		frames(frames);
		return new Ran(path("main.frag"), "", 0, engine.takeCounts());
	}

	@Test
	public void aWallpaperCountsTheGpusShareWithoutASheet() {
		engine.startCounts();
		plan("main.frag", MAIN, "sim.frag", SIM);
		var ran = ran(600);
		assertEquals(7f / (1000f / 60), ran.gpuShare(), .001f);
		assertEquals(600, ran.counts()[Ran.PICTURES]);
		// A pass drawn in every tenth is neither always nor never hit.
		plan("main.frag", MAIN, "sim.frag",
				lines("#pragma se pass fps=6", SIM));
		assertEquals(5.2f / (1000f / 60), ran(600).gpuShare(), .003f);
		int begun = gpu.begun;
		frames(200);
		assertEquals(40, gpu.begun - begun, 2);
	}

	// What the sheet has no times for, the record has no share of.
	@Test
	public void noShareWhereTheSheetWouldHaveNoTimes() {
		engine.startCounts();
		plan("main.frag", MAIN, "sim.frag", SIM);
		gpu.disjoint = true;
		assertEquals(-1, ran(600).gpuShare(), 0);
		gpu.disjoint = false;
		for (double factor : new double[]{0, 4}) {
			engine.onContextCreated(3);
			engine.onSurfaceChanged(8, 4);
			gpu.factor = factor;
			var ran = ran(600);
			assertEquals("" + factor, -1, ran.gpuShare(), .0);
			assertEquals(60, ran.perSecond(), .1f);
			// Believed at first, which is not what it took.
			assertTrue(factor == 0 || ran.counts()[Ran.TIMED] > 0);
		}
		gpu.factor = 1;
		gpu.extensions = "";
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		int begun = gpu.begun;
		assertEquals(-1, ran(600).gpuShare(), 0);
		assertEquals(begun, gpu.begun);
	}

	// Else the share would hang on what was the wallpaper before.
	@Test
	public void aTimerRefusedUnderOneShaderIsAskedAnewForTheNext() {
		engine.startCounts();
		plan("main.frag", MAIN, "sim.frag", SIM);
		gpu.factor = 4;
		assertEquals(-1, ran(600).gpuShare(), 0);
		int begun = gpu.begun;
		frames(100);
		assertEquals("refused", begun, gpu.begun);
		gpu.factor = 1;
		plan("main.frag", MAIN + "// another\n", "sim.frag", SIM);
		assertEquals(7f / (1000f / 60), ran(600).gpuShare(), .001f);
	}

	// Only the sheet has more drawn to know the times.
	@Test
	public void theCountAsksAPictureThatRestsForNothing() {
		var dues = new ArrayList<List<Long>>();
		for (boolean counts : new boolean[]{false, true}) {
			if (counts) {
				engine.startCounts();
			}
			engine.setPacer(new ShaderEngine.Pacer() {
				@Override
				public void onPace(int fps, boolean rests) {
				}

				@Override
				public void onFrameDue(long at) {
					due.add(at == Long.MAX_VALUE ? at : at - now);
				}
			});
			due.clear();
			// Drawn again when touched, so its timer would like to know.
			plan("main.frag", lines("uniform vec2 touch;",
					"void main() { gl_FragColor = touch.xyxy; }"));
			frames(20);
			dues.add(List.copyOf(due));
		}
		assertFalse(dues.get(0).isEmpty());
		assertEquals(dues.get(0), dues.get(1));
	}

	// Frames are asked for until the GPU answered and it was told.
	@Test
	public void aPictureThatRestsGetsItsTimes() {
		for (int latency : new int[]{3, 12, 40}) {
			gpu.latency = latency;
			assertEquals(latency + " frames", 2 * MS, rest(20 + 2 * latency)
					.costs().get(path("main.frag")).longValue());
		}
	}

	// While a finger moves on it, it is timed as one that runs.
	@Test
	public void aPictureThatRestsIsTimedAnewWhereItChanges() {
		rest(100);
		int begun = gpu.begun;
		gpu.factor = 2;
		for (int i = 0; i < 130; ++i) {
			engine.pointer(new Touch(i == 0 ? Touch.DOWN : ACTION_MOVE,
					new float[]{2f, 1f, 1f}, 1));
			frames(1);
		}
		assertTrue(gpu.begun - begun >= 10);
		assertEquals(4 * MS, cost("main.frag"));
	}

	@Test
	public void openedOnPauseItKnowsNothing() {
		plan("main.frag", MAIN, "sim.frag", SIM);
		engine.setPaused(true);
		frames(1);
		engine.watchPasses(watcher);
		frames(5);
		assertEquals(PassTimes.NONE, times);
		assertEquals(0, gpu.begun);
	}

	// It is asked until it is refused, and then the picture rests.
	@Test
	public void aPictureThatRestsIsToldThatThereIsNoTimer() {
		gpu.disjoint = true;
		for (int latency : new int[]{3, 12}) {
			gpu.latency = latency;
			assertEquals(PassTimes.UNAVAILABLE, rest(400));
		}
	}

	private final ShaderEngine.Pacer pacer = new ShaderEngine.Pacer() {
		@Override
		public void onPace(int fps, boolean rests) {
		}

		@Override
		public void onFrameDue(long at) {
			due.add(at);
		}
	};

	// What is told of a picture that rests within this many frames.
	private PassTimes rest(int most) {
		engine.watchPasses(null);
		due.clear();
		engine.setPacer(pacer);
		watch("main.frag", lines("uniform vec2 touch;",
				"void main() { gl_FragColor = touch.xyxy; }"));
		untilItRests(most);
		return times;
	}

	private void untilItRests(int most) {
		int frames = 0;
		for (long at; (at = due.get(due.size() - 1)) != Change.NEVER; ) {
			now = Math.max(now + step, at);
			++gpu.frame;
			engine.drawFrame();
			assertTrue("it rests in the end", ++frames < most);
		}
	}

	@Test
	public void aPassThatSleepsCostsNothing() {
		sleeps("uniform highp float time;");
		engine.watchPasses(watcher);
		frames(70);
		assertCostsAsleep();
	}

	// No more frames come: what it is told last is all there will be.
	@Test
	public void aPictureThatRestsWithAPassAsleepGetsItsTimes() {
		sleeps("");
		engine.setPacer(pacer);
		engine.watchPasses(watcher);
		frames(1);
		untilItRests(400);
		assertCostsAsleep();
	}

	private void assertCostsAsleep() {
		assertEquals(0L, cost("world.frag"));
		assertEquals(0L, cost("mask.frag"));
		assertTrue(cost("main.frag") > 0);
	}

	private void sleeps(@NonNull String more) {
		gpu.samples = 0;
		plan("main.frag", lines("#version 300 es",
				"#pragma se input \"world.frag\"",
				"uniform highp sampler2D world;", more,
				"out highp vec4 c;", "void main() {}"),
				"world.frag", lines("#version 300 es",
				"#pragma se pass size=8x8 where=\"mask.frag\"",
				"out highp vec4 c;", "void main() {}"),
				"mask.frag", lines("#version 300 es",
				"#pragma se pass size=2x2",
				"uniform highp int pointerCount;",
				"out highp vec4 c;", "void main() {}"));
		frames(40);
		int from = gpu.draws.size();
		frames(1);
		for (var draw : gpu.draws.subList(from, gpu.draws.size())) {
			assertEquals("only the running pass", "8x4", draw.viewport());
		}
	}

	private int finished() {
		return (int) gpu.calls.stream().filter("finish"::equals).count();
	}

	private long cost(@NonNull String file) {
		return times.costs().get(path(file));
	}

	private void assertCosts(long main, long sim) {
		assertEquals(new PassTimes(true, Map.of(path("main.frag"), main * MS,
				path("sim.frag"), sim * MS), (main + sim) * MS), times);
	}

	// It is left alone from then on.
	private void assertRefused() {
		assertEquals(PassTimes.UNAVAILABLE, times);
		assertTrue(gpu.queries.isEmpty());
		int begun = gpu.begun;
		frames(30);
		assertEquals(begun, gpu.begun);
	}

	private void watch(@NonNull String... files) {
		plan(files);
		engine.watchPasses(watcher);
		frames(1);
	}

	private void plan(@NonNull String... files) {
		engine.setPlan(prepare(files), 1f, "main.frag", null);
		frames(2);
	}

	private void frames(int count) {
		for (int i = 0; i < count; ++i) {
			now += step;
			++gpu.frame;
			engine.drawFrame();
		}
	}

	private final class Host implements EngineHost {
		@NonNull
		@Override
		public Context context() {
			throw new UnsupportedOperationException();
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			return false;
		}

		@Override
		public boolean onNotificationAccessNeeded() {
			return false;
		}

		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}

		@Override
		public long nanoTime() {
			return now;
		}
	}
}
