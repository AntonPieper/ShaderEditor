package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class RoomTest {
	// As while large pictures are decoded: a small shader still runs.
	@Test
	public void aSmallTextFitsWhereALargeOneDoesNot() {
		RoomKept.small(() -> {
			assertEquals("small", Room.whole(1024, () -> "small"));
			assertThrows(OutOfMemoryError.class,
					() -> Room.whole(2 << 20, () -> "large"));
		});
	}
}
