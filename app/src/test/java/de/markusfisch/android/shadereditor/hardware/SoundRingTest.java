package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

public class SoundRingTest {
	private static short[] ramp(int from, int count) {
		var block = new short[count];
		for (int i = 0; i < count; ++i) {
			block[i] = (short) (from + i);
		}
		return block;
	}

	@Test
	public void theNewestComeLastAndWhatIsMissingIsSilence() {
		var ring = new SoundRing(16, 4);
		var target = new float[6];
		assertEquals(0, ring.newest(target));
		assertArrayEquals(new float[6], target, 0f);
		ring.append(new short[]{16384, -32768, 8192}, 3);
		assertEquals(3, ring.newest(target));
		assertArrayEquals(new float[]{0, 0, 0, .5f, -1f, .25f}, target, 0f);
	}

	@Test
	public void theOldestAreForgottenWhenTheRingIsFull() {
		var ring = new SoundRing(8, 4);
		for (int i = 0; i < 5; ++i) {
			ring.append(ramp(i * 3, 3), 3);
		}
		var target = new float[4];
		assertEquals(15, ring.newest(target));
		assertArrayEquals(new float[]{11 / 32768f, 12 / 32768f, 13 / 32768f,
				14 / 32768f}, target, 0f);
	}

	// What micAmplitude was: the mean absolute value of one read of the
	// recorder's buffer, divided by the largest sample.
	@Test
	public void amplitudeIsWhatOneReadOfTheWindowGave() {
		int window = 1792;
		var ring = new SoundRing(4096, window);
		var block = new short[256];
		var all = new short[window * 3];
		for (int i = 0; i < all.length; ++i) {
			all[i] = (short) ((i * 7919) % 65536 - 32768);
		}
		for (int read = 0; read < 3; ++read) {
			float amplitude = 0f;
			for (int at = 0; at < window; at += block.length) {
				System.arraycopy(all, read * window + at, block, 0, block.length);
				amplitude = ring.append(block, block.length);
			}
			long sum = 0;
			for (int i = 0; i < window; ++i) {
				sum += Math.abs(all[read * window + i]);
			}
			float today = ((float) sum / window) / (float) Short.MAX_VALUE;
			assertEquals(today, amplitude, 0f);
		}
	}

	@Test
	public void amplitudeOfFewerSamplesIsTheirMeanAndOfNoneIsZero() {
		var ring = new SoundRing(4096, 1792);
		assertEquals(0f, ring.append(new short[0], 0), 0f);
		assertEquals(.5f * 32768 / 32767, ring.append(new short[]{-16384, 16384}, 2), 0f);
	}

	// The reader never waits for the writer and never gets a mixture of
	// two moments: every copy is a run of consecutive samples.
	@Test
	public void aCopyWhileTheWriterWritesIsOneRun() throws Exception {
		var ring = new SoundRing(4096, 1792);
		var done = new AtomicBoolean();
		var writer = new Thread(() -> {
			var block = new short[256];
			for (int from = 0; !done.get(); from += block.length) {
				for (int i = 0; i < block.length; ++i) {
					block[i] = (short) ((from + i) & 0x7fff);
				}
				ring.append(block, block.length);
			}
		});
		writer.start();
		try {
			var target = new float[2048];
			for (int copy = 0; copy < 20000; ++copy) {
				long end = ring.newest(target);
				if (end < target.length) {
					continue;
				}
				for (int i = 1; i < target.length; ++i) {
					int a = Math.round(target[i - 1] * 32768f);
					int b = Math.round(target[i] * 32768f);
					assertTrue("copy " + copy + " at " + i,
							b == ((a + 1) & 0x7fff));
				}
			}
		} finally {
			done.set(true);
			writer.join();
		}
	}
}
