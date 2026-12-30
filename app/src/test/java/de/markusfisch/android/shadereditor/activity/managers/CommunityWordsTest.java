package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.WordLine;

// The words of Community's list, over it and in the empty search.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
public class CommunityWordsTest extends DrawerOnScreen {
	// Where set, the list is not answered before it is counted down.
	private volatile CountDownLatch held;

	@Before
	public void allowed() {
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.INTERNET);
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

	// What the site lists, by name, author and tags.
	private final List<String> listed = new CopyOnWriteArrayList<>();

	private void site(boolean online) {
		network(online);
		start();
		Catalog catalog = ReflectionHelpers.getField(drawer.others(),
				"catalog");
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
	}

	private void community(String below) {
		drawer.showExamples();
		Screens.until("Explore", () -> {
			work();
			return browser.level().key() != null;
		});
		browser.visit(Level.folder(browser.level().key(),
				Explore.COMMUNITY + below));
		work();
	}

	private void untilWords() {
		Screens.until("the words", () -> {
			work();
			return !words().isEmpty();
		});
	}

	private List<String> words() {
		List<String> words = new ArrayList<>();
		if (!rows().isEmpty() && WordLine.isLine(rows().get(0))) {
			for (Row row : rows().get(0).picture().inside().shown()) {
				words.add(row.name());
			}
		}
		return words;
	}

	private void twelve() {
		for (int i = 0; i < 12; ++i) {
			listed.add(shader("Shader" + i, i % 2 == 0 ? "mira" : "noa", i,
					i < 6 ? "\"water\"" : i < 9 ? "\"night\"" : ""));
		}
	}

	@Test
	public void communityHasTheSameLine() {
		twelve();
		site(true);
		community("");
		untilWords();
		assertEquals(List.of("water", "night"), words());

		browser.go(browser.level().enter("#water"));
		work();
		assertTrue(names().contains("Shader0"));
		assertFalse(names().contains("Shader11"));
		assertTrue(browser.goUp());
		work();
		assertTrue(names().contains("Shader11"));
		assertEquals(List.of("water", "night"), words());
	}

	@Test
	public void shadersWithoutTagsHaveNoLine() {
		for (int i = 0; i < 12; ++i) {
			listed.add(shader("Shader" + i, "mira", i, ""));
		}
		site(true);
		community("");
		Screens.until("the shaders", () -> {
			work();
			return names().contains("Shader11");
		});
		assertTrue(words().isEmpty());
	}

	// A place put back before the list came does not say that it is empty.
	@Test
	public void aWordWaitsForTheList() {
		twelve();
		held = new CountDownLatch(1);
		site(true);
		community("/#water");
		assertFalse(headings().contains("0 shaders"));
		held.countDown();
		Screens.until("the shaders", () -> {
			work();
			return names().contains("Shader0");
		});
		assertFalse(names().contains("Shader11"));
	}

	@Test
	public void aWordWhoseLastShaderIsGoneSaysSoAndLeadsBack() {
		twelve();
		site(true);
		community("/#gone");
		Screens.until("the list", () -> {
			work();
			return headings().contains("0 shaders");
		});
		assertTrue(rows().isEmpty());
		assertTrue(browser.goUp());
		untilWords();
	}

	@Test
	public void aWordWithoutANetworkSaysThatThereIsNone() {
		site(false);
		community("/#water");
		// The catalog reads on threads of its own, which work() leaves be.
		Catalog catalog = ReflectionHelpers.getField(drawer.others(),
				"catalog");
		Screens.until("the list read", () -> {
			work();
			return !catalog.isReading();
		});
		assertTrue(rows().isEmpty());
		assertFalse(headings().contains("0 shaders"));
		assertTrue(browser.goUp());
	}

	private List<String> headings() {
		List<String> headings = new ArrayList<>();
		for (Listing.Section section : browser.listing().sections()) {
			headings.add(section.heading());
		}
		return headings;
	}

	@Test
	public void theEmptySearchHasTheirWordsAlsoAfterTyping() {
		for (int i = 0; i < 12; ++i) {
			listed.add(shader("Shader" + i, i % 2 == 0 ? "mira" : "noa", i,
					"\"seagull\""));
		}
		site(true);
		TextView field = screen.findViewById(R.id.navigation_search_field);
		screen.findViewById(R.id.navigation_search).performClick();
		Screens.until("their word", () -> {
			work();
			return words().contains("seagull");
		});
		List<String> all = words();
		field.setText("Shader1");
		Screens.until("found", () -> {
			work();
			return names().contains("Shader11");
		});
		field.setText("");
		untilWords();
		assertEquals(all, words());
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
		byte[] bytes = (all
				? "{\"version\":1,\"fields\":[\"id\",\"folder\"," +
				"\"author\",\"subject\",\"zip\",\"bytes\",\"sha256\"," +
				"\"likes\",\"name\",\"entry\",\"tags\"],\"shaders\":[" +
				String.join(",", listed) + "]}"
				: "{\"version\":1,\"shaders\":2}")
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

	private static String shader(String name, String author, int number,
			String tags) {
		return "[\"" + author + "/" + name + "\",\"" + name + "\",\"" +
				author + "\",\"patterns\",\"zips/x.zip\",9,\"" +
				String.format(Locale.ROOT, "%064x", number) + "\",1,\"" +
				name + "\",\"main.frag\",[" + tags + "]]";
	}
}
