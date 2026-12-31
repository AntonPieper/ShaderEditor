package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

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
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.RoomBehindSheetTest;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.LookSheet;
import de.markusfisch.android.shadereditor.widget.UsesSheet;

// Another file over the one in the editor, on the real screen: what is under
// it stays, whatever ends it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = LookSheetTest.UPRIGHT,
		shadows = {RoomBehindSheetTest.Keyboard.class,
				RoomBehindSheetTest.Input.class})
public class LookSheetTest {
	static final String UPRIGHT = "w411dp-h923dp-port-420dpi";
	private static final String LYING = "w923dp-h411dp-land-420dpi";
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final ProjectPath LIB =
			ProjectPath.of("lib/noise/noise.glsl");
	private static final String CODE = "#include \"lib/noise/noise.glsl\"\n" +
			"float a = noise(1.0);\n".repeat(300) + "void main() {}\n";
	private static final String NOISE = "// noise\n".repeat(200) +
			"float noise(float x) { return x; }\n" + "// end\n".repeat(200);
	// Of noise() in NOISE, from 1, and of its name.
	private static final int LINE = 201;
	private static final int COLUMN = 6;

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File folder;

	@Before
	public void start() throws IOException {
		RoomBehindSheetTest.Input.asked = 0;
		RoomBehindSheetTest.Input.result = InputMethodManager.RESULT_SHOWN;
		var app = RuntimeEnvironment.getApplication();
		PreferenceManager.getDefaultSharedPreferences(app).edit()
				.putBoolean(Preferences.AUTO_SAVE, false).commit();
		ShaderEditorApp.preferences.update(app);
		folder = ReflectionHelpers.callInstanceMethod(new Projects(app)
				.library(), "folder");
		// There is a file for the start to open, whatever the database has.
		write(MAIN, CODE);
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		String library = files().key();
		folder = new File(app.getFilesDir(), "Sunset");
		write(MAIN, CODE);
		write(LIB, NOISE);
		open(library);
		if (!editor().isCodeVisible()) {
			library().toggleCode();
		}
		keyboard(0);
	}

	// Open folder, and wait for its file in place of the one of before.
	private void open(String before) {
		new Projects(RuntimeEnvironment.getApplication()).openDirectory(folder,
				opened -> {
					files().open(opened.id(), MAIN, false);
					opened.project().close();
				});
		until("another project", () -> !before.equals(files().key()));
		// The folder is listed on a thread of its own, and then the row of
		// its files takes room from the code: not between two measures.
		until("the row of its files", () -> ((RecyclerView) screen.get()
				.findViewById(R.id.file_row_files)).getAdapter()
				.getItemCount() > 1);
	}

	@After
	public void end() {
		RoomBehindSheetTest.Keyboard.open = false;
		PreferenceManager.getDefaultSharedPreferences(
				RuntimeEnvironment.getApplication()).edit()
				.remove(Preferences.AUTO_SAVE).commit();
	}

	@Test
	public void itShowsTheLineAskedForAndYoursStays() {
		Document yours = document(MAIN);
		yours.select(60, 70);
		List<ProjectPath> row = project().row();
		look();
		CodeView shown = sheetCode();
		assertEquals(NOISE, shown.getDocument().text().toString());
		assertEquals(LINE - 1, line(shown));
		int[] marked = ReflectionHelpers.getField(shown, "markedLines");
		assertEquals(LINE - 1, marked[0]);
		frame(dialog().getWindow().getDecorView());
		int y = (LINE - 1) * shown.getLineHeight() - shown.getScrollY();
		assertTrue(y > 0 && y < shown.getHeight() / 2);
		assertEquals("noise.glsl", text(R.id.look_name));
		assertEquals("lib/noise", text(R.id.look_folder));
		assertNull(mark());
		assertEquals(MAIN, files().file().getPath());
		assertSame(yours, code().getDocument());
		assertEquals(new Document.Selection(60, 70), yours.selection());
		dialog().findViewById(R.id.look_close).performClick();
		idle();
		assertClosed();
		assertEquals(MAIN, files().file().getPath());
		assertEquals(row, project().row());
		assertEquals(new Document.Selection(60, 70), yours.selection());
	}

	@Test
	public void itRendersDocCommentsAsTheEditorDoes() throws IOException {
		ProjectPath docs = ProjectPath.of("lib/docs.glsl");
		write(docs, "/**\n * # Name\n * Some words.\n */\nfloat a;\n");
		assertTrue(ShaderEditorApp.preferences.renderDocComments());
		assertTrue(rendersIn(docs));
		dialog().findViewById(R.id.look_close).performClick();
		idle();
		var app = RuntimeEnvironment.getApplication();
		var stored = PreferenceManager.getDefaultSharedPreferences(app);
		stored.edit().putBoolean(Preferences.RENDER_DOC_COMMENTS, false)
				.commit();
		ShaderEditorApp.preferences.update(app);
		try {
			assertFalse(rendersIn(docs));
		} finally {
			stored.edit().remove(Preferences.RENDER_DOC_COMMENTS).commit();
			ShaderEditorApp.preferences.update(app);
		}
	}

	private boolean rendersIn(ProjectPath path) {
		links().look(path, 5, 0, null);
		until("the sheet shown", this::isShown);
		CodeView code = sheetCode();
		frame(dialog().getWindow().getDecorView());
		code.computeScroll();
		Object pages = field(code, "docs");
		until("its pages made", () -> !ReflectionHelpers
				.<Boolean>callInstanceMethod(pages, "isWaiting"));
		assertFalse("keys are not held", code().drops());
		return ReflectionHelpers.callInstanceMethod(CodeView.class, code,
				"hides", ReflectionHelpers.ClassParameter.from(int.class, 1));
	}

	@Test
	public void openAtAnIncludeShowsItsTop() {
		// The strip stands over the keyboard.
		code().requestFocus();
		loaded(LIB);
		keyboard(883);
		document(MAIN).select(15, 15);
		View open = screen.get().findViewById(R.id.reference_open);
		until("the sheet shown", open::isShown);
		open.performClick();
		until("the sheet shown", this::isShown);
		assertEquals(0, sheetCode().getScrollY());
		assertEquals(0, line(sheetCode()));
		int[] marked = ReflectionHelpers.getField(sheetCode(),
				"markedLines");
		assertEquals(0, marked.length);
		assertEquals(MAIN, files().file().getPath());
	}

	@Test
	public void inTheFileShownTheCaretGoesThere() {
		links().look(MAIN, 5, 2, null);
		idle();
		assertNull(sheet());
		assertEquals(4, line(code()));
	}

