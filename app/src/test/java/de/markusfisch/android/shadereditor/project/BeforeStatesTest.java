package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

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
		assertEquals(0, before.left(POND));
		before.take(POND);
		assertTrue(before.left(POND) > 0);
		assertArrayEquals(new byte[]{7}, before.picture(POND));
		assertEquals(1, read(POND));
		assertEquals(0, before.left(LAKE));

		put(POND, 2, null);
		before.drop(POND);
		before.take(POND);
		assertEquals(1, read(POND));

		put(POND, 2, null);
		before.take(POND);
		assertEquals(2, read(POND));
		assertNull(before.picture(POND));
	}

	@Test
	public void itFollowsARenameAndGoesWithItsShader() throws IOException {
		put(POND, 1, null);
		before.take(POND);
		put(LAKE, 9, null);
		before.take(LAKE);
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of("Lake"), null)));
		assertEquals(0, before.left(LAKE));
		assertTrue(store.kept().follow(new Journal.Move(
				ProjectPath.of("Pond"), ProjectPath.of("Lake"))));
		assertEquals(0, before.left(POND));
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
			before.take(shader);
			for (File place : folders()) {
				// So that each is older than the next.
				File state = new File(place, "state");
				assertTrue(state.setLastModified(
						state.lastModified() - 10000));
			}
		}
		assertEquals(0, before.left(ProjectPath.of("2.frag")));
		assertEquals(3, read(ProjectPath.of("3.frag")));
		assertEquals(12, read(ProjectPath.of("12.frag")));
	}

	@Test
	public void whatCannotBeWrittenLeavesTheOneBefore() throws IOException {
		put(POND, 1, null);
		before.take(POND);
		assertThrows(IOException.class, () -> before.put(POND, out -> {
			out.write(2);
			throw new IOException("write failed: ENOSPC");
		}, null));
		before.take(POND);
		assertEquals(1, read(POND));
	}

	private File[] folders() {
		return new File(folder.getRoot(), "before").listFiles();
	}

	private void put(ProjectPath shader, int number, byte[] picture)
			throws IOException {
		before.put(shader, out -> out.write(number), picture);
	}

	private int read(ProjectPath shader) throws IOException {
		try (var in = before.read(shader)) {
			return in.read();
		}
	}
}
