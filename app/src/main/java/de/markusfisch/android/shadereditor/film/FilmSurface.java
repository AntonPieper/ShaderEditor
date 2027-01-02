package de.markusfisch.android.shadereditor.film;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// Hands the frames of the screen to the encoder. The thread that draws only
// copies the frame, at the film's size; a thread of its own, in a context
// that shares the copies, gives them to the encoder's surface, which takes
// its time or blocks (measured: 16 to 30 ms a frame on an emulator). Where
// no copy is free, the thread that draws waits, but not for ever: the main
// thread waits for it when the app is left. The methods are its own,
// with the screen's surface current and OpenGL ES 3.
final class FilmSurface {
	private static final int OPENGL_ES3_BIT = 0x40;
	// One drawn, one waiting, one given away.
	private static final int COPIES = 3;

	private static final class Copy {
		private final int[] buffer = new int[1];
		// A framebuffer belongs to one context.
		private final int[] toDraw = new int[1];
		private final int[] toRead = new int[1];
		// Until the GPU is through with what the other thread did last.
		private long fence;
	}

	// How long it may take nothing until it is taken for dead.
	@VisibleForTesting
	int patienceMillis = 1000;
	private final EGLDisplay display;
	private final EGLContext context;
	private final EGLSurface film;
	private final FilmSize size;
	private final Copy[] copies = new Copy[COPIES];
	private final LinkedBlockingQueue<Copy> free =
			new LinkedBlockingQueue<>();
	private final HandlerThread thread = new HandlerThread("FilmFrames");
	private final Handler handler;

	private FilmSurface(EGLDisplay display, EGLContext context,
			EGLSurface film, FilmSize size) {
		this.display = display;
		this.context = context;
		this.film = film;
		this.size = size;
		for (int i = 0; i < COPIES; ++i) {
			var copy = copies[i] = new Copy();
			GLES30.glGenRenderbuffers(1, copy.buffer, 0);
			GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, copy.buffer[0]);
			GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER,
					GLES30.GL_RGBA8, size.width(), size.height());
			attach(copy.toDraw, copy);
			free.add(copy);
		}
		GLES30.glFlush();
		thread.start();
		handler = new Handler(thread.getLooper());
		handler.post(() -> {
			EGL14.eglMakeCurrent(display, film, film, context);
			for (var copy : copies) {
				attach(copy.toRead, copy);
			}
		});
	}

	private static void attach(@NonNull int[] framebuffer,
			@NonNull Copy copy) {
		GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, copy.buffer[0]);
		GLES30.glGenFramebuffers(1, framebuffer, 0);
		GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer[0]);
		GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER,
				GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER,
				copy.buffer[0]);
		GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
		GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0);
	}

	// Null where the device refuses. The display counts who uses it, and
	// the view that draws may end it first.
	@Nullable
	static FilmSurface open(@NonNull Surface surface,
			@NonNull FilmSize size) {
		var display = EGL14.eglGetCurrentDisplay();
		var version = new int[2];
		if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
			return null;
		}
		var configs = new EGLConfig[1];
		var count = new int[1];
		EGLContext context = EGL14.EGL_NO_CONTEXT;
		if (EGL14.eglChooseConfig(display, new int[]{
				EGL14.EGL_RENDERABLE_TYPE, OPENGL_ES3_BIT,
				EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
				EGL14.EGL_RED_SIZE, 8,
				EGL14.EGL_GREEN_SIZE, 8,
				EGL14.EGL_BLUE_SIZE, 8,
				EGLExt.EGL_RECORDABLE_ANDROID, 1,
				EGL14.EGL_NONE}, 0, configs, 0, 1, count, 0) &&
				count[0] > 0) {
			context = EGL14.eglCreateContext(display, configs[0],
					EGL14.eglGetCurrentContext(), new int[]{
							EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
							EGL14.EGL_NONE}, 0);
		}
		if (context.equals(EGL14.EGL_NO_CONTEXT)) {
			EGL14.eglTerminate(display);
			return null;
		}
		EGLSurface film = EGL14.EGL_NO_SURFACE;
		try {
			film = EGL14.eglCreateWindowSurface(display, configs[0], surface,
					new int[]{EGL14.EGL_NONE}, 0);
		} catch (IllegalArgumentException e) {
			// The encoder failed meanwhile and its surface is released.
		}
		if (film.equals(EGL14.EGL_NO_SURFACE)) {
			EGL14.eglDestroyContext(display, context);
			EGL14.eglTerminate(display);
			return null;
		}
		return new FilmSurface(display, context, film, size);
	}

	// Before the screen's frame is swapped away; waits for the encoder.
	// False where that took nothing for as long as it may.
	boolean copy(long nanos) throws InterruptedException {
		var copy = free.poll(patienceMillis, TimeUnit.MILLISECONDS);
		if (copy == null) {
			return false;
		}
		await(copy);
		blit(0, copy.toDraw[0], size.left(), size.bottom(), size.right(),
				size.top(), GLES30.GL_LINEAR);
		done(copy);
		handler.post(() -> give(copy, nanos));
		return true;
	}

	private void give(@NonNull Copy copy, long nanos) {
		await(copy);
		blit(copy.toRead[0], 0, 0, 0, size.width(), size.height(),
				GLES30.GL_NEAREST);
		done(copy);
		EGLExt.eglPresentationTimeANDROID(display, film, nanos);
		// False if the encoder failed, which says so itself.
		EGL14.eglSwapBuffers(display, film);
		free.add(copy);
	}

	private static void await(@NonNull Copy copy) {
		if (copy.fence != 0) {
			GLES30.glWaitSync(copy.fence, 0, GLES30.GL_TIMEOUT_IGNORED);
			GLES30.glDeleteSync(copy.fence);
			copy.fence = 0;
		}
	}

	private static void done(@NonNull Copy copy) {
		copy.fence = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE,
				0);
		// Else the other context may wait for what was never sent.
		GLES30.glFlush();
	}

	private void blit(int from, int to, int left, int bottom, int right,
			int top, int filter) {
		GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, from);
		GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, to);
		GLES30.glBlitFramebuffer(left, bottom, right, top, 0, 0,
				size.width(), size.height(), GLES30.GL_COLOR_BUFFER_BIT,
				filter);
		GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
	}

	// Runs then on the other thread once the encoder has every frame.
	// sameContext: whether the thread that draws has the context still that
	// it had; the names are another's in a new one.
	void close(boolean sameContext, @NonNull Runnable then) {
		if (sameContext) {
			for (var copy : copies) {
				GLES30.glDeleteFramebuffers(1, copy.toDraw, 0);
			}
		}
		handler.post(() -> {
			for (var copy : copies) {
				await(copy);
				GLES30.glDeleteFramebuffers(1, copy.toRead, 0);
				GLES30.glDeleteRenderbuffers(1, copy.buffer, 0);
			}
			EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
					EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
			EGL14.eglDestroySurface(display, film);
			EGL14.eglDestroyContext(display, context);
			EGL14.eglReleaseThread();
			EGL14.eglTerminate(display);
			then.run();
			thread.quitSafely();
		});
	}
}
