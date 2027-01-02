package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.Buffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.SourceMap;

// A GL device without GL for JVM tests. It hands out object names,
// links a program by taking every uniform its fragment shader declares
// as active, and records every draw: the texture drawn into, the program,
// the texture on every unit and the uniforms written. A test can make one
// call fail with failAt.
class FakeGlDevice extends GlDevice {
	// What one draw read and wrote. target is the texture drawn into, 0
	// for the surface; framebuffer is the one bound, 0 for the surface;
	// points how many a vertex shader drew and how, 0 for a cover. level is
	// the one of target drawn into, read the first and last level of the
	// texture on each unit, as "1-1", and viewport its size.
	record Draw(int target, int program, Map<Integer, Integer> units,
			Map<String, float[]> uniforms, int framebuffer,
			@Nullable HostDirective.Draw drawn, int level,
			Map<Integer, String> read, String viewport) {
	}

	static final int EMPTY = -1;

	// Whether draw is Rest looking at two pictures, and no pass.
	boolean compares(@NonNull Draw draw) {
		var program = programs.get(draw.program());
		return program != null &&
				program.getUniforms().containsKey("se_now");
	}
	private static final Pattern UNIFORM = Pattern.compile(
			"\\buniform\\s+(?:(?:lowp|mediump|highp)\\s+)?(\\w+)\\s+(\\w+)" +
					"\\s*(?:\\[\\s*(\\d+)\\s*\\])?\\s*;");
	private static final Pattern DEFINE = Pattern.compile(
			"(?m)^\\s*#\\s*define\\s+(\\w+)\\s+(\\w+)\\s*$");
	private static final Pattern COMMENT = Pattern.compile(
			"//[^\n]*|/\\*.*?\\*/", Pattern.DOTALL);

	final List<Draw> draws = new ArrayList<>();
	// What each sampler made samples with, and the sampler last bound to
	// each unit, by what it samples with.
	private final Map<Integer, Sampling> samplings = new HashMap<>();
	final Map<Integer, Sampling> unitSamplings = new HashMap<>();
	// Calls by name, in order, for tests that count them.
	final List<String> calls = new ArrayList<>();
	final Map<Integer, GlProgram> programs = new HashMap<>();
	// The context's minor version, as of OpenGL ES 3.1.
	int minor;
	int maxTextureSize = 4096;
	int maxTextureUnits = 16;
	int maxOutputs = 4;
	int maxVertexTextureUnits = 16;
	int maxCombinedTextureUnits = 32;
	// What a link that fails says.
	String linkLog = "L0008 link failed";
	// The alpha each texture was cleared to last, by name.
	final Map<Integer, Float> clearedAlpha = new HashMap<>();
	private float clearAlpha = 1f;
	// The extensions the context names.
	String extensions = "";
	// Whether a framebuffer with a half-float texture is complete. A
	// device may name the extension for it and still answer no.
	boolean drawsHalfFloat = true;
	// The same for a texture of 32-bit floats.
	boolean drawsFloat = true;
	// The type each texture was allocated with, by name.
	final Map<Integer, Integer> types = new HashMap<>();
	// What each texture written or set holds, four numbers a pixel as
	// floats, rows from the bottom, a level past the first at LEVEL times
	// it more; draws change nothing of it.
	static final int LEVEL = 1 << 20;
	final Map<Integer, float[]> texels = new HashMap<>();
	// Calls of readTexels(), and those that send pixels.
	int reads;
	int uploads;
	// The size of the texture of each framebuffer attachment.
	private final Map<Integer, Integer> widths = new HashMap<>();
	// Whether reading pixels back fails.
	boolean readsBack = true;
	// The name of the call that fails next, or null.
	@Nullable
	String failAt;
	// Textures and framebuffers made and not deleted.
	final java.util.Set<Integer> live = new java.util.HashSet<>();
	// Textures that were allocated or attached.
	final List<Integer> touched = new ArrayList<>();
	int failAfter;
	int[] viewport;
	private final List<Cell> cells = new ArrayList<>();
	private final Map<Integer, Integer> units = new HashMap<>();
	private final Map<Integer, Map<String, float[]>> values = new HashMap<>();
	private int nextName = 1;
	private int program;
	@Nullable
	GlFramebuffer framebuffer;

	@Override
	void createContextResources(int glesVersion) {
		calls.add("createContextResources");
	}

	@Override
	int minorVersion() {
		return minor;
	}

	@Override
	void bindEmptyTextures(@NonNull List<GlUniform> samplers) {
		for (var sampler : samplers) {
			for (int i = 0; i < sampler.size(); ++i) {
				units.put(sampler.unit() + i, EMPTY);
			}
		}
	}

	@Override
	int getMaxTextureSize() {
		return maxTextureSize;
	}

