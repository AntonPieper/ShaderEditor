package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.project.Projects;

// Whose wish for a picture ends, and when the site is asked for it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class CommunityPicturesTest {
	private static final String URL = "https://site.test/pictures/a.png";

	@Rule
	public final Screens screens = new Screens();

	private final ArrayDeque<Runnable> work = new ArrayDeque<>();
	private final List<String> asked = new ArrayList<>();
	private final Object sheet = new Object();
	private final Object drawer = new Object();
	private CommunityPictures pictures;
	private Site site;

	@Before
	public void start() {
		Site.Opener none = url -> {
			asked.add(String.valueOf(url));
			throw new IOException("no server");
		};
		site = ReflectionHelpers.callConstructor(Site.class,
				ClassParameter.from(URI.class,
						URI.create("https://site.test/")),
				ClassParameter.from(Shelf.class, new Projects(
						RuntimeEnvironment.getApplication()).shelf()),
				ClassParameter.from(Executor.class, (Executor) work::add),
				ClassParameter.from(Site.Opener.class, none));
		pictures = new CommunityPictures(work::add);
	}

	@Test
	public void whoLetsGoEndsOnlyAWishOfTheirOwn() {
		want(sheet, true);
		work();
		assertFalse(waits());
		want(drawer, false);
		pictures.unwant(URL, sheet);
		ShadowLooper.idleMainLooper();
		assertTrue(waits());
		pictures.unwant(URL, drawer);
		ShadowLooper.idleMainLooper();
		assertFalse(waits());
	}

	@Test
	public void whoAsksTwiceHasOneWish() {
		want(sheet, true);
		want(sheet, false);
		pictures.unwant(URL, sheet);
		ShadowLooper.idleMainLooper();
		assertFalse(waits());
	}

	@Test
	public void aWishForTheSiteThatJoinsTheStoredReadIsAsked() {
		want(sheet, true);
		want(sheet, false);
		work();
		assertEquals(List.of(URL), asked);
		assertFalse(waits());
	}

	@Test
	public void whatOnlyThePhoneMayGiveIsNotAskedOfTheSite() {
		want(sheet, true);
		want(drawer, true);
		work();
		assertEquals(List.of(), asked);
		want(drawer, true);
		want(sheet, false);
		pictures.unwant(URL, sheet);
		work();
		assertEquals(List.of(), asked);
	}

	private void want(Object who, boolean stored) {
		pictures.want(site, URL, who, 200, stored, () -> {
		});
	}

	private boolean waits() {
		return !ReflectionHelpers.<Map<String, ?>>getField(pictures, "waits")
				.isEmpty();
	}

	private void work() {
		for (int i = 0; i < 5; ++i) {
			while (!work.isEmpty()) {
				work.poll().run();
			}
			ShadowLooper.idleMainLooper();
		}
	}
}
