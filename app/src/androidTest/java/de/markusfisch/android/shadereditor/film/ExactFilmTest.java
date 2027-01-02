package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.opengl.ExactRun;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.ShaderView;

/**
 * The same shader as today's film and as one drawn picture by picture, on a
 * device: real EGL, encoders and files. The numbers go to the log, tag
 * ExactFilm, and with the films to the folder exact-film of the app's
 * external files.
 */
public class ExactFilmTest {
	private static final String TAG = "ExactFilm";
	private static final int SECONDS = 5;
	private static final int FPS = 30;
	private static final int BITS = 9;
	// Long enough for the slowest emulator; then it fails.
	private static final int MINUTES = 6;
	private static final ExactRun.Start START = new ExactRun.Start(
			5000000000L, 1799280000000L, .25f);

	// Writes the number of its frame as black and white fields along the
	// middle, and takes its time for the rest.
	private static final String HEAVY = String.join("\n", "#version 300 es",
			"precision highp float;",
			"#pragma se sound \"tone.frag\"",
			"uniform vec2 resolution;",
			"uniform float time;",
			"uniform int frame;",
			"out vec4 color;",
			"void main() {",
			"	vec2 uv = gl_FragCoord.xy / resolution;",
			"	float sum = 0.0;",
			"	for (int i = 0; i < 1500; ++i) {",
			"		sum += sin(uv.x * float(i) + time + sum);",
			"	}",
			"	color = vec4(0.5 + 0.5 * sin(sum * 0.01 + uv.yxx * 6.0), 1.0);",
			"	if (abs(uv.y - 0.5) < 0.1) {",
			"		int bit = frame >> int(uv.x * " + BITS + ".0) & 1;",
			"		color = vec4(vec3(float(bit)), 1.0);",
			"	}",
			"}", "");
	private static final String TONE = String.join("\n", "#version 300 es",
			"precision highp float;",
			"precision highp int;",
			"uniform highp int soundPosition;",
			"uniform highp int soundRate;",
			"out vec4 color;",
			"void main() {",
			"	int at = soundPosition + int(gl_FragCoord.x);",
			"	float t = float(at % soundRate) / float(soundRate);",
			"	color = vec4(vec2(0.5 * sin(6.2831853 * 440.0 * t)), 0.0, 1.0);",
			"}", "");

	// A white bar where the finger is.
	private static final String FINGER = String.join("\n", "#version 300 es",
			"precision highp float;",
			"uniform vec2 resolution;",
			"uniform vec2 touch;",
			"uniform float time;",
			"out vec4 color;",
			"void main() {",
			"	vec2 uv = gl_FragCoord.xy / resolution;",
			"	float sum = 0.0;",
			"	for (int i = 0; i < 1500; ++i) {",
			"		sum += sin(uv.x * float(i) + time + sum);",
			"	}",
			"	float away = abs(uv.x - touch.x / resolution.x);",
			"	color = vec4(vec3(step(away, 0.02) + 1e-6 * sum), 1.0);",
			"}", "");

	private record Ended(File film, Film.Problem problem) {
	}

	private record Picture(long micros, int number, long sum, byte[] some) {
	}

	private final Instrumentation instrumentation =
			InstrumentationRegistry.getInstrumentation();
	private final File folder = new File(instrumentation.getTargetContext()
			.getExternalFilesDir(null), "exact-film");
	private Activity activity;
	private ShaderView view;
	private final AtomicReference<CountDownLatch> drew =
			new AtomicReference<>();

