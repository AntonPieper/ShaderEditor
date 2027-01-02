package de.markusfisch.android.shadereditor.activity.managers;

import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.OpenProject;
import androidx.appcompat.app.AlertDialog;
import android.widget.ListView;
import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedTextRequest;
import android.widget.TextView;

import androidx.core.widget.NestedScrollView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.snackbar.Snackbar;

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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeSwitch;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SheetPage;
import de.markusfisch.android.shadereditor.widget.ShaderView;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;

// The bar at the foot, what it becomes, and what stands there while typing.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, shadows = BarFrameTest.Keyboard.class)
public class BarFrameTest {
	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	private static final String LONG =
			"a-lighthouse-in-the-storm-with-a-very-long-name-to-read.frag";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() throws IOException {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		write(new File(folder, "plain.frag"),
				"void main() {\n" + "\t// line\n".repeat(2000) + "}\n");
		write(new File(folder, "other.frag"), "void main() {}\n");
		write(new File(folder, "folds.frag"),
				"void main() {\n\tgl_FragColor = vec4(1.0);\n}\n");
		write(new File(folder, "notes.md"), "# Notes\n");
		write(new File(folder, "words.txt"), "words\n");
		write(new File(folder, LONG), "void main() {}\n");
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		open("plain.frag");
	}

	@After
	public void end() {
		Keyboard.open = false;
	}

	// As the menu of its name does. However long the code takes to be read:
	// before the sheet opens, as here, or with its list in sight, as below.
	@Test
	public void theSheetFoldsAllAndOpensAllBehindGoTo() {
		CodeView code = (CodeView) view(R.id.code_view);
		open("folds.frag");
		Screens.untilOnClock("it is read",
				() -> code.foldsAll() == R.string.fold_all);
		openActs();
		assertEquals(acts().indexOf(text(R.string.go_to)) + 1,
				acts().indexOf(text(R.string.fold_all)));
		act(R.string.fold_all).performClick();
		settle();
		assertFalse(sheet().isOpen());
		assertEquals(R.string.unfold_all, code.foldsAll());
		openActs();
		assertFalse(acts().contains(text(R.string.fold_all)));
		act(R.string.unfold_all).performClick();
		settle();
		assertEquals(R.string.fold_all, code.foldsAll());
	}

