package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.FindBar;

// The search finds what stands in the code.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xhdpi")
public class SearchCodeTest extends DrawerOnScreen {
	private static final String MAIN = "void main() {}\n";

	private void search(String text) {
		((TextView) screen.findViewById(R.id.navigation_search_field))
				.setText(text);
	}

	private void openSearch() {
		openDrawer();
		screen.findViewById(R.id.navigation_search).performClick();
	}

	// The rows under In the code, each as name|line.
	private List<String> code() {
		List<String> found = new ArrayList<>();
		for (Row row : rows()) {
			if (row.placeAt() == Row.CODE) {
				found.add(row.name() + "|" + row.detail());
			}
		}
		return found;
	}

	private void until(String... wanted) {
		Screens.until("code " + List.of(wanted), () -> {
			work();
			return code().equals(List.of(wanted));
		});
	}

	private Row codeRow(String name) {
		for (Row row : rows()) {
			if (row.placeAt() == Row.CODE && row.name().equals(name)) {
				return row;
			}
		}
		throw new AssertionError(name + " is not among " + code());
	}

	@Test
	public void aFileIsOneRowUnderAllThatIsFoundByName() throws IOException {
		start();
		file("qqzz.glsl", "float qqzz;\n", 1);
		file("Teich/main.frag", MAIN + "// qqzz\nqqzz();\nqqzz();\n", 1);
		file("Teich/lib/n/n.glsl", "float qqzz2;\n", 1);
		file("Zwei/main.frag", MAIN, 1);
		file("Zwei/lib/n/n.glsl", "float qqzz2;\n", 1);
		openSearch();

		search("qq");
		Screens.until("found", () -> {
			work();
			return names().contains("qqzz.glsl");
		});
		assertEquals(List.of(), code());

		search("qqzz");
		until("qqzz.glsl|float qqzz;", "Teich|// qqzz  +2",
				"Teich/lib/n/n.glsl|float qqzz2;");
		// By name first.
		assertEquals(Row.CODE, rows().get(rows().size() - 1).placeAt());
		assertTrue(rows().get(0).placeAt() != Row.CODE);
	}

	@Test
	public void nothingFoundSaysWhatWasLookedAt() throws IOException {
		start();
		file("a.frag", MAIN, 1);
		openSearch();

		search("zebra");
		Screens.until("said", () -> {
			work();
			return said("Nothing found for \u201czebra\u201d in names, " +
					"words and code");
		});
	}

	private boolean said(String text) {
		return browser.listing().notice() != null &&
				text.equals(browser.listing().notice().reason());
	}

	@Test
	public void aTapOpensAtTheLineWithFindOnTheWord() throws IOException {
		start();
		file("a.frag", MAIN + "\n\n  // the qqneedle is here\n// qqneedle\n", 1);
		openSearch();
		search("qqneedle");
		until("a.frag|// the qqneedle is here  +1");

		browser.tap(codeRow("a.frag"));
		Screens.until("found on", () -> {
			work();
			return selected().equals("qqneedle");
		});
		assertEquals(4, caretLine());
	}

	@Test
	public void aTapFindsWhateverTheLastFindWasSetTo() throws IOException {
		start();
		file("a.frag", MAIN + "// QqNeedle\n// xqqneedley\n// qqneedle\n", 1);
		openSearch();
		search("qqneedle");
		until("a.frag|// QqNeedle  +2");
		browser.tap(codeRow("a.frag"));
		untilCount("1/3");

		// The file in the editor already, after Find was left as it was.
		FindBar bar = ReflectionHelpers.getField(screen, "findBar");
		bar.close();
		work();
		ReflectionHelpers.setField(bar, "matchCase", true);
		ReflectionHelpers.setField(bar, "wholeWord", true);
		editor().getDocument().select(0, 0);
		openSearch();
		search("qqneedle");
		until("a.frag|// QqNeedle  +2");
		browser.tap(codeRow("a.frag"));
		untilCount("1/3");
		assertEquals(2, caretLine());

		// Find left open.
		openSearch();
		search("qqneedle");
		until("a.frag|// QqNeedle  +2");
		browser.tap(codeRow("a.frag"));
		untilCount("1/3");
	}

