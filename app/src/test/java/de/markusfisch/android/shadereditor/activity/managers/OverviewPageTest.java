package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.os.Looper;
import android.os.Parcelable;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.snackbar.Snackbar;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.PathText;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeSwitch;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// The open sheet as one page: the shader, and scrolled on the list of all.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h891dp-xhdpi")
public class OverviewPageTest {
	private static final String LONG =
			"a-lighthouse-in-the-storm-with-a-very-long-name-to-read.frag";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	// Where a finger swipes.
	private int across = 60;
	private File library;

	@Before
	public void files() {
		library = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
	}

	// Loose shaders, and a folder of thirty.
	private void start(int loose) throws IOException {
		File many = new File(library, "Many");
		assertTrue(many.isDirectory() || many.mkdirs());
		for (int i = 0; i < loose; ++i) {
			shader(new File(library, "s" + i + ".frag"));
		}
		for (int i = 0; i < 30; ++i) {
			shader(new File(many, "in" + i + ".frag"));
		}
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		insets(48, 0);
		settle();
		if (loose > 0) {
			open("s0.frag");
		}
		if (loose > 1) {
			open("s1.frag");
			Screens.until("Last opened", () -> view(R.id.sheet_seen_head)
					.getVisibility() == View.VISIBLE);
		}
		// A message of the start lies over the page until it is read.
		if (screen.get().getWindow().getDecorView().getTag(
				R.id.message_kept) instanceof Snackbar bar) {
			bar.dismiss();
			settle();
		}
	}

	private static void shader(File file) throws IOException {
		Files.write(file.toPath(), "void main() {}\n".getBytes(
				StandardCharsets.UTF_8));
	}

	// Back brings the bar, and Android its bars, to the shader alone.
	@Test
	public void thePictureOfTheShaderAloneIsPulled() throws IOException {
		alone();
		back();
		assertTrue(frame().fullScreen().isActive());
		openShader();
		assertAtShader();
		assertNull(((ImageView) view(R.id.page_pull)).getDrawable());
		swipe(dp(150), dp(500), 12, false);
		assertClosed();
		assertTrue(frame().fullScreen().isActive());
	}

	@Test
	public void theSheetComesWholeAfterATurnOfTheShaderAlone()
			throws IOException {
		alone();
		for (boolean sideways : new boolean[]{true, false}) {
			turn(sideways);
			back();
			openShader();
			View sheet = view(R.id.shader_sheet);
			assertTrue(sheet().isOpen());
			assertFalse(sheet.isLayoutRequested());
			assertEquals("sideways " + sideways, window() -
					sheet.getHeight(), sheet.getTop());
			if (!sideways) {
				assertAtShader();
			}
			// To the shader alone, without its bar.
			sheet().close();
			settle();
			tap(dp(200), dp(120));
			settle();
		}
	}

	// Without the code and without a bar.
	private void alone() throws IOException {
		start(5);
		openShader();
		tap(dp(200), dp(120));
		settle();
		tap(dp(200), dp(120));
		settle();
		assertTrue(frame().fullScreen().isActive());
		assertFalse(view(R.id.shader_sheet).isShown());
	}

	@Test
	@Config(sdk = 35)
	public void thePictureHasNoTooltip() throws IOException {
		start(5);
		openShader();
		assertNull(view(R.id.page_pull).getTooltipText());
	}

	// What changes in the head while something else stands over the page,
	// as the path after "Save a copy", is laid out then or later.
	@Test
	public void theHeadIsStillLaidOutAfterTheActs() throws IOException {
		start(3);
		openShader();
		View path = view(R.id.navigation_path);
		view(R.id.sheet_more).performClick();
		settle();
		path.requestLayout();
		settle();
		back();
		path.requestLayout();
		settle();
		assertFalse(path.isLayoutRequested());
	}