	@Test
	public void theOpenListFoldsAllOnceTheCodeIsRead() {
		CodeView code = (CodeView) view(R.id.code_view);
		CountDownLatch read = new CountDownLatch(1);
		// What reads the code waits behind it.
		code.onAnalysisThread(() -> {
			try {
				read.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		try {
			open("folds.frag");
			openActs();
			assertEquals(0, code.foldsAll());
			assertFalse(acts().contains(text(R.string.fold_all)));
		} finally {
			read.countDown();
		}
		Screens.untilOnClock("it is read",
				() -> code.foldsAll() == R.string.fold_all);
		settle();
		assertEquals(acts().indexOf(text(R.string.go_to)) + 1,
				acts().indexOf(text(R.string.fold_all)));
	}

	@Test
	public void theSheetOffersWhatTheFileCanDoAndNothingTwice() {
		Screens.untilOnClock("it is read", () -> ((CodeView)
				view(R.id.code_view)).foldsAll() != 0);
		openSheet();
		assertTrue(view(R.id.sheet_share).isShown());
		view(R.id.sheet_more).performClick();
		settle();
		assertEquals(List.of(text(R.string.nav_rename),
				text(R.string.duplicate_shader), text(R.string.describe),
				text(R.string.nav_move), text(R.string.find),
				text(R.string.go_to), text(R.string.fold_all),
				text(R.string.add_uniform),
				text(R.string.resolution), text(R.string.nav_delete)),
				acts());
		close();
		open("notes.md");
		openSheet();
		assertEquals(List.of(text(R.string.nav_rename),
				text(R.string.duplicate_shader),
				text(R.string.nav_move), text(R.string.find),
				screen.get().getString(R.string.language_of_file, "Markdown"),
				text(R.string.resolution), text(R.string.nav_delete)),
				acts());
		assertEquals(View.GONE, view(R.id.sheet_wallpaper).getVisibility());
	}

	// What the sheet offers stays above the fold: the name takes two lines
	// and is cut in its middle, and is heard and written on whole.
	@Test
	// On 35 alone: Robolectric breaks no lines on 23.
	@Config(sdk = 35, qualifiers = "w360dp-h640dp", fontScale = 2f)
	public void aLongNameTakesTwoLinesOfTheSheet() {
		open(LONG);
		openSheet();
		TextView name = (TextView) view(R.id.sheet_name);
		assertTrue(name.getLineCount() + " lines", name.getLineCount() <= 2);
		assertTrue(name.getText().toString(), name.getText().toString()
				.contains("\u2026"));
		AccessibilityNodeInfo heard = AccessibilityNodeInfo.obtain();
		name.onInitializeAccessibilityNodeInfo(heard);
		assertEquals(LONG, String.valueOf(heard.getText()));
		view(R.id.sheet_describe).performClick();
		settle();
		assertEquals(LONG, ((FileNameView) ShadowDialog.getLatestDialog()
				.findViewById(R.id.write_name)).getName());
	}

	// ⌄, the folder and ⋮ stand in one row over the picture.
	@Test
	public void theRowOverThePictureCoversItsStrip() {
		Object cover = field(view(R.id.preview), "cover");
		ReflectionHelpers.callInstanceMethod(cover, "watch",
				ReflectionHelpers.ClassParameter.from(Runnable.class,
						(Runnable) () -> {
						}));
		openSheet();
		view(R.id.preview).invalidate();
		settle();
		View row = view(R.id.sheet_signs);
		assertTrue(row.isShown());
		int[] of = new int[2];
		row.getLocationInWindow(of);
		int[] at = new int[2];
		view(R.id.preview).getLocationInWindow(at);
		int[] covered = ReflectionHelpers.callInstanceMethod(cover,
				"covered");
		assertEquals(of[1] + row.getHeight() - at[1], covered[3]);
	}

	@Test
	public void anEntryClosesTheSheetAndDoesWhatItSays() {
		openSheet();
		view(R.id.sheet_more).performClick();
		act(R.string.resolution).performClick();
		settle();
		assertFalse(sheet().isOpen());
		assertTrue(view(R.id.passes_pause).isShown());
		// The passes stand at the foot now, alone.
		assertFalse(view(R.id.shader_bar).isShown());
	}

	// NAVIGATION 6.3.1: beside the original, with what was typed.
	@Test
	public void anOwnShaderIsCopiedFromTheSheet() throws IOException {
		switchTo("other.frag");
		editor().findableCode().getDocument()
				.replace(0, 0, Text.of("// typed\n"));
		openSheet();
		view(R.id.sheet_more).performClick();
		act(R.string.duplicate_shader).performClick();
		File copy = new File(libraryFolder(), "other copy.frag");
		Screens.until("the copy", copy::exists);
		assertTrue(new String(Files.readAllBytes(copy.toPath()),
				StandardCharsets.UTF_8).startsWith("// typed\n"));
	}

	// Its text is on the screen: that is copied, not the shader that runs.
	// The name is free again, so the copy has it.
	@Test
	public void aShaderGoneFromStorageIsCopiedFromTheSheet()
			throws IOException {
		copyGone("other.frag");
		assertEquals(ProjectPath.of("other.frag"), project().running());
	}

	// A text copied takes no shader's place.
	@Test
	public void aTextGoneFromStorageIsCopiedAndTheShaderGoesOn()
			throws IOException {
		copyGone("words.txt");
		assertEquals(ProjectPath.of("plain.frag"), project().running());
	}

	private void copyGone(String name) throws IOException {
		File gone = new File(libraryFolder(), name);
		byte[] text = Files.readAllBytes(gone.toPath());
		switchTo(name);
		assertEquals(ProjectPath.of("plain.frag"), project().running());
		assertTrue(gone.delete());
		backAndCopy("Copy saved: " + name);
		assertArrayEquals(text, Files.readAllBytes(gone.toPath()));
	}

	// Come back to the app, and Save a copy from the sheet.
	private void backAndCopy(String said) {
		screen.pause().stop();
		screen.start().resume();
		settle();
		openSheet();
		view(R.id.sheet_more).performClick();
		act(R.string.duplicate_shader).performClick();
		// By frames, and the text as the wait saw it: a message's time runs
		// on the clock.
		List<String> told = new ArrayList<>();
		Screens.byFrames("the copy said", 200,
				() -> Screens.finishThreads(screen.get()), () -> {
					told.addAll(messages());
					return !told.isEmpty();
				}, () -> {
				});
		assertEquals(List.of(said), told);
		settle();
		assertFalse(new File(libraryFolder(), "plain 2.frag").exists());
	}

	// The typed text goes into the copy of the file it was typed in; the
	// file keeps what the other app wrote.
	@Test
	public void aChangedShaderWithTypedTextIsCopiedItself()
			throws IOException {
		File file = new File(libraryFolder(), "other.frag");
		switchTo("other.frag");
		type("// typed\n");
		write(file, "void main() { /*outside*/ }\n");
		backAndCopy("Copy saved: other 2.frag");
		assertEquals("// typed\nvoid main() {}\n",
				read("other 2.frag"));
		assertEquals("void main() { /*outside*/ }\n", read("other.frag"));
	}

	@Test
	public void aDeletedShaderWithTypedTextIsCopiedItself()
			throws IOException {
		switchTo("other.frag");
		type("// typed\n");
		assertTrue(new File(libraryFolder(), "other.frag").delete());
		backAndCopy("Copy saved: other.frag");
		assertEquals("// typed\nvoid main() {}\n", read("other.frag"));
	}

	// It is no shader by itself: it keeps its name, and what used it runs.
	@Test
	public void aGoneIncludeIsCopiedAndItsShaderGoesOn() throws IOException {
		write(new File(libraryFolder(), "inc.glsl"), "float a;\n");
		write(new File(libraryFolder(), "uses.frag"),
				"#include \"inc.glsl\"\nvoid main() {}\n");
		open("uses.frag");
		project().runThisFile(ProjectPath.of("uses.frag"));
		settle();
		switchTo("inc.glsl");
		assertTrue(new File(libraryFolder(), "inc.glsl").delete());
		backAndCopy("Copy saved: inc.glsl");
		assertEquals("float a;\n", read("inc.glsl"));
		assertEquals(ProjectPath.of("uses.frag"), project().running());
	}

	// Run this file ran it, which a tap would not: its copy runs in its
	// place.
	@Test
	public void theCopyOfWhatRanRunsThoughATapWouldNotRunIt()
			throws IOException {
		File file = new File(libraryFolder(), "inc.glsl");
		write(file, "float a;\n");
		switchTo("inc.glsl");
		project().runThisFile(ProjectPath.of("inc.glsl"));
		settle();
		type("// typed\n");
		write(file, "float outside;\n");
		backAndCopy("Copy saved: inc 2.glsl");
		assertEquals(ProjectPath.of("inc 2.glsl"), project().running());
	}

	private void type(String text) {
		editor().findableCode().getDocument().replace(0, 0, Text.of(text));
	}

	private static String read(String name) throws IOException {
		return new String(Files.readAllBytes(new File(libraryFolder(), name)
				.toPath()), StandardCharsets.UTF_8);
	}

	// Made again with every key, they were most of what a key cost.
	@Test
	public void theRowsOfTheListStayWhileOneTypes() {
		View row = act(R.string.nav_rename);
		CodeView code = editor().findableCode();
		code.getDocument().replace(0, 0, Text.of("// typed\n"));
		settle();
		assertSame(row, act(R.string.nav_rename));
	}

	@Test
	public void aRowThatStaysOverAFileActsOnTheNewOne() {
		// By the row of files, which runs neither: both offer the same.
		switchTo("other.frag");
		switchTo(LONG);
		switchTo("other.frag");
		View row = act(R.string.nav_rename);
		switchTo(LONG);
		openSheet();
		view(R.id.sheet_more).performClick();
		assertSame(row, act(R.string.nav_rename));
		row.performClick();
		settle();
		assertEquals(LONG, String.valueOf(((TextView) ShadowDialog
				.getLatestDialog().findViewById(R.id.name)).getText()));
	}

	@Test
	public void theNameAndTheLastOpenedFollowTheFile() {
		assertEquals("plain.frag", name(R.id.bar_name));
		tapped("plain.frag");
		tapped("other.frag");
		assertEquals("other.frag", name(R.id.bar_name));
		openSheet();
		assertEquals("other.frag", name(R.id.sheet_name));
		ViewGroup seen = (ViewGroup) view(R.id.sheet_seen);
		until("what was opened", () -> seen.getChildCount() > 0);
		for (int i = 0; i < seen.getChildCount(); ++i) {
			assertFalse("other.frag".equals(String.valueOf(((TextView)
					seen.getChildAt(i).findViewById(R.id.seen_name))
					.getText())));
		}
		seen.getChildAt(0).performClick();
		until("plain.frag", () -> "plain.frag".equals(name(R.id.bar_name)));
		settle();
		assertFalse(sheet().isOpen());
	}

	@Test
	public void backGoesOneStepAtATime() {
		openSheet();
		view(R.id.sheet_more).performClick();
		assertTrue(view(R.id.sheet_list).isShown());
		back();
		assertFalse(view(R.id.sheet_list).isShown());
		assertTrue(sheet().isOpen());
		back();
		assertFalse(sheet().isOpen());
		assertTrue(view(R.id.bar_name).isShown());
		assertFalse(screen.get().isFinishing());
	}

	@Test
	public void aTurnKeepsTheSheetAndItsList() {
		openSheet();
		turn();
		assertTrue(sheet().isOpen());
		assertTrue(view(R.id.sheet_name).isShown());
		view(R.id.sheet_more).performClick();
		turn();
		assertTrue(view(R.id.sheet_list).isShown());
		assertFalse(acts().isEmpty());
		back();
		back();
		assertFalse(sheet().isOpen());
		turn();
		assertFalse(sheet().isOpen());
	}

	// Let go of on the way it is one or the other after the turn, whole.
	@Test
	public void aTurnInTheMiddleOfAPullLeavesNoSheetHalfOpen() {
		pull(.5f, false);
		turn();
		float at = view(R.id.shader_sheet).getTop();
		assertEquals(sheet().isOpen() ? openTop() : closedTop(), at, 1);
		assertEquals(sheet().isOpen(), !view(R.id.bar_name).isShown());
	}

	@Test
	public void theFingerLeadsTheSheetAndNothingIsLaidOut() {
		View code = editor().findableCode();
		List<String> laidOut = new ArrayList<>();
		code.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
				laidOut.add("code"));
		view(R.id.sheet_rest).addOnLayoutChangeListener(
				(v, l, t, r, b, ol, ot, or, ob) -> laidOut.add("sheet"));
		int height = code.getHeight();
		pull(.6f, false);
		assertEquals(List.of(), laidOut);
		assertEquals(height, code.getHeight());
		int top = view(R.id.shader_sheet).getTop();
		assertTrue("at " + top, top > openTop() && top < closedTop());
	}

	@Test
	public void aPullOpensItAndTheCodeIsAsBefore() {
		CodeView code = editor().findableCode();
		caret(code, 40);
		int height = code.getHeight();
		pull(.7f, true);
		settle();
		assertTrue(sheet().isOpen());
		assertEquals(openTop(), view(R.id.shader_sheet).getTop());
		close();
		assertEquals(closedTop(), view(R.id.shader_sheet).getTop());
		assertEquals(height, code.getHeight());
		assertEquals(40, caret(code));
	}

	// What scrolled may end, and a finger go, before the sheet has gone a
	// pixel: for the behaviour that is an open one.
	@Test
	public void itClosesAsAFlingEnds() {
		openSheet();
		NestedScrollView scroll = (NestedScrollView) view(R.id.sheet_scroll);
		scroll.fling(1000);
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(5));
		sheet().close();
		assertEquals(openTop(), view(R.id.shader_sheet).getTop());
		scroll.computeScroll();
		settle();
		assertFalse(sheet().isOpen());
		assertEquals(closedTop(), view(R.id.shader_sheet).getTop());
	}

	@Test
	public void itClosesAsAFingerGoes() {
		openSheet();
		View root = screen.get().getWindow().getDecorView();
		int[] at = new int[2];
		view(R.id.sheet_name).getLocationInWindow(at);
		long down = SystemClock.uptimeMillis();
		touch(root, down, MotionEvent.ACTION_DOWN, at[0] + 5, at[1] + 5);
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		assertEquals(openTop(), view(R.id.shader_sheet).getTop());
		touch(root, down, MotionEvent.ACTION_UP, at[0] + 5, at[1] + 5);
		settle();
		assertFalse(sheet().isOpen());
		assertEquals(closedTop(), view(R.id.shader_sheet).getTop());
	}

	@Test
	public void withoutAnimationsItIsThereAtOnce() {
		still();
		view(R.id.bar_names).performClick();
		assertEquals(openTop(), view(R.id.shader_sheet).getTop());
		assertEquals(1, view(R.id.sheet_name).getAlpha(), 0);
		round();
		sheet().close();
		round();
		assertEquals(closedTop(), view(R.id.shader_sheet).getTop());
		assertEquals(1, view(R.id.shader_bar).getAlpha(), 0);
	}

	// The chip is its sign before the name keeps nothing but its start.
	@Test
	@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 2f)
	@GraphicsMode(GraphicsMode.Mode.NATIVE)
	public void theChipGivesWayBeforeTheNameLosesWhatTellsIt()
			throws IOException {
		write(new File(libraryFolder(), "Unbenannt 2.frag"),
				"void main() {}\n");
		open("Unbenannt 2.frag");
		fails(Severity.WARNING, 8);
		Screens.built(screen);
		TextView name = (TextView) view(R.id.bar_name);
		String shown = name.getText().toString();
		assertTrue(shown, shown.endsWith("2.frag"));
		assertEquals("", state());
	}

