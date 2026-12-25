package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.app.Application;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Looper;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetwork;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.project.Projects;

// Pictures that could not be had while offline come by themselves when a
// network is back, and nothing listens once nobody waits for one.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class CommunityPicturesTest {
	private static final String URL = "https://a.test/picture.png";
	private static final String OTHER = "https://a.test/other.png";

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final Application app = RuntimeEnvironment.getApplication();
	private CommunityPictures pictures;
	private Site site;
	private ExecutorService threads;
	private boolean online;
	private int status = HttpURLConnection.HTTP_OK;
	private int requests;
	private final List<String> ready = new ArrayList<>();
	private final Runnable row = () -> ready.add(URL);

	@Before
	public void start() throws Exception {
		CommunityHold hold = new CommunityHold();
		hold.catalog(app, new Projects(app));
		pictures = hold.pictures;
		threads = ReflectionHelpers.getField(hold, "few");
		var png = new ByteArrayOutputStream();
		Bitmap.createBitmap(4, 6, Bitmap.Config.ARGB_8888)
				.compress(Bitmap.CompressFormat.PNG, 100, png);
		Site.Opener opener = url -> {
			++requests;
			if (!online) {
				throw new IOException("offline");
			}
			return answer(url, status, png.toByteArray());
		};
		Executor now = Runnable::run;
		site = ReflectionHelpers.callConstructor(Site.class,
				ClassParameter.from(URI.class, URI.create("https://a.test/")),
				ClassParameter.from(Shelf.class, new Shelf(folder.newFolder(),
						folder.newFolder(), 1 << 20,
						System::currentTimeMillis)),
				ClassParameter.from(Executor.class, now),
				ClassParameter.from(Site.Opener.class, opener));
	}

	private static HttpURLConnection answer(URL url, int status,
			byte[] body) {
		return new HttpURLConnection(url) {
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

			@Override
			public int getResponseCode() {
				return status;
			}

			@Override
			public InputStream getInputStream() {
				return new ByteArrayInputStream(body);
			}
		};
	}

	private void want() {
		pictures.want(site, URL, 4, true, row);
		idle();
	}

	// What was asked for on the threads of the pictures is done, and said.
	private void idle() {
		Screens.finish(threads);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private List<ConnectivityManager.NetworkCallback> listening() {
		return new ArrayList<>(Shadows.shadowOf(app.getSystemService(
				ConnectivityManager.class)).getNetworkCallbacks());
	}

	private void networkReturns() {
		Network network = ShadowNetwork.newInstance(1);
		for (ConnectivityManager.NetworkCallback callback : listening()) {
			callback.onAvailable(network);
		}
		// Said on the main thread, then asked for on the others.
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		idle();
	}

	@Test
	public void itLoadsWhenTheNetworkReturns() {
		want();
		assertNull(pictures.get(URL));
		assertEquals(1, requests);
		assertEquals(1, listening().size());
		online = true;
		networkReturns();
		until("the picture", () -> pictures.get(URL) != null);
		assertEquals(List.of(URL), ready);
		assertEquals(0, listening().size());
	}

	@Test
	public void oneThatFailsAgainIsAskedOncePerReturn() {
		want();
		var first = listening();
		networkReturns();
		assertEquals(2, requests);
		assertEquals("listening anew would ask at once, over and over", first,
				listening());
	}

	@Test
	public void nothingListensWhileNobodySeesOrWaits() {
		want();
		pictures.shown(false);
		assertEquals(0, listening().size());
		pictures.shown(true);
		assertEquals(1, listening().size());
		pictures.unwant(URL);
		idle();
		assertEquals(0, listening().size());
		want();
		pictures.forget();
		assertEquals(0, listening().size());
		assertEquals(2, requests);
	}

	@Test
	public void whatFailsAfterItsScreenIsGoneIsNotWaitedFor() {
		pictures.want(site, URL, 4, true, row);
		pictures.forget();
		idle();
		assertEquals(0, listening().size());
	}

	@Test
	public void aFileTheSiteHasNotIsNotAskedAgain() {
		online = true;
		status = HttpURLConnection.HTTP_NOT_FOUND;
		want();
		assertEquals(0, listening().size());
	}

	@Test
	public void aSiteThatFailsIsAskedAgain() {
		online = true;
		status = HttpURLConnection.HTTP_UNAVAILABLE;
		want();
		assertEquals(1, listening().size());
	}

	// As after the sign-in page of a network that was there before.
	@Test
	public void itAsksAgainOnceTheNetworkIsValidated() {
		want();
		Network network = ShadowNetwork.newInstance(1);
		NetworkCapabilities capabilities =
				ShadowNetworkCapabilities.newInstance();
		for (var callback : listening()) {
			callback.onCapabilitiesChanged(network, capabilities);
		}
		idle();
		assertEquals(1, requests);
		Shadows.shadowOf(capabilities).addCapability(
				NetworkCapabilities.NET_CAPABILITY_VALIDATED);
		for (var callback : listening()) {
			callback.onCapabilitiesChanged(network, capabilities);
		}
		idle();
		idle();
		assertEquals(2, requests);
	}

	@Test
	public void whatOnlyTheStorageWasAskedForWaitsForNoNetwork() {
		pictures.want(site, URL, 4, false, row);
		idle();
		assertEquals(0, listening().size());
		online = true;
		want();
		assertNotNull(pictures.get(URL));
	}

	// The requests of pictures of their own, run one by one by the test.
	private final Deque<Runnable> asked = new ArrayDeque<>();
	private Runnable returns;

	private CommunityPictures held() {
		return new CommunityPictures(asked::add,
				new CommunityPictures.Returning() {
					@Override
					public void listen(Runnable back) {
						returns = back;
					}

					@Override
					public void stop() {
					}
				});
	}

	private void answerNext() {
		asked.remove().run();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private void tell() {
		returns.run();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// A request begun offline fails only after some seconds: the network
	// may be back and told of before.
	@Test
	public void oneStillRunningWhenTheNetworkReturnsIsAskedAgain() {
		CommunityPictures slow = held();
		slow.want(site, URL, 4, true, row);
		slow.want(site, OTHER, 4, true, row);
		answerNext();
		tell();
		answerNext();
		online = true;
		while (!asked.isEmpty()) {
			answerNext();
		}
		assertNotNull(slow.get(URL));
		assertNotNull(slow.get(OTHER));
	}

	@Test
	public void aSiteThatRefusesIsAskedOncePerNetwork() {
		online = true;
		status = HttpURLConnection.HTTP_UNAVAILABLE;
		CommunityPictures slow = held();
		slow.want(site, URL, 4, true, row);
		answerNext();
		tell();
		answerNext();
		assertEquals(0, asked.size());
		// A second network while it is asked: once more for that one.
		tell();
		tell();
		answerNext();
		answerNext();
		assertEquals(0, asked.size());
		assertEquals(4, requests);
	}

	@Test
	public void aRowThatLeftIsNotAskedForAgain() {
		CommunityPictures slow = held();
		slow.want(site, URL, 4, true, row);
		slow.want(site, OTHER, 4, true, row);
		answerNext();
		tell();
		slow.unwant(OTHER);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		while (!asked.isEmpty()) {
			answerNext();
		}
		// The one of the row that left was cancelled before it began.
		assertNull(slow.get(OTHER));
		assertEquals(0, asked.size());
	}
}
