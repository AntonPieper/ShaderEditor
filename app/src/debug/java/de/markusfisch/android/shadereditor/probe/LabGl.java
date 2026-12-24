package de.markusfisch.android.shadereditor.probe;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLES31;

/** An ES 3 context over a 1 x 1 pbuffer, and programs. */
final class LabGl implements AutoCloseable {
	final EGLDisplay display;
	final EGLContext context;
	private final EGLSurface surface;

	/** @param share a context whose objects this one sees, or null */
	LabGl(LabGl share) {
		display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
		int[] version = new int[2];
		check(EGL14.eglInitialize(display, version, 0, version, 1), "init");
		EGLConfig[] configs = new EGLConfig[1];
		int[] count = new int[1];
		check(EGL14.eglChooseConfig(display, new int[]{
				EGL14.EGL_RENDERABLE_TYPE, 0x40,
				EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
				EGL14.EGL_RED_SIZE, 8, EGL14.EGL_NONE}, 0, configs, 0, 1,
				count, 0) && count[0] > 0, "config");
		context = EGL14.eglCreateContext(display, configs[0],
				share == null ? EGL14.EGL_NO_CONTEXT : share.context,
				new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
						EGL14.EGL_NONE}, 0);
		check(context != EGL14.EGL_NO_CONTEXT, "context");
		surface = EGL14.eglCreatePbufferSurface(display, configs[0],
				new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1,
						EGL14.EGL_NONE}, 0);
		current();
		GLES20.glDisable(GLES20.GL_DITHER);
	}

	void current() {
		check(EGL14.eglMakeCurrent(display, surface, surface, context),
				"current");
	}

	static boolean extension(String name) {
		return (" " + GLES20.glGetString(GLES20.GL_EXTENSIONS) + " ")
				.contains(" " + name + " ");
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new IllegalStateException("EGL " + what + " " +
					EGL14.eglGetError());
		}
	}

	static int shader(int type, String source) {
		int shader = GLES20.glCreateShader(type);
		GLES20.glShaderSource(shader, source);
		GLES20.glCompileShader(shader);
		int[] ok = new int[1];
		GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0);
		if (ok[0] == 0) {
			throw new IllegalStateException("compile: " +
					GLES20.glGetShaderInfoLog(shader));
		}
		return shader;
	}

	/** Attaches two compiled shaders and links them; deletes the shaders. */
	static int link(int vertex, int fragment) {
		int program = GLES20.glCreateProgram();
		GLES20.glAttachShader(program, vertex);
		GLES20.glAttachShader(program, fragment);
		GLES20.glLinkProgram(program);
		GLES20.glDeleteShader(vertex);
		GLES20.glDeleteShader(fragment);
		int[] ok = new int[1];
		GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
		if (ok[0] == 0) {
			throw new IllegalStateException("link: " +
					GLES20.glGetProgramInfoLog(program));
		}
		return program;
	}

	static int compute(String source) {
		int shader = shader(GLES31.GL_COMPUTE_SHADER, source);
		int program = GLES20.glCreateProgram();
		GLES20.glAttachShader(program, shader);
		GLES20.glLinkProgram(program);
		GLES20.glDeleteShader(shader);
		int[] ok = new int[1];
		GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
		if (ok[0] == 0) {
			throw new IllegalStateException("link: " +
					GLES20.glGetProgramInfoLog(program));
		}
		return program;
	}

	@Override
	public void close() {
		EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
				EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
		EGL14.eglDestroySurface(display, surface);
		EGL14.eglDestroyContext(display, context);
	}
}
