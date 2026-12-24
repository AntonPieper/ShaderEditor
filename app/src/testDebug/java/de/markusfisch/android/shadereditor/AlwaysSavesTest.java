package de.markusfisch.android.shadereditor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.drawerlayout.widget.DrawerLayout;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.MainMenuManager;
import de.markusfisch.android.shadereditor.activity.managers.ProjectFile;
import de.markusfisch.android.shadereditor.activity.managers.ProjectFileManager;
import de.markusfisch.android.shadereditor.activity.managers.ShaderScreen;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Holdings;
import de.markusfisch.android.shadereditor.navigation.Latest;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.tuning.TuningSession;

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
		// Recent stands only where a folder holds a shader.
		File water = new File(folder, "Water");
		assertTrue(water.isDirectory() || water.mkdirs());
		write("Water/w.frag", CODE);
		assertTrue(new File(folder, "Water/w.frag").setLastModified(1000) &&
				new File(folder, "main.frag").setLastModified(1000) &&
				new File(folder, "other.frag").setLastModified(3000));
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

		pause(() -> !file().isModified());

		assertEquals(TYPED + CODE, read("main.frag"));
		// Also once another file was open, with what was typed there.
		open("other.frag");
		type(TYPED);
		open("main.frag");
		until("other.frag is saved", () -> (TYPED + CODE).equals(
				read("other.frag")));
		document().undo();
		assertEquals(CODE, document().text().toString());
		pause(() -> !file().isModified());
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
		pause(() -> file().isStuck());
		assertEquals("// theirs\n", read("main.frag"));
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
		pause(() -> file().isStuck());
		assertTrue(file().isStuck());
		assertEquals(CODE, read("main.frag"));

		document().replace(0, 1, Text.of(TYPED));
		pause(() -> !file().isModified());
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

	@Test
	public void whatIsSavedByItselfComesFirstInRecent() {
		openDrawer();
		steps("the files are listed", () -> listed().size() > 1);
		assertTrue(before(listed(), "other.frag", "main.frag"));
		closeDrawer();

		type(TYPED);
		pause(() -> !file().isModified());
		// Told while it is closed: once open, what is listed stands still.
		Object holdings = holdings();
		steps("the save is told", () -> {
			Latest later = field(holdings, "later");
			return before(paths(later), "main.frag", "other.frag");
		});

		openDrawer();
		assertTrue(before(listed(), "main.frag", "other.frag"));
	}

	// Read a while after a level shows: by steps of the looper's clock.
	private static void steps(String what, BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		for (int step = 0; !done.getAsBoolean(); ++step) {
			assertTrue("never came: " + what, step < 1000);
			main.poll(10);
			main.idleFor(Duration.ofMillis(10));
		}
	}

	private static boolean before(List<String> paths, String first,
			String second) {
		return paths.contains(first) &&
				paths.indexOf(first) < paths.indexOf(second);
	}

	private Object holdings() {
		Object source = ReflectionHelpers.callInstanceMethod(field(
				drawer(), "browser"), "folder");
		return source != null ? field(source, "holdings") : null;
	}

	private List<String> listed() {
		Holdings holdings = (Holdings) holdings();
		return paths(holdings != null ? holdings.latest() : null);
	}

	private static List<String> paths(Latest latest) {
		List<String> paths = new ArrayList<>();
		if (latest != null) {
			latest.all().forEach(entry -> paths.add(entry.path()));
		}
		return paths;
	}

	private Object drawer() {
		return field(field(screen.get(), "screen"), "drawer");
	}

	// Robolectric slides nothing: told as a slide tells it.
	private void openDrawer() {
		DrawerLayout layout = field(drawer(), "drawerLayout");
		for (DrawerLayout.DrawerListener told : new ArrayList<>(
				ReflectionHelpers.<List<DrawerLayout.DrawerListener>>getField(
						layout, "mListeners"))) {
			told.onDrawerStateChanged(DrawerLayout.STATE_SETTLING);
		}
		layout.openDrawer(ReflectionHelpers.<View>getField(drawer(),
				"drawer"), false);
	}

	private void closeDrawer() {
		DrawerLayout layout = field(drawer(), "drawerLayout");
		layout.closeDrawer(ReflectionHelpers.<View>getField(drawer(),
				"drawer"), false);
	}

	// Left at once: the first save that fails is the one of leaving.
	@Test
	public void aFailureOfLeavingIsToldOnceBackInFront() {
		type("\ud800");
		screen.pause();
		until("it failed", () -> file().isStuck());
		Object model = field(field(screen.get(), "screen"), "model");
		until("it is held", () -> field(model, "untold") != null);
		assertFalse(tells("main.frag"));

		screen.resume();
		until("it is told", () -> tells("main.frag"));
		assertNull(field(model, "untold"));
	}

	private boolean tells(String name) {
		TextView text = screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text);
		return text != null && text.getText().toString().contains(name);
	}

	private TuningSession tune(int line, int column) {
		Document document = document();
		int at = document.text().offsetOf(line, column);
		document.select(at, at);
		ShaderScreen shown = field(screen.get(), "screen");
		shown.tune();
		TuningSession session = field(shown, "tuning");
		assertNotNull(session);
		return session;
	}

	private void tunes(boolean two) {
		type("const float a = 1.0;\nconst float b = 2.0;\n");
		pause(() -> !file().isModified());
		TuningSession session = tune(0, 17);
		session.set("1.5");
		if (two) {
			assertNotNull(session.move(document().text().offsetOf(1, 17)));
			// Longer than any pause: it is left out while tuning.
			Shadows.shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofSeconds(6));
			assertTrue(file().isModified());
		}
		files().endTuning(true);
		assertFalse(files().isTuning());
		pause(() -> !file().isModified());
		assertTrue(read("main.frag").contains("1.5"));
	}

	@Test
	public void oneNumberTunedIsSavedAfterDone() {
		tunes(false);
	}

	@Test
	public void aNumberLeftBeforeDoneIsSavedAfterDone() {
		tunes(true);
	}

	// The main thread runs nothing between the tap and the numbers.
	@Test
	public void anOpeningThatLandsWhileTuningSavesItsNumbers() {
		type("const float a = 1.0;\nconst float b = 2.0;\n");
		pause(() -> !file().isModified());
		ask("main.frag");
		TuningSession session = tune(0, 17);
		session.set("1.5");
		assertNotNull(session.move(document().text().offsetOf(1, 17)));
		session.set("2.5");
		assertTrue(files().isTuning() && file().isModified());

		until("it landed", () -> !files().isTuning());
		until("it is saved", () -> !file().isModified());
		assertTrue(read("main.frag").startsWith(
				"const float a = 1.5;\nconst float b = 2.5;\n"));
	}

	@Test
	public void aFailedTuningOfAFileIsSavedAsDone() {
		failsTuning("main.frag", "nowhere.glsl", "2.5", "2.5");
	}

	// The file it reads fails, and what stands in the field is no number.
	@Test
	public void aFailedTuningInAProjectIsSavedAsDone() throws IOException {
		write("Water/part.glsl", "#include \"nowhere.glsl\"\n");
		open("Water/w.frag");
		failsTuning("Water/w.frag", "part.glsl", "-", "2.0");
	}

	private void failsTuning(String name, String include, String typed,
			String second) {
		String before = "#include \"" + include + "\"\nconst float a = ";
		type(before + "1.0;\nconst float b = 2.0;\n");
		pause(() -> !file().isModified());
		String saved = read(name);

		CountDownLatch builds = new CountDownLatch(1);
		ReflectionHelpers.<Executor>getField(file().getProject(),
				"anyWorker").execute(() -> {
			try {
				builds.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		TuningSession session = tune(1, 17);
		session.set("1.5");
		assertNotNull(session.move(document().text().offsetOf(2, 17)));
		TextView field = screen.get().findViewById(R.id.tuning_value);
		field.setText(typed);
		// The pause goes by while it is tuned: nothing else would save.
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(6));
		assertTrue(files().isTuning() && file().isModified());

		builds.countDown();
		until("it failed", () -> !files().isTuning());
		assertEquals(before + "1.5;\nconst float b = " + second + ";\n" +
				CODE, document().text().toString());
		until("it is saved", () -> !file().isModified());
		assertEquals(document().text().toString(), read(name));

		// A step for each number that was written.
		for (int step = second.equals("2.0") ? 1 : 2; step-- > 0; ) {
			assertFalse(document().text().toString().equals(saved));
			document().undo();
		}
		pause(() -> !file().isModified());
		assertEquals(saved, read(name));
	}

	private void type(String text) {
		document().replace(0, 0, Text.of(text));
	}

	// The clock is the looper's: no time passes.
	private void pause(BooleanSupplier answered) {
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(6));
		until("the save is answered", answered);
	}

	private static void until(String what, BooleanSupplier done) {
		Screens.until(what, done);
	}

	private void open(String name) {
		ask(name);
		// Also of the file already open: what is on its way ends a tuning.
		until(name, () -> field(files(), "coming") == null &&
				ProjectPath.of(name).equals(file().getPath()));
	}

	private void ask(String name) {
		ProjectFileManager files = files();
		ProjectPath path = ProjectPath.of(name);
		ReflectionHelpers.callInstanceMethod(field(screen.get(), "screen"),
				"openFile",
				ReflectionHelpers.ClassParameter.from(String.class,
						files.key()),
				ReflectionHelpers.ClassParameter.from(ProjectPath.class, path),
				ReflectionHelpers.ClassParameter.from(boolean.class, false));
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
