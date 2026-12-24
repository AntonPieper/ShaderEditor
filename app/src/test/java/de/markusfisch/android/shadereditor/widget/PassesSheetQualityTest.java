package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.chip.Chip;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;

// The sheet's quality line: the render size, and the quality in a box with
// a menu at its end.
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

	private Chip box() {
		return activity.findViewById(R.id.passes_quality);
	}

	// The list of the menu the box opens.
	private ListView menu() {
		box().performClick();
		ShadowLooper.idleMainLooper();
		View content = shadowOf(RuntimeEnvironment.getApplication())
				.getLatestPopupWindow().getContentView();
		return find(content);
	}

	private static ListView find(View view) {
		if (view instanceof ListView list) {
			return list;
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				ListView list = find(group.getChildAt(i));
				if (list != null) {
					return list;
				}
			}
		}
		return null;
	}

	// The titles of the menu, the checked one marked.
	private static List<String> titles(ListView menu) {
		var titles = new ArrayList<String>();
		for (int i = 0; i < menu.getAdapter().getCount(); ++i) {
			var item = (MenuItem) menu.getAdapter().getItem(i);
			titles.add((item.isChecked() ? "*" : "") + item.getTitle());
		}
		return titles;
	}

	private static void choose(ListView menu, String title) {
		int at = titles(menu).indexOf(title);
		menu.performItemClick(null, at, at);
		ShadowLooper.idleMainLooper();
	}

	private AlertDialog field() {
		choose(menu(), activity.getString(R.string.number_other));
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
	@Config(qualifiers = "ru-w360dp-h640dp", fontScale = 2f)
	public void theBoxIsWholeInTheLargestTextAndEndsAsTheLimits() {
		open();
		type("1/32");
		var size = (TextView) activity.findViewById(R.id.passes_render_size);
		size.setText("1080 × 2424");
		var line = (View) box().getParent();
		int width = activity.getResources().getDisplayMetrics().widthPixels;
		line.measure(View.MeasureSpec.makeMeasureSpec(width,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0,
				View.MeasureSpec.UNSPECIFIED));
		line.layout(0, 0, line.getMeasuredWidth(), line.getMeasuredHeight());
		float text = box().getPaint().measureText(box().getText().toString());
		assertTrue(box().getWidth() + " for " + text, box().getWidth() >= text);
		// The size goes below its name, the box stays at the end.
		assertEquals(width - activity.getResources()
				.getDimensionPixelSize(R.dimen.se_margin_screen),
				box().getRight());
		var words = (ViewGroup) size.getParent();
		assertTrue(words.getRight() <= box().getLeft());
		assertTrue(size.getRight() <= words.getWidth());
	}

	@Test
	public void theMenuListsTheQualitiesAndOtherLast() {
		open();
		var menu = menu();
		assertEquals(List.of("1/32", "1/16", "1/8", "1/4", "1/2", "*1/1",
				"2/1", "Other…"), titles(menu));
		choose(menu, "1/2");
		assertEquals("1/2", box().getText().toString());
		assertTrue(box().getContentDescription().toString(),
				box().getContentDescription().toString()
						.startsWith("Quality, 1/2, "));
	}

	@Test
	public void onesOwnIsListedAndTheFieldOffersItAsTyped() {
		open();
		type("2/5");
		assertEquals("0.4", box().getText().toString());
		assertEquals(List.of("1/32", "1/16", "1/8", "1/4", "1/2", "1/1",
				"2/1", "*0.4", "Other…"), titles(menu()));
		choose(menu(), "1/2");
		assertEquals("2/5", ((EditText) field().findViewById(R.id.number))
				.getText().toString());
	}
}
