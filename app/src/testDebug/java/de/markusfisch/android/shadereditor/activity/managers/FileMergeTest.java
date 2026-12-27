package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.Menu;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ConflictWords;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;

// A merge without Git, on the Android that has none.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, qualifiers = "w360dp-h640dp-xhdpi")
public class FileMergeTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private OpenProject project;
	private ProjectPath path;
	private Deciding deciding;
	private final List<String> done = new ArrayList<>();

	private final class Update implements FileMerge {
		@NonNull
		@Override
		public Side yours() {
			return new Side("Yours", R.drawable.ic_undo, "", false);
		}

		@NonNull
		@Override
		public Side theirs() {
			return new Side("Version 4", R.drawable.ic_undo, "", false);
		}

		@NonNull
		@Override
		public Texts texts() {
			return () -> new ConflictWords("a = 1; b = 1;\n",
					"a = 2; b = 1;\n", "a = 1; b = 2;\n");
		}

		@NonNull
		@Override
		public String name() {
			return "4";
		}

		@Override
		public boolean isSettled() {
			return false;
		}

		@NonNull
		@Override
		public String onwards() {
			return "On to the update";
		}

		@Override
		public void goOn() {
			done.add("on");
		}

		@Override
		public void settle() {
			done.add("settle");
		}

		@Override
		public void showFiles() {
			done.add("files");
		}

		@Override
		public void bringBack() {
			deciding.put(marked("a = 2; b = 1;\n", "a = 1; b = 2;\n"));
			deciding.showFirst();
		}
	}

	@Before
	public void open() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		LibraryScreen library = ReflectionHelpers.getField(screen.get(),
				"screen");
		ProjectFileManager files = ReflectionHelpers.getField(library,
				"files");
		path = files.file().getPath();
		ProjectHolds holds = ReflectionHelpers.getField(files, "holds");
		holds.projects().look(files.key(),
				opened -> project = opened.project());
		Screens.until("the project", () -> project != null);
		deciding = new Deciding(screen.get(), new Deciding.Host() {
			@Override
			public void edit(@NonNull ProjectPath path) {
			}

			@Override
			public CodeView code() {
				return FileMergeTest.this.code();
			}

			@Override
			public boolean isCodeCovered() {
				return false;
			}
		}, work -> work.accept(project));
	}

	private static String marked(String ours, String theirs) {
		return "<<<<<<< yours\n" + ours + "=======\n" + theirs +
				">>>>>>> 4\n";
	}

	private void show(String text) {
		document().replace(0, document().text().length(), Text.of(text));
		deciding.edit(path);
		if (deciding.setShown(path, false)) {
			deciding.show(new Update());
		}
		layout();
	}

	@Test
	public void itsWordsAreSaidAndItsEndIsCalledOnceSaved() {
		show("x\n" + marked("a = 2; b = 1;\n", "a = 1; b = 2;\n"));
		assertEquals("Conflict 1 of 1", text(R.id.merge_bar_state));
		assertEquals("Yours", text(R.id.merge_bar_yours));
		assertEquals("Version 4", text(R.id.merge_bar_theirs));
		Screens.until("Combine", () -> "Combine".equals(
				text(R.id.merge_bar_both)));
		view(R.id.merge_bar_both).performClick();
		assertEquals("x\na = 2; b = 2;\n", document().text().toString());
		assertEquals("On to the update", text(R.id.merge_bar_next));
		view(R.id.merge_bar_next).performClick();
		Screens.until("it goes on", () -> !done.isEmpty());
		assertEquals(Arrays.asList("on"), done);
		assertTrue(project.unsaved().isEmpty());
	}

	// Android tells that the focus left in one way up to some version, and in
	// another since.
	@Test
	@Config(sdk = {23, 35})
	public void whatWasKeptIsGoneOnceTheFocusOfAScreenReaderLeaves() {
		AccessibilityManager manager = (AccessibilityManager) screen.get()
				.getSystemService(Context.ACCESSIBILITY_SERVICE);
		shadowOf(manager).setEnabled(true);
		shadowOf(manager).setTouchExplorationEnabled(true);
		show(marked("a\n", "b\n") + "x\n" + marked("c\n", "d\n"));
		focus(R.id.merge_bar_yours);
		view(R.id.merge_bar_yours).performClick();
		Screens.until("the focus goes on", () ->
				view(R.id.merge_bar_next).isAccessibilityFocused());
		assertEquals("Kept: Yours. 1 more conflict. Next conflict",
				view(R.id.merge_bar_next).getContentDescription());
		focus(R.id.merge_bar_more);
		assertNull(view(R.id.merge_bar_next).getContentDescription());

		Menu menu = new PopupMenu(screen.get(), code()).getMenu();
		deciding.fill(menu);
		focus(R.id.merge_bar_undo);
		menu.performIdentifierAction(menu.getItem(0).getItemId(), 0);
		focus(R.id.merge_bar_more);
		assertEquals("Kept: Yours. No conflicts left. More options",
				view(R.id.merge_bar_more).getContentDescription());
		focus(R.id.merge_bar_next);
		assertEquals("More options",
				view(R.id.merge_bar_more).getContentDescription());
	}

	// While the menu closes, a screen reader may go to the code by itself:
	// its focus is asked for once the window has its own back.
	@Test
	@Config(sdk = {23, 35})
	public void afterTheMenuTheFocusComesToItsButton() {
		AccessibilityManager manager = (AccessibilityManager) screen.get()
				.getSystemService(Context.ACCESSIBILITY_SERVICE);
		shadowOf(manager).setEnabled(true);
		shadowOf(manager).setTouchExplorationEnabled(true);
		screen.windowFocusChanged(true);
		show(marked("a\n", "b\n") + "x\n" + marked("c\n", "d\n"));
		view(R.id.merge_bar_more).performClick();
		PopupWindow popup = shadowOf((Application) screen.get()
				.getApplicationContext()).getLatestPopupWindow();
		assertTrue(popup.isShowing());
		screen.windowFocusChanged(false);
		ListView entries = (ListView) popup.getContentView();
		entries.performItemClick(null, 0, 0);
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(popup.isShowing());
		assertFalse("too early, the screen reader goes elsewhere",
				view(R.id.merge_bar_more).isAccessibilityFocused());
		code().performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
		screen.windowFocusChanged(true);
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(view(R.id.merge_bar_more).isAccessibilityFocused());
		assertEquals("Kept: Yours. No conflicts left. More options",
				view(R.id.merge_bar_more).getContentDescription());
	}

	// As a screen reader moves its own.
	private void focus(int id) {
		assertTrue(view(id).performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
	}

	@Test
	public void aMarkThatIsLeftIsNamedWithoutGit() {
		show("x\n=======\n>>>>>>> 4\n");
		assertEquals("A conflict mark is left in line 3",
				text(R.id.merge_bar_state));
	}

	@Test
	public void aJumpShowsTheWholeConflictWhereItFits() {
		// More lines than a third of the way down leaves room for.
		show(marked("a\n", "b\n"));
		int lines = code().getHeight() / code().getLineHeight() / 2 - 3;
		show(lines(60) + marked(lines(lines), lines(lines)) + lines(60));
		int start = 60;
		int end = start + 2 * lines + 2;
		assertSeen(start - 1, end);
		// Taller than the view, from its first line on.
		show(lines(60) + marked(lines(60), lines(60)) + lines(60));
		assertEquals(0, top(60), 2);
	}

	private void assertSeen(int first, int last) {
		assertTrue(first + " at " + top(first), top(first) >= 0);
		assertTrue(last + " at " + top(last), top(last + 1) <=
				code().getHeight());
	}

	private float top(int line) {
		return ReflectionHelpers.<Float>callInstanceMethod(code(), "lineTop",
				ReflectionHelpers.ClassParameter.from(int.class, line)) -
				code().getScrollY();
	}

	private static String lines(int count) {
		StringBuilder lines = new StringBuilder();
		for (int i = 0; i < count; ++i) {
			lines.append("float f").append(i).append(";\n");
		}
		return lines.toString();
	}

	private void layout() {
		view(R.id.merge_bar).requestLayout();
		Screens.until("it is laid out", () ->
				!view(R.id.merge_bar).isLayoutRequested());
	}

	private View view(int id) {
		return screen.get().findViewById(id);
	}

	private String text(int id) {
		return ((TextView) view(id)).getText().toString();
	}

	private CodeView code() {
		return screen.get().findViewById(R.id.code_view);
	}

	private Document document() {
		return code().getDocument();
	}
}