	@Override
	int getMaxCubemapSize() {
		return maxTextureSize;
	}

	@Override
	int getMaxOutputs() {
		return maxOutputs;
	}

	@Override
	float getMaxPointSize() {
		return 64f;
	}

	// The locations of the attachments of each framebuffer, by its name,
	// and the draw buffers it was told to draw into, as bits.
	final Map<Integer, Map<Integer, Integer>> attachments = new HashMap<>();
	// The pixel layout each texture was allocated with, by name.
	final Map<Integer, Integer> layouts = new HashMap<>();
	final Map<Integer, Integer> drawBuffers = new HashMap<>();

	@Override
	void drawBuffers(@NonNull GlFramebuffer framebuffer, int read) {
		calls.add("drawBuffers " + read);
		drawBuffers.put(framebuffer.getId(), read);
	}

	@Override
	void disable(int cap) {
		enabled.remove(cap);
		calls.add("disable " + cap);
	}

	@Override
	void setClearColor(float red, float green, float blue, float alpha) {
		clearAlpha = alpha;
	}

	@Override
	void clear(int mask) {
		calls.add("clear " + target());
		clearedAlpha.put(target(), clearAlpha);
	}

	@Override
	void clearColor(int location) {
		calls.add("clearColor " + target() + " " + location + " " +
				clearAlpha);
	}

	@Override
	void clearWhole(int location) {
		calls.add("clearWhole " + target() + " " + location);
	}

	@Override
	void stretchWhole(@NonNull GlTexture2D from,
			@NonNull GlFramebuffer framebuffer) {
		bindFramebuffer(framebuffer);
		calls.add("stretchWhole " + from.getId() + " " + target());
	}

	@Override
	void finish() {
		calls.add("finish");
	}

	@Override
	void setViewport(int x, int y, int width, int height) {
		viewport = new int[]{x, y, width, height};
	}

	private GlFramebuffer targetBound;

	@NonNull
	@Override
	int[] boundTarget() {
		targetBound = framebuffer;
		return viewport.clone();
	}

	@Override
	void restoreTarget(@NonNull int[] target) {
		framebuffer = targetBound;
		viewport = target;
	}

	// How often pixels were read, and what a read of a single one answers,
	// of the texture that is bound, if a test says.
	int pixelReads;
	interface OnePixel {
		int of(int target);
	}

	@Nullable
	OnePixel onePixel;

	// What a read of as many pixels in one row answers, if a test says.
	@Nullable
	int[] pixelRow;

	// What readPixels() answers: at every pixel of the bound target, the
	// texture the last draw over it read at the unit of the program's
	// "frame" sampler, as red, with 0x80 green and the pixel's row in
	// that draw as blue, opaque. A test that draws pictures reads which
	// pass is where, and which way up.
	@Override
	void readPixels(int x, int y, int width, int height,
			@NonNull java.nio.Buffer buffer) {
		var out = (java.nio.IntBuffer) buffer;
		++pixelReads;
		if (pixelRow != null && width == pixelRow.length && height == 1) {
			out.put(0, pixelRow);
			return;
		}
		if (onePixel != null && width == 1 && height == 1) {
			out.put(0, onePixel.of(target()));
			return;
		}
		for (int row = y; row < y + height; ++row) {
			for (int column = x; column < x + width; ++column) {
				int value = 0;
				for (int i = cells.size() - 1; i >= 0; --i) {
					var cell = cells.get(i);
					int[] v = cell.viewport;
					if (cell.target == target() &&
							column >= v[0] && column < v[0] + v[2] &&
							row >= v[1] && row < v[1] + v[3]) {
						int red = cell.texture & 0xff;
						int blue = (row - v[1]) & 0xff;
						// A fitted draw reads differently.
						int green = cell.fitted ? 0x4000 : 0x8000;
						value = 0xff000000 | (blue << 16) | green | red;
						break;
					}
				}
				out.put((row - y) * width + column - x, value);
			}
		}
	}

	// What readFloats() answers for the block drawn last, or null when it
	// fails.
	interface Pixels {
		float[] of(Draw draw);
	}

	Pixels floats = draw -> new float[4];

	// The same at every pixel.
	@Nullable
	@Override
	String readFloats(int width, int height, @NonNull Buffer buffer) {
		float[] pixel = floats.of(draws.get(draws.size() - 1));
		for (int i = 0; pixel != null && i < width * height * 4; ++i) {
			((java.nio.FloatBuffer) buffer).put(i, pixel[i % 4]);
		}
		return pixel != null ? null : "glReadPixels failed";
	}

	@NonNull
	@Override
	GlTexture2D createTexture2D() {
		calls.add("createTexture2D");
		return new GlTexture2D(liveName("createTexture2D"));
	}

