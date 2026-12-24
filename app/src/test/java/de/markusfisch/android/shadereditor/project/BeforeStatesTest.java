package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.List;

// What ran before in a shader stays beside its pictures, under its name.
public class BeforeStatesTest {
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");
	private static final ProjectPath LAKE = ProjectPath.of("Lake/main.frag");

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private PictureStore store;
	private BeforeStates before;

	@Before
	public void open() {
		store = Previews.store(folder.getRoot());
		before = BeforeStates.of(store);
	}

	@Test
	public void onlyWhatIsTakenTakesThePlaceOfTheOneBefore()
			throws IOException {
		put(POND, 1, new byte[]{7});
		assertEquals(List.of(), before.left(POND));
		before.take(POND, 0);
		assertEquals(1, before.left(POND).size());
		assertArrayEquals(new byte[]{7}, before.picture(POND, last(POND)));
		assertEquals(1, read(POND));
		assertEquals(List.of(), before.left(LAKE));

		put(POND, 2, null);
		before.drop(POND);
		before.take(POND, 0);
		assertEquals(1, read(POND));

		put(POND, 2, null);
		before.take(POND, 0);
		assertEquals(2, read(POND));
		assertNull(before.picture(POND, last(POND)));
	}

	@Test
	public void theLastTwoAreKeptWithWhenTheyWereLeft() throws IOException {
		long[] left = new long[4];
		for (int i = 0; i < 3; ++i) {
			put(POND, i, null);
			left[i] = before.take(POND, 0);
		}
		assertEquals(List.of(left[2], left[1]), before.left(POND));
		assertEquals(1, read(POND, left[1]));
		// The one that runs now goes, and not the oldest.
		put(POND, 3, null);
		left[3] = before.take(POND, left[2]);
		assertEquals(List.of(left[3], left[1]), before.left(POND));
		assertEquals(3, read(POND));
		assertEquals(3, folders()[0].list().length);
	}

	// The app ended in put(), which leaves what drop() clears.
	@Test
	public void whatIsNotWholeIsNeverPutAside() throws IOException {
		put(POND, 1, null);
		before.take(POND, 0);
		boolean[] asked = {false};
		before.put(POND, out -> {
			out.write(2);
			out.flush();
			assertFalse(new File(folders()[0], "aside").exists());
			assertEquals(0, before.take(POND, 0));
			asked[0] = true;
		}, null);
		assertTrue(asked[0]);
		assertEquals(1, before.left(POND).size());
		before.drop(POND);
		assertEquals(2, folders()[0].list().length);
	}

	@Test
	public void itFollowsARenameAndGoesWithItsShader() throws IOException {
		put(POND, 1, null);
		before.take(POND, 0);
		put(LAKE, 9, null);
		before.take(LAKE, 0);
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of("Lake"), null)));
		assertEquals(List.of(), before.left(LAKE));
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of("Pond"), ProjectPath.of("Lake"))));
		assertEquals(List.of(), before.left(POND));
		assertEquals(1, read(LAKE));
		// And once more, by the name it has now.
		assertTrue(store.kept().follow(new Journal.Move(LAKE, POND)));
		assertEquals(1, read(POND));
		assertTrue(store.kept().follow(new Journal.Move(POND, null)));
		assertEquals(0, folders().length);
	}

	@Test
	public void ofManyShadersThoseOpenedInLastAreKept() throws IOException {
		for (int i = 0; i < 13; ++i) {
			ProjectPath shader = ProjectPath.of(i + ".frag");
			put(shader, i, null);
			before.take(shader, 0);
			for (File place : folders()) {
				// So that each is older than the next.
				for (File state : place.listFiles((folder, name) ->
						name.matches("\\d+"))) {
					assertTrue(state.renameTo(new File(place, Long.toString(
							Long.parseLong(state.getName()) - 10000))));
				}
			}
		}
		assertEquals(List.of(), before.left(ProjectPath.of("2.frag")));
		assertEquals(3, read(ProjectPath.of("3.frag")));
		assertEquals(12, read(ProjectPath.of("12.frag")));
	}

	@Test
	public void whatCannotBeWrittenLeavesTheOneBefore() throws IOException {
		put(POND, 1, null);
		before.take(POND, 0);
		assertThrows(IOException.class, () -> before.put(POND, out -> {
			out.write(2);
			throw new IOException("write failed: ENOSPC");
		}, null));
		before.take(POND, 0);
		assertEquals(1, read(POND));
	}

	private File[] folders() {
		return new File(folder.getRoot(), "before").listFiles();
	}

	private void put(ProjectPath shader, int number, byte[] picture)
			throws IOException {
		before.put(shader, out -> out.write(number), picture);
	}

	private long last(ProjectPath shader) {
		return before.left(shader).get(0);
	}

	private int read(ProjectPath shader) throws IOException {
		return read(shader, last(shader));
	}

	private int read(ProjectPath shader, long left) throws IOException {
		try (var in = before.read(shader, left)) {
			return in.read();
		}
	}
}
