package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.view.View;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkCapabilities;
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

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// A screen made anew, as by a turn, is not a look (NAVIGATION 6.2.2).
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h640dp")
public class CommunityTurnTest extends DrawerOnScreen {
	// What the site lists now.
	private volatile List<String> listed = List.of("Bbb", "Ccc");
	// Where set, the list is not answered before it is counted down.
	private volatile CountDownLatch held;

	@Before
	public void online() {
		// Without it there are no shaders of other people.
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.INTERNET);
		network(true);
	}

	private static void network(boolean there) {
		ConnectivityManager manager = (ConnectivityManager) RuntimeEnvironment
				.getApplication().getSystemService(
						Context.CONNECTIVITY_SERVICE);
		NetworkCapabilities capabilities = null;
		if (there) {
			capabilities = ShadowNetworkCapabilities.newInstance();
			Shadows.shadowOf(capabilities).addCapability(
					NetworkCapabilities.NET_CAPABILITY_INTERNET);
		}
		Shadows.shadowOf(manager).setNetworkCapabilities(
				manager.getActiveNetwork(), capabilities);
	}

	@Test
	public void aLoadedListStandsThroughATurnWithoutANetwork() {
		open(Explore.COMMUNITY);
		listIsThere();
		List<String> names = names();
		String line = line();

		network(false);
		turn();
		assertEquals(names, names());
		assertEquals(line, line());
		assertNull(browser.listing().notice());

		network(true);
		turn();
		assertEquals(names, names());
		assertNull(browser.listing().notice());

		// A look decides: what is not on the phone is not listed.
		network(false);
		visit(Explore.COMMUNITY);
		assertOffline();
		// And that stands through a turn too, with the network back.
		network(true);
		turn();
		assertOffline();
	}

	@Test
	public void norIsATurnSidewaysAndBack() {
		open(Explore.COMMUNITY);
		enteredAgain();
		List<String> names = names();

		network(false);
		RuntimeEnvironment.setQualifiers("+land");
		turn();
		assertNull(browser.listing().notice());
		RuntimeEnvironment.setQualifiers("+port");
		turn();
		assertNull(browser.listing().notice());
		assertEquals(names, names());
	}

	// Last opened stands above the first level only.
	@Test
	public void aTurnBringsNoLastOpenedIntoAFolder() throws IOException {
		lastOpenedStaysAbove("+port", "+land");
	}

	@Test
	public void norDoesATurnUpright() throws IOException {
		lastOpenedStaysAbove("+land", "+port");
	}

	private void lastOpenedStaysAbove(String first, String then)
			throws IOException {
		RuntimeEnvironment.setQualifiers(first);
		open(Explore.COMMUNITY);
		openTwo();
		openDrawer();
		visit(Explore.COMMUNITY);
		enteredAgain();
		seen();
		assertEquals(0, aboveTheList());
		for (String side : new String[]{then, first}) {
			RuntimeEnvironment.setQualifiers(side);
			turn();
			seen();
			assertEquals(Explore.COMMUNITY, browser.level().path());
			assertEquals(side, 0, aboveTheList());
		}
		browser.go(Level.root(new Projects(screen).libraryKey()));
		work();
		assertTrue(aboveTheList() > 0);
		turn();
		seen();
		assertTrue(aboveTheList() > 0);
	}

	private void openTwo() throws IOException {
		// As a tap on a shader does.
		ReflectionHelpers.<BarFrame>getField(screen, "frame").shaders()
				.close();
		work();
		String key = new Projects(screen).libraryKey();
		for (String name : new String[]{"one.frag", "two.frag"}) {
			file(name, "void main() {}", 1);
			drawer.openFile(key, ProjectPath.of(name), null);
			work();
		}
	}

	// What was opened last is read, and shown.
	private void seen() {
		Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
				"READER"));
		work();
	}

	// How much stands between the path and the first row of the list.
	private int aboveTheList() {
		RecyclerView list = browser.list();
		RecyclerView.ViewHolder first = list.findViewHolderForAdapterPosition(
				SheetPage.HEADS);
		assertNotNull(first);
		return list.getLayoutManager().getDecoratedTop(first.itemView);
	}

	@Test
	@Config(qualifiers = "w411dp-h891dp")
	public void aListScrolledALittleStandsThereAfterATurn()
			throws IOException {
		List<String> many = new ArrayList<>(listed);
		for (int i = 0; i < 60; ++i) {
			many.add("Many" + i);
		}
		listed = many;
		RuntimeEnvironment.setQualifiers("+port");
		open(Explore.COMMUNITY);
		openTwo();
		openDrawer();
		visit(Explore.COMMUNITY);
		enteredAgain();
		seen();
		// Within the first heading, which is as high with any tiles.
		browser.list().scrollBy(0, 20);
		work();
		int perLine = perLine();
		String place = place();
		for (String side : new String[]{"+port", "+land", "+port"}) {
			RuntimeEnvironment.setQualifiers(side);
			turn();
			seen();
			assertEquals(side.equals("+port"), perLine == perLine());
			assertEquals(side, place, place());
		}
		// Within a line of tiles, which begins in sight with others in it.
		browser.list().scrollBy(0, 1500);
		work();
		place = place();
		turn();
		seen();
		assertEquals(place, place());
		RuntimeEnvironment.setQualifiers("+land");
		turn();
		seen();
		assertTrue(place(), place().endsWith(" at 0"));
		RuntimeEnvironment.setQualifiers("+port");
		turn();
		seen();
		assertEquals(place.replaceAll(" .*", " at 0"), place());
	}

	private int perLine() {
		return ((GridLayoutManager) browser.list().getLayoutManager())
				.getSpanCount();
	}

	// The first row in sight, and where it begins.
	private String place() {
		RecyclerView list = browser.list();
		View first = list.getChildAt(0);
		return list.getChildAdapterPosition(first) + " at " +
				list.getLayoutManager().getDecoratedTop(first);
	}

	@Test
	public void aTurnWhileTheListLoadsIsNoLook() {
		held = new CountDownLatch(1);
		open(Explore.COMMUNITY);
		Catalog catalog = catalog();
		Screens.until("the site is asked", catalog::isAsking);

		network(false);
		turn();
		held.countDown();
		listIsThere();
		assertNull(browser.listing().notice());
	}

	@Test
	public void whatCameInSinceTheLookStaysBelowThroughATurn() {
		open(Explore.COMMUNITY);
		enteredAgain();
		listed = List.of("Aaa", "Bbb", "Ccc");
		catalog().askNow();
		Screens.until("the newer list", () -> names().contains("Aaa"));
		work();
		List<String> names = names();
		assertTrue(names.toString(),
				names.lastIndexOf("Aaa") > names.lastIndexOf("Ccc"));

		turn();
		assertEquals(names, names());
	}

	@Test
	public void whatAReloadBroughtIsSaidInTheNewLanguageAfterATurn() {
		open(Explore.COMMUNITY);
		enteredAgain();
		boolean[] said = {false};
		drawer.others().reload(line -> said[0] = true);
		Screens.until("the answer", () -> said[0]);
		work();
		assertEquals(screen.getString(R.string.nav_nothing_new), line());
		String english = line();
		List<String> names = names();

		network(false);
		RuntimeEnvironment.setQualifiers("+de-rDE");
		RuntimeEnvironment.setFontScale(1.3f);
		turn();
		assertEquals(screen.getString(R.string.nav_nothing_new), line());
		assertTrue(line(), !english.equals(line()));
		// Named as the examples are in the language now, the site's stay.
		assertTrue(names().toString(), names().contains("Bbb") &&
				names().contains("Ccc"));
		assertEquals(names.size(), names().size());
	}

	@Test
	public void theExamplesStandAsBefore() {
		open(Explore.EXAMPLES);
		List<String> names = names();
		assertTrue(!names.isEmpty());

		network(false);
		turn();
		assertEquals(names, names());
		assertNull(browser.listing().notice());
	}

	@Test
	public void aStartAfterTheProcessEndedIsALook() {
		open(Explore.COMMUNITY);
		listIsThere();
		network(false);

		// A new screen with the saved state, and nothing else that was.
		Bundle state = new Bundle();
		controller.saveInstanceState(state).pause().stop().destroy();
		ActivityController<MainActivity> again =
				screens.build(MainActivity.class);
		again.setup(state);
		on(again);
		// It comes back closed: opening it is a look.
		work();
		openDrawer();
		Screens.until("the stored list", () -> catalog().isKnown() &&
				!catalog().isReading());
		work();
		assertOffline();
	}

	private void open(String place) {
		start();
		Catalog catalog = catalog();
		// The site may answer late.
		Screens.holdBack(ReflectionHelpers.getField(catalog, "threads"));
		Catalog.Opening opening = ReflectionHelpers.getField(catalog,
				"opening");
		ReflectionHelpers.setField(catalog, "opening",
				(Catalog.Opening) () -> {
					Catalog.Opened opened = opening.open();
					ReflectionHelpers.setField(opened.site(), "opener",
							(Site.Opener) this::answer);
					return opened;
				});
		openDrawer();
		visit(place);
	}

	private void visit(String place) {
		browser.visit(Level.folder(ReflectionHelpers.getField(drawer,
				"examplesKey"), place));
		work();
	}

	private void turn() {
		controller.recreate();
		on(controller);
		work();
	}

	private Catalog catalog() {
		return ReflectionHelpers.getField(drawer.others(), "catalog");
	}

	private void listIsThere() {
		Screens.until("the list", () -> !catalog().isReading() &&
				!catalog().isAsking() && names().contains("Ccc"));
		work();
	}

	// The first list of all counts as come in since the look; entered
	// again, it stands.
	private void enteredAgain() {
		listIsThere();
		visit(Explore.COMMUNITY);
		listIsThere();
	}

	private void assertOffline() {
		Notice notice = browser.listing().notice();
		assertNotNull(names().toString(), notice);
		assertEquals(Notice.Kind.OFFLINE, notice.kind());
		assertTrue(names().toString(), !names().contains("Bbb"));
	}

	private HttpURLConnection answer(URL url) {
		boolean all = url.getPath().endsWith("all.json");
		CountDownLatch wait = held;
		if (all && wait != null) {
			try {
				wait.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		}
		List<String> rows = new ArrayList<>();
		for (String name : listed) {
			rows.add("[\"mira/" + name + "\",\"" + name + "\",\"mira\"," +
					"\"patterns\",\"zips/x.zip\",9,\"" +
					String.format("%064x", name.hashCode()) + "\",1,\"" +
					name + "\",\"main.frag\"]");
		}
		byte[] bytes = (all
				? "{\"version\":1,\"fields\":[\"id\",\"folder\"," +
				"\"author\",\"subject\",\"zip\",\"bytes\",\"sha256\"," +
				"\"likes\",\"name\",\"entry\"],\"shaders\":[" +
				String.join(",", rows) + "]}"
				: "{\"version\":1,\"shaders\":" + rows.size() + "}")
				.getBytes(StandardCharsets.UTF_8);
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