	@NonNull
	@Override
	GlCubemap createCubemap() {
		return new GlCubemap(name("createCubemap"));
	}

	@NonNull
	@Override
	GlExternalTexture createExternalTexture() {
		return new GlExternalTexture(name("createExternalTexture"));
	}

	@Override
	void deleteTexture(@Nullable GlTexture texture) {
		if (texture != null && texture.isValid()) {
			calls.add("deleteTexture");
			live.remove(texture.getId());
			texture.invalidate();
		}
	}

	@Override
	void bindTexture(int unit, @Nullable GlTexture texture) {
		if (texture != null && texture.isValid()) {
			units.put(unit, texture.getId());
		}
	}

	// The levels GL would read of each texture that has some, by its name:
	// one setting of the texture, whatever unit it is on.
	private final Map<Integer, String> read = new HashMap<>();
	// The level of its texture each framebuffer has.
	final Map<Integer, Integer> levels = new HashMap<>();

	@Override
	void readLevels(int unit, @NonNull GlTexture2D texture, int first,
			int last) {
		if (texture.setLevels(first, last)) {
			bindTexture(unit, texture);
			read.put(texture.getId(), first + "-" + last);
			calls.add("readLevels " + first + "-" + last);
		}
	}

	@Nullable
	@Override
	String allocateLevels(@NonNull GlTexture2D texture, int width,
			int height, int levels, int internalFormat) {
		calls.add("allocateLevels " + levels);
		var problem = allocate(texture, width, height);
		texture.setLevels(0, levels - 1);
		read.put(texture.getId(), "0-" + (levels - 1));
		return problem;
	}

	@Override
	void setSamplingParameters(int unit, @NonNull GlTexture texture,
			@NonNull Sampling sampling) {
		bindTexture(unit, texture);
		calls.add("sample " + texture.getId() + " " +
				(sampling == Sampling.PASS ? "pass" : sampling.toString()));
	}

	// Capabilities enabled, as the device has them: dithering is on in a
	// new context.
	final java.util.Set<Integer> enabled = new java.util.HashSet<>(
			java.util.List.of(android.opengl.GLES20.GL_DITHER));

	@Override
	void enable(int cap) {
		enabled.add(cap);
		calls.add("enable " + cap);
	}

	@Override
	boolean isEnabled(int cap) {
		return enabled.contains(cap);
	}

	@Override
	void allocateTexture2D(@NonNull GlTexture2D texture, int width, int height) {
		calls.add("allocateTexture2D");
		texture.setSize(width, height);
	}

	// Like the device: an object without a name is refused before any
	// call.
	@Nullable
	String allocate(@NonNull GlTexture2D texture, int width, int height) {
		if (!texture.isValid()) {
			return "no texture";
		}
		touched.add(texture.getId());
		allocateTexture2D(texture, width, height);
		return fails("allocateTexture2D") ? "allocation failed" : null;
	}

	@Nullable
	@Override
	String allocateTexture2D(@NonNull GlTexture2D texture, int width,
			int height, int internalFormat, int layout, int type) {
		types.put(texture.getId(), type);
		layouts.put(texture.getId(), layout);
		return allocate(texture, width, height);
	}

	@NonNull
	@Override
	String extensions() {
		return extensions;
	}

	@Nullable
	@Override
	String uploadTexture2D(@NonNull GlTexture2D texture, int width, int height,
			@NonNull Buffer rgba) {
		++uploads;
		texture.setSize(width, height);
		return fails("uploadTexture2D") ? "upload failed" : null;
	}

	// Each upload of a text: the texture and its numbers.
	record Whole(int texture, int width, int height, List<Integer> numbers) {
	}

	final List<Whole> wholes = new ArrayList<>();

	@Nullable
	@Override
	String uploadWholeTexture2D(@NonNull GlTexture2D texture, int width,
			int height, int bytes, @NonNull Buffer data) {
		++uploads;
		texture.setSize(width, height);
		texture.setWhole(true);
		var read = ((java.nio.ByteBuffer) data).duplicate()
				.order(java.nio.ByteOrder.nativeOrder());
		var numbers = new ArrayList<Integer>();
		for (int at = 0; at < width * height * bytes; at += bytes) {
			numbers.add(bytes == 1 ? read.get(at) & 0xff
					: bytes == 2 ? read.getShort(at) & 0xffff
					: read.getInt(at));
		}
		wholes.add(new Whole(texture.getId(), width, height, numbers));
		return fails("uploadWholeTexture2D") ? "upload failed" : null;
	}

	// Each upload of exact numbers: the texture, its format and its bytes.
	record Exact(int texture, int width, int height, int internalFormat,
			int layout, int type, byte[] bytes) {
	}

	final List<Exact> exacts = new ArrayList<>();

