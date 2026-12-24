package de.markusfisch.android.shadereditor.probe;

import android.content.res.AssetManager;
import android.opengl.GLES20;
import android.opengl.GLES30;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;

/**
 * One case of assets/lab/cases.json: a program, its textures and uniforms,
 * and two sets of targets drawn in turns, so that every draw is a render
 * pass of its own and a tiler cannot drop it as overdrawn.
 */
class LabCase implements AutoCloseable {
	final String id;
	final String group;
	final JSONObject spec;
	private final int width;
	private final int height;
	final String[] out;
	private final String blend;
	private final boolean clear;
	private final int mode;
	private final int count;
	private final int instances;
	private final int draws;
	private int program;
	private int[] textures = new int[0];
	private int[] uniformLocations;
	final int[] framebuffers = new int[2];
	private int[] targets = new int[0];
	int turn;
	double compileMs;
	double linkMs;

	LabCase(JSONObject spec) throws JSONException {
		this.spec = spec;
		id = spec.getString("id");
		group = spec.getString("group");
		width = spec.getInt("w");
		height = spec.getInt("h");
		JSONArray o = spec.getJSONArray("out");
		out = new String[o.length()];
		for (int i = 0; i < out.length; ++i) {
			out[i] = o.getString(i);
		}
		blend = spec.getString("blend");
		clear = spec.getString("before").equals("clear");
		mode = switch (spec.getString("mode")) {
			case "points" -> GLES20.GL_POINTS;
			case "strip" -> GLES20.GL_TRIANGLE_STRIP;
			default -> GLES20.GL_TRIANGLES;
		};
		count = spec.getInt("count");
		instances = spec.getInt("instances");
		draws = spec.getInt("draws");
	}

	static LabCase of(JSONObject spec) throws JSONException {
		return spec.has("passes") ? new LabTick(spec) : new LabCase(spec);
	}

