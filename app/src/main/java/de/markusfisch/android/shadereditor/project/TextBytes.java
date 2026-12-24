package de.markusfisch.android.shadereditor.project;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * A {@link Text} as the UTF-8 bytes of a file, written line by line in
 * chunks of a few KiB, so no array of the whole text is made.
 */
final class TextBytes {
	private TextBytes() {
	}

	// Lines joined by '\n', with the bytes String.getBytes makes, so a lone
	// surrogate becomes '?'. out is flushed, not closed.
	static void write(Text text, OutputStream out) throws IOException {
		write(text, "\n", out);
	}

	/** Whether most lines of bytes end at "\r\n". */
	static boolean endsWithCr(byte[] bytes) {
		int more = 0;
		for (int i = 0; i < bytes.length; ++i) {
			if (bytes[i] == '\n') {
				more += i > 0 && bytes[i - 1] == '\r' ? 1 : -1;
			}
		}
		return more > 0;
	}

	// The lines joined by end.
	static void write(Text text, String end, OutputStream out)
			throws IOException {
		Writer writer = new OutputStreamWriter(new FilterOutputStream(out) {
			@Override
			public void write(byte[] b, int off, int len) throws IOException {
				out.write(b, off, len);
			}

			@Override
			public void close() throws IOException {
				out.flush();
			}
		}, StandardCharsets.UTF_8);
		for (int i = 0, lines = text.lineCount(); i < lines; ++i) {
			if (i > 0) {
				writer.write(end);
			}
			writer.write(text.line(i));
		}
		// Only closing ends the input, so a trailing surrogate is written.
		writer.close();
	}

	// Null for more than limit bytes.
	static byte[] of(Text text, long limit) {
		if (text.length() > limit) {
			return null;
		}
		byte[] ascii = Room.whole(text.length(), () -> ascii(text));
		if (ascii != null) {
			return ascii;
		}
		try {
			long length = length(text);
			if (length > limit) {
				return null;
			}
			ByteBuffer bytes = Room.whole(length,
					() -> ByteBuffer.allocate((int) length));
			write(text, new OutputStream() {
				@Override
				public void write(int b) {
					bytes.put((byte) b);
				}

				@Override
				public void write(byte[] b, int off, int len) {
					bytes.put(b, off, len);
				}
			});
			return bytes.array();
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	// Null where it has another character.
	private static byte[] ascii(Text text) {
		byte[] bytes = new byte[text.length()];
		int at = 0;
		for (Text.Cursor lines = text.cursor(0); ; ) {
			String line = lines.line();
			for (int i = 0, n = line.length(); i < n; ++i) {
				char c = line.charAt(i);
				if (c > 0x7f) {
					return null;
				}
				bytes[at++] = (byte) c;
			}
			if (!lines.next()) {
				return bytes;
			}
			bytes[at++] = '\n';
		}
	}

	static long length(Text text) throws IOException {
		long[] length = {0};
		write(text, new OutputStream() {
			@Override
			public void write(int b) {
				++length[0];
			}

			@Override
			public void write(byte[] b, int off, int len) {
				length[0] += len;
			}
		});
		return length[0];
	}
}
