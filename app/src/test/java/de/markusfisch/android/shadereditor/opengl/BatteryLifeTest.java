package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;
import android.os.Looper;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowLooper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// The list of the battery where things come and go (SPEC 3.2.1).
@RunWith(RobolectricTestRunner.class)
public class BatteryLifeTest extends StateFixture {
	private static final Duration SECOND_OF_ASKING = Duration.ofSeconds(1);

	@Before
	public void aBattery() {
		context = RuntimeEnvironment.getApplication();
		context.sendStickyBroadcast(new Intent(Intent.ACTION_BATTERY_CHANGED)
				.putExtra(BatteryManager.EXTRA_VOLTAGE, 3850)
				.putExtra(BatteryManager.EXTRA_TEMPERATURE, 315));
		current(-250000);
		engine = engine();
	}

	private void current(long microamperes) {
		shadowOf((BatteryManager) context.getSystemService(
				Context.BATTERY_SERVICE)).setLongProperty(
				BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, microamperes);
	}

	private static final String LISTING = lines(
			"uniform vec4 batteryReadings[4];",
			"uniform int batteryReadingCount;",
			"void main() { gl_FragColor = batteryReadings[0] + " +
					"float(batteryReadingCount); }");

	private static List<Looper> askers() {
		var askers = new ArrayList<Looper>();
		for (Looper looper : ShadowLooper.getAllLoopers()) {
			if (looper.getThread().getName().equals("battery") &&
					looper.getThread().isAlive()) {
				askers.add(looper);
			}
		}
		askers.sort((a, b) -> Long.compare(a.getThread().getId(),
				b.getThread().getId()));
		return askers;
	}

	private static ShadowLooper asking() {
		var askers = askers();
		return shadowOf(askers.get(askers.size() - 1));
	}

	private List<Integer> counts(int from) {
		var counts = new ArrayList<Integer>();
		for (var draw : device.draws.subList(from, device.draws.size())) {
			var count = draw.uniforms().get("batteryReadingCount");
			if (count != null) {
				counts.add((int) count[0]);
			}
		}
		return counts;
	}

	private int lastCount() {
		var counts = counts(0);
		return counts.get(counts.size() - 1);
	}

	@Test
	public void theEditorSaysAtTheLineThatNoCurrentIsTold() {
		current(Long.MIN_VALUE);
		engine = engine();
		var said = new ArrayList<String>();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				said.clear();
				for (var d : diagnostics) {
					said.add(d.file() + ":" + d.line() + " " + d.message());
				}
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		show(prepare("main.frag", LISTING), 1);
		asking().idle();
		frames(3);
		assertEquals(-1, lastCount());
		assertEquals(List.of("main.frag:1 No sensor batteryReadings here: " +
				"batteryReadingCount is -1"), said);
	}

	@Test
	public void oneAnswerWithoutACurrentDoesNotEndTheList() {
		show(prepare("main.frag", LISTING), 1);
		asking().idle();
		frame();
		current(Long.MIN_VALUE);
		asking().idleFor(SECOND_OF_ASKING);
		frame();
		assertEquals(0, lastCount());
		current(-100000);
		int from = device.draws.size();
		asking().idleFor(SECOND_OF_ASKING);
		frame();
		assertEquals(List.of(1), counts(from));
	}

	@Test
	public void ahundredStartsLeaveNoThread() throws Exception {
		var before = askers().size();
		for (int i = 0; i < 100; ++i) {
			var sources = new UniformSources(host());
			sources.start(BatteryReadings.KEY);
			if (i % 2 == 0) {
				sources.rest(false, true);
				sources.rest(false, false);
			}
			var thread = askers().get(askers().size() - 1).getThread();
			sources.stop();
			thread.join(10000);
			assertTrue(!thread.isAlive());
		}
		assertEquals(before, askers().size());
	}

