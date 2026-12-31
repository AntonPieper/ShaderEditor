package de.markusfisch.android.shadereditor.hardware;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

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

	// Four of the largest, which are 1441.
	private static final int MOST_AHEAD = 6000;

	private Mp3Frames() {
	}

	// How long they last, or 0 where a frame in front says it itself, as
	// Android reads that, or there is none in the first 128 KB. file can
	// mark.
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
				in.skipBytes(size);
				header = in.readInt();
			}
			for (int before = 0; !leads(in, header); ++before) {
				if (before == MOST_BETWEEN) {
					return 0;
				}
				signal.throwIfCanceled();
				header = header << 8 | in.readUnsignedByte();
			}
			kind = header;
			var first = new byte[size(header) - 4];
			in.readFully(first);
			if (saysLength(header, first)) {
				return 0;
			}
			++frames;
			header = in.readInt();
			for (int between = 0; between < MOST_BETWEEN; ) {
				if (follows(header, kind)) {
					signal.throwIfCanceled();
					++frames;
					between = 0;
					in.skipBytes(size(header) - 4);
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

	// Whether header, just read, is that of a frame: three of its kind come
	// after it. Then in is where it was.
	private static boolean leads(@NonNull DataInputStream in, int header)
			throws IOException {
		if (size(header) == 0) {
			return false;
		}
		in.mark(MOST_AHEAD);
		int next = header;
		int count = 0;
		try {
			while (count < 3 && follows(next, header)) {
				in.skipBytes(size(next) - 4);
				next = in.readInt();
				++count;
			}
			return follows(next, header);
		} catch (EOFException e) {
			return false;
		} finally {
			in.reset();
		}
	}

	private static boolean follows(int header, int kind) {
		return (header & SAME) == (kind & SAME) && size(header) > 0;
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
		var tag = ByteBuffer.wrap(frame, at, 12);
		int name = tag.getInt();
		// Xing or Info.
		return (name == 0x58696e67 || name == 0x496e666f) &&
				(tag.getInt() & 1) != 0 && tag.getInt() != 0;
	}
}
