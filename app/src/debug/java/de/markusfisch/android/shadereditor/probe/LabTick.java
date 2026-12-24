package de.markusfisch.android.shadereditor.probe;

import android.content.res.AssetManager;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.GLES31;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * A case of several passes: named textures and buffers, and a list of draws
 * (or compute dispatches) that read one and write another, closed by one
 * finish, as a tick of a simulation is.
 */
final class LabTick extends LabCase {
	private record Buffer(int framebuffer, int[] textures, String[] out,
			int width, int height) {
	}

	private record Input(int location, int unit, int texture) {
	}

	private record Pass(int program, Buffer to, List<Input> in,
			JSONArray uniforms, int mode, int count, int instances,
			boolean clear, int[] groups, int[] scissor, boolean once) {
	}

	private final Map<String, Integer> textures = new HashMap<>();
	private final Map<String, Buffer> buffers = new HashMap<>();
	private final Map<String, Integer> programs = new HashMap<>();
	private final List<Pass> passes = new ArrayList<>();
	private final int repeat;

	LabTick(JSONObject spec) throws JSONException {
		super(spec);
		repeat = spec.getInt("draws");
	}

	@Override
	void load(AssetManager assets) throws IOException, JSONException {
		JSONArray list = spec.getJSONArray("textures");
		GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
		for (int i = 0; i < list.length(); ++i) {
			JSONObject t = list.getJSONObject(i);
			int[] made = new int[1];
			GLES20.glGenTextures(1, made, 0);
			int w = t.getInt("w");
			int h = t.getInt("h");
			storage(made[0], t.getString("f"), w, h, false);
			upload(assets, t, t.getString("f"), w, h);
			textures.put(t.getString("n"), made[0]);
		}
		JSONObject named = spec.getJSONObject("buffers");
		for (Iterator<String> i = named.keys(); i.hasNext(); ) {
			String name = i.next();
			buffers.put(name, buffer(named.getJSONObject(name)));
		}
		JSONArray all = spec.getJSONArray("passes");
		for (int i = 0; i < all.length(); ++i) {
			Pass p = pass(assets, all.getJSONObject(i));
			passes.add(p);
			// What fills the targets before the first draw.
			if (p.once) {
				run(p);
			}
		}
		Buffer read = buffers.get(spec.getString("read"));
		framebuffers[0] = read.framebuffer;
		int error = GLES20.glGetError();
		if (error != 0) {
			throw new IllegalStateException("setup GL " + error);
		}
	}

