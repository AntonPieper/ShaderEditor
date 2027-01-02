package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.view.ViewGroup;

import androidx.core.util.Consumer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// A picture is of the files it was made of: when only an include changed,
// as by a pull, the run that shows it takes it anew.
@RunWith(RobolectricTestRunner.class)
public class IncludePictureTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void aChangedIncludeHasThePictureTakenAgain() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Object library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		ProjectPath main = ProjectPath.of("fx/main.frag");
		write(projects, key, "fx/colour.glsl", "#define C vec4(1.0)\n");
		write(projects, key, "fx/main.frag", "#include \"colour.glsl\"\n" +
				"void main() { gl_FragColor = C; }\n");

		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		drawer.openFile(key, main, null);
		Object view = ReflectionHelpers.getField(library, "shaderViewManager");
		Object engine = ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(view, "shaderView"), "getEngine");
		Object thumbnails = ReflectionHelpers.getField(engine, "thumbnails");
		Object looks = ReflectionHelpers.getField(library, "looks");
		until("the first picture asked for", () -> main.equals(
				ReflectionHelpers.getField(looks, "ranPath")) &&
				ReflectionHelpers.getField(looks, "undecided") == null &&
				asked(thumbnails) != null);
		asked(thumbnails).onThumbnail(new byte[]{1});
		until("the picture kept", () ->
				projects.previews(key).get(main) != null);
		clear(thumbnails);

		write(projects, key, "fx/colour.glsl", "#define C vec4(0.5)\n");
		ProjectFileManager files =
				ReflectionHelpers.getField(library, "files");
		files.file().getProject().refresh(read ->
				((LibraryScreen) library).onEditPaused(""));
		until("another picture asked for", () -> asked(thumbnails) != null);
	}

	// What the app takes a picture of is what a version is told by, also where
	// only the pass changed: it has none rather than one of other files.
	@Test
	public void aVersionHasThePictureOfItsFilesOnly() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Object library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		ProjectPath main = ProjectPath.of("fx/main.frag");
		ProjectPath pass = ProjectPath.of("fx/pass.frag");
		write(projects, key, "fx/pass.frag", "void main() {}\n");
		write(projects, key, "fx/main.frag", "#pragma se input \"pass.frag\"\n" +
				"uniform sampler2D pass;\nvoid main() {\n" +
				"\tgl_FragColor = texture2D(pass, vec2(0.0));\n}\n");
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		drawer.openFile(key, main, null);
		Object looks = ReflectionHelpers.getField(library, "looks");
		Object view = ReflectionHelpers.getField(library, "shaderViewManager");
		Object engine = ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(view, "shaderView"), "getEngine");
		Object thumbnails = ReflectionHelpers.getField(engine, "thumbnails");
		until("the picture asked for", () -> main.equals(
				ReflectionHelpers.getField(looks, "ranPath")) &&
				ReflectionHelpers.getField(looks, "undecided") == null &&
				asked(thumbnails) != null);
		// The first is of the shader, those behind it of its passes.
		asked(thumbnails, 0).onThumbnail(new byte[]{1});
		until("the picture kept", () ->
				projects.previews(key).get(main) != null);

		boolean[] chosen = {false};
		projects.setChosen(key, main, List.of(), Map.of(),
				problem -> chosen[0] = true);
		until("the value kept", () -> chosen[0]);
		kept();
		assertEquals(1, projects.versions(key).list(main).size());
		var first = projects.versions(key).list(main).get(0);
		assertArrayEquals(new byte[]{1}, projects.versions(key).bytes(main,
				first.picture()));

		write(projects, key, pass.toString(), "void main() { }\n");
		projects.setWallpaper(Copies.On.HOME, projects.library()
						.prepareSaved(main, UniformTable.builtins()), main, 1f, 0,
				main, null, (files, entry) -> OwnNumbers.NONE, null,
				problem -> chosen[0] = problem != null);
		until("the wallpaper", () -> !chosen[0]);
		kept();
		assertEquals(2, projects.versions(key).list(main).size());
		assertEquals("", projects.versions(key).list(main).get(0).picture());
	}

	@Test
	public void noPictureIsKeptOfTriedWeather() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Object library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		ProjectPath main = ProjectPath.of("fx/main.frag");
		write(projects, key, "fx/colour.glsl", "#define C vec4(1.0)\n");
		write(projects, key, "fx/main.frag", "#include \"colour.glsl\"\n" +
				"uniform float weatherRain;\n" +
				"void main() { gl_FragColor = C * weatherRain; }\n");
		NavigationDrawer drawer = ReflectionHelpers.getField(library, "drawer");
		drawer.openFile(key, main, null);
		Object view = ReflectionHelpers.getField(library, "shaderViewManager");
		Object engine = ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(view, "shaderView"), "getEngine");
		Object thumbnails = ReflectionHelpers.getField(engine, "thumbnails");
		Object looks = ReflectionHelpers.getField(library, "looks");
		until("first", () -> main.equals(
				ReflectionHelpers.getField(looks, "ranPath")) &&
				ReflectionHelpers.getField(looks, "undecided") == null &&
				asked(thumbnails) != null);
		asked(thumbnails).onThumbnail(new byte[]{1});
		until("kept", () -> projects.previews(key).get(main) != null);
		clear(thumbnails);
		Consumer<Set<String>> reads =
				ReflectionHelpers.getField(view, "triableListener");
		reads.accept(Set.of("weatherRain"));
		ViewGroup kinds = activity.findViewById(R.id.control_weather_kinds);
		kinds.getChildAt(1).performClick();

		write(projects, key, "fx/colour.glsl", "#define C vec4(0.5)\n");
		ProjectFileManager files = ReflectionHelpers.getField(library, "files");
		files.file().getProject().refresh(read ->
				((LibraryScreen) library).onEditPaused(""));
		Map<?, ?> owed = ReflectionHelpers.getField(looks, "tuned");
		until("built again", () -> asked(thumbnails) != null ||
				!owed.isEmpty());
		assertNull("of tried weather", asked(thumbnails));
		kinds.getChildAt(0).performClick();
		((LibraryScreen) library).onSheetOpens();
		until("it is taken then", () -> asked(thumbnails) != null);
	}

	// What is chosen for a control changes the picture and not one text.
	@Test
	public void aTunedControlHasThePictureTakenAgain() {
		Tuned dot = tunedWithThePanelBuilt();
		((LibraryScreen) dot.library).closeAdjust();
		until("another picture asked for", () ->
				asked(dot.thumbnails) != null);

		// One that could not be taken, as while the app is away, is owed
		// still.
		asked(dot.thumbnails).onThumbnail(null);
		clear(dot.thumbnails);
		((LibraryScreen) dot.library).onSheetOpens();
		until("it asked for again", () -> asked(dot.thumbnails) != null);
	}

	// Another file opened takes the panel away with no Done.
	@Test
	public void aTunedControlLeftOpenHasThePictureTakenWhenItRunsNext() {
		Tuned dot = tunedWithThePanelBuilt();
		write(dot.projects, dot.key, "other/main.frag",
				"void main() { gl_FragColor = vec4(1.0); }\n");
		ProjectPath other = ProjectPath.of("other/main.frag");
		dot.drawer.openFile(dot.key, other, null);
		ran(dot, other);
		asked(dot.thumbnails).onThumbnail(new byte[]{1});
		clear(dot.thumbnails);

		dot.drawer.openFile(dot.key, dot.main, null);
		ran(dot, dot.main);
	}

	private record Tuned(Object library, Projects projects, String key,
			ProjectPath main, NavigationDrawer drawer, Object looks,
			Object thumbnails) {
	}

	private static void ran(Tuned dot, ProjectPath path) {
		until(path + " and its picture asked for", () -> path.equals(
				ReflectionHelpers.getField(dot.looks, "ranPath")) &&
				ReflectionHelpers.getField(dot.looks, "undecided") == null &&
				asked(dot.thumbnails) != null);
	}

	// A shader with a picture kept, another value chosen in the panel, and
	// the panel's own build given to the engine, as when a finger does it.
	private Tuned tunedWithThePanelBuilt() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Object library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		ProjectPath main = ProjectPath.of("dot/main.frag");
		write(projects, key, "dot/main.frag",
				"#pragma se control min=0 max=1\n" +
				"const float SIZE = 0.25;\n" +
				"void main() { gl_FragColor = vec4(SIZE); }\n");

		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		drawer.openFile(key, main, null);
		ShaderViewManager view =
				ReflectionHelpers.getField(library, "shaderViewManager");
		Object engine = ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(view, "shaderView"), "getEngine");
		Tuned dot = new Tuned(library, projects, key, main, drawer,
				ReflectionHelpers.getField(library, "looks"),
				ReflectionHelpers.getField(engine, "thumbnails"));
		ran(dot, main);
		asked(dot.thumbnails).onThumbnail(new byte[]{1});
		until("the picture kept", () ->
				projects.previews(key).get(main) != null);
		clear(dot.thumbnails);

		until("its controls", () -> !IncludePictureTest.adjusting(library)
				.controls().isEmpty());
		Adjusting adjusting = adjusting(library);
		int before = view.given();
		adjusting.open();
		until("the panel's build", () -> view.given() > before);
		adjusting.choose(adjusting.controls().get(0), new double[]{0.75});
		return dot;
	}

	private static Adjusting adjusting(Object library) {
		return ReflectionHelpers.getField(library, "adjusting");
	}

	private static void write(Projects projects, String key, String path,
			String text) {
		boolean[] written = {false};
		projects.change(key, store -> {
			ProjectPath at = ProjectPath.of(path);
			var read = store.read(at);
			store.write(at, text.getBytes(StandardCharsets.UTF_8),
					read instanceof ProjectFiles.Content content
							? content.revision() : null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the file", () -> written[0]);
	}

	// The last picture asked of what runs, or null.
	private static ShaderEngine.ThumbnailCallback asked(Object thumbnails) {
		synchronized (thumbnails) {
			int size = ReflectionHelpers.<List<?>>getField(thumbnails,
					"requests").size();
			return size == 0 ? null : asked(thumbnails, size - 1);
		}
	}

	private static ShaderEngine.ThumbnailCallback asked(Object thumbnails,
			int number) {
		synchronized (thumbnails) {
			return ReflectionHelpers.getField(
					ReflectionHelpers.<Object>getField(
							ReflectionHelpers.<List<?>>getField(thumbnails,
									"requests").get(number), "callback"),
					"callback");
		}
	}

	// What was asked of the thread that keeps versions is done.
	private static void kept() {
		Screens.finish(ReflectionHelpers.<ExecutorService>getStaticField(
				Projects.class, "KEEPING"));
	}

	private static void clear(Object thumbnails) {
		synchronized (thumbnails) {
			ReflectionHelpers.<List<?>>getField(thumbnails, "requests").clear();
		}
	}
}
