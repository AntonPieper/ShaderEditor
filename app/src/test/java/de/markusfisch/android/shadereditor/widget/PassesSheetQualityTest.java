package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.chip.ChipGroup;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;

// The quality of one's own at the end of the sheet's quality line.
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

	private AlertDialog field() {
		activity.findViewById(R.id.passes_own_quality).performClick();
		ShadowLooper.idleMainLooper();
		return (AlertDialog) ((DialogFragment) activity
				.getSupportFragmentManager()
				.findFragmentByTag(PassesSheet.QUALITY_FIELD))
				.requireDialog();
	}

	@Test
	@Config(qualifiers = "ru-w360dp-h640dp", fontScale = 2f)
	public void theChipOfOnesOwnIsWholeInTheLargestText() {
		open();
		// Text is measured as it is drawn.
		var chip = (TextView) activity.findViewById(R.id.passes_own_quality);
		((TextView) activity.findViewById(R.id.passes_render_size))
				.setText("720 × 1280");
		var line = (View) chip.getParent();
		var metrics = activity.getResources().getDisplayMetrics();
		line.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0,
				View.MeasureSpec.UNSPECIFIED));
		line.layout(0, 0, line.getMeasuredWidth(), line.getMeasuredHeight());
		float text = chip.getPaint().measureText(chip.getText().toString());
		assertTrue(chip.getRight() + " in " + line.getWidth(),
				chip.getRight() <= line.getWidth() &&
						chip.getWidth() >= text);
	}

	@Test
	public void theFieldOffersTheQualityTypedLast() {
		open();
		var dialog = field();
		((EditText) dialog.findViewById(R.id.number)).getText().append("2/5");
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		ShadowLooper.idleMainLooper();
		View own = activity.findViewById(R.id.passes_own_quality);
		assertEquals("0.4", ((TextView) own).getText().toString());
		((ChipGroup) activity.findViewById(R.id.passes_quality))
				.getChildAt(4).performClick();
		ShadowLooper.idleMainLooper();
		assertEquals("2/5", ((EditText) field().findViewById(R.id.number))
				.getText().toString());
	}
}
