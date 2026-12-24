package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

public class OpenTimesTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private OpenTimes times() {
		return new OpenTimes(temp.getRoot());
	}

	private void note(String path, long order) {
		times().note(path(path), new OpenTimes.Time(order, order));
	}

	private Long at(String path) {
		try {
			OpenTimes.Time time = times().read().get(path(path));
			return time != null ? time.order() : null;
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	@Test
	public void renamesAndDeletionsTakeTheTimeAlongAndUndoBringsItBack() {
		note("a/one.frag", 10);
		note("two.frag", 20);
		assertTrue(times().follow(new Journal.Move(path("a"), path("b"))));
		assertEquals(Long.valueOf(10), at("b/one.frag"));
		assertNull(at("a/one.frag"));
		Journal.Move aside = Asides.of(path("b"));
		assertTrue(times().follow(aside));
		assertNull(at("b/one.frag"));
		assertTrue(times().follow(new Journal.Move(aside.to(), aside.from())));
		assertEquals(Long.valueOf(10), at("b/one.frag"));
		assertEquals(Long.valueOf(20), at("two.frag"));
	}

	// StateFile: cannot be read is not the same as not there.
	@Test
	public void aFileThatCannotBeReadNowIsNotWrittenOver() {
		note("a.frag", 10);
		note("b.frag", 20);
		File file = new File(temp.getRoot(), OpenTimes.FILE);
		assertTrue(file.setReadable(false));
		note("c.frag", 30);
		assertFalse(times().follow(new Journal.Move(path("a.frag"), null)));
		assertTrue(file.setReadable(true));
		assertEquals(Long.valueOf(10), at("a.frag"));
		assertEquals(Long.valueOf(20), at("b.frag"));
	}

	@Test
	public void aCutFileStartsAnew() throws IOException {
		note("a.frag", 10);
		File file = new File(temp.getRoot(), OpenTimes.FILE);
		byte[] whole = Files.readAllBytes(file.toPath());
		Files.write(file.toPath(), Arrays.copyOf(whole, whole.length - 3));
		note("b.frag", 20);
		assertNull(at("a.frag"));
		assertEquals(Long.valueOf(20), at("b.frag"));
	}

	@Test
	public void theOldestGo() throws IOException {
		for (int i = 0; i <= OpenTimes.MOST; ++i) {
			note("s" + i + ".frag", i + 1);
		}
		assertEquals(OpenTimes.MOST, times().read().size());
		assertNull(at("s0.frag"));
		assertEquals(Long.valueOf(2), at("s1.frag"));
	}

	@Test
	public void aRenameOfTheFolderIsFollowedThroughItsStore() {
		note("old.frag", 5);
		Previews.store(temp.getRoot()).follow(new Journal.Move(
				path("old.frag"), path("new.frag")));
		assertEquals(Long.valueOf(5), at("new.frag"));
	}
}
