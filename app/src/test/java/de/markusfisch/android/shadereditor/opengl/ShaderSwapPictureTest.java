package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import de.markusfisch.android.shadereditor.opengl.ShaderSwapTest.FakeBuild;

// The picture a failed build leaves on screen belongs to what it was
// built from. Here a shader's first letter is its picture: m1 and m2 are
// edits of one file, n1 is another file.
public class ShaderSwapPictureTest {
	private final ShaderSwap<String, FakeBuild> swap = new ShaderSwap<>(
			(a, b) -> a.charAt(0) == b.charAt(0));

	// Run m, then open n, which does not build: black and n's errors,
	// never m's picture under n's name.
	@Test
	public void anotherFileThatFailsEndsThePictureShown() {
		var m = buildAndSwap("m1");
		swap.offer("n1");
		var n = swap.take();
		assertTrue(swap.failed(n));
		assertTrue(swap.report(n));
		assertNull(swap.current());
		assertNull(swap.currentRevision());
		assertTrue(m.released);
		assertFalse(swap.canDraw(1));
		assertNull(swap.take());
	}

	// While m is edited, the last edit that built keeps drawing.
	@Test
	public void anEditThatFailsKeepsThePictureOfItsFile() {
		var m = buildAndSwap("m1");
		swap.offer("m2");
		assertFalse(swap.failed(swap.take()));
		assertSame(m, swap.current());
		assertFalse(m.released);
	}

	// The same when n links but cannot upload or make its targets.
	@Test
	public void anotherFileWhoseBuildCannotCompleteEndsThePictureShown() {
		var m = buildAndSwap("m1");
		build("n1", false);
		var failed = swap.nextFailed();
		assertNotNull(failed);
		assertEquals("n1", failed.shader());
		assertNull(swap.current());
		assertTrue(m.released);
	}

	// A failure that a newer request already superseded decides nothing:
	// m was asked for again.
	@Test
	public void aSupersededFailureKeepsThePictureShown() {
		var m = buildAndSwap("m1");
		swap.offer("n1");
		var n = swap.take();
		swap.offer("m2");
		assertFalse(swap.failed(n));
		assertSame(m, swap.current());
		assertFalse(m.released);
	}

	// After the context was lost, m is not built again when n, asked for
	// since, fails.
	@Test
	public void theLastPictureOfAnotherFileIsNotBuiltAgainAfterTheContextWasLost() {
		buildAndSwap("m1");
		swap.contextLost();
		swap.offer("n1");
		var n = swap.take();
		assertEquals("n1", n.shader());
		assertFalse(swap.failed(n));
		assertNull(swap.take());
		assertNull(swap.current());
	}

	// But an edit of m that fails then still gets m back.
	@Test
	public void theLastPictureOfTheSameFileIsBuiltAgainAfterTheContextWasLost() {
		buildAndSwap("m1");
		swap.contextLost();
		swap.offer("m2");
		swap.failed(swap.take());
		var fallback = swap.take();
		assertNotNull(fallback);
		assertEquals("m1", fallback.shader());
	}

	// The screen is turned while m2 has an error: the new engine, which
	// never drew, shows m1 as the one before it did, and says so.
	@Test
	public void theNextEngineDrawsTheLastPictureWhenTheEditFails() {
		swap.offer("m2", "m1");
		var m2 = swap.take();
		assertEquals("m2", m2.shader());
		swap.failed(m2);
		assertTrue(swap.report(m2));
		assertFalse(swap.showsEarlier());
		var earlier = swap.take();
		assertNotNull(earlier);
		assertEquals("m1", earlier.shader());
		swap.built(earlier, new FakeBuild("m1", true));
		assertNotNull(swap.swapIfComplete());
		assertFalse(swap.report(swap.currentRevision()));
		assertTrue(swap.showsEarlier());
		assertEquals("m1", swap.drew());
		// The repair draws as any edit does.
		buildAndSwap("m3");
		swap.report(swap.currentRevision());
		assertFalse(swap.showsEarlier());
	}

