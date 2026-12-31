package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.provider.Settings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.service.NotificationList;
import de.markusfisch.android.shadereditor.service.NotificationList.Standing;
import de.markusfisch.android.shadereditor.service.NotificationService;

// notificationEvents in the engine (SPEC 3.2.1).
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class NotificationEventsTest extends StateFixture {
	private static final Standing A = new Standing("a", 0xff112233, false);
	private static final Standing B = new Standing("b", 0, true);

	@Before
	public void allow() {
		context = RuntimeEnvironment.getApplication();
		access(true);
		NotificationList.sync(List.of(), null);
	}

	@After
	public void forget() {
		NotificationList.sync(List.of(), null);
	}

	private void access(boolean on) {
		Settings.Secure.putString(context.getContentResolver(),
				"enabled_notification_listeners", on
						? new ComponentName(context,
						NotificationService.class).flattenToString() : "");
	}

	private static Preparation shader() {
		return prepare("main.frag", lines(
				"uniform vec4 notificationEvents[32];",
				"uniform int notificationEventCount;",
				"void main() { gl_FragColor = notificationEvents[0] + " +
						"float(notificationEventCount); }"));
	}

	private float[] drawn(String name) {
		return device.draws.stream().filter(d -> d.uniforms()
						.containsKey(name))
				.reduce((a, b) -> b).orElseThrow().uniforms().get(name);
	}

	private int count() {
		return (int) drawn("notificationEventCount")[0];
	}

	// colour, ongoing and 4 * number + what of each row
	private void assertRows(float... expected) {
		assertEquals(expected.length / 3, count());
		var rows = count() > 0 ? drawn("notificationEvents[0]") : null;
		var said = new float[expected.length];
		for (int i = 0; i < count(); ++i) {
			System.arraycopy(rows, i * 4, said, i * 3, 3);
		}
		assertArrayEquals(expected, said, 0);
	}

	@Test
	public void oneComesIsPostedAgainAndGoes() {
		show(shader(), 1);
		assertRows();
		NotificationList.sync(List.of(A), "a");
		frame();
		assertRows(0x112233, 0, 1);
		frame();
		assertRows();
		// Nothing of it changed: still a row, and no new one.
		NotificationList.sync(List.of(A), "a");
		frame();
		assertRows(0x112233, 0, 2);
		NotificationList.sync(List.of(), null);
		frame();
		assertRows(0x112233, 0, 3);
	}

	@Test
	public void aFileThatBeginsGetsThoseThatStand() {
		NotificationList.sync(List.of(A, B), null);
		show(shader(), 1);
		assertRows(0x112233, 0, 2, 0, 1, 6);
	}

	@Test
	public void afterAPauseThoseThatStandAreSaidAnew() {
		NotificationList.sync(List.of(A, B), null);
		show(shader(), 1);
		engine.setPaused(true);
		frame();
		NotificationList.sync(List.of(B), null);
		engine.setPaused(false);
		frame();
		assertEquals(32, count());
		var tags = new ArrayList<Integer>();
		for (int i = 0; i < 32; ++i) {
			int tag = (int) drawn("notificationEvents[0]")[i * 4 + 2];
			if (tag % 4 != 0) {
				tags.add(tag);
			}
		}
		assertEquals(List.of(6), tags);
	}

	@Test
	public void withoutAccessTheCountIsMinusOneAndTheLineSaysSo() {
		access(false);
		show(shader(), 1);
		assertEquals(-1, count());
		var fake = new FakeEngine(new FakeGlDevice(), shader(),
				TargetFormats.of(3, ""), List.of(), host());
		assertEquals(List.of("main.frag:1"), fake.sources
				.withWarnings(List.of()).stream()
				.map(d -> d.file() + ":" + d.line()).toList());
	}

	@Test
	public void accessTakenAwayWhileItRunsCountsMinusOne() {
		NotificationList.sync(List.of(A), null);
		show(shader(), 1);
		access(false);
		NotificationList.sync(List.of(), null);
		frame();
		assertEquals(-1, count());
		access(true);
		NotificationList.sync(List.of(B), null);
		frame();
		assertRows(0, 1, 1);
	}

	@Test
	public void aHostWithoutNotificationsCountsMinusOne() {
		notifications = false;
		show(shader(), 1);
		assertEquals(-1, count());
	}

	@Test
	public void aChangeWakesAPictureThatRests() {
		var fake = new FakeEngine(new FakeGlDevice(), shader(),
				TargetFormats.of(3, ""), List.of(), host());
		var told = new ArrayList<Change>();
		fake.sources.setOnChange(told::add);
		NotificationList.sync(List.of(A), "a");
		assertTrue(told.contains(Change.TOLD));
	}

	@Test
	public void eachFileGetsWhatCameSinceItWasDrawn() {
		show(prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;",
						"uniform vec4 notificationEvents[32];",
						"uniform int notificationEventCount;",
						"void main() { gl_FragColor = notificationEvents[0] + " +
								"texture2D(sim, vec2(0.0)) + " +
								"float(notificationEventCount); }"),
				"sim.frag", lines("#pragma se pass fps=1",
						"uniform vec4 notificationEvents[32];",
						"uniform int notificationEventCount;",
						"void main() { gl_FragColor = notificationEvents[0] + " +
								"float(notificationEventCount); }")), 1);
		int from = device.draws.size();
		NotificationList.sync(List.of(A), "a");
		frames(2);
		NotificationList.sync(List.of(), null);
		frames(2);
		var counts = device.draws.subList(from, device.draws.size()).stream()
				.filter(d -> d.uniforms()
						.containsKey("notificationEventCount"))
				.map(d -> (int) d.uniforms()
						.get("notificationEventCount")[0]).toList();
		// The fast file twice with a row, the slow one once with both.
		assertEquals(Arrays.asList(1, 1, 2), counts.stream()
				.filter(count -> count > 0).sorted().toList());
	}
}