	private Buffer buffer(JSONObject b) throws JSONException {
		JSONArray o = b.getJSONArray("out");
		String[] formats = new String[o.length()];
		int[] made = new int[formats.length];
		int[] attachments = new int[formats.length];
		int[] framebuffer = new int[1];
		int w = b.getInt("w");
		int h = b.getInt("h");
		GLES20.glGenTextures(made.length, made, 0);
		GLES20.glGenFramebuffers(1, framebuffer, 0);
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer[0]);
		for (int i = 0; i < formats.length; ++i) {
			formats[i] = o.getString(i);
			if (formats[i].endsWith("F") &&
					!LabGl.extension("GL_EXT_color_buffer_float")) {
				throw new IllegalStateException("no float targets");
			}
			storage(made[i], formats[i], w, h, false);
			attachments[i] = GLES20.GL_COLOR_ATTACHMENT0 + i;
			GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER,
					attachments[i], GLES20.GL_TEXTURE_2D, made[i], 0);
		}
		GLES30.glDrawBuffers(formats.length, attachments, 0);
		int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
		if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
			throw new IllegalStateException("framebuffer " + status);
		}
		clear(formats);
		return new Buffer(framebuffer[0], made, formats, w, h);
	}

	private int program(AssetManager assets, String vs, String fs)
			throws IOException {
		Integer known = programs.get(vs + " " + fs);
		if (known != null) {
			return known;
		}
		String fragment = text(assets, "lab/s/" + fs);
		long start = System.nanoTime();
		int program;
		if (vs.isEmpty()) {
			int[] major = new int[1];
			int[] minor = new int[1];
			GLES20.glGetIntegerv(GLES30.GL_MAJOR_VERSION, major, 0);
			GLES20.glGetIntegerv(GLES30.GL_MINOR_VERSION, minor, 0);
			if (major[0] * 10 + minor[0] < 31) {
				throw new IllegalStateException("needs ES 3.1");
			}
			program = LabGl.compute(fragment);
		} else {
			int a = LabGl.shader(GLES20.GL_VERTEX_SHADER,
					text(assets, "lab/s/" + vs));
			int b = LabGl.shader(GLES20.GL_FRAGMENT_SHADER, fragment);
			program = LabGl.link(a, b);
		}
		compileMs += (System.nanoTime() - start) * 1e-6;
		programs.put(vs + " " + fs, program);
		return program;
	}

	private Pass pass(AssetManager assets, JSONObject p)
			throws IOException, JSONException {
		int program = program(assets, p.optString("vs"), p.getString("fs"));
		GLES20.glUseProgram(program);
		List<Input> in = new ArrayList<>();
		JSONObject named = p.getJSONObject("in");
		for (Iterator<String> i = named.keys(); i.hasNext(); ) {
			String uniform = i.next();
			// A texture's name, or a buffer's with the output's number.
			String from = named.getString(uniform);
			int dot = from.indexOf('.');
			int texture = dot < 0 ? textures.get(from)
					: buffers.get(from.substring(0, dot)).textures[
							Integer.parseInt(from.substring(dot + 1))];
			int location = GLES20.glGetUniformLocation(program, uniform);
			if (location >= 0) {
				in.add(new Input(location, in.size(), texture));
			}
		}
		JSONArray g = p.optJSONArray("groups");
		JSONArray s = p.optJSONArray("scissor");
		return new Pass(program, buffers.get(p.getString("to")), in,
				p.optJSONArray("uniforms"),
				p.optString("mode").equals("points")
						? GLES20.GL_POINTS : GLES20.GL_TRIANGLES,
				p.optInt("count", 3), p.optInt("instances", 1),
				p.optBoolean("clear"),
				g == null ? null : new int[]{g.getInt(0), g.getInt(1)},
				s == null ? null : new int[]{s.getInt(0), s.getInt(1),
						s.getInt(2), s.getInt(3)},
				p.optBoolean("once"));
	}

	@Override
	void draw() {
		GLES20.glDisable(GLES20.GL_BLEND);
		for (int r = 0; r < repeat; ++r) {
			for (Pass p : passes) {
				if (!p.once) {
					run(p);
				}
			}
		}
	}

	private void run(Pass p) {
		GLES20.glUseProgram(p.program);
		for (Input in : p.in) {
			GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + in.unit);
			GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, in.texture);
			GLES20.glUniform1i(in.location, in.unit);
		}
		if (p.uniforms != null) {
			try {
				for (int i = 0; i < p.uniforms.length(); ++i) {
					uniform(p.program, p.uniforms.getJSONObject(i));
				}
			} catch (JSONException e) {
				throw new IllegalStateException(e);
			}
		}
		Buffer to = p.to;
		if (p.groups != null) {
			for (int i = 0; i < to.textures.length; ++i) {
				GLES31.glBindImageTexture(i, to.textures[i], 0, false, 0,
						GLES31.GL_WRITE_ONLY, internal(to.out[i]));
			}
			GLES31.glDispatchCompute(p.groups[0], p.groups[1], 1);
			GLES31.glMemoryBarrier(GLES31.GL_TEXTURE_FETCH_BARRIER_BIT |
					GLES31.GL_FRAMEBUFFER_BARRIER_BIT |
					GLES31.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
			return;
		}
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, to.framebuffer);
		GLES20.glViewport(0, 0, to.width, to.height);
		if (p.clear) {
			clear(to.out);
		}
		if (p.scissor != null) {
			GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
			GLES20.glScissor(p.scissor[0], p.scissor[1], p.scissor[2],
					p.scissor[3]);
		}
		if (p.instances > 1) {
			GLES30.glDrawArraysInstanced(p.mode, 0, p.count, p.instances);
		} else {
			GLES20.glDrawArrays(p.mode, 0, p.count);
		}
		GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
	}

	@Override
	void finish() {
		GLES20.glFinish();
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffers[0]);
		ByteBuffer pixel = direct(16);
		GLES20.glReadPixels(0, 0, 1, 1, readLayout(out[0]), readType(out[0]),
				pixel);
	}

	@Override
	public void close() {
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
		for (Buffer b : buffers.values()) {
			GLES20.glDeleteFramebuffers(1, new int[]{b.framebuffer}, 0);
			GLES20.glDeleteTextures(b.textures.length, b.textures, 0);
		}
		for (int t : textures.values()) {
			GLES20.glDeleteTextures(1, new int[]{t}, 0);
		}
		for (int p : programs.values()) {
			GLES20.glDeleteProgram(p);
		}
	}
}