	@Nullable
	@Override
	String uploadExact(@NonNull GlTexture2D texture, int width, int height,
			int internalFormat, int layout, int type, @NonNull Buffer data) {
		++uploads;
		texture.setSize(width, height);
		var bytes = new byte[data.remaining()];
		((java.nio.ByteBuffer) data).duplicate().get(bytes);
		exacts.add(new Exact(texture.getId(), width, height, internalFormat,
				layout, type, bytes));
		return fails("uploadExact") ? "upload failed" : null;
	}

	// Each upload of half floats: the texture and its numbers.
	// drawn: how many draws came before.
	record Halves(int texture, int width, int height, short[] values,
			int drawn) {
	}

	final List<Halves> halves = new ArrayList<>();
	// What uploadHalfFloats says from then on, or null.
	@Nullable
	String halvesFail;

	@Nullable
	@Override
	String uploadHalfFloats(@NonNull GlTexture2D texture, int width,
			int height, int type, @NonNull Buffer data) {
		++uploads;
		var values = new short[data.remaining()];
		((java.nio.ShortBuffer) data).duplicate().get(values);
		halves.add(new Halves(texture.getId(), width, height, values,
				draws.size()));
		return halvesFail;
	}

	@Nullable
	@Override
	String uploadCubemapFace(@NonNull GlCubemap cubemap, int face, int side,
			@NonNull Buffer rgba) {
		++uploads;
		cubemap.setSideLength(side);
		return null;
	}

	@Nullable
	@Override
	String generateMipmap(@NonNull GlTexture texture) {
		calls.add("mipmap " + texture.getId());
		return fails("generateMipmap") ? "glGenerateMipmap failed" : null;
	}

	@Override
	void updateMipmap(@NonNull GlTexture texture) {
		calls.add("mipmap " + texture.getId());
	}

	@Override
	void clearErrors() {
	}

	@Nullable
	@Override
	String takeError(@NonNull String call) {
		return fails(call) ? call : null;
	}

	@Override
	void drawVertices(@NonNull HostDirective.Draw draw) {
		record(draw);
		calls.add("drawVertices " + target());
	}

	@Override
	void copyPart(@NonNull GlTexture2D from, int x, int y,
			@NonNull GlTexture2D into, int intoX, int intoY,
			int width, int height) {
		calls.add("copyPart " + from.getId() + " " + into.getId());
	}

	@Override
	void beginPart(int x, int y, int width, int height) {
		calls.add("beginPart");
	}

	@Override
	void endPart() {
	}

	@Override
	void blitScreen(@NonNull GlFramebuffer framebuffer, int x, int y,
			int width, int height) {
		calls.add("blitScreen");
	}

	// drawn says what it was told, of the engine's own vertices.
	@Override
	void drawArrays(int mode, int count, int copies) {
		record(new HostDirective.Draw(null, 0, switch (mode) {
			case GLES20.GL_POINTS -> HostDirective.Mode.POINTS;
			case GLES20.GL_TRIANGLES -> HostDirective.Mode.TRIANGLES;
			default -> HostDirective.Mode.TRIANGLE_STRIP;
		}, count, copies, null));
		calls.add("drawArrays " + target());
	}

	// Draws no samples, so a query says what a test wants: that some were.
	int samples = 1;

	@Override
	int createQuery() {
		return liveName("createQuery");
	}

	@Override
	void beginQuery(int query) {
		calls.add("beginQuery");
	}

	@Override
	void endQuery() {
	}

	@Override
	int queryResult(int query) {
		return samples;
	}

	@Override
	void deleteQuery(int query) {
		live.remove(query);
	}

	private Map<String, float[]> record(@Nullable HostDirective.Draw drawn) {
		var uniforms = new HashMap<String, float[]>();
		var written = values.get(program);
		if (written != null) {
			uniforms.putAll(written);
		}
		int into = framebuffer != null ? framebuffer.getId() : 0;
		var reads = new HashMap<Integer, String>();
		for (var unit : units.entrySet()) {
			reads.put(unit.getKey(), read.get(unit.getValue()));
		}
		draws.add(new Draw(target(), program, new HashMap<>(units), uniforms,
				into, drawn, levels.getOrDefault(into, 0), reads,
				viewport != null ? viewport[2] + "x" + viewport[3] : null));
		return uniforms;
	}

	// What happens on another thread while the next draw is made.
	Runnable whileDrawing;

	@Override
	void draw(@NonNull FullScreenQuad quad) {
		var uniforms = record(null);
		calls.add("draw " + target());
		var drawn = programs.get(program);
		int unit = drawn != null ? drawn.getTextureUnit("frame") : -1;
		Integer texture = unit > -1 ? units.get(unit) : null;
		if (viewport != null && texture != null) {
			float[] scale = uniforms.get("scale");
			cells.add(new Cell(target(), viewport.clone(), texture,
					scale != null && scale[0] != 0));
		}
		Runnable meanwhile = whileDrawing;
		whileDrawing = null;
		if (meanwhile != null) {
			meanwhile.run();
		}
	}

