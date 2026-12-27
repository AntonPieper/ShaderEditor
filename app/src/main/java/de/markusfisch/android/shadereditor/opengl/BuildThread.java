package de.markusfisch.android.shadereditor.opengl;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Compiles beside the thread that draws, in a context that shares its
// objects. On ANGLE, the driver of some phones, a context that draws stood
// still while one that shares with it compiled (measured on two phones):
// there the context shares nothing, and the programs come from the driver's memory after (PlanLink.next).
// Not so elsewhere, as others compile much of it again.
//
// A call of the compiler cannot be ended: when the context that draws goes
// meanwhile, this one keeps the programs until the call returns, and they
// go with it. There is one thread for all engines, as a compiler can take
// hundreds of megabytes: a second build waits.
final class BuildThread implements Builder {
	private static final int OPENGL_ES3_BIT = 0x40;
	private static final ExecutorService COMPILER =
			Executors.newSingleThreadExecutor(runnable -> {
				var thread = new Thread(runnable, "ShaderCompiler");
				thread.setDaemon(true);
				return thread;
			});

	@Override
	public void build(@NonNull PlanLink link, int glesVersion,
			@NonNull Runnable told) {
		var renderer = GLES20.glGetString(GLES20.GL_RENDERER);
		boolean apart = renderer != null && renderer.startsWith("ANGLE");
		var context = Beside.make(glesVersion, apart);
		if (context == null) {
			BETWEEN_FRAMES.build(link, glesVersion, told);
			return;
		}
		COMPILER.execute(() -> {
			try {
				if (!context.enter()) {
					link.runWhereItIsDrawn();
				} else if (apart) {
					// A device knows the empty textures of one context.
					var device = new GlDevice();
					device.createContextResources(glesVersion);
					link.rehearse(device);
				} else {
					link.run(true);
				}
			} finally {
				context.leave();
			}
			told.run();
		});
	}

	private record Beside(@NonNull EGLDisplay display,
			@NonNull EGLContext context, @NonNull EGLSurface surface) {
		// Null where the device makes no second context. The display counts
		// who uses it: without this one, Home would end it while the
		// compiler runs, as the view that draws may be the last user.
		@Nullable
		static Beside make(int glesVersion, boolean apart) {
			var display = EGL14.eglGetCurrentDisplay();
			var version = new int[2];
			if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
				return null;
			}
			var configs = new EGLConfig[1];
			var count = new int[1];
			if (!EGL14.eglChooseConfig(display, new int[]{
					EGL14.EGL_RENDERABLE_TYPE, glesVersion >= 3
							? OPENGL_ES3_BIT : EGL14.EGL_OPENGL_ES2_BIT,
					EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
					EGL14.EGL_RED_SIZE, 8,
					EGL14.EGL_NONE}, 0, configs, 0, 1, count, 0) ||
					count[0] == 0) {
				EGL14.eglTerminate(display);
				return null;
			}
			var context = EGL14.eglCreateContext(display, configs[0],
					apart ? EGL14.EGL_NO_CONTEXT : EGL14.eglGetCurrentContext(),
					new int[]{
							EGL14.EGL_CONTEXT_CLIENT_VERSION, glesVersion,
							EGL14.EGL_NONE}, 0);
			if (EGL14.EGL_NO_CONTEXT.equals(context)) {
				EGL14.eglTerminate(display);
				return null;
			}
			// Never drawn into.
			var surface = EGL14.eglCreatePbufferSurface(display, configs[0],
					new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1,
							EGL14.EGL_NONE}, 0);
			if (EGL14.EGL_NO_SURFACE.equals(surface)) {
				EGL14.eglDestroyContext(display, context);
				EGL14.eglTerminate(display);
				return null;
			}
			return new Beside(display, context, surface);
		}

		boolean enter() {
			return EGL14.eglMakeCurrent(display, surface, surface, context);
		}

		void leave() {
			EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
					EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
			EGL14.eglDestroySurface(display, surface);
			EGL14.eglDestroyContext(display, context);
			EGL14.eglReleaseThread();
			EGL14.eglTerminate(display);
		}
	}
}
