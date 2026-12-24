package de.markusfisch.android.shadereditor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.PopupWindow;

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
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.MainMenuManager;
import de.markusfisch.android.shadereditor.activity.managers.ProjectFile;
import de.markusfisch.android.shadereditor.activity.managers.ProjectFileManager;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// Project mode, which debug builds are, saves by itself.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class AlwaysSavesTest {
	private static final String CODE = "void main() {}\n";
	private static final String TYPED = "// typed\n";
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File folder;

	@Before
	public void start() throws IOException {
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		assertTrue(folder.isDirectory() || folder.mkdirs());
		write("main.frag", CODE);
		write("other.frag", CODE);
		screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		open("main.frag");
	}

	@Test
	public void theMenuHasNoSave() {
		MainMenuManager menu = field(screen.get(), "mainMenuManager");
		menu.show(screen.get().findViewById(R.id.menu_btn));
		PopupWindow popup = field(menu, "popupWindow");
		assertEquals(View.GONE, popup.getContentView()
				.findViewById(R.id.save_shader).getVisibility());
	}

	@Test
	public void aPauseInTypingSavesAndUndoLeadsBack() throws IOException {
		type(TYPED);
		assertFalse(file().isStuck());
		assertEquals(CODE, read("main.frag"));

		pause();

		assertEquals(TYPED + CODE, read("main.frag"));
		// Also once another file was open, with what was typed there.
		open("other.frag");
		type(TYPED);
		open("main.frag");
		until("other.frag is saved", () -> (TYPED + CODE).equals(
				read("other.frag")));
		document().undo();
		assertEquals(CODE, document().text().toString());
		pause();
		assertEquals(CODE, read("main.frag"));
	}

	@Test
	public void ctrlSSaves() {
		type(TYPED);
		screen.get().onKeyShortcut(KeyEvent.KEYCODE_S, new KeyEvent(0, 0,
				KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_S, 0,
				KeyEvent.META_CTRL_ON));
		until("it is saved", () -> (TYPED + CODE).equals(read("main.frag")));
	}

	@Test
	public void openingTheDrawerSaves() {
		type(TYPED);
		Object drawer = field(field(screen.get(), "screen"), "drawer");
		ReflectionHelpers.callInstanceMethod(field(drawer, "host"),
				"onOpening");
		until("it is saved", () -> (TYPED + CODE).equals(read("main.frag")));
	}

	// Nothing is written over what another app wrote until the user says
	// so, and then it is, as nothing else would ask for it.
	@Test
	public void keepMyEditsWrites() throws IOException {
		write("main.frag", "// theirs\n");
		type(TYPED);
		pause();
		assertEquals("// theirs\n", read("main.frag"));
		assertTrue(file().isStuck());
		ProjectFile.Outside outside = file().outside();
		assertNotNull(outside);

		file().resolve(outside, OpenProject.Choice.KEEP, null);

		until("it is saved", () -> (TYPED + CODE).equals(read("main.frag")));
		until("it is told", () -> !file().isStuck());
	}

	// As when the phone is full, while one goes on typing.
	@Test
	public void aSaveThatFailsIsMarkedAndTriedAgain() {
		// No file can hold half a surrogate pair.
		type("\ud800");
		pause();
		assertTrue(file().isStuck());
		assertEquals(CODE, read("main.frag"));
		List<String> told = field(file(), "toldPaused");
		assertEquals(1, told.size());

		document().replace(0, 1, Text.of(TYPED));
		pause();
		assertFalse(file().isStuck());
		assertEquals(TYPED + CODE, read("main.frag"));
	}

	@Test
	public void theJournalHoldsWhatWasTypedWhereAProcessEnds() {
		type(TYPED);
		OpenProject project = file().getProject();
		boolean[] held = {false};
		// Before any save: only what the journal has comes back.
		project.flush(() -> held[0] = true);
		until("the journal has it", () -> held[0]);
		assertEquals(CODE, read("main.frag"));
		project.close();
		ReflectionHelpers.setStaticField(Projects.class, "live", null);
		OpenProject[] again = {null};
		FileTexts.Callback<Projects.Opened> opened = got ->
				again[0] = got.project();
		new Projects(RuntimeEnvironment.getApplication()).openLibrary(opened);
		until("it is open again", () -> again[0] != null);
		boolean[] loaded = {false};
		again[0].load(MAIN, -1, problem -> loaded[0] = true);
		until("it is read", () -> loaded[0]);
		assertEquals(TYPED + CODE,
				again[0].document(MAIN).text().toString());
	}

	private void type(String text) {
		document().replace(0, 0, Text.of(text));
	}

	// The clock is the looper's: no time passes.
	private void pause() {
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(6));
		ProjectFile file = file();
		boolean[] done = {false};
		ReflectionHelpers.<Executor>getStaticField(
				Projects.class, "QUEUE").execute(() ->
				new Handler(Looper.getMainLooper()).post(() ->
						done[0] = true));
		until("storage is done", () -> done[0]);
		until("the file is settled", () ->
				file.getProject().settled(file.getPath()));
	}

	private static void until(String what, BooleanSupplier done) {
		Screens.until(what, done);
	}

	private void open(String name) {
		ProjectFileManager files = files();
		ProjectPath path = ProjectPath.of(name);
		ReflectionHelpers.callInstanceMethod(field(screen.get(), "screen"),
				"openFile",
				ReflectionHelpers.ClassParameter.from(String.class,
						files.key()),
				ReflectionHelpers.ClassParameter.from(ProjectPath.class, path),
				ReflectionHelpers.ClassParameter.from(boolean.class, false));
		until(name, () -> path.equals(file().getPath()));
	}

	private ProjectFileManager files() {
		return field(field(screen.get(), "screen"), "files");
	}

	private ProjectFile file() {
		return files().file();
	}

	private Document document() {
		return file().getProject().document(file().getPath());
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	private String read(String name) {
		try {
			return new String(Files.readAllBytes(new File(folder, name)
					.toPath()), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private void write(String name, String text) throws IOException {
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}
}
