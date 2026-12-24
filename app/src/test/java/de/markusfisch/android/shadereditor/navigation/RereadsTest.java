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
		assertEquals(false, follows(rereads));
		assertNull(rereads.due(true));
	}

	// A rename in all shaders: the level lists no folder, so nothing
	// but the one who knows asks for the walk, and it follows the deed.
	@Test
	public void aDeedIsFollowedByTheWalkItAsksFor() {
		Rereads rereads = new Rereads();
		follows(rereads);
		rereads.deed();
		rereads.stale();
		assertEquals(true, follows(rereads));
		// Once: the next change in the background does not follow.
		rereads.stale();
		assertEquals(false, follows(rereads));
	}

	@Test
	public void aChangeBeforeTheProjectIsOpenStaysDue() {
		Rereads rereads = new Rereads();
		follows(rereads);
		rereads.deed();
		rereads.stale();
		assertNull(rereads.due(false));
		assertEquals(true, follows(rereads));
	}

	// A walk replaced on its way never ends: the deed is not lost with it.
	@Test
	public void theWalkThatReplacesAFollowingOneFollows() {
		Rereads rereads = new Rereads();
		follows(rereads);
		rereads.deed();
		rereads.stale();
		rereads.due(true);
		rereads.stale();
		assertEquals(true, follows(rereads));
	}

	// Nor does one that was asked before the deed take it.
	@Test
	public void aWalkAskedBeforeADeedLeavesItToTheNext() {
		Rereads rereads = new Rereads();
		int before = rereads.due(true);
		rereads.deed();
		assertEquals(false, rereads.follows(before));
		rereads.stale();
		assertEquals(true, follows(rereads));
	}

	private static boolean follows(Rereads rereads) {
		return rereads.follows(rereads.due(true));
	}
}
