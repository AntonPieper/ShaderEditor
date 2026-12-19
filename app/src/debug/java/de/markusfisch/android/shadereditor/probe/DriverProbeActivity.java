package de.markusfisch.android.shadereditor.probe;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Debug builds only. Compiles each fragment shader in assets/driver-probes
 * with the device's own OpenGL ES driver, straight through glShaderSource
 * and glCompileShader, so the driver sees each file byte for byte. A 3.00
 * probe is compiled in an ES 3 context; a 1.00 probe in an ES 2 context and
 * again in the ES 3 context, which is the one the app's preview uses.
 * <p>
 * The report ({@link ProbeReport}) goes to files/driver-probes.jsonl and to
 * logcat with the tag "DriverProbes". Started by Firebase Test Lab as a
 * game loop (action com.google.intent.action.TEST_LOOP), it also goes to
 * the file in the intent's data. The activity finishes when done, which
 * ends a game loop.
 */
public class DriverProbeActivity extends Activity {
	private static final String TAG = "DriverProbes";
	private static final String TEST_LOOP =
			"com.google.intent.action.TEST_LOOP";
	private static final String PROBES = "driver-probes";

	private final List<OutputStream> outputs = new ArrayList<>();

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		Intent intent = getIntent();
		Uri result = TEST_LOOP.equals(intent.getAction())
				? intent.getData()
				: null;
		new Thread(() -> {
			run(result);
			runOnUiThread(this::finish);
		}, TAG).start();
	}

	private void run(Uri result) {
		try {
			File file = new File(getFilesDir(), PROBES + ".jsonl");
			outputs.add(new FileOutputStream(file));
			if (result != null) {
				OutputStream out = getContentResolver().openOutputStream(
						result, "w");
				if (out != null) {
					outputs.add(out);
				}
			}
			String[] names = getAssets().list(PROBES);
			Arrays.sort(names);
			emit(ProbeReport.line("device",
					"format", ProbeReport.FORMAT,
					"manufacturer", Build.MANUFACTURER,
					"model", Build.MODEL,
					"hardware", Build.HARDWARE,
					"soc", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
							? Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL
							: null,
					"release", Build.VERSION.RELEASE,
					"sdk", Build.VERSION.SDK_INT,
					"fingerprint", Build.FINGERPRINT));
			int compiled = compileIn(3, names) + compileIn(2, names);
			emit(ProbeReport.line("done", "compiles", compiled));
		} catch (IOException | RuntimeException e) {
			Log.e(TAG, "probes stopped", e);
		} finally {
			for (OutputStream out : outputs) {
				try {
					out.close();
				} catch (IOException e) {
					Log.e(TAG, "close failed", e);
				}
			}
		}
	}

	/**
	 * Compiles each probe whose #version asks for a context of version es
	 * or lower in a new context of that version; returns how many it ran.
	 */
	private int compileIn(int es, String[] names) throws IOException {
		int count = 0;
		try (Pbuffer ignored = new Pbuffer(es)) {
			emit(ProbeReport.line("context", "es", es,
					"vendor", GLES20.glGetString(GLES20.GL_VENDOR),
					"renderer", GLES20.glGetString(GLES20.GL_RENDERER),
					"version", GLES20.glGetString(GLES20.GL_VERSION),
					"glsl", GLES20.glGetString(
							GLES20.GL_SHADING_LANGUAGE_VERSION)));
			for (String name : names) {
				if (!name.endsWith(".frag")) {
					continue;
				}
				String source = readAsset(PROBES + "/" + name);
				if (ProbeReport.contextVersion(source) > es) {
					continue;
				}
				compile(es, name, source);
				++count;
			}
		} catch (IllegalStateException e) {
			emit(ProbeReport.line("context", "es", es,
					"error", e.getMessage()));
		}
		return count;
	}

	private void compile(int es, String name, String source)
			throws IOException {
		int shader = GLES20.glCreateShader(GLES20.GL_FRAGMENT_SHADER);
		GLES20.glShaderSource(shader, source);
		GLES20.glCompileShader(shader);
		int[] status = new int[1];
		GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
		String log = GLES20.glGetShaderInfoLog(shader);
		GLES20.glDeleteShader(shader);
		emit(ProbeReport.line("probe", "name", name, "es", es,
				"compiled", status[0] != 0, "log", log));
	}

	private void emit(String line) throws IOException {
		Log.i(TAG, line);
		byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
		for (OutputStream out : outputs) {
			out.write(bytes);
			out.flush();
		}
	}

	private String readAsset(String path) throws IOException {
		try (InputStream in = getAssets().open(path)) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[4096];
			for (int n; (n = in.read(buffer)) > 0; ) {
				out.write(buffer, 0, n);
			}
			return out.toString("UTF-8");
		}
	}

	/** A 1x1 pbuffer with a current context of one ES version. */
	private static final class Pbuffer implements AutoCloseable {
		private final EGLDisplay display;
		private EGLContext context = EGL14.EGL_NO_CONTEXT;
		private EGLSurface surface = EGL14.EGL_NO_SURFACE;

		Pbuffer(int es) {
			display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
			int[] version = new int[2];
			check(EGL14.eglInitialize(display, version, 0, version, 1),
					"eglInitialize");
			EGLConfig[] configs = new EGLConfig[1];
			int[] count = new int[1];
			check(EGL14.eglChooseConfig(display, new int[]{
					EGL14.EGL_RENDERABLE_TYPE, es == 3
							? EGLExt.EGL_OPENGL_ES3_BIT_KHR
							: EGL14.EGL_OPENGL_ES2_BIT,
					EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
					EGL14.EGL_NONE
			}, 0, configs, 0, 1, count, 0) && count[0] > 0, "eglChooseConfig");
			context = EGL14.eglCreateContext(display, configs[0],
					EGL14.EGL_NO_CONTEXT, new int[]{
							EGL14.EGL_CONTEXT_CLIENT_VERSION, es,
							EGL14.EGL_NONE
					}, 0);
			check(context != null && context != EGL14.EGL_NO_CONTEXT,
					"eglCreateContext");
			surface = EGL14.eglCreatePbufferSurface(display, configs[0],
					new int[]{
							EGL14.EGL_WIDTH, 1,
							EGL14.EGL_HEIGHT, 1,
							EGL14.EGL_NONE
					}, 0);
			check(surface != null && surface != EGL14.EGL_NO_SURFACE,
					"eglCreatePbufferSurface");
			check(EGL14.eglMakeCurrent(display, surface, surface, context),
					"eglMakeCurrent");
		}

		@Override
		public void close() {
			EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
					EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
			if (surface != null && surface != EGL14.EGL_NO_SURFACE) {
				EGL14.eglDestroySurface(display, surface);
			}
			if (context != null && context != EGL14.EGL_NO_CONTEXT) {
				EGL14.eglDestroyContext(display, context);
			}
			EGL14.eglReleaseThread();
		}

		private void check(boolean ok, String call) {
			if (!ok) {
				int error = EGL14.eglGetError();
				close();
				throw new IllegalStateException(call + " failed: 0x" +
						Integer.toHexString(error));
			}
		}
	}
}
