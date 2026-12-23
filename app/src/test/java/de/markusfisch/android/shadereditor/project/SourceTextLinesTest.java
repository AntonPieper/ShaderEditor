package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Text;

/** The lines read piece by piece are those of the text read whole. */
public class SourceTextLinesTest {
	private static final String[] PARTS = {"a", "float x;", "\n", "\r",
			"\r\n", "\n\n", "\ufeff", "\u00e4", "\u20ac", "\ud83d\ude00",
			"\ud83d", "\ude00", "\u00a0", "\t", " ", "x".repeat(5000)};

	private static String whole(byte[] bytes) {
		String text;
		try {
			text = StandardCharsets.UTF_8.newDecoder().decode(
					ByteBuffer.wrap(bytes)).toString();
		} catch (CharacterCodingException e) {
			return null;
		}
		text = text.startsWith("\ufeff") ? text.substring(1) : text;
		return text.replace("\r\n", "\n").replace('\r', '\n');
	}

	private static List<String> lines(String text) {
		List<String> lines = new ArrayList<>(
				Arrays.asList(text.split("\n", -1)));
		if (lines.get(lines.size() - 1).isEmpty()) {
			lines.remove(lines.size() - 1);
		}
		return lines;
	}

	// Tells what CharsetDecoder lets it keep until flush() no sooner, as
	// Android's does: a character cut at the end, and the second half of a
	// pair there was no room for.
	private static final class LateDecoder extends CharsetDecoder {
		private int cut;
		private char half;

		private LateDecoder() {
			super(StandardCharsets.UTF_8, 1, 1);
		}

		@Override
		protected CoderResult decodeLoop(ByteBuffer in, CharBuffer out) {
			while (in.hasRemaining()) {
				if (!out.hasRemaining()) {
					return CoderResult.OVERFLOW;
				} else if (half != 0) {
					out.put(half);
					half = 0;
					continue;
				}
				int lead = in.get(in.position()) & 0xff;
				int length = lead < 0x80 ? 1 : lead < 0xe0 ? 2
						: lead < 0xf0 ? 3 : 4;
				if (in.remaining() < length) {
					cut = in.remaining();
					in.position(in.limit());
					return CoderResult.UNDERFLOW;
				}
				byte[] one = new byte[length];
				in.get(one);
				String read = new String(one, StandardCharsets.UTF_8);
				out.put(read.charAt(0));
				if (read.length() > 1) {
					half = read.charAt(1);
				}
			}
			if (half != 0 && out.hasRemaining()) {
				out.put(half);
				half = 0;
			}
			return CoderResult.UNDERFLOW;
		}

		@Override
		protected CoderResult implFlush(CharBuffer out) {
			if (cut > 0) {
				return CoderResult.malformedForLength(cut);
			} else if (half != 0 && !out.hasRemaining()) {
				return CoderResult.OVERFLOW;
			} else if (half != 0) {
				out.put(half);
				half = 0;
			}
			return CoderResult.UNDERFLOW;
		}
	}

	@Test
	public void aPairIsWholeAtTheEndOfAPiece() {
		// Around the end of a piece of 8192 characters.
		for (int n = 8185; n < 8200; ++n) {
			String text = "x".repeat(n) + "\ud83d\ude00";
			for (String s : List.of(text, text + "y", text + "\n")) {
				byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
				assertEquals(Arrays.asList(s.split("\n", -1)),
						SourceText.split(bytes, new LateDecoder()));
			}
		}
	}

	@Test
	public void aFileCutInACharacterIsNoText() {
		byte[] whole = "float x; // \ud83d\ude00".getBytes(
				StandardCharsets.UTF_8);
		for (int cut = 1; cut < 4; ++cut) {
			assertNull(SourceText.split(Arrays.copyOf(whole,
					whole.length - cut), new LateDecoder()));
		}
	}

	@Test
	public void anyBytesReadAsTheyDidWhole() {
		Random random = new Random(7);
		for (int round = 0; round < 3000; ++round) {
			StringBuilder made = new StringBuilder();
			for (int n = random.nextInt(12); n > 0; --n) {
				made.append(PARTS[random.nextInt(PARTS.length)]);
			}
			byte[] bytes = made.toString().getBytes(StandardCharsets.UTF_8);
			if (bytes.length > 0 && round % 3 == 0) {
				// Bytes that are no UTF-8, or cut in a character.
				bytes[random.nextInt(bytes.length)] =
						(byte) random.nextInt(256);
				bytes = Arrays.copyOf(bytes, bytes.length -
						random.nextInt(2));
			}
			String whole = whole(bytes);
			assertEquals(whole, SourceText.decode(bytes));
			assertEquals(whole != null, SourceText.isText(bytes));
			assertEquals(whole == null ? null : lines(whole),
					SourceText.lines(new ProjectFiles.Content(bytes, "")));
		}
	}

	@Test
	public void theTextOfTheEditorReadsAsItsBytesDo() {
		Random random = new Random(8);
		for (int round = 0; round < 3000; ++round) {
			StringBuilder made = new StringBuilder();
			for (int n = random.nextInt(12); n > 0; --n) {
				made.append(PARTS[random.nextInt(PARTS.length)]);
			}
			Text text = Text.of(made);
			byte[] bytes = TextBytes.of(text, Long.MAX_VALUE);
			String string = text.substring(0, text.length());
			assertEquals(string, text.toString());
			assertArrayEquals(string.getBytes(StandardCharsets.UTF_8), bytes);
			assertEquals(lines(whole(bytes)), SourceText.lines(
					new ProjectFiles.Content(bytes, "", text)));
		}
	}

	@Test
	public void aBuildSharesTheLinesOfTheEditor() {
		Text text = Text.of("float a;\n\u00e4");

		assertSame(text.line(0), SourceText.lines(new ProjectFiles.Content(
				TextBytes.of(text, 100), "", text)).get(0));
		assertEquals(null, TextBytes.of(text, 10));
	}
}