	// Where a draw went, the texture it read as "frame", and whether it
	// was fitted.
	private record Cell(int target, int[] viewport, int texture,
			boolean fitted) {
	}

	@Override
	int createSampler(@NonNull Sampling sampling) {
		int sampler = name("createSampler");
		samplings.put(sampler, sampling);
		return sampler;
	}

	@Override
	void bindSampler(int unit, int sampler) {
		if (sampler != 0) {
			unitSamplings.put(unit, samplings.get(sampler));
		}
	}

	@Override
	void deleteSamplers(@NonNull int[] samplers) {
	}

	@NonNull
	@Override
	GlFramebuffer createFramebuffer() {
		calls.add("createFramebuffer");
		return new GlFramebuffer(liveName("createFramebuffer"));
	}

	@Override
	void deleteFramebuffer(@Nullable GlFramebuffer framebuffer) {
		if (framebuffer != null && framebuffer.isValid()) {
			calls.add("deleteFramebuffer");
			live.remove(framebuffer.getId());
			framebuffer.invalidate();
		}
	}

	@Override
	void bindFramebuffer(@Nullable GlFramebuffer framebuffer) {
		this.framebuffer = framebuffer != null && framebuffer.isValid()
				? framebuffer
				: null;
	}

	@Nullable
	@Override
	String attachColor(@NonNull GlFramebuffer framebuffer,
			@NonNull GlTexture2D texture, int location, int level) {
		if (!framebuffer.isValid() || !texture.isValid()) {
			return "no name";
		}
		touched.add(texture.getId());
		bindFramebuffer(framebuffer);
		attachments.computeIfAbsent(framebuffer.getId(),
				id -> new HashMap<>()).put(location, texture.getId());
		if (location == 0 || framebuffer.getColorAttachment() == null) {
			framebuffer.setColorAttachment(texture, level);
			levels.put(framebuffer.getId(), level);
		}
		return fails("attachColor") ? "attach failed" : null;
	}

	@Nullable
	@Override
	String readTexels(int x, int y, int width, int rows, int layout, int type,
			@NonNull Buffer buffer) {
		assert x == 0;
		++reads;
		if (!readsBack) {
			return "glReadPixels failed";
		}
		var from = texels.get(target() + LEVEL * (framebuffer != null
				? levels.getOrDefault(framebuffer.getId(), 0) : 0));
		var out = (java.nio.ByteBuffer) buffer;
		for (int i = 0; i < width * rows * 4; ++i) {
			float value = from == null ? 0 : from[y * width * 4 + i];
			if (type == GLES20.GL_UNSIGNED_BYTE) {
				out.put(i, (byte) Math.round(value * 255));
			} else {
				out.putInt(i * 4, Float.floatToRawIntBits(value));
			}
		}
		return null;
	}

	@Nullable
	@Override
	String writeTexels(@NonNull GlTexture2D texture, int level, int x, int y,
			int width, int rows, int layout, int type, @NonNull Buffer pixels) {
		++uploads;
		var in = (java.nio.ByteBuffer) pixels;
		int channels = layout == GLES20.GL_RGBA ||
				layout == GLES30.GL_RGBA_INTEGER ? 4
				: layout == GLES30.GL_RED ||
				layout == GLES30.GL_RED_INTEGER ? 1 : 2;
		var into = texels.computeIfAbsent(texture.getId() + LEVEL * level,
				id -> new float[Math.max(1, texture.getWidth() >> level) *
						Math.max(1, texture.getHeight() >> level) * 4]);
		for (int pixel = 0; pixel < width * rows; ++pixel) {
			for (int c = 0; c < 4; ++c) {
				int at = pixel * channels + c;
				float value = c >= channels ? (c == 3 ? 1 : 0)
						: type == GLES20.GL_UNSIGNED_BYTE
						? (in.get(at) & 0xff) / 255f
						: type == GLES20.GL_FLOAT ||
						type == GLES20.GL_UNSIGNED_INT
						? Float.intBitsToFloat(in.getInt(at * 4))
						: fromHalf(in.getShort(at * 2));
				into[(y * width + pixel) * 4 + c] = value;
			}
		}
		return fails("writeTexels") ? "upload failed" : null;
	}

