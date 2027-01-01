package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.slider.Slider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
	private static final String DAY = "#include \"part.glsl\"\n" +
			"uniform vec4 date;\n" +
			"uniform int screenLocked;\n" +
			"void main() { gl_FragColor = date * float(screenLocked); }\n";

	@Rule
	public final StateWorld world = new StateWorld();

	@Before
	public void start() throws IOException {
		world.write("Day/part.glsl", "// Nothing.\n");
		world.write("Day/main.frag", DAY);
		world.start("Day/main.frag");
		reads("date", "screenLocked");
	}

	private ShaderEngine engine() {
		return ((ShaderView) view(R.id.preview)).getEngine();
	}

	private void reads(String... names) {
		heard().onTriable(Set.of(names));
		world.work();
	}

	private ShaderEngine.Listener heard() {
		return ReflectionHelpers.getField(engine(), "listener");
	}

	private Tried drawn() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				engine(), "sources"), "triedNext");
	}

	private <T extends View> T view(int id) {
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
				ClassParameter.from(long.class,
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
		heard().onFramesPerSecond(60);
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
				ClassParameter.from(String.class,
						world.file().getProject().id()),
				ClassParameter.from(ProjectPath.class,
						ProjectPath.of("Day/main.frag")),
				ClassParameter.from(ProjectPath.class, null),
				ClassParameter.from(String.class, null));
	}

	private void click(View view) {
		view.performClick();
		ShadowLooper.idleMainLooper();
	}

	private void touch(View on, int action, float x) {
		var root = world.activity().getWindow().getDecorView();
		int[] at = new int[2];
		on.getLocationInWindow(at);
		var event = MotionEvent.obtain(0, SystemClock.uptimeMillis(), action,
				at[0] + x, at[1] + on.getHeight() / 2f, 0);
		root.dispatchTouchEvent(event);
		event.recycle();
	}

	// A text typed before Adjust was tapped is built while a finger drags.
	@Test
	public void aBuildThatComesLeavesTheSliderUnderTheFinger() {
		reads("weatherRain");
		click(view(R.id.bar_adjust));
		click(((ViewGroup) view(R.id.control_weather_kinds)).getChildAt(1));
		Slider slider = view(R.id.weather_slider) instanceof Slider s ? s
				: null;
		assertTrue(slider != null && slider.isShown());
		touch(slider, MotionEvent.ACTION_DOWN, slider.getWidth() / 2f);
		touch(slider, MotionEvent.ACTION_MOVE, slider.getWidth() * .7f);
		assertEquals(View.INVISIBLE, view(R.id.control_footer)
				.getVisibility());
		ReflectionHelpers.callInstanceMethod(world.library(), "controlsOf",
				ClassParameter.from(ProjectPath.class,
						world.file().getProject().running()),
				ClassParameter.from(List.class, List.of()),
				ClassParameter.from(Map.class, Map.of()));
		assertTrue("the slider is there", slider.isAttachedToWindow());
		assertEquals("only its row shows", View.INVISIBLE,
				view(R.id.control_footer).getVisibility());
	}

	// From the plan on the GL thread may draw.
	@Test
	public void anotherShaderIsNeverGivenWhatWasTriedWithTheLast() {
		click(view(R.id.bar_adjust));
		click(((ViewGroup) view(R.id.control_locks)).getChildAt(1));
		click(view(R.id.control_done));
		assertTrue(drawn().locked());
		// Called right before the engine is given the plan.
		Object manager = StateWorld.field(world.activity(),
				"shaderViewManager");
		Object heard = StateWorld.field(manager, "listener");
		var given = new ArrayList<Tried>();
		ReflectionHelpers.setField(manager, "listener",
				Proxy.newProxyInstance(getClass().getClassLoader(),
						new Class<?>[]{ShaderViewManager.Listener.class},
						(proxy, method, args) -> {
							if (method.getName().equals("onShaderLoading")) {
								given.add(drawn());
							}
							method.setAccessible(true);
							return method.invoke(heard, args);
						}));
		world.open("Pond/main.frag");
		assertTrue(!given.isEmpty());
		assertSame(Tried.NONE, given.get(0));
	}

	@Test
	public void backFromHomeTheBarSaysTheHourThatIsDrawn() {
		click(view(R.id.bar_adjust));
		ReflectionHelpers.callInstanceMethod(ReflectionHelpers.getField(
				view(R.id.control_panel), "tries"), "setHour",
				ClassParameter.from(int.class, 19 * 12 + 6));
		click(view(R.id.control_done));
		world.built();
		heard().onFramesPerSecond(60);
		ShadowLooper.idleMainLooper();
		TextView line = view(R.id.bar_line);
		assertTrue(line.getText().toString(), line.getText().toString()
				.contains("7:30"));
		world.leave();
		// Six hours on, as the shader has them.
		var tried = new ViewModelProvider(world.activity()).get(Trying.class);
		ReflectionHelpers.setField(tried, "moved",
				ReflectionHelpers.<Long>getField(tried, "moved") +
						6 * 3600000L);
		world.comeBack();
		heard().onFramesPerSecond(60);
		ShadowLooper.idleMainLooper();
		assertTrue(line.getText().toString(), line.getText().toString()
				.contains("1:30"));
	}

	@Test
	public void resetAllEndsAlsoWhatIsNotReadNow() {
		click(view(R.id.bar_adjust));
		click(((ViewGroup) view(R.id.control_locks)).getChildAt(1));
		reads("date", "weatherRain");
		click(((ViewGroup) view(R.id.control_weather_kinds)).getChildAt(0));
		ReflectionHelpers.callInstanceMethod(ReflectionHelpers.getField(
				view(R.id.control_panel), "tries"), "reset");
		reads("date", "screenLocked", "weatherRain");
		assertSame(Tried.NONE, drawn());
	}

	// A picture that shows another hour must say so: the rate gives way, and
	// of the file's name only what has no room.
	@Test
	public void theBarSaysItAlsoWhereAnotherFileIsInTheEditor() {
		assertEquals("60 fps", line());
		lock();
		done();
		// Its file is opened, and the shader goes on.
		ProjectFileManager files = StateWorld.field(world.library(), "files");
		files.open(world.file().getProject().id(),
				ProjectPath.of("Day/part.glsl"), false);
		world.until(() -> "Day/part.glsl".equals(world.shown()));
		world.work();
		String line = line();
		assertTrue(line, line.contains("main.frag") &&
				line.endsWith(" \u00b7 tried: Locked"));
	}
}
