package de.markusfisch.android.shadereditor.opengl;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Process;

import androidx.annotation.NonNull;

// The GL context a sound is drawn in. It shares nothing with the
// picture's, so neither waits for the other's calls. Every method is
// called on the thread of the sound.
interface SoundContext {
	interface Factory {
		@NonNull
		SoundContext create();
	}

	@NonNull
	GlDevice device();

	// Makes it current and returns its OpenGL ES major version, 0 when
	// there is none.
	int open();

	void close();

	class Egl implements SoundContext {
		private static final int OPENGL_ES3_BIT = 0x40;

		private final GlDevice device = new GlDevice();
		private final int width;
		private final int height;
		private final int priority;
		private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
		private EGLContext context = EGL14.EGL_NO_CONTEXT;
		private EGLSurface surface = EGL14.EGL_NO_SURFACE;

		// A block has a target of its own.
		Egl() {
			this(1, 1, Process.THREAD_PRIORITY_AUDIO);
		}

		Egl(int width, int height, int priority) {
			this.width = width;
			this.height = height;
			this.priority = priority;
		}

		// False where the context was lost.
		boolean isCurrent() {
			return EGL14.eglMakeCurrent(display, surface, surface, context);
		}

		@NonNull
		@Override
		public GlDevice device() {
			return device;
		}

		@Override
		public int open() {
			Process.setThreadPriority(priority);
			display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
			var version = new int[2];
			var configs = new EGLConfig[1];
			var count = new int[1];
			if (!EGL14.eglInitialize(display, version, 0, version, 1) ||
					!EGL14.eglChooseConfig(display, new int[]{
							EGL14.EGL_RENDERABLE_TYPE, OPENGL_ES3_BIT,
							EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
							EGL14.EGL_RED_SIZE, 8,
							EGL14.EGL_GREEN_SIZE, 8,
							EGL14.EGL_BLUE_SIZE, 8,
							EGL14.EGL_NONE}, 0, configs, 0, 1, count, 0) ||
					count[0] == 0) {
				return 0;
			}
			context = EGL14.eglCreateContext(display, configs[0],
					EGL14.EGL_NO_CONTEXT, new int[]{
							EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
							EGL14.EGL_NONE}, 0);
			surface = EGL14.eglCreatePbufferSurface(display, configs[0],
					new int[]{EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height,
							EGL14.EGL_NONE}, 0);
			return isCurrent() ? 3 : 0;
		}

		// The display stays: the picture's context is of the same one.
		@Override
		public void close() {
			EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
					EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
			EGL14.eglDestroySurface(display, surface);
			EGL14.eglDestroyContext(display, context);
			EGL14.eglReleaseThread();
		}
	}
}
