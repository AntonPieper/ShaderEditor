package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

// Another file is shown once its pages are made: until then the file before
// is on screen, and keys go nowhere, as they are meant for the one asked for.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class SwitchWithPagesTest {
	private static final String DOCS =
			"/**\n * # Name\n * Some words.\n */\nvoid main() {}\n";

	@Rule
	public final Screens screens = new Screens();

	private final List<CountDownLatch> blocked = new ArrayList<>();

	private ActivityController<MainActivity> screen;
	private CodeView view;
	private Document before;
	private File folder;

	@Before
	public void start() throws IOException {
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		write(folder, "main.frag", "void main() {}\n");
		write(folder, "plain.frag", "void main() {}\n");
		write(folder, "docs.frag", DOCS);
		write(folder, "far.frag", (DOCS + "float f;\n").repeat(200));
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		view = screen.get().findViewById(R.id.code_view);
		view.setRendersDocs(true);
		open("main.frag");
		until("shown", () -> isShown("main.frag"));
		before = view.getDocument();
		view.requestFocus();
	}

	// Also of a test that failed: the first pages of all are made on one thread.
	@After
	public void goOn() {
		for (CountDownLatch free : blocked) {
			free.countDown();
		}
	}

	@Test
	public void aFileTappedTwiceComesOnceItsPagesAreMade() {
		CountDownLatch pages = block("soon");
		open("docs.frag");
		open("docs.frag");
		idle();
		assertTheKeysGoNowhere();
		assertTrue(isShown("main.frag"));
		pages.countDown();
		until("shown", () -> isShown("docs.frag"));
		assertTrue(isHidden(1));
		assertEquals(DOCS, view.getDocument().text().toString());
		assertTheKeysGoTo(view.getDocument());
	}

	// Also while it is read, before its pages can be asked for.
	@Test
	public void keysTypedRightAfterTheTapReachNoOtherFile() {
		open("docs.frag");
		assertTheKeysGoNowhere();
		until("shown", () -> isShown("docs.frag"));
		assertTheKeysGoTo(view.getDocument());
		Document docs = view.getDocument();
		// One in memory comes without reading.
		CountDownLatch pages = block("soon");
		open("main.frag");
		until("shown", () -> isShown("main.frag"));
		files().switchTo(path("docs.frag"));
		assertTheKeysGoNowhere();
		pages.countDown();
		until("shown", () -> isShown("docs.frag"));
		assertTheKeysGoTo(docs);
	}

	@Test
	public void aFileThatCannotBeOpenedLeavesTheKeysToTheOneShown() {
		open("gone.frag");
		assertTheKeysGoNowhere();
		until("failed", () -> !view.drops());
		assertTheKeysGoTo(before);
	}

	@Test
	public void aTapOnTheFileShownKeepsItsKeys() {
		open("docs.frag");
		open("main.frag");
		assertTheKeysGoTo(before);
	}

	private ShaderManager shaders() {
		return field(field(screen.get(), "screen"), "shaderManager");
	}

	private String saved(long id) {
		return Database.getInstance(screen.get()).getDataSource().shader
				.getShader(id).fragmentShader();
	}

	private long showShader(String text) {
		long id = Database.getInstance(screen.get()).getDataSource().shader
				.insertShader(text, "Old", null, 1f);
		shaders().selectShader(id);
		until("shown", () -> shaders().getSelectedShaderId() == id);
		before = view.getDocument();
		return id;
	}

	@Test
	public void keysForAFileReachNoShaderOfTheDatabase() {
		String key = files().key();
		long id = showShader("void main() {}\n");
		CountDownLatch pages = block("soon");
		files().open(key, path("docs.frag"), false);
		idle();
		assertTheKeysGoNowhere();
		pages.countDown();
		until("shown", () -> isShown("docs.frag"));
		assertEquals("void main() {}\n", saved(id));
	}

	// Whatever changed it, as a drop does.
	@Test
	public void aShaderChangedMeanwhileIsSavedWithItsOwnText() {
		String key = files().key();
		long id = showShader("void main() {}\n");
		files().open(key, path("docs.frag"), false);
		before.replace(0, 0, Text.of("// Mine\n"));
		until("shown", () -> isShown("docs.frag"));
		assertEquals("// Mine\nvoid main() {}\n", saved(id));
	}

	// It takes back what was asked for.
	@Test
	public void aRowTapOnTheFileShownGivesItsKeysBack() {
		CountDownLatch pages = block("soon");
		files().switchTo(path("docs.frag"));
		idle();
		files().switchTo(path("main.frag"));
		assertTheKeysGoTo(before);
		pages.countDown();
		awaitSoon();
		idle();
		assertTrue(isShown("main.frag"));
	}

	@Test
	public void undoAndRedoOfTheMenuDoAsTheKeysDo() {
		press(KeyEvent.KEYCODE_X);
		String text = before.text().toString();
		block("soon");
		open("docs.frag");
		idle();
		EditorFragment editor = field(files(), "editor");
		editor.undo();
		assertEquals(text, before.text().toString());
		before.undo();
		text = before.text().toString();
		editor.redo();
		assertEquals(text, before.text().toString());
	}

	@Test
	public void composingBegunBeforeTheTapEndsAndTheKeysComeBack() {
		InputConnection keyboard = view.onCreateInputConnection(
				new EditorInfo());
		keyboard.setComposingText("fo", 1);
		String text = before.text().toString();
		open("gone.frag");
		keyboard.setComposingText("foo", 1);
		keyboard.commitText("foo ", 1);
		keyboard.finishComposingText();
		assertEquals(text, before.text().toString());
		until("failed", () -> !view.drops());
		assertEquals(text, before.text().toString());
		assertTheKeysGoTo(before);
	}

	// The row reads the first bytes of a file before it asks for it.
	@Test
	public void keysTypedRightAfterATapInTheRowGoNowhere() throws IOException {
		Executor looks = FolderSource.LOOKS;
		List<Runnable> reads = new ArrayList<>();
		FolderSource.LOOKS = reads::add;
		try {
			RowFiles row = field(field(field(screen.get(), "screen"),
					"drawer"), "rowFiles");
			row.open(path("plain.frag"));
			idle();
			assertTheKeysGoNowhere();
			row.forgetTap();
			assertTheKeysGoTo(before);
			// A picture opens over the code, which stays.
			row.open(path("shot.png"));
			assertTheKeysGoNowhere();
			Files.write(new File(folder, "shot.png").toPath(), new byte[]{
					(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
			reads.remove(reads.size() - 1).run();
			idle();
			assertTheKeysGoTo(before);
			row.open(path("plain.frag"));
			reads.remove(reads.size() - 1).run();
			until("shown", () -> isShown("plain.frag"));
			assertTheKeysGoTo(view.getDocument());
		} finally {
			FolderSource.LOOKS = looks;
		}
	}

	@Test
	public void theFirstKeyThatGoesNowhereSaysWhatIsRead() {
		CountDownLatch pages = block("soon");
		files().openAt(path("docs.frag"), 1, 0);
		idle();
		assertNull(field(files(), "loading"));
		assertTheKeysGoNowhere();
		assertNotNull(field(files(), "loading"));
		pages.countDown();
		until("shown", () -> isShown("docs.frag"));
		assertNull(field(files(), "loading"));
	}

	@Test
	public void aShaderOfTheDatabaseComesOnceItsPagesAreMade() {
		long id = Database.getInstance(screen.get()).getDataSource().shader
				.insertShader(DOCS, "Old", null, 1f);
		ShaderManager shaders = field(field(screen.get(), "screen"),
				"shaderManager");
		CountDownLatch pages = block("soon");
		shaders.selectShader(id);
		idle();
		assertTheKeysGoNowhere();
		assertFalse(shaders.getSelectedShaderId() == id);
		pages.countDown();
		until("shown", () -> shaders.getSelectedShaderId() == id);
		assertEquals(DOCS, view.getDocument().text().toString());
		assertTrue(isHidden(1));
	}

	// A file opened after it is what is asked for last.
	@Test
	public void aShaderOfTheDatabaseComesNotOverTheFileAskedForLater() {
		long id = Database.getInstance(screen.get()).getDataSource().shader
				.insertShader(DOCS, "Old", null, 1f);
		ShaderManager shaders = field(field(screen.get(), "screen"),
				"shaderManager");
		CountDownLatch pages = block("soon");
		shaders.selectShader(id);
		open("plain.frag");
		until("shown", () -> isShown("plain.frag"));
		pages.countDown();
		awaitSoon();
		idle();
		assertTrue(isShown("plain.frag"));
		assertFalse(shaders.getSelectedShaderId() == id);
	}

	// It is in no row of the database: only what counts as unsaved is saved.
	@Test
	public void aSharedTextStaysUnsavedOnceItsPagesAreMade() {
		ShaderManager shaders = field(field(screen.get(), "screen"),
				"shaderManager");
		CountDownLatch pages = block("soon");
		ReflectionHelpers.callInstanceMethod(shaders, "openShared",
				ClassParameter.from(ShaderManager.Shared.class,
						new ShaderManager.Shared(DOCS, "Shared")));
		assertFalse("the one before", shaders.isModified());
		pages.countDown();
		until("shown", () -> DOCS.equals(
				view.getDocument().text().toString()));
		assertTrue(shaders.isModified());
	}

	// As by a pull while the app was away or another file was shown.
	@Test
	public void aFileMuchShorterThanWhenItWasLeftOpens() throws IOException {
		open("far.frag");
		until("shown", () -> isShown("far.frag"));
		Document far = view.getDocument();
		far.select(far.text().length(), far.text().length());
		view.bringCaretIntoView();
		assertTrue(view.scroll()[1] > 0);
		open("main.frag");
		until("shown", () -> isShown("main.frag"));
		write(folder, "far.frag", DOCS);
		screen.pause().stop().start().resume();
		until("read again", () -> DOCS.equals(files().file().getProject()
				.document(path("far.frag")).text().toString()));
		open("far.frag");
		until("shown", () -> isShown("far.frag"));
		assertEquals(DOCS, view.getDocument().text().toString());
		assertTrue(isHidden(1));
	}

	@Test
	public void aJumpFarBeyondTheEndOpensTheFile() {
		files().openAt(path("docs.frag"), 9000, 0);
		until("shown", () -> isShown("docs.frag"));
		assertTrue(isHidden(1));
	}

	// An error, Go to definition, a row of Uses.
	@Test
	public void aJumpShowsThePagesWhereItGoes() {
		CountDownLatch all = block("onAnalysisThread");
		files().openAt(path("far.frag"), 6 * 80 + 5, 0);
		until("shown", () -> isShown("far.frag"));
		assertTrue(view.getHeight() > 0);
		assertTrue("above", isHidden(6 * 79 + 1));
		assertTrue("below", isHidden(6 * 81 + 1));
		all.countDown();
	}

	// They are typed for the file asked for, which one does not see yet.
	private void assertTheKeysGoNowhere() {
		assertSame(before, view.getDocument());
		String text = before.text().toString();
		type();
		assertEquals(text, before.text().toString());
	}

	// A key, what a keyboard commits, composes and erases, and the row's
	// keys.
	private void type() {
		press(KeyEvent.KEYCODE_X);
		press(KeyEvent.KEYCODE_ENTER);
		InputConnection keyboard = view.onCreateInputConnection(
				new EditorInfo());
		keyboard.beginBatchEdit();
		keyboard.commitText("y", 1);
		keyboard.commitText("\n", 1);
		keyboard.setComposingText("z", 1);
		keyboard.finishComposingText();
		keyboard.endBatchEdit();
		keyboard.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_X));
		view.tab();
		EditorFragment editor = field(files(), "editor");
		editor.complete(";", 0);
	}

	private void press(int key) {
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
		view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
	}

	private void assertTheKeysGoTo(Document document) {
		assertSame(document, view.getDocument());
		// Below the page: before it a line of its own is made for a key.
		int length = document.text().length();
		document.select(length, length);
		press(KeyEvent.KEYCODE_X);
		view.onCreateInputConnection(new EditorInfo()).commitText("y", 1);
		assertEquals(length + 2, document.text().length());
	}

	private boolean isHidden(int line) {
		// As before each frame.
		view.computeScroll();
		return ReflectionHelpers.callInstanceMethod(CodeView.class, view,
				"hides", ClassParameter.from(int.class, line));
	}

	// Keeps a thread of the view until it is counted down.
	private CountDownLatch block(String thread) {
		CountDownLatch free = new CountDownLatch(1);
		blocked.add(free);
		run(thread, () -> {
			try {
				free.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		return free;
	}

	private void awaitSoon() {
		CountDownLatch done = new CountDownLatch(1);
		run("soon", done::countDown);
		try {
			done.await();
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	private void run(String thread, Runnable task) {
		ReflectionHelpers.callInstanceMethod(CodeView.class, view, thread,
				ClassParameter.from(Runnable.class, task));
	}

	private ProjectFileManager files() {
		return field(field(screen.get(), "screen"), "files");
	}

	private boolean isShown(String name) {
		return files().file() != null &&
				path(name).equals(files().file().getPath());
	}

	private void open(String name) {
		files().open(files().key(), path(name), false);
	}

	private static ProjectPath path(String name) {
		return ProjectPath.parse(name).value();
	}

	private static void write(File folder, String name, String text)
			throws IOException {
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}
}
