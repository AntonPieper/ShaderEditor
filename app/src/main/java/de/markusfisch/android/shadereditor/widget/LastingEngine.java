package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModel;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGL11;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;

import de.markusfisch.android.shadereditor.opengl.ShaderEngine;

/**
 * What of a picture lasts over a screen that is made again, as by a turn: the
 * engine and its GL context, with every program, texture and history. The view
 * that goes leaves them here instead of ending them, and the next one draws
 * on with them; each view has a GL thread and a surface of its own.
 */
public final class LastingEngine extends ViewModel {
	// Main thread. Of the first view, until the screen is left for good.
	@Nullable
	ShaderEngine engine;
	@Nullable
	ContextEngineHost host;
	// Whether a view with it is in a window, which ends it as it goes.
	boolean shown;

	// Guarded by this, as below: the context between two views.
	@Nullable
	private EGL10 egl;
	@Nullable
	private EGLContext context;
	@Nullable
	private EGLDisplay display;
	private boolean over;

	// Main thread, as the view goes: whether another may come.
	synchronized boolean leave() {
		shown = false;
		return !over;
	}

	// GL thread of a view that goes. False: the view is to end it.
	synchronized boolean keep(@NonNull EGL10 egl, @NonNull EGLDisplay display,
			@NonNull EGLContext context) {
		// The display counts who uses it, and the view is about to stop.
		if (over || !egl.eglInitialize(display, new int[2])) {
			return false;
		}
		this.egl = egl;
		this.display = display;
		this.context = context;
		return true;
	}

	// GL thread of the next view, which uses the display already. Null where
	// none was left, or where the system took it meanwhile: GLSurfaceView
	// would keep a dead one and stay black.
	@Nullable
	synchronized EGLContext take(@NonNull EGL10 egl) {
		EGLContext kept = context;
		if (kept == null) {
			return null;
		}
		// Without a surface not every device can, which is no loss.
		boolean lost = !egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE,
				EGL10.EGL_NO_SURFACE, kept) &&
				egl.eglGetError() == EGL11.EGL_CONTEXT_LOST;
		if (lost) {
			end();
			return null;
		}
		// The view binds it with its surface: a thread that gets none ends
		// without letting go of it.
		egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE,
				EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
		letGo();
		return kept;
	}

	private void end() {
		egl.eglDestroyContext(display, context);
		letGo();
	}

	private void letGo() {
		egl.eglTerminate(display);
		egl = null;
		display = null;
		context = null;
	}

	// The screen is left for good, before its view goes: that one ends the
	// engine and the context it has. Between two views both end here.
	@Override
	protected synchronized void onCleared() {
		over = true;
		if (context != null) {
			end();
		}
		if (!shown && engine != null) {
			engine.onDetached();
		}
	}
}
