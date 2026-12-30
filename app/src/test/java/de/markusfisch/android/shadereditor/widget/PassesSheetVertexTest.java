package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.Shadows;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.VertexFacts;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The mesh of a vertex shader in the passes sheet.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h740dp",
		sdk = 35)
public class PassesSheetVertexTest {
	private static final ProjectPath VERT = path("fish.vert");

	@Rule
	public final Screens screens = new Screens();

	private final List<String> calls = new ArrayList<>();
	private AppCompatActivity activity;
	private PassesSheet sheet;
	private ShaderEngine.PassWatcher watcher;
	private Consumer<RunningPasses> heard;

	@Test
	public void theVertexShaderIsATileBesideItsPass() {
		open();

		assertEquals(Arrays.asList("main", "fish.vert", "fish"), names());
	}

	@Test
	public void shownItHasItsWordsInPlaceOfTheSteps() {
		open();
		tile(1).performClick();
		tell(facts(0, 3, 70_000, -1));

		assertTrue(calls.contains("showPass fish.vert"));
		assertEquals(View.GONE, view(R.id.passes_steps).getVisibility());
		assertEquals(View.GONE, view(R.id.passes_about).getVisibility());
		assertEquals(View.VISIBLE, view(R.id.passes_vertex).getVisibility());
		assertTrue(texts().contains("3 outside the picture"));
		assertTrue(texts().contains(
				"Only the first 1,000 of 70,000 vertices are looked at"));
	}

	@Test
	public void aTapOnACountChoosesTheFirstOfThemAndPauses() {
		open();
		tile(1).performClick();
		tell(facts(2, 0, 1000, -1));

		button("2 with NaN or \u221e").performClick();

		// The first of them moved on until the picture stood.
		assertTrue(calls.contains("setPaused true"));
		assertFalse(calls.contains("lookAtVertex 5"));
		tell(facts(2, 0, 1000, -1), true);
		assertTrue(calls.contains("lookAtVertex 5"));
	}

	// The engine answers later than a finger presses.
	@Test
	public void fastArrowsLoseNoStep() {
		open();
		tile(1).performClick();
		tell(facts(0, 0, 1000, 7), true);

		button("Next gl_VertexID").performClick();
		button("Next gl_VertexID").performClick();
		tell(facts(0, 0, 1000, 8), true);
		button("Next gl_VertexID").performClick();

		assertTrue(calls.toString(), calls.contains("lookAtVertex 10"));
	}

	@Test
	public void aCountKeepsItsButtonWhileItChanges() {
		open();
		tile(1).performClick();
		tell(facts(2, 0, 1000, -1));
		View before = button("2 with NaN or \u221e");
		tell(facts(3, 0, 1000, -1));

		assertSame(before, button("3 with NaN or \u221e"));
	}

	// The number of a vertex is of another one then.
	@Test
	public void aBuildOfOtherVerticesForgetsTheChosenOne() {
		open();
		tile(1).performClick();
		tell(facts(0, 0, 1000, 7), true);
		calls.clear();

		heard.accept(passes(10));
		settle();
		assertFalse(calls.contains("lookAtVertex -1"));

		heard.accept(passes(12));
		settle();
		assertTrue(calls.contains("lookAtVertex -1"));
		assertFalse(texts().contains("gl_Position"));
	}

	// The sheet does not open again by itself, and without it nobody leaves
	// the mesh.
	@Test
	public void backFromHomeThePictureIsBack() {
		open();
		tile(1).performClick();
		calls.clear();

		sheet.onStop();
		settle();
		assertEquals(VERT, sheet.shownPass());
		sheet.onStart();
		settle();

		assertTrue(calls.contains("showPass null"));
		assertNull(sheet.shownPass());
	}

	@Test
	public void theArrowsStepTheVertexAndTheCopy() {
		open();
		tile(1).performClick();
		tell(facts(0, 0, 1000, 7));

		button("Next gl_VertexID").performClick();
		button("Next gl_InstanceID").performClick();
		button("Previous gl_VertexID").performClick();

		// Ten vertices a copy; each goes on from the one before.
		assertTrue(calls.contains("lookAtVertex 8"));
		assertTrue(calls.contains("lookAtVertex 18"));
		assertTrue(calls.contains("lookAtVertex 17"));
	}

	@Test
	public void closingTheSheetEndsTheLook() {
		open();
		tile(1).performClick();
		calls.clear();

		sheet.close();
		settle();

		assertTrue(calls.contains("showPass null"));
		assertNull(sheet.shownPass());
	}

	@Test
	public void theStepsAreBackForAPass() {
		open();
		tile(1).performClick();
		tile(2).performClick();

		assertEquals(View.VISIBLE, view(R.id.passes_steps).getVisibility());
		assertEquals(View.GONE, view(R.id.passes_vertex).getVisibility());
	}

