package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.util.Size;

import androidx.annotation.NonNull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

// Draws what an external texture has, pixel by pixel of the buffer, whichever
// way up, and steps a past with it. On a thread with a context of ES 3.
final class CameraPainter {
	static final int CELLS = 256;

	private static final String VERTEX = """
			#version 300 es
			void main() {
				gl_Position = vec4(ivec2(gl_VertexID & 1, gl_VertexID >> 1) *
						4 - 1, 0, 1);
			}
			""";
	private static final String HEAD = """
			#version 300 es
			#extension GL_OES_EGL_image_external_essl3 : require
			precision highp float;
			precision highp sampler2D;
			uniform highp samplerExternalOES cam;
			uniform sampler2D past;
			uniform vec2 crop;
			uniform vec2 size;
			uniform vec2 line;
			out vec4 color;
			vec3 seen() {
				return texture(cam, gl_FragCoord.xy / size * crop /
						vec2(textureSize(cam, 0))).rgb;
			}
			""";
	private static final String COPY = HEAD + """
			void main() {
				color = vec4(seen(), 1);
			}
			""";
	// A trail, a sum, a chaotic one that the camera pushes, and a switch
	// that turns where it is bright.
	private static final String STEP = HEAD + """
			void main() {
				vec4 s = texelFetch(past, ivec2(gl_FragCoord.xy), 0);
				float c = line.x + line.y * seen().g;
				color = vec4(mix(s.r, c, .1), s.g + c - .5,
						mix(3.9 * s.b * (1. - s.b), c, .05),
						abs(s.a - step(.5, c)));
			}
			""";

	private final int copy = program(COPY);
	private final int step = program(STEP);
	private final int[] framebuffer = new int[1];
	private final int[] pasts = new int[2];
	// What step() makes of green first: so much more, and so many times.
	float more = 0;
	float times = 1;

	CameraPainter() {
		GLES30.glGenFramebuffers(1, framebuffer, 0);
		for (int i = 0; i < 2; ++i) {
			pasts[i] = texture(GLES30.GL_RGBA32F, new Size(CELLS, CELLS));
		}
		clear();
	}

	private static int program(String fragment) {
		int program = GLES30.glCreateProgram();
		for (int type : new int[]{GLES30.GL_VERTEX_SHADER,
				GLES30.GL_FRAGMENT_SHADER}) {
			int shader = GLES30.glCreateShader(type);
			GLES30.glShaderSource(shader,
					type == GLES30.GL_VERTEX_SHADER ? VERTEX : fragment);
			GLES30.glCompileShader(shader);
			GLES30.glAttachShader(program, shader);
			var log = GLES30.glGetShaderInfoLog(shader);
			var ok = new int[1];
			GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0);
			if (ok[0] == 0) {
				throw new IllegalStateException("shader: " + log);
			}
		}
		GLES30.glLinkProgram(program);
		return program;
	}

	static int external() {
		var id = new int[1];
		GLES30.glGenTextures(1, id, 0);
		GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id[0]);
		GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
				GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
		GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
				GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
		GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
				GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
		GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
				GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
		return id[0];
	}

	static int texture(int format, @NonNull Size size) {
		var id = new int[1];
		GLES30.glGenTextures(1, id, 0);
		GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0]);
		GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, format,
				size.getWidth(), size.getHeight());
		GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,
				GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST);
		GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,
				GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST);
		return id[0];
	}

	// The past as it is at the start.
	void clear() {
		for (int past : pasts) {
			into(past, new Size(CELLS, CELLS));
			GLES30.glClearColor(0, 0, .3f, 0);
			GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
		}
	}

	private void into(int texture, @NonNull Size size) {
		GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer[0]);
		GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER,
				GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture,
				0);
		if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) !=
				GLES30.GL_FRAMEBUFFER_COMPLETE) {
			throw new IllegalStateException("no such target");
		}
		GLES30.glViewport(0, 0, size.getWidth(), size.getHeight());
	}

	private void draw(int program, int camera, @NonNull Size crop,
			@NonNull Size size) {
		GLES30.glUseProgram(program);
		GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
		GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pasts[0]);
		GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
		GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camera);
		GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "past"), 1);
		GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "crop"),
				crop.getWidth(), crop.getHeight());
		GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "size"),
				size.getWidth(), size.getHeight());
		GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "line"), more,
				times);
		GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
	}

	// Of camera, whose picture is crop of its buffer, into target.
	void copy(int camera, @NonNull Size crop, int target,
			@NonNull Size size) {
		into(target, size);
		draw(copy, camera, crop, size);
	}

	void step(int camera, @NonNull Size crop) {
		var size = new Size(CELLS, CELLS);
		into(pasts[1], size);
		draw(step, camera, crop, size);
		int now = pasts[1];
		pasts[1] = pasts[0];
		pasts[0] = now;
	}

	float[] past() {
		into(pasts[0], new Size(CELLS, CELLS));
		FloatBuffer all = ByteBuffer.allocateDirect(CELLS * CELLS * 16)
				.order(ByteOrder.nativeOrder()).asFloatBuffer();
		GLES30.glReadPixels(0, 0, CELLS, CELLS, GLES30.GL_RGBA,
				GLES30.GL_FLOAT, all);
		var values = new float[CELLS * CELLS * 4];
		all.get(values);
		return values;
	}

	byte[] read(int texture, @NonNull Size size) {
		into(texture, size);
		return read(size.getWidth(), size.getHeight());
	}

	// Of the framebuffer that is bound.
	static byte[] read(int width, int height) {
		var bytes = ByteBuffer.allocateDirect(width * height * 4);
		GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA,
				GLES30.GL_UNSIGNED_BYTE, bytes);
		var all = new byte[width * height * 4];
		bytes.get(all);
		return all;
	}
}
