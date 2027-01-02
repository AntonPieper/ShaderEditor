package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// A pass file that runs through main.frag gets its picture with it.
@RunWith(RobolectricTestRunner.class)
public class PassPictureTest {

	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theRunAsksForThePictureOfEveryPass() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Object library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			store.write(ProjectPath.of("fx/blur.frag"),
					"void main() {}\n".getBytes(StandardCharsets.UTF_8),
					null);
			store.write(ProjectPath.of("fx/main.frag"),
					("#pragma se input \"blur.frag\"\n" +
							"uniform sampler2D blur;\n" +
							"void main() {\n" +
							"\tgl_FragColor = texture2D(blur, vec2(0.0));\n" +
							"}\n").getBytes(StandardCharsets.UTF_8),
					null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);

		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer, "browser");
		drawer.reread(key);
		browser.go(Level.folder(key, "fx"));
		until("the row", () -> browser.listing() != null &&
				browser.folder().project() != null &&
				browser.rows().stream()
						.anyMatch(row -> row.name().equals("main.frag")));
		Row row = browser.rows().stream()
				.filter(one -> one.name().equals("main.frag"))
				.findFirst().get();
		drawer.openFile(key, ProjectPath.of(row.key()), null);

		Object view = ReflectionHelpers.getField(library, "shaderViewManager");
		Object shaderView = ReflectionHelpers.getField(view, "shaderView");
		Object engine = ReflectionHelpers.callInstanceMethod(shaderView,
				"getEngine");
		Object thumbnails = ReflectionHelpers.getField(engine, "thumbnails");
		// Without a GL thread what was asked for stays asked.
		until("the pictures asked for", () -> asked(thumbnails)
				.contains("fx/blur.frag"));
	}

	// A pass that reads what was written draws something else: its picture is
	// an old one, though its own text is the same.
	@Test
	public void theSaveOfAReadPassAsksForTheReadersPicture() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Object library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			store.write(ProjectPath.of("fx/lamps.frag"),
					"void main() {}\n".getBytes(StandardCharsets.UTF_8),
					null);
			store.write(ProjectPath.of("fx/glow.frag"),
					reading("lamps").getBytes(StandardCharsets.UTF_8), null);
			store.write(ProjectPath.of("fx/main.frag"),
					reading("glow").getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);

		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		drawer.reread(key);
		drawer.openFile(key, ProjectPath.of("fx/main.frag"), null);

		Object view = ReflectionHelpers.getField(library, "shaderViewManager");
		Object shaderView = ReflectionHelpers.getField(view, "shaderView");
		Object engine = ReflectionHelpers.callInstanceMethod(shaderView,
				"getEngine");
		Object thumbnails = ReflectionHelpers.getField(engine, "thumbnails");
		until("the pictures asked for", () -> asked(thumbnails)
				.contains("fx/glow.frag"));
		synchronized (thumbnails) {
			ReflectionHelpers.<List<Object>>getField(thumbnails, "requests")
					.clear();
		}

		ProjectFileManager files =
				ReflectionHelpers.getField(library, "files");
		LibraryLooks looks = ReflectionHelpers.getField(library, "looks");
		looks.saved(key, files.file().getProject(),
				Set.of(ProjectPath.of("fx/lamps.frag")));

		until("the reader's picture asked for", () -> asked(thumbnails)
				.contains("fx/glow.frag"));
	}

	private static String reading(String pass) {
		return "#pragma se input \"" + pass + ".frag\"\n" +
				"uniform sampler2D " + pass + ";\n" +
				"void main() {\n" +
				"\tgl_FragColor = texture2D(" + pass + ", vec2(0.0));\n" +
				"}\n";
	}

	// The pass files pictures are asked of.
	private static List<String> asked(Object thumbnails) {
		List<String> files = new ArrayList<>();
		synchronized (thumbnails) {
			List<Object> requests =
					ReflectionHelpers.getField(thumbnails, "requests");
			for (Object request : requests) {
				Object file = ReflectionHelpers.getField(
						ReflectionHelpers.<Object>getField(request,
								"callback"), "file");
				files.add(String.valueOf(file));
			}
		}
		return files;
	}
}
