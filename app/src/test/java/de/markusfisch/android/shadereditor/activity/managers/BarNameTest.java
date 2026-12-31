package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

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
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// Where the bar would cut the name, Code and Shaders narrow to their tiles,
// and not where it has room, with the error sign or without.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, fontScale = 2f)
public class BarNameTest {
	private static final String LONG = "The reader of a very long name that " +
			"no bar of a phone has room for, at sunset.frag";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Test
	@Config(qualifiers = "w360dp-h780dp-port-xhdpi")
	public void onlyACutNameTakesTheAirOfTheEnds() throws IOException {
		check();
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xhdpi")
	public void onlyACutNameTakesTheAirOfTheEndsInLandscape()
			throws IOException {
		check();
	}

	private void check() throws IOException {
		File folder = ReflectionHelpers.callInstanceMethod(
				new Projects(RuntimeEnvironment.getApplication()).library(),
				"folder");
		new File(folder, "Sun").mkdirs();
		for (String name : new String[]{"a.frag", LONG}) {
			Files.write(new File(folder, "Sun/" + name).toPath(),
					"void main() {}\n".getBytes(StandardCharsets.UTF_8));
		}
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		open("a.frag");
		ends(false, false);
		ends(true, false);
		open(LONG);
		ends(false, true);
		ends(true, true);
		ends(false, true);
		open("a.frag");
		ends(false, false);
	}

	private void open(String name) {
		ProjectFileManager files = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen.get(), "screen"), "files");
		until("the library", () -> files.key() != null);
		files.open(files.key(), ProjectPath.of("Sun/" + name), false);
		until(name + " shown", () -> files.file() != null &&
				files.file().getPath().getFileName().equals(name));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// Tell of an error or none, as the picture does, and see Code and Shaders
	// as wide as ever, or as their tiles where their words are no wider.
	private void ends(boolean fails, boolean narrow) {
		ShaderViewManager pictures = ReflectionHelpers.getField(screen.get(),
				"shaderViewManager");
		ReflectionHelpers.<ShaderViewManager.Listener>getField(pictures,
				"listener").onInfoLog(fails
				? List.of(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR, "undeclared", null, 1))
				: List.of());
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertEquals(fails ? View.VISIBLE : View.GONE,
				screen.get().findViewById(R.id.bar_state).getVisibility());
		float density = screen.get().getResources().getDisplayMetrics()
				.density;
		int tile = screen.get().getResources()
				.getDimensionPixelSize(R.dimen.code_tile_width);
		for (int id : new int[]{R.id.bar_code, R.id.bar_shaders}) {
			ViewGroup sign = screen.get().findViewById(id);
			assertEquals(narrow
							? Math.max(tile, sign.getChildAt(1).getWidth())
							: Math.round(64 * density),
					sign.getWidth());
		}
	}
}