	// A name without an ending is told by its start and its end.
	@Test
	@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi")
	@GraphicsMode(GraphicsMode.Mode.NATIVE)
	public void theChipKeepsItsWordsBesideALongNameWithoutAnEnding()
			throws IOException {
		write(new File(libraryFolder(), "Makefile of my shaders"),
				"void main() {}\n");
		open("Makefile of my shaders");
		fails(Severity.WARNING, 8);
		Screens.built(screen);
		assertEquals(screen.get().getString(R.string.go_to_line_row, 8),
				state());
	}

	@Test
	public void theStateSaysWhatIsWrongAndLeadsThere() {
		assertEquals(View.GONE, view(R.id.bar_state).getVisibility());
		fails(Severity.ERROR, 3);
		assertEquals(screen.get().getString(R.string.go_to_line_row, 3),
				state());
		Screens.built(screen);
		assertEquals(text(R.string.bar_fails), name(R.id.bar_line));
		view(R.id.bar_state).performClick();
		settle();
		CodeView code = editor().findableCode();
		assertTrue(caret(code) >= "void main() {\n\t// line\n"
				.length());
		fails(Severity.ERROR, 3, 4, 5, 6, 7);
		assertEquals(screen.get().getResources().getQuantityString(
				R.plurals.full_screen_errors, 5, 5), state());
		fails(Severity.WARNING, 3, 4);
		assertEquals(screen.get().getResources().getQuantityString(
				R.plurals.bar_warnings, 2, 2), state());
		listener().onNothingReported();
		assertEquals(View.GONE, view(R.id.bar_state).getVisibility());
	}

	// As at a start whose file is gone: another is shown than what runs.
	@Test
	public void aLineOfAnotherFileIsSaidWithItsName() {
		switchTo("other.frag");
		listener().onInfoLog(List.of(new ProjectDiagnostic(Severity.ERROR,
				"Wrong", ProjectPath.of("plain.frag"), 41)));
		settle();
		// Narrow, the sign stands for the words.
		assertEquals("plain.frag:41: Wrong", String.valueOf(
				view(R.id.bar_state).getContentDescription()));
		view(R.id.bar_state).performClick();
		until("the file that fails", () -> "plain.frag".equals(
				BarFrameTest.<ProjectFileManager>field(field(screen.get(),
						"screen"), "files").file().getPath().toString()));
	}