	static float fromHalf(short half) {
		int sign = (half & 0x8000) << 16;
		int exponent = half >> 10 & 0x1f;
		int mantissa = half & 0x3ff;
		if (exponent == 0x1f) {
			return Float.intBitsToFloat(sign | 0x7f800000 | mantissa << 13);
		} else if (exponent == 0) {
			float tiny = mantissa * 0x1p-24f;
			return sign != 0 ? -tiny : tiny;
		}
		return Float.intBitsToFloat(
				sign | exponent + 112 << 23 | mantissa << 13);
	}

	// The buffers that are read back.
	final Map<Integer, byte[]> readBuffers = new HashMap<>();
	private final Set<Integer> mapped = new HashSet<>();
	// Whether the GPU did what it was asked.
	boolean fencesPass = true;
	boolean copiesTexels = true;

	// What a look captured: the floats of the records, which a test sets;
	// the names asked of the link; the vertex counts and copies of each run.
	float[] captured = new float[0];
	String[] capturedNames;
	// The captures and net draws, and what was drawn onto the net.
	final List<String> captures = new ArrayList<>();
	final List<String> netDraws = new ArrayList<>();
	int maxCapturedComponents = 64;
	// An out the driver does not know, which refuses the link.
	String unknownOut = "";
	// A uniform only a look reads: a driver drops it from the pass.
	String droppedUniform = "";
	// The uniforms the last capture was given.
	Map<String, float[]> captureUniforms;

	@Override
	int getMaxCapturedComponents() {
		return maxCapturedComponents;
	}

	@NonNull
	@Override
	GlProgramBuildResult createCaptureProgram(@NonNull String vertexSource,
			@Nullable SourceMap vertexSourceMap,
			@NonNull String fragmentSource, @NonNull String[] names) {
		capturedNames = names;
		if (List.of(names).contains(unknownOut)) {
			return GlProgramBuildResult.failure(List.of());
		}
		var dropped = droppedUniform;
		droppedUniform = "";
		var built = createProgram(vertexSource, vertexSourceMap,
				fragmentSource, null);
		droppedUniform = dropped;
		return built;
	}

	@Override
	int createBuffer(int size, @Nullable java.nio.Buffer data) {
		return liveName("createBuffer");
	}

	@Override
	void deleteBuffer(int buffer) {
		live.remove(buffer);
	}

	@Override
	void capture(int buffer, int vertices, int copies) {
		captures.add(vertices + "x" + copies);
		captureUniforms = new HashMap<>(values.getOrDefault(program,
				Map.of()));
		calls.add("capture " + target());
	}

	@Override
	int copyBuffer(int buffer, int size) {
		int copy = createReadBuffer(size);
		java.nio.ByteBuffer.wrap(readBuffers.get(copy))
				.order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
				.put(captured, 0, Math.min(captured.length, size / 4));
		return copy;
	}

	@Override
	int createVertexArray(int buffer, int stride, boolean sized) {
		return liveName("createVertexArray");
	}

	@Override
	void deleteVertexArray(int array) {
		live.remove(array);
	}

	@Override
	void drawNet(int array, int mode, int count, int indices) {
		netDraws.add(mode + " " + count);
	}

	@Override
	void blendAdd() {
		calls.add("blendAdd");
	}

	@Override
	int createReadBuffer(int size) {
		readBuffers.put(nextName, new byte[size]);
		return nextName++;
	}

	@Override
	void deleteReadBuffer(int buffer) {
		readBuffers.remove(buffer);
	}

	@Override
	boolean copiesTexels() {
		return copiesTexels;
	}

	@Override
	void copyTexels(@NonNull GlTexture2D texture, int level, int x, int y,
			int width, int height, int layout, int type, int buffer, int offset) {
		var into = java.nio.ByteBuffer.wrap(readBuffers.get(buffer));
		into.position(offset);
		var framebuffer = createFramebuffer();
		attachColor(framebuffer, texture, 0, level);
		readTexels(x, y, width, height, layout, type, into.slice()
				.order(java.nio.ByteOrder.nativeOrder()));
		bindFramebuffer(null);
		deleteFramebuffer(framebuffer);
	}

	@Override
	long createFence() {
		return nextName++;
	}

	@Override
	boolean hasPassed(long fence) {
		return fencesPass;
	}

	@Override
	void deleteFence(long fence) {
	}

	@Override
	java.nio.ByteBuffer mapBuffer(int buffer, int size) {
		if (!mapped.add(buffer)) {
			throw new AssertionError("An emulator has only zeros now");
		}
		return java.nio.ByteBuffer.wrap(readBuffers.get(buffer), 0, size);
	}

	@Override
	boolean unmapBuffer(int buffer) {
		return readBuffers.containsKey(buffer);
	}