	private void untilCount(String count) {
		Screens.until("count " + count, () -> {
			work();
			TextView said = screen.findViewById(R.id.find_count);
			return said != null && count.contentEquals(said.getText()) &&
					selected().equalsIgnoreCase("qqneedle");
		});
	}

	@Test
	public void anEmptiedFieldDoesNotBreak() throws IOException {
		start();
		file("a.frag", "// qqempty\n" + MAIN, 1);
		openSearch();
		search("qqempty");
		until("a.frag|// qqempty");

		search("");
		work();
		search("qqempty");
		until("a.frag|// qqempty");
	}

	@Test
	public void whatIsTypedInTheOpenFileCounts() throws IOException {
		start();
		file("a.frag", MAIN, 1);
		openSearch();
		search("a.frag");
		Screens.until("found", () -> {
			work();
			return names().contains("a.frag");
		});
		browser.tap(rows().get(0));
		work();
		code(editor().getDocument().text().length(), "// qqunsaved word\n");

		openSearch();
		search("qqunsaved word");
		until("a.frag|// qqunsaved word");
	}

	@Test
	public void aPlaceKnownLateIsSearchedForTheWordThatStands()
			throws IOException {
		long wait = GoToFile.WAIT_MILLIS;
		GoToFile.WAIT_MILLIS = 0;
		try {
			start();
			file("own.frag", "// valueNoise\n" + MAIN, 1);
			openDrawer();
			StorageRoot root = ReflectionHelpers.getField(browser,
					"storageRoot");
			String examples = ReflectionHelpers.getField(root, "examples");
			root.setExamples(null);
			screen.findViewById(R.id.navigation_search).performClick();
			search("valueNoise");
			until("own.frag|// valueNoise");

			root.setExamples(examples);
			browser.refresh();
			Screens.until("the examples' lines", () -> {
				work();
				return code().size() > 1;
			});
		} finally {
			GoToFile.WAIT_MILLIS = wait;
		}
	}

	@Test
	public void aSaveBetweenTwoPlacesListsNoFileTwice() throws IOException {
		start();
		file("own.frag", "// valueNoise\n" + MAIN, 1);
		openSearch();
		work();
		Executor looks = FolderSource.LOOKS;
		Deque<Runnable> jobs = new ArrayDeque<>();
		FolderSource.LOOKS = jobs::add;
		try {
			search("valueNoise");
			// Up to where mine are listed and the examples not searched yet.
			while (code().isEmpty()) {
				jobs.remove().run();
				work();
			}
			Kept.of(new Projects(screen).libraryKey()).touched
					.put("other.frag", 1L);
			while (!jobs.isEmpty()) {
				jobs.remove().run();
				work();
			}
		} finally {
			FolderSource.LOOKS = looks;
		}
		assertTrue(code().size() > 1);
		assertEquals(1, Collections.frequency(code(),
				"own.frag|// valueNoise"));
	}

	// A query no name matches: between a letter and its lines there is
	// nothing but the reading of the texts.
	@Test
	public void theLinesStayWhileTheNextLetterIsSearched() throws IOException {
		start();
		file("a.frag", "// qqstays\n" + MAIN, 1);
		openSearch();
		search("qqstay");
		until("a.frag|// qqstays");

		Executor looks = FolderSource.LOOKS;
		Deque<Runnable> jobs = new ArrayDeque<>();
		FolderSource.LOOKS = jobs::add;
		try {
			search("qqstays");
			// The names are answered; the texts are not read yet.
			jobs.remove().run();
			work();
			assertEquals(List.of("a.frag|// qqstays"), code());
			assertNull(browser.listing().notice());
			View bar = screen.findViewById(R.id.page_reloading);
			assertEquals(View.VISIBLE, bar.getVisibility());
			while (!jobs.isEmpty()) {
				jobs.remove().run();
				work();
			}
			assertEquals(View.GONE, bar.getVisibility());
		} finally {
			FolderSource.LOOKS = looks;
		}
		assertEquals(List.of("a.frag|// qqstays"), code());
	}

