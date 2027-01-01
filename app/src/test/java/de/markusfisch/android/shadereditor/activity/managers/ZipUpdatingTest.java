package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import static de.markusfisch.android.shadereditor.Screens.until;

import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.core.util.Consumer;

import com.google.android.material.button.MaterialButton;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboCursor;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Supplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.service.TwoScreens;

/** A ZIP of a shader that came in a ZIP before. */
@RunWith(RobolectricTestRunner.class)
public class ZipUpdatingTest {
	private static final long DAY = 86_400_000L;
	private static final long NOON = 1_767_268_800_000L;
	private static final String MAIN = "uniform float low;\n" +
			"float tide(float x) { return sin(x) * low; }\n" +
			"void main() { gl_FragColor = vec4(tide(1.)); }\n";
	private static final String NEWER = MAIN.replace("sin(x)", "cos(x)");

	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Uri uri = Uri.parse("content://mail/7/tide.zip");
	private ActivityController<MainActivity> screen;
	// The drawer closed after lateFile held the shader back.
	private boolean codeSeen;

	@Before
	public void start() throws IOException {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		share(zip(0, "main.frag", MAIN, "sea.glsl", "s\n", "old.glsl", "o\n"));
		until("the chooser offers a folder", () -> enabled(R.id.chooser_use));
		in(R.id.chooser_use).performClick();
		until("it is unpacked", () -> file("main.frag").isFile());
		until("the chooser is gone", () -> in(R.id.chooser_use) == null &&
				job() == null);
	}

	@After
	public void forget() {
		for (String left : new String[]{"job", "last", "seen"}) {
			ReflectionHelpers.setStaticField(ZipOpening.class, left, null);
		}
	}

