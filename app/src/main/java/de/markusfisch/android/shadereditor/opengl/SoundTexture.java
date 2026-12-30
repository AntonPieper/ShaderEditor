package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.Said;

// The newest samples of the microphone, or of the shader's own sound, as
// one row of half floats, the newest at the right, left in red and blue,
// right in green and alpha: what every input of that word reads. It is
// made once for a frame, so two passes see the same numbers. It is made,
// silent, with the build.
final class SoundTexture {
	interface Samples {
		// GL thread. The newest, the newest last, and a number that is the
		// same for the same samples.
		long newest(@NonNull float[] left, @NonNull float[] right);
	}

	static final int SIZE = MicInputListener.SAMPLES;
	@NonNull
	private final GlDevice device;
	@NonNull
	private final TargetFormats formats;
	@NonNull
	final GlTexture2D texture;
	private final float[] left = new float[SIZE];
	private final float[] right = new float[SIZE];
	private final ShortBuffer halves = ByteBuffer
			.allocateDirect(SIZE * 4 * 2)
			.order(ByteOrder.nativeOrder())
			.asShortBuffer();
	private boolean failed;
	// How many samples were appended when it was made last.
	private long uploaded = -1;

	SoundTexture(@NonNull GlDevice device, @NonNull TargetFormats formats) {
		this.device = device;
		this.formats = formats;
		texture = device.createTexture2D();
	}

	// GL thread, once: silence, so no pass reads a texture without
	// pixels. Why it cannot be made, or null.
	@Nullable
	Said make(int maxTextureSize) {
		if (SIZE > maxTextureSize) {
			return Said.of(Said.Kind.SOUND_ROW_TOO_WIDE, SIZE,
					maxTextureSize);
		}
		String problem = device.allocateTexture2D(texture, SIZE, 1,
				formats.internalFormat(Format.RGBA16F),
				formats.layout(Format.RGBA16F),
				formats.type(Format.RGBA16F));
		if (problem == null) {
			problem = upload();
		}
		failed = problem != null;
		return problem == null ? null
				: Said.of(Said.Kind.SOUND_NO_SAMPLES,
						GlDevice.said(problem));
	}

	// GL thread. Where there is nothing new, as while the microphone
	// rests, the texture keeps what it has. Why it stopped, the one time
	// it does, or null.
	@Nullable
	Said update(@Nullable Samples samples) {
		if (samples == null || failed) {
			return null;
		}
		long written = samples.newest(left, right);
		if (written == uploaded) {
			return null;
		}
		var problem = upload();
		failed = problem != null;
		uploaded = written;
		return problem == null ? null
				: Said.of(Said.Kind.SOUND_NO_SAMPLES,
						GlDevice.said(problem));
	}

	@Nullable
	private String upload() {
		halves.clear();
		for (int i = 0; i < SIZE; ++i) {
			short l = half(left[i]);
			short r = half(right[i]);
			halves.put(l).put(r).put(l).put(r);
		}
		halves.flip();
		return device.uploadHalfFloats(texture, SIZE, 1,
				formats.type(Format.RGBA16F), halves);
	}

	// The nearest half float, ties to even; for numbers of the sound's
	// range, which are finite.
	static short half(float value) {
		int bits = Float.floatToRawIntBits(value);
		int sign = (bits >>> 16) & 0x8000;
		int abs = bits & 0x7fffffff;
		int half;
		if (abs >= 0x38800000) {
			// Normal; a carry out of the mantissa raises the exponent.
			half = Math.min(((abs - 0x38000000) + 0xfff +
					((abs >> 13) & 1)) >> 13, 0x7c00);
		} else {
			int shift = 126 - (abs >>> 23);
			int mantissa = (abs & 0x7fffff) | 0x800000;
			half = shift > 24 ? 0 : (mantissa + (1 << (shift - 1)) - 1 +
					((mantissa >> shift) & 1)) >> shift;
		}
		return (short) (sign | half);
	}
}
