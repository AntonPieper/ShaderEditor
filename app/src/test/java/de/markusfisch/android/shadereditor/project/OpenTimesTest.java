package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.Map;

public class OpenTimesTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private OpenTimes times() {
		return new OpenTimes(temp.getRoot());
	}

	private Long at(String path) {
		return times().read().get(path(path));
	}

	@Test
	public void renamesAndDeletionsTakeTheTimeAlongAndUndoBringsItBack() {
		times().note(path("a/one.frag"), 10);
		times().note(path("two.frag"), 20);
		assertTrue(times().follow(new Journal.Move(path("a"), path("b"))));
		assertEquals(Long.valueOf(10), at("b/one.frag"));
		assertNull(at("a/one.frag"));
		Runnable undo = times().keep(path("b"));
		assertTrue(times().follow(new Journal.Move(path("b"), null)));
		assertNull(at("b/one.frag"));
		undo.run();
		assertEquals(Long.valueOf(10), at("b/one.frag"));
		assertEquals(Long.valueOf(20), at("two.frag"));
	}

	@Test
	public void aTimeAheadOfTheClockDoesNotStayOnTop() {
		times().note(path("later.frag"), 1000);
		times().note(path("now.frag"), 500);
		assertTrue(at("later.frag") < at("now.frag"));
	}

	@Test
	public void theOldestGo() {
		for (int i = 0; i <= OpenTimes.MOST; ++i) {
			times().note(path("s" + i + ".frag"), i + 1);
		}
		Map<ProjectPath, Long> kept = times().read();
		assertEquals(OpenTimes.MOST, kept.size());
		assertNull(kept.get(path("s0.frag")));
	}

	@Test
	public void aRenameOfTheFolderIsFollowedThroughItsStore() {
		times().note(path("old.frag"), 5);
		Previews.store(temp.getRoot()).follow(new Journal.Move(
				path("old.frag"), path("new.frag")));
		assertEquals(Long.valueOf(5), at("new.frag"));
	}
}
