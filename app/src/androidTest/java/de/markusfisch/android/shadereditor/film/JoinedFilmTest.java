package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.util.Log;

import androidx.core.util.Predicate;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Joins a film on the device's own encoder: a recorded one, whose pictures
 * bear their number, in white, with two stalls in it, and another that takes
 * what ran smoothly from it and draws the rest, in grey.
 */
public class JoinedFilmTest {
	private static final int SIDE = 320;
	private static final int BITS = 9;
	private static final int FPS = 30;
	private static final int ALL = 360;
	private static final Predicate<Integer> STALLS = number ->
			number > 100 && number < 115 || number > 250 && number < 265;

	private record Ended(File film, Film.Problem problem) {
	}

	private record Picture(long micros, int number, boolean white) {
	}

	private EGLDisplay display;
	private EGLContext context;
	private EGLSurface surface;
	private final List<File> films = new ArrayList<>();

	@Before
	public void aContext() {
		display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
		var version = new int[2];
		assertTrue(EGL14.eglInitialize(display, version, 0, version, 1));
		var configs = new EGLConfig[1];
		assertTrue(EGL14.eglChooseConfig(display, new int[]{
				EGL14.EGL_RENDERABLE_TYPE, 0x40,
				EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
				EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
				EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
				EGL14.EGL_NONE}, 0, configs, 0, 1, new int[1], 0));
		context = EGL14.eglCreateContext(display, configs[0],
				EGL14.EGL_NO_CONTEXT, new int[]{
						EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE},
				0);
		surface = EGL14.eglCreatePbufferSurface(display, configs[0],
				new int[]{EGL14.EGL_WIDTH, SIDE, EGL14.EGL_HEIGHT, SIDE,
						EGL14.EGL_NONE}, 0);
		assertTrue(EGL14.eglMakeCurrent(display, surface, surface, context));
	}

	@After
	public void close() {
		EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
				EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
		EGL14.eglDestroySurface(display, surface);
		EGL14.eglDestroyContext(display, context);
		EGL14.eglTerminate(display);
		for (var film : films) {
			film.delete();
			film.getParentFile().delete();
		}
	}

	private static long nanos(int number) {
		return number * 1000000000L / FPS;
	}

	// The bits of number as fields from left to right.
	private static void draw(int number, float light) {
		GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
		GLES30.glDisable(GLES30.GL_SCISSOR_TEST);
		GLES30.glClearColor(0, 0, 0, 1);
		GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
		GLES30.glEnable(GLES30.GL_SCISSOR_TEST);
		GLES30.glClearColor(light, light, light, 1);
		for (int bit = 0; bit < BITS; ++bit) {
			if ((number >> bit & 1) != 0) {
				int left = bit * SIDE / BITS;
				GLES30.glScissor(left, 0, (bit + 1) * SIDE / BITS - left,
						SIDE);
				GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
			}
		}
		// Always there: how light the picture is.
		GLES30.glScissor(0, 0, SIDE, SIDE / 4);
		GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
		// And at the top small coloured fields that move, for who looks.
		int field = SIDE / 32;
		for (int x = 0; x < 32; ++x) {
			for (int y = 0; y < 8; ++y) {
				int at = x + y * 5 + number / 4;
				GLES30.glClearColor(at % 7 / 6f, at % 5 / 4f, at % 3 / 2f, 1);
				GLES30.glScissor(x * field, SIDE - (y + 1) * field, field,
						field);
				GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
			}
		}
		GLES30.glDisable(GLES30.GL_SCISSOR_TEST);
	}

	// taken: gets each picture that is not drawn. Gives up at endAt.
	private Ended film(String name, int side, int fps, float light,
			Predicate<Integer> without, File recorded, List<Integer> taken,
			int endAt) throws InterruptedException {
		var opened = new CountDownLatch(1);
		var ended = new CountDownLatch(1);
		var end = new Ended[1];
		var film = Film.of(side, side, 0, fps, nanos(ALL),
				InstrumentationRegistry.getInstrumentation()
						.getTargetContext(), name, () -> {
				}, new Film.Listener() {
					@Override
					public void onBegun() {
					}

					@Override
					public void onEnded(File film, Film.Problem problem) {
						end[0] = new Ended(film, problem);
						ended.countDown();
					}
				});
		assertNotNull(film);
		film.recorded = recorded;
		film.gaps = JoinedFilmTest::lacks;
		film.open(opened::countDown);
		assertTrue(opened.await(20, TimeUnit.SECONDS));
		assertTrue(film.begin());
		for (int i = 0; i < endAt; ++i) {
			if (without.test(i)) {
				continue;
			}
			if (i > 0 && film.has(nanos(i))) {
				taken.add(i);
			} else {
				draw(i, light);
			}
			assertTrue("" + i, film.picture(nanos(i)));
		}
		film.close(endAt == ALL, null);
		assertTrue(ended.await(20, TimeUnit.SECONDS));
		if (end[0].film != null) {
			films.add(end[0].film);
		}
		return end[0];
	}

	private File recorded(int side) throws InterruptedException {
		// As the screen's film.
		var ended = film("recorded", side, FilmTimes.FPS, 1, STALLS, null,
				null, ALL);
		assertNull(ended.problem);
		return ended.film;
	}

