package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.lifecycle.ViewModelProvider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.Tried;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.ShaderView;
import de.markusfisch.android.shadereditor.widget.Trying;

// What is tried, on the real screen. No GL runs here: the test says what the
// shader reads.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h780dp-port-420dpi")
public class TryOnScreenTest {
	private static final String DAY = "uniform vec4 date;\n" +
			"uniform int screenLocked;\n" +
			"void main() { gl_FragColor = date * float(screenLocked); }\n";

	@Rule
	public final StateWorld world = new StateWorld();

	@Before
	public void start() throws IOException {
		world.write("Day/main.frag", DAY);
		world.start("Day/main.frag");
		reads("date", "screenLocked");
	}

	private ShaderEngine engine() {
		return ((ShaderView) view(R.id.preview)).getEngine();
	}

	private void reads(String... names) {
		ReflectionHelpers.<ShaderEngine.Listener>getField(engine(),
				"listener").onTriable(Set.of(names));
		world.work();
	}

	private Tried drawn() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				engine(), "sources"), "triedNext");
	}

	private View view(int id) {
		return world.activity().findViewById(id);
	}

	private void lock() {
		if (!view(R.id.control_panel).isShown()) {
			view(R.id.bar_adjust).performClick();
			ShadowLooper.idleMainLooper();
		}
		((ViewGroup) view(R.id.control_locks)).getChildAt(1).performClick();
		ShadowLooper.idleMainLooper();
	}

	private void done() {
		view(R.id.control_done).performClick();
		ShadowLooper.idleMainLooper();
	}

	private void hour() {
		var tried = new ViewModelProvider(world.activity()).get(Trying.class);
		int now = ReflectionHelpers.callStaticMethod(Trying.class, "stepAt",
				ReflectionHelpers.ClassParameter.from(long.class,
						System.currentTimeMillis()));
		var to = new Bundle();
		to.putFloat(AccessibilityNodeInfoCompat
				.ACTION_ARGUMENT_PROGRESS_VALUE, (now + 100) % 288);
		var thumb = view(R.id.control_hour_slider)
				.getAccessibilityNodeProvider();
		thumb.createAccessibilityNodeInfo(0);
		assertTrue(thumb.performAction(0,
				android.R.id.accessibilityActionSetProgress, to));
		ShadowLooper.idleMainLooper();
		assertTrue(tried.isTried());
	}

	private String line() {
		world.built();
		ReflectionHelpers.<ShaderEngine.Listener>getField(engine(),
				"listener").onFramesPerSecond(60);
		ShadowLooper.idleMainLooper();
		return ((TextView) view(R.id.bar_line)).getText().toString();
	}

	@Test
	public void afterDoneTheBarSaysWhatIsTriedAndAdjustHasItsDot() {
		assertEquals("60 fps", line());
		lock();
		done();
		assertTrue(drawn().locked());
		assertEquals("60 fps \u00b7 tried: Locked", line());
		assertEquals("Adjust \u00b7 changed", view(R.id.bar_adjust)
				.getContentDescription().toString());
		lock();
		hour();
		done();
		assertEquals("60 fps \u00b7 2 tried", line());
		view(R.id.bar_adjust).performClick();
		view(R.id.control_reset).performClick();
		done();
		assertSame(Tried.NONE, drawn());
		assertEquals("60 fps", line());
	}

	@Test
	public void aTurnAndAnotherAppKeepIt() {
		lock();
		hour();
		done();
		var before = drawn();
		world.leave();
		world.comeBack();
		assertEquals(before, drawn());
		world.turn();
		assertEquals("before its first frame", before, drawn());
		world.work();
		reads("date", "screenLocked");
		assertEquals(before, drawn());
		assertEquals("60 fps \u00b7 2 tried", line());
	}

	@Test
	public void anotherShaderEndsIt() {
		lock();
		done();
		world.open("Pond/main.frag");
		reads();
		assertSame(Tried.NONE, drawn());
		assertEquals("60 fps", line());
		world.open("Day/main.frag");
		reads("date", "screenLocked");
		assertSame(Tried.NONE, drawn());
	}

	@Test
	public void anEditThatStopsReadingItEndsItOnTheScreenToo() {
		lock();
		done();
		reads("date");
		assertSame(Tried.NONE, drawn());
		assertEquals("60 fps", line());
		reads();
		assertFalse(view(R.id.bar_adjust).isShown());
	}

	// As the tile of a state has none, see ShaderStates.shoot().
	@Test
	public void noPictureOfItIsKeptAndTheTextStays() throws IOException {
		Object looks = StateWorld.field(world.library(), "looks");
		lock();
		int before = requests().size();
		capture(looks);
		assertEquals(before, requests().size());
		view(R.id.control_reset).performClick();
		capture(looks);
		assertEquals(before + 1, requests().size());
		assertEquals(DAY, new String(Files.readAllBytes(new File(
				world.library, "Day/main.frag").toPath()),
				StandardCharsets.UTF_8));
	}

	private List<?> requests() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				engine(), "thumbnails"), "requests");
	}

	private void capture(Object looks) {
		ReflectionHelpers.callInstanceMethod(looks, "capture",
				ReflectionHelpers.ClassParameter.from(String.class,
						world.file().getProject().id()),
				ReflectionHelpers.ClassParameter.from(ProjectPath.class,
						ProjectPath.of("Day/main.frag")),
				ReflectionHelpers.ClassParameter.from(ProjectPath.class, null),
				ReflectionHelpers.ClassParameter.from(String.class, null));
	}
}
