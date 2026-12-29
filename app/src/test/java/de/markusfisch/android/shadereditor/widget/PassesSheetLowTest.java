package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.sidesheet.SideSheetBehavior;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.RateEvents;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.opengl.PassPicture;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.PassOutputs;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The sheet as it opens: low, with the frame rate limit and the resolution
// as steps and the outputs as pictures, and what is below pulled up.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h740dp",
		sdk = {23, 35})
public class PassesSheetLowTest {
	private static final String[] EIGHT = {"scene.frag", "bright.frag",
			"blur-x.frag", "blur-y.frag", "depth.frag", "fog.frag",
			"grain.frag", "main.frag"};

	@Rule
	public final Screens screens = new Screens();

	private final List<String> calls = new ArrayList<>();
	private AppCompatActivity activity;
	private PassesSheet sheet;
	private ShaderEngine.PassWatcher watcher;
	private Consumer<CharSequence> rate;
	private Consumer<RunningPasses> heard;
	private RunningPasses passes;
	private float quality = 1;
	private int limit;

	@Test
	public void itOpensLowUnderTheOutputs() {
		open(rows(0, List.of(), EIGHT));
		assertEquals(BottomSheetBehavior.STATE_COLLAPSED,
				behavior().getState());
		int height = root().getHeight() - bottomSheet().getTop();
		int strip = bottomOf(strip());
		assertEquals(strip, height, 1);
		assertTrue(bottomSheet().getHeight() > height);
		// What is below does not look out behind the system's bar.
		assertEquals(0f, list().getAlpha(), 0f);
		// Closed and opened again it is low again.
		behavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		settle();
		assertEquals(BottomSheetBehavior.STATE_EXPANDED,
				behavior().getState());
		assertEquals(1f, list().getAlpha(), 0f);
		sheet.close();
		settle();
		sheet.toggle();
		settle();
		assertEquals(BottomSheetBehavior.STATE_COLLAPSED,
				behavior().getState());
	}

	// Text has its real size in the tests of Android 15 only.
	@Test
	@Config(sdk = 35)
	public void thePictureHasMoreThanHalfOfTheScreen() {
		open(rows(0, List.of(), EIGHT));
		int height = root().getHeight() - bottomSheet().getTop();
		assertTrue(height / density() + " dp", height < .45f *
				root().getHeight());
	}

	@Test
	public void itStaysPulledUpWhenThePassesChange() {
		open(rows(0, List.of(), EIGHT));
		behavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		settle();
		tell(rows(0, List.of(), "scene.frag", "main.frag"));
		settle();
		assertEquals(BottomSheetBehavior.STATE_EXPANDED,
				behavior().getState());
	}

	@Test
	public void onePassHasNoOutputsAndIsWhole() {
		open(rows(0, List.of(), "main.frag"));
		assertEquals(View.GONE, strip().getVisibility());
		assertEquals(root().getHeight(), bottomSheet().getBottom(), 1);
		assertEquals(1f, ((View) activity.findViewById(R.id.passes_gpu))
				.getAlpha(), 0f);
	}

	@Test
	public void theResultIsFirstAndEachVariableHasAPicture() {
		open(rows(0, List.of("flow", "ink", "heat"), EIGHT));
		assertEquals(List.of("main", "scene", "bright", "blur-x", "blur-y",
				"depth", "flow", "ink", "heat", "grain"), names());
		assertTrue(tile(0).isSelected());
	}

	@Test
	public void aMainFileIsCalledAsItsFolder() {
		open(rows(0, List.of(), "Bloom 1.2/blur.frag",
				"Bloom 1.2/main.frag"));
		assertEquals(List.of("Bloom 1.2", "blur"), names());
	}

	@Test
	public void twoOfOneNameSayTheirFolder() {
		open(rows(0, List.of(), "a/blur.frag", "b/blur.frag", "main.frag"));
		assertEquals(List.of("main", "a/blur", "b/blur"), names());
	}

