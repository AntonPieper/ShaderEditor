package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.slider.Slider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.Tried;
import de.markusfisch.android.shadereditor.opengl.Weather;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// Another hour, a locked phone and other weather than the one outside, from
// the panel of the controls.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp",
		sdk = {23, 35})
public class TryRowsTest {
	private static final int NOW = 0;
	private static final int RAIN = 1;
	private static final int STORM = 4;

	private static final Control KNOB = new Control(
			ProjectPath.of("main.frag"), 1, 2, "X", "X", Control.Kind.FLOAT,
			0, 1, List.of(), Control.Value.of(.3), null, null);

	@Rule
	public final Screens screens = new Screens();

	private final Trying tried = new Trying();
	private final List<Tried> shown = new ArrayList<>();
	private ControlPanel panel;
	private List<Control> controls = List.of();
	private Adjusting adjusts;

	@Before
	public void open() {
		tried.of("a");
		panel = panel();
		reads(Set.of("weatherRain", "weatherWind"));
	}

	@Test
	public void onlyAShaderThatReadsWeatherHasTheRow() {
		View row = panel.findViewById(R.id.control_weather);
		assertEquals(View.VISIBLE, row.getVisibility());
		reads(Set.of());
		assertEquals(View.GONE, row.getVisibility());
	}

	@Test
	public void aKindBringsASliderForEachValueThatIsRead() {
		assertTrue(chip(NOW).isChecked());
		assertEquals(0, sliders(panel).size());
		chip(RAIN).performClick();
		idle();
		assertEquals(2, sliders(panel).size());
		assertEquals(new Weather.Now(0, 10, 4, 0, 1, 6, 0, 8000, false),
				last());
		chip(STORM).performClick();
		assertTrue(last().thunder());
		chip(NOW).performClick();
		assertNull(last());
		assertEquals(0, sliders(panel).size());
	}

