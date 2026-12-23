package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// What a context can do with the formats of targets, from its version
// and the extensions it names, never from its version alone. A device
// may name an extension for drawing into half-float or float textures
// and still not draw into them, so the device tries each format a build
// uses once per context (GlDevice.tried) and a failure takes it back.
// What a format is, its channels and bits, is all the rules ask: a 32-bit
// target is read with filter=nearest only, as filtering 32-bit floats is an
// extension of its own that most devices lack, and whole numbers never
// filter.
record TargetFormats(
		int glesVersion,
		boolean halfFloatTextures,
		boolean halfFloatFiltering,
		// Names drawing into half-float textures, or null.
		@Nullable String drawingExtension,
		// Whether the context names EXT_color_buffer_float, which draws
		// into 32-bit float textures, OpenGL ES 3.0 only.
		boolean floatNamed,
		// Whether OpenGL ES 2.0 makes mipmaps of a size that is not a
		// power of two (OES_texture_npot).
		boolean npotMipmaps,
		// The formats tried so far, and whether it drew into them.
		@NonNull Map<Format, Boolean> tried) {
	// OES_texture_half_float.
	private static final int GL_HALF_FLOAT_OES = 0x8D61;
	// By bits (8, 16, 32, and 32 of whole numbers), by channels (1, 2, 3, 4),
	// on OpenGL ES 3.0.
	private static final int[][] SIZED = {
			{GLES30.GL_R8, GLES30.GL_RG8, 0, GLES20.GL_RGBA},
			{GLES30.GL_R16F, GLES30.GL_RG16F, 0, GLES30.GL_RGBA16F},
			{GLES30.GL_R32F, GLES30.GL_RG32F, 0, GLES30.GL_RGBA32F},
			{GLES30.GL_R32UI, GLES30.GL_RG32UI, 0, GLES30.GL_RGBA32UI}};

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
				drawing,
				es3 && names.contains("GL_EXT_color_buffer_float"),
				names.contains("GL_OES_texture_npot"), Map.of());
	}

	// Whether it drew into the format when tried; later asks keep it.
	@NonNull
	TargetFormats tried(@NonNull Format format, boolean drew) {
		var tried = new EnumMap<Format, Boolean>(Format.class);
		tried.putAll(this.tried);
		tried.put(format, drew);
		return new TargetFormats(glesVersion, halfFloatTextures,
				halfFloatFiltering, drawingExtension, floatNamed,
				npotMipmaps, Collections.unmodifiableMap(tried));
	}

	// What the context names for the format. OpenGL ES 2.0 has rgba8 and
	// rgba16f only; the 8-bit formats and whole numbers are GL's promise,
	// the half floats need what gives rgba16f, and 32-bit floats need
	// EXT_color_buffer_float.
	private boolean named(@NonNull Format format) {
		boolean has = glesVersion >= 3 || format.channels == 4;
		return format.whole ? glesVersion >= 3
				: format.bits == 8 ? has
				: format.bits == 16 ? has && drawingExtension != null
				: glesVersion >= 3 && floatNamed;
	}

	// Whether the device is to be asked: named, beyond what GL promises,
	// and not yet asked.
	boolean asks(@NonNull Format format) {
		return format.isFloat() && named(format) &&
				!tried.containsKey(format);
	}

	private boolean draws(@NonNull Format format) {
		return named(format) && !Boolean.FALSE.equals(tried.get(format));
	}

	// Whether a format of as many bits failed: the device named what
	// they need and could not draw, so the ones not tried are not offered.
	private boolean siblingFailed(@NonNull Format format) {
		for (var entry : tried.entrySet()) {
			if (!entry.getValue() &&
					entry.getKey().bits == format.bits) {
				return true;
			}
		}
		return false;
	}

	// The formats with a word that the context draws into, for the
	// completion and for what a refusal names instead.
	@NonNull
	Set<Format> drawn() {
		var drawn = EnumSet.noneOf(Format.class);
		for (var format : Format.values()) {
			if (!format.whole && draws(format) && (Boolean.TRUE.equals(tried.get(format)) ||
					!siblingFailed(format))) {
				drawn.add(format);
			}
		}
		return Collections.unmodifiableSet(drawn);
	}

	@Nullable
	String refusal(@NonNull Format format) {
		if (draws(format)) {
			return null;
		}
		String kind = format.bits == 16 ? "half-float" : "32-bit float";
		if (format.whole) {
			// Nothing else holds them.
			return "An out variable of whole numbers needs OpenGL ES 3.0, " +
					"which this device does not have";
		}
		String needs = "format=" + name(format) + " needs ";
		String why;
		if (tried.containsKey(format)) {
			why = needs + "a device that draws into " + kind + " textures, " +
					"which this device cannot do: it names " +
					(format.bits == 16 ? drawingExtension
					: "EXT_color_buffer_float") + ", but drawing into a " +
					kind + " texture failed";
		} else if (format.bits == 32) {
			why = needs + (glesVersion >= 3
					? "a device that draws into"
					: "OpenGL ES 3.0 and a device that draws into") +
					" 32-bit float textures (EXT_color_buffer_float), " +
					"which this device does not have";
		} else if (glesVersion < 3 && format.channels < 4) {
			why = needs + "OpenGL ES 3.0, which this device does not have";
		} else {
			why = needs + (halfFloatTextures
					? "a device that draws into half-float textures " +
					"(EXT_color_buffer_half_float" + (glesVersion >= 3
					? " or EXT_color_buffer_float)" : ")")
					: "half-float textures (OES_texture_half_float)") +
					", which this device does not have";
		}
		return why + "; use format=" + name(nearest(format));
	}

	// The format this device draws into that is the closest to this one,
	// first in bits, then in channels.
	@NonNull
	private Format nearest(@NonNull Format format) {
		var best = Format.RGBA8;
		int cost = Integer.MAX_VALUE;
		for (var other : drawn()) {
			int c = 4 * Math.abs(other.bits / 16 - format.bits / 16) +
					Math.abs(other.channels - format.channels);
			if (c < cost && !other.whole) {
				best = other;
				cost = c;
			}
		}
		return best;
	}

	// Why the samples word names, half floats, cannot be read as
	// sampling says on this device, or null: half floats are textures here
	// as for rgba16f, and a linear filter needs them filterable.
	@Nullable
	String soundRefusal(@NonNull String word,
			@NonNull RenderPlan.Sampling sampling) {
		if (!halfFloatTextures) {
			return "reads the " + word + " as half-float textures " +
					"(OES_texture_half_float), which this device does not have";
		} else if (!halfFloatFiltering &&
				(sampling.min() == HostDirective.Filter.LINEAR ||
						sampling.mag() == HostDirective.Filter.LINEAR)) {
			return "reads the " + word + " with a linear filter, which " +
					"needs OES_texture_half_float_linear; this device does " +
					"not have it, read it with filter=nearest";
		}
		return null;
	}

	// Whether a target of this format can be read with a linear filter.
	// One of 32 bits never is.
	boolean filters(@NonNull Format format) {
		return format.bits == 8 ||
				format.bits == 16 && halfFloatFiltering;
	}

	// Why a target of this format and size gets no mipmaps, or null.
	// OpenGL ES 3.0 makes them of every target: a target is drawn into,
	// and both formats filter there. 2.0 makes them only of a size that
	// is a power of two, unless the device names OES_texture_npot, and of
	// a half-float target only where half floats filter.
	@Nullable
	String noMipmaps(@NonNull Format format, int width, int height) {
		if (format.bits == 32) {
			return "format=" + name(format) + " is read with " +
					"filter=nearest only";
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
		return glesVersion >= 3
				? SIZED[format.whole ? 3 : format.bits / 16][format.channels - 1]
				: GLES20.GL_RGBA;
	}

	// The layout of the pixels given to glTexImage2D, which a texture of
	// one or two channels must say.
	int layout(@NonNull Format format) {
		if (format.whole) {
			return format.channels == 4 ? GLES30.GL_RGBA_INTEGER
					: format.channels == 1 ? GLES30.GL_RED_INTEGER
					: GLES30.GL_RG_INTEGER;
		}
		return glesVersion < 3 || format.channels == 4 ? GLES20.GL_RGBA
				: format.channels == 1 ? GLES30.GL_RED : GLES30.GL_RG;
	}

	int type(@NonNull Format format) {
		return format.whole ? GLES20.GL_UNSIGNED_INT
				: format.bits == 8 ? GLES20.GL_UNSIGNED_BYTE
				: format.bits == 32 ? GLES20.GL_FLOAT
				: glesVersion >= 3 ? GLES30.GL_HALF_FLOAT : GL_HALF_FLOAT_OES;
	}

	@NonNull
	static String name(@NonNull Format format) {
		return format.name().toLowerCase(Locale.ROOT);
	}
}
