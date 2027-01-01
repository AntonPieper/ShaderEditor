package de.markusfisch.android.shadereditor.service;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.service.dreams.DreamService;
import android.view.View;
import android.view.ViewGroup;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.WallpaperControlsActivityTest;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.opengl.EngineHost;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// What the screensaver shows, and that it leaves the wallpaper alone.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = WallpaperControlsActivityTest.Gate.class)
public class ShaderDreamServiceTest {
	private static final ProjectPath MAIN = ProjectPath.of("Pond/main.frag");
	private static final String RED = shader("1.0, 0.0, 0.0");
	private static final String BLUE = shader("0.0, 0.0, 1.0");

	@Rule
	public final Screens screens = new Screens();
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final Application app = RuntimeEnvironment.getApplication();
	private Projects projects;
	private ShaderDreamService dream;
	private ShaderView made;

	@Before
	public void start() {
		projects = new Projects(app);
	}

	@After
	public void end() {
		if (dream != null) {
			// The database ends with the test: nothing may read it then.
			loaded();
			Screens.finishThreads(List.of(made));
			dream.onDestroy();
		}
		ShaderEditorApp.preferences.setBatterySaver(false);
		WallpaperControlsActivityTest.Gate.open = true;
	}

	@Test
	public void showsTheWallpapersSnapshot() throws IOException {
		install(RED);
		dream();
		shows(RED);
	}

	@Test
	public void aNewWallpaperTakesItsPlace() throws IOException {
		install(RED);
		dream();
		shows(RED);
		install(BLUE);
		ShaderEditorApp.preferences.setWallpaperShader(-1);
		shows(BLUE);
	}

	@Test
	public void showsTheShaderOfTheDatabaseThatWasChosen() {
		choose(BLUE);
		dream();
		shows(BLUE);
	}

	@Test
	public void withoutAWallpaperTheFirstStepsAndNothingIsSet()
			throws IOException {
		dream();
		shows(FirstSteps.text(app));
		assertFalse(ShaderEditorApp.preferences.getSharedPreferences()
				.contains(Preferences.WALLPAPER_SHADER));
	}

	// Picked in Android's own list: the app stored no choice.
	@Test
	public void aWallpaperPickedInAndroidIsShown() {
		// As in a new process: what another test chose is not known.
		ReflectionHelpers.setField(ShaderEditorApp.preferences,
				"wallpaperShaderId", 1L);
		Database.getInstance(app).getDataSource().shader.updateShader(1,
				BLUE, null, 1f);
		shadowOf(app).grantPermissions(
				"android.permission.SET_WALLPAPER_COMPONENT");
		ReflectionHelpers.callInstanceMethod(
				WallpaperManager.getInstance(app), "setWallpaperComponent",
				ReflectionHelpers.ClassParameter.from(ComponentName.class,
						new ComponentName(app,
								ShaderWallpaperService.class)));
		dream();
		shows(BLUE);
		assertFalse(ShaderEditorApp.preferences.getSharedPreferences()
				.contains(Preferences.WALLPAPER_SHADER));
	}

	// The refusal of the old one arrives while the new one is read.
	@Test
	public void aLateRefusalDoesNotReplaceTheNewWallpaper()
			throws IOException {
		install(RED);
		dream();
		shows(RED);
		install(BLUE);
		ShaderEditorApp.preferences.setWallpaperShader(-1);
		assertEquals(RED, given());
		settle(false);
		loaded();
		assertEquals(BLUE, given());
		// Its own refusal counts.
		settle(false);
		shows(FirstSteps.text(app));
	}

	@Test
	public void aDeletedShaderStaysTheOneSet() throws IOException {
		ShaderEditorApp.preferences.setWallpaperShader(4711);
		dream();
		shows(FirstSteps.text(app));
		assertEquals(4711, ShaderEditorApp.preferences.getWallpaperShader());
	}

	// The GPU's compiler refused it: the wallpaper finds out by itself.
	@Test
	public void whatTheGpuRefusesIsNotTakenFromTheWallpaper()
			throws IOException {
		install(RED);
		install(BLUE);
		dream();
		shows(BLUE);
		settle(false);
		shows(FirstSteps.text(app));
		assertTrue(new File(projects.wallpaper().current().folder(),
				MAIN.toString()).isFile());
		assertEquals(BLUE, installed());
	}

