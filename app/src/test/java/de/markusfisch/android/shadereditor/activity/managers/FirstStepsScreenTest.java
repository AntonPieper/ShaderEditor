package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.MoveNote;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class FirstStepsScreenTest {
	private static final String NAME = "First steps.frag";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File folder;

	@Before
	public void forget() {
		// One database per process: each test is a new install.
		ReflectionHelpers.setStaticField(Database.class, "instance", null);
		ShaderEditorApp.preferences.setFirstStepsRow(0);
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
	}

	@Test
	public void aNewUserStartsWithItAndIsToldNothing() throws IOException {
		start();
		assertEquals(NAME, shown());
		assertEquals(FirstSteps.text(RuntimeEnvironment.getApplication()),
				read(NAME));
		assertNull(said(com.google.android.material.R.id.snackbar_text));
		assertEquals(0, ShaderEditorApp.preferences.getFirstStepsRow());
	}

	@Test
	public void anUpdateWithoutShadersSaysNothing() {
		hadTheApp(0);
		screen = screens.build(MainActivity.class).setup();
		Screens.until("the library was asked", () ->
				new File(folder.getParentFile(), folder.getName()).exists());
		Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
				"QUEUE"));
		Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
		assertNull(said(com.google.android.material.R.id.snackbar_text));
		assertFalse(new File(folder, NAME).exists());
	}

	@Test
	public void anUpdateOffersItOnceForOneShader() {
		update(1);
	}

	@Test
	public void anUpdateOffersItOnceForManyShaders() {
		update(512);
	}

	private void update(int shaders) {
		hadTheApp(shaders);
		start();
		assertEquals(RuntimeEnvironment.getApplication().getResources()
						.getQuantityString(R.plurals.library_moved, shaders,
								shaders),
				said(com.google.android.material.R.id.snackbar_text));
		assertEquals("First steps",
				said(com.google.android.material.R.id.snackbar_action));
		assertFalse(new File(folder, NAME).exists());
		screen.get().findViewById(
				com.google.android.material.R.id.snackbar_action)
				.performClick();
		await(NAME);
		assertEquals(shaders + 1, folder.listFiles(
				file -> file.getName().endsWith(".frag")).length);
	}

	// An error waits for the offer, as for every message with an action.
	@Test
	public void anErrorDoesNotTakeTheOffersPlace() {
		hadTheApp(1);
		start();
		String moved = said(com.google.android.material.R.id.snackbar_text);
		ShaderViewManager.Listener listener = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "shaderViewManager"),
				"listener");
		listener.onInfoLog(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "Wrong", null, 0)));
		// The bar slides.
		for (int i = 0; i < 12; ++i) {
			Shadows.shadowOf(android.os.Looper.getMainLooper())
					.idleFor(Duration.ofMillis(60));
		}
		assertEquals(moved,
				said(com.google.android.material.R.id.snackbar_text));
		assertNotNull(offer());
		// The offer's ten seconds, then the error, which goes by itself.
		boolean told = false;
		for (int i = 0; !told && i < 200; ++i) {
			Shadows.shadowOf(android.os.Looper.getMainLooper())
					.idleFor(Duration.ofMillis(100));
			String text = said(
					com.google.android.material.R.id.snackbar_text);
			told = text != null && text.contains("Wrong");
		}
		assertTrue(told);
	}

	@Test
	public void askedAgainItIsWrittenAnewButNeverOver() throws IOException {
		start();
		File file = new File(folder, NAME);
		Files.write(new File(folder, "other.frag").toPath(),
				"void main() {}\n".getBytes(StandardCharsets.UTF_8));
		Files.write(file.toPath(), "void main() {} // mine\n"
				.getBytes(StandardCharsets.UTF_8));
		ask();
		await(NAME);
		assertEquals("void main() {} // mine\n", read(NAME));
		assertTrue(file.delete());
		ask();
		Screens.until("written anew", file::exists);
		await(NAME);
		assertEquals(FirstSteps.text(RuntimeEnvironment.getApplication()),
				read(NAME));
	}

	// From the settings of the wallpaper there is no main screen yet.
	@Test
	public void aScreenThatStartsForItShowsIt() {
		hadTheApp(1);
		screen = screens.build(MainActivity.class,
				new Intent(FirstSteps.ACTION)).setup();
		await(NAME);
	}

	@Test
	public void theRowOfTheSettingsAsksTheMainScreen() {
		PreferencesActivity settings = screens.build(
				PreferencesActivity.class).setup().get();
		Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
		PreferenceFragmentCompat rows = (PreferenceFragmentCompat) settings
				.getSupportFragmentManager().getFragments().get(0);
		Preference row = rows.findPreference("first_steps");
		assertNotNull(row);
		assertTrue(row.isVisible());
		row.performClick();
		Intent next = Shadows.shadowOf(settings).getNextStartedActivity();
		assertEquals(FirstSteps.ACTION, next.getAction());
		assertEquals(MainActivity.class.getName(),
				next.getComponent().getClassName());
		assertTrue(settings.isFinishing());
	}

	@Test
	public void aTurnKeepsTheOffer() {
		hadTheApp(1);
		start();
		screen.recreate();
		Screens.until("offered again", () -> offer() != null);
		// Once used, it is not offered again.
		offer().performClick();
		await(NAME);
		screen.recreate();
		await(NAME);
		assertNull(offer());
	}

	// The first write failed, and the database's shader is gone or
	// changed before the next start: what is there then is the user's.
	@Test
	public void afterAFailedWriteADeletedRowsSuccessorIsNotTakenAsMoved()
			throws IOException {
		DataSource data = failedFirstWrite();
		data.shader.getShaders(false).forEach(
				shader -> data.shader.removeShader(shader.id()));
		long own = data.shader.insertShader("void main() {}\n", "Mine", null,
				1f);
		install(data);
		assertNull(note().moved(own));
	}

	@Test
	public void afterAFailedWriteAChangedRowIsNotTakenAsMoved()
			throws IOException {
		DataSource data = failedFirstWrite();
		long row = data.shader.getFirstShaderId();
		data.shader.updateShader(row, "void main() {}\n", null, 1f);
		install(data);
		assertNull(note().moved(row));
	}

	@Test
	public void afterAFailedWriteTheUnchangedRowGetsItsFile()
			throws IOException {
		DataSource data = failedFirstWrite();
		install(data);
		assertEquals(NAME, note().moved(data.shader.getFirstShaderId())
				.toString());
	}

	// A file where the library's folder would be.
	private DataSource failedFirstWrite() throws IOException {
		assertTrue(folder.getParentFile().isDirectory() ||
				folder.getParentFile().mkdirs());
		Files.write(folder.toPath(), new byte[0]);
		DataSource data = Database.getInstance(
				RuntimeEnvironment.getApplication()).getDataSource();
		install(data);
		assertTrue(ShaderEditorApp.preferences.getFirstStepsRow() != 0);
		assertTrue(folder.delete());
		return data;
	}

	private static void install(DataSource data) {
		FirstSteps.install(RuntimeEnvironment.getApplication(),
				new Projects(RuntimeEnvironment.getApplication()), data);
		Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
				"QUEUE"));
		Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
	}

	private static MoveNote note() {
		return new Projects(RuntimeEnvironment.getApplication()).library()
				.note();
	}

	private View offer() {
		View view = screen.get().findViewById(
				com.google.android.material.R.id.snackbar_action);
		return view != null && view.isShown() ? view : null;
	}

	// What the three steps of the text say to touch, and what comes of it.
	@Test
	public void theThreeStepsWork() {
		// Without the feature there is no wallpaper to offer.
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getPackageManager()).setSystemFeature(
				PackageManager.FEATURE_LIVE_WALLPAPER, true);
		start();
		MainActivity activity = screen.get();
		screen.visible();
		// A first start shows the picture in Full screen: leave it.
		Frame frame = ReflectionHelpers.getField(
				ReflectionHelpers.getField(activity, "screen"), "frame");
		frame.fullScreen().end();
		idle();

		// 1: Code, and the picture has the screen to itself.
		ArrayList<View> word = new ArrayList<>();
		activity.findViewById(R.id.bar_code).findViewsWithText(word,
				activity.getString(R.string.code), View.FIND_VIEWS_WITH_TEXT);
		assertEquals(1, word.size());
		Screens.until("there is a picture", () -> frame.canFullScreen());
		activity.findViewById(R.id.bar_code).performClick();
		idle();
		assertTrue(frame.fullScreen().isActive());
		frame.fullScreen().end();
		idle();

		// 2: the 5 after RINGS, then Tune.
		CodeView code = find(activity.getWindow().getDecorView());
		int five = code.getDocument().text().toString()
				.indexOf("RINGS = 5;") + "RINGS = ".length();
		code.getDocument().select(five + 1, five + 1);
		idle();
		TextView tune = activity.findViewById(R.id.tune);
		assertEquals(activity.getString(R.string.tune_offer),
				tune.getText().toString());
		assertEquals(View.VISIBLE, tune.getVisibility());

		// 3: the name, then Wallpaper.
		assertEquals("First steps.frag", ((TextView) activity.findViewById(
				R.id.bar_name)).getText().toString());
		activity.findViewById(R.id.bar_names).performClick();
		String wallpaper = activity.getString(R.string.wallpaper);
		Screens.until(wallpaper + " is shown", () -> {
			// The sheet slides.
			Shadows.shadowOf(android.os.Looper.getMainLooper())
					.idleFor(Duration.ofMillis(60));
			ArrayList<View> found = new ArrayList<>();
			activity.getWindow().getDecorView().findViewsWithText(found,
					wallpaper, View.FIND_VIEWS_WITH_TEXT);
			return found.stream().anyMatch(view -> view.isShown() &&
					view instanceof Button);
		});
	}

	private static void idle() {
		Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
	}

	private static CodeView find(View view) {
		if (view instanceof CodeView code) {
			return code;
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				CodeView code = find(group.getChildAt(i));
				if (code != null) {
					return code;
				}
			}
		}
		return null;
	}

	// As somebody who updates: a database with their shaders.
	private void hadTheApp(int shaders) {
		DataSource data = Database.getInstance(
				RuntimeEnvironment.getApplication()).getDataSource();
		data.shader.getShaders(false).forEach(
				shader -> data.shader.removeShader(shader.id()));
		ShaderEditorApp.preferences.setFirstStepsRow(0);
		for (int i = 0; i < shaders; ++i) {
			data.shader.insertShader("void main() {}\n", "Mine " + i, null,
					1f);
		}
	}

	private void start() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
	}

	private void ask() {
		screen.newIntent(new Intent(FirstSteps.ACTION));
	}

	private void await(String name) {
		Screens.until(name + " is open", () -> name.equals(shown()));
	}

	private String shown() {
		Object open = ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "screen"), "open");
		return open instanceof ProjectFile file
				? file.getPath().toString()
				: null;
	}

	private String said(int id) {
		View view = screen.get().findViewById(id);
		return view instanceof TextView text ? text.getText().toString()
				: null;
	}

	private String read(String name) throws IOException {
		return new String(Files.readAllBytes(new File(folder, name)
				.toPath()), StandardCharsets.UTF_8);
	}
}
