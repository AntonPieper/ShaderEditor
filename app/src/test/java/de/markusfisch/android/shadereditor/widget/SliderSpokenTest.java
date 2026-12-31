package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.os.Build;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.slider.Slider;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// A screen reader reaches each slider of Adjust, hears name and value and
// changes it, also on Android 6.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp",
		sdk = {23, 35})
public class SliderSpokenTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");

	@Rule
	public final Screens screens = new Screens();

	private final List<double[]> set = new ArrayList<>();

	@Test
	public void eachSliderIsReachedSaidAndChanged() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		ControlPanel panel = (ControlPanel) LayoutInflater.from(activity)
				.inflate(R.layout.control_panel, null);
		activity.setContentView(panel);
		Control number = new Control(MAIN, 1, 2, "Width", "Width",
				Control.Kind.FLOAT, 0, 1, List.of(), List.of(0.3), null, null);
		Control colour = new Control(MAIN, 3, 4, "Tint", "Tint",
				Control.Kind.COLOUR, 0, 1, List.of(),
				List.of(1., .5, .2), null, null);
		Adjusting adjusting = new Adjusting(host()).runs(
				new Adjusting.Shader("a", MAIN), List.of(number, colour),
				Map.of(number.key(), new double[]{0.8}));
		adjusting.open();
		panel.open(adjusting, () -> {
		});
		idle();
		find(panel, ViewGroup.class).forEach(group -> {
			if (group instanceof ColourControl control) {
				control.getChildAt(0).performClick();
			}
		});
		idle();

		List<Slider> sliders = find(panel, Slider.class);
		assertEquals(4, sliders.size());
		String[] names = {"Width", "Tint, ", "Tint, ", "Tint, "};
		for (int i = 0; i < sliders.size(); ++i) {
			Slider slider = sliders.get(i);
			// The rows scroll, as a screen reader makes them.
			slider.requestRectangleOnScreen(new Rect(0, 0,
					slider.getWidth(), slider.getHeight()), true);
			idle();
			assertTrue("seen", slider.createAccessibilityNodeInfo()
					.isVisibleToUser());
			AccessibilityNodeProvider thumb = slider
					.getAccessibilityNodeProvider();
			String said = said(thumb.createAccessibilityNodeInfo(0));
			assertTrue(said, said.contains(names[i]));
			assertTrue(said, said.contains("%"));
		}

		int before = set.size();
		Slider width = sliders.get(0);
		assertTrue(width.getAccessibilityNodeProvider().performAction(0,
				AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
		idle();
		assertTrue("the shader got it", set.size() > before);
		assertTrue(set.get(set.size() - 1)[0] > 0.8);
		String said = said(width.getAccessibilityNodeProvider()
				.createAccessibilityNodeInfo(0));
		assertTrue(said, !said.contains("80%"));
	}

	// The sliders of the tuned colour and of "go back".
	@Test
	public void theSlidersOfTheLayoutsAreReached() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		for (int layout : new int[]{R.layout.tuning_colour_part,
				R.layout.sheet_go_back}) {
			View view = LayoutInflater.from(activity).inflate(layout, null);
			activity.setContentView(view);
			idle();
			Slider slider = find(view, Slider.class).get(0);
			slider.requestRectangleOnScreen(new Rect(0, 0,
					slider.getWidth(), slider.getHeight()), true);
			idle();
			assertTrue("seen " + activity.getResources()
					.getResourceEntryName(layout), slider
					.createAccessibilityNodeInfo().isVisibleToUser());
		}
	}

	// What is read of a node: before Android 11 its content description,
	// from then on its state description.
	private static String said(AccessibilityNodeInfo node) {
		return String.valueOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
				? AccessibilityNodeInfoCompat.wrap(node).getStateDescription()
				: node.getContentDescription());
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private static <T> List<T> find(View view, Class<T> kind) {
		List<T> found = new ArrayList<>();
		if (kind.isInstance(view)) {
			found.add(kind.cast(view));
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				found.addAll(find(group.getChildAt(i), kind));
			}
		}
		return found;
	}

	private Adjusting.Host host() {
		return new Adjusting.Host() {
			@Override
			public void build(@NonNull Map<Control.Key, double[]> values,
					boolean open) {
			}

			@Override
			public boolean set(@NonNull Control.Key key,
					@NonNull double[] value) {
				set.add(value.clone());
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
		};
	}
}