	@Test
	public void backClosesIt() {
		look();
		for (int action : new int[]{KeyEvent.ACTION_DOWN,
				KeyEvent.ACTION_UP}) {
			dialog().dispatchKeyEvent(new KeyEvent(action,
					KeyEvent.KEYCODE_BACK));
		}
		idle();
		assertClosed();
		assertFalse(screen.get().isFinishing());
	}

	@Test
	public void aTapBesideItClosesIt() {
		look();
		dialog().findViewById(com.google.android.material.R.id.touch_outside)
				.performClick();
		idle();
		assertClosed();
	}

	@Test
	public void theKeyboardGoesAndComesAndNothingMoves() {
		CodeView code = code();
		code.requestFocus();
		keyboard(883);
		code.getDocument().select(3000, 3000);
		code.bringCaretIntoView();
		int height = code.getHeight();
		int y = code.getScrollY();
		look();
		screen.windowFocusChanged(false);
		keyboard(0);
		assertEquals(height, code.getHeight());
		assertEquals(y, code.getScrollY());
		dialog().findViewById(R.id.look_close).performClick();
		screen.windowFocusChanged(true);
		idle();
		assertEquals(1, RoomBehindSheetTest.Input.asked);
		keyboard(0);
		assertEquals(height, code.getHeight());
		keyboard(883);
		assertEquals(height, code.getHeight());
		assertEquals(y, code.getScrollY());
		assertEquals(3000, code.getDocument().selection().head());
	}

	// Look up's Definition: its sheet went, the keyboard is on its way back.
	@Test
	public void rightAfterAnotherSheetTheRoomIsHeldOn() {
		keyboard(883);
		CodeView code = code();
		int height = code.getHeight();
		SoftKeyboard.holdRoom(code);
		keyboard(0);
		RoomBehindSheetTest.Input.result =
				InputMethodManager.RESULT_UNCHANGED_HIDDEN;
		screen.windowFocusChanged(false);
		SoftKeyboard.refocus(code, true);
		look();
		// What was asked for before is answered only now.
		screen.windowFocusChanged(true);
		idle();
		keyboard(0);
		assertEquals(height, code.getHeight());
		RoomBehindSheetTest.Input.result = InputMethodManager.RESULT_SHOWN;
		int asked = RoomBehindSheetTest.Input.asked;
		dialog().dismiss();
		idle();
		assertEquals(asked + 1, RoomBehindSheetTest.Input.asked);
	}

	@Test
	public void editOpensItAtTheLineWithTheWayBack() {
		look();
		edit();
		until("lib open", () -> LIB.equals(files().file().getPath()));
		assertClosed();
		assertEquals(LINE - 1, line(code()));
		assertFalse(code().getDocument().isReadOnly());
		assertTrue(library().toFileBefore());
		until("main open", () -> MAIN.equals(files().file().getPath()));
	}

	@Test
	public void editGoesWhereTheUserTapped() {
		look();
		sheetCode().getDocument().select(12, 12);
		edit();
		until("lib open", () -> LIB.equals(files().file().getPath()));
		assertEquals(12, document(LIB).selection().head());
	}

	@Test
	public void unsavedTextIsShownWithTheMark() {
		loaded(LIB);
		document(LIB).replace(0, 0, Text.of("// typed\n"));
		look();
		assertEquals("// typed\n" + NOISE,
				sheetCode().getDocument().text().toString());
		assertNotNull(mark());
	}

	@Test
	public void aFileThatIsNotThereIsSaid() {
		ProjectPath gone = ProjectPath.of("lib/gone.glsl");
		links().look(gone, 1, 0, null);
		until("that lib/gone.glsl is named", () -> says("lib/gone.glsl"));
		assertNull(sheet());
		assertEquals(MAIN, files().file().getPath());
	}

	@Test
	public void aFileThatGoesMeanwhileStaysReadableAndEditLeavesYours() {
		Document yours = document(MAIN);
		look();
		assertTrue(new File(folder, LIB.toString()).delete());
		assertEquals(NOISE, sheetCode().getDocument().text().toString());
		edit();
		until("that noise.glsl is named", () -> says("noise.glsl"));
		assertClosed();
		assertEquals(MAIN, files().file().getPath());
		assertSame(yours, code().getDocument());
	}

	@Test
	public void anotherFileOpenedBeforeItIsReadComesAlone()
			throws IOException {
		ProjectPath other = ProjectPath.of("other.frag");
		write(other, CODE);
		links().look(LIB, LINE, COLUMN, null);
		files().open(files().key(), other, false);
		until("the other file open", () -> other.equals(files().file().getPath()));
		idle();
		assertNull(sheet());
	}

	@Test
	public void aTurnKeepsItWhereItWas() {
		look();
		frame(dialog().getWindow().getDecorView());
		sheetCode().getDocument().select(12, 12);
		sheetCode().scrollTo(0, 900);
		for (String way : new String[]{LYING, UPRIGHT}) {
			Dialog before = dialog();
			RuntimeEnvironment.setQualifiers("+" + way);
			screen.recreate();
			assertFalse(before.isShowing());
			until("the sheet shown", this::isShown);
			frame(dialog().getWindow().getDecorView());
			assertEquals(900, sheetCode().getScrollY());
			assertEquals(12, sheetCode().getDocument().selection().head());
			int[] marked = ReflectionHelpers.getField(sheetCode(),
					"markedLines");
			assertEquals(LINE - 1, marked[0]);
			assertEquals(MAIN, files().file().getPath());
		}
		dialog().dismiss();
		idle();
		// Closed, it does not come back.
		screen.recreate();
		idle();
		assertNull(sheet());
	}

	@Test
	public void afterATurnTheKeyboardComesBackToo() {
		keyboard(883);
		look();
		screen.windowFocusChanged(false);
		keyboard(0);
		screen.recreate();
		until("the sheet shown", this::isShown);
		assertFalse(SoftKeyboard.takesRoom(code()));
		int asked = RoomBehindSheetTest.Input.asked;
		dialog().dismiss();
		screen.windowFocusChanged(true);
		idle();
		assertEquals(asked + 1, RoomBehindSheetTest.Input.asked);
	}

	// A new model, as after the end of the process.
	@Test
	public void theEndOfTheProcessClosesIt() {
		look();
		Dialog before = dialog();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		assertFalse(before.isShowing());
		screen = screens.build(MainActivity.class).create(state).start()
				.restoreInstanceState(state).postCreate(state).resume()
				.visible();
		Screens.awaitFirstFile(screen);
		idle();
		assertEquals(MAIN, files().file().getPath());
		assertNull(sheet());
	}