	@Test
	public void afterTryAgainMyLinesDoNotWaitForTheExamples()
			throws IOException {
		start();
		file("a.frag", "// qqagain one\n" + MAIN, 1);
		openSearch();
		search("qqagain");
		until("a.frag|// qqagain one");
		Object search = ReflectionHelpers.getField(browser, "search");
		ReflectionHelpers.callInstanceMethod(search, "stop");
		work();
		file("a.frag", "// qqagain two\n" + MAIN, 1);

		Executor looks = FolderSource.LOOKS;
		Deque<Runnable> jobs = new ArrayDeque<>();
		FolderSource.LOOKS = jobs::add;
		try {
			ReflectionHelpers.callInstanceMethod(search, "again");
			work();
			Runnable asked = jobs.remove();
			Runnable mine = jobs.remove();
			// The examples' folder does not answer.
			jobs.remove();
			jobs.addFirst(mine);
			jobs.addFirst(asked);
			runAll(jobs);
			// What Explore holds had its time.
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(GoToFile.WAIT_MILLIS));
			runAll(jobs);
			assertEquals(List.of("a.frag|// qqagain two"), code());
		} finally {
			FolderSource.LOOKS = looks;
		}
	}

	private void runAll(Deque<Runnable> jobs) {
		work();
		while (!jobs.isEmpty()) {
			jobs.remove().run();
			work();
		}
	}

	@Test
	public void nothingFoundIsNotSaidOfTheWordBefore() throws IOException {
		start();
		file("a.frag", "// qqthere\n" + MAIN, 1);
		openSearch();
		search("qqnone");
		Screens.until("said", () -> {
			work();
			return browser.listing().notice() != null &&
					browser.listing().notice().kind() == Notice.Kind.SEARCHED;
		});

		Executor looks = FolderSource.LOOKS;
		Deque<Runnable> jobs = new ArrayDeque<>();
		FolderSource.LOOKS = jobs::add;
		try {
			search("qqthere");
			// The names are answered; the texts are not read yet.
			jobs.remove().run();
			work();
			assertEquals(Notice.Kind.SEARCHING,
					browser.listing().notice().kind());
			runAll(jobs);
		} finally {
			FolderSource.LOOKS = looks;
		}
		assertEquals(List.of("a.frag|// qqthere"), code());
	}

	@Test
	public void aLineOfCodeIsChosenAsItsFile() throws IOException {
		start();
		file("a.frag", "// qqchosen\n" + MAIN, 1);
		openSearch();
		search("qqchosen");
		until("a.frag|// qqchosen");

		assertEquals("a.frag", browser.placeOf(codeRow("a.frag")).key());
		drawer.choosing().toggle(codeRow("a.frag"));
		assertTrue(drawer.choosing().has(codeRow("a.frag")));
	}

	@Test
	public void aFileGoneBeforeTheTapDoesNotBreak() throws IOException {
		start();
		file("a.frag", "// qqgone soon\n" + MAIN, 1);
		openSearch();
		search("qqgone soon");
		until("a.frag|// qqgone soon");

		assertTrue(new File(library, "a.frag").delete());
		browser.tap(codeRow("a.frag"));
		work();
		// Nothing waits for the file to come.
		assertNull(ReflectionHelpers.getField(ReflectionHelpers.<Object>getField(
				ReflectionHelpers.<Object>getField(screen, "screen"), "files"),
				"land"));
	}

	private CodeView editor() {
		EditorFragment fragment = ReflectionHelpers.getField(screen,
				"editorFragment");
		return fragment.findableCode();
	}

	private void code(int at, String text) {
		editor().getDocument().replace(at, at,
				de.markusfisch.android.shadereditor.editor.Text.of(text));
		work();
	}

	private String selected() {
		CodeView code = editor();
		if (code == null) {
			return "";
		}
		var selection = code.getDocument().selection();
		return code.getDocument().text().substring(selection.start(),
				selection.end()).toString();
	}

	private int caretLine() {
		CodeView code = editor();
		return code.getDocument().text().lineOf(
				code.getDocument().selection().start()) + 1;
	}
}
