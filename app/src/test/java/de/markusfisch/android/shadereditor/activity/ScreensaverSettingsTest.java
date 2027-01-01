package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Looper;
import android.provider.Settings;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.service.ShaderDreamService;

// The screensaver's rows in the settings: what they name, choose and open.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, shadows = WallpaperControlsActivityTest.Gate.class)
public class ScreensaverSettingsTest {
	private static final String SHADER = "precision mediump float;\n" +
			"void main() {\n\tgl_FragColor = vec4(1.0);\n}\n";

	@Rule
	public final Screens screens = new Screens();

	private final Application app = RuntimeEnvironment.getApplication();
	private ActivityController<? extends PreferencesActivity> screen;

	@Before
	public void start() throws ClassNotFoundException {
		shadowOf(app.getPackageManager()).setSystemFeature(
				PackageManager.FEATURE_LIVE_WALLPAPER, true);
		// Made once a process, of the app of whichever test came first.
		ReflectionHelpers.setStaticField(Class.forName(
				"de.markusfisch.android.shadereditor.fragment.LibraryChoice"),
				"projects", null);
	}

	@After
	public void end() {
		WallpaperControlsActivityTest.Gate.open = true;
	}

	@Test
	public void theRowNamesWhatRuns() throws IOException {
		open();
		summary("shader", app.getString(R.string.no_shader_selected));
		summary("screensaver_shader", same("First steps.frag"));

		wallpaper("Silk.frag");
		again();
		summary("shader", "Silk.frag");
		summary("screensaver_shader", same("Silk.frag"));
	}

	@Test
	public void choosingLeavesTheWallpaperAlone() throws IOException {
		write("Sunrise.frag");
		wallpaper("Silk.frag");
		File installed = projects().wallpaper().current().folder();
		open();

		assertEquals(List.of(app.getString(R.string.same_as_wallpaper),
				"Silk.frag", "Sunrise.frag"), choices(0));
		choose(2);
		summary("screensaver_shader", "Sunrise.frag");
		assertEquals(installed, projects().wallpaper().current().folder());

		choices(2);
		choose(0);
		summary("screensaver_shader", same("Silk.frag"));
		assertNull(projects().screensaver().current());
		assertEquals(installed, projects().wallpaper().current().folder());
	}

	@Test
	public void aDeletedChoiceStaysAsItWas() throws IOException {
		write("Sunrise.frag");
		open();
		choices(0);
		choose(1);
		summary("screensaver_shader", "Sunrise.frag");

		assertTrue(library("Sunrise.frag").delete());
		WallpaperSnapshots.Snapshot kept = projects().screensaver().current();
		assertTrue(new File(kept.folder(), "Sunrise.frag").isFile());
	}

	// Choose another wallpaper and look at the row under it.
	@Test
	public void theRowFollowsAWallpaperChosenOnTheSameScreen()
			throws IOException {
		write("Sunrise.frag");
		wallpaper("Silk.frag");
		open();
		summary("screensaver_shader", same("Silk.frag"));
		chooseWallpaper("Sunrise.frag");
		summary("screensaver_shader", same("Sunrise.frag"));
	}

	@Test
	public void theRowFollowsAWallpaperChosenInTheRelease() {
		WallpaperControlsActivityTest.Gate.open = false;
		Database.getInstance(app).getDataSource().shader
				.insertShader(SHADER, "Own", null, 1f);
		open();
		summary("screensaver_shader", same("First steps.frag"));
		chooseWallpaper("Own");
		summary("screensaver_shader", same("Own"));
	}

	@Test
	public void theRowSaysThatTheChosenFileChangedSince() throws IOException {
		write("Sunrise.frag");
		open();
		choices(0);
		choose(1);
		summary("screensaver_shader", "Sunrise.frag");

		Files.write(library("Sunrise.frag").toPath(), SHADER.replace(
				"vec4(1.0)", "vec4(0.5)").getBytes(StandardCharsets.UTF_8));
		again();
		summary("screensaver_shader", app.getString(
				R.string.screensaver_changed_since, "Sunrise.frag"));

		// Chosen again, it has the file as it is.
		choices(1);
		choose(1);
		summary("screensaver_shader", "Sunrise.frag");
	}

	// The queue does something long, as an import or a backup.
	@Test
	public void noRowWaitsForTheQueue() throws IOException {
		wallpaper("Silk.frag");
		var gate = new CountDownLatch(1);
		projects().onLibrary(library -> {
			try {
				gate.await();
			} catch (InterruptedException e) {
				// Goes on.
			}
			return null;
		}, problem -> null, done -> {
		});
		try {
			open();
			summary("shader", "Silk.frag");
			summary("screensaver_shader", same("Silk.frag"));
		} finally {
			gate.countDown();
		}
	}

	@Test
	public void theReleaseChoosesAShaderOfTheDatabase() {
		WallpaperControlsActivityTest.Gate.open = false;
		long own = Database.getInstance(app).getDataSource().shader
				.insertShader(SHADER, "Own", null, 1f);
		open();
		summary("screensaver_shader", same("First steps.frag"));

		List<String> rows = choices(0);
		assertEquals(app.getString(R.string.same_as_wallpaper), rows.get(0));
		choose(rows.indexOf("Own"));
		assertEquals(own,
				ShaderEditorApp.preferences.getScreensaverShader());
		summary("screensaver_shader", "Own");
		assertFalse(ShaderEditorApp.preferences.getSharedPreferences()
				.contains("shader"));
	}

