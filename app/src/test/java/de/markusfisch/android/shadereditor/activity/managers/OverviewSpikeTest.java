package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.spike.SeedReceiver;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// SPIKE 4a: the five questions of briefs/overview-spike.md. Lines that begin
// with PROBE are the numbers of the report.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xhdpi")
public class OverviewSpikeTest {
	private static final int LOOSE = 512;
	private static final int INSIDE = 300;

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() throws Exception {
		Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
			var out = new java.io.StringWriter();
			e.printStackTrace(new java.io.PrintWriter(out));
			say("UNCAUGHT " + thread.getName(), out.toString()
					.replace('\n', '|').substring(0, Math.min(1500,
							out.toString().length())));
		});
		Projects projects = new Projects(RuntimeEnvironment.getApplication());
		String[] id = {null};
		projects.openLibrary(opened -> id[0] = opened.id());
		await("the library", () -> id[0] != null);
		SeedReceiver.seed(RuntimeEnvironment.getApplication(), projects,
				id[0], LOOSE, INSIDE);
		round();
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		open("shader-007.frag");
		STATE = () -> " level " + browser().level() + " items " +
				list().getAdapter().getItemCount() + " notice " +
				browser().listing().notice() + " project " + (browser()
				.folder() == null ? "no folder" : field(browser().folder(),
				"project") + " " + field(browser().folder(), "problem")) +
				" top " + view(
				R.id.shader_sheet).getTop() + " share " + page().share() +
				" h " + page().getHeight();
	}

	// 1
	@Test
	public void theGridRecyclesAndItsPicturesStayInTheCache() {
		Set<View> made = Collections.newSetFromMap(new IdentityHashMap<>());
		for (int id : new int[]{R.id.navigation_list,
				R.id.navigation_list_next}) {
			((RecyclerView) view(id)).addOnChildAttachStateChangeListener(
					new RecyclerView.OnChildAttachStateChangeListener() {
				@Override
				public void onChildViewAttachedToWindow(View child) {
					made.add(child);
				}

				@Override
				public void onChildViewDetachedFromWindow(View child) {
				}
			});
		}
		say("closed, rows laid out", list().getChildCount());
		view(R.id.bar_names).performClick();
		settle();
		say("open at the shader, rows laid out", list().getChildCount());
		assertEquals(0, view(R.id.shader_sheet).getTop());
		shaders();
		assertTrue("listed" + STATE.get(), page().share() == 1);
		walk(made, "512 loose");
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		await("the folder", () -> list().getAdapter().getItemCount()
				>= 200);
		walk(made, "300 in a folder");
	}

	private void walk(Set<View> made, String what) {
		await("listed", () -> list().getAdapter().getItemCount() >
				200);
		// The list shows 200 and then Show more, here at once.
		for (int i = 0; i < 4; ++i) {
			browser().folder().more(browser().level());
			settle();
		}
		int most = 0;
		long heap = 0;
		int steps = 0;
		while (list().canScrollVertically(1) && steps++ < 400) {
			int before = first();
			int top = list().getChildAt(0).getTop();
			list().scrollBy(0, list().getHeight() / 2);
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			most = Math.max(most, list().getChildCount());
			if (steps % 5 == 0) {
				settle();
				heap = Math.max(heap, pictures(made));
			}
			if (before == first() && top == list().getChildAt(0).getTop()) {
				break;
			}
		}
		say(what + ": rows in the list",
				list().getAdapter().getItemCount());
		say(what + ": steps of half a screen", steps);
		say(what + ": most rows laid out at once", most);
		long packed = 0;
		java.util.Map<String, byte[]> kept = field(browser().folder(),
				"pictures");
		for (byte[] one : kept.values()) {
			packed += one.length;
		}
		say(what + ": packed pictures of the level, " + kept.size() +
				", KB", packed / 1024);
		say(what + ": views ever made", made.size());
		say(what + ": pictures held, KB", heap / 1024);
		assertTrue(most < 40);
		assertTrue(made.size() < 120);
		assertTrue("heap " + heap, heap < 14 << 20);
		// The last row stands over the bar, no emptiness below it.
		RecyclerView.LayoutManager all = list().getLayoutManager();
		View last = all.findViewByPosition(
				list().getAdapter().getItemCount() - 2);
		assertEquals(view(R.id.shader_bar).getHeight(),
				list().getHeight() - last.getBottom(), 60);
	}

	// 2
	@Test
	public void scrollingLaysNothingOut() throws Exception {
		listed();
		view(R.id.bar_names).performClick();
		settle();
		listed();
		List<String> laid = new ArrayList<>();
		for (int id : new int[]{R.id.shader_sheet, R.id.sheet_page,
				R.id.navigation_lists, R.id.shader_bar, R.id.page_top,
				R.id.sheet_signs, R.id.navigation_list, R.id.sheet_rest}) {
			view(id).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or,
					ob) -> laid.add(v.getResources()
					.getResourceEntryName(id)));
		}
		// A folder read again tells the whole list anew, which lays it out.
		int[] told = {0};
		list().getAdapter().registerAdapterDataObserver(
				new RecyclerView.AdapterDataObserver() {
					@Override
					public void onChanged() {
						++told[0];
					}
				});
		int rest = rest();
		int frames = 0;
		for (int i = 0; i < 60; ++i, ++frames) {
			// On to the list and into it.
			list().scrollBy(0, rest / 20);
			assertFalse("frame " + i, view(R.id.shader_sheet)
					.isLayoutRequested());
			Shadows.shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofMillis(1));
		}
		say("frames scrolled", frames);
		say("layouts in them", laid.size() + " " + laid);
		say("times the list was told anew in them", told[0]);
		if (told[0] == 0) {
			assertEquals(List.of(), laid);
		}
		// What our own code allocates for a frame, of 20,000.
		page().toShader(false);
		settle();
		list().scrollBy(0, rest / 2);
		SheetPath path = field(sheet(), "path");
		// Hidden by Android's classes, not by the machine.
		Object threads = Class.forName(
				"java.lang.management.ManagementFactory")
				.getMethod("getThreadMXBean").invoke(null);
		var allocated = Class.forName("com.sun.management.ThreadMXBean")
				.getMethod("getThreadAllocatedBytes", long.class);
		long me = Thread.currentThread().getId();
		for (int i = 0; i < 20000; ++i) {
			path.scrolled();
		}
		long before = (long) allocated.invoke(threads, me);
		for (int i = 0; i < 20000; ++i) {
			path.scrolled();
		}
		say("bytes allocated a frame by SheetPath.scrolled",
				((long) allocated.invoke(threads, me) - before) / 20000);
	}

	// 3
	@Test
	public void theListIsARestPoint() {
		view(R.id.bar_names).performClick();
		settle();
		int rest = rest();
		say("from the shader to the list, px", rest);
		// A throw from the shader ends at the list, though strong.
		swipe(1700, 1300, 4, true);
		assertAt(rest, "thrown up from the shader");
		// Deep into it, and thrown back: at its beginning, more than once.
		for (int i = 0; i < 3; ++i) {
			swipe(1500, 500, 4, true);
		}
		assertTrue("deep", page().scrolled() > rest);
		int throwsUp = 0;
		while (page().scrolled() > rest && throwsUp++ < 20) {
			swipe(500, 1500, 3, true);
			assertTrue("never past", page().scrolled() >= rest);
		}
		say("throws back to the list's beginning", throwsUp);
		assertAt(rest, "thrown down in the list");
		assertEquals(0, view(R.id.shader_sheet).getTop());
		// A finger that pulls on ends there as well.
		list().scrollBy(0, 200);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		swipe(500, 1300, 12, false);
		assertAt(rest, "pulled within one touch");
		// The next pull leads to the shader, the one after to the code.
		swipe(500, 1300, 12, true);
		assertAt(0, "pulled once more");
		assertTrue(sheet().isOpen());
		// Between the two it goes to the nearer one.
		swipe(1700, 1700 - rest / 5, 12, false);
		assertAt(0, "a small move goes back");
		swipe(1700, 1700 - rest * 4 / 5, 12, false);
		assertAt(rest, "a large one goes on");
		swipe(500, 1300, 12, true);
		assertAt(0, "back at the shader");
		int room = page().getRoom();
		swipe(room + 30, room + 630, 6, true);
		assertFalse("closed, room " + room + STATE.get() + BottomSheetBehavior.from(
				view(R.id.shader_sheet)).getState(), sheet().isOpen());
	}

	// 3, with the two lists
	@Test
	public void foldersSlideAndTheSheetStays() {
		shaders();
		await("listed", () -> list().getAdapter().getItemCount() >
				200);
		String key = browser().level().key();
		int rest = rest();
		RecyclerView root = list();
		browser().go(Level.folder(key, "Many"));
		// In the middle of the slide a finger pulls, and pulls again.
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(80));
		assertTrue(root != list());
		say("on the way, lists that nest", nesting());
		swipe(900, 1400, 6, false);
		say("sheet after a pull amid the slide, top",
				view(R.id.shader_sheet).getTop());
		assertTrue(sheet().isOpen());
		assertEquals(0, view(R.id.shader_sheet).getTop());
		settle();
		assertEquals(View.GONE, root.getVisibility());
		await("the folder", () -> list().getAdapter().getItemCount()
				>= 200);
		page().toList(true);
		settle();
		assertAt(rest(), "a folder begins at the list");
		// The shader is above the folder too, with its name.
		swipe(500, 1300, 12, true);
		assertAt(0, "from a folder to the shader");
		assertTrue(view(R.id.sheet_name).isShown());
		view(R.id.bar_shaders).performClick();
		settle();
		assertAt(rest(), "Shaders goes to the list");
		back();
		assertTrue(sheet().isOpen());
		assertTrue(browser().isTop());
		assertEquals(1f, page().share(), 0);
		back();
		assertFalse(sheet().isOpen());
		assertFalse(screen.get().isFinishing());
		assertTrue(rest > 0);
	}

	private void listed() {
		await("read", () -> list().getAdapter().getItemCount() > 200 &&
				browser().listing().notice() == null);
		settle();
	}

	private int nesting() {
		int nests = 0;
		for (int id : new int[]{R.id.navigation_list,
				R.id.navigation_list_next}) {
			nests += view(id).isNestedScrollingEnabled() ? 1 : 0;
		}
		return nests;
	}

	// 4
	@Test
	public void shadersOpensTheListWhereItWasLeft() {
		listed();
		int closed = view(R.id.shader_sheet).getTop();
		shaders();
		assertAt(rest(), "first at its beginning");
		for (int i = 0; i < 4; ++i) {
			list().scrollBy(0, 1000);
			settle();
		}
		int row = first();
		int top = list().getLayoutManager().findViewByPosition(row).getTop();
		assertTrue(row + STATE.get(), row > 5);
		assertTrue(view(R.id.bar_code).isShown());
		int[] at = new int[2];
		view(R.id.shader_bar).getLocationInWindow(at);
		say("bar in the list, y (closed " + closed + ")", at[1]);
		assertEquals(closed, at[1]);
		view(R.id.bar_code).performClick();
		settle();
		assertFalse(sheet().isOpen());
		assertEquals(closed, view(R.id.shader_sheet).getTop());
		view(R.id.shader_bar).getLocationInWindow(at);
		assertEquals(closed, at[1]);
		say("rows laid out once closed", list().getChildCount());
		shaders();
		assertEquals(row, first());
		assertEquals(top, list().getLayoutManager().findViewByPosition(row)
				.getTop());
		// The name brings the shader back large, from deep in the list.
		view(R.id.bar_names).performClick();
		settle();
		assertAt(0, "a tap on the name");
		assertTrue(sheet().isOpen());
	}

	// 5
	@Test
	public void theShaderRestsWhileItIsCovered() throws Exception {
		assertFalse(unseen());
		view(R.id.bar_names).performClick();
		settle();
		assertFalse(unseen());
		list().scrollBy(0, rest() - 1);
		assertFalse("one pixel before", unseen());
		list().scrollBy(0, 1);
		assertTrue("at the list", unseen());
		settle();
		// Nothing else lets it through: the page fills the window, opaque.
		View window = (View) view(R.id.shader_sheet).getParent();
		assertEquals(window.getHeight(), page().getHeight());
		if (Build.VERSION.SDK_INT < 26) {
			return; // Robolectric draws no pixels before API 26.
		}
		Bitmap seen = Bitmap.createBitmap(window.getWidth(),
				window.getHeight(), Bitmap.Config.ARGB_8888);
		view(R.id.shader_sheet).draw(new Canvas(seen));
		int clear = 0;
		for (int y = 0; y < seen.getHeight(); y += 3) {
			for (int x = 0; x < seen.getWidth(); x += 7) {
				if (seen.getPixel(x, y) >>> 24 != 255) {
					clear++;
				}
			}
		}
		say("points the shader is seen through at the list", clear);
		assertEquals(0, clear);
		swipe(500, 1300, 12, true);
		assertFalse("back at the shader", unseen());
		shaders();
		assertTrue(unseen());
		view(R.id.bar_code).performClick();
		assertFalse("as it closes", unseen());
		settle();
		assertFalse(unseen());
	}

	// What it looks like, as pictures: $SPIKE_FILM is the folder.
	@Test
	public void film() throws Exception {
		String folder = System.getenv("SPIKE_FILM");
		if (folder == null || Build.VERSION.SDK_INT < 35) {
			return;
		}
		new File(folder).mkdirs();
		frame(folder, "0-closed");
		view(R.id.bar_names).performClick();
		settle();
		frame(folder, "1-shader");
		int rest = rest();
		for (int i = 1; i < 4; ++i) {
			list().scrollBy(0, rest / 4);
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			frame(folder, "2-way-" + i);
		}
		page().toList(true);
		settle();
		frame(folder, "3-list");
		list().scrollBy(0, 1400);
		settle();
		frame(folder, "4-deep");
		browser().go(Level.folder(browser().level().key(), "Many"));
		settle();
		settle();
		frame(folder, "5-folder");
		assertTrue(page().goUp());
		settle();
		page().toShader(false);
		settle();
		filmed = folder + "/film";
		new File(filmed).mkdirs();
		roll(20);
		swipe(1560, 1100, 12, true);
		roll(15);
		swipe(1400, 500, 8, true);
		browser().go(Level.folder(browser().level().key(), "Many"));
		roll(40);
		assertTrue(page().goUp());
		roll(40);
		view(R.id.bar_code).performClick();
		roll(35);
		filmed = null;
	}

	private void frame(String folder, String name) throws Exception {
		View window = view(R.id.main_coordinator);
		Bitmap seen = Bitmap.createBitmap(window.getWidth(),
				window.getHeight(), Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(seen);
		canvas.drawColor(0xff335577);
		window.draw(canvas);
		try (var out = new FileOutputStream(new File(folder,
				name + ".png"))) {
			seen.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
	}

	// As Screens.until, but a fault is told sooner.
	private static void await(String what,
			java.util.function.BooleanSupplier done) {
		long end = System.nanoTime() + 15_000_000_000L;
		while (!done.getAsBoolean()) {
			if (System.nanoTime() >= end) {
				Thread.getAllStackTraces().forEach((thread, at) -> {
					if (at.length > 4 && java.util.Arrays.toString(at)
							.contains("shadereditor")) {
						say("STACK " + thread.getName(),
								java.util.Arrays.asList(at).subList(0,
										Math.min(28, at.length)));
					}
				});
			}
			assertTrue("in time: " + what + STATE.get(), System.nanoTime() <
					end);
			round();
			Thread.yield();
		}
	}

	private static java.util.function.Supplier<String> STATE = () -> "";

	private static void say(String what, Object number) {
		System.out.println("PROBE api" + Build.VERSION.SDK_INT + " " + what +
				": " + number);
	}

	private void assertAt(int at, String what) {
		assertEquals(what + STATE.get(), at, page().scrolled(), 1);
	}

	private boolean unseen() {
		return field(view(R.id.preview), "unseen");
	}

	private int rest() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				ReflectionHelpers.getField(page(), "side"), "first"),
				"height");
	}

	private int first() {
		return ((GridLayoutManager) list().getLayoutManager())
				.findFirstVisibleItemPosition();
	}

	// The bytes of every picture the cache or a row that was made reaches.
	private long pictures(Set<View> made) {
		Set<Bitmap> all = Collections.newSetFromMap(new IdentityHashMap<>());
		LruCache<?, Bitmap> cache = field(browser(), "bitmaps");
		all.addAll(cache.snapshot().values());
		for (View row : made) {
			ImageView picture = row.findViewById(R.id.navigation_picture);
			if (picture != null && picture.getDrawable() instanceof
					BitmapDrawable drawn && drawn.getBitmap() != null) {
				all.add(drawn.getBitmap());
			}
		}
		long bytes = 0;
		for (Bitmap one : all) {
			bytes += one.getByteCount();
		}
		return bytes;
	}

	private void shaders() {
		view(R.id.bar_shaders).performClick();
		settle();
	}

	private void back() {
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
	}

	// A finger from one height to another; one that throws lifts at speed.
	private void swipe(float from, float to, int steps, boolean throwsIt) {
		View root = screen.get().getWindow().getDecorView();
		long down = SystemClock.uptimeMillis();
		float x = root.getWidth() / 2f;
		touch(root, down, MotionEvent.ACTION_DOWN, x, from);
		for (int i = 1; i <= steps; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
			touch(root, down, MotionEvent.ACTION_MOVE, x,
					from + (to - from) * i / steps);
			shoot();
		}
		for (int i = 0; !throwsIt && i < 12; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
			touch(root, down, MotionEvent.ACTION_MOVE, x, to);
		}
		touch(root, down, MotionEvent.ACTION_UP, x, to);
		for (int i = 0; i < 200; ++i) {
			if (i < 40) {
				shoot();
			}
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
		}
	}

	// Set only while a film is taken.
	private String filmed;
	private int shot;

	private void shoot() {
		if (filmed != null) {
			try {
				frame(filmed, String.format(java.util.Locale.ROOT, "%04d",
						shot++));
			} catch (Exception e) {
				throw new AssertionError(e);
			}
		}
	}

	private void roll(int frames) {
		for (int i = 0; i < frames; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
			shoot();
		}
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
		files.open(files.key(), path, false);
		await("the file opened", () ->
				path.equals(files.file().getPath()));
		settle();
	}

	private RecyclerView list() {
		return browser().list();
	}

	private FolderBrowser browser() {
		return field(field(field(screen.get(), "screen"), "drawer"),
				"browser");
	}

	private SheetPage page() {
		return screen.get().findViewById(R.id.sheet_page);
	}

	private ShaderSheet sheet() {
		return field(field(screen.get(), "frame"), "sheet");
	}

	private View view(int id) {
		return screen.get().findViewById(id);
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	private static void settle() {
		for (int i = 0; i < 12; ++i) {
			round();
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(60));
		}
	}

	private static void round() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		try {
			ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
					"QUEUE").submit(() -> {
			}).get();
		} catch (Exception e) {
			throw new AssertionError(e);
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}
}
