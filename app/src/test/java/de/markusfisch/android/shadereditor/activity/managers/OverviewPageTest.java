package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Insets;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;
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
			if (loose > 1) {
				open("s1.frag");
			}
			open("s0.frag");
			Screens.until("Last opened", () -> view(R.id.sheet_seen_head)
					.getVisibility() == View.VISIBLE);
		}
		// Nothing here draws a shader, which a message says over all.
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(5));
	}

	private static void shader(File file) throws IOException {
		Files.write(file.toPath(), "void main() {}\n".getBytes(
				StandardCharsets.UTF_8));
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
		// Again: over the shader itself this is a tap on it.
		swipe(dp(120), dp(200), 12, true);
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
					<= at(R.id.navigation_bar)[1] + 1);
			assertTrue(bottom(R.id.navigation_bar) <=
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
		tap(x, y);
		tap(x, y);
		settle();
		assertAtList("two taps are one");
		on = at(R.id.bar_code);
		tap(on[0] + dp(20), on[1] + dp(20));
		tap(on[0] + dp(20), on[1] + dp(20));
		settle();
		assertClosed();
		assertFalse(frame().fullScreen().isActive());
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
				R.id.navigation_bar}) {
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
		assertNull(page());
		assertTrue(frame().shaders().isShown());
		assertTrue(rowsOnScreen().contains(seen.key()));
		turn(false);
		assertAtList("back upright");
		assertTrue(rowsOnScreen().contains(seen.key()));
		view(R.id.bar_names).performClick();
		settle();
		turn(true);
		assertFalse(frame().shaders().isShown());
		assertTrue(sheet().isOpen());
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
		assertFalse(sheet().isOpen());
		assertFalse(frame().shaders().isShown());
		view(R.id.bar_shaders).performClick();
		settle();
		assertTrue("sideways, open " + sheet().isOpen(),
				frame().shaders().isShown());
		back();
		turn(false);
		assertClosed();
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
					<= at(R.id.navigation_bar)[1] + 1);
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
		assertTrue("rows to see", at(R.id.navigation_bar)[1] -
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

	// First the path, then the rows, the buttons and the bar.
	@Test
	public void aScreenReaderMeetsThePageFromAboveToBelow()
			throws IOException {
		start(60);
		assertFalse(reads(R.id.navigation_lists));
		assertFalse(reads(R.id.navigation_bar));
		openShader();
		assertTrue(reads(R.id.sheet_name));
		assertTrue(reads(R.id.sheet_all));
		assertFalse(reads(R.id.page_top));
		assertFalse(reads(R.id.navigation_bar));
		assertFalse(reads(R.id.shader_bar));
		// A button leads on, as nobody can feel where the list begins.
		view(R.id.sheet_all).performClick();
		settle();
		assertAtList("All");
		assertTrue(browser().level().isAll());
		int before = -1;
		for (int id : new int[]{R.id.page_top, R.id.navigation_lists,
				R.id.navigation_bar, R.id.shader_bar}) {
			assertTrue(reads(id));
			int at = page().indexOfChild(view(id));
			assertTrue(at > before);
			before = at;
		}
		assertFalse(reads(R.id.sheet_close));
	}

	@Test
	public void theFieldStandsAboveTheKeyboard() throws IOException {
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
		assertEquals(window() - dp(300), bottom(R.id.navigation_bar), 1);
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

	private static boolean says(View view, String text) {
		boolean says = view instanceof TextView words &&
				text.contentEquals(words.getText());
		for (int i = 0; !says && view instanceof ViewGroup group &&
				i < group.getChildCount(); ++i) {
			says = says(group.getChildAt(i), text);
		}
		return says;
	}

	// PROBE
	@Test
	@Config(qualifiers = "w360dp-h740dp-xhdpi")
	public void probe() throws IOException {
		start(60);
		openShader();
		tree(page(), "");
		System.out.println("P " + state());
		View root = screen.get().getWindow().getDecorView();
		long down = SystemClock.uptimeMillis();
		touch(root, down, MotionEvent.ACTION_DOWN, dp(60), dp(600));
		targets("P");
		for (int i = 1; i <= 12; ++i) {
			frames(1);
			touch(root, down, MotionEvent.ACTION_MOVE, dp(60), dp(600 - i * 28));
			System.out.println("P " + i + " " + state());
		}
		touch(root, down, MotionEvent.ACTION_UP, dp(60), dp(264));
		for (int i = 0; i < 40; ++i) {
			frames(1);
			System.out.println("P up " + i + " " + state());
		}
	}

	@Test
	public void probeEnd() throws IOException {
		start(0);
		list();
		System.out.println("Q " + state());
		for (int i = 0; i < 3; ++i) {
			rows().scrollBy(0, dp(400));
			System.out.println("Q " + state());
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			System.out.println("Q " + state());
			tree(rows(), "");
		}
		targets("Q");
		start2();
		browser().go(Level.folder(browser().level().key(), "Many"));
		for (int i = 0; i < 20; ++i) {
			frames(1);
			System.out.println("Q " + rows().getId() + " " + rows().getTranslationX() + " " + state());
			Screens.finish(ReflectionHelpers.getField(field(field(
					screen.get(), "screen"), "drawer"), "listings"));
		}
	}

	private void start2() {
		listTop();
		View root = screen.get().getWindow().getDecorView();
		for (int n = 0; n < 2; ++n) {
			long down = SystemClock.uptimeMillis();
			touch(root, down, MotionEvent.ACTION_DOWN, dp(60), dp(700));
			targets("Q");
			for (int i = 1; i <= 4; ++i) {
				frames(1);
				touch(root, down, MotionEvent.ACTION_MOVE, dp(60), dp(700 - i * 100));
				System.out.println("Q mv" + i + state());
			}
			targets("Q");
			touch(root, down, MotionEvent.ACTION_UP, dp(60), dp(300));
			for (int i = 0; i < 30; ++i) {
				frames(1);
				System.out.println("Q up " + i + " " + state());
			}
		}
	}

	private void targets(String p) {
		View v = screen.get().getWindow().getDecorView();
		StringBuilder s = new StringBuilder(p + " to");
		while (v != null) {
			s.append(" > ").append(v.getClass().getSimpleName()).append(v.getId() > 0 ? ":" + v.getResources().getResourceEntryName(v.getId()) : "");
			Object t = v instanceof ViewGroup ? ReflectionHelpers.getField(v, "mFirstTouchTarget") : null;
			v = t == null ? null : ReflectionHelpers.getField(t, "child");
		}
		System.out.println(s);
	}

	private void tree(View v, String in) {
		int[] at = new int[2];
		v.getLocationInWindow(at);
		String id = v.getId() > 0 ? v.getResources().getResourceEntryName(v.getId()) : "-";
		System.out.println("T " + in + v.getClass().getSimpleName() + " " + id + " " + at[0] + "," + at[1] + " " + v.getWidth() + "x" + v.getHeight() + " vis " + v.getVisibility() + " a " + v.getAlpha() + (v.isClickable() ? " click" : ""));
		if (v instanceof ViewGroup g && in.length() < 7) for (int i = 0; i < g.getChildCount(); ++i) tree(g.getChildAt(i), in + " ");
	}

	private void assertAtShader() {
		String is = state();
		assertTrue(is, sheet().isOpen());
		assertEquals(is, 0, view(R.id.shader_sheet).getTop());
		assertEquals(is, 0, page().scrolled());
		assertFalse(is, page().isAtList());
		assertTrue(is, view(R.id.sheet_name).isShown());
		assertFalse(is, view(R.id.shader_bar).isShown());
		assertEquals(is, page().getRoom() + dp(8), at(R.id.sheet_name)[1], 1);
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
				dp(48), view(R.id.shader_sheet).getTop(), dp(24) + 1);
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
		WindowInsets made = bars(dp(24), dp(bottom), dp(keyboard));
		View content = screen.get().findViewById(android.R.id.content);
		content.setOnApplyWindowInsetsListener((v, insets) -> made);
		content.dispatchApplyWindowInsets(made);
	}

	private static WindowInsets bars(int top, int bottom, int keyboard) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
			var bars = new android.graphics.Rect(0, top, 0, bottom);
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
				.setInsets(navigation, Insets.of(0, 0, 0, bottom))
				.setInsetsIgnoringVisibility(status,
						Insets.of(0, top, 0, 0))
				.setInsetsIgnoringVisibility(navigation,
						Insets.of(0, 0, 0, bottom))
				.setInsets(WindowInsets.Type.ime(),
						Insets.of(0, 0, 0, keyboard))
				.setVisible(WindowInsets.Type.ime(), keyboard > 0)
				.build();
	}

	// A finger from one height to another; one that throws lifts at speed.
	private void swipe(float from, float to, int steps, boolean throwsIt) {
		View root = screen.get().getWindow().getDecorView();
		long down = SystemClock.uptimeMillis();
		float x = dp(60);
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

	private static void touch(View root, long down, int action, float x,
			float y) {
		var event = MotionEvent.obtain(down, SystemClock.uptimeMillis(),
				action, x, y, 0);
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

	private FolderBrowser browser() {
		return field(field(field(screen.get(), "screen"), "drawer"),
				"browser");
	}

	private SheetPage page() {
		return view(R.id.shader_sheet) instanceof SheetPage page ? page : null;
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
		SheetPage page = screen.get().findViewById(R.id.shader_sheet)
				instanceof SheetPage upright ? upright : null;
		View found = page != null ? page.find(id) : null;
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
			Screens.finish(ReflectionHelpers.getField(field(field(
					screen.get(), "screen"), "drawer"), "listings"));
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(60));
			if (page() == null) {
				// The drawer moves only as it is drawn.
				screen.get().findViewById(R.id.drawer_layout)
						.computeScroll();
			}
		}
	}
}