	// In the row at the keyboard nothing cuts a long path.
	@Test
	@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 1.3f)
	@GraphicsMode(GraphicsMode.Mode.NATIVE)
	public void aLineOfAnotherFileLeavesTheKeysTheirRoom() throws IOException {
		String long_ = "Simulations/Shoal of fish/swim-of-many.frag";
		File file = new File(libraryFolder(), long_);
		file.getParentFile().mkdirs();
		write(file, "void main() {}\n");
		String beside = "Simulations/Shoal of fish/beside.frag";
		write(new File(libraryFolder(), beside), "void main() {}\n");
		tapped(long_);
		int shown = besideKeysWithErrorIn(long_);
		keyboard(false);
		switchTo(beside);
		// The keys have what this leaves them.
		assertTrue(besideKeysWithErrorIn(long_) <= shown);
		assertEquals(long_ + ":41: Wrong", String.valueOf(
				view(R.id.tool_state).getContentDescription()));
	}

	// The width of what stands beside the keys, the error at the keyboard.
	private int besideKeysWithErrorIn(String file) {
		listener().onInfoLog(List.of(new ProjectDiagnostic(Severity.ERROR,
				"Wrong", ProjectPath.of(file), 41)));
		settle();
		editor().findableCode().requestFocus();
		keyboard(true);
		Screens.built(screen);
		return view(R.id.tool_end).getWidth();
	}

	@Test
	public void anErrorWhileTheSheetIsOpenIsSaidThereAndInTheBar() {
		openSheet();
		fails(Severity.ERROR, 3);
		settle();
		assertTrue(sheet().isOpen());
		Screens.built(screen);
		assertEquals(text(R.string.bar_fails), name(R.id.sheet_line));
		close();
		assertTrue(view(R.id.bar_state).isShown());
	}

	@Test
	public void typingPutsTheRowOfTheKeysWhereTheBarWas() {
		assertOneFoot(R.id.shader_bar);
		editor().findableCode().requestFocus();
		keyboard(true);
		assertOneFoot(R.id.extra_keys);
		assertFalse(view(R.id.tool_undo).isEnabled());
		keyboard(false);
		assertOneFoot(R.id.shader_bar);
	}

	@Test
	public void theLineOfTheCaretStaysWhereItIsAsTheKeyboardComes() {
		CodeView code = editor().findableCode();
		caret(code, 20);
		code.requestFocus();
		settle();
		int[] before = new int[2];
		code.getLocationInWindow(before);
		int scrolled = code.getScrollY();
		keyboard(true);
		int[] after = new int[2];
		code.getLocationInWindow(after);
		assertEquals(before[1] - scrolled, after[1] - code.getScrollY());
	}

	@Test
	public void oneSwitchTakesTheCodeAwayAndBringsItBack() {
		CodeSwitch code = screen.get().findViewById(R.id.bar_code);
		View layout = view(R.id.main_layout);
		assertTrue(code.isChecked());
		code.performClick();
		assertFalse(code.isChecked());
		// Robolectric runs an animation to its end at once.
		ValueAnimator fading = field(field(field(screen.get(), "frame"),
				"code"), "fading");
		assertEquals(200, fading.getDuration());
		fading.setCurrentFraction(.5f);
		assertEquals(.5f, layout.getAlpha(), .01f);
		settle();
		assertFalse(layout.isShown());
		assertTrue(code.isShown());
		// The sheet opens over Full screen, and Back closes that first.
		openSheet();
		back();
		assertFalse(sheet().isOpen());
		assertTrue(fullScreen().isActive());
		code.performClick();
		assertTrue(layout.isShown());
		settle();
		assertTrue(code.isChecked());
		assertFalse(fullScreen().isActive());
		assertEquals(1, layout.getAlpha(), 0);
	}

	@Test
	public void withoutAnimationsTheCodeIsGoneAtOnce() {
		still();
		view(R.id.bar_code).performClick();
		assertFalse(view(R.id.main_layout).isShown());
		view(R.id.bar_code).performClick();
		assertTrue(view(R.id.main_layout).isShown());
		assertEquals(1, view(R.id.main_layout).getAlpha(), 0);
	}

	@Test
	public void aTouchOnTheShaderLeavesItWithoutCode() {
		openSheet();
		assertEquals(0, view(R.id.main_layout).getAlpha(), 0);
		view(R.id.sheet_shader).performClick();
		settle();
		assertFalse(sheet().isOpen());
		assertTrue(fullScreen().isActive());
		openSheet();
		view(R.id.sheet_shader).performClick();
		settle();
		// Without code already: it only closes.
		assertFalse(sheet().isOpen());
		assertTrue(fullScreen().isActive());
	}

	@Test
	public void aPullOnThePictureGoesBackToWhatWasThere() {
		// Its list reaches up to the signs: no picture is free there.
		pullsOnThePicture(false);
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land")
	public void aPullOnThePictureGoesBackSideways() {
		pullsOnThePicture(false, true);
	}

	private void pullsOnThePicture(boolean... lists) {
		// Below the signs, and right above the sheet's own part.
		for (float at : new float[]{.35f, .9f}) {
			for (boolean list : lists) {
				String is = "at " + at + ", list " + list;
				openSheet();
				if (list) {
					view(R.id.sheet_more).performClick();
					settle();
				}
				// Hardly pulled, or up, or across: it stays.
				for (float[] by : new float[][]{{0, 30}, {0, -30},
						{60, 0}}) {
					onPicture(at, by[0], by[1]);
					assertTrue(is, sheet().isOpen());
					assertEquals(is, openTop(),
							view(R.id.shader_sheet).getTop());
					assertFalse(is, fullScreen().isActive());
				}
				onPicture(at, 0, 220);
				assertFalse(is, sheet().isOpen());
				assertEquals(is, closedTop(),
						view(R.id.shader_sheet).getTop());
				assertFalse(is, fullScreen().isActive());
				assertTrue(is, view(R.id.main_layout).isShown());
				assertEquals(is, 1, view(R.id.main_layout).getAlpha(), 0);
			}
		}
		// From the shader alone back to that.
		openSheet();
		onPicture(.9f, 0, 0);
		assertFalse(sheet().isOpen());
		assertTrue(fullScreen().isActive());
		openSheet();
		onPicture(.9f, 0, 220);
		assertFalse(sheet().isOpen());
		assertTrue(fullScreen().isActive());
		assertFalse(view(R.id.main_layout).isShown());
	}

	// A finger on the shader above the open sheet, at that part of its
	// height, moved by so many dp; it stands before it goes.
	private void onPicture(float part, float acrossDp, float downDp) {
		View root = screen.get().getWindow().getDecorView();
		float density = root.getResources().getDisplayMetrics().density;
		View sheet = view(R.id.shader_sheet);
		int[] at = new int[2];
		((View) sheet.getParent()).getLocationInWindow(at);
		boolean beside = ((SheetPage) sheet).isBeside();
		int free = sheet.getTop() + (beside ? sheet.getHeight()
				: ((SheetPage) sheet).getRoom());
		// Between the signs.
		float x = at[0] + (beside ? 40 * density : sheet.getWidth() * .6f);
		// Beside it the whole height is free: below the signs, with room to
		// pull.
		float y = at[1] + free * (beside ? .2f + part * .2f : part);
		long down = SystemClock.uptimeMillis();
		touch(root, down, MotionEvent.ACTION_DOWN, x, y);
		boolean moves = acrossDp != 0 || downDp != 0;
		x += acrossDp * density;
		for (int i = 1; moves && i <= 24; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
			touch(root, down, MotionEvent.ACTION_MOVE, x,
					y + downDp * density * Math.min(i, 12) / 12);
		}
		touch(root, down, MotionEvent.ACTION_UP, x, y + downDp * density);
		settle();
	}

	// The running shader itself is the large picture.
	@Test
	public void theShaderStandsInTheMiddleOfWhatIsFreeAndKeepsItsSize() {
		View shader = view(R.id.preview);
		int width = shader.getWidth();
		int height = shader.getHeight();
		List<String> laidOut = new ArrayList<>();
		shader.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
			if (r - l != or - ol || b - t != ob - ot) {
				laidOut.add("resized");
			}
		});
		openSheet();
		int free = view(R.id.shader_sheet).getTop() +
				((SheetPage) view(R.id.shader_sheet)).getRoom();
		assertTrue("free " + free, free > height * .25f);
		assertEquals(free / 2f, shader.getTranslationY() + height / 2f, 1);
		assertEquals(1, shader.getScaleX(), 0);
		close();
		assertEquals(0, shader.getTranslationY(), 0);
		assertEquals(List.of(), laidOut);
		assertEquals(width, shader.getWidth());
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land")
	public void inLandscapeThePagePushesTheShaderAside() {
		openSheet();
		View shader = view(R.id.preview);
		assertEquals(-shader.getWidth() * .3f, shader.getTranslationX(), 1);
		assertEquals(0, shader.getTranslationY(), 0);
		View page = view(R.id.shader_sheet);
		assertEquals(0, page.getTranslationY(), 0);
		assertEquals(shader.getWidth() * .4f,
				view(R.id.navigation_lists).getX(), 1);
		close();
		assertEquals(0, shader.getTranslationX(), 0);
		assertEquals(0, page.getTranslationY(), 0);
		assertEquals(0, view(R.id.shader_bar).getY(), 0);
		assertTrue(view(R.id.navigation_lists).getX() >= shader.getWidth());
	}

	@Test
	public void thereIsNothingToTouchWhereNothingWasDrawn() {
		fails(Severity.ERROR, 3);
		view(R.id.bar_code).performClick();
		settle();
		assertFalse(view(R.id.full_screen_foot_hint).isShown());
		view(R.id.bar_code).performClick();
		listener().onNothingReported();
		settle();
	}

	// Text has its widths only with native graphics, which 23 lacks.
	@Test
	@Config(sdk = 35, qualifiers = "w360dp-h640dp")
	@GraphicsMode(GraphicsMode.Mode.NATIVE)
	public void whatRunsAloneIsNamedAndTheRateAfterItWhereItFits()
			throws IOException {
		Screens.built(screen);
		drawsAt60();
		settle();
		assertEquals("60 fps", name(R.id.bar_line));
		switchTo("other.frag");
		assertEquals("\u25b6 plain.frag \u00b7 60 fps", name(R.id.bar_line));
		assertEquals("running plain.frag, 60 fps",
				view(R.id.bar_line).getContentDescription().toString());

		// A name that leaves no room is not cut for the rate.
		tapped(LONG);
		Screens.built(screen);
		drawsAt60();
		switchTo("plain.frag");
		assertEquals("\u25b6 " + LONG, name(R.id.bar_line));
		assertEquals("running " + LONG,
				view(R.id.bar_line).getContentDescription().toString());
		// No rate on the line: a change of it is one to tell.
		assertFalse(ReflectionHelpers.<Boolean>getField(view(R.id.bar_line),
				"rate"));

		switchTo(LONG);
		assertEquals("60 fps", name(R.id.bar_line));
		assertNull(view(R.id.bar_line).getContentDescription());
	}

	@Test
	public void whatCannotBeSavedIsSaidInTheBar() {
		Frame frame = field(screen.get(), "frame");
		frame.showOpen("plain.frag", null, List.of(), true);
		frame.setFrameRate("60 fps");
		settle();
		assertEquals(text(R.string.unsaved_changes), name(R.id.bar_line));
		frame.showOpen("plain.frag", null, List.of(), false);
		settle();
		Screens.built(screen);
		assertEquals("60 fps", name(R.id.bar_line));
	}

	@Test
	@Config(qualifiers = "w360dp-h640dp")
	public void nothingInTheBarLiesOnAnother() {
		assertApart();
	}

	@Test
	@Config(qualifiers = "w411dp-h891dp")
	public void norOnALargerPhone() {
		assertApart();
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land")
	public void norInLandscape() {
		assertApart();
	}

	@Test
	@Config(qualifiers = "ru-w360dp-h640dp")
	public void norWithTheLargestFont() {
		RuntimeEnvironment.setFontScale(2f);
		screen.recreate();
		settle();
		assertApart();
		// Where the words leave it less, the state is a sign and a number.
		assertTrue(view(R.id.bar_name).getWidth() >= 88);
		assertEquals(screen.get().getResources().getQuantityString(
				R.plurals.full_screen_errors, 5, 5), String.valueOf(
				view(R.id.bar_state).getContentDescription()));
	}

	// With a keyboard of its own the code had the focus as the sheet opened.
	@Test
	public void noKeyReachesTheCodeUnderTheSheet() {
		CodeView code = editor().findableCode();
		caret(code, 5);
		code.requestFocus();
		settle();
		openSheet();
		String before = editor().getText();
		press(KeyEvent.KEYCODE_X, 0);
		press(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON);
		assertEquals(before, editor().getText());
		assertFalse(findsIn());
		close();
		assertTrue(code.isFocused());
		press(KeyEvent.KEYCODE_X, 0);
		assertFalse(before.equals(editor().getText()));
	}

	// The sheet closing over the shader alone does not give the code back.
	@Test
	public void norInFullScreenOnceTheSheetIsClosed() {
		CodeView code = editor().findableCode();
		caret(code, 5);
		code.requestFocus();
		settle();
		view(R.id.bar_code).performClick();
		settle();
		openSheet();
		close();
		String before = editor().getText();
		press(KeyEvent.KEYCODE_X, 0);
		assertEquals(before, editor().getText());
		view(R.id.bar_code).performClick();
		settle();
		assertTrue(code.isFocused());
	}

	@Test
	public void aTurnInFullScreenKeepsTheBar() {
		int top = view(R.id.shader_sheet).getTop();
		int room = view(R.id.bar_room).getHeight();
		view(R.id.bar_code).performClick();
		settle();
		turn();
		assertTrue(fullScreen().isActive());
		assertEquals(top, view(R.id.shader_sheet).getTop());
		assertEquals(room, view(R.id.bar_room).getHeight());
	}

	// The views keep what the sheet was, its view model goes.
	@Test
	public void afterTheEndOfTheProcessTheSheetIsClosed() {
		openSheet();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		screen = screens.build(MainActivity.class);
		screen.setup(state);
		Screens.awaitFirstFile(screen);
		settle();
		assertFalse(sheet().isOpen());
		assertEquals(closedTop(), view(R.id.shader_sheet).getTop());
	}

	@Test
	public void whatOpensOverTheCodeFromFullScreenIsSeen() {
		view(R.id.bar_code).performClick();
		settle();
		openSheet();
		view(R.id.sheet_folder).performClick();
		settle();
		assertTrue(view(R.id.main_layout).isShown());
		assertTrue(ReflectionHelpers.<BarFrame>getField(screen.get(), "frame")
				.shaders().isShown());
		close();
		for (int title : new int[]{R.string.resolution, R.string.find}) {
			view(R.id.bar_code).performClick();
			settle();
			assertTrue(fullScreen().isActive());
			openSheet();
			view(R.id.sheet_more).performClick();
			act(title).performClick();
			settle();
			assertFalse(fullScreen().isActive());
			if (title == R.string.find) {
				assertTrue(findsIn());
				assertTrue(view(R.id.find_bar).hasFocus());
			} else {
				assertOneFoot(R.id.passes_pause);
				back();
			}
		}
	}

	// A docked keyboard leaves the tools no room there.
	@Test
	@Config(qualifiers = "w640dp-h360dp-land")
	public void inLandscapeTheListHasWhatTheToolsHave() {
		openSheet();
		assertTrue(acts().containsAll(List.of(text(R.string.find),
				text(R.string.go_to), text(R.string.add_uniform))));
		view(R.id.sheet_more).performClick();
		act(R.string.find).performClick();
		settle();
		assertTrue(findsIn());
	}

	// As the drawer calls it; another file of it has its own name.
	@Test
	public void aMainFileIsCalledAsItsFolder() throws IOException {
		File sand = new File(ReflectionHelpers.<File>callInstanceMethod(
				new Projects(screen.get()).library(), "folder"), "Sand");
		sand.mkdirs();
		write(new File(sand, "main.frag"), "void main() {}\n");
		write(new File(sand, "grain.glsl"), "float grain;\n");
		tapped("Sand/main.frag");
		assertEquals("Sand", name(R.id.bar_name));
		openSheet();
		assertEquals("Sand", name(R.id.sheet_name));
		assertEquals(text(R.string.sheet_files), name(R.id.sheet_folder));
		close();
		tapped("Sand/grain.glsl");
		assertEquals("grain.glsl", name(R.id.bar_name));
		openSheet();
		assertEquals("Sand", name(R.id.sheet_folder));
		ViewGroup seen = (ViewGroup) view(R.id.sheet_seen);
		until("the tile", () -> seen.getChildCount() > 0);
		settle();
		assertEquals("Sand", String.valueOf(((TextView) seen.getChildAt(0)
				.findViewById(R.id.seen_name)).getText()));
	}

	@Test
	public void whatStandsOnTheBareShaderGoesAsTheSheetOpens() {
		view(R.id.bar_code).performClick();
		settle();
		BarFrame frame = field(screen.get(), "frame");
		frame.setAdjust(true, false, false, false);
		if (!view(R.id.shader_bar).isShown()) {
			fullScreen().back(false);
		}
		assertTrue(view(R.id.bar_adjust).isShown());
		openSheet();
		assertFalse(view(R.id.bar_adjust).isShown());
		close();
		assertTrue(view(R.id.bar_adjust).isShown());
	}

	@Test
	public void aSlowShaderStandsWhileTheSheetMoves() {
		ShaderViewManager pictures = field(screen.get(), "shaderViewManager");
		for (int rate : new int[]{10, 60}) {
			ReflectionHelpers.setField(pictures, "rate", rate);
			pull(.5f, false);
			assertEquals(rate == 10, yields());
			// The rate told while it stands decides nothing.
			ReflectionHelpers.setField(pictures, "rate", 70 - rate);
			assertEquals(rate == 10, yields());
			openSheet();
			assertFalse(yields());
			close();
			assertFalse(yields());
		}
	}

	// The keyboard asked for before comes while a finger pulls.
	@Test
	public void aPullTheKeyboardCutsOffGoesBack() {
		ReflectionHelpers.setField(field(screen.get(), "shaderViewManager"),
				"rate", 10);
		pull(.5f, false);
		assertTrue(yields());
		keyboard(true);
		assertFalse(yields());
		assertFalse(sheet().isOpen());
		assertEquals(1, view(R.id.main_layout).getAlpha(), 0);
		keyboard(false);
		assertTrue(view(R.id.shader_bar).isShown());
		assertEquals(closedTop(), view(R.id.shader_sheet).getTop());
		openSheet();
		assertEquals(openTop(), view(R.id.shader_sheet).getTop());
	}

	private boolean yields() {
		return field(view(R.id.preview), "yields");
	}

	private boolean findsIn() {
		View find = view(R.id.find_bar);
		return find != null && find.isShown();
	}

	private void press(int key, int meta) {
		long now = SystemClock.uptimeMillis();
		for (int action : new int[]{KeyEvent.ACTION_DOWN,
				KeyEvent.ACTION_UP}) {
			screen.get().dispatchKeyEvent(new KeyEvent(now, now, action, key,
					0, meta));
		}
		settle();
	}

	private void assertApart() {
		open(LONG);
		fails(Severity.ERROR, 3, 4, 5, 6, 7);
		settle();
		List<Rect> places = new ArrayList<>();
		int width = view(R.id.shader_bar).getWidth();
		for (int id : new int[]{R.id.bar_code, R.id.bar_names,
				R.id.bar_state, R.id.bar_shaders}) {
			Rect at = new Rect();
			view(id).getDrawingRect(at);
			((ViewGroup) view(R.id.shader_bar)).offsetDescendantRectToMyCoords(
					view(id), at);
			assertTrue(at + " in " + width, at.left >= 0 &&
					at.right <= width && at.width() > 0);
			for (Rect other : places) {
				assertFalse(at + " on " + other, Rect.intersects(at, other));
			}
			places.add(at);
		}
	}

	private void assertOneFoot(int id) {
		for (int foot : new int[]{R.id.shader_bar, R.id.extra_keys,
				R.id.passes_pause}) {
			// One that is put away waits below the window.
			assertEquals(screen.get().getResources().getResourceEntryName(
					foot), foot == id, view(foot).isShown() &&
					view(foot).getGlobalVisibleRect(new Rect()));
		}
	}

	private void still() {
		Settings.Global.putFloat(screen.get().getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
	}

	// ⋮ says what the open file is, and takes another word for it.
	@Test
	public void aTextFileIsGlslOnceSaidSoAndUntilItIsLeft() {
		open("words.txt");
		openSheet();
		assertEquals("Language: Text", language());
		assertFalse(acts().contains(text(R.string.nav_run_this_file)));
		say("GLSL");

		// Nothing runs by saying it.
		assertEquals(ProjectPath.of("plain.frag"), project().running());
		assertEquals(ShaderLanguage.GLSL,
				project().language(ProjectPath.of("words.txt")));
		assertEquals(GlslSyntax.INSTANCE, project().syntax(
				ProjectPath.of("words.txt")));
		openSheet();
		assertEquals("Language: GLSL", language());
		assertTrue(acts().contains(text(R.string.nav_run_this_file)));
		close();

		screen.recreate();
		Screens.awaitFirstFile(screen);
		settle();
		assertEquals(ShaderLanguage.GLSL,
				project().language(ProjectPath.of("words.txt")));

		// Left without running: its ending counts again.
		open("plain.frag");
		open("words.txt");
		assertEquals(ShaderLanguage.TEXT,
				project().language(ProjectPath.of("words.txt")));
	}

	@Test
	public void theEndingOfAShaderSaysItsLanguage() {
		openSheet();
		assertFalse(acts().stream().anyMatch(one ->
				one.startsWith("Language")));
	}

	@Test
	public void aTapRunsAPassWithoutMainAndOnlyOpensAText()
			throws IOException {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		write(new File(folder, "half.FRAG"), "void mai() {}\n");
		write(new File(folder, "main.txt"), "void main() {}\n");
		Files.write(new File(folder, "picture.frag").toPath(), new byte[]{
				(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});

		tapped("half.FRAG");
		assertEquals(ProjectPath.of("half.FRAG"), project().running());
		tapped("main.txt");
		assertEquals(ProjectPath.of("half.FRAG"), project().running());
		// A picture is known by its bytes, whatever it is called.
		NavigationDrawer drawer = field(field(screen.get(), "screen"),
				"drawer");
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		drawer.openFile(files.key(), ProjectPath.of("picture.frag"), null);
		settle();
		assertEquals(ProjectPath.of("half.FRAG"), project().running());
	}

	@Test
	public void aRunningMarkdownFileKeepsItsSwitchAndSaysItsErrorsBelow() {
		open("notes.md");
		openSheet();
		assertEquals("Language: Markdown", language());
		say("GLSL");
		openSheet();
		act(R.string.nav_run_this_file).performClick();
		settle();
		assertEquals(ProjectPath.of("notes.md"), project().running());

		listener().onInfoLog(List.of(new ProjectDiagnostic(Severity.ERROR,
				"Wrong", ProjectPath.of("notes.md"), 1)));
		settle();
		// A sign alone beside a name that needs the room.
		assertEquals(text(R.string.markdown_show_rendered), String.valueOf(
				view(R.id.bar_state).getContentDescription()));
		Screens.built(screen);
		assertEquals(text(R.string.bar_fails), name(R.id.bar_line));
		openSheet();
		assertTrue(acts().contains(screen.get().getResources()
				.getQuantityString(R.plurals.full_screen_errors, 1, 1)));
		close();
		LineMarks marks = field(editor().findableCode(), "marks");
		assertEquals(Severity.ERROR, marks.severity(0));

		// Said to be plain words, it has no errors.
		openSheet();
		say("Text");
		marks = field(editor().findableCode(), "marks");
		assertNull(marks.severity(0));
		assertNotEquals(text(R.string.bar_fails), name(R.id.bar_line));
	}

	// The ground of the code, none where the shader is seen behind it.
	private Drawable ground() {
		Object frame = field(field(screen.get(), "screen"), "frame");
		View layout = field(field(frame, "code"), "layout");
		return layout.getBackground();
	}

	@Test
	public void aRenderedPageIsOpaqueAlsoWhereTheShaderReadsItsFile()
			throws IOException {
		write(new File(libraryFolder(), "reads.frag"), reading("notes.md"));
		tapped("reads.frag");
		assertEquals(ProjectPath.of("reads.frag"), project().running());
		open("notes.md");
		until("the text over the picture", () -> ground() == null);
		// A sign alone beside a name that needs the room.
		assertEquals(text(R.string.markdown_show_rendered), String.valueOf(
				view(R.id.bar_state).getContentDescription()));
		view(R.id.bar_state).performClick();
		settle();
		assertNotNull(ground());
		view(R.id.bar_state).performClick();
		until("the text over the picture again", () -> ground() == null);
	}

	@Test
	public void theGroundFollowsWhetherTheShaderReadsATextFile()
			throws IOException {
		write(new File(libraryFolder(), "reads.frag"), reading("words.txt"));
		tapped("reads.frag");
		assertEquals(ProjectPath.of("reads.frag"), project().running());
		open("words.txt");
		until("the picture behind the text", () -> ground() == null);

		// Another shader runs, which does not read it; the text stays shown.
		project().runThisFile(ProjectPath.of("other.frag"));
		until("the ground back", () -> ground() != null);
	}

	private static File libraryFolder() {
		return ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
	}

	private static String reading(String file) {
		return "#version 300 es\nprecision mediump float;\n" +
				"precision highp usampler2D;\n" +
				"#pragma se input \"" + file + "\" as=text\n" +
				"uniform highp usampler2D a;\nout vec4 color;\n" +
				"void main() { " +
				"color = vec4(texelFetch(a, ivec2(0), 0)); }\n";
	}

	private OpenProject project() {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		return files.file().getProject();
	}

	private String language() {
		return acts().stream().filter(one -> one.startsWith("Language"))
				.findFirst().orElse(null);
	}

	// Tap the entry, and the word in what it asks.
	private void say(String word) {
		((ViewGroup) view(R.id.list_acts))
				.getChildAt(acts().indexOf(language())).performClick();
		settle();
		ListView words = ((AlertDialog) ShadowDialog.getLatestDialog())
				.getListView();
		for (int i = 0; i < words.getCount(); ++i) {
			if (word.equals(words.getItemAtPosition(i))) {
				words.performItemClick(null, i, i);
			}
		}
		settle();
	}

	private int openTop() {
		View sheet = view(R.id.shader_sheet);
		return ((View) sheet.getParent()).getHeight() - sheet.getHeight();
	}

	private void openSheet() {
		view(R.id.bar_names).performClick();
		settle();
		assertTrue(sheet().isOpen());
	}

	// What they are is asked as the list of them is opened.
	private void openActs() {
		openSheet();
		view(R.id.sheet_more).performClick();
		settle();
	}

	private void close() {
		sheet().close();
		settle();
		assertFalse(sheet().isOpen());
	}

	private void back() {
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
	}

	private void turn() {
		screen.recreate();
		settle();
	}

	private void keyboard(boolean open) {
		Keyboard.open = open;
		view(R.id.main_layout).requestLayout();
		settle();
	}

	// A finger on the bar, up by part of the way in twelve steps.
	private void pull(float part, boolean lets) {
		View root = screen.get().getWindow().getDecorView();
		int[] at = new int[2];
		view(R.id.bar_names).getLocationInWindow(at);
		float x = at[0] + 10;
		float from = at[1] + 10;
		long down = SystemClock.uptimeMillis();
		touch(root, down, MotionEvent.ACTION_DOWN, x, from);
		for (int i = 1; i <= 12; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
			touch(root, down, MotionEvent.ACTION_MOVE, x,
					from - (closedTop() - openTop()) * part * i / 12);
		}
		if (lets) {
			touch(root, down, MotionEvent.ACTION_UP, x,
					from - (closedTop() - openTop()) * part);
		}
	}

	private static void touch(View root, long down, int action, float x,
			float y) {
		var event = MotionEvent.obtain(down, SystemClock.uptimeMillis(),
				action, x, y, 0);
		root.dispatchTouchEvent(event);
		event.recycle();
	}

	private int closedTop() {
		View sheet = view(R.id.shader_sheet);
		return ((View) sheet.getParent()).getHeight() -
				BottomSheetBehavior
						.from(sheet).getPeekHeight();
	}

	// The error's own bar would take Undo away just when it is needed.
	@Test
	public void anErrorWaitsForTheMessageWithUndo() {
		Snackbar undo = held("clouds is version 2 now");
		failsElsewhere("Gone");
		screen.get().onUserInteraction();
		failsElsewhere("Gone too");
		assertTrue(undo.isShown());
		assertEquals(List.of("clouds is version 2 now"), messages());
		undo.dismiss();
		settle();
		assertEquals(List.of("Gone too"), messages());
	}

	@Test
	public void anErrorThatIsCuredMeanwhileIsNotTold() {
		Snackbar undo = held("clouds is version 2 now");
		failsElsewhere("Gone");
		listener().onInfoLog(List.of());
		undo.dismiss();
		settle();
		assertEquals(List.of(), messages());
	}

	@Test
	public void anErrorThatUndoCuresGoesWithTheNextReport() {
		Snackbar undo = held("clouds is version 2 now");
		failsElsewhere("Gone");
		tapAction(undo);
		listener().onInfoLog(List.of());
		settle();
		assertEquals(List.of(), messages());
	}

	// Its action may build nothing, as Rename of a saved state.
	@Test
	public void anErrorWaitsForAnActionThatBuildsNothing() {
		Snackbar bar = held("Saved");
		failsElsewhere("Gone");
		tapAction(bar);
		settle();
		assertEquals(List.of("Gone"), messages());
	}

	@Test
	public void anErrorOfTheBuildOfUndoComesWhileTheMessageFades() {
		Snackbar undo = held("clouds is version 2 now");
		failsElsewhere("Gone");
		tapAction(undo);
		assertTrue(undo.isShownOrQueued());
		report(Severity.ERROR, "Still");
		settle();
		assertEquals(List.of("Still"), messages());
	}

	@Test
	public void aWarningIsKnownOnlyOnceItWasTold() {
		Snackbar undo = held("clouds is version 2 now");
		report(Severity.WARNING, "Careful");
		report(Severity.WARNING, "Careful");
		settle();
		assertEquals(List.of("clouds is version 2 now"), messages());
		undo.dismiss();
		settle();
		assertEquals(1, messages().size());
		assertTrue(messages().get(0).contains("Careful"));
		((Snackbar) field(listener(), "warningBar")).dismiss();
		settle();
		report(Severity.WARNING, "Careful");
		settle();
		assertEquals(List.of(), messages());
	}

	// Before Android 10 Material keeps the message for ever there.
	@Test
	public void anErrorComesInTheEndForAScreenReader() {
		AccessibilityManager manager = screen.get().getSystemService(
				AccessibilityManager.class);
		Shadows.shadowOf(manager).setEnabled(true);
		Shadows.shadowOf(manager).setTouchExplorationEnabled(true);
		held("clouds is version 2 now");
		report(Severity.ERROR, "Gone");
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(5));
		screen.get().onUserInteraction();
		// From Android 10 on the message goes sooner, and so does the error.
		boolean told = false;
		for (int second = 0; second < 11; ++second) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofSeconds(1));
			told |= messages().equals(List.of("Gone"));
		}
		assertTrue(told);
	}

	@Test
	public void anErrorWaitsForTheLastOfTheMessages() {
		held("a");
		report(Severity.ERROR, "Gone");
		Snackbar second = held("b");
		assertEquals(List.of("b"), messages());
		second.dismiss();
		settle();
		assertEquals(List.of("Gone"), messages());
	}

	// A second message, and no touch after it.
	@Test
	public void aSecondHeldOneDoesNotKeepTheErrorFromAScreenReader() {
		AccessibilityManager manager = screen.get().getSystemService(
				AccessibilityManager.class);
		Shadows.shadowOf(manager).setEnabled(true);
		Shadows.shadowOf(manager).setTouchExplorationEnabled(true);
		held("a");
		report(Severity.ERROR, "Gone");
		held("b");
		boolean told = false;
		for (int second = 0; second < 30; ++second) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofSeconds(1));
			told |= messages().equals(List.of("Gone"));
		}
		assertTrue(told);
	}

	// It would be over the screen in front.
	@Test
	public void aStoppedScreenTellsNoError() {
		Snackbar bar = held("a");
		report(Severity.ERROR, "Gone");
		screen.pause().stop();
		bar.dismiss();
		settle();
		assertEquals(List.of(), messages());
	}

	// Another file was opened while it waited.
	@Test
	public void aWaitingErrorIsNotToldOverAnotherFile() {
		Snackbar bar = held("a");
		listener().onInfoLog(List.of(new ProjectDiagnostic(Severity.ERROR,
				"Gone", ProjectPath.parse("plain.frag").value(), 0)));
		settle();
		open("other.frag");
		bar.dismiss();
		settle();
		assertEquals(List.of(), messages());
	}

	// Full screen has no bar for it.
	@Test
	public void aWarningWithoutABarIsToldByALaterReport() {
		view(R.id.bar_code).performClick();
		settle();
		report(Severity.WARNING, "Careful");
		settle();
		assertEquals(List.of(), messages());
		view(R.id.bar_code).performClick();
		settle();
		report(Severity.WARNING, "Careful");
		settle();
		assertEquals(1, messages().size());
		assertTrue(messages().get(0).contains("Careful"));
	}

	private static void tapAction(Snackbar bar) {
		bar.getView().findViewById(com.google.android.material.R.id
				.snackbar_action).performClick();
	}

	private Snackbar held(String text) {
		Snackbar bar = Message.make(screen.get(), text, Snackbar.LENGTH_LONG)
				.setAction(R.string.undo, v -> {
				});
		Message.hold(bar);
		settle();
		return bar;
	}

	// Of no line, so that the code cannot tell it.
	private void failsElsewhere(String message) {
		report(Severity.ERROR, message);
		settle();
	}

	private void report(Severity severity, String message) {
		listener().onInfoLog(List.of(new ProjectDiagnostic(severity,
				message, null, 0)));
	}

	private List<String> messages() {
		List<String> texts = new ArrayList<>();
		collect(screen.get().getWindow().getDecorView(), texts);
		return texts;
	}

	private static void collect(View view, List<String> texts) {
		if (view.getId() == com.google.android.material.R.id.snackbar_text) {
			texts.add(String.valueOf(((TextView) view).getText()));
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				collect(group.getChildAt(i), texts);
			}
		}
	}

	private void fails(Severity severity, int... lines) {
		List<ProjectDiagnostic> problems = new ArrayList<>();
		for (int line : lines) {
			problems.add(new ProjectDiagnostic(severity, "Wrong", null, line));
		}
		listener().onInfoLog(problems);
	}

	// As the engine reports it, which also says that a picture is drawn.
	private void drawsAt60() {
		ShaderView preview = (ShaderView) view(R.id.preview);
		ShaderEngine.Listener engine = field(preview.getEngine(), "listener");
		engine.onFramesPerSecond(60);
		settle();
	}

	private ShaderViewManager.Listener listener() {
		return field(field(screen.get(), "shaderViewManager"), "listener");
	}

	private List<String> acts() {
		List<String> titles = new ArrayList<>();
		ViewGroup list = (ViewGroup) view(R.id.list_acts);
		for (int i = 0; i < list.getChildCount(); ++i) {
			titles.add(String.valueOf(((TextView) list.getChildAt(i)
					.findViewById(R.id.act_title)).getText()));
		}
		return titles;
	}

	private View act(int title) {
		return ((ViewGroup) view(R.id.list_acts)).getChildAt(
				acts().indexOf(text(title)));
	}

	// As a keyboard sets and reads it.
	private static void caret(CodeView code, int at) {
		code.onCreateInputConnection(new EditorInfo()).setSelection(at, at);
	}

	private static int caret(CodeView code) {
		return code.onCreateInputConnection(new EditorInfo())
				.getExtractedText(new ExtractedTextRequest(), 0)
				.selectionStart;
	}

	private String state() {
		assertEquals(View.VISIBLE, view(R.id.bar_state).getVisibility());
		return name(R.id.bar_state);
	}

	private String name(int id) {
		return String.valueOf(((TextView) view(id)).getText());
	}

	private String text(int id) {
		return screen.get().getString(id);
	}

	private View view(int id) {
		return screen.get().findViewById(id);
	}

	private ShaderSheet sheet() {
		return field(field(screen.get(), "frame"), "sheet");
	}

	private EditorFragment editor() {
		return field(screen.get(), "editorFragment");
	}

	// As a row of the list does, which counts as opened.
	private void tapped(String name) {
		LibraryScreen library = field(screen.get(), "screen");
		ProjectFileManager files = field(library, "files");
		NavigationDrawer drawer = field(library, "drawer");
		ProjectPath path = ProjectPath.parse(name).value();
		drawer.openFile(files.key(), path, null);
		until("the file opened", () -> path.equals(files.file().getPath()));
		settle();
	}

	private FullScreen fullScreen() {
		return ReflectionHelpers.<Frame>getField(screen.get(), "frame")
				.fullScreen();
	}

	private void open(String name) {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		ProjectPath path = ProjectPath.parse(name).value();
		files.open(files.key(), path, false);
		until("the file opened", () -> path.equals(files.file().getPath()));
		settle();
	}

	private void switchTo(String name) {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		ProjectPath path = ProjectPath.parse(name).value();
		files.switchTo(path);
		until("the file shows", () -> path.equals(files.file().getPath()));
		settle();
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	// Long enough for what moves to arrive.
	private static void settle() {
		for (int i = 0; i < 12; ++i) {
			round();
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(60));
		}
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

	private static void write(File file, String text) throws IOException {
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}
}