	// Without an error nothing but the newest is built, and the picture
	// before is let go of once it draws.
	@Test
	public void theNextEngineBuildsOnlyTheNewestWhenItBuilds() {
		swap.offer("m2", "m1");
		var m2 = swap.take();
		assertEquals("m2", m2.shader());
		swap.built(m2, new FakeBuild("m2", true));
		assertNull(swap.take());
		assertNotNull(swap.swapIfComplete());
		assertNull(swap.take());
		assertEquals("m2", swap.drew());
		assertEquals(swap.requested(), swap.currentRevision().number());
	}

	// Another file runs meanwhile and fails: never m's picture.
	@Test
	public void theNextEngineDoesNotDrawThePictureOfAnotherFile() {
		swap.offer("n1", "m1");
		swap.failed(swap.take());
		assertNull(swap.take());
		assertNull(swap.drew());
	}

	// Turned again before anything was built, or typed on: m1 stays.
	@Test
	public void thePictureBeforeOutlivesAnEngineThatDrewNothing() {
		swap.offer("m2", "m1");
		assertEquals("m1", swap.drew());
		swap.offer("m3");
		swap.failed(swap.take());
		assertEquals("m1", swap.take().shader());
	}

	// An engine that draws has the newer picture itself.
	@Test
	public void anEngineThatDrewKeepsItsOwnPicture() {
		var m2 = buildAndSwap("m2");
		swap.offer("m3", "m1");
		swap.failed(swap.take());
		assertNull(swap.take());
		assertSame(m2, swap.current());
		swap.contextLost();
		swap.offer("m4", "m1");
		swap.failed(swap.take());
		assertEquals("m2", swap.take().shader());
	}

	// m was left with an error, n ran, and m is opened again: n's picture
	// goes and m1 comes back, as the last that worked.
	@Test
	public void aFileOpenedAgainWithItsErrorDrawsItsLastPicture() {
		buildAndSwap("m1");
		var n = buildAndSwap("n1");
		swap.offer("m2", "m1");
		var m2 = swap.take();
		assertEquals("m2", m2.shader());
		assertTrue(swap.failed(m2));
		assertTrue(swap.report(m2));
		assertTrue(n.released);
		var earlier = swap.take();
		assertNotNull(earlier);
		assertEquals("m1", earlier.shader());
		swap.built(earlier, new FakeBuild("m1", true));
		assertNotNull(swap.swapIfComplete());
		assertTrue(swap.showsEarlier());
	}

	// Left again before the engine came to it: m1 is still m's, and n goes
	// on with its own.
	@Test
	public void aFileLeftAgainAtOnceKeepsItsLastPicture() {
		var n = buildAndSwap("n1");
		swap.offer("m2", "m1");
		assertEquals("m1", swap.drew());
		swap.offer("n2", "n1");
		assertEquals("n1", swap.drew());
		assertFalse(swap.failed(swap.take()));
		assertNull(swap.take());
		assertSame(n, swap.current());
	}

	// The context is lost while n still draws and m waits.
	@Test
	public void aLostContextKeepsTheLastPictureOfTheFileThatWaits() {
		buildAndSwap("n1");
		swap.offer("m2", "m1");
		swap.contextLost();
		swap.failed(swap.take());
		var earlier = swap.take();
		assertNotNull(earlier);
		assertEquals("m1", earlier.shader());
	}

	// Back from another screen that cost the context: it is the last
	// picture that worked again.
	@Test
	public void thePictureBuiltAgainAfterTheContextWasLostIsAnEarlierOne() {
		buildAndSwap("m1");
		swap.report(swap.currentRevision());
		assertFalse(swap.showsEarlier());
		swap.offer("m2");
		var m2 = swap.take();
		swap.failed(m2);
		swap.report(m2);
		swap.contextLost();
		assertEquals("m1", swap.drew());
		m2 = swap.take();
		swap.failed(m2);
		swap.report(m2);
		swap.built(swap.take(), new FakeBuild("m1", true));
		swap.swapIfComplete();
		assertTrue(swap.showsEarlier());
	}

	@NonNull
	private FakeBuild build(@NonNull String shader, boolean complete) {
		swap.offer(shader);
		var revision = swap.take();
		assertNotNull(revision);
		var build = new FakeBuild(shader, complete);
		swap.built(revision, build);
		return build;
	}

	@NonNull
	private FakeBuild buildAndSwap(@NonNull String shader) {
		var build = build(shader, true);
		assertSame(build, swap.swapIfComplete());
		return build;
	}
}
