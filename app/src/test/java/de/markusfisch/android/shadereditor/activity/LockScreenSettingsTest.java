package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.WallpaperManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.Looper;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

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
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.service.TwoScreens;
import de.markusfisch.android.shadereditor.service.TwoScreens.On;

// The row Lock screen in the settings, under the wallpaper's.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {WallpaperControlsActivityTest.Gate.class,
		TwoScreens.class})
public class LockScreenSettingsTest {
	private static final String SHADER = "precision mediump float;\n" +
			"void main() {\n\tgl_FragColor = vec4(1.0);\n}\n";

	@Rule
	public final Screens screens = new Screens();

	private final Application app = RuntimeEnvironment.getApplication();
	private ActivityController<PreferencesActivity> screen;

	@Before
	public void start() throws Exception {
		shadowOf(app.getPackageManager()).setSystemFeature(
				PackageManager.FEATURE_LIVE_WALLPAPER, true);
		TwoScreens.show(On.OURS, On.SAME);
		// Made once a process, of the app of whichever test came first.
		ReflectionHelpers.setStaticField(Class.forName(
				"de.markusfisch.android.shadereditor.fragment.LibraryChoice"),
				"projects", null);
		write("Aurora.frag");
		write("Clock.frag");
	}

	@After
	public void end() {
		WallpaperControlsActivityTest.Gate.open = true;
	}

	@Test
	@Config(sdk = {23, 35})
	public void anotherForTheLockScreenAndTheSameAgain() {
		open();
		choose("shader", "Aurora.frag");
		summary("shader", "Aurora.frag");
		summary("lock_screen_shader", same("Aurora.frag"));
		assertEquals(List.of(app.getString(R.string.same_as_wallpaper),
				"Aurora.frag", "Clock.frag"), choices("lock_screen_shader", 0));
		assertEquals("Lock screen", title());

		pick("Clock.frag");
		summary("lock_screen_shader", "Clock.frag");
		summary("shader", "Aurora.frag");
		assertEquals("Clock.frag", entry(projects().lockScreen()));
		assertEquals("Aurora.frag", entry(projects().wallpaper()));
		assertNull(shadowOf(screen.get()).getNextStartedActivity());

		choices("lock_screen_shader", 2);
		pick(app.getString(R.string.same_as_wallpaper));
		summary("lock_screen_shader", same("Aurora.frag"));
		assertNull(projects().lockScreen().current());
	}

	// The row of the wallpaper is the home screen's while there are two.
	@Test
	public void theWallpapersRowLeavesTheLockScreensAlone() {
		two();
		choose("shader", "Clock.frag");
		summary("shader", "Clock.frag");
		choose("shader", "Aurora.frag");
		summary("shader", "Aurora.frag");
		assertEquals("Clock.frag", entry(projects().lockScreen()));
	}

	@Test
	public void theRowSaysThatTheFileChangedSince() throws IOException {
		two();
		Files.write(library("Clock.frag").toPath(), SHADER.replace(
				"vec4(1.0)", "vec4(0.5)").getBytes(StandardCharsets.UTF_8));
		screen.pause().resume();
		summary("lock_screen_shader", app.getString(
				R.string.screensaver_changed_since, "Clock.frag"));
		choose("lock_screen_shader", "Clock.frag");
		summary("lock_screen_shader", "Clock.frag");
	}

	@Test
	public void anotherPictureThereIsSaidWithTheWayToAndroid() {
		open();
		choose("shader", "Aurora.frag");
		summary("shader", "Aurora.frag");
		TwoScreens.show(On.OURS, On.OTHER);
		screen.pause().resume();
		summary("lock_screen_shader", app.getString(
				R.string.lock_screen_other));
		assertFalse(row("lock_screen_turn_on").isVisible());

		choose("lock_screen_shader", "Clock.frag");
		summary("lock_screen_shader", "Clock.frag");
		assertAndroidOpened();
		// Not chosen there.
		screen.pause().resume();
		Screens.until("the way", () -> row("lock_screen_turn_on").isVisible());
		assertEquals(app.getString(R.string.lock_screen_not_shown,
				"Clock.frag"), row("lock_screen_turn_on").getSummary()
				.toString());
		row("lock_screen_turn_on").performClick();
		assertAndroidOpened();

		TwoScreens.show(On.OURS, On.OURS);
		screen.pause().resume();
		Screens.until("no way", () -> !row("lock_screen_turn_on").isVisible());
		summary("lock_screen_shader", "Clock.frag");
	}