	@Before
	public void show() {
		folder.mkdirs();
		activity = instrumentation.startActivitySync(new Intent(
				instrumentation.getTargetContext(), PreferencesActivity.class)
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		instrumentation.runOnMainSync(() -> {
			activity.getWindow().addFlags(
					WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			view = new ShaderView(activity);
			view.getEngine().setListener(new ShaderEngine.Listener() {
				@Override
				public void onDiagnostics(List<de.markusfisch.android
						.shadereditor.project.ProjectDiagnostic> all) {
					if (!all.isEmpty()) {
						say("said " + all);
					}
				}

				@Override
				public void onFramesPerSecond(int fps) {
				}

				@Override
				public void onSettled(int request, boolean drew) {
					ExactFilmTest.this.drew.get().countDown();
				}
			});
			activity.setContentView(view);
		});
	}

	@After
	public void close() {
		instrumentation.runOnMainSync(() -> {
			view.onPause();
			activity.finish();
		});
	}

	private void say(String line) {
		Log.i(TAG, line);
		try (var file = new FileWriter(new File(folder, "numbers.txt"),
				true)) {
			file.write(line + "\n");
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static void await(CountDownLatch latch)
			throws InterruptedException {
		assertTrue(latch.await(MINUTES, TimeUnit.MINUTES));
	}

	// Sets it and waits until it drew.
	private Preparation set(ProjectFiles files) throws InterruptedException {
		var made = Preparation.prepare(files,
				ProjectPath.parse("main.frag").value(), ProjectLimits.DEFAULT,
				UniformTable.builtins());
		assertNotNull("" + made.diagnostics(), made.plan());
		var latch = new CountDownLatch(1);
		drew.set(latch);
		instrumentation.runOnMainSync(() -> {
			view.getEngine().setPlan(made, 1f, "picture", null);
			view.getEngine().setAudible(true);
		});
		await(latch);
		// Until its sound is known, which today's film needs at its start.
		var until = System.nanoTime() + 10000000000L;
		while (made.plan().sound() != null &&
				view.getEngine().tapRate() == 0 &&
				System.nanoTime() < until) {
			Thread.sleep(20);
		}
		return made;
	}

	private static ProjectFiles heavy() {
		return files(Map.of("main.frag", HEAVY, "tone.frag", TONE));
	}

	private static ProjectFiles files(Map<String, String> files) {
		return path -> {
			var text = files.get(path.toString());
			return text == null ? null : new ProjectFiles.Content(
					text.getBytes(StandardCharsets.UTF_8), path.toString());
		};
	}

	private ProjectFiles example(String name) {
		var assets = instrumentation.getTargetContext().getAssets();
		return path -> {
			try (var in = assets.open("examples/" + name + "/" + path)) {
				var all = new ByteArrayOutputStream();
				copy(in, all);
				return new ProjectFiles.Content(all.toByteArray(),
						path.toString());
			} catch (IOException e) {
				return null;
			}
		};
	}

	private static void copy(InputStream in, OutputStream out)
			throws IOException {
		var some = new byte[1 << 16];
		for (int n; (n = in.read(some)) > 0; ) {
			out.write(some, 0, n);
		}
	}

	private File today(String name) throws Exception {
		var begun = new CountDownLatch(1);
		var ended = new CountDownLatch(1);
		var end = new AtomicReference<Ended>();
		instrumentation.runOnMainSync(() -> assertTrue(view.startFilm(name,
				new Film.Listener() {
					@Override
					public void onBegun() {
						begun.countDown();
					}

					@Override
					public void onEnded(File film, Film.Problem problem) {
						end.set(new Ended(film, problem));
						ended.countDown();
					}
				})));
		await(begun);
		// The film of the screen is as long as somebody films.
		Thread.sleep(SECONDS * 1000);
		instrumentation.runOnMainSync(view::endFilm);
		await(ended);
		return kept(end.get(), name);
	}

	private interface Starter {
		boolean start(ExactFilm.Listener listener);
	}

	private Ended exact(String name, int endAt) throws Exception {
		return exact(name, endAt, listener -> view.startExactFilm(name,
				new ExactFilm.Shot(FPS, SECONDS, 1, START), listener));
	}

	private Ended exact(String name, int endAt, Starter starter)
			throws Exception {
		var ended = new CountDownLatch(1);
		var end = new AtomicReference<Ended>();
		long from = System.nanoTime();
		instrumentation.runOnMainSync(() -> assertTrue(starter.start(
				new ExactFilm.Listener() {
					@Override
					public void onPicture(int drawn, int all) {
						if (drawn == endAt) {
							view.endExactFilm();
						}
					}

					@Override
					public void onBegun() {
					}

					@Override
					public void onEnded(File film, Film.Problem problem) {
						end.set(new Ended(film, problem));
						ended.countDown();
					}
				})));
		await(ended);
		say(name + " took ms " + (System.nanoTime() - from) / 1000000 +
				", problem " + end.get().problem);
		return end.get();
	}

	private File kept(Ended ended, String name) throws IOException {
		assertNull(ended.problem);
		var copy = new File(folder, name + ".mp4");
		try (var in = new FileInputStream(ended.film);
				var out = new FileOutputStream(copy)) {
			copy(in, out);
		}
		return copy;
	}

	private interface Taker {
		void take(MediaCodec codec, int index, MediaCodec.BufferInfo info);
	}

	// Everything the track of kind decodes to.
	private static boolean decode(File film, String kind, Taker taker)
			throws IOException {
		var extractor = new MediaExtractor();
		extractor.setDataSource(film.getPath());
		MediaFormat format = null;
		for (int i = 0; i < extractor.getTrackCount(); ++i) {
			var its = extractor.getTrackFormat(i);
			if (its.getString(MediaFormat.KEY_MIME).startsWith(kind)) {
				extractor.selectTrack(i);
				format = its;
			}
		}
		if (format == null) {
			extractor.release();
			return false;
		}
		var codec = MediaCodec.createDecoderByType(
				format.getString(MediaFormat.KEY_MIME));
		codec.configure(format, null, null, 0);
		codec.start();
		var info = new MediaCodec.BufferInfo();
		boolean given = false;
		while ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0) {
			int in = given ? -1 : codec.dequeueInputBuffer(10000);
			if (in >= 0) {
				int size = extractor.readSampleData(codec.getInputBuffer(in),
						0);
				given = size < 0;
				codec.queueInputBuffer(in, 0, Math.max(0, size),
						Math.max(0, extractor.getSampleTime()),
						given ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
				extractor.advance();
			}
			int out = codec.dequeueOutputBuffer(info, 10000);
			if (out >= 0) {
				if (info.size > 0) {
					taker.take(codec, out, info);
				}
				codec.releaseOutputBuffer(out, false);
			}
		}
		codec.release();
		extractor.release();
		return true;
	}

	private List<Picture> pictures(String name, File film)
			throws IOException {
		var all = new ArrayList<Picture>();
		decode(film, "video/", (codec, index, info) -> {
			Image image = codec.getOutputImage(index);
			var plane = image.getPlanes()[0];
			ByteBuffer bytes = plane.getBuffer();
			int width = image.getCropRect().width();
			int height = image.getCropRect().height();
			int number = 0;
			for (int bit = 0; bit < BITS; ++bit) {
				int x = (2 * bit + 1) * width / (2 * BITS);
				number |= (bytes.get(height / 2 * plane.getRowStride() +
						x * plane.getPixelStride()) & 0xff) > 128
						? 1 << bit : 0;
			}
			long sum = 0;
			var some = new byte[64 * 64];
			var row = new byte[width];
			for (int y = 0; y < height; ++y) {
				bytes.position(y * plane.getRowStride());
				bytes.get(row);
				sum = sum * 31 + Arrays.hashCode(row);
			}
			for (int i = 0; i < some.length; ++i) {
				some[i] = bytes.get((i / 64 * height / 64) *
						plane.getRowStride() + i % 64 * width / 64);
			}
			all.add(new Picture(info.presentationTimeUs, number, sum, some));
			image.close();
		});
		long longest = 0;
		for (int i = 1; i < all.size(); ++i) {
			longest = Math.max(longest, all.get(i).micros -
					all.get(i - 1).micros);
		}
		say(name + " pictures " + all.size() + ", last at us " +
				all.get(all.size() - 1).micros + ", longest step us " +
				longest);
		return all;
	}

	// The longest silence in ms within the film, and how long its sound is.
	// Without the first 25 ms: the block of AAC before the first in the file
	// is left out as the encoder's lead, and without it the first decodes to
	// about 10 ms of nothing; Android 16's begins at 16 ms besides. Nor what
	// fills the last block behind the end of the film.
	private double[] sound(String name, File film) throws IOException {
		long[] at = new long[4];
		boolean has = decode(film, "audio/", (codec, index, info) -> {
			var format = codec.getOutputFormat();
			int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
			int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
			var bytes = codec.getOutputBuffer(index);
			bytes.position(info.offset).limit(info.offset + info.size);
			var samples = bytes.order(java.nio.ByteOrder.nativeOrder())
					.asShortBuffer();
			at[3] = rate;
			for (int i = 0; i < samples.limit(); i += channels, ++at[0]) {
				long micros = info.presentationTimeUs +
						i / channels * 1000000L / rate;
				boolean silent = Math.abs(samples.get(i)) < 300;
				at[1] = silent && micros >= 25000 &&
						micros < SECONDS * 1000000L ? at[1] + 1 : 0;
				if (at[1] == rate / 200) {
					say(name + " was silent for 5 ms at ms " + micros / 1000);
				}
				at[2] = Math.max(at[2], at[1]);
			}
		});
		var result = has ? new double[]{at[2] * 1000. / at[3],
				at[0] * 1000. / at[3]} : new double[]{-1, 0};
		say(name + " longest silence ms " + result[0] + ", sound ms " +
				result[1]);
		return result;
	}

	private static void assertTimes(List<Picture> all) {
		assertEquals(SECONDS * FPS, all.size());
		for (int i = 0; i < all.size(); ++i) {
			assertEquals(i * 1e6 / FPS, all.get(i).micros, 100);
		}
	}

	@Test
	public void aHeavyShaderWithATone() throws Exception {
		set(heavy());
		var before = today("heavy-today");
		pictures("heavy-today", before);
		sound("heavy-today", before);
		var first = kept(exact("heavy-exact", -1), "heavy-exact");
		var second = kept(exact("heavy-exact-again", -1),
				"heavy-exact-again");
		var all = pictures("heavy-exact", first);
		var same = pictures("heavy-exact-again", second);
		var sound = sound("heavy-exact", first);
		int equal = 0;
		int most = 0;
		for (int i = 0; i < Math.min(all.size(), same.size()); ++i) {
			equal += all.get(i).sum == same.get(i).sum ? 1 : 0;
			for (int j = 0; j < all.get(i).some.length; ++j) {
				most = Math.max(most, Math.abs((all.get(i).some[j] & 0xff) -
						(same.get(i).some[j] & 0xff)));
			}
		}
		say("two runs: equal pictures " + equal + " of " + all.size() +
				", furthest apart " + most + " of 255");
		assertTimes(all);
		for (int i = 0; i < all.size(); ++i) {
			assertEquals(i, all.get(i).number);
		}
		assertTrue(sound[0] < 5);
		assertEquals(SECONDS * 1000, sound[1], 50);
	}

	private void play(int seconds) throws InterruptedException {
		var begun = new AtomicReference<Boolean>();
		var latch = new CountDownLatch(1);
		instrumentation.runOnMainSync(() -> view.startPlay(seconds, can -> {
			begun.set(can);
			latch.countDown();
		}));
		await(latch);
		assertTrue(begun.get());
	}

	// Across the picture within so many ms, evenly by the times of its
	// events. Returns the longest time from one until the next had arrived:
	// for so long a picture may show that one.
	private long stroke(long millis) {
		var at = new int[2];
		instrumentation.runOnMainSync(() -> view.getLocationOnScreen(at));
		float y = at[1] + view.getHeight() / 2f;
		long down = SystemClock.uptimeMillis();
		long longest = 0;
		long now = down;
		for (boolean over = false; !over; ) {
			long before = now;
			now = SystemClock.uptimeMillis();
			over = now - down >= millis;
			float x = at[0] + view.getWidth() * (.1f + .8f *
					Math.min(now - down, millis) / millis);
			var event = MotionEvent.obtain(down, now, longest == 0
							? MotionEvent.ACTION_DOWN : over
							? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE,
					x, y, 0);
			instrumentation.sendPointerSync(event);
			event.recycle();
			longest = Math.max(longest,
					SystemClock.uptimeMillis() - before + 1);
			SystemClock.sleep(8);
		}
		return longest;
	}

	// By the time of each picture, in microseconds, where the middle of the
	// bar is, of 1 across.
	private TreeMap<Long, Double> bars(String name, File film) throws IOException {
		var all = new TreeMap<Long, Double>();
		decode(film, "video/", (codec, index, info) -> {
			Image image = codec.getOutputImage(index);
			var plane = image.getPlanes()[0];
			var bytes = plane.getBuffer();
			int width = image.getCropRect().width();
			int row = image.getCropRect().height() / 4 *
					plane.getRowStride();
			long sum = 0;
			int count = 0;
			for (int x = 0; x < width; ++x) {
				if ((bytes.get(row + x * plane.getPixelStride()) & 0xff) >
						128) {
					sum += x;
					++count;
				}
			}
			all.put(info.presentationTimeUs,
					count == 0 ? -1 : (sum + .5 * count) / count / width);
			image.close();
		});
		int steps = 0;
		double before = -1;
		for (double bar : all.values()) {
			steps += Math.abs(bar - before) > .002 ? 1 : 0;
			before = bar;
		}
		say(name + " pictures " + all.size() + ", the bar moved in " + steps +
				": " + all);
		return all;
	}

	// Until a picture was drawn that began after this.
	private void drawOn(Preparation made) throws InterruptedException {
		var engine = view.getEngine();
		var until = System.nanoTime() + MINUTES * 60000000000L;
		// One may be begun, the next is drawn once there is one more.
		for (int i = 0; i < 3; ++i) {
			long before = engine.getRuntimeNanos(made);
			while (engine.getRuntimeNanos(made) == before) {
				assertTrue(System.nanoTime() < until);
				Thread.sleep(5);
			}
		}
	}

	// One stroke, filmed from the screen and drawn from what was played: in
	// that the bar is where the finger was at each picture's time, also
	// between two pictures one saw, as far as the phone knew of it then.
	// However slow that is, the bar never goes back.
	@Test
	public void aStrokeOverAHeavyShader() throws Exception {
		int millis = 3000;
		var made = set(files(Map.of("main.frag", FINGER)));
		var begun = new CountDownLatch(1);
		var ended = new CountDownLatch(1);
		var end = new AtomicReference<Ended>();
		instrumentation.runOnMainSync(() -> assertTrue(view.startFilm(
				"stroke-today", new Film.Listener() {
					@Override
					public void onBegun() {
						begun.countDown();
					}

					@Override
					public void onEnded(File film, Film.Problem problem) {
						end.set(new Ended(film, problem));
						ended.countDown();
					}
				})));
		await(begun);
		play(60);
		long longest = stroke(millis);
		drawOn(made);
		instrumentation.runOnMainSync(view::endFilm);
		await(ended);
		// A picture takes what came until it is drawn, before the next begins.
		long step = 0;
		long at = 0;
		for (long next : bars("stroke-today", kept(end.get(),
				"stroke-today")).keySet()) {
			step = Math.max(step, (next - at) / 1000 + 1);
			at = next;
		}
		var bars = bars("stroke-played", kept(exact("stroke-played", -1,
				listener -> view.startPlayedFilm("stroke-played", FPS,
						listener)), "stroke-played"));
		say("longest until the next event arrived ms " + longest +
				", between two pictures one saw " + step);
		var from = new ArrayList<Double>();
		long last = 0;
		double furthest = 0;
		for (var picture : bars.entrySet()) {
			// None is missing between two.
			assertTrue("" + picture.getKey(),
					picture.getKey() - last < 1500000 / FPS);
			last = picture.getKey();
			double bar = picture.getValue();
			// But for a pixel, and Android's guess of the next 8 ms.
			assertTrue(last + ": " + bar + " after " + furthest,
					bar > furthest - .005);
			furthest = Math.max(furthest, bar);
			if (bar > .12 && bar < .88) {
				from.add(bar - .8 * last / 1000 / millis);
			}
		}
		// It has the stroke until its end.
		assertTrue("" + furthest, furthest > .88);
		double apart = Collections.max(from) - Collections.min(from);
		say("furthest from an even move, of the width: " + apart);
		assertTrue("" + apart, apart <= .8 * (longest + step) / millis + .005);
	}

	private record Sample(long micros, boolean key, byte[] bytes) {
	}

	private static List<Sample> samples(File film, String kind)
			throws IOException {
		var all = new ArrayList<Sample>();
		var extractor = new MediaExtractor();
		extractor.setDataSource(film.getPath());
		for (int i = 0; i < extractor.getTrackCount(); ++i) {
			if (extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
					.startsWith(kind)) {
				extractor.selectTrack(i);
			}
		}
		var bytes = ByteBuffer.allocate(1 << 20);
		for (int size; (size = extractor.readSampleData(bytes, 0)) >= 0;
				extractor.advance()) {
			all.add(new Sample(extractor.getSampleTime(),
					(extractor.getSampleFlags() &
							MediaExtractor.SAMPLE_FLAG_SYNC) != 0,
					Arrays.copyOf(bytes.array(), size)));
		}
		extractor.release();
		return all;
	}

	// Films the screen for some seconds. today: a copy of that film, made
	// while the smooth one is drawn; drawing: once that begins.
	private Ended smooth(String name, File today, Runnable drawing)
			throws Exception {
		return smooth(name, FPS, drawing, 3000);
	}

	// stalls: until each, and until the end, in ms; in each the thread that
	// draws stands for half a second.
	private Ended smooth(String name, int fps, Runnable drawing,
			long... stalls) throws Exception {
		var begun = new CountDownLatch(1);
		var ended = new CountDownLatch(1);
		var end = new AtomicReference<Ended>();
		instrumentation.runOnMainSync(() -> assertTrue(view.startSmoothFilm(
				name, fps, new ExactFilm.Listener() {
					private boolean draws;

					@Override
					public void onPicture(int drawn, int all) {
						if (!draws) {
							draws = true;
							drawing.run();
						}
					}

					@Override
					public void onBegun() {
						begun.countDown();
					}

					@Override
					public void onEnded(File film, Film.Problem problem) {
						end.set(new Ended(film, problem));
						ended.countDown();
					}
				})));
		await(begun);
		for (int i = 0; i < stalls.length; ++i) {
			Thread.sleep(stalls[i]);
			if (i + 1 < stalls.length) {
				view.queueEvent(() -> SystemClock.sleep(500));
			}
		}
		instrumentation.runOnMainSync(view::endFilm);
		await(ended);
		assertNull(end.get().problem);
		assertNotNull(end.get().film);
		return end.get();
	}

	// The film whose sound the one being drawn has.
	private void copyToday(File to) {
		var films = FilmFolder.films(instrumentation.getTargetContext()
				.getFilesDir()).listFiles();
		File newest = null;
		for (var folder : films) {
			for (var film : folder.listFiles()) {
				if (film.getName().endsWith(".mp4") && (newest == null ||
						film.lastModified() > newest.lastModified())) {
					newest = film;
				}
			}
		}
		try (var in = new FileInputStream(newest);
				var out = new FileOutputStream(to)) {
			copy(in, out);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	// On a device that is slow with HEAVY, as an emulator: with gaps.
	@Test
	public void theSmoothFilmHasTheSoundOfTheScreens() throws Exception {
		set(heavy());
		var today = new File(folder, "smooth-today.mp4");
		var drew = new CountDownLatch(1);
		var smooth = smooth("smooth", today, () -> {
			copyToday(today);
			drew.countDown();
		}).film;
		assertEquals("no gap: it was not drawn", 0, drew.getCount());
		assertSameSound(today, smooth);
	}

	private void assertSameSound(File today, File smooth) throws IOException {
		var then = samples(today, "audio/");
		var now = samples(smooth, "audio/");
		assertTrue("" + then.size(), then.size() > 100);
		assertEquals(then.size(), now.size());
		for (int i = 0; i < then.size(); ++i) {
			assertEquals(then.get(i).micros, now.get(i).micros);
			assertTrue("" + i, Arrays.equals(then.get(i).bytes,
					now.get(i).bytes));
		}
		say("smooth: " + now.size() + " samples of sound, the same");
	}

	// Says its time in steps of 20 ms, as HEAVY its frame, and is white at
	// the top while a tone of 4800 samples in 24000 is heard.
	private static final String BEEPS = String.join("\n", "#version 300 es",
			"#pragma se pass fps=30",
			"precision highp float;",
			"precision highp int;",
			"#pragma se sound \"beep.frag\"",
			"uniform vec2 resolution;",
			"uniform float time;",
			"uniform int soundPosition;",
			"out vec4 color;",
			"void main() {",
			"	vec2 uv = gl_FragCoord.xy / resolution;",
			"	int bit = int(time * 50.0) >> int(uv.x * " + BITS + ".0) & 1;",
			"	bool beeps = soundPosition % 24000 < 4800;",
			"	color = vec4(vec3(uv.y > 0.7 ? float(beeps)",
			"			: uv.y > 0.3 ? float(bit) : 0.5 * uv.x), 1.0);",
			"}", "");
	private static final String BEEP = String.join("\n", "#version 300 es",
			"precision highp float;",
			"precision highp int;",
			"uniform highp int soundPosition;",
			"out vec4 color;",
			"void main() {",
			"	int at = soundPosition + int(gl_FragCoord.x);",
			"	float tone = at % 24000 < 4800",
			"			? 0.5 * sin(6.2831853 * float(at % 100) / 100.0) : 0.0;",
			"	color = vec4(tone, tone, 0.0, 1.0);",
			"}", "");

	// When each beep begins, in microseconds: seen, or heard.
	private static List<Long> beeps(File film, boolean heard)
			throws IOException {
		var all = new ArrayList<Long>();
		// When it was there last. One that is there at the start began before.
		var last = new long[]{0};
		decode(film, heard ? "audio/" : "video/", (codec, index, info) -> {
			if (!heard) {
				try (var image = codec.getOutputImage(index)) {
					var plane = image.getPlanes()[0];
					var at = image.getCropRect().height() / 8 *
							plane.getRowStride() + image.getCropRect().width() /
							2 * plane.getPixelStride();
					beep(all, last, info.presentationTimeUs,
							(plane.getBuffer().get(at) & 0xff) > 128);
				}
				return;
			}
			var format = codec.getOutputFormat();
			int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
			int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
			var bytes = codec.getOutputBuffer(index);
			bytes.position(info.offset).limit(info.offset + info.size);
			var samples = bytes.order(java.nio.ByteOrder.nativeOrder())
					.asShortBuffer();
			for (int i = 0; i < samples.limit(); i += channels) {
				beep(all, last, info.presentationTimeUs +
								i / channels * 1000000L / rate,
						Math.abs(samples.get(i)) > 4000);
			}
		});
		return all;
	}

	private static void beep(List<Long> all, long[] last, long micros,
			boolean there) {
		if (there) {
			if (micros - last[0] > 200000) {
				all.add(micros);
			}
			last[0] = micros;
		}
	}

	// The whole way: a shader that is fast but for two stalls. What ran
	// smoothly is the screen's, sample by sample, the rest is drawn; time and
	// sound go through the seams.
	@Test
	public void whatRanSmoothlyIsTheScreensThroughTwoStalls()
			throws Exception {
		// Small, so that any device's encoder follows.
		instrumentation.runOnMainSync(() -> view.setLayoutParams(
				new FrameLayout.LayoutParams(320, 320)));
		instrumentation.waitForIdleSync();
		assertEquals(320, view.getWidth());
		drawOn(set(files(Map.of("main.frag", BEEPS, "beep.frag", BEEP))));
		var today = new File(folder, "stalls-today.mp4");
		// At 30 a second live, a gap is from 75 ms on.
		int fps = 20;
		var film = kept(smooth("stalls", fps, () -> copyToday(today), 3000,
				2500, 3000), "stalls");
		assertTrue("it was not drawn", today.exists());

		var then = samples(today, "video/");
		var now = samples(film, "video/");
		// An encoder gives a key frame after 60: sooner only if asked.
		int key = 0;
		int most = 0;
		int keys = 0;
		for (int i = 1; i < then.size(); ++i) {
			if (then.get(i).key) {
				most = Math.max(most, i - key);
				key = i;
				++keys;
			}
		}
		say("stalls: keys after the first " + keys + ", furthest apart " +
				most + " pictures, " + then.size() + " pictures");
		// Never each: so does Android 6 once it is asked.
		assertTrue("" + keys, keys < then.size() / 10);
		// It is not, and may give none after the first: all is drawn then.
		assumeTrue(keys > 1 ||
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.N);
		assertTrue("" + keys, keys > 1);
		assertTrue("" + most, most < 55 ||
				Build.VERSION.SDK_INT < Build.VERSION_CODES.N);

		var recorded = new TreeMap<Long, byte[]>();
		for (var sample : then) {
			recorded.put(sample.micros, sample.bytes);
		}
		int taken = 0;
		var seams = new ArrayList<Long>();
		boolean before = false;
		for (int i = 0; i < now.size(); ++i) {
			var sample = now.get(i);
			// Android's writer evens out up to 100 us between two.
			var same = recorded.floorEntry(sample.micros + 200);
			boolean is = same != null && sample.micros - same.getKey() < 200 &&
					Arrays.equals(sample.bytes, same.getValue());
			if (i > 0 && is != before) {
				seams.add(sample.micros);
				// Drawn from a key frame on, the first may be the same too.
				assertTrue("" + sample.micros, !is || sample.key);
			}
			before = is;
			taken += is ? 1 : 0;
			// Neither a stall is left nor a hole at a seam.
			assertTrue("" + sample.micros, i == 0 || sample.micros >
					now.get(i - 1).micros && sample.micros -
					now.get(i - 1).micros < 1600000 / fps);
		}
		say("stalls: taken " + taken + " of " + now.size() + ", seams at us " +
				seams);
		assertTrue("nothing was joined", taken > 15);
		assertTrue("" + seams, seams.size() > 1);

		// Each says the time it is shown at, but for its step of 20 ms.
		long first = Long.MIN_VALUE;
		for (var picture : pictures("stalls", film)) {
			long late = picture.number * 20000L - picture.micros;
			first = first == Long.MIN_VALUE ? late : first;
			long round = (1 << BITS) * 20000L;
			long off = Math.floorMod(late - first + round / 2, round) -
					round / 2;
			assertTrue(picture.micros + ": " + off, Math.abs(off) < 45000);
		}

		assertSameSound(today, film);
		// What is heard is seen then, in what is taken and what is drawn.
		var heard = beeps(film, true);
		var seen = beeps(film, false);
		say("stalls: heard at us " + heard + ", seen at " + seen);
		// However slowly the device makes its sound.
		assertTrue("" + heard, heard.size() > 2);
		for (long beep : heard) {
			long next = Long.MAX_VALUE;
			for (long flash : seen) {
				next = Math.min(next, Math.abs(flash - beep));
			}
			assertTrue(beep + " heard, " + next + " from " + seen,
					next < 120000);
		}
	}

	// Given up, the film of the screen is what there is, as it was.
	@Test
	public void aSmoothFilmGivenUpLeavesTheScreens() throws Exception {
		set(heavy());
		var today = new File(folder, "given-up-today.mp4");
		var drew = new CountDownLatch(1);
		var film = smooth("given-up-smooth", today, () -> {
			copyToday(today);
			view.endExactFilm();
			drew.countDown();
		}).film;
		assertEquals("no gap: it was not drawn", 0, drew.getCount());
		var one = new ByteArrayOutputStream();
		var other = new ByteArrayOutputStream();
		try (var a = new FileInputStream(today);
				var b = new FileInputStream(film)) {
			copy(a, one);
			copy(b, other);
		}
		assertTrue(Arrays.equals(one.toByteArray(), other.toByteArray()));
	}

	// A plain film of a picture that rests but for a control, dragged and let
	// go: what then stands on the screen is in it at once, not only at its end.
	@Test
	public void whatAControlWasDraggedToStandsInThePlainFilm()
			throws Exception {
		instrumentation.runOnMainSync(() -> view.setLayoutParams(
				new FrameLayout.LayoutParams(320, 320)));
		instrumentation.waitForIdleSync();
		var made = Preparation.prepare(files(Map.of("main.frag", String.join(
						"\n", "#version 300 es", "precision highp float;",
						"uniform vec2 resolution;", "out vec4 color;",
						"void main() {",
						"	float x = gl_FragCoord.x / resolution.x;",
						"	color = vec4(vec3(step(abs(x - se_control0), 0.02)),",
						"			1.0);", "}", ""))),
				ProjectPath.parse("main.frag").value(), ProjectLimits.DEFAULT,
				UniformTable.builtins());
		assertNotNull("" + made.diagnostics(), made.plan());
		var control = new Tuning("se_control0", Tuning.Type.FLOAT, .1);
		var latch = new CountDownLatch(1);
		drew.set(latch);
		instrumentation.runOnMainSync(() -> view.continuePlan(made, 1f,
				"picture", List.of(control), null));
		await(latch);
		for (int i = 0; i < 5; ++i) {
			control.set(.1);
			view.applyTuning();
			var begun = new CountDownLatch(1);
			var ended = new CountDownLatch(1);
			var end = new AtomicReference<Ended>();
			String name = "drag-" + i;
			instrumentation.runOnMainSync(() -> assertTrue(view.startFilm(
					name, new Film.Listener() {
						@Override
						public void onBegun() {
							begun.countDown();
						}

						@Override
						public void onEnded(File film, Film.Problem problem) {
							end.set(new Ended(film, problem));
							ended.countDown();
						}
					})));
			await(begun);
			long from = SystemClock.uptimeMillis();
			// Each time it ends at another place between two frames.
			int moves = 60 + i;
			for (int move = 1; move <= moves; ++move) {
				control.set(.1 + .8 * move / moves);
				view.applyTuning();
				Thread.sleep(8);
			}
			long dragged = SystemClock.uptimeMillis() - from;
			Thread.sleep(2000);
			instrumentation.runOnMainSync(view::endFilm);
			await(ended);
			var bars = bars(name, kept(end.get(), name));
			long last = bars.lastKey();
			assertEquals(.9, bars.get(last), .01);
			// Its end says the last twice. Before, over the rest, it stands.
			var standing = bars.floorEntry(last - 1000000);
			say(name + " dragged for ms " + dragged + ", stands from us " +
					standing.getKey() + " at " + standing.getValue());
			assertEquals(.9, standing.getValue(), .01);
		}
	}

	// It ends at its bound; and given up it leaves nothing.
	@Test
	public void aPlayEndsAtItsBound() throws Exception {
		set(files(Map.of("main.frag", FINGER)));
		play(1);
		stroke(1500);
		var film = kept(exact("bound", -1, listener ->
				view.startPlayedFilm("bound", FPS, listener)), "bound");
		long last = bars("bound", film).lastKey();
		assertTrue("" + last, last > 500000 && last <= 1000000);
		play(1);
		stroke(1000);
		var ended = exact("given-up", 5, listener ->
				view.startPlayedFilm("given-up", FPS, listener));
		assertNull(ended.film);
		assertNull(ended.problem);
		instrumentation.runOnMainSync(() -> assertFalse(
				view.startPlayedFilm("none", FPS, null)));
	}

	// Nobody plays it, yet it sounds by itself after a moment.
	@Test
	public void harp() throws Exception {
		set(example("Touch & tilt/Harp"));
		var before = today("harp-today");
		pictures("harp-today", before);
		sound("harp-today", before);
		var film = kept(exact("harp-exact", -1), "harp-exact");
		assertTimes(pictures("harp-exact", film));
		sound("harp-exact", film);
	}

	// What ran goes on where it was, after a film that is given up.
	@Test
	public void whatRanGoesOn() throws Exception {
		var made = set(heavy());
		var engine = view.getEngine();
		long before = engine.getRuntimeNanos(made);
		long from = System.nanoTime();
		var ended = exact("given-up", 20);
		assertNull(ended.film);
		assertNull(ended.problem);
		long away = System.nanoTime() - from;
		long after = engine.getRuntimeNanos(made);
		say("runtime ms before " + before / 1000000 + ", after " +
				after / 1000000 + ", away " + away / 1000000);
		assertTrue(after >= before && after - before < away / 2);
		var until = System.nanoTime() + MINUTES * 60000000000L;
		while (engine.getRuntimeNanos(made) <= after + 1000000000L) {
			assertTrue(System.nanoTime() < until);
			Thread.sleep(20);
		}
		assertTrue(engine.isAudible());
		say("it runs on");
	}
}
