package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// What a shader needs to go on once its context is gone: the pixels of the
// passes whose previous frame is read, or of all while it is paused, and
// the clocks. It goes back into a build of the same world (ShaderEngine.Offer), and only
// when every such pass has the size it had. Taken back once: spend().
public final class ShaderState {
	// The pixels of a pass, by out variable read and level: the frame
	// completed last, and for a pass with fps=, which may be held, the one
	// before.
	// Every texel as the format holds it, rows from the bottom. carried:
	// the frames after go on from it; else only its picture is kept.
	record Past(
			@NonNull ProjectPath file,
			@NonNull RenderPlan.Size size,
			@NonNull List<Format> formats,
			int locations,
			@NonNull byte[][] completed,
			@Nullable byte[][] older,
			boolean carried) {
		int levels() {
			return completed.length / formats.size();
		}

		// Each frame kept, as completed.
		@NonNull
		List<byte[][]> frames() {
			return older != null ? List.of(completed, older)
					: List.<byte[][]>of(completed);
		}
	}

	// GL_HALF_FLOAT_OES and GL_HALF_FLOAT have these bytes a number.
	private static final int HALF = 2;
	// Pixels read or written at once, so a large picture needs no copy of
	// four floats a pixel beside it.
	private static final int STRIP = 1 << 16;
	@NonNull
	final Object world;
	@NonNull
	final PlanShader shader;
	@NonNull
	final EngineInputs.Clock clock;
	// The sample of the sound heard last.
	final int sample;
	// Whether what a camera's shader showed came from a camera.
	boolean ofCamera;
	// Of the passes that have one.
	@NonNull
	final Map<ProjectPath, PassClock> clocks;
	@Nullable
	private volatile List<Past> pasts;
	// Where in its world the pasts are, null without one.
	@Nullable
	WorldWindow.Kept window;

	// Of one taken of a shader that keeps: its Keep and which state of it
	// this was drawn in (Keep.turn()).
	@Nullable
	private Keep keeper;
	private int turn;

	ShaderState(
			@NonNull Object world,
			@NonNull PlanShader shader,
			@NonNull List<Past> pasts,
			@NonNull Map<ProjectPath, PassClock> clocks,
			@NonNull EngineInputs.Clock clock,
			int sample) {
		this.world = world;
		this.shader = shader;
		this.pasts = List.copyOf(pasts);
		this.clocks = clocks;
		this.clock = clock;
		this.sample = sample;
	}

	void drawnIn(@Nullable Keep keeper, int turn) {
		this.keeper = keeper;
		this.turn = turn;
	}

	// Whether another state runs than it is of, which it must not be put
	// into.
	boolean isOfAnotherState() {
		return keeper != null && turn != keeper.turn();
	}

	// Null once it was taken back.
	@Nullable
	List<Past> pasts() {
		return pasts;
	}

	void spend() {
		pasts = null;
	}

	long bytes() {
		var pasts = this.pasts;
		long bytes = window != null ? window.bytes() : 0;
		for (int i = 0; pasts != null && i < pasts.size(); ++i) {
			for (var frame : pasts.get(i).frames()) {
				for (var texels : frame) {
					bytes += texels.length;
				}
			}
		}
		return bytes;
	}

	// GL thread. The texels of a level of texture, or null when this device
	// cannot read them.
	@Nullable
	static byte[] read(@NonNull GlDevice device, @NonNull GlTexture2D texture,
			int level, @NonNull Format format) {
		int width = Math.max(1, texture.getWidth() >> level);
		int height = Math.max(1, texture.getHeight() >> level);
		int channel = channelBytes(format);
		var texels = new byte[Math.multiplyExact(width * height,
				format.channels * channel)];
		int rows = Math.max(1, STRIP / width);
		int step = step(format);
		var strip = ByteBuffer.allocateDirect(width * Math.min(rows, height) *
				4 * step).order(ByteOrder.nativeOrder());
		var out = ByteBuffer.wrap(texels).order(ByteOrder.nativeOrder());
		var framebuffer = device.createFramebuffer();
		boolean read = device.attachColor(framebuffer, texture, 0,
				level) == null &&
				device.checkFramebufferStatus(framebuffer) ==
						GLES20.GL_FRAMEBUFFER_COMPLETE;
		for (int y = 0; read && y < height; y += rows) {
			int count = Math.min(rows, height - y);
			strip.clear();
			read = device.readTexels(0, y, width, count, layout(format),
					type(format), strip) == null;
			if (read) {
				pack(strip, width * count, format, out);
			}
		}
		device.bindFramebuffer(null);
		device.deleteFramebuffer(framebuffer);
		return read ? texels : null;
	}

	// Of four numbers a pixel, as GL gives them, the next pixels of from:
	// those the format has.
	static void pack(@NonNull ByteBuffer from, int pixels,
			@NonNull Format format, @NonNull ByteBuffer out) {
		int step = step(format);
		int start = from.position();
		if (format.channels * channelBytes(format) == 4 * step) {
			// As it was read.
			int limit = from.limit();
			from.limit(start + pixels * 4 * step);
			out.put(from);
			from.limit(limit);
			return;
		}
		for (int pixel = 0; pixel < pixels; ++pixel) {
			for (int c = 0; c < format.channels; ++c) {
				int at = start + (pixel * 4 + c) * step;
				if (format.bits == 8) {
					out.put(from.get(at));
				} else if (format.bits == 16) {
					out.putShort(half(from.getInt(at)));
				} else {
					out.putInt(from.getInt(at));
				}
			}
		}
		from.position(start + pixels * 4 * step);
	}

	// How GL is asked for the four numbers: bytes of 8 bits, floats of more
	// and whole numbers.
	static int layout(@NonNull Format format) {
		return format.whole ? GLES30.GL_RGBA_INTEGER : GLES20.GL_RGBA;
	}

	static int type(@NonNull Format format) {
		return format.whole ? GLES20.GL_UNSIGNED_INT
				: format.bits == 8 ? GLES20.GL_UNSIGNED_BYTE : GLES20.GL_FLOAT;
	}

	static int step(@NonNull Format format) {
		return format.bits == 8 ? 1 : 4;
	}

	// GL thread. Puts texels of read() into the level, which has their size
	// and format, given as layout and type. False when it cannot.
	static boolean write(@NonNull GlDevice device,
			@NonNull GlTexture2D texture, int level, @NonNull byte[] texels,
			@NonNull Format format, int layout, int type) {
		int width = Math.max(1, texture.getWidth() >> level);
		int height = Math.max(1, texture.getHeight() >> level);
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
			if (device.writeTexels(texture, level, 0, y, width, count,
					layout, type, strip) != null) {
				return false;
			}
		}
		return true;
	}

	static int channelBytes(@NonNull Format format) {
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