	@Test
	public void aTapShowsAnOutputAndTheSheetStaysLow() {
		open(rows(0, List.of("flow", "ink", "heat"), EIGHT));
		tile(7).performClick();
		settle();
		assertEquals("showPass fog.frag 1", calls.get(calls.size() - 1));
		assertTrue(sheet.isOpen());
		assertEquals(BottomSheetBehavior.STATE_COLLAPSED,
				behavior().getState());
		assertTrue(tile(7).isSelected());
		assertFalse(tile(0).isSelected());
		assertEquals(0, scroll().getScrollY());
		// It is in sight whole.
		assertTrue(tile(7).getRight() <= strip().getScrollX() +
				strip().getWidth());
		tile(0).performClick();
		settle();
		assertEquals("showPass null 0", calls.get(calls.size() - 1));
		assertTrue(tile(0).isSelected());
	}

	// The strip shows the pictures of the rows: nothing else is asked of
	// the engine, however many there are, and a round lays nothing out.
	@Test
	public void theStripHasThePicturesOfTheRows() {
		open(rows(0, List.of(), EIGHT));
		watcher.onPictures(pictures(0xff102030));
		settle();
		var first = bitmap(tile(1));
		assertNotNull(first);
		assertEquals(first, ((BitmapDrawable) ((ImageView) list()
				.getChildAt(0).findViewById(R.id.pass_picture))
				.getDrawable()).getBitmap());
		int[] layouts = {0};
		root().getViewTreeObserver().addOnGlobalLayoutListener(
				() -> ++layouts[0]);
		watcher.onPictures(pictures(0xff302010));
		ShadowLooper.idleMainLooper();
		assertNotSame(first, bitmap(tile(1)));
		assertEquals(0, layouts[0]);
		assertEquals(1, calls.stream().filter("watch"::equals).count());
	}

