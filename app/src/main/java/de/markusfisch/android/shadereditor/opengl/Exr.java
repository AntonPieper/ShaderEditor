package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;

/**
 * Writes numbers as they are into an OpenEXR file, without compression:
 * half floats, floats or whole numbers, one, two or four a pixel. Of two
 * a third, 0, is written too: Krita opens no file of two, and Blender
 * shows what was in memory as the third.
 */
final class Exr {
	// The layout asks for channels by name: A, B, G, R.
	private static final String NAMES = "RGBA";
	private static final byte[] NONE = new byte[4];

	/** texels: as ShaderState.read() gives them, the bottom row first. */
	static void write(@NonNull OutputStream out, @NonNull byte[] texels,
			int width, int height, @NonNull Format format) throws IOException {
		int channels = format.channels;
		int bytes = ShaderState.channelBytes(format);
		int written = channels == 2 ? 3 : channels;
		var head = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN);
		head.putInt(20000630).putInt(2);
		attribute(head, "channels", "chlist", written * 18 + 1);
		for (int c = written; c-- > 0; ) {
			text(head, NAMES.substring(c, c + 1));
			head.putInt(format.whole ? 0 : bytes == 2 ? 1 : 2).putInt(0)
					.putInt(1).putInt(1);
		}
		head.put((byte) 0);
		for (var none : new String[]{"compression", "lineOrder"}) {
			attribute(head, none, none, 1);
			head.put((byte) 0);
		}
		for (var window : new String[]{"dataWindow", "displayWindow"}) {
			attribute(head, window, "box2i", 16);
			head.putLong(0).putInt(width - 1).putInt(height - 1);
		}
		for (var one : new String[]{"pixelAspectRatio", "screenWindowWidth"}) {
			attribute(head, one, "float", 4);
			head.putFloat(1f);
		}
		attribute(head, "screenWindowCenter", "v2f", 8);
		head.putLong(0).put((byte) 0);
		out.write(head.array(), 0, head.position());

		int from = width * channels * bytes;
		int row = width * written * bytes;
		var line = ByteBuffer.allocate(Math.max(8 + row, height * 8))
				.order(ByteOrder.LITTLE_ENDIAN);
		for (int y = 0; y < height; ++y) {
			line.putLong(head.position() + height * 8L + y * (8L + row));
		}
		out.write(line.array(), 0, line.position());
		for (int y = 0; y < height; ++y) {
			line.clear();
			line.putInt(y).putInt(row);
			for (int c = written; c-- > 0; ) {
				int at = (height - 1 - y) * from + c * bytes;
				for (int x = 0; x < width; ++x, at += channels * bytes) {
					line.put(c < channels ? texels : NONE,
							c < channels ? at : 0, bytes);
				}
			}
			out.write(line.array(), 0, line.position());
		}
	}

	private static void attribute(@NonNull ByteBuffer head,
			@NonNull String name, @NonNull String type, int size) {
		text(head, name);
		text(head, type);
		head.putInt(size);
	}

	private static void text(@NonNull ByteBuffer head, @NonNull String text) {
		head.put(text.getBytes(StandardCharsets.US_ASCII)).put((byte) 0);
	}
}
