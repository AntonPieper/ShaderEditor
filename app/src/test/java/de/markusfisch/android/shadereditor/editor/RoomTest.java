package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.After;
import org.junit.Test;

public class RoomTest {
	private final long kept = Room.kept;

	@After
	public void restore() {
		Room.kept = kept;
	}

	// As while large pictures are decoded: a small shader still runs.
	@Test
	public void aSmallTextFitsWhereALargeOneDoesNot() {
		Runtime runtime = Runtime.getRuntime();
		runtime.gc();
		// Half as much again as there is, with nothing taken yet.
		Room.kept = (runtime.maxMemory() - runtime.totalMemory() +
				runtime.freeMemory()) * 3 / 2;

		assertEquals("small", Room.whole(1024, () -> "small"));
		assertThrows(OutOfMemoryError.class,
				() -> Room.whole(2 << 20, () -> "large"));
	}
}