	// A row that went would move all below, and a screen reader's place.
	@Test
	public void theLineOfThoseOutsideStaysAtNone() {
		open();
		tile(1).performClick();
		tell(facts(0, 3, 1000, -1));
		View line = button("3 outside the picture");

		tell(facts(0, 0, 1000, -1));

		assertSame(line, button("All inside the picture"));
		assertEquals(View.VISIBLE, line.getVisibility());
		assertFalse(line.isClickable());

		// Others are not in the picture either: it does not say all are.
		tell(facts(2, 0, 1000, -1));
		assertSame(line, button("0 outside the picture"));
	}

	@Test
	public void itSaysHowToChooseUntilOneIsChosen() {
		open();
		tile(1).performClick();
		tell(facts(0, 0, 1000, -1), true);

		assertTrue(shown("Tap a point in the picture"));
		assertFalse(texts().contains("\u2013"));

		tell(facts(0, 0, 1000, 7), true);
		assertFalse(shown("Tap a point in the picture"));
	}

	@Test
	public void fitIsInTheSheetsRowOnlyWhileItWouldChange() {
		open();
		assertEquals(View.GONE, view(R.id.passes_fit).getVisibility());

		tile(1).performClick();
		assertEquals(View.INVISIBLE, view(R.id.passes_fit).getVisibility());
		drag();
		assertEquals(View.VISIBLE, view(R.id.passes_fit).getVisibility());

		view(R.id.passes_fit).performClick();
		assertEquals(View.INVISIBLE, view(R.id.passes_fit).getVisibility());

		tile(2).performClick();
		assertEquals(View.GONE, view(R.id.passes_fit).getVisibility());
	}

	// A finger on the mesh, which moves it.
	private void drag() {
		View mesh = ((ViewGroup) view(R.id.main_coordinator)).getChildAt(0);
		long now = SystemClock.uptimeMillis();
		for (int i = 0; i < 4; ++i) {
			mesh.dispatchTouchEvent(MotionEvent.obtain(now, now + i * 16,
					i == 0 ? MotionEvent.ACTION_DOWN : i == 3
							? MotionEvent.ACTION_UP
							: MotionEvent.ACTION_MOVE, 40 + i * 40, 100, 0));
		}
		settle();
	}

	@Test
	@Config(qualifiers = "w891dp-h411dp-land")
	public void besideASideSheetTheNavigationBarCoversNoneOfIt() {
		open();
		var bars = android.graphics.Insets.of(0, 0, 0, 24);
		activity.getWindow().getDecorView().dispatchApplyWindowInsets(
				new android.view.WindowInsets.Builder()
						.setInsets(android.view.WindowInsets.Type
								.navigationBars(), bars)
						.setInsetsIgnoringVisibility(android.view.WindowInsets
								.Type.navigationBars(), bars)
						.build());
		settle();
		View scroll = view(R.id.passes_scroll);
		View sheetView = (View) scroll.getParent();
		assertEquals(24, sheetView.getPaddingBottom());

		tile(1).performClick();
		settle();
		// What scrolls runs under the bar, and its end comes up above it.
		assertEquals(0, sheetView.getPaddingBottom());
		assertEquals(24, scroll.getPaddingBottom());

		tile(2).performClick();
		settle();
		assertEquals(24, sheetView.getPaddingBottom());
		assertEquals(0, scroll.getPaddingBottom());
	}

	@Test
	@Config(qualifiers = "de-w320dp-h568dp", fontScale = 2f)
	public void nothingIsCutInANarrowWindowWithLargeGermanText() {
		assertNothingCut();
	}

	@Test
	@Config(qualifiers = "ru-w320dp-h568dp", fontScale = 2f)
	public void nothingIsCutInANarrowWindowWithLargeRussianText() {
		assertNothingCut();
	}

	// With none chosen and with one, with counts and with none.
	private void assertNothingCut() {
		open();
		tile(1).performClick();
		tell(facts(1000, 1000, 1000, -1), true);
		assertUncut(view(R.id.passes_vertex));
		tell(facts(0, 0, 1000, 999), true);
		assertUncut(view(R.id.passes_vertex));
		assertUncut((View) view(R.id.passes_fit).getParent());
	}

	private boolean shown(String words) {
		var found = new ArrayList<View>();
		view(R.id.passes_vertex).findViewsWithText(found, words,
				View.FIND_VIEWS_WITH_TEXT);
		return !found.isEmpty() && found.get(0).getVisibility() ==
				View.VISIBLE;
	}

