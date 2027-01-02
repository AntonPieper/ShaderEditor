package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.app.Application;
import android.os.Looper;
import android.text.Layout;
import android.view.LayoutInflater;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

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

// A control's name once its value was changed and the arrow takes room.
// Robolectric measures text from SDK 26 on only.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp",
		sdk = 35)
public class ControlNameTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");

	@Rule
	public final Screens screens = new Screens();

	@Test
	public void itsWordsStayWhole() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		ControlPanel panel = (ControlPanel) LayoutInflater.from(activity)
				.inflate(R.layout.control_panel, null);
		activity.setContentView(panel);
		Control control = new Control(MAIN, 1, 2, "Background", "Background",
				Control.Kind.FLOAT, 0, 1, List.of(), Control.Value.of(0.3), null, null);

		panel.open(new Adjusting(host()).runs(
				new Adjusting.Shader("a", MAIN), List.of(control),
				Map.of(control.key(), Control.Value.of(0.8))), () -> {
		});
		Shadows.shadowOf(Looper.getMainLooper()).idle();

		ArrayList<android.view.View> named = new ArrayList<>();
		panel.findViewsWithText(named, "Background",
				android.view.View.FIND_VIEWS_WITH_TEXT);
		TextView name = named.stream()
				.filter(v -> v instanceof TextView)
				.map(v -> (TextView) v)
				.findFirst().orElse(null);
		assertNotNull(name);
		assertNotNull("changed", name.getCompoundDrawablesRelative()[2]);
		Layout layout = name.getLayout();
		assertEquals(1, layout.getLineCount());
	}

	private static Adjusting.Host host() {
		return new Adjusting.Host() {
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
		};
	}
}