	// The window's framebuffer is complete, so a failed attachment would
	// pass this check if it did not look at what is bound.
	@Override
	int checkFramebufferStatus(@NonNull GlFramebuffer framebuffer) {
		if (!framebuffer.isValid()) {
			return 0;
		}
		bindFramebuffer(framebuffer);
		var attached = framebuffer.getColorAttachment();
		Integer type = attached != null ? types.get(attached.getId()) : null;
		boolean full = type != null && type == GLES20.GL_FLOAT;
		boolean halfFloat = type != null &&
				type != GLES20.GL_UNSIGNED_BYTE &&
				type != GLES20.GL_UNSIGNED_INT && !full;
		return fails("checkFramebufferStatus") ||
				(halfFloat && !drawsHalfFloat) || (full && !drawsFloat)
				? GLES20.GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT
				: GLES20.GL_FRAMEBUFFER_COMPLETE;
	}

	// Whether the driver says when a program is made; it is once the test
	// takes it out of here.
	boolean tellsWhenMade;
	final List<Started> beingMade = new ArrayList<>();

	@Override
	boolean tellsWhenMade() {
		return tellsWhenMade;
	}

	@NonNull
	@Override
	Started startProgram(@NonNull String vertexSource,
			@Nullable SourceMap vertexSourceMap,
			@NonNull String fragmentSource,
			@Nullable SourceMap fragmentSourceMap) {
		var started = new Started(vertexSource, vertexSourceMap,
				fragmentSource, fragmentSourceMap, 0, 0,
				tellsWhenMade ? liveName("startProgram") : 0, null);
		if (tellsWhenMade) {
			beingMade.add(started);
		}
		return started;
	}

	@Override
	boolean isMade(@NonNull Started started) {
		return !beingMade.contains(started);
	}

	@NonNull
	@Override
	GlProgramBuildResult finishProgram(@NonNull Started started) {
		if (beingMade.contains(started)) {
			throw new AssertionError("The picture waits for the compiler");
		}
		live.remove(started.program());
		return createProgram(started.vertexSource(),
				started.vertexSourceMap(), started.fragmentSource(),
				started.fragmentSourceMap());
	}

	@Override
	void dropProgram(@NonNull Started started) {
		beingMade.remove(started);
		live.remove(started.program());
	}

	@NonNull
	@Override
	GlProgramBuildResult createProgram(
			@NonNull String vertexSource,
			@Nullable SourceMap vertexSourceMap,
			@NonNull String fragmentSource,
			@Nullable SourceMap fragmentSourceMap) {
		if (fails("createProgram")) {
			return GlProgramBuildResult.failure(List.of(
					ProjectDiagnostic.error("link failed")));
		}
		// As a driver words it, with no line; of a pass's own shaders.
		if (vertexSourceMap != null && fails("compileVertex")) {
			return GlProgramBuildResult.vertexFailure(List.of(
					ProjectDiagnostic.error("syntax error")));
		}
		if (vertexSourceMap != null && fails("link")) {
			return GlProgramBuildResult.linkFailure(DriverLog.parse(linkLog,
					null));
		}
		var uniforms = new ArrayList<GlUniform>();
		// A vertex shader declares uniforms too, once a name.
		var names = new java.util.HashSet<String>();
		// GLSL ES 3.00 joins a line that ends in \ with the next.
		var matcher = UNIFORM.matcher(defined(COMMENT.matcher((fragmentSource +
				"\n" + vertexSource).replace("\\\n", ""))
				.replaceAll(" ")));
		int location = 0;
		while (matcher.find()) {
			if (matcher.group(2).equals(droppedUniform) ||
					!names.add(matcher.group(2))) {
				continue;
			}
			int size = matcher.group(3) != null
					? Integer.parseInt(matcher.group(3))
					: 1;
			uniforms.add(new GlUniform(matcher.group(3) != null
					? matcher.group(2) + "[0]"
					: matcher.group(2), type(matcher.group(1)), size,
					location));
			location += size;
		}
		// As a driver refuses too many samplers of a stage, or of both.
		String samplers = vertexSourceMap != null
				? samplers(vertexSource) : "";
		int all = samplers.isEmpty() ? 0 : samplers.split(" ").length;
		if (all > maxVertexTextureUnits) {
			return GlProgramBuildResult.linkFailure(List.of(
					ProjectDiagnostic.error("L0010 too many samplers in " +
							"the vertex shader: " + samplers)));
		}
		var program = new GlProgram(nextName++, uniforms);
		var tooMany = program.checkTextureUnits(vertexSourceMap != null
				? maxCombinedTextureUnits : maxTextureUnits);
		if (tooMany != null) {
			return vertexSourceMap != null
					? GlProgramBuildResult.linkFailure(List.of(tooMany))
					: GlProgramBuildResult.failure(List.of(tooMany));
		}
		programs.put(program.getId(), program);
		return GlProgramBuildResult.success(program);
	}

