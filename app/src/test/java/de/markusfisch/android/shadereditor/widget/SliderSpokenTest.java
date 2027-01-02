package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
import de.markusfisch.android.shadereditor.opengl.SongPlace;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// Each slider of Adjust is one stop for a screen reader, which says name
// and value and can be changed, also on Android 6.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp",
		sdk = {23, 35})
public class SliderSpokenTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");

	@Rule
	public final Screens screens = new Screens();

	private final List<Control.Value> set = new ArrayList<>();

	@Test
	public void eachSliderIsOneStopSaidAndChanged() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		ControlPanel panel = (ControlPanel) LayoutInflater.from(activity)
				.inflate(R.layout.control_panel, null);
		activity.setContentView(panel);
		Control number = new Control(MAIN, 1, 2, "Width", "Width",
				Control.Kind.FLOAT, 0, 1, List.of(), Control.Value.of(0.3), null, null);
		Control colour = new Control(MAIN, 3, 4, "Tint", "Tint",
				Control.Kind.COLOUR, 0, 1, List.of(),
				Control.Value.of(1., .5, .2), null, null);
		Adjusting adjusting = new Adjusting(host()).runs(
				new Adjusting.Shader("a", MAIN), List.of(number, colour),
				Map.of(number.key(), Control.Value.of(0.8)));
		adjusting.open();
		panel.setSong(new Song());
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
		// That of the hour, which this shader does not read.
		sliders.removeIf(slider -> !slider.isShown());
		assertEquals(5, sliders.size());
		String[] names = {"Place in Night drive", "Width", "Tint, ", "Tint, ", "Tint, "};
		for (int i = 0; i < sliders.size(); ++i) {
			Slider slider = sliders.get(i);
			// The rows scroll, as a screen reader makes them.
			slider.requestRectangleOnScreen(new Rect(0, 0,
					slider.getWidth(), slider.getHeight()), true);
			idle();
			// One stop: the thumb. Were the slider itself visible, TalkBack
			// would stop at it too, and a swipe there would change nothing.
			assertFalse("a stop of its own", slider
					.createAccessibilityNodeInfo().isVisibleToUser());
			AccessibilityNodeProvider thumb = slider
					.getAccessibilityNodeProvider();
			assertEquals("thumbs", 1, thumb.createAccessibilityNodeInfo(
					View.NO_ID).getChildCount());
			String said = said(thumb.createAccessibilityNodeInfo(0));
			assertTrue(said, said.contains(names[i]));
			assertTrue(said, said.contains(i == 0 ? "1:12" : "%"));
		}

		int before = set.size();
		Slider width = sliders.get(1);
		assertTrue(width.getAccessibilityNodeProvider().performAction(0,
				AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
		idle();
		assertTrue("the shader got it", set.size() > before);
		assertTrue(set.get(set.size() - 1).number() > 0.8);
		String said = said(width.getAccessibilityNodeProvider()
				.createAccessibilityNodeInfo(0));
		assertTrue(said, !said.contains("80%"));

		// A swipe is a step, not the whole way: 5 %, on every slider.
		for (int i = 0; i < sliders.size(); ++i) {
			if (i == 1) {
				continue;
			}
			Slider slider = sliders.get(i);
			float from = slider.getValue() / slider.getValueTo();
			int action = from > .5f
					? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
					: AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
			assertTrue(slider.getAccessibilityNodeProvider().performAction(0,
					action, null));
			idle();
			assertEquals(names[i] + i, .05f, Math.abs(
					slider.getValue() / slider.getValueTo() - from), .001f);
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

	private static final class Song implements SongRow.Host {
		@Override
		public SongPlace song() {
			return new SongPlace(ProjectPath.of("Night drive.mp3"), 222e6,
					72e6, true);
		}

		@NonNull
		@Override
		public String shader() {
			return "Rings";
		}

		@Override
		public void playFrom(double micros) {
		}

		@Override
		public void another() {
		}

		@Override
		public void remove() {
		}
	}

	private Adjusting.Host host() {
		return new Adjusting.Host() {
			@Override
			public void build(@NonNull Map<Control.Key, Control.Value> values,
					boolean open) {
			}

			@Override
			public boolean set(@NonNull Control.Key key,
					@NonNull Control.Value value) {
				set.add(value);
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
		};
	}
}
