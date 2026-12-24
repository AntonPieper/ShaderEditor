package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

import org.junit.After;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.FindBar;
import de.markusfisch.android.shadereditor.widget.PassesSheet;

// A turn shows the open file again at once: all storage work waits for one
// thread, which these tests hold, so what shows meanwhile was not read.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class TurnKeepsFileTest {
	// More than any chain of the app's work is long.
	private static final int ROUNDS = 100;
	private static final String CODE = "void main() {}\n";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private CountDownLatch held;
	private File folder;

	@Before
	public void start() throws IOException {
		autoSave(false);
		// There is a file for the start to open, whatever the database has.
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		write(new File(folder, "main.frag"), CODE);
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		open("main.frag");
		work();
	}

	@After
	public void end() {
		letGo();
		// What waited would open the projects of this test in the next.
		work();
		autoSave(true);
	}

	@Test
	public void theFileIsThereWithWhatWasTypedAndItsQuality() {
		Document document = document();
		document.replace(0, 0, Text.of("// typed\n"));
		file().setQuality(.5f);
		String title = title();
		hold();
		// There and back, before anything else is done.
		for (int i = 0; i < 2; ++i) {
			ProjectFile before = file();
			screen.recreate();
			assertNotSame(before, file());
			assertShows(document);
			assertEquals(before.getPath(), file().getPath());
			assertEquals(.5f, file().getQuality(), 0f);
			assertTrue(file().isModified());
			assertEquals(title, title());
		}
		letGo();
		work();
		assertShows(document);
		document.undo();
		assertFalse(file().isModified());
	}

	@Test
	public void theCodeStaysHiddenOrShown() {
		hold();
		for (int i = 0; i < 2; ++i) {
			library().toggleCode();
			boolean visible = editor().isCodeVisible();
			for (int turn = 0; turn < 2; ++turn) {
				screen.recreate();
				assertShows(document());
				assertEquals(visible, editor().isCodeVisible());
			}
		}
	}

	@Test
	public void aShaderThatWasNotMovedStaysWithItsHiddenCode() {
		DataSource data = field(library(), "dataSource");
		long id = data.shader.insertShader(CODE, "Old one", null, .5f);
		ShaderManager shaders = field(library(), "shaderManager");
		shaders.selectShader(id);
		work();
		assertSame(shaders, library().open());
		if (editor().isCodeVisible()) {
			library().toggleCode();
		}
		hold();
		for (int i = 0; i < 2; ++i) {
			screen.recreate();
			shaders = field(library(), "shaderManager");
			assertSame(shaders, library().open());
			assertEquals(id, shaders.getSelectedShaderId());
			assertEquals("Old one", title());
			assertEquals(.5f, shaders.getQuality(), 0f);
			assertEquals(CODE.trim(), editor().getText().trim());
			assertFalse(editor().isCodeVisible());
		}
	}

	@Test
	public void aTurnDuringAWriteShowsItSavedOnceItIs() throws IOException {
		Document document = document();
		document.replace(0, 0, Text.of("// typed\n"));
		hold();
		file().save(true);
		screen.recreate();
		assertShows(document);
		letGo();
		work();
		assertShows(document);
		assertFalse(file().isModified());
		assertEquals(document.text().toString(), read(onDisk()));
	}

	// The one shown stays, and what was read then comes to nobody.
	@Test
	public void aTurnWhileAnotherFileIsReadKeepsTheOneShown()
			throws IOException {
		write(new File(folder, "other.frag"), CODE);
		Document document = document();
		ProjectPath path = file().getPath();
		hold();
		files().open(files().key(), ProjectPath.parse("other.frag").value(),
				false);
		screen.recreate();
		assertShows(document);
		letGo();
		work();
		assertShows(document);
		assertEquals(path, file().getPath());
	}

	@Test
	public void findStaysOpen() {
		ReflectionHelpers.callInstanceMethod(screen.get(), "find");
		TextView query = ReflectionHelpers.getField(find(), "field");
		query.setText("void");
		hold();
		screen.recreate();
		assertTrue(find().isOpen());
		query = ReflectionHelpers.getField(find(), "field");
		assertEquals("void", query.getText().toString());
	}

	@Test
	public void thePassesSheetStaysOpen() {
		PassesSheet passes = field(library(), "passes");
		passes.toggle();
		assertTrue(passes.wasOpen());
		hold();
		screen.recreate();
		passes = field(library(), "passes");
		assertTrue(passes.wasOpen());
	}

	@Test
	public void aFileDeletedMeanwhileIsShownAndSaidToBeGone() {
		Document document = document();
		String gone = screen.get().getString(R.string.conflict_gone,
				file().getTitle());
		assertTrue(onDisk().delete());
		screen.recreate();
		assertShows(document);
		until(() -> {
			TextView bar = screen.get().findViewById(R.id.conflict_text);
			return bar != null && gone.contentEquals(bar.getText());
		});
		assertShows(document);
	}

	@Test
	public void aFileWrittenMeanwhileIsReadBehindTheTextShown()
			throws IOException {
		String written = "// elsewhere\n" + CODE;
		Document document = document();
		hold();
		write(onDisk(), written);
		screen.recreate();
		assertShows(document);
		letGo();
		until(() -> written.equals(document.text().toString()));
		assertFalse(file().isModified());
	}

	@Test
	public void aFileOf16MiBIsNotReadAgain() throws IOException {
		String line = "// " + "x".repeat(60) + "\n";
		write(new File(folder, "large.frag"),
				line.repeat((16 << 20) / line.length()));
		open("large.frag");
		Document document = document();
		hold();
		screen.recreate();
		assertShows(document);
	}

	// As after "Don't keep activities" or the end of the process: a new
	// model, so the file is opened again, under its title until then.
	@Test
	public void aNewModelOpensTheFileAgain() {
		Document document = document();
		document.replace(0, 0, Text.of("// typed\n"));
		file().setQuality(.5f);
		String text = document.text().toString();
		String title = title();
		ProjectPath path = file().getPath();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		hold();
		screen = screens.build(MainActivity.class).create(state).start()
				.restoreInstanceState(state).postCreate(state).resume()
				.visible();
		assertNull(file());
		assertEquals(title, title());
		// Turned before it is there.
		screen.recreate();
		assertNull(file());
		assertEquals(title, title());
		// Until the library, which keeps its own, is read.
		assertEquals(.5f, ((NothingOpen) library().open()).state().quality(),
				0f);
		letGo();
		until(() -> file() != null);
		assertEquals(path, file().getPath());
		assertEquals(text, document().text().toString());
		assertTrue(file().isModified());
	}

	private void assertShows(Document document) {
		assertSame(file(), library().open());
		assertSame(document, document());
		assertSame(document, editor().findableCode() != null
				? editor().findableCode().getDocument() : null);
		assertEquals(View.GONE, screen.get().findViewById(R.id.no_file)
				.getVisibility());
	}

	// Nothing is read or written until letGo.
	private void hold() {
		CountDownLatch latch = new CountDownLatch(1);
		held = latch;
		storage().execute(() -> {
			try {
				latch.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
	}

	private void letGo() {
		if (held != null) {
			held.countDown();
			held = null;
		}
	}

	private void work() {
		for (int i = 0; i < ROUNDS; ++i) {
			round();
		}
	}

	private void until(BooleanSupplier done) {
		for (int i = 0; i < ROUNDS && !done.getAsBoolean(); ++i) {
			round();
		}
		assertTrue(done.getAsBoolean());
	}

	private static void round() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		try {
			storage().submit(() -> {
			}).get();
		} catch (InterruptedException | ExecutionException e) {
			throw new AssertionError(e);
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private static ExecutorService storage() {
		return ReflectionHelpers.getStaticField(Projects.class, "QUEUE");
	}

	private static void autoSave(boolean on) {
		var app = RuntimeEnvironment.getApplication();
		PreferenceManager.getDefaultSharedPreferences(app).edit()
				.putBoolean(Preferences.AUTO_SAVE, on).commit();
		ShaderEditorApp.preferences.update(app);
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	private LibraryScreen library() {
		return field(screen.get(), "screen");
	}

	private ProjectFileManager files() {
		return field(library(), "files");
	}

	private ProjectFile file() {
		return files().file();
	}

	private Document document() {
		return file().getProject().document(file().getPath());
	}

	private EditorFragment editor() {
		return field(screen.get(), "editorFragment");
	}

	private FindBar find() {
		return field(screen.get(), "findBar");
	}

	private String title() {
		return library().open().getTitle();
	}

	private void open(String name) {
		ProjectPath path = ProjectPath.parse(name).value();
		files().open(files().key(), path, false);
		until(() -> path.equals(file().getPath()));
	}

	private File onDisk() {
		return new File(folder, file().getPath().toString());
	}

	private static String read(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}

	private static void write(File file, String text) throws IOException {
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}
}
