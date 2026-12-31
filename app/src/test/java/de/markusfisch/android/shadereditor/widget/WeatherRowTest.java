package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Build;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;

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
import de.markusfisch.android.shadereditor.opengl.Weather;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// Other weather than the one outside, from the panel of the controls.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp",
		sdk = {23, 35})
public class WeatherRowTest {
	private static final int NOW = 0;
	private static final int RAIN = 1;
	private static final int STORM = 4;

	@Rule
	public final Screens screens = new Screens();

	private final WeatherRow.Tried tried = new WeatherRow.Tried();
	private final List<Weather.Now> shown = new ArrayList<>();
	private ControlPanel panel;

	@Before
	public void open() {
		tried.of("a");
		panel = panel();
		panel.showWeather(Set.of("weatherRain", "weatherWind"));
	}

	@Test
	public void onlyAShaderThatReadsWeatherHasTheRow() {
		View row = panel.findViewById(R.id.control_weather);
		assertEquals(View.VISIBLE, row.getVisibility());
		panel.showWeather(Set.of());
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
		assertFalse(tried.of("a"));
		panel = panel();
		panel.showWeather(Set.of("weatherRain"));
		assertTrue(chip(RAIN).isChecked());
		assertEquals(1, sliders(panel).size());

		assertTrue(tried.of("b"));
		assertNull(tried.now());
		// Nor is it there again with the first.
		tried.of("a");
		assertNull(tried.now());
	}

	private ControlPanel panel() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		var panel = (ControlPanel) LayoutInflater.from(activity)
				.inflate(R.layout.control_panel, null);
		activity.setContentView(panel);
		panel.setWeather(tried, shown::add);
		var adjusting = new Adjusting(new Adjusting.Host() {
			@Override
			public void build(@NonNull Map<Control.Key, double[]> values,
					boolean open) {
			}

			@Override
			public boolean set(@NonNull Control.Key key,
					@NonNull double[] value) {
				return true;
			}

			@Override
			public void setSpeed(float speed) {
			}

			@Override
			public void keep(@NonNull Adjusting.Shader shader,
					@NonNull List<Control> controls,
					@NonNull Map<Control.Key, double[]> values,
					@NonNull Runnable refused) {
			}
		}).runs(new Adjusting.Shader("a", ProjectPath.of("main.frag")),
				List.of(), Map.of());
		adjusting.setBare(true);
		adjusting.open();
		panel.open(adjusting, () -> {
		});
		idle();
		return panel;
	}

	private Weather.Now last() {
		return shown.get(shown.size() - 1);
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
				group.getId() != R.id.control_song_row) {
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
