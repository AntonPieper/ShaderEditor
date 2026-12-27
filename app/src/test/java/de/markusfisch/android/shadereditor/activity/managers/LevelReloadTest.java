package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.widget.ListView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.Level;

// "Reload" in the menu of the level.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h640dp")
public class LevelReloadTest extends DrawerOnScreen {
	private static final String TEXT = "void main() {}\n";

	@Before
	public void online() {
		// Without it there are no shaders of other people.
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.INTERNET);
	}

	private void gitFolder() throws IOException {
		start();
		file("Sketch/.git/HEAD", "ref: refs/heads/main\n", 1);
		file("Sketch/a.frag", TEXT, 1);
		enter("Sketch");
		assertEquals(List.of("a.frag"), shaders());
	}

	private List<String> shaders() {
		List<String> shaders = new ArrayList<>(names());
		shaders.removeIf(name -> !name.endsWith(".frag"));
		return shaders;
	}

	private boolean isReloading() {
		return screen.findViewById(R.id.page_reloading).isShown();
	}

	// The list of the menu of the level, opened.
	private ListView menu() {
		View button = screen.findViewById(R.id.navigation_menu);
		assertEquals(View.VISIBLE, button.getVisibility());
		button.performClick();
		Shadows.shadowOf(screen.getMainLooper()).idle();
		return list(Shadows.shadowOf((Application) screen
				.getApplicationContext()).getLatestPopupWindow()
				.getContentView());
	}

	private static ListView list(View in) {
		if (in instanceof ListView list) {
			return list;
		}
		ViewGroup group = (ViewGroup) in;
		for (int i = 0; i < group.getChildCount(); ++i) {
			ListView list = group.getChildAt(i) instanceof ViewGroup
					? list(group.getChildAt(i))
					: null;
			if (list != null) {
				return list;
			}
		}
		return null;
	}

	private static int at(ListView menu, String title) {
		for (int i = 0; i < menu.getAdapter().getCount(); ++i) {
			if (title.contentEquals(((MenuItem) menu.getAdapter()
					.getItem(i)).getTitle())) {
				return i;
			}
		}
		return -1;
	}

	private void reload() {
		ListView menu = menu();
		int at = at(menu, "Reload");
		assertTrue("no Reload", at >= 0);
		menu.performItemClick(null, at, at);
	}

	// Open has no button on the page: its entries stand here, together.
	// TalkBack goes to the code by itself, which has the input focus.
	@Test
	public void aMenuClosedWithoutAChoiceHasAScreenReaderAtItsButton()
			throws IOException {
		start();
		openDrawer();
		var manager = Shadows.shadowOf(screen.getSystemService(
				AccessibilityManager.class));
		manager.setEnabled(true);
		manager.setTouchExplorationEnabled(true);
		menu();
		Shadows.shadowOf((Application) screen.getApplicationContext())
				.getLatestPopupWindow().dismiss();
		// As Android gives the window its focus back.
		ReflectionHelpers.callInstanceMethod(
				screen.findViewById(R.id.navigation_menu).getViewTreeObserver(),
				"dispatchOnWindowFocusChange",
				ReflectionHelpers.ClassParameter.from(boolean.class, true));
		Shadows.shadowOf(screen.getMainLooper()).idle();
		assertTrue(screen.findViewById(R.id.navigation_menu)
				.isAccessibilityFocused());
	}

	@Test
	public void opensWhatLiesElsewhere() throws IOException {
		gitFolder();
		ListView menu = menu();
		int at = at(menu, "Open folder\u2026");
		assertTrue(at >= 0);
		assertEquals(at + 1, at(menu, "Open file\u2026"));
		assertEquals(at + 2, at(menu, "Import a zip\u2026"));
		assertTrue(at(menu, "Reload") > at + 2);
		menu.performItemClick(null, at, at);
		assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, Shadows.shadowOf(
				screen).getNextStartedActivityForResult().intent
				.getAction());
		assertFalse(isReloading());
	}

	@Test
	public void readsAGitFolderAgainTwiceInARow() throws IOException {
		gitFolder();
		file("Sketch/b.frag", TEXT, 1);
		reload();
		work();
		assertEquals(List.of("a.frag", "b.frag"), shaders());
		assertFalse(isReloading());

		file("Sketch/c.frag", TEXT, 1);
		reload();
		work();
		assertEquals(List.of("a.frag", "b.frag", "c.frag"), shaders());
	}

	@Test
	public void readsAgainWhileAReadStillRuns()
			throws IOException, InterruptedException {
		gitFolder();
		CountDownLatch held = new CountDownLatch(1);
		ReflectionHelpers.<ExecutorService>getField(drawer, "listings")
				.execute(() -> await(held));
		reload();
		file("Sketch/b.frag", TEXT, 1);
		reload();
		held.countDown();
		work();
		assertEquals(List.of("a.frag", "b.frag"), shaders());
		assertFalse(isReloading());
	}

	@Test
	public void isNotOnTheLevelsOfTheExamples() {
		start();
		String examples = ReflectionHelpers.getField(drawer, "examplesKey");
		for (Level level : List.of(
				Level.folder(examples, Explore.EXAMPLES),
				Level.folder(examples, Explore.EXAMPLES + "/" +
						Explore.SUBJECTS.get(0)))) {
			browser.go(level);
			work();
			ListView menu = menu();
			assertEquals(level.name(), -1, at(menu, "Reload"));
			assertTrue(level.name(), at(menu, "Settings") >= 0);
		}
	}

	@Test
	public void asksTheSiteInCommunityAndSaysWhatItBrought()
			throws InterruptedException {
		start();
		AtomicInteger asked = new AtomicInteger();
		CountDownLatch held = new CountDownLatch(1);
		Catalog catalog = answerInTheTest(url -> {
			asked.incrementAndGet();
			if (url.getPath().endsWith("all.json")) {
				await(held);
			}
			return answer(url);
		});
		openDrawer();
		AccessibilityManager talkBack = (AccessibilityManager) screen
				.getSystemService(Context.ACCESSIBILITY_SERVICE);
		Shadows.shadowOf(talkBack).setEnabled(true);
		browser.go(Level.folder(ReflectionHelpers.getField(drawer,
				"examplesKey"), Explore.COMMUNITY));
		Shadows.shadowOf(screen.getMainLooper()).idle();

		// The second while the first is still asking.
		reload();
		assertTrue(isReloading());
		reload();
		held.countDown();
		Screens.until("the answer", () -> !isReloading());

		// With a list that stands, the next says what came.
		catalog.look(false);
		Screens.until("the list stands", () -> !catalog.isReading() &&
				!catalog.isAsking());
		int before = asked.get();
		reload();
		Screens.until("the answer", () -> !isReloading());
		assertTrue(said().contains("Nothing new"));
		assertTrue(asked.get() > before);
	}

	private List<String> said() {
		AccessibilityManager talkBack = (AccessibilityManager) screen
				.getSystemService(Context.ACCESSIBILITY_SERVICE);
		List<String> said = new ArrayList<>();
		for (AccessibilityEvent event : Shadows.shadowOf(talkBack)
				.getSentAccessibilityEvents()) {
			if (event.getEventType() == AccessibilityEvent.TYPE_ANNOUNCEMENT) {
				for (CharSequence text : event.getText()) {
					said.add(text.toString());
				}
			}
		}
		return said;
	}

	// The catalog of the screen, asking opener instead of the network.
	private Catalog answerInTheTest(Site.Opener opener) {
		Catalog catalog = ReflectionHelpers.getField(drawer.others(),
				"catalog");
		assertNull(ReflectionHelpers.getField(catalog, "opened"));
		Catalog.Opening opening = ReflectionHelpers.getField(catalog,
				"opening");
		ReflectionHelpers.setField(catalog, "opening",
				(Catalog.Opening) () -> {
					Catalog.Opened opened = opening.open();
					ReflectionHelpers.setField(opened.site(), "opener",
							opener);
					return opened;
				});
		return catalog;
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	private static HttpURLConnection answer(URL url) {
		String body = url.getPath().endsWith("all.json")
				? "{\"version\":1,\"fields\":[\"id\",\"folder\",\"author\"," +
				"\"subject\",\"zip\",\"bytes\",\"sha256\",\"likes\"," +
				"\"name\",\"entry\"],\"shaders\":[]}"
				: "{\"version\":1,\"shaders\":0}";
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		return new HttpURLConnection(url) {
			@Override
			public int getResponseCode() {
				return HTTP_OK;
			}

			@Override
			public int getContentLength() {
				return bytes.length;
			}

			@Override
			public InputStream getInputStream() {
				return new ByteArrayInputStream(bytes);
			}

			@Override
			public void connect() {
			}

			@Override
			public void disconnect() {
			}

			@Override
			public boolean usingProxy() {
				return false;
			}
		};
	}
}
