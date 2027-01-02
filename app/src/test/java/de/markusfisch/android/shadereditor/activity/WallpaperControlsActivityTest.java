package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.res.Resources;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.slider.Slider;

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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowResources;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// The panel Android opens as the wallpaper's settings.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, shadows = WallpaperControlsActivityTest.Gate.class)
public class WallpaperControlsActivityTest {
	@Implements(Resources.class)
	public static class Gate extends ShadowResources {
		public static boolean open = true;
		@RealObject
		private Resources real;

		@Implementation
		protected boolean getBoolean(int id) {
			return (id != R.bool.project_mode || open) &&
					Shadow.<Boolean>directlyOn(real,
							"android.content.res.Resources", "getBoolean",
							from(int.class, id));
		}
	}

	private static final ProjectPath MAIN = ProjectPath.of("Pond/main.frag");
	private static final String TEXT = """
			#pragma se control min=0 max=2
			uniform float time;
			#pragma se control min=0 max=1
			const float SIZE = 0.5;
			#pragma se control choices="Low, High"
			const int GLOW = 0;
			void main() {
				gl_FragColor = vec4(SIZE * float(GLOW) * time);
			}
			""";

	@Rule
	public final Screens screens = new Screens();

	private final Application app = RuntimeEnvironment.getApplication();
	private Projects projects;
	private File file;
	private ActivityController<WallpaperControlsActivity> screen;

	@Before
	public void start() {
		projects = new Projects(app);
	}

	@After
	public void end() {
		Gate.open = true;
	}

	@Test
	public void theWallpaperOffersNothingToTry() throws IOException {
		wallpaper(TEXT.replace("uniform float time;",
				"uniform float time;\nuniform vec3 daytime;"));
		install();
		open();
		assertEquals(View.GONE, screen.get().findViewById(R.id.control_try)
				.getVisibility());
	}

	@Test
	public void doneTurnsTheWallpaperAndNothingOfTheApp()
			throws IOException {
		wallpaper(TEXT);
		choose(0.25);
		install();
		String kept = chosen();
		ShaderEditorApp.preferences.setWallpaperShader(0);
		boolean[] told = {false};
		var listener = (android.content.SharedPreferences
				.OnSharedPreferenceChangeListener) (all, key) ->
				told[0] |= "shader".equals(key);
		ShaderEditorApp.preferences.getSharedPreferences()
				.registerOnSharedPreferenceChangeListener(listener);
		open();
		assertEquals("Pond", screen.get().getTitle().toString());
		// What the copy has is where a row goes back to.
		assertFalse(adjusting().anyChanged());
		assertEquals(0.25, value(1), 0);

		move(1, 0.75);
		move(2, 1);
		move(0, 1.5);
		done();

		assertEquals(TEXT.replace("0.5;", "0.75;").replace("GLOW = 0",
				"GLOW = 1"), copy());
		assertEquals(1.5f, projects.wallpaper().current().speed(), 0f);
		assertEquals(TEXT, read(file));
		assertEquals(kept, chosen());
		assertTrue(told[0]);
	}

	@Test
	public void backLeavesTheWallpaper() throws IOException {
		wallpaper(TEXT);
		install();
		var before = projects.wallpaper().current();
		open();
		move(1, 0.75);
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		assertTrue(screen.get().isFinishing());
		Screens.settle(screen.get());
		assertEquals(before, projects.wallpaper().current());
		assertEquals(TEXT, copy());
	}

	@Test
	public void resetAllGoesBackToWhatTheWallpaperHas() throws IOException {
		wallpaper(TEXT);
		choose(0.25);
		install();
		var before = projects.wallpaper().current();
		open();
		move(1, 0.75);
		move(0, 0.5);
		screen.get().findViewById(R.id.control_reset).performClick();
		assertEquals(0.25, value(1), 0);
		assertEquals(1, value(0), 0);
		// Nothing differs: nothing is written.
		done();
		assertEquals(before, projects.wallpaper().current());
	}

