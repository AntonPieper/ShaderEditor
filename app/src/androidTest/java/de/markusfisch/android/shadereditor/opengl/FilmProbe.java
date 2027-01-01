package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertNotNull;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.media.MediaFormat;
import android.opengl.GLES30;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.Surface;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.Preview;
import androidx.camera.core.UseCase;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.LifecycleOwner;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.ShaderView;

/**
 * What only a phone can say about a film that is drawn from what was played,
 * as numbers: in the log, tag FilmProbe, and in film-probe/numbers.txt of the
 * app's external files. What the camera sees stays in memory and is not
 * shown. Each question is a test, to run in a process of its own (the
 * orchestrator), so that one that crashes does not take the next along. From
 * Android 10 on. Argument slow: how many ms a picture of the heavier shader
 * takes, 200; less on an emulator.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class FilmProbe {
	private static final String TAG = "FilmProbe";
	private static final int PICTURES = 300;
	private static final int WIDTH = 256;
	private static final int HEIGHT = 512;
	private static final int WINDOW_MILLIS = 3000;

	// A past of exact numbers, each of which depends on its neighbour's: a
	// trail, powers, a chaotic one with a noise by sin, one by whole numbers.
	private static final String STATE = """
			#version 300 es
			precision highp float;
			precision highp int;
			precision highp sampler2D;
			#pragma se output format=rgba32f
			#pragma se input self frame=previous
			uniform sampler2D self;
			uniform vec2 resolution;
			uniform float time;
			uniform float timeDelta;
			uniform int frame;
			out vec4 color;
			uint mixed(uint h) {
				h = (h ^ 61u) ^ (h >> 16);
				h *= 9u;
				h ^= h >> 4;
				h *= 0x27d4eb2du;
				return h ^ (h >> 15);
			}
			void main() {
				ivec2 at = ivec2(gl_FragCoord.xy);
				vec2 uv = gl_FragCoord.xy / resolution;
				float noise = fract(sin(dot(gl_FragCoord.xy +
						float(frame % 97), vec2(12.9898, 78.233))) *
						43758.5453);
				if (frame == 0) {
					color = vec4(uv, noise, 0.0);
					return;
				}
				vec4 s = texelFetch(self, at, 0);
				vec4 n = texelFetch(self, (at + ivec2(1, 3)) %
						ivec2(resolution), 0);
				float whole = float(mixed(uint(at.x + 256 * at.y) +
						uint(frame) * 131072u) >> 8) / 16777216.0;
				color = vec4(
						mix(s.r, 0.5 + 0.5 * sin(uv.x * 40.0 + time * 3.0 +
								n.g * 4.0), 0.2),
						pow(abs(s.g) + 0.001, 1.01) * exp(-0.5 * timeDelta -
								0.02 * n.r) + 0.03 * noise,
						mix(3.9 * s.b * (1.0 - s.b), n.b, 0.02) * 0.999 +
								0.001 * noise,
						mix(s.a, whole, 0.1));
			}
			""";
	// Above its colours; below the numbers themselves, one channel over the
	// other, 16 bits a pixel.
	private static final String SHOWN = """
			#version 300 es
			precision highp float;
			precision highp int;
			precision highp sampler2D;
			#pragma se input "state.frag"
			uniform sampler2D state;
			out vec4 color;
			void main() {
				ivec2 at = ivec2(gl_FragCoord.xy);
				if (at.y >= 256) {
					vec4 s = texelFetch(state, at, 0);
					color = vec4(0.5 * (s.rgb + s.gba), 1.0);
					return;
				}
				vec4 s = texelFetch(state, ivec2(at.x / 2, at.y), 0);
				uint bits = floatBitsToUint(s[at.y / 64]) >>
						(16 * (at.x & 1));
				color = vec4(vec3(bits & 255u, bits >> 8 & 255u, 0u) / 255.0,
						1.0);
			}
			""";

	private static final String HEAVY = """
			#version 300 es
			#CAMERA#
			precision highp float;
			uniform vec2 resolution;
			uniform float time;
			out vec4 color;
			void main() {
				vec2 uv = gl_FragCoord.xy / resolution;
				float sum = 0.0;
				for (int i = 0; i < #LOOPS#; ++i) {
					sum += sin(uv.x * float(i) + time + sum);
				}
				color = vec4(0.5 + 0.5 * sin(sum * 0.01 + uv.yxx * 6.0) +
						1e-5 * #SEEN#, 1.0);
			}
			""";

	// The app's view, and after each of its pictures, before it is shown,
	// what a question does with it.
	private static final class Watched extends ShaderView {
		// Without values: both are set while ShaderView is made.
		private volatile Runnable after;
		private volatile int width;
		private volatile int height;
		private long began;

		Watched(Context context) {
			super(context);
		}

		@Override
		public void setRenderer(Renderer its) {
			super.setRenderer(new Renderer() {
				@Override
				public void onSurfaceCreated(GL10 gl, EGLConfig config) {
					its.onSurfaceCreated(gl, config);
				}

				@Override
				public void onSurfaceChanged(GL10 gl, int w, int h) {
					width = w;
					height = h;
					its.onSurfaceChanged(gl, w, h);
				}

				@Override
				public void onDrawFrame(GL10 gl) {
					began = System.nanoTime();
					its.onDrawFrame(gl);
					var after = Watched.this.after;
					if (after != null) {
						after.run();
					}
				}
			});
		}
	}

	private interface Body {
		void run() throws Exception;
	}

	private final Instrumentation instrumentation =
			InstrumentationRegistry.getInstrumentation();
	private final Context context = instrumentation.getTargetContext();
	private final File folder = new File(context.getExternalFilesDir(null),
			"film-probe");
	private Activity activity;
	private Watched view;
	private String question = "";
	private volatile CountDownLatch drew = new CountDownLatch(1);
	private long began;
	// From the decoded green to the live one: so much more, so many times.
	private float[] line;

	@Before
	public void show() {
		began = System.nanoTime();
		folder.mkdirs();
		activity = instrumentation.startActivitySync(new Intent(context,
				PreferencesActivity.class)
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		instrumentation.runOnMainSync(() -> activity.getWindow().addFlags(
				WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
	}

	@After
	public void close() {
		instrumentation.runOnMainSync(() -> {
			if (view != null) {
				view.onPause();
			}
			activity.finish();
		});
	}

	private void say(String line, Object... values) {
		var text = question + " " + String.format(Locale.ROOT, line, values);
		Log.i(TAG, text);
		try (var file = new FileWriter(new File(folder, "numbers.txt"),
				true)) {
			file.write(text + "\n");
		} catch (IOException e) {
			Log.e(TAG, "no file", e);
		}
	}

	private double seconds() {
		return (System.nanoTime() - began) / 1e9;
	}

	private void ask(String question, Body body) throws Exception {
		this.question = question;
		say("begins on %s %s, %s, Android %d, %s", Build.MANUFACTURER,
				Build.MODEL, Build.HARDWARE, Build.VERSION.SDK_INT,
				Build.FINGERPRINT);
		try {
			body.run();
			say("done after %.1f s", seconds());
		} catch (Exception | Error e) {
			say("FAILED after %.1f s: %s", seconds(),
					told(e));
			throw e;
		}
	}

	// What and where, in a line; the whole is in the log.
	private static String told(Throwable e) {
		Log.e(TAG, "", e);
		var line = new StringBuilder("" + e);
		if (e.getCause() != null) {
			line.append(" by ").append(e.getCause());
		}
		for (var at : e.getStackTrace()) {
			if (at.getClassName().startsWith(FilmProbe.class.getPackage()
					.getName())) {
				return line.append(" at ").append(at).toString();
			}
		}
		return line.toString();
	}

	private interface Part {
		void run() throws Exception;
	}

	// One that fails does not take the next along; the question fails at its
	// end.
	private Exception part(String name, Exception before, Part part) {
		try {
			part.run();
			return before;
		} catch (Exception e) {
			say("%s FAILED: %s", name,
					told(e));
			return before != null ? before : e;
		}
	}

	private static void await(CountDownLatch latch, int seconds, String what)
			throws InterruptedException {
		if (!latch.await(seconds, TimeUnit.SECONDS)) {
			throw new IllegalStateException("waited in vain for " + what);
		}
	}

	private void addView(int width, int height) {
		instrumentation.runOnMainSync(() -> {
			view = new Watched(activity);
			view.getEngine().setListener(new ShaderEngine.Listener() {
				@Override
				public void onDiagnostics(List<ProjectDiagnostic> all) {
					if (!all.isEmpty()) {
						say("said %s", all);
					}
				}

				@Override
				public void onFramesPerSecond(int fps) {
				}

				@Override
				public void onSettled(int request, boolean its) {
					drew.countDown();
				}
			});
			var frame = new FrameLayout(activity);
			frame.addView(view, new FrameLayout.LayoutParams(width, height));
			activity.setContentView(frame);
		});
	}

	private void set(Map<String, String> files) throws InterruptedException {
		ProjectFiles all = path -> {
			var text = files.get(path.toString());
			return text == null ? null : new ProjectFiles.Content(
					text.getBytes(StandardCharsets.UTF_8), path.toString());
		};
		var made = Preparation.prepare(all,
				ProjectPath.parse("main.frag").value(), ProjectLimits.DEFAULT,
				UniformTable.builtins());
		assertNotNull("" + made.diagnostics(), made.plan());
		drew = new CountDownLatch(1);
		instrumentation.runOnMainSync(() ->
				view.getEngine().setPlan(made, 1f, "picture", null));
		await(drew, 20, "the first picture");
	}

	private void onGl(Body body) throws Exception {
		var done = new CountDownLatch(1);
		var wrong = new Exception[1];
		view.queueEvent(() -> {
			try {
				body.run();
			} catch (Exception e) {
				wrong[0] = e;
			}
			done.countDown();
		});
		await(done, 20, "the GL thread");
		if (wrong[0] != null) {
			throw wrong[0];
		}
	}

	// Same numbers, same picture: each picture as it was on the screen, and
	// the same from what was written down, first alone, then with others
	// between.
	@Test
	public void q1SameNumbersSamePicture() throws Exception {
		ask("q1", () -> {
			addView(WIDTH, HEIGHT);
			set(Map.of("main.frag", SHOWN, "state.frag", STATE));
			onGl(() -> say("GL %s, %s",
					GLES30.glGetString(GLES30.GL_RENDERER),
					GLES30.glGetString(GLES30.GL_VERSION)));
			int width = view.width;
			int height = view.height;
			if (width != WIDTH || height != HEIGHT) {
				throw new IllegalStateException(width + " x " + height);
			}
			int size = width * height * 4;
			var file = new File(context.getCacheDir(), "film-probe.raw");
			try (var raw = new RandomAccessFile(file, "rw")) {
				var live = raw.getChannel().map(
						FileChannel.MapMode.READ_WRITE, 0,
						(long) size * PICTURES);
				var played = live(live, size);
				instrumentation.runOnMainSync(view::onPause);
				var wrong = part("alone", null,
						() -> again("alone", 1, played, live, size));
				wrong = part("between", wrong,
						() -> again("between", 120, played, live, size));
				played.forget();
				if (wrong != null) {
					throw wrong;
				}
			} finally {
				file.delete();
			}
		});
	}

	private Played live(ByteBuffer live, int size) throws Exception {
		var all = new CountDownLatch(1);
		var played = new Played[1];
		int[] count = {0};
		long[] at = new long[2];
		onGl(() -> {
			var engine = view.getEngine();
			played[0] = engine.play(60000000000L);
			if (played[0] == null) {
				throw new IllegalStateException("cannot be played");
			}
			view.after = () -> {
				if (count[0] == PICTURES) {
					return;
				}
				at[count[0] == 0 ? 0 : 1] = System.nanoTime();
				live.limit((count[0] + 1) * size).position(count[0] * size);
				GLES30.glReadPixels(0, 0, WIDTH, HEIGHT, GLES30.GL_RGBA,
						GLES30.GL_UNSIGNED_BYTE, live.slice());
				if (++count[0] == PICTURES) {
					engine.stopPlaying();
					all.countDown();
				}
			};
		});
		await(all, 40, "300 pictures");
		view.after = null;
		onGl(() -> say("live: %d pictures, %.1f a second, GL error %d",
				PICTURES, (PICTURES - 1) * 1e9 / (at[1] - at[0]),
				GLES30.glGetError()));
		played[0].pictures(1);
		long written = played[0].again(1).stream().skip(1)
				.filter(its -> !its.isBetween()).count();
		// The first is the one that play() draws by itself.
		if (written != PICTURES + 1) {
			throw new IllegalStateException("written down: " + written);
		}
		return played[0];
	}

	private void again(String name, int fps, Played played, ByteBuffer live,
			int size) throws Exception {
		int all = played.pictures(fps);
		var again = played.again(fps);
		var run = new ExactRun(host(), played, fps);
		int[] k = {-1};
		int[] differ = {0};
		int[] first = {-1};
		var now = ByteBuffer.allocateDirect(size);
		var a = new byte[size];
		var b = new byte[size];
		var curve = new ArrayList<String>();
		double[] worst = new double[2];
		long[] pixels = {0};
		long from = System.nanoTime();
		// A thread that gives up: run() itself has no end.
		var late = new Thread(() -> {
			SystemClock.sleep(30000);
			run.end();
		});
		late.setDaemon(true);
		late.start();
		var end = run.run(WIDTH, HEIGHT, engine -> {
		}, all, (number, nanos) -> {
			if (again.get(number + 1).isBetween()) {
				return true;
			}
			if (k[0] < 0) {
				k[0] = 0;
				return true;
			}
			now.clear();
			GLES30.glReadPixels(0, 0, WIDTH, HEIGHT, GLES30.GL_RGBA,
					GLES30.GL_UNSIGNED_BYTE, now);
			now.get(b);
			live.limit((k[0] + 1) * size).position(k[0] * size);
			live.get(a);
			if (!Arrays.equals(a, b)) {
				var apart = apart(a, b);
				// Alpha of a window says nothing.
				if (apart[0] + apart[2] > 0) {
					++differ[0];
					first[0] = first[0] < 0 ? k[0] : first[0];
					pixels[0] += (long) apart[0];
					worst[0] = Math.max(worst[0], apart[1]);
					worst[1] = Math.max(worst[1], apart[3]);
					int since = k[0] - first[0];
					if (since < 3 || since % 25 == 0 ||
							k[0] == PICTURES - 1) {
						curve.add(String.format(Locale.ROOT,
								"%d: %.0f px, %.0f steps, %.0f numbers, " +
										"%.3g, %.0f ulp", k[0], apart[0],
								apart[1], apart[2], apart[3], apart[4]));
					}
				}
			}
			++k[0];
			return true;
		});
		say("%s: %s, %d drawn, %d compared, %d differ, first %d, colour " +
						"pixels %d of %d, biggest %.0f steps of 8 bit, " +
						"biggest of the numbers %.3g, %.1f s",
				name, end, all, k[0], differ[0], first[0], pixels[0],
				(long) k[0] * WIDTH * HEIGHT / 2, worst[0], worst[1],
				(System.nanoTime() - from) / 1e9);
		for (var line : curve) {
			say("%s at %s", name, line);
		}
		if (end != ExactRun.End.WHOLE || k[0] != PICTURES) {
			throw new IllegalStateException(name + " not whole: " + end);
		}
	}

	// Of two pictures of SHOWN: colour pixels that differ, by how much at
	// most, numbers that differ, by how much at most, and in steps of a
	// float.
	private static double[] apart(byte[] a, byte[] b) {
		var result = new double[5];
		for (int y = 0; y < HEIGHT; ++y) {
			for (int x = 0; x < WIDTH; ++x) {
				int i = (y * WIDTH + x) * 4;
				if (y >= 256) {
					int most = 0;
					for (int c = 0; c < 3; ++c) {
						most = Math.max(most, Math.abs((a[i + c] & 255) -
								(b[i + c] & 255)));
					}
					result[0] += most > 0 ? 1 : 0;
					result[1] = Math.max(result[1], most);
				} else if ((x & 1) == 0) {
					int p = number(a, i);
					int q = number(b, i);
					if (p != q) {
						++result[2];
						result[3] = Math.max(result[3], Math.abs(
								(double) Float.intBitsToFloat(p) -
										Float.intBitsToFloat(q)));
						result[4] = Math.max(result[4],
								Math.abs((double) p - q));
					}
				}
			}
		}
		return result;
	}

	private static int number(byte[] of, int i) {
		return of[i] & 255 | (of[i + 1] & 255) << 8 |
				(of[i + 4] & 255) << 16 | of[i + 5] << 24;
	}

	// Of an ExactRun: it asks nobody for anything.
	private EngineHost host() {
		return new EngineHost() {
			@NonNull
			@Override
			public Context context() {
				return context;
			}

			@Override
			public boolean onPermissionNeeded(@NonNull String permission,
					@NonNull Runnable granted, @NonNull Runnable denied) {
				return false;
			}

			@Override
			public boolean onNotificationAccessNeeded() {
				return false;
			}

			@Override
			public LifecycleOwner cameraOwner() {
				return null;
			}
		};
	}

	private void allowCamera() {
		if (context.checkSelfPermission(Manifest.permission.CAMERA) !=
				PackageManager.PERMISSION_GRANTED) {
			instrumentation.getUiAutomation().grantRuntimePermission(
					context.getPackageName(), Manifest.permission.CAMERA);
		}
	}

	private static String heavy(int loops, String camera) {
		return HEAVY.replace("#CAMERA#", camera == null ? "" :
						"#extension GL_OES_EGL_image_external_essl3 : " +
								"require\nuniform samplerExternalOES " +
								camera + ";")
				.replace("#LOOPS#", "" + loops)
				.replace("#SEEN#", camera == null ? "vec3(0)" :
						"texture(" + camera + ", uv).rgb");
	}

	// The median of some pictures, the GPU waited for.
	private double millis(int loops) throws Exception {
		set(Map.of("main.frag", heavy(loops, null)));
		var times = new ArrayList<Double>();
		var done = new CountDownLatch(1);
		long from = System.nanoTime();
		view.after = () -> {
			GLES30.glFinish();
			if (done.getCount() > 0) {
				times.add((System.nanoTime() - view.began) / 1e6);
				// So long that the GPU is as fast as it gets.
				if (times.size() > 6 &&
						System.nanoTime() - from > 700000000L) {
					done.countDown();
				}
			}
		};
		await(done, 20, "the measured pictures");
		view.after = null;
		var last = new ArrayList<>(times.subList(times.size() / 2,
				times.size()));
		last.sort(null);
		return last.get(last.size() / 2);
	}

	private int loops(double wanted) throws Exception {
		int loops = 40;
		double takes = millis(loops);
		for (int i = 0; i < 4 && Math.abs(takes / wanted - 1) > .2; ++i) {
			// In steps: a first number that is wrong must not hang a GPU.
			loops = (int) Math.max(1, loops * Math.min(12,
					wanted / Math.max(.1, takes)));
			takes = millis(loops);
		}
		say("%.0f ms wanted: %d loops, %.1f ms, %d x %d", wanted, loops,
				takes, view.width, view.height);
		return loops;
	}

	// The camera: a second surface beside the app's own preview, encoded
	// beside a heavy shader; and what comes out of a decoder.
	@Test
	public void q2CameraBesideAHeavyShader() throws Exception {
		ask("q2", () -> {
			allowCamera();
			addView(FrameLayout.LayoutParams.MATCH_PARENT,
					FrameLayout.LayoutParams.MATCH_PARENT);
			var argument = InstrumentationRegistry.getArguments()
					.getString("slow", "200");
			int[] heavy = {loops(50), loops(Integer.parseInt(argument))};
			var provider = ProcessCameraProvider.getInstance(context).get(10,
					TimeUnit.SECONDS);
			Exception wrong = null;
			for (boolean back : new boolean[]{true, false}) {
				var selector = back ? CameraSelector.DEFAULT_BACK_CAMERA
						: CameraSelector.DEFAULT_FRONT_CAMERA;
				if (!provider.hasCamera(selector)) {
					say("no %s camera", back ? "back" : "front");
					continue;
				}
				for (int i = 0; i < 2; ++i) {
					var name = (back ? "back " : "front ") +
							(i == 0 ? "50" : argument) + " ms";
					if (seconds() > 75) {
						say("%s LEFT OUT, no time", name);
						continue;
					}
					int loops = heavy[i];
					boolean decodes = back && i == 0;
					wrong = part(name, wrong, () -> beside(name, provider,
							selector, loops, decodes));
				}
			}
			if (wrong != null) {
				throw wrong;
			}
		});
	}

	// Pictures of the shader a second, and the longest wait for one in ms.
	private double[] rate() throws InterruptedException {
		var times = new ArrayList<Long>();
		view.after = () -> {
			synchronized (times) {
				times.add(System.nanoTime());
			}
		};
		Thread.sleep(WINDOW_MILLIS);
		view.after = null;
		synchronized (times) {
			long longest = 0;
			for (int i = 1; i < times.size(); ++i) {
				longest = Math.max(longest, times.get(i) - times.get(i - 1));
			}
			return times.size() < 2 ? new double[2] : new double[]{
					(times.size() - 1) * 1e9 /
							(times.get(times.size() - 1) - times.get(0)),
					longest / 1e6};
		}
	}

	// The size of the app's own preview.
	private Size preview() throws Exception {
		var engine = ShaderEngine.class.getDeclaredField("sources");
		engine.setAccessible(true);
		var source = ((UniformSources) engine.get(view.getEngine()))
				.get(CameraSource.KEY);
		if (source == null) {
			return null;
		}
		var listener = CameraSource.class.getDeclaredField("listener");
		listener.setAccessible(true);
		var its = listener.get(source);
		if (its == null) {
			return null;
		}
		var preview = its.getClass().getDeclaredField("preview");
		preview.setAccessible(true);
		var used = (Preview) preview.get(its);
		var info = used == null ? null : used.getResolutionInfo();
		return info == null ? null : info.getResolution();
	}

	private void bind(ProcessCameraProvider provider, CameraSelector selector,
			CameraTrack track, UseCase... cases) {
		var wrong = new RuntimeException[1];
		instrumentation.runOnMainSync(() -> {
			try {
				track.listen();
				provider.bindToLifecycle((LifecycleOwner) activity, selector,
						cases);
			} catch (RuntimeException e) {
				wrong[0] = e;
			}
		});
		if (wrong[0] != null) {
			throw wrong[0];
		}
	}

	// Without, with, and without the second stream, so that what gets
	// warmer meanwhile is seen and not taken for it.
	private void beside(String name, ProcessCameraProvider provider,
			CameraSelector selector, int loops, boolean decodes)
			throws Exception {
		boolean back = selector == CameraSelector.DEFAULT_BACK_CAMERA;
		set(Map.of("main.frag", heavy(loops, back ? "cameraBack"
				: "cameraFront")));
		Size first = null;
		for (int i = 0; i < 80 && first == null; ++i) {
			Thread.sleep(50);
			first = preview();
		}
		if (first == null) {
			throw new IllegalStateException("the app's preview did not open");
		}
		var before = rate();
		var track = new CameraTrack(new Size(view.width, view.height));
		double[] with;
		Size then;
		List<Long> captured;
		try {
			bind(provider, selector, track, track.preview);
			track.awaitFirst();
			with = rate();
			then = preview();
			captured = track.captured();
		} finally {
			instrumentation.runOnMainSync(() ->
					provider.unbind(track.preview));
			track.close();
		}
		track.check();
		var after = rate();
		var samples = track.samples();
		var encoded = CameraTrack.nanos(samples);
		say("%s: preview %s, then %s; second %s by %s, %s", name, first,
				then, track.size, track.by, track.name);
		say("%s: shader's pictures a second %.2f without, %.2f with, %.2f " +
						"without; longest ms %.0f, %.0f, %.0f", name,
				before[0], with[0], after[0], before[1], with[1], after[1]);
		if (samples.size() < 2 || captured.isEmpty()) {
			throw new IllegalStateException("encoded " + samples.size() +
					", captured " + captured.size());
		}
		long offset = CameraTrack.offset(captured, encoded);
		var away = CameraTrack.away(captured, encoded, offset);
		long longest = 0;
		long bytes = 0;
		int keys = 0;
		for (int i = 0; i < samples.size(); ++i) {
			bytes += samples.get(i).data().length;
			keys += samples.get(i).key() ? 1 : 0;
			longest = i == 0 ? 0 : Math.max(longest,
					encoded[i] - encoded[i - 1]);
		}
		double lasts = (encoded[encoded.length - 1] - encoded[0]) / 1e9;
		say("%s: camera's pictures encoded %d in %.2f s (%.1f a second), " +
						"captured %d, missing %d, buffers lost %d, longest " +
						"step ms %.1f, keys %d, Mbit/s %.1f", name,
				samples.size(), lasts, (samples.size() - 1) / lasts,
				captured.size(), CameraTrack.missing(captured, encoded),
				track.lost(), longest / 1e6, keys, bytes * 8e-6 / lasts);
		say("%s: encoder's clock less camera's s %.3f, then apart ms " +
				"median %.3f, most %.3f", name, offset / 1e9, away[0],
				away[1]);
		if (decodes) {
			instrumentation.runOnMainSync(view::onPause);
			try {
				decode(name, track);
			} finally {
				instrumentation.runOnMainSync(view::onResume);
			}
		}
	}

	private interface Drawing {
		void run(CameraPainter painter) throws Exception;
	}

	private static void paint(Drawing drawing) throws Exception {
		var egl = new SoundContext.Egl(1, 1, Process.THREAD_PRIORITY_DEFAULT);
		try {
			if (egl.open() < 3) {
				throw new IllegalStateException("no context");
			}
			drawing.run(new CameraPainter());
		} finally {
			egl.close();
		}
	}

	private static long sum(byte[] bytes) {
		var sum = new CRC32();
		sum.update(bytes);
		return sum.getValue();
	}

	// Each picture with its own time, in order; and the same picture when it
	// is gone to from a key frame.
	private void decode(String name, CameraTrack track) throws Exception {
		var samples = track.samples();
		paint(painter -> {
			int camera = CameraPainter.external();
			var small = new Size(CameraPainter.CELLS, CameraPainter.CELLS);
			int target = CameraPainter.texture(GLES30.GL_RGBA8, small);
			try (var decoder = new CameraTrack.Decoder(track.format,
					track.size, camera, samples)) {
				var sums = new TreeMap<Long, Long>();
				var order = new ArrayList<Long>();
				int[] wrong = {0};
				long from = System.nanoTime();
				int out = decoder.run(0, 0, (micros, nanos) -> {
					painter.copy(camera, track.size, target, small);
					sums.put(micros, sum(painter.read(target, small)));
					order.add(micros);
					wrong[0] += Math.abs(nanos - micros * 1000) > 1000 ? 1
							: 0;
					return true;
				});
				double millis = (System.nanoTime() - from) / 1e6;
				int missing = 0;
				int late = 0;
				for (var sample : samples) {
					missing += sums.containsKey(sample.micros()) ? 0 : 1;
				}
				for (int i = 1; i < order.size(); ++i) {
					late += order.get(i) <= order.get(i - 1) ? 1 : 0;
				}
				say("%s decoded: %d of %d, missing %d, out of order %d, " +
								"texture of another time %d, different " +
								"pictures %d, ms a picture %.1f", name, out,
						samples.size(), missing, late, wrong[0],
						sums.values().stream().distinct().count(),
						millis / Math.max(1, out));
				seek(name, samples, decoder, camera, track.size, painter,
						target, small, sums);
			}
		});
	}

	private void seek(String name, List<CameraTrack.Sample> samples,
			CameraTrack.Decoder decoder, int camera, Size size,
			CameraPainter painter, int target, Size small,
			TreeMap<Long, Long> sums) throws Exception {
		int right = 0;
		int all = 0;
		double most = 0;
		// Back to front, to the key frame itself and some behind it.
		for (int key = samples.size() - 1; key >= 0 && all < 9; --key) {
			if (!samples.get(key).key()) {
				continue;
			}
			for (int behind : new int[]{0, 7, 20}) {
				int to = key + behind;
				if (to >= samples.size()) {
					continue;
				}
				long wanted = samples.get(to).micros();
				long from = System.nanoTime();
				long[] came = new long[2];
				decoder.run(key, wanted, (micros, nanos) -> {
					painter.copy(camera, size, target, small);
					came[0] = micros;
					came[1] = sum(painter.read(target, small));
					return false;
				});
				++all;
				most = Math.max(most, (System.nanoTime() - from) / 1e6);
				var sum = sums.get(wanted);
				right += came[0] == wanted && sum != null &&
						sum == came[1] ? 1 : 0;
			}
		}
		say("%s gone to from a key frame: %d of %d the same picture, " +
				"longest ms %.0f", name, right, all, most);
	}

	// The camera's picture as it came and as it comes out of the decoder,
	// and what a past makes of it.
	@Test
	public void q3LiveAndDecoded() throws Exception {
		ask("q3", () -> {
			allowCamera();
			paint(this::liveAndDecoded);
		});
	}

	private void liveAndDecoded(CameraPainter painter) throws Exception {
		var provider = ProcessCameraProvider.getInstance(context).get(10,
				TimeUnit.SECONDS);
		int camera = CameraPainter.external();
		var thread = new HandlerThread("Live");
		thread.start();
		var came = new Semaphore(0);
		var texture = new SurfaceTexture(camera);
		texture.setOnFrameAvailableListener(t -> came.release(),
				new Handler(thread.getLooper()));
		var wanted = new Size(1080, 1920);
		var preview = new Preview.Builder().setTargetResolution(wanted)
				.build();
		var size = new Size[1];
		instrumentation.runOnMainSync(() -> preview.setSurfaceProvider(
				Runnable::run, request -> {
			size[0] = request.getResolution();
			texture.setDefaultBufferSize(size[0].getWidth(),
					size[0].getHeight());
			var surface = new Surface(texture);
			request.provideSurface(surface, Runnable::run,
					result -> surface.release());
		}));
		var track = new CameraTrack(wanted);
		var stamps = new ArrayList<Long>();
		var pasts = new TreeMap<Integer, float[]>();
		var copies = new TreeMap<Integer, Integer>();
		try {
			bind(provider, CameraSelector.DEFAULT_BACK_CAMERA, track,
					preview, track.preview);
			track.awaitFirst();
			long until = System.nanoTime() + 15000000000L;
			while (stamps.size() < PICTURES && System.nanoTime() < until &&
					came.tryAcquire(3, TimeUnit.SECONDS)) {
				texture.updateTexImage();
				long at = texture.getTimestamp();
				int n = stamps.size();
				if (n > 0 && stamps.get(n - 1) == at) {
					continue;
				}
				stamps.add(at);
				painter.step(camera, size[0]);
				if (isChecked(n)) {
					pasts.put(n, painter.past());
				}
				// Once the exposure has settled.
				if (n % 40 == 20 && copies.size() < 6) {
					int copy = CameraPainter.texture(GLES30.GL_RGBA8,
							size[0]);
					painter.copy(camera, size[0], copy, size[0]);
					copies.put(n, copy);
				}
			}
			if (!stamps.isEmpty()) {
				pasts.put(stamps.size() - 1, painter.past());
			}
		} finally {
			instrumentation.runOnMainSync(() -> provider.unbind(preview,
					track.preview));
			track.close();
			texture.release();
			thread.quitSafely();
		}
		track.check();
		var samples = track.samples();
		say("live %s, second %s by %s, %s; %d live pictures, %d encoded",
				size[0], track.size, track.by, track.name, stamps.size(),
				samples.size());
		if (stamps.size() < 2 || samples.size() < 2) {
			throw new IllegalStateException("too few pictures");
		}
		for (var key : List.of(MediaFormat.KEY_COLOR_STANDARD,
				MediaFormat.KEY_COLOR_RANGE,
				MediaFormat.KEY_COLOR_TRANSFER)) {
			say("encoder's %s %s", key, track.format.containsKey(key)
					? track.format.getInteger(key) : "not said");
		}
		var encoded = CameraTrack.nanos(samples);
		long offset = CameraTrack.offset(stamps, encoded);
		var away = CameraTrack.away(stamps, encoded, offset);
		say("encoder's clock less the texture's s %.3f, then apart ms " +
				"median %.3f, most %.3f", offset / 1e9, away[0], away[1]);
		compare(painter, track, stamps, encoded, offset, pasts, copies,
				size[0]);
	}

	private static boolean isChecked(int n) {
		return n == 0 || n == 2 || n == 9 || n == 29 || n == 99 || n == 199 ||
				n == PICTURES - 1;
	}

	private void compare(CameraPainter painter, CameraTrack track,
			List<Long> stamps, long[] encoded, long offset,
			TreeMap<Integer, float[]> pasts,
			TreeMap<Integer, Integer> copies, Size size) throws Exception {
		var lives = new TreeMap<Integer, byte[]>();
		for (var copy : copies.entrySet()) {
			lives.put(copy.getKey(), painter.read(copy.getValue(), size));
			GLES30.glDeleteTextures(1, new int[]{copy.getValue()}, 0);
		}
		int camera = CameraPainter.external();
		int target = CameraPainter.texture(GLES30.GL_RGBA8, size);
		try (var decoder = new CameraTrack.Decoder(track.format, track.size,
				camera, track.samples())) {
			again("as decoded", painter, decoder, track.size, camera, target,
					stamps, encoded, offset, pasts, lives, size);
			// With its colours set right, as far as a line does that.
			if (line != null) {
				painter.more = line[0];
				painter.times = line[1];
				again("colours set right", painter, decoder, track.size,
						camera, target, stamps, encoded, offset, pasts,
						new TreeMap<>(), size);
			}
		}
	}

	private void again(String name, CameraPainter painter,
			CameraTrack.Decoder decoder, Size its, int camera, int target,
			List<Long> stamps, long[] encoded, long offset,
			TreeMap<Integer, float[]> pasts, TreeMap<Integer, byte[]> lives,
			Size size) throws Exception {
		painter.clear();
		int[] next = {0};
		int[] shown = {0};
		decoder.run(0, 0, (micros, nanos) -> {
			int index = shown[0]++;
			byte[] decoded = null;
			// That of the one before and after tell whether the times
			// belong together.
			for (var live : lives.entrySet()) {
				int n = live.getKey();
				int at = CameraTrack.nearest(encoded,
						stamps.get(n) + offset);
				if (Math.abs(index - at) > 1) {
					continue;
				}
				if (decoded == null) {
					painter.copy(camera, its, target, size);
					decoded = painter.read(target, size);
				}
				if (index == at) {
					same(n, live.getValue(), decoded);
				} else {
					say("picture %d with the decoded one %s it: mean " +
							"%.3f", n, index < at ? "before" : "behind",
							mean(live.getValue(), decoded));
				}
			}
			while (next[0] < stamps.size() && CameraTrack.nearest(encoded,
					stamps.get(next[0]) + offset) <= index) {
				painter.step(camera, its);
				var live = pasts.get(next[0]);
				if (live != null) {
					past(name, next[0], live, painter.past());
				}
				++next[0];
			}
			return true;
		});
		say("%s: stepped again %d of %d", name, next[0], stamps.size());
	}

	private static double mean(byte[] a, byte[] b) {
		long sum = 0;
		for (int i = 0; i < a.length; i += 28) {
			sum += Math.abs((a[i + 1] & 255) - (b[i + 1] & 255));
		}
		return sum / Math.ceil(a.length / 28.);
	}

	// In steps of 8 bit. What is left after the best line from one to the
	// other is the encoder's, the rest another reading of its colours.
	private void same(int n, byte[] live, byte[] decoded) {
		var line = new StringBuilder();
		for (int c = 0; c < 3; ++c) {
			var counts = new long[256];
			double a = 0;
			double b = 0;
			double aa = 0;
			double bb = 0;
			double ab = 0;
			int all = live.length / 4;
			for (int i = c; i < live.length; i += 4) {
				int p = live[i] & 255;
				int q = decoded[i] & 255;
				++counts[Math.abs(p - q)];
				a += p;
				b += q;
				aa += p * p;
				bb += q * q;
				ab += p * q;
			}
			a /= all;
			b /= all;
			aa = aa / all - a * a;
			bb = bb / all - b * b;
			ab = ab / all - a * b;
			double sum = 0;
			int worst = 0;
			long over2 = 0;
			long over8 = 0;
			for (int d = 1; d < 256; ++d) {
				sum += d * (double) counts[d];
				worst = counts[d] > 0 ? d : worst;
				over2 += d > 2 ? counts[d] : 0;
				over8 += d > 8 ? counts[d] : 0;
			}
			double gain = bb > 0 ? ab / bb : 1;
			if (c == 1) {
				this.line = new float[]{(float) ((a - gain * b) / 255),
						(float) gain};
			}
			line.append(String.format(Locale.ROOT, "; %c mean %.3f, worst " +
							"%d, over 2: %.2f %%, over 8: %.3f %%, live is " +
							"%.1f +- %.1f, less %.2f, gain %.3f, rest rms " +
							"%.3f", "RGB".charAt(c), sum / all, worst,
					100. * over2 / all, 100. * over8 / all, a, Math.sqrt(aa),
					a - b, gain, Math.sqrt(Math.max(0, aa - gain * ab))));
		}
		say("picture %d%s", n, line);
	}

	// Of the four pasts: trail and chaotic in steps of 8 bit, the sum too,
	// and how many cells of the switch stand otherwise.
	private void past(String name, int n, float[] live, float[] decoded) {
		var line = new StringBuilder();
		for (int c = 0; c < 4; ++c) {
			double sum = 0;
			double worst = 0;
			for (int i = c; i < live.length; i += 4) {
				double d = Math.abs(live[i] - decoded[i]);
				sum += d;
				worst = Math.max(worst, d);
			}
			double mean = sum / (live.length / 4);
			line.append(c < 3 ? String.format(Locale.ROOT,
					" %s mean %.2f, worst %.1f;",
					List.of("trail", "sum", "chaotic").get(c), mean * 255,
					worst * 255) : String.format(Locale.ROOT,
					" switched otherwise %.2f %%", mean * 100));
		}
		say("past after %d pictures, %s:%s", n + 1, name, line);
	}
}
