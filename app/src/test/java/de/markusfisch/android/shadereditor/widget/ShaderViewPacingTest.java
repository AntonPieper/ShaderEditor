package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.opengl.GLSurfaceView;

import org.junit.Test;

// When a frame rate limit asks for frames, and when it must not: F1, a
// detached view keeps no callback, which would keep the view.
public class ShaderViewPacingTest {
	private static final int ALWAYS = GLSurfaceView.RENDERMODE_CONTINUOUSLY;
	private static final int ON_DEMAND = GLSurfaceView.RENDERMODE_WHEN_DIRTY;

	@Test
	public void aLimitAsksForFramesOnlyWhileTheViewIsShown() {
		assertTrue(ShaderView.paces(false, 15, true, true));
		// Detached without a pause first.
		assertFalse(ShaderView.paces(false, 15, true, false));
		assertFalse(ShaderView.paces(false, 15, false, true));
		assertFalse(ShaderView.paces(true, 15, true, true));
		// No limit.
		assertFalse(ShaderView.paces(false, 0, true, true));
	}

	// The user's limit holds, higher or lower; without one the file's.
	@Test
	public void theChosenLimitHoldsElseTheFiles() {
		assertEquals(0, ShaderView.limit(0, 0));
		assertEquals(20, ShaderView.limit(0, 20));
		assertEquals(15, ShaderView.limit(15, 0));
		assertEquals(15, ShaderView.limit(15, 20));
		assertEquals(60, ShaderView.limit(60, 20));
	}

	@Test
	public void theRenderModeFollowsTheLimitAndPause() {
		assertEquals(ON_DEMAND, ShaderView.renderMode(false, 15, false));
		assertEquals(ON_DEMAND, ShaderView.renderMode(true, 0, false));
		assertEquals(ALWAYS, ShaderView.renderMode(false, 0, false));
		// A picture that rests.
		assertEquals(ON_DEMAND, ShaderView.renderMode(false, 0, true));
	}

	@Test
	public void onlyWhatIsTooSlowYieldsToWhatMoves() {
		assertTrue(ShaderView.isSlow(10, 0));
		assertTrue(ShaderView.isSlow(39, 0));
		assertFalse(ShaderView.isSlow(40, 0));
		assertFalse(ShaderView.isSlow(60, 0));
		// None is known, or it draws only on a change.
		assertFalse(ShaderView.isSlow(0, 0));
		// As few as asked for; and fewer.
		assertFalse(ShaderView.isSlow(15, 15));
		assertFalse(ShaderView.isSlow(29, 30));
		assertTrue(ShaderView.isSlow(12, 30));
	}
}
