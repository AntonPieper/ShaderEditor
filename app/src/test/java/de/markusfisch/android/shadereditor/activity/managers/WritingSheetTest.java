package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.graphics.Insets;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowInputMethodManager;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.widget.MarkdownView;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;

// The description and the README written in the sheet, on the real screen.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Typed on 35 only: the text layout of 23 never ends here, as in
// WrappedLinesTest.
@Config(sdk = 35, qualifiers = "w360dp-h800dp-xhdpi",
		shadows = {WritingSheetTest.Keyboard.class,
				WritingSheetTest.InputMethods.class})
public class WritingSheetTest {
	private static final String CODE = "void main() {}\n";

	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	// As Android, which drops what is asked before the window has the focus.
	@Implements(InputMethodManager.class)
	public static class InputMethods extends ShadowInputMethodManager {
		@Implementation
		@Override
		protected boolean showSoftInput(View view, int flags) {
			return view.hasWindowFocus() && super.showSoftInput(view, flags);
		}
	}

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File library;

	@Before
	public void start() throws IOException {
		Keyboard.open = false;
		library = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		new File(library, "Rain").mkdirs();
		write("none.frag", CODE);
		write("one.frag", "#version 100\n// code\n\n/// Waves that rise\n" +
				"/// with the battery.\n///\n///   - kept  as it is\n\n" + CODE);
		write("two.frag", "/// First.\n\n" + CODE + "\n/// Second one.\n\n" +
				"int i;\n");
		write("crlf.frag", "/// Old.\r\n///\r\n///  Kept  so.\r\n\r\n" +
				"void main() {}\r\n");
		write("block.frag", "/**\n * Old.\n */\n\n" + CODE);
		write("Rain/main.frag", CODE);
		write("Rain/solids.glsl", "");
		write("Rain/the eye.frag", CODE);
		write("Rain/README.md", "# Rain\r\n\r\nA window at night.\r\n\r\n" +
				"By somebody.\r\n");
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
	}

	@Test
	public void aNewDescriptionIsTypedAndOneUndoTakesItBack()
			throws IOException {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		type("Green waves.");
		enter();
		type("Best at night.");
		done();
		assertEquals("/// Green waves.\n///\n/// Best at night.\n\n" + CODE,
				code());
		assertEquals("Green waves. " + more(), shown());
		assertEquals(View.GONE, describe().getVisibility());
		assertStored(code(), "none.frag");
		document().undo();
		assertEquals(CODE, code());
	}

	@Test
	public void nothingTypedWritesNothing() {
		openSheetOf("one.frag");
		String before = code();
		change();
		done();
		assertEquals(before, code());
		assertFalse(document().canUndo());
	}

	@Test
	public void onlyTheChangedParagraphIsBrokenAnew() {
		openSheetOf("one.frag");
		String before = code();
		change();
		Document written = written();
		assertEquals("Waves that rise with the battery.\n\n  - kept  as it is",
				written.text().toString());
		written.select(5, 5);
		type(" all");
		done();
		assertEquals(before.replace("/// Waves that rise\n" +
						"/// with the battery.\n",
				"/// Waves all that rise with the\n/// battery.\n"), code());
	}