	@Test
	public void bothRowsHaveThePictureOfWhatRuns() {
		for (String name : List.of("Aurora.frag", "Clock.frag")) {
			keepPicture(name);
		}
		open();
		choose("shader", "Aurora.frag");
		picture("shader", true);
		picture("lock_screen_shader", true);
		TwoScreens.show(On.OTHER, On.SAME);
		screen.pause().resume();
		picture("shader", false);
		picture("lock_screen_shader", false);
	}

	@Test
	public void theReleaseHasNothingOfIt() throws Exception {
		WallpaperControlsActivityTest.Gate.open = false;
		open();
		summary("shader", app.getString(R.string.no_shader_selected));
		assertFalse(row("lock_screen_turn_on").isVisible());
		picture("shader", false);
		// The gate of the test does not reach what a layout reads.
		var xml = app.getResources().getXml(R.xml.preferences);
		while (!"lock_screen_shader".equals(xml.getAttributeValue(
				"http://schemas.android.com/apk/res/android", "key"))) {
			assertTrue(xml.next() != XmlPullParser.END_DOCUMENT);
		}
		assertEquals(R.bool.project_mode, xml.getAttributeResourceValue(
				"http://schemas.android.com/apk/res-auto",
				"isPreferenceVisible", 0));
	}

	private void two() {
		open();
		choose("shader", "Aurora.frag");
		summary("shader", "Aurora.frag");
		choose("lock_screen_shader", "Clock.frag");
		summary("lock_screen_shader", "Clock.frag");
	}

	private void open() {
		screen = screens.build(PreferencesActivity.class).setup();
	}

	private void assertAndroidOpened() {
		Intent opened = shadowOf(screen.get()).getNextStartedActivity();
		assertNotNull(opened);
		assertEquals(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER,
				opened.getAction());
	}

	private Preference row(String key) {
		shadowOf(Looper.getMainLooper()).idle();
		return ((PreferenceFragmentCompat) screen.get()
				.getSupportFragmentManager().getFragments().get(0))
				.findPreference(key);
	}

	private void summary(String key, String expected) {
		Screens.until(key + " says " + expected, () -> Objects.equals(
				expected, String.valueOf(row(key).getSummary())));
	}

	private void picture(String key, boolean there) {
		Screens.until("the picture of " + key, () -> there ==
				(ReflectionHelpers.getField(row(key), "picture") != null));
	}

	private List<String> choices(String key, int checked) {
		ShadowDialog.reset();
		row(key).performClick();
		Screens.until("the list", () -> ShadowDialog.getLatestDialog() != null);
		if (checked >= 0) {
			assertEquals(checked, list().getCheckedItemPosition());
		}
		List<String> names = new ArrayList<>();
		for (int i = 0; i < list().getAdapter().getCount(); ++i) {
			names.add(((DataRecords.ShaderInfo) list().getAdapter()
					.getItem(i)).getTitle());
		}
		return names;
	}

	private void choose(String key, String name) {
		choices(key, -1);
		pick(name);
	}

	// Of the list that is open.
	private void pick(String name) {
		ListView list = list();
		for (int i = 0; i < list.getAdapter().getCount(); ++i) {
			if (((DataRecords.ShaderInfo) list.getAdapter().getItem(i))
					.getTitle().equals(name)) {
				list.performItemClick(null, i, i);
				shadowOf(Looper.getMainLooper()).idle();
				return;
			}
		}
		throw new AssertionError(name);
	}

	private static ListView list() {
		return ((AlertDialog) ShadowDialog.getLatestDialog()).getListView();
	}

	private static String title() {
		return ((android.widget.TextView) ShadowDialog.getLatestDialog()
				.findViewById(androidx.appcompat.R.id.alertTitle)).getText()
				.toString();
	}

	private String same(String name) {
		return app.getString(R.string.same_as_wallpaper_named, name);
	}

	private static String entry(WallpaperSnapshots of) {
		return of.current().origin().toString();
	}

	private Projects projects() {
		return new Projects(app);
	}

	private File library(String name) {
		return new File(UserFilesProvider.getUserFilesDir(app), name);
	}

	private void write(String name) throws IOException {
		File file = library(name);
		assertTrue(file.getParentFile().isDirectory() ||
				file.getParentFile().mkdirs());
		Files.write(file.toPath(), SHADER.getBytes(StandardCharsets.UTF_8));
	}

	private void keepPicture(String name) {
		var png = new ByteArrayOutputStream();
		Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(
				Bitmap.CompressFormat.PNG, 100, png);
		Previews previews = projects().library().previews();
		assertTrue(ReflectionHelpers.<Boolean>callInstanceMethod(previews,
				"put", ClassParameter.from(ProjectPath.class,
						ProjectPath.of(name)),
				ClassParameter.from(String.class, "r"),
				ClassParameter.from(byte[].class, png.toByteArray())));
	}
}
