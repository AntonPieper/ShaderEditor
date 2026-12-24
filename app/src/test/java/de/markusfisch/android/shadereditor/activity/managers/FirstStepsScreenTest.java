package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.view.View;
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

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.Projects;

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
		ShaderEditorApp.preferences.setNewInstall(false);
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
		assertFalse(ShaderEditorApp.preferences.isNewInstall());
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

	// As somebody who updates: a database with their shaders.
	private void hadTheApp(int shaders) {
		DataSource data = Database.getInstance(
				RuntimeEnvironment.getApplication()).getDataSource();
		data.shader.getShaders(false).forEach(
				shader -> data.shader.removeShader(shader.id()));
		ShaderEditorApp.preferences.setNewInstall(false);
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
