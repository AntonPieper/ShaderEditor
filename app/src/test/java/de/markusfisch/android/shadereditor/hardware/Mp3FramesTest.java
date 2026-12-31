package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.app.Application;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class Mp3FramesTest {
	// 72 ms each, of 72 bytes: MPEG 2.5, 8 kbit/s, 8 kHz, one channel.
	public static byte[] frames(int count) {
		var bytes = new byte[72 * count];
		Arrays.fill(bytes, (byte) 0x55);
		for (int i = 0; i < count; ++i) {
			System.arraycopy(new byte[]{(byte) 0xff, (byte) 0xe3, 0x18,
					(byte) 0xc0}, 0, bytes, 72 * i, 4);
		}
		return bytes;
	}

	private static long micros(byte[]... parts) throws IOException {
		var all = new ByteArrayOutputStream();
		for (byte[] part : parts) {
			all.write(part);
		}
		return Mp3Frames.micros(new ByteArrayInputStream(all.toByteArray()),
				new CancellationSignal());
	}

	private static byte[] frame(int header, int size) {
		var frame = new byte[size];
		for (int i = 0; i < 4; ++i) {
			frame[i] = (byte) (header >>> 24 - 8 * i);
		}
		return frame;
	}

	@Test
	public void theFramesOfAnyBitrateCount() throws IOException {
		assertEquals(720000, micros(frames(10)));
		// Of 128, 320 and 32 kbit/s with 44100 Hz, one of them padded.
		assertEquals(4 * 1152 * 1000000L / 44100, micros(changing()));
	}

	private static byte[] changing() throws IOException {
		var all = new ByteArrayOutputStream();
		all.write(frame(0xfffb9000, 417));
		all.write(frame(0xfffb9200, 418));
		all.write(frame(0xfffbe000, 1044));
		all.write(frame(0xfffb1000, 104));
		return all.toByteArray();
	}

	// Zeros behind a tag, a tag's footer, a file cut in a frame.
	@Test
	public void itNeedNotBeginWithAFrame() throws IOException {
		long whole = 4 * 1152 * 1000000L / 44100;
		assertEquals(whole, micros(new byte[1000], changing()));
		assertEquals(whole, micros(new byte[]{'I', 'D', '3', 4, 0, 0x10, 0,
				0, 0, 2, 1, 1, '3', 'D', 'I', 4, 0, 0x10, 0, 0, 0, 2},
				changing()));
		assertEquals(whole, micros(Arrays.copyOfRange(changing(), 200, 417),
				changing()));
		// What only looks like a header has no frames behind it.
		assertEquals(whole, micros(frame(0xfffbe000, 7), changing()));
		assertEquals(0, micros(new byte[200000], changing()));
	}

	@Test
	public void whatIsNoFrameIsSkipped() throws IOException {
		var tag = new byte[10 + 300];
		System.arraycopy(new byte[]{'I', 'D', '3', 3, 0, 0, 0, 0, 2, 44}, 0,
				tag, 0, 10);
		var last = new byte[128];
		System.arraycopy(new byte[]{'T', 'A', 'G'}, 0, last, 0, 3);
		assertEquals(720000, micros(tag, frames(4), new byte[333], frames(6),
				last));
		// Android looks no further.
		assertEquals(288000, micros(frames(4), new byte[200000], frames(6)));
	}

	@Test
	public void whatSaysItsLengthIsNotCounted() throws IOException {
		var first = frame(0xfffb9000, 417);
		System.arraycopy(new byte[]{'X', 'i', 'n', 'g', 0, 0, 0, 1, 0, 0, 1,
				0}, 0, first, 36, 12);
		assertEquals(0, micros(first, changing()));
		// Without the number Android guesses too.
		first[43] = 0;
		assertEquals(5 * 1152 * 1000000L / 44100, micros(first,
				changing()));
	}

	@Test
	public void anotherFileHasNone() throws IOException {
		assertEquals(0, micros());
		assertEquals(0, micros(new byte[]{'R', 'I', 'F', 'F'}, frames(3)));
		assertEquals(0, micros(new byte[]{'I', 'D', '3', 3, 0, 0, 1, 1, 1, 1}));
	}

	@Test
	public void itEndsWhenItIsCancelled() {
		var signal = new CancellationSignal();
		signal.cancel();
		assertThrows(OperationCanceledException.class, () -> Mp3Frames.micros(
				new ByteArrayInputStream(frames(3)), signal));
	}
}
