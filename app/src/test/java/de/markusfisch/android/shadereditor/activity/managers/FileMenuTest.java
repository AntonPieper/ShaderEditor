package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ListAdapter;
import android.widget.TextView;

import androidx.appcompat.widget.ListPopupWindow;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

// A file held in the row of files, or the open one tapped, on the real screen.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h640dp")
public class FileMenuTest extends DrawerOnScreen {
	private static final String TEXT = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";

	// Pond is open with its main shader, wide.frag, which runs.
	private void pond() throws IOException {
		start();
		file("Water/Pond/shader-project.json",
				"{\"entry\": \"wide.frag\"}", 3);
		file("Water/Pond/wide.frag", TEXT, 3);
		file("Water/Pond/waves.frag", TEXT, 2);
		enter("Water");
		shown("Pond").performClick();
		work();
		read();
	}

	// Its functions are known.
	private CodeView read() {
		CodeView code = screen.findViewById(R.id.code_view);
		Screens.untilOnClock("it is read", () -> code.foldsAll() != 0);
		return code;
	}

	private Object extraKeys() {
		return ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "extraKeysManager");
	}

	private FileRow fileRow() {
		return ReflectionHelpers.getField(extraKeys(), "files");
	}

	private View tab(String name) {
		List<FileRow.Entry> entries = ReflectionHelpers.getField(fileRow(),
				"entries");
		RecyclerView list = ReflectionHelpers.getField(fileRow(), "list");
		for (int i = 0; i < entries.size(); ++i) {
			if (entries.get(i).name().equals(name)) {
				list.scrollToPosition(i);
				work();
				RecyclerView.ViewHolder holder =
						list.findViewHolderForAdapterPosition(i);
				assertNotNull(holder);
				return holder.itemView;
			}
		}
		throw new AssertionError(name + " is not in the row: " + entries);
	}

	private ListPopupWindow menu() {
		return ReflectionHelpers.getField(fileRow(), "menu");
	}

	private List<Act> acts() {
		ListAdapter adapter = menu().getListView().getAdapter();
		List<Act> acts = new ArrayList<>();
		for (int i = 0; i < adapter.getCount(); ++i) {
			acts.add((Act) adapter.getItem(i));
		}
		return acts;
	}

	private List<String> entries() {
		List<String> titles = new ArrayList<>();
		for (Act act : acts()) {
			titles.add(act.title().toString());
		}
		return titles;
	}

	private void pick(int icon) {
		List<Act> acts = acts();
		for (int i = 0; i < acts.size(); ++i) {
			if (acts.get(i).icon() == icon) {
				assertTrue(menu().performItemClick(i));
				work();
				return;
			}
		}
		throw new AssertionError("not offered: " + entries());
	}

	private String text(String path) throws IOException {
		return new String(Files.readAllBytes(
				new File(library, path).toPath()), StandardCharsets.UTF_8);
	}

	@Test
	public void aHeldFileOffersWhatChooseDoesWithItAndRunningIt()
			throws IOException {
		pond();
		assertTrue(tab("waves.frag").performLongClick());
		assertEquals(List.of("Run this file", "Rename", "Save a copy",
				"Move…", "Delete"), entries());
		menu().dismiss();
		// The one that runs cannot be run again.
		assertTrue(tab("wide.frag").performLongClick());
		assertEquals(List.of("Go to", "Fold all", "Rename", "Save a copy",
				"Move…", "Delete"), entries());
		menu().dismiss();
		// The manifest stays with its folder.
		assertTrue(tab("shader-project.json").performLongClick());
		assertEquals(List.of("Rename", "Save a copy", "Delete"), entries());
	}

	@Test
	public void aTapOnTheOpenFileShowsItsMenuAndOnAnotherOpensIt()
			throws IOException {
		pond();
		assertNotNull(((MaterialButton) tab("wide.frag")).getIcon());
		assertNull(((MaterialButton) tab("waves.frag")).getIcon());
		tab("wide.frag").performClick();
		assertEquals(List.of("Go to", "Fold all", "Rename", "Save a copy",
				"Move…", "Delete"), entries());
		menu().dismiss();
		work();
		tab("waves.frag").performClick();
		work();
		assertNull(menu());
		assertNotNull(((MaterialButton) tab("waves.frag")).getIcon());
		assertNull(((MaterialButton) tab("wide.frag")).getIcon());
	}

	// Two taps, and one types what one looks for.
	@Test
	public void goToListsTheNamesOfTheOpenFileWithTheCaretInItsField()
			throws IOException {
		pond();
		tab("wide.frag").performClick();
		pick(R.drawable.ic_list);
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertTrue(sheet.isShowing());
		assertTrue(sheet.findViewById(R.id.go_to_field).isFocused());
		assertEquals(WindowManager.LayoutParams
						.SOFT_INPUT_STATE_ALWAYS_VISIBLE,
				sheet.getWindow().getAttributes().softInputMode &
						WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE);
	}

	@Test
	public void foldAllFoldsTheOpenFileAndUnfoldAllOpensIt()
			throws IOException {
		pond();
		tab("wide.frag").performClick();
		pick(R.drawable.ic_fold);
		assertEquals(R.string.unfold_all, read().foldsAll());
		tab("wide.frag").performClick();
		assertEquals("Unfold all", entries().get(1));
		pick(R.drawable.ic_fold);
		assertEquals(R.string.fold_all, read().foldsAll());
		assertEquals(TEXT, text("Water/Pond/wide.frag"));
	}

	@Test
	public void aFingerThatMovesOpensNoMenu() throws IOException {
		pond();
		View tab = tab("waves.frag");
		long down = SystemClock.uptimeMillis();
		float x = tab.getWidth() / 2f;
		float y = tab.getHeight() / 2f;
		tab.dispatchTouchEvent(MotionEvent.obtain(down, down,
				MotionEvent.ACTION_DOWN, x, y, 0));
		float far = tab.getWidth() + 4 * ViewConfiguration.get(screen)
				.getScaledTouchSlop();
		tab.dispatchTouchEvent(MotionEvent.obtain(down, down + 10,
				MotionEvent.ACTION_MOVE, far, y, 0));
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(2));
		assertNull(menu());
	}

	@Test
	public void aCopyHasTheTextAsItIsInTheEditor() throws IOException {
		pond();
		tab("waves.frag").performClick();
		work();
		((de.markusfisch.android.shadereditor.widget.CodeView) screen
				.findViewById(R.id.code_view)).getDocument().replace(0, 0, de.markusfisch.android.shadereditor.editor.Text
						.of("// typed\n"));
		work();
		tab("waves.frag").performLongClick();
		pick(R.drawable.ic_content_copy);
		assertEquals("// typed\n" + TEXT, text("Water/Pond/waves copy.frag"));
		assertNotNull(tab("waves copy.frag"));
	}

	@Test
	public void renameAsksForTheNameAndDeleteOfAnUnusedFileDoesNot()
			throws IOException {
		pond();
		tab("waves.frag").performLongClick();
		pick(R.drawable.ic_edit);
		assertTrue(ShadowDialog.getLatestDialog().isShowing());
		Dialog renaming = ShadowDialog.getLatestDialog();
		renaming.dismiss();
		tab("waves.frag").performLongClick();
		pick(R.drawable.ic_delete);
		Screens.until("it went", () ->
				!new File(library, "Water/Pond/waves.frag").exists());
		work();
		assertSame(renaming, ShadowDialog.getLatestDialog());
		assertEquals(2, ReflectionHelpers.<List<?>>getField(fileRow(),
				"entries").size());
	}

	@Test
	public void runThisFileRunsItAndStaysInTheFileThatIsOpen()
			throws IOException {
		pond();
		tab("waves.frag").performLongClick();
		pick(R.drawable.ic_play_arrow);
		RowFiles files = ReflectionHelpers.getField(drawer, "rowFiles");
		assertEquals(ProjectPath.of("Water/Pond/waves.frag"),
				files.project().running());
		assertNotNull(((MaterialButton) tab("wide.frag")).getIcon());
	}

	// Nothing of an example can be changed, but its shaders run.
	@Test
	public void aFileOfAReadOnlyShaderCanBeRun() {
		start();
		ProjectPath example = severalShaders();
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		drawer.openFile(key, example, null);
		RowFiles files = ReflectionHelpers.getField(drawer, "rowFiles");
		Screens.until("its row", () -> files.project() != null &&
				files.project().id().equals(key) &&
				example.equals(files.project().running()) &&
				!files.acts(other(example), false).isEmpty());
		List<String> titles = new ArrayList<>();
		for (List<Act> group : files.acts(other(example), false)) {
			for (Act act : group) {
				titles.add(act.title().toString());
			}
		}
		assertEquals(List.of("Run this file", "Save a copy"), titles);
		assertTrue(fileRow() != null && tab(other(example).getFileName()).performLongClick());
		assertEquals(List.of("Run this file", "Save a copy"), entries());
		pick(R.drawable.ic_play_arrow);
		assertEquals(other(example), files.project().running());
	}

	// An example's main shader with another .frag beside it.
	private static ProjectPath severalShaders() {
		for (ProjectPath path : ExamplesTest.shaders()) {
			if (path.getFileName().equals("main.frag") &&
					other(path) != null) {
				return path;
			}
		}
		throw new AssertionError("no example of several shaders");
	}

	private static ProjectPath other(ProjectPath main) {
		String[] all = new File(ExamplesTest.folder(), main.getFolder())
				.list();
		Arrays.sort(all);
		for (String name : all) {
			if (name.endsWith(".frag") && !name.equals("main.frag")) {
				return ProjectPath.of(main.getFolder() + "/" + name);
			}
		}
		return null;
	}

	// A name no table lists is usually a shader's, but not these.
	@Test
	public void aLicenceAndASoundAreNotOfferedToRun() throws IOException {
		start();
		file("Water/Pond/main.frag", TEXT, 3);
		file("Water/Pond/LICENSE", "MIT\n", 2);
		file("Water/Pond/tone.wav", "RIFF", 2);
		file("Water/Pond/waves", TEXT, 2);
		enter("Water");
		shown("Pond").performClick();
		work();
		for (String name : new String[]{"LICENSE", "tone.wav"}) {
			tab(name).performLongClick();
			assertFalse(name + entries(),
					entries().contains("Run this file"));
			menu().dismiss();
		}
		tab("waves").performLongClick();
		assertTrue(entries().toString(),
				entries().contains("Run this file"));
	}

	@Test
	public void theMenuGoesWithItsFile() throws IOException {
		pond();
		tab("waves.frag").performLongClick();
		assertNotNull(menu());
		assertTrue(new File(library, "Water/Pond/waves.frag").delete());
		((RowFiles) ReflectionHelpers.getField(drawer, "rowFiles")).reread();
		work();
		assertNull(menu());
	}

	@Test
	public void aScreenReaderHasTheEntriesAsActions() throws IOException {
		pond();
		View tab = tab("waves.frag");
		AccessibilityNodeInfo node = tab.createAccessibilityNodeInfo();
		List<String> labels = new ArrayList<>();
		for (AccessibilityNodeInfo.AccessibilityAction action :
				node.getActionList()) {
			if (action.getLabel() != null) {
				labels.add(action.getLabel().toString());
			}
		}
		assertEquals(List.of("Run this file", "Rename", "Save a copy",
				"Move…", "Delete"), labels);
		assertTrue(tab.performAccessibilityAction(R.drawable.ic_content_copy,
				null));
		work();
		assertEquals(TEXT, text("Water/Pond/waves copy.frag"));
	}

	@Test
	public void theMenuKeyShowsThatOfTheOpenFile() throws IOException {
		pond();
		screen.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_MENU));
		screen.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,
				KeyEvent.KEYCODE_MENU));
		work();
		assertEquals(List.of("Go to", "Fold all", "Rename", "Save a copy",
				"Move…", "Delete"), entries());
	}

	@Test
	public void whereNothingCanBeChangedThereAreRunAndTheCopy()
			throws IOException {
		start();
		file("Water/Fixed/main.frag", TEXT, 1);
		file("Water/Fixed/waves.frag", TEXT, 2);
		File folder = new File(library, "Water/Fixed");
		assertTrue(folder.setWritable(false));
		try {
			enter("Water");
			shown("Fixed").performClick();
			work();
			tab("waves.frag").performLongClick();
			assertEquals(List.of("Run this file", "Save a copy"), entries());
			int before = filesIn(library);
			pick(R.drawable.ic_content_copy);
			assertTrue("no copy made", filesIn(library) > before);
		} finally {
			assertTrue(folder.setWritable(true));
		}
	}

	// Bloom.frag is open; it is all there is of it, so there is no row.
	private View name(String folder) throws IOException {
		start();
		file(folder + "Bloom.frag", TEXT, 1);
		if (folder.isEmpty()) {
			openDrawer();
			browser.go(Level.root(new Projects(screen).libraryKey()));
			browser.folder().forget();
			work();
		} else {
			enter(folder.substring(0, folder.length() - 1));
		}
		shown("Bloom.frag").performClick();
		work();
		read();
		assertFalse(fileRow().shows());
		return screen.findViewById(R.id.bar_names);
	}

	private void holdName(View name) {
		assertTrue(name.performLongClick());
	}

	@Test
	public void theNameOfAShaderOfOneFileHasTheMenu() throws IOException {
		View name = name("");
		holdName(name);
		assertEquals(List.of("Go to", "Fold all", "Rename", "New file here",
				"Save a copy", "Move…", "Delete"), entries());
	}

	@Test
	public void newFileHereMakesOneAtOnceAndOffersItsName()
			throws IOException {
		View name = name("Loose/");
		file("Loose/Untitled.frag", TEXT, 1);
		holdName(name);
		pick(R.drawable.ic_add);
		assertTrue(new File(library, "Loose/Untitled 2.frag").exists());
		assertEquals("Untitled 2.frag created", said().getText().toString());
		TextView rename = screen.findViewById(
				com.google.android.material.R.id.snackbar_action);
		assertEquals("Rename", rename.getText().toString());
		rename.performClick();
		work();
		assertTrue(ShadowDialog.getLatestDialog().isShowing());
	}

	@Test
	public void newFileHereAtTheRootOfTheLibrary() throws IOException {
		View name = name("");
		holdName(name);
		pick(R.drawable.ic_add);
		assertTrue(new File(library, "Untitled.frag").exists());
		assertEquals("Untitled.frag created", said().getText().toString());
	}

	private TextView said() {
		return screen.findViewById(
				com.google.android.material.R.id.snackbar_text);
	}

	@Test
	public void theNameOfAProjectHasNoneAsItsFilesHaveTheirs()
			throws IOException {
		pond();
		screen.findViewById(R.id.bar_names).performLongClick();
		assertNull(menu());
	}

	@Test
	public void aScreenReaderAndTheMenuKeyReachThatOfTheName()
			throws IOException {
		View name = name("");
		AccessibilityNodeInfo node = name.createAccessibilityNodeInfo();
		List<String> labels = new ArrayList<>();
		for (AccessibilityNodeInfo.AccessibilityAction action :
				node.getActionList()) {
			if (action.getLabel() != null) {
				labels.add(action.getLabel().toString());
			}
		}
		assertTrue(labels.toString(), labels.containsAll(List.of("Rename",
				"New file here", "Save a copy", "Move…", "Delete")));
		screen.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_MENU));
		screen.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,
				KeyEvent.KEYCODE_MENU));
		assertEquals(List.of("Go to", "Fold all", "Rename", "New file here",
				"Save a copy", "Move…", "Delete"), entries());
	}

	// The open file can be changed, the held one lies in a locked folder
	// and nothing reads it.
	@Test
	public void theCopyOfAFileInALockedFolderGoesToTheOwnShaders()
			throws IOException {
		start();
		file("Water/Pond/shader-project.json",
				"{\"entry\": \"wide.frag\"}", 3);
		file("Water/Pond/wide.frag", TEXT, 3);
		file("Water/Pond/lib/glow.glsl", "float g;\n", 2);
		File lib = new File(library, "Water/Pond/lib");
		assertTrue(lib.setWritable(false));
		try {
			enter("Water");
			shown("Pond").performClick();
			work();
			int before = filesIn(library);
			tab("glow.glsl").performLongClick();
			assertEquals(List.of("Run this file", "Save a copy"), entries());
			pick(R.drawable.ic_content_copy);
			// What runs and the held file.
			assertTrue("the copy lacks files: " + filesIn(library),
					filesIn(library) >= before + 2);
		} finally {
			assertTrue(lib.setWritable(true));
		}
	}

	private static int filesIn(File folder) {
		int count = 0;
		for (File file : folder.listFiles()) {
			count += file.isDirectory() ? filesIn(file) : 1;
		}
		return count;
	}

	@Test
	public void aCopyByTheNameSaysSoAndASecondTapMakesNone()
			throws IOException {
		View name = name("");
		for (int i = 0; i < 2; ++i) {
			holdName(name);
			List<Act> acts = acts();
			for (int j = 0; j < acts.size(); ++j) {
				if (acts.get(j).icon() == R.drawable.ic_content_copy) {
					assertTrue(menu().performItemClick(j));
					break;
				}
			}
		}
		work();
		assertEquals("Copy saved: Bloom copy.frag",
				said().getText().toString());
		assertTrue(new File(library, "Bloom copy.frag").exists());
		assertFalse(new File(library, "Bloom copy 2.frag").exists());
	}

	@Test
	public void theMenuKeyOpensNothingWhileFindHidesTheName()
			throws IOException {
		View name = name("");
		ReflectionHelpers.callInstanceMethod(screen, "find");
		work();
		assertFalse(name.isShown());
		screen.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_MENU));
		screen.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,
				KeyEvent.KEYCODE_MENU));
		assertNull(menu());
	}
}
