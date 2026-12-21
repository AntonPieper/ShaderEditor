package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** When all folders are read again, whatever level is shown. */
public class RereadsTest {
	@Test
	public void aWalkIsDueUntilItCanBeTaken() {
		Rereads rereads = new Rereads();
		assertNull(rereads.due(false));
		assertEquals(false, rereads.due(true));
		assertNull(rereads.due(true));
	}

	// A rename in all shaders: the level lists no folder, so nothing
	// but the one who knows asks for the walk, and it follows the deed.
	@Test
	public void aDeedIsFollowedByTheWalkItAsksFor() {
		Rereads rereads = new Rereads();
		rereads.due(true);
		rereads.deed();
		rereads.stale();
		assertEquals(true, rereads.due(true));
		// Once: the next change in the background does not follow.
		rereads.stale();
		assertEquals(false, rereads.due(true));
	}

	@Test
	public void aChangeBeforeTheProjectIsOpenStaysDue() {
		Rereads rereads = new Rereads();
		rereads.due(true);
		rereads.deed();
		rereads.stale();
		assertNull(rereads.due(false));
		assertEquals(true, rereads.due(true));
	}
}
