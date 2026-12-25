package de.markusfisch.android.shadereditor.opengl;

import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;

// Reads what a shader keeps back from the GPU, for Keep. No frame waits for
// it: the GPU copies it behind a frame, and once a fence says that it did, the
// frames after take it out a slice each. GL thread only.
final class KeepLook {
	// One output of a pass, or what a rule file wrote (values not null), at
	// one level. name is what the file calls it, with its shape.
	record Part(@NonNull String file, @Nullable Values values,
			@NonNull String name, @NonNull Format format,
			@NonNull GlTexture2D texture, int level, int width, int height) {
		// As it is read back.
		private int size() {
			return values != null ? values.vectors() * 16
					: width * height * 4 * ShaderState.step(format);
		}

		private void save(@NonNull byte[] texels,
				@NonNull Map<String, byte[]> into) {
			if (values != null) {
				values.save(file, texels, into);
			} else {
				into.put(file + "\n" + name, texels);
			}
		}

		// Its texels, or null where nothing of it was kept.
		@Nullable
		byte[] load(@NonNull Map<String, byte[]> kept) {
			return values != null ? values.load(file, kept)
					: kept.get(file + "\n" + name);
		}
	}

	// What one frame copies: well under a millisecond on a slow phone.
	private static final int SLICE = 1 << 18;

	@NonNull
	private final GlDevice device;
	private List<Part> parts;
	private Keep keep;
	private int number;
	// 0 for none.
	private int buffer;
	private long fence;
	// Not null while the frames take it out.
	private ByteBuffer mapped;
	private byte[] bytes;

	KeepLook(@NonNull GlDevice device) {
		this.device = device;
	}

	boolean isBusy() {
		return buffer != 0;
	}

	void begin(@NonNull List<Part> parts, @NonNull Keep keep) {
		int size = 0;
		for (var part : parts) {
			size += part.size();
		}
		if (size == 0) {
			return;
		}
		this.parts = parts;
		this.keep = keep;
		number = keep.nextLook();
		bytes = new byte[size];
		buffer = device.createReadBuffer(size);
		int at = 0;
		for (var part : parts) {
			if (part.values() != null) {
				device.copyValues(part.texture(), part.size(), buffer, at);
			} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
				// Without it, only now() reads a picture (copiesTexels()).
				device.copyTexels(part.texture(), part.level(), part.width(),
						part.height(), ShaderState.layout(part.format()),
						ShaderState.type(part.format()), buffer, at);
			}
			at += part.size();
		}
		fence = device.createFence();
	}

	// Once a frame while it is busy.
	void step() {
		if (fence != 0) {
			if (!device.hasPassed(fence)) {
				return;
			}
			device.deleteFence(fence);
			fence = 0;
			mapped = device.mapBuffer(buffer, bytes.length);
		}
		if (mapped == null) {
			drop();
			return;
		}
		int read = mapped.position();
		mapped.get(bytes, read, Math.min(SLICE, bytes.length - read));
		if (mapped.position() < bytes.length) {
			return;
		}
		mapped = null;
		if (!device.unmapBuffer(buffer)) {
			drop();
			return;
		}
		var parts = this.parts;
		var keep = this.keep;
		var bytes = this.bytes;
		int number = this.number;
		drop();
		Keep.later(() -> keep.take(number, unpack(parts, bytes)));
	}

	@NonNull
	private static Map<String, byte[]> unpack(@NonNull List<Part> parts,
			@NonNull byte[] bytes) {
		var found = new LinkedHashMap<String, byte[]>();
		var from = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());
		int at = 0;
		for (var part : parts) {
			from.limit(bytes.length);
			from.position(at);
			// Of a rule file four whole numbers a pixel, as they are.
			var format = part.values() != null ? Format.RGBA32UI
					: part.format();
			int pixels = part.size() / 4 / ShaderState.step(format);
			var texels = new byte[pixels * format.channels *
					ShaderState.channelBytes(format)];
			ShaderState.pack(from, pixels, format, ByteBuffer.wrap(texels)
					.order(ByteOrder.nativeOrder()));
			part.save(texels, found);
			at += part.size();
		}
		return found;
	}

	// The same at once, waiting for the GPU. All of it or nothing: what is
	// kept is of one frame.
	void now(@NonNull List<Part> parts, @NonNull Keep keep) {
		var found = new LinkedHashMap<String, byte[]>();
		for (var part : parts) {
			device.showValues(part.texture());
			var texels = ShaderState.read(device, part.texture(),
					part.level(), part.format());
			if (texels == null) {
				return;
			}
			part.save(texels, found);
		}
		keep.take(keep.nextLook(), found);
	}

	void drop() {
		if (buffer != 0) {
			// Which unmaps it.
			device.deleteReadBuffer(buffer);
		}
		if (fence != 0) {
			device.deleteFence(fence);
		}
		discard();
	}

	// After the context was lost with what it had.
	void discard() {
		buffer = 0;
		fence = 0;
		mapped = null;
		parts = null;
		keep = null;
		bytes = null;
	}
}
