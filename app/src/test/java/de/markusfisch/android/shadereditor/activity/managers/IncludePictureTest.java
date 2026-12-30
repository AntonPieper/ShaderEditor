package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.List;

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

	// What is chosen for a control changes the picture and not one text.
	@Test
	public void aTunedControlHasThePictureTakenAgain() {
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

		until("its controls", () -> !IncludePictureTest.adjusting(library)
				.controls().isEmpty());
		Adjusting adjusting = adjusting(library);
		adjusting.open();
		adjusting.choose(adjusting.controls().get(0), new double[]{0.75});
		((LibraryScreen) library).closeAdjust();
		until("another picture asked for", () -> asked(thumbnails) != null);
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
