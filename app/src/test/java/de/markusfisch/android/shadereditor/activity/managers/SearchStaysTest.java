package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.WordLine;
import de.markusfisch.android.shadereditor.project.Projects;

// Nothing the search shows moves because it found more: the examples, read
// long before my own shaders are, do not come above them.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xhdpi")
public class SearchStaysTest extends DrawerOnScreen {
	// What the search does off the main thread, run here when the test says.
	private final BlockingQueue<Runnable> jobs = new LinkedBlockingQueue<>();
	private Executor looks;
	private long wait;
	private List<String> shown = List.of();

	@Before
	public void hold() {
		looks = FolderSource.LOOKS;
		wait = GoToFile.WAIT_MILLIS;
		// The clock goes on with every frame: longer than any test.
		GoToFile.WAIT_MILLIS = 86_400_000L;
	}

	@After
	public void release() {
		FolderSource.LOOKS = looks;
		GoToFile.WAIT_MILLIS = wait;
	}

	private void type(String text) {
		((TextView) screen.findViewById(R.id.navigation_search_field))
				.setText(text);
		work();
	}

	// So many shaders, fifty of them of water, and the search open with the
	// reading of them held back; returns that reading.
	private Runnable searching(int count) throws IOException {
		start();
		for (int i = 0; i < count; ++i) {
			file(String.format("Mine%04d.frag", i), (i % (count / 50) == 0
					? "/// #water\n" : "") + "void main() {}\n", 1);
		}
		openDrawer();
		FolderSource.LOOKS = jobs::add;
		screen.findViewById(R.id.navigation_search).performClick();
		work();
		Runnable mine = jobs.remove();
		Runnable examples = jobs.remove();
		type("water");
		// The first question, asked before anything is read.
		step();
		examples.run();
		work();
		drain();
		return mine;
	}

	private void step() {
		jobs.remove().run();
		work();
		assertStays();
	}

	private void drain() {
		while (!jobs.isEmpty()) {
			step();
		}
	}

	// The rows found by name: the lines of code, which these hold the word
	// in too, stand below (SearchCodeTest).
	private List<String> byName() {
		List<String> names = new ArrayList<>();
		for (Row row : rows()) {
			if (row.placeAt() != Row.CODE) {
				names.add(row.name());
			}
		}
		return names;
	}

	// What was shown stands where it stood, but for the row for more.
	private void assertStays() {
		// By name: the lines of code, which these hold the word in too,
		// stand below (SearchCodeTest).
		List<String> now = byName();
		now.removeIf(name -> name.startsWith("Show "));
		assertTrue("moved: " + shown + " to " + now, now.size() >= shown.size()
				&& now.subList(0, shown.size()).equals(shown));
		shown = now;
	}

	private void readWhileAsked(Runnable mine) throws InterruptedException {
		Thread reading = new Thread(mine);
		reading.start();
		while (reading.isAlive()) {
			work();
			drain();
		}
		reading.join();
		work();
		drain();
	}

	private void assertMineThenExamples() {
		assertEquals("Mine0000.frag", shown.get(0));
		assertTrue("examples below: " + shown, shown.size() > 50 &&
				shown.indexOf("Rain") >= 50);
	}

	@Test
	public void theExamplesDoNotComeBeforeMyShadersAreRead()
			throws Exception {
		Runnable mine = searching(500);
		assertEquals(List.of(), shown);
		readWhileAsked(mine);
		assertMineThenExamples();
	}

	@Test
	public void lettersTypedAndTakenBackWhileItReads() throws Exception {
		Runnable mine = searching(500);
		type("wate");
		drain();
		type("");
		drain();
		shown = List.of();
		type("water");
		drain();
		assertEquals(List.of(), shown);
		readWhileAsked(mine);
		assertMineThenExamples();
	}

