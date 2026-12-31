package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;

public class MicInputListenerTest {
	private static final int BLOCK = MicInputListener.BLOCK;

	// A microphone that gives a block when the test says. Nothing waits
	// for a time: the thread's own reads and ends are what the test waits
	// for.
	private static final class Fake implements MicInputListener.Opener {
		final List<String> events = Collections.synchronizedList(new ArrayList<>());
		// Released every time a read starts, and when a recorder stops.
		final Semaphore reading = new Semaphore(0);
		final Semaphore stopped = new Semaphore(0);
		final BlockingQueue<short[]> blocks = new LinkedBlockingQueue<>();
		volatile boolean allowed = true;
		volatile boolean free = true;

		@Override
		public boolean allowed() {
			return allowed;
		}

		@Nullable
		@Override
		public MicInputListener.Recorder open() {
			events.add("open");
			if (!free) {
				return null;
			}
			return new MicInputListener.Recorder() {
				@Override
				public int read(@NonNull short[] block, int count) {
					reading.release();
					try {
						var next = blocks.take();
						if (next.length == 0) {
							return -1;
						}
						System.arraycopy(next, 0, block, 0, count);
						return count;
					} catch (InterruptedException e) {
						return -1;
					}
				}

				@Override
				public void stop() {
					events.add("stop");
					stopped.release();
				}
			};
		}

		@Override
		public int rate() {
			return 44100;
		}

		@Override
		public int window() {
			return 1792;
		}

		// A block, and when the thread is back to read the next.
		void give(short value) throws InterruptedException {
			var block = new short[BLOCK];
			java.util.Arrays.fill(block, value);
			blocks.add(block);
			reading.acquire();
		}
	}

	@Test
	public void readsBlocksIntoTheRingAndTellsTheAmplitude() throws Exception {
		var fake = new Fake();
		var mic = new MicInputListener(fake);
		assertFalse(mic.isRecording());
		assertTrue(mic.register());
		fake.reading.acquire();
		assertTrue(mic.isRecording());
		fake.give((short) 16384);
		assertEquals(BLOCK, mic.ring().written());
		fake.give((short) 16384);
		var amplitude = new float[1];
		mic.sample.read(amplitude);
		assertEquals(16384f / 32767f, amplitude[0], 0f);
		var newest = new float[2048];
		mic.ring().newest(newest);
		assertEquals(.5f, newest[2047], 0f);
		assertEquals(0f, newest[2047 - 2 * BLOCK], 0f);
		mic.end();
		fake.blocks.add(new short[BLOCK]);
		fake.stopped.acquire();
	}

	@Test
	public void restingEndsTheReadAndTheSamplesStay() throws Exception {
		var fake = new Fake();
		var mic = new MicInputListener(fake);
		mic.register();
		fake.reading.acquire();
		fake.give((short) 8192);
		mic.unregister();
		// A read under way gives its block: it is not taken.
		fake.blocks.add(new short[BLOCK]);
		fake.stopped.acquire();
		assertFalse(mic.isRecording());
		assertEquals(BLOCK, mic.ring().written());
		// No other thing opens it while it rests, a retry least of all.
		assertTrue(mic.register());
		assertEquals(List.of("open", "stop"), fake.events);
		// And on again: the old recorder is released before the new opens.
		assertTrue(mic.resume());
		fake.reading.acquire();
		assertEquals(List.of("open", "stop", "open"), fake.events);
		fake.give((short) 8192);
		assertEquals(2 * BLOCK, mic.ring().written());
		mic.end();
		fake.blocks.add(new short[BLOCK]);
		fake.stopped.acquire();
	}

	@Test
	public void restingAndWakingAtOnceOpensOneAfterTheOtherNeverTwo() throws Exception {
		var fake = new Fake();
		var mic = new MicInputListener(fake);
		for (int round = 0; round < 50; ++round) {
			mic.register();
			mic.unregister();
			mic.resume();
		}
		mic.end();
		// Enough blocks for every thread that opened, so each ends.
		for (int i = 0; i < 100; ++i) {
			fake.blocks.add(new short[BLOCK]);
		}
		mic.reader().join();
		// Every recorder that was opened is stopped, none twice, and a
		// recorder is opened only when the one before has stopped.
		int open = 0;
		int opened = 0;
		synchronized (fake.events) {
			for (var event : fake.events) {
				open += event.equals("open") ? 1 : -1;
				opened += event.equals("open") ? 1 : 0;
				assertTrue(open <= 1);
			}
		}
		assertEquals(0, open);
	}

	@Test
	public void anotherAppRecordingLeavesItSilentAndATryAfterItEndedReads() throws Exception {
		var fake = new Fake();
		fake.free = false;
		var mic = new MicInputListener(fake);
		assertTrue(mic.register());
		// The thread that failed ends; the next try is a new thread.
		mic.reader().join();
		assertFalse(mic.isRecording());
		fake.free = true;
		assertTrue(mic.register());
		fake.reading.acquire();
		assertTrue(mic.isRecording());
		mic.end();
		fake.blocks.add(new short[BLOCK]);
		fake.stopped.acquire();
	}

	@Test
	public void withoutPermissionNothingOpensUntilItIsThereAndItIsAskedAgain() throws Exception {
		var fake = new Fake();
		fake.allowed = false;
		var mic = new MicInputListener(fake);
		assertFalse(mic.register());
		assertEquals(List.of(), fake.events);
		fake.allowed = true;
		assertTrue(mic.register());
		fake.reading.acquire();
		assertTrue(mic.isRecording());
		// Asked twice by two events: one microphone.
		assertTrue(mic.register());
		mic.end();
		fake.blocks.add(new short[BLOCK]);
		fake.stopped.acquire();
		assertEquals(List.of("open", "stop"), fake.events);
	}

	@Test
	public void theSecondOpensOnlyWhileTheFirstRecords() throws Exception {
		var first = new Fake();
		first.free = false;
		var second = new Fake();
		var mic = new MicInputListener(first);
		var other = new MicInputListener(second, mic);
		mic.register();
		assertTrue(other.register());
		other.reader().join();
		assertEquals(List.of(), second.events);
		assertTrue(other.failedToOpen());
		first.free = true;
		mic.register();
		other.register();
		second.reading.acquire();
		assertTrue(mic.isRecording());
		assertFalse(other.failedToOpen());
		mic.end();
		other.end();
		first.blocks.add(new short[BLOCK]);
		second.blocks.add(new short[BLOCK]);
		first.stopped.acquire();
		second.stopped.acquire();
	}

	@Test
	public void aFailedDeviceEndsTheReadAndIsOpenedAgain() throws Exception {
		var fake = new Fake();
		var mic = new MicInputListener(fake);
		mic.register();
		fake.reading.acquire();
		fake.blocks.add(new short[0]);
		fake.stopped.acquire();
		assertFalse(mic.isRecording());
		assertTrue(mic.register());
		fake.reading.acquire();
		assertTrue(mic.isRecording());
		assertEquals(List.of("open", "stop", "open"), fake.events);
		mic.end();
		fake.blocks.add(new short[BLOCK]);
		fake.stopped.acquire();
	}

	@Test
	public void afterTheEndNothingStartsAgain() throws Exception {
		var fake = new Fake();
		var mic = new MicInputListener(fake);
		mic.end();
		assertFalse(mic.register());
		assertFalse(mic.resume());
		assertEquals(List.of(), fake.events);
	}
}
