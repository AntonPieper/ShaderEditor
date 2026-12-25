package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Dialog;
import android.os.Looper;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.OpenedFrom;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

// The drawer in the language of the phone, by the READMEs of the examples and
// of folders of mine.
@RunWith(RobolectricTestRunner.class)
public class ExamplesLanguageTest {
	// More than any chain of the app's work is long.
	private static final int ROUNDS = 20;

	@Rule
	public final Screens screens = new Screens();

	private final Locale before = Locale.getDefault();
	private ActivityController<MainActivity> screen;
	private FolderBrowser browser;

	private NavigationDrawer drawer() {
		return ReflectionHelpers.getField(ReflectionHelpers.<Object>getField(
				screen.get(), "screen"), "drawer");
	}

	private void take() {
		NavigationDrawer drawer = drawer();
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

	// The one database of all tests names its first shader in the language it
	// is opened in: not in one of these.
	@Before
	public void openDatabase() {
		Database.getInstance(RuntimeEnvironment.getApplication())
				.getDataSource().shader.getFirstShaderId();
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
		drawer().showExamples();
		work(drawer());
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
		work(drawer());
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
		assertEquals("Симуляции", openedFrom("Simulations/Sand/main.frag"));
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
		enter(row("Simulations").enters());
		assertEquals("Simulations", listing().title());
		assertEquals("Simulations", openedFrom("Simulations/Sand/main.frag"));
	}

	// With Community there, as in the app; nothing of it can be read.
	@Test
	public void theTitleInAPlaceOfExploreIsTheFolderAlone() {
		String host = System.getProperty("https.proxyHost");
		String port = System.getProperty("https.proxyPort");
		System.setProperty("https.proxyHost", "127.0.0.1");
		System.setProperty("https.proxyPort", "9");
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.INTERNET);
		try {
			start("en");
			Level explore = Level.root(browser.level().key());
			enter(Level.folder(explore.key(), "Examples/Simulations"));
			assertEquals("Simulations", listing().title());
			enter(Level.folder(explore.key(), "Community/Patterns"));
			assertEquals("Patterns", listing().title());
		} finally {
			restore("https.proxyHost", host);
			restore("https.proxyPort", port);
		}
	}

	private static void restore(String property, String value) {
		if (value == null) {
			System.clearProperty(property);
		} else {
			System.setProperty(property, value);
		}
	}

	private static void write(String path, String text) throws IOException {
		File file = new File(UserFilesProvider.getUserFilesDir(
				RuntimeEnvironment.getApplication()), path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	// The library in German, with a folder that has another name there, one
	// that is a shader and one further down.
	private FolderSource mine() throws IOException {
		speak("de");
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		take();
		write("README.md", "- [Sketches](Sketches/)\n- [Ink](Ink/)\n");
		write("README.de.md",
				"- [**Skizzen**](Sketches/)\n- [Tinte](Ink/)\n");
		write("Ink/main.frag", "void main() {}\n");
		write("Sketches/a.frag", "void main() {}\n");
		write("Sketches/x/y/b.frag", "void main() {}\n");
		String key = ReflectionHelpers.getStaticField(Projects.class,
				"libraryId");
		browser.source(key).forget();
		enter(Level.root(key));
		return browser.source(key);
	}

	private String openedFrom(String key) {
		for (Item item : Item.of(listing(), browser.level(), null, null,
				Set.of())) {
			if (item.row() != null && item.row().key().equals(key)) {
				OpenedFrom from = ReflectionHelpers.callInstanceMethod(
						drawer(), "listOf",
						ClassParameter.from(Item.class, item),
						ClassParameter.from(Level.class, browser.level()));
				return from.label();
			}
		}
		throw new AssertionError(key + " is not listed");
	}

	@Test
	public void aFolderOfMineHasOneNameEverywhere() throws IOException {
		mine();
		assertEquals("Skizzen", row("Sketches").name());
		// A shader keeps the name the code has.
		assertEquals("Ink", row("Ink").name());

		enter(row("Sketches").enters());
		assertEquals(List.of("ShaderEditor", "Skizzen"), path());
		assertTrue(listing().title().contains("Skizzen"));
		assertFalse(listing().title().contains("Sketches"));
		assertEquals("Skizzen", openedFrom("Sketches/a.frag"));
	}

	// They act on the file, whose name is not the one that was pressed.
	@Test
	public void renameAndDeleteSayBothNames() throws IOException {
		mine();
		Dialog before = null;
		for (int button : new int[]{R.id.choosing_delete,
				R.id.choosing_rename}) {
			Marking.press(screen.get(), drawer(), row("Sketches"), button);
			Dialog earlier = before;
			Screens.until("the question", () ->
					ShadowDialog.getLatestDialog() != earlier);
			before = ShadowDialog.getLatestDialog();
			Dialog asks = ShadowDialog.getLatestDialog();
			TextView says = asks.findViewById(button == R.id.choosing_delete
					? androidx.appcompat.R.id.alertTitle
					: de.markusfisch.android.shadereditor.R.id.name_message);
			assertTrue(says.getText().toString(), says.getText().toString()
					.contains("Skizzen (Sketches)"));
			asks.dismiss();
		}
	}

	// Entered directly: nothing above is listed for its name.
	@Test
	public void aFolderFurtherDownKnowsWhatThoseAboveAreCalled()
			throws IOException {
		FolderSource source = mine();
		source.forget();
		enter(Level.folder(source.key(), "Sketches/x/y"));
		assertEquals(List.of("ShaderEditor", "Skizzen", "x", "y"), path());
		Set<String> listed = ReflectionHelpers.<Map<String, ?>>getField(
				source, "readings").keySet();
		assertTrue(listed.contains("Sketches/x/y"));
		assertFalse(listed.contains("Sketches"));
		assertFalse(listed.contains("Sketches/x"));
	}

	// As in a folder opened through Android's dialog, which is not read
	// before it is entered, or before that was done.
	@Test
	public void aFolderNotKnownToBeNoShaderKeepsTheNameOfItsFile()
			throws IOException {
		FolderSource source = mine();
		Kept.of(source.key()).called = Map.of();
		browser.refresh();
		assertEquals("Ink", row("Ink").name());
		assertEquals("Sketches", row("Sketches").name());
	}

	@Test
	public void aNameChangedInAnotherAppIsReadOnComingBack()
			throws IOException {
		FolderSource source = mine();
		enter(row("Sketches").enters());
		write("README.de.md", "- [Entwürfe](Sketches/)\n");
		source.forgetBut(browser.level());
		work(drawer());
		assertEquals(List.of("ShaderEditor", "Entwürfe"), path());
	}

	// The mark on the row leads to the text that is not saved.
	@Test
	public void aReadmeWithUnsavedTextShowsItself() throws IOException {
		FolderSource source = mine();
		assertEquals("README.de.md", source.page("README.md"));
		ProjectPath readme = ProjectPath.of("README.md");
		source.project().load(readme, -1, problem -> {
		});
		work(drawer());
		source.project().document(readme).replace(0, 0, Text.of("x"));
		assertEquals("README.md", source.page("README.md"));
	}
}
