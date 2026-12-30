package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;

// What the CPU gets of what the GPU drew, without either waiting: after a
// frame the GPU is asked to put texels into a buffer with a fence behind,
// and a later frame, once that has passed, takes them, the oldest first.
// A buffer serves once, as GlDevice.mapBuffer() says. GL thread only.
final class ReadBack {
	// A part of a level. Four numbers a pixel are read, whatever the format
	// has: bytes of 8 bits, else 4 bytes each.
	record Part(@NonNull GlTexture2D texture, int level, int x, int y,
			int width, int height, @NonNull Format format) {
		long size() {
			return size(width, height, format);
		}

		static long size(int width, int height, @NonNull Format format) {
			return 4L * ShaderState.step(format) * width * height;
		}
	}

	private static final class Asked {
		private final int buffer;
		private final int size;
		// 0 once it has passed.
		private long fence;

		private Asked(int buffer, int size, long fence) {
			this.buffer = buffer;
			this.size = size;
			this.fence = fence;
		}
	}

	// Four whole numbers.
	private static final int PIXEL = 16;

	@NonNull
	private final GlDevice device;
	private final ArrayDeque<Asked> asked = new ArrayDeque<>();

	ReadBack(@NonNull GlDevice device) {
		this.device = device;
	}

	int underWay() {
		return asked.size();
	}

	// The parts one behind the other. See GlDevice.copiesTexels().
	@RequiresApi(Build.VERSION_CODES.N)
	void ask(@NonNull List<Part> parts) {
		long size = 0;
		for (var part : parts) {
			size += part.size();
		}
		int buffer = device.createReadBuffer((int) size);
		int offset = 0;
		for (var part : parts) {
			device.copyTexels(part.texture, part.level, part.x, part.y,
					part.width, part.height, ShaderState.layout(part.format),
					ShaderState.type(part.format), buffer, offset);
			offset += (int) part.size();
		}
		asked.add(new Asked(buffer, (int) size, device.createFence()));
	}

	// Whether the oldest can be taken.
	boolean isThere() {
		var oldest = asked.peek();
		if (oldest == null) {
			return false;
		} else if (oldest.fence != 0) {
			if (!device.hasPassed(oldest.fence)) {
				return false;
			}
			device.deleteFence(oldest.fence);
			oldest.fence = 0;
		}
		return true;
	}

	// The oldest until done(), once, or null where the device cannot. It
	// waits for the GPU unless isThere().
	@Nullable
	ByteBuffer map() {
		var oldest = asked.element();
		var mapped = device.mapBuffer(oldest.buffer, oldest.size);
		return mapped != null ? mapped.order(ByteOrder.nativeOrder()) : null;
	}

	// The oldest goes. False when what was mapped may be wrong.
	boolean done(boolean mapped) {
		var oldest = asked.remove();
		boolean whole = mapped && device.unmapBuffer(oldest.buffer);
		delete(oldest);
		return whole;
	}

	// The four whole numbers of the one pixel of texture come by takePixel().
	// Android 6 has to wait for them and returns them here, null for none.
	@Nullable
	int[] askPixel(@NonNull GlTexture2D texture) {
		if (device.copiesTexels()) {
			ask(List.of(new Part(texture, 0, 0, 0, 1, 1, Format.RGBA32UI)));
			return null;
		}
		return readPixel(texture);
	}

	// The same at once: it waits for the GPU.
	@Nullable
	int[] readPixel(@NonNull GlTexture2D texture) {
		var texel = ByteBuffer.allocateDirect(PIXEL)
				.order(ByteOrder.nativeOrder());
		var framebuffer = device.createFramebuffer();
		boolean read = device.attachColor(framebuffer, texture) == null &&
				device.readTexels(0, 0, 1, 1, GLES30.GL_RGBA_INTEGER,
						GLES20.GL_UNSIGNED_INT, texel) == null;
		device.bindFramebuffer(null);
		device.deleteFramebuffer(framebuffer);
		return read ? numbers(texel) : null;
	}

	// The next that is there, or null.
	@Nullable
	int[] takePixel() {
		int[] numbers = null;
		while (numbers == null && isThere()) {
			var mapped = map();
			numbers = mapped != null ? numbers(mapped) : null;
			done(mapped != null);
		}
		return numbers;
	}

	@NonNull
	private static int[] numbers(@NonNull ByteBuffer pixel) {
		int[] numbers = new int[4];
		pixel.asIntBuffer().get(numbers);
		return numbers;
	}

	private void delete(@NonNull Asked each) {
		if (each.fence != 0) {
			device.deleteFence(each.fence);
		}
		// Which unmaps it.
		device.deleteReadBuffer(each.buffer);
	}

	void drop() {
		for (var each : asked) {
			delete(each);
		}
		asked.clear();
	}

	// After the context was lost with what it had.
	void discard() {
		asked.clear();
	}
}