	@Test
	public void theWayToAndroidSaysWhetherItIsOn() {
		page();
		open();
		summary("screensaver_turn_on", null);

		set("screensaver_enabled", "1");
		set("screensaver_components", "a/b.C");
		again();
		summary("screensaver_turn_on", app.getString(R.string.screensaver_off));

		set("screensaver_components", new ComponentName(app,
				ShaderDreamService.class).flattenToShortString());
		again();
		summary("screensaver_turn_on", app.getString(R.string.screensaver_on));

		set("screensaver_enabled", "0");
		again();
		summary("screensaver_turn_on", app.getString(R.string.screensaver_off));

		row("screensaver_turn_on").performClick();
		assertEquals(Settings.ACTION_DREAM_SETTINGS,
				shadowOf(screen.get()).getNextStartedActivity().getAction());
	}

	@Test
	public void whereAndroidHasNoPageTheWayIsHidden() {
		open();
		assertFalse(row("screensaver_turn_on").isVisible());
		assertTrue(row("screensaver_shader").isVisible());
	}

	@Test
	public void androidsCogOpensTheSettingsAtTheRow() throws Exception {
		var service = app.getPackageManager().getServiceInfo(
				new ComponentName(app, ShaderDreamService.class),
				PackageManager.GET_META_DATA);
		var xml = service.loadXmlMetaData(app.getPackageManager(),
				"android.service.dream");
		while (xml.next() != org.xmlpull.v1.XmlPullParser.START_TAG) {
			// To the one tag there is.
		}
		String cog = xml.getAttributeValue(
				"http://schemas.android.com/apk/res/android",
				"settingsActivity");
		assertEquals(ScreensaverSettingsActivity.class.getName(), cog);
		assertTrue(app.getPackageManager().getActivityInfo(
				new ComponentName(app, cog), 0).exported);

		page();
		screen = screens.build(ScreensaverSettingsActivity.class).setup();
		var list = fragment().getListView();
		var layout = (LinearLayoutManager) list.getLayoutManager();
		Screens.until("scrolled to the row", () -> {
			screen.get().getWindow().getDecorView().requestLayout();
			shadowOf(Looper.getMainLooper()).idle();
			return layout.findFirstVisibleItemPosition() > 0;
		});
	}

	private void open() {
		screen = screens.build(PreferencesActivity.class).setup();
	}

	// As on coming back from another screen.
	private void again() {
		screen.pause().resume();
	}

	private PreferenceFragmentCompat fragment() {
		shadowOf(Looper.getMainLooper()).idle();
		return (PreferenceFragmentCompat) screen.get()
				.getSupportFragmentManager().getFragments().get(0);
	}

	private Preference row(String key) {
		return fragment().findPreference(key);
	}

	private void summary(String key, String expected) {
		Screens.until(key + " says " + expected, () -> {
			CharSequence said = row(key).getSummary();
			return Objects.equals(expected,
					said == null ? null : said.toString());
		});
	}

	// The names in the list, of which the one at checked is.
	private List<String> choices(int checked) {
		ShadowDialog.reset();
		row("screensaver_shader").performClick();
		Screens.until("the list", () -> ShadowDialog.getLatestDialog() != null);
		ListView list = list();
		assertEquals(checked, list.getCheckedItemPosition());
		List<String> names = new ArrayList<>();
		for (int i = 0; i < list.getAdapter().getCount(); ++i) {
			names.add(((DataRecords.ShaderInfo) list.getAdapter().getItem(i))
					.getTitle());
		}
		return names;
	}

	private void chooseWallpaper(String name) {
		ShadowDialog.reset();
		row("shader").performClick();
		Screens.until("the list", () -> ShadowDialog.getLatestDialog() != null);
		ListView list = list();
		int at = 0;
		while (!((DataRecords.ShaderInfo) list.getAdapter().getItem(at))
				.getTitle().equals(name)) {
			++at;
		}
		choose(at);
		summary("shader", name);
	}

	private void choose(int at) {
		ListView list = list();
		list.performItemClick(null, at, at);
		shadowOf(Looper.getMainLooper()).idle();
	}

	private ListView list() {
		return ((AlertDialog) ShadowDialog.getLatestDialog()).getListView();
	}

	private String same(String name) {
		return app.getString(R.string.same_as_wallpaper_named, name);
	}

	private void set(String name, String value) {
		Settings.Secure.putString(app.getContentResolver(), name, value);
	}

	private void page() {
		ResolveInfo info = new ResolveInfo();
		info.activityInfo = new ActivityInfo();
		info.activityInfo.packageName = "com.android.settings";
		info.activityInfo.name = "Dream";
		shadowOf(app.getPackageManager()).addResolveInfoForIntent(
				new Intent(Settings.ACTION_DREAM_SETTINGS), info);
	}

	private Projects projects() {
		return new Projects(app);
	}

	private File library(String name) {
		return new File(UserFilesProvider.getUserFilesDir(app), name);
	}

	private void write(String name) throws IOException {
		File file = library(name);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), SHADER.getBytes(StandardCharsets.UTF_8));
	}

	private void wallpaper(String name) throws IOException {
		write(name);
		ProjectPath path = ProjectPath.of(name);
		boolean[] done = {false};
		projects().setWallpaper(Copies.On.BOTH,
				Preparation.prepare(
				new DirectoryProjectFiles(
						UserFilesProvider.getUserFilesDir(app)), path,
				ProjectLimits.DEFAULT, UniformTable.builtins()), path, 1f, 0,
				path, null, (read, entry) -> OwnNumbers.NONE, null,
				problem -> {
					assertNull(problem);
					done[0] = true;
				});
		Screens.until("installed", () -> done[0]);
	}
}
