package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

public class StateFileTest {
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	// Room for some of the bytes only.
	@Test
	public void whatDoesNotFitLeavesTheOneBefore() throws IOException {
		File file = new File(folder.getRoot(), "a");
		assertTrue(StateFile.replace(file, new byte[]{1, 2}));
		for (int room = 0; room < 9; ++room) {
			byte[] some = new byte[room];
			assertFalse(StateFile.replace(file, out -> {
				out.write(some);
				throw new IOException("ENOSPC");
			}));
			assertArrayEquals(new byte[]{1, 2}, StateFile.read(file));
			assertEquals(1, folder.getRoot().list().length);
		}
	}
}
