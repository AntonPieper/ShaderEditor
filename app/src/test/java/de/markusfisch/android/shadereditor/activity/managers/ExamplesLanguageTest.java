package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Looper;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.Projects;

// The drawer in the examples, in the language of the phone.
@RunWith(RobolectricTestRunner.class)
public class ExamplesLanguageTest {
	// More than any chain of the app's work is long.
	private static final int ROUNDS = 20;

	@Rule
	public final Screens screens = new Screens();

	private final Locale before = Locale.getDefault();
	private ActivityController<MainActivity> screen;
	private FolderBrowser browser;

	private void take() {
		NavigationDrawer drawer = ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen.get(), "screen"),
				"drawer");
		browser = ReflectionHelpers.getField(drawer, "browser");
		work(drawer);
	}

	private static void work(NavigationDrawer drawer) {
		for (int round = 0; round < ROUNDS; ++round) {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			for (ExecutorService thread : List.<ExecutorService>of(
					ReflectionHelpers.getStaticField(Projects.class, "QUEUE"),
					ReflectionHelpers.getStaticField(FolderSource.class,
							"LOOKS"),
					ReflectionHelpers.getField(drawer, "listings"))) {
				try {
					thread.submit(() -> {
					}).get();
				} catch (InterruptedException | ExecutionException e) {
					throw new AssertionError(e);
				}
			}
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// What Android does for an app: its strings and its default locale.
	private static void speak(String language) {
		RuntimeEnvironment.setQualifiers(language);
		Locale.setDefault(RuntimeEnvironment.getApplication().getResources()
				.getConfiguration().getLocales().get(0));
	}

	@After
	public void speakAsBefore() {
		Locale.setDefault(before);
	}

	private void start(String language) {
		speak(language);
		screen = screens.build(MainActivity.class).setup();
		take();
		NavigationDrawer drawer = ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen.get(), "screen"),
				"drawer");
		drawer.showExamples();
		work(drawer);
	}

	private Listing listing() {
		return ReflectionHelpers.callInstanceMethod(browser, "listing");
	}

	private Row row(String key) {
		for (Row row : listing().rows(true)) {
			if (row.key().equals(key)) {
				return row;
			}
		}
		throw new AssertionError(key + " is not listed");
	}

	private void enter(Level level) {
		ReflectionHelpers.callInstanceMethod(browser, "go",
				ClassParameter.from(Level.class, level));
		NavigationDrawer drawer = ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen.get(), "screen"),
				"drawer");
		work(drawer);
	}

	private List<String> path() {
		return Crumb.names(browser.path(browser.level()));
	}

	private void assertNoOtherLanguage() {
		int readmes = 0;
		for (Row row : listing().rows(true)) {
			assertFalse(row.key(), row.name().matches("README\\..+\\.md"));
			readmes += row.name().equals("README.md") ? 1 : 0;
		}
		assertEquals(1, readmes);
	}

	@Test
	public void theFoldersAndTheirShadersSpeakTheReadersLanguage() {
		start("ru");
		Row folder = row("Simulations");
		assertEquals("Симуляции", folder.name());
		assertEquals("Клетки и песок, которые живут сами",
				folder.picture().under());
		assertTrue(folder.picture().said());
		assertTrue(listing().intro().text().startsWith("Шейдеры"));
		assertEquals("README.ru.md", listing().intro().key());
		assertNoOtherLanguage();

		enter(folder.enters());
		assertEquals("Симуляции", path().get(path().size() - 1));
		assertEquals("Симуляции", listing().title());
		Row sand = row("Simulations/Sand/main.frag");
		assertEquals("Sand", sand.name());
		assertTrue(sand.detail().startsWith("Рисуйте"));
		assertEquals(sand.detail(), sand.picture().under());
		assertNoOtherLanguage();
		// The row of the README leads to the reader's.
		assertEquals("Simulations/README.ru.md", browser.folder().page(
				"Simulations/README.md"));
		assertEquals("Simulations/README.de.md", browser.folder().page(
				"Simulations/README.de.md"));
	}

	// The same process, and the level that was open.
	@Test
	public void anotherLanguageWhileTheAppRunsIsReadAnew() {
		start("ru");
		enter(row("Simulations").enters());
		speak("zh-rTW");
		screen.recreate();
		take();
		// Not entered through its parent this time.
		assertEquals(List.of("ShaderEditor", "探索", "模擬"), path());
		assertTrue(row("Simulations/Sand/main.frag").detail()
				.startsWith("畫一畫"));
	}

	@Test
	public void aLanguageWithoutATranslationReadsEnglish() {
		start("fr");
		assertEquals("Simulations", row("Simulations").name());
		assertEquals("Cells and sand that run on their own",
				row("Simulations").detail());
		assertNoOtherLanguage();
	}
}