	@Test
	public void ofTwoViewsOnlyTheDrawnOneAsks() {
		var wallpaper = new UniformSources(host());
		wallpaper.start(BatteryReadings.KEY);
		var first = asking();
		var preview = new UniformSources(host());
		preview.start(BatteryReadings.KEY);
		var second = asking();
		first.idle();
		second.idle();
		wallpaper.hide();
		first.idle();
		second.idle();
		assertEquals(Duration.ZERO, first.getNextScheduledTaskTime());
		assertTrue(!second.getNextScheduledTaskTime().isZero());
		preview.stop();
		wallpaper.stop();
	}

	@Test
	public void aStillOfAPausedViewAsksNothing() {
		// Played, hidden, drawn once while held, hidden, in sight.
		show(prepare("main.frag", LISTING), 1);
		asking().idle();
		frame();
		pause();
		engine.setPaused(true, true);
		int from = device.draws.size();
		resume();
		frame();
		asking().idleFor(Duration.ofSeconds(5));
		assertEquals(Duration.ZERO, asking().getNextScheduledTaskTime());
		for (int count : counts(from)) {
			assertTrue("" + count, count <= 1);
		}
		pause();
		engine.setPaused(false, false);
		from = device.draws.size();
		resume();
		asking().idle();
		frame();
		asking().idleFor(SECOND_OF_ASKING);
		frame();
		float[] first = null;
		for (var draw : device.draws.subList(from, device.draws.size())) {
			if (first == null &&
					draw.uniforms().get("batteryReadingCount")[0] > 0) {
				first = draw.uniforms().get("batteryReadings[0]");
			}
		}
		assertArrayEquals(new float[]{-.25f, 3.85f, 31.5f, 0},
				java.util.Arrays.copyOf(first, 4), 1e-6f);
	}

	// A state that is put back skips the lists after the asking began.
	@Test
	public void theFirstRowAfterComingBackStays() {
		show(prepare("main.frag", lines("#pragma se input self frame=previous",
				"uniform sampler2D self;", LISTING.replace("= battery",
						"= texture2D(self, vec2(0.0)) + battery"))), 1);
		for (int i = 0; i < 100; ++i) {
			asking().idle();
			frame();
			pause();
			int from = device.draws.size();
			resume();
			asking().idle();
			frame();
			int sum = 0;
			for (int count : counts(from)) {
				sum += count;
			}
			assertEquals("return " + i, 1, sum);
		}
	}

	@Test
	public void aSlowPassGetsEveryRowOnce() {
		Preparation slow = prepare("main.frag", lines(
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;", "uniform float time;",
						"void main() { gl_FragColor = " +
								"texture2D(sim, vec2(0.0)) + time; }"),
				"sim.frag", lines("#pragma se pass fps=1", LISTING));
		show(slow, 1);
		for (int i = 0; i < 8; ++i) {
			asking().idleFor(Duration.ofMillis(250));
			frame();
		}
		// To the pass's next turn, so that it has what came last.
		frames(5);
		int sum = 0;
		for (int count : counts(0)) {
			sum += count;
		}
		assertEquals(3, sum);
	}

	@Test
	public void aPictureThatListsItRestsBetweenTwoRows() {
		var due = new ArrayList<Long>();
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
			}

			@Override
			public void onFrameDue(long nanos) {
				due.add(nanos);
			}
		});
		show(prepare("main.frag", LISTING), 1);
		asking().idle();
		frames(8);
		assertEquals(Long.valueOf(Change.NEVER), due.get(due.size() - 1));
		asking().idleFor(SECOND_OF_ASKING);
		assertEquals(Long.valueOf(now), due.get(due.size() - 1));
		int from = device.draws.size();
		int frames = 0;
		while (due.get(due.size() - 1) != Change.NEVER && frames < 20) {
			frame();
			++frames;
		}
		// The one with the row and the one without.
		assertEquals(List.of(1, 0), counts(from));
	}
}
