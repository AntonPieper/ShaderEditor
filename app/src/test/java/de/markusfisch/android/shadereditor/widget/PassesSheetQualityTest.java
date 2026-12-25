package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.DialogFragment;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;

// The sheet's resolution: a step for each quality, and one's own last.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class PassesSheetQualityTest {
	@Rule
	public final Screens screens = new Screens();

	private AppCompatActivity activity;

	// Answers what a test does not name with nothing.
	private static <T> T fake(Class<T> type, Map<String, Object> answers) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) -> {
					Class<?> result = method.getReturnType();
					return answers.containsKey(method.getName())
							? answers.get(method.getName())
							: result == boolean.class ? (Object) false
							: result == int.class ? (Object) 4096
							: result == float.class ? (Object) 1f : null;
				}));
	}

	private void open() {
		var controller = screens.build(AppCompatActivity.class);
		activity = controller.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		controller.create();
		var root = new FrameLayout(activity);
		activity.getLayoutInflater().inflate(R.layout.activity_main, root);
		activity.setContentView(root);
		controller.start().resume().visible();
		new PassesSheet(activity,
				fake(PassesSheet.Engine.class,
						Map.of("passes", RunningPasses.NONE)),
				fake(PassesSheet.Code.class, Map.of()),
				fake(PassesSheet.Line.class, Map.of()),
				fake(PassesSheet.Host.class, Map.of("reads", List.of())))
				.toggle();
		ShadowLooper.idleMainLooper();
	}

	private ViewGroup cells() {
		return (ViewGroup) ((ViewGroup) activity.findViewById(
				R.id.passes_qualities)).getChildAt(0);
	}

	// What the steps say, the chosen one marked.
	private List<String> steps() {
		var said = new ArrayList<String>();
		for (int i = 0; i < cells().getChildCount(); ++i) {
			var cell = (TextView) cells().getChildAt(i);
			said.add((cell.isActivated() ? "*" : "") + cell.getText());
		}
		return said;
	}

	private void choose(int step) {
		cells().getChildAt(step).performClick();
		ShadowLooper.idleMainLooper();
	}

	private AlertDialog field() {
		choose(cells().getChildCount() - 1);
		return (AlertDialog) ((DialogFragment) activity
				.getSupportFragmentManager()
				.findFragmentByTag(PassesSheet.QUALITY_FIELD))
				.requireDialog();
	}

	private void type(String text) {
		var dialog = field();
		EditText number = dialog.findViewById(R.id.number);
		number.setText(text);
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		ShadowLooper.idleMainLooper();
	}

	@Test
	public void theQualitiesAreStepsAndOtherIsLast() {
		open();
		assertEquals(List.of("1/32", "1/16", "1/8", "1/4", "1/2", "*1/1",
				"2/1", "Other…"), steps());
		choose(4);
		assertEquals(List.of("1/32", "1/16", "1/8", "1/4", "*1/2", "1/1",
				"2/1", "Other…"), steps());
	}

	@Test
	public void onesOwnStandsLastAndTheFieldOffersItAsTyped() {
		open();
		type("2/5");
		assertEquals(List.of("1/32", "1/16", "1/8", "1/4", "1/2", "1/1",
				"2/1", "*0.4…"), steps());
		choose(4);
		assertEquals("Other…", steps().get(7));
		assertEquals("2/5", ((EditText) field().findViewById(R.id.number))
				.getText().toString());
	}
}