	@Test
	public void aRefusedOneLeavesWhatDrew() throws IOException {
		install(RED);
		dream();
		shows(RED);
		settle(true);
		projects.wallpaper().uninstall();
		choose(BLUE);
		shows(BLUE);
		settle(false);
		loaded();
		assertEquals(BLUE, given());
	}

	@Test
	public void aBrokenSnapshotShowsTheFirstStepsAndNoMessage()
			throws IOException {
		install(RED);
		Files.write(new File(projects.wallpaper().current().folder(),
				MAIN.toString()).toPath(), "#include \"none.glsl\"\n"
				.getBytes(StandardCharsets.UTF_8));
		dream();
		shows(FirstSteps.text(app));
		assertNull(ShadowToast.getLatestToast());
	}

	@Test
	public void isDimEndsWithATouchAndHearsNoMicrophone() {
		dream();
		assertFalse(dream.isInteractive());
		assertFalse(dream.isScreenBright());
		assertTrue(dream.isFullscreen());
		assertEquals(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
				View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY,
				dream.view().getSystemUiVisibility());
		EngineHost host = ReflectionHelpers.getField(dream.view(), "host");
		assertTrue(host.isWallpaper());
		assertFalse(host.hasMicrophone());
		assertNull(host.cameraOwner());
	}

	@Test
	public void drawsAtMostThirtyFramesASecond() {
		dream();
		assertEquals(30, limit());
		dream.view().setFrameRateLimit(60);
		assertEquals(30, limit());
		dream.view().setFrameRateLimit(12);
		assertEquals(12, limit());
	}

	@Test
	public void standsWhileBatterySaverIsOn() {
		dream();
		assertEquals(GLSurfaceView.RENDERMODE_CONTINUOUSLY, asked());
		saver(true);
		assertEquals(GLSurfaceView.RENDERMODE_WHEN_DIRTY, asked());
		saver(false);
		assertEquals(GLSurfaceView.RENDERMODE_CONTINUOUSLY, asked());
	}

	@Test
	public void endedItLoadsNothingMore() throws IOException {
		dream();
		shows(FirstSteps.text(app));
		dream.onDreamingStopped();
		dream.onDetachedFromWindow();
		assertNull(dream.view());
		choose(BLUE);
		saver(true);
		loaded();
		assertNull(dream.view());
	}

	@Test
	public void androidFindsItAndMayBindItAlone() {
		var found = app.getPackageManager().queryIntentServices(
				new Intent(DreamService.SERVICE_INTERFACE)
						.setPackage(app.getPackageName()), 0);
		assertEquals(1, found.size());
		var service = found.get(0).serviceInfo;
		assertEquals(ShaderDreamService.class.getName(), service.name);
		assertEquals(Manifest.permission.BIND_DREAM_SERVICE,
				service.permission);
		assertTrue(service.exported);
	}

	// Written off the main thread, as the wallpaper's loader does where
	// its shader is gone: Android tells the main thread later, also those
	// that stopped listening meanwhile.
	@Test
	public void aChangeToldAfterTheEndIsNothing() throws Exception {
		dream();
		shows(FirstSteps.text(app));
		Thread writer = new Thread(() ->
				ShaderEditorApp.preferences.setWallpaperShader(77));
		writer.start();
		writer.join();
		dream.onDreamingStopped();
		dream.onDetachedFromWindow();
		shadowOf(Looper.getMainLooper()).idle();
		assertNull(dream.view());
	}

	// Both refused, the second before the first steps drew.
	@Test
	public void twoRefusedStillEndInTheFirstSteps() throws IOException {
		install(RED);
		dream();
		shows(RED);
		settle(false);
		install(BLUE);
		ShaderEditorApp.preferences.setWallpaperShader(-1);
		shows(BLUE);
		settle(false);
		loaded();
		assertEquals(FirstSteps.text(app), given());
	}

	@Test
	public void showsItsOwnChoiceAndLeavesTheWallpaper() throws IOException {
		install(RED);
		own(BLUE);
		dream();
		shows(BLUE);
		assertEquals(RED, installed());
	}

