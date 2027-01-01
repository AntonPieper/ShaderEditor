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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.ShaderView;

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

	// First steps, which opens by itself, has controls. Beside the name of
	// another its Adjust only keeps its place until that one is built.
	@Test
	@Config(qualifiers = "w360dp-h780dp-port-xhdpi")
	public void besideATappedNameNothingIsOfTheShaderBefore()
			throws IOException {
		start();
		View adjust = screen.get().findViewById(R.id.bar_adjust);
		Screens.until("the first has controls",
				() -> adjust.getVisibility() == View.VISIBLE);
		Object library = ReflectionHelpers.getField(screen.get(), "screen");
		Adjusting before = ReflectionHelpers.getField(library, "adjusting");
		ProjectPath first = files().file().getPath();
		List<Integer> places = places();

		// Nothing of a.frag is read until the test lets it.
		var read = new CountDownLatch(1);
		ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
				"QUEUE").execute(() -> {
			try {
				read.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		int asked = engine().requested();
		files().open(files().key(), ProjectPath.of("Sun/a.frag"), false);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		try {
			assertEquals("a.frag", ((FileNameView) screen.get()
					.findViewById(R.id.bar_name)).getName());
			assertEquals(first, files().file().getPath());
			assertEquals(View.INVISIBLE, adjust.getVisibility());
			assertEquals(places, places());
		} finally {
			read.countDown();
		}
		runs("a.frag", asked);
		assertEquals(View.GONE, adjust.getVisibility());
		ends(false, false);

		// A build of the first that is told only now.
		ReflectionHelpers.<ProjectFileManager.Listener>getField(files(),
				"listener").onControls(first, before.controls(), Map.of());
		ends(false, false);

		// Its own controls it has again, once it runs.
		asked = engine().requested();
		files().open(files().key(), first, false);
		runs(first.getFileName(), asked);
		assertEquals(View.VISIBLE, adjust.getVisibility());
		assertEquals(places, places());
	}

	// Where each that stands in the bar begins and ends.
	private List<Integer> places() {
		var places = new ArrayList<Integer>();
		for (int id : new int[]{R.id.bar_code, R.id.bar_names,
				R.id.bar_adjust, R.id.bar_shaders}) {
			View view = screen.get().findViewById(id);
			places.add(view.getLeft());
			places.add(view.getRight());
		}
		return places;
	}

	private void check() throws IOException {
		start();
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

	private void start() throws IOException {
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
		// Else its plan could be taken for that of the next.
		Screens.built(screen);
	}

	private void open(String name) {
		int asked = engine().requested();
		files().open(files().key(), ProjectPath.of("Sun/" + name), false);
		runs(name, asked);
	}

	// Its plan is the engine's: what its build says comes after that, and
	// would take away what the test tells.
	private void runs(String name, int asked) {
		until(name + " runs", () -> files().file().getPath().getFileName()
				.equals(name) && engine().requested() != asked);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private ProjectFileManager files() {
		return ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen.get(), "screen"), "files");
	}

	private ShaderEngine engine() {
		return ((ShaderView) screen.get().findViewById(R.id.preview))
				.getEngine();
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
		width(narrow);
	}

	private void width(boolean narrow) {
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