	private static void assertUncut(View view) {
		if (view.getVisibility() != View.VISIBLE) {
			return;
		}
		if (view instanceof android.widget.Button) {
			float dp = view.getResources().getDisplayMetrics().density;
			assertTrue(view.getWidth() >= 48 * dp - 1);
			assertTrue(view.getHeight() >= 48 * dp - 1);
		}
		if (view instanceof TextView text && text.length() > 0) {
			var layout = text.getLayout();
			for (int i = 0; i < layout.getLineCount(); ++i) {
				assertTrue(text.getText().toString(), layout.getLineWidth(i) <=
						text.getWidth() - text.getPaddingLeft() -
								text.getPaddingRight() + 1);
			}
			assertTrue(text.getText().toString(), layout.getHeight() <=
					text.getHeight());
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				assertUncut(group.getChildAt(i));
			}
		}
	}

	// Also beside a side sheet, whose behavior takes what reaches the
	// coordinator.
	@Test
	public void aTapOnThePictureReachesTheMesh() {
		tapPicture();
	}

	@Test
	@Config(qualifiers = "w891dp-h411dp-land")
	public void aTapBesideASideSheetReachesTheMesh() {
		tapPicture();
	}

	private void tapPicture() {
		open();
		tile(1).performClick();
		settle();
		// As the code set aside, which lets the touches through.
		view(R.id.main_layout).setVisibility(View.GONE);
		View root = activity.getWindow().getDecorView();
		long now = SystemClock.uptimeMillis();
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_UP}) {
			root.dispatchTouchEvent(MotionEvent.obtain(now, now, action,
					root.getWidth() / 4f, root.getHeight() / 3f, 0));
		}
		settle();

		assertTrue(calls.toString(), calls.stream()
				.anyMatch(call -> call.startsWith("pickVertex")));
	}

	private static ProjectPath path(String name) {
		return ProjectPath.parse(name).value();
	}

	private static RunningPasses passes(int vertices) {
		return new RunningPasses(List.of(
				row("fish.frag", false, VERT, vertices),
				row("main.frag", true, null, 0)));
	}

	private static RunningPasses.Row row(String file, boolean output,
			ProjectPath vertex, int vertices) {
		var at = path(file);
		return new RunningPasses.Row(at, RunningPasses.Kind.PASS, output,
				true, List.of(), List.of(), List.of(), null, List.of(),
				new RunningPasses.SizeLine(at, 1, false, 1, 0, 0), 0, 1,
				List.of(), vertex == null ? null : new HostDirective.Draw(
						vertex, 1, HostDirective.Mode.TRIANGLES,
						vertices, 100,
						HostDirective.Blend.ADD), 1, vertex, false);
	}

	// Ten vertices a copy, captured of them; the first NaN is vertex 5.
	private static VertexFacts facts(int nan, int outside, int all,
			int chosen) {
		return new VertexFacts(VERT, false, 10, all / 10, 1000, nan, 0, 0,
				outside, new int[]{nan > 0 ? 5 : -1, -1, -1, -1}, false,
				List.of(), chosen < 0 ? null : new VertexFacts.Vertex(chosen,
				List.of(new VertexFacts.Value("gl_Position", "vec4",
						new double[]{0, 0, 0, 1})), new float[0]));
	}

	private void tell(VertexFacts facts) {
		tell(facts, false);
	}

	private void tell(VertexFacts facts, boolean paused) {
		watcher.onVertices(facts, paused);
		settle();
	}

	private OutputStrip strip() {
		return activity.findViewById(R.id.passes_outputs);
	}

	private View tile(int at) {
		return ((ViewGroup) strip().getChildAt(0)).getChildAt(at);
	}

	private List<String> names() {
		var names = new ArrayList<String>();
		var tiles = (ViewGroup) strip().getChildAt(0);
		for (int i = 0; i < tiles.getChildCount(); ++i) {
			names.add(tiles.getChildAt(i).getContentDescription().toString());
		}
		return names;
	}

	private View view(int id) {
		return activity.findViewById(id);
	}

	private List<String> texts() {
		var texts = new ArrayList<String>();
		collect(view(R.id.passes_vertex), texts);
		return texts;
	}

	private static void collect(View view, List<String> texts) {
		if (view instanceof TextView text) {
			texts.add(text.getText().toString());
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				collect(group.getChildAt(i), texts);
			}
		}
	}

	private View button(String said) {
		View found = find(view(R.id.passes_vertex), said);
		assertTrue("no button " + said, found != null);
		return found;
	}

	private static View find(View view, String said) {
		if (view instanceof android.widget.Button button &&
				(said.contentEquals(button.getText()) ||
						button.getContentDescription() != null && said
								.contentEquals(button
										.getContentDescription()))) {
			return view;
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				View found = find(group.getChildAt(i), said);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private void settle() {
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(500));
	}

	@SuppressWarnings("unchecked")
	private Object answer(String method, Class<?> result, Object[] args) {
		switch (method) {
			case "passes" -> {
				return passes(10);
			}
			case "setPassesListener" -> heard =
					(Consumer<RunningPasses>) args[0];
			case "watchPasses" -> watcher =
					(ShaderEngine.PassWatcher) args[0];
			case "showPass", "setPaused", "lookAtVertex", "pickVertex" -> calls.add(
					method + " " + args[0]);
			case "reads" -> {
				return List.of();
			}
			default -> {
			}
		}
		return result == boolean.class ? (Object) false
				: result == int.class ? (Object) 0
				: result == float.class ? (Object) 1f : null;
	}

	private <T> T fake(Class<T> type) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) -> answer(
						method.getName(), method.getReturnType(), args)));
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
		sheet = new PassesSheet(activity, fake(PassesSheet.Engine.class),
				fake(PassesSheet.Code.class), fake(PassesSheet.Line.class),
				fake(PassesSheet.Host.class));
		settle();
		sheet.toggle();
		settle();
	}
}