	@Test
	public void undoInTheSheetGoesStepByStep() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		type("One");
		enter();
		type("Two");
		View undo = writing().findViewById(R.id.write_undo);
		undo.performClick();
		assertEquals("One\n\n", written().text().toString());
		undo.performClick();
		assertEquals("One", written().text().toString());
		done();
		assertEquals("/// One\n\n" + CODE, code());
	}

	@Test
	public void emptiedTheCommentGoes() {
		openSheetOf("block.frag");
		change();
		written().replace(0, written().text().length(),
				de.markusfisch.android.shadereditor.editor.Text.EMPTY);
		done();
		assertEquals(CODE, code());
	}

	@Test
	public void aTapInTheSheetOfSeveralWritesThatOne() {
		openSheetOf("two.frag");
		change();
		// The sheet that reads, to choose from.
		TextView second = row("Second one.");
		assertNotNull(second);
		touch(second, second.getPaint().measureText("Second one.") + 4);
		settle();
		assertEquals("Second one.", written().text().toString());
		type("!");
		done();
		assertEquals("/// First.\n\n" + CODE + "\n/// Second one.!\n\n" +
				"int i;\n", code());
		// Back where it was chosen, which says it anew.
		assertNotNull(row("Second one.!"));
	}

	@Test
	public void leavingTheAppKeepsTheTextAsOneStep() throws IOException {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		type("Half");
		screen.pause().stop();
		settle();
		assertStored("/// Half\n\n" + CODE, "none.frag");
		screen.restart().resume();
		settle();
		type(" done");
		done();
		assertEquals("/// Half done\n\n" + CODE, code());
		document().undo();
		assertEquals(CODE, code());
	}

	@Test
	public void theProcessEndedWhileWritingAndNothingIsLost()
			throws IOException {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		type("Kept.");
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		settle();
		assertStored("/// Kept.\n\n" + CODE, "none.frag");
	}

	@Test
	public void aTurnKeepsTheSheetItsTextAndItsUndo() {
		openSheetOf("one.frag");
		change();
		type(" Turned.");
		BottomSheetDialog before = writing();
		screen.recreate();
		settle();
		assertFalse(before.isShowing());
		assertTrue(writing() != before && writing().isShowing());
		assertTrue(written().text().toString().endsWith("as it is Turned."));
		writing().findViewById(R.id.write_undo).performClick();
		assertTrue(written().text().toString().endsWith("as it is"));
		type(" Again.");
		done();
		assertTrue(code(), code().contains("it is Again."));
		document().undo();
		assertTrue(code(), code().contains("///   - kept  as it is\n"));
	}

	// Made anew, what was there stands at once: the sheet that reads and the
	// one that writes over it.
	@Test
	public void aTurnBringsNoSheetInAnew() {
		openSheetOf("two.frag");
		change();
		touch(row("Second one."), 1);
		settle();
		assertTrue(slidesIn(writing()));
		screen.recreate();
		settle();
		assertFalse(slidesIn(writing()));
		int shown = 0;
		for (android.app.Dialog dialog : ShadowDialog.getShownDialogs()) {
			if (dialog.isShowing()) {
				assertFalse(slidesIn(dialog));
				++shown;
			}
		}
		assertEquals(2, shown);
	}

	// The page is read off the main thread: a sheet drawn before it is there
	// holds its name only, low on the screen, and then jumps up.
	@Test
	public void aTurnShowsTheSheetThatReadsInItsPlaceAtOnce() {
		openSheetOf("two.frag");
		change();
		// Held: the file's own words until the screen is made anew, the
		// page until the sheet was looked at.
		CountDownLatch words = hold(Describing.class, "READING");
		CountDownLatch read = hold(MarkdownView.class, "PARSING");
		android.app.Dialog dialog;
		View sheet;
		boolean drawn;
		int top;
		try {
			screen.recreate();
			// A frame held back asks for the next at once: with time the
			// looper is idle between them.
			ShadowChoreographer.setPaused(true);
			ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
			words.countDown();
			for (int i = 0; i < 4; ++i) {
				Shadows.shadowOf(Looper.getMainLooper()).idleFor(
						Duration.ofSeconds(1));
				Screens.finish(ReflectionHelpers.<ExecutorService>getStaticField(
						Describing.class, "READING"));
			}
			dialog = ShadowDialog.getLatestDialog();
			sheet = dialog.findViewById(
					com.google.android.material.R.id.design_bottom_sheet);
			// Whether a frame would be drawn now, and where the sheet is.
			drawn = !dialog.getWindow().getDecorView().getViewTreeObserver()
					.dispatchOnPreDraw();
			top = sheet.getTop();
		} finally {
			words.countDown();
			read.countDown();
		}
		settle();
		assertTrue("drawn at " + top + ", stands at " + sheet.getTop(),
				!drawn || top == sheet.getTop());
		assertFalse("never drawn", dialog.getWindow().getDecorView()
				.getViewTreeObserver().dispatchOnPreDraw());
	}

	// Let the thread of the executor wait, until the latch is counted down.
	private static CountDownLatch hold(Class<?> owner, String executor) {
		CountDownLatch latch = new CountDownLatch(1);
		ReflectionHelpers.<ExecutorService>getStaticField(owner, executor)
				.execute(() -> {
			try {
				latch.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		return latch;
	}

	private static boolean slidesIn(android.app.Dialog dialog) {
		return dialog.getWindow().getAttributes().windowAnimations !=
				R.style.Animation_ShaderEditor_SheetStands;
	}

	@Test
	@Config(sdk = {23, 35})
	public void aTurnKeepsTheKeyboard() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		Keyboard.open = true;
		imm().hideSoftInputFromWindow(null, 0);
		screen.recreate();
		settle();
		focusSheet();
		assertTrue(Shadows.shadowOf(imm()).isSoftInputVisible());
		// Turned again before it is back: what a window without the focus
		// sees may be the keyboard of the one before.
		Keyboard.open = true;
		screen.recreate();
		settle();
		layoutSheet();
		Keyboard.open = false;
		imm().hideSoftInputFromWindow(null, 0);
		screen.recreate();
		settle();
		focusSheet();
		assertTrue(Shadows.shadowOf(imm()).isSoftInputVisible());
	}

	// Made anew, the window behind has the focus before the sheet is back:
	// it would tell the keyboard of a field with no type and no flags.
	@Test
	@Config(sdk = {23, 35})
	public void theWindowBehindTheWritingSheetTakesNoKeyboard() {
		openSheetOf("none.frag");
		assertTrue(behindTakesKeyboard());
		describe().performClick();
		settle();
		assertFalse(behindTakesKeyboard());
		screen.recreate();
		assertFalse(behindTakesKeyboard());
		settle();
		assertFalse(behindTakesKeyboard());
		done();
		assertTrue(behindTakesKeyboard());
		screen.recreate();
		settle();
		assertTrue(behindTakesKeyboard());
	}

	@Test
	public void backGivesTheCodeItsKeyboardAgain() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		writing().onBackPressed();
		settle();
		assertTrue(behindTakesKeyboard());
	}

	@Test
	public void aSwipeGivesTheCodeItsKeyboardAgain() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		writing().getBehavior().setState(BottomSheetBehavior.STATE_HIDDEN);
		layoutSheet();
		settle();
		assertTrue(behindTakesKeyboard());
	}

	// No sheet would show, and the window would keep to take no keyboard.
	@Test
	public void aReadmeLoadedOnceAnotherFileCameIsNotWritten() {
		openSheetOf("Rain/main.frag");
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		String key = files.key();
		ProjectPath main = files.file().getPath();
		ProjectPath other = ProjectPath.parse("Rain/solids.glsl").value();
		// Both were shown, so the other is in memory and shows at once.
		for (ProjectPath path : new ProjectPath[]{other, main}) {
			files.open(key, path, false);
			Screens.until("the file opened",
					() -> path.equals(files.file().getPath()));
		}
		settle();
		about().performClick();
		touch(row("A window at night."), 1);
		OpenProject project = files.file().getProject();
		Map<ProjectPath, ?> opening =
				ReflectionHelpers.getField(project, "opening");
		ProjectPath readme = ProjectPath.parse("Rain/README.md").value();
		// One task at a time until the tap has asked for the README: what
		// answers is a later one.
		Screens.untilJust("the README is asked for",
				() -> opening.containsKey(readme));
		files.switchTo(other);
		assertEquals(other, files.file().getPath());
		Screens.until("the README read", () -> !opening.containsKey(readme));
		settle();
		assertNull(writing());
		assertTrue(behindTakesKeyboard());
	}

	private boolean behindTakesKeyboard() {
		return (screen.get().getWindow().getAttributes().flags &
				WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM) == 0;
	}

	@Test
	@Config(sdk = {23, 35})
	public void aTurnBeforeTheFirstKeyboardIsUpBringsIt() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		imm().hideSoftInputFromWindow(null, 0);
		screen.recreate();
		settle();
		focusSheet();
		assertTrue(Shadows.shadowOf(imm()).isSoftInputVisible());
	}

	@Test
	@Config(sdk = {23, 35})
	public void aTurnLeavesAClosedKeyboardClosed() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		// It came up, and was closed.
		focusSheet();
		Keyboard.open = true;
		layoutSheet();
		Keyboard.open = false;
		imm().hideSoftInputFromWindow(null, 0);
		screen.recreate();
		settle();
		focusSheet();
		assertFalse(Shadows.shadowOf(imm()).isSoftInputVisible());
		assertTrue((writing().getWindow().getAttributes().softInputMode &
				WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE) !=
				WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
	}

	@Test
	public void whatWasWrittenInAReadmeShowsAtOnce() {
		openReadme();
		type("Now. ");
		done();
		assertNotNull(row("Now. A window at night."));
		assertEquals("Now. A window at night. " + more(), shown());
		// Also past what the line under the name says.
		touch(row("By somebody."), 1);
		Screens.until("the README loaded", () -> {
			settle();
			return writing() != null && writing().isShowing();
		});
		type("Made ");
		done();
		assertNotNull(row("Made By somebody."));
	}

	@Test
	public void afterATurnTheCaretsLineIsInSight() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		// Paragraphs above, so that the long one is not measured before it
		// is asked for.
		type("Rain.\n\n".repeat(40) +
				"drops run down the window ".repeat(200).trim());
		RuntimeEnvironment.setQualifiers("+w800dp-h360dp-land");
		screen.configurationChange();
		settle();
		focusSheet();
		assertTrue("before the keyboard", caretInSight());
		// The keyboard, which comes after the first layout.
		writing().findViewById(com.google.android.material.R.id.container)
				.dispatchApplyWindowInsets(new WindowInsets.Builder()
						.setInsets(WindowInsets.Type.ime(),
								Insets.of(0, 0, 0, 440))
						.setVisible(WindowInsets.Type.ime(), true)
						.build());
		settle();
		assertTrue("with the keyboard", caretInSight());
	}

	private boolean caretInSight() {
		CodeView text = writing().findViewById(R.id.write_text);
		return (text.scroll()[2] & 1) != 0;
	}

	@Test
	@Config(sdk = {23, 35})
	public void theWordsStandUnderTheName() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		View name = writing().findViewById(R.id.write_name);
		CodeView text = writing().findViewById(R.id.write_text);
		View hint = writing().findViewById(R.id.write_hint);
		int margin = name.getLeft() + name.getPaddingLeft();
		assertTrue(margin > 0);
		assertEquals(margin, ((View) text.getParent()).getLeft() +
				hint.getLeft() + hint.getPaddingLeft());
		assertEquals(margin, ((View) text.getParent()).getLeft() +
				text.getLeft() + text.getPaddingLeft());
	}

	@Test
	public void aCommentChangedMeanwhileIsNotOverwritten() {
		openSheetOf("block.frag");
		change();
		type(" Mine.");
		Document file = document();
		file.replace(0, file.text().length(), de.markusfisch.android
				.shadereditor.editor.Text.of("/**\n * Theirs.\n */\n\n" +
						CODE));
		done();
		assertEquals("/// Old. Mine.\n\n/**\n * Theirs.\n */\n\n" + CODE,
				code());
	}

	@Test
	public void changedElsewhereBetweenTwoLeavingsItStandsOnce() {
		openSheetOf("block.frag");
		change();
		type(" One");
		leaveAndReturnAfterAChange();
		type(" two");
		screen.pause().stop();
		screen.restart().resume();
		settle();
		type(" three");
		done();
		assertEquals("/**\n * Old. One two three\n */\n\n" + CODE +
				"// theirs\n", code());
	}

	@Test
	public void aNewOneChangedElsewhereBetweenTwoLeavingsStandsOnce() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		type("One");
		leaveAndReturnAfterAChange();
		type(" two");
		screen.pause().stop();
		screen.restart().resume();
		settle();
		type(" three");
		done();
		assertEquals("/// One two three\n\n" + CODE + "// theirs\n", code());
	}

	@Test
	public void aReadmeChangedElsewhereGetsTheTextBeside() {
		openReadme();
		Document file = readme();
		type("ONE ");
		file.replace(0, file.text().length(), Text.of("Rainbows."));
		screen.pause().stop();
		screen.restart().resume();
		settle();
		String mine = written().text().toString();
		assertEquals("Rainbows.\n\n" + mine, file.text().toString());
		// Left alone since, the copy beside is what changes.
		written().select(0, 0);
		type("TWO ");
		done();
		assertEquals("Rainbows.\n\nTWO " + mine, file.text().toString());
	}

	@Test
	public void anOlderCopyOfTheReadmeTakesNothingAway() {
		openReadme();
		Document file = readme();
		String older = file.text().toString();
		type("MINE ");
		screen.pause().stop();
		file.replace(0, file.text().length(), Text.of(older));
		screen.restart().resume();
		settle();
		written().select(written().text().length(),
				written().text().length());
		type("AGAIN");
		done();
		assertEquals(older + "\n" + written(older) + "\n",
				file.text().toString());
	}

	@Test
	public void erasingWhatWasTypedLastKeepsTheCopyBeside() {
		openReadme();
		Document file = readme();
		String older = file.text().toString();
		type("MINE ");
		screen.pause().stop();
		file.replace(0, file.text().length(), Text.of(older));
		screen.restart().resume();
		settle();
		int end = written().text().length();
		written().select(end, end);
		type("AGAIN");
		screen.pause().stop();
		screen.restart().resume();
		settle();
		written().replace(end, end + 5, Text.EMPTY);
		done();
		assertEquals(older + "\n" + older.replace("A window",
				"MINE A window"), file.text().toString());
	}

	@Test
	public void erasingAllThatWasTypedAddsNoOldCopy() {
		openReadme();
		Document file = readme();
		String older = file.text().toString();
		file.replace(0, older.length(), Text.of("Theirs.\n"));
		type("X");
		screen.pause().stop();
		screen.restart().resume();
		settle();
		written().replace(written().text().toString().indexOf('X'),
				written().text().toString().indexOf('X') + 1, Text.EMPTY);
		done();
		assertEquals("Theirs.\n", file.text().toString());
	}

	@Test
	public void erasingTheLastWordKeepsTheDescriptionBeside() {
		openSheetOf("block.frag");
		String older = code();
		change();
		type(" MINE");
		screen.pause().stop();
		document().replace(0, document().text().length(), Text.of(older));
		screen.restart().resume();
		settle();
		type(" AGAIN");
		screen.pause().stop();
		screen.restart().resume();
		settle();
		int end = written().text().length();
		written().replace(end - 6, end, Text.EMPTY);
		done();
		assertTrue(code(), code().contains("Old. MINE"));
	}

	@Test
	public void typedAgainAfterItWasErasedItIsKept() {
		openSheetOf("block.frag");
		String older = code();
		change();
		type(" MINE");
		screen.pause().stop();
		document().replace(0, document().text().length(), Text.of(older));
		screen.restart().resume();
		settle();
		int end = written().text().length();
		written().replace(end - 5, end, Text.EMPTY);
		screen.pause().stop();
		screen.restart().resume();
		settle();
		type(" MINE");
		done();
		assertTrue(code(), code().contains("Old. MINE"));
	}

	// What the sheet held at the end of the test above.
	private static String written(String older) {
		return older.replace("A window", "MINE A window") + "AGAIN";
	}

	@Test
	public void whatIsTakenBackIsStoredToo() {
		openSheetOf("block.frag");
		String before = code();
		change();
		type(" more");
		screen.pause().stop();
		assertStored("/**\n * Old. more\n */\n\n" + CODE, "block.frag");
		screen.restart().resume();
		settle();
		written().replace(written().text().length() - 4,
				written().text().length(), Text.EMPTY);
		done();
		assertStored(before, "block.frag");
	}

	@Test
	public void theEmptyItemEnterLeftGoesOnDone() throws IOException {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		type("- one");
		enter();
		done();
		assertEquals("/// - one\n\n" + CODE, code());
	}

	@Test
	public void theEmptyItemLeftInAReadmeGoesOnDone() throws IOException {
		openReadme();
		written().select(written().text().length(), written().text().length());
		type("- one");
		enter();
		// Also where leaving the app had kept it.
		leaveAndReturnAfterAChange();
		done();
		assertStored("# Rain\r\n\r\nA window at night.\r\n\r\n" +
				"By somebody.\r\n- one\r\n", "Rain/README.md");
	}

	@Test
	public void doneWithNothingTypedSinceAddsNoSecondCopy() {
		openReadme();
		Document file = readme();
		written().select(written().text().length(), written().text().length());
		type("- one");
		enter();
		screen.pause().stop();
		file.replace(file.text().length(), file.text().length(),
				Text.of("theirs\n"));
		String theirs = file.text().toString();
		screen.restart().resume();
		settle();
		done();
		assertEquals(theirs, file.text().toString());
	}

	@Test
	public void typingOnTheLastLineOfAReadmeKeepsItsLineEnd()
			throws IOException {
		openReadme();
		written().select(written().text().length(), written().text().length());
		type("More.");
		done();
		assertStored("# Rain\r\n\r\nA window at night.\r\n\r\n" +
				"By somebody.\r\nMore.\r\n", "Rain/README.md");
	}

	// The sheet on the README, the caret before its first paragraph.
	private void openReadme() {
		openSheetOf("Rain/main.frag");
		about().performClick();
		settle();
		touch(row("A window at night."), 1);
		Screens.until("the README loaded", () -> {
			settle();
			return writing() != null;
		});
	}

	private Document readme() {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		return files.file().getProject().document(
				ProjectPath.parse("Rain/README.md").value());
	}

	@Test
	public void aDescriptionTakenAwayMeanwhileIsBegunAnew() {
		openSheetOf("block.frag");
		document().replace(0, document().text().length(), Text.of(CODE));
		change();
		assertEquals("", written().text().toString());
	}

	@Test
	public void anotherProjectComingKeepsWhatWasWritten() {
		openSheetOf("none.frag");
		Object s = field(screen.get(), "screen");
		ProjectFileManager files = field(s, "files");
		NavigationDrawer drawer = field(s, "drawer");
		String own = files.key();
		// The list shows the examples, so only the editor holds the library.
		drawer.showExamples();
		Screens.until("the examples' key", () -> ReflectionHelpers.getField(
				drawer, "examplesKey") != null);
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		settle();
		change();
		type("Half");
		files.open(key, ProjectPath.parse("Patterns/Julia/main.frag").value(),
				false);
		Screens.until("the example", () -> key.equals(files.key()));
		settle();
		files.open(own, ProjectPath.parse("none.frag").value(), false);
		Screens.until("back", () -> own.equals(files.key()));
		settle();
		assertEquals("/// Half\n\n" + CODE, code());
		assertTrue(behindTakesKeyboard());
	}

	@Test
	public void aDragDownScrollsALongTextAndNotTheSheet() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		type("drops run down the window ".repeat(200).trim());
		CodeView text = writing().findViewById(R.id.write_text);
		View decor = writing().getWindow().getDecorView();
		View sheet = writing().findViewById(
				com.google.android.material.R.id.design_bottom_sheet);
		int[] at = new int[2];
		text.getLocationInWindow(at);
		int scrolled = text.getScrollY();
		int top = sheet.getTop();
		long down = android.os.SystemClock.uptimeMillis();
		float x = at[0] + 200, y = at[1] + 100;
		drag(decor, android.view.MotionEvent.ACTION_DOWN, x, y, down);
		for (int i = 1; i <= 10; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
			drag(decor, android.view.MotionEvent.ACTION_MOVE, x, y + i * 40,
					down);
		}
		assertEquals(top, sheet.getTop());
		assertTrue(text.getScrollY() < scrolled);
		drag(decor, android.view.MotionEvent.ACTION_UP, x, y + 400, down);
	}

	private static void drag(View view, int action, float x, float y,
			long down) {
		android.view.MotionEvent event = android.view.MotionEvent.obtain(down,
				android.os.SystemClock.uptimeMillis(), action, x, y, 0);
		view.dispatchTouchEvent(event);
		event.recycle();
	}

	private void leaveAndReturnAfterAChange() {
		screen.pause().stop();
		Document file = document();
		file.replace(file.text().length(), file.text().length(),
				Text.of("// theirs\n"));
		screen.restart().resume();
		settle();
	}

	@Test
	public void theEndOfACommentDoesNotEndTheComment() {
		openSheetOf("block.frag");
		change();
		type(" a*/b");
		done();
		assertEquals("/**\n * Old. a* /b\n */\n\n" + CODE, code());
	}

	@Test
	public void aFileWithCrLfKeepsIt() throws IOException {
		openSheetOf("crlf.frag");
		change();
		written().select(0, 4);
		type("New.");
		done();
		assertStored("/// New.\r\n///\r\n///  Kept  so.\r\n\r\n" +
				"void main() {}\r\n", "crlf.frag");
	}

	@Test
	public void aLongOneIsWritten() {
		String words = "drops run down the window ".repeat(200).trim();
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		type(words);
		done();
		assertTrue(words.length() > 5000);
		assertEquals("/// ", code().substring(0, 4));
		change();
		assertEquals(words, written().text().toString());
	}

	@Test
	public void theReadmeIsWrittenInItsFileAndATapPutsTheCaret()
			throws IOException {
		openSheetOf("Rain/main.frag");
		about().performClick();
		settle();
		touch(row("By somebody."), 1);
		Screens.until("the README loaded", () -> {
			settle();
			return writing() != null;
		});
		Document written = written();
		assertEquals("# Rain\n\nA window at night.\n\nBy somebody.\n",
				written.text().toString());
		assertEquals(written.text().toString().indexOf("By"),
				written.selection().head());
		type("Made ");
		done();
		assertStored("# Rain\r\n\r\nA window at night.\r\n\r\n" +
				"Made By somebody.\r\n", "Rain/README.md");
	}

	@Test
	public void theRowOffersTheShadersFilesForALink() {
		openSheetOf("Rain/main.frag");
		openRowsMenu();
		type("solids");
		written().select(0, 6);
		tool(R.string.write_link).performClick();
		settle();
		ViewGroup tools = writing().findViewById(R.id.write_tools);
		assertEquals("solids.glsl",
				((TextView) tools.getChildAt(0)).getText().toString());
		assertEquals("the eye.frag",
				((TextView) tools.getChildAt(1)).getText().toString());
		tools.getChildAt(1).performClick();
		assertEquals("[solids](the%20eye.frag)",
				written().text().toString());
	}

	// A screen reader takes a toggle's text for its state.
	@Test
	@Config(sdk = {23, 35})
	public void noToolHasTextToBeSaidForItsState() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		ViewGroup tools = writing().findViewById(R.id.write_tools);
		for (int i = 0; i < tools.getChildCount(); ++i) {
			AccessibilityNodeInfo info = info(tools.getChildAt(i));
			assertTrue(info.isCheckable());
			assertNull(info.getText());
		}
	}

	@Test
	public void theToolsSayTheirNameAndWhetherTheyAreOn() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		View bold = tool(R.string.write_bold);
		assertFalse(info(bold).isChecked());
		bold.performClick();
		assertEquals("****", written().text().toString());
		assertTrue(info(bold).isCheckable());
		assertTrue(info(bold).isChecked());
		assertEquals("Bold", bold.getContentDescription().toString());
	}

	@Test
	@Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 2f)
	public void atLargeTextDoneIsASignAndTheRowStaysWhole() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		TextView done = writing().findViewById(R.id.write_done);
		assertEquals("", done.getText().toString());
		assertEquals("Done", done.getContentDescription().toString());
		View decor = writing().getWindow().getDecorView();
		writing().findViewById(com.google.android.material.R.id.container)
				.dispatchApplyWindowInsets(new WindowInsets.Builder()
						.setInsets(WindowInsets.Type.ime(),
								Insets.of(0, 0, 0, 600))
						.setInsets(WindowInsets.Type.navigationBars(),
								Insets.of(0, 0, 0, 96))
						.setVisible(WindowInsets.Type.ime(), true)
						.build());
		settle();
		assertTrue(done.getRight() <= decor.getWidth());
		int[] at = new int[2];
		done.getLocationInWindow(at);
		// Right on the keyboard, no gap and nothing under it.
		assertEquals(decor.getHeight() - 600, at[1] + done.getHeight(), 16);
		assertEquals(96, writing().findViewById(R.id.write_undo).getHeight());
		assertEquals(96, done.getHeight());
		CodeView text = writing().findViewById(R.id.write_text);
		assertTrue(text.getHeight() > 0);
	}

	@Test
	public void theKeyboardGetsAnEditorThatCapitalizes() {
		openSheetOf("none.frag");
		describe().performClick();
		settle();
		CodeView text = writing().findViewById(R.id.write_text);
		EditorInfo info = new EditorInfo();
		assertNotNull(text.onCreateInputConnection(info));
		assertTrue((info.inputType &
				android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0);
	}

	@Test
	public void aReadOnlyShaderIsOnlyRead() {
		NavigationDrawer drawer = field(field(screen.get(), "screen"),
				"drawer");
		Screens.until("the examples' key", () -> ReflectionHelpers.getField(
				drawer, "examplesKey") != null);
		openSheetOf(ReflectionHelpers.getField(drawer, "examplesKey"),
				"3D/Planet/main.frag");
		Screens.until("read", () -> {
			settle();
			return about().getVisibility() == View.VISIBLE;
		});
		// Read by now: what it says shows.
		assertEquals(View.VISIBLE, about().getVisibility());
		assertEquals(View.GONE, describe().getVisibility());
		Describing describing = field(field(screen.get(), "screen"),
				"describing");
		assertFalse(describing.canDescribe());
		about().performClick();
		settle();
		android.app.Dialog sheet = ShadowDialog.getLatestDialog();
		ViewGroup page = sheet.findViewById(R.id.readme_page);
		touch((TextView) page.getChildAt(0), 1);
		settle();
		assertEquals(null, writing());
	}

	// A tap x into the first line of a row, as a finger makes it.
	private void touch(TextView row, float x) {
		long now = android.os.SystemClock.uptimeMillis();
		for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN,
				android.view.MotionEvent.ACTION_UP}) {
			android.view.MotionEvent event = android.view.MotionEvent.obtain(
					now, now, action, x, row.getLineHeight() / 2f, 0);
			row.dispatchTouchEvent(event);
			event.recycle();
		}
	}

	private void openRowsMenu() {
		describe().performClick();
		if (writing() == null || !writing().isShowing()) {
			// The README says something: from the menu.
			Describing describing = field(field(screen.get(), "screen"),
					"describing");
			describing.change("main.frag");
		}
		settle();
	}

	private AccessibilityNodeInfo info(View view) {
		AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
		view.onInitializeAccessibilityNodeInfo(info);
		return info;
	}

	private View tool(int name) {
		ViewGroup tools = writing().findViewById(R.id.write_tools);
		for (int i = 0; i < tools.getChildCount(); ++i) {
			View tool = tools.getChildAt(i);
			if (screen.get().getString(name).contentEquals(
					tool.getContentDescription())) {
				return tool;
			}
		}
		throw new AssertionError("no tool");
	}

	// The description's line under the name: "Change" for one that has one.
	private void change() {
		Describing describing = field(field(screen.get(), "screen"),
				"describing");
		describing.change("name");
		settle();
	}

	// The row of the README shown that reads words, once it is laid out.
	private TextView row(String words) {
		TextView[] found = {null};
		Screens.until("the row " + words, () -> {
			settle();
			found[0] = rowShown(words);
			return found[0] != null;
		});
		return found[0];
	}

	private TextView rowShown(String words) {
		for (android.app.Dialog dialog : ShadowDialog.getShownDialogs()) {
			ViewGroup page = dialog.findViewById(R.id.readme_page);
			for (int i = 0; dialog.isShowing() && page != null &&
					i < page.getChildCount(); ++i) {
				if (page.getChildAt(i) instanceof TextView text &&
						text.getText().toString().equals(words)) {
					return text;
				}
			}
		}
		return null;
	}

	private BottomSheetDialog writing() {
		android.app.Dialog latest = ShadowDialog.getLatestDialog();
		return latest != null && latest.findViewById(R.id.write_text) != null
				? (BottomSheetDialog) latest : null;
	}

	private Document written() {
		return ((CodeView) writing().findViewById(R.id.write_text))
				.getDocument();
	}

	private void type(String text) {
		CodeView view = writing().findViewById(R.id.write_text);
		InputConnection keyboard = view.onCreateInputConnection(
				new EditorInfo());
		keyboard.commitText(text, 1);
		settle();
	}

	private void enter() {
		type("\n");
	}

	private void done() {
		writing().findViewById(R.id.write_done).performClick();
		settle();
	}

	private void layoutSheet() {
		writing().getWindow().getDecorView().getViewTreeObserver()
				.dispatchOnGlobalLayout();
	}

	// As Android gives the new window the focus; Robolectric leaves it
	// with the activity.
	private void focusSheet() {
		Object root = ReflectionHelpers.callInstanceMethod(View.class,
				writing().getWindow().getDecorView(), "getViewRootImpl");
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
			ReflectionHelpers.callInstanceMethod(root, "windowFocusChanged",
					ReflectionHelpers.ClassParameter.from(boolean.class, true),
					ReflectionHelpers.ClassParameter.from(boolean.class, true));
		} else {
			ReflectionHelpers.callInstanceMethod(root, "windowFocusChanged",
					ReflectionHelpers.ClassParameter.from(boolean.class, true));
		}
		settle();
	}

	private InputMethodManager imm() {
		return (InputMethodManager) screen.get()
				.getSystemService(Context.INPUT_METHOD_SERVICE);
	}

	private Document document() {
		return editor().findableCode().getDocument();
	}

	private String code() {
		return document().text().toString();
	}

	// Once it is saved, which a worker does.
	private void assertStored(String text, String name) {
		Screens.until(name + " saved", () -> {
			settle();
			try {
				return text.equals(new String(Files.readAllBytes(
						new File(library, name).toPath()),
						StandardCharsets.UTF_8));
			} catch (IOException e) {
				throw new AssertionError(e);
			}
		});
	}

	private void write(String name, String text) throws IOException {
		Files.write(new File(library, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private void openSheetOf(String name) {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		openSheetOf(files.key(), name);
	}

	private void openSheetOf(String key, String name) {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		ProjectPath path = ProjectPath.parse(name).value();
		files.open(key, path, false);
		Screens.until("the file opened", () -> key.equals(files.key()) &&
				path.equals(files.file().getPath()));
		settle();
		screen.get().findViewById(R.id.bar_names).performClick();
		settle();
	}

	private void settle() {
		for (int i = 0; i < 4; ++i) {
			Shadows.shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofSeconds(1));
			Screens.finish(ReflectionHelpers.<ExecutorService>getStaticField(
					Describing.class, "READING"));
			Screens.finish(ReflectionHelpers.<ExecutorService>getStaticField(
					de.markusfisch.android.shadereditor.widget.MarkdownView
							.class, "PARSING"));
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private TextView describe() {
		return screen.get().findViewById(R.id.sheet_describe);
	}

	private TextView about() {
		return screen.get().findViewById(R.id.sheet_about);
	}

	private String shown() {
		return about().getText().toString()
				.replaceAll("[\u200e\u200f\u202a-\u202e\u2066-\u2069]", "");
	}

	private String more() {
		return screen.get().getString(R.string.description_more);
	}

	private EditorFragment editor() {
		return field(screen.get(), "editorFragment");
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}
}
