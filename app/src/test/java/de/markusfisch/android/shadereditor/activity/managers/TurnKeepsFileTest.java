package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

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
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.widget.ShaderView;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.navigation.OpenedFrom;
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
		// There is a file for the start to open, whatever the database has.
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		write(new File(folder, "main.frag"), CODE);
		write(new File(folder, "other.frag"), CODE);
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		open("main.frag");
		work();
	}

	@After
	public void end() {
		letGo();
	}

	@Test
	public void theFileIsThereWithWhatWasTypedAndItsQuality()
			throws IOException {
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
		// The turn saved it, and Undo leads back over that.
		assertFalse(file().isModified());
		assertEquals("// typed\n" + CODE, read(onDisk()));
		document.undo();
		assertEquals(CODE, document.text().toString());
	}

	@Test
	public void aPageStaysAPageAndATextAText() throws IOException {
		write(new File(folder, "a.md"), "# A\n");
		open("a.md");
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

	// As a version left it whose eye hid the code of a shader.
	@Test
	@Config(sdk = 35)
	public void aStateWithTheCodeHiddenOpensWithTheCode() {
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		state.putBoolean(ShaderScreen.CODE_VISIBLE, false);
		screen = screens.build(MainActivity.class).create(state).start()
				.restoreInstanceState(state).postCreate(state).resume()
				.visible();
		until("a file open", () -> file() != null);
		work();
		assertTrue(editor().isCodeVisible());
	}

	@Test
	public void aShaderThatWasNotMovedStays() {
		DataSource data = field(library(), "dataSource");
		long id = data.shader.insertShader(CODE, "Old one", null, .5f);
		ShaderManager shaders = field(library(), "shaderManager");
		shaders.selectShader(id);
		work();
		assertSame(shaders, library().open());
		hold();
		for (int i = 0; i < 2; ++i) {
			screen.recreate();
			shaders = field(library(), "shaderManager");
			assertSame(shaders, library().open());
			assertEquals(id, shaders.getSelectedShaderId());
			assertEquals("Old one", title());
			assertEquals(.5f, shaders.getQuality(), 0f);
			assertEquals(CODE.trim(), editor().getText().trim());
			assertTrue(editor().isCodeVisible());
		}
	}

	// Its code strings are not this text's code: a turn wraps nothing in a
	// main().
	@Test
	public void aShaderHoldingShaderToyJsonKeepsItsText() {
		String json = "{\"Shader\":{\"renderpass\":[" +
				"{\"code\":\"void mainImage() {}\"}]}}";
		DataSource data = field(library(), "dataSource");
		long id = data.shader.insertShader(json, "Old one", null, 1f);
		((ShaderManager) field(library(), "shaderManager")).selectShader(id);
		work();
		assertEquals(json, editor().getText());
		screen.recreate();
		work();
		assertEquals(json, editor().getText());
	}

	@Test
	public void shaderToyJsonPastedOverCodeIsAskedAbout() {
		String json = "{\"Shader\":{\"renderpass\":[" +
				"{\"code\":\"void mainImage() {}\"}]}}";
		document().replace(0, document().text().length(), Text.of(json));
		// The analysis waits for a pause in typing.
		Screens.untilOnClock("the question",
				() -> field(library(), "importQuestion") != null);
		assertEquals(json, editor().getText());
	}

	@Test
	public void shaderToyJsonBelowCommentsIsAskedAbout() {
		// Longer than what is looked at first.
		String json = "// " + "a shader of the site; ".repeat(20) +
				"copied\n\n{\"Shader\":{\"renderpass\":[" +
				"{\"code\":\"void mainImage() {}\"}]}}";
		document().replace(0, document().text().length(), Text.of(json));
		// The analysis waits for a pause in typing.
		Screens.untilOnClock("the question",
				() -> field(library(), "importQuestion") != null);
		assertEquals(json, editor().getText());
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
		until("the bar of the deleted file", () -> {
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
		until("the text written", () -> written.equals(document.text().toString()));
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
		until("a file open", () -> file() != null);
		assertEquals(path, file().getPath());
		assertEquals(text, document().text().toString());
		assertFalse(file().isModified());
	}

	// What stood over the file comes back with it, also when the screen is
	// turned before that file is there; over another file it does not.
	@Test
	public void whatStoodOverTheFileWaitsForItOverATurn() {
		comesBack("main.frag");
	}

	@Test
	public void whatStoodOverTheFileStandsOverNoOther() {
		comesBack("other.frag");
	}

	private void comesBack(String shown) {
		document().replace(0, document().text().length(), Text.of(
				"{\"Shader\":{\"ver\":\"0.1\",\"info\":{},\"renderpass\":[" +
						"{\"code\":\"void mainImage() {}\"}]}}"));
		ReflectionHelpers.callInstanceMethod(library(), "askToImport",
				ClassParameter.from(String.class, "{}"));
		PassesSheet passes = field(library(), "passes");
		passes.toggle();
		String key = files().key();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		hold();
		screen = screens.build(MainActivity.class).create(state).start()
				.restoreInstanceState(state).postCreate(state).resume()
				.visible();
		screen.recreate();
		assertNull(file());
		assertNull(field(library(), "importQuestion"));
		boolean same = shown.equals("main.frag");
		if (!same) {
			files().open(key, ProjectPath.parse(shown).value(), false);
		}
		letGo();
		until("a file open", () -> file() != null);
		work();
		assertEquals(shown, file().getPath().toString());
		passes = field(library(), "passes");
		assertEquals(same, passes.wasOpen());
		assertEquals(same, field(library(), "importQuestion") != null);
	}

	// A file whose doc comments stand as pages is given to the editor once
	// those are made: what is asked for last is what shows.
	@Test
	public void aFileWithPagesShowsWithThemAlsoAfterATurn()
			throws IOException {
		String docs = "/**\n * # Name\n * Some words.\n */\n" + CODE;
		write(new File(folder, "a.frag"), docs + "// a\n");
		write(new File(folder, "b.frag"), docs + "// b\n");
		open("a.frag");
		assertTrue(hidesFirstLine());
		open("b.frag");
		hold();
		screen.recreate();
		assertEquals("b.frag", file().getPath().toString());
		until("its page", this::hidesFirstLine);
		letGo();
		work();
		// Both are in memory or not: the last one wins.
		files().switchTo(ProjectPath.parse("a.frag").value());
		files().switchTo(ProjectPath.parse("main.frag").value());
		until("main.frag", () ->
				file().getPath().toString().equals("main.frag"));
		work();
		assertEquals("main.frag", file().getPath().toString());
		assertEquals(CODE, document().text().toString());
		assertFalse(hidesFirstLine());
	}

	private boolean hidesFirstLine() {
		View view = screen.get().findViewById(R.id.code_view);
		// As before each frame, which is when the pages come in.
		view.computeScroll();
		return ReflectionHelpers.<Boolean>callInstanceMethod(view, "hides",
				ClassParameter.from(int.class, 0));
	}

	// The folder of a tap that a turn cut was open already, its file not.
	@Test
	public void aTapCutByATurnLeavesTheOpenFileToTheNextStart()
			throws Exception {
		String library = files().key();
		String other = otherFolder();
		open(other, "theirs.frag");
		// A start passes over a folder of the app's own with no unsaved text.
		document().replace(0, 0, Text.of("// typed\n"));
		open(library, "main.frag");
		work();
		ProjectHolds holds = field(library(), "holds");
		assertNull(holds.held(other));
		files().open(other, ProjectPath.parse("theirs.frag").value(), false);
		Screens.untilJust("the other folder held",
				() -> holds.held(other) != null);
		assertEquals("main.frag", file().getPath().toString());
		hold();
		screen.recreate();
		letGo();
		work();
		assertEquals(library, files().key());
		assertEquals("main.frag", file().getPath().toString());
		screen.pause().stop().destroy();
		work();
		screen = screens.build(MainActivity.class).setup();
		until("a file open", () -> file() != null);
		work();
		assertEquals("main.frag", file().getPath().toString());
	}

	// Android saves a screen as it stops, and not again when it is turned
	// while stopped: what came meanwhile is newer than what it saved.
	@Test
	@Config(sdk = 35)
	public void aFileThatCameAfterTheStopHasNothingOfTheOneBefore()
			throws IOException {
		write(new File(folder, "a.md"), "# A\n");
		write(new File(folder, "b.md"), "# B\n");
		String key = files().key();
		open("a.md");
		Bundle from = new Bundle();
		from.putString("page_key", key);
		from.putString("page_path", "a.md");
		tap("b.md", from);
		until("b.md open", () -> file().getPath().toString().equals("b.md"));
		work();
		assertFalse(editor().isCodeVisible());
		assertFalse(wayBack().isEmpty());
		hold();
		tap("main.frag", null);
		Bundle saved = new Bundle();
		screen.pause().stop().saveInstanceState(saved);
		letGo();
		work();
		assertEquals("main.frag", file().getPath().toString());
		assertTrue(editor().isCodeVisible());
		// As recreate(), but with the older state.
		var app = RuntimeEnvironment.getApplication();
		var older = new OlderState(saved);
		app.registerActivityLifecycleCallbacks(older);
		screen.recreate();
		app.unregisterActivityLifecycleCallbacks(older);
		work();
		assertEquals("main.frag", file().getPath().toString());
		assertTrue(editor().isCodeVisible());
		assertTrue(wayBack().isEmpty());
	}

	// Android starts a stopped app again with what its screen saved, though
	// the file shown went meanwhile: the newest comes, as after a removal in
	// sight, and the file has no tab anymore.
	@Test
	@Config(sdk = 35)
	public void aFileThatWentWhileStoppedGivesWayToTheNewest()
			throws IOException {
		File broken = new File(folder, "Broken");
		assertTrue(broken.mkdirs());
		write(new File(broken, "main.frag"), CODE);
		write(new File(broken, "notes.glsl"), "// notes\n");
		open("Broken/main.frag");
		work();
		open("Broken/notes.glsl");
		work();
		Bundle saved = new Bundle();
		screen.pause().stop().saveInstanceState(saved).destroy();
		work();
		// The process ends: a new one does not know which project is the
		// library.
		Screens.forgetProjects();
		assertTrue(new File(broken, "notes.glsl").delete());
		assertTrue(new File(folder, "other.frag").setLastModified(
				System.currentTimeMillis() + 60_000));
		screen = screens.build(MainActivity.class).setup(saved);
		until("a file open", () -> file() != null);
		work();
		assertEquals("other.frag", file().getPath().toString());
		open("Broken/main.frag");
		work();
		assertFalse(file().getProject().row().isEmpty());
		assertEquals(List.of("main.frag"), tabs());
	}

	// Behind a text that cannot change the picture there is none.
	@Test
	public void onlyTextThatMakesThePictureStandsOverIt()
			throws IOException {
		write(new File(folder, "a.md"), "# A\n");
		write(new File(folder, "b.wgsl"), "// b\n");
		for (int i = 0; i < 2; ++i) {
			open("a.md");
			assertGround(true);
			// Its page.
			library().toggleCode();
			assertGround(true);
			library().toggleCode();
			open("b.wgsl");
			assertGround(true);
			// Hidden, as under the controls, the picture is in sight.
			library().toggleCode();
			assertGround(false);
			library().toggleCode();
			assertGround(true);
			open("main.frag");
			assertGround(false);
			open("a.md");
			fullScreen().start();
			work();
			assertGround(false);
			fullScreen().end();
			work();
			assertGround(true);
			screen.recreate();
			work();
			assertGround(true);
			open("main.frag");
		}
	}

	private FullScreen fullScreen() {
		Frame frame = field(library(), "frame");
		return frame.fullScreen();
	}

	@Test
	public void noRateIsClaimedWhileThePictureRests() throws IOException {
		write(new File(folder, "a.md"), "# A\n");
		Frame ui = field(library(), "frame");
		ui.setFrameRate("60 fps");
		work();
		TextView line = screen.get().findViewById(R.id.bar_line);
		Screens.built(screen);
		assertEquals("60 fps", String.valueOf(line.getText()));
		open("a.md");
		ui.setFrameRate("60 fps");
		work();
		assertNotEquals("60 fps", String.valueOf(line.getText()));
		open("main.frag");
		ui.setFrameRate("60 fps");
		work();
		Screens.built(screen);
		assertEquals("60 fps", String.valueOf(line.getText()));
	}

	private void assertGround(boolean opaque) {
		ShaderView picture = screen.get().findViewById(R.id.preview);
		assertEquals(opaque, (boolean) ReflectionHelpers.getField(picture,
				"unseen"));
		Drawable ground = screen.get().findViewById(R.id.main_layout)
				.getBackground();
		if (opaque) {
			assertEquals(255, ((ColorDrawable) ground).getAlpha());
		} else {
			// Not a clear one, which would still be drawn over the picture;
			// it goes with the code it stands under.
			assertTrue(ground == null ||
					!screen.get().findViewById(R.id.main_layout).isShown());
		}
	}

	private Back<?> wayBack() {
		return field(library(), "back");
	}

	// As a link of the page from does, or the drawer without one.
	private void tap(String name, Bundle from) {
		ReflectionHelpers.callInstanceMethod(library(), "openFile",
				ClassParameter.from(String.class, files().key()),
				ClassParameter.from(ProjectPath.class,
						ProjectPath.parse(name).value()),
				ClassParameter.from(boolean.class, false),
				ClassParameter.from(Bundle.class, from),
				ClassParameter.from(OpenedFrom.class, null));
	}

	private String otherFolder() throws IOException {
		File dir = new File(RuntimeEnvironment.getApplication()
				.getExternalFilesDir(null), "elsewhere");
		dir.mkdirs();
		write(new File(dir, "theirs.frag"), CODE);
		Projects.Opened[] got = {null};
		new Projects(RuntimeEnvironment.getApplication()).openDirectory(dir,
				opened -> got[0] = opened);
		until("the project of the folder", () -> got[0] != null);
		String id = got[0].project().id();
		got[0].project().close();
		work();
		return id;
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

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	// The names in the row of files.
	private List<String> tabs() {
		Object keys = field(library(), "extraKeysManager");
		List<FileRow.Entry> entries = field(field(keys, "files"), "entries");
		return entries.stream().map(FileRow.Entry::name).toList();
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
		open(files().key(), name);
	}

	private void open(String key, String name) {
		ProjectPath path = ProjectPath.parse(name).value();
		files().open(key, path, false);
		until("the file opened", () -> key.equals(files().key()) &&
				path.equals(file().getPath()));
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

	private record OlderState(Bundle saved)
			implements Application.ActivityLifecycleCallbacks {
		@Override
		public void onActivityPostSaveInstanceState(Activity activity,
				Bundle state) {
			state.clear();
			state.putAll(saved);
		}

		@Override
		public void onActivityCreated(Activity activity, Bundle state) {
		}

		@Override
		public void onActivityStarted(Activity activity) {
		}

		@Override
		public void onActivityResumed(Activity activity) {
		}

		@Override
		public void onActivityPaused(Activity activity) {
		}

		@Override
		public void onActivityStopped(Activity activity) {
		}

		@Override
		public void onActivitySaveInstanceState(Activity activity, Bundle state) {
		}

		@Override
		public void onActivityDestroyed(Activity activity) {
		}
	}
}
