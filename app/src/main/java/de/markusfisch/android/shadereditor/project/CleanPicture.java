package de.markusfisch.android.shadereditor.project;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;

import de.markusfisch.android.shadereditor.opengl.ImageOrientation;

/**
 * A JPEG or PNG without its private data, as where and when it was
 * taken, a thumbnail, texts, or what follows the end of the picture, as
 * the film of a motion photo. What is not known to be needed to show it
 * goes. The pixels are not decoded: their bytes, the colour profile and
 * the turn stay.
 */
final class CleanPicture {
	// What of a PNG that is not critical changes how it looks.
	private static final Set<String> LOOKS = Set.of("tRNS", "gAMA", "cHRM",
			"sRGB", "iCCP", "sBIT", "cICP");

	private final byte[] bytes;
	// From and to, in their order.
	private final List<int[]> kept = new ArrayList<>();
	/** Whether it has one channel, apart from alpha. */
	boolean gray;

	private CleanPicture(byte[] bytes) {
		this.bytes = bytes;
	}

	/** Null where it is damaged, or neither a JPEG nor a PNG. */
	@Nullable
	static CleanPicture of(@NonNull byte[] bytes) {
		CleanPicture picture = new CleanPicture(bytes);
		String format = FileKind.picture(bytes);
		return "JPEG".equals(format) && picture.jpeg() ||
				"PNG".equals(format) && picture.png() ? picture : null;
	}

	/** turn: the Exif orientation it says. */
	void writeTo(@NonNull OutputStream out, int turn) throws IOException {
		for (int i = 0; i < kept.size(); ++i) {
			int[] part = kept.get(i);
			out.write(bytes, part[0], part[1] - part[0]);
			// Behind the start of a JPEG, or the header of a PNG.
			if (i == 0 && turn != ImageOrientation.NORMAL) {
				out.write(exif(turn));
			}
		}
	}

	private boolean jpeg() {
		kept.add(new int[]{0, 2});
		for (int at = 2; at + 2 <= bytes.length; ) {
			int marker = bytes[at + 1] & 0xff;
			if ((bytes[at] & 0xff) != 0xff) {
				return false;
			} else if (marker == 0xff) {
				// Any number of them may fill up before a marker.
				++at;
				continue;
			} else if (marker == 0xd9) {
				kept.add(new int[]{at, at + 2});
				return true;
			}
			if (at + 4 > bytes.length) {
				return false;
			}
			int end = at + 2 + (ByteBuffer.wrap(bytes).getShort(at + 2) &
					0xffff);
			if (marker < 0xc0 || marker >= 0xd0 && marker <= 0xd8 ||
					end < at + 4 || end > bytes.length) {
				return false;
			}
			if (marker == 0xda) {
				// The pixels go on to the next marker that is not theirs.
				while (end + 1 < bytes.length && ((bytes[end] & 0xff) != 0xff ||
						bytes[end + 1] == 0 || (bytes[end + 1] & 0xf8) == 0xd0)) {
					++end;
				}
			}
			if (marker < 0xd0 && marker != 0xc4 && marker != 0xc8 &&
					marker != 0xcc && end > at + 9) {
				gray = bytes[at + 9] == 1;
			}
			if (marker < 0xe0 ||
					// Without a thumbnail in it.
					marker == 0xe0 && has(at + 4, "JFIF\0") && end == at + 18 ||
					marker == 0xe2 && has(at + 4, "ICC_PROFILE\0") ||
					// Says how the colours are stored.
					marker == 0xee && has(at + 4, "Adobe")) {
				kept.add(new int[]{at, end});
			}
			at = end;
		}
		return false;
	}

	private boolean png() {
		gray = bytes.length > 25 && (bytes[25] & 2) == 0;
		for (int at = 8; at + 12 <= bytes.length; ) {
			int length = ByteBuffer.wrap(bytes).getInt(at);
			if (length < 0 || length > bytes.length - at - 12 ||
					at == 8 && !has(at + 4, "IHDR")) {
				return false;
			}
			int end = at + 12 + length;
			String type = new String(bytes, at + 4, 4,
					StandardCharsets.ISO_8859_1);
			if (Character.isUpperCase(type.charAt(0)) || LOOKS.contains(type)) {
				kept.add(new int[]{at == 8 ? 0 : at, end});
			}
			if (type.equals("IEND")) {
				return true;
			}
			at = end;
		}
		return false;
	}

	private boolean has(int at, String word) {
		byte[] sought = word.getBytes(StandardCharsets.ISO_8859_1);
		for (int i = 0; i < sought.length; ++i) {
			if (at + i >= bytes.length || bytes[at + i] != sought[i]) {
				return false;
			}
		}
		return true;
	}

	// The smallest Exif, with the turn alone.
	private byte[] exif(int turn) {
		byte[] tiff = {'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0,
				0, 1, 0, (byte) turn, 0, 0, 0, 0, 0, 0};
		if ("JPEG".equals(FileKind.picture(bytes))) {
			return ByteBuffer.allocate(10 + tiff.length)
					.putShort((short) 0xffe1).putShort((short) (8 + tiff.length))
					.put(new byte[]{'E', 'x', 'i', 'f', 0, 0}).put(tiff).array();
		}
		ByteBuffer chunk = ByteBuffer.allocate(12 + tiff.length)
				.putInt(tiff.length).put(new byte[]{'e', 'X', 'I', 'f'})
				.put(tiff);
		CRC32 crc = new CRC32();
		crc.update(chunk.array(), 4, 4 + tiff.length);
		return chunk.putInt((int) crc.getValue()).array();
	}
}