	@Test
	public void aTurnOfThePhoneKeepsWhatWasMoved() throws IOException {
		wallpaper(TEXT);
		install();
		open();
		move(0, 0.5);
		// Still under the finger.
		adjusting().move(adjusting().controls().get(1), Control.Value.of(0.75));
		for (int i = 0; i < 2; ++i) {
			screen.recreate();
			shown();
			assertEquals(0.5, value(0), 0);
			assertEquals(0.75, value(1), 0);
			assertTrue(adjusting().isChanged(adjusting().controls().get(1)));
		}
		done();
		assertEquals(TEXT.replace("0.5;", "0.75;"), copy());
		assertEquals(0.5f, projects.wallpaper().current().speed(), 0f);
	}

	@Test
	public void theGearOpensSettingsAndThePanelStays() throws IOException {
		wallpaper(TEXT);
		install();
		open();
		move(1, 0.75);
		Shadows.shadowOf(screen.get()).clickMenuItem(R.id.settings);
		assertSettings();
		screen.pause().stop().start().resume();
		Screens.settle(screen.get());
		assertFalse(screen.get().isFinishing());
		assertEquals(0.75, value(1), 0);
	}

	// Chosen in the settings: they are not opened again on the way back.
	@Test
	public void withAWallpaperWithoutControlsChosenThereItIsOver()
			throws IOException {
		wallpaper(TEXT);
		install();
		open();
		Shadows.shadowOf(screen.get()).clickMenuItem(R.id.settings);
		assertSettings();
		screen.pause().stop();
		wallpaper("void main() {}\n");
		install();
		screen.start().resume();
		Screens.until("over", () -> screen.get().isFinishing());
		assertNull(Shadows.shadowOf(app).getNextStartedActivity());
	}

	@Test
	public void aShaderWithoutControlsOpensSettings() throws IOException {
		wallpaper("void main() {}\n");
		install();
		assertOpensSettings();
	}

	@Test
	public void withNoCopySettingsOpen() {
		assertOpensSettings();
	}

	// Set after a file: its copy goes first, or the service would show it.
	@Test
	public void aShaderOfTheDatabaseOpensSettings() throws IOException {
		wallpaper(TEXT);
		install();
		boolean[] done = {false};
		projects.clearWallpaper(problem -> {
			assertNull(problem);
			ShaderEditorApp.preferences.setWallpaperShader(1);
			done[0] = true;
		});
		Screens.until("cleared", () -> done[0]);
		assertOpensSettings();
	}

	// Android's preview shows the copy before it is the wallpaper.
	@Test
	public void thePanelOpensWhileAnotherAppsWallpaperIsActive()
			throws IOException {
		wallpaper(TEXT);
		install();
		assertFalse(ShaderWallpaperService.isActive(app));
		open();
		move(1, 0.75);
		done();
		assertEquals(TEXT.replace("0.5;", "0.75;"), copy());
	}

	private static final String HUM = """
			#version 300 es
			precision highp float;
			#pragma se control min=0 max=1
			const float LOUD = 0.5;
			out vec4 c;
			void main() {
				c = vec4(LOUD);
			}
			""";

	// A wallpaper is silent.
	@Test
	public void controlsOfTheSoundAloneOpenSettings() throws IOException {
		wallpaper("#pragma se sound \"hum.frag\"\nvoid main() {}\n");
		write(new File(file.getParentFile(), "hum.frag"), HUM);
		assertEquals(1, controls().size());
		install();
		assertOpensSettings();
	}

	@Test
	public void thoseOfTheSoundAreNotInThePanel() throws IOException {
		wallpaper("#pragma se sound \"hum.frag\"\n" + TEXT);
		write(new File(file.getParentFile(), "hum.frag"), HUM);
		assertEquals(4, controls().size());
		install();
		open();
		assertEquals(3, adjusting().controls().size());
	}

