package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// What a shader with a past needs to go on once its context is gone: the
// pixels of the passes whose previous frame is read, and the clocks. It
// goes back into a build of the same files of the same picture, and only
// when every such pass has the size it had. Taken back once: spend().
final class ShaderState {
	// The pixels of a pass, by out variable read: the frame completed
	// last, and for a pass with fps=, which may be held, the one before.
	// Every texel as the format holds it, rows from the bottom.
	record Past(
			int pass,
			@NonNull ProjectPath file,
			@NonNull RenderPlan.Size size,
			@NonNull Format format,
			int locations,
			@NonNull byte[][] completed,
			@Nullable byte[][] older) {
	}

	// GL_HALF_FLOAT_OES and GL_HALF_FLOAT have these bytes a number.
	private static final int HALF = 2;
	// Pixels read or written at once, so a large picture needs no copy of
	// four floats a pixel beside it.
	private static final int STRIP = 1 << 16;

	@NonNull
	final Object picture;
	// Changes where a build goes on from the one that had it.
	@NonNull
	private volatile Map<ProjectPath, ProjectFiles.Content> files;
	@NonNull
	final EngineInputs.Clock clock;
	// The sample of the sound heard last.
	final int sample;
	// By pass; null for one without a clock.
	@NonNull
	final PassClock[] clocks;
	@Nullable
	private volatile List<Past> pasts;

	ShaderState(
			@NonNull Object picture,
			@NonNull Map<ProjectPath, ProjectFiles.Content> files,
			@NonNull List<Past> pasts,
			@NonNull PassClock[] clocks,
			@NonNull EngineInputs.Clock clock,
			int sample) {
		this.picture = picture;
		this.files = files;
		this.pasts = List.copyOf(pasts);
		this.clocks = clocks;
		this.clock = clock;
		this.sample = sample;
	}

	// Null once it was taken back.
	@Nullable
	List<Past> pasts() {
		return pasts;
	}

	void spend() {
		pasts = null;
	}

	// Whether it is of a build of these files of picture.
	boolean isOf(@NonNull Object picture,
			@NonNull Map<ProjectPath, ProjectFiles.Content> files) {
		return pasts != null && this.picture.equals(picture) &&
				sameFiles(this.files, files);
	}

	// The build of files goes on from the one it was taken of.
	void goOnIn(@NonNull Map<ProjectPath, ProjectFiles.Content> files) {
		this.files = files;
	}

	long bytes() {
		var pasts = this.pasts;
		long bytes = 0;
		for (int i = 0; pasts != null && i < pasts.size(); ++i) {
			var past = pasts.get(i);
			for (int slot = 0; slot < past.completed.length; ++slot) {
				bytes += past.completed[slot].length;
				bytes += past.older != null ? past.older[slot].length : 0;
			}
		}
		return bytes;
	}

	static boolean sameFiles(
			@NonNull Map<ProjectPath, ProjectFiles.Content> a,
			@NonNull Map<ProjectPath, ProjectFiles.Content> b) {
		if (!a.keySet().equals(b.keySet())) {
			return false;
		}
		for (var file : a.entrySet()) {
			if (!Arrays.equals(file.getValue().bytes(),
					b.get(file.getKey()).bytes())) {
				return false;
			}
		}
		return true;
	}

	// GL thread. The texels of texture, or null when this device cannot
	// read them.
	@Nullable
	static byte[] read(@NonNull GlDevice device, @NonNull GlTexture2D texture,
			@NonNull Format format) {
		int width = texture.getWidth();
		int height = texture.getHeight();
		int channel = channelBytes(format);
		var texels = new byte[Math.multiplyExact(width * height,
				format.channels * channel)];
		int rows = Math.max(1, STRIP / width);
		int type = format.bits == 8 ? GLES20.GL_UNSIGNED_BYTE : GLES20.GL_FLOAT;
		// Read as RGBA, bytes of 8 bits and floats of more.
		int step = format.bits == 8 ? 1 : 4;
		var strip = ByteBuffer.allocateDirect(width * Math.min(rows, height) *
				4 * step).order(ByteOrder.nativeOrder());
		var out = ByteBuffer.wrap(texels).order(ByteOrder.nativeOrder());
		var framebuffer = device.createFramebuffer();
		boolean read = device.attachColor(framebuffer, texture) == null &&
				device.checkFramebufferStatus(framebuffer) ==
						GLES20.GL_FRAMEBUFFER_COMPLETE;
		for (int y = 0; read && y < height; y += rows) {
			int count = Math.min(rows, height - y);
			strip.clear();
			read = device.readTexels(width, y, count, type, strip) == null;
			for (int pixel = 0; read && pixel < width * count; ++pixel) {
				for (int c = 0; c < format.channels; ++c) {
					int at = (pixel * 4 + c) * step;
					if (format.bits == 8) {
						out.put(strip.get(at));
					} else if (format.bits == 16) {
						out.putShort(half(strip.getInt(at)));
					} else {
						out.putInt(strip.getInt(at));
					}
				}
			}
		}
		device.bindFramebuffer(null);
		device.deleteFramebuffer(framebuffer);
		return read ? texels : null;
	}

	// GL thread. Puts texels of read() into texture, which has their size
	// and format, given as layout and type. False when it cannot.
	static boolean write(@NonNull GlDevice device,
			@NonNull GlTexture2D texture, @NonNull byte[] texels,
			@NonNull Format format, int layout, int type) {
		int width = texture.getWidth();
		int height = texture.getHeight();
		int row = width * format.channels * channelBytes(format);
		if (texels.length != row * height) {
			return false;
		}
		int rows = Math.max(1, STRIP / width);
		var strip = ByteBuffer.allocateDirect(row * Math.min(rows, height))
				.order(ByteOrder.nativeOrder());
		for (int y = 0; y < height; y += rows) {
			int count = Math.min(rows, height - y);
			strip.clear();
			strip.put(texels, y * row, count * row);
			strip.flip();
			if (device.writeTexels(texture, y, width, count, layout, type,
					strip) != null) {
				return false;
			}
		}
		return true;
	}

	private static int channelBytes(@NonNull Format format) {
		return format.bits == 8 ? 1 : format.bits == 16 ? HALF : 4;
	}

	// The half float of the bits of a float that was one, exactly: read
	// as floats, a half float comes back with nothing to round.
	static short half(int bits) {
		if ((bits & 0x7fffffff) > 0x7f800000) {
			int payload = (bits >>> 13) & 0x3ff;
			return (short) ((bits >>> 16) & 0x8000 | 0x7c00 |
					(payload != 0 ? payload : 0x200));
		}
		return SoundTexture.half(Float.intBitsToFloat(bits));
	}
}
