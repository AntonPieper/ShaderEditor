package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;

// What a context can do with the formats of targets, from its version
// and the extensions it names, never from its version alone. A device
// may name an extension for drawing into half-float or float textures
// and still not draw into them, so the device tries each once per
// context (GlDevice.targetFormats) and a failure takes it back. A
// float target is read with filter=nearest only: filtering 32-bit
// floats is an extension of its own that most devices lack.
record TargetFormats(
		int glesVersion,
		boolean halfFloatTextures,
		boolean halfFloatFiltering,
		// Names drawing into half-float textures, or null.
		@Nullable String drawingExtension,
		// Whether drawing into a half-float texture failed all the same.
		boolean drawingFailed,
		// Whether the context names EXT_color_buffer_float, which draws
		// into 32-bit float textures, OpenGL ES 3.0 only.
		boolean floatNamed,
		// Whether drawing into a 32-bit float texture failed all the same.
		boolean floatFailed,
		// Whether OpenGL ES 2.0 makes mipmaps of a size that is not a
		// power of two (OES_texture_npot).
		boolean npotMipmaps) {
	// OES_texture_half_float.
	private static final int GL_HALF_FLOAT_OES = 0x8D61;

	@NonNull
	static TargetFormats of(int glesVersion, @NonNull String extensions) {
		var names = new HashSet<>(Arrays.asList(extensions.trim().split("\\s+")));
		boolean es3 = glesVersion >= 3;
		boolean textures = es3 || names.contains("GL_OES_texture_half_float");
		String drawing = null;
		if (textures && names.contains("GL_EXT_color_buffer_half_float")) {
			drawing = "EXT_color_buffer_half_float";
		} else if (es3 && names.contains("GL_EXT_color_buffer_float")) {
			drawing = "EXT_color_buffer_float";
		}
		return new TargetFormats(glesVersion, textures,
				textures && (es3 ||
						names.contains("GL_OES_texture_half_float_linear")),
				drawing, false,
				es3 && names.contains("GL_EXT_color_buffer_float"), false,
				names.contains("GL_OES_texture_npot"));
	}

	@NonNull
	TargetFormats withoutHalfFloatDrawing() {
		return new TargetFormats(glesVersion, halfFloatTextures,
				halfFloatFiltering, drawingExtension, true, floatNamed,
				floatFailed, npotMipmaps);
	}

	@NonNull
	TargetFormats withoutFloatDrawing() {
		return new TargetFormats(glesVersion, halfFloatTextures,
				halfFloatFiltering, drawingExtension, drawingFailed,
				floatNamed, true, npotMipmaps);
	}

	boolean halfFloatRendering() {
		return drawingExtension != null && !drawingFailed;
	}

	boolean floatRendering() {
		return floatNamed && !floatFailed;
	}

	// The formats the context draws into, for the completion.
	@NonNull
	Set<Format> drawn() {
		var drawn = EnumSet.noneOf(Format.class);
		for (var format : Format.values()) {
			if (refusal(format) == null) {
				drawn.add(format);
			}
		}
		return Collections.unmodifiableSet(drawn);
	}

	@Nullable
	String refusal(@NonNull Format format) {
		if (format == Format.RGBA32F) {
			return floatRefusal();
		} else if (format == Format.RGBA8 || halfFloatRendering()) {
			return null;
		} else if (drawingFailed) {
			return "format=" + name(format) + " needs a device that " +
					"draws into half-float textures, which this device " +
					"cannot do: it names " + drawingExtension + ", but " +
					"drawing into a half-float texture failed; use " +
					"format=rgba8";
		}
		return "format=" + name(format) + " needs " + (halfFloatTextures
				? "a device that draws into half-float textures " +
				"(EXT_color_buffer_half_float" +
				(glesVersion >= 3 ? " or EXT_color_buffer_float)" : ")")
				: "half-float textures (OES_texture_half_float)") +
				", which this device does not have; use format=rgba8";
	}

	@Nullable
	private String floatRefusal() {
		if (floatRendering()) {
			return null;
		}
		String use = "; use format=" +
				(halfFloatRendering() ? "rgba16f" : "rgba8");
		return floatFailed
				? "format=rgba32f needs a device that draws into 32-bit " +
				"float textures, which this device cannot do: it names " +
				"EXT_color_buffer_float, but drawing into a 32-bit float " +
				"texture failed" + use
				: "format=rgba32f needs " + (glesVersion >= 3
				? "a device that draws into"
				: "OpenGL ES 3.0 and a device that draws into") +
				" 32-bit float textures (EXT_color_buffer_float), which " +
				"this device does not have" + use;
	}

	// Whether a target of this format can be read with a linear filter.
	// A 32-bit float never is.
	boolean filters(@NonNull Format format) {
		return format == Format.RGBA8 ||
				format == Format.RGBA16F && halfFloatFiltering;
	}

	// Why a target of this format and size gets no mipmaps, or null.
	// OpenGL ES 3.0 makes them of every target: a target is drawn into,
	// and both formats filter there. 2.0 makes them only of a size that
	// is a power of two, unless the device names OES_texture_npot, and of
	// a half-float target only where half floats filter.
	@Nullable
	String noMipmaps(@NonNull Format format, int width, int height) {
		if (format == Format.RGBA32F) {
			return "format=rgba32f is read with filter=nearest only";
		} else if (glesVersion >= 3) {
			return null;
		} else if (!filters(format)) {
			return "OpenGL ES 2.0 makes mipmaps of format=" +
					name(format) + " only where half floats filter " +
					"(OES_texture_half_float_linear), which this device " +
					"does not";
		} else if (!npotMipmaps &&
				!(isPowerOfTwo(width) && isPowerOfTwo(height))) {
			return "OpenGL ES 2.0 makes mipmaps only of a size that is a " +
					"power of two, and the target is " + width + "x" +
					height;
		}
		return null;
	}

	private static boolean isPowerOfTwo(int n) {
		return n > 0 && (n & (n - 1)) == 0;
	}

	int internalFormat(@NonNull Format format) {
		if (format == Format.RGBA32F) {
			return GLES30.GL_RGBA32F;
		}
		return format == Format.RGBA16F && glesVersion >= 3
				? GLES30.GL_RGBA16F
				: GLES20.GL_RGBA;
	}

	int type(@NonNull Format format) {
		if (format == Format.RGBA8) {
			return GLES20.GL_UNSIGNED_BYTE;
		} else if (format == Format.RGBA32F) {
			return GLES20.GL_FLOAT;
		}
		return glesVersion >= 3 ? GLES30.GL_HALF_FLOAT : GL_HALF_FLOAT_OES;
	}

	@NonNull
	static String name(@NonNull Format format) {
		return format.name().toLowerCase(Locale.ROOT);
	}
}
