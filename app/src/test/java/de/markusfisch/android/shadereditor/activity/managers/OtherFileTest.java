package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.os.Looper;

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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// The picture runs on while another file of its folder is in the editor.
// Whatever is handed to the engine starts it anew or recompiles it, so
// nothing may be, unless a text the picture is made of changed.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class OtherFileTest {
	private static final int ROUNDS = 100;

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File folder;

	@Before
	public void start() throws IOException {
		File library = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder = new File(library, "clock");
		folder.mkdirs();
		write("main.frag", "void main() {}\n");
		write("other.frag", "void main() { gl_FragColor = vec4(1.0); }\n");
		write("README.md", "# Clock\n");
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		open("main.frag");
	}

	@Test
	public void aReadmeAndBackLeaveThePictureAlone() {
		int given = pictures().given();
		switchTo("README.md");
		switchTo("main.frag");
		open("README.md");
		open("main.frag");
		assertEquals(given, pictures().given());
	}

	@Test
	public void typingInTheReadmeLeavesThePictureAlone() {
		int given = pictures().given();
		switchTo("README.md");
		type("More. ");
		switchTo("main.frag");
		assertEquals(given, pictures().given());
	}

	@Test
	public void leavingTheAppAtTheReadmeLeavesThePictureAlone() {
		switchTo("README.md");
		int given = pictures().given();
		screen.pause().stop();
		work();
		screen.start().resume();
		work();
		switchTo("main.frag");
		assertEquals(given, pictures().given());
	}

	@Test
	public void aTurnAtTheReadmeRunsTheShaderAndItStaysOnTheWayBack() {
		switchTo("README.md");
		RuntimeEnvironment.setQualifiers("+land");
		screen.configurationChange();
		Screens.awaitFirstFile(screen);
		until(() -> pictures().given() > 0);
		work();
		int given = pictures().given();
		switchTo("main.frag");
		assertEquals(given, pictures().given());
	}

	@Test
	public void anotherShaderOfTheFolderStartsNew() {
		int given = pictures().given();
		open("other.frag");
		assertEquals(given + 1, pictures().given());
		open("main.frag");
		assertEquals(given + 2, pictures().given());
	}

	@Test
	public void aChangedShaderRunsAlsoWhenTheReadmeCameRightAfter() {
		int given = pictures().given();
		type("// Changed.\n");
		switchTo("README.md");
		assertNotEquals(given, pictures().given());
		given = pictures().given();
		switchTo("main.frag");
		assertEquals(given, pictures().given());
	}

	@Test
	public void runStartsItAnew() {
		int given = pictures().given();
		((ShaderScreen) field(screen.get(), "screen")).run();
		work();
		assertTrue(pictures().given() > given);
	}

	private ShaderViewManager pictures() {
		return field(screen.get(), "shaderViewManager");
	}

	private ProjectFileManager files() {
		return field(field(screen.get(), "screen"), "files");
	}

	// As a tap on it in the drawer.
	private void open(String name) {
		ProjectPath path = ProjectPath.parse("clock/" + name).value();
		files().open(files().key(), path, false);
		await(path);
	}

	// As a tap on its tab.
	private void switchTo(String name) {
		ProjectPath path = ProjectPath.parse("clock/" + name).value();
		files().switchTo(path);
		await(path);
	}

	private void await(ProjectPath path) {
		until(() -> path.equals(files().file().getPath()));
		work();
	}

	// Typed at the start, and the editor's pause after it is over.
	private void type(String text) {
		ProjectFile file = files().file();
		file.getProject().document(file.getPath()).replace(0, 0,
				de.markusfisch.android.shadereditor.editor.Text.of(text));
		((ShaderScreen) field(screen.get(), "screen")).onEditPaused(
				((EditorFragment) field(screen.get(), "editorFragment"))
						.getText());
		work();
	}

	private void write(String name, String text) throws IOException {
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	private static void work() {
		for (int i = 0; i < ROUNDS; ++i) {
			round();
		}
	}

	private static void until(BooleanSupplier done) {
		for (int i = 0; i < ROUNDS && !done.getAsBoolean(); ++i) {
			round();
		}
		assertTrue(done.getAsBoolean());
	}

	private static void round() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		try {
			ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
					"QUEUE").submit(() -> {
			}).get();
		} catch (InterruptedException | ExecutionException e) {
			throw new AssertionError(e);
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}
}
