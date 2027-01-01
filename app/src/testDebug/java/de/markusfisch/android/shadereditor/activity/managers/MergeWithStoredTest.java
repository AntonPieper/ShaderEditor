package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.view.Menu;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

import androidx.appcompat.widget.PopupMenu;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.PassesSheet;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h640dp-xhdpi")
public class MergeWithStoredTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File stored;
	private String code;
	private String mine;

	@Before
	public void changeBoth() throws IOException {
		screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		stored = new File(folder, file().getPath().toString());
		ask();
	}

	private void ask() throws IOException {
		code = document().text().toString();
		document().replace(0, 0, Text.of("// mine\n"));
		mine = document().text().toString();
		write("// theirs\n" + code);
		look();
		Screens.until("the bar", () -> shown(R.id.conflict_bar));
	}

	@Test
	public void theBarOffersItAndSaveEndsIt() throws IOException {
		assertTrue(shown(R.id.conflict_merge));
		assertTrue(shown(R.id.conflict_reload));
		assertTrue(shown(R.id.conflict_keep));
		assertFalse(shown(R.id.conflict_copy));
		merge();
		assertFalse(shown(R.id.conflict_bar));
		assertEquals("Conflict 1 of 1", text(R.id.merge_bar_state));
		assertEquals("Yours", text(R.id.merge_bar_yours));
		assertEquals("File", text(R.id.merge_bar_theirs));
		assertEquals("Both", text(R.id.merge_bar_both));
		// Nothing is written, also not on leaving.
		file().save(false);
		settle();
		assertEquals("// theirs\n" + code, read());

		click(R.id.merge_bar_both);
		assertEquals("No conflicts left", text(R.id.merge_bar_state));
		assertEquals("Save", text(R.id.merge_bar_next));
		assertFalse(shown(R.id.merge_bar_more));
		click(R.id.merge_bar_next);
		Screens.until("it is saved", () -> !shown(R.id.merge_bar));
		assertEquals(mine.replace(code, "// theirs\n" + code), read());
	}

	// Merge stands above the code, beside what lies over it.
	@Test
	public void mergedUnderThePassesSheetTheConflictIsSeen() {
		passes().toggle();
		settle();
		assertTrue(passes().isOpen());
		merge();
		assertFalse(passes().isOpen());
		assertBarIsReached();
	}

	@Test
	public void mergedUnderAdjustTheConflictIsSeen() {
		adjust();
		merge();
		assertFalse(shown(R.id.control_panel));
		assertBarIsReached();
	}

	// The tap is heard only after the finger is up, and the shader may have
	// lost its controls by then. The panel opened empty: nothing closed it,
	// and the code and the bar stayed away.
	@Test
	public void aTapOnAdjustThatComesTooLateHidesNoConflict() {
		awaitAdjust();
		document().replace(0, document().text().length(),
				Text.of("void main() {}\n"));
		Screens.untilOnClock("nothing to adjust", () -> !offersAdjust());
		click(R.id.bar_adjust);
		assertFalse(shown(R.id.control_panel));
		assertTrue(code().isShown());
		merge();
		assertBarIsReached();
	}

	// Both take the place at the foot, so the bar waits until they close.
	@Test
	public void theBarGoesForThePassesSheetAndForAdjustAndComesBack() {
		// The text with both in it does not build.
		awaitAdjust();
		merge();
		String merged = document().text().toString();
		passes().toggle();
		settle();
		assertFalse(view(R.id.merge_bar).isShown());
		passes().toggle();
		settle();
		assertBarIsReached();
		adjust();
		assertFalse(view(R.id.merge_bar).isShown());
		ReflectionHelpers.callInstanceMethod(library(), "closeAdjust");
		settle();
		assertBarIsReached();
		assertEquals(merged, document().text().toString());
	}

	private void assertBarIsReached() {
		Screens.until("the bar is back", () ->
				view(R.id.merge_bar).isShown() && code().isShown());
		assertEquals("Conflict 1 of 1", text(R.id.merge_bar_state));
		assertTrue(view(R.id.merge_bar_yours).isShown());
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private PassesSheet passes() {
		return ReflectionHelpers.getField(library(), "passes");
	}

	private boolean offersAdjust() {
		return view(R.id.bar_adjust).getVisibility() == View.VISIBLE;
	}

	// A build says what there is to adjust. Typing may have ended the first,
	// and the next waits for the clock.
	private void awaitAdjust() {
		Screens.untilOnClock("Adjust is offered", this::offersAdjust);
	}

	private void adjust() {
		awaitAdjust();
		click(R.id.bar_adjust);
		assertTrue(shown(R.id.control_panel));
	}

	@Test
	public void undoLeadsToTheTypedTextAndAsksAgain() throws IOException {
		merge();
		String merged = document().text().toString();
		Menu menu = menu();
		assertEquals("Rest of the file: Yours",
				menu.getItem(0).getTitle().toString());
		document().undo();
		settle();
		assertEquals(mine, document().text().toString());
		assertFalse(shown(R.id.merge_bar));
		assertTrue(shown(R.id.conflict_bar));
		assertFalse(document().canUndo());
		file().save(false);
		settle();
		assertEquals("// theirs\n" + code, read());
		document().redo();
		settle();
		assertEquals(merged, document().text().toString());
		assertTrue(shown(R.id.merge_bar));
		assertFalse(shown(R.id.conflict_bar));
	}

	@Test
	public void whatOnlyTheFileChangedIsTakenAndSaid() throws IOException {
		write(code + "// theirs\n");
		look();
		click(R.id.conflict_merge);
		Screens.until("it is merged", () -> !shown(R.id.conflict_bar));
		settle();
		assertEquals(mine + "// theirs\n", document().text().toString());
		assertFalse(view(R.id.merge_bar) != null && shown(R.id.merge_bar));
		assertEquals("Merged. 1 place taken from the file",
				message());
		assertEquals(code + "// theirs\n", read());
		document().undo();
		settle();
		assertEquals(mine, document().text().toString());
		assertTrue(shown(R.id.conflict_bar));
	}

	@Test
	public void besideAClashItSaysWhatItTook() throws IOException {
		write("// theirs\n" + code + "// more\n");
		look();
		merge();
		// A message would lie over the bar.
		assertNull(view(com.google.android.material.R.id.snackbar_text));
		assertEquals("Conflict 1 of 1", text(R.id.merge_bar_state));
		click(R.id.merge_bar_yours);
		assertEquals("No conflicts left · 1 place taken from the file",
				text(R.id.merge_bar_state));
		assertEquals(mine + "// more\n", document().text().toString());
	}

	@Test
	public void undoneItIsSaidByTheButtonThatIsLeft() {
		touch();
		merge();
		click(R.id.merge_bar_theirs);
		View undo = view(R.id.merge_bar_undo);
		assertTrue(undo.isShown());
		undo.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
		click(R.id.merge_bar_undo);
		assertFalse(undo.isShown());
		View yours = view(R.id.merge_bar_yours);
		String said = yours.getContentDescription().toString();
		assertTrue(said, said.startsWith("Undone: "));
		assertTrue(said, said.endsWith(". Conflict 1 of 1. Keep: Yours"));
		assertTrue(yours.isAccessibilityFocused());
		yours.performAccessibilityAction(AccessibilityNodeInfo
				.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null);
		assertEquals("Keep: Yours", yours.getContentDescription());
	}

	@Test
	public void whatReloadAndKeepDidIsSaidOnceTheCodeIsHeard()
			throws IOException {
		touch();
		for (int id : new int[]{R.id.conflict_reload, R.id.conflict_keep}) {
			view(id).performAccessibilityAction(AccessibilityNodeInfo
					.ACTION_ACCESSIBILITY_FOCUS, null);
			click(id);
			Screens.until("it is done", () -> !shown(R.id.conflict_bar));
			settle();
			List<String> heard = new ArrayList<>();
			for (AccessibilityEvent event : shadowOf(manager())
					.getSentAccessibilityEvents()) {
				int type = event.getEventType();
				if (type == AccessibilityEvent.TYPE_ANNOUNCEMENT) {
					heard.add(event.getText().toString());
				} else if (type == AccessibilityEvent
						.TYPE_VIEW_ACCESSIBILITY_FOCUSED) {
					heard.add("focus");
				}
			}
			int last = heard.size() - 1;
			assertEquals(heard.toString(), "[" +
					(id == R.id.conflict_reload ? "Reloaded "
							: "Kept your edits to ") + file().getTitle() + "]",
					heard.get(last));
			assertEquals(heard.toString(), "focus", heard.get(last - 1));
			// On 23 the flag of a view with rendered comments does not tell.
			assertSame(code(), ReflectionHelpers.callInstanceMethod(
					screen.get().getWindow().getDecorView().getParent(),
					"getAccessibilityFocusedHost"));
			if (id == R.id.conflict_reload) {
				ask();
			}
		}
	}

	@Test
	public void aDamagedMarkIsNamedAndNotSaved() throws IOException {
		merge();
		String text = document().text().toString();
		int end = text.indexOf('\n', text.indexOf(">>>>>>> "));
		document().replace(end - 1, end, Text.EMPTY);
		settle();
		assertEquals("A conflict mark is left in line 1",
				text(R.id.merge_bar_state));
		assertEquals("Go there", text(R.id.merge_bar_next));
		file().save(false);
		settle();
		assertEquals("// theirs\n" + code, read());
	}

	// The menu's button goes with the last conflict.
	@Test
	public void whatTheMenuKeptIsSaidByTheButtonThatIsLeft() {
		touch();
		merge();
		Menu menu = menu();
		menu.performIdentifierAction(menu.getItem(0).getItemId(), 0);
		settle();
		assertFalse(shown(R.id.merge_bar_more));
		assertEquals("Kept: Yours. No conflicts left. Save",
				view(R.id.merge_bar_next).getContentDescription());
		assertTrue(view(R.id.merge_bar_next).isAccessibilityFocused());
	}

	// As those of Git's merge, which may be there before this one goes.
	@Test
	public void theBandsOfAnotherMergeStay() {
		merge();
		CodeView.Bands other = ReflectionHelpers.createNullProxy(
				CodeView.Bands.class);
		code().setBands(other);
		click(R.id.merge_bar_yours);
		click(R.id.merge_bar_next);
		Screens.until("it is saved", () -> !shown(R.id.merge_bar));
		assertSame(other, ReflectionHelpers.getField(code(), "bands"));
	}

	@Test
	public void whatCannotBeMergedIsToldAndTheBarStays() throws IOException {
		document().replace(0, 0, Text.of("=======\n"));
		mine = document().text().toString();
		click(R.id.conflict_merge);
		Screens.until("it is told", () -> {
			TextView told = screen.get().findViewById(
					com.google.android.material.R.id.snackbar_text);
			return told != null && told.getText().toString().contains(
					"cannot be merged here");
		});
		assertTrue(shown(R.id.conflict_merge));
		assertTrue(view(R.id.conflict_merge).isEnabled());
		assertEquals(mine, document().text().toString());
	}

	@Test
	public void aTurnGoesOnWithIt() {
		merge();
		screen.recreate();
		Screens.until("the merge", () -> view(R.id.merge_bar) != null &&
				shown(R.id.merge_bar));
		assertTrue(document().text().toString().contains("<<<<<<< yours"));
	}

	// Whichever comes first, the merge or the new screen.
	@Test
	public void turnedMeanwhileItStillGoesToTheFirstConflict()
			throws IOException {
		for (boolean early : new boolean[]{true, false}) {
			CountDownLatch latch = new CountDownLatch(1);
			ExecutorService storage = ReflectionHelpers.getStaticField(
					Projects.class, "QUEUE");
			storage.execute(() -> {
				try {
					latch.await();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			});
			document().select(document().text().length(),
					document().text().length());
			view(R.id.conflict_merge).performClick();
			if (early) {
				latch.countDown();
			}
			screen.recreate();
			settle();
			latch.countDown();
			Screens.until("the merge", () -> view(R.id.merge_bar) != null &&
					shown(R.id.merge_bar));
			settle();
			assertEquals("Conflict 1 of 1", text(R.id.merge_bar_state));
			assertTrue(shown(R.id.merge_bar_yours));
			// Only once: another turn leaves the caret where it is.
			int end = document().text().length();
			document().select(end, end);
			screen.recreate();
			Screens.until("the merge", () -> view(R.id.merge_bar) != null &&
					shown(R.id.merge_bar));
			settle();
			assertEquals(end, document().selection().head());
			click(R.id.merge_bar_next);
			click(R.id.merge_bar_yours);
			click(R.id.merge_bar_next);
			Screens.until("it is saved", () -> !shown(R.id.merge_bar));
			if (early) {
				document().replace(0, document().text().length(),
						Text.of(code));
				file().save(true);
				// Else it takes along what is typed next.
				Screens.until("it is saved", () -> !file().isModified());
				ask();
			}
		}
	}

	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	@Test
	@Config(shadows = Keyboard.class)
	public void whileOneTypesALineSaysThatNothingIsSaved() {
		try {
			assertFalse(shown(R.id.conflict_line));
			// Room for the code: the bar stays.
			keyboard(true, 640);
			assertTrue(shown(R.id.conflict_bar));
			assertFalse(shown(R.id.conflict_line));
			keyboard(true, 180);
			assertFalse(shown(R.id.conflict_bar));
			assertTrue(shown(R.id.conflict_line));
			assertTrue(text(R.id.conflict_line_text).startsWith(
					"Not saved: The stored "));
			assertTrue(code().getHeight() >= code().getLineHeight());
			// Laid out again it is the same.
			keyboard(true, 180);
			assertTrue(shown(R.id.conflict_line));
			keyboard(false, 640);
			assertTrue(shown(R.id.conflict_bar));
			assertFalse(shown(R.id.conflict_line));
			keyboard(true, 180);
			file().resolve(file().outside(), OpenProject.Choice.KEEP, null);
			Screens.until("it is saved", () -> file().outside() == null);
			settle();
			keyboard(true, 180);
			assertFalse(shown(R.id.conflict_line));
		} finally {
			Keyboard.open = false;
		}
	}

	// height: what it leaves of the screen, in dp.
	private void keyboard(boolean open, int height) {
		Keyboard.open = open;
		View root = screen.get().getWindow().getDecorView();
		float density = root.getResources().getDisplayMetrics().density;
		view(R.id.main_layout).requestLayout();
		root.measure(View.MeasureSpec.makeMeasureSpec(
						Math.round(360 * density), View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(
						Math.round(height * density),
						View.MeasureSpec.EXACTLY));
		root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());
	}

	@Test
	public void changedOnceMoreBothBarsAsk() throws IOException {
		merge();
		write("// newer\n" + code);
		look();
		Screens.until("the bar", () -> shown(R.id.conflict_bar));
		assertTrue(shown(R.id.merge_bar));
		click(R.id.conflict_merge);
		Screens.until("the newer", () -> document().text().toString()
				.contains("// newer"));
		settle();
		assertFalse(document().text().toString().contains("// theirs"));
		assertEquals("Conflict 1 of 1", text(R.id.merge_bar_state));
		// Once more, and Undo: no bar takes the marks of either for damaged.
		write("// third\n" + code);
		look();
		document().undo();
		settle();
		assertTrue(shown(R.id.conflict_bar));
		assertEquals("Conflict 1 of 1", text(R.id.merge_bar_state));
		// Undo led over the newer merge to the marks of the first: its side
		// of the file is the first one's.
		click(R.id.merge_bar_theirs);
		assertEquals("// theirs\n" + code, document().text().toString());
		assertEquals("// third\n" + code, read());
	}

	@Test
	public void theBarSaysThatALargeOneTakesAWhile() {
		ProjectFileManager files = files();
		ReflectionHelpers.setField(files, "merging", file());
		ReflectionHelpers.callInstanceMethod(files, "showOutside");
		assertFalse(view(R.id.conflict_keep).isEnabled());
		assertTrue(text(R.id.conflict_text).contains("unsaved text here"));
		ReflectionHelpers.setField(files, "mergesLong", true);
		ReflectionHelpers.callInstanceMethod(files, "showOutside");
		assertTrue(text(R.id.conflict_text).endsWith("is being merged…"));
		assertFalse(view(R.id.conflict_merge).isEnabled());
		assertFalse(view(R.id.conflict_keep).isEnabled());
		ReflectionHelpers.setField(files, "merging", null);
		ReflectionHelpers.callInstanceMethod(files, "showOutside");
		assertTrue(view(R.id.conflict_keep).isEnabled());
	}

	@Test
	public void inTheKeyboardsBatchTheBarStays() throws IOException {
		InputConnection input = code().onCreateInputConnection(
				new EditorInfo());
		assertTrue(input.beginBatchEdit());
		click(R.id.conflict_merge);
		Screens.until("it is over", () -> view(R.id.conflict_merge)
				.isEnabled());
		assertTrue(input.commitText("X", 1));
		input.endBatchEdit();
		settle();
		assertFalse(document().text().toString().contains("<<<<<<<"));
		assertTrue(input.performContextMenuAction(android.R.id.undo));
		assertEquals(mine, document().text().toString());
		assertTrue(shown(R.id.conflict_bar));
		file().save(false);
		settle();
		assertEquals("// theirs\n" + code, read());
	}

	// What the keyboard writes next takes no line of either side.
	@Test
	public void aWordBeingComposedEndsAtTheMerge() {
		InputConnection input = code().onCreateInputConnection(
				new EditorInfo());
		assertTrue(input.setSelection(7, 7));
		assertTrue(input.setComposingRegion(3, 7));
		assertTrue(input.setComposingText("mined", 1));
		settle();
		merge();
		String merged = document().text().toString();
		assertTrue(merged, merged.contains("\n// mined\n"));
		assertTrue(merged, merged.contains("\n// theirs\n"));
		assertTrue(input.setComposingText("X", 1));
		assertTrue(input.finishComposingText());
		settle();
		String typed = document().text().toString();
		assertTrue(typed, typed.contains("X"));
		assertTrue(typed, typed.contains("// mined\n"));
		assertTrue(typed, typed.contains("// theirs\n"));
		while (!document().text().toString().equals(merged)) {
			assertTrue(document().canUndo());
			document().undo();
		}
	}

	@Test
	public void undoneWhileItIsSavedTheBarStays() throws IOException {
		merge();
		click(R.id.merge_bar_both);
		String chosen = document().text().toString();
		view(R.id.merge_bar_next).performClick();
		document().undo();
		look();
		settle();
		assertEquals(chosen, read());
		assertTrue(document().text().toString().contains("<<<<<<<"));
		assertTrue(shown(R.id.merge_bar));
		assertEquals("Conflict 1 of 1", text(R.id.merge_bar_state));
	}

	private AccessibilityManager manager() {
		return (AccessibilityManager) screen.get().getSystemService(
				Context.ACCESSIBILITY_SERVICE);
	}

	private void touch() {
		View root = screen.get().getWindow().getDecorView();
		if (root.getWindowVisibility() != View.VISIBLE) {
			// Robolectric has the window of 23 as gone, and Android takes a
			// screen reader's focus from such a one with every layout.
			ReflectionHelpers.setField(ReflectionHelpers.<Object>getField(root,
					"mAttachInfo"), "mWindowVisibility", View.VISIBLE);
			assertEquals(View.VISIBLE, root.getWindowVisibility());
		}
		shadowOf(manager()).setEnabled(true);
		shadowOf(manager()).setTouchExplorationEnabled(true);
		screen.windowFocusChanged(true);
	}

	private String message() {
		return text(com.google.android.material.R.id.snackbar_text);
	}

	private Menu menu() {
		Deciding deciding = ReflectionHelpers.getField(
				ReflectionHelpers.getField(files(), "merge"), "deciding");
		Menu menu = new PopupMenu(screen.get(), code()).getMenu();
		deciding.fill(menu);
		return menu;
	}

	private void merge() {
		click(R.id.conflict_merge);
		Screens.until("the merge", () -> view(R.id.merge_bar) != null &&
				shown(R.id.merge_bar));
		settle();
	}

	// As on coming back to the app.
	private void look() {
		boolean[] done = {false};
		OpenProject project = file().getProject();
		project.refresh(read -> done[0] = true);
		Screens.until("storage is looked at", () -> done[0]);
	}

	private void click(int id) {
		view(id).performClick();
		settle();
	}

	private static void settle() {
		ShadowLooper.idleMainLooper();
	}

	private View view(int id) {
		return screen.get().findViewById(id);
	}

	private boolean shown(int id) {
		View view = view(id);
		return view != null && view.isShown();
	}

	private String text(int id) {
		return ((TextView) view(id)).getText().toString();
	}

	private ProjectFileManager files() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "screen"), "files");
	}

	private ProjectFile file() {
		return files().file();
	}

	private Document document() {
		return code().getDocument();
	}

	private CodeView code() {
		return screen.get().findViewById(R.id.code_view);
	}

	private String read() throws IOException {
		return new String(Files.readAllBytes(stored.toPath()),
				StandardCharsets.UTF_8);
	}

	private void write(String text) throws IOException {
		Files.write(stored.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}
}
