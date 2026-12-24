package de.markusfisch.android.shadereditor.probe;

import android.content.Context;
import android.content.res.AssetManager;
import android.opengl.GLES20;
import android.opengl.GLES30;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.opengl.LabPrograms;

/**
 * The engine-start questions (reports/engine-start-research, section 5) on
 * the programs of Smoke and the next Tinderbox, as the engine would hand
 * them to the driver.
 */
final class LabEngine {
	private static final int PROGRAM_BINARY_LENGTH = 0x8741;

	private final Context context;
	private final LabReport report;
	private final Runnable beat;
	private final String nonce;
	private final List<LabPrograms.Program> programs = new ArrayList<>();

	LabEngine(Context context, LabReport report, Runnable beat, String nonce,
			String[] projects) throws IOException {
		this.context = context;
		this.report = report;
		this.beat = beat;
		this.nonce = nonce;
		File root = new File(context.getCacheDir(), "lab-projects");
		copy(context.getAssets(), "lab/projects", root);
		for (String project : projects) {
			programs.addAll(LabPrograms.of(root, project + "/main.frag"));
		}
	}

	private static void copy(AssetManager assets, String from, File to)
			throws IOException {
		String[] names = assets.list(from);
		if (names != null && names.length > 0) {
			to.mkdirs();
			for (String name : names) {
				copy(assets, from + "/" + name, new File(to, name));
			}
			return;
		}
		try (InputStream in = assets.open(from);
				OutputStream out = new FileOutputStream(to)) {
			byte[] block = new byte[1 << 16];
			for (int n; (n = in.read(block)) > 0; ) {
				out.write(block, 0, n);
			}
		}
	}

	/** A text of its own for every salt, so that no cache has seen it. */
	private String salted(String source, String salt) {
		return source + "\nfloat lab_" + nonce + salt + "() { return 1.0; }\n";
	}

