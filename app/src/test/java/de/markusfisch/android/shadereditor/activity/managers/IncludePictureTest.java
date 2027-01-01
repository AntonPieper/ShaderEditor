package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertNull;

import androidx.core.util.Consumer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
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
				ReflectionHelpers.getField(view, "weatherListener");
		reads.accept(Set.of("weatherRain"));
		Object row = ReflectionHelpers.getField(ReflectionHelpers.getField(
				library, "controlPanel"), "weather");
		ReflectionHelpers.callInstanceMethod(row, "choose",
				ClassParameter.from(int.class, 1));

		write(projects, key, "fx/colour.glsl", "#define C vec4(0.5)\n");
		ProjectFileManager files = ReflectionHelpers.getField(library, "files");
		files.file().getProject().refresh(read ->
				((LibraryScreen) library).onEditPaused(""));
		Map<?, ?> owed = ReflectionHelpers.getField(looks, "tuned");
		until("built again", () -> asked(thumbnails) != null ||
				!owed.isEmpty());
		assertNull("of tried weather", asked(thumbnails));
		ReflectionHelpers.callInstanceMethod(row, "choose",
				ClassParameter.from(int.class, 0));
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
			List<Object> requests =
					ReflectionHelpers.getField(thumbnails, "requests");
			return requests.isEmpty() ? null : ReflectionHelpers.getField(
					ReflectionHelpers.<Object>getField(
							requests.get(requests.size() - 1), "callback"),
					"callback");
		}
	}

	private static void clear(Object thumbnails) {
		synchronized (thumbnails) {
			ReflectionHelpers.<List<?>>getField(thumbnails, "requests").clear();
		}
	}
}
