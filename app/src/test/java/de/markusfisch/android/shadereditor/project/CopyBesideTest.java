package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.os.Looper;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPausedLooper;

import android.app.Application;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.opengl.UniformTable;

// Save a copy from the long press, in the app's library (SPEC 3.3 rule 7).
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class CopyBesideTest {
	private static final String SHADER = """
			#version 300 es
			precision mediump float;
			#pragma se control min=0 max=1
			const float SIZE = 0.25;
			out vec4 color;
			void main() { color = vec4(SIZE); }
			""";

	private Projects projects;
	private OpenProject project;

	// The library's id outlives the storage of the test that read it.
	@Before
	public void open() throws ReflectiveOperationException {
		Field field = Projects.class.getDeclaredField("libraryId");
		field.setAccessible(true);
		field.set(null, null);
		projects = new Projects(RuntimeEnvironment.getApplication());
		projects.openLibrary(library -> project = library.project());
		until(() -> project != null);
	}

	private static void until(BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			main.poll(0);
		}
	}

	private void change(ProjectStore.Change[] done,
			Projects.Change change) {
		done[0] = null;
		projects.change(projects.libraryKey(), change,
				made -> done[0] = made);
		until(() -> done[0] != null);
	}

	private String read(String path) {
		String[] text = {null};
		change(new ProjectStore.Change[1], store -> {
			if (store.read(ProjectPath.of(path))
					instanceof ProjectFiles.Content content) {
				text[0] = new String(content.bytes(), StandardCharsets.UTF_8);
			}
			return new ProjectStore.Done(null);
		});
		return text[0];
	}

	// The copy at to, of what draws small and slow with SIZE chosen at from.
	private void copy(String from, String to, String entry, boolean folder)
			throws ReflectiveOperationException {
		ProjectStore.Change[] done = new ProjectStore.Change[1];
		change(done, store -> {
			store.write(ProjectPath.of(entry),
					SHADER.getBytes(StandardCharsets.UTF_8), null);
			PictureStore pictures = (PictureStore) storeOf();
			List<Control> controls = PassGraph.discover(new CapturedFiles(
					store, ProjectLimits.DEFAULT), ProjectPath.of(entry),
					ProjectLimits.DEFAULT, UniformTable.builtins()).controls;
			ChosenValues.keep(pictures, ProjectPath.of(entry), controls,
					Map.of(controls.get(0).key(), new double[]{0.75}));
			return new ProjectStore.Done(null);
		});
		boolean[] kept = {false, false};
		projects.setQuality(ProjectPath.of(entry), 0.5f,
				problem -> kept[0] = true);
		projects.setFrameRateLimit(ProjectPath.of(entry), 30,
				problem -> kept[1] = true);
		until(() -> kept[0] && kept[1]);

		Projects.Beside[] told = {null};
		projects.copyBeside(project.moment(), projects.libraryKey(),
				ProjectPath.of(from), ProjectPath.of(to), folder,
				UniformTable.builtins(), beside -> told[0] = beside);
		until(() -> told[0] != null);
		assertNull(told[0].problem());
	}

	private Object storeOf() {
		try {
			java.lang.reflect.Method store = Projects.class
					.getDeclaredMethod("store", String.class);
			store.setAccessible(true);
			return store.invoke(projects, projects.libraryKey());
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	private void isAsTuned(String entry) {
		assertEquals(SHADER.replace("0.25", "0.75"), read(entry));
		Projects.Looks[] looks = {null};
		projects.looks(ProjectPath.of(entry), got -> looks[0] = got);
		until(() -> looks[0] != null);
		assertEquals(new Projects.Looks(0.5f, 30), looks[0]);
	}

	// One test: the library of a process is opened once.
	@Test
	public void aCopyKeepsWhatWasTunedAndHowItDraws() throws Exception {
		copy("Sun", "Sun copy", "Sun/main.frag", true);

		isAsTuned("Sun copy/main.frag");

		copy("Sun.frag", "Sun copy.frag", "Sun.frag", false);

		isAsTuned("Sun copy.frag");
	}
}