	// It sets the clock of the picture all the same (SPEC 3.3).
	@Test
	public void theSpeedDeclaredInTheSoundsFileHasItsRow()
			throws IOException {
		wallpaper("#pragma se sound \"hum.frag\"\nvoid main() {}\n");
		write(new File(file.getParentFile(), "hum.frag"), HUM.replace(
				"out vec4 c;",
				"#pragma se control min=0 max=2\nuniform float time;\n" +
						"out vec4 c;"));
		install();
		open();
		assertEquals(1, adjusting().controls().size());
		assertEquals(Control.Kind.SPEED,
				adjusting().controls().get(0).kind());
	}

	@Test
	public void aChangedChoiceSaysWhatItWas() throws IOException {
		wallpaper(TEXT);
		install();
		open();
		View panel = screen.get().findViewById(R.id.control_list);
		button(panel, "High").performClick();
		assertEquals("High, was Low", String.valueOf(
				button(panel, "High").getContentDescription()));
		assertNull(button(panel, "Low").getContentDescription());
		button(panel, "Low").performClick();
		assertNull(button(panel, "High").getContentDescription());
		assertNull(button(panel, "Low").getContentDescription());
	}

	private static MaterialButton button(View in, String word) {
		if (in instanceof MaterialButton button) {
			return word.contentEquals(button.getText()) ? button : null;
		} else if (in instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				MaterialButton found = button(group.getChildAt(i), word);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	// Android takes the window away after the screen was destroyed, and
	// a finger on it lifts then: a number that needs a build has none.
	@Test
	public void backUnderAFingerEndsIt() throws IOException {
		wallpaper("""
				#pragma se control min=1 max=9
				const int N = 3;
				void main() {
					float a[N];
					a[0] = 1.0;
					gl_FragColor = vec4(a[0]);
				}
				""");
		install();
		var before = projects.wallpaper().current();
		open();
		Screens.settle(screen.get());
		View slider = slider(screen.get().findViewById(R.id.control_list));
		View top = screen.get().getWindow().getDecorView();
		int[] at = new int[2];
		slider.getLocationInWindow(at);
		for (int i = 5; i < 10; ++i) {
			top.dispatchTouchEvent(MotionEvent.obtain(0, i, i == 5
							? MotionEvent.ACTION_DOWN
							: MotionEvent.ACTION_MOVE,
					at[0] + slider.getWidth() * i / 10f,
					at[1] + slider.getHeight() / 2f, 0));
		}
		assertTrue(value(0) != 3);
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		screen.pause().stop().destroy();
		if (top.getParent() != null) {
			screen.get().getWindowManager().removeViewImmediate(top);
		}
		assertEquals(before, projects.wallpaper().current());
	}

	private static View slider(View in) {
		if (in instanceof ViewGroup group && !(in instanceof Slider)) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				View slider = slider(group.getChildAt(i));
				if (slider != null) {
					return slider;
				}
			}
		}
		return in instanceof Slider && in.isShown() ? in : null;
	}

	// The new screen reads what is installed behind the one on its way.
	@Test
	public void aTurnRightAfterDoneShowsWhatWasInstalled()
			throws IOException {
		wallpaper(TEXT);
		install();
		open();
		move(1, 0.75);
		screen.get().findViewById(R.id.control_done).performClick();
		screen.recreate();
		shown();
		assertEquals(TEXT.replace("0.5;", "0.75;"), copy());
		assertEquals(0.75, value(1), 0);
		assertFalse(adjusting().anyChanged());
		move(1, 0.25);
		done();
		assertEquals(TEXT.replace("0.5;", "0.25;"), copy());
	}

