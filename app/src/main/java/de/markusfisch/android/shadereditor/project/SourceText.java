package de.markusfisch.android.shadereditor.project;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * Intake of shader text: UTF-8, an optional leading BOM, and CRLF or a
 * lone CR normalized to LF. Every original line ending becomes exactly
 * one LF, so line numbers still refer to the original lines.
 */
public final class SourceText {
	private SourceText() {
	}

	// null if bytes are not UTF-8.
	public static String decode(byte[] bytes) {
		StringBuilder text = Room.whole(4L * bytes.length,
				() -> new StringBuilder(bytes.length));
		return read(bytes, (chars, start, end) ->
				text.append(chars, start, end - start)) ? text.toString() : null;
	}

	static boolean isText(byte[] bytes) {
		return read(bytes, (chars, start, end) -> {
		});
	}

	/**
	 * The lines of decode(bytes), without a string of the whole text; the
	 * last one is empty behind a final line ending. null as there.
	 */
	static List<String> split(byte[] bytes) {
		return split(bytes, StandardCharsets.UTF_8.newDecoder());
	}

	static List<String> split(byte[] bytes, CharsetDecoder decoder) {
		List<String> lines = new ArrayList<>();
		// What a piece left of a line that goes on in the next one.
		StringBuilder rest = new StringBuilder();
		Room room = new Room();
		boolean read = read(bytes, decoder, (chars, start, end) -> {
			room.take(2 * (end - start));
			for (int i = start; i < end; ++i) {
				if (chars[i] == '\n') {
					room.take(48);
					lines.add(rest.length() == 0
							? new String(chars, start, i - start)
							: rest.append(chars, start, i - start).toString());
					rest.setLength(0);
					start = i + 1;
				}
			}
			rest.append(chars, start, end - start);
		});
		lines.add(rest.toString());
		return read ? lines : null;
	}

	private interface Piece {
		void read(char[] chars, int start, int end);
	}

	private static boolean read(byte[] bytes, Piece piece) {
		return read(bytes, StandardCharsets.UTF_8.newDecoder(), piece);
	}

	// Tells piece the text a few KiB at a time, its line ends normalized.
	private static boolean read(byte[] bytes, CharsetDecoder decoder,
			Piece piece) {
		decoder.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT);
		ByteBuffer in = ByteBuffer.wrap(bytes);
		char[] chars = new char[Math.min(8192, bytes.length + 2)];
		CharBuffer out = CharBuffer.wrap(chars);
		boolean first = true;
		boolean cr = false;
		CoderResult result;
		do {
			out.clear();
			result = decoder.decode(in, out, true);
			if (result.isUnderflow()) {
				// Android's tells a cut character here, not before.
				result = decoder.flush(out);
			}
			if (result.isError()) {
				return false;
			}
			int start = first && out.position() > 0 && chars[0] == 0xFEFF
					? 1 : 0;
			first = false;
			int end = start;
			for (int i = start; i < out.position(); ++i) {
				char c = chars[i];
				if (c != '\n' || !cr) {
					chars[end++] = c == '\r' ? '\n' : c;
				}
				cr = c == '\r';
			}
			piece.read(chars, start, end);
		} while (result.isOverflow());
		return true;
	}

	/**
	 * Return where the characters a compiler cannot read begin when they
	 * end a line of code right behind a backslash, else -1: such a line
	 * goes on in the next one only when they are left out, and a space in
	 * their place would end it. code is the line without its comments.
	 */
	public static int afterContinuation(String line, String code) {
		int tail = line.length();
		while (tail > 0 && !compilerReads(line.charAt(tail - 1))) {
			--tail;
		}
		return tail < line.length() && tail > 0 && tail <= code.length() &&
				code.charAt(tail - 1) == '\\' ? tail : -1;
	}

	private static boolean compilerReads(char c) {
		return c == '\t' || (c >= 0x20 && c <= 0x7e);
	}

	// A final line ending starts no further line.
	public static List<String> lines(String text) {
		List<String> lines = new ArrayList<>();
		Room room = new Room();
		for (int start = 0, end; start <= text.length(); start = end + 1) {
			end = text.indexOf('\n', start);
			end = end < 0 ? text.length() : end;
			room.take(2 * (end - start) + 48);
			lines.add(text.substring(start, end));
		}
		return withoutEnd(lines);
	}

	// As lines(decode(bytes)), null if they are not UTF-8; the lines
	// themselves of the text the bytes were written from.
	static List<String> lines(ProjectFiles.Content content) {
		Text text = content.text();
		List<String> lines = text != null
				? new ArrayList<>(text.lineCount()) : split(content.bytes());
		for (int i = 0; text != null && i < text.lineCount(); ++i) {
			String line = text.line(i);
			if (!line.isEmpty() && isWrittenOtherwise(line)) {
				line = new String(line.getBytes(StandardCharsets.UTF_8),
						StandardCharsets.UTF_8);
				line = i == 0 && line.charAt(0) == 0xFEFF
						? line.substring(1) : line;
			}
			lines.add(line);
		}
		return lines != null ? withoutEnd(lines) : null;
	}

	// Whether it may read otherwise than it was written: a surrogate
	// without its pair, or a byte order mark.
	private static boolean isWrittenOtherwise(String line) {
		for (int i = 0, n = line.length(); i < n; ++i) {
			char c = line.charAt(i);
			if (Character.isSurrogate(c) || c == 0xFEFF) {
				return true;
			}
		}
		return false;
	}

	private static List<String> withoutEnd(List<String> lines) {
		if (lines.get(lines.size() - 1).isEmpty()) {
			lines.remove(lines.size() - 1);
		}
		return lines;
	}
}