	@Test
	public void goesOnFromTheWallpapersRuntimeAndSavesNone()
			throws IOException {
		install(RED);
		var wallpaper = projects.wallpaper();
		wallpaper.saveRuntime(wallpaper.current(), 5, null);
		dream();
		shows(RED);
		assertEquals(5, startsAt());
		ReflectionHelpers.callInstanceMethod(ReflectionHelpers.getField(
				dream.view().getEngine(), "inputs"), "showRuntime",
				ReflectionHelpers.ClassParameter.from(Object.class,
						ReflectionHelpers.getField(dream.view(),
								"runtimeOwner")),
				ReflectionHelpers.ClassParameter.from(long.class, 90L));
		assertEquals(90, dream.view().getRuntimeNanos());
		// Another one is shown, and it ends.
		install(BLUE);
		ShaderEditorApp.preferences.setWallpaperShader(-1);
		shows(BLUE);
		dream.onDreamingStopped();
		loaded();
		assertEquals(0, wallpaper.runtimeNanos(wallpaper.current()));
	}

	@Test
	public void withoutItsOwnChoiceItShowsTheWallpapersAgain()
			throws IOException {
		install(RED);
		own(BLUE);
		done(done -> projects.removeCopy(projects.screensaver(),
				done));
		dream();
		shows(RED);
	}

	@Test
	public void aBrokenChoiceShowsTheFirstSteps() throws IOException {
		install(RED);
		own(BLUE);
		Files.write(new File(projects.screensaver().current().folder(),
				MAIN.toString()).toPath(), "#include \"none.glsl\"\n"
				.getBytes(StandardCharsets.UTF_8));
		dream();
		shows(FirstSteps.text(app));
		assertEquals(RED, installed());
	}

	// The release, whose shaders are of the database.
	@Test
	public void showsItsOwnShaderOfTheDatabaseWhileThatIsThere()
			throws IOException {
		WallpaperControlsActivityTest.Gate.open = false;
		choose(RED);
		ShaderEditorApp.preferences.setScreensaverShader(
				Database.getInstance(app).getDataSource().shader
						.insertShader(BLUE, "Own", null, 1f));
		dream();
		shows(BLUE);
		dream.onDetachedFromWindow();
		ShaderEditorApp.preferences.setScreensaverShader(4711);
		dream();
		shows(FirstSteps.text(app));
	}

	// Where the shaders are files, the row and the list know nothing of it.
	@Test
	public void aShaderChosenInTheReleaseDoesNotLiveOnUnseen()
			throws IOException {
		ShaderEditorApp.preferences.setScreensaverShader(
				Database.getInstance(app).getDataSource().shader
						.insertShader(BLUE, "Own", null, 1f));
		dream();
		shows(FirstSteps.text(app));
	}