	@Test
	public void fromThePreviewOfTheLockScreenThePanelIsOfItsCopy()
			throws IOException {
		wallpaper(TEXT);
		install();
		File home = projects.wallpaper().current().folder();
		projects.setCopy(projects.lockScreen(), prepare(), MAIN, 1f, 0,
				projects.savedNumbers(UniformTable.builtins()),
				problem -> assertNull(problem));
		Screens.until("installed", () ->
				projects.lockScreen().current() != null);
		File lock = projects.lockScreen().current().folder();
		LiveWallpaper.pick(screens.build(Activity.class).setup().get(), true);
		try {
			open();
			move(1, 0.75);
			done();
			assertEquals(home, projects.wallpaper().current().folder());
			assertNotEquals(lock, projects.lockScreen().current().folder());
		} finally {
			LiveWallpaper.picked();
		}
	}

	@Test
	public void theReleaseOpensSettings() throws IOException {
		wallpaper(TEXT);
		install();
		Gate.open = false;
		assertOpensSettings();
	}

	private void assertOpensSettings() {
		screen = screens.build(WallpaperControlsActivity.class).create();
		// Android starts none that is over already.
		if (!screen.get().isFinishing()) {
			screen.start().resume();
		}
		Screens.until("over", () -> screen.get().isFinishing());
		assertSettings();
	}

	private void assertSettings() {
		Intent started = Shadows.shadowOf(app).getNextStartedActivity();
		assertEquals(PreferencesActivity.class.getName(),
				started.getComponent().getClassName());
	}

	private void open() {
		screen = screens.build(WallpaperControlsActivity.class).setup();
		shown();
	}

	private void shown() {
		Screens.until("the panel", () -> screen.get().findViewById(
				R.id.control_panel).getVisibility() == View.VISIBLE);
	}

	private void done() {
		screen.get().findViewById(R.id.control_done).performClick();
		Screens.until("answered", () -> !ReflectionHelpers
				.<Boolean>getField(screen.get(), "installing"));
		assertTrue(screen.get().isFinishing());
	}

	private Adjusting adjusting() {
		return ReflectionHelpers.getField(screen.get(), "adjusting");
	}

	private double value(int control) {
		return adjusting().value(adjusting().controls().get(control))
				.number();
	}

	private void move(int control, double value) {
		adjusting().choose(adjusting().controls().get(control),
				Control.Value.of(value));
	}

	private void wallpaper(String text) throws IOException {
		File folder = ReflectionHelpers.callInstanceMethod(
				projects.library(), "folder");
		file = new File(folder, MAIN.toString());
		file.getParentFile().mkdirs();
		write(file, text);
	}

	private static void write(File file, String text) throws IOException {
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private Preparation prepare() {
		return Preparation.prepare(new DirectoryProjectFiles(
				file.getParentFile().getParentFile()), MAIN,
				ProjectLimits.DEFAULT, UniformTable.builtins());
	}

	private void install() {
		boolean[] done = {false};
		projects.setWallpaper(Copies.On.BOTH,
				prepare(), MAIN, .5f, 30, MAIN, null,
				projects.savedNumbers(UniformTable.builtins()), null,
				problem -> {
			assertNull(problem);
			done[0] = true;
		});
		Screens.until("installed", () -> done[0]);
	}

	// Chosen in the app.
	private void choose(double size) {
		boolean[] done = {false};
		projects.openLibrary(opened -> projects.setChosen(
				opened.id(), MAIN, controls(),
				Map.of(new Control.Key(MAIN, "SIZE"), Control.Value.of(size)),
				problem -> done[0] = true));
		Screens.until("chosen", () -> done[0]);
	}

	private List<Control> controls() {
		return prepare().plan().controls();
	}

	private String chosen() throws IOException {
		StringBuilder kept = new StringBuilder();
		try (var all = Files.walk(app.getFilesDir().toPath())) {
			for (var path : (Iterable<java.nio.file.Path>) all.filter(
					one -> one.getFileName().toString().equals("controls"))
					.sorted()::iterator) {
				kept.append(path).append(read(path.toFile()));
			}
		}
		assertTrue(kept.length() > 0);
		return kept.toString();
	}

	private String copy() throws IOException {
		return read(new File(projects.wallpaper().current().folder(),
				MAIN.toString()));
	}

	private static String read(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}
}