	private static boolean lacks(long[] shown, int from, int to) {
		for (int i = from + 1; i <= to && i < shown.length; ++i) {
			if (shown[i] - shown[i - 1] > 1500000000L / FPS) {
				return true;
			}
		}
		return false;
	}

	private static int keys(File film) throws IOException {
		var extractor = new MediaExtractor();
		extractor.setDataSource(film.getPath());
		extractor.selectTrack(0);
		int keys = 0;
		for (; extractor.getSampleTime() >= 0; extractor.advance()) {
			keys += extractor.getSampleFlags() &
					MediaExtractor.SAMPLE_FLAG_SYNC;
		}
		extractor.release();
		return keys;
	}

	private static List<Picture> read(File film) throws IOException {
		var all = new ArrayList<Picture>();
		var extractor = new MediaExtractor();
		extractor.setDataSource(film.getPath());
		assertEquals(1, extractor.getTrackCount());
		extractor.selectTrack(0);
		var format = extractor.getTrackFormat(0);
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
					all.add(picture(codec, out, info.presentationTimeUs));
				}
				codec.releaseOutputBuffer(out, false);
			}
		}
		codec.release();
		extractor.release();
		return all;
	}

	private static Picture picture(MediaCodec codec, int index, long micros) {
		try (var image = codec.getOutputImage(index)) {
			var plane = image.getPlanes()[0];
			var bytes = plane.getBuffer();
			int width = image.getCropRect().width();
			int height = image.getCropRect().height();
			int number = 0;
			for (int bit = 0; bit < BITS; ++bit) {
				int x = (2 * bit + 1) * width / (2 * BITS);
				number |= (bytes.get(height / 2 * plane.getRowStride() +
						x * plane.getPixelStride()) & 0xff) > 80
						? 1 << bit : 0;
			}
			int light = bytes.get(height * 7 / 8 * plane.getRowStride() +
					width / 2 * plane.getPixelStride()) & 0xff;
			return new Picture(micros, number, light > 190);
		}
	}

	private static void assertEachOnce(List<Picture> all,
			List<Integer> taken) {
		assertEquals(ALL, all.size());
		for (int i = 0; i < ALL; ++i) {
			var picture = all.get(i);
			assertEquals(i, picture.number);
			assertEquals(nanos(i) / 1000., picture.micros, 20);
			assertEquals("" + i, taken.contains(i), picture.white);
		}
	}

	@Test
	public void whatRanSmoothlyIsInItAsItWasAndEachPictureOnce()
			throws Exception {
		var recorded = recorded(SIDE);
		// Without key frames between there is nothing to join.
		assumeTrue(keys(recorded) > 2);
		var taken = new ArrayList<Integer>();
		long from = System.nanoTime();
		var ended = film("joined", SIDE, FPS, .6f, number -> false, recorded,
				taken, ALL);
		long joined = System.nanoTime();
		film("whole", SIDE, FPS, .6f, number -> false, null, null, ALL);
		Log.i("JoinedFilm", "joined ms " + (joined - from) / 1000000 +
				", all drawn ms " + (System.nanoTime() - joined) / 1000000 +
				", taken " + taken.size() + " of " + ALL + ": " + taken);
		assertNull(ended.problem);
		// The first is drawn to know the parameters, and taken all the same.
		if (!taken.isEmpty()) {
			taken.add(0);
		}
		assertEachOnce(read(ended.film), taken);
		assertTrue("the encoder has other parameters each time",
				taken.size() > ALL / 4);
		assertFalse(taken.contains(101));
		assertFalse(taken.contains(251));
		assertTrue(taken.contains(ALL - 1));
	}

	// As an app makes one, all of one light: left in the app's external files
	// to be looked at across its seams.
	@Test
	public void oneToLookAt() throws Exception {
		var taken = new ArrayList<Integer>();
		var ended = film("look", SIDE, FPS, 1, number -> false,
				recorded(SIDE), taken, ALL);
		assertNull(ended.problem);
		var all = new ArrayList<Integer>();
		for (int i = 0; i < ALL; ++i) {
			all.add(i);
		}
		var film = ended.film;
		assertEachOnce(read(film), all);
		var to = new File(InstrumentationRegistry.getInstrumentation()
				.getTargetContext().getExternalFilesDir(null), "look.mp4");
		try (var in = new FileInputStream(film);
				var out = new FileOutputStream(to)) {
			var some = new byte[1 << 16];
			for (int n; (n = in.read(some)) > 0; ) {
				out.write(some, 0, n);
			}
		}
	}

	// Of another size: all is drawn.
	@Test
	public void withOtherParametersAllIsDrawn() throws Exception {
		var recorded = recorded(SIDE - 64);
		var taken = new ArrayList<Integer>();
		var ended = film("drawn", SIDE, FPS, .6f, number -> false, recorded,
				taken, ALL);
		assertNull(ended.problem);
		assertEquals(List.of(), taken);
		assertEachOnce(read(ended.film), taken);
	}

	// Beside a seam, while it is drawn and while it is taken.
	@Test
	public void givenUpItLeavesNothingButTheRecorded() throws Exception {
		var recorded = recorded(SIDE);
		long size = recorded.length();
		for (int endAt : new int[]{1, 30, 110, 240}) {
			var ended = film("given-up", SIDE, FPS, .6f, number -> false,
					recorded, new ArrayList<>(), endAt);
			assertNull(ended.film);
			assertNull(ended.problem);
			assertEquals(size, recorded.length());
		}
	}
}
