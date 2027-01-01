package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.After;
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
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.community.TestServer;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// A picture of the web in a Markdown page: a row until a tap loads it.
@RunWith(RobolectricTestRunner.class)
// Only natively decoded pictures can be none.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
public class WebPictureTest {
	private static final String RAIN = "https://a.test/rain.png";
	private static final String PAGE = "![Rain](" + RAIN + ")\n";

	@Rule
	public final Screens screens = new Screens();

	private final List<String> opened = new ArrayList<>();
	private TestServer server;
	private MarkdownView page;

	@Before
	public void start() throws IOException {
		server = new TestServer();
		ReflectionHelpers.setStaticField(MarkdownView.class, "site",
				server.site(null));
		ReflectionHelpers.<LruCache<?, ?>>getStaticField(MarkdownView.class,
				"LOADED").evictAll();
		ReflectionHelpers.<Set<?>>getStaticField(MarkdownView.class,
				"COMING").clear();
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.INTERNET);
	}

	@After
	public void stop() {
		server.close();
		ReflectionHelpers.setStaticField(MarkdownView.class, "site", null);
	}

	@Test
	public void nothingIsAskedBeforeATapAndOneTapAsksOnce() {
		CountDownLatch release = new CountDownLatch(1);
		held(release);
		server.on("/a.test/other.png", "");
		show(PAGE + "\n![Other](https://a.test/other.png)\n");
		assertEquals("Rain\n" + RAIN, words(0));
		assertTrue(server.seen().isEmpty());
		tap(0);
		assertEquals("Rain\n" + RAIN + "\nLoading the picture…", words(0));
		release.countDown();
		untilPicture();
		assertEquals(1, server.seen().size());
		TestServer.Seen seen = server.seen().get(0);
		assertEquals("/a.test/rain.png", seen.path());
		assertEquals("Mozilla/5.0", seen.headers().getFirst("User-Agent"));
		assertNull(seen.headers().getFirst("Cookie"));
		assertNull(seen.headers().getFirst("Referer"));
		assertEquals("Rain", image(0).getContentDescription());
		assertFalse(row(0).isClickable());
		assertEquals("Other\nhttps://a.test/other.png", words(1));
	}

	@Test
	public void aRedirectToAnotherHostIsFollowed() {
		redirect("/a.test/rain.png", "https://b.test/cdn/1.png?key=2");
		serve("/b.test/cdn/1.png?key=2", png());
		show(PAGE);
		tap(0);
		untilPicture();
	}

	@Test
	public void aRedirectToHttpIsRefused() {
		redirect("/a.test/rain.png", "http://b.test/rain.png");
		serve("/b.test/rain.png", png());
		fails("rain.png cannot be loaded right now");
		assertEquals(1, server.seen().size());
	}

	@Test
	public void oneThatIsGoneSaysSoAndASecondTapTriesAgain() {
		fails("rain.png is not there any more");
		CountDownLatch release = new CountDownLatch(1);
		held(release);
		tap(0);
		assertEquals("Rain\n" + RAIN + "\nLoading the picture…", words(0));
		release.countDown();
		untilPicture();
	}

	@Test
	public void oneThatIsTooLargeSaysSo() {
		serve("/a.test/rain.png", new byte[(8 << 20) + 1]);
		fails("rain.png is too large to open");
	}

	@Test
	public void oneThatIsCutOffSaysSo() {
		server.on("/a.test/rain.png", e -> TestServer.cut(e, png()));
		fails("rain.png arrived damaged. Tap it to try again");
	}

	@Test
	public void noConnectionSaysSo() {
		server.close();
		fails("rain.png is not on this phone yet and needs a connection");
	}

	@Test
	public void whatIsNoPictureStaysARowThatOpensTheBrowser() {
		server.on("/a.test/rain.png", "<svg/>");
		show(PAGE);
		tap(0);
		untilWords("This picture cannot be shown here");
		assertNull(browser());
		tap(0);
		assertEquals(RAIN, browser());
		assertEquals(1, server.seen().size());
	}

	@Test
	public void aSecondTapWhileItLoadsAsksNothing() {
		CountDownLatch release = new CountDownLatch(1);
		held(release);
		show(PAGE);
		tap(0);
		tap(0);
		release.countDown();
		untilPicture();
		assertEquals(1, server.seen().size());
		assertNull(browser());
	}

	@Test
	public void aPageLeftWhileItLoadsStaysEmpty() {
		CountDownLatch release = new CountDownLatch(1);
		held(release);
		show(PAGE);
		tap(0);
		MarkdownView left = page;
		leave();
		release.countDown();
		Screens.until("it came", () -> loaded().get(RAIN) != null);
		assertFalse(ReflectionHelpers.<Set<?>>getStaticField(
				MarkdownView.class, "PAGES").contains(left));
	}

	@Test
	public void aPageLeftBeforeItsPictureIsDecodedDecodesNone() {
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService reading = ReflectionHelpers.getStaticField(
				MarkdownView.class, "READING");
		reading.execute(() -> {
			try {
				release.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		serve("/a.test/rain.png", png());
		show(PAGE);
		tap(0);
		Screens.until("it came", () -> loaded().get(RAIN) != null);
		MarkdownView left = page;
		leave();
		release.countDown();
		Screens.finish(reading);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertEquals(0, ReflectionHelpers.<LruCache<?, ?>>getField(left,
				"pictures").size());
	}

	@Test
	public void aPageTurnedOrOpenedAgainWhileItLoadsSaysSoAndShowsIt() {
		CountDownLatch release = new CountDownLatch(1);
		held(release);
		show(PAGE);
		tap(0);
		leave();
		show(PAGE);
		assertEquals("Rain\n" + RAIN + "\nLoading the picture…", words(0));
		tap(0);
		release.countDown();
		untilPicture();
		assertEquals(1, server.seen().size());
	}

	@Test
	public void aFailureIsNotSaidOverAnotherPage() {
		CountDownLatch release = new CountDownLatch(1);
		server.on("/a.test/rain.png", TestServer.after(release,
				new CountDownLatch(1),
				e -> TestServer.reply(e, 404, new byte[0])));
		show(PAGE);
		tap(0);
		page.clear();
		release.countDown();
		Screens.until("it ended", () -> ReflectionHelpers.<Set<?>>getStaticField(
				MarkdownView.class, "COMING").isEmpty());
		assertTrue(ReflectionHelpers.<Map<?, ?>>getField(page, "failed")
				.isEmpty());
	}

	@Test
	public void aWrongAnswerIsNotKept() {
		server.on("/a.test/rain.png", "<html>busy</html>");
		show(PAGE);
		tap(0);
		untilWords("This picture cannot be shown here");
		leave();
		serve("/a.test/rain.png", png());
		show(PAGE);
		assertEquals("Rain\n" + RAIN, words(0));
		tap(0);
		untilPicture();
	}

	@Test
	public void oneThatIsOnlySlowDoesNotSayThereIsNoConnection() {
		ReflectionHelpers.setField(ReflectionHelpers.getStaticField(
				MarkdownView.class, "site"), "opener", (Site.Opener) url -> {
			throw new SocketTimeoutException();
		});
		fails("rain.png cannot be loaded right now");
	}

	@Test
	public void theNameInTheWordsIsAsTheAddressHasIt() {
		show("![Rain](https://a.test/in%0Aagain%E2%80%AE)\n");
		tap(0);
		Screens.until("it failed", () -> words(0).endsWith(
				"\nin%0Aagain%E2%80%AE is not there any more"));
	}

	@Test
	public void afterATurnItIsThereWithoutAsking() {
		serve("/a.test/rain.png", png());
		show(PAGE);
		tap(0);
		untilPicture();
		show(PAGE);
		untilPicture();
		assertEquals(1, server.seen().size());
	}

	@Test
	public void oneThatIsALinkLoadsFirstAndThenFollowsIt() {
		serve("/a.test/rain.png", png());
		show("[![Rain](" + RAIN + ")](rain.frag)\n");
		tap(0);
		untilPicture();
		assertTrue(opened.isEmpty());
		assertTrue(row(0).isClickable());
		tap(0);
		assertEquals(List.of("rain.frag"), opened);
	}

	// The button a screen reader and keys reach by itself.
	@Test
	public void oneThatIsALinkAndFailsOffersBothTheLinkAndAnotherTry() {
		show("[![Rain](" + RAIN + ")](rain.frag)\n");
		assertEquals(View.GONE, follow().getVisibility());
		tap(0);
		untilWords("rain.png is not there any more");
		assertEquals(View.VISIBLE, follow().getVisibility());
		assertEquals("Open rain.frag", follow().getText().toString());
		assertTrue(follow().isFocusable());
		assertTrue(follow().getMinHeight() >= 96);
		follow().performClick();
		assertEquals(List.of("rain.frag"), opened);
		CountDownLatch release = new CountDownLatch(1);
		held(release);
		tap(0);
		assertEquals("Rain\n" + RAIN + "\nLoading the picture…", words(0));
		assertEquals(View.GONE, follow().getVisibility());
		release.countDown();
		untilPicture();
		assertEquals(View.GONE, follow().getVisibility());
		assertEquals(1, opened.size());
	}

	@Test
	public void oneThatIsNoLinkAndFailsOffersNone() {
		fails("rain.png is not there any more");
		assertEquals(View.GONE, follow().getVisibility());
	}

	@Test
	public void theButtonLiesUnderTheWordsOfTheRow() {
		show("[![Rain](" + RAIN + ")](https://b.test/" +
				"a-long-way/".repeat(20) + ")\n");
		tap(0);
		untilWords("rain.png is not there any more");
		Screens.until("it is laid out", () -> follow().getHeight() > 0);
		TextView named = (TextView) row(0).getChildAt(1);
		assertTrue(follow().getTop() >= named.getTop() +
				named.getTotalPaddingTop() + named.getLayout().getHeight());
		assertEquals(row(0).getHeight(), follow().getBottom());
		assertTrue(follow().getRight() <= row(0).getWidth());
		assertEquals(1, follow().getLineCount());
	}

	@Test
	public void withoutThePermissionATapOpensTheBrowser() {
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.denyPermissions(Manifest.permission.INTERNET);
		show(PAGE);
		tap(0);
		assertEquals(RAIN, browser());
		assertTrue(server.seen().isEmpty());
	}

	@Test
	public void anHttpAddressOpensTheBrowser() {
		show("![Rain](http://a.test/rain.png)\n");
		tap(0);
		assertEquals("http://a.test/rain.png", browser());
		assertTrue(server.seen().isEmpty());
	}

	// As a turn of the phone or the sheet's end does.
	private void leave() {
		((ViewGroup) page.getParent()).removeView(page);
	}

	private void fails(String why) {
		show(PAGE);
		tap(0);
		untilWords(why);
		assertNull(browser());
	}

	private void show(String markdown) {
		ActivityController<AppCompatActivity> screen =
				screens.build(AppCompatActivity.class);
		AppCompatActivity activity = screen.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		screen.setup();
		page = new MarkdownView(activity, null);
		activity.setContentView(page);
		ProjectPath file = ProjectPath.of("README.md");
		page.load(() -> MarkdownRender.read(markdown.getBytes(
				StandardCharsets.UTF_8), file), file, new MarkdownView.Files() {
			@Override
			public byte[] read(@NonNull String path, int limit)
					throws IOException {
				throw new IOException(path);
			}

			@Override
			public void open(@NonNull String path) {
				opened.add(path);
			}
		}, () -> {
		});
		Screens.until("the page", () -> page.getChildCount() > 0);
	}

	private ViewGroup row(int at) {
		RecyclerView.ViewHolder holder =
				page.findViewHolderForAdapterPosition(at);
		return (ViewGroup) holder.itemView;
	}

	private TextView follow() {
		return (TextView) row(0).getChildAt(2);
	}

	private ImageView image(int at) {
		return (ImageView) row(at).getChildAt(0);
	}

	private String words(int at) {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		View named = row(at).getChildAt(1);
		return named.getVisibility() == View.VISIBLE
				? ((TextView) named).getText().toString() : "";
	}

	private void tap(int at) {
		row(at).performClick();
	}

	private void untilPicture() {
		Screens.until("the picture", () -> row(0) != null &&
				image(0).getVisibility() == View.VISIBLE);
		assertEquals("", words(0));
	}

	private void untilWords(String why) {
		Screens.until(why, () -> words(0).equals(
				"Rain\n" + RAIN + "\n" + why));
	}

	private String browser() {
		Intent intent = Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.getNextStartedActivity();
		return intent != null ? intent.getDataString() : null;
	}

	private static LruCache<String, byte[]> loaded() {
		return ReflectionHelpers.getStaticField(MarkdownView.class, "LOADED");
	}

	private static byte[] png() {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888).compress(
				Bitmap.CompressFormat.PNG, 100, out);
		return out.toByteArray();
	}

	private void serve(String path, byte[] body) {
		server.on(path, e -> TestServer.reply(e, 200, body));
	}

	private void held(CountDownLatch release) {
		byte[] body = png();
		server.on("/a.test/rain.png", TestServer.after(release,
				new CountDownLatch(1), e -> TestServer.reply(e, 200, body)));
	}

	private void redirect(String path, String to) {
		server.on(path, e -> TestServer.redirect(e, to));
	}
}