	void load(AssetManager assets) throws IOException, JSONException {
		if (!blend.equals("none") && out[0].equals("RGBA32F") &&
				!LabGl.extension("GL_EXT_float_blend")) {
			throw new IllegalStateException("no GL_EXT_float_blend");
		}
		for (String format : out) {
			if (format.endsWith("F") &&
					!LabGl.extension("GL_EXT_color_buffer_float")) {
				throw new IllegalStateException("no float targets");
			}
		}
		String vs = text(assets, "lab/s/" + spec.getString("vs"));
		String fs = text(assets, "lab/s/" + spec.getString("fs"));
		long start = System.nanoTime();
		int vertex = LabGl.shader(GLES20.GL_VERTEX_SHADER, vs);
		int fragment = LabGl.shader(GLES20.GL_FRAGMENT_SHADER, fs);
		long compiled = System.nanoTime();
		program = LabGl.link(vertex, fragment);
		linkMs = (System.nanoTime() - compiled) * 1e-6;
		compileMs = (compiled - start) * 1e-6;
		GLES20.glUseProgram(program);

		JSONArray list = spec.getJSONArray("textures");
		textures = new int[list.length()];
		uniformLocations = new int[list.length()];
		GLES20.glGenTextures(textures.length, textures, 0);
		for (int i = 0; i < textures.length; ++i) {
			JSONObject t = list.getJSONObject(i);
			int w = t.getInt("w");
			int h = t.getInt("h");
			String format = t.getString("f");
			GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i);
			storage(textures[i], format, w, h,
					t.optString("filter").equals("linear"));
			upload(assets, t, format, w, h);
			uniformLocations[i] = GLES20.glGetUniformLocation(program,
					t.getString("u"));
			GLES20.glUniform1i(uniformLocations[i], i);
		}
		JSONArray uniforms = spec.getJSONArray("uniforms");
		for (int i = 0; i < uniforms.length(); ++i) {
			uniform(program, uniforms.getJSONObject(i));
		}
		targets = new int[2 * out.length];
		GLES20.glGenTextures(targets.length, targets, 0);
		GLES20.glGenFramebuffers(2, framebuffers, 0);
		int[] buffers = new int[out.length];
		GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + textures.length);
		for (int set = 0; set < 2; ++set) {
			GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffers[set]);
			for (int i = 0; i < out.length; ++i) {
				storage(targets[set * out.length + i], out[i], width, height,
						false);
				buffers[i] = GLES20.GL_COLOR_ATTACHMENT0 + i;
				GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER,
						buffers[i], GLES20.GL_TEXTURE_2D,
						targets[set * out.length + i], 0);
			}
			GLES30.glDrawBuffers(out.length, buffers, 0);
			int status = GLES20.glCheckFramebufferStatus(
					GLES20.GL_FRAMEBUFFER);
			if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
				throw new IllegalStateException("framebuffer " + status);
			}
			clearTargets();
		}
		int error = GLES20.glGetError();
		if (error != 0) {
			throw new IllegalStateException("setup GL " + error);
		}
	}

	static void uniform(int program, JSONObject u) throws JSONException {
		int at = GLES20.glGetUniformLocation(program, u.getString("n"));
		if (at < 0) {
			return;
		}
		JSONArray v = u.getJSONArray("v");
		int c = u.getInt("c");
		if (u.getString("t").equals("f")) {
			float[] f = new float[4];
			for (int i = 0; i < c; ++i) {
				f[i] = (float) v.getDouble(i);
			}
			switch (c) {
				case 1 -> GLES20.glUniform1f(at, f[0]);
				case 2 -> GLES20.glUniform2f(at, f[0], f[1]);
				case 3 -> GLES20.glUniform3f(at, f[0], f[1], f[2]);
				default -> GLES20.glUniform4f(at, f[0], f[1], f[2], f[3]);
			}
			return;
		}
		int[] n = new int[4];
		for (int i = 0; i < c; ++i) {
			n[i] = (int) v.getLong(i);
		}
		if (u.getString("t").equals("u")) {
			switch (c) {
				case 1 -> GLES30.glUniform1ui(at, n[0]);
				case 2 -> GLES30.glUniform2ui(at, n[0], n[1]);
				case 3 -> GLES30.glUniform3ui(at, n[0], n[1], n[2]);
				default -> GLES30.glUniform4ui(at, n[0], n[1], n[2], n[3]);
			}
		} else {
			switch (c) {
				case 1 -> GLES20.glUniform1i(at, n[0]);
				case 2 -> GLES20.glUniform2i(at, n[0], n[1]);
				case 3 -> GLES20.glUniform3i(at, n[0], n[1], n[2]);
				default -> GLES20.glUniform4i(at, n[0], n[1], n[2], n[3]);
			}
		}
	}

	/** The bound texture's texels: the case's noise or its file. */
	static void upload(AssetManager assets, JSONObject t, String format, int w,
			int h) throws IOException, JSONException {
		ByteBuffer data = t.has("noise")
				? noise(t.getInt("noise"), w * h * bytes(format) / 4)
				: unzip(assets, "lab/d/" + t.getString("data"));
		GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
		GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, w, h,
				layout(format), type(format), data);
	}

	private void clearTargets() {
		clear(out);
	}

	/** Zeros into the bound framebuffer's targets of these formats. */
	static void clear(String[] out) {
		for (int i = 0; i < out.length; ++i) {
			if (out[i].endsWith("UI")) {
				GLES30.glClearBufferuiv(GLES30.GL_COLOR, i, new int[4], 0);
			} else {
				GLES30.glClearBufferfv(GLES30.GL_COLOR, i, new float[4], 0);
			}
		}
	}

	/** One unit of work: the case's draws into the next set of targets. */
	void draw() {
		turn ^= 1;
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffers[turn]);
		GLES20.glViewport(0, 0, width, height);
		GLES20.glUseProgram(program);
		for (int i = 0; i < textures.length; ++i) {
			GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i);
			GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[i]);
			GLES20.glUniform1i(uniformLocations[i], i);
		}
		if (!blend.equals("none")) {
			GLES20.glEnable(GLES20.GL_BLEND);
			if (blend.equals("add")) {
				GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE);
			} else {
				GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,
						GLES20.GL_ONE_MINUS_SRC_ALPHA);
			}
		} else {
			GLES20.glDisable(GLES20.GL_BLEND);
		}
		if (clear) {
			clearTargets();
		}
		for (int d = 0; d < draws; ++d) {
			if (instances > 1) {
				GLES30.glDrawArraysInstanced(mode, 0, count, instances);
			} else {
				GLES20.glDrawArrays(mode, 0, count);
			}
		}
	}

	/** Waits until both sets of targets are drawn. */
	void finish() {
		GLES20.glFinish();
		for (int set = 0; set < 2; ++set) {
			GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffers[set]);
			ByteBuffer pixel = direct(16);
			GLES20.glReadPixels(0, 0, 1, 1, readLayout(out[0]),
					readType(out[0]), pixel);
		}
	}

	/** The last draw's outputs, each output's bytes. */
	ByteBuffer[] read() {
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffers[turn]);
		ByteBuffer[] result = new ByteBuffer[out.length];
		for (int i = 0; i < out.length; ++i) {
			GLES30.glReadBuffer(GLES20.GL_COLOR_ATTACHMENT0 + i);
			// Read as four channels, kept as many as there are, as the
			// Mac's expected pixels are.
			ByteBuffer four = direct(width * height *
					(out[i].equals("RGBA8") ? 4 : 16));
			GLES20.glReadPixels(0, 0, width, height, readLayout(out[i]),
					readType(out[i]), four);
			int channels = out[i].startsWith("RGBA") ? 4
					: out[i].startsWith("RG") ? 2 : 1;
			if (channels < 4) {
				result[i] = direct(width * height * channels * 4);
				for (int w = 0; w < width * height * channels; ++w) {
					result[i].putInt(w * 4, four.getInt(
							(w / channels * 4 + w % channels) * 4));
				}
			} else {
				result[i] = four;
			}
		}
		GLES30.glReadBuffer(GLES20.GL_COLOR_ATTACHMENT0);
		int error = GLES20.glGetError();
		if (error != 0) {
			throw new IllegalStateException("draw GL " + error);
		}
		return result;
	}

	/**
	 * Compares with what the Mac drew: the checksums, and where the case
	 * brings the pixels, how many 32 bit words differ (else -1 for some).
	 */
	void compare(AssetManager assets, ByteBuffer[] read, StringBuilder crcs,
			long[] diff, JSONArray diffs) throws IOException, JSONException {
		JSONArray expect = spec.optJSONArray("expect");
		for (int i = 0; i < read.length; ++i) {
			CRC32 crc = new CRC32();
			read[i].rewind();
			byte[] block = new byte[1 << 16];
			while (read[i].hasRemaining()) {
				int n = Math.min(block.length, read[i].remaining());
				read[i].get(block, 0, n);
				crc.update(block, 0, n);
			}
			crcs.append(i == 0 ? "" : " ").append(Long.toHexString(
					crc.getValue()));
			if (expect == null) {
				continue;
			}
			JSONObject want = expect.getJSONObject(i);
			if (want.getLong("crc") == crc.getValue()) {
				diffs.put(0);
				continue;
			}
			if (!want.has("file")) {
				diffs.put(-1);
				diff[0] = -1;
				continue;
			}
			ByteBuffer pixels = unzip(assets, "lab/d/" + want.getString("file"));
			long words = 0;
			for (int at = 0; at < pixels.capacity(); at += 4) {
				if (pixels.getInt(at) != read[i].getInt(at)) {
					++words;
				}
			}
			diffs.put(words);
			if (diff[0] >= 0) {
				diff[0] += words;
			}
		}
	}

	static void storage(int texture, String format, int w, int h,
			boolean linear) {
		GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
		GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, 1, internal(format), w, h);
		int filter = linear ? GLES20.GL_LINEAR : GLES20.GL_NEAREST;
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
				GLES20.GL_TEXTURE_MIN_FILTER, filter);
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
				GLES20.GL_TEXTURE_MAG_FILTER, filter);
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
				GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
				GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
	}

	static int internal(String f) {
		return switch (f) {
			case "RGBA32UI" -> GLES30.GL_RGBA32UI;
			case "RGBA16UI" -> GLES30.GL_RGBA16UI;
			case "RGBA32I" -> GLES30.GL_RGBA32I;
			case "RGBA32F" -> GLES30.GL_RGBA32F;
			case "RGBA16F" -> GLES30.GL_RGBA16F;
			case "RG16F" -> GLES30.GL_RG16F;
			case "R32UI" -> GLES30.GL_R32UI;
			case "R8UI" -> GLES30.GL_R8UI;
			case "RGBA8UI" -> GLES30.GL_RGBA8UI;
			case "RG32UI" -> GLES30.GL_RG32UI;
			case "R32F" -> GLES30.GL_R32F;
			case "RG32F" -> GLES30.GL_RG32F;
			case "RGBA8" -> GLES30.GL_RGBA8;
			default -> throw new IllegalStateException("format " + f);
		};
	}

	private static int layout(String f) {
		return switch (f) {
			case "RGBA32UI", "RGBA16UI", "RGBA8UI" -> GLES30.GL_RGBA_INTEGER;
			case "RGBA32I" -> GLES30.GL_RGBA_INTEGER;
			case "R32UI" -> GLES30.GL_RED_INTEGER;
			case "R8UI" -> GLES30.GL_RED_INTEGER;
			case "RG32UI" -> GLES30.GL_RG_INTEGER;
			case "RG16F", "RG32F" -> GLES30.GL_RG;
			case "R32F" -> GLES30.GL_RED;
			default -> GLES20.GL_RGBA;
		};
	}

	private static int type(String f) {
		return switch (f) {
			case "RGBA32UI", "R32UI", "RG32UI" -> GLES20.GL_UNSIGNED_INT;
			case "RGBA32I" -> GLES20.GL_INT;
			case "RGBA16UI" -> GLES20.GL_UNSIGNED_SHORT;
			case "RGBA8", "R8UI", "RGBA8UI" -> GLES20.GL_UNSIGNED_BYTE;
			default -> GLES20.GL_FLOAT;
		};
	}

	private static int bytes(String f) {
		return switch (f) {
			case "R32UI", "R32F", "RGBA8", "RGBA8UI" -> 4;
			case "RG32UI", "RG32F", "RG16F", "RGBA16UI" -> 8;
			case "R8UI" -> 1;
			default -> 16;
		};
	}

	static int readLayout(String f) {
		return f.endsWith("UI") ? GLES30.GL_RGBA_INTEGER : GLES20.GL_RGBA;
	}

	static int readType(String f) {
		if (f.equals("RGBA8")) {
			return GLES20.GL_UNSIGNED_BYTE;
		}
		return f.endsWith("UI") ? GLES20.GL_UNSIGNED_INT : GLES20.GL_FLOAT;
	}

	static ByteBuffer direct(int size) {
		return ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
	}

	// The same words as noise() in capture.ts.
	private static ByteBuffer noise(int seed, int words) {
		ByteBuffer buffer = direct(words * 4);
		for (int i = 0; i < words; ++i) {
			int h = i * 0x9e3779b1 + seed;
			h = (h ^ (h >>> 16)) * 0x85ebca6b;
			h = (h ^ (h >>> 13)) * 0xc2b2ae35;
			buffer.putInt(i * 4, h ^ (h >>> 16));
		}
		return buffer;
	}

	private static ByteBuffer unzip(AssetManager assets, String name)
			throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (InputStream in = new GZIPInputStream(new BufferedInputStream(
				assets.open(name)), 1 << 16)) {
			byte[] block = new byte[1 << 16];
			for (int n; (n = in.read(block)) > 0; ) {
				bytes.write(block, 0, n);
			}
		}
		ByteBuffer buffer = direct(bytes.size());
		buffer.put(bytes.toByteArray()).rewind();
		return buffer;
	}

	static String text(AssetManager assets, String name) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (InputStream in = assets.open(name)) {
			byte[] block = new byte[1 << 16];
			for (int n; (n = in.read(block)) > 0; ) {
				bytes.write(block, 0, n);
			}
		}
		return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
	}

	@Override
	public void close() {
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
		GLES20.glDeleteFramebuffers(2, framebuffers, 0);
		GLES20.glDeleteTextures(textures.length, textures, 0);
		GLES20.glDeleteTextures(targets.length, targets, 0);
		GLES20.glDeleteProgram(program);
	}
}
