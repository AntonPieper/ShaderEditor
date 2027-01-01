package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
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
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.project.Preparation;

// The battery's current, voltage and temperature, once a second (SPEC 3.2.1).
@RunWith(RobolectricTestRunner.class)
public class BatteryListTest extends StateFixture {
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
		var manager = (BatteryManager) context.getSystemService(
				Context.BATTERY_SERVICE);
		shadowOf(manager).setLongProperty(
				BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, microamperes);
	}

	private static Preparation listing() {
		return prepare("main.frag", lines("uniform vec4 batteryReadings[4];",
				"uniform int batteryReadingCount;",
				"void main() { gl_FragColor = batteryReadings[0] + " +
						"float(batteryReadingCount); }"));
	}

	// The thread that asks, of the engine made last. It runs by itself
	// what is due; idle() waits for that, and only the test moves its clock.
	private static ShadowLooper asking() {
		Looper newest = null;
		for (Looper looper : ShadowLooper.getAllLoopers()) {
			var thread = looper.getThread();
			if (thread.getName().equals("battery") && thread.isAlive() &&
					(newest == null ||
							thread.getId() > newest.getThread().getId())) {
				newest = looper;
			}
		}
		if (newest == null) {
			throw new AssertionError("nothing asks");
		}
		return shadowOf(newest);
	}

	// Draws until what was asked is drawn, and gives the rows of all frames
	// since from: which frame has them is up to the thread that asks.
	private List<float[]> rows(int from) {
		asking().idle();
		frame();
		var rows = new ArrayList<float[]>();
		for (var draw : device.draws.subList(from, device.draws.size())) {
			var count = draw.uniforms().get("batteryReadingCount");
			for (int i = 0; count != null && i < count[0]; ++i) {
				rows.add(Arrays.copyOfRange(
						draw.uniforms().get("batteryReadings[0]"),
						4 * i, 4 * i + 4));
			}
		}
		return rows;
	}

	private float drawn(@NonNull String name, int at) {
		return device.draws.stream().filter(d -> d.uniforms()
						.containsKey(name))
				.reduce((a, b) -> b).orElseThrow().uniforms().get(name)[at];
	}

	@Test
	public void aRowASecondAsThePhoneSays() {
		show(listing(), 1);
		var rows = rows(0);
		assertEquals(1, rows.size());
		assertArrayEquals(new float[]{-.25f, 3.85f, 31.5f, 0}, rows.get(0),
				1e-6f);
		// A current of 0 is one.
		current(0);
		int from = device.draws.size();
		asking().idleFor(Duration.ofSeconds(1));
		rows = rows(from);
		assertEquals(1, rows.size());
		assertArrayEquals(new float[]{0, 3.85f, 31.5f},
				Arrays.copyOf(rows.get(0), 3), 1e-6f);
		assertEquals(0, rows(device.draws.size()).size());
	}

	@Test
	public void noCurrentAndNoBatteryCountMinusOne() {
		for (long none : new long[]{Long.MIN_VALUE, Integer.MIN_VALUE}) {
			current(none);
			engine = engine();
			show(listing(), 1);
			asking().idle();
			frame();
			assertEquals(-1, drawn("batteryReadingCount", 0), 0);
			assertEquals(-1, drawn("batteryReadings[0]", 3), 0);
		}
		// A web page.
		battery = false;
		current(1);
		engine = engine();
		show(listing(), 1);
		assertEquals(-1, drawn("batteryReadingCount", 0), 0);
	}

	@Test
	public void nothingIsAskedWhileNothingIsDrawn() {
		show(listing(), 1);
		rows(0);
		var thread = asking();
		// As a wallpaper standing for a low battery.
		engine.setStands(true);
		frame();
		thread.idle();
		assertEquals(Duration.ZERO, thread.getNextScheduledTaskTime());
		engine.setStands(false);
		int from = device.draws.size();
		frame();
		assertEquals(1, rows(from).size());
		pause();
		thread.idle();
		assertEquals(Duration.ZERO, thread.getNextScheduledTaskTime());
		from = device.draws.size();
		resume();
		var rows = rows(from);
		// What came before is not listed.
		assertEquals(1, rows.size());
		assertEquals(0, rows.get(0)[3], 0);
	}

	@Test
	public void aNewRowWakesAPictureThatRests() {
		var sources = new UniformSources(host());
		var told = new AtomicInteger();
		sources.setOnChange(change -> told.incrementAndGet());
		sources.start(BatteryReadings.KEY);
		asking().idle();
		assertEquals(1, told.get());
		asking().idleFor(Duration.ofSeconds(1));
		assertEquals(2, told.get());
		sources.stop();
	}
}