	@Test
	public void aFileOf16MiBIsShownAndStaysOverATurn() throws IOException {
		String line = "// " + "x".repeat(60) + "\n";
		int lines = (16 << 20) / line.length();
		write(LIB, line.repeat(lines));
		links().look(LIB, 200_000, 0, null);
		until("the sheet shown", this::isShown);
		for (int turn = 0; turn < 2; ++turn) {
			assertEquals(lines * line.length(),
					sheetCode().getDocument().text().length());
			assertEquals(199_999, line(sheetCode()));
			screen.recreate();
			until("the sheet shown", this::isShown);
		}
		dialog().dismiss();
		idle();
		assertClosed();
	}

	@Test
	public void aDragOnTheCodeScrollsItAndOnTheHeadMovesTheSheet() {
		assertDrags(0, 1);
	}

	@Test
	@Config(qualifiers = LYING)
	public void lyingItGoesToTheSide() {
		assertDrags(1, 0);
	}

	// The second turn comes while the file of the sheet is still being read
	// for the screen of the first: the test holds the thread that reads.
	@Test
	public void twoQuickTurnsKeepIt() {
		look();
		CountDownLatch turned = new CountDownLatch(1);
		ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
				"QUEUE").execute(() -> {
			try {
				turned.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		try {
			screen.recreate();
			assertNull(sheet());
			screen.recreate();
		} finally {
			turned.countDown();
		}
		until("the sheet shown", this::isShown);
	}

	@Test
	public void tabReachesTheButtons() {
		look();
		frame(dialog().getWindow().getDecorView());
		for (int action : new int[]{KeyEvent.ACTION_DOWN,
				KeyEvent.ACTION_UP}) {
			assertFalse(sheetCode().dispatchKeyEvent(
					new KeyEvent(action, KeyEvent.KEYCODE_TAB)));
		}
	}

	@Test
	public void askedTwiceTheKeyboardStillComesBack() {
		code().requestFocus();
		keyboard(883);
		int height = code().getHeight();
		look();
		screen.windowFocusChanged(false);
		keyboard(0);
		LookSheet first = sheet();
		links().look(LIB, LINE, COLUMN, null);
		until("another sheet shown", () -> sheet() != first && isShown());
		keyboard(0);
		assertEquals(height, code().getHeight());
		int asked = RoomBehindSheetTest.Input.asked;
		dialog().dismiss();
		screen.windowFocusChanged(true);
		idle();
		assertEquals(asked + 1, RoomBehindSheetTest.Input.asked);
	}

	@Test
	public void anotherFileOpenedAfterEditStays() throws IOException {
		ProjectPath other = ProjectPath.of("other.frag");
		write(other, CODE);
		loaded(other);
		look();
		edit();
		files().open(files().key(), other, false);
		for (int i = 0; i < 10; ++i) {
			loaded(LIB);
		}
		assertEquals(other, files().file().getPath());
	}

	@Test
	public void editAfterOpenGoesWhereTheFileWasLeft() {
		loaded(LIB);
		document(LIB).select(700, 700);
		links().look(LIB, 0, 0, null);
		until("the sheet shown", this::isShown);
		edit();
		until("lib open", () -> LIB.equals(files().file().getPath()));
		assertEquals(700, code().getDocument().selection().head());
	}

	@Test
	public void editAfterOpenGoesWhereTheUserTapped() {
		loaded(LIB);
		document(LIB).select(700, 700);
		links().look(LIB, 0, 0, null);
		until("the sheet shown", this::isShown);
		sheetCode().getDocument().select(12, 12);
		edit();
		until("lib open", () -> LIB.equals(files().file().getPath()));
		assertEquals(12, code().getDocument().selection().head());
	}

	@Test
	public void closedSheetsAreForgotten() {
		List<WeakReference<Object>> kept = new ArrayList<>();
		for (int i = 0; i < 6; ++i) {
			look();
			frame(dialog().getWindow().getDecorView());
			kept.add(new WeakReference<>(sheetCode()));
			kept.add(new WeakReference<>(sheetCode().getDocument()));
			ExecutorService thread = field(field(sheetCode(), "work"),
					"thread");
			dialog().dismiss();
			// What is still to be analysed holds the code until it is done.
			Screens.finish(thread);
			idle();
			assertClosed();
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofSeconds(5));
		}
		// Robolectric keeps every dialog shown.
		ShadowDialog.reset();
		System.gc();
		int alive = 0;
		for (WeakReference<Object> one : kept) {
			alive += one.get() != null ? 1 : 0;
		}
		// The last one may still be on its way out.
		assertTrue(alive + " alive", alive <= 2);
	}

	@Test
	public void threeFilesDeepAndBackEachWhereItWas() throws IOException {
		chain();
		look();
		CodeView code = sheetCode();
		frame(dialog().getWindow().getDecorView());
		assertEquals(View.GONE, back().getVisibility());
		int[] first = openScrolled("\"sub.glsl\"", "sub.glsl", 700);
		frame(dialog().getWindow().getDecorView());
		assertEquals(0, sheetCode().getScrollY());
		assertEquals("noise.glsl", ((TextView) back()).getText().toString());
		assertEquals("Back to noise.glsl",
				back().getContentDescription().toString());
		int[] second = openScrolled("\"deep.glsl\"", "deep.glsl", 500);
		frame(dialog().getWindow().getDecorView());
		sheetCode().scrollTo(0, 300);
		backKey();
		assertEquals("sub.glsl", text(R.id.look_name));
		frame(dialog().getWindow().getDecorView());
		assertEquals(second[1], sheetCode().getScrollY());
		back().performClick();
		assertEquals("noise.glsl", text(R.id.look_name));
		frame(dialog().getWindow().getDecorView());
		assertEquals(first[1], sheetCode().getScrollY());
		assertEquals(View.GONE, back().getVisibility());
		assertEquals(LINE - 1, marked()[0]);
		backKey();
		assertClosed();
		assertFalse(screen.get().isFinishing());
	}

	@Test
	public void fromAnyDepthClosingLeavesYoursAndTheKeyboard()
			throws IOException {
		chain();
		for (int height : new int[]{0, 883}) {
			CodeView code = code();
			code.requestFocus();
			keyboard(height);
			code.getDocument().select(3000, 3000);
			code.bringCaretIntoView();
			int viewHeight = code.getHeight();
			int y = code.getScrollY();
			List<ProjectPath> row = project().row();
			int asked = RoomBehindSheetTest.Input.asked;
			look();
			screen.windowFocusChanged(false);
			keyboard(0);
			open("\"sub.glsl\"", "sub.glsl");
			open("\"deep.glsl\"", "deep.glsl");
			dialog().findViewById(R.id.look_close).performClick();
			screen.windowFocusChanged(true);
			idle();
			assertClosed();
			assertEquals(asked + (height > 0 ? 1 : 0),
					RoomBehindSheetTest.Input.asked);
			keyboard(height);
			assertEquals(viewHeight, code.getHeight());
			assertEquals(y, code.getScrollY());
			assertEquals(3000, code.getDocument().selection().head());
			assertEquals(row, project().row());
		}
	}

	@Test
	public void backStepByStepBringsTheKeyboardAtTheEnd() throws IOException {
		chain();
		code().requestFocus();
		keyboard(883);
		look();
		screen.windowFocusChanged(false);
		keyboard(0);
		open("\"sub.glsl\"", "sub.glsl");
		int asked = RoomBehindSheetTest.Input.asked;
		backKey();
		assertTrue(isShown());
		assertEquals(asked, RoomBehindSheetTest.Input.asked);
		backKey();
		screen.windowFocusChanged(true);
		idle();
		assertClosed();
		assertEquals(asked + 1, RoomBehindSheetTest.Input.asked);
	}

	// Before API 26 Robolectric's text is a pixel a letter: there is no
	// place to tap.
	@Test
	@Config(sdk = 35)
	public void aRealTapTintsTheWordAndBringsTheStrip() throws IOException {
		chain();
		look();
		CodeView code = sheetCode();
		View root = dialog().getWindow().getDecorView();
		frame(root);
		code.scrollTo(0, 0);
		int at = code.getDocument().text().toString().indexOf("\"sub.glsl");
		code.getDocument().select(at + 3, at + 3);
		code.scrollTo(0, 45 * code.getLineHeight());
		Rect rect = new Rect();
		ReflectionHelpers.callInstanceMethod(code, "selectionRect",
				ReflectionHelpers.ClassParameter.from(Rect.class, rect));
		code.getDocument().select(0, 0);
		int[] where = new int[2];
		code.getLocationInWindow(where);
		long now = SystemClock.uptimeMillis();
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_UP}) {
			MotionEvent event = MotionEvent.obtain(now, now, action,
					where[0] + rect.left + 1,
					where[1] + rect.top + code.getLineHeight() / 2, 0);
			root.dispatchTouchEvent(event);
			event.recycle();
		}
		until("the strip", () -> strip().getVisibility() == View.VISIBLE);
		Document.Selection selection = code.getDocument().selection();
		assertEquals("sub.glsl", code.getDocument().text().substring(
				selection.start(), selection.end()));
		assertTrue(dialog().findViewById(R.id.look_open).getVisibility() ==
				View.VISIBLE);
		// Elsewhere, on nothing: the strip goes.
		tapAt(0);
		assertEquals(View.GONE, strip().getVisibility());
	}

	@Test
	public void aDefinitionInTheFileShownMovesTheTint() throws IOException {
		chain();
		look();
		frame(dialog().getWindow().getDecorView());
		int[] scroll = sheetCode().scroll();
		tap("twice(x);");
		assertEquals("twice", text(R.id.look_words));
		assertEquals(View.GONE,
				dialog().findViewById(R.id.look_open).getVisibility());
		dialog().findViewById(R.id.look_definition).performClick();
		int to = lineOf("float twice");
		until("the tint moved", () -> marked().length == 1 &&
				marked()[0] == to);
		assertEquals("noise.glsl", text(R.id.look_name));
		assertEquals("noise.glsl", ((TextView) back()).getText().toString());
		assertEquals(to, line(sheetCode()));
		back().performClick();
		assertEquals(LINE - 1, marked()[0]);
		frame(dialog().getWindow().getDecorView());
		assertEquals(scroll[1], sheetCode().getScrollY());
		assertEquals(View.GONE, back().getVisibility());
	}

	@Test
	public void aDefinitionElsewhereGoesOnAndEditOpensItThere()
			throws IOException {
		chain();
		look();
		tap("hash(x)");
		dialog().findViewById(R.id.look_definition).performClick();
		until("sub.glsl shown", () -> "sub.glsl".equals(text(R.id.look_name)));
		assertEquals(lineOf("float hash"), marked()[0]);
		edit();
		ProjectPath sub = ProjectPath.of("lib/noise/sub.glsl");
		until("sub open", () -> sub.equals(files().file().getPath()));
		assertClosed();
		assertEquals(lineOfMain(code(), "float hash"), line(code()));
	}

	@Test
	public void severalDefinitionsAreListedAndARowGoesOn()
			throws IOException {
		chain();
		look();
		tap("g(a)\n");
		Dialog before = ShadowDialog.getLatestDialog();
		dialog().findViewById(R.id.look_definition).performClick();
		until("the list", () -> ShadowDialog.getLatestDialog() != before);
		Dialog list = ShadowDialog.getLatestDialog();
		RecyclerView rows = list.findViewById(R.id.uses_list);
		frame(list.getWindow().getDecorView());
		row(rows, "vec2 v").performClick();
		until("deep.glsl shown",
				() -> "deep.glsl".equals(text(R.id.look_name)));
		assertEquals(lineOf("float g(vec2"), marked()[0]);
		backKey();
		assertEquals("noise.glsl", text(R.id.look_name));
	}

	@Test
	public void anIncludeOffersWhatItHoldsAndAnImageItsPicture()
			throws IOException {
		chain();
		look();
		tap("\"sub.glsl\"");
		offered(R.id.look_up_file);
		assertEquals("hash", text(R.id.look_words));
		assertEquals(View.VISIBLE,
				dialog().findViewById(R.id.look_up_file).getVisibility());
		dialog().findViewById(R.id.look_up_file).performClick();
		idle();
		Dialog over = ShadowDialog.getLatestDialog();
		assertTrue(over != dialog() && over.isShowing());
		over.dismiss();
		dialog().findViewById(R.id.look_close).performClick();
		idle();
		write(ProjectPath.of("lib/noise/pic.png"), "");
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		try (var out = new FileOutputStream(new File(folder,
				"lib/noise/pic.png"))) {
			bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
		write(LIB, "#pragma se input \"pic.png\"\nuniform sampler2D p;\n");
		loaded(LIB);
		links().look(LIB, 1, 0, null);
		until("the sheet shown", this::isShown);
		tap("pic.png");
		until("the picture", () -> strip().getVisibility() == View.VISIBLE &&
				dialog().findViewById(R.id.look_picture)
						.getVisibility() == View.VISIBLE);
		assertEquals(View.GONE,
				dialog().findViewById(R.id.look_open).getVisibility());
	}

	@Test
	public void aCycleLeadsBackThroughEachStep() throws IOException {
		chain();
		write(ProjectPath.of("lib/noise/deep.glsl"),
				"#include \"noise.glsl\"\n");
		look();
		open("\"sub.glsl\"", "sub.glsl");
		open("\"deep.glsl\"", "deep.glsl");
		open("\"noise.glsl\"", "noise.glsl");
		for (String name : new String[]{"deep.glsl", "sub.glsl",
				"noise.glsl"}) {
			backKey();
			assertEquals(name, text(R.id.look_name));
		}
		assertEquals(View.GONE, back().getVisibility());
	}

	@Test
	public void unsavedTextDeeperInIsShownAndAFileThatGoesStaysReadable()
			throws IOException {
		chain();
		ProjectPath sub = ProjectPath.of("lib/noise/sub.glsl");
		loaded(sub);
		document(sub).replace(0, 0, Text.of("// typed\n"));
		look();
		assertNull(mark());
		open("\"sub.glsl\"", "sub.glsl");
		assertTrue(sheetCode().getDocument().text().toString()
				.startsWith("// typed"));
		assertNotNull(mark());
		assertTrue(new File(folder, LIB.toString()).delete());
		backKey();
		assertEquals("noise.glsl", text(R.id.look_name));
		assertNull(mark());
		assertTrue(sheetCode().getDocument().text().length() > 100);
		assertTrue(new File(folder, "lib/noise/deep.glsl").delete());
		open("\"sub.glsl\"", "sub.glsl");
		tap("\"deep.glsl\"");
		View open = dialog().findViewById(R.id.look_open);
		if (strip().getVisibility() == View.VISIBLE && open.isShown()) {
			open.performClick();
			idle();
		}
		assertEquals("sub.glsl", text(R.id.look_name));
	}

	@Test
	public void aTurnKeepsTheStepsBack() throws IOException {
		chain();
		look();
		open("\"sub.glsl\"", "sub.glsl");
		screen.recreate();
		until("the sheet shown", this::isShown);
		assertEquals("sub.glsl", text(R.id.look_name));
		backKey();
		assertEquals("noise.glsl", text(R.id.look_name));
	}

	@Test
	@Config(qualifiers = LYING)
	public void lyingWithTheKeyboardTheStepsWork() throws IOException {
		chain();
		code().requestFocus();
		keyboard(500);
		int height = code().getHeight();
		look();
		screen.windowFocusChanged(false);
		keyboard(0);
		open("\"sub.glsl\"", "sub.glsl");
		backKey();
		assertEquals("noise.glsl", text(R.id.look_name));
		backKey();
		screen.windowFocusChanged(true);
		idle();
		assertClosed();
		keyboard(500);
		assertEquals(height, code().getHeight());
	}

	@Test
	@Config(qualifiers = "w360dp-h640dp-port-xhdpi", fontScale = 2f)
	public void atLargeTextTheArrowStandsAloneAndAllFits() throws IOException {
		chain();
		look();
		open("\"sub.glsl\"", "sub.glsl");
		tap("\"deep.glsl\"");
		offered(R.id.look_open);
		View root = dialog().getWindow().getDecorView();
		frame(root);
		idle();
		frame(root);
		assertEquals("", ((TextView) back()).getText().toString());
		assertEquals("Back to noise.glsl",
				back().getContentDescription().toString());
		int width = root.getWidth();
		for (int id : new int[]{R.id.look_back, R.id.look_edit,
				R.id.look_close, R.id.look_open}) {
			View button = dialog().findViewById(id);
			int[] at = new int[2];
			button.getLocationInWindow(at);
			assertTrue(button.getWidth() >= 48 * 2);
			assertTrue(at[0] >= 0 && at[0] + button.getWidth() <= width);
		}
		// The name has its room, whole.
		TextView title = dialog().findViewById(R.id.look_name);
		assertEquals("sub.glsl", title.getText().toString());
		assertTrue(title.getWidth() >=
				title.getPaint().measureText("sub.glsl"));
		assertTrue(sheetCode().getHeight() > 200);
	}

	@Test
	public void aRowOfUsesInAnotherFileShowsItAndTheArrowLeadsBack()
			throws IOException {
		Dialog list = usesOfNoise();
		RecyclerView rows = list.findViewById(R.id.uses_list);
		((LinearLayoutManager) rows.getLayoutManager())
				.scrollToPositionWithOffset(150, 0);
		frame(list.getWindow().getDecorView());
		int at = first(rows);
		row(rows, "noise(1.0)").performClick();
		until("the sheet shown", this::isShown);
		assertFalse(list.isShowing());
		assertEquals("main.frag", text(R.id.look_name));
		assertEquals("Uses", ((TextView) back()).getText().toString());
		assertEquals("Back to Uses",
				back().getContentDescription().toString());
		assertEquals(LIB, files().file().getPath());
		list = listAfter(this::backKey);
		assertClosed();
		rows = list.findViewById(R.id.uses_list);
		frame(list.getWindow().getDecorView());
		assertEquals(at, first(rows));
		row(rows, "noise(1.0)").performClick();
		until("the sheet shown", this::isShown);
		list = listAfter(() -> back().performClick());
		rows = list.findViewById(R.id.uses_list);
		frame(list.getWindow().getDecorView());
		row(rows, "noise(1.0)").performClick();
		until("the sheet shown", this::isShown);
		dialog().findViewById(R.id.look_close).performClick();
		idle();
		assertClosed();
		assertFalse(list.isShowing());
		assertEquals(LIB, files().file().getPath());
	}

	@Test
	public void afterEditTheKeyBackShowsUsesAgain() throws IOException {
		Dialog list = usesOfNoise();
		RecyclerView rows = list.findViewById(R.id.uses_list);
		frame(list.getWindow().getDecorView());
		rows.scrollToPosition(20);
		frame(list.getWindow().getDecorView());
		row(rows, "noise(1.0)").performClick();
		until("the sheet shown", this::isShown);
		edit();
		until("main open", () -> MAIN.equals(files().file().getPath()));
		assertClosed();
		assertEquals("Back to Uses", links().wayBack());
		listAfter(() -> assertTrue(links().back()));
		assertEquals(LIB, files().file().getPath());
	}

	@Test
	public void aRowInTheSameFileGoesThereAsBefore() throws IOException {
		Dialog list = usesOfNoise();
		RecyclerView rows = list.findViewById(R.id.uses_list);
		frame(list.getWindow().getDecorView());
		row(rows, "float noise").performClick();
		idle();
		assertClosed();
		assertEquals(LINE - 1, line(code()));
		assertEquals(LIB, files().file().getPath());
	}

	@Test
	public void theUsesArrowStaysBehindAStepDeeper() throws IOException {
		Dialog list = usesOfNoise();
		RecyclerView rows = list.findViewById(R.id.uses_list);
		frame(list.getWindow().getDecorView());
		rows.scrollToPosition(1);
		frame(list.getWindow().getDecorView());
		row(rows, "noise(1.0)").performClick();
		until("the sheet shown", this::isShown);
		open("\"lib/noise/noise.glsl\"", "noise.glsl");
		assertEquals("main.frag", ((TextView) back()).getText().toString());
		backKey();
		assertEquals("Uses", ((TextView) back()).getText().toString());
		listAfter(this::backKey);
		assertClosed();
	}

	// On the way back its rows stand at once, where they were, while they
	// are searched for: only what is found counts them, and moves none.
	@Test
	public void usesShowsWhatItListedWhileItSearches() {
		List<WordPlaces.Place> places = new ArrayList<>();
		for (int i = 0; i < 200; ++i) {
			places.add(new WordPlaces.Place("a.frag", i * 9, i, 0, "noise();",
					false));
		}
		UsesSheet.Content content = new UsesSheet.Content("noise", "a.frag",
				List.of(new WordPlaces.Group(WordPlaces.Group.Kind.FILE,
						"a.frag", places)), List.of(), false, true, null, Set.of(), null);
		UsesSheet before = uses();
		before.show(content);
		Dialog dialog = ShadowDialog.getLatestDialog();
		RecyclerView rows = dialog.findViewById(R.id.uses_list);
		frame(dialog.getWindow().getDecorView());
		rows.scrollToPosition(150);
		frame(dialog.getWindow().getDecorView());
		int at = first(rows);
		assertTrue(at > 0);
		UsesSheet.State state = before.state();
		before.close();
		UsesSheet again = uses();
		again.restore(state);
		again.searching("noise");
		dialog = ShadowDialog.getLatestDialog();
		rows = dialog.findViewById(R.id.uses_list);
		frame(dialog.getWindow().getDecorView());
		assertEquals(at, first(rows));
		assertEquals("Searching…", count(dialog));
		again.show(content);
		frame(dialog.getWindow().getDecorView());
		assertEquals(at, first(rows));
		assertEquals("200 places in 1 file", count(dialog));
		again.close();
	}

	private UsesSheet uses() {
		return new UsesSheet(screen.get(), Typeface.MONOSPACE, place -> {
		});
	}

	// The arrow, and the list behind it where it was scrolled to.
	@Test
	public void aTurnKeepsTheArrowToUses() throws IOException {
		Dialog list = usesOfNoise();
		RecyclerView rows = list.findViewById(R.id.uses_list);
		((LinearLayoutManager) rows.getLayoutManager())
				.scrollToPositionWithOffset(150, 0);
		frame(list.getWindow().getDecorView());
		int at = first(rows);
		row(rows, "noise(1.0)").performClick();
		until("the sheet shown", this::isShown);
		for (int i = 0; i < 2; ++i) {
			screen.recreate();
			until("the sheet shown", this::isShown);
			assertEquals("Uses", ((TextView) back()).getText().toString());
		}
		Dialog again = listAfter(this::backKey);
		assertClosed();
		frame(again.getWindow().getDecorView());
		assertEquals(at, first(again.findViewById(R.id.uses_list)));
		assertEquals(LIB, files().file().getPath());
	}

	@Test
	public void afterEditATurnKeepsTheWayBackToUses() throws IOException {
		Dialog list = usesOfNoise();
		RecyclerView rows = list.findViewById(R.id.uses_list);
		rows.scrollToPosition(20);
		frame(list.getWindow().getDecorView());
		row(rows, "noise(1.0)").performClick();
		until("the sheet shown", this::isShown);
		edit();
		until("main open", () -> MAIN.equals(files().file().getPath()));
		for (int i = 0; i < 2; ++i) {
			screen.recreate();
			until("main open", () -> files().file() != null &&
					MAIN.equals(files().file().getPath()));
			assertEquals("Back to Uses", links().wayBack());
		}
		listAfter(() -> assertTrue(links().back()));
		assertEquals(LIB, files().file().getPath());
	}

	@Test
	public void inTheSameFileATurnKeepsTheWayBackToUses()
			throws IOException {
		Dialog list = usesOfNoise();
		RecyclerView rows = list.findViewById(R.id.uses_list);
		frame(list.getWindow().getDecorView());
		row(rows, "float noise").performClick();
		idle();
		screen.recreate();
		idle();
		assertEquals("Back to Uses", links().wayBack());
		listAfter(() -> assertTrue(links().back()));
	}

	// The list of several definitions, open and behind the arrow.
	@Test
	public void aTurnKeepsTheListOfDefinitions() throws IOException {
		chain();
		write(ProjectPath.of("two.frag"), "#include \"lib/noise/deep.glsl\"\n" +
				"#define G(a) g(a)\n" +
				"void main() { gl_FragColor.x = G(1.0) + G(vec2(1.0)); }\n");
		ProjectPath two = ProjectPath.of("two.frag");
		files().open(files().key(), two, false);
		until("two open", () -> two.equals(files().file().getPath()) &&
				code().getDocument() == document(two));
		int at = code().getDocument().text().toString().indexOf("g(a)\n");
		code().requestFocus();
		code().getDocument().select(at, at);
		Dialog before = ShadowDialog.getLatestDialog();
		until("the list", () -> {
			code().dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
					KeyEvent.KEYCODE_F12, 0, 0));
			return ShadowDialog.getLatestDialog() != before;
		});
		Dialog list = listAfter(() -> screen.recreate());
		RecyclerView rows = list.findViewById(R.id.uses_list);
		frame(list.getWindow().getDecorView());
		row(rows, "vec2 v").performClick();
		until("the sheet shown", this::isShown);
		screen.recreate();
		until("the sheet shown", this::isShown);
		assertEquals("Definition",
				((TextView) back()).getText().toString());
		listAfter(this::backKey);
		assertClosed();
	}

	private static String count(Dialog list) {
		return ((TextView) list.findViewById(R.id.uses_count)).getText()
				.toString();
	}

	// The list that shows in another dialog once does was done.
	private static Dialog listAfter(Runnable does) {
		Dialog before = ShadowDialog.getLatestDialog();
		does.run();
		until("the list", () -> {
			Dialog now = ShadowDialog.getLatestDialog();
			RecyclerView rows = now != before && now.isShowing()
					? now.findViewById(R.id.uses_list) : null;
			// Found again, too, and not only what it listed before.
			return rows != null && rows.getAdapter().getItemCount() > 1 &&
					!count(now).equals(now.getContext().getString(
							R.string.uses_searching));
		});
		return ShadowDialog.getLatestDialog();
	}

	// The list of uses of noise, asked in the file that declares it.
	private Dialog usesOfNoise() {
		files().open(files().key(), LIB, false);
		until("lib open", () -> LIB.equals(files().file().getPath()) &&
				code().getDocument() == document(LIB));
		int at = NOISE.indexOf("noise(float");
		code().requestFocus();
		code().getDocument().select(at + 1, at + 1);
		Dialog before = ShadowDialog.getLatestDialog();
		until("Uses", () -> {
			code().dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
					KeyEvent.KEYCODE_F12, 0, KeyEvent.META_SHIFT_ON |
					KeyEvent.META_SHIFT_LEFT_ON));
			return ShadowDialog.getLatestDialog() != before;
		});
		Dialog list = ShadowDialog.getLatestDialog();
		RecyclerView rows = list.findViewById(R.id.uses_list);
		until("the places", () -> rows.getAdapter().getItemCount() > 100);
		return list;
	}

	private static int first(RecyclerView rows) {
		return ((LinearLayoutManager) rows.getLayoutManager())
				.findFirstVisibleItemPosition();
	}

	// Why there is nowhere to go, over the sheet and not behind it.
	@Test
	public void whyThereIsNoDefinitionIsSaidOverTheSheet() throws IOException {
		looked("float t() { return gone(1.0); }\n");
		tap("gone(1.0)");
		define();
		assertTrue(said(), said().contains("gone"));
	}

	@Test
	public void aNameOfTheLanguageIsSaidToBeBuiltIn() throws IOException {
		looked("int v() { return __VERSION__; }\n");
		tap("__VERSION__");
		define();
		assertEquals(screen.get().getString(R.string.definition_builtin,
				"__VERSION__"), said());
	}

	// Two lines alike, and one put above them while the sheet is up.
	@Test
	public void afterTheTextChangedUnderItTheNewOneIsShownFirst()
			throws IOException {
		looked("float aaa(float x) { return x; }\n" +
				"float bbb(float x) { return x; }\n" +
				"float p() { return aaa(1.0); }\n" +
				"float q() { return bbb(1.0); }\n");
		document(LIB).replace(0, 0, Text.of("// new\n"));
		tap("bbb(1.0)");
		dialog().findViewById(R.id.look_definition).performClick();
		idle();
		assertTrue(sheetCode().getDocument().text().toString()
				.startsWith("// new\n"));
		assertEquals(View.GONE, back().getVisibility());
		tap("bbb(1.0)");
		dialog().findViewById(R.id.look_definition).performClick();
		until("the definition", () -> back().getVisibility() == View.VISIBLE);
		assertEquals(lineOf("float bbb"), marked()[0]);
	}

	// Robolectric decodes any bytes on Android 6.
	@Test
	@Config(sdk = 35)
	public void aBrokenImageOffersItsName() throws IOException {
		looked("#pragma se input \"pic.png\"\nuniform sampler2D p;\n");
		write(ProjectPath.of("lib/noise/pic.png"), "not an image");
		tap("pic.png");
		until("offered", () -> strip().getVisibility() == View.VISIBLE);
		assertEquals("pic.png", text(R.id.look_words));
		assertEquals(View.GONE, dialog().findViewById(R.id.look_picture)
				.getVisibility());
	}

	// A screen reader hears the line a step lands on, on and back.
	@Test
	@Config(sdk = 35)
	public void aStepIsHeard() throws IOException {
		chain();
		look();
		AccessibilityManager manager = (AccessibilityManager) screen.get()
				.getSystemService(Context.ACCESSIBILITY_SERVICE);
		Shadows.shadowOf(manager).setEnabled(true);
		Shadows.shadowOf(manager).setTouchExplorationEnabled(true);
		open("\"sub.glsl\"", "sub.glsl");
		assertLanded("#include \"deep.glsl\"");
		back().performClick();
		idle();
		assertLanded("#include \"sub.glsl\"");
	}

	// What the focus on the code reads after a jump, not after a tap.
	private void assertLanded(String line) {
		String said = String.valueOf(AccessibilityNodeInfoCompat.wrap(
				sheetCode().createAccessibilityNodeInfo())
				.getStateDescription());
		assertTrue(said, said.contains(line));
	}

	// The sheet of a lib/noise/noise.glsl that holds text.
	private void looked(String text) throws IOException {
		String before = files().key();
		folder = new File(RuntimeEnvironment.getApplication().getFilesDir(),
				"Looked");
		write(MAIN, "#include \"lib/noise/noise.glsl\"\nvoid main() {}\n");
		write(LIB, text);
		open(before);
		until("noise.glsl read", () -> !project().declared(LIB).isEmpty() ||
				!text.contains("float"));
		loaded(LIB);
		links().look(LIB, 1, 0, null);
		until("the sheet shown", this::isShown);
	}

	private void define() {
		offered(R.id.look_definition);
		dialog().findViewById(R.id.look_definition).performClick();
		until("a message", () -> dialog().findViewById(
				com.google.android.material.R.id.snackbar_text) != null);
	}

	private String said() {
		return text(com.google.android.material.R.id.snackbar_text);
	}

	private static View row(RecyclerView rows, String code) {
		for (int i = 0; i < rows.getChildCount(); ++i) {
			View child = rows.getChildAt(i);
			if (says(child, code)) {
				return child;
			}
		}
		throw new AssertionError("no row says " + code);
	}

	private static boolean says(View view, String code) {
		if (view instanceof TextView text) {
			return text.getText().toString().contains(code);
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				if (says(group.getChildAt(i), code)) {
					return true;
				}
			}
		}
		return false;
	}

	// noise.glsl -> sub.glsl -> deep.glsl -> noise.glsl, each long enough
	// to scroll.
	private void chain() throws IOException {
		String pad = "// pad\n".repeat(100);
		String before = files().key();
		folder = new File(RuntimeEnvironment.getApplication().getFilesDir(),
				"Chain");
		write(MAIN, CODE);
		write(LIB, "// top\n".repeat(50) + "#include \"sub.glsl\"\n" +
				"#define G(a) g(a)\n" +
				"float both() { return G(1.0) + G(vec2(1.0)); }\n" +
				"// noise\n".repeat(146) +
				"float twice(float x) { return x; }\n" +
				"float noise(float x) { return hash(x) + twice(x); }\n" +
				pad + pad);
		write(ProjectPath.of("lib/noise/sub.glsl"),
				"#include \"deep.glsl\"\n" + pad +
						"float hash(float x) { return deep(x); }\n" + pad);
		write(ProjectPath.of("lib/noise/deep.glsl"), pad +
				"float g(float x) { return x; }\n" +
				"float g(vec2 v) { return v.x; }\n" +
						"float deep(float x) { return x; }\n" + pad);
		open(before);
		until("sub.glsl read", () -> !project().declared(
				ProjectPath.of("lib/noise/sub.glsl")).isEmpty());
		loaded(LIB);
	}

	// As a tap does, on what is written where text is.
	private void tap(String text) {
		int at = sheetCode().getDocument().text().toString().indexOf(text);
		assertTrue(text, at >= 0);
		tapAt(at + 1);
	}

	private void tapAt(int offset) {
		sheetCode().getDocument().select(offset, offset);
		sheetCode().performClick();
		idle();
	}

	private void open(String path, String name) {
		openScrolled(path, name, -1);
	}

	// The user scrolls to y after the tap; returns where the file was left.
	private int[] openScrolled(String path, String name, int y) {
		tap(path);
		offered(R.id.look_open);
		frame(dialog().getWindow().getDecorView());
		if (y >= 0) {
			sheetCode().scrollTo(0, y);
		}
		int[] left = sheetCode().scroll();
		dialog().findViewById(R.id.look_open).performClick();
		until(name + " shown", () -> name.equals(text(R.id.look_name)));
		return left;
	}

	private void offered(int action) {
		View button = dialog().findViewById(action);
		until("offered", () -> strip().getVisibility() == View.VISIBLE &&
				button.getVisibility() == View.VISIBLE);
	}

	private void backKey() {
		for (int action : new int[]{KeyEvent.ACTION_DOWN,
				KeyEvent.ACTION_UP}) {
			dialog().dispatchKeyEvent(new KeyEvent(action,
					KeyEvent.KEYCODE_BACK));
		}
		idle();
	}

	private View back() {
		return dialog().findViewById(R.id.look_back);
	}

	private View strip() {
		return dialog().findViewById(R.id.look_strip);
	}

	private int[] marked() {
		return ReflectionHelpers.getField(sheetCode(), "markedLines");
	}

	private int lineOf(String text) {
		return lineOfMain(sheetCode(), text);
	}

	private static int lineOfMain(CodeView code, String text) {
		Text all = code.getDocument().text();
		return all.lineOf(all.toString().indexOf(text));
	}

	private void assertDrags(int dx, int dy) {
		look();
		View root = dialog().getWindow().getDecorView();
		frame(root);
		View code = sheetCode();
		int[] at = new int[2];
		code.getLocationInWindow(at);
		drag(root, at[0] + 200, at[1] + 100, dx, dy);
		lift(root);
		int[] now = new int[2];
		code.getLocationInWindow(now);
		assertEquals(at[0], now[0]);
		assertEquals(at[1], now[1]);
		assertTrue(isShown());
		View folderLine = dialog().findViewById(R.id.look_folder);
		folderLine.getLocationInWindow(at);
		drag(root, at[0] + 20, at[1] + 5, dx, dy);
		code.getLocationInWindow(now);
		folderLine.getLocationInWindow(now);
		assertTrue(now[0] - at[0] + now[1] - at[1] > 100);
		lift(root);
	}

	// A finger left down would keep the screen in memory after its test.
	private static void lift(View root) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now,
				MotionEvent.ACTION_CANCEL, 0, 0, 0);
		root.dispatchTouchEvent(event);
		event.recycle();
	}

	private static void drag(View root, int x, int y, int dx, int dy) {
		long down = SystemClock.uptimeMillis();
		for (int i = 0; i <= 10; ++i) {
			MotionEvent event = MotionEvent.obtain(down, down + i * 10L,
					i == 0 ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_MOVE,
					x + dx * i * 30, y + dy * i * 30, 0);
			root.dispatchTouchEvent(event);
			event.recycle();
		}
	}

	private void look() {
		links().look(LIB, LINE, COLUMN, null);
		until("the sheet shown", this::isShown);
	}

	private void edit() {
		dialog().findViewById(R.id.look_edit).performClick();
	}

	private LookSheet sheet() {
		return field(library(), "look");
	}

	private Dialog dialog() {
		assertNotNull(sheet());
		return field(sheet(), "dialog");
	}

	private boolean isShown() {
		return sheet() != null && dialog().isShowing();
	}

	private void assertClosed() {
		assertNull(sheet());
	}

	private CodeView sheetCode() {
		return dialog().findViewById(R.id.look_code);
	}

	private Object mark() {
		return ((TextView) dialog().findViewById(R.id.look_name))
				.getCompoundDrawablesRelative()[2];
	}

	private String text(int id) {
		return ((TextView) dialog().findViewById(id)).getText().toString();
	}

	private static int line(CodeView code) {
		Document document = code.getDocument();
		return document.text().lineOf(document.selection().head());
	}

	private boolean says(String part) {
		TextView message = screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text);
		return message != null && message.getText().toString()
				.contains(part);
	}

	// Until path is in memory.
	private void loaded(ProjectPath path) {
		boolean[] done = {false};
		links().load(List.of(path), problem -> done[0] = true);
		until("the files loaded", () -> done[0]);
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private void keyboard(int height) {
		RoomBehindSheetTest.Keyboard.open = height > 0;
		// Robolectric's own, which know no keyboard, do not reach the screen.
		screen.get().findViewById(android.R.id.content)
				.setOnApplyWindowInsetsListener(
						(v, insets) -> insets.consumeSystemWindowInsets());
		screen.get().findViewById(R.id.main_layout)
				.dispatchApplyWindowInsets(RoomBehindSheetTest.insets(height));
		frame(screen.get().getWindow().getDecorView());
	}

	private static void frame(View root) {
		var metrics = root.getResources().getDisplayMetrics();
		root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,
						View.MeasureSpec.EXACTLY));
		root.layout(0, 0, metrics.widthPixels, metrics.heightPixels);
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

	private ProjectLinks links() {
		return field(library(), "links");
	}

	private OpenProject project() {
		return files().file().getProject();
	}

	private Document document(ProjectPath path) {
		return project().document(path);
	}

	private EditorFragment editor() {
		return field(screen.get(), "editorFragment");
	}

	private CodeView code() {
		return editor().findableCode();
	}

	private void write(ProjectPath path, String text) throws IOException {
		File file = new File(folder, path.toString());
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}
}
