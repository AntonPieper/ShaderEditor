package de.markusfisch.android.shadereditor.opengl;

import android.graphics.Bitmap;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.os.Build;

import androidx.annotation.ChecksSdkIntAtLeast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

import javax.microedition.khronos.opengles.GL11ExtensionPack;

import de.markusfisch.android.shadereditor.graphics.BitmapEditor;
import de.markusfisch.android.shadereditor.project.HostDirective.Blend;
import de.markusfisch.android.shadereditor.project.HostDirective.Draw;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.Mode;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.SourceMap;

// Every GL call the engine makes, so that tests can drive the engine
// with a device of their own.
class GlDevice {
	private static final int[] CUBE_MAP_TARGETS = {
			GL11ExtensionPack.GL_TEXTURE_CUBE_MAP_NEGATIVE_X,
			GL11ExtensionPack.GL_TEXTURE_CUBE_MAP_NEGATIVE_Z,
			GL11ExtensionPack.GL_TEXTURE_CUBE_MAP_POSITIVE_Y,
			GL11ExtensionPack.GL_TEXTURE_CUBE_MAP_NEGATIVE_Y,
			GL11ExtensionPack.GL_TEXTURE_CUBE_MAP_POSITIVE_Z,
			GL11ExtensionPack.GL_TEXTURE_CUBE_MAP_POSITIVE_X};

	// Of GL_EXT_disjoint_timer_query, whose functions are those of the
	// queries of OpenGL ES 3.
	private static final String TIMER = "GL_EXT_disjoint_timer_query";
	private static final int TIME_ELAPSED = 0x88BF;
	private static final int GPU_DISJOINT = 0x8FBB;

	private static final String PARALLEL_COMPILE =
			"GL_KHR_parallel_shader_compile";
	private static final int COMPLETION_STATUS = 0x91B1;

	private static final String NO_NAME = "GL gave the object no name";
	// What takeError() and uploadRgba() say.
	private static final Pattern GL_ERROR = Pattern.compile(
			"(\\w+) failed with GL error (0x\\p{XDigit}+)");
	// The side of the target that tries a format.
	private static final int PROBE_SIZE = 4;
	private static final int[] ZEROS = new int[4];

	final GlBytes bytes = new GlBytes();
	private float[] clearColor = new float[4];
	private int maxTextureUnits;
	private int maxTextureSize;
	private int maxCubemapSize;
	private int maxOutputs = 1;
	// Of both stages together; a unit below it can be bound.
	private int maxCombinedTextureUnits;
	private float maxPointSize = 1f;
	// Of an interleaved transform feedback; OpenGL ES 3 promises 64.
	private int maxCapturedComponents;
	// Names by EmptyTexture, 0 where the context has none.
	private final int[] empties = new int[EmptyTexture.values().length];
	@Nullable
	private volatile CompileHint hint;

	// A program given to the driver, until finishProgram() or
	// dropProgram().
	record Started(
			@NonNull String vertexSource,
			@Nullable SourceMap vertexSourceMap,
			@NonNull String fragmentSource,
			@Nullable SourceMap fragmentSourceMap,
			int vertex,
			int fragment,
			int program,
			// Not null when it failed already, and nothing is left of it.
			@Nullable GlProgramBuildResult failure) {
	}

	private int minorVersion;
	private boolean tellsWhenMade;

