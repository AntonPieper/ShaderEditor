package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Notification;
import android.content.ComponentName;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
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
	private static final Standing A = new Standing("a", 0xff112233, false, 0);
	private static final Standing B = new Standing("b", 0, true, 0);

	@Before
	public void allow() {
		context = RuntimeEnvironment.getApplication();
		access(true);
		NotificationList.sync(List.of());
	}

	@After
	public void forget() {
		NotificationList.sync(List.of());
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
		NotificationList.sync(List.of(A));
		frame();
		assertRows(0x112233, 0, 1);
		frame();
		assertRows();
		// Nothing of it changed: still a row, and no new one.
		NotificationList.sync(List.of(new Standing("a", 0xff112233,
				false, 1)));
		frame();
		assertRows(0x112233, 0, 2);
		NotificationList.sync(List.of());
		frame();
		assertRows(0x112233, 0, 3);
	}

	@Test
	public void aFileThatBeginsGetsThoseThatStand() {
		NotificationList.sync(List.of(A, B));
		show(shader(), 1);
		assertRows(0x112233, 0, 2, 0, 1, 6);
	}

	@Test
	public void afterAPauseThoseThatStandAreSaidAnew() {
		NotificationList.sync(List.of(A, B));
		show(shader(), 1);
		engine.setPaused(true);
		frame();
		NotificationList.sync(List.of(B));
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
		NotificationList.sync(List.of(A));
		show(shader(), 1);
		access(false);
		NotificationList.sync(List.of());
		frame();
		assertEquals(-1, count());
		access(true);
		NotificationList.sync(List.of(B));
		frame();
		assertRows(0, 1, 1);
	}

	// Android 16 disconnects the service while the setting still names it:
	// only the setting's change tells.
	@Test
	public void accessThatTheSettingLosesLaterCountsMinusOne() {
		NotificationList.sync(List.of(A));
		show(shader(), 1);
		NotificationList.sync(List.of());
		frame();
		access(false);
		settingChanged();
		frame();
		assertEquals(-1, count());
	}

	@Test
	public void theSettingIsWatchedOnlyWhileAShaderReadsIt() {
		var fake = new FakeEngine(new FakeGlDevice(), shader(),
				TargetFormats.of(3, ""), List.of(), host());
		var told = new ArrayList<Change>();
		fake.sources.setOnChange(told::add);
		settingChanged();
		assertEquals(List.of(Change.TOLD), told);
		fake.sources.stop();
		settingChanged();
		assertEquals(List.of(Change.TOLD), told);
	}

	// As Android's settings do; Robolectric's tell nobody.
	private void settingChanged() {
		context.getContentResolver().notifyChange(Settings.Secure.getUriFor(
				NotificationService.ACCESS), null);
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void aHostWithoutNotificationsCountsMinusOne() {
		notifications = false;
		show(shader(), 1);
		assertEquals(-1, count());
	}

	public static class Phone extends NotificationService {
		@Override
		public StatusBarNotification[] getActiveNotifications() {
			return new StatusBarNotification[]{new StatusBarNotification(
					"p", "p", 1, null, 1, 1, 0, new Notification(),
					Process.myUserHandle(), 100)};
		}
	}

	// Each TOLD asks for a picture.
	@Test
	public void oneEventAsksForOnePicture() {
		var fake = new FakeEngine(new FakeGlDevice(), shader(),
				TargetFormats.of(3, ""), List.of(), host());
		var told = new ArrayList<Change>();
		fake.sources.setOnChange(told::add);
		var service = Robolectric.setupService(Phone.class);
		service.onNotificationPosted(service.getActiveNotifications()[0]);
		assertEquals(List.of(Change.TOLD), told);
		fake.sources.stop();
	}

	// What a shader that keeps a light for each number has after a frame.
	private int light(boolean[] lit) {
		for (int i = 0; i < count(); ++i) {
			int tag = (int) drawn("notificationEvents[0]")[i * 4 + 2];
			lit[tag / 4] = tag % 4 == 1 || tag % 4 == 2;
		}
		int on = 0;
		for (boolean one : lit) {
			on += one ? 1 : 0;
		}
		return on;
	}

	// Ten lit; out of sight they go, and others come and go.
	private void outOfSight(boolean stands) {
		var all = new ArrayList<Standing>();
		for (int i = 0; i < 10; ++i) {
			all.add(new Standing("old" + i, 0, false, 0));
		}
		NotificationList.sync(all);
		// It reads time too, so it may stand.
		show(prepare("main.frag", lines(
				"uniform vec4 notificationEvents[32];",
				"uniform int notificationEventCount;",
				"uniform float time;",
				"void main() { gl_FragColor = notificationEvents[0] + " +
						"float(notificationEventCount) + time; }")), 1);
		var lit = new boolean[32];
		assertEquals(10, light(lit));
		engine.setStands(stands);
		frame();
		light(lit);
		engine.onHidden();
		NotificationList.sync(List.of());
		for (int i = 0; i < 20; ++i) {
			NotificationList.sync(List.of(new Standing("n" + i, 0, false, 0)));
			NotificationList.sync(List.of());
		}
		frame();
		assertEquals(0, light(lit));
	}

	@Test
	public void afterTheTimeOutOfSightNoneIsLit() {
		outOfSight(false);
	}

	@Test
	public void afterTheTimeOutOfSightOnLowBatteryNoneIsLit() {
		outOfSight(true);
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
		NotificationList.sync(List.of(A));
		frames(2);
		NotificationList.sync(List.of());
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