	@Test
	public void stoppedItShowsTheExamples() throws Exception {
		searching(500);
		ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(browser, "search"), "stop");
		work();
		drain();
		assertTrue(names().toString(), names().contains("Rain"));
	}

	// A place that does not answer, as a folder on a slow drive.
	@Test
	public void theExamplesWaitForASlowPlaceOnlySoLong() throws Exception {
		GoToFile.WAIT_MILLIS = wait;
		Runnable mine = searching(500);
		untilByFrames("the examples", () -> {
			drain();
			return shown.contains("Rain");
		});
		int examples = shown.size();

		readWhileAsked(mine);
		// Under its own heading once more, all fifty.
		assertEquals(examples + 50, shown.size());
		for (int i = 0; i < 50; ++i) {
			assertEquals(String.format("Mine%04d.frag", i * 10),
					shown.get(examples + i));
		}
	}

	// The words of the empty search neither, and they stay.
	@Test
	public void theWordsWaitForASlowPlaceOnlySoLong() throws Exception {
		GoToFile.WAIT_MILLIS = wait;
		start();
		for (int i = 0; i < 40; ++i) {
			file("Mine" + i + ".frag", i % 2 == 0 ? "/// #zebra\n" : "", 1);
		}
		openDrawer();
		FolderSource.LOOKS = jobs::add;
		screen.findViewById(R.id.navigation_search).performClick();
		work();
		Runnable mine = jobs.remove();
		untilByFrames("the words", () -> {
			runJobs();
			return !words().isEmpty();
		});
		List<String> before = words();
		assertTrue(before.toString(), !before.contains("zebra"));

		mine.run();
		work();
		runJobs();
		assertEquals(before, words().subList(0, before.size()));
		assertTrue(words().toString(), before.size() == 40 ||
				words().contains("zebra"));
	}

	private void runJobs() {
		while (!jobs.isEmpty()) {
			jobs.remove().run();
			work();
		}
	}

	private List<String> words() {
		List<String> words = new ArrayList<>();
		if (!rows().isEmpty() && WordLine.isLine(rows().get(0))) {
			for (Row row : rows().get(0).picture().inside().shown()) {
				words.add(row.name());
			}
		}
		return words;
	}

	// Other words, typed after that time, are answered with what is there.
	@Test
	public void otherWordsTypedLaterDoNotWaitAgain() throws Exception {
		searching(500);
		waited();
		assertTrue(shown.toString(), shown.contains("Rain"));
		shown = List.of();
		type("rain");
		drain();
		assertTrue(shown.toString(), shown.contains("Rain"));
	}

	// Each folder is seen first as what it is: no row turns into a tile.
	@Test
	public void aFolderIsToldWithTheShaderInIt() throws Exception {
		start();
		for (String name : List.of("Water a", "Water b", "Water c")) {
			file(name + "/main.frag", "void main() {}\n", 1);
		}
		openDrawer();
		ReflectionHelpers.setField(Kept.of(new Projects(screen).libraryKey()), "items", null);
		FolderSource.LOOKS = jobs::add;
		screen.findViewById(R.id.navigation_search).performClick();
		work();
		Runnable mine = jobs.remove();
		type("water");
		// Not the examples, which wait beside it.
		jobs.remove();
		step();
		readWhileAsked(mine);
		assertEquals(List.of("Water a", "Water b", "Water c"),
				shown.subList(0, 3));
		assertTrue(rows().subList(0, 3).stream().allMatch(row ->
				row.kind() == Row.Kind.SHADER));
	}

	private void waited() {
		Object search = ReflectionHelpers.getField(browser, "search");
		Object walk = ReflectionHelpers.getField(search, "walk");
		ReflectionHelpers.callInstanceMethod(search, "waited",
				ReflectionHelpers.ClassParameter.from(walk.getClass(), walk));
		work();
		drain();
	}

	@Test
	public void namesComeAtOnceAndStayWithFiveThousandThroughATurn()
			throws Exception {
		Runnable mine = searching(5000);
		readWhileAsked(mine);
		assertMineThenExamples();
		List<String> before = shown;

		FolderSource.LOOKS = looks;
		on(controller.recreate());
		work();
		assertEquals(before, byName());
	}
}