	// As a compiler reads it: a word that #define names is what it stands
	// for.
	@NonNull
	private static String defined(@NonNull String source) {
		var names = new java.util.LinkedHashMap<String, String>();
		var define = DEFINE.matcher(source);
		while (define.find()) {
			names.put(define.group(1), define.group(2));
		}
		source = DEFINE.matcher(source).replaceAll("");
		for (var name : names.entrySet()) {
			source = source.replaceAll("\\b" + name.getKey() + "\\b",
					name.getValue());
		}
		return source;
	}

	// The sampler uniforms source declares, by name.
	@NonNull
	private static String samplers(@NonNull String source) {
		var names = new ArrayList<String>();
		var matcher = UNIFORM.matcher(COMMENT.matcher(source).replaceAll(" "));
		while (matcher.find()) {
			if (matcher.group(1).startsWith("sampler")) {
				names.add(matcher.group(2));
			}
		}
		return String.join(" ", names);
	}

	@Override
	void deleteProgram(@Nullable GlProgram program) {
		if (program != null && program.isValid()) {
			calls.add("deleteProgram");
			program.invalidate();
		}
	}

	@Override
	void useProgram(@Nullable GlProgram program) {
		this.program = program != null ? program.getId() : 0;
	}

	@Override
	void uniform1i(int location, int value) {
		write(location, value);
	}

	@Override
	void uniform1f(int location, float value) {
		write(location, value);
	}

	@Override
	void uniform1ui(int location, int value) {
		write(location, Integer.toUnsignedLong(value));
	}

	@Override
	void uniform2i(int location, int x, int y) {
		write(location, x, y);
	}

	@Override
	void uniform2fv(int location, int count, @NonNull float[] values) {
		write(location, values[0], values[1]);
	}

	@Override
	void uniform3fv(int location, int count, @NonNull float[] values) {
		write(location, java.util.Arrays.copyOf(values, count * 3));
	}

	@Override
	void uniform4fv(int location, int count, @NonNull float[] values) {
		write(location, java.util.Arrays.copyOf(values, count * 4));
	}

	@Override
	void uniformMatrix2fv(int location, @NonNull float[] values) {
		write(location, values.clone());
	}

	@Override
	void uniformMatrix3fv(int location, @NonNull float[] values) {
		write(location, values.clone());
	}

	// The texture the bound framebuffer draws into, 0 for the surface.
	int target() {
		return framebuffer != null && framebuffer.getColorAttachment() != null
				? framebuffer.getColorAttachment().getId()
				: 0;
	}

	// The draws of one program.
	@NonNull
	List<Draw> drawsOf(int program) {
		var of = new ArrayList<Draw>();
		for (var draw : draws) {
			if (draw.program() == program) {
				of.add(draw);
			}
		}
		return of;
	}

	private void write(int location, float... value) {
		var uniforms = programs.get(program);
		if (uniforms == null) {
			return;
		}
		for (var uniform : uniforms.getUniforms().values()) {
			if (uniform.location() == location) {
				var written = values.get(program);
				if (written == null) {
					written = new HashMap<>();
					values.put(program, written);
				}
				written.put(uniform.name(), value);
				return;
			}
		}
	}

	// Makes the occurrence-th call of that name from now on fail.
	void fail(@NonNull String call, int occurrence) {
		failAt = call;
		failAfter = occurrence - 1;
	}

	private int name(@NonNull String call) {
		return fails(call) ? 0 : nextName++;
	}

	private int liveName(@NonNull String call) {
		int name = name(call);
		if (name != 0) {
			live.add(name);
		}
		return name;
	}

	private boolean fails(@NonNull String call) {
		if (!call.equals(failAt)) {
			return false;
		} else if (failAfter > 0) {
			--failAfter;
			return false;
		}
		failAt = null;
		return true;
	}

	private static int type(@NonNull String type) {
		return switch (type) {
			case "int" -> GLES20.GL_INT;
			case "uint" -> GLES30.GL_UNSIGNED_INT;
			case "ivec2" -> GLES20.GL_INT_VEC2;
			case "vec2" -> GLES20.GL_FLOAT_VEC2;
			case "vec3" -> GLES20.GL_FLOAT_VEC3;
			case "vec4" -> GLES20.GL_FLOAT_VEC4;
			case "mat2" -> GLES20.GL_FLOAT_MAT2;
			case "mat3" -> GLES20.GL_FLOAT_MAT3;
			case "sampler2D" -> GLES20.GL_SAMPLER_2D;
			case "usampler2D" -> GLES30.GL_UNSIGNED_INT_SAMPLER_2D;
			case "samplerCube" -> GLES20.GL_SAMPLER_CUBE;
			case "samplerExternalOES" -> GLES11Ext.GL_SAMPLER_EXTERNAL_OES;
			default -> GLES20.GL_FLOAT;
		};
	}
}