	@Test
	public void movesAFewPixelsEachMinuteWithoutGrowing() {
		dream();
		var seen = new java.util.HashSet<String>();
		for (int minute = 0; minute < 9; ++minute) {
			var at = (ViewGroup.MarginLayoutParams) dream.view()
					.getLayoutParams();
			// The same size wherever it is, over the whole window.
			assertEquals(-2 * ShaderDreamService.SHIFT,
					at.leftMargin + at.rightMargin);
			assertEquals(-2 * ShaderDreamService.SHIFT,
					at.topMargin + at.bottomMargin);
			assertTrue(at.leftMargin <= 0 && at.rightMargin <= 0 &&
					at.topMargin <= 0 && at.bottomMargin <= 0);
			seen.add(at.leftMargin + " " + at.topMargin);
			shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofMillis(ShaderDreamService.STEP));
		}
		assertEquals(9, seen.size());
		dream.onDreamingStopped();
		var left = dream.view().getLayoutParams();
		shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(ShaderDreamService.STEP));
		assertSame(left, dream.view().getLayoutParams());
	}

	// A still picture that reads covered is not drawn anew for a step.
	@Test
	public void aStepLeavesCoveredAsItWas() {
		dream();
		Object cover = ReflectionHelpers.getField(dream.view(), "cover");
		ReflectionHelpers.callInstanceMethod(cover, "watch",
				ReflectionHelpers.ClassParameter.from(Runnable.class,
						(Runnable) () -> {
						}));
		int[] before = looked(cover);
		for (int minute = 0; minute < 3; ++minute) {
			shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofMillis(ShaderDreamService.STEP));
			assertArrayEquals(before, looked(cover));
		}
	}

	// What covers the picture, looked at as before a drawing.
	private static int[] looked(Object cover) {
		shadowOf(Looper.getMainLooper()).idle();
		ReflectionHelpers.callInstanceMethod(cover, "onPreDraw");
		return ReflectionHelpers.callInstanceMethod(cover, "covered");
	}

	// As Android does once the window is there.
	private void dream() {
		dream = Robolectric.buildService(ShaderDreamService.class)
				.create().get();
		ReflectionHelpers.setField(DreamService.class, dream, "mWindow",
				screens.build(Activity.class).setup().get().getWindow());
		dream.onAttachedToWindow();
		made = dream.view();
	}

	private void shows(String text) {
		Screens.until("shown", () -> text.equals(given()));
	}

	// What the view was given last.
	private String given() {
		Object owner = ReflectionHelpers.getField(dream.view(),
				"runtimeOwner");
		if (owner == null) {
			return null;
		}
		return owner instanceof Preparation preparation
				? new String(preparation.files().get(MAIN).bytes(),
						StandardCharsets.UTF_8)
				: ReflectionHelpers.getField(owner, "text");
	}

	// The runtime that what it was given last starts at.
	private long startsAt() {
		Object shaders = ReflectionHelpers.getField(
				dream.view().getEngine(), "shaders");
		Object offer = ReflectionHelpers.callInstanceMethod(shaders,
				"newest");
		return ReflectionHelpers.getField(offer, "runtimeNanos");
	}

	private void settle(boolean drew) {
		dream.settled(dream.view().getEngine().requested(), drew);
	}

	// All that was asked for before was read and handed over.
	private static void loaded() {
		boolean[] done = {false};
		WallpaperSnapshotLoader.LOADER.execute(() -> new Handler(
				Looper.getMainLooper()).post(() -> done[0] = true));
		Screens.until("loaded", () -> done[0]);
	}

	private int limit() {
		return ReflectionHelpers.callInstanceMethod(ShaderView.class,
				dream.view(), "limit");
	}

	private int asked() {
		return ReflectionHelpers.getField(dream.view(),
				"requestedRenderMode");
	}

	private void saver(boolean on) {
		shadowOf(app.getSystemService(PowerManager.class))
				.setIsPowerSaveMode(on);
		new BatteryLevelReceiver().onReceive(app,
				new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
	}

	private void choose(String text) {
		ShaderEditorApp.preferences.setWallpaperShader(
				Database.getInstance(app).getDataSource().shader
						.insertShader(text, "Chosen", null, 1f));
	}

	private void install(String text) throws IOException {
		var preparation = prepared(text);
		done(done -> projects.setWallpaper(Copies.On.BOTH,
				preparation, MAIN, 1f, 0, null,
				null, (read, entry) -> OwnNumbers.NONE, null, done));
	}

	private void own(String text) throws IOException {
		var preparation = prepared(text);
		done(done -> projects.setCopy(projects.screensaver(), preparation,
				MAIN, 1f, 0,
				(read, entry) -> OwnNumbers.NONE, done));
	}

	private void done(java.util.function.Consumer<FileTexts.Callback<Said>>
			change) {
		boolean[] done = {false};
		change.accept(problem -> {
			assertNull(problem);
			done[0] = true;
		});
		Screens.until("changed", () -> done[0]);
	}

	private Preparation prepared(String text) throws IOException {
		File file = new File(folder.getRoot(), MAIN.toString());
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
		return Preparation.prepare(
				new DirectoryProjectFiles(folder.getRoot()), MAIN,
				ProjectLimits.DEFAULT, UniformTable.builtins());
	}

	private String installed() throws IOException {
		return new String(Files.readAllBytes(new File(projects.wallpaper()
				.current().folder(), MAIN.toString()).toPath()),
				StandardCharsets.UTF_8);
	}

	private static String shader(String colour) {
		return "precision mediump float;\nvoid main() {\n" +
				"\tgl_FragColor = vec4(" + colour + ", 1.0);\n}\n";
	}
}
