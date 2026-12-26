package de.markusfisch.android.shadereditor.opengl;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Process;

import androidx.annotation.NonNull;

// The GL context a sound is drawn in. It shares nothing with the
// picture's, so neither waits for the other's calls, unless the sound
// reads passes of the picture: then the two share textures and fences
// (PassCopies). Every method is called on the thread of the sound.
interface SoundContext {
	interface Factory {
		// The picture's thread.
		@NonNull
		SoundContext create(boolean shares);
	}

	@NonNull
	GlDevice device();

	// Makes it current and returns its OpenGL ES major version, 0 when
	// there is none.
	int open();

	// Once open: whether it shares with the picture's.
	boolean shares();

	void close();

	final class Egl implements SoundContext {
		private static final int OPENGL_ES3_BIT = 0x40;

		private final GlDevice device = new GlDevice();
		private EGLContext picture;
		private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
		private EGLContext context = EGL14.EGL_NO_CONTEXT;
		private EGLSurface surface = EGL14.EGL_NO_SURFACE;

		Egl(boolean shares) {
			picture = shares ? EGL14.eglGetCurrentContext()
					: EGL14.EGL_NO_CONTEXT;
		}

		@Override
		public boolean shares() {
			return !EGL14.EGL_NO_CONTEXT.equals(picture);
		}

		@NonNull
		@Override
		public GlDevice device() {
			return device;
		}

		@Override
		public int open() {
			Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
			display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
			var version = new int[2];
			var configs = new EGLConfig[1];
			var count = new int[1];
			if (!EGL14.eglInitialize(display, version, 0, version, 1) ||
					!EGL14.eglChooseConfig(display, new int[]{
							EGL14.EGL_RENDERABLE_TYPE, OPENGL_ES3_BIT,
							EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
							EGL14.EGL_NONE}, 0, configs, 0, 1, count, 0) ||
					count[0] == 0) {
				return 0;
			}
			context = create(display, configs[0], picture);
			if (EGL14.EGL_NO_CONTEXT.equals(context) && shares()) {
				picture = EGL14.EGL_NO_CONTEXT;
				context = create(display, configs[0], picture);
			}
			// Never drawn into: a block has a target of its own.
			surface = EGL14.eglCreatePbufferSurface(display, configs[0],
					new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1,
							EGL14.EGL_NONE}, 0);
			return EGL14.eglMakeCurrent(display, surface, surface, context)
					? 3
					: 0;
		}

		@NonNull
		private static EGLContext create(@NonNull EGLDisplay display,
				@NonNull EGLConfig config, @NonNull EGLContext shared) {
			return EGL14.eglCreateContext(display, config, shared, new int[]{
					EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
					EGL14.EGL_NONE}, 0);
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
