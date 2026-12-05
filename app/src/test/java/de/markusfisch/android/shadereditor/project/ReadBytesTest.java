package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

public class ReadBytesTest {
	@Test
	public void readsExactLength() throws IOException {
		assertArrayEquals(bytes(1000), read(1000, 1000, 5000));
	}

	@Test
	public void returnsWhatThereIsWhenShorterThanLength()
			throws IOException {
		assertArrayEquals(bytes(700), read(700, 1000, 5000));
	}

	@Test
	public void readsOnWhenLongerThanLength() throws IOException {
		assertArrayEquals(bytes(20000), read(20000, 1000, 50000));
	}

	@Test
	public void readsToLimitWhenLongerThanLength() throws IOException {
		assertArrayEquals(bytes(5000), read(5000, 1000, 5000));
	}

	@Test
	public void refusesPastLimitWhenLongerThanLength() throws IOException {
		assertNull(read(5001, 1000, 5000));
	}

	@Test
	public void readsUnknownLength() throws IOException {
		assertArrayEquals(bytes(20000), read(20000, 0, 50000));
		assertArrayEquals(bytes(20000), read(20000, -1, 50000));
	}

	@Test
	public void refusesPastLimitWithUnknownLength() throws IOException {
		assertNull(read(5001, 0, 5000));
		assertNull(read(5001, -1, 5000));
	}

	@Test
	public void readsLengthOverLimitWhenTheBytesFit() throws IOException {
		assertArrayEquals(bytes(4000), read(4000, 9000, 5000));
	}

	@Test
	public void refusesLengthOverLimitWhenTheBytesDoNot()
			throws IOException {
		assertNull(read(5001, 9000, 5000));
	}

	@Test
	public void readsEmptyStream() throws IOException {
		assertArrayEquals(new byte[0], read(0, 1000, 5000));
		assertArrayEquals(new byte[0], read(0, 0, 5000));
		assertArrayEquals(new byte[0], read(0, -1, 5000));
	}

	@Test
	public void readsHugeLengthWithoutAllocatingIt() throws IOException {
		assertArrayEquals(bytes(3000),
				read(3000, Long.MAX_VALUE, Long.MAX_VALUE));
	}

	// Reads count bytes through a stream that gives at most 7 at a time.
	private static byte[] read(int count, long length, long limit)
			throws IOException {
		return DirectoryProjectFiles.readBytes(
				new ShortReads(bytes(count)), length, limit);
	}

	private static byte[] bytes(int count) {
		byte[] bytes = new byte[count];
		for (int i = 0; i < count; ++i) {
			bytes[i] = (byte) (i * 31 + 7);
		}
		return bytes;
	}

	private static final class ShortReads extends InputStream {
		private final ByteArrayInputStream in;

		ShortReads(byte[] bytes) {
			in = new ByteArrayInputStream(bytes);
		}

		@Override
		public int read() {
			return in.read();
		}

		@Override
		public int read(byte[] b, int off, int len) {
			return in.read(b, off, Math.min(len, 7));
		}
	}
}
