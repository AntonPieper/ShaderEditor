package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;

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
import de.markusfisch.android.shadereditor.activity.managers.ExtraKeysManager;
import de.markusfisch.android.shadereditor.activity.managers.ShaderViewManager;
import de.markusfisch.android.shadereditor.activity.managers.UIManager;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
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
	private UIManager ui;
	private PassesSheet sheet;
	// The files shown, null for the output.
	private final List<ProjectPath> shown = new ArrayList<>();

	@Test
	public void withRoomTheChipNamesThePass() {
		open(1, "blur.frag", "main.frag");
		assertChip("blur.frag");
	}

	@Test
	public void withoutRoomTheLineNamesItAndGoesBack() {
		open(1.3f, "blur.frag", "main.frag");
		assertLine("Showing blur.frag");
		// In the chip's place, the way into the sheet.
		assertEquals(View.VISIBLE, activity.findViewById(R.id.quality)
				.getVisibility());

		activity.findViewById(R.id.shown_line_output).performClick();
		idle();
		assertNull(shown.get(shown.size() - 1));
		assertEquals(View.GONE, line().getVisibility());
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land-420dpi")
	public void aLongNameStandsInTheChipWhereThereIsRoom() {
		open(1, "a".repeat(55) + ".frag", "main.frag");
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

	@Test
	public void theErrorButtonBringsTheLineOnceAndDoesNotTakeItBack() {
		open(1, "blur.frag", "main.frag");
		View errors = activity.findViewById(R.id.show_errors);
		List<Integer> seen = new ArrayList<>();
		for (int i = 0; i < 3; ++i) {
			errors.setVisibility(View.VISIBLE);
			idle();
			seen.add(line().getVisibility());
			errors.setVisibility(View.GONE);
			idle();
			seen.add(line().getVisibility());
		}
		assertEquals(List.of(View.VISIBLE, View.VISIBLE, View.VISIBLE,
				View.VISIBLE, View.VISIBLE, View.VISIBLE), seen);
	}

	@Test
	public void whatChangesWhileTypingLeavesTheLineAsItIs() {
		open(1.3f, "blur.frag", "main.frag");
		for (String rate : new String[]{"9 fps", "120 fps", null}) {
			ui.setFrameRate(rate);
			idle();
			assertEquals(rate, View.VISIBLE, line().getVisibility());
		}
		ui.showNotice("Shader saved", 1000);
		ui.setToolbarTitle("main.frag", "Tinderbox", List.of(), true);
		idle();
		assertEquals(View.VISIBLE, line().getVisibility());
	}

	@Test
	public void besideTheLineTheControlIsShortAndTheSecondLineWhole() {
		open(1.3f, "blur.frag", "a.frag");
		assertLine("Showing blur.frag");
		assertEquals("2", chipText());
		TextView second = activity.findViewById(R.id.toolbar_subtitle);
		assertEquals("60 fps \u00b7 Tinderbox", second.getText().toString());
		assertEquals(0, second.getLayout().getEllipsisCount(0));
	}

	@Test
	public void atTheLargestFontOnChangeStaysToBeRead() {
		open(2, "blur.frag", "a");
		String onChange = activity.getString(R.string.passes_on_change);
		ui.setFrameRate(onChange);
		idle();
		TextView second = activity.findViewById(R.id.toolbar_subtitle);
		var layout = second.getLayout();
		int read = layout.getEllipsisCount(0) == 0
				? second.length()
				: layout.getEllipsisStart(0);
		// The word alone fits, but not with the mark of the cut behind it.
		assertTrue(second.getText() + " cut at " + read,
				read >= onChange.length() - 1);
	}

	@Test
	public void anEyeThatIsGoneTakesNoRoom() {
		open(1.3f, "blur.frag", "main.frag");
		assertLine("Showing blur.frag");
		activity.findViewById(R.id.toggle_code).setVisibility(View.GONE);
		idle();
		assertChip("blur.frag");
	}

	private String chipText() {
		Spinner quality = activity.findViewById(R.id.quality);
		return ((TextView) quality.getSelectedView()).getText().toString();
	}

	private void open(float font, String pass, String title) {
		RuntimeEnvironment.setFontScale(font);
		var controller = screens.build(AppCompatActivity.class);
		activity = controller.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		controller.create().start().resume().visible();
		activity.setContentView(R.layout.activity_main);
		var views = new ShaderViewManager(activity,
				activity.findViewById(R.id.preview),
				activity.findViewById(R.id.quality),
				fake(ShaderViewManager.Listener.class, Map.of()));
		ui = new UIManager(activity, new EditorFragment(),
				new ExtraKeysManager(activity,
						activity.findViewById(android.R.id.content),
						fake(ExtraKeysManager.Editor.class, Map.of())),
				views);
		activity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
		ui.setToolbarTitle(title, "Tinderbox", List.of(), false);
		ui.setFrameRate("60 fps");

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
				fake(PassesSheet.Code.class, Map.of()), ui,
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

	private void assertChip(String name) {
		assertEquals(View.GONE, line().getVisibility());
		ViewGroup toolbar = activity.findViewById(R.id.toolbar);
		for (int i = 0; i < toolbar.getChildCount(); ++i) {
			if (toolbar.getChildAt(i) instanceof Chip chip) {
				assertEquals(View.VISIBLE, chip.getVisibility());
				assertEquals(name, chip.getText().toString());
				return;
			}
		}
		throw new AssertionError("no chip");
	}
}
