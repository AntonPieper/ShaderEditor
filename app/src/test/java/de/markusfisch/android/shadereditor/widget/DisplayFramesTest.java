package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 23)
public class DisplayFramesTest {
	// When the display started each frame asked for, 0 for one on demand.
	private final List<Long> drawn = new ArrayList<>();
	private DisplayFrames frames;

	@Before
	public void start() {
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(10));
		frames = new DisplayFrames(new Handler(Looper.getMainLooper()),
				() -> drawn.add(frames.startedAt()));
	}

	@Test
	public void everyFrameOfTheDisplayIsAskedForOnce() {
		frames.run(0, true);
		// As every change of the view does.
		frames.run(0, true);
		pass(100);
		assertEquals(drawn.toString(), 10, drawn.size(), 1);
		for (int i = 1; i < drawn.size(); ++i) {
			assertEquals(10000000L, drawn.get(i) - drawn.get(i - 1));
		}
	}

	@Test
	public void aLimitLeavesFramesOut() {
		frames.run(20, true);
		pass(1000);
		assertEquals(drawn.toString(), 20, drawn.size(), 1);
	}

	@Test
	public void aNewLimitDoesNotWaitForTheFrameOfTheOldOne() {
		frames.run(1, true);
		pass(100);
		assertEquals(1, drawn.size());
		frames.run(20, true);
		pass(100);
		assertTrue(drawn.toString(), drawn.size() >= 2);
	}

	// A picture that rests is drawn on demand, no sooner than its limit.
	@Test
	public void oneThatRestsIsDrawnWhenItIsAskedFor() {
		frames.run(10, false);
		pass(300);
		assertEquals(List.of(), drawn);
		frames.next();
		frames.next();
		pass(50);
		assertEquals(List.of(0L), drawn);
		frames.next();
		pass(30);
		assertEquals(1, drawn.size());
		pass(100);
		assertEquals(List.of(0L, 0L), drawn);
	}

	// Paused, or a view that is gone, which a callback would keep.
	@Test
	public void stoppedItAsksForNone() {
		frames.run(0, true);
		pass(50);
		int before = drawn.size();
		frames.stop();
		pass(100);
		assertEquals(before, drawn.size());
		assertEquals(0, frames.startedAt());
	}

	private void pass(long ms) {
		for (long i = 0; i < ms; i += 5) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5));
		}
	}
}