	// The targets one draw of the program goes into.
	private static int[] targets(LabPrograms.Program p, int size) {
		int internal = switch (p.format()) {
			case "R8" -> GLES30.GL_R8;
			case "RG8" -> GLES30.GL_RG8;
			case "R16F" -> GLES30.GL_R16F;
			case "RG16F" -> GLES30.GL_RG16F;
			case "RGBA16F" -> GLES30.GL_RGBA16F;
			case "R32F" -> GLES30.GL_R32F;
			case "RG32F" -> GLES30.GL_RG32F;
			case "RGBA32F" -> GLES30.GL_RGBA32F;
			default -> GLES30.GL_RGBA8;
		};
		int[] textures = new int[p.outputs()];
		// A unit no sampler reads.
		GLES20.glActiveTexture(GLES20.GL_TEXTURE3);
		int[] framebuffer = new int[1];
		GLES20.glGenTextures(textures.length, textures, 0);
		GLES20.glGenFramebuffers(1, framebuffer, 0);
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer[0]);
		int[] buffers = new int[textures.length];
		for (int i = 0; i < textures.length; ++i) {
			GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[i]);
			GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, 1, internal, size,
					size);
			buffers[i] = GLES20.GL_COLOR_ATTACHMENT0 + i;
			GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, buffers[i],
					GLES20.GL_TEXTURE_2D, textures[i], 0);
		}
		GLES30.glDrawBuffers(buffers.length, buffers, 0);
		GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
		GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
		int[] made = new int[textures.length + 1];
		made[0] = framebuffer[0];
		System.arraycopy(textures, 0, made, 1, textures.length);
		return made;
	}

	private static void drop(int[] made) {
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
		GLES20.glDeleteFramebuffers(1, made, 0);
		GLES20.glDeleteTextures(made.length - 1, made, 1);
	}

	// The quad of the engine's vertex shader, two triangles as a strip.
	private static void draw(int program, int framebuffer, int size) {
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
		GLES20.glViewport(0, 0, size, size);
		GLES20.glUseProgram(program);
		int at = GLES20.glGetAttribLocation(program, "position");
		if (at >= 0) {
			java.nio.ByteBuffer quad = LabCase.direct(8);
			quad.put(new byte[]{-1, 1, -1, -1, 1, 1, 1, -1}).rewind();
			GLES20.glEnableVertexAttribArray(at);
			GLES20.glVertexAttribPointer(at, 2, GLES20.GL_BYTE, false, 0,
					quad);
		}
		GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
		if (at >= 0) {
			GLES20.glDisableVertexAttribArray(at);
		}
	}

	private static double ms(long since) {
		return LabRunner.round((System.nanoTime() - since) * 1e-6);
	}

	private record Built(int program, double compile, double link,
			double first, int binary) {
	}

	// Draws one pixel with it, into targets of its own.
	private Built build(LabPrograms.Program p, String salt) {
		long start = System.nanoTime();
		int vertex = LabGl.shader(GLES20.GL_VERTEX_SHADER, p.vertex());
		int fragment = LabGl.shader(GLES20.GL_FRAGMENT_SHADER,
				salted(p.fragment(), salt));
		double compile = ms(start);
		start = System.nanoTime();
		int program = LabGl.link(vertex, fragment);
		double link = ms(start);
		bindSamplers(program);
		int[] made = targets(p, 1);
		start = System.nanoTime();
		draw(program, made[0], 1);
		GLES20.glFinish();
		double first = ms(start);
		drop(made);
		int[] length = new int[1];
		GLES20.glGetProgramiv(program, PROGRAM_BINARY_LENGTH, length, 0);
		return new Built(program, compile, link, first, length[0]);
	}

	// Samplers of different kinds may not share a unit, or nothing is drawn:
	// float ones get unit 0, unsigned ones 1, signed ones 2, each a texel.
	private static void bindSamplers(int program) {
		int[] count = new int[1];
		GLES20.glUseProgram(program);
		GLES20.glGetProgramiv(program, GLES20.GL_ACTIVE_UNIFORMS, count, 0);
		int[] size = new int[1];
		int[] type = new int[1];
		for (int i = 0; i < count[0]; ++i) {
			String name = GLES20.glGetActiveUniform(program, i, size, 0, type,
					0);
			int unit = switch (type[0]) {
				case GLES20.GL_SAMPLER_2D -> 0;
				case GLES30.GL_UNSIGNED_INT_SAMPLER_2D -> 1;
				case GLES30.GL_INT_SAMPLER_2D -> 2;
				default -> -1;
			};
			if (unit < 0) {
				continue;
			}
			for (int e = 0; e < size[0]; ++e) {
				String element = size[0] > 1
						? name.replace("[0]", "[" + e + "]") : name;
				GLES20.glUniform1i(GLES20.glGetUniformLocation(program,
						element), unit);
			}
		}
	}

	// The textures the units of bindSamplers read, one set a context.
	private static void texels() {
		int[] textures = new int[3];
		GLES20.glGenTextures(3, textures, 0);
		int[] internal = {GLES30.GL_RGBA8, GLES30.GL_RGBA32UI,
				GLES30.GL_RGBA32I};
		for (int unit = 0; unit < 3; ++unit) {
			GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
			GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[unit]);
			GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, 1, internal[unit], 1,
					1);
			GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
					GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
			GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
					GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
		}
		GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
	}

	private void buildAll(String when, String salt) {
		texels();
		long start = System.nanoTime();
		JSONArray list = new JSONArray();
		for (LabPrograms.Program p : programs) {
			try {
				Built b = build(p, salt);
				list.put(new JSONArray().put(p.name()).put(b.compile)
						.put(b.link).put(b.first).put(b.binary)
						.put(GLES20.glGetError()));
				GLES20.glDeleteProgram(b.program);
			} catch (IllegalStateException | JSONException e) {
				list.put(new JSONArray().put(p.name()).put(e.getMessage()));
			}
			beat.run();
		}
		report.line("build", "when", when, "total", ms(start),
				"name/compile/link/first/binary/glError", list);
	}

	/** Whether each program compiles, and what a cold start takes. */
	void builds() {
		try (LabGl gl = new LabGl(null)) {
			buildAll("cold", "a");
		}
	}
}
