package de.markusfisch.android.shadereditor.spike;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLES30;

// The frame the engine just drew, copied into a second surface of the same
// context: the same picture, drawn once. GL thread only, OpenGL ES 3.
final class Mirror {
	private SurfaceTexture target;
	private EGLSurface surface = EGL14.EGL_NO_SURFACE;

	// x, y from the top left of the surface of the view.
	void copy(SurfaceTexture to, int surfaceHeight, int x, int y, int width,
			int height) {
		var display = EGL14.eglGetCurrentDisplay();
		var context = EGL14.eglGetCurrentContext();
		var screen = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW);
		if (to != target) {
			if (surface != EGL14.EGL_NO_SURFACE) {
				EGL14.eglDestroySurface(display, surface);
			}
			int[] id = new int[1];
			EGL14.eglQueryContext(display, context, EGL14.EGL_CONFIG_ID, id, 0);
			var configs = new EGLConfig[1];
			EGL14.eglChooseConfig(display, new int[]{EGL14.EGL_CONFIG_ID,
					id[0], EGL14.EGL_NONE}, 0, configs, 0, 1, new int[1], 0);
			surface = EGL14.eglCreateWindowSurface(display, configs[0], to,
					new int[]{EGL14.EGL_NONE}, 0);
			target = to;
		}
		if (surface == EGL14.EGL_NO_SURFACE || surface == null ||
				!EGL14.eglMakeCurrent(display, surface, screen, context)) {
			SheetSpike.log("mirror: no surface " + EGL14.eglGetError());
			EGL14.eglMakeCurrent(display, screen, screen, context);
			return;
		}
		// The screen's own swap keeps the pace, this one never waits.
		EGL14.eglSwapInterval(display, 0);
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
		int bottom = surfaceHeight - y - height;
		GLES30.glBlitFramebuffer(x, bottom, x + width, bottom + height,
				0, 0, width, height, GLES20.GL_COLOR_BUFFER_BIT,
				GLES20.GL_NEAREST);
		EGL14.eglSwapBuffers(display, surface);
		EGL14.eglMakeCurrent(display, screen, screen, context);
	}
}