	@Test
	public void aNewRateLaysNothingOut() {
		open(rows(0, List.of(), EIGHT));
		rate.accept("58 fps");
		settle();
		TextView says = activity.findViewById(R.id.passes_frame);
		assertEquals("58 fps", says.getText().toString());
		int[] layouts = {0};
		root().getViewTreeObserver().addOnGlobalLayoutListener(
				() -> ++layouts[0]);
		for (String next : new String[]{"9 fps", "120 fps", "on change"}) {
			rate.accept(next);
			ShadowLooper.idleMainLooper();
			assertEquals(next, says.getText().toString());
			assertFalse(next, root().isLayoutRequested());
		}
		assertEquals(0, layouts[0]);
		assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE,
				says.getAccessibilityLiveRegion());
		sheet.close();
		assertEquals(null, rate);
	}

	@Test
	public void theLimitsAreSteps() {
		open(rows(0, List.of(), "main.frag"));
		assertEquals(List.of("5", "15", "30", "60", "*None", "Other…"),
				steps(R.id.passes_limits));
		cell(R.id.passes_limits, 2).performClick();
		settle();
		assertEquals("keepFrameRateLimit 30", calls.get(calls.size() - 1));
		assertEquals(List.of("5", "15", "*30", "60", "None", "Other…"),
				steps(R.id.passes_limits));
		type(R.id.passes_limits, PassesSheet.LIMIT_FIELD, "24");
		assertEquals(List.of("5", "15", "30", "60", "None", "*24…"),
				steps(R.id.passes_limits));
	}

	@Test
	public void theFilesOwnRateStandsInThePlaceOfNone() {
		open(rows(20, List.of(), "main.frag"));
		assertEquals(List.of("5", "15", "30", "60", "*20 · main.frag",
				"Other…"), steps(R.id.passes_limits));
	}

	@Test
	public void nothingThatRunsHasNoLimitToChoose() {
		open(RunningPasses.NONE);
		assertFalse(cell(R.id.passes_limits, 0).isEnabled());
		assertEquals("–", ((TextView) activity.findViewById(
				R.id.passes_frame)).getText().toString());
	}

	// All of them in sight, each at least 48 dp high, in the usual text.
	@Test
	@Config(qualifiers = "de-w360dp-h740dp", sdk = 35)
	public void theStepsAreAllInSight() {
		open(rows(0, List.of(), EIGHT));
		for (int id : new int[]{R.id.passes_limits, R.id.passes_qualities}) {
			var cells = cells(id);
			assertTrue(cells.getChildAt(0).getHeight() >= 48 * density());
			for (int i = 0; i < cells.getChildCount(); ++i) {
				assertEquals(cells.getChildAt(0).getTop(),
						cells.getChildAt(i).getTop());
			}
			assertEquals(cells.getWidth() - cells.getPaddingRight(),
					cells.getChildAt(cells.getChildCount() - 1).getRight());
		}
	}

	// In the largest text the steps go onto more lines: none is cut at the
	// row's edge, and none of their words.
	@Test
	@Config(qualifiers = "de-w360dp-h740dp", fontScale = 2f, sdk = 35)
	public void inTheLargestTextNothingIsCutInGerman() {
		assertStepsWhole();
	}

	@Test
	@Config(qualifiers = "de-w320dp-h640dp", fontScale = 2f, sdk = 35)
	public void inTheLargestTextNothingIsCutInNarrowGerman() {
		assertStepsWhole();
	}

	@Test
	@Config(qualifiers = "ru-w360dp-h740dp", fontScale = 2f, sdk = 35)
	public void inTheLargestTextNothingIsCutInRussian() {
		assertStepsWhole();
	}

	@Test
	@Config(qualifiers = "ru-w320dp-h640dp", fontScale = 2f, sdk = 35)
	public void inTheLargestTextNothingIsCutInNarrowRussian() {
		assertStepsWhole();
	}

	@Test
	@Config(qualifiers = "uk-w320dp-h640dp", fontScale = 2f, sdk = 35)
	public void inTheLargestTextNothingIsCutInNarrowUkrainian() {
		assertStepsWhole();
	}

	// The file's own rate with its name, and a value of one's own.
	private void assertStepsWhole() {
		quality = 2;
		open(rows(20, List.of(), EIGHT));
		for (int id : new int[]{R.id.passes_limits, R.id.passes_qualities}) {
			assertWhole(activity.findViewById(id));
		}
		limit = 24;
		sheet.viewChanged();
		settle();
		assertWhole(activity.findViewById(R.id.passes_limits));
	}

	// Android 6 squeezed the steps of a row that was nearly as wide as
	// there is room, by its padding: blank boxes and cut words. Text is a
	// pixel a letter there in these tests.
	@Test
	@Config(qualifiers = "w360dp-h740dp-mdpi", sdk = 23)
	public void stepsAsWideAsTheirRowAreNotSqueezed() {
		open(rows(0, List.of(), "main.frag"));
		var row = new StepRow(activity, null);
		row.setPadding(12, 0, 12, 0);
		row.show(Collections.nCopies(4, "x".repeat(70)), 0, null);
		row.measure(View.MeasureSpec.makeMeasureSpec(360,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0,
						View.MeasureSpec.UNSPECIFIED));
		row.layout(0, 0, 360, row.getMeasuredHeight());
		assertWhole(row);
	}

	private static void assertWhole(View row) {
		var cells = cellsOf(row);
		for (int i = 0; i < cells.getChildCount(); ++i) {
			var cell = (TextView) cells.getChildAt(i);
			var text = cell.getText().toString();
			assertTrue(text, cell.getWidth() >= Math.floor(cell.getPaint()
					.measureText(text)) + cell.getPaddingLeft() +
					cell.getPaddingRight() || cell.getLineCount() > 1);
			for (int line = 0; line < cell.getLineCount(); ++line) {
				assertEquals(text, 0, cell.getLayout().getEllipsisCount(line));
			}
			assertTrue(text, cell.getLeft() >= 0 &&
					cell.getRight() <= row.getWidth());
		}
	}

	private static ViewGroup cellsOf(View row) {
		return (ViewGroup) row;
	}

	@Test
	public void aStepIsReadAsAChoice() {
		open(rows(0, List.of(), "main.frag"));
		var none = AccessibilityNodeInfo.obtain();
		cell(R.id.passes_limits, 4).onInitializeAccessibilityNodeInfo(none);
		assertEquals(RadioButton.class.getName(), none.getClassName());
		assertTrue(none.isCheckable());
		assertTrue(none.isChecked());
		var other = AccessibilityNodeInfo.obtain();
		cell(R.id.passes_limits, 5).onInitializeAccessibilityNodeInfo(other);
		assertFalse(other.isCheckable());
	}

	// What the keys go to is in sight.
	@Test
	public void theFocusPullsItUp() {
		open(rows(0, List.of(), EIGHT));
		cell(R.id.passes_limits, 0).setFocusableInTouchMode(true);
		cell(R.id.passes_limits, 0).requestFocus();
		settle();
		assertEquals(BottomSheetBehavior.STATE_COLLAPSED,
				behavior().getState());
		View row = list().getChildAt(3);
		row.setFocusableInTouchMode(true);
		row.requestFocus();
		settle();
		assertEquals(BottomSheetBehavior.STATE_EXPANDED,
				behavior().getState());
	}

	// Beside the picture it is not low, and all of it can be reached.
	@Test
	@Config(qualifiers = "w740dp-h360dp-land", sdk = 35)
	public void sidewaysItScrolls() {
		open(rows(0, List.of(), EIGHT));
		assertEquals(View.VISIBLE, strip().getVisibility());
		var content = ((ViewGroup) scroll()).getChildAt(0);
		assertTrue(content.getHeight() > scroll().getHeight());
		assertTrue(bottomOf(activity.findViewById(R.id.passes_qualities)) <=
				bottomSheet().getHeight());
	}

	// Its swipe to the right is the side sheet's way out.
	@Test
	@Config(qualifiers = "w740dp-h360dp-land", sdk = 35)
	public void sidewaysASwipeBackScrollsTheOutputs() {
		open(rows(0, List.of(), EIGHT));
		var strip = strip();
		strip.scrollTo(200, 0);
		int[] at = new int[2];
		strip.getLocationInWindow(at);
		float x = at[0] + strip.getWidth() / 4f;
		float y = at[1] + strip.getHeight() / 2f;
		long down = SystemClock.uptimeMillis();
		touch(down, MotionEvent.ACTION_DOWN, x, y);
		for (int i = 1; i <= 10; ++i) {
			touch(down, MotionEvent.ACTION_MOVE, x + i * 30, y);
		}
		touch(down, MotionEvent.ACTION_UP, x + 300, y);
		settle();
		assertTrue(strip.getScrollX() < 200);
		assertEquals(SideSheetBehavior.STATE_EXPANDED,
				SideSheetBehavior.from(bottomSheet()).getState());
	}

	private void touch(long down, int action, float x, float y) {
		var event = MotionEvent.obtain(down, SystemClock.uptimeMillis(),
				action, x, y, 0);
		activity.getWindow().getDecorView().dispatchTouchEvent(event);
		event.recycle();
	}

	// As in a window of half the screen: nothing is left to pull up, so the
	// rows are there from the start and scrolled to.
	@Test
	@Config(qualifiers = "w360dp-h400dp-port", sdk = 35)
	public void inALowWindowTheRowsAreScrolledTo() {
		Settings.Global.putFloat(RuntimeEnvironment.getApplication()
						.getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 0);
		open(rows(0, List.of(), EIGHT));
		assertEquals(behavior().getPeekHeight(), bottomSheet().getHeight());
		assertEquals(1f, list().getAlpha(), 0f);
		behavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		settle();
		assertEquals(1f, list().getAlpha(), 0f);
		// A row that is tapped is scrolled to whole.
		sheet.close();
		settle();
		sheet.toggle();
		settle();
		sheet.show(ProjectPath.of("grain.frag"));
		settle();
		root().getViewTreeObserver().dispatchOnPreDraw();
		assertTrue(scroll().getScrollY() > 0);
		// Back low, it stays where it is.
		int y = scroll().getScrollY();
		behavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		settle();
		behavior().setState(BottomSheetBehavior.STATE_COLLAPSED);
		settle();
		assertEquals(y, scroll().getScrollY());
	}

	// The engine is told nothing, so it draws ink on.
	@Test
	public void theOutputShownStaysAfterABuild() {
		open(rows(0, List.of("flow", "ink", "heat"), EIGHT));
		tile(7).performClick();
		settle();
		var before = List.copyOf(calls);
		tell(rows(30, List.of("flow", "ink", "heat"), EIGHT));
		settle();
		assertEquals(before, calls);
		assertTrue(tile(7).isSelected());
		assertFalse(tile(6).isSelected());
	}

	@Test
	@Config(qualifiers = "w360dp-h740dp", sdk = 35)
	public void theFrameIsReadWhole() {
		assertFrameWhole();
	}

	@Test
	@Config(qualifiers = "zh-rCN-w360dp-h740dp", sdk = 35)
	public void theFrameIsReadWholeInChinese() {
		assertFrameWhole();
	}

	@Test
	@Config(qualifiers = "zh-rTW-w360dp-h740dp", sdk = 35)
	public void theFrameIsReadWholeInTraditionalChinese() {
		assertFrameWhole();
	}

	private void assertFrameWhole() {
		open(rows(0, List.of(), "main.frag"));
		TextView says = activity.findViewById(R.id.passes_frame);
		int width = says.getWidth();
		activity.findViewById(R.id.passes_pause).performClick();
		for (int n : new int[]{7, 1234, 888_888}) {
			watcher.onFrame(n);
			settle();
			assertEquals(activity.getString(R.string.passes_frame, n),
					says.getText().toString());
			assertEquals(0, says.getLayout().getEllipsisCount(0));
			assertEquals(width, says.getWidth());
		}
	}

	// What the keys are on is marked: every button of the sheet looks
	// otherwise with the focus than without.
	@Test
	@GraphicsMode(GraphicsMode.Mode.NATIVE)
	@Config(qualifiers = "w360dp-h900dp-mdpi", sdk = 35)
	public void everyButtonShowsTheFocus() {
		open(rows(0, List.of("flow", "ink"), EIGHT));
		behavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		settle();
		// Paused, Step can be used; the row shown has its actions.
		activity.findViewById(R.id.passes_pause).performClick();
		sheet.show(ProjectPath.of("fog.frag"));
		settle();
		var all = new ArrayList<View>();
		bottomSheet().addFocusables(all, View.FOCUS_FORWARD, 0);
		for (View view : all) {
			view.setFocusableInTouchMode(true);
		}
		var elsewhere = activity.findViewById(R.id.passes_frame);
		elsewhere.setFocusableInTouchMode(true);
		var unmarked = new ArrayList<String>();
		var seen = new HashSet<String>();
		for (View view : all) {
			// Once to scroll it into sight, then without and with.
			view.requestFocus();
			settle();
			elsewhere.requestFocus();
			settle();
			if (!view.getGlobalVisibleRect(new Rect()) ||
					!view.isShown()) {
				continue;
			}
			Bitmap without = draw(view);
			view.requestFocus();
			settle();
			view.jumpDrawablesToCurrentState();
			String name = view.getClass().getSimpleName() + " " +
					(view instanceof TextView text ? text.getText() : "");
			seen.add(name);
			if (marked(without, draw(view)) < view.getWidth()) {
				unmarked.add(name);
			}
		}
		assertTrue(seen.toString(), seen.size() > 15);
		assertEquals(List.of(), unmarked);
	}

	// How many pixels are plainly of another colour.
	private static int marked(Bitmap without, Bitmap with) {
		int count = 0;
		for (int x = 0; x < Math.min(without.getWidth(), with.getWidth());
				++x) {
			for (int y = 0; y < Math.min(without.getHeight(),
					with.getHeight()); ++y) {
				int a = without.getPixel(x, y);
				int b = with.getPixel(x, y);
				if (Math.abs(Color.red(a) - Color.red(b)) +
						Math.abs(Color.green(a) - Color.green(b)) +
						Math.abs(Color.blue(a) - Color.blue(b)) > 60) {
					++count;
				}
			}
		}
		return count;
	}

	private Bitmap draw(View view) {
		var root = activity.getWindow().getDecorView();
		var all = Bitmap.createBitmap(root.getWidth(), root.getHeight(),
				Bitmap.Config.ARGB_8888);
		root.draw(new Canvas(all));
		var seen = new Rect();
		view.getGlobalVisibleRect(seen);
		return seen.intersect(0, 0, all.getWidth(), all.getHeight())
				? Bitmap.createBitmap(all, seen.left, seen.top,
				seen.width(), seen.height())
				: all;
	}

	// The rate changes about every second: a screen reader on it is not
	// told of each, and reads it anew when it comes to it.
	@Test
	public void theRateIsNotSpokenAsItChanges() {
		open(rows(0, List.of(), "main.frag"));
		TextView says = activity.findViewById(R.id.passes_frame);
		var events = RateEvents.of(says);
		say("58 fps");
		assertTrue(events.told(says));
		assertTrue(says.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
		events.count = 0;
		for (int i = 0; i < 5; ++i) {
			say((50 + i) + " fps");
		}
		assertEquals("54 fps", says.getText().toString());
		assertEquals(0, events.count);
		assertFalse(events.told(says));
		// The frame it rests at is told.
		activity.findViewById(R.id.passes_pause).performClick();
		ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1));
		assertTrue(events.told(says));
	}

	private void say(String next) {
		rate.accept(next);
		ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1));
	}

	@Test
	public void theOutputsHaveAName() {
		open(rows(0, List.of(), EIGHT));
		assertEquals("Outputs", String.valueOf(
				strip().getContentDescription()));
	}

	private static List<PassPicture> pictures(int color) {
		var pictures = new ArrayList<PassPicture>();
		for (String file : EIGHT) {
			int[] argb = new int[16];
			java.util.Arrays.fill(argb, color);
			pictures.add(new PassPicture(ProjectPath.of(file), 0, 4, 4,
					argb));
		}
		return pictures;
	}

	private static Bitmap bitmap(View tile) {
		return ((BitmapDrawable) ((ImageView) tile.findViewById(
				R.id.output_picture)).getDrawable()).getBitmap();
	}

	private void type(int row, String field, String text) {
		cell(row, cells(row).getChildCount() - 1).performClick();
		ShadowLooper.idleMainLooper();
		var dialog = (AlertDialog) ((DialogFragment) activity
				.getSupportFragmentManager().findFragmentByTag(field))
				.requireDialog();
		((EditText) dialog.findViewById(R.id.number)).setText(text);
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		settle();
	}

	private ViewGroup cells(int row) {
		return activity.findViewById(row);
	}

	private View cell(int row, int at) {
		return cells(row).getChildAt(at);
	}

	// What the steps say, the chosen one marked.
	private List<String> steps(int row) {
		var said = new ArrayList<String>();
		var cells = cells(row);
		for (int i = 0; i < cells.getChildCount(); ++i) {
			var cell = (TextView) cells.getChildAt(i);
			said.add((cell.isActivated() ? "*" : "") + cell.getText());
		}
		return said;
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
			names.add(((TextView) tiles.getChildAt(i).findViewById(
					R.id.output_name)).getText().toString());
		}
		return names;
	}

	private ViewGroup list() {
		return activity.findViewById(R.id.passes_list);
	}

	private View scroll() {
		return activity.findViewById(R.id.passes_scroll);
	}

	private View bottomSheet() {
		return (View) scroll().getParent();
	}

	private View root() {
		return (View) bottomSheet().getParent();
	}

	private BottomSheetBehavior<View> behavior() {
		return BottomSheetBehavior.from(bottomSheet());
	}

	private int bottomOf(View view) {
		return scroll().getTop() + view.getBottom();
	}

	private float density() {
		return activity.getResources().getDisplayMetrics().density;
	}

	private void tell(RunningPasses next) {
		passes = next;
		heard.accept(next);
	}

	private void settle() {
		for (int i = 0; i < 3; ++i) {
			ShadowLooper.idleMainLooper();
			var decor = activity.getWindow().getDecorView();
			var metrics = activity.getResources().getDisplayMetrics();
			decor.measure(View.MeasureSpec.makeMeasureSpec(
					metrics.widthPixels, View.MeasureSpec.EXACTLY),
					View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,
							View.MeasureSpec.EXACTLY));
			decor.layout(0, 0, metrics.widthPixels, metrics.heightPixels);
		}
		ShadowLooper.idleMainLooper();
	}

	// The last of files is the output; outs are the variables of fog.frag.
	private static RunningPasses rows(int fps, List<String> outs,
			String... files) {
		var rows = new ArrayList<RunningPasses.Row>();
		for (int i = 0; i < files.length; ++i) {
			var file = ProjectPath.of(files[i]);
			var outputs = new ArrayList<PassOutputs.Output>();
			for (int k = 0; files[i].equals("fog.frag") && k < outs.size();
					++k) {
				outputs.add(new PassOutputs.Output(outs.get(k), k, "vec4",
						false, false, 1, null, null));
			}
			boolean last = i == files.length - 1;
			rows.add(new RunningPasses.Row(file, RunningPasses.Kind.PASS,
					last, true, List.of(), List.of(), List.of(), null,
					List.of(), new RunningPasses.SizeLine(file, 1, false, 1,
					0, 0), last ? fps : 0, 1, outputs));
		}
		return new RunningPasses(rows);
	}

	@SuppressWarnings("unchecked")
	private Object answer(String method, Class<?> result, Object[] args) {
		return switch (method) {
			case "passes" -> passes;
			case "watchPasses" -> {
				watcher = (ShaderEngine.PassWatcher) args[0];
				if (watcher != null) {
					calls.add("watch");
				}
				yield null;
			}
			case "setPassesListener" -> {
				heard = (Consumer<RunningPasses>) args[0];
				yield null;
			}
			case "setRateListener" -> {
				rate = (Consumer<CharSequence>) args[0];
				yield null;
			}
			case "showPass" -> {
				calls.add("showPass " + args[0] + " " +
						(args.length > 1 ? args[1] : 0));
				yield null;
			}
			case "keepFrameRateLimit" -> {
				calls.add("keepFrameRateLimit " + args[0]);
				yield null;
			}
			case "getFrameRateLimit" -> limit;
			case "getQuality" -> quality;
			case "reads" -> List.of();
			case "called" -> Kept.of("place").called(args[0].toString(),
					null);
			default -> result == boolean.class ? (Object) false
					: result == int.class ? (Object) 4096
					: result == float.class ? (Object) 1f : null;
		};
	}

	private <T> T fake(Class<T> type) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) ->
						answer(method.getName(), method.getReturnType(), args)));
	}

	private void open(RunningPasses running) {
		passes = running;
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
