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
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Site;

// Opening the search fetches Community's list where none is on the phone,
// and sends nothing that is typed.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
public class CommunitySearchTest extends DrawerOnScreen {
	private final List<URL> asked = new CopyOnWriteArrayList<>();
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

	// A drawer on my own shaders, searched.
	private void searching(boolean online) throws IOException {
		network(online);
		start();
		file("water.frag", "void main() {}\n", 1);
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
		assertEquals(List.of(), asked);
		screen.findViewById(R.id.navigation_search).performClick();
		work();
	}

	private void type(String text) {
		((TextView) screen.findViewById(R.id.navigation_search_field))
				.setText(text);
	}

	private void until(String name) {
		Screens.until("found " + name, () -> {
			work();
			return names().contains(name);
		});
	}

	@Test
	public void theListIsFetchedAndWhatIsTypedStays() throws IOException {
		searching(true);
		type("secretwordtide");
		type("tide");
		until("Low tide");
		assertFalse(asked.isEmpty());
		for (URL url : asked) {
			String sent = url.toString();
			assertTrue(sent, url.getPath().endsWith("/index.json") ||
					url.getPath().endsWith("/all.json"));
			assertTrue(sent, url.getQuery() == null);
			assertFalse(sent, sent.contains("tide"));
		}
	}

	@Test
	public void aSlowSiteHoldsNothingUpAndItsShadersComeAfter()
			throws IOException {
		held = new CountDownLatch(1);
		searching(true);
		type("water");
		until("water.frag");
		assertFalse(names().contains("Water glass"));
		held.countDown();
		until("Water glass");
		assertTrue(names().contains("water.frag"));
	}

	@Test
	public void aTagOfTheListIsFound() throws IOException {
		searching(true);
		type("seagull");
		until("Low tide");
		assertFalse(names().contains("Water glass"));
	}

	@Test
	public void withoutANetworkNothingIsAsked() throws IOException {
		searching(false);
		type("water");
		until("water.frag");
		assertEquals(List.of(), asked);
	}

	private HttpURLConnection answer(URL url) {
		asked.add(url);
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
				shader("Low tide", "a", "seagull") + "," +
				shader("Water glass", "b", "") +
				"]}"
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

	private static String shader(String name, String hash, String tag) {
		return "[\"mira/" + name + "\",\"" + name + "\",\"mira\"," +
				"\"patterns\",\"zips/x.zip\",9,\"" + hash.repeat(64) +
				"\",1,\"" + name + "\",\"main.frag\",[\"" + tag + "\"]]";
	}
}
