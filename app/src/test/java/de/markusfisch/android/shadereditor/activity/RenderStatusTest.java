package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class RenderStatusTest {
	private static final byte[] HOME = {1};
	private static final byte[] BACK = {2};

	private final List<byte[]> got = new ArrayList<>();

	// The result comes before the GL thread answered.
	@Test
	public void callbackWaitsForTheThumbnailTakenOnLeaving() {
		var status = new PreviewActivity.RenderStatus();
		status.awaitThumbnail();
		status.whenThumbnailTaken(got::add);
		assertTrue(got.isEmpty());

		status.setThumbnail(BACK);
		status.setThumbnail(HOME);

		assertEquals(1, got.size());
		assertArrayEquals(BACK, got.get(0));
	}

	// The GL thread answered before the result came.
	@Test
	public void callbackGetsATakenThumbnailAtOnce() {
		var status = new PreviewActivity.RenderStatus();
		status.awaitThumbnail();
		status.setThumbnail(BACK);

		status.whenThumbnailTaken(got::add);

		assertEquals(1, got.size());
		assertArrayEquals(BACK, got.get(0));
	}

	// Home took one, Back asks again: not the one of Home.
	@Test
	public void leavingAgainWaitsForTheNewThumbnail() {
		var status = new PreviewActivity.RenderStatus();
		status.awaitThumbnail();
		status.setThumbnail(HOME);
		status.awaitThumbnail();

		status.whenThumbnailTaken(got::add);
		assertTrue(got.isEmpty());
		assertArrayEquals(HOME, status.getThumbnail());

		status.setThumbnail(BACK);
		assertEquals(1, got.size());
		assertArrayEquals(BACK, got.get(0));
	}

	// A shader that failed, or left before it drew.
	@Test
	public void nothingDrawnIsAnsweredWithNull() {
		var status = new PreviewActivity.RenderStatus();
		status.awaitThumbnail();
		status.whenThumbnailTaken(got::add);

		status.setThumbnail(null);

		assertEquals(1, got.size());
		assertNull(got.get(0));
	}

	// Another shader was selected before the answer came.
	@Test
	public void resetDropsAWaitingCallback() {
		var status = new PreviewActivity.RenderStatus();
		status.awaitThumbnail();
		status.whenThumbnailTaken(got::add);

		status.reset();
		status.setThumbnail(BACK);

		assertTrue(got.isEmpty());
	}
}
