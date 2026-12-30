package de.markusfisch.android.shadereditor.widget;

import de.markusfisch.android.shadereditor.project.RenderPlan;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.Shadows;
import android.widget.ListView;
import android.view.ViewGroup;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

import android.app.Application;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;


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
import de.markusfisch.android.shadereditor.project.ProjectPath;

// A pass shown, named by its chip or by the line under the toolbar.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class,
		qualifiers = "w360dp-h640dp-420dpi")
public class PassesSheetShownLineTest {
	@Rule
	public final Screens screens = new Screens();

	private AppCompatActivity activity;
	private PassesSheet sheet;
	// The files shown, null for the output.
	private final List<ProjectPath> shown = new ArrayList<>();

	@Test
	public void theLineNamesThePassAndGoesBack() {
		open(1.3f, "blur.frag", "main.frag");
		assertLine("Showing blur.frag");
		activity.findViewById(R.id.shown_line_output).performClick();
		idle();
		assertNull(shown.get(shown.size() - 1));
		assertEquals(View.GONE, line().getVisibility());
	}

	@Test
	public void aLongNameIsCutKeepingItsEnding() {
		String name = "a".repeat(55) + ".frag";
		open(2, name, "main.frag");
		TextView text = activity.findViewById(R.id.shown_line_text);
		assertEquals(View.VISIBLE, line().getVisibility());
		assertEquals(0, text.getLayout().getEllipsisCount(0));
		String cut = text.getText().toString();
		assertEquals(cut, true, cut.startsWith("Showing a") &&
				cut.endsWith(".frag"));
		// Heard whole.
		assertEquals("Showing " + name,
				String.valueOf(ViewCompat.getAccessibilityPaneTitle(line())));
	}

	@Test
	@Config(sdk = 35, qualifiers = "w360dp-h640dp")
	public void atTheLargestFontEverySizeIsReadWhole() {
		open(2, "a.frag", "main.frag");
		var file = ProjectPath.of("a.frag");
		var row = new RunningPasses.Row(file, RunningPasses.Kind.PASS, false,
				true, List.of(), List.of(), null, List.of(),
				new RunningPasses.SizeLine(file, 1, false,
						new RenderPlan.Scale(.5, .25), 0, 0, null), 0, 1);
		ReflectionHelpers.callInstanceMethod(sheet, "chooseSize",
				ClassParameter.from(View.class, line()),
				ClassParameter.from(RunningPasses.Row.class, row));
		idle();
		var popup = Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.getLatestPopupWindow();
		var list = find((ViewGroup) popup.getContentView());
		list.measure(View.MeasureSpec.makeMeasureSpec(popup.getWidth(),
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				5000, View.MeasureSpec.EXACTLY));
		list.layout(0, 0, popup.getWidth(), 5000);
		assertTrue(list.getChildCount() > 3);
		for (int i = 0; i < list.getChildCount(); ++i) {
			var text = words(list.getChildAt(i));
			assertTrue(text.getText().toString(), text.getLineCount() <= 2);
			for (int k = 0; k < text.getLineCount(); ++k) {
				assertEquals(text.getText().toString(), 0,
						text.getLayout().getEllipsisCount(k));
			}
		}
	}

	// The first words of a row of a menu.
	private static TextView words(View row) {
		if (row instanceof TextView text) {
			return text;
		}
		if (!(row instanceof ViewGroup group)) {
			return null;
		}
		for (int i = 0; i < group.getChildCount(); ++i) {
			TextView text = words(group.getChildAt(i));
			if (text != null) {
				return text;
			}
		}
		return null;
	}

	private static ListView find(ViewGroup group) {
		if (group instanceof ListView list) {
			return list;
		}
		for (int i = 0; i < group.getChildCount(); ++i) {
			if (group.getChildAt(i) instanceof ViewGroup child) {
				ListView list = find(child);
				if (list != null) {
					return list;
				}
			}
		}
		return null;
	}

	@Test
	public void theButtonGoesBelowOnlyWhereOneLineIsTooNarrow() {
		open(1.3f, "blur.frag", "main.frag");
		assertEquals(android.widget.LinearLayout.HORIZONTAL,
				line().getOrientation());
	}

	@Test
	public void atTheLargestFontTheWordsStandWhole() {
		open(2, "a.frag", "main.frag");
		TextView text = activity.findViewById(R.id.shown_line_text);
		assertEquals("Showing a.frag", text.getText().toString());
		assertEquals(android.widget.LinearLayout.VERTICAL,
				line().getOrientation());
	}

	private void open(float font, String pass, String title) {
		RuntimeEnvironment.setFontScale(font);
		var controller = screens.build(AppCompatActivity.class);
		activity = controller.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		controller.create().start().resume().visible();
		activity.setContentView(R.layout.activity_main);
		var file = ProjectPath.of(pass);
		var passes = new RunningPasses(List.of(row(file, false),
				row(ProjectPath.of(title), true)));
		var engine = (PassesSheet.Engine) Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[]{PassesSheet.Engine.class},
				(proxy, method, args) -> {
					if (method.getName().equals("showPass")) {
						shown.add((ProjectPath) args[0]);
					}
					return method.getName().equals("passes") ? passes
							: nothing(method.getReturnType());
				});
		sheet = new PassesSheet(activity, engine,
				fake(PassesSheet.Code.class, Map.of()),
				fake(PassesSheet.Line.class, Map.of()),
				fake(PassesSheet.Host.class, Map.of("reads", List.of())));
		sheet.setAvailable(true);
		idle();
		sheet.show(file);
		idle();
	}

	private static RunningPasses.Row row(ProjectPath file, boolean output) {
		return new RunningPasses.Row(file, RunningPasses.Kind.PASS, output,
				true, List.of(), List.of(), null, List.of(),
				new RunningPasses.SizeLine(file, 1, false, 1, 0, 0), 0, 1);
	}

	private static Object nothing(Class<?> result) {
		return result == boolean.class ? (Object) false
				: result == int.class ? (Object) 0
				: result == float.class ? (Object) 1f : null;
	}

	// Answers what a test does not name with nothing.
	private static <T> T fake(Class<T> type, Map<String, Object> answers) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) ->
						answers.containsKey(method.getName())
								? answers.get(method.getName())
								: nothing(method.getReturnType())));
	}

	private static void idle() {
		for (int i = 0; i < 6; ++i) {
			ShadowLooper.idleMainLooper();
		}
	}

	private FittingLinearLayout line() {
		return activity.findViewById(R.id.shown_line);
	}

	private void assertLine(String words) {
		assertEquals(View.VISIBLE, line().getVisibility());
		assertEquals(words, ((TextView) activity.findViewById(
				R.id.shown_line_text)).getText().toString());
		assertEquals(words, String.valueOf(
				ViewCompat.getAccessibilityPaneTitle(line())));
	}
}