	// Call once for every new context of this GLES major version, before
	// anything else.
	void createContextResources(int glesVersion) {
		bytes.clear(false);
		// Of the context, which may be newer than the 3.0 asked for.
		int[] minor = new int[1];
		if (glesVersion >= 3) {
			GLES20.glGetIntegerv(GLES30.GL_MINOR_VERSION, minor, 0);
		}
		minorVersion = minor[0];
		tellsWhenMade = names(PARALLEL_COMPILE);
		int[] units = new int[1];
		GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_IMAGE_UNITS, units, 0);
		maxTextureUnits = units[0];
		GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, units, 0);
		maxTextureSize = units[0];
		GLES20.glGetIntegerv(GLES20.GL_MAX_CUBE_MAP_TEXTURE_SIZE, units, 0);
		maxCubemapSize = units[0];
		GLES20.glGetIntegerv(GLES20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS,
				units, 0);
		maxCombinedTextureUnits = units[0];
		float[] pointSizes = new float[2];
		GLES20.glGetFloatv(GLES20.GL_ALIASED_POINT_SIZE_RANGE, pointSizes, 0);
		maxPointSize = Math.max(1f, pointSizes[1]);
		if (glesVersion >= 3) {
			int[] outputs = new int[2];
			GLES20.glGetIntegerv(GLES30.GL_MAX_DRAW_BUFFERS, outputs, 0);
			GLES20.glGetIntegerv(GLES30.GL_MAX_COLOR_ATTACHMENTS, outputs, 1);
			maxOutputs = Math.min(outputs[0], outputs[1]);
			GLES20.glGetIntegerv(
					GLES30.GL_MAX_TRANSFORM_FEEDBACK_INTERLEAVED_COMPONENTS,
					outputs, 0);
			maxCapturedComponents = outputs[0];
		}

		for (var kind : EmptyTexture.values()) {
			empties[kind.ordinal()] = glesVersion >= kind.glesVersion
					? createEmpty(kind)
					: 0;
		}
	}

	// Of the context's OpenGL ES version; 0 before 3.0.
	int minorVersion() {
		return minorVersion;
	}

	// So a unit nothing else binds reads zero and never a leftover
	// texture.
	void bindEmptyTextures(@NonNull List<GlUniform> samplers) {
		for (var sampler : samplers) {
			var kind = EmptyTexture.of(sampler.type());
			int name = kind != null ? empties[kind.ordinal()] : 0;
			for (int i = 0; name != 0 && i < sampler.size() &&
					sampler.unit() + i < maxCombinedTextureUnits; ++i) {
				GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + sampler.unit() + i);
				GLES20.glBindTexture(kind.target, name);
			}
		}
	}

	int getMaxTextureSize() {
		return maxTextureSize;
	}

	int getMaxCapturedComponents() {
		return maxCapturedComponents;
	}

	// The widest point in pixels, at least 1.
	float getMaxPointSize() {
		return maxPointSize;
	}

	int getMaxCubemapSize() {
		return maxCubemapSize;
	}

	void disable(int cap) {
		GLES20.glDisable(cap);
	}

	void enable(int cap) {
		GLES20.glEnable(cap);
	}

	boolean isEnabled(int cap) {
		return GLES20.glIsEnabled(cap);
	}

	void setClearColor(float red, float green, float blue, float alpha) {
		GLES20.glClearColor(red, green, blue, alpha);
		clearColor = new float[]{red, green, blue, alpha};
	}

	void clear(int mask) {
		GLES20.glClear(mask);
	}

	// GLES3. The attachment at location to the clear color, beside others of
	// whole numbers.
	void clearColor(int location) {
		GLES30.glClearBufferfv(GLES30.GL_COLOR, location, clearColor, 0);
	}

	// GLES3. The attachment at location, of whole numbers, to zeros: glClear
	// is an error there.
	void clearWhole(int location) {
		GLES30.glClearBufferuiv(GLES30.GL_COLOR, location, ZEROS, 0);
	}

	// GLES3. Stretches the largest level GL reads of from, of whole
	// numbers, over framebuffer, nearest: no shader samples both kinds.
	void stretchWhole(@NonNull GlTexture2D from,
			@NonNull GlFramebuffer framebuffer) {
		int level = from.firstLevel();
		var source = createFramebuffer();
		if (attachColor(source, from, 0, level) == null &&
				framebuffer.isValid()) {
			GLES20.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER,
					framebuffer.getId());
			GLES30.glBlitFramebuffer(0, 0,
					Math.max(1, from.getWidth() >> level),
					Math.max(1, from.getHeight() >> level), 0, 0,
					framebuffer.getWidth(), framebuffer.getHeight(),
					GLES20.GL_COLOR_BUFFER_BIT, GLES20.GL_NEAREST);
		}
		bindFramebuffer(framebuffer);
		deleteFramebuffer(source);
	}

	// GLES3. Copies a part of from, as it is, into another texture of its
	// format.
	void copyPart(@NonNull GlTexture2D from, int x, int y,
			@NonNull GlTexture2D into, int intoX, int intoY,
			int width, int height) {
		var target = createFramebuffer();
		var source = createFramebuffer();
		if (attachColor(target, into) == null &&
				attachColor(source, from) == null) {
			GLES20.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER,
					target.getId());
			GLES30.glBlitFramebuffer(x, y, x + width, y + height,
					intoX, intoY, intoX + width, intoY + height,
					GLES20.GL_COLOR_BUFFER_BIT, GLES20.GL_NEAREST);
		}
		bindFramebuffer(null);
		deleteFramebuffer(source);
		deleteFramebuffer(target);
	}

	// Until endPart() only this part of any target is cleared and drawn.
	void beginPart(int x, int y, int width, int height) {
		GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
		GLES20.glScissor(x, y, width, height);
	}

	void endPart() {
		GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
	}

	// GLES3. Stretches a part of the screen over framebuffer, which is then
	// bound.
	void blitScreen(@NonNull GlFramebuffer framebuffer, int x, int y,
			int width, int height) {
		bindFramebuffer(framebuffer);
		GLES20.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 0);
		GLES30.glBlitFramebuffer(x, y, x + width, y + height, 0, 0,
				framebuffer.getWidth(), framebuffer.getHeight(),
				GLES20.GL_COLOR_BUFFER_BIT, GLES20.GL_LINEAR);
		bindFramebuffer(framebuffer);
	}

	// Blocks until the GPU has run every command given so far.
	void finish() {
		GLES20.glFinish();
	}

	// Whether the context names a timer; its answers may still be nonsense.
	boolean hasTimer() {
		return names(TIMER);
	}

	private boolean names(@NonNull String extension) {
		return (" " + extensions() + " ").contains(" " + extension + " ");
	}

	// 0 when it could not be made.
	int createQuery() {
		int[] query = new int[1];
		GLES30.glGenQueries(1, query, 0);
		return query[0];
	}

	void deleteQuery(int query) {
		GLES30.glDeleteQueries(1, new int[]{query}, 0);
	}

	// What is drawn until endTimer() is timed; one at a time.
	void beginTimer(int query) {
		GLES30.glBeginQuery(TIME_ELAPSED, query);
	}

	void endTimer() {
		GLES30.glEndQuery(TIME_ELAPSED);
	}

	// In nanoseconds, or -1 while the GPU has not answered. Never waits.
	long takeTime(int query) {
		int[] result = new int[1];
		GLES30.glGetQueryObjectuiv(query, GLES30.GL_QUERY_RESULT_AVAILABLE,
				result, 0);
		if (result[0] == 0) {
			return -1;
		}
		GLES30.glGetQueryObjectuiv(query, GLES30.GL_QUERY_RESULT, result, 0);
		return result[0] & 0xffffffffL;
	}

	// Whether something, such as another clock of the GPU, made the times
	// worthless since this was asked last.
	boolean wasDisjoint() {
		int[] disjoint = new int[1];
		GLES20.glGetIntegerv(GPU_DISJOINT, disjoint, 0);
		return disjoint[0] != 0;
	}

	void setViewport(int x, int y, int width, int height) {
		GLES20.glViewport(x, y, width, height);
	}

	// An object whose name could not be made is not valid, and every
	// call here refuses it before touching GL, so nothing is ever done to
	// whatever happens to be bound instead.
	@NonNull
	GlTexture2D createTexture2D() {
		return new GlTexture2D(genTexture());
	}

	@NonNull
	GlCubemap createCubemap() {
		return new GlCubemap(genTexture());
	}

	@NonNull
	GlExternalTexture createExternalTexture() {
		return new GlExternalTexture(genTexture());
	}

	void deleteTexture(@Nullable GlTexture texture) {
		if (texture == null || !texture.isValid()) {
			return;
		}
		bytes.remove("t" + texture.getId());
		GLES20.glDeleteTextures(1, new int[]{texture.getId()}, 0);
		texture.invalidate();
	}

	void bindTexture(int unit, @Nullable GlTexture texture) {
		if (texture == null || !texture.isValid() || unit < 0 ||
				unit >= maxCombinedTextureUnits) {
			return;
		}
		GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
		GLES20.glBindTexture(texture.getTarget(), texture.getId());
	}

	// Only these mip levels of texture are read from now on, by whoever
	// reads it: GL keeps them with the texture. The first is lod 0. Bound
	// to unit where they change.
	void readLevels(int unit, @NonNull GlTexture2D texture, int first,
			int last) {
		if (texture.setLevels(first, last)) {
			bindTexture(unit, texture);
			GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
					GLES30.GL_TEXTURE_BASE_LEVEL, first);
			GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
					GLES30.GL_TEXTURE_MAX_LEVEL, last);
		}
	}

	void applySampling(@NonNull GlTexture texture,
			@NonNull Sampling sampling) {
		applySampling(0, texture, sampling);
	}

	// Leaves the texture bound to unit. A 2D texture keeps what it is
	// sampled with, so it can be set back (GlTexture2D.sampling()).
	void applySampling(int unit, @NonNull GlTexture texture,
			@NonNull Sampling sampling) {
		if (!texture.isValid()) {
			return;
		}
		if (texture instanceof GlTexture2D texture2D) {
			texture2D.setSampling(sampling);
		}
		setSamplingParameters(unit, texture, sampling);
	}

	void setSamplingParameters(int unit, @NonNull GlTexture texture,
			@NonNull Sampling sampling) {
		bindTexture(unit, texture);
		int target = texture.getTarget();
		int minFilter = GlSampling.minFilter(sampling);
		int wrapS = GlSampling.wrap(sampling.wrapS());
		int wrapT = GlSampling.wrap(sampling.wrapT());
		if (target == GLES11Ext.GL_TEXTURE_EXTERNAL_OES) {
			minFilter = switch (minFilter) {
				case GLES20.GL_NEAREST, GLES20.GL_LINEAR -> minFilter;
				default -> GLES20.GL_LINEAR;
			};
			wrapS = GLES20.GL_CLAMP_TO_EDGE;
			wrapT = GLES20.GL_CLAMP_TO_EDGE;
		}
		GLES20.glTexParameteri(
				target,
				GLES20.GL_TEXTURE_MIN_FILTER,
				minFilter);
		GLES20.glTexParameteri(
				target,
				GLES20.GL_TEXTURE_MAG_FILTER,
				GlSampling.magFilter(sampling));
		GLES20.glTexParameteri(
				target,
				GLES20.GL_TEXTURE_WRAP_S,
				wrapS);
		GLES20.glTexParameteri(
				target,
				GLES20.GL_TEXTURE_WRAP_T,
				wrapT);
	}

	void allocateTexture2D(@NonNull GlTexture2D texture, int width, int height) {
		allocateTexture2D(texture, width, height, GLES20.GL_RGBA,
				GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE);
	}

	// Returns why it could not, or null.
	@Nullable
	String allocateTexture2D(@NonNull GlTexture2D texture, int width,
			int height, int internalFormat, int layout, int type) {
		if (!texture.isValid()) {
			return NO_NAME;
		}
		clearGlErrors();
		bindTexture(0, texture);
		GLES20.glTexImage2D(
				GLES20.GL_TEXTURE_2D,
				0,
				internalFormat,
				width,
				height,
				0,
				layout,
				type,
				null);
		bytes.put("t" + texture.getId(), null,
				(long) width * height * pixel(internalFormat, type));
		texture.setSize(width, height);
		return takeError("glTexImage2D");
	}

	// OpenGL ES 3.0: with this many mip levels, which can never change:
	// only then GL draws into one level while another alone is read
	// (OpenGL ES 3.0.6, 4.4.4.1). Returns why it could not, or null.
	@Nullable
	String allocateLevels(@NonNull GlTexture2D texture, int width,
			int height, int levels, int internalFormat) {
		if (!texture.isValid()) {
			return NO_NAME;
		}
		clearGlErrors();
		bindTexture(0, texture);
		GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, levels,
				internalFormat == GLES20.GL_RGBA
						? GLES30.GL_RGBA8 : internalFormat, width, height);
		texture.setSize(width, height);
		texture.setLevels(0, levels - 1);
		long all = 0;
		for (int i = 0; i < levels; ++i) {
			all += (long) Math.max(1, width >> i) * Math.max(1, height >> i) *
					pixel(internalFormat, 0);
		}
		bytes.put("t" + texture.getId(), null, all);
		return takeError("glTexStorage2D");
	}

	// Replaces the texture's rows with width x height RGBA half floats, of
	// the type allocateTexture2D was given. Returns why it could not, or null.
	@Nullable
	String uploadHalfFloats(@NonNull GlTexture2D texture, int width,
			int height, int type, @NonNull Buffer halves) {
		if (!texture.isValid()) {
			return NO_NAME;
		}
		clearGlErrors();
		bindTexture(0, texture);
		GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height,
				GLES20.GL_RGBA, type, halves);
		return takeError("glTexSubImage2D");
	}

	// What the context names, from its version and extensions.
	@NonNull
	TargetFormats targetFormats(int glesVersion) {
		return TargetFormats.of(glesVersion, extensions());
	}

	// A device may name drawing into half-float or float textures and
	// fail at it, so each format a build uses that GL does not promise is
	// tried once, on a small target, and kept in the result.
	@NonNull
	TargetFormats tried(@NonNull TargetFormats formats,
			@NonNull Collection<Format> used) {
		for (var format : used) {
			if (formats.asks(format)) {
				formats = formats.tried(format, drawsInto(formats, format));
			}
		}
		return formats;
	}

	@NonNull
	String extensions() {
		String extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS);
		return extensions != null ? extensions : "";
	}

	// Made as PassTarget makes one; nothing it makes is left behind.
	private boolean drawsInto(@NonNull TargetFormats formats,
			@NonNull Format format) {
		var texture = createTexture2D();
		var framebuffer = createFramebuffer();
		try {
			if (allocateTexture2D(texture, PROBE_SIZE, PROBE_SIZE,
					formats.internalFormat(format), formats.layout(format),
					formats.type(format)) != null) {
				return false;
			}
			applySampling(texture, Sampling.PASS);
			return attachColor(framebuffer, texture) == null &&
					checkFramebufferStatus(framebuffer) ==
							GLES20.GL_FRAMEBUFFER_COMPLETE;
		} finally {
			bindFramebuffer(null);
			deleteFramebuffer(framebuffer);
			deleteTexture(texture);
		}
	}

	@Nullable
	String uploadTexture2D(@NonNull GlTexture2D texture,
			@NonNull Bitmap bitmap,
			boolean flipY) {
		if (!texture.isValid()) {
			return NO_NAME;
		}
		clearGlErrors();
		bindTexture(0, texture);
		String message = uploadBitmapInternal(
				GLES20.GL_TEXTURE_2D,
				bitmap,
				flipY);
		if (message == null) {
			texture.setSize(bitmap.getWidth(), bitmap.getHeight());
			bytes.put("t" + texture.getId(), null,
					4L * bitmap.getWidth() * bitmap.getHeight());
		}
		return message;
	}

	// Takes RGBA8 rows from the bottom.
	@Nullable
	String uploadTexture2D(@NonNull GlTexture2D texture,
			int width,
			int height,
			@NonNull Buffer rgba) {
		if (!texture.isValid()) {
			return NO_NAME;
		}
		clearGlErrors();
		bindTexture(0, texture);
		String message = uploadRgba(GLES20.GL_TEXTURE_2D, width, height, rgba);
		if (message == null) {
			bytes.put("t" + texture.getId(), null, 4L * width * height);
			texture.setSize(width, height);
		}
		return message;
	}

	// GLES3: one whole number of bytes a pixel, rows from the first, for a
	// usampler2D.
	@Nullable
	String uploadWholeTexture2D(@NonNull GlTexture2D texture, int width,
			int height, int bytes, @NonNull Buffer data) {
		if (!texture.isValid()) {
			return NO_NAME;
		}
		clearGlErrors();
		bindTexture(0, texture);
		GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
		GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0,
				bytes == 1 ? GLES30.GL_R8UI
						: bytes == 2 ? GLES30.GL_R16UI : GLES30.GL_R32UI,
				width, height, 0, GLES30.GL_RED_INTEGER,
				bytes == 1 ? GLES20.GL_UNSIGNED_BYTE
						: bytes == 2 ? GLES20.GL_UNSIGNED_SHORT
						: GLES20.GL_UNSIGNED_INT, data);
		GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
		String message = takeError("glTexImage2D");
		if (message == null) {
			texture.setSize(width, height);
			texture.setWhole(true);
			this.bytes.put("t" + texture.getId(), null,
					(long) bytes * width * height);
		}
		return message;
	}

	// Takes face 0 to 5, +X, -X, +Y, -Y, +Z, -Z, as RGBA8 rows from the
	// top.
	@Nullable
	String uploadCubemapFace(@NonNull GlCubemap cubemap,
			int face,
			int side,
			@NonNull Buffer rgba) {
		if (!cubemap.isValid()) {
			return NO_NAME;
		}
		clearGlErrors();
		bindTexture(0, cubemap);
		String message = uploadRgba(GLES20.GL_TEXTURE_CUBE_MAP_POSITIVE_X + face,
				side, side, rgba);
		if (message == null) {
			cubemap.setSideLength(side);
			bytes.put("t" + cubemap.getId(), null, 24L * side * side);
		}
		return message;
	}

	// Returns why it could not, or null.
	@Nullable
	String generateMipmap(@NonNull GlTexture texture) {
		if (!texture.isValid()) {
			return NO_NAME;
		} else if (texture.getTarget() == GLES11Ext.GL_TEXTURE_EXTERNAL_OES) {
			return null;
		}
		clearGlErrors();
		bindTexture(0, texture);
		bytes.mipmaps("t" + texture.getId());
		GLES20.glGenerateMipmap(texture.getTarget());
		return takeError("glGenerateMipmap");
	}

	// Mipmaps of a texture generateMipmap() made them of before, as in
	// every frame: asking for errors would wait for the GPU.
	void updateMipmap(@NonNull GlTexture texture) {
		if (texture.isValid()) {
			bindTexture(0, texture);
			GLES20.glGenerateMipmap(texture.getTarget());
		}
	}

	// Before GL calls whose own errors takeError() reports.
	void clearErrors() {
		clearGlErrors();
	}

	// What a call of this class said, for a screen to word.
	@NonNull
	static Said said(@NonNull String problem) {
		var matcher = GL_ERROR.matcher(problem);
		return matcher.matches()
				? Said.of(Said.Kind.GL_FAILED, matcher.group(1),
						matcher.group(2))
				: Said.told(problem);
	}

	// Why the GL calls since clearErrors() failed, or null.
	@Nullable
	String takeError(@NonNull String call) {
		int error = getLastGlError();
		return error != GLES20.GL_NO_ERROR
				? call + " failed with GL error 0x" + Integer.toHexString(error)
				: null;
	}

	// Covers the viewport with the program in use.
	void draw(@NonNull FullScreenQuad quad) {
		GLES20.glEnableVertexAttribArray(FullScreenQuad.POSITION_LOCATION);
		GLES20.glVertexAttribPointer(
				FullScreenQuad.POSITION_LOCATION,
				2,
				GLES20.GL_BYTE,
				false,
				0,
				quad.vertices);
		GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
	}

	// Draws what a vertex shader says with the program in use: its
	// vertices numbered from 0 and with no attributes, all of them copies
	// times in one call, blended into what is there.
	void drawVertices(@NonNull Draw draw) {
		GLES20.glDisableVertexAttribArray(FullScreenQuad.POSITION_LOCATION);
		GLES20.glEnable(GLES20.GL_BLEND);
		if (draw.blend() == Blend.ADD) {
			GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE);
		} else {
			GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA,
					GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ONE,
					GLES20.GL_ONE_MINUS_SRC_ALPHA);
		}
		GLES30.glDrawArraysInstanced(glMode(draw.mode()), 0,
				draw.vertices(), draw.copies());
		GLES20.glDisable(GLES20.GL_BLEND);
	}

	// GLES3. A texture of 2 x 2 pixels of four whole numbers.
	@NonNull
	GlTexture2D createWholeTexture() {
		var texture = createTexture2D();
		allocateTexture2D(texture, 2, 2, GLES30.GL_RGBA32UI,
				GLES30.GL_RGBA_INTEGER, GLES20.GL_UNSIGNED_INT);
		return texture;
	}

	// GLES3. A pixel of the attachment at location of the bound
	// framebuffer, of whole numbers.
	void readWhole(int location, int x, int y, @NonNull Buffer into) {
		GLES30.glReadBuffer(GLES20.GL_COLOR_ATTACHMENT0 + location);
		GLES20.glReadPixels(x, y, 1, 1, GLES30.GL_RGBA_INTEGER,
				GLES20.GL_UNSIGNED_INT, into);
		GLES30.glReadBuffer(GLES20.GL_COLOR_ATTACHMENT0);
	}

	// The framebuffer bound and the viewport, for restoreTarget().
	@NonNull
	int[] boundTarget() {
		var target = new int[5];
		GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, target, 0);
		var viewport = new int[4];
		GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, viewport, 0);
		System.arraycopy(viewport, 0, target, 1, 4);
		return target;
	}

	void restoreTarget(@NonNull int[] target) {
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target[0]);
		GLES20.glViewport(target[1], target[2], target[3], target[4]);
	}

	// GLES3. The same without blending: count vertices, copies times.
	void drawArrays(int mode, int count, int copies) {
		GLES20.glDisableVertexAttribArray(FullScreenQuad.POSITION_LOCATION);
		GLES30.glDrawArraysInstanced(mode, 0, count, copies);
	}

	// GLES3. Whether any sample is drawn until endQuery().
	void beginQuery(int query) {
		GLES30.glBeginQuery(GLES30.GL_ANY_SAMPLES_PASSED, query);
	}

	void endQuery() {
		GLES30.glEndQuery(GLES30.GL_ANY_SAMPLES_PASSED);
	}

	// 1 when a sample was drawn and 0 when none was, -1 while the GPU has
	// not said so yet.
	int queryResult(int query) {
		int[] result = new int[1];
		GLES30.glGetQueryObjectuiv(query, GLES30.GL_QUERY_RESULT_AVAILABLE,
				result, 0);
		if (result[0] == 0) {
			return -1;
		}
		GLES30.glGetQueryObjectuiv(query, GLES30.GL_QUERY_RESULT, result, 0);
		return result[0] != 0 ? 1 : 0;
	}

	// GLES3. A buffer of size bytes the GPU writes and the CPU reads.
	int createReadBuffer(int size) {
		int[] buffer = new int[1];
		GLES20.glGenBuffers(1, buffer, 0);
		GLES20.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer[0]);
		GLES20.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, size, null,
				GLES30.GL_STREAM_READ);
		bytes.put("b" + buffer[0], null, size);
		GLES20.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
		return buffer[0];
	}

	void deleteReadBuffer(int buffer) {
		bytes.remove("b" + buffer);
		GLES20.glDeleteBuffers(1, new int[]{buffer}, 0);
	}

	// Whether copyTexels() is there: Android 6 lacks the call.
	@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.N)
	boolean copiesTexels() {
		return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N;
	}

	// GLES3. Asks the GPU to put a part of a level of texture at offset into buffer,
	// four numbers of layout and type a pixel, and waits for nothing.
	@RequiresApi(Build.VERSION_CODES.N)
	void copyTexels(@NonNull GlTexture2D texture, int level, int x, int y,
			int width, int height, int layout, int type, int buffer, int offset) {
		var framebuffer = createFramebuffer();
		attachColor(framebuffer, texture, 0, level);
		GLES20.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer);
		GLES30.glReadPixels(x, y, width, height, layout, type, offset);
		GLES20.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
		bindFramebuffer(null);
		deleteFramebuffer(framebuffer);
	}

	// GLES3. Passed once the GPU has done all it was asked so far.
	long createFence() {
		return GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
	}

	boolean hasPassed(long fence) {
		int state = GLES30.glClientWaitSync(fence,
				GLES30.GL_SYNC_FLUSH_COMMANDS_BIT, 0);
		return state != GLES30.GL_TIMEOUT_EXPIRED;
	}

	void deleteFence(long fence) {
		GLES30.glDeleteSync(fence);
	}

	// GLES3. The size bytes of a read buffer, until unmapBuffer(), or null.
	// Once for each buffer: the emulator has only zeros the second time.
	@Nullable
	ByteBuffer mapBuffer(int buffer, int size) {
		GLES20.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer);
		var mapped = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0,
				size, GLES30.GL_MAP_READ_BIT);
		GLES20.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
		return mapped instanceof ByteBuffer bytes ? bytes : null;
	}

	// GLES3. False when what was read meanwhile may be wrong.
	boolean unmapBuffer(int buffer) {
		GLES20.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer);
		boolean whole = GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER);
		GLES20.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
		return whole;
	}

	// GLES3. What the vertex shader hands on in names goes to buffer: a
	// program with an empty fragment shader, linked for transform feedback.
	@NonNull
	GlProgramBuildResult createCaptureProgram(
			@NonNull String vertexSource,
			@Nullable SourceMap vertexSourceMap,
			@NonNull String fragmentSource,
			@NonNull String[] names) {
		return finishProgram(start(vertexSource, vertexSourceMap,
				fragmentSource, null, names));
	}

	// GLES3. Of size bytes: these, or with null what the GPU writes.
	int createBuffer(int size, @Nullable Buffer data) {
		int[] buffer = new int[1];
		GLES20.glGenBuffers(1, buffer, 0);
		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer[0]);
		GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, size, data, data != null
				? GLES20.GL_STATIC_DRAW : GLES30.GL_DYNAMIC_COPY);
		bytes.put("b" + buffer[0], null, size);
		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
		return buffer[0];
	}

	void deleteBuffer(int buffer) {
		bytes.remove("b" + buffer);
		GLES20.glDeleteBuffers(1, new int[]{buffer}, 0);
	}

	// GLES3. Runs vertices of each of copies through the program in use,
	// drawing nothing, one record each into buffer. The buffer must be no
	// attribute of the bound vertex array and the framebuffer must not hold
	// a texture the program reads, or GL refuses.
	void capture(int buffer, int vertices, int copies) {
		GLES20.glDisableVertexAttribArray(FullScreenQuad.POSITION_LOCATION);
		GLES30.glBindBufferBase(GLES30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, buffer);
		GLES20.glEnable(GLES30.GL_RASTERIZER_DISCARD);
		GLES30.glBeginTransformFeedback(GLES20.GL_POINTS);
		GLES30.glDrawArraysInstanced(GLES20.GL_POINTS, 0, vertices, copies);
		GLES30.glEndTransformFeedback();
		GLES20.glDisable(GLES30.GL_RASTERIZER_DISCARD);
		GLES30.glBindBufferBase(GLES30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, 0);
	}

	// GLES3. A read buffer with the size bytes of buffer.
	int copyBuffer(int buffer, int size) {
		int copy = createReadBuffer(size);
		GLES20.glBindBuffer(GLES30.GL_COPY_READ_BUFFER, buffer);
		GLES20.glBindBuffer(GLES30.GL_COPY_WRITE_BUFFER, copy);
		GLES30.glCopyBufferSubData(GLES30.GL_COPY_READ_BUFFER,
				GLES30.GL_COPY_WRITE_BUFFER, 0, 0, size);
		GLES20.glBindBuffer(GLES30.GL_COPY_READ_BUFFER, 0);
		GLES20.glBindBuffer(GLES30.GL_COPY_WRITE_BUFFER, 0);
		return copy;
	}

	// GLES3. buffer's records of stride bytes: position, 4 floats, at
	// location 0 and, where sized, the point size after it at 1, else 1.
	int createVertexArray(int buffer, int stride, boolean sized) {
		int[] array = new int[1];
		GLES30.glGenVertexArrays(1, array, 0);
		GLES30.glBindVertexArray(array[0]);
		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer);
		GLES20.glEnableVertexAttribArray(0);
		GLES20.glVertexAttribPointer(0, 4, GLES20.GL_FLOAT, false, stride, 0);
		if (sized) {
			GLES20.glEnableVertexAttribArray(1);
			GLES20.glVertexAttribPointer(1, 1, GLES20.GL_FLOAT, false, stride,
					16);
		} else {
			GLES20.glVertexAttrib1f(1, 1f);
		}
		GLES30.glBindVertexArray(0);
		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
		return array[0];
	}

	void deleteVertexArray(int array) {
		GLES30.glDeleteVertexArrays(1, new int[]{array}, 0);
	}

	// GLES3. count of array's vertices, or of the indices given, where the
	// highest one starts a new strip.
	void drawNet(int array, int mode, int count, int indices) {
		GLES30.glBindVertexArray(array);
		if (indices == 0) {
			GLES20.glDrawArrays(mode, 0, count);
		} else {
			GLES20.glEnable(GLES30.GL_PRIMITIVE_RESTART_FIXED_INDEX);
			GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indices);
			GLES20.glDrawElements(mode, count, GLES20.GL_UNSIGNED_INT, 0);
			GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
			GLES20.glDisable(GLES30.GL_PRIMITIVE_RESTART_FIXED_INDEX);
		}
		GLES30.glBindVertexArray(0);
	}

	// Adds what is drawn to what is there, until GL_BLEND is off.
	void blendAdd() {
		GLES20.glEnable(GLES20.GL_BLEND);
		GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE);
	}

	static int glMode(@NonNull Mode mode) {
		return switch (mode) {
			case POINTS -> GLES20.GL_POINTS;
			case LINES -> GLES20.GL_LINES;
			case LINE_STRIP -> GLES20.GL_LINE_STRIP;
			case LINE_LOOP -> GLES20.GL_LINE_LOOP;
			case TRIANGLES -> GLES20.GL_TRIANGLES;
			case TRIANGLE_STRIP -> GLES20.GL_TRIANGLE_STRIP;
			case TRIANGLE_FAN -> GLES20.GL_TRIANGLE_FAN;
		};
	}

	// GLES3. 0 when none could be made.
	int createSampler(@NonNull Sampling sampling) {
		int[] sampler = new int[1];
		clearGlErrors();
		GLES30.glGenSamplers(1, sampler, 0);
		if (getLastGlError() != GLES20.GL_NO_ERROR || sampler[0] == 0) {
			return 0;
		}
		GLES30.glSamplerParameteri(sampler[0], GLES30.GL_TEXTURE_MIN_FILTER,
				GlSampling.minFilter(sampling));
		GLES30.glSamplerParameteri(sampler[0], GLES30.GL_TEXTURE_MAG_FILTER,
				GlSampling.magFilter(sampling));
		GLES30.glSamplerParameteri(sampler[0], GLES30.GL_TEXTURE_WRAP_S,
				GlSampling.wrap(sampling.wrapS()));
		GLES30.glSamplerParameteri(sampler[0], GLES30.GL_TEXTURE_WRAP_T,
				GlSampling.wrap(sampling.wrapT()));
		return sampler[0];
	}

	// 0 lets the unit sample by texture parameters again.
	void bindSampler(int unit, int sampler) {
		GLES30.glBindSampler(unit, sampler);
	}

	void deleteSamplers(@NonNull int[] samplers) {
		GLES30.glDeleteSamplers(samplers.length, samplers, 0);
	}

	@NonNull
	GlFramebuffer createFramebuffer() {
		int[] framebuffers = new int[1];
		clearGlErrors();
		GLES20.glGenFramebuffers(1, framebuffers, 0);
		if (getLastGlError() != GLES20.GL_NO_ERROR) {
			GLES20.glDeleteFramebuffers(1, framebuffers, 0);
			return new GlFramebuffer(0);
		}
		return new GlFramebuffer(framebuffers[0]);
	}

	void deleteFramebuffer(@Nullable GlFramebuffer framebuffer) {
		if (framebuffer == null || !framebuffer.isValid()) {
			return;
		}
		GLES20.glDeleteFramebuffers(1, new int[]{framebuffer.getId()}, 0);
		framebuffer.invalidate();
	}

	void bindFramebuffer(@Nullable GlFramebuffer framebuffer) {
		int framebufferId = framebuffer != null && framebuffer.isValid()
				? framebuffer.getId()
				: 0;
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebufferId);
	}

	// Returns why it could not, or null.
	@Nullable
	String attachColor(@NonNull GlFramebuffer framebuffer,
			@NonNull GlTexture2D texture) {
		return attachColor(framebuffer, texture, 0, 0);
	}

	// A mip level of it, as the attachment of an out variable at location.
	@Nullable
	String attachColor(@NonNull GlFramebuffer framebuffer,
			@NonNull GlTexture2D texture, int location, int level) {
		if (!framebuffer.isValid() || !texture.isValid()) {
			return NO_NAME;
		}
		clearGlErrors();
		bindFramebuffer(framebuffer);
		GLES20.glFramebufferTexture2D(
				GLES20.GL_FRAMEBUFFER,
				GLES20.GL_COLOR_ATTACHMENT0 + location,
				GLES20.GL_TEXTURE_2D,
				texture.getId(),
				level);
		if (location == 0 || framebuffer.getColorAttachment() == null) {
			framebuffer.setColorAttachment(texture, level);
		}
		return takeError("glFramebufferTexture2D");
	}

	// Draws only into the attachments at the locations in read, as bits.
	void drawBuffers(@NonNull GlFramebuffer framebuffer, int read) {
		int[] buffers = new int[32 - Integer.numberOfLeadingZeros(read)];
		for (int i = 0; i < buffers.length; ++i) {
			buffers[i] = (read & 1 << i) != 0
					? GLES20.GL_COLOR_ATTACHMENT0 + i
					: GLES30.GL_NONE;
		}
		bindFramebuffer(framebuffer);
		GLES30.glDrawBuffers(buffers.length, buffers, 0);
	}

	// How many out variables a pass may write: draw buffers and color
	// attachments, whichever is fewer; 1 before OpenGL ES 3.0.
	int getMaxOutputs() {
		return maxOutputs;
	}

	// The status of this framebuffer, or 0 when it is not the one bound:
	// the window's framebuffer is complete whatever failed.
	int checkFramebufferStatus(@NonNull GlFramebuffer framebuffer) {
		if (!framebuffer.isValid()) {
			return 0;
		}
		bindFramebuffer(framebuffer);
		int[] bound = new int[1];
		GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, bound, 0);
		return bound[0] == framebuffer.getId()
				? GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
				: 0;
	}

	// Any thread: what more a fragment shader that did not compile says.
	void setCompileHint(@Nullable CompileHint hint) {
		this.hint = hint;
	}

	@NonNull
	final GlProgramBuildResult createProgram(
			@NonNull String vertexSource,
			@NonNull String fragmentSource,
			@Nullable SourceMap fragmentSourceMap) {
		return createProgram(vertexSource, null, fragmentSource,
				fragmentSourceMap);
	}

	// A vertexSourceMap maps the messages of the pass's own vertex shader.
	@NonNull
	GlProgramBuildResult createProgram(
			@NonNull String vertexSource,
			@Nullable SourceMap vertexSourceMap,
			@NonNull String fragmentSource,
			@Nullable SourceMap fragmentSourceMap) {
		return finishProgram(startProgram(vertexSource, vertexSourceMap,
				fragmentSource, fragmentSourceMap));
	}

	// Whether the driver makes programs beside this thread and says when one
	// is made, so that many can be started at once. Else startProgram() may
	// take as long as the compiler does.
	boolean tellsWhenMade() {
		return tellsWhenMade;
	}

	@NonNull
	Started startProgram(
			@NonNull String vertexSource,
			@Nullable SourceMap vertexSourceMap,
			@NonNull String fragmentSource,
			@Nullable SourceMap fragmentSourceMap) {
		return start(vertexSource, vertexSourceMap, fragmentSource,
				fragmentSourceMap, null);
	}

	// Never waits. When it is, finishProgram() does not either. A driver
	// that gives no answer, as in a lost context, is not asked for ever.
	boolean isMade(@NonNull Started started) {
		if (!tellsWhenMade || started.failure() != null) {
			return true;
		}
		int[] made = {GLES20.GL_TRUE};
		GLES20.glGetProgramiv(started.program(), COMPLETION_STATUS, made, 0);
		return made[0] != 0;
	}

	void dropProgram(@NonNull Started started) {
		if (started.failure() == null) {
			GLES20.glDeleteShader(started.vertex());
			GLES20.glDeleteShader(started.fragment());
			GLES20.glDeleteProgram(started.program());
		}
	}

	@NonNull
	private Started start(
			@NonNull String vertexSource,
			@Nullable SourceMap vertexSourceMap,
			@NonNull String fragmentSource,
			@Nullable SourceMap fragmentSourceMap,
			@Nullable String[] captured) {
		GlProgramBuildResult failure = null;
		int fragment = 0;
		int program = 0;
		int vertex = startShader(GLES20.GL_VERTEX_SHADER, vertexSource);
		// To ask how it went is to wait for it.
		var refusal = vertex != 0 && tellsWhenMade ? null
				: refusal(vertex, vertexSource, vertexSourceMap, false);
		if (refusal != null) {
			failure = GlProgramBuildResult.vertexFailure(refusal);
		} else {
			fragment = startShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
			refusal = fragment != 0 && tellsWhenMade ? null
					: refusal(fragment, fragmentSource, fragmentSourceMap,
							true);
			if (refusal != null) {
				failure = GlProgramBuildResult.failure(refusal);
			} else {
				program = GLES20.glCreateProgram();
				if (program == 0) {
					failure = GlProgramBuildResult.failure(List.of(
							ProjectDiagnostic.error(
									"Cannot create program; restart the app")));
				}
			}
		}
		if (failure != null) {
			GLES20.glDeleteShader(vertex);
			GLES20.glDeleteShader(fragment);
		} else {
			GLES20.glAttachShader(program, vertex);
			GLES20.glAttachShader(program, fragment);
			GLES20.glBindAttribLocation(
					program,
					FullScreenQuad.POSITION_LOCATION,
					FullScreenQuad.POSITION);
			if (captured != null) {
				GLES30.glTransformFeedbackVaryings(program, captured,
						GLES30.GL_INTERLEAVED_ATTRIBS);
			}
			GLES20.glLinkProgram(program);
		}
		return new Started(vertexSource, vertexSourceMap, fragmentSource,
				fragmentSourceMap, vertex, fragment, program, failure);
	}

	// Waits until it is made.
	@NonNull
	GlProgramBuildResult finishProgram(@NonNull Started started) {
		if (started.failure() != null) {
			return started.failure();
		}
		var vertexSourceMap = started.vertexSourceMap();
		var fragmentSourceMap = started.fragmentSourceMap();
		if (tellsWhenMade) {
			var refusal = refusal(started.vertex(), started.vertexSource(),
					vertexSourceMap, false);
			if (refusal != null) {
				dropProgram(started);
				return GlProgramBuildResult.vertexFailure(refusal);
			}
			refusal = refusal(started.fragment(), started.fragmentSource(),
					fragmentSourceMap, true);
			if (refusal != null) {
				dropProgram(started);
				return GlProgramBuildResult.failure(refusal);
			}
		}
		GLES20.glDeleteShader(started.vertex());
		GLES20.glDeleteShader(started.fragment());

		int programId = started.program();
		int[] linkStatus = new int[1];
		GLES20.glGetProgramiv(programId, GLES20.GL_LINK_STATUS, linkStatus, 0);
		if (linkStatus[0] != GLES20.GL_TRUE) {
			// The numbers of a link log of two files name neither.
			List<ProjectDiagnostic> infoLog = DriverLog.parse(
					GLES20.glGetProgramInfoLog(programId),
					vertexSourceMap != null ? null : fragmentSourceMap);
			GLES20.glDeleteProgram(programId);
			return GlProgramBuildResult.linkFailure(infoLog);
		}

		var program = new GlProgram(programId, queryActiveUniforms(programId));
		// With a pass's own vertex shader the driver refuses too many
		// units of a stage as it links.
		ProjectDiagnostic unitError = vertexSourceMap != null ? null
				: program.checkTextureUnits(maxTextureUnits);
		if (unitError != null) {
			GLES20.glDeleteProgram(programId);
			return GlProgramBuildResult.failure(List.of(unitError));
		}
		useProgram(program);
		for (GlUniform sampler : program.getSamplers()) {
			int[] units = sampler.units();
			// Drivers that emulate a samplerExternalOES as a sampler2D,
			// the emulator's among them, see its unit only through
			// glUniform1i.
			if (units.length == 1) {
				GLES20.glUniform1i(sampler.location(), units[0]);
			} else {
				GLES20.glUniform1iv(sampler.location(), units.length, units, 0);
			}
		}
		return GlProgramBuildResult.success(program);
	}

	@NonNull
	private static List<GlUniform> queryActiveUniforms(int programId) {
		int[] count = new int[1];
		GLES20.glGetProgramiv(programId, GLES20.GL_ACTIVE_UNIFORMS, count, 0);
		List<GlUniform> uniforms = new ArrayList<>();
		int[] size = new int[1];
		int[] type = new int[1];
		for (int i = 0; i < count[0]; ++i) {
			String name = GLES20.glGetActiveUniform(programId, i, size, 0, type, 0);
			if (name == null || name.isEmpty()) {
				continue;
			}
			uniforms.add(new GlUniform(name, type[0], size[0],
					GLES20.glGetUniformLocation(programId, name)));
		}
		return uniforms;
	}

	void deleteProgram(@Nullable GlProgram program) {
		if (program == null || !program.isValid()) {
			return;
		}
		GLES20.glDeleteProgram(program.getId());
		program.invalidate();
	}

	void useProgram(@Nullable GlProgram program) {
		int programId = program != null && program.isValid()
				? program.getId()
				: 0;
		GLES20.glUseProgram(programId);
	}

	// What the engine wrote into program is zero again, as after a link;
	// its samplers keep their units.
	void clearUniforms(@NonNull GlProgram program) {
		useProgram(program);
		for (var uniform : program.getUniforms().values()) {
			int location = uniform.location();
			int size = uniform.size();
			var zeros = new float[9 * size];
			switch (uniform.type()) {
				case GLES20.GL_INT, GLES20.GL_BOOL -> uniform1i(location, 0);
				case GLES20.GL_INT_VEC2 -> uniform2i(location, 0, 0);
				case GLES20.GL_FLOAT -> uniform1f(location, 0f);
				case GLES20.GL_FLOAT_VEC2, GLES20.GL_BOOL_VEC2 ->
						uniform2fv(location, size, zeros);
				case GLES20.GL_FLOAT_VEC3, GLES20.GL_BOOL_VEC3 ->
						uniform3fv(location, size, zeros);
				case GLES20.GL_FLOAT_VEC4, GLES20.GL_BOOL_VEC4 ->
						uniform4fv(location, size, zeros);
				case GLES20.GL_FLOAT_MAT2 -> uniformMatrix2fv(location, zeros);
				case GLES20.GL_FLOAT_MAT3 -> uniformMatrix3fv(location, zeros);
				default -> {
					// A sampler, or of a type the engine never writes.
				}
			}
		}
	}

	int getUniformLocation(@NonNull GlProgram program, @NonNull String name) {
		GlUniform uniform = program.getUniforms().get(name);
		return uniform != null ? uniform.location() : -1;
	}

	void uniform1i(int location, int value) {
		if (location > -1) {
			GLES20.glUniform1i(location, value);
		}
	}

	// GLES3: an unsigned int, its bits in value.
	void uniform1ui(int location, int value) {
		if (location > -1) {
			GLES30.glUniform1ui(location, value);
		}
	}

	void uniform2i(int location, int x, int y) {
		if (location > -1) {
			GLES20.glUniform2i(location, x, y);
		}
	}

	void uniform1f(int location, float value) {
		if (location > -1) {
			GLES20.glUniform1f(location, value);
		}
	}

	void uniform2fv(int location, int count, @NonNull float[] values) {
		if (location > -1 && count > 0) {
			GLES20.glUniform2fv(location, count, values, 0);
		}
	}

	void uniform3fv(int location, int count, @NonNull float[] values) {
		if (location > -1 && count > 0) {
			GLES20.glUniform3fv(location, count, values, 0);
		}
	}

	void uniform4fv(int location, int count, @NonNull float[] values) {
		if (location > -1 && count > 0) {
			GLES20.glUniform4fv(location, count, values, 0);
		}
	}

	// GLES 2.0 only takes matrices column by column, without transposing.
	void uniformMatrix2fv(int location, @NonNull float[] values) {
		if (location > -1) {
			GLES20.glUniformMatrix2fv(location, 1, false, values, 0);
		}
	}

	void uniformMatrix3fv(int location, @NonNull float[] values) {
		if (location > -1) {
			GLES20.glUniformMatrix3fv(location, 1, false, values, 0);
		}
	}

	void readPixels(int x, int y, int width, int height, @NonNull Buffer buffer) {
		GLES20.glReadPixels(
				x,
				y,
				width,
				height,
				GLES20.GL_RGBA,
				GLES20.GL_UNSIGNED_BYTE,
				buffer);
	}

	// Rows from x, y of the bound framebuffer, four numbers of layout and type
	// a pixel. Returns why it could not, or null.
	@Nullable
	String readTexels(int x, int y, int width, int rows, int layout, int type,
			@NonNull Buffer buffer) {
		clearGlErrors();
		GLES20.glReadPixels(x, y, width, rows, layout, type, buffer);
		return takeError("glReadPixels");
	}

	// Replaces rows from x, y of a level of texture with tightly packed pixels
	// of layout and type. Returns why it could not, or null.
	@Nullable
	String writeTexels(@NonNull GlTexture2D texture, int level, int x, int y,
			int width, int rows, int layout, int type, @NonNull Buffer pixels) {
		if (!texture.isValid()) {
			return NO_NAME;
		}
		clearGlErrors();
		bindTexture(0, texture);
		GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
		GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, level, x, y, width, rows,
				layout, type, pixels);
		GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
		return takeError("glTexSubImage2D");
	}

	// GLES3: four floats a pixel of the bound target of half floats.
	// Waits until they are drawn. Returns why it could not, or null.
	@Nullable
	String readFloats(int width, int height, @NonNull Buffer buffer) {
		clearGlErrors();
		GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA,
				GLES20.GL_FLOAT, buffer);
		return takeError("glReadPixels");
	}

	// 0 when none could be made.
	private static int startShader(int type, @NonNull String source) {
		int shader = GLES20.glCreateShader(type);
		if (shader != 0) {
			GLES20.glShaderSource(shader, source);
			GLES20.glCompileShader(shader);
		}
		return shader;
	}

	// Waits until it is compiled. Null when it is, else why it is not.
	@Nullable
	private List<ProjectDiagnostic> refusal(int shader,
			@NonNull String source,
			@Nullable SourceMap sourceMap,
			boolean ofFragment) {
		if (shader == 0) {
			return List.of(ProjectDiagnostic.error(
					"Cannot create shader; restart the app"));
		}
		int[] compiled = new int[1];
		GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
		if (compiled[0] != 0) {
			return null;
		}
		String log = GLES20.glGetShaderInfoLog(shader);
		List<ProjectDiagnostic> infoLog = EqualNames.tell(
				DriverLog.parse(log, sourceMap), source, sourceMap);
		var hint = this.hint;
		if (ofFragment && sourceMap != null && hint != null) {
			ProjectDiagnostic first = DriverLog.firstError(
					DriverLog.parse(log, null));
			ProjectDiagnostic more = first != null
					? hint.explain(source, sourceMap, first.line(),
							this::firstErrorLine)
					: null;
			if (more != null) {
				infoLog.add(1, more);
			}
		}
		return infoLog;
	}

	// CompileHint.Trial: compiles text as a fragment shader.
	private int firstErrorLine(@NonNull String text) {
		int trial = startShader(GLES20.GL_FRAGMENT_SHADER, text);
		var refusal = refusal(trial, text, null, true);
		GLES20.glDeleteShader(trial);
		if (refusal == null) {
			return Integer.MAX_VALUE;
		}
		ProjectDiagnostic error = DriverLog.firstError(refusal);
		return error != null ? error.line() : 0;
	}

	private static int pixel(int format, int type) {
		return switch (format) {
			case GLES30.GL_R8, GLES30.GL_R8UI -> 1;
			case GLES30.GL_RG8, GLES30.GL_R16F, GLES30.GL_R16UI,
					GLES30.GL_RG8UI -> 2;
			case GLES30.GL_RGBA16F, GLES30.GL_RG32F, GLES30.GL_RGBA16UI,
					GLES30.GL_RG32UI -> 8;
			case GLES30.GL_RGBA32F, GLES30.GL_RGBA32UI -> 16;
			default -> type == GLES20.GL_FLOAT ? 16
					: type == GLES30.GL_HALF_FLOAT || type == 0x8D61 ? 8 : 4;
		};
	}

	// 0 when none could be made.
	private static int genTexture() {
		int[] textures = new int[1];
		clearGlErrors();
		GLES20.glGenTextures(1, textures, 0);
		if (getLastGlError() != GLES20.GL_NO_ERROR) {
			GLES20.glDeleteTextures(1, textures, 0);
			return 0;
		}
		return textures[0];
	}

	// One texel of zeros, opaque for color, nearest, and for a depth
	// texture compared so that it never passes; 0 when no name could be
	// made.
	private static int createEmpty(@NonNull EmptyTexture kind) {
		int name = genTexture();
		if (name == 0) {
			return 0;
		}
		GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
		GLES20.glBindTexture(kind.target, name);
		var zero = ByteBuffer.allocateDirect(4);
		if (kind.format == GLES20.GL_RGBA) {
			zero.put(3, (byte) 0xff);
		}
		switch (kind.target) {
			case GLES20.GL_TEXTURE_2D -> fillEmpty(kind.target, kind, zero);
			case GLES20.GL_TEXTURE_CUBE_MAP -> {
				for (int face : CUBE_MAP_TARGETS) {
					fillEmpty(face, kind, zero);
				}
			}
			case GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_2D_ARRAY ->
					GLES30.glTexImage3D(kind.target, 0, kind.internalFormat,
							1, 1, 1, 0, kind.format, kind.type, zero);
			default -> {
			}
		}
		GLES20.glTexParameteri(kind.target, GLES20.GL_TEXTURE_MIN_FILTER,
				GLES20.GL_NEAREST);
		GLES20.glTexParameteri(kind.target, GLES20.GL_TEXTURE_MAG_FILTER,
				GLES20.GL_NEAREST);
		if (kind.compares) {
			GLES20.glTexParameteri(kind.target, GLES30.GL_TEXTURE_COMPARE_MODE,
					GLES30.GL_COMPARE_REF_TO_TEXTURE);
			GLES20.glTexParameteri(kind.target, GLES30.GL_TEXTURE_COMPARE_FUNC,
					GLES20.GL_NEVER);
		}
		return name;
	}

	private static void fillEmpty(int target, @NonNull EmptyTexture kind,
			@NonNull ByteBuffer pixel) {
		GLES20.glTexImage2D(target, 0, kind.internalFormat, 1, 1, 0,
				kind.format, kind.type, pixel);
	}

	@Nullable
	private static String uploadBitmapInternal(int target,
			@NonNull Bitmap bitmap,
			boolean flipY) {
		return uploadRgba(target, bitmap.getWidth(), bitmap.getHeight(),
				BitmapEditor.createRgbaBuffer(bitmap, flipY));
	}

	@Nullable
	private static String uploadRgba(int target,
			int width,
			int height,
			@NonNull Buffer rgba) {
		// The caller cleared the errors before it bound the texture.
		GLES20.glTexImage2D(
				target,
				0,
				GLES20.GL_RGBA,
				width,
				height,
				0,
				GLES20.GL_RGBA,
				GLES20.GL_UNSIGNED_BYTE,
				rgba);
		int error = getLastGlError();
		if (error != GLES20.GL_NO_ERROR) {
			return "glTexImage2D failed with GL error 0x" + Integer.toHexString(error);
		}
		return null;
	}

	private static void clearGlErrors() {
		while (GLES20.glGetError() != GLES20.GL_NO_ERROR) {
			// Drain stale GL errors so uploads only report their own failures.
		}
	}

	private static int getLastGlError() {
		int lastError = GLES20.GL_NO_ERROR;
		int error;
		while ((error = GLES20.glGetError()) != GLES20.GL_NO_ERROR) {
			lastError = error;
		}
		return lastError;
	}
}
