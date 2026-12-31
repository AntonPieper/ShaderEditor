package de.markusfisch.android.shadereditor.hardware;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

// Counts the frames of an MP3 by their headers alone: Android's extractor
// takes a call for each, which is two seconds for 15 MB. What it skips is
// skipped here (MP3Extractor.cpp).
final class Mp3Frames {
	// Of version 1, and of 2 and 2.5, in kbit/s.
	private static final int[] FIRST = {0, 32, 40, 48, 56, 64, 80, 96, 112,
			128, 160, 192, 224, 256, 320, 0};
	private static final int[] SECOND = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80,
			96, 112, 128, 144, 160, 0};
	private static final int[] RATES = {44100, 48000, 32000, 0};
	// Of a header, what is the same in all frames: version, layer, rate.
	private static final int SAME = 0xfffe0c00;
	private static final int ID3 = 0x49443300;
	// Further from one frame, there is no next one.
	private static final int MOST_BETWEEN = 128 * 1024;

	private Mp3Frames() {
	}

	// How long they last, or 0 where a frame in front says it itself, as
	// Android reads that, or the file does not begin as an MP3.
	static long micros(@NonNull InputStream file,
			@NonNull CancellationSignal signal) throws IOException {
		var in = new DataInputStream(file);
		long frames = 0;
		int kind = 0;
		try {
			int header = in.readInt();
			while ((header & 0xffffff00) == ID3) {
				in.readShort();
				int size = 0;
				for (int i = 0; i < 4; ++i) {
					size = size << 7 | in.readByte() & 0x7f;
				}
				skip(in, size);
				header = in.readInt();
			}
			kind = header;
			int size = size(header);
			if (size == 0) {
				return 0;
			}
			var first = new byte[size - 4];
			in.readFully(first);
			if (saysLength(header, first)) {
				return 0;
			}
			++frames;
			header = in.readInt();
			for (int between = 0; between < MOST_BETWEEN; ) {
				size = (header & SAME) == (kind & SAME) ? size(header) : 0;
				if (size > 0) {
					signal.throwIfCanceled();
					++frames;
					between = 0;
					skip(in, size - 4);
					header = in.readInt();
				} else {
					++between;
					header = header << 8 | in.readUnsignedByte();
				}
			}
		} catch (EOFException e) {
			// That was all of it.
		}
		return frames == 0 ? 0 : frames * samples(kind) * 1000000 / rate(kind);
	}

	private static void skip(@NonNull InputStream in, int size)
			throws IOException {
		while (size > 0) {
			long skipped = in.skip(size);
			if (skipped <= 0) {
				throw new EOFException();
			}
			size -= (int) skipped;
		}
	}

	// 3 is 1, 2 is 2 and 0 is 2.5.
	private static int version(int header) {
		return header >>> 19 & 3;
	}

	private static int samples(int header) {
		return version(header) == 3 ? 1152 : 576;
	}

	private static int rate(int header) {
		return RATES[header >>> 10 & 3] >>
				(version(header) == 3 ? 0 : version(header) == 2 ? 1 : 2);
	}

	// In bytes with its header, or 0 where that is none.
	private static int size(int header) {
		if (header >>> 21 != 0x7ff || version(header) == 1 ||
				(header >>> 17 & 3) != 1 || rate(header) == 0) {
			return 0;
		}
		int bits = (version(header) == 3 ? FIRST : SECOND)[header >>> 12 & 15];
		return bits == 0 ? 0 : samples(header) / 8 * bits * 1000 /
				rate(header) + (header >>> 9 & 1);
	}

	// Whether the first frame has the number of all, instead of a sound.
	private static boolean saysLength(int header, @NonNull byte[] frame) {
		boolean one = (header >>> 6 & 3) == 3;
		int at = version(header) == 3 ? one ? 17 : 32 : one ? 9 : 17;
		if (frame.length < at + 12) {
			return false;
		}
		int name = number(frame, at);
		// Xing or Info.
		return (name == 0x58696e67 || name == 0x496e666f) &&
				(number(frame, at + 4) & 1) != 0 && number(frame, at + 8) != 0;
	}

	private static int number(@NonNull byte[] bytes, int at) {
		return bytes[at] << 24 | (bytes[at + 1] & 0xff) << 16 |
				(bytes[at + 2] & 0xff) << 8 | bytes[at + 3] & 0xff;
	}
}
