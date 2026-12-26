package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

public class CaptureJoinTest {
	private static final int WINDOW = 256;

	private static byte[] noise(int count) {
		var bytes = new byte[count];
		new Random(7).nextBytes(bytes);
		return bytes;
	}

	// The window that ends at sample end of the stream.
	private static byte[] at(byte[] stream, int end) {
		return Arrays.copyOfRange(stream, end - WINDOW, end);
	}

	@Test
	public void windowsThatOverlapAreJoinedIntoTheStream() {
		var stream = noise(4000);
		var join = new CaptureJoin(WINDOW);
		assertEquals(WINDOW, join.add(at(stream, 1000), 100));
		var given = new byte[1900];
		int end = 1000;
		int filled = 0;
		// The estimate is off by some in both directions.
		for (int step : new int[]{100, 37, 200, 0, 224, 90}) {
			end += step;
			int added = join.add(at(stream, end), step + 13);
			assertEquals(step, added);
			System.arraycopy(stream, end - added, given, filled, added);
			filled += added;
		}
		assertArrayEquals(Arrays.copyOfRange(stream, 1000, end),
				Arrays.copyOf(given, filled));
	}

	@Test
	public void aWindowThatDoesNotOverlapIsTakenWhole() {
		var stream = noise(4000);
		var join = new CaptureJoin(WINDOW);
		join.add(at(stream, 1000), 0);
		assertEquals(WINDOW, join.add(at(stream, 2000), WINDOW));
		assertEquals(50, join.add(at(stream, 2050), 50));
	}

	@Test
	public void aWindowOlderThanTheLastHasNothingNew() {
		var stream = noise(4000);
		var join = new CaptureJoin(WINDOW);
		join.add(at(stream, 1000), 0);
		join.add(at(stream, 1100), 100);
		assertEquals(0, join.add(at(stream, 1080), 10));
		assertEquals(40, join.add(at(stream, 1140), 40));
	}

	@Test
	public void silenceGoesOnAtThePaceOfTheClock() {
		var join = new CaptureJoin(WINDOW);
		var silence = new byte[WINDOW];
		Arrays.fill(silence, (byte) 128);
		assertEquals(96, join.add(silence, 96));
		assertEquals(0, join.add(silence, 0));
	}

	@Test
	public void theRecorderGivesEveryNewSampleOnce() {
		var stream = noise(4000);
		var end = new int[]{1000};
		var tap = new PlaybackCapture.Tap() {
			boolean released;

			@Override
			public int size() {
				return WINDOW;
			}

			@Override
			public int rate() {
				return 1000;
			}

			@Override
			public boolean capture(byte[] window) {
				System.arraycopy(at(stream, end[0]), 0, window, 0, WINDOW);
				return end[0] < 1300;
			}

			@Override
			public void release() {
				released = true;
			}
		};
		// 1000 samples a second, and 100 ms from one capture to the next.
		var time = new long[1];
		var recorder = PlaybackCapture.recorder(() -> tap,
				() -> time[0] += 100_000_000L);
		var block = new short[200];
		assertEquals(200, recorder.read(block, 200));
		assertEquals((byte) (block[0] >> 8) + 128 & 0xff,
				stream[1000 - WINDOW] & 0xff);
		assertEquals(56, recorder.read(block, 200));
		end[0] = 1100;
		assertEquals(100, recorder.read(block, 200));
		assertEquals(((stream[1000] & 0xff) - 128) << 8, block[0]);
		// A failure after samples opens another, one before any ends it.
		end[0] = 1300;
		assertEquals(0, recorder.read(block, 200));
		assertEquals(true, tap.released);
		assertEquals(-1, recorder.read(block, 200));
		recorder.stop();
		assertEquals(true, tap.released);
	}
}
