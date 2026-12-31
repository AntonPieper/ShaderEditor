package de.markusfisch.android.shadereditor.activity.managers;

import java.util.List;
import android.view.View;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.android.material.snackbar.Snackbar;

import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.EditorInfo;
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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The bar's line says "Building" while the newest build has neither drawn
// nor failed for 300 ms. No GL runs here, so a build ends when the test says.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h780dp-port-420dpi")
public class BuildingLineTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private int announced;
	private long tapped;
	private CountDownLatch held;

	@Before
	public void start() throws IOException {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		for (String name : new String[]{"one.frag", "two.frag",
				"three.frag"}) {
			Files.write(new File(folder, name).toPath(),
					"void main() {}\n".getBytes(StandardCharsets.UTF_8));
		}
		var manager = RuntimeEnvironment.getApplication()
				.getSystemService(AccessibilityManager.class);
		Shadows.shadowOf(manager).setEnabled(true);
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		Screens.built(screen);
		open("one.frag");
		settled(true);
		rate("58 fps");
		assertLine("58 fps");
		announced();
	}

	@Test
	public void aQuickBuildShowsNothing() {
		open("two.frag");
		afterTap(299);
		assertLine("58 fps");
		settled(true);
		after(2000);
		assertLine("58 fps");
		assertEquals(0, announced());
	}

	@Test
	public void aSlowBuildSaysSoUntilItDrewAndIsSpokenOnceOfAnOpening() {
		open("two.frag");
		afterTap(299);
		assertLine("58 fps");
		after(1);
		assertLine(building());
		after(20_000);
		// The old picture draws on and reports its rate.
		rate("57 fps");
		assertLine(building());
		assertEquals(1, announced());
		drawn(57);
		assertLine("57 fps");
		assertEquals(0, announced());
	}

	@Test
	public void ofTwoInARowOnlyTheNewestEndsIt() {
		open("two.frag");
		int first = engine().requested();
		open("three.frag");
		after(300);
		assertLine(building());
		assertEquals(1, announced());
		settled(first, true);
		assertLine(building());
		drawn(58);
		assertLine("58 fps");
	}

	@Test
	public void aFailedBuildEndsIt() {
		open("two.frag");
		after(300);
		settled(false);
		// Long enough to be read, also where it failed.
		after(400);
		assertLine(building());
		after(300);
		assertLine("58 fps");
	}

	@Test
	public void aTypedBuildIsNeverSpoken() {
		int before = engine().requested();
		var code = (CodeView) screen.get().findViewById(R.id.code_view);
		var input = code.onCreateInputConnection(new EditorInfo());
		input.commitText("float a;\n", 1);
		Screens.untilOnClock("the typed text runs",
				() -> engine().requested() != before);
		after(300);
		assertLine(building());
		assertEquals(0, announced());
		drawn(58);
		assertLine("58 fps");
	}

	@Test
	public void aPausedShaderSaysItWhileItBuilds() {
		Frame frame = frame();
		frame.setPicture(false, 1, true);
		String paused = screen.get().getString(R.string.passes_paused);
		assertLine(paused);
		open("two.frag");
		frame.setPicture(false, 1, true);
		after(300);
		assertLine(building());
		drawn(0);
		assertLine(paused);
	}

	@Test
	public void aTurnKeepsSayingIt() {
		open("two.frag");
		after(300);
		assertEquals(1, announced());
		screen.recreate();
		round();
		Screens.awaitFirstFile(screen);
		after(300);
		assertLine(building());
		// It was opened before the turn, and said then.
		assertEquals(0, announced());
		drawn(58);
		assertNotEquals(building(), line());
	}

	@Test
	public void leavingEndsItAndComingBackAsksAgain() {
		open("two.frag");
		after(300);
		announced();
		screen.pause();
		assertNotEquals(building(), line());
		after(2000);
		assertNotEquals(building(), line());
		screen.resume();
		round();
		after(300);
		assertLine(building());
		assertEquals(0, announced());
		drawn(58);
		assertNotEquals(building(), line());
	}

	@Test
	public void whatIsTypedAfterNothingRanIsNotSpoken() {
		ShaderViewManager picture = ReflectionHelpers.getField(screen.get(),
				"shaderViewManager");
		picture.showNothing();
		int before = engine().requested();
		var code = (CodeView) screen.get().findViewById(R.id.code_view);
		code.onCreateInputConnection(new EditorInfo())
				.commitText("float a;\n", 1);
		Screens.untilOnClock("the typed text runs",
				() -> engine().requested() != before);
		after(300);
		assertLine(building());
		assertEquals(0, announced());
	}

	@Test
	public void aPictureNobodySeesIsNotSpokenOf() {
		ReflectionHelpers.callInstanceMethod(frame(), "pictureCovered",
				ReflectionHelpers.ClassParameter.from(boolean.class, true));
		open("two.frag");
		after(300);
		assertNotEquals(building(), line());
		assertEquals(0, announced());
	}

	@Test
	public void whatOpensBehindAnotherAppIsSaidOnTheReturn() {
		screen.pause();
		open("two.frag");
		after(2000);
		assertNotEquals(building(), line());
		assertEquals(0, announced());
		screen.resume();
		round();
		after(300);
		assertLine(building());
		assertEquals(1, announced());
	}

	// A shader of many files is read for seconds before the engine has it.
	@Test
	public void theReadingOfAShaderSaysItFromTheTapOnAndOnlyOnce() {
		var read = new CountDownLatch(1);
		hold(read);
		int before = engine().requested();
		tap("two.frag");
		// Not by after(), which waits for the thread held. The new name is
		// drawn first, and a frame moves the clock.
		var main = Shadows.shadowOf(Looper.getMainLooper());
		main.idle();
		main.idleFor(Duration.ofMillis(
				tapped + 299 - SystemClock.uptimeMillis()));
		assertLine("58 fps");
		main.idleFor(Duration.ofMillis(1));
		assertLine(building());
		assertEquals(1, announced());
		read.countDown();
		Screens.until("two.frag runs", () -> engine().requested() != before);
		after(300);
		assertLine(building());
		assertEquals(0, announced());
		drawn(58);
		assertLine("58 fps");
	}

	// A tap in the list closes the sheet over the code, and the bar is in
	// sight before the sheet stands.
	@Test
	public void theBarNamesTheTappedShaderWhileTheSheetStillMoves() {
		ShaderSheet sheet = ReflectionHelpers.getField(frame(), "sheet");
		var read = new CountDownLatch(1);
		hold(read);
		ReflectionHelpers.setField(sheet, "moving", true);
		tap("two.frag");
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertEquals("two.frag", ((FileNameView) screen.get()
				.findViewById(R.id.bar_name)).getName());
		read.countDown();
	}

	@Test
	public void aShaderThatCannotBeReadStopsSayingIt() {
		var read = new CountDownLatch(1);
		hold(read);
		tap("none.frag");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(300));
		assertLine(building());
		read.countDown();
		Screens.untilOnClock("none.frag fails",
				() -> !line().equals(building()));
	}

	@Test
	public void noPictureBehindTheCodeIsNotSaidToBeBuilt() {
		((ShaderViewManager) ReflectionHelpers.getField(screen.get(),
				"shaderViewManager")).setVisibility(false);
		var read = new CountDownLatch(1);
		hold(read);
		tap("two.frag");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(1000));
		assertNotEquals(building(), line());
		read.countDown();
	}

	// Nothing of a text is built: it stands.
	@Test
	public void aNoteBesideTheShaderIsNotSaidToBeBuilt() throws Exception {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		File sub = new File(folder, "proj");
		sub.mkdirs();
		Files.write(new File(sub, "main.frag").toPath(),
				"void main() {}\n".getBytes(StandardCharsets.UTF_8));
		Files.write(new File(sub, "notes.md").toPath(),
				"# Notes\n".getBytes(StandardCharsets.UTF_8));
		open("proj/main.frag");
		drawn(58);
		rate("58 fps");
		assertLine("58 fps");
		announced();
		int before = engine().requested();
		var read = new CountDownLatch(1);
		hold(read);
		tap("proj/notes.md");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(310));
		String said = line();
		int spoken = announced();
		read.countDown();
		ProjectFileManager files = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files");
		Screens.until("notes shown", () -> files.file().getPath().toString()
				.equals("proj/notes.md"));
		round();
		// Once the note shows, what runs beside it is named.
		assertEquals("no build | 58 fps | 0 | after "
						+ "\u25b6 proj/main.frag \u00b7 58 fps",
				(engine().requested() == before ? "no build | " : "built | ") +
				said + " | " + spoken + " | after " + line());
	}

	@Test
	public void theSecondOpenedWhileTheFirstBuildsIsSpokenToo() {
		open("two.frag");
		after(300);
		assertEquals(1, announced());
		open("three.frag");
		after(300);
		assertLine(building());
		assertEquals(1, announced());
	}

	@Test
	public void theNewNameStandsAndIsSpokenFromTheTapOn() {
		var read = new CountDownLatch(1);
		hold(read);
		tap("two.frag");
		assertEquals("two.frag", name());
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(300));
		assertEquals("two.frag, " + building(), lastSaid());
		read.countDown();
	}

	@Test
	public void aShaderThatCannotBeReadGivesTheOldNameBack() {
		var read = new CountDownLatch(1);
		hold(read);
		tap("none.frag");
		assertEquals("none.frag", name());
		read.countDown();
		Screens.untilOnClock("none.frag fails",
				() -> name().equals("one.frag"));
	}

	@Test
	public void theSecondTappedIsSpokenByItsOwnName() {
		open("two.frag");
		after(300);
		open("three.frag");
		after(300);
		assertEquals("three.frag, " + building(), lastSaid());
		assertEquals(2, announced());
	}

	@Test
	public void aQuickSecondAfterASlowFirstIsNotSpoken() {
		open("two.frag");
		after(300);
		assertEquals(1, announced());
		settled(true);
		open("three.frag");
		settled(true);
		engineRate(60);
		after(700);
		assertEquals(0, announced());
		assertNotEquals(building(), line());
	}

	@Test
	public void tappedAgainWhileItIsReadItIsSpokenOnce() {
		var read = new CountDownLatch(1);
		hold(read);
		tap("two.frag");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(300));
		assertEquals(1, announced());
		tap("two.frag");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(500));
		assertLine(building());
		assertEquals(0, announced());
		read.countDown();
	}

	@Test
	public void tappedAgainWhileItIsPreparedItIsSpokenOnce() {
		int before = shownNotPrepared();
		tap("two.frag");
		Screens.until("runs", () -> engine().requested() != before);
		after(700);
		assertLine(building());
		assertEquals(0, announced());
	}

	@Test
	public void aNoteTappedWhileItIsPreparedKeepsTheWord() throws Exception {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		Files.write(new File(folder, "notes.md").toPath(),
				"# Notes\n".getBytes(StandardCharsets.UTF_8));
		int before = shownNotPrepared();
		tap("notes.md");
		Screens.until("runs", () -> engine().requested() != before);
		after(700);
		assertLine(building());
		assertEquals(0, announced());
	}

	// The build of the shader before is not that of the one still read.
	@Test
	public void theBuildOfTheFirstLeavesTheSecondStillRead() {
		int before = shownNotPrepared();
		ProjectFileManager files = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files");
		Object built = files.build();
		Screens.untilJust("two is prepared", () -> files.build() != built);
		assertEquals("too late", before, engine().requested());
		var read = new CountDownLatch(1);
		hold(read);
		tap("three.frag");
		var main = Shadows.shadowOf(Looper.getMainLooper());
		Screens.untilJust("the plan of two",
				() -> engine().requested() != before);
		main.idleFor(Duration.ofMillis(400));
		// Told directly: round() would wait for the thread held.
		ShaderEngine.Listener listener = ReflectionHelpers.getField(engine(),
				"listener");
		listener.onSettled(engine().requested(), true);
		listener.onFramesPerSecond(57);
		main.idleFor(Duration.ofMillis(1500));
		assertEquals("three.frag", name());
		assertLine(building());
		int two = engine().requested();
		read.countDown();
		Screens.until("three runs", () -> engine().requested() != two);
		after(700);
		assertEquals(1, announced());
	}

	@Test
	public void aJumpElsewhereWhileTheTappedIsReadLeavesNothingOfIt() {
		var read = new CountDownLatch(1);
		hold(read);
		tap("two.frag");
		((ProjectFileManager) ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files"))
				.openAt(ProjectPath.parse("three.frag").value(), 1, 0);
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(400));
		assertEquals("one.frag", name());
		assertLine("58 fps");
		assertEquals(0, announced());
		read.countDown();
	}

	// A main file of another project is called as its folder before that
	// project is read. The examples open at API 23 only.
	@Test
	@Config(sdk = 23)
	public void aMainFileOfAnotherProjectIsNamedByItsFolder()
			throws IOException {
		var other = new AtomicReference<String>();
		new Projects(RuntimeEnvironment.getApplication()).examples("Examples",
				other::set);
		Screens.until("examples", () -> other.get() != null);
		var assets = RuntimeEnvironment.getApplication().getAssets();
		String group = assets.list("examples")[0];
		String folder = assets.list("examples/" + group)[0];
		var read = new CountDownLatch(1);
		hold(read);
		((ProjectFileManager) ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files"))
				.open(other.get(), ProjectPath.parse(
						group + "/" + folder + "/main.frag").value(), false);
		assertEquals(folder, name());
		read.countDown();
	}

	// A folder with its main.frag at its root is a project of its own, in
	// no folder that could name it.
	@Test
	public void aFolderOpenedIsNamedAsItWillBe() throws IOException {
		File folder = new File(RuntimeEnvironment.getApplication()
				.getFilesDir(), "Aurora");
		folder.mkdirs();
		Files.write(new File(folder, "main.frag").toPath(),
				"void main() {}\n".getBytes(StandardCharsets.UTF_8));
		var id = new AtomicReference<String>();
		new Projects(RuntimeEnvironment.getApplication()).openDirectory(folder,
				opened -> id.set(opened.id()));
		Screens.until("folder", () -> id.get() != null);
		var read = new CountDownLatch(1);
		hold(read);
		((ProjectFileManager) ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files"))
				.open(id.get(), ProjectPath.parse("main.frag").value(), false);
		assertEquals("Aurora", name());
		read.countDown();
	}

	// The sheet's actions take the file that is open.
	@Test
	public void theSheetNamesWhatItsActionsTake() {
		var read = new CountDownLatch(1);
		hold(read);
		tap("two.frag");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(100));
		assertEquals("two.frag", name());
		assertEquals("one.frag", ((FileNameView) screen.get()
				.findViewById(R.id.sheet_name)).getName());
		read.countDown();
		Screens.until("two.frag is named over its actions", () ->
				"two.frag".equals(((FileNameView) screen.get()
						.findViewById(R.id.sheet_name)).getName()));
	}

	// One file and no row: the name in the bar is what has its menu.
	@Test
	public void theNameOfATappedShaderHasNoMenuOfTheOpenFile() {
		View names = screen.get().findViewById(R.id.bar_names);
		Screens.until("the name has the menu", names::isLongClickable);
		var read = new CountDownLatch(1);
		hold(read);
		tap("two.frag");
		assertFalse(names.isLongClickable());
		assertFalse(names.performLongClick());
		assertEquals(0, ReflectionHelpers.<List<?>>callInstanceMethod(
				(Object) ReflectionHelpers.getField(ReflectionHelpers.getField(
						ReflectionHelpers.getField(screen.get(), "screen"),
						"extraKeysManager"), "files"), "nameActs").size());
		read.countDown();
		Screens.until("its own menu", names::isLongClickable);
	}

	// The line is of the file still open, the name already of the other.
	@Test
	public void theOldFilesLineDoesNotStandBesideTheTappedName() {
		frame().setProblems(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "wrong",
				ProjectPath.parse("one.frag").value(), 19, "wrong")));
		round();
		View state = screen.get().findViewById(R.id.bar_state);
		assertEquals(View.VISIBLE, state.getVisibility());
		var read = new CountDownLatch(1);
		hold(read);
		tap("two.frag");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(100));
		assertEquals("two.frag", name());
		assertEquals(View.GONE, state.getVisibility());
		read.countDown();
	}

	// Without a rate the line says what folder the open file is in.
	@Test
	public void theOldFilesFolderDoesNotStandUnderTheTappedName() {
		rate(null);
		String folder = line();
		assertFalse(folder.isEmpty());
		var read = new CountDownLatch(1);
		hold(read);
		tap("two.frag");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(100));
		assertEquals("two.frag", name());
		assertLine("");
		assertEquals(folder, ((TextView) screen.get()
				.findViewById(R.id.sheet_line)).getText().toString());
		read.countDown();
		Screens.until("two.frag is shown", () -> line().equals(folder));
	}

	// The error is not said over the picture; why it stops is.
	@Test
	public void fullScreenSaysWhyBesideAnError() {
		code();
		full();
		var error = new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				"wrong", ProjectPath.parse("one.frag").value(), 3, "wrong");
		report(error);
		assertEquals("", message());
		report(error, noRoom());
		assertSaysNoRoom();
	}

	@Test
	public void fullScreenSaysOnceThatTheWorldsWindowWaits() {
		full();
		report(notRead());
		assertSaysWaits();
		after(10_000);
		assertEquals("", message());
		// Read, and then not again.
		report();
		report(notRead());
		assertEquals("", message());
	}

	// The engine's order: "no room" is of the build, what is kept is last.
	@Test
	public void noRoomIsSaidAfterTheWindowWaits() {
		full();
		report(notRead());
		assertSaysWaits();
		after(10_000);
		report(noRoom(), notRead());
		assertSaysNoRoom();
	}

	@Test
	public void noRoomIsNotHiddenByAPartThatStillWaits() {
		full();
		report(notRead());
		after(10_000);
		report(noRoom(), notRead());
		assertSaysNoRoom();
	}

	@Test
	public void eachReasonIsSaidOnceWhileAPartComesAndGoes() {
		full();
		report(noRoom());
		assertSaysNoRoom();
		after(10_000);
		for (int i = 0; i < 4; ++i) {
			report(noRoom(), notRead());
			if (i == 0) {
				assertSaysWaits();
			} else {
				assertEquals("", message());
			}
			after(10_000);
			report(noRoom());
			assertEquals("", message());
			after(10_000);
		}
	}

	private static ProjectDiagnostic notRead() {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				Said.of(Said.Kind.WORLD_NOT_READ),
				ProjectPath.parse("one.frag").value(), 1);
	}

	private void assertSaysWaits() {
		assertTrue(message(), message().contains(screen.get()
				.getString(R.string.said_world_not_read)));
	}

	// Full screen has no line in the code to say it.
	@Test
	public void fullScreenSaysWhyTheWorldsWindowStops() {
		full();
		report(noRoom());
		assertSaysNoRoom();
		assertTrue(frame().fullScreen().isActive());
	}

	// One that is not said there stands before it in every report.
	@Test
	public void anotherWarningFirstReportedInFullScreenIsPassedOver() {
		full();
		report(unsetTime());
		assertEquals("", message());
		report(unsetTime(), noRoom());
		assertSaysNoRoom();
	}

	// The screen made anew knows of no warning.
	@Test
	public void aTurnInFullScreenKeepsNoOtherWarningInTheWay() {
		code();
		report(unsetTime());
		full();
		screen.recreate();
		round();
		Screens.awaitFirstFile(screen);
		round();
		assertTrue(frame().fullScreen().isActive());
		report(unsetTime());
		report(unsetTime(), noRoom());
		assertSaysNoRoom();
	}

	// The engine says it once: nothing is reported as Full screen starts.
	@Test
	public void aWindowStoppedBehindTheCodeIsExplainedOnceInFullScreen() {
		code();
		report(noRoom());
		full();
		assertSaysNoRoom();
		after(10_000);
		assertEquals("", message());
		report(noRoom());
		assertEquals("", message());
		code();
		full();
		assertEquals("", message());
	}

	private void full() {
		frame().fullScreen().start();
		round();
		assertTrue(frame().fullScreen().isActive());
	}

	// The first picture of all may have brought Full screen by itself.
	private void code() {
		frame().fullScreen().end();
		round();
	}

	private void report(ProjectDiagnostic... all) {
		ShaderEngine.Listener listener = ReflectionHelpers.getField(engine(),
				"listener");
		listener.onDiagnostics(List.of(all));
		round();
	}

	private static ProjectDiagnostic noRoom() {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				Said.of(Said.Kind.WORLD_NO_ROOM),
				ProjectPath.parse("one.frag").value(), 1);
	}

	private static ProjectDiagnostic unsetTime() {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				Said.of(Said.Kind.UNSET_TYPE, "time", "uniform float time"),
				ProjectPath.parse("one.frag").value(), 2);
	}

	// What the message over the screen says, "" without one.
	private String message() {
		Snackbar message = (Snackbar) screen.get().getWindow()
				.getDecorView().getTag(R.id.message_kept);
		return message == null || !message.isShownOrQueued() ? ""
				: ((TextView) message.getView().findViewById(
				com.google.android.material.R.id.snackbar_text))
				.getText().toString();
	}

	private void assertSaysNoRoom() {
		assertTrue(message(), message().contains(screen.get()
				.getString(R.string.said_world_no_room)));
	}

	// What a file that arrives takes, its title says at once.
	@Test
	public void theSheetStillOpeningNamesTheFileThatArrives() {
		Object frame = ReflectionHelpers.getField(screen.get(), "frame");
		Object sheet = ReflectionHelpers.getField(frame, "sheet");
		ReflectionHelpers.setField(sheet, "moving", true);
		open("two.frag");
		assertEquals("two.frag", ((FileNameView) screen.get()
				.findViewById(R.id.sheet_name)).getName());
		ReflectionHelpers.setField(sheet, "moving", false);
	}

	@Test
	public void nothingRunsAndTheReadFailsEndsTheWord() {
		shownNotPrepared();
		ProjectFileManager files = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files");
		Object built = files.build();
		int before = engine().requested();
		Screens.untilJust("prepared", () -> files.build() != built);
		var read = new CountDownLatch(1);
		hold(read);
		tap("none.frag");
		Screens.untilJust("plan", () -> engine().requested() != before);
		((ShaderViewManager) ReflectionHelpers.getField(screen.get(),
				"shaderViewManager")).showNothing();
		read.countDown();
		Screens.untilOnClock("none.frag fails",
				() -> !name().equals("none.frag"));
		assertNotEquals(building(), line());
	}

	// two.frag was said while it was read; its text shows, its build is
	// still prepared.
	private int shownNotPrepared() {
		var read = new CountDownLatch(1);
		hold(read);
		int before = engine().requested();
		tap("two.frag");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(310));
		assertEquals(1, announced());
		read.countDown();
		ProjectFileManager files = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files");
		Screens.untilJust("shown", () -> files.file().getPath().toString()
				.equals("two.frag") && "two.frag".equals(String.valueOf(
				files.file().getProject().running())));
		assertEquals("too late", before, engine().requested());
		return before;
	}

	private String name() {
		return ((FileNameView) screen.get().findViewById(R.id.bar_name))
				.getName();
	}

	private String lastSaid() {
		var manager = RuntimeEnvironment.getApplication()
				.getSystemService(AccessibilityManager.class);
		String said = "";
		for (AccessibilityEvent event : Shadows.shadowOf(manager)
				.getSentAccessibilityEvents()) {
			if (event.getEventType() ==
					AccessibilityEvent.TYPE_ANNOUNCEMENT) {
				said = String.join("", event.getText());
			}
		}
		return said;
	}

	// Run by hand: a key typed while what was opened is prepared drops that
	// build, and no other follows until Run.
	@Test
	public void aKeyTypedBeforeTheEngineHasItDoesNotLeaveTheWord() {
		ReflectionHelpers.setField(ShaderEditorApp.preferences, "runMode", 2);
		assertFalse(ShaderEditorApp.preferences.doesRunOnChange());
		ProjectFileManager files = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files");
		int before = engine().requested();
		tap("two.frag");
		Screens.untilJust("shown", () -> files.file().getPath().toString()
				.equals("two.frag") && "two.frag".equals(String.valueOf(
				files.file().getProject().running())));
		assertEquals("typed too late", before, engine().requested());
		var code = (CodeView) screen.get().findViewById(R.id.code_view);
		code.onCreateInputConnection(new EditorInfo())
				.commitText("float a;\n", 1);
		round();
		after(60_000);
		round();
		assertEquals("no plan came", before, engine().requested());
		assertNotEquals(building(), line());
	}

	// Also after a failed assertion, or the next to use the thread waits.
	@After
	public void letRead() {
		if (held != null) {
			held.countDown();
		}
	}

	// The storage thread reads nothing until then.
	private void hold(CountDownLatch until) {
		held = until;
		ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
				"QUEUE").execute(() -> {
			try {
				until.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
	}

	private void tap(String name) {
		ProjectFileManager files = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files");
		tapped = SystemClock.uptimeMillis();
		files.open(files.key(), ProjectPath.parse(name).value(), false);
	}

	// A build just over the delay must not flash the word, and the rate that
	// follows it comes a moment after the first frame.
	@Test
	public void theWordStaysToBeReadUntilTheNewRateIsThere() {
		open("two.frag");
		afterTap(300);
		assertLine(building());
		after(100);
		settled(true);
		assertLine(building());
		engineRate(31);
		assertLine(building());
		after(450);
		assertLine(building());
		after(100);
		assertLine("31 fps");
	}

	@Test
	public void theWordWaitsForARateNotForever() {
		open("two.frag");
		after(5000);
		settled(true);
		after(900);
		assertLine(building());
		after(200);
		assertNotEquals(building(), line());
	}

	// The first frame, the rate after it, and the word's time is up.
	private void drawn(int fps) {
		settled(true);
		engineRate(fps);
		after(700);
	}

	private void engineRate(int fps) {
		ShaderEngine.Listener listener = ReflectionHelpers.getField(engine(),
				"listener");
		listener.onFramesPerSecond(fps);
		round();
	}

	private String building() {
		return screen.get().getString(R.string.tuning_building);
	}

	private String line() {
		return ((TextView) screen.get().findViewById(R.id.bar_line))
				.getText().toString();
	}

	private void assertLine(String expected) {
		assertEquals(expected, line());
	}

	private Frame frame() {
		return ReflectionHelpers.getField(screen.get(), "frame");
	}

	private void rate(String rate) {
		frame().setFrameRate(rate);
		round();
	}

	// Lets time pass until millis after the tap of open().
	private void afterTap(int millis) {
		after((int) (tapped + millis - SystemClock.uptimeMillis()));
	}

	// Runs what is due, then lets millis pass.
	private void after(int millis) {
		round();
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(millis));
	}

	private ShaderEngine engine() {
		return ((ShaderView) screen.get().findViewById(R.id.preview))
				.getEngine();
	}

	private void settled(boolean drew) {
		settled(engine().requested(), drew);
	}

	private void settled(int request, boolean drew) {
		ShaderEngine.Listener listener = ReflectionHelpers.getField(engine(),
				"listener");
		listener.onSettled(request, drew);
		round();
	}

	// Opens name and returns once it is given to the engine.
	private void open(String name) {
		ProjectFileManager files = ReflectionHelpers.getField(
				ReflectionHelpers.getField(screen.get(), "screen"), "files");
		ProjectPath path = ProjectPath.parse(name).value();
		int before = engine().requested();
		tapped = SystemClock.uptimeMillis();
		files.open(files.key(), path, false);
		Screens.until(name + " runs", () -> path.equals(
				files.file().getPath()) && engine().requested() != before);
		round();
	}

	// How often a screen reader was told "Building" since the last call.
	private int announced() {
		var manager = RuntimeEnvironment.getApplication()
				.getSystemService(AccessibilityManager.class);
		int count = 0;
		for (AccessibilityEvent event : Shadows.shadowOf(manager)
				.getSentAccessibilityEvents()) {
			if (event.getEventType() ==
					AccessibilityEvent.TYPE_ANNOUNCEMENT &&
					event.getText().toString().contains(building())) {
				++count;
			}
		}
		int since = count - announced;
		announced = count;
		return since;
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
