package de.markusfisch.android.shadereditor.opengl;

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
				nanos += (draw.uniforms().containsKey("time") ? 5 : 2) * MS;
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
		gpu.disjoint = true;
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(130);
		assertRefused();
	}

	@Test
	public void aTimerThatSaysZeroIsNotAvailable() {
		gpu.factor = 0;
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(130);
		assertRefused();
	}

	// 7 ms a frame are said to be 28 of the 16.7 there were.
	@Test
	public void timesLongerThanTheFramesAreNotAvailable() {
		gpu.factor = 4;
		watch("main.frag", MAIN, "sim.frag", SIM);
		frames(200);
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
		frames(130);
		assertRefused();
		gpu.disjoint = false;
		frames(2);
		engine.onContextLost();
		gpu.queries.clear();
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		frames(71);
		assertCosts(5, 2);
		engine.onContextLost();
		gpu.queries.clear();
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		frames(70);
		assertCosts(5, 2);
	}

	// Frames are asked for until the GPU answered and it was told.
	@Test
	public void aPictureThatRestsGetsItsTimes() {
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
			}

			@Override
			public void onFrameDue(long at) {
				due.add(at);
			}
		});
		watch("main.frag", lines("uniform vec2 touch;",
				"void main() { gl_FragColor = touch.xyxy; }"));
		int frames = 0;
		for (long at; (at = due.get(due.size() - 1)) != Change.NEVER; ) {
			now = Math.max(now, at);
			++gpu.frame;
			engine.drawFrame();
			assertTrue("it rests in the end", ++frames < 20);
		}
		assertEquals(2 * MS, cost("main.frag"));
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
			now += FRAME;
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