	@Test
	public void aSliderIsSaidWithItsUnitAndMovesOneValue() {
		chip(RAIN).performClick();
		idle();
		var thumb = sliders(panel).get(0).getAccessibilityNodeProvider();
		var node = AccessibilityNodeInfoCompat.wrap(
				thumb.createAccessibilityNodeInfo(0));
		// Before Android 11 a state is not read.
		String said = String.valueOf(
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
						? node.getStateDescription()
						: node.getContentDescription());
		assertTrue(said, said.startsWith("Rain") && said.contains("4 mm/h"));
		assertTrue(thumb.performAction(0,
				AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
		idle();
		assertTrue(last().rain() > 4);
		assertEquals(6, last().windEast(), 0);
	}

	@Test
	public void resetAllGoesBackToTheWeatherOutside() {
		View reset = panel.findViewById(R.id.control_reset);
		assertFalse(reset.isEnabled());
		chip(RAIN).performClick();
		assertTrue(reset.isEnabled());
		reset.performClick();
		assertNull(last());
		assertTrue(chip(NOW).isChecked());
		assertFalse(reset.isEnabled());
	}

	@Test
	public void itLastsOverATurnAndNotOverAnotherShader() {
		chip(RAIN).performClick();
		tried.of("a");
		panel = panel();
		reads(Set.of("weatherRain"));
		assertTrue(chip(RAIN).isChecked());
		assertEquals(1, sliders(panel).size());

		tried.of("b");
		assertSame(Tried.NONE, tried.now());
		// Nor is it there again with the first.
		tried.of("a");
		assertSame(Tried.NONE, tried.now());
	}

	// Higher than the panel may be, they scroll; none is out of reach.
	@Test
	public void allSevenValuesShowAndScroll() {
		reads(Set.of("weatherTemperature", "weatherRain",
				"weatherSnow", "weatherCloudCover", "weatherWind",
				"weatherVisibility", "weatherThunder"));
		chip(RAIN).performClick();
		idle();
		assertEquals(7, sliders(panel).size());
		ViewGroup rows = panel.findViewById(R.id.control_rows);
		assertTrue("it scrolls", rows.canScrollVertically(1));
		var second = new Rect();
		assertTrue(sliders(panel).get(1).getLocalVisibleRect(second));
		assertEquals(sliders(panel).get(1).getHeight(), second.height());
	}

	// 100 km of sight, which fog leaves no room for on a slider.
	@Test
	public void theEndOfTheSightIsAClearDay() {
		reads(Set.of("weatherVisibility"));
		chip(RAIN).performClick();
		idle();
		Slider sight = sliders(panel).get(0);
		sight.setValue(sight.getValueTo() - 2 * sight.getStepSize());
		var thumb = sight.getAccessibilityNodeProvider();
		thumb.createAccessibilityNodeInfo(0);
		for (int i = 0; i < 2; ++i) {
			thumb.performAction(0,
					AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null);
			idle();
		}
		assertEquals(100000, last().visibility(), 0);
	}

	@Test
	public void afterAResetWeatherIsWhatResetAllTakes() {
		controls = List.of(KNOB);
		panel = panel();
		reads(Set.of("weatherRain"));
		adjusts.choose(KNOB, Control.Value.of(.8));
		Button reset = panel.findViewById(R.id.control_reset);
		reset.performClick();
		assertEquals("Undo reset", reset.getText().toString());
		chip(RAIN).performClick();
		assertEquals("Reset all", reset.getText().toString());
		reset.performClick();
		assertNull(last());
	}

	@Test
	public void undoResetBringsBackWhatWasTriedToo() {
		controls = List.of(KNOB);
		panel = panel();
		reads(Set.of("weatherRain", "date", "screenLocked"));
		adjusts.choose(KNOB, Control.Value.of(.8));
		chip(RAIN).performClick();
		int to = far();
		hourTo(to);
		((ViewGroup) lock().findViewById(R.id.control_locks)).getChildAt(1)
				.performClick();
		Tried before = shown.get(shown.size() - 1);
		Button reset = panel.findViewById(R.id.control_reset);
		reset.performClick();
		assertNull(last());
		reset.performClick();
		Tried after = shown.get(shown.size() - 1);
		assertTrue(after.locked());
		assertEquals(before.moved(), after.moved());
		assertEquals(before.weather().rain(), after.weather().rain(), 0);
		assertTrue(chip(RAIN).isChecked());
		assertEquals(Trying.time(panel.getContext(), to,
				System.currentTimeMillis()), hourSays());
	}

	@Test
	public void eachRowIsThereWhereItIsReadAndTheLineAboveControlsOnly() {
		assertEquals(View.GONE, hour().getVisibility());
		assertEquals(View.GONE, lock().getVisibility());
		assertEquals(View.GONE, view(R.id.control_try_end).getVisibility());
		reads(Set.of("daytime"));
		assertEquals(View.VISIBLE, hour().getVisibility());
		assertEquals(View.GONE, view(R.id.control_weather).getVisibility());
		reads(Set.of("screenLocked"));
		assertEquals(View.GONE, hour().getVisibility());
		assertEquals(View.VISIBLE, lock().getVisibility());
		reads(Set.of());
		assertEquals(View.GONE, view(R.id.control_try).getVisibility());
		controls = List.of(KNOB);
		panel = panel();
		reads(Set.of("date"));
		assertEquals(View.VISIBLE, view(R.id.control_try_end).getVisibility());
	}

	@Test
	public void theHourIsSaidAsATimeAndGoesBackAtItsName() {
		reads(Set.of("date"));
		assertEquals("Now", hourSays());
		assertTrue(spoken().startsWith("Hour"));
		int to = far();
		hourTo(to);
		String time = Trying.time(panel.getContext(), to,
				System.currentTimeMillis());
		assertEquals(time, hourSays());
		assertTrue(spoken(), Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
				spoken().equals("Hour, " + time));
		assertTrue(shown.get(shown.size() - 1).moved() != 0);
		assertTrue(view(R.id.control_reset).isEnabled());
		name(hour()).performClick();
		assertEquals("Now", hourSays());
		assertSame(Tried.NONE, shown.get(shown.size() - 1));
		assertFalse(view(R.id.control_reset).isEnabled());
	}

	@Test
	public void lockedGoesBackByUnlockedItsNameAndResetAll() {
		reads(Set.of("screenLocked", "daytime"));
		View[] ways = {lockChip(0), name(lock()),
				view(R.id.control_reset)};
		for (View way : ways) {
			lockChip(1).performClick();
			assertTrue(shown.get(shown.size() - 1).locked());
			way.performClick();
			assertSame(Tried.NONE, shown.get(shown.size() - 1));
			assertTrue(lockChip(0).isChecked());
		}
	}

	@Test
	public void whileOneDragsOnlyThatRowStays() {
		controls = List.of(KNOB);
		panel = panel();
		reads(Set.of("date", "weatherRain"));
		panel.drag(hour());
		assertEquals(View.VISIBLE, hour().getVisibility());
		assertEquals("not read", View.GONE, lock().getVisibility());
		assertEquals(View.INVISIBLE, ((ViewGroup) view(R.id.control_try))
				.getChildAt(0).getVisibility());
		assertEquals(View.INVISIBLE, chip(NOW).getParent() instanceof View v
				? v.getVisibility() : -1);
		assertEquals(View.INVISIBLE, view(R.id.control_try_end)
				.getVisibility());
		panel.drag(null);
		assertEquals(View.VISIBLE, view(R.id.control_try_end).getVisibility());
		assertEquals(View.GONE, lock().getVisibility());
		assertEquals(View.VISIBLE, view(R.id.control_weather_kinds)
				.getVisibility());
	}

	// It is there again with the line that reads it.
	@Test
	public void anEditThatStopsReadingTheHourEndsIt() {
		reads(Set.of("date", "screenLocked"));
		hourTo(far());
		lockChip(1).performClick();
		reads(Set.of("screenLocked"));
		assertEquals(Tried.of(null, 0, true), tried.now());
		assertEquals("tried: Locked", tried.said(panel.getContext()));
		reads(Set.of());
		assertFalse(tried.isTried());
		assertNull(tried.said(panel.getContext()));
		assertFalse(view(R.id.control_reset).isEnabled());
		reads(Set.of("date", "screenLocked"));
		assertEquals("2 tried", tried.said(panel.getContext()));
	}

	private void reads(Set<String> names) {
		tried.setReads(names);
		panel.showTries();
		idle();
	}

	private View view(int id) {
		return panel.findViewById(id);
	}

	private View hour() {
		return ((ViewGroup) view(R.id.control_try)).getChildAt(1);
	}

	private View lock() {
		return ((ViewGroup) view(R.id.control_try)).getChildAt(2);
	}

	private Chip lockChip(int index) {
		return (Chip) ((ViewGroup) ((ViewGroup) lock()).getChildAt(1))
				.getChildAt(index);
	}

	private static View name(View row) {
		return ((ViewGroup) ((ViewGroup) row).getChildAt(0)).getChildAt(0);
	}

	private String hourSays() {
		return ((TextView) view(R.id.control_hour_value)).getText()
				.toString();
	}

	private String spoken() {
		var node = AccessibilityNodeInfoCompat.wrap(
				view(R.id.control_hour_slider).getAccessibilityNodeProvider()
						.createAccessibilityNodeInfo(0));
		return String.valueOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
				? node.getStateDescription() : node.getContentDescription());
	}

	// Far from now at any time of the day.
	private static int far() {
		return (Trying.stepAt(System.currentTimeMillis()) + 100) %
				Trying.STEPS;
	}

	private void hourTo(int step) {
		var to = new Bundle();
		to.putFloat(AccessibilityNodeInfoCompat
				.ACTION_ARGUMENT_PROGRESS_VALUE, step);
		var thumb = view(R.id.control_hour_slider)
				.getAccessibilityNodeProvider();
		thumb.createAccessibilityNodeInfo(0);
		assertTrue(thumb.performAction(0,
				android.R.id.accessibilityActionSetProgress, to));
		idle();
	}

	private ControlPanel panel() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		var panel = (ControlPanel) LayoutInflater.from(activity)
				.inflate(R.layout.control_panel, null);
		activity.setContentView(panel);
		panel.setTrying(tried, shown::add);
		var adjusting = new Adjusting(new Adjusting.Host() {
			@Override
			public void build(@NonNull Map<Control.Key, Control.Value> values,
					boolean open) {
			}

			@Override
			public boolean set(@NonNull Control.Key key,
					@NonNull Control.Value value) {
				return true;
			}

			@Override
			public void setSpeed(float speed) {
			}

			@Override
			public void keep(@NonNull Adjusting.Shader shader,
					@NonNull List<Control> controls,
					@NonNull Map<Control.Key, Control.Value> values,
					@NonNull Runnable refused) {
			}
		}).runs(new Adjusting.Shader("a", ProjectPath.of("main.frag")),
				controls, Map.of());
		adjusts = adjusting;
		adjusting.setBare(true);
		adjusting.open();
		panel.open(adjusting, () -> {
		});
		idle();
		return panel;
	}

	private Weather.Now last() {
		return shown.get(shown.size() - 1).weather();
	}

	private Chip chip(int kind) {
		return (Chip) ((ChipGroup) panel.findViewById(
				R.id.control_weather_kinds)).getChildAt(kind);
	}

	private static List<Slider> sliders(@NonNull View view) {
		var all = new ArrayList<Slider>();
		if (view instanceof Slider slider) {
			all.add(slider);
		} else if (view instanceof ViewGroup group &&
				group.getId() != R.id.control_song_row &&
				group.getVisibility() != View.GONE) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				all.addAll(sliders(group.getChildAt(i)));
			}
		}
		return all;
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}
}