	// Another file, as after "Save a copy", takes the list up a level while
	// the sheet is closed: it goes to the folder it left, which only peeks
	// out there. Scrolled for it the page took the bar away.
	@Test
	public void theClosedPageStaysAtTheShaderAsItsListGoesUp()
			throws IOException {
		File inner = new File(library, "Nest/inner");
		assertTrue(inner.isDirectory() || inner.mkdirs());
		shader(new File(inner, "deep.frag"));
		start(3);
		FolderBrowser browser = ReflectionHelpers.<NavigationDrawer>getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "drawer")
				.browser();
		browser.go(Level.folder(new Projects(RuntimeEnvironment
				.getApplication()).libraryKey(), "Nest/inner"));
		settle();
		browser.goUp();
		settle();
		assertEquals("inner", browser.rows().get(0).name());
		assertClosed();
		assertEquals(0, page().scrolled());
		assertTrue(view(R.id.shader_bar).isShown());
	}

	// Scrolled away the first row is in no window, and the page measures
	// it: it hears every change there, not only the first.
	@Test
	public void theFirstRowScrolledAwayHearsEveryChange() throws IOException {
		start(30);
		openShader();
		list();
		rows().scrollToPosition(rows().getAdapter().getItemCount() - 1);
		settle();
		TextView note = (TextView) view(R.id.sheet_wallpaper_of);
		assertFalse(note.isAttachedToWindow());
		note.setVisibility(View.VISIBLE);
		note.setText("one");
		settle();
		int one = note.getMeasuredHeight();
		note.setText("one\ntwo\nthree");
		settle();
		assertTrue(note.getMeasuredHeight() > one);
	}

	// The head of the raised page takes a pull wherever it begins.
	@Test
	public void aPullFromAnywhereOnTheHeadLeadsToTheList() throws IOException {
		start(60);
		for (int id : new int[]{R.id.sheet_name, R.id.sheet_line,
				R.id.sheet_share, R.id.sheet_seen_head}) {
			view(R.id.bar_names).performClick();
			settle();
			assertAtShader();
			float from = at(id)[1] + 4;
			swipe(from, from - dp(340), 12, false);
			assertAtList("from " + screen.get().getResources()
					.getResourceEntryName(id));
			view(R.id.bar_code).performClick();
			settle();
			assertClosed();
		}
	}

	@Test
	public void aSmallPullGoesBackToWhereItCameFrom() throws IOException {
		start(60);
		openShader();
		swipe(dp(700), dp(700) - rest() / 10f, 12, false);
		assertAtShader();
		listTop();
		swipe(dp(400), dp(400) + rest() / 10f, 12, false);
		assertAtList("a small one down");
	}

	// Shaders, down to the shader, on to it alone, Back, Shaders.
	@Test
	public void thePageComesWholeAfterTheShaderWasAlone() throws IOException {
		start(60);
		listTop();
		swipe(dp(300), dp(700), 12, true);
		assertAtShader();
		// Again: over the shader itself this leads to the code as well.
		swipe(dp(120), dp(200), 12, true);
		assertFalse(frame().fullScreen().isActive());
		assertClosed();
		openShader();
		tap(dp(200), dp(120));
		settle();
		assertTrue(frame().fullScreen().isActive());
		assertClosed();
		for (int i = 0; i < 3 && frame().fullScreen().isActive(); ++i) {
			back();
		}
		assertFalse(frame().fullScreen().isActive());
		assertClosed();
		list();
		assertAtList("whole");
		view(R.id.bar_code).performClick();
		settle();
		assertClosed();
	}

	// And where the second pull takes the page itself, or a finger rests.
	@Test
	public void thePageComesWholeAfterItWasPulledShut() throws IOException {
		start(60);
		listTop();
		swipe(dp(300), dp(700), 12, true);
		assertAtShader();
		float from = at(R.id.sheet_name)[1] + 4;
		swipe(from, from + dp(250), 8, true);
		assertClosed();
		list();
		assertAtList("whole");
		// Closed by Back under a finger that goes only later.
		openShader();
		View root = screen.get().getWindow().getDecorView();
		long down = SystemClock.uptimeMillis();
		float y = at(R.id.sheet_name)[1] + 5;
		touch(root, down, MotionEvent.ACTION_DOWN, dp(100), y);
		back();
		touch(root, down, MotionEvent.ACTION_UP, dp(100), y);
		settle();
		assertClosed();
		list();
		assertAtList("whole");
	}

	@Test
	public void nothingLiesUnderTheNavigationBar() throws IOException {
		start(60);
		for (int bottom : new int[]{48, 24}) {
			insets(bottom, 0);
			settle();
			openShader();
			assertGroundBelow(bottom);
			assertTrue(bottom(R.id.sheet_seen_scroll) <=
					window() - dp(bottom));
			list();
			assertGroundBelow(bottom);
			// Of the list nothing is needed below either: its end is free.
			toEnd();
			assertTrue(lastRow().getBottom() + at(R.id.navigation_lists)[1]
					<= at(R.id.navigation_new)[1] + 1);
			assertTrue(bottom(R.id.navigation_new) <=
					at(R.id.shader_bar)[1]);
			assertEquals(window() - dp(bottom), bottom(R.id.shader_bar), 1);
			view(R.id.bar_code).performClick();
			settle();
		}
	}

	private void assertGroundBelow(int bottom) {
		View strip = view(R.id.page_strip);
		assertTrue(strip.isShown());
		assertEquals(1, strip.getAlpha(), 0);
		assertEquals(255, strip.getBackground().getAlpha());
		assertEquals(window() - dp(bottom), at(R.id.page_strip)[1], 1);
		assertEquals(window(), bottom(R.id.page_strip), 1);
		assertTrue(page().indexOfChild(strip) > page().indexOfChild(
				view(R.id.navigation_lists)));
	}

	// Under Shaders of the closed bar the page has something else.
	@Test
	public void theSecondOfTwoQuickTapsMeetsNothingElse() throws IOException {
		start(60);
		int[] tapped = {0};
		int[] at = at(R.id.bar_shaders);
		float x = at[0] + view(R.id.bar_shaders).getWidth() / 2f;
		float y = at[1] + view(R.id.bar_shaders).getHeight() / 2f;
		// To the shader, whose buttons stand anywhere below.
		openShader();
		page().quiet();
		view(R.id.sheet_share).setOnTouchListener((v, event) -> {
			tapped[0] += event.getAction() == MotionEvent.ACTION_DOWN ? 1 : 0;
			return true;
		});
		int[] on = at(R.id.sheet_share);
		tap(on[0] + dp(20), on[1] + dp(20));
		assertEquals(0, tapped[0]);
		settle();
		tap(on[0] + dp(20), on[1] + dp(20));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertEquals(1, tapped[0]);
		view(R.id.sheet_share).setOnTouchListener(null);
		back();
		tapTwice(x, y);
		assertAtList("two taps are one");
		on = at(R.id.bar_code);
		tapTwice(on[0] + dp(20), on[1] + dp(20));
		assertClosed();
		assertFalse(frame().fullScreen().isActive());
	}

	// Under load the second tap can be later than a double tap, and come to
	// the page only when that stands: it was meant for what stood before.
	@Test
	public void aTapMadeWhileThePageSlidesMeetsNothing()
			throws IOException {
		start(60);
		// Frame by frame, else a round has all of the slide.
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		view(R.id.bar_shaders).performClick();
		long tapped = whileItSlides();
		settle();
		assertAtList("slid in");
		int row = SheetPage.HEADS + FolderBrowser.adapter(rows())
				.positionOf("Many");
		rows().scrollToPosition(row);
		settle();
		int[] at = new int[2];
		rows().getLayoutManager().findViewByPosition(row)
				.getLocationInWindow(at);
		View root = screen.get().getWindow().getDecorView();
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_UP}) {
			var event = MotionEvent.obtain(tapped, tapped, action,
					at[0] + dp(20), at[1] + dp(20), 0);
			root.dispatchTouchEvent(event);
			event.recycle();
		}
		settle();
		assertTrue(browser().isTop());
		// One made once it stands is a tap.
		tap(at[0] + dp(20), at[1] + dp(20));
		settle();
		assertFalse(browser().isTop());
	}

	@Test
	public void aTapHeldWhileThePageSlidesMeetsNothing()
			throws IOException {
		start(60);
		list();
		int[] clicks = {0};
		view(R.id.navigation_new).setOnClickListener(v -> ++clicks[0]);
		view(R.id.bar_code).performClick();
		settle();
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		view(R.id.bar_shaders).performClick();
		long down = whileItSlides();
		int[] at = at(R.id.navigation_new);
		View root = screen.get().getWindow().getDecorView();
		touch(root, down, MotionEvent.ACTION_DOWN, at[0] + 20, at[1] + 20);
		frames(44);
		touch(root, down, MotionEvent.ACTION_UP, at[0] + 20, at[1] + 20);
		settle();
		assertEquals(0, clicks[0]);
		at = at(R.id.navigation_new);
		tap(at[0] + 20, at[1] + 20);
		settle();
		assertEquals(1, clicks[0]);
	}

	// Where New will stand there is still what leaves: the code, or the
	// shader. Held, as a long press comes later.
	@Test
	public void aFingerRightAfterTheTapMeetsNothingThatLeaves()
			throws IOException {
		start(60);
		list();
		int[] at = at(R.id.navigation_new);
		int[] clicks = {0};
		view(R.id.navigation_new).setOnClickListener(v -> ++clicks[0]);
		view(R.id.bar_code).performClick();
		settle();
		frames(40);
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		View root = screen.get().getWindow().getDecorView();
		StringBuilder met = new StringBuilder();
		for (int way : new int[]{R.id.bar_shaders, R.id.bar_names}) {
			for (int after : new int[]{-1, 0, 50, 100, 150, 250}) {
				int[] bar = at(way);
				long down = SystemClock.uptimeMillis();
				touch(root, down, MotionEvent.ACTION_DOWN, bar[0] + 20,
						bar[1] + 20);
				touch(root, down, MotionEvent.ACTION_UP, bar[0] + 20,
						bar[1] + 20);
				if (after >= 0) {
					// Else it is down before the tap was heard.
					Shadows.shadowOf(Looper.getMainLooper()).idleFor(
							Duration.ofMillis(after));
				}
				down = SystemClock.uptimeMillis();
				touch(root, down, MotionEvent.ACTION_DOWN, at[0] + 20,
						at[1] + 20);
				frames(70);
				touch(root, down, MotionEvent.ACTION_UP, at[0] + 20,
						at[1] + 20);
				frames(40);
				settle();
				String is = (way == R.id.bar_shaders ? " list " : " shader ") +
						after;
				if (frame().fullScreen().isActive()) {
					met.append(is).append(" full screen");
					frame().fullScreen().end();
				}
				Object toolbar = field(editor().findableCode(), "toolbar");
				if (ReflectionHelpers.<Boolean>callInstanceMethod(toolbar,
						"isShown")) {
					met.append(is).append(" bubble");
					ReflectionHelpers.callInstanceMethod(toolbar, "hide");
				}
				if (clicks[0] > 0) {
					met.append(is).append(" New");
					clicks[0] = 0;
				}
				if (!sheet().isOpen()) {
					met.append(is).append(" closed");
				}
				sheet().close();
				frames(60);
				settle();
			}
		}
		assertEquals("", met.toString());
	}

	// A busy app draws late, and the page has not begun to come.
	@Test
	public void aTapBeforeThePageComesMeetsNothing() throws IOException {
		start(60);
		view(R.id.bar_shaders).performClick();
		ShadowSystemClock.advanceBy(Duration.ofMillis(
				ViewConfiguration.getDoubleTapTimeout() + 20));
		View root = screen.get().getWindow().getDecorView();
		long down = SystemClock.uptimeMillis();
		touch(root, down, MotionEvent.ACTION_DOWN, dp(60), dp(400));
		frames(70);
		touch(root, down, MotionEvent.ACTION_UP, dp(60), dp(400));
		settle();
		assertFalse(frame().fullScreen().isActive());
		assertFalse(ReflectionHelpers.<Boolean>callInstanceMethod(
				field(editor().findableCode(), "toolbar"), "isShown"));
		assertAtList("one tap");
	}

	// On its way, later than the second of two quick taps.
	private long whileItSlides() {
		long told = SystemClock.uptimeMillis();
		while (SystemClock.uptimeMillis() - told <=
				ViewConfiguration.getDoubleTapTimeout()) {
			frames(1);
		}
		assertTrue(state(), slides());
		return SystemClock.uptimeMillis();
	}

	private boolean slides() {
		return field(sheet(), "moving");
	}

	@Test
	public void aPullWaitsForTheFolderThatSlidesIn() throws IOException {
		start(60);
		listTop();
		RecyclerView top = rows();
		// Frame by frame, else a round has all of the slide.
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		browser().go(Level.folder(browser().level().key(), "Many"));
		Screens.until("slides", () -> top != rows());
		// Under the finger, and still on its way.
		while (rows().getTranslationX() >= dp(60)) {
			Shadows.shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofMillis(16));
		}
		assertTrue(rows().getTranslationX() > 0);
		swipe(dp(300), dp(700), 6, true);
		assertAtList("amid the slide");
		assertEquals(View.GONE, top.getVisibility());
		// The next one goes, to the shader's name and all.
		swipe(dp(300), dp(700), 12, true);
		assertAtShader();
		assertTrue(view(R.id.sheet_seen).isShown());
		list();
		assertAtList("a folder");
		back();
		assertTrue(browser().isTop());
		assertAtList("one up");
		back();
		assertClosed();
		assertFalse(screen.get().isFinishing());
	}

	// Held where the list begins, and let go with some speed left.
	@Test
	public void aPullOutOfTheListEndsAndTheNextLeadsToTheShader()
			throws IOException {
		start(60);
		listTop();
		rows().scrollBy(0, dp(80));
		settle();
		swipe(dp(300), dp(700), 6, true);
		assertAtList("held");
		assertEquals(RecyclerView.SCROLL_STATE_IDLE, rows().getScrollState());
		swipe(dp(300), dp(700), 12, true);
		assertAtShader();
	}

	@Test
	public void aThrowStopsWhereTheListBegins() throws IOException {
		start(200);
		openShader();
		swipe(dp(800), dp(600), 4, true);
		assertAtList("thrown up from the shader");
		for (int i = 0; i < 3; ++i) {
			swipe(dp(700), dp(300), 4, true);
		}
		assertTrue(state(), page().scrolled() > rest());
		for (int i = 0; i < 30 && page().scrolled() > rest(); ++i) {
			swipe(dp(300), dp(700), 3, true);
			assertTrue(state(), page().scrolled() >= rest());
		}
		assertAtList("thrown down in the list");
		// In one pull as well, though it goes on.
		rows().scrollBy(0, dp(60));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		swipe(dp(200), dp(700), 12, false);
		assertAtList("pulled");
		swipe(dp(300), dp(700), 12, true);
		assertAtShader();
	}

	@Test
	public void theListKeepsItsPlace() throws IOException {
		start(200);
		int closed = at(R.id.shader_bar)[1];
		listTop();
		assertEquals(closed, at(R.id.shader_bar)[1]);
		rows().scrollBy(0, dp(1500));
		settle();
		int row = first();
		int top = rows().getChildAt(0).getTop();
		assertTrue(row > 5);
		view(R.id.bar_code).performClick();
		settle();
		assertClosed();
		assertEquals(closed, at(R.id.shader_bar)[1]);
		list();
		assertEquals(row, first());
		assertEquals(top, rows().getChildAt(0).getTop());
		view(R.id.bar_names).performClick();
		settle();
		assertAtShader();
		back();
		list();
		assertEquals(row, first());
		assertEquals(top, rows().getChildAt(0).getTop());
	}

	// The shader opened last is deep in the list, and above it, too.
	@Test
	public void afterAStartBothWaysLeadToWhereTheListBegins()
			throws IOException {
		start(200);
		open("s99.frag");
		for (boolean pulled : new boolean[]{false, true}) {
			again();
			if (pulled) {
				openShader();
				swipe(dp(800), dp(600), 4, true);
			} else {
				list();
			}
			assertAtList("pulled " + pulled);
			assertEquals(state(), rest(), page().scrolled());
			// Left somewhere, it is there again, however it was reached.
			rows().scrollBy(0, dp(1500));
			settle();
			int row = first();
			int top = rows().getChildAt(0).getTop();
			view(R.id.bar_code).performClick();
			settle();
			list();
			assertEquals(row, first());
			assertEquals(top, rows().getChildAt(0).getTop());
		}
	}

	@Test
	public void afterAStartTheListBeginsAtItsTopSideways() throws IOException {
		start(200);
		open("s99.frag");
		turn(true);
		again();
		list();
		assertEquals(state(), rest(), page().scrolled());
	}

	private void again() {
		screen.pause().stop().destroy();
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		insets(48, 0);
		settle();
	}

	@Test
	public void theListKeepsItsPlaceOverTheName() throws IOException {
		start(200);
		listTop();
		rows().scrollBy(0, dp(1500));
		settle();
		int row = first();
		int top = rows().getChildAt(0).getTop();
		openShader();
		assertAtShader();
		list();
		assertAtList("from the shader");
		assertEquals(row, first());
		assertEquals(top, rows().getChildAt(0).getTop());
		// In the list it goes to its beginning, and out of it too.
		list();
		assertEquals(state(), rest(), page().scrolled());
		rows().scrollBy(0, dp(60));
		settle();
		swipe(dp(200), dp(700), 12, false);
		swipe(dp(300), dp(700), 12, true);
		assertAtShader();
		list();
		assertEquals(state(), rest(), page().scrolled());
	}

	// A turn is no start.
	@Test
	public void anotherFileIsGoneToAfterATurn() throws IOException {
		start(200);
		list();
		view(R.id.bar_code).performClick();
		settle();
		turn(true);
		turn(false);
		open("s99.frag");
		list();
		assertTrue(state() + rowsOnScreen(), rowsOnScreen().stream()
				.anyMatch(key -> key.contains("s99.frag")));
	}

	@Test
	public void aPlaceSeenOverTheNameIsKeptOverCode() throws IOException {
		start(200);
		listTop();
		rows().scrollBy(0, dp(1500));
		settle();
		view(R.id.bar_code).performClick();
		settle();
		open("s99.frag");
		openShader();
		list();
		int row = first();
		view(R.id.bar_code).performClick();
		settle();
		list();
		assertEquals(row, first());
	}

	@Test
	public void toldAgainItGoesToItsBeginningWithoutAnimations()
			throws IOException {
		start(200);
		Settings.Global.putFloat(screen.get().getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
		list();
		rows().scrollBy(0, dp(1500));
		settle();
		list();
		assertEquals(state(), rest(), page().scrolled());
	}

	// At the shader the folder is what leads back to the list.
	@Test
	public void theListKeepsItsPlaceOverTheNameAndTheFolder()
			throws IOException {
		start(200);
		for (boolean sideways : new boolean[]{false, true}) {
			turn(sideways);
			list();
			rows().scrollToPosition(rows().getAdapter().getItemCount() / 2);
			settle();
			int row = first();
			int top = rows().getChildAt(0).getTop();
			assertTrue(row > 5);
			if (sideways) {
				frame().shaders().close();
				settle();
			}
			openShader();
			for (int id : new int[]{R.id.sheet_folder, R.id.sheet_all}) {
				boolean all = id == R.id.sheet_all;
				if (all && sideways) {
					continue;
				}
				view(id).performClick();
				settle();
				assertEquals(!all, browser().isTop());
				if (!all) {
					// The drawer brings the row that gets the keys whole
					// into sight.
					assertNotNull("sideways " + sideways, rows()
							.getLayoutManager().findViewByPosition(row));
					if (!sideways) {
						assertEquals(row, first());
						assertEquals(top, rows().getChildAt(0).getTop());
						view(R.id.bar_code).performClick();
						settle();
						list();
						assertEquals(row, first());
						openShader();
					}
				}
			}
			if (!sideways) {
				// From another level it goes there.
				openShader();
				view(R.id.sheet_folder).performClick();
				settle();
				assertTrue(browser().isTop());
				view(R.id.bar_code).performClick();
				settle();
			}
		}
	}

	// Android scrolls a row up to have room for a menu under it.
	@Test
	public void choosingDoesNotMoveTheList() throws IOException {
		start(60);
		choosingLeavesTheListAlone();
	}

	@Test
	public void choosingDoesNotMoveTheListBeside() throws IOException {
		start(60);
		turn(true);
		choosingLeavesTheListAlone();
	}

	private void choosingLeavesTheListAlone() {
		list();
		int offset = rows().computeVerticalScrollOffset();
		int row = first();
		int top = rows().getChildAt(0).getTop();
		boolean shown = false;
		for (int i = 0; i < rows().getChildCount(); ++i) {
			View tile = rows().getChildAt(i);
			if (!tile.isLongClickable()) {
				continue;
			}
			tile.performLongClick();
			settle();
			shown |= view(R.id.choosing_foot).isShown();
			assertEquals("row " + i, offset,
					rows().computeVerticalScrollOffset());
			assertEquals(row, first());
			assertEquals(top, rows().getChildAt(0).getTop());
			back();
			settle();
			assertEquals("row " + i, offset,
					rows().computeVerticalScrollOffset());
			assertAtList("still");
		}
		assertTrue("chosen", shown);
	}

	// A word held in the code and the name tapped with another finger: the
	// cancel the code gets must not end the hold, which asks for the
	// keyboard behind the sheet. Android 6 selects no word here.
	@Test
	@Config(sdk = 35)
	public void aWordHeldAsTheSheetOpensAsksForNoKeyboard()
			throws IOException {
		start(1);
		CodeView code = (CodeView) editor().findableCode();
		var input = screen.get().getSystemService(
				android.view.inputmethod.InputMethodManager.class);
		input.hideSoftInputFromWindow(code.getWindowToken(), 0);
		var keyboard = Shadows.shadowOf(input);
		int[] at = new int[2];
		code.getLocationInWindow(at);
		View root = screen.get().getWindow().getDecorView();
		long down = SystemClock.uptimeMillis();
		touch(root, down, MotionEvent.ACTION_DOWN, at[0] + dp(30),
				at[1] + dp(12));
		frames(70);
		Object selection = ReflectionHelpers.callInstanceMethod(
				field(code, "document"), "selection");
		assertFalse("no word held", ReflectionHelpers.<Boolean>
				callInstanceMethod(selection, "isEmpty"));
		view(R.id.bar_names).performClick();
		assertFalse(keyboard.isSoftInputVisible());
		settle();
		touch(root, down, MotionEvent.ACTION_UP, at[0] + dp(30),
				at[1] + dp(12));
		settle();
		assertFalse(keyboard.isSoftInputVisible());
	}

	// No finger is that fast without animations, TalkBack or keys might be.
	@Test
	public void theNameRightAfterShadersStandsTheSheetUp()
			throws IOException {
		start(60);
		Settings.Global.putFloat(screen.get().getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
		// No frame is drawn between the two.
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		view(R.id.bar_shaders).performClick();
		view(R.id.bar_names).performClick();
		frames(100);
		settle();
		assertAtShader();
	}

	@Test
	public void theCodeIsAsBefore() throws IOException {
		start(5);
		CodeView code = editor().findableCode();
		code.requestFocus();
		settle();
		int height = code.getHeight();
		list();
		assertFalse(code.hasFocus());
		assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
				view(R.id.main_layout).getImportantForAccessibility());
		view(R.id.bar_code).performClick();
		settle();
		assertTrue(code.hasFocus());
		assertEquals(height, code.getHeight());
	}

	@Test
	public void theShaderRestsWhileTheListHidesIt() throws IOException {
		start(60);
		openShader();
		assertFalse(unseen());
		rows().scrollBy(0, rest() - 1);
		assertFalse(unseen());
		rows().scrollBy(0, 1);
		assertTrue(unseen());
		settle();
		assertEquals(window(), page().getHeight());
		view(R.id.bar_code).performClick();
		assertFalse(unseen());
		settle();
		assertFalse(unseen());
		list();
		assertTrue(unseen());
	}

	@Test
	public void scrollingLaysNothingOut() throws IOException {
		start(200);
		openShader();
		list();
		view(R.id.bar_names).performClick();
		settle();
		List<String> laid = new ArrayList<>();
		for (int id : new int[]{R.id.shader_sheet, R.id.navigation_lists,
				R.id.shader_bar, R.id.page_top, R.id.sheet_signs,
				R.id.navigation_new}) {
			view(id).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or,
					ob) -> laid.add(v.getResources()
					.getResourceEntryName(id)));
		}
		for (int i = 0; i < 60; ++i) {
			rows().scrollBy(0, rest() / 20);
			assertFalse("frame " + i, page().isLayoutRequested());
		}
		assertEquals(List.of(), laid);
	}

	@Test
	public void aTurnKeepsWhatIsInFront() throws IOException {
		start(200);
		list();
		rows().scrollBy(0, dp(1500));
		settle();
		Row seen = seen();
		turn(true);
		assertTrue(page().isBeside());
		assertAtList("sideways");
		assertTrue(rowsOnScreen().contains(seen.key()));
		turn(false);
		assertFalse(page().isBeside());
		assertAtList("back upright");
		assertTrue(rowsOnScreen().contains(seen.key()));
		view(R.id.bar_names).performClick();
		settle();
		turn(true);
		assertAtShader();
		turn(false);
		assertAtShader();
		view(R.id.sheet_more).performClick();
		settle();
		turn(true);
		assertTrue(view(R.id.sheet_list).isShown());
		turn(false);
		assertTrue(view(R.id.sheet_list).isShown());
		back();
		assertAtShader();
		back();
		turn(true);
		assertClosed();
		list();
		assertAtList("sideways");
		back();
		turn(false);
		assertClosed();
	}

	// As after another font size, language or a split screen.
	@Test
	public void aScreenMadeAnewUprightShowsTheListWhereItStood()
			throws IOException {
		start(200);
		listTop();
		for (float font : new float[]{1.3f, 2f, 1f}) {
			RuntimeEnvironment.setFontScale(font);
			screen.recreate();
			insets(48, 0);
			settle();
			assertAtList("font " + font);
			assertSeen("font " + font);
			assertFalse("font " + font, rowsOnScreen().isEmpty());
		}
		rows().scrollBy(0, dp(1500));
		settle();
		Row seen = seen();
		RuntimeEnvironment.setFontScale(1.1f);
		screen.recreate();
		insets(48, 0);
		settle();
		assertAtList("deep");
		assertSeen("deep");
		assertTrue(rowsOnScreen().contains(seen.key()));
	}

	// Rows can be there and be cut away.
	private void assertSeen(String is) {
		View lists = view(R.id.navigation_lists);
		assertEquals(is, new android.graphics.Rect(0, 0, lists.getWidth(),
				lists.getHeight()), lists.getClipBounds());
	}

	@Test
	public void anyNumberOfShadersFillsThePage() throws IOException {
		for (int number : new int[]{0, 1, 500}) {
			if (screen != null) {
				screen.close();
				Screens.forgetProjects();
			}
			start(number);
			list();
			assertAtList(number + " shaders");
			toEnd();
			assertTrue(state(), page().scrolled() >= rest());
			assertTrue(lastRow().getBottom() + at(R.id.navigation_lists)[1]
					<= at(R.id.navigation_new)[1] + 1);
			swipe(dp(300), dp(700), 12, true);
			for (int i = 0; i < 40 && page().scrolled() > 0; ++i) {
				settle();
				swipe(dp(300), dp(700), 3, true);
			}
			assertAtShader();
		}
	}

	@Test
	@Config(qualifiers = "de-w360dp-h740dp-xhdpi", fontScale = 2f)
	public void largeAndLongAndGermanFits() throws IOException {
		assertTrue(library.isDirectory() || library.mkdirs());
		shader(new File(library, LONG));
		start(60);
		open(LONG);
		openShader();
		swipe(dp(500), dp(150), 12, true);
		assertAtList("large");
		assertTrue(bottom(R.id.page_top) <= at(R.id.navigation_lists)[1] + 1);
		assertTrue("rows to see", at(R.id.shader_bar)[1] -
				bottom(R.id.page_top) > dp(150));
		swipe(dp(300), dp(620), 12, true);
		assertAtShader();
		assertTrue(at(R.id.sheet_name)[1] >= bottom(R.id.sheet_signs));
		back();
		assertClosed();
	}

	@Test
	@Config(qualifiers = "w360dp-h740dp-xhdpi")
	public void aSmallPhoneHasTheSamePage() throws IOException {
		start(60);
		openShader();
		assertAtShader();
		swipe(dp(600), dp(260), 12, false);
		assertAtList("pulled");
		view(R.id.bar_names).performClick();
		settle();
		assertAtShader();
	}

	// First the top row, then the rows, New and the bar.
	@Test
	public void aScreenReaderMeetsThePageFromAboveToBelow()
			throws IOException {
		start(60);
		assertFalse(reads(R.id.navigation_lists));
		assertFalse(reads(R.id.navigation_new));
		openShader();
		assertTrue(reads(R.id.sheet_name));
		assertTrue(reads(R.id.sheet_all));
		assertFalse(reads(R.id.page_top));
		assertFalse(reads(R.id.navigation_new));
		assertFalse(reads(R.id.shader_bar));
		// A button leads on, as nobody can feel where the list begins.
		view(R.id.sheet_all).performClick();
		settle();
		assertAtList("All");
		assertTrue(browser().level().isAll());
		int before = -1;
		for (int id : new int[]{R.id.page_top, R.id.navigation_lists,
				R.id.navigation_new, R.id.shader_bar}) {
			assertTrue(reads(id));
			int at = page().indexOfChild(view(id));
			assertTrue(at > before);
			before = at;
		}
		assertFalse(reads(R.id.sheet_close));
		// Else it is met before the path, as large as the screen.
		assertFalse(reads(R.id.sheet_shader));
		openShader();
		assertTrue(reads(R.id.sheet_shader));
	}

	@Test
	public void theFieldStandsInTheTopRow() throws IOException {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
			return; // No insets of a keyboard to make.
		}
		start(200);
		list();
		rows().scrollBy(0, dp(900));
		settle();
		int row = first();
		view(R.id.navigation_search).performClick();
		insets(48, 300);
		settle();
		assertTrue(sheet().isOpen());
		assertEquals(dp(24), at(R.id.page_top)[1] +
				view(R.id.page_top).getPaddingTop());
		assertTrue(bottom(R.id.navigation_search_field) <=
				at(R.id.navigation_lists)[1]);
		assertFalse(reads(R.id.navigation_actions));
		assertFalse(reads(R.id.navigation_new));
		assertFalse(reads(R.id.shader_bar));
		((TextView) view(R.id.navigation_search_field)).setText("s1");
		settle();
		assertTrue(page().scrolled() >= rest());
		back();
		insets(48, 0);
		settle();
		assertAtList("the search ended");
		assertEquals(row, first());
		assertTrue(reads(R.id.shader_bar));
	}

	// Who types has keys: they come back to the list, not to a button of the
	// row that is scrolled away, which would lead to the shader.
	@Test
	public void theBackThatEndsTheSearchLeavesTheList() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		start(200);
		for (int down : new int[]{0, dp(900)}) {
			listTop();
			rows().scrollBy(0, down);
			settle();
			int row = first();
			view(R.id.navigation_search).performClick();
			settle();
			((TextView) view(R.id.navigation_search_field)).setText("s1");
			settle();
			assertAtList("found");
			back();
			assertFalse(browser().isSearching());
			assertAtList("the search ended, from " + down);
			assertEquals(row, first());
			assertTrue(rows().hasFocus());
		}
		back();
		assertClosed();
	}

	// Within a row of the list a screen reader stops only at what says so.
	@Test
	public void lastOpenedIsReadAsAHeading() throws IOException {
		start(2);
		list();
		TextView title = (TextView) view(R.id.sheet_seen_title);
		assertEquals(screen.get().getString(R.string.nav_recent),
				title.getText().toString());
		assertTrue(reads(R.id.sheet_seen_title));
		assertTrue(ViewCompat.isAccessibilityHeading(title));
		assertTrue(ViewCompat.isScreenReaderFocusable(title));
	}

	@Test
	public void withoutAnimationsItIsThereAtOnce() throws IOException {
		start(60);
		Settings.Global.putFloat(screen.get().getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
		list();
		assertAtList("still");
		view(R.id.bar_names).performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertAtShader();
		list();
		view(R.id.bar_code).performClick();
		settle();
		assertClosed();
	}

	// Another app put it there while the page was closed.
	@Test
	public void whatCameMeanwhileIsListed() throws IOException {
		start(2);
		list();
		view(R.id.bar_code).performClick();
		settle();
		shader(new File(library, "new.frag"));
		list();
		assertTrue(browser().rows().stream().anyMatch(row ->
				row.name().equals("new.frag")));
	}

	// Under the page's own first row the list's rows are not counted alike.
	@Test
	public void rowsThatComeAreSeenAtTheBeginningAndMoveNoneBelow()
			throws IOException {
		start(60);
		listTop();
		shader(new File(library, "a.frag"));
		browser().folder().forgetBut(browser().level());
		settle();
		assertAtList("at its beginning");
		assertEquals(state(), rest(), page().scrolled());
		assertTrue(rowsOnScreen().contains(row("a.frag").key()));
		rows().scrollBy(0, dp(1500));
		settle();
		Row seen = seen();
		int top = topOf(seen);
		// As many as stand in a line: each tile stays in its column.
		for (int i = 3; i > 0; --i) {
			shader(new File(library, "b" + i + ".frag"));
		}
		browser().folder().forgetBut(browser().level());
		settle();
		assertAtList("deep");
		row("b1.frag");
		assertEquals(top, topOf(seen));
	}

	private Row row(String name) {
		return browser().rows().stream().filter(row ->
				row.name().equals(name)).findFirst().orElseThrow();
	}

	private int topOf(Row row) {
		int at = FolderBrowser.adapter(rows()).positionOf(row.key());
		return rows().getLayoutManager().findViewByPosition(
				at + SheetPage.HEADS).getTop();
	}

	// The first row the keys come to is one of the list in sight, and not
	// the shader's buttons, which the list would follow.
	@Test
	public void theKeysComeToTheListWhereItStands() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		start(200);
		listTop();
		assertTrue(rows().hasFocus());
		assertAtList("with keys");
		rows().scrollBy(0, dp(1500));
		settle();
		int row = first();
		view(R.id.bar_code).performClick();
		settle();
		assertFalse(rows().hasFocus());
		list();
		assertEquals(row, first());
		assertTrue(rows().hasFocus());
		assertFalse(view(R.id.sheet_rest).hasFocus());
	}

	// A folder read, or the open file found, on the way to the shader.
	@Test
	public void whatIsReadOnTheWayToTheShaderDoesNotKeepTheList()
			throws IOException {
		start(200);
		list();
		rows().scrollBy(0, dp(1500));
		settle();
		Parcelable place = rows().getLayoutManager().onSaveInstanceState();
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		view(R.id.bar_names).performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(48));
		assertTrue(page().isAtList());
		browser().scrollToSelected();
		settle();
		assertAtShader();
		list();
		view(R.id.bar_names).performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(48));
		rows().getLayoutManager().onRestoreInstanceState(place);
		settle();
		assertAtShader();
	}

	// Last opened stands once, above the list.
	@Test
	public void lastOpenedStandsOnce() throws IOException {
		start(5);
		list();
		RecyclerView rows = rows();
		String recent = screen.get().getString(R.string.nav_recent);
		int said = 0;
		var adapter = FolderBrowser.adapter(rows);
		for (int i = 0; i < adapter.getItemCount(); ++i) {
			rows.scrollToPosition(i + SheetPage.HEADS);
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			var holder = rows.findViewHolderForAdapterPosition(
					i + SheetPage.HEADS);
			said += holder != null && says(holder.itemView, recent) ? 1 : 0;
		}
		assertEquals(0, said);
	}

	// After a start the list can be the first thing of it that is seen.
	@Test
	public void theListAfterAStartBeginsWithLastOpened() throws IOException {
		start(60);
		screen.pause().stop().destroy();
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		insets(48, 0);
		settle();
		list();
		Screens.until("Last opened", () -> view(R.id.sheet_seen_head)
				.getVisibility() == View.VISIBLE);
		settle();
		assertAtList("started");
		assertEquals(state(), rest(), page().scrolled());
		assertTrue(state(), view(R.id.sheet_seen_head).isShown());
		assertTrue(state(), bottom(R.id.page_top) <=
				at(R.id.sheet_seen_head)[1] + 1);
	}

	// What was opened last is read while that is scrolled away.
	@Test
	public void lastOpenedComesToAListThatStandsWithoutIt()
			throws IOException {
		lastOpenedComes(false);
	}

	// A row changes at the same time, and the list keeps the one with the keys
	// where it is on the screen.
	@Test
	public void lastOpenedComesInTheFrameARowChanges()
			throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		lastOpenedComes(true);
	}

	private void lastOpenedComes(boolean rowChanges) throws IOException {
		start(60);
		// Opened, the list reads what was opened last, and shows it.
		list();
		showLastOpened(View.GONE);
		settle();
		assertAtList("without");
		assertEquals(state(), rest(), page().scrolled());
		assertFalse(state(), page().find(R.id.sheet_seen_head).isShown());
		if (rowChanges) {
			assertTrue(rows().getFocusedChild() != null);
			ProjectFileManager files = field(field(screen.get(), "screen"),
					"files");
			ProjectPath path = ProjectPath.of("s5.frag");
			boolean[] kept = {false};
			new Projects(screen.get()).setPreview(files.key(), path, "r",
					new byte[]{1}, problem -> kept[0] = problem == null);
			Screens.untilJust("the picture kept", () -> kept[0]);
			ReflectionHelpers.<NavigationDrawer>getField(field(screen.get(),
					"screen"), "drawer").setPicture(files.key(), path);
			Screens.untilJust("a row changes",
					rows()::hasPendingAdapterUpdates);
		}
		showLastOpened(View.VISIBLE);
		settle();
		assertAtList("filled");
		assertEquals(state(), rest(), page().scrolled());
		assertTrue(state(), page().find(R.id.sheet_seen_head).isShown());
		assertTrue(state(), bottom(R.id.page_top) <=
				at(R.id.sheet_seen_head)[1] + 1);
	}

	private void showLastOpened(int visibility) {
		for (int id : new int[]{R.id.sheet_seen_head,
				R.id.sheet_seen_scroll}) {
			page().find(id).setVisibility(visibility);
		}
	}

	// A picture is a shader without its ending, there as in the list.
	@Test
	public void lastOpenedCallsAShaderAsTheListDoes() throws IOException {
		start(5);
		list();
		View tile = ((ViewGroup) view(R.id.sheet_seen)).getChildAt(0);
		assertEquals("s0", String.valueOf(((TextView) tile.findViewById(
				R.id.seen_name)).getText()));
		assertEquals("s0.frag", String.valueOf(
				tile.getContentDescription()));
	}

	// What stands over the rows and the shader hides them from a finger too.
	@Test
	public void aTapBesideTheButtonsOfTheListDoesNothing()
			throws IOException {
		start(60);
		listTop();
		List<float[]> places = new ArrayList<>();
		for (int x : new int[]{60, 200, 350}) {
			places.add(new float[]{dp(x), window() - dp(10)});
		}
		int[] path = at(R.id.navigation_header);
		for (float across : new float[]{.4f, .5f, .6f}) {
			for (float down : new float[]{.1f, .5f, .9f}) {
				places.add(new float[]{path[0] + across *
						view(R.id.navigation_header).getWidth(), path[1] +
						down * view(R.id.navigation_header).getHeight()});
			}
		}
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		ProjectPath before = files.file().getPath();
		for (float[] place : places) {
			tap(place[0], place[1]);
			settle();
			String is = place[0] + ", " + place[1];
			assertAtList(is);
			assertEquals(is, before, files.file().getPath());
			assertFalse(is, page().isHeld());
		}
	}

	// What is lit says where one is.
	@Test
	public void theBarSaysWhereOneIs() throws IOException {
		start(60);
		CodeSwitch code = (CodeSwitch) view(R.id.bar_code);
		assertTrue(code.isChecked());
		assertFalse(view(R.id.bar_shaders).isSelected());
		assertOnlyTile(R.id.bar_code, R.id.bar_shaders);
		list();
		assertFalse(code.isChecked());
		assertTrue(view(R.id.bar_shaders).isSelected());
		assertOnlyTile(R.id.bar_shaders, R.id.bar_code);
		code.performClick();
		settle();
		assertTrue(code.isChecked());
		assertFalse(view(R.id.bar_shaders).isSelected());
		openShader();
		assertFalse(view(R.id.bar_shaders).isSelected());
		swipe(dp(600), dp(260), 12, false);
		assertAtList("pulled");
		assertFalse(code.isChecked());
		assertTrue(view(R.id.bar_shaders).isSelected());
		turn(false);
		assertTrue(view(R.id.bar_shaders).isSelected());
	}

	// Only what is lit has anything behind its sign, no outline either.
	private void assertOnlyTile(int lit, int other) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			// Before, nothing is drawn here.
			assertTrue(Color.alpha(edgeOfTile(lit)) > 0);
			assertEquals(0, Color.alpha(edgeOfTile(other)));
		}
	}

	private int edgeOfTile(int id) {
		View sign = ((ViewGroup) view(id)).getChildAt(0);
		Bitmap drawn = Bitmap.createBitmap(sign.getWidth(), sign.getHeight(),
				Bitmap.Config.ARGB_8888);
		sign.draw(new Canvas(drawn));
		return drawn.getPixel(1, sign.getHeight() / 2);
	}

	// One left edge, and one right, for all of the page's pictures and words.
	@Test
	public void theTilesBeginUnderTheirHeading() throws IOException {
		start(60);
		listTop();
		int left = across(R.id.sheet_seen_title);
		assertEquals(dp(16), left);
		assertEquals(left, across(R.id.seen_picture));
		int first = Integer.MAX_VALUE;
		int last = 0;
		for (int i = 0; i < rows().getChildCount(); ++i) {
			View tile = rows().getChildAt(i).findViewById(
					R.id.navigation_tile);
			if (tile != null) {
				int[] at = new int[2];
				tile.getLocationInWindow(at);
				first = Math.min(first, at[0]);
				last = Math.max(last, at[0] + tile.getWidth());
			}
		}
		assertEquals(left, first);
		assertEquals(page().getWidth() - left, last, 2);
	}

	// Also while "New" has given way, which it does not come back over.
	@Test
	public void theMessageWithUndoStandsAboveNew() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		start(200);
		for (int down : new int[]{0, dp(600)}) {
			listTop();
			rows().scrollBy(0, down);
			settle();
			assertEquals(down == 0, reads(R.id.navigation_new));
			Row row = seen();
			File file = new File(library, row.key());
			assertTrue(row.key(), file.exists());
			Marking.delete(screen.get(), drawer(), row,
					() -> !file.exists() && undo() != null);
			settle();
			View message = (View) undo().getParent();
			int[] at = new int[2];
			message.getLocationInWindow(at);
			assertTrue(undo().isShown());
			assertTrue(at[1] + message.getHeight() + " over " +
					at(R.id.navigation_new)[1], at[1] > 0 && at[1] +
					message.getHeight() <= at(R.id.navigation_new)[1]);
			// New comes back under a message that is still read.
			rows().scrollBy(0, down == 0 ? 0 : -dp(20));
			settle();
			assertTrue(reads(R.id.navigation_new));
			int bottom = at[1] + message.getHeight();
			message.getLocationInWindow(at);
			assertEquals("it jumps", bottom, at[1] + message.getHeight());
			assertTrue(bottom + " over " + at(R.id.navigation_new)[1],
					bottom <= at(R.id.navigation_new)[1]);
			undo().performClick();
			Screens.until("back", file::exists);
			settle();
			assertAtList("undone");
		}
	}

	// The row of the open shader is short then, and the closed page is seen
	// down to the window's edge.
	@Test
	public void withoutAFileNoRowOfTheListIsSeenUnderTheBar()
			throws IOException {
		start(0);
		listTop();
		frame().setStoredPicture(Bitmap.createBitmap(8, 8,
				Bitmap.Config.ARGB_8888));
		// The one the start made; another loose one would come in its place.
		ProjectFileManager files = openFiles();
		Marking.delete(screen.get(), drawer(),
				row(files.file().getPath().toString()),
				() -> view(R.id.no_file).getVisibility() == View.VISIBLE);
		settle();
		assertEquals("nothing to picture", 0, pictureWidth());
		back();
		settle();
		assertClosed();
		assertRowsUnseen();
		openShader();
		assertEquals(1, view(R.id.navigation_lists).getAlpha(), 0);
		back();
		settle();
		assertClosed();
		assertRowsUnseen();
	}

	private void assertRowsUnseen() {
		int tiles = 0;
		for (int i = 1; i < rows().getChildCount(); ++i) {
			View tile = rows().getChildAt(i);
			int[] at = new int[2];
			tile.getLocationInWindow(at);
			tiles += at[1] < window() ? 1 : 0;
			boolean seen = true;
			for (View up = tile; up != null; up = up.getParent()
					instanceof View parent ? parent : null) {
				seen &= up.getAlpha() > 0;
			}
			assertFalse(i + " at " + at[1] + " of " + window(),
					seen && at[1] < window());
		}
		assertTrue("none stands there: " + state(), tiles > 0);
		assertFalse(reads(R.id.navigation_lists));
	}

	private View undo() {
		return screen.get().getWindow().getDecorView().findViewById(
				com.google.android.material.R.id.snackbar_action);
	}

	// The name in the bar begins behind the picture, and closed at its place.
	@Test
	public void theOpenShadersPictureStandsInTheBarOfTheList()
			throws IOException {
		start(60);
		int name = across(R.id.bar_name);
		frame().setStoredPicture(Bitmap.createBitmap(8, 8,
				Bitmap.Config.ARGB_8888));
		settle();
		assertFalse(view(R.id.bar_picture).isShown());
		assertEquals(name, across(R.id.bar_name));
		list();
		assertTrue(view(R.id.bar_picture).isShown());
		assertEquals(1, view(R.id.bar_picture).getAlpha(), 0);
		assertTrue(across(R.id.bar_name) >= across(R.id.bar_picture) +
				view(R.id.bar_picture).getWidth());
		view(R.id.bar_code).performClick();
		settle();
		assertFalse(view(R.id.bar_picture).isShown());
		assertEquals(name, across(R.id.bar_name));
		openShader();
		back();
		assertEquals(name, across(R.id.bar_name));
		// None is kept of it: no empty place.
		frame().setStoredPicture(null);
		list();
		assertFalse(view(R.id.bar_picture).isShown());
		assertEquals(name, across(R.id.bar_name));
	}

	// Pictures are told apart by their width.
	@Test
	public void theBarsPictureIsThatOfTheOpenShader() throws IOException {
		assertTrue(library.isDirectory() || library.mkdirs());
		Files.write(new File(library, "note.txt").toPath(),
				"note".getBytes(StandardCharsets.UTF_8));
		start(4);
		keep("s0.frag", 5);
		keep("s1.frag", 6);
		keep("s2.frag", 7);
		for (int i : new int[]{2, 0, 1, 2}) {
			open("s" + i + ".frag");
			assertEquals("s" + i, 5 + i, pictureWidth());
		}
		open("s3.frag");
		assertEquals("without one", 0, pictureWidth());
		LibraryLooks.Pictured told = field(field(field(screen.get(),
				"screen"), "looks"), "pictured");
		for (int width : new int[]{9, 11}) {
			// Its first, and one that changed.
			told.pictured(openFiles().key(), ProjectPath.of("s3.frag"),
					png(width));
			assertEquals(width, pictureWidth());
		}
		told.pictured(openFiles().key(), ProjectPath.of("s0.frag"), png(12));
		assertEquals("another's", 11, pictureWidth());
		// A text beside what runs: that is what is pictured.
		open("s2.frag");
		open("note.txt");
		assertEquals("what runs", 7, pictureWidth());
		open("s2.frag");
		var follows = new CountDownLatch(1);
		try {
			rename("s2.frag", "renamed.frag", follows);
			readPictures();
			assertEquals("renamed", 7, pictureWidth());
		} finally {
			follows.countDown();
		}
		settle();
		assertEquals("followed", 7, pictureWidth());
		open("s0.frag");
		open("renamed.frag");
		assertEquals("read anew", 7, pictureWidth());
	}

	// Renamed while its picture is still read: found under neither name, as
	// the kept pictures follow later, or only under the new one.
	@Test
	public void aShaderRenamedWhileItsPictureIsReadKeepsIt()
			throws IOException {
		start(4);
		keep("s0.frag", 5);
		keep("s1.frag", 6);
		keep("s2.frag", 7);
		// Known to run, as s1 is, it does as soon as it is opened.
		open("s2.frag");
		for (int i : new int[]{1, 2}) {
			open("s0.frag");
			assertEquals(5, pictureWidth());
			var reads = new CountDownLatch(1);
			Executor newest = field(field(screen.get(), "screen"), "newest");
			newest.execute(() -> await(reads));
			openFile("s" + i + ".frag");
			var follows = new CountDownLatch(1);
			if (i == 1) {
				follows.countDown();
			}
			try {
				rename("s" + i + ".frag", "renamed" + i + ".frag", follows);
				if (i == 1) {
					Screens.finish(ReflectionHelpers.getStaticField(
							Projects.class, "QUEUE"));
				}
				reads.countDown();
				readPictures();
			} finally {
				reads.countDown();
				follows.countDown();
			}
			settle();
			assertEquals("s" + i, 5 + i, pictureWidth());
		}
	}

	// Tapped for the first time and renamed before it is known to run: its
	// picture is looked for under the new name before the kept ones follow.
	@Test
	public void aShaderRenamedBeforeItRunsHasItsPicture()
			throws IOException {
		// A .glsl is run or not by what is in it.
		start(2);
		shader(new File(library, "s2.glsl"));
		keep("s0.frag", 5);
		keep("s2.glsl", 7);
		open("s0.frag");
		openFiles().open(openFiles().key(), ProjectPath.of("s2.glsl"), false);
		Screens.untilJust("shown", () -> ProjectPath.of("s2.glsl").equals(
				openFiles().file().getPath()));
		assertEquals(ProjectPath.of("s0.frag"),
				openFiles().file().getProject().running());
		var follows = new CountDownLatch(1);
		try {
			rename("s2.glsl", "renamed.glsl", follows);
			readPictures();
		} finally {
			follows.countDown();
		}
		settle();
		assertEquals(7, pictureWidth());
	}

	@Test
	public void aPictureReadAfterItsShaderWasLeftIsNotShown() throws IOException {
		start(2);
		keep("s0.frag", 5);
		keep("s1.frag", 6);
		open("s1.frag");
		open("s0.frag");
		whileReading(() -> {
			openFile("s1.frag");
			openFile("s0.frag");
		});
		assertEquals("there and back", 5, pictureWidth());
	}

	@Test
	public void aPictureDrawnWhileTheKeptOneIsReadIsThatOfItsShader()
			throws IOException {
		start(2);
		keep("s0.frag", 5);
		keep("s1.frag", 6);
		open("s1.frag");
		open("s0.frag");
		whileReading(() -> {
			openFile("s1.frag");
			LibraryLooks.Pictured told = field(field(field(screen.get(),
					"screen"), "looks"), "pictured");
			told.pictured(openFiles().key(), ProjectPath.of("s1.frag"),
					png(16));
			assertEquals("drawn", 16, pictureWidth());
		});
		assertEquals("the drawn one stays", 16, pictureWidth());
		open("s0.frag");
		assertEquals("back from the drawn one", 5, pictureWidth());
	}

	// Kept pictures are read only after acts.
	private void whileReading(Runnable acts) {
		var reads = new CountDownLatch(1);
		Executor newest = field(field(screen.get(), "screen"), "newest");
		newest.execute(() -> await(reads));
		try {
			acts.run();
		} finally {
			reads.countDown();
		}
		readPictures();
		settle();
	}

	private void openFile(String name) {
		NavigationDrawer drawer = field(field(screen.get(), "screen"),
				"drawer");
		drawer.openFile(openFiles().key(), ProjectPath.of(name), null);
		Screens.until("shown", () -> ProjectPath.of(name).equals(
				openFiles().file().getPath()));
	}

	// Kept pictures follow only once follows is let go, after the screen
	// shows the new name.
	private void rename(String from, String to, CountDownLatch follows) {
		OpenProject project = openFiles().file().getProject();
		Executor worker = field(project, "worker");
		File renamed = new File(library, to);
		ReflectionHelpers.setField(project, "worker", (Executor) task -> {
			if (renamed.isFile() && follows.getCount() > 0) {
				worker.execute(() -> await(follows));
			}
			worker.execute(task);
		});
		project.rename(ProjectPath.of(from), ProjectPath.of(to), done -> {
		});
		// The answer to it is there with those to what was asked before.
		Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
				"QUEUE"));
		Screens.until("renamed", () -> openFiles().file().getPath().equals(
				ProjectPath.of(to)));
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	private void readPictures() {
		Screens.finish(field(field(screen.get(), "screen"), "newest"));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private ProjectFileManager openFiles() {
		return field(field(screen.get(), "screen"), "files");
	}

	private void keep(String name, int width) {
		boolean[] kept = {false};
		new Projects(screen.get()).setPreview(openFiles().key(),
				ProjectPath.of(name), "r", png(width),
				problem -> kept[0] = problem == null);
		Screens.until("the picture kept", () -> kept[0]);
	}

	private static byte[] png(int width) {
		var out = new ByteArrayOutputStream();
		Bitmap.createBitmap(width, 4, Bitmap.Config.ARGB_8888).compress(
				Bitmap.CompressFormat.PNG, 100, out);
		return out.toByteArray();
	}

	// 0 for none.
	private int pictureWidth() {
		return ((ImageView) view(R.id.bar_picture)).getDrawable()
				instanceof BitmapDrawable drawable &&
				drawable.getBitmap() != null
				? drawable.getBitmap().getWidth() : 0;
	}

	@Test
	public void newAndTheBarAreReadAfterTheRows() throws IOException {
		start(60);
		list();
		assertReadInOrder();
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		assertReadInOrder();
	}

	private void assertReadInOrder() {
		var read = new ArrayList<View>();
		page().addChildrenForAccessibility(read);
		int before = -1;
		for (View part : new View[]{page().top(), rows(),
				view(R.id.navigation_new), view(R.id.shader_bar)}) {
			int at = read.indexOf(part);
			assertTrue(part + " at " + at + " of " + read, at > before);
			before = at;
		}
	}

	// What is over the list's beginning is not in sight, and neither found
	// by keys nor by a screen reader, which would scroll there.
	@Test
	public void theListIsNotLeftForWhatItDoesNotShow() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		start(60);
		openShader();
		assertTrue(reads(R.id.sheet_share));
		assertTrue(reads(R.id.sheet_all));
		list();
		listTop();
		assertTrue(reads(R.id.sheet_all));
		assertFalse(reads(R.id.sheet_share));
		assertReaderStays();
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		assertFalse(reads(R.id.sheet_all));
		assertFalse(reads(R.id.sheet_seen));
		assertFalse(reads(R.id.sheet_share));
		assertReaderStays();
		for (int way : new int[]{View.FOCUS_BACKWARD, View.FOCUS_UP}) {
			View at = rows().getLayoutManager().findViewByPosition(
					SheetPage.HEADS);
			assertTrue(at.requestFocus());
			for (int i = 0; i < 4 && at != null; ++i) {
				at = at.focusSearch(way);
				settle();
				assertFalse(way + " to " + at, at != null &&
						isIn(at, (View) view(R.id.sheet_rest).getParent()));
				assertEquals(rest(), page().scrolled());
				if (at != null) {
					at.requestFocus();
				}
			}
			assertAtList("by keys");
		}
		browser().goUp();
		settle();
		listTop();
		assertTrue(reads(R.id.sheet_all));
		openShader();
		assertTrue(reads(R.id.sheet_share));
		assertTrue(reads(R.id.sheet_all));
	}

	private static boolean isIn(View view, View part) {
		return view == part || view.getParent() instanceof View parent &&
				isIn(parent, part);
	}

	// It scrolls back to the list's beginning, and no further.
	private void assertReaderStays() {
		int back = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
		rows().scrollBy(0, dp(100));
		settle();
		assertTrue(offers(back));
		assertTrue(rows().performAccessibilityAction(back, null));
		settle();
		assertAtList("read back");
		assertEquals(rest(), page().scrolled());
		assertFalse(offers(back));
		rows().performAccessibilityAction(back, null);
		settle();
		assertAtList("at its beginning");
		assertEquals(rest(), page().scrolled());
	}

	private boolean offers(int action) {
		for (var one : rows().createAccessibilityNodeInfo()
				.getActionList()) {
			if (one.getId() == action) {
				return true;
			}
		}
		return false;
	}

	// By what is drawn: 3 : 1 against the bar, as WCAG asks of a mark.
	@Test
	@Config(sdk = 35)
	public void theFocusIsSeenInTheBarAndTheTopRow() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		start(60);
		list();
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		view(R.id.bar_state).setVisibility(View.VISIBLE);
		((TextView) view(R.id.bar_state)).setText("5 errors");
		settle();
		for (View one : new View[]{view(R.id.page_up), firstCrumb(),
				view(R.id.navigation_search), view(R.id.navigation_menu),
				view(R.id.bar_code), view(R.id.bar_names),
				view(R.id.bar_state), view(R.id.bar_shaders)}) {
			assertTrue(one.toString(), one.requestFocus());
			assertTrue(one + " " + mark(one), mark(one) >= 3);
			rows().requestFocus();
			assertTrue(one + " " + mark(one), mark(one) < 1.2);
		}
		// The one that is lit is the other then.
		view(R.id.bar_code).performClick();
		settle();
		for (int id : new int[]{R.id.bar_code, R.id.bar_shaders}) {
			assertTrue(view(id).requestFocus());
			assertTrue(mark(view(id)) >= 3);
		}
	}

	private View firstCrumb() {
		View at = view(R.id.navigation_path);
		while (at instanceof ViewGroup group) {
			at = group.getChildAt(0);
		}
		return at;
	}

	// The most that anything over the middle of its content stands out.
	private static double mark(View view) {
		int bar = 0xff1a1b20;
		Bitmap drawn = Bitmap.createBitmap(view.getWidth(),
				view.getHeight(), Bitmap.Config.ARGB_8888);
		drawn.eraseColor(bar);
		// It gets them only as the view is drawn.
		view.getBackground().setBounds(0, 0, view.getWidth(),
				view.getHeight());
		view.getBackground().jumpToCurrentState();
		view.getBackground().draw(new Canvas(drawn));
		double most = 1;
		// Along the edge, off the content and the tonal ground of a button.
		for (int y = 0; y < drawn.getHeight(); ++y) {
			int pixel = drawn.getPixel(drawn.getWidth() / 2, y);
			most = Math.max(most, view.getId() == R.id.bar_state &&
					!view.isFocused() ? 1
					: ColorUtils.calculateContrast(pixel | 0xff000000, bar));
		}
		return most;
	}

	// The search for the next one goes by the layout, not by what is seen.
	@Test
	public void theArrowKeysGoAlongTheTopRow() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		start(60);
		list();
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		View[] along = {view(R.id.page_up), firstCrumb(),
				view(R.id.navigation_search), view(R.id.navigation_menu)};
		for (int i = 0; i + 1 < along.length; ++i) {
			assertEquals(along[i + 1],
					along[i].focusSearch(View.FOCUS_RIGHT));
			assertEquals(along[i],
					along[i + 1].focusSearch(View.FOCUS_LEFT));
		}
		for (View one : along) {
			assertTrue(one.toString(), isIn(
					one.focusSearch(View.FOCUS_DOWN), rows()));
		}
		assertEquals(view(R.id.bar_names),
				view(R.id.bar_code).focusSearch(View.FOCUS_RIGHT));
	}

	@Test
	public void newGivesWayToAScrollDownAndComesBack() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		start(200);
		listTop();
		assertTrue(reads(R.id.navigation_new));
		rows().scrollBy(0, dp(600));
		settle();
		assertFalse(reads(R.id.navigation_new));
		rows().scrollBy(0, -dp(20));
		settle();
		assertTrue(reads(R.id.navigation_new));
		toEnd();
		settle();
		assertTrue(reads(R.id.navigation_new));
		listTop();
		rows().scrollBy(0, dp(600));
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		assertTrue(reads(R.id.navigation_new));
		// It would be lost for somebody who hears the list.
		Shadows.shadowOf(screen.get().getSystemService(
				AccessibilityManager.class)).setTouchExplorationEnabled(true);
		rows().scrollBy(0, dp(300));
		settle();
		assertTrue(reads(R.id.navigation_new));
	}

	// It gets to its beginning, or its end, by no scroll.
	@Test
	public void newIsThereWhereTheListBeginsHoweverOneCame()
			throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		start(200);
		scrolledAway();
		list();
		assertEquals(rest(), page().scrolled());
		assertTrue("Shaders tapped again", reads(R.id.navigation_new));
		view(R.id.navigation_search).performClick();
		settle();
		((TextView) view(R.id.navigation_search_field)).setText("s");
		settle();
		rows().scrollBy(0, dp(900));
		settle();
		back();
		assertAtList("the search ended");
		assertTrue("the search ended", reads(R.id.navigation_new));
		scrolledAway();
		for (int i = 3; i < 200; ++i) {
			assertTrue(new File(library, "s" + i + ".frag").delete());
		}
		ReflectionHelpers.<NavigationDrawer>getField(field(screen.get(),
				"screen"), "drawer").reload();
		settle();
		settle();
		assertFalse(rows().canScrollVertically(1));
		assertTrue("few are left", reads(R.id.navigation_new));
	}

	// Who takes the keys, or a screen reader, finds it at once.
	@Test
	public void newComesBackForKeysAndForAScreenReader() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		start(200);
		scrolledAway();
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		// As Android tells the window, which Robolectric does not.
		ReflectionHelpers.callInstanceMethod(page().getViewTreeObserver(),
				"dispatchOnTouchModeChanged",
				ClassParameter.from(boolean.class, false));
		settle();
		assertTrue("keys", reads(R.id.navigation_new));
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		scrolledAway();
		Shadows.shadowOf(screen.get().getSystemService(
				AccessibilityManager.class)).setTouchExplorationEnabled(true);
		settle();
		assertTrue("a screen reader", reads(R.id.navigation_new));
	}

	private void scrolledAway() {
		listTop();
		rows().scrollBy(0, dp(900));
		settle();
		assertFalse(reads(R.id.navigation_new));
	}

	// The arrow is gone on the first level.
	@Test
	public void enterOnTheArrowLeadsBackToTheFoldersRow()
			throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		start(60);
		list();
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		assertTrue(view(R.id.page_up).requestFocus());
		view(R.id.page_up).performClick();
		settle();
		assertTrue(browser().isTop());
		assertAtList("up");
		View row = rows().getFocusedChild();
		assertTrue(row != null && says(row, "Many"));
	}

	@Test
	@Config(sdk = 35, qualifiers = "w320dp-h568dp-xhdpi")
	public void aDeepPathIsOneLineAtItsEnd() throws IOException {
		deep(350);
	}

	@Test
	@Config(sdk = 35, qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f)
	public void aDeepPathIsOneLineAtALargeFont() throws IOException {
		shaderIn("Lighthousekeeper");
		deep(350);
		// Not to be seen whole between the signs: below them.
		browser().go(Level.folder(browser().level().key(),
				"Lighthousekeeper"));
		settle();
		assertShownWhole("Lighthousekeeper");
		assertTrue(at(R.id.navigation_path)[1] >=
				bottom(R.id.navigation_search) - dp(1));
	}

	// Eight folders deep the head is as high as on the first level.
	private void deep(int least) throws IOException {
		String path = "Studies/Weather/Lighthouse/Water/Storms/Winter/" +
				"Harbour/Night";
		File folder = new File(library, path);
		assertTrue(folder.mkdirs());
		shader(new File(folder, "a.frag"));
		start(3);
		list();
		int first = bottom(R.id.page_top) - dp(24);
		browser().go(Level.folder(browser().level().key(), path));
		settle();
		int head = bottom(R.id.page_top) - dp(24);
		int seen = at(R.id.shader_bar)[1] - bottom(R.id.page_top);
		String is = "head " + head / dp(1) + ", list " + seen / dp(1);
		assertTrue(is, head == first && seen >= dp(least));
		assertShownWhole("Night");
		// The first part is there too, a scroll away.
		ViewGroup line = (ViewGroup) ((ViewGroup) view(
				R.id.navigation_path)).getChildAt(0);
		assertTrue(line.canScrollHorizontally(-1));
		assertFalse(line.canScrollHorizontally(1));
		((ViewGroup) line.getChildAt(0)).getChildAt(0).performClick();
		settle();
		assertTrue(browser().isTop());
	}

	private void assertShownWhole(String name) {
		ViewGroup line = (ViewGroup) ((ViewGroup) view(
				R.id.navigation_path)).getChildAt(0);
		ViewGroup parts = (ViewGroup) line.getChildAt(0);
		TextView last = (TextView) parts.getChildAt(
				parts.getChildCount() - 1);
		assertEquals(PathText.part(name, false), last.getText().toString());
		assertEquals(1, last.getLineCount());
		assertTrue(last.getLeft() >= line.getScrollX());
		assertTrue(last.getRight() <= line.getScrollX() + line.getWidth());
	}

	@Test
	public void theArrowLeadsOneFolderUp() throws IOException {
		start(60);
		list();
		assertFalse(reads(R.id.page_up));
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		assertTrue(reads(R.id.page_up));
		view(R.id.page_up).performClick();
		settle();
		assertTrue(browser().isTop());
		assertAtList("up");
		assertFalse(reads(R.id.page_up));
	}

	// Each at least 48 dp, inside the window and beside the others. Before
	// Android 8 Robolectric measures no text.
	@Test
	@Config(sdk = 35, qualifiers = "de-w360dp-h740dp-xhdpi", fontScale = 2f)
	public void theTopRowIsWholeAtALargeFont() throws IOException {
		shaderIn("Wettersimulationsgeschwindigkeiten");
		start(60);
		list();
		browser().go(Level.folder(browser().level().key(),
				"Wettersimulationsgeschwindigkeiten"));
		settle();
		for (int id : new int[]{R.id.page_up, R.id.navigation_search,
				R.id.navigation_menu, R.id.navigation_new}) {
			assertTrue(view(id).getWidth() >= dp(48));
			assertTrue(view(id).getHeight() >= dp(48));
			assertTrue(across(id) >= 0 && across(id) +
					view(id).getWidth() <= page().getWidth());
		}
		// The path has the whole width, below them.
		assertTrue(at(R.id.navigation_path)[1] >=
				bottom(R.id.navigation_search) - dp(1));
	}

	private void shaderIn(String folder) throws IOException {
		File made = new File(library, folder);
		assertTrue(made.mkdirs());
		shader(new File(made, "storm.frag"));
	}

	private int across(int id) {
		return at(id)[0];
	}

	// Left deep, closed, made anew, and most of its shaders gone.
	@Test
	public void aListThatGotShorterBeginsAtItsEnd() throws IOException {
		start(200);
		list();
		toEnd();
		assertTrue(first() > 100);
		view(R.id.bar_code).performClick();
		settle();
		for (int i = 20; i < 200; ++i) {
			assertTrue(new File(library, "s" + i + ".frag").delete());
		}
		turn(false);
		assertClosed();
		view(R.id.bar_shaders).performClick();
		settle();
		assertAtList("shorter");
		assertTrue(state(), first() > SheetPage.HEADS);
		assertTrue(state(), lastRow() != null);
	}

	// Closed, made anew upright or sideways, and opened again.
	@Test
	public void aClosedListOpensAtItsPlaceWhereverItIsMadeAnew()
			throws IOException {
		for (boolean from : new boolean[]{false, true}) {
			for (boolean to : new boolean[]{false, true}) {
				if (screen != null) {
					screen.close();
					Screens.forgetProjects();
					RuntimeEnvironment.setQualifiers("+port");
				}
				start(60);
				if (from) {
					turn(true);
				}
				list();
				String key = deep();
				view(R.id.bar_code).performClick();
				settle();
				turn(to);
				list();
				assertPlace("sideways " + from + " to " + to, key);
			}
		}
	}

	// The page is open at the shader then, and the list not seen yet.
	@Test
	public void theListKeepsItsPlaceWhenMadeAnewAtTheShader()
			throws IOException {
		start(60);
		list();
		String key = deep();
		openShader();
		turn(false);
		assertAtShader();
		list();
		assertPlace("made anew at the shader", key);
	}

	// Leaves the list deep in a folder where the open file is not.
	private String deep() {
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		rows().scrollBy(0, dp(500));
		settle();
		assertTrue(first() > 0);
		return seen().key();
	}

	private void assertPlace(String what, String key) {
		assertEquals(what, "Many", browser().level().path());
		assertTrue(what + ": " + rowsOnScreen(),
				rowsOnScreen().contains(key));
	}

	private static final String BESIDE = "w780dp-h360dp-land-xhdpi";

	// The page has three fifths and the whole height, the shader the rest,
	// with the bar at its foot; it runs on there.
	@Test
	@Config(qualifiers = BESIDE)
	public void besideTheShaderThePageHasThreeFifths() throws IOException {
		start(60);
		insets(28, 24, 48, 0);
		settle();
		assertClosed();
		int begins = dp(28 + (780 - 28 - 48) * .4f);
		list();
		assertAtList("beside");
		assertEquals(begins, at(R.id.navigation_lists)[0], 1);
		assertEquals(dp(780 - 48), at(R.id.navigation_lists)[0] +
				view(R.id.navigation_lists).getWidth(), 1);
		assertEquals(4, columns());
		assertEquals(window(), bottom(R.id.shader_bar), 1);
		assertTrue(at(R.id.bar_code)[0] >= dp(28));
		assertEquals(begins - dp(6), at(R.id.bar_shaders)[0] +
				view(R.id.bar_shaders).getWidth(), 1);
		assertTrue(at(R.id.navigation_new)[0] > begins);
		assertEquals(window() - dp(24 + 16), bottom(R.id.navigation_new), 1);
		assertFalse(unseen());
		assertEquals((begins - dp(780)) / 2f,
				view(R.id.preview).getTranslationX(), 1);
		assertEquals(View.GONE, view(R.id.bar_picture).getVisibility());
		// Nothing of the list's end stays under New or Android's bar.
		toEnd();
		int[] last = new int[2];
		lastRow().getLocationInWindow(last);
		assertTrue(last[1] + lastRow().getHeight() <=
				at(R.id.navigation_new)[1]);
		view(R.id.bar_code).performClick();
		settle();
		assertClosed();
		assertEquals(0, view(R.id.preview).getTranslationX(), 0);
		assertEquals(dp(780 - 48 - 6), at(R.id.bar_shaders)[0] +
				view(R.id.bar_shaders).getWidth(), 1);
		openShader();
		assertAtShader();
		assertEquals(begins + dp(16), at(R.id.sheet_name)[0], 1);
		assertEquals(begins + dp(12), at(R.id.sheet_folder)[0], 1);
		assertTrue(at(R.id.sheet_close)[0] >= dp(28));
	}

	// The menu scrolls beside the shader no further up than the button of
	// the folder reaches.
	@Test
	@Config(qualifiers = BESIDE)
	public void besideTheShaderTheMenuStaysUnderTheFolder()
			throws IOException {
		start(60);
		insets(28, 24, 48, 0);
		openShader();
		view(R.id.sheet_more).performClick();
		settle();
		ViewGroup scroll = (ViewGroup) view(R.id.sheet_scroll);
		assertTrue(scroll.getClipToPadding());
		int top = at(R.id.sheet_scroll)[1] + scroll.getPaddingTop();
		assertTrue(top + " under " + bottom(R.id.sheet_folder),
				top >= bottom(R.id.sheet_folder));
	}

	@Test
	public void theWindowSaysWhereThePageStands() throws IOException {
		start(60);
		list();
		for (Object[] window : new Object[][]{{640, 360, true, 3},
				{780, 360, true, 4}, {900, 840, true, 5},
				{840, 900, false, 8}, {390, 360, false, 3},
				{599, 360, false, 5}, {600, 360, true, 3},
				{360, 780, false, 3}}) {
			size((int) window[0], (int) window[1]);
			String is = window[0] + " x " + window[1];
			assertAtList(is);
			assertEquals(is, window[2], page().isBeside());
			assertEquals(is, window[3], columns());
			openShader();
			assertAtShader();
			View share = view(R.id.sheet_share);
			assertTrue(is, bottom(R.id.sheet_share) <= window() - dp(24));
			assertTrue(is, share.getWidth() >= dp(100));
			list();
		}
	}

	// From the code to the list and back: once at the start and once at the
	// end something is laid out, not on the way.
	@Test
	@Config(qualifiers = BESIDE)
	public void theEdgePushesTheBarWithoutALayout() throws IOException {
		start(60);
		// Frame by frame, else a round has all of the slide.
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		int[] laid = {0};
		view(R.id.shader_bar).addOnLayoutChangeListener((v, l, t, r, b, ol,
				ot, or, ob) -> ++laid[0]);
		for (boolean opens : new boolean[]{true, false}) {
			view(opens ? R.id.bar_shaders : R.id.bar_code).performClick();
			int from = at(R.id.bar_shaders)[0];
			int moved = 0;
			laid[0] = 0;
			for (int i = 0; i < 60; ++i) {
				frames(1);
				int edge = at(R.id.navigation_lists)[0];
				int end = at(R.id.bar_shaders)[0] +
						view(R.id.bar_shaders).getWidth();
				if (edge < dp(780)) {
					assertTrue("frame " + i + ", " + end + " at " + edge,
							end <= edge);
				}
				moved += at(R.id.bar_shaders)[0] != from ? 1 : 0;
				from = at(R.id.bar_shaders)[0];
				assertEquals(window(), bottom(R.id.shader_bar), 1);
			}
			assertTrue("moved " + moved, moved > 5);
			assertTrue("laid out " + laid[0], laid[0] <= 2);
			settle();
		}
		assertClosed();
	}

	// Where it stands is not enough: it was cut off outside of the bar's
	// padding, which is that of the end it goes to.
	@Test
	@Config(qualifiers = BESIDE, sdk = 35)
	@GraphicsMode(GraphicsMode.Mode.NATIVE)
	public void theKeyIsSeenAllTheWay() throws IOException {
		start(12);
		slowly();
		List<String> unseen = new ArrayList<>();
		for (boolean opens : new boolean[]{true, false}) {
			view(opens ? R.id.bar_shaders : R.id.bar_code).performClick();
			for (int i = 0; i < 40; ++i) {
				frames(1);
				if (!isDrawn(view(R.id.bar_shaders))) {
					unseen.add((opens ? "opens " : "closes ") + i);
				}
			}
			settle();
		}
		assertClosed();
		assertEquals(List.of(), unseen);
	}

	// Whether the window looks another without it.
	private boolean isDrawn(View view) {
		View root = screen.get().getWindow().getDecorView();
		int[] at = new int[2];
		view.getLocationInWindow(at);
		Bitmap with = drawn(root, at, view);
		float alpha = view.getAlpha();
		view.setAlpha(0);
		Bitmap without = drawn(root, at, view);
		view.setAlpha(alpha);
		return !with.sameAs(without);
	}

	private static Bitmap drawn(View root, int[] at, View part) {
		Bitmap bitmap = Bitmap.createBitmap(part.getWidth(),
				part.getHeight(), Bitmap.Config.ARGB_8888);
		var canvas = new android.graphics.Canvas(bitmap);
		canvas.translate(-at[0], -at[1]);
		root.draw(canvas);
		return bitmap;
	}

	private void slowly() {
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
	}

	// The bar stays at the foot while it is seen, on the way to the
	// shader's page, by a tap and under a finger, and on the way back.
	@Test
	@Config(qualifiers = BESIDE)
	public void theBarStaysAtTheFootOnTheWayToTheShadersPage()
			throws IOException {
		start(60);
		slowly();
		List<String> seen = new ArrayList<>();
		for (boolean opens : new boolean[]{true, false}) {
			if (opens) {
				view(R.id.bar_names).performClick();
			} else {
				screen.get().getOnBackPressedDispatcher().onBackPressed();
			}
			for (int i = 0; i < 60; ++i) {
				frames(1);
				look(seen, opens ? "opens" : "closes", i);
			}
			settle();
		}
		assertClosed();
		View root = screen.get().getWindow().getDecorView();
		long down = SystemClock.uptimeMillis();
		float from = window() - dp(40);
		touch(root, down, MotionEvent.ACTION_DOWN, dp(200), from);
		for (int i = 1; i <= 20; ++i) {
			frames(1);
			touch(root, down, MotionEvent.ACTION_MOVE, dp(200),
					from - dp(6) * i);
			look(seen, "finger", i);
		}
		touch(root, down, MotionEvent.ACTION_CANCEL, dp(200), from);
		assertEquals(List.of(), seen);
	}

	private void look(List<String> seen, String way, int i) {
		View bar = view(R.id.shader_bar);
		if (bar.isShown() && bar.getAlpha() > .02f &&
				Math.abs(bottom(R.id.shader_bar) - window()) > 1) {
			seen.add(way + " " + i + ": foot at " + bottom(R.id.shader_bar) +
					" of " + window() + ", alpha " + bar.getAlpha());
		}
	}

	// Turned over (no new screen): the camera left, then right.
	@Test
	@Config(qualifiers = BESIDE)
	public void turnedOverEverythingIsInItsPlace() throws IOException {
		start(60);
		List<String> wrong = new ArrayList<>();
		for (int[] side : new int[][]{{40, 0}, {0, 40}, {48, 0}, {0, 48},
				{0, 0}}) {
			for (String where : new String[]{"code", "list", "shader"}) {
				insets(24, 0, 24, 0);
				settle();
				if (where.equals("list")) {
					list();
				} else if (where.equals("shader")) {
					openShader();
				}
				insets(side[0], 0, side[1], 0);
				settle();
				String is = side[0] + "/" + side[1] + " " + where + ": ";
				if (where.equals("code")) {
					openShader();
				}
				int begins = dp(side[0] + (780 - side[0] - side[1]) * .4f);
				near(wrong, is + "list begins", begins,
						at(R.id.navigation_lists)[0]);
				if (!where.equals("list")) {
					near(wrong, is + "folder", begins + dp(12),
							at(R.id.sheet_folder)[0]);
					near(wrong, is + "more ends", dp(780 - side[1] - 4),
							at(R.id.sheet_more)[0] +
									view(R.id.sheet_more).getWidth());
					near(wrong, is + "close", dp(side[0] + 4),
							at(R.id.sheet_close)[0]);
				} else {
					near(wrong, is + "bar ends", begins - dp(6),
							at(R.id.bar_shaders)[0] +
									view(R.id.bar_shaders).getWidth());
				}
				if (!asking().isEmpty()) {
					wrong.add(is + "asking " + asking());
				}
				view(R.id.bar_code).performClick();
				settle();
				if (sheet().isOpen()) {
					back();
				}
			}
		}
		assertEquals(List.of(), wrong);
	}

	private static void near(List<String> wrong, String what, int is,
			int was) {
		if (Math.abs(is - was) > 2) {
			wrong.add(what + " " + was + " not " + is);
		}
	}

	private List<String> asking() {
		List<String> asking = new ArrayList<>();
		asking(screen.get().getWindow().getDecorView(), asking);
		return asking;
	}

	private void asking(View view, List<String> asking) {
		if (view.getVisibility() == View.GONE) {
			return;
		}
		if (view.isLayoutRequested()) {
			asking.add(view.getClass().getSimpleName() + " " +
					(view.getId() > 0 ? view.getResources()
							.getResourceEntryName(view.getId()) : ""));
		}
		for (int i = 0; view instanceof ViewGroup group &&
				i < group.getChildCount(); ++i) {
			asking(group.getChildAt(i), asking);
		}
	}

	// Else which of the two is measured first is chance, and the folder
	// stands where the page began before.
	@Test
	@Config(qualifiers = BESIDE)
	public void theSignsAreMeasuredAfterThePage() throws IOException {
		start(5);
		var screen = (CoordinatorLayout) view(R.id.main_coordinator);
		assertTrue(screen.getDependencies(view(R.id.sheet_signs)).contains(
				view(R.id.shader_sheet)));
		openShader();
		for (int[] side : new int[][]{{48, 0}, {0, 48}}) {
			insets(side[0], 0, side[1], 0);
			settle();
			assertEquals(dp(776 - side[1]), at(R.id.sheet_more)[0] +
					view(R.id.sheet_more).getWidth());
		}
	}

	// The message beside a camera on the left stands in the page's
	// middle, as without one.
	@Test
	@Config(qualifiers = BESIDE)
	public void theMessageStandsInThePageBesideACamera() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		start(60);
		list();
		List<Integer> gaps = new ArrayList<>();
		for (int left : new int[]{0, 48}) {
			insets(left, 0, 0, 0);
			settle();
			Snackbar bar = Message.make(screen.get(), "Deleted",
					Snackbar.LENGTH_INDEFINITE);
			bar.show();
			settle();
			int[] at = new int[2];
			bar.getView().getLocationInWindow(at);
			gaps.add(at[0] - at(R.id.navigation_lists)[0]);
			bar.dismiss();
			settle();
		}
		assertEquals(gaps.toString(), gaps.get(0), gaps.get(1), 2);
	}

	@Test
	@Config(qualifiers = BESIDE)
	public void besideTheShaderScrollingLaysNothingOut() throws IOException {
		scrollingLaysNothingOut();
		assertFalse(unseen());
	}

	// What the shader's part does: from the list the shader's page, from
	// there the shader alone; a pull down leads back to the code.
	@Test
	@Config(qualifiers = BESIDE)
	public void theShaderBesideThePageIsTouched() throws IOException {
		start(60);
		list();
		quietly();
		tap(dp(100), dp(150));
		settle();
		assertAtShader();
		quietly();
		tap(dp(100), dp(150));
		settle();
		assertFalse(sheet().isOpen());
		assertTrue(frame().fullScreen().isActive());
		view(R.id.bar_code).performClick();
		settle();
		openShader();
		swipe(dp(100), dp(300), 12, false);
		assertClosed();
		assertFalse(frame().fullScreen().isActive());
	}

	@Test
	@Config(qualifiers = BESIDE)
	public void besideTheShaderAPullLeadsFromBarToListAndBack()
			throws IOException {
		start(60);
		swipe(window() - dp(50), dp(60), 12, false);
		assertAtShader();
		across = 500;
		swipe(dp(300), dp(60), 12, true);
		assertAtList("pulled");
		// That can go on into the list, and then ends where it begins: a
		// tap on Shaders would close it here.
		frame().openShaders();
		settle();
		swipe(dp(150), dp(340), 6, true);
		assertAtShader();
		swipe(dp(150), dp(340), 6, true);
		assertClosed();
	}

	@Test
	@Config(qualifiers = BESIDE)
	public void besideTheShaderBackGoesOneStepAtATime() throws IOException {
		start(60);
		list();
		deep();
		view(R.id.navigation_search).performClick();
		settle();
		insets(24, 196);
		settle();
		((TextView) view(R.id.navigation_search_field)).setText("in2");
		settle();
		assertTrue(browser().isSearching());
		assertFalse(view(R.id.navigation_new).isShown());
		back();
		insets(24, 0);
		settle();
		assertFalse(browser().isSearching());
		assertEquals("Many", browser().level().path());
		assertAtList("the search ended");
		back();
		assertAtList("up");
		assertTrue(browser().isTop());
		back();
		assertClosed();
	}

	// Between the two forms, as after a turn or as a split screen is pulled.
	@Test
	public void aTurnKeepsTheSearch() throws IOException {
		// With keys the list takes the focus as it opens, but not here.
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		start(60);
		list();
		view(R.id.navigation_search).performClick();
		settle();
		((TextView) view(R.id.navigation_search_field)).setText("s1");
		settle();
		assertAtList("found");
		for (int[] to : new int[][]{{891, 411}, {390, 360}, {780, 360},
				{411, 891}}) {
			size(to[0], to[1]);
			assertAtList(to[0] + " wide");
			assertTrue(browser().isSearching());
			assertEquals("s1", ((TextView) view(
					R.id.navigation_search_field)).getText().toString());
			assertTrue(view(R.id.navigation_search_field).hasFocus());
		}
	}

	@Test
	public void turnsDoNotLeadTheListAway() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		start(200);
		list();
		rows().scrollBy(0, dp(2100));
		settle();
		int row = first();
		for (int i = 0; i < 6; ++i) {
			size(780, 360);
			size(840, 900);
			size(411, 891);
		}
		assertEquals(row, first());
	}

	@Test
	@Config(qualifiers = BESIDE)
	public void besideTheShaderTheMessageStandsOverTheList()
			throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		start(60);
		list();
		Snackbar bar = Message.make(screen.get(), "Deleted",
				Snackbar.LENGTH_INDEFINITE);
		bar.show();
		settle();
		int[] at = new int[2];
		bar.getView().getLocationInWindow(at);
		assertTrue(at[0] >= at(R.id.navigation_lists)[0]);
		assertTrue(at[0] + bar.getView().getWidth() <= dp(780));
		assertTrue(at[1] + bar.getView().getHeight() <=
				at(R.id.navigation_new)[1]);
		bar.dismiss();
	}

	// A keyboard with keys goes round in the list and its bar, and to the
	// action of a message over them.
	@Test
	@Config(qualifiers = BESIDE)
	public void besideTheShaderKeysReachThePageAndTheBar()
			throws IOException {
		assertKeysGoRound(false);
	}

	@Test
	public void keysReachThePageAndTheBar() throws IOException {
		assertKeysGoRound(false);
	}

	@Test
	@Config(qualifiers = BESIDE)
	public void besideTheShaderKeysReachUndo() throws IOException {
		assertKeysGoRound(true);
	}

	@Test
	public void keysReachUndo() throws IOException {
		assertKeysGoRound(true);
	}

	private void assertKeysGoRound(boolean said) throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		start(12);
		list();
		assertTrue(rows().hasFocus());
		List<Integer> stops = new ArrayList<>(List.of(
				R.id.navigation_search, R.id.navigation_menu,
				R.id.bar_code, R.id.bar_shaders, R.id.navigation_new));
		if (said) {
			Message.make(screen.get(), "Deleted",
					Snackbar.LENGTH_INDEFINITE).setAction("Undo", v -> {
			}).show();
			settle();
			stops.add(com.google.android.material.R.id.snackbar_action);
		}
		for (int way : new int[]{View.FOCUS_BACKWARD, View.FOCUS_FORWARD}) {
			List<Integer> met = new ArrayList<>();
			assertTrue(rows().requestFocus());
			View at = screen.get().getWindow().getDecorView().findFocus();
			for (int i = 0; i < 60; ++i) {
				met.add(at.getId());
				at = at.focusSearch(way);
				settle();
				assertNotNull(way + ": " + met, at);
				assertTrue(way + " to " + at, at.getId() != R.id.code_view &&
						at.getId() != R.id.sheet_shader);
				assertTrue(way + " to " + at, page().isAtList());
				at.requestFocus();
			}
			List<Integer> missed = new ArrayList<>(stops);
			missed.removeAll(met);
			assertEquals(way + ": " + met, List.of(), missed);
			// Round, not to and fro: each of them as often as the others.
			int least = Integer.MAX_VALUE;
			int most = 0;
			for (int stop : stops) {
				int times = Collections.frequency(met, stop);
				least = Math.min(least, times);
				most = Math.max(most, times);
			}
			assertTrue(way + ": " + met, most <= least + 1);
		}
	}

	// Android 16.1 asks for a view that takes the focus once more, by what
	// is seen of it: of one that is scrolled away that is any place over it.
	@Test
	public void whatIsAskedForLeadsNoFurtherThanTheListsBeginning()
			throws IOException {
		assertAsksStayInTheList();
	}

	@Test
	@Config(qualifiers = BESIDE)
	public void norBesideTheShader() throws IOException {
		assertAsksStayInTheList();
	}

	private void assertAsksStayInTheList() throws IOException {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		start(12);
		list();
		for (int above : new int[]{20, 60, 150, 1000}) {
			listTop();
			rows().scrollBy(0, dp(96));
			settle();
			View all = view(R.id.sheet_all);
			all.requestFocus();
			all.requestRectangleOnScreen(new android.graphics.Rect(0,
					-dp(above), all.getWidth(), dp(48 - above)));
			settle();
			assertAtList("asked " + above + " above");
			assertEquals(rest(), page().scrolled());
		}
	}

	// The time of a double tap, in which a second one is dropped.
	private void quietly() {
		frames(30);
	}

	private int columns() {
		return ((GridLayoutManager) rows().getLayoutManager())
				.getSpanCount();
	}

	private void size(int width, int height) {
		RuntimeEnvironment.setQualifiers("+w" + width + "dp-h" + height +
				"dp-" + (width > height ? "land" : "port"));
		screen.recreate();
		insets(24, 0);
		settle();
	}

	private static boolean says(View view, String text) {
		boolean says = view instanceof TextView words &&
				text.contentEquals(words.getText());
		for (int i = 0; !says && view instanceof ViewGroup group &&
				i < group.getChildCount(); ++i) {
			says = says(group.getChildAt(i), text);
		}
		return says;
	}

	private void assertAtShader() {
		String is = state();
		assertTrue(is, sheet().isOpen());
		assertEquals(is, 0, view(R.id.shader_sheet).getTop());
		assertEquals(is, 0, page().scrolled());
		assertFalse(is, page().isAtList());
		assertTrue(is, view(R.id.sheet_name).isShown());
		assertFalse(is, view(R.id.shader_bar).isShown());
		// Under the signs, or under the shader.
		assertEquals(is, dp(8) + (page().isBeside()
				? Math.max(dp(24 + 56), at(R.id.navigation_lists)[1])
				: page().getRoom()), at(R.id.sheet_name)[1], 1);
	}

	private void assertAtList(String what) {
		String is = what + ": " + state();
		assertTrue(is, sheet().isOpen());
		assertEquals(is, 0, view(R.id.shader_sheet).getTop());
		assertEquals(is, window(), page().getHeight());
		assertTrue(is, page().isAtList());
		assertEquals(is, 1, page().share(), 0);
		assertTrue(is, page().scrolled() >= rest());
		assertTrue(is, view(R.id.shader_bar).isShown());
		assertTrue(is, view(R.id.page_top).isShown());
	}

	private void assertClosed() {
		String is = state();
		assertFalse(is, sheet().isOpen());
		assertTrue(is, view(R.id.bar_name).isShown() ||
				frame().fullScreen().isActive());
		assertEquals(is, window() - view(R.id.shader_bar).getHeight() -
				(page().isBeside() ? 0 : dp(48)),
				view(R.id.shader_sheet).getTop(), dp(24) + 1);
		assertEquals(is, 0, page().getRoom());
	}

	private String state() {
		SheetPage page = page();
		return (sheet().isOpen() ? "open" : "closed") + (page.isAtList()
				? " at the list" : " at the shader") + ", top " +
				page.getTop() + " of " + window() + ", high " +
				page.getHeight() + ", room " + page.getRoom() +
				", scrolled " + page.scrolled() + " of " + rest() +
				", rows " + rows().getChildCount() + " from " + first() +
				", moves " + rows().getScrollState() + " " +
				field(sheet(), "moving") + " held " + page.isHeld();
	}

	private boolean reads(int id) {
		boolean reads = view(id) != null && view(id).isShown();
		for (View at = view(id); reads && at != null; at = at.getParent()
				instanceof View parent ? parent : null) {
			reads = at.getImportantForAccessibility() !=
					View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
		}
		return reads;
	}

	private boolean unseen() {
		return field(view(R.id.preview), "unseen");
	}

	private int rest() {
		return ReflectionHelpers.callInstanceMethod(page(), "rest");
	}

	private int first() {
		return ((LinearLayoutManager) rows().getLayoutManager())
				.findFirstVisibleItemPosition();
	}

	private Row seen() {
		return browser().rows().stream().filter(row -> rowsOnScreen()
				.contains(row.key())).skip(3).findFirst().orElseThrow();
	}

	// The rows wholly or partly to see now.
	private List<String> rowsOnScreen() {
		var adapter = FolderBrowser.adapter(rows());
		List<String> keys = new ArrayList<>();
		for (int i = 0; i < rows().getChildCount(); ++i) {
			var holder = rows().getChildViewHolder(rows().getChildAt(i));
			for (Row row : browser().rows()) {
				if (holder.getBindingAdapter() == adapter && holder
						.getBindingAdapterPosition() == adapter
						.positionOf(row.key())) {
					keys.add(row.key());
				}
			}
		}
		return keys;
	}

	private void toEnd() {
		for (int i = 0; i < 400; ++i) {
			int before = first();
			int top = rows().getChildAt(0).getTop();
			rows().scrollBy(0, dp(400));
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			if (before == first() && top == rows().getChildAt(0).getTop()) {
				return;
			}
		}
		throw new AssertionError("no end");
	}

	// The last of the list's own rows.
	private View lastRow() {
		return rows().getLayoutManager().findViewByPosition(
				rows().getAdapter().getItemCount() - 2);
	}

	private void openShader() {
		view(R.id.bar_names).performClick();
		settle();
	}

	private void list() {
		view(R.id.bar_shaders).performClick();
		settle();
	}

	// Told again it goes to where the list begins.
	private void listTop() {
		list();
		list();
	}

	private void back() {
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
	}

	private void turn(boolean sideways) {
		RuntimeEnvironment.setQualifiers(sideways ? "+land" : "+port");
		screen.recreate();
		insets(sideways ? 0 : 48, 0);
		settle();
	}

	// Those of the window, whatever the test's own window says later.
	private void insets(int bottom, int keyboard) {
		insets(0, bottom, 0, keyboard);
	}

	private void insets(int left, int bottom, int right, int keyboard) {
		WindowInsets made = bars(dp(left), dp(24), dp(right), dp(bottom),
				dp(keyboard));
		View content = screen.get().findViewById(android.R.id.content);
		content.setOnApplyWindowInsetsListener((v, insets) -> made);
		content.dispatchApplyWindowInsets(made);
	}

	static WindowInsets bars(int left, int top, int right,
			int bottom, int keyboard) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
			var bars = new android.graphics.Rect(left, top, right, bottom);
			return ReflectionHelpers.callConstructor(WindowInsets.class,
					ClassParameter.from(android.graphics.Rect.class, bars),
					ClassParameter.from(android.graphics.Rect.class, null),
					ClassParameter.from(android.graphics.Rect.class, bars),
					ClassParameter.from(boolean.class, false));
		}
		int status = WindowInsets.Type.statusBars();
		int navigation = WindowInsets.Type.navigationBars();
		return new WindowInsets.Builder()
				.setInsets(status, Insets.of(0, top, 0, 0))
				.setInsets(navigation, Insets.of(left, 0, right, bottom))
				.setInsetsIgnoringVisibility(status,
						Insets.of(0, top, 0, 0))
				.setInsetsIgnoringVisibility(navigation,
						Insets.of(left, 0, right, bottom))
				.setInsets(WindowInsets.Type.ime(),
						Insets.of(0, 0, 0, keyboard))
				.setVisible(WindowInsets.Type.ime(), keyboard > 0)
				.build();
	}

	// A finger from one height to another; one that throws lifts at speed.
	private void swipe(float from, float to, int steps, boolean throwsIt) {
		View root = screen.get().getWindow().getDecorView();
		long down = SystemClock.uptimeMillis();
		float x = dp(across);
		touch(root, down, MotionEvent.ACTION_DOWN, x, from);
		for (int i = 1; i <= steps; ++i) {
			frames(1);
			touch(root, down, MotionEvent.ACTION_MOVE, x,
					from + (to - from) * i / steps);
		}
		for (int i = 0; !throwsIt && i < 12; ++i) {
			frames(1);
			touch(root, down, MotionEvent.ACTION_MOVE, x, to);
		}
		touch(root, down, MotionEvent.ACTION_UP, x, to);
		frames(150);
		settle();
	}

	private static void frames(int number) {
		for (int i = 0; i < number; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
		}
	}

	private void tap(float x, float y) {
		View root = screen.get().getWindow().getDecorView();
		long down = SystemClock.uptimeMillis();
		touch(root, down, MotionEvent.ACTION_DOWN, x, y);
		touch(root, down, MotionEvent.ACTION_UP, x, y);
		// What a tap does is posted.
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// The second by its own time, whatever runs on the test's clock meanwhile.
	private void tapTwice(float x, float y) {
		View root = screen.get().getWindow().getDecorView();
		long second = SystemClock.uptimeMillis() +
				ViewConfiguration.getDoubleTapTimeout() / 2;
		tap(x, y);
		touch(root, second, second, MotionEvent.ACTION_DOWN, x, y);
		touch(root, second, second, MotionEvent.ACTION_UP, x, y);
		settle();
	}

	private static void touch(View root, long down, int action, float x,
			float y) {
		touch(root, down, SystemClock.uptimeMillis(), action, x, y);
	}

	private static void touch(View root, long down, long at, int action,
			float x, float y) {
		var event = MotionEvent.obtain(down, at, action, x, y, 0);
		root.dispatchTouchEvent(event);
		event.recycle();
	}

	private void open(String name) {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		ProjectPath path = ProjectPath.parse(name).value();
		NavigationDrawer drawer = field(field(screen.get(), "screen"),
				"drawer");
		drawer.openFile(files.key(), path, null);
		Screens.until(name, () -> path.equals(files.file().getPath()));
		settle();
	}

	private int[] at(int id) {
		int[] at = new int[2];
		view(id).getLocationInWindow(at);
		return at;
	}

	private int bottom(int id) {
		return at(id)[1] + view(id).getHeight();
	}

	private int window() {
		return ((View) view(R.id.shader_sheet).getParent()).getHeight();
	}

	private int dp(float value) {
		return Math.round(value * screen.get().getResources()
				.getDisplayMetrics().density);
	}

	private RecyclerView rows() {
		return browser().list();
	}

	private NavigationDrawer drawer() {
		return ReflectionHelpers.getField(ReflectionHelpers.<Object>getField(
				screen.get(), "screen"), "drawer");
	}

	private FolderBrowser browser() {
		return field(field(field(screen.get(), "screen"), "drawer"),
				"browser");
	}

	private SheetPage page() {
		return screen.get().findViewById(R.id.shader_sheet);
	}

	private BarFrame frame() {
		return field(screen.get(), "frame");
	}

	private ShaderSheet sheet() {
		return field(frame(), "sheet");
	}

	private de.markusfisch.android.shadereditor.fragment.EditorFragment
	editor() {
		return field(screen.get(), "editorFragment");
	}

	private View view(int id) {
		View found = page().find(id);
		return found != null ? found : screen.get().findViewById(id);
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	// What the app's threads have to do is done, and what moves stands.
	private void settle() {
		for (int i = 0; i < 12; ++i) {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
					"QUEUE"));
			// Last opened is read behind it.
			Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
					"READER"));
			Screens.finish(ReflectionHelpers.getField(field(field(
					screen.get(), "screen"), "drawer"), "listings"));
			// The row of the open file's folder, and what a tap reads.
			Screens.finish((ExecutorService) FolderSource.LOOKS);
			readPictures();
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(60));
		}
	}
}