	private static byte[] zip(int days, String... files) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (int i = 0; i < files.length; i += 2) {
				ZipEntry entry = new ZipEntry("Low tide/" + files[i]);
				entry.setTime(NOON + days * DAY);
				zip.putNextEntry(entry);
				zip.write(files[i + 1].getBytes(StandardCharsets.UTF_8));
			}
		}
		return bytes.toByteArray();
	}

	private static byte[] newer() throws IOException {
		return zip(1, "main.frag", NEWER, "sea.glsl", "s\n", "new.glsl",
				"n\n");
	}

	private void share(byte[] zip) {
		share(() -> new ByteArrayInputStream(zip));
	}

	private void share(Uri uri, byte[] zip) {
		share(uri, () -> new ByteArrayInputStream(zip));
	}

	private void share(Supplier<InputStream> zip) {
		share(uri, zip);
	}

	private void share(Uri uri, Supplier<InputStream> zip) {
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(uri, zip);
		screen.newIntent(new Intent(Intent.ACTION_SEND)
				.setType("application/zip")
				.putExtra(Intent.EXTRA_STREAM, uri));
	}

	private static File file(String name) {
		return new File(UserFilesProvider.getUserFilesDir(
				RuntimeEnvironment.getApplication()), "Low tide/" + name);
	}

	private static File second() {
		return new File(file("").getParentFile(), "Low tide 2");
	}

	private static String text(String name) {
		try {
			return Files.readString(file(name).toPath());
		} catch (IOException e) {
			return null;
		}
	}

	private static Object job() {
		return ReflectionHelpers.getStaticField(ZipOpening.class, "job");
	}

	private static <V extends View> V in(int id) {
		Dialog dialog = ShadowDialog.getLatestDialog();
		return dialog != null && dialog.isShowing() ? dialog.findViewById(id)
				: null;
	}

	private static boolean enabled(int id) {
		View view = in(id);
		return view != null && view.isEnabled() &&
				view.getVisibility() == View.VISIBLE;
	}

	private static void awaitQuestion() {
		until("the sheet asks", () -> in(R.id.zip_progress) != null &&
				enabled(R.id.library_apply));
	}

	// What the sheet says, line by line.
	private static String says() {
		ViewGroup rows = in(R.id.library_content);
		StringBuilder says = new StringBuilder();
		for (int i = 0; i < rows.getChildCount(); ++i) {
			if (rows.getChildAt(i) instanceof TextView row &&
					row.getVisibility() == View.VISIBLE) {
				says.append(row.getText()).append('\n');
			}
		}
		return says.toString();
	}

	private static String button() {
		return ((TextView) in(R.id.library_apply)).getText().toString();
	}

	private String message() {
		TextView text = screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text);
		return text != null ? text.getText().toString() : null;
	}

	private void update() {
		in(R.id.library_apply).performClick();
		until("it is told", () -> "Updated Low tide".equals(message()));
	}

	private void undo() {
		screen.get().findViewById(com.google.android.material.R.id
				.snackbar_action).performClick();
	}

	private ProjectFile open() {
		Object files = ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "screen"), "files");
		return ReflectionHelpers.callInstanceMethod(files, "file");
	}

	private void awaitOpen() {
		until("the shader is open", () -> open() != null && open().getPath()
				.toString().equals("Low tide/main.frag") &&
				document() != null);
	}

	private Document document() {
		return open().getProject().document(ProjectPath.of(
				"Low tide/main.frag"));
	}

	private void type(String what) {
		Document document = document();
		int end = document.text().length();
		document.replace(end, end, Text.of(what));
	}

	@Test
	public void aNewerOneUpdatesTheShaderAndUndoTakesItBack()
			throws IOException {
		share(newer());
		awaitQuestion();
		String says = says();
		assertTrue(says, says.startsWith("Update Low tide\nZIP: "));
		assertTrue(says, says.contains("You changed nothing\nFrom the ZIP\n" +
				"1 file changes, 1 is new, 1 goes\nAs a new folder…\n"));
		update();
		assertEquals(NEWER, text("main.frag"));
		assertEquals("n\n", text("new.glsl"));
		assertFalse(file("old.glsl").exists());
		assertFalse(second().exists());
		assertNull(job());
		awaitOpen();
		until("the editor has it", () -> NEWER.equals(
				document().text().toString()));

		undo();
		until("it is taken back", () -> MAIN.equals(text("main.frag")) &&
				"o\n".equals(text("old.glsl")) && !file("new.glsl").exists());
		until("the editor has it back", () -> MAIN.equals(
				document().text().toString()));
	}

	private static WallpaperSnapshots.Snapshot installed(boolean lock) {
		Projects projects = new Projects(RuntimeEnvironment.getApplication());
		return (lock ? projects.lockScreen() : projects.wallpaper()).current();
	}

	private static String shown(boolean lock) {
		WallpaperSnapshots.Snapshot is = installed(lock);
		try {
			return Files.readString(new File(is.folder(),
					is.entry().toString()).toPath());
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	static void set(Copies.On on, String file) {
		TwoScreens.show(TwoScreens.On.OURS, TwoScreens.On.SAME);
		Projects projects = new Projects(RuntimeEnvironment.getApplication());
		ProjectPath path = ProjectPath.of(file);
		boolean[] done = {false};
		projects.setWallpaper(on, projects.library().prepareSaved(path,
				UniformTable.builtins()), path, 1f, 0, path, null,
				projects.savedNumbers(UniformTable.builtins()), null,
				why -> done[0] = why == null);
		until("the wallpaper is set", () -> done[0]);
	}

	private static CheckBox tick() {
		ViewGroup rows = in(R.id.library_content);
		for (int i = 0; i < rows.getChildCount(); ++i) {
			if (rows.getChildAt(i) instanceof CheckBox tick) {
				return tick;
			}
		}
		return null;
	}

	@Test
	@Config(shadows = TwoScreens.class)
	public void theWallpaperComesAlongAndOneUndoTakesBothBack()
			throws IOException {
		set(Copies.On.HOME, "Low tide/main.frag");
		set(Copies.On.LOCK, "Low tide/main.frag");
		share(newer());
		awaitQuestion();
		assertEquals("Update wallpaper too", tick().getText().toString());
		assertTrue(tick().isChecked());
		in(R.id.library_apply).performClick();
		until("it is told", () -> "Updated Low tide and the wallpaper".equals(
				message()));
		assertEquals(NEWER, shown(false));
		assertEquals(NEWER, shown(true));

		// Another screen has the same Undo.
		screen.recreate();
		until("it is offered again", () ->
				"Updated Low tide and the wallpaper".equals(message()));
		undo();
		until("the files are back", () -> MAIN.equals(text("main.frag")));
		until("the wallpaper is back", () -> MAIN.equals(shown(false)) &&
				MAIN.equals(shown(true)));
	}

	@Test
	@Config(shadows = TwoScreens.class)
	public void withoutTheTickTheWallpaperStaysAlsoAfterATurn()
			throws IOException {
		set(Copies.On.BOTH, "Low tide/main.frag");
		share(newer());
		awaitQuestion();
		tick().performClick();
		screen.recreate();
		awaitQuestion();
		assertFalse(tick().isChecked());
		update();
		assertEquals(NEWER, text("main.frag"));
		assertEquals(MAIN, shown(false));
	}

	// The process ended with the sheet open.
	@Test
	@Config(shadows = TwoScreens.class)
	public void theNextProcessHasTheTickAsItWas() throws IOException {
		set(Copies.On.BOTH, "Low tide/main.frag");
		share(newer());
		awaitQuestion();
		tick().performClick();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state);
		screen.destroy();
		ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
		byte[] zip = newer();
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(uri,
				() -> new ByteArrayInputStream(zip));
		screen = screens.build(MainActivity.class).setup(state);
		awaitQuestion();
		assertFalse(tick().isChecked());
	}

	@Test
	@Config(shadows = TwoScreens.class)
	public void anotherWallpaperHasNoTick() throws IOException {
		Files.writeString(file("../Other.frag").toPath(), MAIN);
		set(Copies.On.BOTH, "Other.frag");
		share(newer());
		awaitQuestion();
		assertNull(tick());
		update();
		assertEquals("Other.frag", installed(false).origin().toString());
	}

	// It is installed, but Android shows another app's.
	@Test
	@Config(shadows = TwoScreens.class)
	public void aWallpaperThatIsNotShownHasNoTick() throws IOException {
		set(Copies.On.BOTH, "Low tide/main.frag");
		TwoScreens.show(TwoScreens.On.OTHER, TwoScreens.On.SAME);
		share(newer());
		awaitQuestion();
		assertNull(tick());
	}

	// It is set in Android's settings while the sheet waits.
	@Test
	@Config(shadows = TwoScreens.class)
	public void theTickComesAndGoesWithWhatAndroidShows()
			throws IOException {
		set(Copies.On.BOTH, "Low tide/main.frag");
		TwoScreens.show(TwoScreens.On.OTHER, TwoScreens.On.SAME);
		share(newer());
		awaitQuestion();
		assertNull(tick());
		backWith(TwoScreens.On.OURS);
		assertNotNull("it would be updated unasked", tick());
		tick().performClick();
		backWith(TwoScreens.On.OURS);
		assertFalse(tick().isChecked());
		backWith(TwoScreens.On.OTHER);
		assertNull(tick());
	}

	private void backWith(TwoScreens.On home) {
		screen.pause().stop();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		TwoScreens.show(home, TwoScreens.On.SAME);
		screen.restart().start().resume();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	@Config(shadows = TwoScreens.class)
	public void aNewShaderWithErrorsLeavesTheWallpaperAndSaysSo()
			throws IOException {
		set(Copies.On.BOTH, "Low tide/main.frag");
		share(zip(1, "main.frag", "#include \"gone.glsl\"\n" + NEWER,
				"sea.glsl", "s\n"));
		awaitQuestion();
		in(R.id.library_apply).performClick();
		until("it is told", () -> "Updated Low tide".equals(message()));
		assertEquals(MAIN, shown(false));
		assertTrue(text("main.frag").endsWith(NEWER));
		TextView said = in(android.R.id.message);
		assertTrue(said.getText().toString().startsWith(
				"The wallpaper was not set: "));
	}

	// It was written while nobody looked, and the next ZIP came first.
	@Test
	@Config(shadows = TwoScreens.class)
	public void thatTheWallpaperStayedIsSaidThoughAnotherZipComes()
			throws IOException {
		set(Copies.On.BOTH, "Low tide/main.frag");
		share(zip(1, "main.frag", "#include \"gone.glsl\"\n" + NEWER,
				"sea.glsl", "s\n"));
		awaitQuestion();
		in(R.id.library_apply).performClick();
		screen.pause().stop();
		Object job = job();
		until("it is written", () -> ReflectionHelpers.getField(job,
				"updated") != null);
		share(newer());
		TextView said = in(android.R.id.message);
		assertNotNull("nothing is said", said);
		assertTrue(said.getText().toString().startsWith(
				"The wallpaper was not set: "));
	}

	// Nothing but the sheet is ever shown of it.
	@Test
	public void itIsNamedWhileItIsReadAndNoChooserComes() throws IOException {
		byte[] zip = newer();
		CountDownLatch read = new CountDownLatch(1);
		int[] dialogs = {ShadowDialog.getShownDialogs().size()};
		share(() -> {
			try {
				read.await();
			} catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
			return new ByteArrayInputStream(zip);
		});
		try {
			until("the sheet is there", () -> in(R.id.zip_progress) != null);
			assertEquals("Update Low tide", ((TextView) in(
					R.id.library_name)).getText().toString());
			assertEquals(View.VISIBLE, in(R.id.zip_progress).getVisibility());
			assertTrue(enabled(R.id.library_cancel));
			assertFalse(enabled(R.id.library_apply));
		} finally {
			read.countDown();
		}
		awaitQuestion();
		assertEquals(View.GONE, in(R.id.zip_progress).getVisibility());
		assertEquals(dialogs[0] + 1, ShadowDialog.getShownDialogs().size());
		in(R.id.library_cancel).performClick();
		until("it is forgotten", () -> job() == null);
		assertEquals(MAIN, text("main.frag"));
	}

	// The other app does not even say the name: the chooser comes then, and
	// gives way where it turns out to be needless and was not used.
	@Test
	public void aNameThatComesLateIsStillAskedAbout() throws IOException {
		CountDownLatch say = shareUnnamed();
		say.countDown();
		awaitQuestion();
		update();
		assertEquals(NEWER, text("main.frag"));
	}

	@Test
	public void aNameThatComesAfterAFolderWasChosenChangesNothing()
			throws IOException {
		CountDownLatch say = shareUnnamed();
		until("a folder can be chosen", () -> enabled(R.id.chooser_use));
		in(R.id.chooser_use).performClick();
		say.countDown();
		until("it is unpacked", () -> job() == null);
		assertNull(in(R.id.library_apply));
		assertEquals(MAIN, text("main.frag"));
	}

	private CountDownLatch shareUnnamed() throws IOException {
		CountDownLatch say = new CountDownLatch(1);
		RoboCursor name = new RoboCursor() {
			@Override
			public boolean moveToFirst() {
				try {
					say.await();
				} catch (InterruptedException e) {
					throw new IllegalStateException(e);
				}
				return super.moveToFirst();
			}
		};
		name.setColumnNames(List.of(OpenableColumns.DISPLAY_NAME));
		name.setResults(new Object[][]{{"Tide (1).zip"}});
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).setCursor(uri, name);
		share(newer());
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertNull(in(R.id.chooser_use));
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(500));
		assertNotNull(in(R.id.chooser_use));
		return say;
	}

	@Test
	public void theSameOneOnlyOpensTheShader() throws IOException {
		share(zip(5, "main.frag", MAIN, "sea.glsl", "s\n", "old.glsl", "o\n"));
		until("it is told", () -> "Low tide is up to date".equals(message()));
		assertNull(in(R.id.library_apply));
		assertNull(job());
		assertFalse(second().exists());
		awaitOpen();
	}

	// A folder of one's own, which no ZIP brought: from Share and back.
	@Test
	public void oneSharedFromHereIsKnownWhenItComesBack() throws IOException {
		File walk = new File(file("").getParentFile(), "Walk");
		assertTrue(walk.mkdir());
		Files.writeString(new File(walk, "main.frag").toPath(),
				"#include \"sea.glsl\"\n" + MAIN);
		Files.writeString(new File(walk, "sea.glsl").toPath(), "// s\n");
		LibraryShare sharing = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "share");
		sharing.share(open().getProject().id(), List.of(ProjectPath.of(
				"Walk/main.frag")), "Walk");
		until("it is shared", () -> Shadows.shadowOf(screen.get())
				.peekNextStartedActivity() != null);
		// Read there, then kept on the queue.
		Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
				"OPENING"));
		awaitQueue();
		File[] shared = new File(RuntimeEnvironment.getApplication()
				.getCacheDir(), "share").listFiles();
		byte[] zip = Files.readAllBytes(new File(Objects.requireNonNull(
				shared)[0], "Walk.zip").toPath());
		share(Uri.parse("content://mail/8/Walk.zip"), zip);
		until("it is told", () -> "Walk is up to date".equals(message()));
		assertFalse(new File(walk.getParentFile(), "Walk 2").exists());

		// Changed there, and whatever it is called: it says what it is.
		ByteArrayOutputStream other = new ByteArrayOutputStream();
		try (ZipInputStream in = new ZipInputStream(
				new ByteArrayInputStream(zip));
				ZipOutputStream out = new ZipOutputStream(other)) {
			for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
				String name = entry.getName();
				out.putNextEntry(new ZipEntry(name.replaceFirst("^Walk/",
						"Main/")));
				out.write(name.equals("Walk/sea.glsl")
						? "// theirs\n".getBytes() : in.readAllBytes());
			}
		}
		share(Uri.parse("content://mail/9/Main.zip"), other.toByteArray());
		awaitQuestion();
		assertTrue(says(), says().contains("Walk"));
		assertEquals("// s\n", Files.readString(new File(walk, "sea.glsl")
				.toPath()));
	}

	@Test
	public void anOlderOneIsNamedSoAndHasNoBlueButton() throws IOException {
		share(newer());
		awaitQuestion();
		int blue = ((MaterialButton) in(R.id.library_apply))
				.getBackgroundTintList().getDefaultColor();
		in(R.id.library_cancel).performClick();

		share(zip(-1, "main.frag", NEWER, "sea.glsl", "s\n"));
		awaitQuestion();
		assertTrue(says(), says().startsWith("Older version of Low tide?\n"));
		assertEquals("Take the older one", button());
		assertTrue(blue != ((MaterialButton) in(R.id.library_apply))
				.getBackgroundTintList().getDefaultColor());
		update();
		assertEquals(NEWER, text("main.frag"));
	}

	// Not every storage has room for both names.
	@Test
	public void whatWouldGoForAnotherNameGoesBesideOnly()
			throws IOException {
		Files.writeString(file("sea.glsl").toPath(), "mine\n");
		share(zip(1, "main.frag", MAIN, "Sea.glsl", "s\n"));
		awaitQuestion();
		assertTrue(says(), says().contains("Changed here and in the ZIP\n" +
				"sea.glsl\nThese names differ from the ZIP's only in upper " +
				"and lower case, so it can only go into a new folder. " +
				"Your Low tide stays as it is.\n"));
		assertEquals("As a new folder…", button());
		in(R.id.library_apply).performClick();
		until("the chooser offers a folder", () -> enabled(R.id.chooser_use));
		in(R.id.chooser_use).performClick();
		until("it is beside", () -> new File(second(), "main.frag").isFile());
		assertEquals("mine\n", text("sea.glsl"));
	}

	private static final String MINE = MAIN.replace("sin(x)", "tan(x)");

	// Its sheet names the one file both changed in the same place.
	private void shareConflict() throws IOException {
		Files.writeString(file("main.frag").toPath(), MINE);
		share(newer());
		awaitQuestion();
		assertTrue(says(), says().startsWith("Update Low tide\n"));
		assertEquals("main.frag", state(R.id.conflict_file));
		assertEquals("1 conflict", state(R.id.conflict_state));
		assertEquals("Decide", button());
	}

	private static String state(int id) {
		return ((TextView) in(id)).getText().toString();
	}

	private void decide() {
		in(R.id.library_apply).performClick();
		until("the bar", this::bar);
		assertNull("the sheet is gone", in(R.id.library_apply));
		assertEquals("ZIP", said(R.id.merge_bar_theirs));
		assertEquals("Low tide", open().called(open().getPath()));
		assertEquals("Low tide/main.frag", String.valueOf(open().getProject()
				.running()));
	}

	private boolean bar() {
		View bar = screen.get().findViewById(R.id.merge_bar);
		return bar != null && bar.getVisibility() == View.VISIBLE;
	}

	private String said(int id) {
		return screen.get().<TextView>findViewById(id).getText().toString();
	}

	private void press(int id) {
		assertTrue(screen.get().findViewById(id).performClick());
	}

	private void awaitDecided() {
		until("it is decided", () -> in(R.id.conflict_state) != null &&
				"decided".equals(state(R.id.conflict_state)) &&
				enabled(R.id.library_apply));
		assertEquals("Update", button());
	}

	@Test
	public void whatBothChangedIsDecidedInTheEditorAndThenUpdated()
			throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		assertEquals("On to the update", said(R.id.merge_bar_next));
		press(R.id.merge_bar_next);
		awaitDecided();
		assertEquals("nothing is written yet", MINE, text("main.frag"));
		assertTrue(file("old.glsl").exists());
		update();
		assertEquals(NEWER, text("main.frag"));
		assertFalse(file("old.glsl").exists());
		until("the bar goes", () -> !bar());
		undo();
		until("it is taken back", () -> MINE.equals(text("main.frag")));
		assertFalse(second().exists());
	}

	// The ZIP came while the shader's page of the sheet was open; its list
	// closes for every file shown.
	@Test
	public void theConflictIsNotUnderTheShadersSheet() throws IOException {
		ShaderSheet sheet = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "frame"), "sheet");
		sheet.close();
		until("the list closes", () -> rests(sheet) && !sheet.isOpen());
		sheet.open();
		until("the sheet opens", () -> rests(sheet) && sheet.isOpen());
		assertFalse(sheet.isAtList());
		shareConflict();
		assertTrue(sheet.isOpen());
		decide();
		until("the sheet closes", () -> !sheet.isOpen());
	}

	private static boolean rests(ShaderSheet sheet) {
		return !ReflectionHelpers.<Boolean>getField(sheet, "moving");
	}

	// With what both decide, the rest of the ZIP too, and nothing written.
	@Test
	public void thePictureShowsWhatIsDecided() throws IOException {
		String reads = "#include \"sea.glsl\"\n";
		Files.writeString(file("main.frag").toPath(), MINE);
		share(zip(5, "main.frag", NEWER + reads, "sea.glsl", "float s;\n"));
		awaitQuestion();
		decide();
		untilPicture(MINE + reads, "float s;\n");
		press(R.id.merge_bar_theirs);
		untilPicture(NEWER + reads, "float s;\n");
		assertEquals(MINE, text("main.frag"));
		assertEquals("s\n", text("sea.glsl"));
		press(R.id.merge_bar_next);
		awaitDecided();
		in(R.id.library_cancel).performClick();
		in(android.R.id.button1).performClick();
		untilPicture(MINE, null);
	}

	// What is decided is seen on while the sheet stands over the editor, and
	// once that is put away.
	@Test
	public void thePictureStaysWithTheSheetAndAfterIt() throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		untilPicture(NEWER, null);
		press(R.id.merge_bar_next);
		awaitDecided();
		settleAll();
		assertEquals(NEWER, read(pictures(), "main.frag"));
		ShadowDialog.getLatestDialog().cancel();
		until("it is forgotten", () -> job() == null);
		settleAll();
		assertTrue("the bar stays", bar());
		type2("// typed\n");
		untilPicture(NEWER + "// typed\n", null);
	}

	// The process ended with the text in the editor.
	@Test
	public void theNextProcessShowsWhatIsDecided() throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		untilPicture(NEWER, null);
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state);
		screen.destroy();
		ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
		byte[] zip = newer();
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(uri,
				() -> new ByteArrayInputStream(zip));
		screen = screens.build(MainActivity.class).setup(state);
		until("the bar", this::bar);
		untilPicture(NEWER, null);
	}

	// A picture that only the ZIP has.
	@Test
	public void thePictureHasThoseOfTheZip() throws IOException {
		String reads = "#pragma se input \"new.png\"\n" +
				"uniform sampler2D image;\n";
		Files.writeString(file("main.frag").toPath(), MINE);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			zip.putNextEntry(new ZipEntry("Low tide/main.frag"));
			zip.write((reads + NEWER.replace("vec4(tide(1.))",
					"texture2D(image, vec2(tide(1.)))")).getBytes(
					StandardCharsets.UTF_8));
			zip.putNextEntry(new ZipEntry("Low tide/new.png"));
			zip.write(java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAA" +
					"NSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwAD" +
					"hgGAWjR9awAAAABJRU5ErkJggg=="));
		}
		share(bytes.toByteArray());
		awaitQuestion();
		decide();
		press(R.id.merge_bar_theirs);
		settleAll();
		assertEquals("[]", String.valueOf(pictures().build().preparation()
				.diagnostics()));
		// Also once the sheet is put away, until it is given up.
		press(R.id.merge_bar_next);
		awaitDecided();
		ShadowDialog.getLatestDialog().cancel();
		until("it is forgotten", () -> job() == null);
		type2("// typed\n");
		untilPicture(reads + NEWER.replace("vec4(tide(1.))",
				"texture2D(image, vec2(tide(1.)))") + "// typed\n", null);
		assertEquals("[]", String.valueOf(pictures().build().preparation()
				.diagnostics()));
		press(R.id.merge_bar_next);
		until("it is said", () -> in(android.R.id.button1) != null);
		in(android.R.id.button1).performClick();
		untilPicture(MINE, null);
		assertNull(ReflectionHelpers.getStaticField(ZipOpening.class,
				"seen"));
	}

	private ProjectFileManager pictures() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "screen"), "files");
	}

	private ProjectHolds holds() {
		return ReflectionHelpers.getField(pictures(), "holds");
	}

	private void type2(String what) {
		Document document = open().getProject().document(open().getPath());
		int end = document.text().length();
		document.replace(end, end, Text.of(what));
	}

	// Lets what is under way be answered.
	private void settleAll() {
		for (int i = 0; i < 20; ++i) {
			boolean[] done = {false};
			new Projects(RuntimeEnvironment.getApplication()).change(
					open().getProject().id(), store -> new de.markusfisch
							.android.shadereditor.project.ProjectStore.Done(
							null), change -> done[0] = true);
			Screens.untilOnClock("the queue", () -> done[0]);
		}
	}

	private void untilPicture(String main, String sea) {
		ProjectFileManager files = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files");
		Screens.untilOnClock("the picture", () -> files.build() != null &&
				files.build().preparation() != null &&
				main.equals(read(files, "main.frag")) &&
				Objects.equals(sea, read(files, "sea.glsl")));
	}

	private static String read(ProjectFileManager files, String name) {
		ProjectFiles.Content content = files.build().preparation().files()
				.get(ProjectPath.of("Low tide/" + name));
		// The lines of the bands are empty in it, so errors keep their line.
		return content == null ? null
				: new String(content.bytes(), StandardCharsets.UTF_8)
						.replaceAll("\n+", "\n");
	}

	@Test
	public void changesInOtherPlacesComeTogetherUnasked()
			throws IOException {
		Files.writeString(file("main.frag").toPath(), MAIN + "\n\n// mine\n");
		share(newer());
		awaitQuestion();
		assertTrue(says(), says().contains("Stays here\nmain.frag\n" +
				"changes, what was changed here stays in\n"));
		update();
		assertEquals(NEWER + "\n\n// mine\n", text("main.frag"));
	}

	// The sheet is put away, and the ZIP comes once more.
	@Test
	public void leavingInTheMiddleLosesNothing() throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_yours);
		press(R.id.merge_bar_next);
		awaitDecided();
		ShadowDialog.getLatestDialog().cancel();
		until("it is forgotten", () -> job() == null);
		assertEquals(MINE, text("main.frag"));
		share(newer());
		awaitDecided();
		update();
		assertEquals(MINE, text("main.frag"));
		assertTrue(file("new.glsl").exists());
	}

	// The process ended with the text in the editor.
	@Test
	public void theNextProcessGoesOnFromTheEditor() throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state);
		screen.destroy();
		ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
		byte[] zip = newer();
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(uri,
				() -> new ByteArrayInputStream(zip));
		screen = screens.build(MainActivity.class).setup(state);
		until("the bar", () -> bar() && "On to the update".equals(
				said(R.id.merge_bar_next)));
		assertNull("nothing asks over the editor", in(R.id.library_apply));
		press(R.id.merge_bar_next);
		awaitDecided();
		update();
		assertEquals(NEWER, text("main.frag"));
	}

	// What the screen before still read for its picture, say, is done only
	// once the next one has the library: that stays open.
	@Test
	public void whatTheScreenBeforeLetsGoLateStaysOpen() throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		ProjectHolds before = holds();
		OpenProject library = open().getProject();
		before.hold(library);
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state);
		screen.destroy();
		screen = screens.build(MainActivity.class).setup(state);
		until("the next screen has it", () ->
				holds().held(library.id()) == library);
		before.release(library);
		assertFalse(library.closed());
		until("the bar", () -> bar() && "On to the update".equals(
				said(R.id.merge_bar_next)));
		press(R.id.merge_bar_next);
		awaitDecided();
	}

	// Without the ZIP there is nothing to update with.
	@Test
	public void withoutTheZipItSaysSoAndCanBeGivenUp() throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
		press(R.id.merge_bar_next);
		until("it is said", () -> in(android.R.id.message) != null);
		assertEquals("Open the ZIP again to go on. What you decided stays " +
				"until then.", state(android.R.id.message));
		in(android.R.id.button1).performClick();
		until("the bar goes", () -> !bar());
		awaitOpen();
		assertEquals(MINE, text("main.frag"));
		share(newer());
		until("it is asked anew", () -> in(R.id.conflict_state) != null &&
				"1 conflict".equals(state(R.id.conflict_state)));
	}

	@Test
	public void whatIsAskedIsNotCalledNothing() throws IOException {
		Files.writeString(file("main.frag").toPath(), MINE);
		share(zip(1, "main.frag", NEWER, "sea.glsl", "s\n", "old.glsl",
				"o\n"));
		awaitQuestion();
		assertEquals("1 conflict", state(R.id.conflict_state));
		assertFalse(says(), says().contains("Nothing to change there"));
	}

	// The next process may not read it any more: that is said at once.
	@Test
	public void aZipThatCannotBeReadAgainIsAskedFor() throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state);
		screen.destroy();
		ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(uri,
				() -> {
					throw new SecurityException("not any more");
				});
		screen = screens.build(MainActivity.class).setup(state);
		until("the bar", this::bar);
		until("it is refused", () -> ReflectionHelpers.getField(job(),
				"unusable") != null);
		press(R.id.merge_bar_next);
		until("it is said", () -> in(android.R.id.message) != null);
		assertEquals("Open the ZIP again to go on. What you decided stays " +
				"until then.", state(android.R.id.message));
		in(android.R.id.button2).performClick();
		assertTrue(bar());
		share(newer());
		awaitDecided();
	}

	@Test
	public void abortGivesUpWhatWasDecided() throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		press(R.id.merge_bar_next);
		awaitDecided();
		assertEquals("Abort update", state(R.id.library_cancel));
		in(R.id.library_cancel).performClick();
		in(android.R.id.button1).performClick();
		until("the bar goes", () -> !bar() && job() == null);
		awaitOpen();
		assertEquals(MINE, text("main.frag"));
		shareConflict();
	}

	@Test
	public void ofAPictureTheSheetAsksForOneSide() throws IOException {
		Files.writeString(file("sea.glsl").toPath(), "\0mine");
		share(zip(1, "main.frag", NEWER, "sea.glsl", "\0theirs"));
		awaitSheet();
		assertEquals("open", state(R.id.conflict_state));
		assertFalse(enabled(R.id.library_apply));
		in(R.id.conflict_theirs).performClick();
		awaitDecided();
		assertTrue(((CompoundButton) in(R.id.conflict_theirs)).isChecked());
		screen.recreate();
		awaitDecided();
		assertTrue(((CompoundButton) in(R.id.conflict_theirs)).isChecked());
		update();
		assertEquals("\0theirs", text("sea.glsl"));
	}

	// What is decided of one ZIP does not go for another without a word.
	@Test
	public void aNewerZipAsksBeforeWhatIsDecidedGoes() throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		press(R.id.merge_bar_next);
		awaitDecided();
		ShadowDialog.getLatestDialog().cancel();
		until("it is forgotten", () -> job() == null);
		share(zip(2, "main.frag", MAIN.replace("sin(x)", "exp(x)")));
		until("it asks of the newer", () -> in(R.id.library_apply) != null &&
				"Decide".equals(button()) && enabled(R.id.library_apply));
		in(R.id.library_apply).performClick();
		until("it says so, or begins", () -> in(R.id.library_apply) == null);
		assertNotNull("nothing is begun", in(android.R.id.message));
		assertEquals("What you decided is lost.",
				state(android.R.id.message));
		in(android.R.id.button2).performClick();
		share(newer());
		awaitDecided();
	}

	// It is asked before an update that asks nothing, too.
	@Test
	public void anUpdateAsksBeforeWhatIsDecidedOfAnotherGoes()
			throws IOException {
		shareConflict();
		decide();
		press(R.id.merge_bar_theirs);
		press(R.id.merge_bar_next);
		awaitDecided();
		ShadowDialog.getLatestDialog().cancel();
		until("it is forgotten", () -> job() == null);
		share(zip(2, "main.frag", MAIN, "sea.glsl", "s\n", "old.glsl",
				"o\n", "more.glsl", "m\n"));
		awaitQuestion();
		assertEquals("Update", button());
		in(R.id.library_apply).performClick();
		until("it says so", () -> in(android.R.id.message) != null ||
				file("more.glsl").exists());
		assertFalse("nothing is written", file("more.glsl").exists());
		in(android.R.id.button1).performClick();
		until("it is told", () -> "Updated Low tide".equals(message()));
		assertTrue(file("more.glsl").exists());
		assertEquals(MINE, text("main.frag"));
	}

	// Deleted in another app: the ZIP's comes, and the decision goes.
	@Test
	public void theSheetSaysThatADecisionGoes() throws IOException {
		Files.writeString(file("sea.glsl").toPath(), "mine\n");
		share(zip(1, "main.frag", MAIN, "sea.glsl", "theirs\n"));
		awaitQuestion();
		in(R.id.library_apply).performClick();
		until("the bar", this::bar);
		press(R.id.merge_bar_yours);
		press(R.id.merge_bar_next);
		awaitDecided();
		ShadowDialog.getLatestDialog().cancel();
		until("it is forgotten", () -> job() == null);
		assertTrue(file("sea.glsl").delete());
		share(zip(1, "main.frag", MAIN, "sea.glsl", "theirs\n"));
		awaitQuestion();
		assertTrue(says(), says().contains(
				"you changed it since, what you decided goes"));
	}

	// Two taps, the second before the first is answered.
	@Test
	public void twoSidesTappedQuicklyAreBothTaken() throws IOException {
		Files.writeString(file("sea.glsl").toPath(), "\0mine");
		Files.writeString(file("old.glsl").toPath(), "\0mine");
		share(zip(1, "main.frag", NEWER, "sea.glsl", "\0theirs",
				"old.glsl", "\0theirs"));
		awaitSheet();
		ViewGroup list = (ViewGroup) parentOf(in(R.id.conflict_file));
		View first = list.getChildAt(0).findViewById(R.id.conflict_theirs);
		View second = list.getChildAt(1).findViewById(R.id.conflict_theirs);
		first.performClick();
		second.performClick();
		awaitDecided();
		update();
		assertEquals("\0theirs", text("sea.glsl"));
		assertEquals("\0theirs", text("old.glsl"));
	}

	// The list that holds a row for each conflict.
	private static View parentOf(View view) {
		while (!(view.getParent() instanceof ViewGroup up &&
				up.getChildCount() == 2 && up.getChildAt(1).findViewById(
				R.id.conflict_theirs) != null && up.getChildAt(0)
				.findViewById(R.id.conflict_theirs) != null)) {
			view = (View) view.getParent();
		}
		return (View) view.getParent();
	}

	private static void awaitSheet() {
		until("the sheet asks", () -> in(R.id.zip_progress) != null &&
				in(R.id.library_apply).getVisibility() == View.VISIBLE);
	}

	// Typed, and not saved yet: it is the user's all the same.
	@Test
	public void unsavedTextIsSavedAndCountsAsTheUsers() throws IOException {
		share(zip(5, "main.frag", MAIN, "sea.glsl", "s\n", "old.glsl", "o\n"));
		awaitOpen();
		type("// typed\n");
		share(newer());
		awaitQuestion();
		assertTrue(says(), says().contains("Stays here\nmain.frag\n"));
		assertEquals(MAIN + "// typed\n", text("main.frag"));
	}

	@Test
	public void whatOnlyTheUserChangedStays() throws IOException {
		Files.writeString(file("sea.glsl").toPath(), "mine\n");
		Files.writeString(file("own.glsl").toPath(), "own\n");
		share(newer());
		awaitQuestion();
		assertTrue(says(), says().contains("Stays here\nown.glsl\n" +
				"stays as it is here\nsea.glsl\n" +
				"stays as it is here\n"));
		update();
		assertEquals("mine\n", text("sea.glsl"));
		assertEquals("own\n", text("own.glsl"));
		assertEquals(NEWER, text("main.frag"));
	}

	@Test
	public void whatTheUserDeletedStaysDeleted() throws IOException {
		assertTrue(file("sea.glsl").delete());
		share(newer());
		awaitQuestion();
		assertTrue(says(), says().contains("Stays here\nsea.glsl\n" +
				"stays deleted\n"));
		update();
		assertFalse(file("sea.glsl").exists());
	}

	// Another app, or the editor beside the sheet.
	@Test
	public void whatChangedSinceTheSheetIsAskedAnew() throws IOException {
		share(newer());
		awaitQuestion();
		Files.writeString(file("main.frag").toPath(), MINE);
		in(R.id.library_apply).performClick();
		until("it asks anew", () -> in(R.id.library_apply) != null &&
				"Decide".equals(button()) && enabled(R.id.library_apply));
		assertEquals(MINE, text("main.frag"));
	}

	@Test
	public void anotherShaderOfThatNameGoesToTheChooserWhichSaysSo()
			throws IOException {
		share(zip(1, "main.frag", "void main() { discard; }\n"));
		until("the chooser offers a folder", () -> enabled(R.id.chooser_use));
		assertEquals("There is already another shader called Low tide",
				((TextView) in(R.id.chooser_refused)).getText().toString());
		in(R.id.chooser_use).performClick();
		until("it is beside", () -> new File(second(), "main.frag").isFile());
		assertEquals(MAIN, text("main.frag"));
	}

	@Test
	public void aTurnKeepsTheQuestion() throws IOException {
		share(newer());
		awaitQuestion();
		screen.recreate();
		awaitQuestion();
		// Turned again as soon as it is answered.
		in(R.id.library_apply).performClick();
		screen.recreate();
		until("it is told or asked", () -> message() != null ||
				enabled(R.id.library_apply));
		if (message() == null) {
			update();
		}
		assertEquals(NEWER, text("main.frag"));
		assertFalse(second().exists());
	}

	@Test
	public void undoIsOfferedAgainAfterATurn() throws IOException {
		share(newer());
		awaitQuestion();
		update();
		screen.recreate();
		until("it is told again", () -> "Updated Low tide".equals(message()));
		undo();
		until("it is taken back", () -> MAIN.equals(text("main.frag")));
	}

	@Test
	public void whatIsTypedAfterTheUpdateIsNotLostByUndo()
			throws IOException {
		share(newer());
		awaitQuestion();
		update();
		awaitOpen();
		until("the editor has it", () -> NEWER.equals(
				document().text().toString()));
		type("// typed\n");
		undo();
		until("it is said", () -> in(android.R.id.message) != null);
		assertEquals("Not undone: Low tide/main.frag was changed since",
				((TextView) in(android.R.id.message)).getText().toString());
		assertEquals(NEWER + "// typed\n", text("main.frag"));
		assertEquals("n\n", text("new.glsl"));
	}

	@Test
	public void theNextZipTakesThePlaceOfTheOneAskedAbout()
			throws IOException {
		share(newer());
		awaitQuestion();
		share(zip(2, "main.frag", NEWER + "// two\n", "sea.glsl", "s\n",
				"old.glsl", "o\n"));
		until("it asks about the next", () -> enabled(R.id.library_apply) &&
				says().contains("\n1 file changes\n"));
		update();
		assertEquals(NEWER + "// two\n", text("main.frag"));
		assertFalse(file("new.glsl").exists());
	}

	@Test
	public void aFolderDeletedMeanwhileDoesNotComeBack() throws IOException {
		share(newer());
		awaitQuestion();
		for (File file : file("").listFiles()) {
			assertTrue(file.delete());
		}
		assertTrue(file("").delete());
		in(R.id.library_apply).performClick();
		until("the chooser says why", () -> in(R.id.chooser_refused) != null &&
				((TextView) in(R.id.chooser_refused)).getText().toString()
						.startsWith("Low tide stays as it was: "));
		assertFalse(file("").exists());
	}

	@Test
	public void anEndedProcessAsksAgain() throws IOException {
		share(newer());
		awaitQuestion();
		screen.pause().stop();
		android.os.Bundle state = new android.os.Bundle();
		screen.saveInstanceState(state);
		screen.destroy();
		forget();
		screen = screens.build(MainActivity.class).setup(state);
		awaitQuestion();
		update();
		assertEquals(NEWER, text("main.frag"));
	}

	// The list at its end names one that is not in it.
	@Test
	public void oneThatOnlySaysItCarriesAStateIsAskedAbout()
			throws IOException {
		String list = ".shadereditor/state/list";
		byte[] zip = zip(1, "main.frag", NEWER, "sea.glsl", "s\n",
				"new.glsl", "n\n", list, "x");
		int at = new String(zip, StandardCharsets.ISO_8859_1).indexOf(list);
		zip[at + list.length() - 1] = 'x';
		share(zip);
		awaitQuestion();
		update();
		assertEquals(NEWER, text("main.frag"));
	}

	// The chooser stood only as the name came late: nobody chose it.
	@Test
	public void aProcessThatEndedBeforeTheNameCameAsksToo()
			throws IOException {
		CountDownLatch say = shareUnnamed();
		screen.pause().stop();
		android.os.Bundle state = new android.os.Bundle();
		screen.saveInstanceState(state);
		screen.destroy();
		forget();
		say.countDown();
		screen = screens.build(MainActivity.class).setup(state);
		awaitQuestion();
	}

	private static Object of(String field) {
		return job() != null ? ReflectionHelpers.getField(job(), field) : null;
	}

	// Nothing of the projects' queue goes on until it is counted down.
	private static CountDownLatch hold() {
		CountDownLatch go = new CountDownLatch(1);
		Executor queue = ReflectionHelpers.getStaticField(Projects.class,
				"QUEUE");
		queue.execute(() -> {
			try {
				go.await();
			} catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
		});
		return go;
	}

	private void awaitQueue() {
		boolean[] done = {false};
		new Projects(RuntimeEnvironment.getApplication()).openLibrary(
				opened -> done[0] = true);
		until("the queue is done", () -> done[0]);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// The screen's saving of what is typed answers when the test says so, as
	// one that a turn overtakes.
	private Consumer<Said>[] lateSettling() {
		@SuppressWarnings("unchecked")
		Consumer<Said>[] then =
				new Consumer[1];
		Object front = ReflectionHelpers.getStaticField(ZipOpening.class,
				"front");
		ZipOpening.Host host = ReflectionHelpers.getField(front, "host");
		ReflectionHelpers.setField(front, "host",
				Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{ZipOpening.Host.class},
						(proxy, method, args) -> {
							if (method.getName().equals("settle")) {
								@SuppressWarnings("unchecked")
								var late = (Consumer<Said>)
										args[2];
								then[0] = late;
								return null;
							}
							return method.invoke(host, args);
						}));
		return then;
	}

	// Two shaders that both came as tide.zip: the sheet has to name the
	// one it changes.
	@Test
	public void theSheetNamesTheFolderItUpdates() throws IOException {
		secondShader();
		share(newer());
		awaitQuestion();
		String says = says();
		in(R.id.library_apply).performClick();
		until("it is told", () -> message() != null &&
				message().startsWith("Updated "));
		assertEquals(NEWER, text("main.frag"));
		assertTrue(says, says.startsWith("Update Low tide\n"));
	}

	@Test
	public void theSameOneNamesTheFolderItOpens() throws IOException {
		secondShader();
		share(zip(5, "main.frag", MAIN, "sea.glsl", "s\n", "old.glsl", "o\n"));
		until("it is told", () -> message() != null && job() == null);
		assertEquals("Low tide is up to date", message());
	}

	// What is said has to be read, also where the shader takes long to open.
	@Test
	public void whatIsUpToDateIsToldWhileItIsStillRead() throws IOException {
		CountDownLatch[] go = lateFile();
		share(zip(5, "main.frag", MAIN, "sea.glsl", "s\n", "old.glsl", "o\n"));
		try {
			untilClosed();
			assertEquals("Low tide is up to date", message());
		} finally {
			go[0].countDown();
		}
		awaitOpen();
		assertEquals("Low tide is up to date", message());
	}

	@Test
	public void aTouchWhileTheShaderIsStillReadLeavesUndo()
			throws IOException {
		CountDownLatch[] go = lateFile();
		share(newer());
		awaitQuestion();
		in(R.id.library_apply).performClick();
		try {
			untilClosed();
			assertEquals("Updated Low tide", message());
		} finally {
			go[0].countDown();
		}
		awaitOpen();
		undo();
		until("it is taken back", () -> MAIN.equals(text("main.frag")));
	}

	// The queue stands from the moment the shader is to be opened, and the
	// screen is touched, until the latch is counted down.
	private CountDownLatch[] lateFile() {
		CountDownLatch[] go = {null};
		Object drawer = ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "screen"), "drawer");
		Object host = ReflectionHelpers.getField(drawer, "host");
		Object late = Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{NavigationDrawer.Host.class},
				(proxy, method, args) -> {
					if (method.getName().equals("onOpenFile")) {
						go[0] = hold();
						screen.get().onUserInteraction();
					}
					Object done = method.invoke(host, args);
					codeSeen |= go[0] != null &&
							method.getName().equals("onClosed");
					return done;
				});
		ReflectionHelpers.setField(drawer, "host", late);
		// The one its constructor gave to what answers a ZIP.
		ReflectionHelpers.setField(ReflectionHelpers.getField(
				ReflectionHelpers.getStaticField(ZipOpening.class, "front"),
				"host"), "val$host", late);
		return go;
	}

	private void untilClosed() {
		until("the code is seen", () -> codeSeen);
		assertFalse("it is still read", open() != null && open().getPath()
				.toString().equals("Low tide/main.frag"));
	}

	private void secondShader() throws IOException {
		share(zip(3, "main.frag", "void main() { discard; }\n"));
		until("the chooser offers a folder", () -> enabled(R.id.chooser_use));
		in(R.id.chooser_use).performClick();
		until("it is beside", () -> new File(second(), "main.frag").isFile() &&
				job() == null);
		until("the chooser is gone", () -> in(R.id.chooser_use) == null);
	}

	// Shared while the app does not run: the ZIP's name is known before
	// the library is.
	@Test
	public void aZipThatStartsTheAppIsAskedAbout() throws IOException {
		screen.pause().stop().destroy();
		ReflectionHelpers.setStaticField(Projects.class, "libraryId", null);
		byte[] zip = newer();
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(uri,
				() -> new ByteArrayInputStream(zip));
		CountDownLatch go = hold();
		try {
			screen = screens.build(MainActivity.class, new Intent(
					Intent.ACTION_SEND).setType("application/zip")
					.putExtra(Intent.EXTRA_STREAM, uri)).setup();
			ThreadPoolExecutor opening = ReflectionHelpers.getStaticField(
					Projects.class, "OPENING");
			until("the ZIP is read", () -> Boolean.TRUE.equals(of("read")) &&
					opening.getActiveCount() == 0);
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		} finally {
			go.countDown();
		}
		until("something is asked", () -> enabled(R.id.chooser_use) ||
				enabled(R.id.library_apply));
		assertNull("the chooser, and no word of the shader that is there",
				in(R.id.chooser_use));
	}

	// Updated while the app was left; Android 6 hands over the next ZIP
	// before the screen starts again.
	@Test
	public void anUpdateIsToldThoughTheNextZipCameFirst() throws IOException {
		leaveWhileItIsWritten();
		share(zip(2, "main.frag", NEWER + "// two\n", "sea.glsl", "s\n",
				"new.glsl", "n\n"));
		screen.start().resume();
		awaitQuestion();
		assertEquals("Updated Low tide", message());
		undo();
		until("it is taken back", () -> MAIN.equals(text("main.frag")));
	}

	@Test
	public void anUpdateIsToldThoughTheScreenWasFinished()
			throws IOException {
		leaveWhileItIsWritten();
		screen.get().finish();
		screen.destroy();
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		awaitQueue();
		assertEquals("Updated Low tide", message());
	}

	private void leaveWhileItIsWritten() throws IOException {
		share(newer());
		awaitQuestion();
		in(R.id.library_apply).performClick();
		screen.pause().stop();
		until("it is written", () -> of("updated") != null);
		assertEquals(NEWER, text("main.frag"));
	}

	// Turned between the tap and the writing.
	@Test
	public void aTurnBeforeTheWritingLeavesNoButtonsOverIt()
			throws IOException {
		var then = turnedAfterTheTap();
		CountDownLatch go = hold();
		try {
			then.accept(null);
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			if (enabled(R.id.library_cancel)) {
				in(R.id.library_cancel).performClick();
			}
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		} finally {
			go.countDown();
		}
		awaitQueue();
		assertEquals("written, and told", NEWER + "Updated Low tide",
				text("main.frag") + message());
	}

	@Test
	public void aNewFolderChosenAfterATurnUpdatesNothing()
			throws IOException {
		var then = turnedAfterTheTap();
		ViewGroup rows = in(R.id.library_content);
		rows.getChildAt(rows.getChildCount() - 1).performClick();
		until("the chooser offers a folder", () -> enabled(R.id.chooser_use));
		then.accept(null);
		awaitQueue();
		assertEquals(MAIN, text("main.frag"));
	}

	private Consumer<Said> turnedAfterTheTap()
			throws IOException {
		share(newer());
		awaitQuestion();
		var then = lateSettling();
		in(R.id.library_apply).performClick();
		assertNotNull(then[0]);
		screen.recreate();
		awaitQuestion();
		return then[0];
	}

	@Test
	public void theFilesAreShownByATap() throws IOException {
		share(newer());
		awaitQuestion();
		ViewGroup rows = in(R.id.library_content);
		for (int i = 0; i < rows.getChildCount(); ++i) {
			if (rows.getChildAt(i) instanceof TextView row &&
					row.getText().toString().startsWith("1 file changes")) {
				assertNotNull(row.getCompoundDrawablesRelative()[2]);
				row.performClick();
				break;
			}
		}
		assertTrue(says(), says().contains("main.frag · changes\n" +
				"new.glsl · new\nold.glsl · goes\n"));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// What follows is a folder Walk of one's own, shared, and its ZIP changed
	// on a computer: unpacked and packed there by unzip and zip.
	private static final String WALK = """
			#include "sea.glsl"
			uniform vec2 resolution;
			float red = 0.0;
			float green = 0.0;
			float blue = 0.0;
			float more = 0.0;
			void main() {
				gl_FragColor = vec4(red, green, blue, sea(more));
			}
			""";

	private static File walk(String name) {
		return new File(file("").getParentFile(), "Walk/" + name);
	}

	private static String read(File file) {
		try {
			return file.exists() ? Files.readString(file.toPath()) : null;
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static void makeWalk() throws IOException {
		assertTrue(walk("").mkdir());
		Files.writeString(walk("main.frag").toPath(), WALK);
		Files.writeString(walk("sea.glsl").toPath(),
				"float sea(float x) { return x; }\n");
		Files.writeString(walk("Other.frag").toPath(), MAIN);
	}

	private static String with(String name, String value) {
		return WALK.replace(name + " = 0.0", name + " = " + value);
	}

	// By Share…, with Other.frag ticked or not, where it is there.
	private byte[] shareWalk(boolean other) throws IOException {
		LibraryShare sharing = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "share");
		while (Shadows.shadowOf(screen.get()).getNextStartedActivity() !=
				null) {
			// Of a sharing before.
		}
		sharing.choose(new Projects(RuntimeEnvironment.getApplication())
				.libraryKey(), ProjectPath.of("Walk"));
		if (walk("Other.frag").exists()) {
			until("the files are listed", () -> enabled(R.id.share_send));
			if (other) {
				tick(ShadowDialog.getLatestDialog().getWindow()
						.getDecorView(), "Other.frag").performClick();
			}
			in(R.id.share_send).performClick();
		}
		until("it is shared", () -> Shadows.shadowOf(screen.get())
				.peekNextStartedActivity() != null);
		// Read there, then kept on the queue.
		Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
				"OPENING"));
		awaitQueue();
		File last = null;
		for (File shared : Objects.requireNonNull(new File(RuntimeEnvironment
				.getApplication().getCacheDir(), "share").listFiles())) {
			last = last == null || shared.getName().compareTo(
					last.getName()) > 0 ? shared : last;
		}
		return Files.readAllBytes(new File(last, "Walk.zip").toPath());
	}

	private static CheckBox tick(View in, String name) {
		if (in instanceof CheckBox tick &&
				tick.getText().toString().startsWith(name)) {
			return tick;
		}
		for (int i = 0; in instanceof ViewGroup group &&
				i < group.getChildCount(); ++i) {
			CheckBox tick = tick(group.getChildAt(i), name);
			if (tick != null) {
				return tick;
			}
		}
		return null;
	}

	// main.frag gets text, where that is not null, and gone goes.
	private byte[] onTheMac(byte[] zip, String text, String... gone)
			throws Exception {
		File folder = temp.newFolder();
		Files.write(new File(folder, "in.zip").toPath(), zip);
		run(folder, "unzip", "-q", "in.zip", "-d", "out");
		File out = new File(folder, "out");
		if (text != null) {
			Files.writeString(new File(out, "Walk/main.frag").toPath(), text);
		}
		for (String file : gone) {
			assertTrue(new File(out, "Walk/" + file).delete());
		}
		run(out, "zip", "-q", "-r", "../Walk.zip", "Walk");
		return Files.readAllBytes(new File(folder, "Walk.zip").toPath());
	}

	private static void run(File in, String... command) throws Exception {
		Process process = new ProcessBuilder(command).directory(in)
				.redirectErrorStream(true).start();
		String said = new String(process.getInputStream().readAllBytes());
		assertEquals(said, 0, process.waitFor());
	}

	private void open(byte[] zip) {
		share(Uri.parse("content://mail/8/Walk.zip"), zip);
	}

	private String ask(byte[] zip) {
		open(zip);
		awaitQuestion();
		return says();
	}

	private void take() {
		in(R.id.library_apply).performClick();
		until("it is written", () -> job() == null &&
				ReflectionHelpers.getStaticField(ZipOpening.class, "last") !=
						null);
	}

	// Changed by hand three times and opened each time, nobody wrote here.
	private void changedThreeTimes(String stays, String here)
			throws Exception {
		makeWalk();
		byte[] zip = shareWalk(false);
		String before = WALK;
		for (String text : new String[]{with("red", "0.5"),
				with("red", "0.5") + "// more\n", with("red", "0.9")}) {
			undone = before;
			zip = onTheMac(zip, text);
			String says = ask(zip);
			assertTrue(says, says.contains(stays));
			assertFalse(says, says.contains(here));
			assertEquals(before, read(walk("main.frag")));
			take();
			assertEquals(text, read(walk("main.frag")));
			assertEquals(MAIN, read(walk("Other.frag")));
			before = text;
		}
		undo();
		until("the last is taken back", () -> undone.equals(read(walk(
				"main.frag"))));
	}

	// What an Undo brings back.
	private String undone;

	@Test
	public void oneChangedByHandThreeTimesAsksNothing() throws Exception {
		changedThreeTimes("Stays here\nOther.frag\nstays as it is here\n" +
				"From the ZIP\n", "Changed here");
	}

	@Test
	@Config(qualifiers = "de")
	public void oneChangedByHandThreeTimesAsksNothingInGerman()
			throws Exception {
		changedThreeTimes("Bleibt hier\nOther.frag\n" +
				"bleibt, wie sie hier ist\nAus der ZIP\n", "Hier geändert");
	}

	private void changedInBetween(String both, String merged, String decide)
			throws Exception {
		makeWalk();
		assertTrue(walk("Other.frag").delete());
		byte[] zip = onTheMac(shareWalk(false), with("red", "0.5"));
		ask(zip);
		take();
		String mine = with("red", "0.5").replace("more = 0.0", "more = 7.0");
		Files.writeString(walk("main.frag").toPath(), mine);
		// Another place comes together with it.
		String says = ask(onTheMac(zip, with("red", "0.5") +
				"// theirs\n"));
		assertTrue(says, says.contains(merged));
		in(R.id.library_cancel).performClick();
		until("it is put away", () -> job() == null);
		// The same one is asked, and nothing is written.
		says = ask(onTheMac(zip, with("red", "0.5").replace("more = 0.0",
				"more = 8.0")));
		assertTrue(says, says.contains(both));
		assertEquals(decide, button());
		assertEquals(mine, read(walk("main.frag")));
	}

	@Test
	public void aLineChangedHereInBetweenIsNotLost() throws Exception {
		changedInBetween("Changed here and in the ZIP", "Stays here\n" +
				"main.frag\nchanges, what was changed here stays in\n",
				"Decide");
	}

	@Test
	@Config(qualifiers = "de")
	public void aLineChangedHereInBetweenIsNotLostInGerman()
			throws Exception {
		changedInBetween("Hier und in der ZIP geändert", "Bleibt hier\n" +
				"main.frag\nändert sich, was hier geändert wurde, " +
				"bleibt drin\n", "Entscheiden");
	}

	private void notTicked(String stays, String goes) throws Exception {
		makeWalk();
		byte[] full = shareWalk(true);
		byte[] part = onTheMac(shareWalk(false), with("red", "0.5"));
		String says = ask(part);
		assertTrue(says, says.contains(stays));
		assertFalse(says, says.contains(goes));
		in(R.id.library_cancel).performClick();
		until("it is put away", () -> job() == null);

		// A friend, who has all of it from a ZIP.
		for (String file : new String[]{"main.frag", "sea.glsl", "Other.frag",
				""}) {
			assertTrue(walk(file).delete());
		}
		try (var all = Files.walk(RuntimeEnvironment.getApplication()
				.getDataDir().toPath())) {
			for (var record : all.filter(path -> path.getParent().endsWith(
					"unzipped")).toList()) {
				Files.delete(record);
			}
		}
		open(full);
		until("the chooser offers a folder", () -> enabled(R.id.chooser_use));
		in(R.id.chooser_use).performClick();
		until("it is unpacked", () -> job() == null &&
				walk("Other.frag").isFile());
		// Of a ZIP that had it, it was deleted.
		says = ask(onTheMac(full, with("red", "0.7"), "Other.frag"));
		assertTrue(says, says.contains(goes));
		in(R.id.library_cancel).performClick();
		until("it is put away", () -> job() == null);
		says = ask(part);
		assertTrue(says, says.contains(stays));
		assertFalse(says, says.contains(goes));
		take();
		assertEquals(with("red", "0.5"), read(walk("main.frag")));
		assertEquals(MAIN, read(walk("Other.frag")));
	}

	@Test
	public void aFileNotTickedStaysHereAndWithAFriend() throws Exception {
		notTicked("Stays here\nOther.frag\nstays as it is here\n", "1 goes");
	}

	@Test
	@Config(qualifiers = "de")
	public void aFileNotTickedStaysHereAndWithAFriendInGerman()
			throws Exception {
		notTicked("Bleibt hier\nOther.frag\nbleibt, wie sie hier ist\n",
				"1 fällt weg");
	}

	private void backToTheFirst(String older, String takes)
			throws Exception {
		makeWalk();
		byte[] first = onTheMac(shareWalk(false), with("red", "0.5"));
		ask(first);
		take();
		String says = ask(onTheMac(first, WALK));
		assertTrue(says, says.startsWith(older + "\n"));
		assertEquals(takes, button());
		take();
		assertEquals(WALK, read(walk("main.frag")));
	}

	@Test
	public void anAnswerThatGoesBackIsAnOlderOne() throws Exception {
		backToTheFirst("Older version of Walk?", "Take the older one");
	}

	@Test
	@Config(qualifiers = "de")
	public void anAnswerThatGoesBackIsAnOlderOneInGerman()
			throws Exception {
		backToTheFirst("Ältere Version von Walk?", "Ältere nehmen");
	}

	private void withoutItsFile(String both, String stays) throws Exception {
		makeWalk();
		String says = ask(onTheMac(shareWalk(false), with("red", "0.5"),
				".shadereditor-from"));
		assertTrue(says, says.contains(both));
		assertTrue(says, says.contains("Other.frag\n" + stays + "\n"));
		assertEquals(WALK, read(walk("main.frag")));
	}

	@Test
	public void withoutItsFileAllThatDiffersIsAsked() throws Exception {
		withoutItsFile("Changed here and in the ZIP", "stays as it is here");
	}

	@Test
	@Config(qualifiers = "de")
	public void withoutItsFileAllThatDiffersIsAskedInGerman()
			throws Exception {
		withoutItsFile("Hier und in der ZIP geändert",
				"bleibt, wie sie hier ist");
	}

	@Test
	@Config(shadows = TwoScreens.class)
	public void theWallpaperIsTheAnswerToWhatWasShared() throws Exception {
		makeWalk();
		byte[] zip = shareWalk(false);
		set(Copies.On.BOTH, "Walk/main.frag");
		ask(onTheMac(zip, with("red", "0.5")));
		assertTrue(tick().isChecked());
		take();
		assertEquals(with("red", "0.5"), shown(false));
	}
}
